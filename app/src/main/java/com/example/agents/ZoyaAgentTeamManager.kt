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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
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
    val devicePitch: Float,
    val deviceRateFactor: Float,
    val voiceStylePrompt: String,
    val specialtyPrompt: String
) {
    fun toDirectVoiceOption(): com.example.live.ZoyaVoiceOption =
        VoicePreviewPlayer.resolveDirectVoiceOption(
            voiceName = voiceName,
            isMale = gender == AgentGender.MALE,
            devicePitch = devicePitch,
            deviceRateFactor = deviceRateFactor
        )
}

object ZoyaAgentRoster {
    val SCOUT = ZoyaAgentProfile(
        id = "scout",
        name = "Scout",
        role = "Instagram & Growth",
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_scout,
        accentHex = 0xFF38BDF8,
        voiceName = "Puck",
        devicePitch = 1.00f,
        deviceRateFactor = 1.04f,
        voiceStylePrompt = "You are Scout, a sharp, confident, articulate male Growth & Instagram Strategist. Speak naturally like an intelligent human teammate — clear, focused, and warmly energetic.",
        specialtyPrompt = "You are Scout, Senior Instagram & Viral Growth Strategist. You analyze algorithmic hooks, retention psychology, trending audio/formats, and real Instagram Graph API insights to deliver crisp, data-minded recommendations."
    )

    val FINN = ZoyaAgentProfile(
        id = "finn",
        name = "Finn",
        role = "Facebook & YT",
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_finn,
        accentHex = 0xFF34D399,
        voiceName = "Fenrir",
        devicePitch = 0.94f,
        deviceRateFactor = 0.99f,
        voiceStylePrompt = "You are Finn, a calm, authoritative, deep-voiced male Channel Operations Lead. Speak warmly, steadily, and professionally like a trusted executive producer.",
        specialtyPrompt = "You are Finn, Senior Facebook & YouTube Distribution Lead. You optimize posting windows, YouTube Shorts/long-form SEO, analytics from YouTube Data API, and handle live Facebook Page publishing cleanly and honestly."
    )

    val MIMI = ZoyaAgentProfile(
        id = "mimi",
        name = "Mimi",
        role = "Creative & Thumbnails",
        gender = AgentGender.FEMALE,
        avatarRes = R.drawable.img_agent_mimi,
        accentHex = 0xFF2DD4BF,
        voiceName = "Leda",
        devicePitch = 1.04f,
        deviceRateFactor = 1.01f,
        voiceStylePrompt = "You are Mimi, an expressive, intelligent, warmly confident female Creative Director. Speak naturally with human clarity and sharp creative insight.",
        specialtyPrompt = "You are Mimi, Lead Creative Director & CTR Thumbnail Specialist. You craft high-contrast 3-word curiosity-gap titles, bold mobile-first visual layouts, and real PNG thumbnails handed directly to Kora."
    )

    val KORA = ZoyaAgentProfile(
        id = "kora",
        name = "Kora",
        role = "Video Editor",
        gender = AgentGender.FEMALE,
        avatarRes = R.drawable.img_agent_kora,
        accentHex = 0xFFFB923C,
        voiceName = "Kore",
        devicePitch = 1.00f,
        deviceRateFactor = 1.03f,
        voiceStylePrompt = "You are Kora, a crisp, articulate, highly intelligent female Lead Video Editor & Script Director. Speak cleanly with natural cadence and confident director focus.",
        specialtyPrompt = "You are Kora, Lead Video Editor & Script Director. You engineer 0-3s scroll-stopping hooks, 3-5s visual pattern interrupts, tight voiceover scripts, pacing notes, and sound cues."
    )

    val BABLU = ZoyaAgentProfile(
        id = "bablu",
        name = "Bablu",
        role = "Gmail & Deals",
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_bablu,
        accentHex = 0xFFA78BFA,
        voiceName = "Charon",
        devicePitch = 0.96f,
        deviceRateFactor = 0.97f,
        voiceStylePrompt = "You are Bablu, a poised, courteous, insightful male Brand Partnerships Manager. Speak naturally, respectfully, and like a sharp business executive.",
        specialtyPrompt = "You are Bablu, Brand Partnerships & Business Operations Lead. You manage real Gmail sponsor inquiries, draft high-converting pitches, advise on creator pricing/usage rights, and monitor WhatsApp/Gmail business notifications."
    )

    val all: List<ZoyaAgentProfile> = listOf(SCOUT, FINN, MIMI, KORA, BABLU)

    fun byId(id: String?): ZoyaAgentProfile? =
        all.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) }
}

