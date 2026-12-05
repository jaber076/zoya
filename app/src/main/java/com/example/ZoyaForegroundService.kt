package com.example

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.features.ZoyaSmartFeaturesManager
import com.example.license.ZoyaLicenseController
import com.example.live.AudioPcmUtils
import com.example.live.LiveSessionManager
import com.example.live.ZoyaState
import com.example.live.ZoyaWakeWordEngine
import com.example.notifications.ZoyaNotificationHelper
import com.example.overlay.ZoyaOverlayManager
import com.example.screenshare.ZoyaScreenShareManager
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Real-time Gemini Live Native Audio Foreground Service:
 * - Captures microphone audio via AudioRecord at 16 kHz, 16-bit PCM mono in 30 ms (480-sample) chunks.
 * - Streams chunks continuously over the open Gemini Live WebSocket.
 * - Plays 24 kHz, 16-bit PCM mono response audio via AudioTrack in MODE_STREAM with a small low-latency buffer
 *   starting immediately on the first received chunk.
 * - Supports instant barge-in (clears playback queue & flushes AudioTrack immediately when user speaks).
 */
class ZoyaForegroundService : Service() {

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)
    private val audioTrackLock = Any()
    private val micLifecycleLock = Any()

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var gainControl: AutomaticGainControl? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private var micThread: Thread? = null
    private var playbackThread: Thread? = null

    lateinit var liveSessionManager: LiveSessionManager
    private lateinit var toolEngine: ToolExecutionEngine

    @Volatile
    private var isRecording = false

    @Volatile
    private var isAudioPlaybackActive = false

    // 16 kHz, 16-bit PCM mono input — 30 ms chunks (480 samples = 960 bytes)
    private val inputSampleRate = 16000
    private val captureChunkSamples = 480 // 30 ms @ 16 kHz
    private val inChannelConfig = AudioFormat.CHANNEL_IN_MONO
    private val pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

    // 24 kHz, 16-bit PCM mono streaming output
    private val outputSampleRate = 24000
    private val outChannelConfig = AudioFormat.CHANNEL_OUT_MONO

    private val audioOutputQueue = LinkedBlockingQueue<ByteArray>()

    @Volatile
    private var isWritingAudio = false

    @Volatile
    private var lastPlaybackActivityMs = 0L

    private val totalPlaybackFramesWritten = AtomicLong(0L)
    private val playbackHeadOffset = AtomicLong(0L)
    private var consecutiveBargeInFrames = 0

    @Volatile
    private var isPausedByUser = false

    @Volatile
    private var hasStartedInitialMode = false

    @Volatile
    private var pendingSleepAfterSpeech = false

    @Volatile
    private var sawSpeakingForPendingSleep = false

    private val serviceHandler = Handler(Looper.getMainLooper())
    private var wakeWordEngine: ZoyaWakeWordEngine? = null

    private val enterSleepAfterGoodbyeRunnable = Runnable {
        if (pendingSleepAfterSpeech && !isPausedByUser) {
            pendingSleepAfterSpeech = false
            sawSpeakingForPendingSleep = false
            playSleepChime()
            pauseZoyaInBackground()
        }
    }

    private val startWakeWordRunnable = Runnable {
        if (isPausedByUser && ZoyaWakeWordEngine.isEnabled(this)) {
            wakeWordEngine?.startListening()
        }
    }

    private val startLiveAudioAfterWakeRunnable = Runnable {
        if (!isPausedByUser && ZoyaLicenseController.isAiCurrentlyAllowed()) {
            ZoyaOverlayManager.onSleepModeChanged(this, isSleeping = false)
            requestVoiceAudioFocus()
            if (!isRecording) {
                startMicrophoneCaptureLoop()
            }
            if (::liveSessionManager.isInitialized) {
                liveSessionManager.startSession()
            }
            updateForegroundNotification()
        }
    }

    companion object {
        const val ACTION_PAUSE_ZOYA = "com.example.action.PAUSE_ZOYA"
        const val ACTION_RESUME_ZOYA = "com.example.action.RESUME_ZOYA"
        const val ACTION_START_SLEEP_MODE = "com.example.action.START_SLEEP_MODE"
        const val ACTION_STOP_ZOYA = "STOP"
        private const val FOREGROUND_NOTIFICATION_ID = 1

        private val _stateFlow = MutableStateFlow(ZoyaState.IDLE)
        val stateFlow: StateFlow<ZoyaState> = _stateFlow.asStateFlow()

        private val _isPausedFlow = MutableStateFlow(false)
        val isPausedFlow: StateFlow<Boolean> = _isPausedFlow.asStateFlow()

        private val _audioLevelFlow = MutableStateFlow(0f)
        val audioLevelFlow: StateFlow<Float> = _audioLevelFlow.asStateFlow()

        var currentState: ZoyaState = ZoyaState.IDLE
            private set
        var onStateChange: ((ZoyaState) -> Unit)? = null

        private val _messages = MutableStateFlow<List<String>>(emptyList())
        val messages: StateFlow<List<String>> = _messages.asStateFlow()

        var activeService: ZoyaForegroundService? = null

        @Volatile
        var wasStoppedByUser: Boolean = false
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS -> {
                flushAudioOutputImmediately()
                if (::liveSessionManager.isInitialized) {
                    liveSessionManager.interruptCurrentPlayback()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                synchronized(audioTrackLock) {
                    runCatching { audioTrack?.setVolume(0.35f) }
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                synchronized(audioTrackLock) {
                    runCatching { audioTrack?.setVolume(1.0f) }
                }
            }
        }
    }

    private fun requestVoiceAudioFocus() {
        val am = audioManager ?: return
        abandonVoiceAudioFocus()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(audioFocusListener, serviceHandler)
                    .setAcceptsDelayedFocusGain(false)
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        } catch (e: Exception) {
            Log.w("ZoyaService", "Audio focus warning: ${e.message}")
        }
    }

    private fun abandonVoiceAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusListener)
            }
        } catch (_: Exception) {}
    }

    private fun isHeadsetConnected(): Boolean {
        val am = audioManager ?: return false
        return try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { device ->
                when (device.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_HEADSET -> true
                    else -> false
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isAudioPlaybackBusy(): Boolean {
        if (isWritingAudio || audioOutputQueue.isNotEmpty()) return true
        val now = System.currentTimeMillis()
        val elapsedSinceWrite = if (lastPlaybackActivityMs > 0L) now - lastPlaybackActivityMs else Long.MAX_VALUE
        if (::liveSessionManager.isInitialized && liveSessionManager.isServerTurnStreaming() && elapsedSinceWrite < 900L) {
            return true
        }
        return elapsedSinceWrite < 180L
    }

    override fun onCreate() {
        super.onCreate()
        try {
            activeService = this
            audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ZoyaOverlayManager.setServiceActive(this, true)
            com.example.features.ZoyaRemoteBluetoothLightManager.syncPreferences(this)
            com.example.features.ZoyaTouchGuardManager.registerSystemReceiver(this)
            com.example.features.ZoyaIntruderSelfieManager.registerSystemReceiver(this)
            com.example.features.ZoyaReelsAutoScrollManager.syncPreferences(this)
            com.example.features.ZoyaAutoReplyManager.syncPreferences(this)
            toolEngine = ToolExecutionEngine(this)

            liveSessionManager = LiveSessionManager(
                context = this,
                toolEngine = toolEngine,
                onAudioOut = { pcmBytes -> enqueueResponseAudio(pcmBytes) },
                onInterrupt = { flushAudioOutputImmediately() },
                isAudioPlaybackBusy = { isAudioPlaybackBusy() }
            )

            wakeWordEngine = ZoyaWakeWordEngine(this) { matchedPhrase ->
                Log.i("ZoyaService", "Wake-word detected: '$matchedPhrase' — waking Zoya!")
                if (ZoyaLicenseController.isAiCurrentlyAllowed()) {
                    triggerWakeHapticFeedback()
                    resumeZoyaInBackground(fromWakeWord = true)
                }
            }

            createNotificationChannel()
            ZoyaNotificationHelper.ensureUpdatesChannel(this)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    startForeground(
                        FOREGROUND_NOTIFICATION_ID,
                        createNotification(),
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                } catch (_: Exception) {
                    try { startForeground(FOREGROUND_NOTIFICATION_ID, createNotification()) } catch (_: Exception) {}
                }
            } else {
                try { startForeground(FOREGROUND_NOTIFICATION_ID, createNotification()) } catch (_: Exception) {}
            }

            scope.launch {
                liveSessionManager.zoyaState.collect { state ->
                    val prevState = currentState
                    currentState = state
                    _stateFlow.value = state
                    if (state == ZoyaState.IDLE || state == ZoyaState.THINKING) {
                        _audioLevelFlow.value = 0f
                    }
                    if (pendingSleepAfterSpeech) {
                        if (state == ZoyaState.SPEAKING) {
                            sawSpeakingForPendingSleep = true
                        } else if (sawSpeakingForPendingSleep && prevState == ZoyaState.SPEAKING && state == ZoyaState.LISTENING) {
                            serviceHandler.removeCallbacks(enterSleepAfterGoodbyeRunnable)
                            serviceHandler.postDelayed(enterSleepAfterGoodbyeRunnable, 160L)
                        }
                    }
                    ZoyaOverlayManager.updateState(state)
                    onStateChange?.invoke(state)
                    updateForegroundNotification()
                }
            }

            scope.launch {
                liveSessionManager.messages.collect { msgList ->
                    _messages.value = msgList
                }
            }

            initStreamingAudioTrack()
            ZoyaSmartFeaturesManager.registerBatteryMonitor(this)
        } catch (e: Exception) {
            Log.e("ZoyaService", "Error in onCreate", e)
        }
    }

    // =========================================================================
    // 24 kHz 16-bit PCM Mono Low-Latency Streaming AudioTrack Output
    // =========================================================================

    private fun buildLowLatencyAudioTrack(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(outputSampleRate, outChannelConfig, pcmEncoding)
        // Small streaming buffer (~100 ms at 24 kHz PCM16 = 4800 bytes) so playback starts on first chunk
        val smallBuf = if (minBuf > 0) maxOf(minBuf, 4800) else 4800
        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(pcmEncoding)
                    .setSampleRate(outputSampleRate)
                    .setChannelMask(outChannelConfig)
                    .build()
            )
            .setBufferSizeInBytes(smallBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val track = builder.build()
        return if (track.state == AudioTrack.STATE_INITIALIZED) {
            track
        } else {
            runCatching { track.release() }
            null
        }
    }

    private fun initStreamingAudioTrack() {
        synchronized(audioTrackLock) {
            audioTrack = buildLowLatencyAudioTrack()
            playbackHeadOffset.set(0L)
            totalPlaybackFramesWritten.set(0L)
        }
        isAudioPlaybackActive = true
        playbackThread = thread(start = true, name = "ZoyaAudioOut") {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
            var hadOutputChunks = false

            while (isAudioPlaybackActive && !Thread.currentThread().isInterrupted) {
                try {
                    val chunk = if (hadOutputChunks) {
                        audioOutputQueue.poll(20, TimeUnit.MILLISECONDS)
                    } else {
                        audioOutputQueue.take()
                    }

                    if (chunk != null) {
                        val isFirstChunkOfTurn = totalPlaybackFramesWritten.get() == 0L
                        hadOutputChunks = true
                        isWritingAudio = true
                        lastPlaybackActivityMs = System.currentTimeMillis()

                        val track = synchronized(audioTrackLock) {
                            var t = audioTrack
                            if (t == null || t.state != AudioTrack.STATE_INITIALIZED) {
                                t = buildLowLatencyAudioTrack()
                                audioTrack = t
                            }
                            if (t != null && t.playState != AudioTrack.PLAYSTATE_PLAYING) {
                                playbackHeadOffset.set(t.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                                totalPlaybackFramesWritten.set(0L)
                                t.setVolume(1.0f)
                                t.play()
                            }
                            t
                        }

                        if (track != null && track.state == AudioTrack.STATE_INITIALIZED) {
                            if (isFirstChunkOfTurn) {
                                AudioPcmUtils.applyTurnStartSoftFadeIn(chunk, outputSampleRate)
                            }
                            _audioLevelFlow.value = AudioPcmUtils.computePcm16BytesLevel(chunk)
                            val written = track.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING)
                            if (written > 0) {
                                totalPlaybackFramesWritten.addAndGet((written / 2).toLong())
                            }
                        }

                        lastPlaybackActivityMs = System.currentTimeMillis()
                        isWritingAudio = false
                    } else if (hadOutputChunks && !isWritingAudio && audioOutputQueue.isEmpty() && !isAudioPlaybackBusy()) {
                        totalPlaybackFramesWritten.set(0L)
                        synchronized(audioTrackLock) {
                            audioTrack?.let { t ->
                                if (t.state == AudioTrack.STATE_INITIALIZED && t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                                    t.pause()
                                    playbackHeadOffset.set(t.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                                }
                            }
                        }
                        _audioLevelFlow.value = 0f
                        hadOutputChunks = false
                        liveSessionManager.onAudioPlaybackDrained()
                    }
                } catch (_: InterruptedException) {
                    break
                } catch (e: Exception) {
                    isWritingAudio = false
                    Log.e("ZoyaService", "AudioTrack playback error: ${e.message}")
                }
            }
        }
    }

    private fun enqueueResponseAudio(pcmBytes: ByteArray) {
        lastPlaybackActivityMs = System.currentTimeMillis()
        audioOutputQueue.offer(pcmBytes)
    }

    private fun flushAudioOutputImmediately() {
        audioOutputQueue.clear()
        isWritingAudio = false
        lastPlaybackActivityMs = 0L
        totalPlaybackFramesWritten.set(0L)
        consecutiveBargeInFrames = 0
        _audioLevelFlow.value = 0f
        synchronized(audioTrackLock) {
            audioTrack?.let { track ->
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        runCatching { track.pause() }
                    }
                    runCatching { track.flush() }
                    playbackHeadOffset.set(track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                }
            }
        }
    }

    // =========================================================================
    // 16 kHz 16-bit PCM Mono Microphone Capture (30 ms / 480-sample chunks)
    // =========================================================================

    private fun startMicrophoneCaptureLoop() {
        synchronized(micLifecycleLock) {
            if (isPausedByUser) return
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Log.e("ZoyaService", "RECORD_AUDIO permission not granted")
                return
            }

            if (audioRecord != null || isRecording || micThread != null) {
                stopMicrophoneOnly()
            }

            try {
                val minBuf = AudioRecord.getMinBufferSize(inputSampleRate, inChannelConfig, pcmEncoding)
                val bufferBytes = if (minBuf > 0) maxOf(minBuf, captureChunkSamples * 4) else 4096

                val ctx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    createAttributionContext("zoya_audio")
                } else {
                    this
                }

                // VOICE_COMMUNICATION enables hardware acoustic echo cancellation & noise suppression
                audioRecord = buildAudioRecordInstance(ctx, MediaRecorder.AudioSource.VOICE_COMMUNICATION, bufferBytes)
                    ?: buildAudioRecordInstance(ctx, MediaRecorder.AudioSource.VOICE_RECOGNITION, bufferBytes)

                val activeRecord = audioRecord
                if (activeRecord == null || activeRecord.state != AudioRecord.STATE_INITIALIZED) {
                    Log.e("ZoyaService", "Failed to initialize AudioRecord")
                    stopMicrophoneOnly()
                    return
                }

                val sessionId = activeRecord.audioSessionId
                runCatching {
                    if (AcousticEchoCanceler.isAvailable()) {
                        echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                    }
                    if (NoiseSuppressor.isAvailable()) {
                        noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                    }
                    if (AutomaticGainControl.isAvailable()) {
                        gainControl = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
                    }
                }

                activeRecord.startRecording()
                isRecording = true

                micThread = thread(start = true, name = "ZoyaMicStream") {
                    runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
                    val chunkBuffer = ShortArray(captureChunkSamples) // 30 ms @ 16 kHz

                    while (isRecording && !Thread.currentThread().isInterrupted) {
                        try {
                            val samplesRead = audioRecord?.read(
                                chunkBuffer,
                                0,
                                captureChunkSamples,
                                AudioRecord.READ_BLOCKING
                            ) ?: -1

                            if (samplesRead > 0) {
                                processMicChunk(chunkBuffer, samplesRead)
                            } else if (samplesRead < 0) {
                                Thread.sleep(20L)
                            }
                        } catch (_: InterruptedException) {
                            break
                        } catch (e: Exception) {
                            Log.e("ZoyaService", "Mic read error: ${e.message}")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("ZoyaService", "Error starting microphone capture", e)
                stopMicrophoneOnly()
            }
        }
    }

    private fun buildAudioRecordInstance(ctx: Context, source: Int, bufferBytes: Int): AudioRecord? {
        return try {
            val record = AudioRecord.Builder()
                .setContext(ctx)
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(inputSampleRate)
                        .setChannelMask(inChannelConfig)
                        .setEncoding(pcmEncoding)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .build()
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                record
            } else {
                record.release()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun processMicChunk(chunk: ShortArray, length: Int) {
        val state = liveSessionManager.zoyaState.value
        val speakingOrPlaying = state == ZoyaState.SPEAKING || isAudioPlaybackBusy()

        com.example.features.ZoyaRemoteBluetoothLightManager.processMicFrameForClapAndWhistle(
            context = this,
            buffer = chunk,
            length = length,
            isSpeakingOrBusy = speakingOrPlaying
        )

        var sumSq = 0.0
        for (i in 0 until length) {
            val s = chunk[i].toDouble()
            sumSq += s * s
        }
        val rms = sqrt(sumSq / length.coerceAtLeast(1))
        val normalizedLevel = ((ln(1.0 + rms / 100.0) / ln(1.0 + 5500.0 / 100.0)).toFloat()).coerceIn(0f, 1f)

        if (speakingOrPlaying) {
            // Instant local barge-in detection: if user speaks while assistant is talking,
            // stop playback immediately, clear the audio queue, and stream the user's speech
            val bargeInThreshold = if (isHeadsetConnected()) 650.0 else 2800.0
            if (rms >= bargeInThreshold) {
                consecutiveBargeInFrames++
                if (consecutiveBargeInFrames >= 3) {
                    consecutiveBargeInFrames = 0
                    flushAudioOutputImmediately()
                    liveSessionManager.interruptCurrentPlayback()
                    _audioLevelFlow.value = normalizedLevel
                    liveSessionManager.sendPcm16Chunk(chunk, length)
                }
            } else {
                consecutiveBargeInFrames = 0
            }
            // Also stream to server when headset is used so server-side VAD can detect barge-in
            if (isHeadsetConnected()) {
                liveSessionManager.sendPcm16Chunk(chunk, length)
            }
            return
        }

        consecutiveBargeInFrames = 0
        if (state == ZoyaState.LISTENING) {
            _audioLevelFlow.value = normalizedLevel
        }
        // Stream 30 ms PCM chunk continuously to Gemini Live WebSocket
        liveSessionManager.sendPcm16Chunk(chunk, length)
    }

    private fun stopMicrophoneOnly() {
        isRecording = false
        val threadRef = micThread
        micThread = null
        runCatching { audioRecord?.stop() }
        if (threadRef != null && threadRef != Thread.currentThread()) {
            runCatching {
                threadRef.interrupt()
                threadRef.join(150L)
            }
        }
        runCatching { noiseSuppressor?.release() }
        runCatching { echoCanceler?.release() }
        runCatching { gainControl?.release() }
        noiseSuppressor = null
        echoCanceler = null
        gainControl = null
        runCatching { audioRecord?.release() }
        audioRecord = null
    }

    // =========================================================================
    // Service Lifecycle, Sleep/Wake-Word & Notification Controls
    // =========================================================================

    fun promoteToMediaProjectionForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                startForeground(
                    FOREGROUND_NOTIFICATION_ID,
                    createNotification(),
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } catch (e: Exception) {
                Log.w("ZoyaService", "MediaProjection foreground promotion warning: ${e.message}")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ZoyaLicenseController.isAiCurrentlyAllowed()) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP_ZOYA -> {
                wasStoppedByUser = true
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_ZOYA,
            ACTION_START_SLEEP_MODE -> {
                wasStoppedByUser = false
                hasStartedInitialMode = true
                pauseZoyaInBackground()
                return START_STICKY
            }
            ACTION_RESUME_ZOYA -> {
                wasStoppedByUser = false
                hasStartedInitialMode = true
                resumeZoyaInBackground()
                return START_STICKY
            }
            else -> {
                wasStoppedByUser = false
                if (!hasStartedInitialMode) {
                    hasStartedInitialMode = true
                    isPausedByUser = false
                    _isPausedFlow.value = false
                    ZoyaOverlayManager.onSleepModeChanged(this, isSleeping = false)
                    requestVoiceAudioFocus()
                    if (!isRecording) {
                        startMicrophoneCaptureLoop()
                    }
                    if (::liveSessionManager.isInitialized) {
                        liveSessionManager.startSession()
                    }
                    updateForegroundNotification()
                } else if (isPausedByUser) {
                    resumeZoyaInBackground()
                } else if (currentState == ZoyaState.IDLE && ::liveSessionManager.isInitialized) {
                    if (!isRecording) {
                        startMicrophoneCaptureLoop()
                    }
                    liveSessionManager.startSession()
                }
            }
        }
        return START_STICKY
    }

    private fun triggerWakeHapticFeedback() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(45L)
                }
            }
        } catch (_: Exception) {}
    }

    fun onSleepWakeWordPreferenceChanged(enabled: Boolean) {
        if (isPausedByUser) {
            serviceHandler.removeCallbacks(startWakeWordRunnable)
            if (enabled) {
                serviceHandler.postDelayed(startWakeWordRunnable, 180L)
            } else {
                wakeWordEngine?.stopListening()
            }
            updateForegroundNotification()
        }
    }

    private fun playWakeUpChime() {
        playChimeTone(
            threadName = "ZoyaWakeChime",
            firstFreqHz = 784.0,
            secondFreqHz = 1046.5,
            durationSec = 0.175f,
            splitRatio = 0.44f,
            attackSec = 0.008,
            decayRate = 3.6,
            harmonicMix = 0.22,
            amplitude = 13500.0
        )
    }

    private fun playSleepChime() {
        playChimeTone(
            threadName = "ZoyaSleepChime",
            firstFreqHz = 1046.5,
            secondFreqHz = 784.0,
            durationSec = 0.165f,
            splitRatio = 0.46f,
            attackSec = 0.010,
            decayRate = 3.8,
            harmonicMix = 0.15,
            amplitude = 11000.0
        )
    }

    private fun playChimeTone(
        threadName: String,
        firstFreqHz: Double,
        secondFreqHz: Double,
        durationSec: Float,
        splitRatio: Float,
        attackSec: Double,
        decayRate: Double,
        harmonicMix: Double,
        amplitude: Double
    ) {
        thread(start = true, name = threadName) {
            var track: AudioTrack? = null
            try {
                val chimeRate = 24000
                val totalSamples = (chimeRate * durationSec).toInt().coerceAtLeast(1)
                val pcm = ShortArray(totalSamples)
                val noteSplit = (totalSamples * splitRatio).toInt()
                val twoPi = 2.0 * kotlin.math.PI

                for (i in 0 until totalSamples) {
                    val isFirst = i < noteSplit
                    val localIdx = if (isFirst) i else (i - noteSplit)
                    val localLen = if (isFirst) noteSplit else (totalSamples - noteSplit)
                    val progress = localIdx.toDouble() / localLen.coerceAtLeast(1)

                    val attack = (localIdx / (chimeRate * attackSec)).coerceAtMost(1.0)
                    val decay = kotlin.math.exp(-progress * decayRate)
                    val env = attack * decay

                    val baseFreq = if (isFirst) firstFreqHz else secondFreqHz
                    val t = i.toDouble() / chimeRate
                    val wave = kotlin.math.sin(twoPi * baseFreq * t) * (1.0 - harmonicMix) +
                        kotlin.math.sin(twoPi * (baseFreq * 2.0) * t) * harmonicMix
                    pcm[i] = (wave * env * amplitude).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(chimeRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep((durationSec * 1000L).toLong() + 30L)
            } catch (_: Exception) {
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
            }
        }
    }

    fun scheduleSleepAfterGoodbye(hideOrbImmediately: Boolean = true, maxWaitMs: Long = 4600L) {
        if (isPausedByUser) {
            ZoyaOverlayManager.onSleepModeChanged(this, isSleeping = true)
            return
        }
        ZoyaWakeWordEngine.setEnabled(this, true)
        pendingSleepAfterSpeech = true
        sawSpeakingForPendingSleep = (currentState == ZoyaState.SPEAKING)
        if (hideOrbImmediately) {
            ZoyaOverlayManager.hide()
        }
        serviceHandler.removeCallbacks(enterSleepAfterGoodbyeRunnable)
        serviceHandler.postDelayed(enterSleepAfterGoodbyeRunnable, maxWaitMs)
    }

    fun pauseZoyaInBackground() {
        val hadActiveMic = isRecording || audioRecord != null
        pendingSleepAfterSpeech = false
        sawSpeakingForPendingSleep = false
        serviceHandler.removeCallbacks(enterSleepAfterGoodbyeRunnable)
        serviceHandler.removeCallbacks(startLiveAudioAfterWakeRunnable)
        serviceHandler.removeCallbacks(startWakeWordRunnable)
        isPausedByUser = true
        _isPausedFlow.value = true
        _audioLevelFlow.value = 0f
        ZoyaOverlayManager.onSleepModeChanged(this, isSleeping = true)
        if (hadActiveMic) {
            stopMicrophoneOnly()
        }
        flushAudioOutputImmediately()
        if (::liveSessionManager.isInitialized) {
            liveSessionManager.stopSession()
        }
        abandonVoiceAudioFocus()
        updateForegroundNotification()
        if (ZoyaWakeWordEngine.isEnabled(this)) {
            val delayMs = if (hadActiveMic) 260L else 100L
            serviceHandler.postDelayed(startWakeWordRunnable, delayMs)
        }
    }

    fun resumeZoyaInBackground(fromWakeWord: Boolean = false) {
        if (!ZoyaLicenseController.isAiCurrentlyAllowed()) {
            stopSelf()
            return
        }
        pendingSleepAfterSpeech = false
        sawSpeakingForPendingSleep = false
        serviceHandler.removeCallbacks(enterSleepAfterGoodbyeRunnable)
        if (!isPausedByUser && isRecording && currentState != ZoyaState.IDLE) return
        serviceHandler.removeCallbacks(startWakeWordRunnable)
        serviceHandler.removeCallbacks(startLiveAudioAfterWakeRunnable)
        val wasSleeping = isPausedByUser
        val wasWakeListening = ZoyaWakeWordEngine.isListeningFlow.value
        wakeWordEngine?.stopListeningSync()
        isPausedByUser = false
        _isPausedFlow.value = false
        updateForegroundNotification()
        if (wasSleeping || fromWakeWord || wasWakeListening) {
            playWakeUpChime()
            serviceHandler.postDelayed(startLiveAudioAfterWakeRunnable, 160L)
        } else {
            startLiveAudioAfterWakeRunnable.run()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun sendTextMessage(text: String) {
        if (!ZoyaLicenseController.isAiCurrentlyAllowed()) {
            stopSelf()
            return
        }
        if (::liveSessionManager.isInitialized) {
            if (isPausedByUser) {
                resumeZoyaInBackground()
            }
            liveSessionManager.sendTextMessage(text)
        }
    }

    fun sendVisionFrame(jpegBytes: ByteArray) {
        if (!ZoyaLicenseController.isAiCurrentlyAllowed()) return
        if (::liveSessionManager.isInitialized) {
            liveSessionManager.sendVideoFrame(jpegBytes)
        }
    }

    fun reconnectSession() {
        if (!ZoyaLicenseController.isAiCurrentlyAllowed()) {
            stopSelf()
            return
        }
        if (::liveSessionManager.isInitialized) {
            if (isPausedByUser) {
                resumeZoyaInBackground()
            } else {
                if (!isRecording) {
                    startMicrophoneCaptureLoop()
                }
                liveSessionManager.startSession()
            }
        }
    }

    fun refreshSession() {
        if (::liveSessionManager.isInitialized && !isPausedByUser) {
            liveSessionManager.restartSessionWithUpdatedSettings()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceHandler.removeCallbacksAndMessages(null)
        wakeWordEngine?.destroy()
        wakeWordEngine = null
        activeService = null
        ZoyaSmartFeaturesManager.unregisterBatteryMonitor(this)
        com.example.features.ZoyaTouchGuardManager.unregisterSystemReceiver(this)
        com.example.features.ZoyaIntruderSelfieManager.unregisterSystemReceiver(this)
        com.example.features.ZoyaReelsAutoScrollManager.stopAutoScrollLoop()
        ZoyaScreenShareManager.stopScreenShare(notifyAi = false)
        ZoyaOverlayManager.setServiceActive(this, false)
        isPausedByUser = false
        _isPausedFlow.value = false
        isAudioPlaybackActive = false
        isWritingAudio = false
        lastPlaybackActivityMs = 0L
        totalPlaybackFramesWritten.set(0L)
        currentState = ZoyaState.IDLE
        _stateFlow.value = ZoyaState.IDLE
        _audioLevelFlow.value = 0f
        ZoyaOverlayManager.updateState(ZoyaState.IDLE)
        onStateChange?.invoke(currentState)
        audioOutputQueue.clear()
        stopMicrophoneOnly()
        val outThread = playbackThread
        playbackThread = null
        if (outThread != null) {
            runCatching {
                outThread.interrupt()
                outThread.join(150L)
            }
        }
        abandonVoiceAudioFocus()
        synchronized(audioTrackLock) {
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.flush() }
            runCatching { audioTrack?.stop() }
            runCatching { audioTrack?.release() }
            audioTrack = null
        }
        runCatching {
            if (::liveSessionManager.isInitialized) {
                liveSessionManager.destroy()
            }
        }
        job.cancel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                "ZOYA_CHANNEL",
                "Zoya Assistant Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(serviceChannel)
        }
    }

    private fun updateForegroundNotification() {
        try {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            manager.notify(FOREGROUND_NOTIFICATION_ID, createNotification())
        } catch (_: Exception) {}
    }

    private fun createNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleActionIntent = Intent(this, ZoyaForegroundService::class.java).apply {
            action = if (isPausedByUser) ACTION_RESUME_ZOYA else ACTION_PAUSE_ZOYA
        }
        val togglePendingIntent = PendingIntent.getService(
            this,
            if (isPausedByUser) 101 else 102,
            toggleActionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, ZoyaForegroundService::class.java).apply {
            action = ACTION_STOP_ZOYA
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            103,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val assistantName = getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
            .getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
        val wakeWordEnabled = ZoyaWakeWordEngine.isEnabled(this)
        val title = assistantName
        val subtitle = if (isPausedByUser) {
            if (wakeWordEnabled) {
                "$assistantName ghumacche \uD83D\uDE34 — 'Hey $assistantName', 'Hey Zoya' ba 'Hey Arohi' bole jagao"
            } else {
                "$assistantName ghumacche \uD83D\uDE34 — Chalu korte niche 'Chalu koro' tap koro"
            }
        } else {
            when (currentState) {
                ZoyaState.LISTENING -> "$assistantName jege ache • Listening... (Ghumate 'Ghumao' tap koro)"
                ZoyaState.THINKING -> "$assistantName jege ache • Thinking..."
                ZoyaState.SPEAKING -> "$assistantName jege ache • Speaking..."
                ZoyaState.IDLE -> "$assistantName jege ache • Connecting..."
            }
        }

        val builder = NotificationCompat.Builder(this, "ZOYA_CHANNEL")
            .setContentTitle(title)
            .setContentText(subtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(subtitle))
            .setSmallIcon(R.drawable.ic_notif_mic)
            .setColor(0xFF4F74A6.toInt())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppPendingIntent)

        if (isPausedByUser) {
            builder.addAction(0, "Chalu koro", togglePendingIntent)
        } else {
            builder.addAction(0, "Ghumao", togglePendingIntent)
            builder.addAction(0, "Bondho koro", stopPendingIntent)
        }

        return builder.build()
    }
}
