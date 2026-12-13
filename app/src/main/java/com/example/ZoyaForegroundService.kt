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
import com.example.live.MicrophoneAudioProcessor
import com.example.live.NoiseFilterProfile
import com.example.live.VoiceConfigManager
import com.example.live.ZoyaState
import com.example.live.ZoyaWakeWordEngine
import com.example.notifications.ZoyaNotificationHelper
import com.example.overlay.ZoyaOverlayManager
import com.example.screenshare.ZoyaScreenShareManager
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Original Zoya Foreground Voice Service:
 * - Silent zero-beep background Wake-Word standby ("Hey Jervis")
 *   integrated with Clap & Whistle Phone Finder when sleeping.
 * - Clean 16 kHz PCM16 capture through MicrophoneAudioProcessor (90Hz HPF, pre-roll ring buffer,
 *   adaptive noise floor, soft AGC, and Anti-Interrupt Shield echo gating).
 * - Smooth 24 kHz PCM16 AudioTrack streaming with turn-start soft fade-in and clean pause/drain.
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
    private var wakeWordEngine: ZoyaWakeWordEngine? = null

    private var micThread: Thread? = null
    private var playbackThread: Thread? = null
    @Volatile
    private var speakingOrbJob: Job? = null

    lateinit var liveSessionManager: LiveSessionManager
    private lateinit var toolEngine: ToolExecutionEngine

    private val micProcessor = MicrophoneAudioProcessor(
        sampleRate = 16000,
        frameSize = 320,
        continuousStreamMode = true
    )

    @Volatile
    private var isRecording = false

    @Volatile
    private var isAudioPlaybackActive = false

    // 16 kHz, 16-bit PCM mono input — 20 ms chunks (320 samples)
    private val inputSampleRate = 16000
    private val captureChunkSamples = 320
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

    @Volatile
    private var estimatedPlaybackEndMs = 0L

    private val totalPlaybackFramesWritten = AtomicLong(0L)
    private val playbackHeadOffset = AtomicLong(0L)
    private var consecutiveBargeInFrames = 0
    private val bargeInPreRoll = ArrayDeque<ShortArray>(8)
    @Volatile
    private var speakingStartedAtMs = 0L

    @Volatile
    private var isPausedByUser = false

    @Volatile
    private var hasStartedInitialMode = false

    @Volatile
    private var pendingSleepAfterSpeech = false

    @Volatile
    private var sawSpeakingForPendingSleep = false

    private val serviceHandler = Handler(Looper.getMainLooper())

    private val startWakeWordRunnable = Runnable {
        if (isPausedByUser && ZoyaWakeWordEngine.isEnabled(this)) {
            wakeWordEngine?.startListening()
        }
    }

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

        private val _connectLatencyMsFlow = MutableStateFlow<Long?>(null)
        val connectLatencyMsFlow: StateFlow<Long?> = _connectLatencyMsFlow.asStateFlow()

        private val _activeLiveModelFlow = MutableStateFlow("gemini-live")
        val activeLiveModelFlow: StateFlow<String> = _activeLiveModelFlow.asStateFlow()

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
            AudioManager.AUDIOFOCUS_LOSS -> {
                flushAudioOutputImmediately()
                if (::liveSessionManager.isInitialized) {
                    liveSessionManager.interruptCurrentPlayback()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // Only interrupt on permanent focus loss; transient duck/focus events from system TTS
                // or notifications should not cut off Zoya mid-sentence.
                flushAudioOutputImmediately()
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

    private fun getRemainingHardwarePlaybackMs(): Long {
        val writtenFrames = totalPlaybackFramesWritten.get()
        val now = System.currentTimeMillis()
        val wallRemainingMs = (estimatedPlaybackEndMs - now).coerceAtLeast(0L)
        if (writtenFrames <= 0L) return wallRemainingMs
        val headFrames = synchronized(audioTrackLock) {
            val t = audioTrack
            if (t != null && t.state == AudioTrack.STATE_INITIALIZED && t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                ((t.playbackHeadPosition.toLong() and 0xFFFFFFFFL) - playbackHeadOffset.get()).coerceAtLeast(0L)
            } else {
                writtenFrames
            }
        }
        val remainingFrames = (writtenFrames - headFrames).coerceAtLeast(0L)
        val hwRemainingMs = (remainingFrames * 1000L) / outputSampleRate
        return maxOf(hwRemainingMs, wallRemainingMs)
    }

    private fun isAudioPlaybackBusy(): Boolean {
        if (isWritingAudio || audioOutputQueue.isNotEmpty()) return true
        val now = System.currentTimeMillis()
        val elapsedSinceWrite = if (lastPlaybackActivityMs > 0L) now - lastPlaybackActivityMs else Long.MAX_VALUE
        // While Gemini Live is actively streaming a model turn, never treat brief network jitter as playback finished
        if (::liveSessionManager.isInitialized && liveSessionManager.isServerTurnStreaming() && elapsedSinceWrite < 1100L) {
            return true
        }
        if (getRemainingHardwarePlaybackMs() > 0L) {
            return true
        }
        val elapsedSinceEnd = if (estimatedPlaybackEndMs > 0L) now - estimatedPlaybackEndMs else elapsedSinceWrite
        val postEchoTailMs = if (isHeadsetConnected()) 35L else 90L
        return elapsedSinceEnd < postEchoTailMs
    }

    private fun triggerWakeHapticFeedback() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createWaveform(longArrayOf(0L, 45L, 55L, 40L), -1)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(longArrayOf(0L, 45L, 55L, 40L), -1)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            activeService = this
            audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            syncNoiseFilterProfile()
            ZoyaOverlayManager.setServiceActive(this, true)
            com.example.features.ZoyaRemoteBluetoothLightManager.syncPreferences(this)
            com.example.features.ZoyaTouchGuardManager.registerSystemReceiver(this)
            com.example.features.ZoyaIntruderSelfieManager.registerSystemReceiver(this)
            com.example.features.ZoyaReelsAutoScrollManager.syncPreferences(this)
            com.example.features.ZoyaAutoReplyManager.syncPreferences(this)
            toolEngine = ToolExecutionEngine(this)

            wakeWordEngine = ZoyaWakeWordEngine(this) { matchedPhrase ->
                Log.i("ZoyaService", "Wake phrase triggered: $matchedPhrase")
                triggerWakeHapticFeedback()
                resumeZoyaInBackground(fromWakeWord = true)
            }

            liveSessionManager = LiveSessionManager(
                context = this,
                toolEngine = toolEngine,
                onAudioOut = { pcmBytes -> enqueueResponseAudio(pcmBytes) },
                onInterrupt = { flushAudioOutputImmediately() },
                isAudioPlaybackBusy = { isAudioPlaybackBusy() }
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
                liveSessionManager.zoyaState.collect { state ->
                    val prevState = currentState
                    currentState = state
                    _stateFlow.value = state
                    if (state == ZoyaState.SPEAKING) {
                        if (prevState != ZoyaState.SPEAKING) {
                            speakingStartedAtMs = System.currentTimeMillis()
                        }
                        if (speakingOrbJob?.isActive != true) {
                            speakingOrbJob = scope.launch {
                                var step = 0
                                while (isActive && currentState == ZoyaState.SPEAKING) {
                                    if (!isWritingAudio) {
                                        val level = (0.34f + 0.24f * sin(step * 0.60)).toFloat().coerceIn(0.16f, 0.72f)
                                        _audioLevelFlow.value = level
                                    }
                                    step++
                                    delay(75L)
                                }
                            }
                        }
                    } else {
                        speakingOrbJob?.cancel()
                        speakingOrbJob = null
                        if (state == ZoyaState.IDLE || prevState == ZoyaState.SPEAKING) {
                            _audioLevelFlow.value = 0f
                        }
                    }
                    if (prevState == ZoyaState.SPEAKING && state == ZoyaState.LISTENING) {
                        micProcessor.softResetGateOnly(clearPreRoll = true)
                    }
                    if (pendingSleepAfterSpeech) {
                        if (state == ZoyaState.SPEAKING) {
                            sawSpeakingForPendingSleep = true
                        } else if (sawSpeakingForPendingSleep && prevState == ZoyaState.SPEAKING && state == ZoyaState.LISTENING) {
                            serviceHandler.removeCallbacks(enterSleepAfterGoodbyeRunnable)
                            serviceHandler.postDelayed(enterSleepAfterGoodbyeRunnable, 240L)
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

            scope.launch {
                liveSessionManager.lastConnectLatencyMs.collect { latencyMs ->
                    _connectLatencyMsFlow.value = latencyMs
                }
            }

            scope.launch {
                liveSessionManager.activeLiveModel.collect { modelId ->
                    _activeLiveModelFlow.value = modelId
                }
            }

            initStreamingAudioTrack()
            ZoyaSmartFeaturesManager.registerBatteryMonitor(this)
        } catch (e: Exception) {
            Log.e("ZoyaService", "Error in onCreate", e)
        }
    }

    // =========================================================================
    // 24 kHz 16-bit PCM Mono Streaming AudioTrack Output
    // =========================================================================

    private fun buildLowLatencyAudioTrack(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(outputSampleRate, outChannelConfig, pcmEncoding)
        val safeBuf = if (minBuf > 0) {
            maxOf(minBuf, 4800)
        } else {
            4800
        }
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
            .setBufferSizeInBytes(safeBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val track = builder.build()
        return if (track.state == AudioTrack.STATE_INITIALIZED) {
            track.setVolume(1.0f)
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
            estimatedPlaybackEndMs = 0L
        }
        isAudioPlaybackActive = true
        playbackThread = thread(start = true, name = "ZoyaAudioOut") {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            var hadOutputChunks = false

            while (isAudioPlaybackActive && !Thread.currentThread().isInterrupted) {
                try {
                    val chunk = if (hadOutputChunks) {
                        audioOutputQueue.poll(25, TimeUnit.MILLISECONDS)
                    } else {
                        audioOutputQueue.take()
                    }

                    if (chunk != null) {
                        val isFirstChunkOfTurn = !hadOutputChunks && totalPlaybackFramesWritten.get() == 0L
                        val boostForSpeaker = !isHeadsetConnected()
                        val outBytes = if (isFirstChunkOfTurn || boostForSpeaker) {
                            chunk.copyOf().also { buf ->
                                if (boostForSpeaker) {
                                    AudioPcmUtils.applySoftSpeakerBoost(buf, gain = 1.15f)
                                }
                                if (isFirstChunkOfTurn) {
                                    AudioPcmUtils.applyTurnStartSoftFadeIn(buf, outputSampleRate)
                                }
                            }
                        } else {
                            chunk
                        }
                        hadOutputChunks = true
                        isWritingAudio = true
                        val nowBeforeWrite = System.currentTimeMillis()
                        lastPlaybackActivityMs = nowBeforeWrite
                        val chunkDurationMs = ((outBytes.size.toLong() * 1000L) / (outputSampleRate * 2)).coerceAtLeast(10L)
                        estimatedPlaybackEndMs = maxOf(nowBeforeWrite, estimatedPlaybackEndMs) + chunkDurationMs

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
                            _audioLevelFlow.value = AudioPcmUtils.computePcm16BytesLevel(outBytes)
                            var written = track.write(outBytes, 0, outBytes.size, AudioTrack.WRITE_BLOCKING)
                            if (written < 0) {
                                Log.w("ZoyaService", "AudioTrack write error=$written; rebuilding track")
                                val rebuilt = synchronized(audioTrackLock) {
                                    runCatching { audioTrack?.release() }
                                    val fresh = buildLowLatencyAudioTrack()
                                    audioTrack = fresh
                                    if (fresh != null) {
                                        playbackHeadOffset.set(fresh.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                                        totalPlaybackFramesWritten.set(0L)
                                        fresh.setVolume(1.0f)
                                        fresh.play()
                                    }
                                    fresh
                                }
                                if (rebuilt != null && rebuilt.state == AudioTrack.STATE_INITIALIZED) {
                                    written = rebuilt.write(outBytes, 0, outBytes.size, AudioTrack.WRITE_BLOCKING)
                                }
                            }
                            if (written > 0) {
                                totalPlaybackFramesWritten.addAndGet((written / 2).toLong())
                            }
                        }

                        lastPlaybackActivityMs = System.currentTimeMillis()
                        isWritingAudio = false
                    } else if (hadOutputChunks && !isWritingAudio && audioOutputQueue.isEmpty() && !isAudioPlaybackBusy()) {
                        totalPlaybackFramesWritten.set(0L)
                        estimatedPlaybackEndMs = 0L
                        _audioLevelFlow.value = 0f
                        hadOutputChunks = false
                        synchronized(audioTrackLock) {
                            audioTrack?.let { t ->
                                if (t.state == AudioTrack.STATE_INITIALIZED && t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                                    runCatching { t.pause() }
                                }
                            }
                        }
                        micProcessor.softResetGateOnly(clearPreRoll = true)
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
        val now = System.currentTimeMillis()
        lastPlaybackActivityMs = now
        audioOutputQueue.offer(pcmBytes)
    }

    private fun flushAudioOutputImmediately() {
        audioOutputQueue.clear()
        isWritingAudio = false
        lastPlaybackActivityMs = 0L
        estimatedPlaybackEndMs = 0L
        totalPlaybackFramesWritten.set(0L)
        consecutiveBargeInFrames = 0
        bargeInPreRoll.clear()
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
        micProcessor.softResetGateOnly(clearPreRoll = true)
    }

    // =========================================================================
    // 16 kHz 16-bit PCM Mono Microphone Capture + Continuous Gemini Live Stream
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
                syncNoiseFilterProfile()
                micProcessor.reset()
                val minBuf = AudioRecord.getMinBufferSize(inputSampleRate, inChannelConfig, pcmEncoding)
                val bufferBytes = if (minBuf > 0) maxOf(minBuf, captureChunkSamples * 6) else 2560

                val ctx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    createAttributionContext("zoya_audio")
                } else {
                    this
                }

                // Use VOICE_COMMUNICATION with hardware AcousticEchoCanceler, NoiseSuppressor & AutomaticGainControl
                // so loudspeaker output never leaks into the 16kHz mono PCM microphone stream
                audioRecord = buildAudioRecordInstance(ctx, MediaRecorder.AudioSource.VOICE_COMMUNICATION, bufferBytes)
                    ?: buildAudioRecordInstance(ctx, MediaRecorder.AudioSource.VOICE_RECOGNITION, bufferBytes)
                    ?: buildAudioRecordInstance(ctx, MediaRecorder.AudioSource.MIC, bufferBytes)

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
                    val chunkBuffer = ShortArray(captureChunkSamples)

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
            val builder = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(inputSampleRate)
                        .setChannelMask(inChannelConfig)
                        .setEncoding(pcmEncoding)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setContext(ctx)
            }
            val record = builder.build()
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
        val speakingOrPlaying = state == ZoyaState.SPEAKING ||
            isAudioPlaybackBusy() ||
            liveSessionManager.isServerTurnStreaming()

        if (com.example.features.ZoyaRemoteBluetoothLightManager.clapWhistleEnabledFlow.value) {
            com.example.features.ZoyaRemoteBluetoothLightManager.processMicFrameForClapAndWhistle(
                context = this,
                buffer = chunk,
                length = length,
                isSpeakingOrBusy = speakingOrPlaying
            )
        }

        if (speakingOrPlaying) {
            var sumSq = 0.0
            var zeroCrossings = 0
            var prevSign = 0
            for (i in 0 until length) {
                val sample = chunk[i]
                val s = sample.toDouble()
                sumSq += s * s
                val sign = if (sample >= 0) 1 else -1
                if (prevSign != 0 && sign != prevSign) zeroCrossings++
                prevSign = sign
            }
            val rms = sqrt(sumSq / length.coerceAtLeast(1))
            val zcrRatio = zeroCrossings.toDouble() / length.coerceAtLeast(1)
            val isHumanSpeechBand = zcrRatio in 0.015..0.46
            val headset = isHeadsetConnected()
            val hasAec = echoCanceler?.enabled == true
            val antiInterruptShield = VoiceConfigManager.isAntiInterruptShieldEnabled(this)
            val withinInitialEchoGrace = !headset &&
                speakingStartedAtMs > 0L &&
                (System.currentTimeMillis() - speakingStartedAtMs) < 280L
            val noiseProfile = micProcessor.getNoiseProfile()
            val requiredFrames = when {
                headset -> 2
                withinInitialEchoGrace -> 5
                noiseProfile == NoiseFilterProfile.STREET_OUTDOOR -> 4
                antiInterruptShield -> 3
                else -> 2
            }
            val rawBaseThreshold = when {
                headset -> 360.0
                antiInterruptShield && hasAec -> 1050.0
                antiInterruptShield -> 1450.0
                hasAec -> 850.0
                else -> 1150.0
            }
            val baseThreshold = if (headset) {
                rawBaseThreshold
            } else {
                rawBaseThreshold * noiseProfile.bargeInScale
            }
            val bargeInThreshold = if (withinInitialEchoGrace) maxOf(baseThreshold, 2400.0) else baseThreshold

            if (bargeInPreRoll.size >= 6) {
                bargeInPreRoll.removeFirst()
            }
            bargeInPreRoll.addLast(chunk.copyOf(length))

            if (isHumanSpeechBand && rms >= bargeInThreshold) {
                consecutiveBargeInFrames++
                if (consecutiveBargeInFrames >= requiredFrames) {
                    consecutiveBargeInFrames = 0
                    val capturedPreRoll = bargeInPreRoll.toList()
                    bargeInPreRoll.clear()
                    flushAudioOutputImmediately()
                    liveSessionManager.interruptCurrentPlayback()
                    micProcessor.softResetGateOnly(clearPreRoll = false)
                    var peakLevel = 0.28f
                    for (preFrame in capturedPreRoll) {
                        val out = micProcessor.process(preFrame, preFrame.size)
                        if (out.normalizedLevel > peakLevel) peakLevel = out.normalizedLevel
                        for (frame in out.framesToSend) {
                            liveSessionManager.sendPcm16Chunk(frame, frame.size)
                        }
                    }
                    _audioLevelFlow.value = peakLevel
                    return
                }
            } else {
                consecutiveBargeInFrames = 0
            }

            // While Zoya is actively speaking over speaker, prevent speaker echo from entering Gemini Live
            if (!headset) {
                micProcessor.softResetGateOnly(clearPreRoll = true)
                return
            }
        }

        consecutiveBargeInFrames = 0
        if (bargeInPreRoll.isNotEmpty()) {
            bargeInPreRoll.clear()
        }
        val out = micProcessor.process(chunk, length)
        _audioLevelFlow.value = out.normalizedLevel
        for (frame in out.framesToSend) {
            liveSessionManager.sendPcm16Chunk(frame, frame.size)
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
                threadRef.join(140L)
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
    // Service Lifecycle, Silent Wake-Word Standby & Notification Controls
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
                    wakeWordEngine?.stopListeningSync()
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

    fun onSleepWakeWordPreferenceChanged(enabled: Boolean) {
        serviceHandler.removeCallbacks(startWakeWordRunnable)
        if (isPausedByUser) {
            if (enabled) {
                serviceHandler.postDelayed(startWakeWordRunnable, 200L)
            } else {
                wakeWordEngine?.stopListeningSync()
            }
        }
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
            serviceHandler.postDelayed(startWakeWordRunnable, if (hadActiveMic) 450L else 120L)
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
        serviceHandler.removeCallbacks(startWakeWordRunnable)
        if (!isPausedByUser && isRecording && currentState != ZoyaState.IDLE) return
        serviceHandler.removeCallbacks(startLiveAudioAfterWakeRunnable)
        val hadWakeEngine = ZoyaWakeWordEngine.isListeningFlow.value
        wakeWordEngine?.stopListeningSync()
        val wasSleeping = isPausedByUser
        isPausedByUser = false
        _isPausedFlow.value = false
        updateForegroundNotification()
        if (wasSleeping || fromWakeWord) {
            playWakeUpChime()
        }
        if (::liveSessionManager.isInitialized) {
            liveSessionManager.warmUpSession()
        }
        if (hadWakeEngine) {
            serviceHandler.postDelayed(startLiveAudioAfterWakeRunnable, 30L)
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
                wakeWordEngine?.stopListeningSync()
                if (!isRecording) {
                    startMicrophoneCaptureLoop()
                }
                liveSessionManager.startSession()
            }
        }
    }

    fun syncNoiseFilterProfile() {
        micProcessor.setNoiseProfile(VoiceConfigManager.getNoiseFilterProfile(this))
    }

    fun refreshSession() {
        syncNoiseFilterProfile()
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
        speakingOrbJob?.cancel()
        speakingOrbJob = null
        currentState = ZoyaState.IDLE
        _stateFlow.value = ZoyaState.IDLE
        _audioLevelFlow.value = 0f
        ZoyaOverlayManager.updateState(ZoyaState.IDLE)
        onStateChange?.invoke(currentState)
        audioOutputQueue.clear()
        runCatching { wakeWordEngine?.destroy() }
        wakeWordEngine = null
        stopMicrophoneOnly()
        val outThread = playbackThread
        playbackThread = null
        if (outThread != null) {
            runCatching {
                outThread.interrupt()
                outThread.join(140L)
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
        val wakeEnabled = ZoyaWakeWordEngine.isEnabled(this)
        val title = assistantName
        val subtitle = if (isPausedByUser) {
            if (wakeEnabled) {
                "$assistantName ghumacche • 'Hey Jervis' bolo"
            } else {
                "$assistantName Sleep Mode • Jagate 'Chalu koro' tap koro"
            }
        } else {
            if (currentState == ZoyaState.SPEAKING) {
                "$assistantName jege ache • Speaking..."
            } else {
                "$assistantName jege ache • Listening... (Ghumate 'Ghumao' tap koro)"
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
