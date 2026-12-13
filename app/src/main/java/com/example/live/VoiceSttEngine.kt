package com.example.live

import android.util.Base64
import android.util.Log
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
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class SttTranscriptionResult(
    val text: String,
    val modelUsed: String,
    val endpointMode: String,
    val isNoiseOrEmpty: Boolean = text.isBlank()
)

fun interface SttHttpExecutor {
    fun execute(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String,
        onCallCreated: (Call?) -> Unit
    ): SttHttpResponse
}

data class SttHttpResponse(
    val code: Int,
    val body: String,
    val errorMessage: String? = null
) {
    val isSuccessful: Boolean get() = code in 200..299
}

/**
 * Speech-to-Text engine backed primarily by `gemini-3.5-transcribe` with fast fallback
 * to `gemini-3.8-flash` and `gemini-2.5-flash` if a key/endpoint rejects the primary model.
 *
 * Tuned for Bangladeshi & Indian Bangla, Banglish (Romanized Bengali), English, and Hindi
 * conversational speech with phone contact vocabulary hints and background noise rejection.
 */
class VoiceSttEngine(
    private val httpClient: OkHttpClient = defaultClient,
    private val executor: SttHttpExecutor? = null
) {
    companion object {
        private const val TAG = "ZoyaVoiceStt"
        const val PRIMARY_STT_MODEL = "gemini-3.5-transcribe"
        private val FALLBACK_MODELS = listOf(
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-2.0-flash"
        )

        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .build()
        }

        private val json = Json { ignoreUnknownKeys = true }

        @Volatile
        private var cachedWorkingModelKey: String = ""

        @Volatile
        private var cachedWorkingModel: String = ""

        @Volatile
        private var cachedEndpointKey: String = ""

        @Volatile
        private var cachedEndpointMode: String = "gemini"

        internal fun resetEndpointCacheForTest() {
            cachedWorkingModelKey = ""
            cachedWorkingModel = ""
            cachedEndpointKey = ""
            cachedEndpointMode = "gemini"
        }

        fun extractTranscriptText(responseJson: String): String? {
            return runCatching {
                val root = json.parseToJsonElement(responseJson).jsonObject
                val parts = root["candidates"]
                    ?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("content")
                    ?.jsonObject?.get("parts")
                    ?.jsonArray
                    ?: return null
                buildString {
                    for (part in parts) {
                        val t = part.jsonObject["text"]?.jsonPrimitive?.content.orEmpty()
                        if (t.isNotBlank()) {
                            if (isNotEmpty()) append(' ')
                            append(t.trim())
                        }
                    }
                }.trim().ifBlank { null }
            }.getOrNull()
        }

        fun normalizeTranscript(raw: String?): String? {
            val cleaned = raw
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.removeSurrounding("\"")
                ?.trim()
                .orEmpty()
            if (cleaned.isEmpty()) return null
            if (cleaned.equals("NOISE", ignoreCase = true) ||
                cleaned.equals("[NOISE]", ignoreCase = true) ||
                cleaned.equals("SILENCE", ignoreCase = true) ||
                cleaned.equals("[SILENCE]", ignoreCase = true) ||
                cleaned.equals("(silence)", ignoreCase = true) ||
                cleaned.equals("<noise>", ignoreCase = true)
            ) {
                return null
            }
            // Strip accidental leading/trailing sound tags like [laughter] or (noise)
            val stripped = cleaned
                .replace(Regex("^\\[[^\\]]{1,24}]\\s*"), "")
                .replace(Regex("\\s*\\[[^\\]]{1,24}]$"), "")
                .trim()
            return stripped.ifBlank { null }
        }
    }

    private val activeCallRef = AtomicReference<Call?>(null)

    fun cancelActive() {
        activeCallRef.getAndSet(null)?.let { call ->
            runCatching { call.cancel() }
        }
    }

    fun transcribePcm16(
        apiKey: String,
        pcm16Bytes: ByteArray,
        sampleRate: Int = 16000,
        language: ZoyaLanguage = ZoyaLanguage.BANGLISH,
        contactHints: List<String> = emptyList(),
        wakeWordMode: Boolean = false,
        recentContext: List<String> = emptyList()
    ): SttTranscriptionResult? {
        if (pcm16Bytes.isEmpty()) return null
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        if (!VoicePreviewPlayer.isValidGeminiKey(cleanedKey)) return null

        val wavBytes = AudioPcmUtils.wrapPcmAsWav(pcm16Bytes, sampleRate = sampleRate, channels = 1, bitsPerSample = 16)
        return transcribeWavBytes(
            apiKey = cleanedKey,
            wavBytes = wavBytes,
            language = language,
            contactHints = contactHints,
            wakeWordMode = wakeWordMode,
            recentContext = recentContext
        )
    }

    fun transcribeWavBytes(
        apiKey: String,
        wavBytes: ByteArray,
        language: ZoyaLanguage = ZoyaLanguage.BANGLISH,
        contactHints: List<String> = emptyList(),
        wakeWordMode: Boolean = false,
        recentContext: List<String> = emptyList()
    ): SttTranscriptionResult? {
        if (wavBytes.size <= 44) return null
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        if (!VoicePreviewPlayer.isValidGeminiKey(cleanedKey)) return null

        val audioBase64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
        val prompt = buildSttPrompt(language, contactHints, wakeWordMode, recentContext)
        val isAq = VoicePreviewPlayer.isAqApiKey(cleanedKey)
        val endpointOrder = when {
            !isAq -> listOf("gemini")
            cachedEndpointKey == cleanedKey && cachedEndpointMode == "vertex" -> listOf("vertex", "gemini")
            else -> listOf("gemini", "vertex")
        }

        val modelOrder = buildList {
            if (cachedWorkingModelKey == cleanedKey && cachedWorkingModel.isNotBlank()) {
                add(cachedWorkingModel)
            }
            if (PRIMARY_STT_MODEL !in this) {
                add(PRIMARY_STT_MODEL)
            }
            for (fb in FALLBACK_MODELS) {
                if (fb !in this) add(fb)
            }
        }

        for (endpointMode in endpointOrder) {
            var authRejectedEndpoint = false
            for (modelId in modelOrder) {
                val includeThinkingFirst = modelId == "gemini-2.5-flash"
                var payload = buildSttRequestPayload(
                    prompt = prompt,
                    wavBase64 = audioBase64,
                    modelId = modelId,
                    wakeWordMode = wakeWordMode,
                    includeThinkingDisable = includeThinkingFirst
                )

                var response = executeRequest(
                    endpointMode = endpointMode,
                    modelId = modelId,
                    apiKey = cleanedKey,
                    jsonBody = payload
                )

                if (response.code == 400 && includeThinkingFirst) {
                    payload = buildSttRequestPayload(
                        prompt = prompt,
                        wavBase64 = audioBase64,
                        modelId = modelId,
                        wakeWordMode = wakeWordMode,
                        includeThinkingDisable = false
                    )
                    response = executeRequest(
                        endpointMode = endpointMode,
                        modelId = modelId,
                        apiKey = cleanedKey,
                        jsonBody = payload
                    )
                }

                if (!response.isSuccessful) {
                    Log.w(TAG, "STT HTTP ${response.code} ($endpointMode/$modelId): ${response.errorMessage ?: response.body.take(140)}")
                    if (response.code == 401 || response.code == 403) {
                        authRejectedEndpoint = true
                        break
                    }
                    continue
                }

                cachedEndpointKey = cleanedKey
                cachedEndpointMode = endpointMode
                cachedWorkingModelKey = cleanedKey
                cachedWorkingModel = modelId

                val rawText = extractTranscriptText(response.body)
                val normalized = normalizeTranscript(rawText)
                return SttTranscriptionResult(
                    text = normalized.orEmpty(),
                    modelUsed = modelId,
                    endpointMode = endpointMode,
                    isNoiseOrEmpty = normalized.isNullOrBlank()
                )
            }
            if (authRejectedEndpoint) continue
        }
        return null
    }

    internal fun buildSttPrompt(
        language: ZoyaLanguage,
        contactHints: List<String>,
        wakeWordMode: Boolean,
        recentContext: List<String> = emptyList()
    ): String {
        if (wakeWordMode) {
            return "Transcribe ONLY the exact short spoken words in this audio clip (English, Bangla, Banglish, or Hindi) on one brief line. Pay very close attention to the wake phrase 'Hey Jervis' (commonly pronounced 'Hey Jarvis', 'হেই জার্ভিস', or 'হে জারভিস'). If the speaker says anything sounding like 'Hey Jervis' or 'Hey Jarvis', transcribe it cleanly as 'Hey Jervis'. Do not translate or explain. If there is only background noise, breathing, coughing, or silence, reply strictly: NOISE"
        }

        val vocabHint = if (contactHints.isNotEmpty()) {
            " Phone contacts if spoken: ${contactHints.take(40).joinToString(", ")}."
        } else {
            ""
        }

        val cleanContext = recentContext
            .map { it.replace(Regex("\\s+"), " ").trim().take(120) }
            .filter { it.isNotEmpty() && !it.startsWith("System:") }
            .takeLast(2)
        val contextHint = if (cleanContext.isNotEmpty()) {
            " Recent dialogue context (use ONLY to disambiguate homophones or follow-up names/replies; NEVER invent unspoken words from context): ${cleanContext.joinToString(" | ")}."
        } else {
            ""
        }

        val langFocus = when (language) {
            ZoyaLanguage.BANGLA -> "Primary spoken language is Bengali (Bangla), possibly mixed with English/Banglish words. Output Bangla words naturally in Bengali script or as spoken."
            ZoyaLanguage.BANGLISH -> "Primary spoken language is conversational Banglish (Bangla mixed with everyday English). Preserve natural Banglish/Bangla words accurately."
            ZoyaLanguage.ENGLISH -> "Primary spoken language is English, possibly mixed with Bangla or South Asian names."
            ZoyaLanguage.HINDI -> "Primary spoken language is Hindi, possibly mixed with English words."
        }

        val domainVocab = "Common terms/apps if spoken: Zoya, WhatsApp, Messenger, Telegram, YouTube, Facebook, Instagram, TikTok, Imo, bKash, Nagad, Chrome, Settings, Screen Share, Touch Guard, Auto Reply, Reminder, Alarm."

        return "Transcribe the user's exact spoken utterance accurately in one clean line without commentary, timestamps, or translation. " +
            "$langFocus Preserve spoken digits, times, phone numbers, and names faithfully. " +
            "Handle Bangladeshi/South Asian pronunciation accurately (e.g., kholo/bondho koro/pathao/jalao/nebao/chole jao/ghumao/hisab/mone rakho). " +
            "$domainVocab$vocabHint$contextHint " +
            "If there is only silence, cough, TV/fan noise, or unintelligible noise with no human speech, reply strictly: NOISE"
    }

    internal fun buildSttRequestPayload(
        prompt: String,
        wavBase64: String,
        modelId: String,
        wakeWordMode: Boolean,
        includeThinkingDisable: Boolean = (modelId == "gemini-2.5-flash")
    ): String {
        val maxTokens = if (wakeWordMode) 28 else 220
        return buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", prompt) })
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
                put("maxOutputTokens", maxTokens)
                if (includeThinkingDisable) {
                    putJsonObject("thinkingConfig") {
                        put("thinkingBudget", 0)
                    }
                }
            }
        }.toString()
    }

    private fun executeRequest(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String
    ): SttHttpResponse {
        if (executor != null) {
            return executor.execute(endpointMode, modelId, apiKey, jsonBody) { call ->
                activeCallRef.set(call)
            }
        }
        return try {
            val req = AudioPcmUtils.buildGeminiRestGenerateRequest(
                endpointMode = endpointMode,
                modelId = modelId,
                apiKey = apiKey,
                jsonBody = jsonBody
            )
            val call = httpClient.newCall(req)
            activeCallRef.set(call)
            call.execute().use { resp ->
                SttHttpResponse(
                    code = resp.code,
                    body = resp.body?.string().orEmpty()
                )
            }
        } catch (e: Exception) {
            SttHttpResponse(
                code = -1,
                body = "",
                errorMessage = e.message ?: "Network error"
            )
        } finally {
            activeCallRef.set(null)
        }
    }
}
