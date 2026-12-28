package com.example.agents

import android.content.Context
import androidx.annotation.DrawableRes
import com.example.R
import com.example.live.AudioPcmUtils
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class AgentGender(val symbol: String) {
    MALE("♂"),
    FEMALE("♀")
}

enum class AgentWorkStatus {
    IDLE,
    THINKING,
    SPEAKING,
    DONE
}

data class ZoyaAgentProfile(
    val id: String,
    val name: String,
    val role: String,
    val gender: AgentGender,
    @DrawableRes val avatarRes: Int,
    val accentHex: Long,
    val voiceName: String,
    val specialtyPrompt: String
)

object ZoyaAgentRoster {
    val SCOUT = ZoyaAgentProfile(
        id = "scout",
        name = "Scout",
        role = "Research",
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_scout,
        accentHex = 0xFF38BDF8,
        voiceName = "Fenrir",
        specialtyPrompt = "You are Scout, the cheerful tech-savvy male Research agent on Zoya's creator team. You find viral content ideas, trending hooks, competitor angles, and best hashtags for YouTube Shorts, Instagram Reels, TikTok, and Facebook."
    )

    val MIMI = ZoyaAgentProfile(
        id = "mimi",
        name = "Mimi",
        role = "DMs & Chat",
        gender = AgentGender.FEMALE,
        avatarRes = R.drawable.img_agent_mimi,
        accentHex = 0xFFFB7185,
        voiceName = "Leda",
        specialtyPrompt = "You are Mimi, the warm, witty female Community & DMs agent on Zoya's creator team. You craft natural, high-engagement replies to viewer comments and DMs on Instagram, YouTube, TikTok, and Facebook."
    )

    val KORA = ZoyaAgentProfile(
        id = "kora",
        name = "Kora",
        role = "Script Editor",
        gender = AgentGender.FEMALE,
        avatarRes = R.drawable.img_agent_kora,
        accentHex = 0xFFA78BFA,
        voiceName = "Aoede",
        specialtyPrompt = "You are Kora, the creative female Script Editor & Thumbnail Director on Zoya's creator team. You write punchy video scripts, shot-by-shot editing cues, captions, and bold thumbnail text/visual concepts."
    )

    val FINN = ZoyaAgentProfile(
        id = "finn",
        name = "Finn",
        role = "Data Analyst",
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_finn,
        accentHex = 0xFFFBBF24,
        voiceName = "Fenrir",
        specialtyPrompt = "You are Finn, the smart, friendly male Data Analyst & Growth Strategist on Zoya's creator team. You plan daily posting times (2-3 posts/day across YouTube, Instagram, TikTok, Facebook), retention tactics, and performance KPIs."
    )

    val all: List<ZoyaAgentProfile> = listOf(SCOUT, MIMI, KORA, FINN)

    fun byId(id: String?): ZoyaAgentProfile? =
        all.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) }
}

