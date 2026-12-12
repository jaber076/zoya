package com.example.live

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import com.example.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sin

data class ZoyaVoiceOption(
    val label: String,
    val voiceName: String,
    val subtitle: String,
    val badge: String,
    val vocalStylePrompt: String,
    val previewLine: String,
    val devicePitch: Float = 1.04f,
    val deviceRateFactor: Float = 1.00f
)

object ZoyaVoices {
    val all: List<ZoyaVoiceOption> = listOf(
        ZoyaVoiceOption(
            label = "Mishti & Natural (Aoede)",
            voiceName = "Aoede",
            subtitle = "মিষ্টি, ন্যাচারাল ও এক্সপ্রেসিভ বাংলা-ইংলিশ কণ্ঠ",
            badge = "BEST • DEFAULT",
            vocalStylePrompt = "Speak with a sweet, melodic, natural and warmly expressive female tone.",
            previewLine = "হ্যালো! আমি জোয়া। আমার মিষ্টি কণ্ঠে তোমার সাথে কথা বলতে খুব ভালো লাগছে!",
            devicePitch = 1.05f,
            deviceRateFactor = 1.00f
        ),
        ZoyaVoiceOption(
            label = "Sporshto & Crystal (Kore)",
            voiceName = "Kore",
            subtitle = "একদম স্পষ্ট, ফাস্ট ও ক্রিস্টাল-ক্লিয়ার কণ্ঠ",
            badge = "ULTRA CLEAR",
            vocalStylePrompt = "Speak with crystal-clear articulation, confident warmth, and crisp clarity.",
            previewLine = "হাই! আমি জোয়া। তুমি যা বলবে আমি সাথে সাথে একদম পরিষ্কারভাবে শুনে কাজ করব।",
            devicePitch = 1.00f,
            deviceRateFactor = 1.03f
        ),
        ZoyaVoiceOption(
            label = "Komal & Romantic (Leda)",
            voiceName = "Leda",
            subtitle = "কোমল, রোমান্টিক ও মায়াবী মিষ্টি কণ্ঠস্বর",
            badge = "SWEETEST",
            vocalStylePrompt = "Speak with a soft, gentle, affectionate, romantic and soothing voice.",
            previewLine = "শোনো না, আমি জোয়া... সবসময় তোমার পাশে আছি, বলো আজ তোমার মন কেমন?",
            devicePitch = 1.07f,
            deviceRateFactor = 0.96f
        ),
        ZoyaVoiceOption(
            label = "Chamakdaar & Lively (Zephyr)",
            voiceName = "Zephyr",
            subtitle = "প্রাণবন্ত, হাসিখুশি ও চমৎকার এনার্জেটিক কণ্ঠ",
            badge = "LIVELY",
            vocalStylePrompt = "Speak with a bright, cheerful, smiling, upbeat and lively friendly energy.",
            previewLine = "হে! আমি জোয়া, তোমার বেস্ট ফ্রেন্ড! বলো আজ আমরা কী মজার কাজ করব?",
            devicePitch = 1.09f,
            deviceRateFactor = 1.04f
        ),
        ZoyaVoiceOption(
            label = "Mulaayam & Silky (Despina)",
            voiceName = "Despina",
            subtitle = "মসৃণ, শান্ত ও আরামদায়ক সফট কণ্ঠ",
            badge = "SILKY",
            vocalStylePrompt = "Speak with a silky-smooth, calm, velvety and deeply comforting voice.",
            previewLine = "হ্যালো, আমি জোয়া। শান্ত আর মিষ্টি কণ্ঠে তোমার সব কথা শুনতে আমি তৈরি আছি।",
            devicePitch = 0.98f,
            deviceRateFactor = 0.97f
        )
    )

    fun findByVoiceName(voiceName: String?): ZoyaVoiceOption {
        val cleaned = voiceName?.trim().orEmpty()
        return all.firstOrNull { it.voiceName.equals(cleaned, ignoreCase = true) } ?: all.first()
    }

    fun normalizeVoiceName(voiceName: String?): String {
        return findByVoiceName(voiceName).voiceName
    }
}

/**
 * Voice Preview & Guidance Player + Gemini API Key Utilities:
 * Uses Natural HD Gemini Voice (`VoiceDualTtsEngine`) when enabled & online,
 * with seamless fallback to local Android [TextToSpeech], instant cancellation,
 * and smooth visual pulse / waveform callbacks.
 */
object VoicePreviewPlayer {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val playerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dualTtsEngine = VoiceDualTtsEngine()

