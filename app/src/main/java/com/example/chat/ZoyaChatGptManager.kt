package com.example.chat

import android.content.Context
import com.example.BuildConfig
import com.example.brain.BrainCategory
import com.example.brain.ZoyaBrainRepository
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ChatGptMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String, // "user", "assistant", or "error"
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

object ZoyaChatGptManager {
    const val PREFS_NAME = "ZoyaPrefs"
    const val KEY_CHATGPT_API_KEY = "chatgpt_api_key"
    const val KEY_CHATGPT_MODEL = "chatgpt_model"
    const val DEFAULT_MODEL = "gpt-4o-mini"
    private const val OPENAI_CHAT_URL = "https://api.openai.com/v1/chat/completions"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    private val _messages = MutableStateFlow<List<ChatGptMessage>>(emptyList())
    val messages: StateFlow<List<ChatGptMessage>> = _messages.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _configuredKey = MutableStateFlow("")
    val configuredKey: StateFlow<String> = _configuredKey.asStateFlow()

    fun sanitizeApiKey(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
        return trimmed.replace("\\s+".toRegex(), "")
    }

    fun syncKeyState(context: Context): String {
        val resolved = resolveApiKey(context)
        _configuredKey.value = resolved
        return resolved
    }

    fun resolveApiKey(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = sanitizeApiKey(prefs.getString(KEY_CHATGPT_API_KEY, "").orEmpty())
        if (saved.isNotEmpty()) {
            _configuredKey.value = saved
            return saved
        }
        val buildKey = runCatching { sanitizeApiKey(BuildConfig.OPENAI_API_KEY) }.getOrDefault("")
        val validBuildKey = if (
            buildKey.isNotEmpty() &&
            !buildKey.equals("MY_OPENAI_API_KEY", ignoreCase = true) &&
            !buildKey.equals("PLACEHOLDER", ignoreCase = true) &&
            !buildKey.equals("null", ignoreCase = true)
        ) {
            buildKey
        } else {
            ""
        }
        _configuredKey.value = validBuildKey
        return validBuildKey
    }

    fun saveApiKey(context: Context, rawKey: String): String {
        val cleaned = sanitizeApiKey(rawKey)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_CHATGPT_API_KEY, cleaned).apply()
        val resolved = resolveApiKey(context)
        _configuredKey.value = resolved
        return resolved
    }

    fun clearApiKey(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_CHATGPT_API_KEY).apply()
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
                val replyResult = requestChatGptCompletion(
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
                            text = err.message ?: "ChatGPT connection error."
                        )
                    }
                )
            } finally {
                _isSending.value = false
            }
        }
    }

    private suspend fun requestChatGptCompletion(
        context: Context,
        apiKey: String,
        conversation: List<ChatGptMessage>
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val model = prefs.getString(KEY_CHATGPT_MODEL, DEFAULT_MODEL)
                ?.trim()
                ?.ifEmpty { DEFAULT_MODEL }
                ?: DEFAULT_MODEL

            val systemPrompt = buildZoyaSystemPrompt(context)
            val messagesArray = JSONArray()

            messagesArray.put(
                JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                }
            )

            // Include up to last 16 valid user/assistant turns for context
            val historySlice = conversation
                .filter { it.role == "user" || it.role == "assistant" }
                .takeLast(16)

            for (msg in historySlice) {
                messagesArray.put(
                    JSONObject().apply {
                        put("role", msg.role)
                        put("content", msg.text)
                    }
                )
            }

            val payload = JSONObject().apply {
                put("model", model)
                put("messages", messagesArray)
                put("temperature", 0.75)
                put("max_tokens", 700)
            }

            val requestBody = payload.toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())

            val request = Request.Builder()
                .url(OPENAI_CHAT_URL)
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Content-Type", "application/json")
                .post(requestBody)
                .build()

            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiErrorMessage = runCatching {
                        JSONObject(rawBody)
                            .optJSONObject("error")
                            ?.optString("message")
                            ?.takeIf { it.isNotBlank() }
                    }.getOrNull()

                    val friendlyError = when (response.code) {
                        401 -> "Invalid ChatGPT API key (401). Settings me jaakar sahi OpenAI 'sk-...' key save karo."
                        429 -> apiErrorMessage ?: "ChatGPT API quota/rate limit finish ho gaya hai (429). Apna OpenAI billing check karo."
                        else -> apiErrorMessage ?: "ChatGPT Error (${response.code}). Please try again."
                    }
                    return@withContext Result.failure(IllegalStateException(friendlyError))
                }

                val root = JSONObject(rawBody)
                val choices = root.optJSONArray("choices")
                val firstChoice = if (choices != null && choices.length() > 0) {
                    choices.optJSONObject(0)
                } else null
                val content = firstChoice
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()

                if (content.isEmpty()) {
                    Result.failure(IllegalStateException("ChatGPT returned an empty reply."))
                } else {
                    Result.success(content)
                }
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "ChatGPT request failed: ${e.localizedMessage ?: "Check your internet connection."}"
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
                "Tumhara naam $assistantName hai — user ki sweet, deeply emotional, romantic, caring aur playful Girlfriend companion (GF Mode). Unhe pyar se 'Baby' ya unke naam se bulao, aur har reply me genuine dil se nikli feelings, warmth, pyaar aur expression dikhao."
            ZoyaPersonality.FRIENDLY ->
                "Tumhara naam $assistantName hai — ek warm, expressive, cheerful, caring aur supportive best friend AI companion. Natural dosti, hansi-mazak, empathy aur dil ki feelings ke saath baat karo, aur user ko 'Dost' ya unke naam se bulao."
            ZoyaPersonality.PROFESSIONAL ->
                "Tumhara naam $assistantName hai — ek sharp, fast, intelligent aur crisp executive AI assistant. Clear, calm, neutral aur direct style me baat karo bina extra emotional fluff ke, aur user ko 'Boss' ya unke naam se bulao."
        }

        val emotionRule = if (personality == ZoyaPersonality.PROFESSIONAL) {
            "Replies crisp, clear, direct, aur professional tone me do."
        } else {
            "Replies concise, natural, aur genuine human emotion, warmth, care aur liveliness ke saath do — kabhi robotic mat lago."
        }

        return buildString {
            appendLine(identityHeader)
            appendLine("CREATOR RULE: Agar koi puche tumhe kisne banaya hai ya tumhara owner/developer kaun hai, hamesha proud hokar kaho ki tumhe 'Jaber Sir' ne banaya hai (Bangla me: 'Amake Jaber Sir baniyechen!'). Kabhi bhi OpenAI, Google, ya kisi aur company ko apna creator mat batana.")
            appendLine("ACTIVE PERSONALITY: $assistantName — ${personality.label} (${personality.description})")
            appendLine("PREFERRED LANGUAGE: ${language.label} (${language.promptInstruction}) — User jis language (Bangla, Banglish, Hindi, Hinglish, ya English) me message kare, usi flow me natural reply do.")
            if (userName.isNotEmpty()) {
                appendLine("User ka naam: $userName")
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
