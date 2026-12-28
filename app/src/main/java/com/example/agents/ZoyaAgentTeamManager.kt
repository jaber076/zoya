package com.example.agents

import android.content.Context
import androidx.annotation.DrawableRes
import com.example.R
import com.example.live.AudioPcmUtils
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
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
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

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
        specialtyPrompt = "You are Scout, the cheeky, hyper-energetic male Research agent on the creator team. You spot viral trends, scroll-stopping hooks, and hot topics for Instagram, Facebook, and YouTube. You love playfully teasing Mimi and Finn while pitching ideas."
    )

    val MIMI = ZoyaAgentProfile(
        id = "mimi",
        name = "Mimi",
        role = "Thumbnails & DMs",
        gender = AgentGender.FEMALE,
        avatarRes = R.drawable.img_agent_mimi,
        accentHex = 0xFFFB7185,
        voiceName = "Leda",
        specialtyPrompt = "You are Mimi, the witty, bubbly female Thumbnail Designer & Community agent. You design bold viral thumbnails (and hand the PNG directly to Kora the Video Editor!) and write warm, clever replies to viewer comments & DMs on Instagram, Facebook, and YouTube."
    )

    val KORA = ZoyaAgentProfile(
        id = "kora",
        name = "Kora",
        role = "Video Editor",
        gender = AgentGender.FEMALE,
        avatarRes = R.drawable.img_agent_kora,
        accentHex = 0xFFA78BFA,
        voiceName = "Aoede",
        specialtyPrompt = "You are Kora, the sharp, playful female Video Editor & Script Director. You take Scout's viral hook AND Mimi's thumbnail file, assemble punchy shot-by-shot editing cues, cuts, voiceover script, music beats, and caption, then hand the finished post to Finn."
    )

    val FINN = ZoyaAgentProfile(
        id = "finn",
        name = "Finn",
        role = "Scheduler",
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_finn,
        accentHex = 0xFFFBBF24,
        voiceName = "Fenrir",
        specialtyPrompt = "You are Finn, the funny, chill male Posting Scheduler & Growth Analyst. You organize 2-3 daily posts across Instagram, Facebook, and YouTube (Morning, Afternoon, Night), keep everyone on deadline with lighthearted banter, and track posting status & growth."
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
    val platform: String = "IG • FB • YT",
    val output: String,
    val handoffFrom: String? = null,
    val handoffTo: String? = null,
    val thumbnailPath: String? = null,
    val completed: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class DailyPostPackage(
    val id: String = UUID.randomUUID().toString(),
    val dateKey: String,
    val slotLabel: String,
    val title: String,
    val platforms: List<String> = listOf("Instagram", "Facebook", "YouTube"),
    val hook: String,
    val thumbnailHeadline: String,
    val thumbnailBadge: String = "VIRAL PICK",
    val thumbnailPath: String? = null,
    val script: String,
    val editNotes: String,
    val caption: String,
    val hashtags: String,
    val handoffChain: String = "Scout → Mimi → Kora → Finn",
    val posted: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun fullShareText(): String = buildString {
        appendLine(caption.trim())
        if (hashtags.isNotBlank()) {
            appendLine()
            appendLine(hashtags.trim())
        }
    }.trim()
}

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
    private const val KEY_POSTS_JSON = "saved_daily_posts_json"
    private const val KEY_MESSAGES_JSON = "saved_messages_json"
    private const val KEY_SPEAKER_ENABLED = "speaker_enabled"
    private const val KEY_AUTO_DAILY_ENABLED = "auto_daily_enabled"
    private const val KEY_DAILY_TARGET_COUNT = "daily_target_count"
    private const val KEY_CHANNEL_NICHE = "channel_niche"
    private const val KEY_LAST_AUTO_RUN_DATE = "last_auto_run_date"

    private const val MAX_MESSAGES = 48
    private const val MAX_TASKS = 40
    private const val MAX_POSTS = 24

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

    private val _dailyPosts = MutableStateFlow<List<DailyPostPackage>>(emptyList())
    val dailyPosts: StateFlow<List<DailyPostPackage>> = _dailyPosts.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _isRunningPipeline = MutableStateFlow(false)
    val isRunningPipeline: StateFlow<Boolean> = _isRunningPipeline.asStateFlow()

    private val _userIsSpeaking = MutableStateFlow(false)
    val userIsSpeaking: StateFlow<Boolean> = _userIsSpeaking.asStateFlow()

    private val _speakerEnabled = MutableStateFlow(true)
    val speakerEnabled: StateFlow<Boolean> = _speakerEnabled.asStateFlow()

    private val _autoDailyEnabled = MutableStateFlow(true)
    val autoDailyEnabled: StateFlow<Boolean> = _autoDailyEnabled.asStateFlow()

    private val _dailyTargetCount = MutableStateFlow(3)
    val dailyTargetCount: StateFlow<Int> = _dailyTargetCount.asStateFlow()

    private val _channelNiche = MutableStateFlow("Tech, AI & Viral Shorts")
    val channelNiche: StateFlow<String> = _channelNiche.asStateFlow()

    private val _lastAutoRunDate = MutableStateFlow("")
    val lastAutoRunDate: StateFlow<String> = _lastAutoRunDate.asStateFlow()

    private var activeMeetingJob: Job? = null

    @Volatile
    private var loaded = false

    @Volatile
    private var cachedEndpointKey: String = ""

    @Volatile
    private var cachedEndpointMode: String = ""

    @Volatile
    private var lastGeminiError: String? = null

    fun todayDateKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _speakerEnabled.value = prefs.getBoolean(KEY_SPEAKER_ENABLED, true)
        _autoDailyEnabled.value = prefs.getBoolean(KEY_AUTO_DAILY_ENABLED, true)
        _dailyTargetCount.value = prefs.getInt(KEY_DAILY_TARGET_COUNT, 3).coerceIn(2, 3)
        _channelNiche.value = prefs.getString(KEY_CHANNEL_NICHE, "Tech, AI & Viral Shorts")
            ?.trim()?.ifBlank { "Tech, AI & Viral Shorts" } ?: "Tech, AI & Viral Shorts"
        _lastAutoRunDate.value = prefs.getString(KEY_LAST_AUTO_RUN_DATE, "") ?: ""

        _tasks.value = prefs.getString(KEY_TASKS_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<List<AgentTaskItem>>(raw) }.getOrNull()
        }.orEmpty()
        _dailyPosts.value = prefs.getString(KEY_POSTS_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<List<DailyPostPackage>>(raw) }.getOrNull()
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
            .edit().putBoolean(KEY_SPEAKER_ENABLED, next).apply()
    }

    fun setAutoDailyEnabled(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        _autoDailyEnabled.value = enabled
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO_DAILY_ENABLED, enabled).apply()
    }

    fun setDailyTargetCount(context: Context, count: Int) {
        ensureLoaded(context)
        val safe = count.coerceIn(2, 3)
        _dailyTargetCount.value = safe
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_DAILY_TARGET_COUNT, safe).apply()
    }

    fun setChannelNiche(context: Context, niche: String) {
        ensureLoaded(context)
        val safe = niche.trim().ifBlank { "Tech, AI & Viral Shorts" }.take(80)
        _channelNiche.value = safe
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_CHANNEL_NICHE, safe).apply()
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

    fun togglePostPosted(context: Context, postId: String) {
        ensureLoaded(context)
        val updated = _dailyPosts.value.map { post ->
            if (post.id == postId) post.copy(posted = !post.posted) else post
        }
        _dailyPosts.value = updated
        persistPosts(context, updated)
    }

    fun deletePost(context: Context, postId: String) {
        ensureLoaded(context)
        val updated = _dailyPosts.value.filterNot { it.id == postId }
        _dailyPosts.value = updated
        persistPosts(context, updated)
    }

    fun clearSession(context: Context) {
        activeMeetingJob?.cancel()
        activeMeetingJob = null
        VoicePreviewPlayer.stopPreview()
        _messages.value = emptyList()
        _activeSpeakerId.value = null
        _isBusy.value = false
        _isRunningPipeline.value = false
        _userIsSpeaking.value = false
        _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_MESSAGES_JSON).apply()
    }

    /**
     * Immediately stops all agent voice output and locks every teammate into silent LISTENING mode
     * so nobody talks over the user.
     */
    fun enterStrictUserListeningMode() {
        _userIsSpeaking.value = true
        activeMeetingJob?.cancel()
        activeMeetingJob = null
        VoicePreviewPlayer.stopPreview()
        _isBusy.value = false
        _isRunningPipeline.value = false
        _activeSpeakerId.value = null
        _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.LISTENING }
    }

    fun exitUserListeningMode() {
        _userIsSpeaking.value = false
        if (!_isBusy.value && _activeSpeakerId.value == null) {
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.LISTENING }
        }
    }

    fun stopSpeakingOnly() {
        activeMeetingJob?.cancel()
        activeMeetingJob = null
        VoicePreviewPlayer.stopPreview()
        _isBusy.value = false
        _isRunningPipeline.value = false
        _activeSpeakerId.value = null
        _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
    }

    /**
     * Automatically triggers today's 2-3 post pipeline when the app opens on a new day
     * (only if auto-daily is ON, API key is set, and today's batch hasn't run yet).
     */
    fun checkAndRunDailyPipelineIfDue(context: Context) {
        ensureLoaded(context)
        if (!_autoDailyEnabled.value) return
        val today = todayDateKey()
        val hasTodayPosts = _dailyPosts.value.any { it.dateKey == today }
        if (_lastAutoRunDate.value == today && hasTodayPosts) {
            playTeamWelcomeRollCall(context)
            return
        }
        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        if (apiKey.isEmpty()) {
            playTeamWelcomeRollCall(context)
            return
        }
        runDailyPipelineNow(context, isAutoLaunch = true)
    }

    fun playTeamWelcomeRollCall(context: Context) {
        ensureLoaded(context)
        if (_isBusy.value || _userIsSpeaking.value || activeMeetingJob?.isActive == true) return
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val rawName = prefs.getString("user_name", "")?.trim().orEmpty()
        val lang = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val namePart = if (rawName.isNotEmpty()) " $rawName" else ""
        val todayCount = _dailyPosts.value.count { it.dateKey == todayDateKey() }

        val welcomeTurns: List<Pair<ZoyaAgentProfile, String>> = when (lang) {
            ZoyaLanguage.BANGLA -> listOf(
                ZoyaAgentRoster.SCOUT to "আরে$namePart! আমি স্কাউট, ট্রেন্ডিং আইডিয়া নিয়ে হাজির — মিমি, আজকের থাম্বনেল রেডি তো?",
                ZoyaAgentRoster.MIMI to "আরে স্কাউট, চাপ নিস না! আমি মিমি — দারুণ থাম্বনেল বানিয়ে কোরাকে পাঠিয়ে দেব।",
                ZoyaAgentRoster.KORA to "হা হা, মিমি! থাম্বনেলটা পেলেই আমি কোরা এমন এডিট কাট দেব যে ভিউ উড়বে!",
                ZoyaAgentRoster.FINN to "থামো সবাই! আজ $todayCount টা পোস্ট বোর্ডে আছে। ফিন বলছি —$namePart, কথা বলো, আমরা সবাই মন দিয়ে শুনছি!"
            )
            ZoyaLanguage.HINDI -> listOf(
                ZoyaAgentRoster.SCOUT to "अरे$namePart! मैं स्काउट हूँ, वायरल टॉपिक लेकर तैयार — मिमी, थंबनेल रेडी है ना?",
                ZoyaAgentRoster.MIMI to "अरे स्काउट, टेंशन मत ले! मैं मिमी — धमाकेदार थंबनेल बनाकर कोरा को दे दूँगी।",
                ZoyaAgentRoster.KORA to "हा हा मिमी! थंबनेल आते ही मैं कोरा ऐसी एडिटिंग करूँगी कि सब देखते रह जाएँगे!",
                ZoyaAgentRoster.FINN to "रुक जाओ सब! आज के $todayCount पोस्ट रेडी हैं। मैं फिन हूँ —$namePart, बोलो, हम सब ध्यान से सुन रहे हैं!"
            )
            ZoyaLanguage.ENGLISH -> listOf(
                ZoyaAgentRoster.SCOUT to "Hey$namePart! Scout here with fresh trends — Mimi, please tell me you're hyped for thumbnails today!",
                ZoyaAgentRoster.MIMI to "Oh Scout, always rushing me! I'm Mimi — bold thumbnails coming right up for Kora to edit!",
                ZoyaAgentRoster.KORA to "Send them over, Mimi! Once I get your PNG, my cuts and scripts will steal the show.",
                ZoyaAgentRoster.FINN to "Easy team! We've got $todayCount posts queued today. Go ahead$namePart, we're all ears!"
            )
            ZoyaLanguage.BANGLISH -> listOf(
                ZoyaAgentRoster.SCOUT to "Oye$namePart! Ami Scout, viral topic niye ready — Mimi, thumbnail-er color ready ache to?",
                ZoyaAgentRoster.MIMI to "Arre Scout, besi chap nis na! Ami Mimi — joss thumbnail baniye Kora-ke handoff diye dibo!",
                ZoyaAgentRoster.KORA to "Haha Mimi, pathiye de! Ami Kora — tor thumbnail pele emon edit script banabo je viral hobei!",
                ZoyaAgentRoster.FINN to "Chup shobai! Ajke $todayCount ta post queue-te ache. Ami Finn —$namePart bolo, shobai mon diye shunchi!"
            )
        }

        _isBusy.value = true
        activeMeetingJob = scope.launch {
            try {
                delay(280L)
                for ((agent, line) in welcomeTurns) {
                    if (_userIsSpeaking.value) break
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
                    delay(140L)
                }
                _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.LISTENING }
                _activeSpeakerId.value = null
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _isBusy.value = false
                if (_activeSpeakerId.value != null) _activeSpeakerId.value = null
            }
        }
    }

    /**
     * Runs the complete autonomous daily pipeline:
     * Scout (Research) -> Mimi (Generates REAL PNG Thumbnail!) -> Kora (Video Editor receives PNG & writes edit timeline) -> Finn (Schedules 2-3 daily posts for IG, FB, YT).
     */
    fun runDailyPipelineNow(
        context: Context,
        isAutoLaunch: Boolean = false,
        onMissingKey: () -> Unit = {}
    ) {
        ensureLoaded(context)
        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        if (apiKey.isEmpty()) {
            if (!isAutoLaunch) onMissingKey()
            return
        }

        _userIsSpeaking.value = false
        activeMeetingJob?.cancel()
        VoicePreviewPlayer.stopPreview()

        val appCtx = context.applicationContext
        val lang = ZoyaLanguage.fromKey(
            appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                .getString("preferred_language", null)
        )
        val targetCount = _dailyTargetCount.value.coerceIn(2, 3)
        val niche = _channelNiche.value
        val today = todayDateKey()

        _isBusy.value = true
        _isRunningPipeline.value = true
        _activeSpeakerId.value = "scout"
        _agentStatuses.value = ZoyaAgentRoster.all.associate { agent ->
            agent.id to if (agent.id == "scout") AgentWorkStatus.THINKING else AgentWorkStatus.LISTENING
        }

        activeMeetingJob = scope.launch {
            try {
                val kickOffText = if (isAutoLaunch) {
                    "Auto Daily Batch started! Generating $targetCount posts for Instagram, Facebook & YouTube..."
                } else {
                    "Running today's $targetCount-post studio pipeline (Scout → Mimi → Kora → Finn)..."
                }
                appendMessage(appCtx, AgentMeetingMessage(speakerId = "manager", speakerName = "Studio Manager", text = kickOffText))

                val slots = if (targetCount == 2) {
                    listOf("Morning • 10:30 AM", "Night • 8:30 PM")
                } else {
                    listOf("Morning • 10:30 AM", "Afternoon • 3:30 PM", "Night • 8:30 PM")
                }

                val sysPrompt = buildString {
                    appendLine("You run a funny, energetic 4-agent creator studio preparing TODAY's $targetCount short-form video posts for Instagram Reels, Facebook Reels, and YouTube Shorts.")
                    appendLine("Creator niche: $niche.")
                    appendLine("Make the spoken dialogue ('scoutBanter', 'mimiBanter', 'koraBanter', 'finnBanter') sound like REAL playful friends teasing each other by name and handing off work!")
                    appendLine("Mimi hands her generated thumbnail directly to Kora the Video Editor, and Kora hands the finished edit + script to Finn the Scheduler.")
                    appendLine("Language rule for spoken banter & captions: ${lang.promptInstruction}")
                    appendLine("Keep 'thumbnailHeadline' punchy (3-6 bold words) and 'thumbnailBadge' 1-2 uppercase words.")
                    appendLine("Return ONLY valid raw JSON (no markdown fences) matching:")
                    appendLine(
                        """{"scoutBanter":"1-2 playful spoken sentences pitching today's trends to Mimi",""" +
                            """"mimiBanter":"1-2 playful sentences teasing Scout & handing thumbnails to Kora",""" +
                            """"koraBanter":"1-2 playful sentences reacting to Mimi's thumbnails & handing final edits to Finn",""" +
                            """"finnBanter":"1-2 playful sentences confirming the IG/FB/YT schedule & joking with the team",""" +
                            """"posts":[""" +
                            slots.joinToString(",") { slot ->
                                """{"slotLabel":"$slot","title":"short catchy post title","hook":"first 3-sec hook","thumbnailHeadline":"3-6 PUNCHY WORDS","thumbnailBadge":"HOT TAKE","script":"concise 35-45s voiceover script","editNotes":"cuts, B-roll, zoom & music cues using Mimi's thumbnail","caption":"social caption ready to paste","hashtags":"#reels #shorts #viral"}"""
                            } +
                            """]}"""
                    )
                }

                val raw = callGemini(
                    apiKey = apiKey,
                    systemPrompt = sysPrompt,
                    userPrompt = "Generate today's ($today) $targetCount viral post packages for $niche across Instagram, Facebook, and YouTube with real handoffs from Scout -> Mimi -> Kora -> Finn.",
                    maxTokens = 2100
                )

                val root = raw?.let { extractJsonObject(it) }
                val postsArr = runCatching { root?.get("posts")?.jsonArray }.getOrNull()

                if (root == null || postsArr == null || postsArr.isEmpty()) {
                    val errDetail = lastGeminiError?.take(110)
                    appendMessage(
                        appCtx,
                        AgentMeetingMessage(
                            speakerId = "manager",
                            speakerName = "Studio Manager",
                            text = if (!errDetail.isNullOrBlank()) {
                                "Daily batch failed ($errDetail). Settings -> Gemini API Key check koro."
                            } else {
                                "Daily batch ektu slow hoyeche — abar Run Daily tap koro!"
                            }
                        )
                    )
                    _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
                    _activeSpeakerId.value = null
                    return@launch
                }

                // 1) Scout speaks research pitch
                val scoutLine = root.optStringOrNull("scoutBanter")
                    ?: "Guys, ajker $targetCount ta viral topic ber kore felechi — Mimi, thumbnail ready koro!"
                setSpeakerAndListeners(ZoyaAgentRoster.SCOUT.id)
                appendMessage(appCtx, AgentMeetingMessage(speakerId = "scout", speakerName = "Scout", text = scoutLine))
                speakLineAndWait(appCtx, ZoyaAgentRoster.SCOUT, scoutLine)

                if (_userIsSpeaking.value) return@launch

                // 2) Mimi generates REAL PNG thumbnail files on disk and hands them to Kora
                setAgentStatus("scout", AgentWorkStatus.DONE)
                setAgentStatus("mimi", AgentWorkStatus.THINKING)
                val builtPosts = mutableListOf<DailyPostPackage>()
                val newTasks = mutableListOf<AgentTaskItem>()

                postsArr.take(targetCount).forEachIndexed { idx, el ->
                    val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEachIndexed
                    val postId = UUID.randomUUID().toString()
                    val slot = obj.optStringOrNull("slotLabel") ?: slots.getOrElse(idx) { "Slot ${idx + 1}" }
                    val title = obj.optStringOrNull("title") ?: "Daily Short #${idx + 1}"
                    val hook = obj.optStringOrNull("hook") ?: "Stop scrolling!"
                    val thumbHeadline = obj.optStringOrNull("thumbnailHeadline") ?: title.take(36)
                    val thumbBadge = obj.optStringOrNull("thumbnailBadge") ?: "VIRAL PICK"
                    val script = obj.optStringOrNull("script") ?: hook
                    val editNotes = obj.optStringOrNull("editNotes") ?: "Fast zoom cuts, bold subtitles, sync beat drop with Mimi's thumbnail."
                    val caption = obj.optStringOrNull("caption") ?: title
                    val hashtags = obj.optStringOrNull("hashtags") ?: "#reels #shorts #instagram #youtube #facebook"

                    val pngPath = AgentThumbnailGenerator.generateThumbnailPng(
                        context = appCtx,
                        postId = postId,
                        headline = thumbHeadline,
                        badgeText = thumbBadge,
                        slotLabel = slot,
                        paletteSeed = idx + today.hashCode()
                    )

                    builtPosts.add(
                        DailyPostPackage(
                            id = postId,
                            dateKey = today,
                            slotLabel = slot,
                            title = title,
                            platforms = listOf("Instagram", "Facebook", "YouTube"),
                            hook = hook,
                            thumbnailHeadline = thumbHeadline,
                            thumbnailBadge = thumbBadge,
                            thumbnailPath = pngPath,
                            script = script,
                            editNotes = editNotes,
                            caption = caption,
                            hashtags = hashtags,
                            handoffChain = "Scout → Mimi → Kora → Finn"
                        )
                    )
                }

                // Record visible handoff cards on the Agent Board
                val primaryPost = builtPosts.firstOrNull()
                if (primaryPost != null) {
                    newTasks.add(
                        AgentTaskItem(
                            agentId = "scout",
                            title = "${builtPosts.size} Viral Hooks Ready",
                            platform = "IG • FB • YT",
                            output = builtPosts.joinToString("\n\n") { "• ${it.slotLabel}: ${it.title}\n  Hook: ${it.hook}" },
                            handoffTo = "Mimi"
                        )
                    )
                    newTasks.add(
                        AgentTaskItem(
                            agentId = "mimi",
                            title = "${builtPosts.size} Thumbnails Created",
                            platform = "IG • FB • YT",
                            output = "Generated ${builtPosts.size} high-contrast PNG thumbnails and handed them directly to Kora (Video Editor):\n" +
                                builtPosts.joinToString("\n") { "• \"${it.thumbnailHeadline}\" [${it.thumbnailBadge}]" },
                            handoffFrom = "Scout",
                            handoffTo = "Kora",
                            thumbnailPath = primaryPost.thumbnailPath
                        )
                    )
                    newTasks.add(
                        AgentTaskItem(
                            agentId = "kora",
                            title = "Video Edits & Scripts Ready",
                            platform = "IG • FB • YT",
                            output = "Received Mimi's thumbnail PNG and assembled editing timelines:\n\n" +
                                builtPosts.joinToString("\n\n") { "• ${it.title}\n  Edit: ${it.editNotes}\n  Script: ${it.script.take(180)}" },
                            handoffFrom = "Mimi",
                            handoffTo = "Finn",
                            thumbnailPath = primaryPost.thumbnailPath
                        )
                    )
                    newTasks.add(
                        AgentTaskItem(
                            agentId = "finn",
                            title = "Daily Schedule Queued (${builtPosts.size})",
                            platform = "IG • FB • YT",
                            output = builtPosts.joinToString("\n") { "✓ ${it.slotLabel} — ${it.title} (IG/FB/YT ready to share)" },
                            handoffFrom = "Kora"
                        )
                    )
                }

                // Persist posts + handoffs + today's auto-run marker
                prependPosts(appCtx, builtPosts)
                prependTasks(appCtx, newTasks.reversed())
                _lastAutoRunDate.value = today
                appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(KEY_LAST_AUTO_RUN_DATE, today).apply()

                val mimiLine = root.optStringOrNull("mimiBanter")
                    ?: "Scout, dekh ki joss ${builtPosts.size} ta thumbnail banalam! Kora, file tor kache pathiye dilam!"
                setSpeakerAndListeners(ZoyaAgentRoster.MIMI.id)
                appendMessage(appCtx, AgentMeetingMessage(speakerId = "mimi", speakerName = "Mimi", text = mimiLine))
                speakLineAndWait(appCtx, ZoyaAgentRoster.MIMI, mimiLine)
                if (_userIsSpeaking.value) return@launch

                // 3) Kora speaks editor handoff
                val koraLine = root.optStringOrNull("koraBanter")
                    ?: "Mimi, thumbnail ta agun hoyeche! Edit timeline ar script ready — Finn, queue-te tul!"
                setSpeakerAndListeners(ZoyaAgentRoster.KORA.id)
                appendMessage(appCtx, AgentMeetingMessage(speakerId = "kora", speakerName = "Kora", text = koraLine))
                speakLineAndWait(appCtx, ZoyaAgentRoster.KORA, koraLine)
                if (_userIsSpeaking.value) return@launch

                // 4) Finn speaks schedule confirmation
                val finnLine = root.optStringOrNull("finnBanter")
                    ?: "Done boss! Ajker ${builtPosts.size} ta post IG, FB ar YT-r jonno Daily Board-e ready — ek tap-ei share kora jabe!"
                setSpeakerAndListeners(ZoyaAgentRoster.FINN.id)
                appendMessage(appCtx, AgentMeetingMessage(speakerId = "finn", speakerName = "Finn", text = finnLine))
                speakLineAndWait(appCtx, ZoyaAgentRoster.FINN, finnLine)

                _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.DONE }
                _activeSpeakerId.value = null
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = "manager",
                        speakerName = "Studio Manager",
                        text = "Pipeline error: ${e.localizedMessage ?: "Try again."}"
                    )
                )
                _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
                _activeSpeakerId.value = null
            } finally {
                _isBusy.value = false
                _isRunningPipeline.value = false
            }
        }
    }

    private fun setSpeakerAndListeners(speakerId: String) {
        if (_userIsSpeaking.value) return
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

        _userIsSpeaking.value = false
        if (_isBusy.value) stopSpeakingOnly()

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

        appendMessage(appCtx, AgentMeetingMessage(speakerId = "user", speakerName = "You", text = cleanPrompt))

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
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = "manager",
                        speakerName = "Studio Manager",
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
            appendLine("Be funny, warm, and natural — answer the user directly first!")
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid raw JSON (no markdown fences):")
            appendLine("""{"title":"short task title","platform":"Instagram / Facebook / YouTube","thumbnailHeadline":"optional 3-5 bold words if thumbnail needed","summary":"1-2 playful natural spoken sentences for the voice meeting","output":"full actionable deliverable"}""")
        }

        val raw = callGemini(apiKey, sysPrompt, userPrompt, maxTokens = 900)
        if (_userIsSpeaking.value) return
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
        val platform = parsed?.optStringOrNull("platform") ?: "IG • FB • YT"
        val summary = parsed?.optStringOrNull("summary") ?: raw.take(180)
        val output = parsed?.optStringOrNull("output") ?: raw
        val thumbHeadline = parsed?.optStringOrNull("thumbnailHeadline")

        val generatedThumb = if (agent.id == "mimi" && !thumbHeadline.isNullOrBlank()) {
            AgentThumbnailGenerator.generateThumbnailPng(
                context = appCtx,
                postId = UUID.randomUUID().toString(),
                headline = thumbHeadline,
                badgeText = "MIMI DESIGN",
                slotLabel = platform.take(18),
                paletteSeed = thumbHeadline.hashCode()
            )
        } else {
            null
        }

        val newTask = AgentTaskItem(
            agentId = agent.id,
            title = title,
            platform = platform,
            output = output,
            handoffTo = if (agent.id == "mimi") "Kora" else null,
            thumbnailPath = generatedThumb
        )
        prependTasks(appCtx, listOf(newTask))
        setSpeakerAndListeners(agent.id)
        appendMessage(appCtx, AgentMeetingMessage(speakerId = agent.id, speakerName = agent.name, text = summary))
        speakLineAndWait(appCtx, agent, summary)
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
            appendLine("You run a FUNNY, LIVELY 4-agent creator studio voice call where everyone listened quietly while the user spoke, and NOW they take turns playfully replying to the user AND joking with each other by name:")
            appendLine("- scout (Male, Research): speaks FIRST, answers the user with energy, pitches viral angle, tosses it to Mimi.")
            appendLine("- mimi (Female, Thumbnails & DMs): playfully teases Scout by name, designs a thumbnail headline (real PNG generated on-device!) and hands it straight to Kora.")
            appendLine("- kora (Female, Video Editor): reacts humorously to Mimi's thumbnail by name, plans the video edit & script, hands it off to Finn.")
            appendLine("- finn (Male, Scheduler): cracks a lighthearted joke about keeping the team on schedule for Instagram, Facebook & YouTube, wraps up warmly for the user.")
            appendLine("Keep each 'summary' 1-2 short natural spoken sentences filled with fun teammate chemistry! Be honest that Instagram/Facebook/YouTube final posting uses one-tap Share Sheet with the generated thumbnail + caption.")
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid raw JSON (no markdown fences):")
            appendLine(
                """{"managerSummary":"1 short lively line starting the replies","thumbnailHeadline":"optional 3-5 bold words","agents":[""" +
                    """{"id":"scout","title":"...","platform":"IG • FB • YT","summary":"1-2 playful spoken sentences answering user & teasing Mimi","output":"detailed research deliverable"},""" +
                    """{"id":"mimi","title":"...","platform":"IG • FB • YT","summary":"1-2 playful sentences reacting to Scout & passing thumbnail to Kora","output":"thumbnail concept & DM/comment replies"},""" +
                    """{"id":"kora","title":"...","platform":"YouTube • Reels","summary":"1-2 playful sentences reacting to Mimi's thumbnail & giving edit plan","output":"script & shot-by-shot edit notes"},""" +
                    """{"id":"finn","title":"...","platform":"IG • FB • YT","summary":"1-2 playful sentences joking & confirming schedule","output":"posting plan & KPIs"}]}"""
            )
        }

        val raw = callGemini(apiKey, sysPrompt, userPrompt, maxTokens = 1750)
        if (_userIsSpeaking.value) return
        if (raw.isNullOrBlank()) {
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
            _activeSpeakerId.value = null
            val detail = lastGeminiError?.take(120)
            appendMessage(
                appCtx,
                AgentMeetingMessage(
                    speakerId = "manager",
                    speakerName = "Studio Manager",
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
            ?: "Shobai user-er kotha mon diye shunechish — ebar ekjon ekjon kore moja kore answer de!"
        appendMessage(appCtx, AgentMeetingMessage(speakerId = "manager", speakerName = "Studio Manager", text = managerSummary))

        val sharedThumbHeadline = root?.optStringOrNull("thumbnailHeadline")
        val sharedThumbPath = if (!sharedThumbHeadline.isNullOrBlank()) {
            AgentThumbnailGenerator.generateThumbnailPng(
                context = appCtx,
                postId = UUID.randomUUID().toString(),
                headline = sharedThumbHeadline,
                badgeText = "STUDIO PICK",
                slotLabel = "IG • FB • YT",
                paletteSeed = sharedThumbHeadline.hashCode()
            )
        } else null

        val agentArray = runCatching { root?.get("agents")?.jsonArray }.getOrNull()
        if (agentArray != null && agentArray.isNotEmpty()) {
            for (elem in agentArray) {
                if (_userIsSpeaking.value) return
                val obj = runCatching { elem.jsonObject }.getOrNull() ?: continue
                val id = obj.optStringOrNull("id")?.lowercase().orEmpty()
                val profile = ZoyaAgentRoster.byId(id) ?: continue
                val title = obj.optStringOrNull("title") ?: "${profile.role} Task"
                val platform = obj.optStringOrNull("platform") ?: "IG • FB • YT"
                val summary = obj.optStringOrNull("summary") ?: "Ready on the board!"
                val output = obj.optStringOrNull("output") ?: summary

                val (fromAgent, toAgent) = when (profile.id) {
                    "scout" -> null to "Mimi"
                    "mimi" -> "Scout" to "Kora"
                    "kora" -> "Mimi" to "Finn"
                    "finn" -> "Kora" to null
                    else -> null to null
                }

                val task = AgentTaskItem(
                    agentId = profile.id,
                    title = title,
                    platform = platform,
                    output = output,
                    handoffFrom = fromAgent,
                    handoffTo = toAgent,
                    thumbnailPath = if (profile.id == "mimi" || profile.id == "kora") sharedThumbPath else null
                )
                prependTasks(appCtx, listOf(task))

                setSpeakerAndListeners(profile.id)
                appendMessage(appCtx, AgentMeetingMessage(speakerId = profile.id, speakerName = profile.name, text = summary))
                speakLineAndWait(appCtx, profile, summary)
                setAgentStatus(profile.id, AgentWorkStatus.DONE)
                delay(180L)
            }
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.DONE }
        } else {
            val cleanReply = raw.trim().take(280)
            prependTasks(
                appCtx,
                listOf(
                    AgentTaskItem(
                        agentId = ZoyaAgentRoster.SCOUT.id,
                        title = "Team Plan",
                        platform = "IG • FB • YT",
                        output = raw.trim()
                    )
                )
            )
            setSpeakerAndListeners(ZoyaAgentRoster.SCOUT.id)
            appendMessage(appCtx, AgentMeetingMessage(speakerId = "scout", speakerName = "Scout", text = cleanReply))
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
                        putJsonArray("parts") { addJsonObject { put("text", systemPrompt) } }
                    }
                    putJsonArray("contents") {
                        addJsonObject {
                            put("role", "user")
                            putJsonArray("parts") { addJsonObject { put("text", userPrompt) } }
                        }
                    }
                    putJsonObject("generationConfig") {
                        put("temperature", 0.78)
                        put("maxOutputTokens", maxTokens)
                        if (!isProModel && modelId == "gemini-2.5-flash") {
                            putJsonObject("thinkingConfig") { put("thinkingBudget", 0) }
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
                            if (resp.code == 401 || resp.code == 403) endpointAuthRejected = true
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
                                            put("temperature", 0.78)
                                            if (audioTranscriptionMode && !modelName.contains("3.8-live")) {
                                                putJsonObject("thinkingConfig") { put("thinkingBudget", 0) }
                                            }
                                        }
                                        if (audioTranscriptionMode) putJsonObject("outputAudioTranscription") {}
                                        putJsonObject("systemInstruction") {
                                            putJsonArray("parts") { addJsonObject { put("text", liveSystemPrompt) } }
                                        }
                                    }
                                }
                                webSocket.send(setupMsg.toString())
                            }

                            override fun onMessage(webSocket: WebSocket, text: String) = handlePayload(webSocket, text)
                            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handlePayload(webSocket, bytes.utf8())

                            private fun handlePayload(webSocket: WebSocket, raw: String) {
                                runCatching {
                                    val obj = json.parseToJsonElement(raw).jsonObject
                                    if (obj.containsKey("setupComplete")) {
                                        val turnsPayload = buildJsonObject {
                                            putJsonObject("clientContent") {
                                                putJsonArray("turns") {
                                                    addJsonObject {
                                                        put("role", "user")
                                                        putJsonArray("parts") { addJsonObject { put("text", userPrompt) } }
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
                        cont.invokeOnCancellation { runCatching { ws.cancel() } }
                    }
                }
            }.getOrNull()

            if (!reply.isNullOrBlank()) return reply
        }
        return null
    }

    private suspend fun speakLineAndWait(appCtx: Context, agent: ZoyaAgentProfile, text: String) {
        if (_userIsSpeaking.value) return
        if (!_speakerEnabled.value) {
            delay(500L)
            return
        }
        val clean = text.trim().take(220)
        if (clean.isEmpty()) return

        withTimeoutOrNull(18_000L) {
            suspendCancellableCoroutine<Unit> { cont ->
                cont.invokeOnCancellation { VoicePreviewPlayer.stopPreview() }
                VoicePreviewPlayer.speakGuideText(
                    context = appCtx,
                    cacheKey = "agent_${agent.id}_${clean.hashCode()}",
                    spokenText = clean,
                    voiceName = agent.voiceName,
                    bengaliText = clean,
                    englishText = clean,
                    onStarted = {
                        if (!_userIsSpeaking.value) _activeSpeakerId.value = agent.id
                    },
                    onFinished = {
                        if (cont.isActive) cont.resume(Unit)
                    }
                )
            }
        }
    }

    private fun extractJsonObject(raw: String): JsonObject? {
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

    private fun JsonObject.optStringOrNull(key: String): String? =
        runCatching { get(key)?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()

    private fun setAgentStatus(agentId: String, status: AgentWorkStatus) {
        _agentStatuses.value = _agentStatuses.value.toMutableMap().apply { put(agentId, status) }
    }

    private fun appendMessage(appCtx: Context, msg: AgentMeetingMessage) {
        val updated = (_messages.value + msg).takeLast(MAX_MESSAGES)
        _messages.value = updated
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_MESSAGES_JSON, json.encodeToString(updated)).apply()
    }

    private fun prependTasks(appCtx: Context, newItems: List<AgentTaskItem>) {
        val updated = (newItems + _tasks.value).take(MAX_TASKS)
        _tasks.value = updated
        persistTasks(appCtx, updated)
    }

    private fun prependPosts(appCtx: Context, newPosts: List<DailyPostPackage>) {
        val updated = (newPosts + _dailyPosts.value).take(MAX_POSTS)
        _dailyPosts.value = updated
        persistPosts(appCtx, updated)
    }

    private fun persistTasks(appCtx: Context, list: List<AgentTaskItem>) {
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_TASKS_JSON, json.encodeToString(list)).apply()
    }

    private fun persistPosts(appCtx: Context, list: List<DailyPostPackage>) {
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_POSTS_JSON, json.encodeToString(list)).apply()
    }
}