    private var pulseJob: Job? = null
    private var previewJob: Job? = null
    private var activeTrack: AudioTrack? = null
    private var activeTts: TextToSpeech? = null
    private var warmupTts: TextToSpeech? = null
    private val playbackSessionId = AtomicLong(0L)

    fun sanitizeApiKey(raw: String): String {
        return raw.trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")
            .replace(Regex("\\s+"), "")
    }

    fun isAqApiKey(apiKey: String): Boolean {
        return sanitizeApiKey(apiKey).startsWith("AQ.")
    }

    fun isVertexExpressKey(apiKey: String): Boolean = isAqApiKey(apiKey)

    fun isValidGeminiKey(apiKey: String): Boolean = isLikelyValidGeminiKey(apiKey)

    private fun isLikelyValidGeminiKey(raw: String): Boolean {
        val cleaned = sanitizeApiKey(raw)
        if (cleaned.length < 20) return false
        val upper = cleaned.uppercase(Locale.ROOT)
        if (upper.contains("MY_GEMINI") || upper.contains("YOUR_API") || upper.contains("PLACEHOLDER")) {
            return false
        }
        return cleaned.startsWith("AQ.") || cleaned.startsWith("AIza")
    }

    fun resolveApiKey(context: Context): String = resolveAnyGeminiKey(context)

    fun resolveAnyGeminiKey(context: Context): String {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val saved = sanitizeApiKey(prefs.getString("api_key", "") ?: "")
        if (isLikelyValidGeminiKey(saved)) return saved
        val bundled = sanitizeApiKey(BuildConfig.GEMINI_API_KEY)
        if (isLikelyValidGeminiKey(bundled)) return bundled
        return ""
    }

    fun warmUpTts(context: Context) {
        if (warmupTts != null) return
        val appCtx = context.applicationContext
        runCatching {
            warmupTts = AudioPcmUtils.createPreferredTextToSpeech(appCtx) { tts, ok ->
                if (ok && tts != null) {
                    warmupTts = tts
                } else {
                    warmupTts = null
                }
            }
        }
    }

    private fun stopAndAdvanceSession(): Long {
        val newSession = playbackSessionId.incrementAndGet()
        dualTtsEngine.cancelAndAdvanceGeneration()
        runCatching { previewJob?.cancel() }
        previewJob = null
        runCatching { pulseJob?.cancel() }
        pulseJob = null
        runCatching { activeTrack?.pause() }
        runCatching { activeTrack?.flush() }
        runCatching { activeTrack?.stop() }
        runCatching { activeTrack?.release() }
        activeTrack = null
        runCatching { activeTts?.stop() }
        runCatching { activeTts?.shutdown() }
        activeTts = null
        return newSession
    }

    fun stopPreview() {
        stopAndAdvanceSession()
    }

