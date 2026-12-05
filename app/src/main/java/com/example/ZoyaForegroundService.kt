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
import android.os.SystemClock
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

data class LatencyDebugMetrics(
    val lastLatencyMs: Long? = null,
    val lastPostVadMs: Long? = null,
    val isMeasuring: Boolean = false,
    val isSessionWarm: Boolean = false
)

/**
 * Real-time Gemini Live Native Audio Foreground Service:
 * - Captures microphone audio via AudioRecord at 16 kHz, 16-bit PCM mono in 20 ms (320-sample) chunks
 *   using the smallest safe hardware buffer size.
 * - Streams 20 ms chunks continuously over a single persistent Gemini Live WebSocket without buffering or batching.
 * - Plays 24 kHz, 16-bit PCM mono response audio via AudioTrack in MODE_STREAM with PERFORMANCE_MODE_LOW_LATENCY
 *   and the smallest safe buffer size, starting immediately on the first received chunk.
 * - Warms up the Live API WebSocket connection at app start and keeps it open between turns.
 * - Measures and logs exact turn latency (end of user speech -> first audio chunk played).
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

    // 16 kHz, 16-bit PCM mono input — 20 ms chunks (320 samples = 640 bytes)
    private val inputSampleRate = 16000
    private val captureChunkSamples = 320 // 20 ms @ 16 kHz
    private val inChannelConfig = AudioFormat.CHANNEL_IN_MONO
    private val pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
    private val silentChunk20ms = ShortArray(captureChunkSamples)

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

    // Latency measurement state (End of user speech -> First audio chunk played)
    private var ambientNoiseFloorRms = 80.0
    private var consecutiveSpeechOnsetFrames = 0

    @Volatile
    private var userSpeechInProgress = false

    @Volatile
    private var awaitingFirstAudioChunk = false

    @Volatile
    private var lastUserVoiceElapsedMs = 0L

    @Volatile
    private var speechEndedElapsedMs = 0L

    @Volatile
    private var vadSilenceConfirmedElapsedMs = 0L

    @Volatile
    private var isPausedByUser = false

    @Volatile
    private var hasStartedInitialMode = false

    @Volatile
    private var pendingSleepAfterSpeech = false

    @Volatile
    private var sawSpeakingForPendingSleep = false

    private val serviceHandler = Handler(Looper.getMainLooper())

    private val enterSleepAfterGoodbyeRunnable = Runnable {
        if (pendingSleepAfterSpeech && !isPausedByUser) {
            pendingSleepAfterSpeech = false
            sawSpeakingForPendingSleep = false
            playSleepChime()
            pauseZoyaInBackground()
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
        private const val LATENCY_TAG = "ZoyaLatency"
        const val ACTION_WARMUP_SESSION = "com.example.action.WARMUP_SESSION"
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

        private val _latencyMetricsFlow = MutableStateFlow(LatencyDebugMetrics())
        val latencyMetricsFlow: StateFlow<LatencyDebugMetrics> = _latencyMetricsFlow.asStateFlow()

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
        if (::liveSessionManager.isInitialized && liveSessionManager.isServerTurnStreaming() && elapsedSinceWrite < 250L) {
            return true
        }
        return elapsedSinceWrite < 45L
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
                isAudioPlaybackBusy = { isAudioPlaybackBusy() },
                onUserSpeechTranscribed = {
                    val nowElapsed = SystemClock.elapsedRealtime()
                    if (!awaitingFirstAudioChunk || lastUserVoiceElapsedMs == 0L) {
                        lastUserVoiceElapsedMs = nowElapsed
                        awaitingFirstAudioChunk = true
                    }
                }
            )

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
                liveSessionManager.isSessionReady.collect { ready ->
                    _latencyMetricsFlow.value = _latencyMetricsFlow.value.copy(isSessionWarm = ready)
                }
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

            // Warm up the Live API WebSocket connection immediately when the service is created
            liveSessionManager.warmUpSession()
        } catch (e: Exception) {
            Log.e("ZoyaService", "Error in onCreate", e)
        }
    }

    // =========================================================================
    // 24 kHz 16-bit PCM Mono Low-Latency Streaming AudioTrack Output
    // =========================================================================

    private fun buildLowLatencyAudioTrack(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(outputSampleRate, outChannelConfig, pcmEncoding)
        // Use the smallest safe buffer size for 24 kHz PCM16 (~40 ms = 1920 bytes floor)
        val smallBuf = if (minBuf > 0) maxOf(minBuf, 1920) else 2400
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
            track.setVolume(1.0f)
            track.play()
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
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            var hadOutputChunks = false

            while (isAudioPlaybackActive && !Thread.currentThread().isInterrupted) {
                try {
                    val chunk = if (hadOutputChunks) {
                        audioOutputQueue.poll(15, TimeUnit.MILLISECONDS)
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
                                recordFirstAudioChunkPlayedLatency(chunk.size)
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

    private fun recordFirstAudioChunkPlayedLatency(chunkBytes: Int) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val refEndMs = when {
            speechEndedElapsedMs > 0L -> speechEndedElapsedMs
            lastUserVoiceElapsedMs > 0L -> lastUserVoiceElapsedMs
            else -> 0L
        }
        if (refEndMs > 0L && (awaitingFirstAudioChunk || (nowElapsed - refEndMs) in 1L..15_000L)) {
            val endOfSpeechToFirstAudioMs = (nowElapsed - refEndMs).coerceAtLeast(1L)
            val postVadMs = if (vadSilenceConfirmedElapsedMs > 0L && nowElapsed >= vadSilenceConfirmedElapsedMs) {
                (nowElapsed - vadSilenceConfirmedElapsedMs).coerceAtLeast(1L)
            } else {
                endOfSpeechToFirstAudioMs
            }
            awaitingFirstAudioChunk = false
            userSpeechInProgress = false
            speechEndedElapsedMs = 0L
            vadSilenceConfirmedElapsedMs = 0L

            _latencyMetricsFlow.value = LatencyDebugMetrics(
                lastLatencyMs = endOfSpeechToFirstAudioMs,
                lastPostVadMs = postVadMs,
                isMeasuring = false,
                isSessionWarm = ::liveSessionManager.isInitialized && liveSessionManager.isConnectionWarmAndReady()
            )
            Log.i(
                LATENCY_TAG,
                "End-of-speech -> first audio chunk played: ${endOfSpeechToFirstAudioMs} ms " +
                    "(post-VAD: ${postVadMs} ms, firstChunk=${chunkBytes}B)"
            )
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
                    runCatching { track.play() }
                    playbackHeadOffset.set(track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                }
            }
        }
    }

    // =========================================================================
    // 16 kHz 16-bit PCM Mono Microphone Capture (20 ms / 320-sample chunks)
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
                // Smallest safe buffer size for AudioRecord (minBuf, floor 2x 20ms chunk = 1280 bytes)
                val bufferBytes = if (minBuf > 0) maxOf(minBuf, captureChunkSamples * 2) else 1280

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
                    val chunkBuffer = ShortArray(captureChunkSamples) // 20 ms @ 16 kHz = 320 samples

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
                                Thread.sleep(10L)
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

        if (com.example.features.ZoyaRemoteBluetoothLightManager.clapWhistleEnabledFlow.value) {
            com.example.features.ZoyaRemoteBluetoothLightManager.processMicFrameForClapAndWhistle(
                context = this,
                buffer = chunk,
                length = length,
                isSpeakingOrBusy = speakingOrPlaying
            )
        }

        var sumSq = 0.0
        for (i in 0 until length) {
            val s = chunk[i].toDouble()
            sumSq += s * s
        }
        val rms = sqrt(sumSq / length.coerceAtLeast(1))
        val normalizedLevel = ((ln(1.0 + rms / 100.0) / ln(1.0 + 5500.0 / 100.0)).toFloat()).coerceIn(0f, 1f)
        val nowElapsed = SystemClock.elapsedRealtime()

        if (speakingOrPlaying) {
            // Instant local barge-in detection: 2 consecutive 20ms frames (40ms) of user speech stops playback
            val bargeInThreshold = if (isHeadsetConnected()) 550.0 else 2400.0
            if (rms >= bargeInThreshold) {
                consecutiveBargeInFrames++
                if (consecutiveBargeInFrames >= 2) {
                    consecutiveBargeInFrames = 0
                    flushAudioOutputImmediately()
                    liveSessionManager.interruptCurrentPlayback()
                    userSpeechInProgress = true
                    awaitingFirstAudioChunk = true
                    lastUserVoiceElapsedMs = nowElapsed
                    speechEndedElapsedMs = 0L
                    vadSilenceConfirmedElapsedMs = 0L
                    _audioLevelFlow.value = normalizedLevel
                    liveSessionManager.sendPcm16Chunk(chunk, length)
                    return
                }
            } else {
                consecutiveBargeInFrames = 0
            }
            // Keep streaming 20ms chunks continuously so server VAD clock never stalls
            if (isHeadsetConnected()) {
                liveSessionManager.sendPcm16Chunk(chunk, length)
            } else {
                liveSessionManager.sendPcm16Chunk(silentChunk20ms, captureChunkSamples)
            }
            return
        }

        consecutiveBargeInFrames = 0

        // Sensitive start-of-speech and 350ms end-of-speech timing tracking
        val startThreshold = maxOf(155.0, ambientNoiseFloorRms * 2.05)
        val holdThreshold = maxOf(115.0, ambientNoiseFloorRms * 1.50)
        val isVoiceFrame = if (userSpeechInProgress) rms >= holdThreshold else rms >= startThreshold

        if (isVoiceFrame) {
            consecutiveSpeechOnsetFrames++
            if (userSpeechInProgress || consecutiveSpeechOnsetFrames >= 1) {
                if (!userSpeechInProgress) {
                    userSpeechInProgress = true
                    awaitingFirstAudioChunk = true
                    speechEndedElapsedMs = 0L
                    vadSilenceConfirmedElapsedMs = 0L
                    _latencyMetricsFlow.value = _latencyMetricsFlow.value.copy(isMeasuring = false)
                }
                lastUserVoiceElapsedMs = nowElapsed
            }
        } else {
            consecutiveSpeechOnsetFrames = 0
            if (!userSpeechInProgress) {
                if (rms < ambientNoiseFloorRms) {
                    ambientNoiseFloorRms = (ambientNoiseFloorRms * 0.88 + rms * 0.12).coerceIn(45.0, 320.0)
                } else if (rms < startThreshold) {
                    ambientNoiseFloorRms = (ambientNoiseFloorRms * 0.985 + rms * 0.015).coerceIn(45.0, 320.0)
                }
            } else {
                val silenceElapsedMs = nowElapsed - lastUserVoiceElapsedMs
                if (silenceElapsedMs >= LiveSessionManager.VAD_SILENCE_DURATION_MS) {
                    userSpeechInProgress = false
                    speechEndedElapsedMs = lastUserVoiceElapsedMs
                    vadSilenceConfirmedElapsedMs = nowElapsed
                    liveSessionManager.markThinkingIfListening()
                    _latencyMetricsFlow.value = _latencyMetricsFlow.value.copy(isMeasuring = true)
                    Log.i(
                        LATENCY_TAG,
                        "End-of-speech silence reached (${silenceElapsedMs} ms). Waiting for first audio chunk..."
                    )
                }
            }
        }

        if (state == ZoyaState.LISTENING) {
            _audioLevelFlow.value = normalizedLevel
        }

        // Stream 20 ms PCM chunk continuously to Gemini Live WebSocket without buffering or batching.
        // During post-speech silence, send clean digital zeros when rms is below the idle noise floor
        // so server-side VAD detects end-of-speech promptly at 350 ms without room-hiss delay.
        if (!userSpeechInProgress && (nowElapsed - lastUserVoiceElapsedMs) > 100L && rms < holdThreshold) {
            liveSessionManager.sendPcm16Chunk(silentChunk20ms, captureChunkSamples)
        } else {
            liveSessionManager.sendPcm16Chunk(chunk, length)
        }
    }

    private fun stopMicrophoneOnly() {
        isRecording = false
        val threadRef = micThread
        micThread = null
        runCatching { audioRecord?.stop() }
        if (threadRef != null && threadRef != Thread.currentThread()) {
            runCatching {
                threadRef.interrupt()
                threadRef.join(120L)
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
    // Service Lifecycle, Warm-Up & Notification Controls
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
            ACTION_WARMUP_SESSION,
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

    @Suppress("UNUSED_PARAMETER")
    fun onSleepWakeWordPreferenceChanged(enabled: Boolean) {
        updateForegroundNotification()
    }

    private fun playWakeUpChime() {
        playChimeTone(
            threadName = "ZoyaWakeChime",
            firstFreqHz = 784.0,
            secondFreqHz = 1046.5,
            durationSec = 0.14f,
            splitRatio = 0.44f,
            attackSec = 0.006,
            decayRate = 3.8,
            harmonicMix = 0.20,
            amplitude = 12500.0
        )
    }

    private fun playSleepChime() {
        playChimeTone(
            threadName = "ZoyaSleepChime",
            firstFreqHz = 1046.5,
            secondFreqHz = 784.0,
            durationSec = 0.14f,
            splitRatio = 0.46f,
            attackSec = 0.008,
            decayRate = 3.8,
            harmonicMix = 0.15,
            amplitude = 10500.0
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
                Thread.sleep((durationSec * 1000L).toLong() + 25L)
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

    /**
     * Pauses microphone capture while keeping the single Live API WebSocket session open and warm.
     */
    fun pauseZoyaInBackground() {
        val hadActiveMic = isRecording || audioRecord != null
        pendingSleepAfterSpeech = false
        sawSpeakingForPendingSleep = false
        userSpeechInProgress = false
        awaitingFirstAudioChunk = false
        serviceHandler.removeCallbacks(enterSleepAfterGoodbyeRunnable)
        serviceHandler.removeCallbacks(startLiveAudioAfterWakeRunnable)
        isPausedByUser = true
        _isPausedFlow.value = true
        _audioLevelFlow.value = 0f
        ZoyaOverlayManager.onSleepModeChanged(this, isSleeping = true)
        if (hadActiveMic) {
            stopMicrophoneOnly()
        }
        flushAudioOutputImmediately()
        if (::liveSessionManager.isInitialized) {
            // Keep the Live API WebSocket session open and warm; only pause mic streaming
            liveSessionManager.pauseMicKeepSessionWarm()
            liveSessionManager.warmUpSession()
        }
        abandonVoiceAudioFocus()
        updateForegroundNotification()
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
        serviceHandler.removeCallbacks(startLiveAudioAfterWakeRunnable)
        val wasSleeping = isPausedByUser
        isPausedByUser = false
        _isPausedFlow.value = false
        updateForegroundNotification()
        if (wasSleeping || fromWakeWord) {
            playWakeUpChime()
        }
        // Start mic & transition warm Live API session immediately (0 ms delay)
        startLiveAudioAfterWakeRunnable.run()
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
            lastUserVoiceElapsedMs = SystemClock.elapsedRealtime()
            speechEndedElapsedMs = lastUserVoiceElapsedMs
            vadSilenceConfirmedElapsedMs = lastUserVoiceElapsedMs
            awaitingFirstAudioChunk = true
            _latencyMetricsFlow.value = _latencyMetricsFlow.value.copy(isMeasuring = true)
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
        if (::liveSessionManager.isInitialized) {
            liveSessionManager.restartSessionWithUpdatedSettings()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceHandler.removeCallbacksAndMessages(null)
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
        _latencyMetricsFlow.value = LatencyDebugMetrics()
        ZoyaOverlayManager.updateState(ZoyaState.IDLE)
        onStateChange?.invoke(currentState)
        audioOutputQueue.clear()
        stopMicrophoneOnly()
        val outThread = playbackThread
        playbackThread = null
        if (outThread != null) {
            runCatching {
                outThread.interrupt()
                outThread.join(120L)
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
        val title = assistantName
        val subtitle = if (isPausedByUser) {
            "$assistantName Standby (Session Warm) — Tap 'Chalu koro' for instant voice"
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
