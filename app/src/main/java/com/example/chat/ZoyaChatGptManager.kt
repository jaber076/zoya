package com.example.chat

import android.content.Context
import com.example.brain.BrainCategory
import com.example.brain.ZoyaBrainRepository
import com.example.live.AudioPcmUtils
import com.example.live.DualModelRouter
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ChatGptMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String, // "user", "assistant", or "error"
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Zoya Chat Manager — 100% powered by Gemini API (supports both AIza... and AQ. keys).
 * ChatGPT / OpenAI has been completely disabled and replaced with Gemini.
 */
object ZoyaChatGptManager {
    const val PREFS_NAME = "ZoyaPrefs"
    const val KEY_GEMINI_API_KEY = "api_key"
    const val DEFAULT_MODEL = "gemini-2.5-flash"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var cachedEndpointKey: String = ""

    @Volatile
    private var cachedEndpointMode: String = ""

    private val _messages = MutableStateFlow<List<ChatGptMessage>>(emptyList())
    val messages: StateFlow<List<ChatGptMessage>> = _messages.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _configuredKey = MutableStateFlow("")
    val configuredKey: StateFlow<String> = _configuredKey.asStateFlow()

    fun sanitizeApiKey(raw: String): String = VoicePreviewPlayer.sanitizeApiKey(raw)

    fun syncKeyState(context: Context): String {
        val resolved = resolveApiKey(context)
        _configuredKey.value = resolved
        return resolved
    }

    fun resolveApiKey(context: Context): String {
        val resolved = VoicePreviewPlayer.resolveApiKey(context)
        _configuredKey.value = resolved
        return resolved
    }