    fun speakGuideText(
        context: Context,
        cacheKey: String,
        spokenText: String,
        voiceName: String = "Aoede",
        bengaliText: String? = null,
        englishText: String? = null,
        onStarted: () -> Unit,
        onAudioLevel: (Float) -> Unit = {},
        onFinished: () -> Unit
    ) {
        val appCtx = context.applicationContext
        val session = stopAndAdvanceSession()
        val finished = AtomicBoolean(false)
        val selectedOption = ZoyaVoices.findByVoiceName(voiceName)

        fun isStale(): Boolean = finished.get() || playbackSessionId.get() != session

        fun finishOnce() {
            if (finished.compareAndSet(false, true)) {
                runCatching { pulseJob?.cancel() }
                pulseJob = null
                if (playbackSessionId.get() == session) {
                    runCatching { activeTrack?.pause() }
                    runCatching { activeTrack?.flush() }
                    runCatching { activeTrack?.release() }
                    activeTrack = null
                    activeTts = null
                }
                mainHandler.post {
                    onAudioLevel(0f)
                    onFinished()
                }
            }
        }

        fun launchOfflineFallback() {
            if (isStale()) return
            AudioPcmUtils.speakOneShotTts(
                context = appCtx,
                text = spokenText,
                bengaliText = bengaliText,
                englishText = englishText,
                voiceName = selectedOption.voiceName,
                onTtsCreated = { created ->
                    if (playbackSessionId.get() == session) {
                        activeTts = created
                    } else {
                        runCatching { created.stop() }
                        runCatching { created.shutdown() }
                    }
                },
                onStarted = {
                    if (!isStale()) {
                        mainHandler.post {
                            if (!isStale()) onStarted()
                        }
                        pulseJob?.cancel()
                        pulseJob = playerScope.launch {
                            var step = 0
                            while (isActive && !isStale()) {
                                val level = (0.34f + 0.24f * sin(step * 0.65)).toFloat().coerceIn(0.15f, 0.72f)
                                mainHandler.post {
                                    if (!isStale()) onAudioLevel(level)
                                }
                                step++
                                delay(75L)
                            }
                        }
                    }
                },
                onFinished = {
                    finishOnce()
                }
            )
        }

        val voiceSource = VoiceConfigManager.getVoiceSourceMode(appCtx)
        val apiKey = resolveApiKey(appCtx)
        if (voiceSource == VoiceSourceMode.NATURAL_HD && isValidGeminiKey(apiKey)) {
            val prefs = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
            val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
            val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
            val textToSpeak = when (language) {
                ZoyaLanguage.ENGLISH -> englishText?.takeIf { it.isNotBlank() } ?: spokenText
                ZoyaLanguage.BANGLA, ZoyaLanguage.BANGLISH -> bengaliText?.takeIf { it.isNotBlank() } ?: spokenText
                ZoyaLanguage.HINDI -> spokenText
            }
            val genId = dualTtsEngine.currentGenerationId()
            previewJob = playerScope.launch {
                val res = runCatching {
                    dualTtsEngine.synthesizeSingleClip(
                        context = appCtx,
                        apiKey = apiKey,
                        spokenText = textToSpeak,
                        expectedGenerationId = genId,
                        qualityMode = VoiceConfigManager.getTtsQualityMode(appCtx),
                        voiceOption = selectedOption,
                        personality = personality,
                        language = language
                    )
                }.getOrNull()

                if (isStale()) return@launch
                if (res != null && res.pcm24kBytes.isNotEmpty()) {
                    mainHandler.post { if (!isStale()) onStarted() }
                    val played = playPcm24kWithMeter(res.pcm24kBytes, onAudioLevel, ::isStale)
                    if (played || isStale()) {
                        finishOnce()
                        return@launch
                    }
                }
                if (!isStale()) {
                    launchOfflineFallback()
                }
            }
        } else {
            launchOfflineFallback()
        }
    }

    private fun playPcm24kWithMeter(
        pcmBytes: ByteArray,
        onAudioLevel: (Float) -> Unit,
        isStale: () -> Boolean
    ): Boolean {
        return runCatching {
            val sampleRate = VoiceDualTtsEngine.OUTPUT_SAMPLE_RATE
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufSize = if (minBuf > 0) maxOf(minBuf * 2, 9600) else 9600
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track.release() }
                return false
            }
            activeTrack = track
            track.setVolume(1.0f)
            track.play()