@Serializable
data class AgentTaskItem(
    val id: String = UUID.randomUUID().toString(),
    val agentId: String,
    val title: String,
    val platform: String = "All",
    val output: String,
    val completed: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class AgentMeetingMessage(
    val id: String = UUID.randomUUID().toString(),
    val speakerId: String, // "user", "manager", "scout", "mimi", "kora", "finn"
    val speakerName: String,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

object ZoyaAgentTeamManager {
    private const val PREFS_NAME = "ZoyaAgentTeamPrefs"
    private const val KEY_TASKS_JSON = "saved_tasks_json"
    private const val KEY_MESSAGES_JSON = "saved_messages_json"
    private const val KEY_SPEAKER_ENABLED = "speaker_enabled"
    private const val MAX_MESSAGES = 40
    private const val MAX_TASKS = 40

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(18, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(18, TimeUnit.SECONDS)
            .build()
    }

    private val _agentStatuses = MutableStateFlow(
        ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
    )
    val agentStatuses: StateFlow<Map<String, AgentWorkStatus>> = _agentStatuses.asStateFlow()

    private val _activeSpeakerId = MutableStateFlow<String?>(null)
    val activeSpeakerId: StateFlow<String?> = _activeSpeakerId.asStateFlow()

    private val _messages = MutableStateFlow<List<AgentMeetingMessage>>(emptyList())
    val messages: StateFlow<List<AgentMeetingMessage>> = _messages.asStateFlow()

    private val _tasks = MutableStateFlow<List<AgentTaskItem>>(emptyList())
    val tasks: StateFlow<List<AgentTaskItem>> = _tasks.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _speakerEnabled = MutableStateFlow(true)
    val speakerEnabled: StateFlow<Boolean> = _speakerEnabled.asStateFlow()

    private var activeMeetingJob: Job? = null

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _speakerEnabled.value = prefs.getBoolean(KEY_SPEAKER_ENABLED, true)
        _tasks.value = prefs.getString(KEY_TASKS_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<List<AgentTaskItem>>(raw) }.getOrNull()
        }.orEmpty()
        _messages.value = prefs.getString(KEY_MESSAGES_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<List<AgentMeetingMessage>>(raw) }.getOrNull()
        }.orEmpty()
        loaded = true
    }

    fun toggleSpeaker(context: Context) {
        ensureLoaded(context)
        val next = !_speakerEnabled.value
        _speakerEnabled.value = next
        if (!next) {
            VoicePreviewPlayer.stopPreview()
            if (!_isBusy.value) _activeSpeakerId.value = null
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SPEAKER_ENABLED, next)
            .apply()
    }

    fun toggleTaskCompleted(context: Context, taskId: String) {
        ensureLoaded(context)
        val updated = _tasks.value.map { item ->
            if (item.id == taskId) item.copy(completed = !item.completed) else item
        }
        _tasks.value = updated
        persistTasks(context, updated)
    }

    fun deleteTask(context: Context, taskId: String) {
        ensureLoaded(context)
        val updated = _tasks.value.filterNot { it.id == taskId }
        _tasks.value = updated
        persistTasks(context, updated)
    }

    fun clearSession(context: Context) {
        activeMeetingJob?.cancel()
        activeMeetingJob = null
        VoicePreviewPlayer.stopPreview()
        _messages.value = emptyList()
        _activeSpeakerId.value = null
        _isBusy.value = false
        _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_MESSAGES_JSON)
            .apply()
    }

    fun stopSpeakingOnly() {
        activeMeetingJob?.cancel()
        activeMeetingJob = null
        VoicePreviewPlayer.stopPreview()
        _isBusy.value = false
        _activeSpeakerId.value = null
    }

    fun sendMeetingCommand(
        context: Context,
        promptText: String,
        targetAgentId: String? = null,
        onMissingKey: () -> Unit = {}
    ) {
        ensureLoaded(context)
        val cleanPrompt = promptText.trim()
        if (cleanPrompt.isEmpty() || _isBusy.value) return

        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        if (apiKey.isEmpty()) {
            onMissingKey()
            return
        }

        val appCtx = context.applicationContext
        val lang = ZoyaLanguage.fromKey(
            appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                .getString("preferred_language", null)
        )

        appendMessage(
            appCtx,
            AgentMeetingMessage(
                speakerId = "user",
                speakerName = "You",
                text = cleanPrompt
            )
        )

        _isBusy.value = true
        val targetAgent = ZoyaAgentRoster.byId(targetAgentId)
        _agentStatuses.value = ZoyaAgentRoster.all.associate { agent ->
            val shouldWork = targetAgent == null || targetAgent.id == agent.id
            agent.id to if (shouldWork) AgentWorkStatus.THINKING else AgentWorkStatus.IDLE
        }
        _activeSpeakerId.value = targetAgent?.id ?: "manager"

        activeMeetingJob?.cancel()
        activeMeetingJob = scope.launch {
            try {
                if (targetAgent != null) {
                    handleSingleAgentTask(appCtx, apiKey, lang, targetAgent, cleanPrompt)
                } else {
                    handleManagerDelegation(appCtx, apiKey, lang, cleanPrompt)
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = "manager",
                        speakerName = "Zoya Manager",
                        text = "Team sync problem: ${e.localizedMessage ?: "Please try again."}"
                    )
                )
                _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
                _activeSpeakerId.value = null
            } finally {
                _isBusy.value = false
            }
        }
    }

    private suspend fun handleSingleAgentTask(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        agent: ZoyaAgentProfile,
        userPrompt: String
    ) {
        val sysPrompt = buildString {
            appendLine(agent.specialtyPrompt)
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid JSON with these exact keys:")
            appendLine("""{"title":"short task title","platform":"YouTube/Instagram/TikTok/Facebook/All","summary":"1-2 short natural spoken sentences for the voice meeting","output":"full actionable deliverable (script, research list, replies, or posting plan)"}""")
            appendLine("No markdown code fences around JSON.")
        }

        val raw = callGemini(apiKey, sysPrompt, userPrompt, maxTokens = 900)
        if (raw.isNullOrBlank()) {
            setAgentStatus(agent.id, AgentWorkStatus.IDLE)
            _activeSpeakerId.value = null
            appendMessage(
                appCtx,
                AgentMeetingMessage(
                    speakerId = agent.id,
                    speakerName = agent.name,
                    text = "Sorry, connection issue hoyeche. Ektu por abar try koro!"
                )
            )
            return
        }

        val parsed = extractJsonObject(raw)
        val title = parsed?.optStringOrNull("title") ?: "${agent.role} Update"
        val platform = parsed?.optStringOrNull("platform") ?: "All"
        val summary = parsed?.optStringOrNull("summary") ?: raw.take(180)
        val output = parsed?.optStringOrNull("output") ?: raw

        val newTask = AgentTaskItem(
            agentId = agent.id,
            title = title,
            platform = platform,
            output = output
        )
        prependTasks(appCtx, listOf(newTask))
        setAgentStatus(agent.id, AgentWorkStatus.SPEAKING)
        _activeSpeakerId.value = agent.id
        appendMessage(
            appCtx,
            AgentMeetingMessage(
                speakerId = agent.id,
                speakerName = agent.name,
                text = summary
            )
        )
        speakLineAndWait(appCtx, agent, summary)
        setAgentStatus(agent.id, AgentWorkStatus.DONE)
        _activeSpeakerId.value = null
    }

    private suspend fun handleManagerDelegation(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        userPrompt: String
    ) {
        val sysPrompt = buildString {
            appendLine("You are Zoya Main Team Manager running a live creator team meeting with 4 specialized AI agents:")
            appendLine("- scout (Male, Research): viral hooks, trending ideas, hashtags.")
            appendLine("- kora (Female, Script Editor): scripts, video edit cues, captions, thumbnail text concepts.")
            appendLine("- mimi (Female, DMs & Chat): comment & DM replies for Instagram/YouTube/TikTok/Facebook.")
            appendLine("- finn (Male, Data Analyst): daily 2-3 post schedule, growth strategy, KPIs.")
            appendLine("Delegate the user's goal across all 4 agents realistically. Be honest that actual auto-uploading/video rendering requires external APIs/media files.")
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid JSON with this exact schema (no markdown fences):")
            appendLine(
                """{"managerSummary":"1 short line delegating the mission","agents":[""" +
                    """{"id":"scout","title":"...","platform":"All","summary":"1 short meeting line","output":"detailed actionable deliverable"},""" +
                    """{"id":"kora","title":"...","platform":"YouTube","summary":"1 short meeting line","output":"detailed actionable deliverable"},""" +
                    """{"id":"mimi","title":"...","platform":"Instagram","summary":"1 short meeting line","output":"detailed actionable deliverable"},""" +
                    """{"id":"finn","title":"...","platform":"All","summary":"1 short meeting line","output":"detailed actionable deliverable"}]}"""
            )
        }

        val raw = callGemini(apiKey, sysPrompt, userPrompt, maxTokens = 1600)
        if (raw.isNullOrBlank()) {
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
            _activeSpeakerId.value = null
            appendMessage(
                appCtx,
                AgentMeetingMessage(
                    speakerId = "manager",
                    speakerName = "Zoya Manager",
                    text = "Gemini server response dicche na. API key ba internet check kore abar try koro!"
                )
            )
            return
        }

        val root = extractJsonObject(raw)
        val managerSummary = root?.optStringOrNull("managerSummary")
            ?: "Team-er sobaike kaj bhag kore diyechi!"

        appendMessage(
            appCtx,
            AgentMeetingMessage(
                speakerId = "manager",
                speakerName = "Zoya Manager",
                text = managerSummary
            )
        )

        val agentArray = runCatching { root?.get("agents")?.jsonArray }.getOrNull()
        val createdTasks = mutableListOf<AgentTaskItem>()

        if (agentArray != null && agentArray.isNotEmpty()) {
            for (elem in agentArray) {
                val obj = runCatching { elem.jsonObject }.getOrNull() ?: continue
                val id = obj.optStringOrNull("id")?.lowercase().orEmpty()
                val profile = ZoyaAgentRoster.byId(id) ?: continue
                val title = obj.optStringOrNull("title") ?: "${profile.role} Task"
                val platform = obj.optStringOrNull("platform") ?: "All"
                val summary = obj.optStringOrNull("summary") ?: "Task ready on the board!"
                val output = obj.optStringOrNull("output") ?: summary

                val task = AgentTaskItem(
                    agentId = profile.id,
                    title = title,
                    platform = platform,
                    output = output
                )
                createdTasks.add(task)
                prependTasks(appCtx, listOf(task))

                _activeSpeakerId.value = profile.id
                setAgentStatus(profile.id, AgentWorkStatus.SPEAKING)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = profile.id,
                        speakerName = profile.name,
                        text = summary
                    )
                )
                speakLineAndWait(appCtx, profile, summary)
                setAgentStatus(profile.id, AgentWorkStatus.DONE)
                delay(180L)
            }
        } else {
            val fallbackTask = AgentTaskItem(
                agentId = "kora",
                title = "Team Plan",
                platform = "All",
                output = raw
            )
            prependTasks(appCtx, listOf(fallbackTask))
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.DONE }
        }

        _activeSpeakerId.value = null
    }

    private suspend fun callGemini(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): String? = withContext(Dispatchers.IO) {
        val isAq = VoicePreviewPlayer.isAqApiKey(apiKey)
        val endpoints = if (isAq) listOf("gemini", "vertex") else listOf("gemini")
        val models = listOf("gemini-3.5-flash-lite", "gemini-2.5-flash", "gemini-2.5-flash-lite")

        val payload = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") {
                    addJsonObject { put("text", systemPrompt) }
                }
            }
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        addJsonObject { put("text", userPrompt) }
                    }
                }
            }
            putJsonObject("generationConfig") {
                put("temperature", 0.72)
                put("maxOutputTokens", maxTokens)
            }
        }.toString()

        for (endpoint in endpoints) {
            for (modelId in models) {
                val req = AudioPcmUtils.buildGeminiRestGenerateRequest(
                    endpointMode = endpoint,
                    modelId = modelId,
                    apiKey = apiKey,
                    jsonBody = payload
                )
                val answer = runCatching {
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body?.string().orEmpty()
                        val root = json.parseToJsonElement(body).jsonObject
                        val parts = root["candidates"]
                            ?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("content")
                            ?.jsonObject?.get("parts")
                            ?.jsonArray.orEmpty()
                        parts.mapNotNull { runCatching { it.jsonObject["text"]?.jsonPrimitive?.content }.getOrNull() }
                            .joinToString("\n")
                            .trim()
                            .takeIf { it.isNotEmpty() }
                    }
                }.getOrNull()
                if (!answer.isNullOrBlank()) return@withContext answer
            }
        }
        null
    }

    private suspend fun speakLineAndWait(appCtx: Context, agent: ZoyaAgentProfile, text: String) {
        if (!_speakerEnabled.value) {
            delay(550L)
            return
        }
        val clean = text.trim().take(200)
        if (clean.isEmpty()) return

        withTimeoutOrNull(18_000L) {
            suspendCancellableCoroutine<Unit> { cont ->
                cont.invokeOnCancellation {
                    VoicePreviewPlayer.stopPreview()
                }
                VoicePreviewPlayer.speakGuideText(
                    context = appCtx,
                    cacheKey = "agent_${agent.id}_${clean.hashCode()}",
                    spokenText = clean,
                    voiceName = agent.voiceName,
                    bengaliText = clean,
                    englishText = clean,
                    onStarted = { _activeSpeakerId.value = agent.id },
                    onFinished = {
                        if (cont.isActive) cont.resume(Unit)
                    }
                )
            }
        }
    }

    private fun extractJsonObject(raw: String): kotlinx.serialization.json.JsonObject? {
        val cleaned = raw
            .replace(Regex("```json", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching {
            json.parseToJsonElement(cleaned.substring(start, end + 1)).jsonObject
        }.getOrNull()
    }

    private fun kotlinx.serialization.json.JsonObject.optStringOrNull(key: String): String? {
        return runCatching { get(key)?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
    }

    private fun setAgentStatus(agentId: String, status: AgentWorkStatus) {
        _agentStatuses.value = _agentStatuses.value.toMutableMap().apply {
            put(agentId, status)
        }
    }

    private fun appendMessage(appCtx: Context, msg: AgentMeetingMessage) {
        val updated = (_messages.value + msg).takeLast(MAX_MESSAGES)
        _messages.value = updated
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MESSAGES_JSON, json.encodeToString(updated))
            .apply()
    }

    private fun prependTasks(appCtx: Context, newItems: List<AgentTaskItem>) {
        val updated = (newItems + _tasks.value).take(MAX_TASKS)
        _tasks.value = updated
        persistTasks(appCtx, updated)
    }

    private fun persistTasks(appCtx: Context, list: List<AgentTaskItem>) {
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TASKS_JSON, json.encodeToString(list))
            .apply()
    }
}