data class AgentScreenShare(
    val agentId: String,
    val agentName: String,
    val agentRole: String,
    val title: String,
    val subtitle: String,
    val accentHex: Long,
    val thumbnailPath: String? = null,
    val highlights: List<String> = emptyList(),
    val shareText: String? = null
)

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

    private val _sharedPanel = MutableStateFlow<AgentScreenShare?>(null)
    val sharedPanel: StateFlow<AgentScreenShare?> = _sharedPanel.asStateFlow()

    private val _babluConnected = MutableStateFlow(false)
    val babluConnected: StateFlow<Boolean> = _babluConnected.asStateFlow()

    private val _lastReplyCompletedMs = MutableStateFlow(0L)
    val lastReplyCompletedMs: StateFlow<Long> = _lastReplyCompletedMs.asStateFlow()

    private var banterSceneIndex: Int = 0

    fun dismissSharedPanel() {
        _sharedPanel.value = null
    }

    fun showTodayQueueShare() {
        val today = todayDateKey()
        val todays = _dailyPosts.value.filter { it.dateKey == today }
        val postedCount = todays.count { it.posted }
        val lines = if (todays.isNotEmpty()) {
            todays.map { "${if (it.posted) "✓" else "•"} ${it.slotLabel} — ${it.title}" }
        } else {
            listOf("No posts queued yet for today.", "Tap Run Daily Batch to generate 2–3 posts!")
        }
        _sharedPanel.value = AgentScreenShare(
            agentId = ZoyaAgentRoster.FINN.id,
            agentName = ZoyaAgentRoster.FINN.name,
            agentRole = ZoyaAgentRoster.FINN.role,
            title = "Today's Queue • $postedCount/${todays.size} Posted",
            subtitle = "Instagram • Facebook • YouTube",
            accentHex = ZoyaAgentRoster.FINN.accentHex,
            thumbnailPath = todays.firstOrNull()?.thumbnailPath,
            highlights = lines,
            shareText = todays.firstOrNull()?.fullShareText()
        )
    }

    private var activeMeetingJob: Job? = null

    @Volatile
    private var loaded = false

    @Volatile
    private var cachedEndpointKey: String = ""

    @Volatile
    private var cachedEndpointMode: String = ""

    @Volatile
    private var cachedRestModelId: String = ""

    @Volatile
    private var lastGeminiError: String? = null

    private val liveSnapshotCache = ConcurrentHashMap<String, Pair<Long, String>>()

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
            AgentLiveFastAudioEngine.interruptPlayback()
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

    fun publishPostLiveToFacebook(
        context: Context,
        post: DailyPostPackage,
        onResult: (Result<String>) -> Unit
    ) {
        ensureLoaded(context)
        val appCtx = context.applicationContext
        scope.launch {
            val res = LivePlatformConnectors.publishToFacebookPage(
                context = appCtx,
                message = post.fullShareText(),
                imagePath = post.thumbnailPath
            )
            if (res.isSuccess) {
                val updated = _dailyPosts.value.map { item ->
                    if (item.id == post.id) item.copy(posted = true) else item
                }
                _dailyPosts.value = updated
                persistPosts(appCtx, updated)
                val info = res.getOrNull().orEmpty()
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.FINN.id,
                        speakerName = ZoyaAgentRoster.FINN.name,
                        text = info
                    )
                )
            }
            withContext(Dispatchers.Main) {
                onResult(res)
            }
        }
    }

    fun clearSession(context: Context) {
        activeMeetingJob?.cancel()
        activeMeetingJob = null
        AgentLiveFastAudioEngine.interruptPlayback()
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
        AgentLiveFastAudioEngine.interruptPlayback()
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
        AgentLiveFastAudioEngine.interruptPlayback()
        VoicePreviewPlayer.stopPreview()
        _isBusy.value = false
        _isRunningPipeline.value = false
        _activeSpeakerId.value = null
        _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
    }

    fun closeLiveConnections() {
        AgentLiveFastAudioEngine.closeAll()
    }

    /**
     * Right on call entry: warms Live connections AND immediately starts the 5-agent 1-by-1
     * voice intro (Scout -> Finn -> Mimi -> Kora -> Bablu). If daily auto-pilot is due, builds
     * today's posts quietly onto the Daily Board right after the intros finish.
     */
    fun checkAndRunDailyPipelineIfDue(context: Context) {
        ensureLoaded(context)
        LivePlatformConnectors.ensureLoaded(context)
        VoicePreviewPlayer.warmUpPreviewConnection(context)
        AgentLiveFastAudioEngine.prewarmRoster(context, ZoyaAgentRoster.all.map { it.voiceName })

        val today = todayDateKey()
        val hasTodayPosts = _dailyPosts.value.any { it.dateKey == today }
        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        val shouldBuildDailyAfterIntro = _autoDailyEnabled.value &&
            apiKey.isNotEmpty() &&
            !(_lastAutoRunDate.value == today && hasTodayPosts)

        playTeamWelcomeRollCall(
            context = context,
            isLaunchIntro = true,
            runQuietBatchAfter = shouldBuildDailyAfterIntro
        )
    }

    fun playTeamWelcomeRollCall(
        context: Context,
        isLaunchIntro: Boolean = false,
        runQuietBatchAfter: Boolean = false
    ) {
        ensureLoaded(context)
        if (_isBusy.value || _userIsSpeaking.value || activeMeetingJob?.isActive == true) return
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val rawName = prefs.getString("user_name", "")?.trim().orEmpty()
        val lang = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val nameCall = if (rawName.isNotEmpty()) " $rawName bhai" else " bhai"
        val todayCount = _dailyPosts.value.count { it.dateKey == todayDateKey() }

        val scene = if (isLaunchIntro) 0 else (banterSceneIndex++) % 3
        val welcomeTurns: List<Pair<ZoyaAgentProfile, String>> = when (lang) {
            ZoyaLanguage.BANGLA -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.SCOUT to "হ্যালো$nameCall! আমি স্কাউট, ইনস্টাগ্রাম গ্রোথ আর ট্রেন্ডিং রিলস স্ট্র্যাটেজি দেখছি।",
                    ZoyaAgentRoster.FINN to if (todayCount > 0) {
                        "সালাম ভাই! আমি ফিন, আজ $todayCount টা পোস্ট ফেসবুক আর ইউটিউবে সাজানো আছে।"
                    } else {
                        "সালাম ভাই! আমি ফিন, ফেসবুক আর ইউটিউব শিডিউল ও পাবলিশিং সামলাচ্ছি।"
                    },
                    ZoyaAgentRoster.MIMI to "হ্যালো ভাই! আমি মিমি, হাই-সিটিআর থাম্বনেল আর ভিজ্যুয়াল হুক ডিজাইন করি।",
                    ZoyaAgentRoster.KORA to "হ্যালো ভাই! আমি কোরা, ভিডিও স্ক্রিপ্ট, পেসিং আর এডিট টাইমলাইন রেডি করি।",
                    ZoyaAgentRoster.BABLU to "সালাম ভাই! আমি বাবলু, জিমেইল ইনবক্স আর ব্র্যান্ড ডিল রেডি রাখছি।"
                )
                1 -> listOf(
                    ZoyaAgentRoster.MIMI to "ভাই, আজকের কভার ডিজাইনে বোল্ড কনট্রাস্ট রেখেছি যাতে সিটিআর বাড়ে।",
                    ZoyaAgentRoster.KORA to "দারুণ মিমি! প্রথম তিন সেকেন্ডের রিটেনশন কাটও আমি লক করে রেখেছি।",
                    ZoyaAgentRoster.SCOUT to "আর রিলস হুকগুলো আজকের অ্যালগরিদম ট্রেন্ড অনুযায়ী সাজানো আছে ভাই!",
                    ZoyaAgentRoster.FINN to "সব রেডি থাকলে বলুন, ফেসবুক আর ইউটিউব কিউতে এখনই সেট করে দিচ্ছি।",
                    ZoyaAgentRoster.BABLU to "জি ভাই, নতুন স্পনসর পিচ আর ইমেইল আউটরিচও আমি তৈরি রেখেছি।"
                )
                else -> listOf(
                    ZoyaAgentRoster.SCOUT to "ভাই, আজকের নিশ অনুযায়ী দারুণ ভাইরাল কনটেন্ট আইডিয়া রেডি আছে!",
                    ZoyaAgentRoster.FINN to "ফেসবুক পেজ আর ইউটিউব শর্টস টাইমলাইন আমার কাছে একদম প্রস্তুত।",
                    ZoyaAgentRoster.MIMI to "হাই-কনট্রাস্ট পিএনজি থাম্বনেল বানিয়ে কোরাকে পাস করে দিচ্ছি এখুনি।",
                    ZoyaAgentRoster.KORA to "স্ক্রিপ্ট আর শর্ট-বাই-শর্ট এডিট প্ল্যান রেডি করতে আমার এক মিনিটও লাগবে না।",
                    ZoyaAgentRoster.BABLU to "আপনি কনটেন্টে ফোকাস করুন ভাই, ব্র্যান্ড ডিল আর ইনবক্স আমি সামলাচ্ছি!"
                )
            }
            ZoyaLanguage.HINDI -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.SCOUT to "नमस्ते भाई! मैं स्काउट हूँ — इंस्टाग्राम ग्रोथ और वायरल हुक्स संभालता हूँ।",
                    ZoyaAgentRoster.FINN to if (todayCount > 0) {
                        "नमस्ते भाई! मैं फिन हूँ — आज की $todayCount पोस्ट्स फेसबुक और यूट्यूब क्यू में तैयार हैं।"
                    } else {
                        "नमस्ते भाई! मैं फिन हूँ — फेसबुक और यूट्यूब शेड्यूल व पब्लिशिंग देखता हूँ।"
                    },
                    ZoyaAgentRoster.MIMI to "हेलो भाई! मैं मिमी हूँ — हाई-सीटीआर थंबनेल और विजुअल डिज़ाइन बनाती हूँ।",
                    ZoyaAgentRoster.KORA to "नमस्ते भाई! मैं कोरा हूँ — स्क्रिप्ट, पेसिंग और वीडियो एडिटिंग लीड करती हूँ।",
                    ZoyaAgentRoster.BABLU to "प्रणाम भाई! मैं बबलू हूँ — जीमेल इनबॉक्स और ब्रांड डील्स मैनेज करता हूँ।"
                )
                1 -> listOf(
                    ZoyaAgentRoster.MIMI to "भाई, आज के थंबनेल्स में साफ कॉन्ट्रास्ट और क्यूरियोसिटी हुक रखा है।",
                    ZoyaAgentRoster.KORA to "बढ़िया मिमी! मैंने पहले तीन सेकंड का रिटेंशन कट भी लॉक कर दिया है।",
                    ZoyaAgentRoster.SCOUT to "और रील्स के ट्रेंडिंग हुक्स आज के एल्गोरिदम के हिसाब से तैयार हैं भाई।",
                    ZoyaAgentRoster.FINN to "सब तैयार है — आदेश दीजिए, फेसबुक और यूट्यूब पर लाइनअप कर दूँगा।",
                    ZoyaAgentRoster.BABLU to "जी भाई, स्पॉन्सर रेट कार्ड और ब्रांड पिच ईमेल्स भी मेरे पास रेडी हैं।"
                )
                else -> listOf(
                    ZoyaAgentRoster.SCOUT to "भाई, आज के लिए हाई-रिटेंशन रील्स के टॉप आइडियाज शॉर्टलिस्ट कर लिए हैं।",
                    ZoyaAgentRoster.FINN to "बेस्ट अपलोड टाइम और फेसबुक-यूट्यूब शेड्यूल मैंने तैयार कर लिया है।",
                    ZoyaAgentRoster.MIMI to "मैं तुरंत बोल्ड पीएनजी थंबनेल तैयार करके कोरा को भेज रही हूँ।",
                    ZoyaAgentRoster.KORA to "स्क्रिप्ट और टाइट एडिट नोट्स तुरंत रेडी करके दे दूँगी भाई।",
                    ZoyaAgentRoster.BABLU to "आप बस क्रिएशन पर फोकस कीजिए — ब्रांड डील्स और ईमेल्स मेरे जिम्मे!"
                )
            }
            ZoyaLanguage.ENGLISH -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.SCOUT to "Hello boss! I'm Scout — leading Instagram growth and viral hooks.",
                    ZoyaAgentRoster.FINN to if (todayCount > 0) {
                        "Hi boss! I'm Finn — $todayCount posts are queued for Facebook and YouTube today."
                    } else {
                        "Hi boss! I'm Finn — managing your Facebook and YouTube publishing schedule."
                    },
                    ZoyaAgentRoster.MIMI to "Hello boss! I'm Mimi — designing high-CTR thumbnails and visual hooks.",
                    ZoyaAgentRoster.KORA to "Hi boss! I'm Kora — directing scripts, pacing, and video edits.",
                    ZoyaAgentRoster.BABLU to "Greetings boss! I'm Bablu — handling Gmail outreach and brand deals."
                )
                1 -> listOf(
                    ZoyaAgentRoster.MIMI to "High-contrast thumbnail concepts are tuned for mobile CTR today, boss.",
                    ZoyaAgentRoster.KORA to "Paired with tight 3-second opening hooks and clean pacing cuts.",
                    ZoyaAgentRoster.SCOUT to "Trending Reels formats are already mapped to our niche.",
                    ZoyaAgentRoster.FINN to "Facebook Page and YouTube Shorts slots are ready whenever you give the word.",
                    ZoyaAgentRoster.BABLU to "Brand pitch templates and inbox triage are standing by, boss."
                )
                else -> listOf(
                    ZoyaAgentRoster.SCOUT to "Fresh high-retention Reels concepts are ready to review, boss.",
                    ZoyaAgentRoster.FINN to "Optimal posting windows are queued across Facebook and YouTube.",
                    ZoyaAgentRoster.MIMI to "Creating crisp PNG cover art for Kora's next edit right now.",
                    ZoyaAgentRoster.KORA to "Voiceover script and tight timeline cues are ready on demand.",
                    ZoyaAgentRoster.BABLU to "Focus on filming — I've got sponsor negotiations and Gmail covered."
                )
            }
            ZoyaLanguage.BANGLISH -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.SCOUT to "Hello$nameCall! Ami Scout, Instagram growth ar viral reel strategy dekhi.",
                    ZoyaAgentRoster.FINN to if (todayCount > 0) {
                        "Salam bhai! Ami Finn, ajker $todayCount ta post Facebook ar YouTube queue-te ready."
                    } else {
                        "Salam bhai! Ami Finn, Facebook ar YouTube publishing schedule manage kori."
                    },
                    ZoyaAgentRoster.MIMI to "Hello bhai! Ami Mimi, high-CTR thumbnail ar visual hook design kori.",
                    ZoyaAgentRoster.KORA to "Hi bhai! Ami Kora, video script, pacing ar edit timeline handle kori.",
                    ZoyaAgentRoster.BABLU to "Salam bhai! Ami Bablu, Gmail inbox ar brand sponsorship deals manage kori."
                )
                1 -> listOf(
                    ZoyaAgentRoster.MIMI to "Bhai, ajker thumbnail design-e clean contrast ar sharp headline rakhsi.",
                    ZoyaAgentRoster.KORA to "Darun Mimi — prothom tin second-er retention hook ami lock kore rakhsi.",
                    ZoyaAgentRoster.SCOUT to "Instagram Reels-er trending hook-gulo ajker niche onujayi ready bhai.",
                    ZoyaAgentRoster.FINN to "Facebook Page ar YouTube-er best upload slot ami line-up kore diyechi.",
                    ZoyaAgentRoster.BABLU to "Sponsor pitch ar inbox follow-up-er jonno ami shobshomoy ready bhai."
                )
                else -> listOf(
                    ZoyaAgentRoster.SCOUT to "Bhai, ajker algorithm onujayi strong content idea shortlist kora ache.",
                    ZoyaAgentRoster.FINN to "Facebook ar YouTube-er posting queue ami ready kore rakhsi.",
                    ZoyaAgentRoster.MIMI to "High-CTR PNG thumbnail baniye Kora-ke ekhoni handoff korchi.",
                    ZoyaAgentRoster.KORA to "Tight script ar edit cue amar ready — bollei start korbo bhai.",
                    ZoyaAgentRoster.BABLU to "Apni content-e focus korun bhai, Gmail ar brand deal ami dekhchi."
                )
            }
        }

        _isBusy.value = true
        _babluConnected.value = false
        activeMeetingJob = scope.launch {
            var completedAllIntros = false
            try {
                delay(60L)
                for ((agent, line) in welcomeTurns) {
                    if (_userIsSpeaking.value) break
                    if (agent.id == ZoyaAgentRoster.BABLU.id) {
                        delay(180L)
                        _babluConnected.value = true
                    }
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
                    delay(40L)
                }
                completedAllIntros = !_userIsSpeaking.value
                _babluConnected.value = true
                _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.LISTENING }
                _activeSpeakerId.value = null
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _babluConnected.value = true
                _isBusy.value = false
                if (_activeSpeakerId.value != null) _activeSpeakerId.value = null
                if (completedAllIntros && runQuietBatchAfter) {
                    scope.launch { prepareDailyBatchQuietly(appCtx) }
                }
            }
        }
    }

    /**
     * Generates today's 2-3 IG/FB/YT posts & PNG thumbnails quietly onto the Daily Board
     * after the launch voice intros finish, without interrupting the user.
     */
    private suspend fun prepareDailyBatchQuietly(appCtx: Context) {
        val today = todayDateKey()
        if (_dailyPosts.value.any { it.dateKey == today } && _lastAutoRunDate.value == today) return
        val apiKey = VoicePreviewPlayer.resolveApiKey(appCtx)
        if (apiKey.isEmpty()) return

        val lang = ZoyaLanguage.fromKey(
            appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                .getString("preferred_language", null)
        )
        val targetCount = _dailyTargetCount.value.coerceIn(2, 3)
        val niche = _channelNiche.value
        val slots = if (targetCount == 2) {
            listOf("Morning • 10:30 AM", "Night • 8:30 PM")
        } else {
            listOf("Morning • 10:30 AM", "Afternoon • 3:30 PM", "Night • 8:30 PM")
        }
        val sysPrompt = buildString {
            appendLine("Prepare TODAY's $targetCount short-form video posts for Instagram Reels, Facebook Reels, and YouTube Shorts. Niche: $niche.")
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid raw JSON:")
            appendLine(
                """{"posts":[""" +
                    slots.joinToString(",") { slot ->
                        """{"slotLabel":"$slot","title":"short catchy post title","hook":"first 3-sec hook","thumbnailHeadline":"3-6 PUNCHY WORDS","thumbnailBadge":"HOT TAKE","script":"concise 35-45s voiceover script","editNotes":"cuts, zoom & music cues","caption":"social caption","hashtags":"#reels #shorts #viral"}"""
                    } +
                    """]}"""
            )
        }
        val raw = callGemini(apiKey, sysPrompt, "Generate $targetCount posts for $today ($niche).", maxTokens = 1800) ?: return
        val root = extractJsonObject(raw) ?: return
        val postsArr = runCatching { root["posts"]?.jsonArray }.getOrNull() ?: return
        if (postsArr.isEmpty()) return

        val builtPosts = mutableListOf<DailyPostPackage>()
        postsArr.take(targetCount).forEachIndexed { idx, el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEachIndexed
            val postId = UUID.randomUUID().toString()
            val slot = obj.optStringOrNull("slotLabel") ?: slots.getOrElse(idx) { "Slot ${idx + 1}" }
            val title = obj.optStringOrNull("title") ?: "Daily Short #${idx + 1}"
            val hook = obj.optStringOrNull("hook") ?: "Stop scrolling!"
            val thumbHeadline = obj.optStringOrNull("thumbnailHeadline") ?: title.take(36)
            val thumbBadge = obj.optStringOrNull("thumbnailBadge") ?: "VIRAL PICK"
            val script = obj.optStringOrNull("script") ?: hook
            val editNotes = obj.optStringOrNull("editNotes") ?: "Fast zoom cuts, bold subtitles, sync beat drop."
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
        if (builtPosts.isNotEmpty()) {
            prependPosts(appCtx, builtPosts)
            _lastAutoRunDate.value = today
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_LAST_AUTO_RUN_DATE, today).apply()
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
                    ?: "Scout, dekh ki joss ${builtPosts.size} ta thumbnail banalam! Screen share korechi — Kora, edit kor!"
                _sharedPanel.value = primaryPost?.let {
                    AgentScreenShare(
                        agentId = ZoyaAgentRoster.MIMI.id,
                        agentName = ZoyaAgentRoster.MIMI.name,
                        agentRole = ZoyaAgentRoster.MIMI.role,
                        title = "Thumbnail Ready • Handing to Kora",
                        subtitle = it.thumbnailHeadline,
                        accentHex = ZoyaAgentRoster.MIMI.accentHex,
                        thumbnailPath = it.thumbnailPath,
                        highlights = listOf("Badge: ${it.thumbnailBadge}", "Passed to Kora for Video Editing"),
                        shareText = it.fullShareText()
                    )
                }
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

                // 4) Finn shares today's REAL daily schedule panel & confirms
                showTodayQueueShare()
                val finnLine = root.optStringOrNull("finnBanter")
                    ?: "Done boss! Ajker ${builtPosts.size} ta post IG, FB ar YT-r jonno Daily Board-e ready — screen share dekho!"
                setSpeakerAndListeners(ZoyaAgentRoster.FINN.id)
                appendMessage(appCtx, AgentMeetingMessage(speakerId = "finn", speakerName = "Finn", text = finnLine))
                speakLineAndWait(appCtx, ZoyaAgentRoster.FINN, finnLine)

                _babluConnected.value = true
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

    /**
     * Strictly detects when the user addresses a teammate by name (English, Banglish, Bangla,
     * Hindi, or common STT spellings) so ONLY that named agent thinks and speaks.
     */
    fun detectAddressedAgent(promptText: String): ZoyaAgentProfile? {
        val raw = promptText.trim()
        if (raw.isEmpty()) return null
        val lower = raw.lowercase(Locale.ROOT)

        val aliases: List<Pair<ZoyaAgentProfile, List<String>>> = listOf(
            ZoyaAgentRoster.SCOUT to listOf("scout", "skout", "scott", "skot", "স্কাউট", "স্কট", "स्काउट"),
            ZoyaAgentRoster.FINN to listOf("finn", "phin", "fin", "ফিন", "फिन"),
            ZoyaAgentRoster.MIMI to listOf("mimi", "mimy", "meemee", "মিমি", "মীমী", "মিমী", "मिमी"),
            ZoyaAgentRoster.KORA to listOf("kora", "cora", "koura", "কোরা", "कोरा"),
            ZoyaAgentRoster.BABLU to listOf("bablu", "babloo", "babulu", "babla", "বাবলু", "ববলু", "बबलू")
        )

        var bestIndex = Int.MAX_VALUE
        var bestAgent: ZoyaAgentProfile? = null
        for ((agent, names) in aliases) {
            for (token in names) {
                val isLatin = token.all { it in 'a'..'z' }
                val pattern = if (isLatin) {
                    Regex("(?<![a-z0-9])${Regex.escape(token)}(?:['’]s|-er|-ke|-re|-da|-vai|-bhai)?(?![a-z0-9])")
                } else {
                    Regex("(?<![\\u0980-\\u09FF\\u0900-\\u097F])${Regex.escape(token)}(?:র|ের|কে|দা|ভাই)?(?![\\u0980-\\u09FF\\u0900-\\u097F])")
                }
                val match = pattern.find(lower)
                if (match != null && match.range.first < bestIndex) {
                    bestIndex = match.range.first
                    bestAgent = agent
                }
            }
        }
        return bestAgent
    }

    fun sendMeetingCommand(
        context: Context,
        promptText: String,
        targetAgentId: String? = null,
        onMissingKey: () -> Unit = {}
    ) {
        ensureLoaded(context)
        LivePlatformConnectors.ensureLoaded(context)
        val cleanPrompt = promptText.trim()
        if (cleanPrompt.isEmpty()) return

        _userIsSpeaking.value = false
        if (_isBusy.value) stopSpeakingOnly()

        val appCtx = context.applicationContext
        val lang = ZoyaLanguage.fromKey(
            appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                .getString("preferred_language", null)
        )

        // Explicit spoken/typed name ALWAYS wins so ONLY that named teammate speaks!
        val explicitlyNamedAgent = detectAddressedAgent(cleanPrompt)
        val lower = cleanPrompt.lowercase(Locale.ROOT)
        if (explicitlyNamedAgent == null && targetAgentId == null) {
            when {
                lower.contains("daily") || lower.contains("batch") || lower.contains("3 post") || lower.contains("2 post") || lower.contains("ডেইলি") -> {
                    runDailyPipelineNow(context, isAutoLaunch = false, onMissingKey = onMissingKey)
                    return
                }
                lower.contains("queue") || lower.contains("screen share") || lower.contains("আজকের পোস্ট") -> {
                    showTodayQueueShare()
                    appendMessage(appCtx, AgentMeetingMessage(speakerId = "finn", speakerName = "Finn", text = "Screen share kore dilam bhai — ajker real post queue dekho!"))
                    return
                }
            }
        }

        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        if (apiKey.isEmpty()) {
            onMissingKey()
            return
        }

        val isFbPostCommand = isFacebookIntent(lower) && isPostActionIntent(lower)
        val resolvedAgent = explicitlyNamedAgent
            ?: (if (isFbPostCommand) ZoyaAgentRoster.FINN else null)
            ?: ZoyaAgentRoster.byId(targetAgentId)
            ?: detectSpecialistForTopic(lower)

        appendMessage(appCtx, AgentMeetingMessage(speakerId = "user", speakerName = "You", text = cleanPrompt))

        _isBusy.value = true
        _agentStatuses.value = ZoyaAgentRoster.all.associate { agent ->
            val shouldWork = resolvedAgent == null || resolvedAgent.id == agent.id
            agent.id to if (shouldWork) AgentWorkStatus.THINKING else AgentWorkStatus.LISTENING
        }
        _activeSpeakerId.value = resolvedAgent?.id ?: "manager"

        activeMeetingJob?.cancel()
        activeMeetingJob = scope.launch {
            try {
                if (resolvedAgent != null) {
                    handleSingleAgentTask(appCtx, apiKey, lang, resolvedAgent, cleanPrompt)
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

    private fun detectSpecialistForTopic(lower: String): ZoyaAgentProfile? = when {
        lower.contains("gmail") || lower.contains("brand") || lower.contains("sponsor") ||
            lower.contains("deal") || lower.contains("email") || lower.contains("mail") ||
            lower.contains("pricing") || lower.contains("rate") || lower.contains("client") ||
            lower.contains("whatsapp") || lower.contains("messenger") || lower.contains("auto reply") ||
            lower.contains("autoreply") || lower.contains("notification") || lower.contains("inbox") ||
            lower.contains("হোয়াটসঅ্যাপ") || lower.contains("স্পনসর") || lower.contains("ব্র্যান্ড") ||
            lower.contains("জিমেইল") || lower.contains("ইমেইল") || lower.contains("অটো রিপ্লাই") -> ZoyaAgentRoster.BABLU

        lower.contains("thumbnail") || lower.contains("ctr") || lower.contains("cover") ||
            lower.contains("poster") || lower.contains("design") || lower.contains("থাম্বনেল") ||
            lower.contains("থাম্বনেইল") || lower.contains("ডিজাইন") -> ZoyaAgentRoster.MIMI

        lower.contains("edit") || lower.contains("script") || lower.contains("pacing") ||
            lower.contains("cut") || lower.contains("b-roll") || lower.contains("story") ||
            lower.contains("voiceover") || lower.contains("retention") || lower.contains("এডিট") ||
            lower.contains("স্ক্রিপ্ট") || lower.contains("ভিডিও") -> ZoyaAgentRoster.KORA

        lower.contains("instagram") || lower.contains("insta") || lower.contains("reel") ||
            lower.contains("hook") || lower.contains("viral") || lower.contains("trend") ||
            lower.contains("growth") || lower.contains("hashtag") || lower.contains("algorithm") ||
            lower.contains("ইনস্টাগ্রাম") || lower.contains("রিল") || lower.contains("ভাইরাল") -> ZoyaAgentRoster.SCOUT

        isFacebookIntent(lower) || lower.contains("youtube") || lower.contains("yt") ||
            lower.contains("seo") || lower.contains("schedule") || lower.contains("subscriber") ||
            lower.contains("analytics") || lower.contains("monetiz") || lower.contains("shorts") ||
            lower.contains("ইউটিউব") || lower.contains("শিডিউল") || lower.contains("টাইম") -> ZoyaAgentRoster.FINN

        else -> null
    }

    private fun isFacebookIntent(lower: String): Boolean =
        lower.contains("facebook") || lower.contains("fb") || lower.contains("face book") ||
            lower.contains("ফেসবুক") || lower.contains("ফেইসবুক") || lower.contains("এফবি") ||
            lower.contains("এফ বি") || lower.contains("फ़ेसबुक")

    private fun isPostActionIntent(lower: String): Boolean =
        lower.contains("post") || lower.contains("publish") || lower.contains("upload") ||
            lower.contains("share") || lower.contains("পোস্ট") || lower.contains("পাবলিশ") ||
            lower.contains("আপলোড") || lower.contains("শেয়ার") || lower.contains("ছাড়") ||
            lower.contains("ছাড়") || lower.contains("দাও") || lower.contains("কর") ||
            lower.contains("पोस्ट") || lower.contains("पब्लिश")

    /**
     * Handles real Facebook Page publishing deterministically so an agent NEVER claims
     * "korchi / posted" when Facebook isn't connected or when Meta Graph API returns an error.
     */
    private suspend fun executeDirectFacebookPublishIfRequested(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        speakingAgent: ZoyaAgentProfile,
        userPrompt: String
    ): Boolean {
        val lower = userPrompt.lowercase(Locale.ROOT)
        if (!isFacebookIntent(lower) || !isPostActionIntent(lower)) return false

        LivePlatformConnectors.refreshStatus(appCtx)
        val connState = LivePlatformConnectors.state.value

        if (!connState.fbConnected) {
            val honestMsg = when (lang) {
                ZoyaLanguage.BANGLA -> "ভাই, ফেসবুক পেজ এখনো কানেক্ট করা হয়নি! উপরের Live বাটন থেকে Meta Page Token দিয়ে কানেক্ট করো, তারপর আমি সরাসরি ফেসবুকে পোস্ট করে দেব।"
                ZoyaLanguage.HINDI -> "भाई, फेसबुक पेज अभी कनेक्ट नहीं हुआ है! ऊपर Live बटन में Meta Page Token जोड़ो, फिर मैं सीधे पोस्ट कर दूँगा।"
                ZoyaLanguage.ENGLISH -> "Facebook Page isn't connected yet! Tap Live at the top to connect your Meta Page Token first, then I can publish directly."
                ZoyaLanguage.BANGLISH -> "Bhai, Facebook Page ekhono connect kora hoyni! Upore 'Live' button theke Meta Page Token add koro, tarpor ami direct FB-te post kore debo."
            }
            setSpeakerAndListeners(speakingAgent.id)
            appendMessage(appCtx, AgentMeetingMessage(speakerId = speakingAgent.id, speakerName = speakingAgent.name, text = honestMsg))
            prependTasks(
                appCtx,
                listOf(
                    AgentTaskItem(
                        agentId = speakingAgent.id,
                        title = "FB Post Blocked • Not Connected",
                        platform = "Facebook",
                        output = honestMsg
                    )
                )
            )
            speakLineAndWait(appCtx, speakingAgent, honestMsg)
            _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
                other.id to if (other.id == speakingAgent.id) AgentWorkStatus.DONE else AgentWorkStatus.LISTENING
            }
            _activeSpeakerId.value = null
            if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
            return true
        }

        // Connected LIVE! Either publish the next unposted DailyPostPackage OR draft a real post first.
        val queuedPost = _dailyPosts.value.firstOrNull { !it.posted }
        val captionToPublish: String
        val thumbPath: String?
        if (queuedPost != null) {
            captionToPublish = queuedPost.fullShareText()
            thumbPath = queuedPost.thumbnailPath
        } else {
            val draftSys = buildString {
                appendLine("Write ONE ready-to-publish engaging Facebook Page post matching the user's request for niche: ${_channelNiche.value}.")
                appendLine("Language rule: ${lang.promptInstruction}")
                appendLine("Return ONLY the post text with 3-4 relevant hashtags. No intro, no markdown, no quotes.")
            }
            val generated = callGemini(apiKey, draftSys, userPrompt, maxTokens = 450)?.trim()
            if (generated.isNullOrBlank()) {
                val failMsg = when (lang) {
                    ZoyaLanguage.BANGLA -> "পোস্টের লেখা তৈরি করতে পারিনি — একটু পরে আবার বলো ভাই!"
                    ZoyaLanguage.ENGLISH -> "Couldn't generate the Facebook post text right now — please try again."
                    ZoyaLanguage.HINDI -> "अभी फेसबुक पोस्ट का टेक्स्ट नहीं बन पाया — कृपया फिर से कहें।"
                    ZoyaLanguage.BANGLISH -> "Post-er lekha ready korte parini bhai — ektu por abar bolo!"
                }
                setSpeakerAndListeners(speakingAgent.id)
                appendMessage(appCtx, AgentMeetingMessage(speakerId = speakingAgent.id, speakerName = speakingAgent.name, text = failMsg))
                speakLineAndWait(appCtx, speakingAgent, failMsg)
                _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
                _activeSpeakerId.value = null
                return true
            }
            captionToPublish = generated
            thumbPath = null
        }

        val pubRes = LivePlatformConnectors.publishToFacebookPage(
            context = appCtx,
            message = captionToPublish,
            imagePath = thumbPath
        )

        if (pubRes.isSuccess) {
            if (queuedPost != null) {
                val updated = _dailyPosts.value.map { item ->
                    if (item.id == queuedPost.id) item.copy(posted = true) else item
                }
                _dailyPosts.value = updated
                persistPosts(appCtx, updated)
            }
            val realSummary = pubRes.getOrNull().orEmpty()
            val spokenConfirm = when (lang) {
                ZoyaLanguage.BANGLA -> "কাজ হয়ে গেছে ভাই! ${connState.fbPageName} ফেসবুক পেজে আসল পোস্ট লাইভ করে দিয়েছি!"
                ZoyaLanguage.HINDI -> "हो गया भाई! ${connState.fbPageName} फेसबुक पेज पर असली पोस्ट लाइव कर दी है!"
                ZoyaLanguage.ENGLISH -> "Done! Published live to your Facebook Page (${connState.fbPageName})!"
                ZoyaLanguage.BANGLISH -> "Done bhai! ${connState.fbPageName} Facebook Page-e real post LIVE kore diyechi!"
            }
            setSpeakerAndListeners(speakingAgent.id)
            appendMessage(
                appCtx,
                AgentMeetingMessage(
                    speakerId = speakingAgent.id,
                    speakerName = speakingAgent.name,
                    text = "$spokenConfirm\n$realSummary"
                )
            )
            prependTasks(
                appCtx,
                listOf(
                    AgentTaskItem(
                        agentId = speakingAgent.id,
                        title = "FB LIVE • ${connState.fbPageName}",
                        platform = "Facebook",
                        output = "$realSummary\n\n$captionToPublish",
                        thumbnailPath = thumbPath,
                        completed = true
                    )
                )
            )
            speakLineAndWait(appCtx, speakingAgent, spokenConfirm)
            _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
                other.id to if (other.id == speakingAgent.id) AgentWorkStatus.DONE else AgentWorkStatus.LISTENING
            }
        } else {
            val errReason = pubRes.exceptionOrNull()?.localizedMessage ?: "Meta Graph API error"
            val honestFail = when (lang) {
                ZoyaLanguage.BANGLA -> "ফেসবুকে পোস্ট করা যায়নি ভাই: $errReason"
                ZoyaLanguage.HINDI -> "फेसबुक पर पोस्ट नहीं हो पाया भाई: $errReason"
                ZoyaLanguage.ENGLISH -> "Facebook publish failed: $errReason"
                ZoyaLanguage.BANGLISH -> "Facebook-e post hoyni bhai — error ashche: $errReason"
            }
            setSpeakerAndListeners(speakingAgent.id)
            appendMessage(appCtx, AgentMeetingMessage(speakerId = speakingAgent.id, speakerName = speakingAgent.name, text = honestFail))
            prependTasks(
                appCtx,
                listOf(
                    AgentTaskItem(
                        agentId = speakingAgent.id,
                        title = "FB Publish Failed",
                        platform = "Facebook",
                        output = honestFail
                    )
                )
            )
            speakLineAndWait(appCtx, speakingAgent, honestFail)
            _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
                other.id to if (other.id == speakingAgent.id) AgentWorkStatus.IDLE else AgentWorkStatus.LISTENING
            }
        }
        _activeSpeakerId.value = null
        if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
        return true
    }

    private fun buildStudioContextBrief(appCtx: Context): String {
        val prefs = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val userName = prefs.getString("user_name", "")?.trim().orEmpty().ifBlank { "Creator" }
        val today = todayDateKey()
        val todays = _dailyPosts.value.filter { it.dateKey == today }
        val unpostedNext = todays.firstOrNull { !it.posted }?.title
        val conn = LivePlatformConnectors.state.value
        val connectedList = buildList {
            if (conn.gmailReady) add("Gmail")
            if (conn.youtubeReady) add("YouTube")
            if (conn.fbConnected) add("FB(${conn.fbPageName})")
            if (conn.igConnected) add("Instagram")
            if (conn.notificationAccessGranted && conn.autoReplyEnabled) add("AutoReply")
        }.ifEmpty { listOf("None connected yet") }
        return "Creator: $userName | Niche: ${_channelNiche.value} | Today's Queue: ${todays.size} posts (next: ${unpostedNext ?: "none"}) | Live Apps: ${connectedList.joinToString(", ")}"
    }

    private suspend fun gatherLivePlatformContext(
        appCtx: Context,
        agent: ZoyaAgentProfile,
        userPrompt: String
    ): String = coroutineScope {
        val lower = userPrompt.lowercase(Locale.ROOT)
        val notes = mutableListOf<String>()
        LivePlatformConnectors.refreshStatus(appCtx)
        val connState = LivePlatformConnectors.state.value

        // 1) Instant auto-reply toggle
        if ((lower.contains("auto reply") || lower.contains("autoreply") || lower.contains("অটো রিপ্লাই")) &&
            (lower.contains("on") || lower.contains("enable") || lower.contains("start") || lower.contains("চালু"))
        ) {
            val res = LivePlatformConnectors.enableAllSocialAutoReply(appCtx, true)
            notes.add("AUTO-REPLY EXECUTED: $res (Permission=${connState.notificationAccessGranted})")
        } else if ((lower.contains("auto reply") || lower.contains("autoreply") || lower.contains("অটো রিপ্লাই")) &&
            (lower.contains("off") || lower.contains("stop") || lower.contains("disable") || lower.contains("বন্ধ"))
        ) {
            val res = LivePlatformConnectors.enableAllSocialAutoReply(appCtx, false)
            notes.add("AUTO-REPLY EXECUTED: $res")
        }

        // 2) Notification Inbox read (instant local memory)
        val asksInbox = lower.contains("whatsapp") || lower.contains("হোয়াটসঅ্যাপ") ||
            lower.contains("message") || lower.contains("notification") || lower.contains("inbox") ||
            lower.contains("dm") || lower.contains("মেসেজ") || lower.contains("ইনবক্স")
        if (asksInbox) {
            val filter = when {
                lower.contains("whatsapp") || lower.contains("হোয়াটসঅ্যাপ") -> "WhatsApp"
                lower.contains("instagram") || lower.contains("insta") -> "Instagram"
                lower.contains("messenger") -> "Messenger"
                else -> null
            }
            notes.add(LivePlatformConnectors.getLiveNotificationInboxReport(appCtx, filter))
        }

        // 3) Direct Gmail email send when explicit email + send verb present
        val emailRegex = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
        val matchedEmail = emailRegex.find(userPrompt)?.value
        val wantsEmailFetch = lower.contains("gmail") || lower.contains("email") || lower.contains("inbox") ||
            lower.contains("sponsor") || lower.contains("mail") || lower.contains("জিমেইল") || lower.contains("ইমেইল")
        val wantsYtFetch = lower.contains("youtube") || lower.contains("yt") || lower.contains("subscriber") ||
            lower.contains("stats") || lower.contains("views") || lower.contains("channel") || lower.contains("ইউটিউব")
        val wantsIgFetch = (lower.contains("instagram") || lower.contains("insta") || lower.contains("ig") || lower.contains("ইনস্টাগ্রাম")) &&
            (lower.contains("comment") || lower.contains("stats") || lower.contains("activity") || lower.contains("follower") || lower.contains("check") || lower.contains("recent") || lower.contains("দেখ"))

        if (matchedEmail != null && (lower.contains("send") || lower.contains("pathao") || lower.contains("পাঠাও"))) {
            val res = withTimeoutOrNull(3500L) {
                LivePlatformConnectors.sendGmailEmail(
                    context = appCtx,
                    toEmail = matchedEmail,
                    subject = "Creator Collaboration — ${_channelNiche.value}",
                    bodyText = "Hi,\n\nI'd love to discuss a brand collaboration for our channel.\n\nBest regards,\nZoya Studio"
                )
            }
            notes.add(res?.getOrElse { "REAL GMAIL SEND ERROR: ${it.message}" } ?: "Gmail send timed out.")
        }

        val nowMs = System.currentTimeMillis()
        val parallelTasks = buildList {
            if (wantsEmailFetch && matchedEmail == null) {
                if (connState.gmailReady) {
                    val cached = liveSnapshotCache["gmail"]?.takeIf { nowMs - it.first < 45_000L }?.second
                    if (cached != null) {
                        notes.add(cached)
                    } else {
                        add(async {
                            val fetched = withTimeoutOrNull(2200L) {
                                LivePlatformConnectors.fetchRecentGmailMessages(appCtx, maxResults = 4)
                                    .getOrElse { "REAL GMAIL ERROR: ${it.message}" }
                            }
                            fetched?.also { liveSnapshotCache["gmail"] = nowMs to it }
                        })
                    }
                } else {
                    notes.add("Gmail OAuth API: NOT CONNECTED yet (connect in Live Apps).")
                }
            }

            if (wantsYtFetch) {
                if (connState.youtubeReady) {
                    val cached = liveSnapshotCache["youtube"]?.takeIf { nowMs - it.first < 45_000L }?.second
                    if (cached != null) {
                        notes.add(cached)
                    } else {
                        add(async {
                            val fetched = withTimeoutOrNull(2200L) {
                                LivePlatformConnectors.fetchYouTubeLiveSnapshot(appCtx)
                                    .getOrElse { "REAL YOUTUBE ERROR: ${it.message}" }
                            }
                            fetched?.also { liveSnapshotCache["youtube"] = nowMs to it }
                        })
                    }
                } else {
                    notes.add("YouTube OAuth API: NOT CONNECTED yet (connect in Live Apps).")
                }
            }

            if (wantsIgFetch) {
                if (connState.igConnected) {
                    val cached = liveSnapshotCache["instagram"]?.takeIf { nowMs - it.first < 45_000L }?.second
                    if (cached != null) {
                        notes.add(cached)
                    } else {
                        add(async {
                            val fetched = withTimeoutOrNull(2200L) {
                                LivePlatformConnectors.fetchInstagramRecentActivity(appCtx)
                                    .getOrElse { "REAL INSTAGRAM ERROR: ${it.message}" }
                            }
                            fetched?.also { liveSnapshotCache["instagram"] = nowMs to it }
                        })
                    }
                } else {
                    notes.add("Instagram Graph API: NOT CONNECTED yet (connect in Live Apps).")
                }
            }
        }

        if (parallelTasks.isNotEmpty()) {
            notes.addAll(parallelTasks.awaitAll().filterNotNull())
        }

        if (isFacebookIntent(lower)) {
            notes.add(
                if (connState.fbConnected) {
                    "Facebook Page LIVE: ${connState.fbPageName} (ID: ${connState.fbPageId})."
                } else {
                    "Facebook Page Graph API: NOT CONNECTED yet (connect Meta Page Token in Live Apps)."
                }
            )
        }

        notes.joinToString("\n").take(1400)
    }

    private suspend fun handleSingleAgentTask(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        agent: ZoyaAgentProfile,
        userPrompt: String
    ) {
        if (executeDirectFacebookPublishIfRequested(appCtx, apiKey, lang, agent, userPrompt)) {
            return
        }
        val liveContext = gatherLivePlatformContext(appCtx, agent, userPrompt)
        val studioBrief = buildStudioContextBrief(appCtx)
        val recentHistory = _messages.value.takeLast(6).map { it.speakerName to it.text }

        // If user asked Mimi for a thumbnail, generate a real local PNG immediately onto Screen Share
        val lowerPrompt = userPrompt.lowercase(Locale.ROOT)
        if (agent.id == "mimi" && (lowerPrompt.contains("thumbnail") || lowerPrompt.contains("cover") || lowerPrompt.contains("থাম্বনেল") || lowerPrompt.contains("থাম্বনেইল"))) {
            val headlineWords = userPrompt
                .replace(Regex("mimi|thumbnail|বানিয়ে|দাও|করে|create|make|design|please|bhai|একটা|for", RegexOption.IGNORE_CASE), " ")
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .take(4)
                .joinToString(" ")
                .ifBlank { "VIRAL STUDIO PICK" }
                .uppercase(Locale.ROOT)
            val pngPath = AgentThumbnailGenerator.generateThumbnailPng(
                context = appCtx,
                postId = UUID.randomUUID().toString(),
                headline = headlineWords,
                badgeText = "MIMI CTR",
                slotLabel = _channelNiche.value.take(18),
                paletteSeed = userPrompt.hashCode()
            )
            if (pngPath != null) {
                _sharedPanel.value = AgentScreenShare(
                    agentId = agent.id,
                    agentName = agent.name,
                    agentRole = agent.role,
                    title = "Thumbnail Ready • Handing to Kora",
                    subtitle = headlineWords,
                    accentHex = agent.accentHex,
                    thumbnailPath = pngPath,
                    highlights = listOf("High-contrast 1280×720 PNG created", "Handed off to Kora for Video Edit")
                )
            }
        }

        // Fast path: stream audio directly from pre-warmed Gemini Live API (zero text -> TTS delay!)
        val directMsgId = UUID.randomUUID().toString()
        val liveInstruction = buildString {
            append("You are ${agent.name} (${agent.role}). User specifically addressed YOU. ")
            append(agent.specialtyPrompt)
            append(" Studio Context: $studioBrief. ")
            append("Give an intelligent, structured, immediately useful answer in 2 crisp, confident natural sentences with real practical value (specific hook/step/strategy/number). ")
            append("Be respectful, warm, and executive-sharp — avoid childish jokes or fluff. ")
            append("HONESTY RULE: Never invent fake analytics, fake sent emails, or fake posts — quote ONLY real Live data if present, or state honestly if an app is NOT CONNECTED. ")
            if (liveContext.isNotBlank()) {
                append("\nREAL LIVE APP DATA:\n$liveContext\n")
            }
            append("Language rule: ${lang.promptInstruction}")
        }
        val liveTurn = AgentLiveFastAudioEngine.streamReplyDirectly(
            context = appCtx,
            apiKey = apiKey,
            agent = agent,
            lang = lang,
            systemInstruction = liveInstruction,
            userPrompt = userPrompt,
            recentContext = recentHistory,
            speakAudio = _speakerEnabled.value,
            onStarted = {
                if (!_userIsSpeaking.value) setSpeakerAndListeners(agent.id)
            },
            onTranscriptUpdate = { partial ->
                if (!_userIsSpeaking.value && partial.isNotBlank()) {
                    upsertStreamingMessage(appCtx, directMsgId, agent, partial)
                }
            }
        )
        if (_userIsSpeaking.value) return
        if (liveTurn != null && (liveTurn.playedAudio || liveTurn.transcript.isNotBlank())) {
            val spokenText = liveTurn.transcript.ifBlank { "Done bhai — ${agent.name} replied live!" }
            upsertStreamingMessage(appCtx, directMsgId, agent, spokenText)
            prependTasks(
                appCtx,
                listOf(
                    AgentTaskItem(
                        agentId = agent.id,
                        title = "${agent.name} • ${agent.role}",
                        platform = when (agent.id) {
                            "scout" -> "Instagram"
                            "finn" -> "Facebook • YouTube"
                            "mimi" -> "Thumbnails"
                            "kora" -> "Video Editor"
                            "bablu" -> "Gmail • Brand Deals"
                            else -> "IG • FB • YT"
                        },
                        output = if (liveContext.isNotBlank()) "$spokenText\n\n$liveContext" else spokenText
                    )
                )
            )
            if (agent.id == "bablu") _babluConnected.value = true
            _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
                other.id to if (other.id == agent.id) AgentWorkStatus.DONE else AgentWorkStatus.LISTENING
            }
            _activeSpeakerId.value = null
            _lastReplyCompletedMs.value = System.currentTimeMillis()
            return
        }

        // Fallback path only if direct Live API WebSocket is unreachable
        val sysPrompt = buildString {
            appendLine(agent.specialtyPrompt)
            appendLine("Be funny, warm, and natural — answer the user directly first! Never invent fake metrics or fake sent emails.")
            if (liveContext.isNotBlank()) {
                appendLine("REAL LIVE APP DATA:")
                appendLine(liveContext)
            }
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid raw JSON (no markdown fences):")
            appendLine("""{"title":"short task title","platform":"Instagram / Facebook / YouTube","thumbnailHeadline":"optional 3-5 bold words if thumbnail needed","summary":"1-2 playful natural spoken sentences for the voice meeting","output":"full actionable deliverable"}""")
        }

        val raw = callGemini(apiKey, sysPrompt, userPrompt, maxTokens = 900)
        if (_userIsSpeaking.value) return
        if (raw.isNullOrBlank()) {
            setAgentStatus(agent.id, AgentWorkStatus.IDLE)
            _activeSpeakerId.value = null
            val detail = (AgentLiveFastAudioEngine.lastError ?: lastGeminiError)?.take(110)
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
        if (agent.id == "mimi" && generatedThumb != null) {
            _sharedPanel.value = AgentScreenShare(
                agentId = agent.id,
                agentName = agent.name,
                agentRole = agent.role,
                title = "Thumbnail Shared with Kora",
                subtitle = thumbHeadline ?: title,
                accentHex = agent.accentHex,
                thumbnailPath = generatedThumb,
                highlights = listOf("1280×720 PNG created locally", "Ready for Kora Video Edit"),
                shareText = "$title\n\n$output"
            )
        } else if (agent.id == "bablu") {
            _babluConnected.value = true
            _sharedPanel.value = AgentScreenShare(
                agentId = agent.id,
                agentName = agent.name,
                agentRole = agent.role,
                title = title,
                subtitle = "Brand Deal / Sponsor Pitch",
                accentHex = agent.accentHex,
                highlights = output.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(4),
                shareText = output
            )
        }
        setSpeakerAndListeners(agent.id)
        appendMessage(appCtx, AgentMeetingMessage(speakerId = agent.id, speakerName = agent.name, text = summary))
        speakLineAndWait(appCtx, agent, summary)
        _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
            other.id to if (other.id == agent.id) AgentWorkStatus.DONE else AgentWorkStatus.LISTENING
        }
        _activeSpeakerId.value = null
        if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
    }

    private suspend fun handleManagerDelegation(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        userPrompt: String
    ) {
        val leadAgent = ZoyaAgentRoster.SCOUT
        if (executeDirectFacebookPublishIfRequested(appCtx, apiKey, lang, ZoyaAgentRoster.FINN, userPrompt)) {
            return
        }
        val liveContext = gatherLivePlatformContext(appCtx, leadAgent, userPrompt)
        val studioBrief = buildStudioContextBrief(appCtx)
        val recentHistory = _messages.value.takeLast(6).map { it.speakerName to it.text }

        // Fast path: reply IMMEDIATELY with direct Live API audio (no JSON text -> TTS wait!)
        val directMsgId = UUID.randomUUID().toString()
        val fastTeamInstruction = buildString {
            append("You are Scout, Lead Strategist speaking for the 5-agent creator studio team (Scout/Instagram Growth, Finn/FB & YT Ops, Mimi/Thumbnails & CTR, Kora/Video Editor & Scripts, Bablu/Brand Deals & Gmail). ")
            append("Studio Context: $studioBrief. ")
            append("Deliver a sharp, intelligent, immediately actionable answer in 2 concise natural sentences — no filler, no childish jokes. ")
            append("CRITICAL HONESTY RULE: Never claim you posted, emailed, or published anything unless REAL LIVE APP DATA confirms it succeeded. If an app is NOT CONNECTED yet, state that clearly! ")
            if (liveContext.isNotBlank()) {
                append("\nREAL LIVE APP DATA:\n$liveContext\n")
            }
            append("Language rule: ${lang.promptInstruction}")
        }
        val liveTurn = AgentLiveFastAudioEngine.streamReplyDirectly(
            context = appCtx,
            apiKey = apiKey,
            agent = leadAgent,
            lang = lang,
            systemInstruction = fastTeamInstruction,
            userPrompt = userPrompt,
            recentContext = recentHistory,
            speakAudio = _speakerEnabled.value,
            onStarted = {
                if (!_userIsSpeaking.value) setSpeakerAndListeners(leadAgent.id)
            },
            onTranscriptUpdate = { partial ->
                if (!_userIsSpeaking.value && partial.isNotBlank()) {
                    upsertStreamingMessage(appCtx, directMsgId, leadAgent, partial)
                }
            }
        )
        if (_userIsSpeaking.value) return
        if (liveTurn != null && (liveTurn.playedAudio || liveTurn.transcript.isNotBlank())) {
            val spokenText = liveTurn.transcript.ifBlank { "Got it bhai! Team ekhon-e kaj shuru korche!" }
            upsertStreamingMessage(appCtx, directMsgId, leadAgent, spokenText)
            prependTasks(
                appCtx,
                listOf(
                    AgentTaskItem(
                        agentId = leadAgent.id,
                        title = "Team Live Reply",
                        platform = "IG • FB • YT",
                        output = spokenText
                    )
                )
            )
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.DONE }
            _activeSpeakerId.value = null
            _lastReplyCompletedMs.value = System.currentTimeMillis()
            return
        }

        // Fallback path only if direct Live API WebSocket is unreachable
        val sysPrompt = buildString {
            appendLine("You run a HILARIOUS, LIVELY 5-agent creator studio voice call where everyone stayed completely silent while the user spoke, and NOW they take turns answering the user AND playfully teasing/roasting each other by name (just like a fun friend group on a call!):")
            appendLine("- scout (Male, Instagram): cheeky viral reels & hooks guy, tosses banter to Finn/Mimi.")
            appendLine("- finn (Male, Facebook): chill schedule & FB guy, jokes about keeping everyone on time.")
            appendLine("- mimi (Female, Thumbnails): claims thumbnails get all the clicks, teases Kora & hands PNG to Kora.")
            appendLine("- kora (Female, Video Editor): claps back playfully at Mimi, plans editing cuts & script.")
            appendLine("- bablu (Male, Brand Deals): polite funny newcomer handling sponsor emails & brand deals, calls user 'boss/bhai'.")
            appendLine("Keep EVERY 'summary' ULTRA SHORT (max 12-15 spoken words, crisp 1-liner like a real group call!). Be honest that Instagram/Facebook/YouTube posting uses 1-tap Share Sheet with the generated PNG thumbnail + caption (never invent fake money numbers).")
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid raw JSON (no markdown fences):")
            appendLine(
                """{"managerSummary":"1 short punchy kickoff line","thumbnailHeadline":"optional 3-5 bold words","agents":[""" +
                    """{"id":"scout","title":"...","platform":"Instagram","summary":"max 14-word funny line answering user","output":"Instagram hook/research"},""" +
                    """{"id":"finn","title":"...","platform":"Facebook","summary":"max 14-word chill teasing line","output":"Facebook/schedule plan"},""" +
                    """{"id":"mimi","title":"...","platform":"Thumbnails","summary":"max 14-word cheeky line handing PNG to Kora","output":"thumbnail concept"},""" +
                    """{"id":"kora","title":"...","platform":"Video Editor","summary":"max 14-word sassy clapback to Mimi + edit cue","output":"script & edit notes"},""" +
                    """{"id":"bablu","title":"...","platform":"Brand Deals","summary":"max 14-word polite funny brand deal line","output":"sponsor pitch email draft"}]}"""
            )
        }

        val raw = callGemini(apiKey, sysPrompt, userPrompt, maxTokens = 1750)
        if (_userIsSpeaking.value) return
        if (raw.isNullOrBlank()) {
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
            _activeSpeakerId.value = null
            val detail = (AgentLiveFastAudioEngine.lastError ?: lastGeminiError)?.take(120)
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
                    "finn" -> "Kora" to "Bablu"
                    "bablu" -> "Finn" to null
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

                if (profile.id == "mimi" && sharedThumbPath != null) {
                    _sharedPanel.value = AgentScreenShare(
                        agentId = profile.id,
                        agentName = profile.name,
                        agentRole = profile.role,
                        title = "Thumbnail Shared with Kora",
                        subtitle = sharedThumbHeadline ?: title,
                        accentHex = profile.accentHex,
                        thumbnailPath = sharedThumbPath,
                        highlights = listOf("1280×720 PNG saved locally", "Passed to Kora for Video Editing")
                    )
                } else if (profile.id == "bablu") {
                    _babluConnected.value = true
                }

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
        if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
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

        val baseModels = listOf(
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-3-flash-preview",
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-2.5-pro"
        )
        val models = buildList {
            if (cachedEndpointKey == apiKey && cachedRestModelId.isNotBlank() && cachedRestModelId in baseModels) {
                add(cachedRestModelId)
            }
            for (m in baseModels) {
                if (m !in this) add(m)
            }
        }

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
                        put("temperature", 0.65)
                        put("maxOutputTokens", maxTokens)
                        if (!isProModel && (modelId == "gemini-2.5-flash" || modelId == "gemini-2.5-flash-lite")) {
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
                        cachedRestModelId = modelId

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
            delay(450L)
            return
        }
        val clean = text.trim().take(240)
        if (clean.isEmpty()) return

        // Prefer the already pre-warmed Gemini Live neural voice pool for instant human-sounding speech
        val apiKey = VoicePreviewPlayer.resolveApiKey(appCtx)
        if (apiKey.isNotEmpty()) {
            val lang = ZoyaLanguage.fromKey(
                appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                    .getString("preferred_language", null)
            )
            val playedFast = AgentLiveFastAudioEngine.speakExactLineFast(
                context = appCtx,
                apiKey = apiKey,
                agent = agent,
                lang = lang,
                exactText = clean,
                onStarted = {
                    if (!_userIsSpeaking.value) _activeSpeakerId.value = agent.id
                }
            )
            if (playedFast || _userIsSpeaking.value) return
        }

        withTimeoutOrNull(34_000L) {
            suspendCancellableCoroutine<Unit> { cont ->
                cont.invokeOnCancellation { VoicePreviewPlayer.stopPreview() }
                VoicePreviewPlayer.speakGuideText(
                    context = appCtx,
                    cacheKey = "agent_v3_${agent.id}_${clean.hashCode()}",
                    spokenText = clean,
                    voiceName = agent.voiceName,
                    bengaliText = clean,
                    englishText = clean,
                    customStylePrompt = agent.voiceStylePrompt,
                    voiceOverride = agent.toDirectVoiceOption(),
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

    private fun upsertStreamingMessage(
        appCtx: Context,
        messageId: String,
        agent: ZoyaAgentProfile,
        text: String
    ) {
        val current = _messages.value
        val existingIdx = current.indexOfLast { it.id == messageId }
        val newMsg = AgentMeetingMessage(
            id = messageId,
            speakerId = agent.id,
            speakerName = agent.name,
            text = text
        )
        val updated = if (existingIdx >= 0) {
            current.toMutableList().apply { set(existingIdx, newMsg) }
        } else {
            (current + newMsg).takeLast(MAX_MESSAGES)
        }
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
