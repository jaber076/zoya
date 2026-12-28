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
        role = "Instagram",
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_scout,
        accentHex = 0xFF38BDF8,
        voiceName = "Puck",
        devicePitch = 1.01f,
        deviceRateFactor = 1.08f,
        voiceStylePrompt = "You are Scout, a cheeky, fast-talking, hyper-energetic young male Instagram creator buddy. Deliver ONLY the exact requested sentence with upbeat grin and snappy comedic timing.",
        specialtyPrompt = "You are Scout, the cheeky, energetic male Instagram & Trends agent. You spot viral reels, trending hooks, read real Instagram comments/DM notifications, and playfully tease Finn and Mimi."
    )

    val FINN = ZoyaAgentProfile(
        id = "finn",
        name = "Finn",
        role = "Facebook & YT",
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_finn,
        accentHex = 0xFF34D399,
        voiceName = "Fenrir",
        devicePitch = 0.85f,
        deviceRateFactor = 0.98f,
        voiceStylePrompt = "You are Finn, a laid-back, deep-voiced, chill desi male buddy who runs Facebook & YouTube scheduling. Deliver ONLY the exact requested sentence in a relaxed, warm, slightly amused tone.",
        specialtyPrompt = "You are Finn, the funny, chill male Facebook & YouTube Schedule agent. You plan daily 2-3 posts, check live YouTube channel stats, publish to connected Facebook Pages, and keep everyone on deadline."
    )

    val MIMI = ZoyaAgentProfile(
        id = "mimi",
        name = "Mimi",
        role = "Thumbnails",
        gender = AgentGender.FEMALE,
        avatarRes = R.drawable.img_agent_mimi,
        accentHex = 0xFF2DD4BF,
        voiceName = "Leda",
        devicePitch = 1.12f,
        deviceRateFactor = 1.03f,
        voiceStylePrompt = "You are Mimi, a bubbly, playful, cheeky young female thumbnail designer. Deliver ONLY the exact requested sentence with smiling teasing energy and natural rhythm.",
        specialtyPrompt = "You are Mimi, the witty, bubbly female Thumbnail Designer. You create bold PNG thumbnails and hand them directly to Kora the Video Editor, playfully claiming your thumbnails bring all the clicks."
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
        deviceRateFactor = 1.06f,
        voiceStylePrompt = "You are Kora, a sharp, confident, witty, slightly sassy female video editor who loves roasting Mimi back. Deliver ONLY the exact requested sentence crisply and expressively.",
        specialtyPrompt = "You are Kora, the sharp, playful female Video Editor & Script Director. You take Mimi's thumbnail PNG and Scout's hook, assemble shot-by-shot editing cues, cuts, voiceover script, and caption, then hand off to Finn."
    )

    val BABLU = ZoyaAgentProfile(
        id = "bablu",
        name = "Bablu",
        role = "Gmail & Deals",
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_bablu,
        accentHex = 0xFFA78BFA,
        voiceName = "Charon",
        devicePitch = 0.92f,
        deviceRateFactor = 0.95f,
        voiceStylePrompt = "You are Bablu, an ultra-polite, humble, soft-spoken yet hilarious male newcomer handling brand deals and Gmail. Deliver ONLY the exact requested sentence gently with respectful comedic charm.",
        specialtyPrompt = "You are Bablu, the polite yet hilarious male Brand Deals & Gmail agent. You check real Gmail inbox messages, send sponsor replies/emails when connected, and handle WhatsApp/Gmail business inquiries for the creator."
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
            val res = LivePlatformConnectors.publishToFacebookPage(appCtx, post.fullShareText())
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
                    ZoyaAgentRoster.SCOUT to "হ্যালো$nameCall! আমি স্কাউট, ইনস্টাগ্রাম আর ট্রেন্ডিং রিলস রিসার্চ করি।",
                    ZoyaAgentRoster.FINN to if (todayCount > 0) {
                        "সালাম ভাই! আমি ফিন, আজ $todayCount টা পোস্ট ফেসবুক আর ইউটিউবে সাজানো আছে।"
                    } else {
                        "সালাম ভাই! আমি ফিন, ফেসবুক আর ইউটিউব পোস্ট শিডিউল করি।"
                    },
                    ZoyaAgentRoster.MIMI to "হাই ভাই! আমি মিমি, ভাইরাল সব থাম্বনেল ডিজাইন করি!",
                    ZoyaAgentRoster.KORA to "হ্যালো ভাই! আমি কোরা, ভিডিও এডিট আর স্ক্রিপ্ট রেডি করি।",
                    ZoyaAgentRoster.BABLU to "প্রণাম বড় ভাই! আমি বাবলু — আজই মিমি আমাকে ব্র্যান্ড ডিলের জন্য এনেছে!"
                )
                1 -> listOf(
                    ZoyaAgentRoster.MIMI to "ভাই সত্যি বলো, সব ভিউ তো আমার থাম্বনেলেই আসে!",
                    ZoyaAgentRoster.KORA to "ওয়েই মিমি! আর এডিটিং কি তোর মামা করে নাকি?",
                    ZoyaAgentRoster.SCOUT to "হা হা! শুরু হয়ে গেল আবার দুজনের ঝগড়া!",
                    ZoyaAgentRoster.FINN to "চুপ করো দুজনে — পোস্টের টাইম হয়ে গেছে!",
                    ZoyaAgentRoster.BABLU to "ভাই, ঝগড়া বাদ দিন — স্পনসর ইমেইল রেডি করতে বলি?"
                )
                else -> listOf(
                    ZoyaAgentRoster.SCOUT to "ভাই, আজকের ট্রেন্ডিং রিলসের আইডিয়া একদম আগুন!",
                    ZoyaAgentRoster.FINN to "ভালো! আমি ফেসবুকে শেয়ার কিউ সাজিয়ে রাখছি।",
                    ZoyaAgentRoster.MIMI to "পিএনজি থাম্বনেল বানিয়ে কোরাকে পাঠিয়ে দেব এখুনি!",
                    ZoyaAgentRoster.KORA to "পাঠা মিমি, কাট আর স্ক্রিপ্ট আমি উড়িয়ে দেব!",
                    ZoyaAgentRoster.BABLU to "আপনি খালি ভিডিও বানান ভাই, ব্র্যান্ড ডিল আমি দেখছি!"
                )
            }
            ZoyaLanguage.HINDI -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.SCOUT to "जी भाई! मैं स्काउट हूँ, इंस्टाग्राम और वायरल रील्स देखता हूँ!",
                    ZoyaAgentRoster.FINN to if (todayCount > 0) {
                        "राम राम भाई! मैं फिन हूँ, आज $todayCount पोस्ट लाइन में हैं!"
                    } else {
                        "राम राम भाई! मैं फिन हूँ, फेसबुक और यूट्यूब पोस्ट शेड्यूल करता हूँ!"
                    },
                    ZoyaAgentRoster.MIMI to "गुड मॉर्निंग भाई! मैं मिमी हूँ, क्लिकेबल थंबनेल बनाती हूँ!",
                    ZoyaAgentRoster.KORA to "हेलो भाई! मैं कोरा हूँ, वीडियो एडिटिंग और स्क्रिप्ट मेरा काम है!",
                    ZoyaAgentRoster.BABLU to "प्रणाम बड़े भैया! हम बबलू हैं — आज ही मिमी ने ब्रांड डील्स के लिए रखा है!"
                )
                1 -> listOf(
                    ZoyaAgentRoster.MIMI to "भाई, थंबनेल तो मैंने बनाए हैं — व्यूज मेरे नाम!",
                    ZoyaAgentRoster.KORA to "ओये मिमी! और एडिटिंग क्या तेरे चाचा ने करी थी?",
                    ZoyaAgentRoster.SCOUT to "लो भाई, हर मीटिंग में इनका यही चलता है!",
                    ZoyaAgentRoster.FINN to "अरे चुप करो दोनों, पोस्ट का टाइम निकल रहा है!",
                    ZoyaAgentRoster.BABLU to "बड़े भैया, आप बस वीडियो बनाइए — डील हम लेके आएंगे!"
                )
                else -> listOf(
                    ZoyaAgentRoster.SCOUT to "भाई, आज के वायरल रील्स के हुक एकदम कड़क हैं!",
                    ZoyaAgentRoster.FINN to "बढ़िया! फेसबुक और यूट्यूब का शेड्यूल मैं संभाल रहा हूँ।",
                    ZoyaAgentRoster.MIMI to "मैं तुरंत बोल्ड पीएनजी थंबनेल बनाकर कोरा को भेज रही हूँ!",
                    ZoyaAgentRoster.KORA to "भेज दे मिमी, कट और स्क्रिप्ट मेरा ज़िम्मा!",
                    ZoyaAgentRoster.BABLU to "प्रणाम भैया, स्पॉन्सर ईमेल ड्राफ्ट करना हो तो बोलिएगा!"
                )
            }
            ZoyaLanguage.ENGLISH -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.SCOUT to "Hey boss! I'm Scout — I research trending Instagram hooks!",
                    ZoyaAgentRoster.FINN to if (todayCount > 0) {
                        "Yo boss! I'm Finn — $todayCount posts are queued for Facebook and YouTube!"
                    } else {
                        "Yo boss! I'm Finn — I schedule your daily posts on Facebook and YouTube!"
                    },
                    ZoyaAgentRoster.MIMI to "Morning boss! I'm Mimi — I design your bold viral thumbnails!",
                    ZoyaAgentRoster.KORA to "Hey boss! I'm Kora — I handle your scripts and video edits!",
                    ZoyaAgentRoster.BABLU to "Greetings boss! I'm Bablu — Mimi just hired me for brand deals!"
                )
                1 -> listOf(
                    ZoyaAgentRoster.MIMI to "Let's be real boss, my thumbnails get all the clicks!",
                    ZoyaAgentRoster.KORA to "Excuse me Mimi? Who cuts the whole video though?",
                    ZoyaAgentRoster.SCOUT to "Ooh, round two already — grab popcorn boss!",
                    ZoyaAgentRoster.FINN to "Knock it off you two, we've got deadlines!",
                    ZoyaAgentRoster.BABLU to "Respectfully boss, just make videos — I'll chase sponsors!"
                )
                else -> listOf(
                    ZoyaAgentRoster.SCOUT to "Fresh trending hook spotted for Reels today!",
                    ZoyaAgentRoster.FINN to "Sweet, I'll line up Instagram, Facebook and YouTube!",
                    ZoyaAgentRoster.MIMI to "Generating a fresh PNG thumbnail for Kora now!",
                    ZoyaAgentRoster.KORA to "Send it Mimi, my timeline cuts are ready!",
                    ZoyaAgentRoster.BABLU to "Standing by for brand outreach emails, boss!"
                )
            }
            ZoyaLanguage.BANGLISH -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.SCOUT to "Hello$nameCall! Ami Scout, Instagram ar viral reels research kori!",
                    ZoyaAgentRoster.FINN to if (todayCount > 0) {
                        "Salam bhai! Ami Finn, aj $todayCount ta post Facebook ar YouTube queue-te!"
                    } else {
                        "Salam bhai! Ami Finn, Facebook ar YouTube post schedule handle kori!"
                    },
                    ZoyaAgentRoster.MIMI to "Hi bhai! Ami Mimi, viral sob thumbnail design kori!",
                    ZoyaAgentRoster.KORA to "Hello bhai! Ami Kora, video edit ar script amar kaaj!",
                    ZoyaAgentRoster.BABLU to "Salam boro bhai! Ami Bablu — ajkei Mimi hire korse brand deals-er jonno!"
                )
                1 -> listOf(
                    ZoyaAgentRoster.MIMI to "Bhai shotti bolo, view toh shob amar thumbnail-ei ashe!",
                    ZoyaAgentRoster.KORA to "Oye Mimi! Ar editing ki tor mama korse naki?",
                    ZoyaAgentRoster.SCOUT to "Haha bhai! Shuru hoye gelo abar dujoner jhogra!",
                    ZoyaAgentRoster.FINN to "Chup koro dujone — posting-er time chole jachhe!",
                    ZoyaAgentRoster.BABLU to "Boro bhai, jhogra baad den — apni video banan, deal ami anbo!"
                )
                else -> listOf(
                    ZoyaAgentRoster.SCOUT to "Bhai, ajker viral reel idea ekdom osthir!",
                    ZoyaAgentRoster.FINN to "Darun! Facebook ar YouTube queue ami shajachhi.",
                    ZoyaAgentRoster.MIMI to "PNG thumbnail baniye Kora-ke ekhoni pathachhi!",
                    ZoyaAgentRoster.KORA to "Patha Mimi, cut ar script amar jimmay!",
                    ZoyaAgentRoster.BABLU to "Sponsor email draft lagle bolben bhai, ami ready!"
                )
            }
        }

        // Prefetch turns 2..5 immediately while turn 1 speaks so intros flow 1-by-1 without pauses!
        if (_speakerEnabled.value) {
            welcomeTurns.drop(1).forEach { (nextAgent, nextLine) ->
                val cleanPrefetch = nextLine.trim().take(220)
                VoicePreviewPlayer.prefetchGuideText(
                    context = appCtx,
                    cacheKey = "agent_v3_${nextAgent.id}_${cleanPrefetch.hashCode()}",
                    spokenText = cleanPrefetch,
                    voiceName = nextAgent.voiceName,
                    bengaliText = cleanPrefetch,
                    englishText = cleanPrefetch,
                    customStylePrompt = nextAgent.voiceStylePrompt,
                    voiceOverride = nextAgent.toDirectVoiceOption()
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

        val resolvedAgent = explicitlyNamedAgent
            ?: ZoyaAgentRoster.byId(targetAgentId)
            ?: when {
                lower.contains("gmail") || lower.contains("brand") || lower.contains("sponsor") || lower.contains("deal") || lower.contains("email") || lower.contains("whatsapp") || lower.contains("messenger") || lower.contains("auto reply") || lower.contains("autoreply") || lower.contains("notification") || lower.contains("হোয়াটসঅ্যাপ") || lower.contains("স্পনসর") || lower.contains("ব্র্যান্ড") || lower.contains("জিমেইল") || lower.contains("অটো রিপ্লাই") -> ZoyaAgentRoster.BABLU
                lower.contains("thumbnail") || lower.contains("থাম্বনেল") -> ZoyaAgentRoster.MIMI
                lower.contains("edit") || lower.contains("script") || lower.contains("এডিট") || lower.contains("স্ক্রিপ্ট") -> ZoyaAgentRoster.KORA
                lower.contains("instagram") || lower.contains("insta") || lower.contains("ইনস্টাগ্রাম") -> ZoyaAgentRoster.SCOUT
                lower.contains("facebook") || lower.contains("youtube") || lower.contains("ফেসবুক") || lower.contains("ইউটিউব") -> ZoyaAgentRoster.FINN
                else -> null
            }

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

    private suspend fun gatherLivePlatformContext(
        appCtx: Context,
        agent: ZoyaAgentProfile,
        userPrompt: String
    ): String {
        val lower = userPrompt.lowercase(Locale.ROOT)
        val notes = mutableListOf<String>()
        LivePlatformConnectors.refreshStatus(appCtx)
        val connState = LivePlatformConnectors.state.value

        // 1) Auto-reply toggle commands for WhatsApp/IG/Messenger/Gmail notifications
        if ((lower.contains("auto reply") || lower.contains("autoreply") || lower.contains("অটো রিপ্লাই")) &&
            (lower.contains("on") || lower.contains("enable") || lower.contains("start") || lower.contains("চালু"))
        ) {
            val res = LivePlatformConnectors.enableAllSocialAutoReply(appCtx, true)
            notes.add("AUTO-REPLY ACTION EXECUTED: $res. Notification permission granted=${connState.notificationAccessGranted}.")
        } else if ((lower.contains("auto reply") || lower.contains("autoreply") || lower.contains("অটো রিপ্লাই")) &&
            (lower.contains("off") || lower.contains("stop") || lower.contains("disable") || lower.contains("বন্ধ"))
        ) {
            val res = LivePlatformConnectors.enableAllSocialAutoReply(appCtx, false)
            notes.add("AUTO-REPLY ACTION EXECUTED: $res")
        }

        // 2) Live Notification Inbox read (WhatsApp, Instagram, Messenger, Gmail notifications)
        if (lower.contains("whatsapp") || lower.contains("হোয়াটসঅ্যাপ") || lower.contains("message") || lower.contains("notification") || lower.contains("inbox") || lower.contains("dm")) {
            val filter = when {
                lower.contains("whatsapp") || lower.contains("হোয়াটসঅ্যাপ") -> "WhatsApp"
                lower.contains("instagram") || lower.contains("insta") -> "Instagram"
                lower.contains("messenger") -> "Messenger"
                else -> null
            }
            notes.add(LivePlatformConnectors.getLiveNotificationInboxReport(appCtx, filter))
        }

        // 3) Real Gmail API (Bablu)
        if (agent.id == "bablu" || lower.contains("gmail") || lower.contains("email") || lower.contains("mail") || lower.contains("sponsor")) {
            val emailRegex = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
            val matchedEmail = emailRegex.find(userPrompt)?.value
            if (matchedEmail != null && (lower.contains("send") || lower.contains("pathao") || lower.contains("পাঠাও"))) {
                val res = LivePlatformConnectors.sendGmailEmail(
                    context = appCtx,
                    toEmail = matchedEmail,
                    subject = "Creator Collaboration — ${_channelNiche.value}",
                    bodyText = "Hi,\n\nI'd love to discuss a brand collaboration for our channel.\n\nBest regards,\nZoya Studio"
                )
                notes.add(res.getOrElse { "REAL GMAIL SEND ERROR: ${it.message}" })
            } else if (connState.gmailReady) {
                val inboxRes = LivePlatformConnectors.fetchRecentGmailMessages(appCtx, maxResults = 4)
                notes.add(inboxRes.getOrElse { "REAL GMAIL ERROR: ${it.message}" })
            } else {
                val notifReport = LivePlatformConnectors.getLiveNotificationInboxReport(appCtx, "Gmail")
                notes.add("Gmail OAuth API status: NOT CONNECTED yet (connect in Live Apps button). Device Gmail notifications: $notifReport")
            }
        }

        // 4) Real YouTube Data API (Finn or YouTube queries)
        if (lower.contains("youtube") || lower.contains("yt") || lower.contains("subscriber") || lower.contains("channel") || lower.contains("ইউটিউব")) {
            if (connState.youtubeReady) {
                val ytRes = LivePlatformConnectors.fetchYouTubeLiveSnapshot(appCtx)
                notes.add(ytRes.getOrElse { "REAL YOUTUBE ERROR: ${it.message}" })
            } else {
                notes.add("YouTube OAuth API status: NOT CONNECTED yet (connect Google OAuth in Live Apps to read real subscribers & comments).")
            }
        }

        // 5) Real Facebook Page Graph API (Finn or Facebook queries)
        if (lower.contains("facebook") || lower.contains("fb") || lower.contains("ফেসবুক")) {
            if (lower.contains("publish") || lower.contains("post") || lower.contains("পোস্ট")) {
                if (connState.fbConnected) {
                    val todayPost = _dailyPosts.value.firstOrNull { !it.posted }
                    val bodyText = todayPost?.fullShareText() ?: userPrompt
                    val pubRes = LivePlatformConnectors.publishToFacebookPage(appCtx, bodyText)
                    if (pubRes.isSuccess && todayPost != null) {
                        togglePostPosted(appCtx, todayPost.id)
                    }
                    notes.add(pubRes.getOrElse { "REAL FACEBOOK PUBLISH ERROR: ${it.message}" })
                } else {
                    notes.add("Facebook Page Graph API: NOT CONNECTED yet (enter Meta Page Token in Live Apps, or use 1-tap Share Post on the Daily Board).")
                }
            } else {
                notes.add(
                    if (connState.fbConnected) {
                        "Facebook Page CONNECTED LIVE: ${connState.fbPageName} (ID: ${connState.fbPageId}). Ready for live posting."
                    } else {
                        "Facebook Page Graph API: NOT CONNECTED yet (connect Page Token in Live Apps)."
                    }
                )
            }
        }

        // 6) Real Instagram Graph API (Scout or Instagram queries)
        if (lower.contains("instagram") || lower.contains("insta") || lower.contains("ig") || lower.contains("ইনস্টাগ্রাম")) {
            if (connState.igConnected) {
                val igRes = LivePlatformConnectors.fetchInstagramRecentActivity(appCtx)
                notes.add(igRes.getOrElse { "REAL INSTAGRAM ERROR: ${it.message}" })
            } else {
                notes.add("Instagram Business Graph API: NOT CONNECTED yet (connect Meta Token in Live Apps for live IG comments/stats, or enable Notification Access for DM auto-reply).")
            }
        }

        return notes.joinToString("\n").take(1400)
    }

    private suspend fun handleSingleAgentTask(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        agent: ZoyaAgentProfile,
        userPrompt: String
    ) {
        val liveContext = gatherLivePlatformContext(appCtx, agent, userPrompt)
        val recentHistory = _messages.value.takeLast(6).map { it.speakerName to it.text }

        // Fast path: stream audio directly from pre-warmed Gemini Live API (zero text -> TTS delay!)
        val directMsgId = UUID.randomUUID().toString()
        val liveInstruction = buildString {
            append("You are ${agent.name} (${agent.role}). The user addressed ONLY YOU by name. ")
            append(agent.specialtyPrompt)
            append(" Answer ONLY as ${agent.name} directly in 1-2 crisp, funny, expressive natural sentences right away. ")
            append("Never pretend to be another teammate. Never invent fake numbers, fake sent emails, or fake posts — report the real Live Connection data below honestly. ")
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
        // Fast path: reply IMMEDIATELY with direct Live API audio (no JSON text -> TTS wait!)
        val leadAgent = ZoyaAgentRoster.SCOUT
        val directMsgId = UUID.randomUUID().toString()
        val fastTeamInstruction = buildString {
            append("You are Scout speaking first on behalf of the 5-agent creator studio team (Scout/Instagram, Finn/Facebook, Mimi/Thumbnails, Kora/Video Editor, Bablu/Brand Deals). ")
            append("Answer the user directly and fast in 1-2 crisp, funny, punchy natural sentences, briefly mentioning which teammate handles the follow-up. ")
            append("Language rule: ${lang.promptInstruction}")
        }
        val liveTurn = AgentLiveFastAudioEngine.streamReplyDirectly(
            context = appCtx,
            apiKey = apiKey,
            agent = leadAgent,
            lang = lang,
            systemInstruction = fastTeamInstruction,
            userPrompt = userPrompt,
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
