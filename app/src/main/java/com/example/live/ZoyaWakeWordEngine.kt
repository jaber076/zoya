package com.example.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.features.ZoyaRemoteBluetoothLightManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Silent Zero-Beep Background Wake-Word Engine active while Zoya is in Sleep/Standby mode.
 *
 * Replaces Android's looping SpeechRecognizer (which plays an annoying system "ton-ton" beep
 * every few seconds on restart) with a 100% silent AudioRecord + Voice Activity Detection (VAD)
 * pipeline:
 *  1. Continuously monitors 16kHz PCM16 microphone frames silently in RAM (zero system chimes).
 *  2. Simultaneously feeds ZoyaRemoteBluetoothLightManager for Clap & Whistle Phone Finder (#15).
 *  3. Only when genuine human speech is detected (~160ms+ vocal energy), buffers the utterance
 *     (including a 480ms pre-roll so "Hey" is never clipped) and verifies via ultra-fast
 *     Gemini Flash audio transcription exclusively for:
 *      - "Hey Jervis"
 *     across English, Banglish, Bengali, and Hindi phonetic variants.
 */
class ZoyaWakeWordEngine(
    private val context: Context,
    private val onWakeWordDetected: (matchedPhrase: String) -> Unit
) {

    companion object {
        private const val TAG = "ZoyaWakeWord"
        private const val PREFS_NAME = "ZoyaPrefs"
        private const val SAMPLE_RATE = 16000
        private const val FRAME_SAMPLES = 320 // 20ms @ 16kHz
        const val KEY_SLEEP_WAKE_WORD_ENABLED = "zoya_sleep_wake_word_enabled"

        private val _isListeningFlow = MutableStateFlow(false)
        val isListeningFlow: StateFlow<Boolean> = _isListeningFlow.asStateFlow()

        private val _lastDetectedPhraseFlow = MutableStateFlow<String?>(null)
        val lastDetectedPhraseFlow: StateFlow<String?> = _lastDetectedPhraseFlow.asStateFlow()

        private val _lastHeardTextFlow = MutableStateFlow<String?>(null)
        val lastHeardTextFlow: StateFlow<String?> = _lastHeardTextFlow.asStateFlow()

        fun isEnabled(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_SLEEP_WAKE_WORD_ENABLED, true)
        }

        fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SLEEP_WAKE_WORD_ENABLED, enabled)
                .apply()
        }

        const val CANONICAL_WAKE_PHRASE = "Hey Jervis"

        // Layer 1: Direct exact & South-Asian/English/Bangla ASR phonetic matches for ONLY "Hey Jervis"
        private val wakePatterns: List<Pair<String, String>> = listOf(
            // --- Core English & Phonetic variants ---
            "hey jervis" to CANONICAL_WAKE_PHRASE,
            "hey jarvis" to CANONICAL_WAKE_PHRASE,
            "hey jervish" to CANONICAL_WAKE_PHRASE,
            "hey jarvish" to CANONICAL_WAKE_PHRASE,
            "hey gervis" to CANONICAL_WAKE_PHRASE,
            "hey garvis" to CANONICAL_WAKE_PHRASE,
            "hey jerves" to CANONICAL_WAKE_PHRASE,
            "hey jarves" to CANONICAL_WAKE_PHRASE,
            "hey jerviz" to CANONICAL_WAKE_PHRASE,
            "hey jarviz" to CANONICAL_WAKE_PHRASE,
            "hey jervice" to CANONICAL_WAKE_PHRASE,
            "hey jarvice" to CANONICAL_WAKE_PHRASE,
            "hey jerbis" to CANONICAL_WAKE_PHRASE,
            "hey jarbis" to CANONICAL_WAKE_PHRASE,
            "hey jevis" to CANONICAL_WAKE_PHRASE,
            "hey javis" to CANONICAL_WAKE_PHRASE,
            "hey jervus" to CANONICAL_WAKE_PHRASE,
            "hey jarvus" to CANONICAL_WAKE_PHRASE,
            "hey jervas" to CANONICAL_WAKE_PHRASE,
            "hey jarvas" to CANONICAL_WAKE_PHRASE,
            "hey jerviss" to CANONICAL_WAKE_PHRASE,
            "hey jarviss" to CANONICAL_WAKE_PHRASE,
            "hey zervis" to CANONICAL_WAKE_PHRASE,
            "hey zarvis" to CANONICAL_WAKE_PHRASE,
            "hey djarvis" to CANONICAL_WAKE_PHRASE,
            "hey charvis" to CANONICAL_WAKE_PHRASE,
            "hey service" to CANONICAL_WAKE_PHRASE,
            // Joined or split ASR artifacts
            "heyjervis" to CANONICAL_WAKE_PHRASE,
            "heyjarvis" to CANONICAL_WAKE_PHRASE,
            "hey jer vis" to CANONICAL_WAKE_PHRASE,
            "hey jar vis" to CANONICAL_WAKE_PHRASE,
            "hey jer fish" to CANONICAL_WAKE_PHRASE,
            "hey jar fish" to CANONICAL_WAKE_PHRASE,
            "hey jar this" to CANONICAL_WAKE_PHRASE,
            "hey jar is" to CANONICAL_WAKE_PHRASE,
            "hey your vis" to CANONICAL_WAKE_PHRASE,
            // Alternate greeting prefixes (ASR frequently hears "Hey" as "He"/"Hay"/"Hi"/"Ei"/"A")
            "he jervis" to CANONICAL_WAKE_PHRASE,
            "he jarvis" to CANONICAL_WAKE_PHRASE,
            "he gervis" to CANONICAL_WAKE_PHRASE,
            "he garvis" to CANONICAL_WAKE_PHRASE,
            "he jerbis" to CANONICAL_WAKE_PHRASE,
            "he jarbis" to CANONICAL_WAKE_PHRASE,
            "hay jervis" to CANONICAL_WAKE_PHRASE,
            "hay jarvis" to CANONICAL_WAKE_PHRASE,
            "hai jervis" to CANONICAL_WAKE_PHRASE,
            "hai jarvis" to CANONICAL_WAKE_PHRASE,
            "hi jervis" to CANONICAL_WAKE_PHRASE,
            "hi jarvis" to CANONICAL_WAKE_PHRASE,
            "hi gervis" to CANONICAL_WAKE_PHRASE,
            "hi garvis" to CANONICAL_WAKE_PHRASE,
            "ei jervis" to CANONICAL_WAKE_PHRASE,
            "ei jarvis" to CANONICAL_WAKE_PHRASE,
            "ey jervis" to CANONICAL_WAKE_PHRASE,
            "ey jarvis" to CANONICAL_WAKE_PHRASE,
            "aye jervis" to CANONICAL_WAKE_PHRASE,
            "aye jarvis" to CANONICAL_WAKE_PHRASE,
            "a jervis" to CANONICAL_WAKE_PHRASE,
            "a jarvis" to CANONICAL_WAKE_PHRASE,
            "eh jervis" to CANONICAL_WAKE_PHRASE,
            "eh jarvis" to CANONICAL_WAKE_PHRASE,
            "oh jervis" to CANONICAL_WAKE_PHRASE,
            "oh jarvis" to CANONICAL_WAKE_PHRASE,
            "ok jervis" to CANONICAL_WAKE_PHRASE,
            "ok jarvis" to CANONICAL_WAKE_PHRASE,
            "okay jervis" to CANONICAL_WAKE_PHRASE,
            "okay jarvis" to CANONICAL_WAKE_PHRASE,
            "hello jervis" to CANONICAL_WAKE_PHRASE,
            "hello jarvis" to CANONICAL_WAKE_PHRASE,
            // Bengali script ASR outputs
            "হেই জার্ভিস" to CANONICAL_WAKE_PHRASE,
            "হেই জারভিস" to CANONICAL_WAKE_PHRASE,
            "হেই জেরভিস" to CANONICAL_WAKE_PHRASE,
            "হেই জের্ভিস" to CANONICAL_WAKE_PHRASE,
            "হেই জার্ভিশ" to CANONICAL_WAKE_PHRASE,
            "হেই জারভিশ" to CANONICAL_WAKE_PHRASE,
            "হেই জার্ভিজ" to CANONICAL_WAKE_PHRASE,
            "হেই জার্ভাস" to CANONICAL_WAKE_PHRASE,
            "হেই জেভিস" to CANONICAL_WAKE_PHRASE,
            "হেই জাভিস" to CANONICAL_WAKE_PHRASE,
            "হে জার্ভিস" to CANONICAL_WAKE_PHRASE,
            "হে জারভিস" to CANONICAL_WAKE_PHRASE,
            "হে জেরভিস" to CANONICAL_WAKE_PHRASE,
            "হে জের্ভিস" to CANONICAL_WAKE_PHRASE,
            "হে জার্ভিশ" to CANONICAL_WAKE_PHRASE,
            "হে জারভিশ" to CANONICAL_WAKE_PHRASE,
            "হে জেভিস" to CANONICAL_WAKE_PHRASE,
            "হাই জার্ভিস" to CANONICAL_WAKE_PHRASE,
            "হাই জারভিস" to CANONICAL_WAKE_PHRASE,
            "হাই জেরভিস" to CANONICAL_WAKE_PHRASE,
            "এই জার্ভিস" to CANONICAL_WAKE_PHRASE,
            "এই জারভিস" to CANONICAL_WAKE_PHRASE,
            "এই জেরভিস" to CANONICAL_WAKE_PHRASE,
            "ও জার্ভিস" to CANONICAL_WAKE_PHRASE,
            "ও জারভিস" to CANONICAL_WAKE_PHRASE,
            "হ্যালো জার্ভিস" to CANONICAL_WAKE_PHRASE,
            "হ্যালো জেরভিস" to CANONICAL_WAKE_PHRASE,
            "ওকে জার্ভিস" to CANONICAL_WAKE_PHRASE,
            "ওকে জেরভিস" to CANONICAL_WAKE_PHRASE,
            // Devanagari / Hindi script ASR outputs
            "हे जार्विस" to CANONICAL_WAKE_PHRASE,
            "हे जारविस" to CANONICAL_WAKE_PHRASE,
            "हे जर्विस" to CANONICAL_WAKE_PHRASE,
            "हे जेरविस" to CANONICAL_WAKE_PHRASE,
            "हाय जार्विस" to CANONICAL_WAKE_PHRASE,
            "हाय जर्विस" to CANONICAL_WAKE_PHRASE,
            "हॅलो जार्विस" to CANONICAL_WAKE_PHRASE
        )

        private val greetingPrefixTokens = setOf(
            "hey", "he", "hay", "hai", "hi", "hello", "halo", "helo",
            "ok", "okay", "o", "ei", "ey", "aye", "a", "eh", "oh", "oi", "oye",
            "হেই", "হে", "হাই", "এই", "ও", "হ্যালো", "ওকে",
            "हे", "हाय", "हैलो"
        )

        private val jervisFuzzyStems = listOf(
            "jervis", "jarvis", "gervis", "garvis",
            "jervish", "jarvish", "jerves", "jarves",
            "jerviz", "jarviz", "jervice", "jarvice",
            "jerbis", "jarbis", "jevis", "javis",
            "jervus", "jarvus", "jervas", "jarvas",
            "jerviss", "jarviss", "zervis", "zarvis",
            "charvis", "djarvis"
        )

        private val standaloneJervisTokens = setOf(
            "jervis", "jarvis", "gervis", "garvis", "jervish", "jarvish",
            "jerves", "jarves", "jerviz", "jarviz", "jervice", "jarvice",
            "jerbis", "jarbis", "jerviss", "jarviss",
            "জার্ভিস", "জারভিস", "জেরভিস", "জের্ভিস", "জার্ভিশ", "জারভিশ", "জার্ভিজ",
            "जार्विस", "जारविस", "जर्विस", "जेरविस"
        )

        private fun editDistance(a: String, b: String): Int {
            if (a == b) return 0
            if (a.isEmpty()) return b.length
            if (b.isEmpty()) return a.length
            val prev = IntArray(b.length + 1) { it }
            val curr = IntArray(b.length + 1)
            for (i in 1..a.length) {
                curr[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    curr[j] = minOf(
                        prev[j] + 1,
                        curr[j - 1] + 1,
                        prev[j - 1] + cost
                    )
                }
                for (j in prev.indices) prev[j] = curr[j]
            }
            return prev[b.length]
        }

        private fun matchesJervisStem(token: String, allowBroadTwoEdits: Boolean = false): Boolean {
            if (token.length < 4) return false
            if (token in standaloneJervisTokens) return true
            for (stem in jervisFuzzyStems) {
                if (token == stem) return true
                if (abs(token.length - stem.length) <= 1 && editDistance(token, stem) <= 1) {
                    return true
                }
            }
            if (allowBroadTwoEdits && token.length >= 6) {
                val first = token.first()
                if (first == 'j' || first == 'g' || first == 'z' || first == 'c') {
                    if (editDistance(token, "jervis") <= 2 || editDistance(token, "jarvis") <= 2) {
                        return true
                    }
                }
            }
            return false
        }

        fun matchWakePhrase(rawText: String, @Suppress("UNUSED_PARAMETER") customAssistantName: String = "Zoya"): String? {
            val normalized = rawText
                .lowercase(Locale.ROOT)
                .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (normalized.isEmpty()) return null

            // Layer 1: Direct exact & phonetic phrase matches
            for ((pattern, canonical) in wakePatterns) {
                if (normalized.contains(pattern)) {
                    return canonical
                }
            }

            // Layer 2: Token-level fuzzy/phonetic matching (allows 0-2 gap words & split tokens like "jar" + "vis")
            val tokens = normalized.split(' ').filter { it.isNotEmpty() }
            for (i in tokens.indices) {
                val t = tokens[i]
                if (t !in greetingPrefixTokens) continue

                val maxLookAhead = (i + 3).coerceAtMost(tokens.lastIndex)
                for (j in (i + 1)..maxLookAhead) {
                    val candidate = tokens[j]
                    if (candidate == "service" || matchesJervisStem(candidate, allowBroadTwoEdits = true)) {
                        return CANONICAL_WAKE_PHRASE
                    }
                    if (j + 1 <= tokens.lastIndex) {
                        val merged = candidate + tokens[j + 1]
                        if (matchesJervisStem(merged, allowBroadTwoEdits = true)) {
                            return CANONICAL_WAKE_PHRASE
                        }
                    }
                }
            }

            // Layer 3: Clipped-prefix rescue for short wake utterances (e.g. soft "Hey" clipped -> "Jervis" / "জার্ভিস")
            if (tokens.size <= 2) {
                for (i in tokens.indices) {
                    val token = tokens[i]
                    if (token in standaloneJervisTokens) {
                        return CANONICAL_WAKE_PHRASE
                    }
                    if (token.length >= 5) {
                        val first = token.first()
                        if ((first == 'j' || first == 'g' || first == 'z') &&
                            (editDistance(token, "jervis") <= 1 || editDistance(token, "jarvis") <= 1)
                        ) {
                            return CANONICAL_WAKE_PHRASE
                        }
                    }
                    if (i + 1 <= tokens.lastIndex) {
                        val merged = token + tokens[i + 1]
                        if (merged in standaloneJervisTokens) {
                            return CANONICAL_WAKE_PHRASE
                        }
                    }
                }
            }

            return null
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sttEngine = VoiceSttEngine()

    private val shouldBeListening = AtomicBoolean(false)
    private val isVerifyingUtterance = AtomicBoolean(false)
    private val micLock = Any()

    private var audioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var gainControl: AutomaticGainControl? = null
    private var captureThread: Thread? = null
    private var verifyScope: CoroutineScope? = null

    @Volatile
    private var lastVerificationAtMs = 0L

    @Volatile
    private var pendingVerifyPcm: ByteArray? = null

    fun startListening() {
        if (!isEnabled(context)) {
            Log.i(TAG, "Silent wake-word disabled in preferences; skipping start.")
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            Log.w(TAG, "Missing RECORD_AUDIO permission for silent wake-word listener.")
            return
        }

        if (shouldBeListening.get() && captureThread?.isAlive == true) {
            return
        }

        stopListeningSync()
        shouldBeListening.set(true)
        verifyScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        startSilentVadCapture()
    }

    fun stopListening() {
        stopListeningSync()
    }

    /**
     * Synchronously stops the silent AudioRecord and releases hardware microphone immediately
     * so ZoyaForegroundService can open its live mic loop with zero conflict or delay.
     */
    fun stopListeningSync() {
        shouldBeListening.set(false)
        _isListeningFlow.value = false
        pendingVerifyPcm = null
        mainHandler.removeCallbacksAndMessages(null)
        sttEngine.cancelActive()
        try {
            verifyScope?.cancel()
        } catch (_: Exception) {}
        verifyScope = null

        val threadRef: Thread?
        synchronized(micLock) {
            threadRef = captureThread
            captureThread = null
            try { audioRecord?.stop() } catch (_: Exception) {}
        }

        if (threadRef != null && threadRef != Thread.currentThread()) {
            try {
                threadRef.interrupt()
                threadRef.join(240L)
            } catch (_: Exception) {}
        }

        synchronized(micLock) {
            try { noiseSuppressor?.release() } catch (_: Exception) {}
            noiseSuppressor = null
            try { gainControl?.release() } catch (_: Exception) {}
            gainControl = null
            try { audioRecord?.release() } catch (_: Exception) {}
            audioRecord = null
        }
    }

    fun destroy() {
        stopListeningSync()
    }

    private fun startSilentVadCapture() {
        val appCtx = context.applicationContext
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufBytes = if (minBuf > 0) maxOf(minBuf * 2, FRAME_SAMPLES * 8) else 4096

        val captureCtx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appCtx.createAttributionContext("zoya_silent_wake")
        } else {
            appCtx
        }

        var record: AudioRecord? = null
        for (attempt in 0..2) {
            if (!shouldBeListening.get()) return
            record = buildSilentAudioRecord(captureCtx, MediaRecorder.AudioSource.VOICE_RECOGNITION, bufBytes)
                ?: buildSilentAudioRecord(captureCtx, MediaRecorder.AudioSource.MIC, bufBytes)
            if (record != null) break
            try { Thread.sleep(360L) } catch (_: InterruptedException) { return }
        }

        if (record == null) {
            Log.e(TAG, "Silent AudioRecord failed to initialize after retries; wake-word standby inactive.")
            shouldBeListening.set(false)
            _isListeningFlow.value = false
            return
        }

        synchronized(micLock) {
            if (!shouldBeListening.get()) {
                try { record.release() } catch (_: Exception) {}
                return
            }
            audioRecord = record
            try {
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true }
                }
                if (AutomaticGainControl.isAvailable()) {
                    gainControl = AutomaticGainControl.create(record.audioSessionId)?.apply { enabled = true }
                }
            } catch (_: Exception) {}
            try {
                record.startRecording()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start silent wake-word recording: ${e.message}")
                try { record.release() } catch (_: Exception) {}
                audioRecord = null
                shouldBeListening.set(false)
                _isListeningFlow.value = false
                return
            }
        }

        _isListeningFlow.value = true
        Log.i(TAG, "Zero-beep Silent VAD Wake-Word listener started (AGC + NoiseSuppressor).")

        val processor = MicrophoneAudioProcessor(
            sampleRate = SAMPLE_RATE,
            frameSize = FRAME_SAMPLES,
            preRollFramesCount = 24, // 480ms pre-roll keeps leading "Hey" crisp and never clipped
            speechHangoverMs = 340L, // Keeps "Hey Jervis" intact with snappy end-of-phrase dispatch
            minOnsetFrames = 2
        ).apply {
            setNoiseProfile(VoiceConfigManager.getNoiseFilterProfile(appCtx))
        }

        captureThread = thread(start = true, name = "ZoyaSilentWakeVad") {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            } catch (_: Exception) {}

            val frame = ShortArray(FRAME_SAMPLES)
            val scratchBytes = ByteArray(FRAME_SAMPLES * 2)
            val utteranceBytes = ByteArrayOutputStream(64_000)
            var inUtterance = false
            var genuineSpeechFrames = 0
            var totalCapturedFrames = 0
            var consecutiveReadErrors = 0

            while (shouldBeListening.get() && !Thread.currentThread().isInterrupted) {
                val read = try {
                    record.read(frame, 0, FRAME_SAMPLES, AudioRecord.READ_BLOCKING)
                } catch (_: Exception) {
                    -1
                }

                if (read < 0) {
                    if (!shouldBeListening.get()) break
                    consecutiveReadErrors++
                    Log.w(TAG, "Silent AudioRecord read error: $read (count=$consecutiveReadErrors)")
                    if (consecutiveReadErrors >= 6) {
                        _isListeningFlow.value = false
                        mainHandler.postDelayed({
                            if (shouldBeListening.get()) {
                                startSilentVadCapture()
                            }
                        }, 1400L)
                        break
                    }
                    try { Thread.sleep(25L) } catch (_: InterruptedException) { break }
                    continue
                } else if (read == 0) {
                    if (!shouldBeListening.get()) break
                    try { Thread.sleep(15L) } catch (_: InterruptedException) { break }
                    continue
                }
                consecutiveReadErrors = 0

                // Feed Clap & Whistle phone finder even while Zoya is sleeping (0 extra mic overhead!)
                ZoyaRemoteBluetoothLightManager.processMicFrameForClapAndWhistle(
                    context = appCtx,
                    buffer = frame,
                    length = read,
                    isSpeakingOrBusy = false
                )

                val nowMs = System.currentTimeMillis()
                val vadOut = processor.process(frame, read, nowMs)

                if (vadOut.isSpeechActive) {
                    if (!inUtterance) {
                        inUtterance = true
                        utteranceBytes.reset()
                        genuineSpeechFrames = 0
                        totalCapturedFrames = 0
                    }

                    if (vadOut.speechRms >= 72.0) {
                        genuineSpeechFrames++
                    }

                    for (pcmFrame in vadOut.framesToSend) {
                        AudioPcmUtils.appendShortsLittleEndian(utteranceBytes, pcmFrame, scratchBytes)
                        totalCapturedFrames++
                    }

                    // Cap single wake utterance check at ~2.2s (110 frames) so "Hey Jervis" verifies promptly
                    if (totalCapturedFrames >= 110) {
                        val wavBytes = utteranceBytes.toByteArray()
                        val validSpeech = genuineSpeechFrames >= 4
                        utteranceBytes.reset()
                        inUtterance = false
                        genuineSpeechFrames = 0
                        totalCapturedFrames = 0
                        processor.softResetGateOnly()
                        if (validSpeech) {
                            dispatchSilentWakeVerification(appCtx, wavBytes)
                        }
                    }
                } else if (inUtterance) {
                    // Utterance ended naturally after silence hangover
                    val wavBytes = utteranceBytes.toByteArray()
                    val validSpeech = genuineSpeechFrames >= 3 && wavBytes.size >= 6_400
                    utteranceBytes.reset()
                    inUtterance = false
                    genuineSpeechFrames = 0
                    totalCapturedFrames = 0
                    if (validSpeech) {
                        dispatchSilentWakeVerification(appCtx, wavBytes)
                    }
                }
            }
        }
    }

    private fun buildSilentAudioRecord(ctx: Context, source: Int, bufBytes: Int): AudioRecord? {
        return try {
            val builder = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(bufBytes)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setContext(ctx)
            }
            val rec = builder.build()
            if (rec.state == AudioRecord.STATE_INITIALIZED) {
                rec
            } else {
                rec.release()
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Silent AudioRecord source=$source failed: ${e.message}")
            null
        }
    }

    private fun dispatchSilentWakeVerification(appCtx: Context, pcmBytes: ByteArray) {
        if (!shouldBeListening.get()) return
        if (!isVerifyingUtterance.compareAndSet(false, true)) {
            // Queue the latest speech clip instead of dropping "Hey Jervis" spoken right after a noise burst
            pendingVerifyPcm = pcmBytes
            return
        }
        val now = System.currentTimeMillis()
        val cooldownWaitMs = (220L - (now - lastVerificationAtMs)).coerceAtLeast(0L)
        lastVerificationAtMs = now + cooldownWaitMs

        val scope = verifyScope
        if (scope == null) {
            isVerifyingUtterance.set(false)
            return
        }

        scope.launch {
            if (cooldownWaitMs > 0L) {
                kotlinx.coroutines.delay(cooldownWaitMs)
            }
            var currentPcm: ByteArray? = pcmBytes
            try {
                while (currentPcm != null && shouldBeListening.get()) {
                    val apiKey = VoicePreviewPlayer.resolveAnyGeminiKey(appCtx)
                    if (apiKey.isEmpty() || !isNetworkConnected(appCtx)) {
                        _lastHeardTextFlow.value = if (apiKey.isEmpty()) {
                            "API key needed for voice wake (Clap/Whistle active)"
                        } else {
                            "Offline — Check internet for voice wake"
                        }
                        break
                    }

                    val transcript = transcribeWakeClipSilently(apiKey, AudioPcmUtils.wrapPcmAsWav(currentPcm))
                    if (!shouldBeListening.get()) break

                    if (!transcript.isNullOrBlank() && !transcript.equals("NOISE", ignoreCase = true)) {
                        _lastHeardTextFlow.value = transcript.take(48)
                        val matched = matchWakePhrase(transcript)
                        if (matched != null) {
                            Log.i(TAG, "Silent VAD Wake-word matched: '$matched' (heard='$transcript')")
                            _lastDetectedPhraseFlow.value = matched
                            _lastHeardTextFlow.value = matched
                            pendingVerifyPcm = null
                            // Synchronously release mic BEFORE waking foreground service
                            stopListeningSync()
                            mainHandler.post {
                                onWakeWordDetected(matched)
                            }
                            break
                        }
                    }

                    currentPcm = pendingVerifyPcm
                    pendingVerifyPcm = null
                    lastVerificationAtMs = System.currentTimeMillis()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Silent wake verification error: ${e.message}")
            } finally {
                isVerifyingUtterance.set(false)
                val leftover = pendingVerifyPcm
                if (leftover != null && shouldBeListening.get()) {
                    pendingVerifyPcm = null
                    dispatchSilentWakeVerification(appCtx, leftover)
                }
            }
        }
    }

    private fun transcribeWakeClipSilently(apiKey: String, wavBytes: ByteArray): String? {
        val result = sttEngine.transcribeWavBytes(
            apiKey = apiKey,
            wavBytes = wavBytes,
            language = ZoyaLanguage.BANGLISH,
            wakeWordMode = true
        ) ?: return null
        return result.text.ifBlank { null }
    }

    private fun isNetworkConnected(ctx: Context): Boolean {
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }
}
