package com.example.live

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
 * Lightweight background wake-word engine active only while Zoya is in Sleep/Standby mode.
 * Listens via Android's built-in SpeechRecognizer on the main thread for:
 *  - "Hey Zoya"
 *  - "Wake up Zoya"
 *  - "Hey Arohi"
 * plus close phonetic / Bangla / Hindi transcription variants.
 */
class ZoyaWakeWordEngine(
    private val context: Context,
    private val onWakeWordDetected: (matchedPhrase: String) -> Unit
) {

    companion object {
        private const val TAG = "ZoyaWakeWord"
        private const val PREFS_NAME = "ZoyaPrefs"
        const val KEY_SLEEP_WAKE_WORD_ENABLED = "zoya_sleep_wake_word_enabled"

        private val _isListeningFlow = MutableStateFlow(false)
        val isListeningFlow: StateFlow<Boolean> = _isListeningFlow.asStateFlow()

        private val _lastDetectedPhraseFlow = MutableStateFlow<String?>(null)
        val lastDetectedPhraseFlow: StateFlow<String?> = _lastDetectedPhraseFlow.asStateFlow()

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

        // Exact & phonetic matches for: "Hey Zoya", "Wake up Zoya", "Hey Arohi"
        private val wakePatterns: List<Pair<String, String>> = listOf(
            // Hey Zoya variants
            "hey zoya" to "Hey Zoya",
            "hey joya" to "Hey Zoya",
            "hey zoia" to "Hey Zoya",
            "hey zoyaa" to "Hey Zoya",
            "hey soya" to "Hey Zoya",
            "hey joia" to "Hey Zoya",
            "hey zoiya" to "Hey Zoya",
            "he zoya" to "Hey Zoya",
            "hay zoya" to "Hey Zoya",
            "hi zoya" to "Hey Zoya",
            "hi joya" to "Hey Zoya",
            "হেই জয়া" to "Hey Zoya",
            "হেই জয়া" to "Hey Zoya",
            "হে জয়া" to "Hey Zoya",
            "হে জয়া" to "Hey Zoya",
            "হে যোয়া" to "Hey Zoya",
            "হাই জয়া" to "Hey Zoya",
            "हे ज़ोया" to "Hey Zoya",
            "हे जोया" to "Hey Zoya",

            // Wake up Zoya variants
            "wake up zoya" to "Wake up Zoya",
            "wakeup zoya" to "Wake up Zoya",
            "wake up joya" to "Wake up Zoya",
            "wakeup joya" to "Wake up Zoya",
            "wake up zoia" to "Wake up Zoya",
            "wake up soya" to "Wake up Zoya",
            "wake zoya" to "Wake up Zoya",
            "makeup zoya" to "Wake up Zoya",
            "ওয়েক আপ জয়া" to "Wake up Zoya",
            "ওয়েক আপ জয়া" to "Wake up Zoya",
            "জেগে ওঠো জয়া" to "Wake up Zoya",
            "वेक अप जोया" to "Wake up Zoya",
            "वेक अप ज़ोया" to "Wake up Zoya",

            // Hey Arohi variants
            "hey arohi" to "Hey Arohi",
            "hey aarohi" to "Hey Arohi",
            "hey arohee" to "Hey Arohi",
            "hey aarohee" to "Hey Arohi",
            "hey rohi" to "Hey Arohi",
            "hey aroi" to "Hey Arohi",
            "hey arushi" to "Hey Arohi",
            "he arohi" to "Hey Arohi",
            "hay arohi" to "Hey Arohi",
            "hi arohi" to "Hey Arohi",
            "hi aarohi" to "Hey Arohi",
            "হেই আরোহী" to "Hey Arohi",
            "হে আরোহী" to "Hey Arohi",
            "হেই আরহি" to "Hey Arohi",
            "হে আরহি" to "Hey Arohi",
            "হাই আরোহী" to "Hey Arohi",
            "हे आरोही" to "Hey Arohi",
            "हे अरोही" to "Hey Arohi",

            // Bonus support when Friday or Jarvis system mode is active
            "hey friday" to "Hey Friday",
            "wake up friday" to "Wake up Friday",
            "hey jarvis" to "Hey Jarvis",
            "wake up jarvis" to "Wake up Jarvis",
            "hey jarvish" to "Hey Jarvis"
        )

        fun matchWakePhrase(rawText: String): String? {
            val normalized = rawText
                .lowercase(Locale.ROOT)
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (normalized.isEmpty()) return null

            for ((pattern, canonical) in wakePatterns) {
                if (normalized.contains(pattern)) {
                    return canonical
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
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(recreateAndRestartRunnable)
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
        mainHandler.post {
            destroyRecognizerOnMain()
        }
    }

    fun destroy() {
        stopListening()
    }

    private fun startRecognitionInternal(recreate: Boolean) {
        if (!shouldBeListening) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Log.w(TAG, "SpeechRecognizer is not available on this device.")
            _isListeningFlow.value = false
            return
        }

        try {
            if (recreate || speechRecognizer == null) {
                destroyRecognizerOnMain()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(recognitionListener)
                }
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                // en-IN recognizes English + Hinglish/Banglish names like Zoya & Arohi accurately
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }

            speechRecognizer?.startListening(intent)
            _isListeningFlow.value = true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start wake-word listening: ${e.message}")
            _isListeningFlow.value = false
            scheduleRestart(delayMs = 1500L, recreate = true)
        }
    }

    private fun destroyRecognizerOnMain() {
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
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(recreateAndRestartRunnable)
        if (recreate) {
            mainHandler.postDelayed(recreateAndRestartRunnable, delayMs)
        } else {
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    private fun inspectCandidates(results: Bundle?) {
        if (!shouldBeListening || results == null) return
        val matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        for (candidate in matches) {
            val matched = matchWakePhrase(candidate)
            if (matched != null) {
                Log.i(TAG, "Wake-word matched: '$matched' (heard='$candidate')")
                _lastDetectedPhraseFlow.value = matched
                shouldBeListening = false
                _isListeningFlow.value = false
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
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {}

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            if (!shouldBeListening) return
            consecutiveErrorCount++
            val needsRecreate = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT ||
                error == SpeechRecognizer.ERROR_AUDIO ||
                consecutiveErrorCount >= 5

            val delayMs = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 400L
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT,
                SpeechRecognizer.ERROR_AUDIO -> 1400L
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    shouldBeListening = false
                    _isListeningFlow.value = false
                    return
                }
                else -> (900L * consecutiveErrorCount.coerceAtMost(4))
            }
            scheduleRestart(delayMs = delayMs, recreate = needsRecreate)
        }

        override fun onResults(results: Bundle?) {
            inspectCandidates(results)
            if (shouldBeListening) {
                scheduleRestart(delayMs = 350L, recreate = false)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            inspectCandidates(partialResults)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
