package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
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
import com.example.license.ZoyaLicenseController
import com.example.live.AudioPcmUtils
import com.example.live.LiveSessionManager
import com.example.live.MicrophoneAudioProcessor
import com.example.live.ZoyaState
import com.example.live.ZoyaWakeWordEngine
import com.example.features.ZoyaSmartFeaturesManager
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

    // 16kHz Mono PCM16 capture with 20ms (320-sample) frames for ultra-low-latency streaming
    private val sampleRate = 16000
    private val captureFrameSamples = 320
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT

    // 24kHz Mono PCM16 output (Gemini Live native audio output format)
    private val outputSampleRate = 24000
    private val outChannelConfig = AudioFormat.CHANNEL_OUT_MONO

    // High-clarity noise-immune speech front-end: 90Hz HPF + 3-frame onset gate + 280ms pre-roll + 420ms active-listening VAD
    private val micProcessor = MicrophoneAudioProcessor(
        sampleRate = sampleRate,
        frameSize = captureFrameSamples,
        preRollFramesCount = 14,
        speechHangoverMs = 420L,
        minOnsetFrames = 3
    )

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
                startMicrophoneLoop(allowRetry = true)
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

        // Provide a way to send message from UI to active service if it exists
        var activeService: ZoyaForegroundService? = null

        @Volatile
        var wasStoppedByUser: Boolean = false
    }

    private val audioOutputQueue = LinkedBlockingQueue<ByteArray>()

    @Volatile
    private var isWritingAudio = false

    @Volatile
    private var lastPlaybackActivityTime = 0L

    @Volatile
    private var lastHardwareDrainCompleteTime = 0L

    private val totalPlaybackFramesWritten = AtomicLong(0L)
    private val playbackHeadOffset = AtomicLong(0L)

    @Volatile
    private var cachedHeadsetConnected = false

    @Volatile
    private var lastHeadsetCheckMs = 0L

    @Volatile
    private var postTurnEchoGuardUntilMs = 0L

    @Volatile
    private var cachedAntiInterruptShield = true

    private var consecutiveBargeInFrames = 0

    // Room-echo settle guard after AudioTrack finishes so Zoya never hears her own voice echo
    private val speakerEchoTailGuardMs = 230L

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshHeadsetConnectedCache()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshHeadsetConnectedCache()
        }
    }

    private fun refreshHeadsetConnectedCache() {
        val am = audioManager ?: return
        lastHeadsetCheckMs = System.currentTimeMillis()
        cachedHeadsetConnected = try {
            val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            devices.any { device ->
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

    private fun isHeadsetConnectedCached(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastHeadsetCheckMs > 3000L) {
            refreshHeadsetConnectedCache()
        }
        return cachedHeadsetConnected
    }

    private fun isAudioPlaybackBusy(): Boolean {
        if (isWritingAudio || audioOutputQueue.isNotEmpty()) return true
        val now = System.currentTimeMillis()
        val lastWriteAgeMs = if (lastPlaybackActivityTime > 0L) now - lastPlaybackActivityTime else Long.MAX_VALUE

        // While the server is actively streaming a voice turn, allow up to 1400ms network chunk jitter
        // without pausing AudioTrack or dropping out of SPEAKING state mid-sentence.
        if (::liveSessionManager.isInitialized && liveSessionManager.isServerTurnStreaming()) {
            if (lastWriteAgeMs < 1400L) {
                return true
            }
        }

        // Hard deadline guarantee: prevents OEM playbackHeadPosition stalls from ever locking SPEAKING state
        if (lastWriteAgeMs > 480L) {
            return false
        }

        val track = audioTrack
        val writtenFrames = totalPlaybackFramesWritten.get()
        if (track != null && writtenFrames > 0L && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
            val headPos = (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL) - playbackHeadOffset.get()
            val remainingFrames = writtenFrames - headPos
            if (remainingFrames > 260L && lastWriteAgeMs <= 280L) {
                lastHardwareDrainCompleteTime = 0L
                return true
            }
            if (lastHardwareDrainCompleteTime == 0L) {
                lastHardwareDrainCompleteTime = now
            }
            val sinceDrain = now - lastHardwareDrainCompleteTime
            val guardMs = if (isHeadsetConnectedCached()) 20L else speakerEchoTailGuardMs
            return sinceDrain < guardMs
        }
        val fallbackGuard = if (isHeadsetConnectedCached()) 25L else 185L
        return lastWriteAgeMs < fallbackGuard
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
                    try { audioTrack?.setVolume(0.32f) } catch (_: Exception) {}
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                synchronized(audioTrackLock) {
                    try { audioTrack?.setVolume(1.0f) } catch (_: Exception) {}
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
            Log.w("ZoyaDiagnostic", "Audio focus request warning: ${e.message}")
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

    override fun onCreate() {
        super.onCreate()
        try {
            activeService = this
            cachedAntiInterruptShield = com.example.live.VoiceConfigManager.isAntiInterruptShieldEnabled(this)
            audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            refreshHeadsetConnectedCache()
            try {
                audioManager?.registerAudioDeviceCallback(audioDeviceCallback, serviceHandler)
            } catch (_: Exception) {}
            ZoyaOverlayManager.setServiceActive(this, true)
            com.example.features.ZoyaRemoteBluetoothLightManager.syncPreferences(this)
            com.example.features.ZoyaTouchGuardManager.registerSystemReceiver(this)
            com.example.features.ZoyaIntruderSelfieManager.registerSystemReceiver(this)
            com.example.features.ZoyaReelsAutoScrollManager.syncPreferences(this)
            com.example.features.ZoyaAutoReplyManager.syncPreferences(this)
            toolEngine = ToolExecutionEngine(this)

            val onAudioOut: (ByteArray) -> Unit = { audioData ->
                playAudio(audioData)
            }

            val onInterruptOut: () -> Unit = {
                flushAudioOutputImmediately()
            }

            liveSessionManager = LiveSessionManager(
                context = this,
                toolEngine = toolEngine,
                onAudioOut = onAudioOut,
                onInterrupt = onInterruptOut,
                isAudioPlaybackBusy = { isAudioPlaybackBusy() }
            )

            wakeWordEngine = ZoyaWakeWordEngine(this) { matchedPhrase ->
                Log.i("ZoyaDiagnostic", "Wake-word detected: '$matchedPhrase' — waking Zoya!")
                if (ZoyaLicenseController.isAiCurrentlyAllowed()) {
                    triggerWakeHapticFeedback()
                    resumeZoyaInBackground(fromWakeWord = true)
                }
            }

            createNotificationChannel()
            ZoyaNotificationHelper.ensureUpdatesChannel(this)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    startForeground(FOREGROUND_NOTIFICATION_ID, createNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                } catch (e: Exception) {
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
                            // Zoya finished speaking her goodbye — smoothly enter Sleep Mode & hide orb right away
                            serviceHandler.removeCallbacks(enterSleepAfterGoodbyeRunnable)
                            serviceHandler.postDelayed(enterSleepAfterGoodbyeRunnable, 180L)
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

            initAudioTrack()
            ZoyaSmartFeaturesManager.registerBatteryMonitor(this)
        } catch (e: Exception) {
            Log.e("ZoyaService", "Error in onCreate", e)
        }
    }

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
                Log.w("ZoyaDiagnostic", "MediaProjection foreground promotion warning: ${e.message}")
            }
        }
    }

    private fun flushAudioOutputImmediately() {
        try {
            audioOutputQueue.clear()
            isWritingAudio = false
            lastPlaybackActivityTime = 0L
            lastHardwareDrainCompleteTime = 0L
            totalPlaybackFramesWritten.set(0L)
            consecutiveBargeInFrames = 0
            _audioLevelFlow.value = 0f
            synchronized(audioTrackLock) {
                audioTrack?.let { track ->
                    if (track.state == AudioTrack.STATE_INITIALIZED) {
                        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                            track.pause()
                        }
                        track.flush()
                        playbackHeadOffset.set(track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("ZoyaDiagnostic", "Error flushing track on interrupt", e)
        }
    }

    private fun buildAudioTrackInstance(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(outputSampleRate, outChannelConfig, audioFormat)
        // 4x minBuf (~340ms PCM ring buffer) prevents choppy underruns on mobile network jitter
        // while MODE_STREAM still starts outputting the first syllable immediately.
        val finalBuf = if (minBuf > 0) maxOf(minBuf * 4, 16384) else 16384
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(audioFormat)
                    .setSampleRate(outputSampleRate)
                    .setChannelMask(outChannelConfig)
                    .build()
            )
            .setBufferSizeInBytes(finalBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return null
        }
        return track
    }

    private fun rebuildAudioTrackLocked(): AudioTrack? {
        try { audioTrack?.pause() } catch (_: Exception) {}
        try { audioTrack?.flush() } catch (_: Exception) {}
        try { audioTrack?.stop() } catch (_: Exception) {}
        try { audioTrack?.release() } catch (_: Exception) {}
        audioTrack = null
        val fresh = buildAudioTrackInstance()
        audioTrack = fresh
        playbackHeadOffset.set(0L)
        totalPlaybackFramesWritten.set(0L)
        return fresh
    }

    private fun startAudioPlaybackLoop() {
        isAudioPlaybackActive = true
        playbackThread = thread(start = true, name = "ZoyaAudioOut") {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            } catch (_: Exception) {}

            var hasPendingDrainNotify = false
            while (isAudioPlaybackActive && !Thread.currentThread().isInterrupted) {
                try {
                    val data = if (hasPendingDrainNotify) {
                        audioOutputQueue.poll(24, TimeUnit.MILLISECONDS)
                    } else {
                        audioOutputQueue.take()
                    }
                    if (data != null) {
                        val isNewTurnChunk = totalPlaybackFramesWritten.get() == 0L
                        hasPendingDrainNotify = true
                        isWritingAudio = true
                        lastHardwareDrainCompleteTime = 0L
                        lastPlaybackActivityTime = System.currentTimeMillis()
                        val track = synchronized(audioTrackLock) {
                            var t = audioTrack
                            if (t == null || t.state != AudioTrack.STATE_INITIALIZED) {
                                t = rebuildAudioTrackLocked()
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
                            if (!isHeadsetConnectedCached()) {
                                AudioPcmUtils.applySoftSpeakerBoost(data, gain = 1.18f)
                            }
                            if (isNewTurnChunk) {
                                AudioPcmUtils.applyTurnStartSoftFadeIn(data, outputSampleRate)
                            }
                            _audioLevelFlow.value = AudioPcmUtils.computePcm16BytesLevel(data)
                            val writtenBytes = track.write(data, 0, data.size, AudioTrack.WRITE_BLOCKING)
                            if (writtenBytes > 0) {
                                totalPlaybackFramesWritten.addAndGet((writtenBytes / 2).toLong())
                            } else if (writtenBytes < 0) {
                                Log.w("ZoyaDiagnostic", "AudioTrack write error=$writtenBytes — rebuilding track")
                                synchronized(audioTrackLock) {
                                    rebuildAudioTrackLocked()?.let { recovered ->
                                        recovered.play()
                                        val retryWritten = recovered.write(data, 0, data.size, AudioTrack.WRITE_BLOCKING)
                                        if (retryWritten > 0) {
                                            totalPlaybackFramesWritten.addAndGet((retryWritten / 2).toLong())
                                        }
                                    }
                                }
                            }
                        }
                        lastPlaybackActivityTime = System.currentTimeMillis()
                        isWritingAudio = false
                    } else if (hasPendingDrainNotify && !isWritingAudio && audioOutputQueue.isEmpty() && !isAudioPlaybackBusy()) {
                        totalPlaybackFramesWritten.set(0L)
                        synchronized(audioTrackLock) {
                            audioTrack?.let { track ->
                                if (track.state == AudioTrack.STATE_INITIALIZED) {
                                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                                        track.pause()
                                    }
                                    playbackHeadOffset.set(track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                                }
                            }
                        }
                        _audioLevelFlow.value = 0f
                        hasPendingDrainNotify = false
                        postTurnEchoGuardUntilMs = System.currentTimeMillis() +
                            if (isHeadsetConnectedCached()) 30L else 250L
                        micProcessor.softResetGateOnly(clearPreRoll = true)
                        liveSessionManager.onAudioPlaybackDrained()
                    }
                } catch (_: InterruptedException) {
                    break
                } catch (e: Exception) {
                    isWritingAudio = false
                    Log.e("ZoyaDiagnostic", "Playback loop error", e)
                }
            }
        }
    }

    private fun initAudioTrack() {
        try {
            val track = buildAudioTrackInstance()
            if (track == null) {
                Log.e("ZoyaService", "AudioTrack failed to initialize")
                return
            }
            synchronized(audioTrackLock) {
                audioTrack = track
                playbackHeadOffset.set(0L)
                totalPlaybackFramesWritten.set(0L)
            }
            startAudioPlaybackLoop()
        } catch (e: Exception) {
            Log.e("ZoyaService", "Error initializing AudioTrack", e)
        }
    }

    private fun playAudio(data: ByteArray) {
        try {
            lastHardwareDrainCompleteTime = 0L
            lastPlaybackActivityTime = System.currentTimeMillis()
            audioOutputQueue.offer(data)
        } catch (e: Exception) {
            Log.e("ZoyaDiagnostic", "Error queueing audio", e)
        }
    }

    private fun startMicrophoneLoop(allowRetry: Boolean = true) {
        synchronized(micLifecycleLock) {
            if (isPausedByUser) return
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Log.e("ZoyaDiagnostic", "Missing RECORD_AUDIO permission")
                return
            }

            // Always tear down any prior AudioRecord/effects before opening a fresh capture loop
            if (audioRecord != null || isRecording || micThread != null) {
                stopMicrophoneOnly()
            }

            try {
                val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
                val finalBuf = if (minBuf > 0) maxOf(minBuf * 2, captureFrameSamples * 4) else 4096

                Log.i("ZoyaDiagnostic", "Starting enhanced microphone loop. bufSize=$finalBuf")

                val ctx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    createAttributionContext("zoya_audio")
                } else {
                    this
                }

                // VOICE_COMMUNICATION enables hardware AEC/NS; fallback to VOICE_RECOGNITION if init fails
                audioRecord = buildAudioRecord(ctx, MediaRecorder.AudioSource.VOICE_COMMUNICATION, finalBuf)
                    ?: buildAudioRecord(ctx, MediaRecorder.AudioSource.VOICE_RECOGNITION, finalBuf)

                val activeRecord = audioRecord
                if (activeRecord == null || activeRecord.state != AudioRecord.STATE_INITIALIZED) {
                    Log.e("ZoyaDiagnostic", "AudioRecord initialization failed! allowRetry=$allowRetry")
                    stopMicrophoneOnly()
                    if (allowRetry && !isPausedByUser) {
                        serviceHandler.postDelayed({
                            if (!isPausedByUser && !isRecording) {
                                startMicrophoneLoop(allowRetry = false)
                            }
                        }, 420L)
                    }
                    return
                }

                val sessionId = activeRecord.audioSessionId
                try {
                    if (NoiseSuppressor.isAvailable()) {
                        noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                    }
                    if (AcousticEchoCanceler.isAvailable()) {
                        echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                    }
                    if (AutomaticGainControl.isAvailable()) {
                        gainControl = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
                    }
                } catch (e: Exception) {
                    Log.w("ZoyaDiagnostic", "AudioEffect setup warning: ${e.message}")
                }

                micProcessor.reset()
                activeRecord.startRecording()
                isRecording = true

                micThread = thread(start = true, name = "ZoyaMicCapture") {
                    try {
                        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                    } catch (_: Exception) {}

                    val audioBuffer = ShortArray(captureFrameSamples)
                    var consecutiveErrors = 0
                    while (isRecording && !Thread.currentThread().isInterrupted) {
                        try {
                            val readResult = audioRecord?.read(
                                audioBuffer,
                                0,
                                captureFrameSamples,
                                AudioRecord.READ_BLOCKING
                            ) ?: -1
                            if (readResult > 0) {
                                consecutiveErrors = 0
                                processAudio(audioBuffer, readResult)
                            } else if (readResult < 0) {
                                consecutiveErrors++
                                Log.w("ZoyaDiagnostic", "Microphone read error: $readResult (count=$consecutiveErrors)")
                                if (consecutiveErrors >= 6 && isRecording && !isPausedByUser) {
                                    serviceHandler.post {
                                        if (!isPausedByUser) {
                                            startMicrophoneLoop(allowRetry = true)
                                        }
                                    }
                                    break
                                }
                                Thread.sleep(25L)
                            }
                        } catch (_: InterruptedException) {
                            break
                        } catch (e: Exception) {
                            Log.e("ZoyaDiagnostic", "Error reading audio", e)
                        }
                    }
                    Log.i("ZoyaDiagnostic", "Microphone loop stopped.")
                }
            } catch (e: Exception) {
                Log.e("ZoyaDiagnostic", "Error starting microphone", e)
                stopMicrophoneOnly()
            }
        }
    }

    private fun buildAudioRecord(ctx: Context, source: Int, bufSize: Int): AudioRecord? {
        return try {
            val record = AudioRecord.Builder()
                .setContext(ctx)
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelConfig)
                        .setEncoding(audioFormat)
                        .build()
                )
                .setBufferSizeInBytes(bufSize)
                .build()
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                record
            } else {
                record.release()
                null
            }
        } catch (e: Exception) {
            Log.w("ZoyaDiagnostic", "AudioRecord source=$source failed: ${e.message}")
            null
        }
    }

    private val lastReconnectAttemptMs = AtomicLong(0L)

    private fun processAudio(buffer: ShortArray, length: Int) {
        val state = liveSessionManager.zoyaState.value
        val speakingOrDraining = state == ZoyaState.SPEAKING || isAudioPlaybackBusy()

        com.example.features.ZoyaRemoteBluetoothLightManager.processMicFrameForClapAndWhistle(
            context = this,
            buffer = buffer,
            length = length,
            isSpeakingOrBusy = speakingOrDraining
        )

        if (state != ZoyaState.IDLE) {
            val nowMs = System.currentTimeMillis()
            if (speakingOrDraining) {
                val processed = micProcessor.process(buffer, length, nowMs)
                val isHeadset = isHeadsetConnectedCached()
                val shieldOn = cachedAntiInterruptShield
                val bargeInRmsThreshold = if (isHeadset) {
                    if (shieldOn) 750.0 else 380.0
                } else {
                    if (shieldOn) 4200.0 else 2800.0
                }
                val requiredFrames = if (isHeadset) {
                    if (shieldOn) 5 else 3
                } else {
                    if (shieldOn) 7 else 4
                }
                if (processed.isSpeechActive && processed.speechRms >= bargeInRmsThreshold) {
                    consecutiveBargeInFrames++
                    if (consecutiveBargeInFrames >= requiredFrames) {
                        consecutiveBargeInFrames = 0
                        postTurnEchoGuardUntilMs = 0L
                        // User actively interrupted Zoya (sustained intentional barge-in)
                        flushAudioOutputImmediately()
                        liveSessionManager.interruptCurrentPlayback()
                        _audioLevelFlow.value = processed.normalizedLevel
                        liveSessionManager.sendAudioFramesBatch(processed.framesToSend, allowDuringSpeaking = true)
                    }
                } else {
                    consecutiveBargeInFrames = 0
                    if (processed.speechRms < bargeInRmsThreshold) {
                        // Only wipe pre-roll & reset gate when below barge-in threshold so real interruption builds cleanly
                        micProcessor.softResetGateOnly(clearPreRoll = true)
                    }
                }
                return
            }

            consecutiveBargeInFrames = 0
            if (nowMs < postTurnEchoGuardUntilMs) {
                micProcessor.softResetGateOnly(clearPreRoll = true)
                _audioLevelFlow.value = 0f
                return
            }

            val processed = micProcessor.process(buffer, length, nowMs)
            if (state == ZoyaState.LISTENING) {
                _audioLevelFlow.value = processed.normalizedLevel
            }
            liveSessionManager.sendAudioFramesBatch(processed.framesToSend)
        } else {
            _audioLevelFlow.value = 0f
            // Reconnect asynchronously if not manually paused by the user
            if (!isPausedByUser) {
                val now = System.currentTimeMillis()
                val prev = lastReconnectAttemptMs.get()
                if (now - prev > 1800L && lastReconnectAttemptMs.compareAndSet(prev, now)) {
                    scope.launch {
                        val apiKey = com.example.live.VoicePreviewPlayer.resolveApiKey(this@ZoyaForegroundService)
                        if (com.example.live.VoicePreviewPlayer.isValidGeminiKey(apiKey)) {
                            liveSessionManager.startSession()
                        }
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ZoyaLicenseController.isAiCurrentlyAllowed()) {
            Log.w("ZoyaDiagnostic", "Stopping service: license unverified or Owner AI paused.")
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
                        startMicrophoneLoop(allowRetry = true)
                    }
                    if (::liveSessionManager.isInitialized) {
                        liveSessionManager.startSession()
                    }
                    updateForegroundNotification()
                } else if (isPausedByUser) {
                    resumeZoyaInBackground()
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
                serviceHandler.postDelayed(startWakeWordRunnable, 200L)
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
            } catch (e: Exception) {
                Log.w("ZoyaDiagnostic", "$threadName playback skipped: ${e.message}")
            } finally {
                try { track?.stop() } catch (_: Exception) {}
                try { track?.release() } catch (_: Exception) {}
            }
        }
    }

    /**
     * Triggered when the user tells Zoya by voice to go to sleep or go away ("Ghumao", "Chole jao").
     * Hides the Floating Orb and lets Zoya finish her short goodbye before entering Sleep Mode
     * with Wake-Word listening armed so the user can call her back anytime.
     */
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
            // Allow AudioFlinger 300ms to release hardware before Silent VAD AudioRecord opens
            val delayMs = if (hadActiveMic) 300L else 100L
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
            // Play short crisp wake-up chime & give AudioRecord 180ms to settle cleanly
            playWakeUpChime()
            serviceHandler.postDelayed(startLiveAudioAfterWakeRunnable, 180L)
        } else {
            startLiveAudioAfterWakeRunnable.run()
        }
    }

    private fun stopMicrophoneOnly() {
        isRecording = false
        val threadRef = micThread
        micThread = null
        try { audioRecord?.stop() } catch (_: Exception) {}
        if (threadRef != null && threadRef != Thread.currentThread()) {
            try {
                threadRef.interrupt()
                threadRef.join(180L)
            } catch (_: Exception) {}
        }
        try { noiseSuppressor?.release() } catch (_: Exception) {}
        try { echoCanceler?.release() } catch (_: Exception) {}
        try { gainControl?.release() } catch (_: Exception) {}
        noiseSuppressor = null
        echoCanceler = null
        gainControl = null
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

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
                liveSessionManager.startSession()
            }
        }
    }

    fun refreshSession() {
        cachedAntiInterruptShield = com.example.live.VoiceConfigManager.isAntiInterruptShieldEnabled(this)
        if (::liveSessionManager.isInitialized) {
            if (!isPausedByUser) {
                liveSessionManager.restartSessionWithUpdatedSettings()
            }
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
        lastPlaybackActivityTime = 0L
        lastHardwareDrainCompleteTime = 0L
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
            try {
                outThread.interrupt()
                outThread.join(180L)
            } catch (_: Exception) {}
        }
        abandonVoiceAudioFocus()
        try {
            audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback)
        } catch (_: Exception) {}
        synchronized(audioTrackLock) {
            try { audioTrack?.pause() } catch (_: Exception) {}
            try { audioTrack?.flush() } catch (_: Exception) {}
            try { audioTrack?.stop() } catch (_: Exception) {}
            try { audioTrack?.release() } catch (_: Exception) {}
            audioTrack = null
        }
        try {
            if (::liveSessionManager.isInitialized) {
                liveSessionManager.destroy()
            }
        } catch (_: Exception) {}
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
