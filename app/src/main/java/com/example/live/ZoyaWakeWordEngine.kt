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
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.features.ZoyaRemoteBluetoothLightManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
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
 *  3. Only when genuine human speech is detected (~200ms+ vocal energy), buffers the utterance
 *     (including a 480ms pre-roll so "Hey" is never clipped) and verifies via ultra-fast
 *     Gemini Flash audio transcription for:
 *      - "Hey Zoya"
 *      - "Wake up Zoya"
 *      - "Hey Arohi"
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

        // Layer 1: Direct exact & South-Asian ASR phonetic phrase matches
        private val wakePatterns: List<Pair<String, String>> = listOf(
            // --- Wake up Zoya variants (check before Hey Zoya) ---
            "wake up zoya" to "Wake up Zoya",
            "wake up zoyaa" to "Wake up Zoya",
            "wakeup zoya" to "Wake up Zoya",
            "weak up zoya" to "Wake up Zoya",
            "weak up joya" to "Wake up Zoya",
            "wake up joya" to "Wake up Zoya",
            "wakeup joya" to "Wake up Zoya",
            "wake up zoia" to "Wake up Zoya",
            "wake up zoiya" to "Wake up Zoya",
            "wake up joia" to "Wake up Zoya",
            "wake up soya" to "Wake up Zoya",
            "wake up so ya" to "Wake up Zoya",
            "wake up saw ya" to "Wake up Zoya",
            "wake up sawyer" to "Wake up Zoya",
            "wake up zoey" to "Wake up Zoya",
            "wake up zoe" to "Wake up Zoya",
            "wake up joey" to "Wake up Zoya",
            "wake up jaya" to "Wake up Zoya",
            "wake up zaya" to "Wake up Zoya",
            "wake up ziya" to "Wake up Zoya",
            "wake up jiya" to "Wake up Zoya",
            "wake up choya" to "Wake up Zoya",
            "wake up shoya" to "Wake up Zoya",
            "wake up roya" to "Wake up Zoya",
            "wake zoya" to "Wake up Zoya",
            "wake joya" to "Wake up Zoya",
            "woke up zoya" to "Wake up Zoya",
            "woke up joya" to "Wake up Zoya",
            "makeup zoya" to "Wake up Zoya",
            "makeup joya" to "Wake up Zoya",
            "backup zoya" to "Wake up Zoya",
            "pick up zoya" to "Wake up Zoya",
            "take up zoya" to "Wake up Zoya",
            "break up zoya" to "Wake up Zoya",
            "wake of zoya" to "Wake up Zoya",
            "ওয়েক আপ জয়া" to "Wake up Zoya",
            "ওয়েক আপ জয়া" to "Wake up Zoya",
            "ওয়েক আপ জয়া" to "Wake up Zoya",
            "ওয়েক আপ জয়া" to "Wake up Zoya",
            "ওয়েক আপ যোয়া" to "Wake up Zoya",
            "ওয়েক আপ যোয়া" to "Wake up Zoya",
            "ওয়েক আপ জোয়া" to "Wake up Zoya",
            "ওয়েক আপ জোয়া" to "Wake up Zoya",
            "জেগে ওঠো জয়া" to "Wake up Zoya",
            "জেগে ওঠো জয়া" to "Wake up Zoya",
            "জেগে ওঠো যোয়া" to "Wake up Zoya",
            "জাগো জয়া" to "Wake up Zoya",
            "জাগো জয়া" to "Wake up Zoya",
            "জাগো যোয়া" to "Wake up Zoya",
            "वेक अप जोया" to "Wake up Zoya",
            "वेक अप ज़ोया" to "Wake up Zoya",
            "जागो जोया" to "Wake up Zoya",
            "उठो जोया" to "Wake up Zoya",

            // --- Hey Zoya variants ---
            "hey zoya" to "Hey Zoya",
            "hey joya" to "Hey Zoya",
            "hey zoia" to "Hey Zoya",
            "hey zoyaa" to "Hey Zoya",
            "hey soya" to "Hey Zoya",
            "hey so ya" to "Hey Zoya",
            "hey saw ya" to "Hey Zoya",
            "hey sawyer" to "Hey Zoya",
            "hey joia" to "Hey Zoya",
            "hey zoiya" to "Hey Zoya",
            "hey zoey" to "Hey Zoya",
            "hey zoe" to "Hey Zoya",
            "hey joey" to "Hey Zoya",
            "hey jaya" to "Hey Zoya",
            "hey zaya" to "Hey Zoya",
            "hey ziya" to "Hey Zoya",
            "hey jiya" to "Hey Zoya",
            "hey zia" to "Hey Zoya",
            "hey choya" to "Hey Zoya",
            "hey shoya" to "Hey Zoya",
            "hey roya" to "Hey Zoya",
            "hey doya" to "Hey Zoya",
            "hey zoyer" to "Hey Zoya",
            "hey zoy" to "Hey Zoya",
            "he zoya" to "Hey Zoya",
            "he joya" to "Hey Zoya",
            "he zoey" to "Hey Zoya",
            "hay zoya" to "Hey Zoya",
            "hay joya" to "Hey Zoya",
            "hi zoya" to "Hey Zoya",
            "hi joya" to "Hey Zoya",
            "hi zoey" to "Hey Zoya",
            "hi zoe" to "Hey Zoya",
            "hi jaya" to "Hey Zoya",
            "ok zoya" to "Hey Zoya",
            "okay zoya" to "Hey Zoya",
            "ok joya" to "Hey Zoya",
            "ei zoya" to "Hey Zoya",
            "ei joya" to "Hey Zoya",
            "a zoya" to "Hey Zoya",
            "a joya" to "Hey Zoya",
            "ezoya" to "Hey Zoya",
            "হেই জয়া" to "Hey Zoya",
            "হেই জয়া" to "Hey Zoya",
            "হেই যোয়া" to "Hey Zoya",
            "হেই যোয়া" to "Hey Zoya",
            "হেই জোয়া" to "Hey Zoya",
            "হেই জোয়া" to "Hey Zoya",
            "হে জয়া" to "Hey Zoya",
            "হে জয়া" to "Hey Zoya",
            "হে যোয়া" to "Hey Zoya",
            "হে যোয়া" to "Hey Zoya",
            "হে জোয়া" to "Hey Zoya",
            "হে জোয়া" to "Hey Zoya",
            "হাই জয়া" to "Hey Zoya",
            "হাই জয়া" to "Hey Zoya",
            "এই জয়া" to "Hey Zoya",
            "এই জয়া" to "Hey Zoya",
            "ও জয়া" to "Hey Zoya",
            "ও জয়া" to "Hey Zoya",
            "हे ज़ोया" to "Hey Zoya",
            "हे जोया" to "Hey Zoya",
            "हाय जोया" to "Hey Zoya",
            "हाय ज़ोया" to "Hey Zoya",

            // --- Hey Arohi variants ---
            "hey arohi" to "Hey Arohi",
            "hey aarohi" to "Hey Arohi",
            "hey arohee" to "Hey Arohi",
            "hey aarohee" to "Hey Arohi",
            "hey rohi" to "Hey Arohi",
            "hey ruhi" to "Hey Arohi",
            "hey ruhie" to "Hey Arohi",
            "hey aroi" to "Hey Arohi",
            "hey aaroi" to "Hey Arohi",
            "hey arhi" to "Hey Arohi",
            "hey aarhi" to "Hey Arohi",
            "hey aroshi" to "Hey Arohi",
            "hey arushi" to "Hey Arohi",
            "hey aarushi" to "Hey Arohi",
            "hey orohi" to "Hey Arohi",
            "hey urohi" to "Hey Arohi",
            "hey harohi" to "Hey Arohi",
            "hey aroy" to "Hey Arohi",
            "hey arui" to "Hey Arohi",
            "hey a rohi" to "Hey Arohi",
            "hey arrow he" to "Hey Arohi",
            "hey arrow hi" to "Hey Arohi",
            "hey are he" to "Hey Arohi",
            "hey a ro hi" to "Hey Arohi",
            "he arohi" to "Hey Arohi",
            "he aarohi" to "Hey Arohi",
            "he rohi" to "Hey Arohi",
            "hay arohi" to "Hey Arohi",
            "hay aarohi" to "Hey Arohi",
            "hi arohi" to "Hey Arohi",
            "hi aarohi" to "Hey Arohi",
            "hi rohi" to "Hey Arohi",
            "hi ruhi" to "Hey Arohi",
            "ok arohi" to "Hey Arohi",
            "okay arohi" to "Hey Arohi",
            "ei arohi" to "Hey Arohi",
            "a arohi" to "Hey Arohi",
            "a rohi" to "Hey Arohi",
            "হেই আরোহী" to "Hey Arohi",
            "হেই আরোহি" to "Hey Arohi",
            "হে আরোহী" to "Hey Arohi",
            "হে আরোহি" to "Hey Arohi",
            "হেই আরহি" to "Hey Arohi",
            "হে আরহি" to "Hey Arohi",
            "হাই আরোহী" to "Hey Arohi",
            "হাই আরোহি" to "Hey Arohi",
            "এই আরোহী" to "Hey Arohi",
            "এই আরোহি" to "Hey Arohi",
            "ও আরোহী" to "Hey Arohi",
            "हे आरोही" to "Hey Arohi",
            "हे अरोही" to "Hey Arohi",
            "हाय आरोही" to "Hey Arohi",
            "हाय अरोही" to "Hey Arohi"
        )

        private val wakePrefixTokens = setOf(
            "wake", "wakeup", "weak", "woke", "makeup", "backup", "pick", "take", "break",
            "jago", "jege", "ওয়েক", "ওয়েক", "জেগে", "জাগো"
        )
        private val greetingPrefixTokens = setOf(
            "hey", "he", "hay", "hai", "hi", "ok", "okay", "o", "ei", "ey", "aye", "a", "eh", "oh", "oi", "oye",
            "হেই", "হে", "হাই", "এই", "ও", "हे", "हाय"
        )
        private val zoyaFuzzyStems = listOf(
            "zoya", "joya", "zoia", "zoiya", "joia", "soya", "zoey", "joey", "jaya", "zaya", "ziya", "jiya",
            "choya", "shoya", "roya", "doya", "zoyer", "sawyer", "juya", "zuya"
        )
        private val arohiFuzzyStems = listOf(
            "arohi", "aarohi", "arohee", "aarohee", "aroi", "aaroi", "arhi", "aarhi",
            "rohi", "ruhi", "ruhie", "aroshi", "arushi", "aarushi", "orohi", "urohi", "harohi", "aroy", "arui"
        )

        private val standaloneZoyaTokens = setOf(
            "zoya", "joya", "zoia", "zoiya", "zoyaa", "জয়া", "জয়া", "যোয়া", "যোয়া", "জোয়া", "জোয়া", "जोया", "ज़ोया"
        )
        private val standaloneArohiTokens = setOf(
            "arohi", "aarohi", "arohee", "aarohee", "আরোহী", "আরোহি", "আরহি", "অরোহী", "অরোহি", "आरोही", "अरोही"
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

        private fun matchesAnyStem(token: String, stems: List<String>): Boolean {
            if (token.length < 3) return false
            for (stem in stems) {
                if (token == stem) return true
                if (token.length >= 4 && stem.length >= 4 && abs(token.length - stem.length) <= 1) {
                    if (editDistance(token, stem) <= 1) return true
                }
            }
            return false
        }

        fun matchWakePhrase(rawText: String, customAssistantName: String = "Zoya"): String? {
            val normalized = rawText
                .lowercase(Locale.ROOT)
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (normalized.isEmpty()) return null

            val cleanCustom = customAssistantName
                .lowercase(Locale.ROOT)
                .replace(Regex("[^\\p{L}\\p{N}]"), "")
                .trim()
            if (cleanCustom.length >= 2 && cleanCustom != "zoya" && cleanCustom != "arohi") {
                for (prefix in greetingPrefixTokens) {
                    if (normalized.contains("$prefix $cleanCustom")) {
                        return "Hey ${customAssistantName.trim()}"
                    }
                }
                for (prefix in wakePrefixTokens) {
                    if (normalized.contains("$prefix $cleanCustom") || normalized.contains("$prefix up $cleanCustom")) {
                        return "Wake up ${customAssistantName.trim()}"
                    }
                }
            }

            // Layer 1: Direct exact & phonetic phrase matches
            for ((pattern, canonical) in wakePatterns) {
                if (normalized.contains(pattern)) {
                    return canonical
                }
            }

            // Layer 2: Token-level fuzzy/phonetic matching (allows 0-2 gap words)
            val tokens = normalized.split(' ').filter { it.isNotEmpty() }
            for (i in tokens.indices) {
                val t = tokens[i]
                val isWake = t in wakePrefixTokens
                val isGreet = t in greetingPrefixTokens
                if (!isWake && !isGreet) continue

                val maxLookAhead = (i + 3).coerceAtMost(tokens.lastIndex)
                for (j in (i + 1)..maxLookAhead) {
                    val candidate = tokens[j]
                    if (candidate == "up" || candidate == "of") continue
                    if (cleanCustom.length >= 3 && (candidate == cleanCustom || editDistance(candidate, cleanCustom) <= 1)) {
                        return if (isWake) "Wake up ${customAssistantName.trim()}" else "Hey ${customAssistantName.trim()}"
                    }
                    if (matchesAnyStem(candidate, zoyaFuzzyStems) || candidate in standaloneZoyaTokens) {
                        return if (isWake) "Wake up Zoya" else "Hey Zoya"
                    }
                    if (matchesAnyStem(candidate, arohiFuzzyStems) || candidate in standaloneArohiTokens) {
                        return "Hey Arohi"
                    }
                }
            }

            // Layer 3: Clipped-prefix rescue for short wake utterances
            if (tokens.size <= 3) {
                for (token in tokens) {
                    if (token in standaloneZoyaTokens) {
                        return "Hey Zoya"
                    }
                    if (token in standaloneArohiTokens ||
                        (token.length >= 5 && (editDistance(token, "arohi") <= 1 || editDistance(token, "aarohi") <= 1))
                    ) {
                        return "Hey Arohi"
                    }
                }
            }

            return null
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .build()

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

    @Volatile
    private var cachedEndpointKey: String = ""

    @Volatile
    private var cachedEndpointMode: String = "" // "gemini" or "vertex"

    @Volatile
    private var activeTranscribeCall: Call? = null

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
        try {
            activeTranscribeCall?.cancel()
        } catch (_: Exception) {}
        activeTranscribeCall = null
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
            preRollFramesCount = 22, // 440ms pre-roll keeps leading "Hey"/"Wake" crisp and unclipped
            speechHangoverMs = 300L, // Keeps "Wake up Zoya" together with faster end-of-phrase detection
            minOnsetFrames = 2
        )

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

                    if (vadOut.speechRms >= 85.0) {
                        genuineSpeechFrames++
                    }

                    for (pcmFrame in vadOut.framesToSend) {
                        AudioPcmUtils.appendShortsLittleEndian(utteranceBytes, pcmFrame, scratchBytes)
                        totalCapturedFrames++
                    }

                    // Cap single wake utterance check at ~2.6s (130 frames) so continuous chatter verifies promptly
                    if (totalCapturedFrames >= 130) {
                        val wavBytes = utteranceBytes.toByteArray()
                        val validSpeech = genuineSpeechFrames >= 5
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
                    // Utterance ended naturally after 450ms silence hangover
                    val wavBytes = utteranceBytes.toByteArray()
                    val validSpeech = genuineSpeechFrames >= 4 && wavBytes.size >= 8_000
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
        val now = System.currentTimeMillis()
        if (!isVerifyingUtterance.compareAndSet(false, true)) {
            // Queue the latest speech clip instead of dropping "Wake up Zoya" spoken right after a noise burst
            pendingVerifyPcm = pcmBytes
            return
        }
        if (now - lastVerificationAtMs < 350L) {
            isVerifyingUtterance.set(false)
            pendingVerifyPcm = pcmBytes
            return
        }
        lastVerificationAtMs = now

        val scope = verifyScope
        if (scope == null) {
            isVerifyingUtterance.set(false)
            return
        }

        scope.launch {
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
                        val customAssistantName = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
                        val matched = matchWakePhrase(transcript, customAssistantName)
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
        val wavBase64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
        val attempts = listOf(
            "gemini-3.8-flash" to false,
            "gemini-3.5-flash-lite" to false,
            "gemini-2.5-flash" to true,
            "gemini-2.5-flash" to false,
            "gemini-2.0-flash" to false
        )
        val isAq = VoicePreviewPlayer.isAqApiKey(apiKey)

        // Google AI Studio AQ. keys work natively on generativelanguage.googleapis.com;
        // Vertex-only AQ. keys use aiplatform.googleapis.com. Try cached mode first, then fallback.
        val endpointOrder = if (!isAq) {
            listOf("gemini")
        } else if (cachedEndpointKey == apiKey && cachedEndpointMode == "vertex") {
            listOf("vertex", "gemini")
        } else {
            listOf("gemini", "vertex")
        }

        for (endpointMode in endpointOrder) {
            var authRejectedEndpoint = false
            for ((modelId, includeThinking) in attempts) {
                val payload = buildJsonObject {
                    putJsonArray("contents") {
                        add(buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(buildJsonObject {
                                    put(
                                        "text",
                                        "Transcribe ONLY the exact short words spoken in this audio clip (English, Bengali, or Hindi) on one brief line, paying close attention to wake phrases like 'Hey Zoya', 'Wake up Zoya', or 'Hey Arohi'. If there is only background noise, coughing, or no clear speech, reply strictly: NOISE"
                                    )
                                })
                                add(buildJsonObject {
                                    putJsonObject("inlineData") {
                                        put("mimeType", "audio/wav")
                                        put("data", wavBase64)
                                    }
                                })
                            }
                        })
                    }
                    putJsonObject("generationConfig") {
                        put("temperature", 0.0)
                        put("maxOutputTokens", 28)
                        if (includeThinking) {
                            putJsonObject("thinkingConfig") {
                                put("thinkingBudget", 0)
                            }
                        }
                    }
                }

                val reqBuilder = when {
                    endpointMode == "vertex" -> Request.Builder()
                        .url("https://aiplatform.googleapis.com/v1beta1/publishers/google/models/$modelId:generateContent")
                        .header("x-goog-api-key", apiKey)
                    isAq -> Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent")
                        .header("x-goog-api-key", apiKey)
                    else -> Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$apiKey")
                }

                val req = reqBuilder
                    .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                try {
                    val call = httpClient.newCall(req)
                    activeTranscribeCall = call
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) {
                            Log.w(TAG, "Silent wake HTTP ${resp.code} ($endpointMode/$modelId)")
                            // If this endpoint rejected the key (401/403), switch to next endpoint immediately
                            if (resp.code == 401 || resp.code == 403) {
                                authRejectedEndpoint = true
                                break
                            }
                            return@use
                        }
                        cachedEndpointKey = apiKey
                        cachedEndpointMode = endpointMode
                        val body = resp.body?.string().orEmpty()
                        val root = json.parseToJsonElement(body).jsonObject
                        val text = root["candidates"]
                            ?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("content")
                            ?.jsonObject?.get("parts")
                            ?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("text")
                            ?.jsonPrimitive?.content
                            ?.trim()
                        if (!text.isNullOrBlank()) {
                            return text
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Silent wake HTTP error ($endpointMode/$modelId): ${e.message}")
                } finally {
                    activeTranscribeCall = null
                }
                if (authRejectedEndpoint) break
            }
        }
        return null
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
