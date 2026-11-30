package com.example.live

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * High-accuracy, self-healing background wake-word engine active while Zoya is in Sleep/Standby mode.
 * Listens via Android SpeechRecognizer (with automatic API 31+ on-device fallback on network issues
 * and hang watchdog recovery) for:
 *  - "Hey Zoya"
 *  - "Wake up Zoya"
 *  - "Hey Arohi"
 * across English, Banglish/Indian-English phonetic variants, Bengali, and Hindi transcriptions.
 */
class ZoyaWakeWordEngine(
    private val context: Context,
    private val onWakeWordDetected: (matchedPhrase: String) -> Unit
) {

    companion object {
        private const val TAG = "ZoyaWakeWord"
        private const val PREFS_NAME = "ZoyaPrefs"
        private const val EXTRA_UNSTABLE_TEXT = "android.speech.extra.UNSTABLE_TEXT"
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
            "wakeup zoya" to "Wake up Zoya",
            "wake up joya" to "Wake up Zoya",
            "wakeup joya" to "Wake up Zoya",
            "wake up zoia" to "Wake up Zoya",
            "wake up zoiya" to "Wake up Zoya",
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
            "জেগে ওঠো জয়া" to "Wake up Zoya",
            "জেগে ওঠো জয়া" to "Wake up Zoya",
            "জাগো জয়া" to "Wake up Zoya",
            "জাগো জয়া" to "Wake up Zoya",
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
            "wake", "wakeup", "woke", "makeup", "backup", "pick", "take", "break", "jago", "jege"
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

        // High-confidence standalone name tokens used when Android clips the leading "Hey"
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
                if (token.length >= 4 && stem.length >= 4 && kotlin.math.abs(token.length - stem.length) <= 1) {
                    if (editDistance(token, stem) <= 1) return true
                }
            }
            return false
        }

        fun matchWakePhrase(rawText: String): String? {
            val normalized = rawText
                .lowercase(Locale.ROOT)
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (normalized.isEmpty()) return null

            // Layer 1: Direct exact & phonetic phrase matches
            for ((pattern, canonical) in wakePatterns) {
                if (normalized.contains(pattern)) {
                    return canonical
                }
            }

            // Layer 2: Token-level fuzzy/phonetic matching (allows 0-2 gap words like "wake up zoya")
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
                    if (matchesAnyStem(candidate, zoyaFuzzyStems) || candidate in standaloneZoyaTokens) {
                        return if (isWake) "Wake up Zoya" else "Hey Zoya"
                    }
                    if (matchesAnyStem(candidate, arohiFuzzyStems) || candidate in standaloneArohiTokens) {
                        return "Hey Arohi"
                    }
                }
            }

            // Layer 3: Clipped-prefix rescue (when SpeechRecognizer clips leading "Hey" on short utterances)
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
    private var speechRecognizer: SpeechRecognizer? = null

    @Volatile
    private var shouldBeListening = false

    @Volatile
    private var isRestartScheduled = false

    private var consecutiveErrorCount = 0
    private var networkErrorCount = 0
    private var sessionCycleCount = 0
    private var preferOnDeviceFallback = false

    private val restartRunnable = Runnable {
        isRestartScheduled = false
        if (shouldBeListening) {
            startRecognitionInternal(recreate = false)
        }
    }

    private val recreateAndRestartRunnable = Runnable {
        isRestartScheduled = false
        if (shouldBeListening) {
            startRecognitionInternal(recreate = true)
        }
    }

    // Watchdog guarantees SpeechRecognizer never hangs silently after onEndOfSpeech or OEM stalls
    private val watchdogRunnable = Runnable {
        if (!shouldBeListening) return@Runnable
        Log.w(TAG, "Wake-word watchdog triggered — recreating SpeechRecognizer cleanly.")
        isRestartScheduled = false
        startRecognitionInternal(recreate = true)
    }

    private fun armWatchdog(timeoutMs: Long) {
        mainHandler.removeCallbacks(watchdogRunnable)
        if (shouldBeListening) {
            mainHandler.postDelayed(watchdogRunnable, timeoutMs)
        }
    }

    fun startListening() {
        if (!isEnabled(context)) {
            Log.i(TAG, "Wake-word disabled in preferences; skipping start.")
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            Log.w(TAG, "Missing RECORD_AUDIO permission for wake-word listener.")
            return
        }

        shouldBeListening = true
        consecutiveErrorCount = 0
        networkErrorCount = 0
        sessionCycleCount = 0
        preferOnDeviceFallback = false
        isRestartScheduled = false
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(recreateAndRestartRunnable)
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.post {
            if (!shouldBeListening) return@post
            startRecognitionInternal(recreate = true)
        }
    }

    fun stopListening() {
        shouldBeListening = false
        isRestartScheduled = false
        _isListeningFlow.value = false
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(recreateAndRestartRunnable)
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.post {
            destroyRecognizerOnMain()
        }
    }

    fun destroy() {
        stopListening()
    }

    private fun createBestSpeechRecognizer(): SpeechRecognizer? {
        val useOnDevice = preferOnDeviceFallback &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

        if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return try {
                Log.i(TAG, "Using Android On-Device SpeechRecognizer for wake-word.")
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } catch (e: Exception) {
                Log.w(TAG, "On-device recognizer creation failed, falling back to default: ${e.message}")
                SpeechRecognizer.createSpeechRecognizer(context)
            }
        }

        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            return SpeechRecognizer.createSpeechRecognizer(context)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            return try {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private fun startRecognitionInternal(recreate: Boolean) {
        if (!shouldBeListening) return

        sessionCycleCount++
        val forceRecreate = recreate || speechRecognizer == null || sessionCycleCount >= 5
        if (forceRecreate) {
            sessionCycleCount = 0
        }

        try {
            if (forceRecreate) {
                destroyRecognizerOnMain()
                val created = createBestSpeechRecognizer()
                if (created == null) {
                    Log.w(TAG, "No SpeechRecognizer available on this device.")
                    _isListeningFlow.value = false
                    return
                }
                speechRecognizer = created.apply {
                    setRecognitionListener(recognitionListener)
                }
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                // en-IN recognizes English + Banglish/Hinglish names like Zoya & Arohi accurately
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 8)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 3500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                if (preferOnDeviceFallback) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
            }

            speechRecognizer?.startListening(intent)
            _isListeningFlow.value = true
            armWatchdog(14_000L)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start wake-word listening: ${e.message}")
            _isListeningFlow.value = false
            scheduleRestart(delayMs = 1200L, recreate = true)
        }
    }

    private fun destroyRecognizerOnMain() {
        try {
            speechRecognizer?.stopListening()
        } catch (_: Exception) {}
        try {
            speechRecognizer?.cancel()
        } catch (_: Exception) {}
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {}
        speechRecognizer = null
    }

    private fun scheduleRestart(delayMs: Long, recreate: Boolean) {
        if (!shouldBeListening || isRestartScheduled) return
        isRestartScheduled = true
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(recreateAndRestartRunnable)
        if (recreate) {
            mainHandler.postDelayed(recreateAndRestartRunnable, delayMs)
        } else {
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    private fun extractAllCandidates(bundle: Bundle?): List<String> {
        if (bundle == null) return emptyList()
        val stable = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        val unstable = bundle.getStringArrayList(EXTRA_UNSTABLE_TEXT).orEmpty()
        val combined = mutableListOf<String>()

        // Combine stable + unstable live text first (critical for instant partial wake-word match!)
        if (stable.isNotEmpty() && unstable.isNotEmpty()) {
            val merged = "${stable.first()} ${unstable.first()}".trim()
            if (merged.isNotEmpty()) combined.add(merged)
        }
        for (s in stable) {
            if (s.isNotBlank()) combined.add(s)
        }
        for (u in unstable) {
            if (u.isNotBlank()) combined.add(u)
        }
        return combined
    }

    private fun inspectCandidates(results: Bundle?) {
        if (!shouldBeListening || results == null) return
        val candidates = extractAllCandidates(results)
        if (candidates.isEmpty()) return

        val preview = candidates.firstOrNull()?.trim().orEmpty()
        if (preview.isNotEmpty()) {
            _lastHeardTextFlow.value = preview.take(48)
        }

        for (candidate in candidates) {
            val matched = matchWakePhrase(candidate)
            if (matched != null) {
                Log.i(TAG, "Wake-word matched: '$matched' (heard='$candidate')")
                _lastDetectedPhraseFlow.value = matched
                _lastHeardTextFlow.value = matched
                shouldBeListening = false
                isRestartScheduled = false
                _isListeningFlow.value = false
                mainHandler.removeCallbacks(watchdogRunnable)
                mainHandler.removeCallbacks(restartRunnable)
                mainHandler.removeCallbacks(recreateAndRestartRunnable)
                destroyRecognizerOnMain()
                onWakeWordDetected(matched)
                return
            }
        }
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            consecutiveErrorCount = 0
            _isListeningFlow.value = true
            armWatchdog(14_000L)
        }

        override fun onBeginningOfSpeech() {
            armWatchdog(10_000L)
        }

        override fun onRmsChanged(rmsdB: Float) {}

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            // If results/error stall after speech ends, watchdog recovers within 4.5s
            armWatchdog(4_500L)
        }

        override fun onError(error: Int) {
            if (!shouldBeListening) return
            mainHandler.removeCallbacks(watchdogRunnable)
            consecutiveErrorCount++

            if (error == SpeechRecognizer.ERROR_NETWORK ||
                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                error == SpeechRecognizer.ERROR_SERVER
            ) {
                networkErrorCount++
                if (networkErrorCount >= 2 &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
                ) {
                    preferOnDeviceFallback = true
                }
            } else if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            ) {
                networkErrorCount = 0
            }

            val needsRecreate = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT ||
                error == SpeechRecognizer.ERROR_AUDIO ||
                error == SpeechRecognizer.ERROR_SERVER ||
                error == SpeechRecognizer.ERROR_NETWORK ||
                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                consecutiveErrorCount >= 3

            val delayMs = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 320L
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT,
                SpeechRecognizer.ERROR_AUDIO -> 950L
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    shouldBeListening = false
                    _isListeningFlow.value = false
                    return
                }
                else -> (800L * consecutiveErrorCount.coerceAtMost(3))
            }
            scheduleRestart(delayMs = delayMs, recreate = needsRecreate)
        }

        override fun onResults(results: Bundle?) {
            mainHandler.removeCallbacks(watchdogRunnable)
            networkErrorCount = 0
            consecutiveErrorCount = 0
            inspectCandidates(results)
            if (shouldBeListening) {
                scheduleRestart(delayMs = 280L, recreate = false)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            armWatchdog(9_000L)
            inspectCandidates(partialResults)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