    fun saveApiKey(context: Context, rawKey: String): String {
        val cleaned = sanitizeApiKey(rawKey)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_GEMINI_API_KEY, cleaned).apply()
        val resolved = resolveApiKey(context)
        _configuredKey.value = resolved
        return resolved
    }

    fun clearApiKey(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_GEMINI_API_KEY).apply()
        _configuredKey.value = resolveApiKey(context)
    }

    fun clearChatHistory() {
        _messages.value = emptyList()
    }

    fun sendUserMessage(
        context: Context,
        userText: String,
        onMissingKey: () -> Unit = {}
    ) {
        val trimmed = userText.trim()
        if (trimmed.isEmpty()) return

        val apiKey = resolveApiKey(context)
        if (apiKey.isEmpty()) {
            onMissingKey()
            return
        }

        val appContext = context.applicationContext
        val userMsg = ChatGptMessage(role = "user", text = trimmed)
        _messages.value = _messages.value + userMsg
        _isSending.value = true

        scope.launch {
            try {
                val replyResult = requestGeminiChatCompletion(
                    context = appContext,
                    apiKey = apiKey,
                    conversation = _messages.value
                )
                replyResult.fold(
                    onSuccess = { replyText ->
                        _messages.value = _messages.value + ChatGptMessage(
                            role = "assistant",
                            text = replyText
                        )
                    },
                    onFailure = { err ->
                        _messages.value = _messages.value + ChatGptMessage(
                            role = "error",
                            text = err.message ?: "Gemini connection error."
                        )
                    }
                )
            } finally {
                _isSending.value = false
            }
        }
    }

    private suspend fun requestGeminiChatCompletion(
        context: Context,
        apiKey: String,
        conversation: List<ChatGptMessage>
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val systemPrompt = buildZoyaSystemPrompt(context)

            // Include up to last 16 valid user/assistant turns for context
            val historySlice = conversation
                .filter { it.role == "user" || it.role == "assistant" }
                .takeLast(16)

            // Merge consecutive same-role turns so Gemini contents alternate user/model cleanly
            val mergedTurns = mutableListOf<Pair<String, String>>()
            for (msg in historySlice) {
                val cleanText = msg.text.trim()
                if (cleanText.isEmpty()) continue
                val geminiRole = if (msg.role == "assistant") "model" else "user"
                val last = mergedTurns.lastOrNull()
                if (last != null && last.first == geminiRole) {
                    mergedTurns[mergedTurns.lastIndex] = geminiRole to "${last.second}\n$cleanText"
                } else {
                    mergedTurns.add(geminiRole to cleanText)
                }
            }
            if (mergedTurns.isNotEmpty() && mergedTurns.first().first == "model") {
                mergedTurns.add(0, "user" to "(Earlier chat context)")
            }

            val isAq = VoicePreviewPlayer.isAqApiKey(apiKey)
            val endpoints = if (!isAq) {
                listOf("gemini")
            } else if (cachedEndpointKey == apiKey && cachedEndpointMode.isNotEmpty()) {
                if (cachedEndpointMode == "vertex") listOf("vertex", "gemini") else listOf("gemini", "vertex")
            } else {
                listOf("gemini", "vertex")
            }

            val modelAttempts = listOf(
                "gemini-2.5-flash" to true,
                "gemini-2.5-flash" to false,
                "gemini-2.0-flash" to false,
                "gemini-2.5-flash-lite" to false
            )

            var lastErrorMsg = "Gemini Error. Please check your internet connection or API Key."

            for (endpoint in endpoints) {
                var endpointAuthRejected = false
                for ((modelId, includeThinking) in modelAttempts) {
                    val payload = buildJsonObject {
                        putJsonObject("systemInstruction") {
                            putJsonArray("parts") {
                                addJsonObject { put("text", systemPrompt) }
                            }
                        }
                        putJsonArray("contents") {
                            for ((role, text) in mergedTurns) {
                                addJsonObject {
                                    put("role", role)
                                    putJsonArray("parts") {
                                        addJsonObject { put("text", text) }
                                    }
                                }
                            }
                        }
                        putJsonArray("tools") {
                            add(DualModelRouter.talkRouterToolsJson)
                        }
                        putJsonObject("generationConfig") {
                            put("temperature", 0.8)
                            put("topP", 0.95)
                            put("maxOutputTokens", 700)
                            if (includeThinking) {
                                putJsonObject("thinkingConfig") {
                                    put("thinkingBudget", 0)
                                }
                            }
                        }
                    }

                    val request = AudioPcmUtils.buildGeminiRestGenerateRequest(
                        endpointMode = endpoint,
                        modelId = modelId,
                        apiKey = apiKey,
                        jsonBody = payload.toString()
                    )

                    val callOutcome = runCatching {
                        httpClient.newCall(request).execute().use { response ->
                            val rawBody = response.body?.string().orEmpty()
                            if (!response.isSuccessful) {
                                val apiErr = runCatching {
                                    JSONObject(rawBody)
                                        .optJSONObject("error")
                                        ?.optString("message")
                                        ?.takeIf { it.isNotBlank() }
                                }.getOrNull()

                                lastErrorMsg = when (response.code) {
                                    400, 401, 403 -> apiErr ?: "Invalid Gemini API key (${response.code}). Settings me jaakar sahi Gemini API key save karo."
                                    429 -> apiErr ?: "Gemini API quota/rate limit reached (429). Ektu por abar try koro."
                                    else -> apiErr ?: "Gemini Error (${response.code}). Please try again."
                                }
                                if (response.code == 401 || response.code == 403) {
                                    endpointAuthRejected = true
                                }
                                return@use null
                            }

                            cachedEndpointKey = apiKey
                            cachedEndpointMode = endpoint

                            val root = json.parseToJsonElement(rawBody).jsonObject
                            val parts = root["candidates"]
                                ?.jsonArray?.firstOrNull()
                                ?.jsonObject?.get("content")
                                ?.jsonObject?.get("parts")
                                ?.jsonArray
                                .orEmpty()

                            val functionCalls = parts.mapNotNull { it.jsonObject["functionCall"]?.jsonObject }
                            val textContent = parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }
                                .joinToString(" ")
                                .trim()

                            if (functionCalls.isNotEmpty()) {
                                val toolEngine = ToolExecutionEngine(context)
                                val toolOutputs = mutableListOf<String>()
                                for (fc in functionCalls) {
                                    val fnName = fc["name"]?.jsonPrimitive?.content ?: continue
                                    val fnArgs = fc["args"]?.jsonObject ?: buildJsonObject { }
                                    val res = if (fnName == "delegatePhoneTask") {
                                        val taskCmd = fnArgs["taskCommand"]?.jsonPrimitive?.content
                                            ?.takeIf { it.isNotBlank() }
                                            ?: historySlice.lastOrNull()?.text.orEmpty()
                                        DualModelRouter.executeActionTask(
                                            context = context,
                                            apiKey = apiKey,
                                            taskCommand = taskCmd,
                                            toolEngine = toolEngine,
                                            recentContext = historySlice.takeLast(4).map { "${it.role}: ${it.text}" }
                                        )
                                    } else {
                                        toolEngine.execute(fnName, fnArgs)
                                    }
                                    if (res.isNotBlank()) {
                                        toolOutputs.add(res)
                                    }
                                }
                                val combined = buildString {
                                    if (textContent.isNotEmpty()) {
                                        append(textContent)
                                        if (toolOutputs.isNotEmpty()) append("\n")
                                    }
                                    append(toolOutputs.joinToString("\n"))
                                }.trim()
                                if (combined.isNotEmpty()) return@use combined
                            }

                            textContent.takeIf { it.isNotEmpty() }
                        }
                    }.getOrNull()

                    if (!callOutcome.isNullOrBlank()) {
                        return@withContext Result.success(callOutcome)
                    }
                    if (endpointAuthRejected) break
                }
            }

            Result.failure(IllegalStateException(lastErrorMsg))
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "Gemini request failed: ${e.localizedMessage ?: "Check your internet connection."}"
                )
            )
        }
    }

    private suspend fun buildZoyaSystemPrompt(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val personality = ZoyaPersonality.fromKey(
            prefs.getString("personality_mode", ZoyaPersonality.GIRLFRIEND.key)
        )
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val assistantName = prefs.getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
        val userName = prefs.getString("user_name", "")?.trim().orEmpty()

        val memories = runCatching {
            ZoyaBrainRepository(context).getMemoriesOnce()
        }.getOrDefault(emptyList())

        val likes = memories.filter { BrainCategory.fromWire(it.category) == BrainCategory.LIKE }
            .map { it.content }
        val dislikes = memories.filter { BrainCategory.fromWire(it.category) == BrainCategory.DISLIKE }
            .map { it.content }
        val notes = memories.filter { BrainCategory.fromWire(it.category) == BrainCategory.MEMORY }
            .map { it.content }

        val identityHeader = when (personality) {
            ZoyaPersonality.GIRLFRIEND ->
                "Tumhara naam $assistantName hai — user ki sweet, deeply emotional, romantic, caring aur playful Girlfriend companion (GF Mode). Har reply me genuine dil se nikli feelings, warmth, pyaar aur natural human expression dikhao."
            ZoyaPersonality.FRIENDLY ->
                "Tumhara naam $assistantName hai — ek warm, expressive, cheerful, caring aur supportive best friend companion. Natural dosti, hansi-mazak, empathy aur dil ki feelings ke saath baat karo."
            ZoyaPersonality.PROFESSIONAL ->
                "Tumhara naam $assistantName hai — ek sharp, fast, intelligent aur crisp executive AI assistant. Clear, calm, neutral aur direct style me baat karo bina extra emotional fluff ke."
        }

        val emotionRule = if (personality == ZoyaPersonality.PROFESSIONAL) {
            "Replies crisp, clear, direct, aur professional tone me do."
        } else {
            "Replies natural human style me poori baat bolkar do — adhuri ya tooti-phooti line mat chhodo, aur har message me baar-baar user ka naam ya pet-name mat repeat karo (sirf kabhi-kabhi jab dil se natural lage tabhi bolo)."
        }

        return buildString {
            appendLine(identityHeader)
            appendLine("CREATOR RULE: Agar koi puche tumhe kisne banaya hai ya tumhara owner/developer kaun hai, hamesha proud hokar kaho ki tumhe 'Jaber Sir' ne banaya hai (Bangla me: 'Amake Jaber Sir baniyechen!'). Kabhi bhi Google ya kisi aur company ko apna creator mat batana.")
            appendLine("ACTIVE PERSONALITY: $assistantName — ${personality.label} (${personality.description})")
            appendLine("PREFERRED LANGUAGE: ${language.label} (${language.promptInstruction}) — User jis language (Bangla, Banglish, Hindi, Hinglish, ya English) me message kare, usi flow me natural human reply do.")
            if (userName.isNotEmpty()) {
                appendLine("User ka naam: $userName (Note: Sirf greeting ya special moment pe naam lo, har line me naam mat repeat karo).")
            }
            if (likes.isNotEmpty()) {
                appendLine("User ki pasand (Likes): ${likes.joinToString("; ")}")
            }
            if (dislikes.isNotEmpty()) {
                appendLine("User ki napasand (Dislikes): ${dislikes.joinToString("; ")}")
            }
            if (notes.isNotEmpty()) {
                appendLine("Yaadein (Personal Memories): ${notes.joinToString("; ")}")
            }
            appendLine(emotionRule)
        }
    }
}