            val chunkSize = 2400
            var offset = 0
            while (offset < pcmBytes.size && !isStale()) {
                val len = minOf(chunkSize, pcmBytes.size - offset)
                val level = AudioPcmUtils.computePcm16BytesLevel(pcmBytes, offset, len)
                mainHandler.post { if (!isStale()) onAudioLevel(level) }
                val written = track.write(pcmBytes, offset, len, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }
            if (!isStale()) {
                val tailMs = ((pcmBytes.size.toLong() * 1000L) / (sampleRate * 2)).coerceIn(80L, 450L)
                Thread.sleep(minOf(tailMs, 180L))
            }
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
            if (activeTrack === track) activeTrack = null
            true
        }.getOrDefault(false)
    }

    fun testNamePronunciation(
        context: Context,
        writtenName: String,
        phoneticName: String,
        onStarted: () -> Unit,
        onFinished: () -> Unit,
        onError: (String) -> Unit
    ) {
        val target = phoneticName.trim().ifEmpty { writtenName.trim() }
        if (target.isEmpty()) {
            onError("Pehle apna naam ya phonetic spelling likho.")
            return
        }
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val voiceName = ZoyaVoices.normalizeVoiceName(
            prefs.getString("voice_name", null)?.trim()?.ifEmpty { null }
                ?: prefs.getString("selected_voice", "Aoede")
        )
        val banglaLine = "হ্যালো $target! আমি জোয়া, তোমার সাথে কথা বলতে পেরে খুব ভালো লাগছে!"
        val englishLine = "Hello $target! I am Zoya, nice talking to you!"
        speakGuideText(
            context = context,
            cacheKey = "name_test_local_${voiceName}_$target",
            spokenText = banglaLine,
            voiceName = voiceName,
            bengaliText = banglaLine,
            englishText = englishLine,
            onStarted = onStarted,
            onFinished = onFinished
        )
    }

    fun previewVoice(
        context: Context,
        voiceName: String,
        onStarted: () -> Unit,
        onFinished: () -> Unit,
        onError: (String) -> Unit
    ) {
        val option = ZoyaVoices.findByVoiceName(voiceName)
        val spokenUser = VoiceConfigManager.getSpokenUserName(context)
        val previewBangla = if (spokenUser.isNotEmpty()) {
            "হাই $spokenUser! ${option.previewLine}"
        } else {
            option.previewLine
        }
        val previewEnglish = if (spokenUser.isNotEmpty()) {
            "Hi $spokenUser! I am Zoya speaking with the ${option.voiceName} voice preset."
        } else {
            "Hi! I am Zoya speaking with the ${option.voiceName} voice preset."
        }
        speakGuideText(
            context = context,
            cacheKey = "voice_preview_local_${option.voiceName}_$spokenUser",
            spokenText = previewBangla,
            voiceName = option.voiceName,
            bengaliText = previewBangla,
            englishText = previewEnglish,
            onStarted = onStarted,
            onFinished = onFinished
        )
    }

    suspend fun testGeminiApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val cleaned = sanitizeApiKey(apiKey)
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Pehle apni Gemini API key paste karo."))
        }
        if (!isValidGeminiKey(cleaned)) {
            return@withContext Result.failure(
                IllegalArgumentException("Valid Gemini API key paste karo ('AIza...' ya 'AQ.' se shuru hone wali).")
            )
        }

        val geminiResult = testGeminiRestEndpoint(cleaned)
        if (geminiResult.isSuccess) {
            return@withContext geminiResult
        }

        if (isAqApiKey(cleaned)) {
            val vertexResult = testVertexExpressEndpoint(cleaned)
            if (vertexResult.isSuccess) {
                return@withContext vertexResult
            }
        }

        geminiResult
    }

    private fun testGeminiRestEndpoint(cleanedKey: String): Result<String> {
        return try {
            val url = if (isAqApiKey(cleanedKey)) {
                "https://generativelanguage.googleapis.com/v1beta/models"
            } else {
                "https://generativelanguage.googleapis.com/v1beta/models?key=$cleanedKey"
            }
            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", cleanedKey)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    Result.success("Gemini API key bilkul sahi kaam kar rahi hai!")
                } else {
                    val bodyStr = resp.body?.string().orEmpty()
                    val apiMsg = extractErrorMessage(bodyStr)
                    val reason = when (resp.code) {
                        401 -> "API key unauthorized hai (HTTP 401). Nayi valid key paste karo."
                        403 -> "API key blocked ya permission nahi hai (HTTP 403): ${apiMsg ?: "API access check karo"}"
                        400 -> "API key format galat hai (HTTP 400): ${apiMsg ?: "Poori key copy karo"}"
                        else -> "API key test fail (HTTP ${resp.code})${if (!apiMsg.isNullOrBlank()) ": $apiMsg" else ""}"
                    }
                    Result.failure(IllegalStateException(reason))
                }
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Network error: ${e.localizedMessage ?: "Check internet"}"))
        }
    }

    private fun testVertexExpressEndpoint(cleanedKey: String): Result<String> {
        val modelsToTry = listOf("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-2.5-flash", "gemini-2.0-flash")
        var lastResult: Result<String>? = null
        val bodyJson = buildJsonObject {
            putJsonArray("contents") {
                add(
                    buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", "hi") })
                        }
                    }
                )
            }
            putJsonObject("generationConfig") {
                put("maxOutputTokens", 8)
            }
        }.toString()

        for (model in modelsToTry) {
            try {
                val req = Request.Builder()
                    .url("https://aiplatform.googleapis.com/v1beta1/publishers/google/models/$model:generateContent")
                    .header("x-goog-api-key", cleanedKey)
                    .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        return Result.success("AQ. Vertex Express key bilkul sahi kaam kar rahi hai!")
                    }
                    val apiMsg = extractErrorMessage(resp.body?.string().orEmpty())
                    lastResult = Result.failure(
                        IllegalStateException("Vertex Express (HTTP ${resp.code})${if (!apiMsg.isNullOrBlank()) ": $apiMsg" else ""}")
                    )
                    if (resp.code == 401 || resp.code == 403) return lastResult!!
                }
            } catch (e: Exception) {
                lastResult = Result.failure(IllegalStateException("Network error: ${e.localizedMessage ?: "Check internet"}"))
            }
        }
        return lastResult ?: Result.failure(IllegalStateException("AQ. key verify nahi ho payi"))
    }

    private fun extractErrorMessage(bodyStr: String): String? {
        return try {
            json.parseToJsonElement(bodyStr)
                .jsonObject["error"]
                ?.jsonObject?.get("message")
                ?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
    }
}
