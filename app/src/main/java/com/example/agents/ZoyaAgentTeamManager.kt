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
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class AgentGender(val symbol: String) {
    MALE("♂"),
    FEMALE("♀")
}

enum class AgentWorkStatus {
    IDLE,
    LISTENING,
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

    @Volatile
    private var cachedEndpointKey: String = ""

    @Volatile
    private var cachedEndpointMode: String = ""

    @Volatile
    private var lastGeminiError: String? = null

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
        _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
    }

    fun playTeamWelcomeRollCall(context: Context) {
        ensureLoaded(context)
        if (_isBusy.value || activeMeetingJob?.isActive == true) return
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val rawName = prefs.getString("user_name", "")?.trim().orEmpty()
        val spokenUser = rawName.ifBlank { "" }
        val lang = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val namePart = if (spokenUser.isNotEmpty()) " $spokenUser" else ""

        val welcomeTurns: List<Pair<ZoyaAgentProfile, String>> = when (lang) {
            ZoyaLanguage.BANGLA -> listOf(
                ZoyaAgentRoster.SCOUT to "হাই$namePart! আমি স্কাউট, রিসার্চ নিয়ে রেডি আছি — মিমি, তুমিও চলে এসো!",
                ZoyaAgentRoster.MIMI to "হ্যালো$namePart! শুনলাম স্কাউট — আমি মিমি, কমেন্ট আর ডিএম সামলাতে একদম তৈরি!",
                ZoyaAgentRoster.KORA to "হেই$namePart, আমি কোরা! দারুণ স্ক্রিপ্ট আর থাম্বনেইল বানানোর জন্য আমরা সবাই রেডি।",
                ZoyaAgentRoster.FINN to "ওয়েলকাম$namePart! আমি ফিন — কখন পোস্ট করলে বেশি রিচ আসবে, আমি সেটা দেখব। বলো কী দিয়ে শুরু করব?"
            )
            ZoyaLanguage.HINDI -> listOf(
                ZoyaAgentRoster.SCOUT to "हे$namePart! मैं स्काउट हूँ, रिसर्च के लिए तैयार — मिमी, तुम भी बोलो!",
                ZoyaAgentRoster.MIMI to "हाय$namePart! मैं मिमी हूँ, कमेंट्स और डीएम संभालने को एकदम रेडी!",
                ZoyaAgentRoster.KORA to "हे$namePart, मैं कोरा! धमाकेदार स्क्रिप्ट और थंबनेल के लिए सब तैयार है।",
                ZoyaAgentRoster.FINN to "वेलकम$namePart! मैं फिन हूँ — पोस्टिंग टाइम और डेटा मैं देखूँगा। बताओ किस काम से शुरू करें?"
            )
            ZoyaLanguage.ENGLISH -> listOf(
                ZoyaAgentRoster.SCOUT to "Hey$namePart! I'm Scout, ready with viral research — Mimi, you're up!",
                ZoyaAgentRoster.MIMI to "Hi$namePart! I'm Mimi, listening in and ready to handle all comments and DMs!",
                ZoyaAgentRoster.KORA to "Hey$namePart, Kora here! Excited to craft punchy scripts and thumbnail ideas with the team.",
                ZoyaAgentRoster.FINN to "Welcome$namePart! I'm Finn — I'll track the schedule and analytics. What are we working on today?"
            )
            ZoyaLanguage.BANGLISH -> listOf(
                ZoyaAgentRoster.SCOUT to "Hey$namePart! Ami Scout, viral research niye ready — Mimi, tumio bolo!",
                ZoyaAgentRoster.MIMI to "Hi$namePart! Ami Mimi, mon diye shunchi — comments ar DMs ami samlabo!",
                ZoyaAgentRoster.KORA to "Hello$namePart, ami Kora! Viral script ar thumbnail idea niye ami ekdom ready.",
                ZoyaAgentRoster.FINN to "Welcome$namePart! Ami Finn — posting schedule ar data ami dekhbo. Bolo ajke ki plan?"
            )
        }

        _isBusy.value = true
        activeMeetingJob = scope.launch {
            try {
                delay(350L)
                for ((agent, line) in welcomeTurns) {
                    setSpeakerAndListeners(agent.id)
                    appendMessage(
                        appCtx,
                        AgentMeetingMessage(
                            speakerId = agent.id,
                            speakerName = agent.name,
                            text = line
                        )
                    )
                    speakLineAndWait(appCtx, agent, line)
                    delay(180L)
                }
                _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.LISTENING }
                _activeSpeakerId.value = null
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } finally {
                _isBusy.value = false
                if (_activeSpeakerId.value != null) _activeSpeakerId.value = null
            }
        }
    }

    private fun setSpeakerAndListeners(speakerId: String) {
        _activeSpeakerId.value = speakerId
        _agentStatuses.value = ZoyaAgentRoster.all.associate { agent ->
            agent.id to if (agent.id == speakerId) AgentWorkStatus.SPEAKING else AgentWorkStatus.LISTENING
        }
    }

    fun sendMeetingCommand(
        context: Context,
        promptText: String,
        targetAgentId: String? = null,
        onMissingKey: () -> Unit = {}
    ) {
        ensureLoaded(context)
        val cleanPrompt = promptText.trim()
        if (cleanPrompt.isEmpty()) return

        // Interrupt any ongoing welcome roll-call or previous speech immediately so the team listens right away
        if (_isBusy.value) {
            stopSpeakingOnly()
        }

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
            agent.id to if (shouldWork) AgentWorkStatus.THINKING else AgentWorkStatus.LISTENING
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
            val detail = lastGeminiError?.take(110)
            appendMessage(
                appCtx,
                AgentMeetingMessage(
                    speakerId = agent.id,
                    speakerName = agent.name,
                    text = if (!detail.isNullOrBlank()) {
                        "Connection problem: $detail"
                    } else {
                        "Sorry, connection issue hoyeche. Ektu por abar try koro!"
                    }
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
        setSpeakerAndListeners(agent.id)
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
        _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
            other.id to if (other.id == agent.id) AgentWorkStatus.DONE else AgentWorkStatus.LISTENING
        }
        _activeSpeakerId.value = null
    }

    private suspend fun handleManagerDelegation(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        userPrompt: String
    ) {
        val sysPrompt = buildString {
            appendLine("You are Zoya Team Orchestrator running a LIVE INTERACTIVE ROUNDTABLE meeting with 4 distinct AI teammates who LISTEN carefully to each other and reply in sequence:")
            appendLine("- scout (Male, Research): spots viral ideas, hooks & trends. He speaks FIRST and pitches his take to the team.")
            appendLine("- kora (Female, Script Editor): listens closely to Scout's pitch, AGREES/REACTS to Scout by name, and adds the script/editing/thumbnail angle.")
            appendLine("- mimi (Female, DMs & Chat): listens to Scout & Kora, REACTS to them by name, and adds her own comment/DM/audience engagement take.")
            appendLine("- finn (Male, Data Analyst): listens to Scout, Kora & Mimi, REACTS to the team by name, and adds data, posting schedule & KPI strategy.")
            appendLine("Make the 'summary' fields sound like REAL natural teammates talking back-and-forth with EACH OTHER and directly answering the user in their own personality (1-2 short spoken sentences each).")
            appendLine("Be honest that real auto-uploading/video rendering needs external APIs & video files.")
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid JSON with this exact schema (no markdown fences):")
            appendLine(
                """{"managerSummary":"1 short line kicking off the team discussion","agents":[""" +
                    """{"id":"scout","title":"...","platform":"All","summary":"1-2 short natural spoken sentences pitching to user & team","output":"detailed actionable deliverable"},""" +
                    """{"id":"kora","title":"...","platform":"YouTube","summary":"1-2 short natural sentences reacting to Scout by name & answering user","output":"detailed actionable deliverable"},""" +
                    """{"id":"mimi","title":"...","platform":"Instagram","summary":"1-2 short natural sentences reacting to Kora/Scout by name & answering user","output":"detailed actionable deliverable"},""" +
                    """{"id":"finn","title":"...","platform":"All","summary":"1-2 short natural sentences wrapping up after listening to the team","output":"detailed actionable deliverable"}]}"""
            )
        }

        val raw = callGemini(apiKey, sysPrompt, userPrompt, maxTokens = 1700)
        if (raw.isNullOrBlank()) {
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
            _activeSpeakerId.value = null
            val detail = lastGeminiError?.take(120)
            appendMessage(
                appCtx,
                AgentMeetingMessage(
                    speakerId = "manager",
                    speakerName = "Zoya Manager",
                    text = if (!detail.isNullOrBlank()) {
                        "Gemini connect korte parche na ($detail)."
                    } else {
                        "Gemini server response dicche na. API key ba internet check kore abar try koro!"
                    }
                )
            )
            return
        }

        val root = extractJsonObject(raw)
        val managerSummary = root?.optStringOrNull("managerSummary")
            ?: "Shobai mon diye shono — ebar ekjon ekjon kore nijeder opinion dao!"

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

                setSpeakerAndListeners(profile.id)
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
                delay(220L)
            }
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.DONE }
        } else {
            val cleanReply = raw.trim().take(280)
            val fallbackTask = AgentTaskItem(
                agentId = ZoyaAgentRoster.SCOUT.id,
                title = "Team Plan",
                platform = "All",
                output = raw.trim()
            )
            prependTasks(appCtx, listOf(fallbackTask))
            setSpeakerAndListeners(ZoyaAgentRoster.SCOUT.id)
            appendMessage(
                appCtx,
                AgentMeetingMessage(
                    speakerId = ZoyaAgentRoster.SCOUT.id,
                    speakerName = ZoyaAgentRoster.SCOUT.name,
                    text = cleanReply
                )
            )
            speakLineAndWait(appCtx, ZoyaAgentRoster.SCOUT, cleanReply)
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
        lastGeminiError = null
        val isAq = VoicePreviewPlayer.isAqApiKey(apiKey)
        val endpoints = if (!isAq) {
            listOf("gemini")
        } else if (cachedEndpointKey == apiKey && cachedEndpointMode.isNotEmpty()) {
            when (cachedEndpointMode) {
                "live_ws" -> listOf("live_ws", "gemini", "vertex")
                "vertex" -> listOf("vertex", "gemini")
                else -> listOf("gemini", "vertex")
            }
        } else {
            listOf("gemini", "vertex")
        }

        if (endpoints.firstOrNull() == "live_ws") {
            val liveQuick = callGeminiLiveFallback(apiKey, systemPrompt, userPrompt)
            if (!liveQuick.isNullOrBlank()) return@withContext liveQuick
        }

        val models = listOf(
            "gemini-3.8-flash",
            "gemini-2.5-pro",
            "gemini-3.5-flash-lite",
            "gemini-3-flash-preview",
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite"
        )

        var geminiErr: String? = null
        var vertexErr: String? = null

        for (endpoint in endpoints.filter { it != "live_ws" }) {
            var endpointAuthRejected = false
            for (modelId in models) {
                val isProModel = modelId.contains("pro")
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
                        if (!isProModel && modelId == "gemini-2.5-flash") {
                            putJsonObject("thinkingConfig") {
                                put("thinkingBudget", 0)
                            }
                        }
                    }
                }.toString()

                val req = AudioPcmUtils.buildGeminiRestGenerateRequest(
                    endpointMode = endpoint,
                    modelId = modelId,
                    apiKey = apiKey,
                    jsonBody = payload
                )
                val answer = runCatching {
                    httpClient.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            val apiErr = runCatching {
                                json.parseToJsonElement(body).jsonObject["error"]
                                    ?.jsonObject?.get("message")?.jsonPrimitive?.content
                                    ?.takeIf { it.isNotBlank() }
                            }.getOrNull()
                            val formattedErr = when (resp.code) {
                                400, 401, 403 -> apiErr ?: "Invalid API key (${resp.code})"
                                429 -> "Rate limit reached (429)"
                                else -> apiErr ?: "HTTP ${resp.code}"
                            }
                            if (endpoint == "gemini") {
                                if (geminiErr == null) geminiErr = formattedErr
                            } else {
                                vertexErr = formattedErr
                            }
                            if (resp.code == 401 || resp.code == 403) {
                                endpointAuthRejected = true
                            }
                            return@use null
                        }

                        cachedEndpointKey = apiKey
                        cachedEndpointMode = endpoint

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
                if (endpointAuthRejected) break
            }
        }

        // Fallback: Gemini Live WebSocket (BidiGenerateContent) for keys restricted to Live API
        val liveFallback = callGeminiLiveFallback(apiKey, systemPrompt, userPrompt)
        if (!liveFallback.isNullOrBlank()) {
            cachedEndpointKey = apiKey
            cachedEndpointMode = "live_ws"
            return@withContext liveFallback
        }

        lastGeminiError = geminiErr
            ?: vertexErr?.takeUnless { it.contains("aiplatform.googleapis.com", ignoreCase = true) }
        null
    }

    private suspend fun callGeminiLiveFallback(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String
    ): String? {
        val candidates = listOf(
            Triple("v1beta", "models/gemini-3.8-live", true),
            Triple("v1alpha", "models/gemini-3.8-live", true),
            Triple("v1beta", "models/gemini-2.5-flash-native-audio-preview-09-2025", true),
            Triple("v1alpha", "models/gemini-2.5-flash-native-audio-preview-09-2025", true),
            Triple("v1beta", "models/gemini-3.1-flash-live-preview", true),
            Triple("v1beta", "models/gemini-2.0-flash-live-001", false)
        )

        val liveSystemPrompt = buildString {
            appendLine(systemPrompt)
            appendLine("Reply concisely and directly. Return ONLY the raw JSON object if JSON was requested, with no markdown fences.")
        }

        for ((versionPath, modelName, audioTranscriptionMode) in candidates) {
            val reply = runCatching {
                withTimeoutOrNull(18_000L) {
                    suspendCancellableCoroutine<String?> { cont ->
                        val textBuffer = StringBuilder()
                        val transcriptBuffer = StringBuilder()
                        val req = AudioPcmUtils.buildGeminiBidiWebSocketRequest(versionPath, apiKey)
                        val ws = httpClient.newWebSocket(req, object : WebSocketListener() {
                            override fun onOpen(webSocket: WebSocket, response: Response) {
                                val setupMsg = buildJsonObject {
                                    putJsonObject("setup") {
                                        put("model", modelName)
                                        putJsonObject("generationConfig") {
                                            putJsonArray("responseModalities") {
                                                add(if (audioTranscriptionMode) "AUDIO" else "TEXT")
                                            }
                                            put("temperature", 0.72)
                                            if (audioTranscriptionMode && !modelName.contains("3.8-live")) {
                                                putJsonObject("thinkingConfig") {
                                                    put("thinkingBudget", 0)
                                                }
                                            }
                                        }
                                        if (audioTranscriptionMode) {
                                            putJsonObject("outputAudioTranscription") {}
                                        }
                                        putJsonObject("systemInstruction") {
                                            putJsonArray("parts") {
                                                addJsonObject { put("text", liveSystemPrompt) }
                                            }
                                        }
                                    }
                                }
                                webSocket.send(setupMsg.toString())
                            }

                            override fun onMessage(webSocket: WebSocket, text: String) {
                                handlePayload(webSocket, text)
                            }

                            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                                handlePayload(webSocket, bytes.utf8())
                            }

                            private fun handlePayload(webSocket: WebSocket, raw: String) {
                                runCatching {
                                    val obj = json.parseToJsonElement(raw).jsonObject
                                    if (obj.containsKey("setupComplete")) {
                                        val turnsPayload = buildJsonObject {
                                            putJsonObject("clientContent") {
                                                putJsonArray("turns") {
                                                    addJsonObject {
                                                        put("role", "user")
                                                        putJsonArray("parts") {
                                                            addJsonObject { put("text", userPrompt) }
                                                        }
                                                    }
                                                }
                                                put("turnComplete", true)
                                            }
                                        }
                                        webSocket.send(turnsPayload.toString())
                                        return
                                    }

                                    val serverContent = obj["serverContent"]?.jsonObject
                                    serverContent?.get("outputTranscription")?.jsonObject
                                        ?.get("text")?.jsonPrimitive?.content
                                        ?.let { transcriptBuffer.append(it) }

                                    serverContent?.get("modelTurn")?.jsonObject
                                        ?.get("parts")?.jsonArray
                                        ?.forEach { partEl ->
                                            val part = partEl.jsonObject
                                            val isThought = part["thought"]?.jsonPrimitive?.content == "true"
                                            if (!isThought) {
                                                part["text"]?.jsonPrimitive?.content?.let { textBuffer.append(it) }
                                            }
                                        }

                                    val turnDone = serverContent?.get("turnComplete")?.jsonPrimitive?.content == "true"
                                    if (turnDone) {
                                        val finalReply = textBuffer.toString().trim()
                                            .ifEmpty { transcriptBuffer.toString().trim() }
                                            .takeIf { it.isNotEmpty() }
                                        runCatching { webSocket.close(1000, "Done") }
                                        if (cont.isActive) cont.resume(finalReply)
                                    }
                                }
                            }

                            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                                if (cont.isActive) cont.resume(null)
                            }

                            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                                val finalReply = textBuffer.toString().trim()
                                    .ifEmpty { transcriptBuffer.toString().trim() }
                                    .takeIf { it.isNotEmpty() }
                                if (cont.isActive) cont.resume(finalReply)
                            }
                        })
                        cont.invokeOnCancellation {
                            runCatching { ws.cancel() }
                        }
                    }
                }
            }.getOrNull()

            if (!reply.isNullOrBlank()) return reply
        }
        return null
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
