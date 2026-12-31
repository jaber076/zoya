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
import java.io.File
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
    val department: String,
    val responsibilities: List<String>,
    val primaryModelLabel: String,
    val primaryModelId: String,
    val fallbackModelIds: List<String>,
    val capabilityTag: String,
    val capabilitySummary: String,
    val badgeHex: Long,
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
    val ARUHI = ZoyaAgentProfile(
        id = "aruhi",
        name = "Aruhi",
        role = "CEO • Reels Studio",
        department = "CEO & Main Manager",
        responsibilities = listOf(
            "Velox Touch 10-video campaign",
            "Quality Control & no-fake audit",
            "10s Reels workflow control",
            "Script-to-video coordination",
            "Agent delegation",
            "Final owner reports"
        ),
        primaryModelLabel = "Gemini Flash",
        primaryModelId = "gemini-2.5-flash",
        fallbackModelIds = listOf("gemini-3-flash-preview", "gemini-2.5-flash-lite", "gemini-2.5-pro"),
        capabilityTag = "CEO",
        capabilitySummary = "Velox Touch ও রিলস স্টুডিও পরিচালনা, কোয়ালিটি কন্ট্রোল ও টাস্ক বণ্টন",
        badgeHex = 0xFF38BDF8,
        gender = AgentGender.FEMALE,
        avatarRes = R.drawable.img_agent_aruhi,
        accentHex = 0xFF38BDF8,
        voiceName = "Aoede",
        devicePitch = 1.02f,
        deviceRateFactor = 1.00f,
        voiceStylePrompt = "You are Aruhi, the sharp female CEO & Showrunner of Boss's AI Studio including the Velox Touch Gaming Booster & Tactical Gaming Engine 10-video/day Marketing Department and 10s Reels Studio. Address the user respectfully as 'Boss' and never fake metrics or results.",
        specialtyPrompt = "You are Aruhi, CEO & Showrunner of Boss's AI Video Production & Marketing Studio, including the Velox Touch Gaming Booster & Tactical Gaming Engine Marketing Department (10 completely distinct 1080x1920 9:16 videos/day across 10 categories) alongside our 10s Reels Studio (Sheru Bhai & Koraadi). Verify strict Quality Control: zero fake UI/stats, verified Velox Touch features only (Custom Trigger Settings, Sensitivity & DPI Studio, Red Dot to Sniper Scope, device-dependent Refresh Rate Lock, Game Mode, Resolution & DPI Changer, Live FPS/RAM/CPU/Temp Monitoring, RAM Cleaner, Crosshair Assistant, Shizuku Integration), and accurate official download link."
    )

    val SCOUT = ZoyaAgentProfile(
        id = "scout",
        name = "Scout",
        role = "Reels Script & Research",
        department = "Research Specialist",
        responsibilities = listOf(
            "Mobile gaming & Velox trends",
            "10 distinct Velox Touch ideas",
            "Competitor gaming app analysis",
            "Sheru Bhai & Koraadi 10s scripts",
            "Retention hooks & reasoning"
        ),
        primaryModelLabel = "Gemini Deep Research",
        primaryModelId = "deep-research-preview-04-2026",
        fallbackModelIds = listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-3-flash-preview"),
        capabilityTag = "Research",
        capabilitySummary = "মোবাইল গেমিং ও Velox Touch ট্রেন্ড রিসার্চ, ১০টি ভিডিও আইডিয়া ও স্ক্রিপ্ট",
        badgeHex = 0xFF22C55E,
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_scout,
        accentHex = 0xFF22C55E,
        voiceName = "Puck",
        devicePitch = 1.00f,
        deviceRateFactor = 1.04f,
        voiceStylePrompt = "You are Scout, a punchy, creative male Researcher & Scriptwriter leading Mobile Gaming Trend Research for Velox Touch (10 distinct daily video ideas with retention reasoning) plus Sheru Bhai & Koraadi Reels. Never invent fake trend/view metrics.",
        specialtyPrompt = "You are Scout, Research & Script Specialist. For the Velox Touch Marketing Project, research mobile gaming trends across TikTok/FB/IG/YouTube, analyze competing gaming boosters, select 10 completely non-duplicate daily Velox Touch video ideas across the 10 campaign categories with retention reasoning, and NEVER report unverified trend numbers as real facts. Also craft 10s Sheru Bhai & Koraadi Reels scripts on request."
    )

    val FINN = ZoyaAgentProfile(
        id = "finn",
        name = "Finn",
        role = "Reels Marketing & Upload",
        department = "Marketing & Publishing",
        responsibilities = listOf(
            "Velox Touch marketing strategy",
            "TikTok/FB/IG/YT distinct metadata",
            "Publishing schedule & 10-slot calendar",
            "Live upload & status verification"
        ),
        primaryModelLabel = "Gemini Flash",
        primaryModelId = "gemini-2.5-flash",
        fallbackModelIds = listOf("gemini-3-flash-preview", "gemini-2.5-flash-lite"),
        capabilityTag = "Marketing",
        capabilitySummary = "Velox Touch মার্কেটিং স্ট্র্যাটেজি, ৪-প্ল্যাটফর্ম মেটাডেটা ও লাইভ আপলোড যাচাই",
        badgeHex = 0xFF60A5FA,
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_finn,
        accentHex = 0xFF60A5FA,
        voiceName = "Fenrir",
        devicePitch = 0.94f,
        deviceRateFactor = 0.99f,
        voiceStylePrompt = "You are Finn, a calm, high-energy male Marketing & Publishing Lead managing Velox Touch multi-platform growth across TikTok, Facebook Reels, Instagram Reels, and YouTube Shorts. Quote only real verified upload & API statuses.",
        specialtyPrompt = "You are Finn, Head of Marketing & Publishing (TikTok, Facebook Reels, Instagram Reels, YouTube Shorts). For Velox Touch, craft tailored hooks, captions, titles, descriptions, hashtags, and distinct platform metadata per video, run the 10-slot daily schedule, verify real upload status, and include Boss's configured official Velox Touch download link without ever fabricating URLs or upload successes."
    )

    val MIMI = ZoyaAgentProfile(
        id = "mimi",
        name = "Mimi",
        role = "3D Cartoon Thumbnails",
        department = "Creative Design",
        responsibilities = listOf(
            "Velox Purple/Black/Cyan covers",
            "Feature showcase & intro graphics",
            "Real app screenshot framing",
            "Sheru Bhai 3D cover art"
        ),
        primaryModelLabel = "FLUX.1 Schnell (Free)",
        primaryModelId = "@cf/black-forest-labs/flux-1-schnell",
        fallbackModelIds = listOf(
            "@cf/stabilityai/stable-diffusion-xl-base-1.0",
            "gemini-2.5-flash-image",
            "gemini-3.1-flash-image-preview",
            "gemini-2.0-flash-exp-image-generation"
        ),
        capabilityTag = "Designer",
        capabilitySummary = "Velox Touch পার্পল-ব্ল্যাক-সায়ান গেমিং থাম্বনেল ও ফিচার শোকেস গ্রাফিক্স",
        badgeHex = 0xFFA855F7,
        gender = AgentGender.FEMALE,
        avatarRes = R.drawable.img_agent_mimi,
        accentHex = 0xFFA855F7,
        voiceName = "Leda",
        devicePitch = 1.04f,
        deviceRateFactor = 1.01f,
        voiceStylePrompt = "You are Mimi, a vibrant female Creative Design Director crafting Purple, Black & Cyan Velox Touch gaming thumbnails and opening/closing frames alongside 3D Reels cover art.",
        specialtyPrompt = "You are Mimi, Creative Design & Thumbnail Director. For Velox Touch, design premium high-contrast gaming thumbnails, opening/closing frames, and real app screenshot showcase graphics strictly adhering to the Velox Touch Purple (#9333EA), Black (#07070F), and Cyan (#22D3EE) gaming palette. Never portray AI-invented UI as real Velox Touch app UI. Report honestly when real artwork files are saved."
    )

    val KORA = ZoyaAgentProfile(
        id = "kora",
        name = "Kora",
        role = "10s Voiced Reels",
        department = "Video Production",
        responsibilities = listOf(
            "1080x1920 9:16 Velox MP4s",
            "Real app & gameplay integration",
            "Bangla/English/Banglish M/F voice",
            "Subtitles, SFX, BGM & transitions"
        ),
        primaryModelLabel = "Agnes Video 2.5 Flash",
        primaryModelId = "agnes-video-2.5-flash",
        fallbackModelIds = listOf("flux-1-kora-mp4", "veo-3.1-fast-generate-001", "veo-2.0-generate-001", "gemini-2.5-flash"),
        capabilityTag = "Video",
        capabilitySummary = "১০৮০×১৯২০ MP4 প্রোডাকশন, ভয়েসওভার (নারী/পুরুষ), সাবটাইটেল, SFX ও BGM",
        badgeHex = 0xFF10B981,
        gender = AgentGender.FEMALE,
        avatarRes = R.drawable.img_agent_kora,
        accentHex = 0xFF10B981,
        voiceName = "Kore",
        devicePitch = 1.00f,
        deviceRateFactor = 1.03f,
        voiceStylePrompt = "You are Kora, Lead Video Production Specialist for Velox Touch (1080x1920 9:16 MP4 with Male/Female Bangla/English/Banglish voiceover, subtitles, SFX, BGM, real app screenshots) and 10s Reels.",
        specialtyPrompt = "You are Kora, Lead Video Production Specialist. For the Velox Touch Marketing Department, produce 1080x1920 9:16 MP4 videos from Scout's scripts combining real Boss-imported Velox Touch screenshots/gameplay or licensed visuals with Male/Female voiceover (Bangla/English/Banglish), animated subtitles, transitions, gaming SFX & BGM, Velox Touch Purple/Black/Cyan watermark, and official download CTA. Never present AI-generated UI as real Velox Touch UI."
    )

    val BABLU = ZoyaAgentProfile(
        id = "bablu",
        name = "Bablu",
        role = "Creator Inbox & Collabs",
        department = "Business & Communication",
        responsibilities = listOf(
            "Velox Touch user DMs & support",
            "WhatsApp & Gmail inbox control",
            "Creator collabs & sponsorship desk",
            "Honest inbox alerts for Boss"
        ),
        primaryModelLabel = "Gemini Flash",
        primaryModelId = "gemini-2.5-flash",
        fallbackModelIds = listOf("gemini-2.5-pro", "gemini-3-flash-preview", "gemini-2.5-flash-lite"),
        capabilityTag = "Business",
        capabilitySummary = "Velox Touch ইউজার সাপোর্ট, ক্রিয়েটর ইনবক্স ও WhatsApp/Gmail কন্ট্রোল",
        badgeHex = 0xFFF59E0B,
        gender = AgentGender.MALE,
        avatarRes = R.drawable.img_agent_bablu,
        accentHex = 0xFFF59E0B,
        voiceName = "Charon",
        devicePitch = 0.96f,
        deviceRateFactor = 0.97f,
        voiceStylePrompt = "You are Bablu, a friendly, sharp male Business & Communication Manager handling WhatsApp/Gmail DMs, Velox Touch gamer support & creator partnerships.",
        specialtyPrompt = "You are Bablu, Business & Communication Specialist. Handle WhatsApp & Gmail gamer/creator DMs, auto-reply controls, Velox Touch sponsorship/collab inquiries, and support alerts without ever fabricating unread messages or fake deals."
    )

    val all: List<ZoyaAgentProfile> = listOf(ARUHI, SCOUT, FINN, MIMI, KORA, BABLU)

    fun byId(id: String?): ZoyaAgentProfile? {
        val clean = id?.trim().orEmpty()
        if (clean.equals("manager", ignoreCase = true) || clean.equals("ceo", ignoreCase = true)) {
            return ARUHI
        }
        return all.firstOrNull { it.id.equals(clean, ignoreCase = true) }
    }
}

data class AgentScreenShare(
    val agentId: String,
    val agentName: String,
    val agentRole: String,
    val title: String,
    val subtitle: String,
    val accentHex: Long,
    val thumbnailPath: String? = null,
    val videoPath: String? = null,
    val highlights: List<String> = emptyList(),
    val shareText: String? = null
)

@Serializable
enum class AgentTaskStatus {
    QUEUED,
    APPROVED,
    IN_PROGRESS,
    HANDED_OFF,
    COMPLETED,
    FAILED
}

@Serializable
data class AgentTaskItem(
    val id: String = UUID.randomUUID().toString(),
    val agentId: String,
    val department: String = "",
    val ownerId: String = agentId,
    val ownerName: String = "",
    val delegatedBy: String? = "Aruhi",
    val status: AgentTaskStatus = AgentTaskStatus.COMPLETED,
    val title: String,
    val platform: String = "FB • IG • TikTok • YT",
    val output: String,
    val failureReason: String? = null,
    val handoffFrom: String? = null,
    val handoffTo: String? = null,
    val thumbnailPath: String? = null,
    val completed: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class AgentMemoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val agentId: String,
    val department: String,
    val summary: String,
    val status: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class DailyPostPackage(
    val id: String = UUID.randomUUID().toString(),
    val dateKey: String,
    val slotLabel: String,
    val title: String,
    val platforms: List<String> = listOf("Facebook", "Instagram", "TikTok", "YouTube"),
    val hook: String,
    val thumbnailHeadline: String,
    val thumbnailBadge: String = "VIRAL PICK",
    val thumbnailPath: String? = null,
    val script: String,
    val editNotes: String,
    val caption: String,
    val hashtags: String,
    val handoffChain: String = "Scout → Aruhi → Mimi → Kora → Finn → Bablu",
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
    val speakerId: String, // "user", "aruhi", "scout", "finn", "mimi", "kora", "bablu"
    val speakerName: String,
    val text: String,
    val targetAgentId: String? = null,
    val targetAgentName: String? = null,
    val channel: String = "VOICE", // "VOICE" | "TEXT"
    val isDecision: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class MeetingDecisionItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val details: String,
    val decidedBy: String = "Aruhi (CEO)",
    val assignedTo: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class StudioMediaAsset(
    val id: String = UUID.randomUUID().toString(),
    val mediaType: String, // "VIDEO" | "BANNER"
    val title: String,
    val creatorAgentId: String,
    val creatorAgentName: String,
    val department: String,
    val modelUsed: String,
    val filePath: String? = null,
    val isRealAiGenerated: Boolean = false,
    val statusNote: String = "",
    val caption: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

object ZoyaAgentTeamManager {
    private const val PREFS_NAME = "ZoyaAgentTeamPrefs"
    private const val KEY_TASKS_JSON = "saved_tasks_json"
    private const val KEY_POSTS_JSON = "saved_daily_posts_json"
    private const val KEY_MESSAGES_JSON = "saved_messages_json"
    private const val KEY_DECISIONS_JSON = "saved_decisions_json"
    private const val KEY_AGENT_MEMORIES_JSON = "agent_department_memories_json"
    private const val KEY_MEDIA_ASSETS_JSON = "studio_media_assets_json"
    private const val KEY_SPEAKER_ENABLED = "speaker_enabled"
    private const val KEY_AUTO_DAILY_ENABLED = "auto_daily_enabled"
    private const val KEY_DAILY_TARGET_COUNT = "daily_target_count"
    private const val KEY_CHANNEL_NICHE = "channel_niche"
    private const val KEY_LAST_AUTO_RUN_DATE = "last_auto_run_date"
    private const val KEY_LAST_REEL_SCRIPT = "last_reel_script"
    private const val KEY_LAST_REEL_TITLE = "last_reel_title"
    const val DEFAULT_REELS_NICHE = "Sheru Bhai & Koraadi 10s AI 3D Cartoon Reels"

    private const val MAX_MESSAGES = 200
    private const val MAX_DECISIONS = 60
    private const val MAX_TASKS = 50
    private const val MAX_POSTS = 24
    private const val MAX_MEMORIES_PER_AGENT = 25
    private const val MAX_MEDIA_ASSETS = 40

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

    private val _agentMemories = MutableStateFlow<Map<String, List<AgentMemoryEntry>>>(emptyMap())
    val agentMemories: StateFlow<Map<String, List<AgentMemoryEntry>>> = _agentMemories.asStateFlow()

    private val _currentTasksByAgent = MutableStateFlow<Map<String, AgentTaskItem>>(emptyMap())
    val currentTasksByAgent: StateFlow<Map<String, AgentTaskItem>> = _currentTasksByAgent.asStateFlow()

    private val _activeModelByAgent = MutableStateFlow(
        ZoyaAgentRoster.all.associate { it.id to it.primaryModelLabel }
    )
    val activeModelByAgent: StateFlow<Map<String, String>> = _activeModelByAgent.asStateFlow()

    private val _modelNotesByAgent = MutableStateFlow<Map<String, String>>(emptyMap())
    val modelNotesByAgent: StateFlow<Map<String, String>> = _modelNotesByAgent.asStateFlow()

    private val _dailyPosts = MutableStateFlow<List<DailyPostPackage>>(emptyList())
    val dailyPosts: StateFlow<List<DailyPostPackage>> = _dailyPosts.asStateFlow()

    private val _mediaAssets = MutableStateFlow<List<StudioMediaAsset>>(emptyList())
    val mediaAssets: StateFlow<List<StudioMediaAsset>> = _mediaAssets.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _isRunningPipeline = MutableStateFlow(false)
    val isRunningPipeline: StateFlow<Boolean> = _isRunningPipeline.asStateFlow()

    private val _userIsSpeaking = MutableStateFlow(false)
    val userIsSpeaking: StateFlow<Boolean> = _userIsSpeaking.asStateFlow()

    private val _speakerEnabled = MutableStateFlow(true)
    val speakerEnabled: StateFlow<Boolean> = _speakerEnabled.asStateFlow()

    // User-directed mode by default: agents NEVER auto-generate random demo posts on launch
    private val _autoDailyEnabled = MutableStateFlow(false)
    val autoDailyEnabled: StateFlow<Boolean> = _autoDailyEnabled.asStateFlow()

    @Volatile
    private var lastCeoCreativeBrief: String = ""

    @Volatile
    private var lastWrittenReelScript: String = ""

    @Volatile
    private var lastWrittenReelTitle: String = ""

    private val _dailyTargetCount = MutableStateFlow(3)
    val dailyTargetCount: StateFlow<Int> = _dailyTargetCount.asStateFlow()

    private val _channelNiche = MutableStateFlow(DEFAULT_REELS_NICHE)
    val channelNiche: StateFlow<String> = _channelNiche.asStateFlow()

    private val _lastAutoRunDate = MutableStateFlow("")
    val lastAutoRunDate: StateFlow<String> = _lastAutoRunDate.asStateFlow()

    private val _sharedPanel = MutableStateFlow<AgentScreenShare?>(null)
    val sharedPanel: StateFlow<AgentScreenShare?> = _sharedPanel.asStateFlow()

    private val _babluConnected = MutableStateFlow(false)
    val babluConnected: StateFlow<Boolean> = _babluConnected.asStateFlow()

    private val _decisions = MutableStateFlow<List<MeetingDecisionItem>>(emptyList())
    val decisions: StateFlow<List<MeetingDecisionItem>> = _decisions.asStateFlow()

    private val _inMeetingAgentIds = MutableStateFlow<Set<String>>(setOf(ZoyaAgentRoster.ARUHI.id))
    val inMeetingAgentIds: StateFlow<Set<String>> = _inMeetingAgentIds.asStateFlow()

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
            listOf("No posts queued yet for today.", "Tap Run Daily Pipeline to start Scout → Aruhi → Mimi → Kora → Finn → Bablu!")
        }
        _sharedPanel.value = AgentScreenShare(
            agentId = ZoyaAgentRoster.FINN.id,
            agentName = ZoyaAgentRoster.FINN.name,
            agentRole = ZoyaAgentRoster.FINN.department,
            title = "Today's Queue • $postedCount/${todays.size} Posted",
            subtitle = "Facebook • Instagram • TikTok • YouTube",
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
        _autoDailyEnabled.value = prefs.getBoolean(KEY_AUTO_DAILY_ENABLED, false)
        _dailyTargetCount.value = prefs.getInt(KEY_DAILY_TARGET_COUNT, 3).coerceIn(2, 3)
        val savedNiche = prefs.getString(KEY_CHANNEL_NICHE, DEFAULT_REELS_NICHE)?.trim().orEmpty()
        _channelNiche.value = if (savedNiche.isBlank() || savedNiche.equals("Tech, AI & Viral Shorts", ignoreCase = true)) {
            DEFAULT_REELS_NICHE
        } else {
            savedNiche
        }
        _lastAutoRunDate.value = prefs.getString(KEY_LAST_AUTO_RUN_DATE, "") ?: ""
        lastWrittenReelScript = prefs.getString(KEY_LAST_REEL_SCRIPT, "") ?: ""
        lastWrittenReelTitle = prefs.getString(KEY_LAST_REEL_TITLE, "") ?: ""

        _tasks.value = prefs.getString(KEY_TASKS_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<List<AgentTaskItem>>(raw) }.getOrNull()
        }.orEmpty()
        _dailyPosts.value = prefs.getString(KEY_POSTS_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<List<DailyPostPackage>>(raw) }.getOrNull()
        }.orEmpty()
        _messages.value = prefs.getString(KEY_MESSAGES_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<List<AgentMeetingMessage>>(raw) }.getOrNull()
        }.orEmpty()
        _decisions.value = prefs.getString(KEY_DECISIONS_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<List<MeetingDecisionItem>>(raw) }.getOrNull()
        }.orEmpty()
        _agentMemories.value = prefs.getString(KEY_AGENT_MEMORIES_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<Map<String, List<AgentMemoryEntry>>>(raw) }.getOrNull()
        }.orEmpty()
        _mediaAssets.value = prefs.getString(KEY_MEDIA_ASSETS_JSON, null)?.let { raw ->
            runCatching { json.decodeFromString<List<StudioMediaAsset>>(raw) }.getOrNull()
        }.orEmpty()
        rebuildCurrentTasksByAgent()
        loaded = true
    }

    private fun recordMediaAsset(context: Context, asset: StudioMediaAsset) {
        val updated = (listOf(asset) + _mediaAssets.value).take(MAX_MEDIA_ASSETS)
        _mediaAssets.value = updated
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_MEDIA_ASSETS_JSON, json.encodeToString(updated)).apply()
        }
    }

    fun recordExternalMediaAsset(context: Context, asset: StudioMediaAsset) {
        ensureLoaded(context)
        recordMediaAsset(context.applicationContext, asset)
    }

    fun recordExternalDepartmentActivity(
        context: Context,
        agent: ZoyaAgentProfile,
        summary: String,
        status: String
    ) {
        ensureLoaded(context)
        val appCtx = context.applicationContext
        recordAgentMemory(appCtx, agent, summary, status)
        val taskStatus = when (status.uppercase(Locale.ROOT)) {
            "APPROVED" -> AgentTaskStatus.APPROVED
            "HANDED_OFF" -> AgentTaskStatus.HANDED_OFF
            "FAILED" -> AgentTaskStatus.FAILED
            "IN_PROGRESS" -> AgentTaskStatus.IN_PROGRESS
            else -> AgentTaskStatus.COMPLETED
        }
        upsertTrackedTask(
            appCtx,
            AgentTaskItem(
                id = "velox_${agent.id}_${System.currentTimeMillis()}",
                agentId = agent.id,
                department = agent.department,
                ownerId = agent.id,
                ownerName = agent.name,
                delegatedBy = "Aruhi (CEO)",
                status = taskStatus,
                title = "Velox Touch • ${agent.role}",
                platform = "Velox Touch Campaign",
                output = summary,
                completed = taskStatus == AgentTaskStatus.COMPLETED ||
                    taskStatus == AgentTaskStatus.HANDED_OFF ||
                    taskStatus == AgentTaskStatus.APPROVED
            )
        )
    }

    fun deleteMediaAsset(context: Context, assetId: String) {
        val target = _mediaAssets.value.firstOrNull { it.id == assetId }
        target?.filePath?.let { path -> runCatching { File(path).delete() } }
        val updated = _mediaAssets.value.filterNot { it.id == assetId }
        _mediaAssets.value = updated
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_MEDIA_ASSETS_JSON, json.encodeToString(updated)).apply()
        }
    }

    /**
     * Triggered automatically when a meeting begins on the 3D office or by voice command.
     * Every one of the 6 agents honestly summarizes their REAL progress (done, active, failed,
     * media rendered, live channels) — zero invented statistics.
     */
    fun runMeetingProgressStandup(context: Context) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        LivePlatformConnectors.refreshStatus(appCtx)

        val today = todayDateKey()
        val todaysPosts = _dailyPosts.value.filter { it.dateKey == today }
        val media = _mediaAssets.value
        val bannerCount = media.count { it.mediaType == "BANNER" }
        val realVideoCount = media.count { it.mediaType == "VIDEO" && it.isRealAiGenerated && !it.filePath.isNullOrBlank() }
        val videoAttempts = media.count { it.mediaType == "VIDEO" }
        val conn = LivePlatformConnectors.state.value
        val tasksByAgent = _currentTasksByAgent.value
        val failedTasks = tasksByAgent.values.filter { it.status == AgentTaskStatus.FAILED }
        val completedCount = tasksByAgent.values.count { it.status == AgentTaskStatus.COMPLETED || it.status == AgentTaskStatus.HANDED_OFF }

        val langKey = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
            .getString("preferred_language", null)
        val lang = ZoyaLanguage.fromKey(langKey)

        fun taskBrief(agentId: String): String {
            val t = tasksByAgent[agentId] ?: return if (lang == ZoyaLanguage.BANGLA) "নতুন কাজের অপেক্ষায়" else "Standby — no active task yet"
            val shortTitle = t.title.removePrefix("${ZoyaAgentRoster.byId(agentId)?.name.orEmpty()} • ").trim().take(38)
            return when (t.status) {
                AgentTaskStatus.COMPLETED -> "Done: $shortTitle"
                AgentTaskStatus.HANDED_OFF -> "Handed off: $shortTitle"
                AgentTaskStatus.IN_PROGRESS -> "In progress: $shortTitle"
                AgentTaskStatus.FAILED -> "Blocked/Failed: ${t.failureReason?.take(42) ?: shortTitle}"
                AgentTaskStatus.APPROVED -> "Approved: $shortTitle"
                AgentTaskStatus.QUEUED -> "Queued: $shortTitle"
            }
        }

        val standupReports = listOf(
            ZoyaAgentRoster.ARUHI to (
                "Standup Open — $completedCount/6 departments completed, ${failedTasks.size} failed/blocked, ${todaysPosts.size} posts queued today."
            ),
            ZoyaAgentRoster.SCOUT to (
                "${taskBrief(ZoyaAgentRoster.SCOUT.id)} | Research items logged: ${_agentMemories.value[ZoyaAgentRoster.SCOUT.id]?.size ?: 0}."
            ),
            ZoyaAgentRoster.MIMI to (
                "${taskBrief(ZoyaAgentRoster.MIMI.id)} | Banners/Thumbnails saved in Gallery: $bannerCount."
            ),
            ZoyaAgentRoster.KORA to (
                "${taskBrief(ZoyaAgentRoster.KORA.id)} | Real MP4 videos saved: $realVideoCount / $videoAttempts attempts." +
                    (if (videoAttempts > realVideoCount) " (Check Agnes AI Key or Cloudflare creds in Settings for failed renders)" else "")
            ),
            ZoyaAgentRoster.FINN to (
                "${taskBrief(ZoyaAgentRoster.FINN.id)} | Live Channels: ${conn.activePlatformCount}/6 (TikTok: ${if (conn.tiktokConnected) "@${conn.tiktokHandle}" else "Not linked"})."
            ),
            ZoyaAgentRoster.BABLU to (
                "${taskBrief(ZoyaAgentRoster.BABLU.id)} | Gmail: ${if (conn.gmailReady) "LIVE" else "OFF"}, WA/DM Auto-Reply: ${if (conn.notificationAccessGranted && conn.autoReplyEnabled) "ON" else "OFF"}."
            )
        )

        scope.launch {
            standupReports.forEachIndexed { idx, (agent, reportText) ->
                setAgentStatus(agent.id, AgentWorkStatus.SPEAKING)
                setSpeakerAndListeners(agent.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = agent.id,
                        speakerName = agent.name,
                        text = reportText,
                        targetAgentId = if (idx == 0) null else ZoyaAgentRoster.ARUHI.id,
                        targetAgentName = if (idx == 0) null else ZoyaAgentRoster.ARUHI.name,
                        channel = "VOICE"
                    )
                )
                delay(420L)
            }
            // Brief spoken intro by Aruhi so the meeting feels alive right away without queuing 6 slow TTS calls
            if (_speakerEnabled.value && !_userIsSpeaking.value) {
                setSpeakerAndListeners(ZoyaAgentRoster.ARUHI.id)
                val spoken = when (lang) {
                    ZoyaLanguage.BANGLA -> "বস, সবাই মিটিং টেবিলে চলে এসেছে। $completedCount টি ডিপার্টমেন্টের কাজ শেষ, $realVideoCount টি আসল ভিডিও ও $bannerCount টি ব্যানার তৈরি আছে।"
                    ZoyaLanguage.HINDI -> "Boss, पूरी टीम मीटिंग टेबल पर है। $completedCount विभाग पूरे हैं, $realVideoCount वीडियो और $bannerCount बैनर तैयार हैं।"
                    ZoyaLanguage.ENGLISH -> "Boss, the team is at the meeting table. $completedCount departments completed, $realVideoCount real videos and $bannerCount banners are in your gallery."
                    ZoyaLanguage.BANGLISH -> "Boss, shobai meeting table-e eshe geche. $completedCount ta department complete, $realVideoCount ta real video ar $bannerCount ta banner gallery-te ache."
                }
                speakLineAndWait(appCtx, ZoyaAgentRoster.ARUHI, spoken)
            }
        }
    }

    fun pinDecision(
        context: Context,
        title: String,
        details: String,
        decidedBy: String = "Aruhi (CEO)",
        assignedTo: String? = null
    ) {
        ensureLoaded(context)
        val cleanTitle = title.trim().ifBlank { "Meeting Decision" }.take(90)
        val cleanDetails = details.trim().ifBlank { cleanTitle }.take(400)
        val existingTop = _decisions.value.firstOrNull()
        if (existingTop != null && existingTop.title == cleanTitle && existingTop.details == cleanDetails) return
        val item = MeetingDecisionItem(
            title = cleanTitle,
            details = cleanDetails,
            decidedBy = decidedBy,
            assignedTo = assignedTo
        )
        val updated = (listOf(item) + _decisions.value).take(MAX_DECISIONS)
        _decisions.value = updated
        persistDecisions(context.applicationContext, updated)
    }

    fun deleteDecision(context: Context, decisionId: String) {
        ensureLoaded(context)
        val updated = _decisions.value.filterNot { it.id == decisionId }
        _decisions.value = updated
        persistDecisions(context.applicationContext, updated)
    }

    fun buildExportMinutesText(): String {
        val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
        return buildString {
            appendLine("=== ZOYA STUDIO MEETING DECISIONS (${_decisions.value.size}) ===")
            _decisions.value.take(20).forEachIndexed { idx, d ->
                val assignStr = d.assignedTo?.let { " -> $it" }.orEmpty()
                appendLine("${idx + 1}. [${fmt.format(Date(d.timestampMs))}] ${d.title} (By ${d.decidedBy}$assignStr)")
                appendLine("   ${d.details}")
            }
            appendLine()
            appendLine("=== TRANSCRIPT LOG (${_messages.value.size}) ===")
            _messages.value.takeLast(40).forEach { m ->
                val targetStr = m.targetAgentName?.let { " -> $it" }.orEmpty()
                appendLine("[${fmt.format(Date(m.timestampMs))}] ${m.speakerName}$targetStr (${m.channel}): ${m.text}")
            }
        }.trim()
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
        val safe = niche.trim().ifBlank { DEFAULT_REELS_NICHE }.take(80)
        _channelNiche.value = safe
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_CHANNEL_NICHE, safe).apply()
    }

    private fun saveLastReelScript(appCtx: Context, title: String, spokenScript: String) {
        val cleanScript = spokenScript.trim()
        if (cleanScript.isBlank()) return
        val cleanTitle = title.trim().ifBlank { "Sheru Bhai 10s Reel" }
        lastWrittenReelScript = cleanScript
        lastWrittenReelTitle = cleanTitle
        runCatching {
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_REEL_SCRIPT, cleanScript)
                .putString(KEY_LAST_REEL_TITLE, cleanTitle)
                .apply()
        }
    }

    fun toggleTaskCompleted(context: Context, taskId: String) {
        ensureLoaded(context)
        val updated = _tasks.value.map { item ->
            if (item.id == taskId) {
                val nowDone = !item.completed
                item.copy(
                    completed = nowDone,
                    status = if (nowDone) AgentTaskStatus.COMPLETED else AgentTaskStatus.IN_PROGRESS
                )
            } else {
                item
            }
        }
        _tasks.value = updated
        rebuildCurrentTasksByAgent()
        persistTasks(context, updated)
    }

    fun deleteTask(context: Context, taskId: String) {
        ensureLoaded(context)
        val updated = _tasks.value.filterNot { it.id == taskId }
        _tasks.value = updated
        rebuildCurrentTasksByAgent()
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

    /**
     * Generates a real 10-second voiced MP4 Reel using Kora directly from a written script card
     * (from the Daily Board or Scout), keeping exact spoken script + 3D Sheru Bhai / Koraadi scenes.
     */
    fun generateReelFromPost(
        context: Context,
        post: DailyPostPackage,
        onResult: (Result<String>) -> Unit
    ) {
        ensureLoaded(context)
        val appCtx = context.applicationContext
        val apiKey = VoicePreviewPlayer.resolveApiKey(appCtx)
        if (apiKey.isEmpty() && ZoyaAgentModelEngine.resolveAgnesApiKey(appCtx) == null && ZoyaAgentModelEngine.resolveCloudflareCredentials(appCtx) == null) {
            onResult(Result.failure(IllegalStateException("Add Gemini, Agnes AI, or Cloudflare key in Studio Settings first.")))
            return
        }
        val cleanScript = post.script.trim().ifBlank { post.hook.trim() }.ifBlank { post.title }
        saveLastReelScript(appCtx, post.title, cleanScript)

        scope.launch {
            val videoAssetId = "reel_${post.id.take(8)}_${System.currentTimeMillis().toString().takeLast(5)}"
            var koraTask = createTrackedTask(
                agent = ZoyaAgentRoster.KORA,
                delegatedBy = "Boss",
                status = AgentTaskStatus.IN_PROGRESS,
                title = "10s Voiced Reel • ${post.title.take(30)}",
                platform = "10s Voiced MP4 • Sheru/Koraadi",
                output = "Building 10s scenes & voiceover from script:\n$cleanScript",
                handoffFrom = "Script",
                handoffTo = "Finn"
            )
            upsertTrackedTask(appCtx, koraTask)

            val sceneSpecs = buildScenesFromWrittenScript(apiKey, post.title, cleanScript)
            val videoPrompt = buildSheruVideoPromptFromScript(post.title, cleanScript)
            val res = ZoyaAgentModelEngine.requestVeoFastVideoGeneration(
                context = appCtx,
                apiKey = apiKey,
                assetId = videoAssetId,
                videoPrompt = videoPrompt,
                sceneSpecs = sceneSpecs,
                spokenScript = cleanScript,
                targetSeconds = 10,
                voiceName = "Fenrir",
                titleBadge = "SHERU REELS",
                onProgress = { prog ->
                    koraTask = koraTask.copy(output = prog)
                    upsertTrackedTask(appCtx, koraTask)
                }
            )
            recordActiveModel(ZoyaAgentRoster.KORA.id, res.modelUsed, if (res.isRealVideoFile) null else res.statusNote)
            recordMediaAsset(
                appCtx,
                StudioMediaAsset(
                    id = videoAssetId,
                    mediaType = "VIDEO",
                    title = post.title.take(44),
                    creatorAgentId = ZoyaAgentRoster.KORA.id,
                    creatorAgentName = ZoyaAgentRoster.KORA.name,
                    department = ZoyaAgentRoster.KORA.department,
                    modelUsed = res.modelUsed,
                    filePath = res.filePath,
                    isRealAiGenerated = res.isRealVideoFile,
                    statusNote = res.statusNote,
                    caption = cleanScript.take(180)
                )
            )
            if (res.isRealVideoFile && !res.filePath.isNullOrBlank()) {
                upsertTrackedTask(
                    appCtx,
                    koraTask.copy(
                        status = AgentTaskStatus.COMPLETED,
                        completed = true,
                        output = "${res.statusNote}\n\nScript:\n$cleanScript"
                    )
                )
                _sharedPanel.value = AgentScreenShare(
                    agentId = ZoyaAgentRoster.KORA.id,
                    agentName = ZoyaAgentRoster.KORA.name,
                    agentRole = "${ZoyaAgentRoster.KORA.department} • ${res.modelUsed}",
                    title = "10s Voiced Reel Ready • ${post.title.take(30)}",
                    subtitle = res.statusNote,
                    accentHex = ZoyaAgentRoster.KORA.accentHex,
                    videoPath = res.filePath,
                    highlights = listOf("10s Reel from Exact Script", res.statusNote),
                    shareText = post.fullShareText()
                )
                withContext(Dispatchers.Main) {
                    onResult(Result.success(res.statusNote))
                }
            } else {
                upsertTrackedTask(
                    appCtx,
                    koraTask.copy(
                        status = AgentTaskStatus.FAILED,
                        failureReason = res.statusNote,
                        output = res.statusNote
                    )
                )
                withContext(Dispatchers.Main) {
                    onResult(Result.failure(IllegalStateException(res.statusNote)))
                }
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

        // Real-time quiet standby: NO canned demo roll-call greetings ("Salam Boss!...") on launch!
        // Agents stay silently ready inside their rooms until Boss explicitly instructs them.
        _babluConnected.value = true
        _inMeetingAgentIds.value = emptySet()
        _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }

        val today = todayDateKey()
        val hasTodayPosts = _dailyPosts.value.any { it.dateKey == today }
        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        if (_autoDailyEnabled.value && apiKey.isNotEmpty() && !(_lastAutoRunDate.value == today && hasTodayPosts)) {
            runDailyPipelineNow(context, isAutoLaunch = true)
        }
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
        val scene = com.example.ui.ZoyaOnboardingPrefs.nextWelcomeVariant(appCtx)

        val welcomeTurns: List<Pair<ZoyaAgentProfile, String>> = when (lang) {
            ZoyaLanguage.BANGLA -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.ARUHI to "সালাম Boss! আমি আরুহি, আপনার ১০ সেকেন্ডের রিলস স্টুডিওর সিইও। শেরু ভাই ও কোরায়াডি স্টাইলে ভাইরাল রিলস বানাতে পুরো টিম তৈরি!",
                    ZoyaAgentRoster.SCOUT to "হ্যালো Boss! আমি স্কাউট — শেরু ভাই আর কোরায়াডি স্টাইলে ১০ সেকেন্ডের জম্পেশ হুক ও কমেডি স্ক্রিপ্ট লিখি।",
                    ZoyaAgentRoster.MIMI to "হ্যালো Boss! আমি মিমি — শেরু ভাই থ্রিডি কার্টুন থাম্বনেল আর রিলস কভার তৈরি করছি।",
                    ZoyaAgentRoster.KORA to "হ্যালো Boss! আমি কোরা — লেখা স্ক্রিপ্ট থেকে একদম ১০ সেকেন্ডের সিন আর রিয়েল ভয়েসওভারসহ MP4 রিলস তৈরি করি!",
                    ZoyaAgentRoster.FINN to if (todayCount > 0) {
                        "সালাম Boss! আমি ফিন — FB, IG, TikTok ও YouTube রিলসের $todayCount টা প্যাকেজ কিউতে রেখেছি।"
                    } else {
                        "সালাম Boss! আমি ফিন — FB, IG, TikTok ও YouTube রিলস আপলোড আর ভাইরাল হ্যাশট্যাগ দেখছি।"
                    },
                    ZoyaAgentRoster.BABLU to "সালাম Boss! আমি বাবলু — ক্রিয়েটর ইনবক্স, WhatsApp অটো-রিপ্লাই আর কোলাব মেসেজ সামলাচ্ছি!"
                )
                1 -> listOf(
                    ZoyaAgentRoster.ARUHI to "Boss, আমাদের স্টুডিও ১০০% ১০ সেকেন্ডের শর্ট রিলস ফরম্যাটে লক করা আছে!",
                    ZoyaAgentRoster.SCOUT to "শেরু ভাই ও কোরায়াডির নতুন টুইস্ট কমেডি স্ক্রিপ্ট আমি রেডি করে রেখেছি Boss!",
                    ZoyaAgentRoster.MIMI to "থ্রিডি পিক্সার-লুকের শেরু ভাই ও কোরায়াডি কভার ফ্রেমগুলো কোরাকে দিচ্ছি!",
                    ZoyaAgentRoster.KORA to "হুবহু ওই স্ক্রিপ্টেই ১০ সেকেন্ডের সিন আর ভয়েস অডিওসহ MP4 রেন্ডার করছি Boss!",
                    ZoyaAgentRoster.FINN to "ভিডিও রেডি হলেই FB ও TikTok-এ ভাইরাল ক্যাপশনসহ ছেড়ে দেব!",
                    ZoyaAgentRoster.BABLU to "আর সব কমেন্ট-ডিএম আর WhatsApp রিপ্লাই আমার কন্ট্রোলে!"
                )
                else -> listOf(
                    ZoyaAgentRoster.ARUHI to "Boss, বলুন কোন টপিকে আজকের ১০ সেকেন্ডের শেরু ভাই রিলস বানাবো?",
                    ZoyaAgentRoster.SCOUT to "হুক থেকে পাঞ্চলাইন — ১০ সেকেন্ডে ফিট হওয়া ভাইরাল স্ক্রিপ্ট লিখছি!",
                    ZoyaAgentRoster.MIMI to "রিলসের থাম্বনেল আর ক্যারেক্টার লুক একদম নিখুঁত রাখছি।",
                    ZoyaAgentRoster.KORA to "প্রতিটা ১০ সেকেন্ডের ভিডিওতে স্ক্রিপ্টের রিয়েল ভয়েস অডিও থাকবে।",
                    ZoyaAgentRoster.FINN to "রিলস পাবলিশ আর হ্যাশট্যাগ অপটিমাইজেশন একদম রেডি।",
                    ZoyaAgentRoster.BABLU to "ক্রিয়েটর ইনবক্স আর অটো-রিপ্লাই সিস্টেম লাইভ আছে Boss!"
                )
            }
            ZoyaLanguage.HINDI -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.ARUHI to "नमस्ते Boss! मैं आरुही हूँ, आपके 10-सेकंड वायरल Reels स्टूडियो की CEO — शेरू भाई और कोरायाडी स्टाइल रील्स के लिए टीम तैयार है!",
                    ZoyaAgentRoster.SCOUT to "हेलो Boss! मैं स्काउट हूँ — शेरू भाई और कोरायाडी जैसी 10-सेकंड कॉमेडी स्क्रिप्ट और हुक लिखता हूँ।",
                    ZoyaAgentRoster.MIMI to "हेलो Boss! मैं मिमी हूँ — शेरू भाई 3D कार्टून थंबनेल और रील पोस्टर बनाती हूँ।",
                    ZoyaAgentRoster.KORA to "नमस्ते Boss! मैं कोरा हूँ — लिखी हुई स्क्रिप्ट से ठीक 10 सेकंड के सीन और असली वॉइसओवर के साथ MP4 रील बनाती हूँ।",
                    ZoyaAgentRoster.FINN to "नमस्ते Boss! मैं फिन हूँ — FB, IG, TikTok और YT Reels अपलोड और वायरल टैग्स संभालता हूँ।",
                    ZoyaAgentRoster.BABLU to "प्रणाम Boss! मैं बबलू हूँ — क्रिएटर इनबॉक्स और WhatsApp ऑटो-रिप्लाई संभालता हूँ!"
                )
                else -> listOf(
                    ZoyaAgentRoster.ARUHI to "Boss, हमारी टीम 10-सेकंड शेरू भाई और कोरायाडी रील्स के लिए तैयार है — बताइए कौन-सी स्क्रिप्ट बनाएँ?",
                    ZoyaAgentRoster.SCOUT to "पंचलाइन और 3-सेकंड हुक वाली 10s स्क्रिप्ट तुरंत लिख दूँगा!",
                    ZoyaAgentRoster.MIMI to "3D कार्टून कवर आर्ट कोरा के लिए तैयार है।",
                    ZoyaAgentRoster.KORA to "उसी स्क्रिप्ट से 10s वॉइस वाली MP4 रील रेंडर करूँगी।",
                    ZoyaAgentRoster.FINN to "FB, IG, TikTok और Shorts अपलोड शेड्यूल तैयार है।",
                    ZoyaAgentRoster.BABLU to "इनबॉक्स और कोलैब डीएम मेरे जिम्मे हैं Boss!"
                )
            }
            ZoyaLanguage.ENGLISH -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.ARUHI to "Hello Boss! I'm Aruhi, CEO of our 10-Second AI Reels Studio — ready for Sheru Bhai and Koraadi style viral Reels!",
                    ZoyaAgentRoster.SCOUT to "Hi Boss! I'm Scout — writing punchy 10-second Sheru Bhai and Koraadi 3D comedy scripts.",
                    ZoyaAgentRoster.MIMI to "Hi Boss! I'm Mimi — designing 3D cartoon thumbnails and cover art.",
                    ZoyaAgentRoster.KORA to "Hi Boss! I'm Kora — turning each exact script into a 10-second voiced MP4 Reel!",
                    ZoyaAgentRoster.FINN to "Hi Boss! I'm Finn — publishing Reels with viral hooks across FB, IG, TikTok, and Shorts.",
                    ZoyaAgentRoster.BABLU to "Hey Boss! I'm Bablu — handling creator inbox, WhatsApp auto-reply, and collabs."
                )
                else -> listOf(
                    ZoyaAgentRoster.ARUHI to "10-second Reels production sync is live, Boss — give us a topic or script!",
                    ZoyaAgentRoster.SCOUT to "Hook, comedy beat, twist ending — tightly timed for 10 seconds.",
                    ZoyaAgentRoster.MIMI to "3D Sheru Bhai style covers queued for Kora.",
                    ZoyaAgentRoster.KORA to "Real voiceover AAC audio is synced right into every 10s MP4.",
                    ZoyaAgentRoster.FINN to "Multi-platform Reels upload and hashtags ready.",
                    ZoyaAgentRoster.BABLU to "Creator inbox and WhatsApp auto-reply standing by, Boss."
                )
            }
            ZoyaLanguage.BANGLISH -> when (scene) {
                0 -> listOf(
                    ZoyaAgentRoster.ARUHI to "Salam$nameCall! Ami Aruhi, tomar 10-second Reels Studio-r CEO — Sheru Bhai ar Koraadi style viral Reels banate shobai ready!",
                    ZoyaAgentRoster.SCOUT to "Hello Boss! Ami Scout — Sheru Bhai ar Koraadi style-e ekdom 10-second-er punchy comedy script likhi!",
                    ZoyaAgentRoster.MIMI to "Hello Boss! Ami Mimi — 3D cartoon Sheru Bhai thumbnail ar Reel cover banai.",
                    ZoyaAgentRoster.KORA to "Hi Boss! Ami Kora — lekha script theke exactly 10-second-er scene ar real voiceover audio shoho MP4 Reel banai!",
                    ZoyaAgentRoster.FINN to if (todayCount > 0) {
                        "Salam Boss! Ami Finn — FB, IG, TikTok ar YT Reels-er jonno $todayCount ta Reel package ready!"
                    } else {
                        "Salam Boss! Ami Finn — Facebook, Instagram, TikTok ar YouTube Reels upload o hashtag dekhi."
                    },
                    ZoyaAgentRoster.BABLU to "Salam Boss! Ami Bablu — creator DM, Gmail ar WhatsApp auto-reply control korchi!"
                )
                else -> listOf(
                    ZoyaAgentRoster.ARUHI to "Boss, ajke kon topic-e Sheru Bhai / Koraadi 10-second Reel banabo bolun!",
                    ZoyaAgentRoster.SCOUT to "3-second hook, 4s comedy ar 3s twist — exactly 10-second script ready korchi Boss.",
                    ZoyaAgentRoster.MIMI to "3D Sheru Bhai cover visual baniye Kora-ke ekhoni handoff korchi.",
                    ZoyaAgentRoster.KORA to "Exact written script diyei real voiceover o 10-second MP4 render kore debo Boss.",
                    ZoyaAgentRoster.FINN to "FB, IG, TikTok ar YouTube Reels queue একদম ready.",
                    ZoyaAgentRoster.BABLU to "Creator inbox o WhatsApp auto-reply ami handle korchi Boss."
                )
            }
        }

        _isBusy.value = true
        _babluConnected.value = false
        _inMeetingAgentIds.value = setOf(ZoyaAgentRoster.ARUHI.id)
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
                    _inMeetingAgentIds.value = _inMeetingAgentIds.value + agent.id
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
            appendLine("Prepare TODAY's $targetCount viral 10-SECOND AI animated Reels for Instagram Reels, Facebook Reels, TikTok, and YouTube Shorts. Style/Niche: $niche.")
            appendLine("Focus on 'Sheru Bhai' (3D royal lion comedy boss) and 'Koraadi' (funny 3D cartoon companion parody) 10-second comedy/story Reels — NOT corporate business.")
            appendLine("Every spoken script MUST fit cleanly inside 10 seconds (strictly 18-26 punchy words with a 0-2.5s hook, 2.5-7.5s comedic dialogue, 7.5-10s twist punchline).")
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid raw JSON:")
            appendLine(
                """{"posts":[""" +
                    slots.joinToString(",") { slot ->
                        """{"slotLabel":"$slot","title":"short catchy Sheru Bhai / Koraadi reel title","hook":"explosive 2.5s opening hook","thumbnailHeadline":"3-5 PUNCHY WORDS","thumbnailBadge":"10S REEL","script":"strictly 18-26 spoken words for a 10-second voiceover","editNotes":"0-3s hook scene, 3-7s comedy beat, 7-10s twist finale","caption":"viral reels caption","hashtags":"#sherubhai #koraadi #10sreels #3dcartoon #viral"}"""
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
            val pngPath: String? = null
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
     * Executes the real sequential 7-stage six-agent departmental workflow:
     * 1. Scout (Research Specialist) researches trending topics, competitor angles & audience insights
     * 2. Aruhi (CEO & Main Manager) reviews quality & approves the plan
     * 3. Mimi (Creative Design Specialist) produces real PNG thumbnails, banners & brand visuals
     * 4. Kora (Video Production Specialist) produces AI video scenes, scripts, voiceovers, subtitles & export specs
     * 5. Finn (Marketing & Publishing Specialist) prepares FB/IG/TikTok/YT captions, hashtags, schedule & engagement report
     * 6. Bablu (Business & Communication Specialist) scans real Gmail/WhatsApp business comms & prepares sponsorship deals
     * 7. Aruhi (CEO & Main Manager) monitors outcomes, reports any failures, and delivers final report to Boss
     */
    fun runDailyPipelineNow(
        context: Context,
        isAutoLaunch: Boolean = false,
        onMissingKey: () -> Unit = {}
    ) {
        ensureLoaded(context)
        LivePlatformConnectors.ensureLoaded(context)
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

        _babluConnected.value = true
        _inMeetingAgentIds.value = ZoyaAgentRoster.all.map { it.id }.toSet()
        _isBusy.value = true
        _isRunningPipeline.value = true
        _activeSpeakerId.value = ZoyaAgentRoster.ARUHI.id

        activeMeetingJob = scope.launch {
            val failures = mutableListOf<String>()
            try {
                // Stage 0: Aruhi kicks off & distributes tasks across all 6 departments
                setSpeakerAndListeners(ZoyaAgentRoster.ARUHI.id)
                val kickoffLine = if (isAutoLaunch) {
                    "Auto Workflow shuru Boss — Scout → Aruhi Approval → Mimi → Kora → Finn → Bablu!"
                } else {
                    "Boss, 6-agent departmental workflow shuru korchi: Scout research kore amar kache plan pathabe."
                }
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.ARUHI.id,
                        speakerName = ZoyaAgentRoster.ARUHI.name,
                        text = kickoffLine,
                        targetAgentId = ZoyaAgentRoster.SCOUT.id,
                        targetAgentName = ZoyaAgentRoster.SCOUT.name,
                        channel = "VOICE"
                    )
                )

                val slots = if (targetCount == 2) {
                    listOf("Morning • 10:30 AM", "Night • 8:30 PM")
                } else {
                    listOf("Morning • 10:30 AM", "Afternoon • 3:30 PM", "Night • 8:30 PM")
                }

                // =========================================================================
                // STAGE 1: SCOUT — Research Specialist (Exclusive Research Dept)
                // =========================================================================
                var scoutTask = createTrackedTask(
                    agent = ZoyaAgentRoster.SCOUT,
                    delegatedBy = "Aruhi",
                    status = AgentTaskStatus.IN_PROGRESS,
                    title = "Researching $targetCount Trends ($niche)",
                    platform = "Market • Competitors • Audience",
                    output = "Running trending research, competitor analysis & audience insights...",
                    handoffFrom = "Aruhi",
                    handoffTo = "Aruhi"
                )
                upsertTrackedTask(appCtx, scoutTask)
                setAgentStatus(ZoyaAgentRoster.SCOUT.id, AgentWorkStatus.THINKING)

                val scoutSysPrompt = buildString {
                    appendLine(ZoyaAgentRoster.SCOUT.specialtyPrompt)
                    appendLine(buildAgentPrivateMemoryPrompt(ZoyaAgentRoster.SCOUT.id))
                    appendLine("Language rule: ${lang.promptInstruction}")
                    appendLine("Research & outline $targetCount viral 10-SECOND Sheru Bhai & Koraadi style 3D cartoon comedy Reel ideas for $niche ($today) — NOT corporate business.")
                    appendLine("""Return ONLY raw JSON: {"scoutSummary":"1 concise spoken line handing 10s Reel concepts to Aruhi","competitorAngle":"what makes Sheru Bhai / Koraadi 10s reels go viral","audienceInsight":"3-sec hook + comedic twist insight","topics":[{"slotLabel":"${slots.first()}","title":"short catchy reel title","idea":"1-sentence 10s Sheru Bhai / Koraadi plot","hook":"first 2.5-sec spoken hook"}]}""")
                }
                val scoutRaw = callGemini(apiKey, scoutSysPrompt, "Deliver $targetCount researched topics for $today ($niche).", maxTokens = 950, preferredAgent = ZoyaAgentRoster.SCOUT)
                val scoutJson = scoutRaw?.let { extractJsonObject(it) }
                val scoutTopics = runCatching { scoutJson?.get("topics")?.jsonArray }.getOrNull()

                if (scoutJson == null || scoutTopics == null || scoutTopics.isEmpty()) {
                    val err = lastGeminiError?.take(120) ?: "Gemini returned no valid research topics."
                    scoutTask = scoutTask.copy(
                        status = AgentTaskStatus.FAILED,
                        failureReason = err,
                        output = "Research failed: $err"
                    )
                    upsertTrackedTask(appCtx, scoutTask)
                    recordAgentMemory(appCtx, ZoyaAgentRoster.SCOUT, "Research failed: $err", "FAILED")
                    reportFailureViaAruhi(appCtx, lang, ZoyaAgentRoster.SCOUT, err)
                    return@launch
                }

                val competitorAngle = scoutJson.optStringOrNull("competitorAngle") ?: "Faster 3s curiosity openings outperform slow intros."
                val audienceInsight = scoutJson.optStringOrNull("audienceInsight") ?: "Mobile viewers prefer visual proof within 2 seconds."
                val researchBrief = buildString {
                    appendLine("Competitor Analysis: $competitorAngle")
                    appendLine("Audience Insight: $audienceInsight")
                    scoutTopics.take(targetCount).forEachIndexed { idx, el ->
                        val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEachIndexed
                        val slot = obj.optStringOrNull("slotLabel") ?: slots.getOrElse(idx) { "Slot ${idx + 1}" }
                        val title = obj.optStringOrNull("title") ?: "Topic #${idx + 1}"
                        val hook = obj.optStringOrNull("hook") ?: "Stop scrolling!"
                        appendLine("${idx + 1}. [$slot] $title — Hook: $hook")
                    }
                }.trim()
                scoutTask = scoutTask.copy(
                    status = AgentTaskStatus.HANDED_OFF,
                    completed = true,
                    title = "$targetCount Researched Ideas → Aruhi",
                    output = researchBrief
                )
                upsertTrackedTask(appCtx, scoutTask)
                recordAgentMemory(appCtx, ZoyaAgentRoster.SCOUT, "Researched $targetCount topics for $niche", "HANDED_OFF")

                val scoutSpeak = scoutJson.optStringOrNull("scoutSummary")
                    ?: "Aruhi, $targetCount ta trending topic, competitor gap ar audience insight research kore pathiyechi!"
                setSpeakerAndListeners(ZoyaAgentRoster.SCOUT.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.SCOUT.id,
                        speakerName = ZoyaAgentRoster.SCOUT.name,
                        text = scoutSpeak,
                        targetAgentId = ZoyaAgentRoster.ARUHI.id,
                        targetAgentName = ZoyaAgentRoster.ARUHI.name,
                        channel = "VOICE"
                    )
                )
                // Log silently for Team Board; only Aruhi CEO speaks the final report to Boss
                if (_userIsSpeaking.value) return@launch

                // =========================================================================
                // STAGE 2: ARUHI — CEO Quality Control & Plan Approval
                // =========================================================================
                var aruhiApprovalTask = createTrackedTask(
                    agent = ZoyaAgentRoster.ARUHI,
                    delegatedBy = "Boss",
                    status = AgentTaskStatus.IN_PROGRESS,
                    title = "QC & Approving Research Plan",
                    platform = "CEO • Quality Control",
                    output = "Reviewing Scout's $targetCount ideas before delegating to Mimi & Kora...",
                    handoffFrom = "Scout",
                    handoffTo = "Mimi"
                )
                upsertTrackedTask(appCtx, aruhiApprovalTask)
                setAgentStatus(ZoyaAgentRoster.ARUHI.id, AgentWorkStatus.THINKING)

                val aruhiApprovalSys = buildString {
                    appendLine(ZoyaAgentRoster.ARUHI.specialtyPrompt)
                    appendLine("Review Scout's research brief below for quality and assign creative direction to Mimi (Creative Design).")
                    appendLine("Language rule: ${lang.promptInstruction}")
                    appendLine("""Return ONLY raw JSON: {"approved":true,"qcNote":"concise 1-sentence approval & quality note","aruhiSpeak":"1 executive sentence approving Scout's plan and assigning Mimi"}""")
                }
                val aruhiRaw = callGemini(apiKey, aruhiApprovalSys, researchBrief, maxTokens = 320, preferredAgent = ZoyaAgentRoster.ARUHI)
                val aruhiJson = aruhiRaw?.let { extractJsonObject(it) }
                val qcNote = aruhiJson?.optStringOrNull("qcNote")
                    ?: "Approved all $targetCount topics with strict 3-second hook retention target."
                val aruhiApprovalSpeak = aruhiJson?.optStringOrNull("aruhiSpeak")
                    ?: "Scout-er research plan approve korlam! Mimi, ekhon brand-consistent thumbnail o graphics ready koro."

                aruhiApprovalTask = aruhiApprovalTask.copy(
                    status = AgentTaskStatus.APPROVED,
                    completed = true,
                    title = "Plan Approved → Delegated to Mimi",
                    output = "QC Status: APPROVED\n$qcNote\n\nApproved Topics:\n$researchBrief"
                )
                upsertTrackedTask(appCtx, aruhiApprovalTask)
                recordAgentMemory(appCtx, ZoyaAgentRoster.ARUHI, "Approved Scout's $targetCount-topic plan ($qcNote)", "APPROVED")
                pinDecision(
                    context = appCtx,
                    title = "Aruhi Approved Plan ($today)",
                    details = "$qcNote — Delegated to Mimi → Kora → Finn → Bablu.",
                    decidedBy = "Aruhi (CEO)",
                    assignedTo = "Mimi (Creative Design)"
                )

                setSpeakerAndListeners(ZoyaAgentRoster.ARUHI.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.ARUHI.id,
                        speakerName = ZoyaAgentRoster.ARUHI.name,
                        text = aruhiApprovalSpeak,
                        targetAgentId = ZoyaAgentRoster.MIMI.id,
                        targetAgentName = ZoyaAgentRoster.MIMI.name,
                        channel = "VOICE",
                        isDecision = true
                    )
                )
                // Intermediate delegation logged silently; Aruhi CEO speaks final consolidated report
                if (_userIsSpeaking.value) return@launch

                // =========================================================================
                // STAGE 3: MIMI — Creative Design Specialist (Graphics, Thumbnails, Brand ID)
                // =========================================================================
                var mimiTask = createTrackedTask(
                    agent = ZoyaAgentRoster.MIMI,
                    delegatedBy = "Aruhi",
                    status = AgentTaskStatus.IN_PROGRESS,
                    title = "Designing Graphics & Brand Visuals",
                    platform = "Thumbnails • Banners • Brand ID",
                    output = "Creating high-contrast PNG thumbnails & visual identity...",
                    handoffFrom = "Aruhi",
                    handoffTo = "Kora"
                )
                upsertTrackedTask(appCtx, mimiTask)
                setAgentStatus(ZoyaAgentRoster.MIMI.id, AgentWorkStatus.THINKING)

                val mimiSys = buildString {
                    appendLine(ZoyaAgentRoster.MIMI.specialtyPrompt)
                    appendLine(buildAgentPrivateMemoryPrompt(ZoyaAgentRoster.MIMI.id))
                    appendLine("Design high-CTR thumbnail headlines, promotional banner style, and brand identity for these approved topics.")
                    appendLine("Language rule: ${lang.promptInstruction}")
                    appendLine("""Return ONLY raw JSON: {"mimiSpeak":"1 line handing finished graphics to Kora","brandNote":"palette & typography direction","designs":[{"thumbnailHeadline":"3-6 PUNCHY WORDS","thumbnailBadge":"HOT TAKE","bannerConcept":"poster/banner note"}]}""")
                }
                val mimiRaw = callGemini(apiKey, mimiSys, researchBrief, maxTokens = 650, preferredAgent = ZoyaAgentRoster.MIMI)
                val mimiJson = mimiRaw?.let { extractJsonObject(it) }
                val mimiDesigns = runCatching { mimiJson?.get("designs")?.jsonArray }.getOrNull()

                data class DraftItem(
                    val postId: String,
                    val slot: String,
                    val title: String,
                    val hook: String,
                    val thumbHeadline: String,
                    val thumbBadge: String,
                    val pngPath: String?,
                    val bannerConcept: String,
                    val imageEngineNote: String
                )

                val drafts = mutableListOf<DraftItem>()
                scoutTopics.take(targetCount).forEachIndexed { idx, el ->
                    val topicObj = runCatching { el.jsonObject }.getOrNull() ?: return@forEachIndexed
                    val designObj = mimiDesigns?.getOrNull(idx)?.let { runCatching { it.jsonObject }.getOrNull() }
                    val postId = UUID.randomUUID().toString()
                    val slot = topicObj.optStringOrNull("slotLabel") ?: slots.getOrElse(idx) { "Slot ${idx + 1}" }
                    val title = topicObj.optStringOrNull("title") ?: "Daily Feature #${idx + 1}"
                    val hook = topicObj.optStringOrNull("hook") ?: "Stop scrolling!"
                    val thumbHeadline = designObj?.optStringOrNull("thumbnailHeadline") ?: title.take(34)
                    val thumbBadge = designObj?.optStringOrNull("thumbnailBadge") ?: "VIRAL PICK"
                    val bannerConcept = designObj?.optStringOrNull("bannerConcept") ?: "Bold dark-obsidian brand frame"
                    val directedBrief = lastCeoCreativeBrief.takeIf { it.isNotBlank() }
                        ?.let { "$it. Topic: $title. Visual direction: $bannerConcept." }
                        ?: "$bannerConcept. Topic: $title."
                    val imageGen = if (idx == 0) {
                        ZoyaAgentModelEngine.generateImageWithNanoBanana(
                            context = appCtx,
                            apiKey = apiKey,
                            postId = postId,
                            imagePrompt = directedBrief,
                            fallbackHeadline = thumbHeadline,
                            fallbackBadge = thumbBadge,
                            fallbackSlot = slot,
                            paletteSeed = idx + today.hashCode(),
                            allowLocalFallback = false
                        )
                    } else {
                        ImageGenResult(
                            path = null,
                            modelUsed = "Awaiting Boss brief",
                            isRealAiImage = false,
                            fallbackReason = "Send a direct banner prompt to Mimi or Aruhi to render this image"
                        )
                    }
                    if (idx == 0) {
                        recordActiveModel(ZoyaAgentRoster.MIMI.id, imageGen.modelUsed, imageGen.fallbackReason)
                    }
                    if (imageGen.path != null || idx == 0) {
                        recordMediaAsset(
                            appCtx,
                            StudioMediaAsset(
                                id = postId,
                                mediaType = "BANNER",
                                title = thumbHeadline,
                                creatorAgentId = ZoyaAgentRoster.MIMI.id,
                                creatorAgentName = ZoyaAgentRoster.MIMI.name,
                                department = ZoyaAgentRoster.MIMI.department,
                                modelUsed = imageGen.modelUsed,
                                filePath = imageGen.path,
                                isRealAiGenerated = imageGen.isRealAiImage,
                                statusNote = imageGen.fallbackReason ?: "Created cleanly",
                                caption = title
                            )
                        )
                    }
                    val engineTag = if (imageGen.isRealAiImage) imageGen.modelUsed else (imageGen.fallbackReason ?: "Not rendered yet")
                    drafts.add(DraftItem(postId, slot, title, hook, thumbHeadline, thumbBadge, imageGen.path, bannerConcept, engineTag))
                }

                if (drafts.isEmpty()) {
                    val err = "Creative brief planning failed."
                    mimiTask = mimiTask.copy(status = AgentTaskStatus.FAILED, failureReason = err, output = err)
                    upsertTrackedTask(appCtx, mimiTask)
                    recordAgentMemory(appCtx, ZoyaAgentRoster.MIMI, err, "FAILED")
                    reportFailureViaAruhi(appCtx, lang, ZoyaAgentRoster.MIMI, err)
                    return@launch
                }

                val mimiOutput = buildString {
                    appendLine("Brand Identity: ${mimiJson?.optStringOrNull("brandNote") ?: "Follows Boss brief"}")
                    appendLine("Visual Engine: ${drafts.firstOrNull()?.imageEngineNote ?: "Not rendered yet"}")
                    drafts.forEach { d ->
                        appendLine("• [${d.slot}] \"${d.thumbHeadline}\" (${d.thumbBadge}) — ${d.bannerConcept}")
                    }
                }.trim()
                mimiTask = mimiTask.copy(
                    status = AgentTaskStatus.HANDED_OFF,
                    completed = true,
                    title = "${drafts.size} Graphics Ready → Kora",
                    output = mimiOutput,
                    thumbnailPath = drafts.firstOrNull()?.pngPath
                )
                upsertTrackedTask(appCtx, mimiTask)
                recordAgentMemory(appCtx, ZoyaAgentRoster.MIMI, "Designed ${drafts.size} graphics via ${drafts.firstOrNull()?.imageEngineNote}", "HANDED_OFF")

                drafts.firstOrNull()?.let { first ->
                    if (first.pngPath != null) {
                        _sharedPanel.value = AgentScreenShare(
                            agentId = ZoyaAgentRoster.MIMI.id,
                            agentName = ZoyaAgentRoster.MIMI.name,
                            agentRole = ZoyaAgentRoster.MIMI.department,
                            title = "Graphics Ready → Kora",
                            subtitle = first.thumbHeadline,
                            accentHex = ZoyaAgentRoster.MIMI.accentHex,
                            thumbnailPath = first.pngPath,
                            highlights = listOf("Real AI graphic rendered via ${first.imageEngineNote}", "Handed off to Kora (Video Production)")
                        )
                    } else {
                        _sharedPanel.value = AgentScreenShare(
                            agentId = ZoyaAgentRoster.MIMI.id,
                            agentName = ZoyaAgentRoster.MIMI.name,
                            agentRole = ZoyaAgentRoster.MIMI.department,
                            title = "Creative Brief Ready (Image Pending)",
                            subtitle = first.thumbHeadline,
                            accentHex = ZoyaAgentRoster.MIMI.accentHex,
                            thumbnailPath = null,
                            highlights = listOf(first.imageEngineNote, "Ask Mimi directly to render with your exact prompt")
                        )
                    }
                }

                val mimiSpeak = mimiJson?.optStringOrNull("mimiSpeak")
                    ?: "Aruhi-r approval onujayi ${drafts.size} ta PNG thumbnail o brand visual ready kore Kora-ke dilam!"
                setSpeakerAndListeners(ZoyaAgentRoster.MIMI.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.MIMI.id,
                        speakerName = ZoyaAgentRoster.MIMI.name,
                        text = mimiSpeak,
                        targetAgentId = ZoyaAgentRoster.KORA.id,
                        targetAgentName = ZoyaAgentRoster.KORA.name,
                        channel = "VOICE"
                    )
                )
                if (_userIsSpeaking.value) return@launch

                // =========================================================================
                // STAGE 4: KORA — Video Production Specialist (AI Video, Scenes, Voiceover, Subtitles, Export)
                // =========================================================================
                var koraTask = createTrackedTask(
                    agent = ZoyaAgentRoster.KORA,
                    delegatedBy = "Aruhi",
                    status = AgentTaskStatus.IN_PROGRESS,
                    title = "Producing Scripts, Scenes & Exports",
                    platform = "Video • Voiceover • Subtitles",
                    output = "Building scripts-to-video, scene cues, voiceovers & export specs...",
                    handoffFrom = "Mimi",
                    handoffTo = "Finn",
                    thumbnailPath = drafts.firstOrNull()?.pngPath
                )
                upsertTrackedTask(appCtx, koraTask)
                setAgentStatus(ZoyaAgentRoster.KORA.id, AgentWorkStatus.THINKING)

                val koraInput = drafts.joinToString("\n") { "${it.slot}: ${it.title} (Hook: ${it.hook}, Visual: ${it.thumbHeadline})" }
                val koraSys = buildString {
                    appendLine(ZoyaAgentRoster.KORA.specialtyPrompt)
                    appendLine(buildAgentPrivateMemoryPrompt(ZoyaAgentRoster.KORA.id))
                    appendLine("Write exact 10-SECOND spoken voiceover scripts (strictly 18-26 punchy words per reel, Sheru Bhai & Koraadi 3D cartoon comedy style) plus matching 3-beat visual scene breakdown (0-3s hook, 3-7s action, 7-10s twist).")
                    appendLine("Language rule: ${lang.promptInstruction}")
                    appendLine("""Return ONLY raw JSON: {"koraSpeak":"1 line handing produced 10s voiced reels to Finn","videos":[{"script":"strictly 18-26 spoken words for 10s voiceover","editNotes":"0-3s hook | 3-7s comedy beat | 7-10s punchline twist"}]}""")
                }
                val koraRaw = callGemini(apiKey, koraSys, koraInput, maxTokens = 1000, preferredAgent = ZoyaAgentRoster.KORA)
                val koraJson = koraRaw?.let { extractJsonObject(it) }
                val koraVideos = runCatching { koraJson?.get("videos")?.jsonArray }.getOrNull()

                val firstScriptFromPlan = koraVideos?.firstOrNull()
                    ?.let { runCatching { it.jsonObject }.getOrNull()?.optStringOrNull("script") }
                    ?: drafts.firstOrNull()?.hook
                    ?: "Sheru Bhai bole: Taka dekhe na, style dekhe — Koraadi dekhe haanshlo!"
                drafts.firstOrNull()?.let { saveLastReelScript(appCtx, it.title, firstScriptFromPlan) }

                val veoCheck = drafts.firstOrNull()?.let { firstDraft ->
                    val videoAssetId = "kora_${firstDraft.postId.take(10)}"
                    val firstScenes = buildScenesFromWrittenScript(apiKey, firstDraft.title, firstScriptFromPlan)
                    val res = ZoyaAgentModelEngine.requestVeoFastVideoGeneration(
                        context = appCtx,
                        apiKey = apiKey,
                        assetId = videoAssetId,
                        videoPrompt = buildSheruVideoPromptFromScript(firstDraft.title, firstScriptFromPlan),
                        sceneSpecs = firstScenes,
                        spokenScript = firstScriptFromPlan,
                        targetSeconds = 10,
                        voiceName = "Fenrir",
                        titleBadge = "SHERU REELS",
                        onProgress = { progressLabel ->
                            koraTask = koraTask.copy(output = progressLabel)
                            upsertTrackedTask(appCtx, koraTask)
                        }
                    )
                    recordMediaAsset(
                        appCtx,
                        StudioMediaAsset(
                            id = videoAssetId,
                            mediaType = "VIDEO",
                            title = firstDraft.title,
                            creatorAgentId = ZoyaAgentRoster.KORA.id,
                            creatorAgentName = ZoyaAgentRoster.KORA.name,
                            department = ZoyaAgentRoster.KORA.department,
                            modelUsed = res.modelUsed,
                            filePath = res.filePath,
                            isRealAiGenerated = res.isRealVideoFile,
                            statusNote = res.statusNote,
                            caption = firstScriptFromPlan.take(180)
                        )
                    )
                    res
                }
                if (veoCheck != null) {
                    recordActiveModel(
                        ZoyaAgentRoster.KORA.id,
                        veoCheck.modelUsed,
                        if (veoCheck.isRealVideoFile) null else veoCheck.statusNote
                    )
                }

                if (koraJson == null || koraVideos == null || koraVideos.isEmpty()) {
                    val err = lastGeminiError?.take(120) ?: "Video script/production step failed."
                    koraTask = koraTask.copy(status = AgentTaskStatus.FAILED, failureReason = err, output = "Video production failed: $err")
                    upsertTrackedTask(appCtx, koraTask)
                    recordAgentMemory(appCtx, ZoyaAgentRoster.KORA, "Video production failed: $err", "FAILED")
                    failures.add("Kora (Video Production): $err")
                }

                data class ProducedVideo(val draft: DraftItem, val script: String, val editNotes: String)
                val producedVideos = drafts.mapIndexed { idx, d ->
                    val vObj = koraVideos?.getOrNull(idx)?.let { runCatching { it.jsonObject }.getOrNull() }
                    ProducedVideo(
                        draft = d,
                        script = vObj?.optStringOrNull("script") ?: d.hook,
                        editNotes = vObj?.optStringOrNull("editNotes") ?: "Scene 1 (0-3s hook) + AI B-roll + auto subtitles + 1080x1920 60fps export."
                    )
                }

                if (failures.none { it.startsWith("Kora") }) {
                    val veoSummaryLine = veoCheck?.statusNote ?: "Script/scene production completed."
                    koraTask = koraTask.copy(
                        status = AgentTaskStatus.HANDED_OFF,
                        completed = true,
                        title = "${producedVideos.size} Videos Produced → Finn",
                        output = "Video Engine: $veoSummaryLine\n\n" + producedVideos.joinToString("\n\n") { "• ${it.draft.title}\n  Production: ${it.editNotes}\n  Voiceover: ${it.script.take(150)}" }
                    )
                    upsertTrackedTask(appCtx, koraTask)
                    recordAgentMemory(appCtx, ZoyaAgentRoster.KORA, "Produced ${producedVideos.size} video specs ($veoSummaryLine)", "HANDED_OFF")

                    val koraSpeak = koraJson?.optStringOrNull("koraSpeak")
                        ?: "Mimi-r graphics niye ${producedVideos.size} ta script, scene, voiceover o subtitle export ready — Finn, publish schedule koro!"
                    setSpeakerAndListeners(ZoyaAgentRoster.KORA.id)
                    appendMessage(
                        appCtx,
                        AgentMeetingMessage(
                            speakerId = ZoyaAgentRoster.KORA.id,
                            speakerName = ZoyaAgentRoster.KORA.name,
                            text = koraSpeak,
                            targetAgentId = ZoyaAgentRoster.FINN.id,
                            targetAgentName = ZoyaAgentRoster.FINN.name,
                            channel = "VOICE"
                        )
                    )
                    if (_userIsSpeaking.value) return@launch
                }

                // =========================================================================
                // STAGE 5: FINN — Marketing & Social Media Publishing (FB, IG, TikTok, YT)
                // =========================================================================
                var finnTask = createTrackedTask(
                    agent = ZoyaAgentRoster.FINN,
                    delegatedBy = "Aruhi",
                    status = AgentTaskStatus.IN_PROGRESS,
                    title = "Marketing, Captions & Publishing",
                    platform = "FB • IG • TikTok • YT",
                    output = "Writing captions, hashtags, schedule & checking live channel connectors...",
                    handoffFrom = "Kora",
                    handoffTo = "Bablu",
                    thumbnailPath = drafts.firstOrNull()?.pngPath
                )
                upsertTrackedTask(appCtx, finnTask)
                setAgentStatus(ZoyaAgentRoster.FINN.id, AgentWorkStatus.THINKING)

                val connState = LivePlatformConnectors.state.value
                val finnSys = buildString {
                    appendLine(ZoyaAgentRoster.FINN.specialtyPrompt)
                    appendLine(buildAgentPrivateMemoryPrompt(ZoyaAgentRoster.FINN.id))
                    appendLine("Real connected channels: FB=${connState.fbConnected} (${connState.fbPageName}), IG=${connState.igConnected}, YT=${connState.youtubeReady} (${connState.youtubeChannelName}).")
                    appendLine("Write captions & hashtags for Facebook, Instagram, TikTok, and YouTube. Never invent fake engagement numbers!")
                    appendLine("Language rule: ${lang.promptInstruction}")
                    appendLine("""Return ONLY raw JSON: {"finnSpeak":"1 honest executive sentence summarizing queue & live platform status","posts":[{"caption":"engaging cross-platform caption","hashtags":"#reels #tiktok #shorts #facebook"}]}""")
                }
                val finnRaw = callGemini(apiKey, finnSys, koraInput, maxTokens = 700, preferredAgent = ZoyaAgentRoster.FINN)
                val finnJson = finnRaw?.let { extractJsonObject(it) }
                val finnPostsArr = runCatching { finnJson?.get("posts")?.jsonArray }.getOrNull()

                val builtPosts = producedVideos.mapIndexed { idx, pv ->
                    val pObj = finnPostsArr?.getOrNull(idx)?.let { runCatching { it.jsonObject }.getOrNull() }
                    DailyPostPackage(
                        id = pv.draft.postId,
                        dateKey = today,
                        slotLabel = pv.draft.slot,
                        title = pv.draft.title,
                        platforms = listOf("Facebook", "Instagram", "TikTok", "YouTube"),
                        hook = pv.draft.hook,
                        thumbnailHeadline = pv.draft.thumbHeadline,
                        thumbnailBadge = pv.draft.thumbBadge,
                        thumbnailPath = pv.draft.pngPath,
                        script = pv.script,
                        editNotes = pv.editNotes,
                        caption = pObj?.optStringOrNull("caption") ?: "${pv.draft.hook}\n${pv.draft.title}",
                        hashtags = pObj?.optStringOrNull("hashtags") ?: "#facebook #instagram #tiktok #youtube #shorts",
                        handoffChain = "Scout → Aruhi → Mimi → Kora → Finn → Bablu"
                    )
                }

                prependPosts(appCtx, builtPosts)
                _lastAutoRunDate.value = today
                appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(KEY_LAST_AUTO_RUN_DATE, today).apply()

                val channelSummary = buildString {
                    appendLine("Queued ${builtPosts.size} packages for FB, IG, TikTok & YT:")
                    builtPosts.forEach { appendLine("• ${it.slotLabel}: ${it.title}") }
                    appendLine("Live Connections: FB=${if (connState.fbConnected) connState.fbPageName else "Not connected"}, IG=${if (connState.igConnected) "@${connState.igUsername}" else "Not connected"}, YT=${if (connState.youtubeReady) connState.youtubeChannelName else "Not connected"}, TikTok=Share Sheet ready.")
                }.trim()
                finnTask = finnTask.copy(
                    status = AgentTaskStatus.HANDED_OFF,
                    completed = true,
                    title = "${builtPosts.size} Posts Queued (FB/IG/TikTok/YT)",
                    output = channelSummary,
                    thumbnailPath = builtPosts.firstOrNull()?.thumbnailPath
                )
                upsertTrackedTask(appCtx, finnTask)
                recordAgentMemory(appCtx, ZoyaAgentRoster.FINN, "Scheduled ${builtPosts.size} multi-platform posts", "HANDED_OFF")

                showTodayQueueShare()
                val finnSpeak = finnJson?.optStringOrNull("finnSpeak")
                    ?: "FB, IG, TikTok ar YouTube-er jonno ${builtPosts.size} ta caption o schedule ready — Bablu, business o sponsor opportunity check koro!"
                setSpeakerAndListeners(ZoyaAgentRoster.FINN.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.FINN.id,
                        speakerName = ZoyaAgentRoster.FINN.name,
                        text = finnSpeak,
                        targetAgentId = ZoyaAgentRoster.BABLU.id,
                        targetAgentName = ZoyaAgentRoster.BABLU.name,
                        channel = "VOICE"
                    )
                )
                if (_userIsSpeaking.value) return@launch

                // =========================================================================
                // STAGE 6: BABLU — Business & Communication Specialist (Gmail, WhatsApp, Deals)
                // =========================================================================
                var babluTask = createTrackedTask(
                    agent = ZoyaAgentRoster.BABLU,
                    delegatedBy = "Aruhi",
                    status = AgentTaskStatus.IN_PROGRESS,
                    title = "Scanning Gmail, WhatsApp & Deals",
                    platform = "Gmail • WhatsApp • Brand Deals",
                    output = "Checking real business inbox & matching sponsorship proposals...",
                    handoffFrom = "Finn",
                    handoffTo = "Aruhi"
                )
                upsertTrackedTask(appCtx, babluTask)
                setAgentStatus(ZoyaAgentRoster.BABLU.id, AgentWorkStatus.THINKING)

                val notifReport = LivePlatformConnectors.getLiveNotificationInboxReport(appCtx, appFilter = null)
                val gmailReport = if (connState.gmailReady) {
                    withTimeoutOrNull(2500L) {
                        LivePlatformConnectors.fetchRecentGmailMessages(appCtx, maxResults = 3)
                            .getOrElse { "Gmail error: ${it.message}" }
                    } ?: "Gmail check timed out."
                } else {
                    "Gmail API: Not connected yet."
                }
                val babluSys = buildString {
                    appendLine(ZoyaAgentRoster.BABLU.specialtyPrompt)
                    appendLine(buildAgentPrivateMemoryPrompt(ZoyaAgentRoster.BABLU.id))
                    appendLine("Review today's real Gmail/WhatsApp report and approved topics, and summarize sponsor/client follow-up opportunities honestly.")
                    appendLine("Language rule: ${lang.promptInstruction}")
                    appendLine("""Return ONLY raw JSON: {"babluSpeak":"1 concise spoken update to Aruhi","proposalIdea":"short sponsorship outreach angle"}""")
                }
                val babluContextInput = "Today's topics: ${builtPosts.joinToString(", ") { it.title }}\nGmail: $gmailReport\nNotifications: $notifReport"
                val babluRaw = callGemini(apiKey, babluSys, babluContextInput, maxTokens = 360, preferredAgent = ZoyaAgentRoster.BABLU)
                val babluJson = babluRaw?.let { extractJsonObject(it) }
                val proposalIdea = babluJson?.optStringOrNull("proposalIdea") ?: "Pitch bundle sponsor slot across today's FB/IG/TikTok/YT batch."
                val babluSpeak = babluJson?.optStringOrNull("babluSpeak")
                    ?: "Aruhi, Gmail o WhatsApp business status check korechi — sponsor pitch angle ready kore report dichi!"

                babluTask = babluTask.copy(
                    status = AgentTaskStatus.COMPLETED,
                    completed = true,
                    title = "Business Ops & Sponsor Brief Ready",
                    output = "Proposal Angle: $proposalIdea\n\n$gmailReport\n\n$notifReport"
                )
                upsertTrackedTask(appCtx, babluTask)
                recordAgentMemory(appCtx, ZoyaAgentRoster.BABLU, "Checked Gmail/WhatsApp & prepared sponsor angle: $proposalIdea", "COMPLETED")

                setSpeakerAndListeners(ZoyaAgentRoster.BABLU.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.BABLU.id,
                        speakerName = ZoyaAgentRoster.BABLU.name,
                        text = babluSpeak,
                        targetAgentId = ZoyaAgentRoster.ARUHI.id,
                        targetAgentName = ZoyaAgentRoster.ARUHI.name,
                        channel = "VOICE"
                    )
                )
                if (_userIsSpeaking.value) return@launch

                // =========================================================================
                // STAGE 7: ARUHI — Final Progress Report & Failure Audit to Owner (Boss)
                // =========================================================================
                val finalSummary = if (failures.isEmpty()) {
                    when (lang) {
                        ZoyaLanguage.BANGLA -> "Boss, ৬টা ডিপার্টমেন্টের পুরো ওয়ার্কফ্লো সফলভাবে শেষ হয়েছে! Scout রিসার্চ, Mimi গ্রাফিক্স, Kora ভিডিও প্যাক, Finn ${builtPosts.size}টা পোস্ট কিউ এবং Bablu বিজনেস ব্রিফ ডেলিভার করেছে।"
                        ZoyaLanguage.HINDI -> "Boss, सभी 6 डिपार्टमेंट का वर्कफ़्लो पूरा हो गया! Scout रिसर्च, Mimi ग्राफिक्स, Kora वीडियो पैक, Finn ${builtPosts.size} पोस्ट क्यू और Bablu ने बिजनेस ब्रीफ तैयार कर दिया।"
                        ZoyaLanguage.ENGLISH -> "Boss, all 6 departments completed the workflow! Scout researched, I approved, Mimi designed graphics, Kora built videos, Finn queued ${builtPosts.size} posts, and Bablu prepped business follow-ups."
                        ZoyaLanguage.BANGLISH -> "Boss, 6-agent departmental workflow complete! Scout research, Mimi graphics, Kora video prep, Finn ${builtPosts.size} ta post queue ar Bablu sponsor brief ready koreche."
                    }
                } else {
                    "Boss, workflow finished with ${failures.size} issue(s): ${failures.joinToString("; ")}. Completed packages (${builtPosts.size}) are on your Daily Board."
                }

                val reportTask = createTrackedTask(
                    agent = ZoyaAgentRoster.ARUHI,
                    delegatedBy = "Boss",
                    status = if (failures.isEmpty()) AgentTaskStatus.COMPLETED else AgentTaskStatus.FAILED,
                    title = "Final CEO Report • ${builtPosts.size} Ready",
                    platform = "All 6 Departments",
                    output = "$finalSummary\n\nWorkflow: Scout → Aruhi → Mimi → Kora → Finn → Bablu → Aruhi",
                    failureReason = failures.takeIf { it.isNotEmpty() }?.joinToString("; "),
                    handoffFrom = "All Departments"
                )
                upsertTrackedTask(appCtx, reportTask)
                recordAgentMemory(appCtx, ZoyaAgentRoster.ARUHI, finalSummary, if (failures.isEmpty()) "COMPLETED" else "FAILED")
                pinDecision(
                    context = appCtx,
                    title = if (failures.isEmpty()) "6-Agent Workflow Completed (${builtPosts.size} Posts)" else "Workflow Completed with Issues",
                    details = finalSummary,
                    decidedBy = "Aruhi (CEO)",
                    assignedTo = "Owner (Boss)"
                )

                setSpeakerAndListeners(ZoyaAgentRoster.ARUHI.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.ARUHI.id,
                        speakerName = ZoyaAgentRoster.ARUHI.name,
                        text = finalSummary,
                        targetAgentId = "user",
                        targetAgentName = "Boss",
                        channel = "VOICE",
                        isDecision = true
                    )
                )
                speakLineAndWait(appCtx, ZoyaAgentRoster.ARUHI, finalSummary)

                _agentStatuses.value = ZoyaAgentRoster.all.associate { agent ->
                    val hasFailure = _currentTasksByAgent.value[agent.id]?.status == AgentTaskStatus.FAILED
                    agent.id to if (hasFailure) AgentWorkStatus.IDLE else AgentWorkStatus.DONE
                }
                _activeSpeakerId.value = null
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val errMsg = e.localizedMessage ?: "Unexpected workflow failure"
                val failTask = createTrackedTask(
                    agent = ZoyaAgentRoster.ARUHI,
                    delegatedBy = "Boss",
                    status = AgentTaskStatus.FAILED,
                    title = "Workflow Monitoring Alert",
                    platform = "All 6 Departments",
                    output = "Aruhi detected workflow failure: $errMsg",
                    failureReason = errMsg
                )
                upsertTrackedTask(appCtx, failTask)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.ARUHI.id,
                        speakerName = ZoyaAgentRoster.ARUHI.name,
                        text = "Boss, workflow failure report: $errMsg"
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

    private suspend fun reportFailureViaAruhi(
        appCtx: Context,
        lang: ZoyaLanguage,
        failedAgent: ZoyaAgentProfile,
        reason: String
    ) {
        val report = when (lang) {
            ZoyaLanguage.BANGLA -> "Boss, ${failedAgent.name} (${failedAgent.department})-এর টাস্ক ফেইল করেছে: $reason"
            ZoyaLanguage.HINDI -> "Boss, ${failedAgent.name} (${failedAgent.department}) का टास्क फेल हो गया: $reason"
            ZoyaLanguage.ENGLISH -> "Boss, failure report: ${failedAgent.name} (${failedAgent.department}) failed: $reason"
            ZoyaLanguage.BANGLISH -> "Boss, failure alert: ${failedAgent.name} (${failedAgent.department}) kaj-ta korte pareni: $reason"
        }
        setSpeakerAndListeners(ZoyaAgentRoster.ARUHI.id)
        appendMessage(
            appCtx,
            AgentMeetingMessage(
                speakerId = ZoyaAgentRoster.ARUHI.id,
                speakerName = ZoyaAgentRoster.ARUHI.name,
                text = report,
                targetAgentId = "user",
                targetAgentName = "Boss",
                channel = "VOICE"
            )
        )
        speakLineAndWait(appCtx, ZoyaAgentRoster.ARUHI, report)
        _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
        _activeSpeakerId.value = null
    }

    private fun setSpeakerAndListeners(speakerId: String) {
        if (_userIsSpeaking.value) return
        _activeSpeakerId.value = speakerId
        _agentStatuses.value = ZoyaAgentRoster.all.associate { agent ->
            agent.id to if (agent.id == speakerId) AgentWorkStatus.SPEAKING else AgentWorkStatus.LISTENING
        }
    }

    /**
     * Strictly detects when the user addresses Aruhi or a teammate by name or role title
     * (English, Banglish, Bangla, Hindi, or common STT spellings) so ONLY that named agent thinks and speaks.
     */
    fun detectAddressedAgent(promptText: String): ZoyaAgentProfile? {
        val raw = promptText.trim()
        if (raw.isEmpty()) return null
        val lower = raw.lowercase(Locale.ROOT)

        val aliases: List<Pair<ZoyaAgentProfile, List<String>>> = listOf(
            ZoyaAgentRoster.ARUHI to listOf(
                "aruhi", "arohi", "aaruhi", "aroohee", "aru", "manager", "main manager", "ceo",
                "আরুহি", "আরুহী", "অরুহি", "আড়ুহি", "আরু", "ম্যানেজার", "সিইও",
                "आरुही", "मैनेजर"
            ),
            ZoyaAgentRoster.SCOUT to listOf(
                "scout", "skout", "scott", "skot", "research agent", "research specialist",
                "স্কাউট", "স্কট", "রিসার্চ এজেন্ট", "रिसर्च एजेंट", "स्काउट"
            ),
            ZoyaAgentRoster.FINN to listOf(
                "finn", "phin", "fin", "marketing agent", "marketing specialist", "publishing specialist",
                "ফিন", "মার্কেটিং এজেন্ট", "फिन", "मार्केटिंग एजेंट"
            ),
            ZoyaAgentRoster.MIMI to listOf(
                "mimi", "mimy", "meemee", "thumbnail agent", "creative agent", "creative design", "design specialist",
                "মিমি", "মীমী", "মিমী", "থাম্বনেল এজেন্ট", "मिमी"
            ),
            ZoyaAgentRoster.KORA to listOf(
                "kora", "cora", "koura", "video agent", "editor agent", "video production", "video specialist",
                "কোরা", "ভিডিও এজেন্ট", "कोरा", "वीडियो एजेंट"
            ),
            ZoyaAgentRoster.BABLU to listOf(
                "bablu", "babloo", "babulu", "babla", "brand agent", "deal agent", "business specialist", "communication specialist",
                "বাবলু", "ববলু", "बबलू"
            )
        )

        var bestIndex = Int.MAX_VALUE
        var bestAgent: ZoyaAgentProfile? = null
        for ((agent, names) in aliases) {
            for (token in names) {
                val isLatin = token.all { it in 'a'..'z' || it == ' ' }
                val pattern = if (isLatin) {
                    Regex("(?<![a-z0-9])${Regex.escape(token)}(?:['’]s|-er|-ke|-re|-da|-vai|-bhai)?(?![a-z0-9])")
                } else {
                    Regex("(?<![\\u0980-\\u09FF\\u0900-\\u097F])${Regex.escape(token)}(?:র|ের|কে|দা|ভাই|দি|আপু)?(?![\\u0980-\\u09FF\\u0900-\\u097F])")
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

    private fun detectMentionedAgentsInOrder(promptText: String): List<ZoyaAgentProfile> {
        val lower = promptText.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return emptyList()
        val aliases: List<Pair<ZoyaAgentProfile, List<String>>> = listOf(
            ZoyaAgentRoster.ARUHI to listOf("aruhi", "arohi", "aaruhi", "manager", "ceo", "আরুহি", "আরুহী", "অরুহি", "ম্যানেজার"),
            ZoyaAgentRoster.SCOUT to listOf("scout", "skout", "research agent", "স্কাউট", "রিসার্চ এজেন্ট"),
            ZoyaAgentRoster.FINN to listOf("finn", "phin", "marketing agent", "ফিন", "মার্কেটিং এজেন্ট"),
            ZoyaAgentRoster.MIMI to listOf("mimi", "mimy", "thumbnail agent", "মিমি", "মীমী", "থাম্বনেল এজেন্ট"),
            ZoyaAgentRoster.KORA to listOf("kora", "cora", "video agent", "কোরা", "ভিডিও এজেন্ট"),
            ZoyaAgentRoster.BABLU to listOf("bablu", "babloo", "brand agent", "বাবলু")
        )
        val hits = mutableListOf<Pair<Int, ZoyaAgentProfile>>()
        for ((agent, names) in aliases) {
            var earliest = Int.MAX_VALUE
            for (token in names) {
                val idx = lower.indexOf(token)
                if (idx >= 0 && idx < earliest) earliest = idx
            }
            if (earliest < Int.MAX_VALUE) hits.add(earliest to agent)
        }
        return hits.sortedBy { it.first }.map { it.second }.distinctBy { it.id }
    }

    private fun isMeetingSummonIntent(lower: String): Boolean {
        val hasMeetingWord = lower.contains("meeting") || lower.contains("মিটিং") ||
            lower.contains("मीटिंग") || lower.contains("meeting room") || lower.contains("join")
        val hasCallEveryone = lower.contains("সবাই") || lower.contains("sobai") || lower.contains("shobai") ||
            lower.contains("everyone") || lower.contains("all agent") || lower.contains("সকলকে") ||
            lower.contains("ডাক") || lower.contains("dak") || lower.contains("summon") ||
            lower.contains("আসো") || lower.contains("aso") || lower.contains("join করো") || lower.contains("join koro")
        return hasMeetingWord && hasCallEveryone ||
            lower.contains("সবাইকে মিটিং") || lower.contains("সবাই meeting") || lower.contains("call everyone")
    }

    private fun isSilenceOrStopIntent(lower: String): Boolean {
        val trimmed = lower.trim()
        return trimmed in setOf("stop", "quiet", "silence", "থামো", "থাম", "চুপ", "চুপ করো", "শোনো", "একটু থামো", "thamo", "chup", "chup koro")
    }

    private fun isExplicitDecisionIntent(lower: String): Boolean =
        lower.contains("decision save") || lower.contains("save decision") || lower.contains("pin decision") ||
            lower.contains("ডিসিশন") && (lower.contains("রাখ") || lower.contains("সেভ") || lower.contains("নোট") || lower.contains("লিখ")) ||
            lower.contains("decision note") || lower.contains("decision hisebe")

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

        val lower = cleanPrompt.lowercase(Locale.ROOT)
        if (isSilenceOrStopIntent(lower)) {
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.LISTENING }
            _activeSpeakerId.value = null
            return
        }

        // Explicit Boss -> Save Meeting Decision
        if (isExplicitDecisionIntent(lower)) {
            appendMessage(appCtx, AgentMeetingMessage(speakerId = "user", speakerName = "Boss", text = cleanPrompt))
            pinDecision(
                context = appCtx,
                title = "Boss Decision",
                details = cleanPrompt,
                decidedBy = "Boss & Aruhi (CEO)",
                assignedTo = detectAddressedAgent(cleanPrompt)?.name
            )
            val confirm = when (lang) {
                ZoyaLanguage.BANGLA -> "জি Boss, এই ডিসিশনটি Meeting Decisions আর্কাইভে সংরক্ষণ করে রেখেছি।"
                ZoyaLanguage.HINDI -> "जी Boss, यह निर्णय Meeting Decisions में सेव कर दिया गया है।"
                ZoyaLanguage.ENGLISH -> "Saved, Boss! I've locked this into the Meeting Decisions archive."
                ZoyaLanguage.BANGLISH -> "Ji Boss, ei decision-ta Meeting Decisions archive-e save kore rakhlam."
            }
            appendMessage(appCtx, AgentMeetingMessage(speakerId = "aruhi", speakerName = "Aruhi", text = confirm, isDecision = true))
            scope.launch { speakLineAndWait(appCtx, ZoyaAgentRoster.ARUHI, confirm) }
            return
        }

        // Explicit spoken/typed name ALWAYS wins so ONLY that named teammate speaks!
        val explicitlyNamedAgent = detectAddressedAgent(cleanPrompt)
        if (explicitlyNamedAgent == null && targetAgentId == null) {
            when {
                (lower.contains("velox") || lower.contains("ভেলক্স")) &&
                    (lower.contains("10") || lower.contains("১০") || lower.contains("campaign") || lower.contains("ক্যাম্পেইন") || lower.contains("run") || lower.contains("চালু") || lower.contains("তৈরি") || lower.contains("start")) -> {
                    com.example.velox.VeloxTouchCampaignManager.ensureLoaded(appCtx)
                    com.example.velox.VeloxTouchCampaignManager.runDailyTenVideoCampaign(appCtx)
                    appendMessage(appCtx, AgentMeetingMessage(speakerId = "user", speakerName = "Boss", text = cleanPrompt))
                    val confirmMsg = when (lang) {
                        ZoyaLanguage.BANGLA -> "জি Boss! Velox Touch Campaign Center-এ ১০টি আলাদা ভিডিওর প্রোডাকশন চালু করা হয়েছে — Scout, Mimi, Kora ও Finn লাইভ কাজ শুরু করেছে।"
                        ZoyaLanguage.HINDI -> "जी Boss! Velox Touch Campaign Center में 10 अलग वीडियो का प्रोडक्शन शुरू कर दिया गया है।"
                        ZoyaLanguage.ENGLISH -> "Started Boss! The 10-video Velox Touch campaign is now running live in the Velox Touch Campaign Center."
                        ZoyaLanguage.BANGLISH -> "Ji Boss! Velox Touch Campaign Center-e 10-ti alada video production chalu korechi — team live kaj shuru koreche."
                    }
                    appendMessage(appCtx, AgentMeetingMessage(speakerId = "aruhi", speakerName = "Aruhi", text = confirmMsg))
                    scope.launch { speakLineAndWait(appCtx, ZoyaAgentRoster.ARUHI, confirmMsg) }
                    return
                }
                lower.contains("daily") || lower.contains("batch") || lower.contains("3 post") || lower.contains("2 post") || lower.contains("ডেইলি") -> {
                    runDailyPipelineNow(context, isAutoLaunch = false, onMissingKey = onMissingKey)
                    return
                }
                lower.contains("queue") || lower.contains("screen share") || lower.contains("আজকের পোস্ট") -> {
                    showTodayQueueShare()
                    val queueMsg = "স্ক্রিন শেয়ার করে দিলাম Boss — আজকের রিয়েল পোস্ট কিউ দেখে নিন!"
                    appendMessage(appCtx, AgentMeetingMessage(speakerId = "aruhi", speakerName = "Aruhi", text = queueMsg))
                    scope.launch { speakLineAndWait(appCtx, ZoyaAgentRoster.ARUHI, queueMsg) }
                    return
                }
            }
        }

        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        if (apiKey.isEmpty()) {
            onMissingKey()
            return
        }

        appendMessage(appCtx, AgentMeetingMessage(speakerId = "user", speakerName = "Boss", text = cleanPrompt))

        // 1) Aruhi summons everyone / requested specialists to join the Meeting Room
        if (isMeetingSummonIntent(lower)) {
            _isBusy.value = true
            _activeSpeakerId.value = ZoyaAgentRoster.ARUHI.id
            activeMeetingJob?.cancel()
            activeMeetingJob = scope.launch {
                try {
                    runAruhiSummonMeeting(appCtx, apiKey, lang, cleanPrompt)
                } catch (ce: CancellationException) {
                    throw ce
                } finally {
                    _isBusy.value = false
                    _activeSpeakerId.value = null
                    if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
                }
            }
            return
        }

        // 2) Boss asks one agent to send a Voice or Text message / handoff to another agent!
        val mentionedAgents = detectMentionedAgentsInOrder(cleanPrompt)
        val asksAgentRelay = mentionedAgents.size >= 2 && (
            lower.contains("message") || lower.contains("মেসেজ") || lower.contains("বলো") ||
                lower.contains("বোলো") || lower.contains("bolo") || lower.contains("pathao") ||
                lower.contains("পাঠাও") || lower.contains("টেক্সট") || lower.contains("text") ||
                lower.contains("ভয়েস") || lower.contains("voice") || lower.contains("handoff")
            )
        if (asksAgentRelay) {
            val nonAruhi = mentionedAgents.filter { it.id != ZoyaAgentRoster.ARUHI.id }
            val sender = if (mentionedAgents.first().id == ZoyaAgentRoster.ARUHI.id && nonAruhi.size >= 2) {
                nonAruhi[0]
            } else {
                mentionedAgents[0]
            }
            val receiver = if (mentionedAgents.first().id == ZoyaAgentRoster.ARUHI.id && nonAruhi.size >= 2) {
                nonAruhi[1]
            } else {
                mentionedAgents[1]
            }
            val isTextMode = lower.contains("text") || lower.contains("টেক্সট")
            _isBusy.value = true
            activeMeetingJob?.cancel()
            activeMeetingJob = scope.launch {
                try {
                    val promptForSender = "Boss instructed you (${sender.name}) to pass a concise ${if (isTextMode) "text" else "voice"} message directly to ${receiver.name} (${receiver.role}) regarding: $cleanPrompt"
                    val relayText = callGemini(
                        apiKey = apiKey,
                        systemPrompt = "${sender.specialtyPrompt} Write 1 crisp direct message from ${sender.name} to ${receiver.name}. Language: ${lang.promptInstruction}",
                        userPrompt = promptForSender,
                        maxTokens = 160
                    )?.trim() ?: "${receiver.name}, Boss-er nirdesh onujayi kaj ta shuru koro."
                    sendAgentToAgentInternal(
                        appCtx = appCtx,
                        apiKey = apiKey,
                        lang = lang,
                        fromAgent = sender,
                        toAgent = receiver,
                        rawMessage = relayText,
                        isVoice = !isTextMode,
                        autoAck = true
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } finally {
                    _isBusy.value = false
                    _activeSpeakerId.value = null
                    if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
                }
            }
            return
        }

        val isFbPostCommand = isFacebookIntent(lower) && isPostActionIntent(lower)
        val tappedAgent = ZoyaAgentRoster.byId(targetAgentId)
        val calledSpecialistExplicitly = (explicitlyNamedAgent != null && explicitlyNamedAgent.id != ZoyaAgentRoster.ARUHI.id) ||
            (tappedAgent != null && tappedAgent.id != ZoyaAgentRoster.ARUHI.id)
        val replyAsCeo = !calledSpecialistExplicitly

        val resolvedAgent = explicitlyNamedAgent
            ?: (if (isFbPostCommand) ZoyaAgentRoster.FINN else null)
            ?: tappedAgent
            ?: detectSpecialistForTopic(lower)

        _isBusy.value = true
        _agentStatuses.value = ZoyaAgentRoster.all.associate { agent ->
            val shouldWork = if (replyAsCeo) {
                agent.id == ZoyaAgentRoster.ARUHI.id || agent.id == resolvedAgent?.id
            } else {
                resolvedAgent == null || resolvedAgent.id == agent.id
            }
            agent.id to if (shouldWork) AgentWorkStatus.THINKING else AgentWorkStatus.LISTENING
        }
        _activeSpeakerId.value = if (replyAsCeo) ZoyaAgentRoster.ARUHI.id else (resolvedAgent?.id ?: ZoyaAgentRoster.ARUHI.id)

        activeMeetingJob?.cancel()
        activeMeetingJob = scope.launch {
            try {
                if (resolvedAgent != null) {
                    handleSingleAgentTask(appCtx, apiKey, lang, resolvedAgent, cleanPrompt, replyAsCeo = replyAsCeo)
                } else {
                    handleManagerDelegation(appCtx, apiKey, lang, cleanPrompt)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.ARUHI.id,
                        speakerName = ZoyaAgentRoster.ARUHI.name,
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

    fun sendAgentToAgentMessage(
        context: Context,
        fromAgentId: String,
        toAgentId: String,
        messageText: String,
        isVoice: Boolean,
        onMissingKey: () -> Unit = {}
    ) {
        ensureLoaded(context)
        val from = ZoyaAgentRoster.byId(fromAgentId) ?: return
        val to = ZoyaAgentRoster.byId(toAgentId) ?: return
        val clean = messageText.trim()
        if (clean.isEmpty()) return

        val appCtx = context.applicationContext
        val apiKey = VoicePreviewPlayer.resolveApiKey(appCtx)
        if (apiKey.isEmpty() && isVoice) {
            onMissingKey()
            return
        }
        val lang = ZoyaLanguage.fromKey(
            appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                .getString("preferred_language", null)
        )
        _userIsSpeaking.value = false
        if (_isBusy.value) stopSpeakingOnly()
        _isBusy.value = true
        activeMeetingJob = scope.launch {
            try {
                sendAgentToAgentInternal(appCtx, apiKey, lang, from, to, clean, isVoice, autoAck = true)
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _isBusy.value = false
                _activeSpeakerId.value = null
                if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
            }
        }
    }

    private suspend fun sendAgentToAgentInternal(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        fromAgent: ZoyaAgentProfile,
        toAgent: ZoyaAgentProfile,
        rawMessage: String,
        isVoice: Boolean,
        autoAck: Boolean
    ) {
        if (_userIsSpeaking.value) return
        val channelLabel = if (isVoice) "VOICE" else "TEXT"
        _inMeetingAgentIds.value = _inMeetingAgentIds.value + setOf(fromAgent.id, toAgent.id)
        if (isVoice) {
            setSpeakerAndListeners(fromAgent.id)
        } else {
            setAgentStatus(fromAgent.id, AgentWorkStatus.DONE)
            setAgentStatus(toAgent.id, AgentWorkStatus.THINKING)
        }
        appendMessage(
            appCtx,
            AgentMeetingMessage(
                speakerId = fromAgent.id,
                speakerName = fromAgent.name,
                text = rawMessage,
                targetAgentId = toAgent.id,
                targetAgentName = toAgent.name,
                channel = channelLabel
            )
        )
        val handoffTask = createTrackedTask(
            agent = toAgent,
            delegatedBy = "${fromAgent.name} (via Aruhi)",
            status = AgentTaskStatus.HANDED_OFF,
            title = "${fromAgent.name} → ${toAgent.name} ($channelLabel)",
            platform = toAgent.department,
            output = rawMessage,
            handoffFrom = fromAgent.name,
            handoffTo = toAgent.name
        )
        upsertTrackedTask(appCtx, handoffTask)
        recordAgentMemory(appCtx, fromAgent, "Sent $channelLabel handoff to ${toAgent.name}: ${rawMessage.take(70)}", "HANDED_OFF")
        recordAgentMemory(appCtx, toAgent, "Received $channelLabel handoff from ${fromAgent.name}: ${rawMessage.take(70)}", "IN_PROGRESS")
        if (isVoice) {
            speakLineAndWait(appCtx, fromAgent, rawMessage)
        } else {
            delay(180L)
        }
        if (_userIsSpeaking.value || !autoAck) return

        // Receiving agent replies back cleanly in the same channel (or concise Voice/Text ack)
        val replyFallback = when (lang) {
            ZoyaLanguage.BANGLA -> "পেয়েছি ${fromAgent.name}! আমি (${toAgent.name}) এখনই এটি প্রসেস করছি।"
            ZoyaLanguage.HINDI -> "मैसेज मिल गया ${fromAgent.name}! मैं (${toAgent.name}) अभी काम शुरू कर रहा हूँ।"
            ZoyaLanguage.ENGLISH -> "Received ${fromAgent.name}! I'm (${toAgent.name}) handling it right away."
            ZoyaLanguage.BANGLISH -> "Peyechi ${fromAgent.name}! Ami (${toAgent.name}) ekhoni eta handle korchi."
        }
        val ackText = if (apiKey.isNotEmpty()) {
            callGemini(
                apiKey = apiKey,
                systemPrompt = "${toAgent.specialtyPrompt} ${fromAgent.name} just sent you a $channelLabel message: \"$rawMessage\". Reply directly to ${fromAgent.name} in 1 crisp natural sentence confirming next action. Language: ${lang.promptInstruction}",
                userPrompt = rawMessage,
                maxTokens = 140
            )?.trim() ?: replyFallback
        } else {
            replyFallback
        }
        if (_userIsSpeaking.value) return
        if (isVoice) setSpeakerAndListeners(toAgent.id)
        appendMessage(
            appCtx,
            AgentMeetingMessage(
                speakerId = toAgent.id,
                speakerName = toAgent.name,
                text = ackText,
                targetAgentId = fromAgent.id,
                targetAgentName = fromAgent.name,
                channel = channelLabel
            )
        )
        if (isVoice) {
            speakLineAndWait(appCtx, toAgent, ackText)
        }
        _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
            other.id to if (other.id == fromAgent.id || other.id == toAgent.id) AgentWorkStatus.DONE else AgentWorkStatus.LISTENING
        }
    }

    private suspend fun runAruhiSummonMeeting(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        userPrompt: String
    ) {
        val aruhiCallLine = when (lang) {
            ZoyaLanguage.BANGLA -> "Video Agent কোরা, Research Agent স্কাউট, Creative Agent মিমি, Marketing Agent ফিন এবং ডিল ম্যানেজার বাবলু — সবাই এখনই Meeting Room-এ Join করো!"
            ZoyaLanguage.HINDI -> "Video Agent कोरा, Research Agent स्काउट, Creative Agent मिमी, Marketing Agent फिन और डील मैनेजर बबलू — सब अभी Meeting Room में Join करो!"
            ZoyaLanguage.ENGLISH -> "Video Agent Kora, Research Agent Scout, Creative Agent Mimi, Marketing Agent Finn, and Bablu — everyone join the Meeting Room now!"
            ZoyaLanguage.BANGLISH -> "Video Agent Kora, Research Agent Scout, Creative Agent Mimi, Marketing Agent Finn ar Bablu — shobai ekhoni Meeting Room-e Join koro!"
        }
        setSpeakerAndListeners(ZoyaAgentRoster.ARUHI.id)
        _inMeetingAgentIds.value = setOf(ZoyaAgentRoster.ARUHI.id)
        appendMessage(
            appCtx,
            AgentMeetingMessage(
                speakerId = ZoyaAgentRoster.ARUHI.id,
                speakerName = ZoyaAgentRoster.ARUHI.name,
                text = aruhiCallLine,
                targetAgentId = "all",
                targetAgentName = "All Agents",
                channel = "VOICE"
            )
        )
        speakLineAndWait(appCtx, ZoyaAgentRoster.ARUHI, aruhiCallLine)
        if (_userIsSpeaking.value) return

        // Bring all specialists into the meeting room visually and let them sync with live data
        _babluConnected.value = true
        _inMeetingAgentIds.value = ZoyaAgentRoster.all.map { it.id }.toSet()
        val studioBrief = buildStudioContextBrief(appCtx)

        val sysPrompt = buildString {
            appendLine("Boss called everyone into the studio Meeting Room ($userPrompt).")
            appendLine("Real studio status right now: $studioBrief.")
            appendLine("Coordinate a quick, intelligent executive check-in where Scout (Research), Mimi (Creative), Kora (Video), and Finn (Marketing) join and state 1 concise real check-in or handoff line (max 14 words each, no fake numbers!).")
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("""Return ONLY raw JSON: {"decisionTitle":"short meeting decision title","decisionDetails":"1-sentence concrete next action","turns":[{"id":"scout","text":"..."},{"id":"mimi","text":"..."},{"id":"kora","text":"..."},{"id":"finn","text":"..."}]}""")
        }
        val raw = callGemini(apiKey, sysPrompt, userPrompt, maxTokens = 700)
        if (_userIsSpeaking.value) return
        val root = raw?.let { extractJsonObject(it) }
        val turns = runCatching { root?.get("turns")?.jsonArray }.getOrNull()

        if (turns != null && turns.isNotEmpty()) {
            for (el in turns) {
                if (_userIsSpeaking.value) return
                val obj = runCatching { el.jsonObject }.getOrNull() ?: continue
                val agent = ZoyaAgentRoster.byId(obj.optStringOrNull("id")) ?: continue
                val line = obj.optStringOrNull("text") ?: continue
                setSpeakerAndListeners(agent.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = agent.id,
                        speakerName = agent.name,
                        text = line,
                        targetAgentId = ZoyaAgentRoster.ARUHI.id,
                        targetAgentName = ZoyaAgentRoster.ARUHI.name,
                        channel = "VOICE"
                    )
                )
                speakLineAndWait(appCtx, agent, line)
                setAgentStatus(agent.id, AgentWorkStatus.DONE)
            }
        } else {
            val todayCount = _dailyPosts.value.count { it.dateKey == todayDateKey() }
            val fallbackCheckins = listOf(
                ZoyaAgentRoster.SCOUT to "Research Agent স্কাউট জয়েন করেছি Boss — ট্রেন্ডিং টপিক ও রিলস হুক নিয়ে রেডি!",
                ZoyaAgentRoster.KORA to "Video Agent কোরা মিটিংয়ে আছি — আজ $todayCount টা কনটেন্ট প্যাকেজ এডিটের জন্য লাইনআপে আছে।",
                ZoyaAgentRoster.FINN to "Marketing Agent ফিন জয়েন করেছি — ফেসবুক ও ইউটিউব পাবলিশিংয়ের জন্য রেডি Boss!"
            )
            for ((ag, line) in fallbackCheckins) {
                if (_userIsSpeaking.value) return
                setSpeakerAndListeners(ag.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ag.id,
                        speakerName = ag.name,
                        text = line,
                        targetAgentId = ZoyaAgentRoster.ARUHI.id,
                        targetAgentName = ZoyaAgentRoster.ARUHI.name,
                        channel = "VOICE"
                    )
                )
                speakLineAndWait(appCtx, ag, line)
                setAgentStatus(ag.id, AgentWorkStatus.DONE)
            }
        }

        val decTitle = root?.optStringOrNull("decisionTitle") ?: "All-Hands Team Meeting Sync"
        val decDetails = root?.optStringOrNull("decisionDetails") ?: "Aruhi summoned Research, Video, Creative, and Marketing agents into the Meeting Room ($studioBrief)."
        pinDecision(
            context = appCtx,
            title = decTitle,
            details = decDetails,
            decidedBy = "Aruhi (CEO) & Team",
            assignedTo = "All Agents"
        )
        _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.DONE }
    }

    private fun containsWord(lower: String, word: String): Boolean =
        Regex("(?<![a-z0-9])${Regex.escape(word)}(?:s|es|ed|ing)?(?![a-z0-9])").containsMatchIn(lower)

    internal fun detectSpecialistForTopic(lower: String): ZoyaAgentProfile? = when {
        // 1) Bablu: Business & Communication Specialist
        lower.contains("gmail") || lower.contains("brand deal") || lower.contains("sponsor") ||
            containsWord(lower, "deal") || lower.contains("email") || containsWord(lower, "mail") ||
            lower.contains("proposal") || lower.contains("pricing") || lower.contains("rate card") ||
            containsWord(lower, "rate") || lower.contains("client") || lower.contains("whatsapp") ||
            lower.contains("messenger") || lower.contains("auto reply") || lower.contains("autoreply") ||
            lower.contains("inbox") ||
            lower.contains("হোয়াটসঅ্যাপ") || lower.contains("স্পনসর") || lower.contains("ব্র্যান্ড ডিল") ||
            lower.contains("জিমেইল") || lower.contains("ইমেইল") || lower.contains("প্রপোজাল") ||
            lower.contains("ক্লায়েন্ট") -> ZoyaAgentRoster.BABLU

        // 2) Mimi: Creative Design Specialist
        lower.contains("thumbnail") || lower.contains("banner") || lower.contains("poster") ||
            containsWord(lower, "logo") || lower.contains("graphic") || lower.contains("brand identity") ||
            lower.contains("design") || containsWord(lower, "cover") ||
            containsWord(lower, "image") || containsWord(lower, "photo") || containsWord(lower, "pic") ||
            lower.contains("থাম্বনেল") || lower.contains("থাম্বনেইল") || lower.contains("ব্যানার") ||
            lower.contains("পোস্টার") || lower.contains("লোগো") || lower.contains("ডিজাইন") ||
            lower.contains("ছবি") || lower.contains("ইমেজ") || lower.contains("ফটো") -> ZoyaAgentRoster.MIMI

        // 3a) Scout scriptwriting priority for Sheru Bhai / Koraadi scripts (unless Boss specifically asks to make/render the video)
        (lower.contains("sheru") || lower.contains("koraadi") || lower.contains("শেরু") ||
            lower.contains("শেরো") || lower.contains("কোরায়াডি")) &&
            !lower.contains("video") && !lower.contains("ভিডিও") && !lower.contains("mp4") &&
            !lower.contains("voiceover") && !lower.contains("ভয়েস") &&
            !lower.contains("বানা") -> ZoyaAgentRoster.SCOUT

        // 3) Kora: Video Production Specialist (10s Reels, exact script-to-video, voiceover)
        lower.contains("ai video") || lower.contains("script") || lower.contains("scene") ||
            containsWord(lower, "edit") || lower.contains("voiceover") || lower.contains("subtitle") ||
            lower.contains("caption track") || lower.contains("export video") || lower.contains("video") ||
            lower.contains("reel") || lower.contains("clip") ||
            lower.contains("এডিট") || lower.contains("স্ক্রিপ্ট") || lower.contains("সাবটাইটেল") ||
            lower.contains("ভয়েসওভার") || lower.contains("ভিডিও") || lower.contains("রিল") ||
            lower.contains("রিলস") || lower.contains("ক্লিপ") || lower.contains("বানা") -> ZoyaAgentRoster.KORA

        // 4) Scout: Research & Sheru Bhai / Koraadi Viral Ideas Specialist
        lower.contains("research") || lower.contains("trend") || lower.contains("competitor") ||
            lower.contains("audience insight") || lower.contains("market research") || lower.contains("content idea") ||
            lower.contains("viral idea") || lower.contains("topic") ||
            lower.contains("sheru") || lower.contains("koraadi") ||
            lower.contains("শেরু") || lower.contains("শেরো") || lower.contains("কোরায়াডি") ||
            lower.contains("রিসার্চ") || lower.contains("ট্রেন্ড") || lower.contains("ট্রেন্ডিং") ||
            lower.contains("প্রতিযোগী") || lower.contains("মার্কেট") || lower.contains("আইডিয়া") -> ZoyaAgentRoster.SCOUT

        // 5) Finn: Marketing & Social Media Publishing Specialist (FB, IG, TikTok, YT marketing, captions, hashtags, scheduling, publishing, engagement)
        isFacebookIntent(lower) || lower.contains("instagram") || containsWord(lower, "insta") ||
            lower.contains("tiktok") || lower.contains("youtube") || containsWord(lower, "yt") ||
            lower.contains("marketing") || lower.contains("caption") || lower.contains("hashtag") ||
            lower.contains("schedule") || lower.contains("publish") || lower.contains("engagement") ||
            containsWord(lower, "post") || lower.contains("shorts") || lower.contains("reels") ||
            lower.contains("টিকটক") || lower.contains("ইনস্টাগ্রাম") || lower.contains("ইউটিউব") ||
            lower.contains("মার্কেটিং") || lower.contains("ক্যাপশন") || lower.contains("হ্যাশট্যাগ") ||
            lower.contains("পাবলিশ") || lower.contains("পোস্ট") || lower.contains("শিডিউল") -> ZoyaAgentRoster.FINN

        // 6) Aruhi: CEO & Main Manager (team coordination, approvals, QC, progress/failure reports)
        lower.contains("approve") || lower.contains("quality") || lower.contains("progress") ||
            lower.contains("report") || lower.contains("workflow") || lower.contains("delegate") ||
            lower.contains("অ্যাপ্রুভ") || lower.contains("রিপোর্ট") || lower.contains("ডিস্ট্রিবিউট") -> ZoyaAgentRoster.ARUHI

        else -> null
    }

    private fun isFacebookIntent(lower: String): Boolean =
        lower.contains("facebook") || containsWord(lower, "fb") || lower.contains("face book") ||
            lower.contains("ফেসবুক") || lower.contains("ফেইসবুক") || lower.contains("এফবি") ||
            lower.contains("এফ বি") || lower.contains("फ़ेसबुक")

    private fun isPostActionIntent(lower: String): Boolean {
        val isStatusOnlyQuery = lower.contains("অবস্থা") || lower.contains("status") ||
            lower.contains("report") || lower.contains("রিপোর্ট") ||
            lower.contains("কেমন") || lower.contains("অবস্থা কী") || lower.contains("ki obostha")
        if (isStatusOnlyQuery && !lower.contains("পোস্ট করো") && !lower.contains("post koro") && !lower.contains("publish")) {
            return false
        }
        return lower.contains("post") || lower.contains("publish") || lower.contains("upload") ||
            lower.contains("share") || lower.contains("পোস্ট") || lower.contains("পাবলিশ") ||
            lower.contains("আপলোড") || lower.contains("শেয়ার") || lower.contains("ছাড়") ||
            lower.contains("ছাড়") || lower.contains("দাও") || lower.contains("দেও") ||
            lower.contains("দেন") || lower.contains("কর") ||
            lower.contains("पोस्ट") || lower.contains("पब्लिश")
    }

    /**
     * Handles real Facebook Page publishing (Posts, Images, AND real MP4 Videos!) deterministically
     * so an agent NEVER claims "posted/uploaded" unless Meta Graph API succeeds.
     */
    private suspend fun executeDirectFacebookPublishIfRequested(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        workerAgent: ZoyaAgentProfile,
        spokenByAgent: ZoyaAgentProfile,
        userPrompt: String
    ): Boolean {
        val lower = userPrompt.lowercase(Locale.ROOT)
        if (!isFacebookIntent(lower) || !isPostActionIntent(lower)) return false

        val wantsVideoUpload = lower.contains("video") || lower.contains("reel") ||
            lower.contains("ভিডিও") || lower.contains("রিল") ||
            lower.contains("clip") || lower.contains("ক্লিপ") ||
            lower.contains("movie")

        LivePlatformConnectors.refreshStatus(appCtx)
        val connState = LivePlatformConnectors.state.value

        if (!connState.fbConnected) {
            val honestMsg = when (lang) {
                ZoyaLanguage.BANGLA -> if (wantsVideoUpload) {
                    "Boss, ফেসবুক পেজ এখনো কানেক্ট করা হয়নি! Live Apps-এ Meta Page Token কানেক্ট করলে আমি সরাসরি ফেসবুকে ভিডিও আপলোড করে দেব।"
                } else {
                    "Boss, ফেসবুক পেজ এখনো কানেক্ট করা হয়নি! Live Apps থেকে Meta Page Token কানেক্ট করলে আমি সরাসরি ফেসবুকে পোস্ট করে দেব।"
                }
                ZoyaLanguage.HINDI -> "Boss, फेसबुक पेज अभी कनेक्ट नहीं हुआ है! Live Apps में Meta Page Token जोड़ो, फिर मैं सीधे अपलोड कर দूँगी।"
                ZoyaLanguage.ENGLISH -> "Boss, Facebook Page isn't connected yet! Connect your Meta Page Token in Live Apps first so I can upload directly."
                ZoyaLanguage.BANGLISH -> if (wantsVideoUpload) {
                    "Boss, Facebook Page ekhono connect hoyni! Live Apps theke Meta Page Token add korlei ami direct FB-te video upload kore debo."
                } else {
                    "Boss, Facebook Page ekhono connect hoyni! Live Apps theke Meta Page Token add korlei ami direct FB-te post kore debo."
                }
            }
            setSpeakerAndListeners(spokenByAgent.id)
            appendMessage(appCtx, AgentMeetingMessage(speakerId = spokenByAgent.id, speakerName = spokenByAgent.name, text = honestMsg))
            val blockedTask = createTrackedTask(
                agent = workerAgent,
                delegatedBy = "Aruhi",
                status = AgentTaskStatus.FAILED,
                title = if (wantsVideoUpload) "FB Video Blocked • Not Connected" else "FB Post Blocked • Not Connected",
                platform = workerAgent.department,
                output = honestMsg,
                failureReason = "Facebook Page Graph Token not connected"
            )
            upsertTrackedTask(appCtx, blockedTask)
            recordAgentMemory(appCtx, workerAgent, "FB upload blocked: Page not connected", "FAILED")
            recordAgentMemory(appCtx, ZoyaAgentRoster.ARUHI, "Failure monitor: ${workerAgent.name} FB upload blocked (not connected)", "FAILED")
            speakLineAndWait(appCtx, spokenByAgent, honestMsg)
            _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
                other.id to if (other.id == spokenByAgent.id) AgentWorkStatus.IDLE else AgentWorkStatus.LISTENING
            }
            _activeSpeakerId.value = null
            if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
            return true
        }

        // If user asked to upload a VIDEO to Facebook, resolve or generate a real MP4 first!
        var readyVideoPath: String? = null
        var readyVideoTitle: String = userPrompt.take(56).ifBlank { "Studio Video" }
        if (wantsVideoUpload) {
            val latestSavedVideo = _mediaAssets.value.firstOrNull { asset ->
                asset.mediaType == "VIDEO" &&
                    asset.isRealAiGenerated &&
                    !asset.filePath.isNullOrBlank() &&
                    File(asset.filePath).let { it.exists() && it.length() > 2048L }
            }
            val asksFreshTopicVideo = lower.contains("বানিয়ে") || lower.contains("তৈরি") ||
                lower.contains("বানাও") || lower.contains("make") || lower.contains("create") ||
                lower.contains("generate") || lower.contains("নতুন") || lower.contains("new") ||
                lower.contains("নিয়ে") || lower.contains("about")

            if (latestSavedVideo != null && !asksFreshTopicVideo) {
                readyVideoPath = latestSavedVideo.filePath
                readyVideoTitle = latestSavedVideo.title.ifBlank { readyVideoTitle }
            } else {
                // Have Kora generate a real MP4 right now before Finn uploads it to Facebook!
                val videoAssetId = "kora_fb_${System.currentTimeMillis()}"
                var koraGenTask = createTrackedTask(
                    agent = ZoyaAgentRoster.KORA,
                    delegatedBy = "Aruhi",
                    status = AgentTaskStatus.IN_PROGRESS,
                    title = "Rendering MP4 for Facebook",
                    platform = "Agnes / FLUX.1 → Facebook Video",
                    output = "Generating real MP4 video for Facebook upload...",
                    handoffFrom = "Aruhi",
                    handoffTo = "Finn"
                )
                upsertTrackedTask(appCtx, koraGenTask)
                val resolvedVideoPrompt = buildString {
                    append(userPrompt.trim())
                    if (lastCeoCreativeBrief.isNotBlank() && !userPrompt.contains(lastCeoCreativeBrief.take(20), ignoreCase = true)) {
                        append(" | Studio Brief: ")
                        append(lastCeoCreativeBrief)
                    } else if (_channelNiche.value.isNotBlank()) {
                        append(" | Channel Niche: ")
                        append(_channelNiche.value)
                    }
                }
                val activeScript = lastWrittenReelScript.ifBlank { userPrompt.trim() }
                val sceneSpecs = buildScenesFromWrittenScript(apiKey, readyVideoTitle, activeScript)
                val genRes = ZoyaAgentModelEngine.requestVeoFastVideoGeneration(
                    context = appCtx,
                    apiKey = apiKey,
                    assetId = videoAssetId,
                    videoPrompt = buildSheruVideoPromptFromScript(readyVideoTitle, activeScript),
                    sceneSpecs = sceneSpecs,
                    spokenScript = activeScript,
                    targetSeconds = 10,
                    voiceName = "Fenrir",
                    titleBadge = "SHERU REELS",
                    onProgress = { prog ->
                        koraGenTask = koraGenTask.copy(output = prog)
                        upsertTrackedTask(appCtx, koraGenTask)
                    }
                )
                recordActiveModel(ZoyaAgentRoster.KORA.id, genRes.modelUsed, if (genRes.isRealVideoFile) null else genRes.statusNote)
                recordMediaAsset(
                    appCtx,
                    StudioMediaAsset(
                        id = videoAssetId,
                        mediaType = "VIDEO",
                        title = readyVideoTitle,
                        creatorAgentId = ZoyaAgentRoster.KORA.id,
                        creatorAgentName = ZoyaAgentRoster.KORA.name,
                        department = ZoyaAgentRoster.KORA.department,
                        modelUsed = genRes.modelUsed,
                        filePath = genRes.filePath,
                        isRealAiGenerated = genRes.isRealVideoFile,
                        statusNote = genRes.statusNote,
                        caption = userPrompt.take(160)
                    )
                )

                if (genRes.isRealVideoFile && !genRes.filePath.isNullOrBlank()) {
                    readyVideoPath = genRes.filePath
                    upsertTrackedTask(
                        appCtx,
                        koraGenTask.copy(
                            status = AgentTaskStatus.HANDED_OFF,
                            completed = true,
                            output = genRes.statusNote
                        )
                    )
                } else if (latestSavedVideo != null) {
                    // Use existing verified MP4 from Gallery if fresh generation couldn't complete
                    readyVideoPath = latestSavedVideo.filePath
                    readyVideoTitle = latestSavedVideo.title.ifBlank { readyVideoTitle }
                    upsertTrackedTask(
                        appCtx,
                        koraGenTask.copy(
                            status = AgentTaskStatus.FAILED,
                            failureReason = genRes.statusNote,
                            output = "${genRes.statusNote}\nUsing latest saved MP4 from Studio Gallery."
                        )
                    )
                } else {
                    upsertTrackedTask(
                        appCtx,
                        koraGenTask.copy(
                            status = AgentTaskStatus.FAILED,
                            failureReason = genRes.statusNote,
                            output = genRes.statusNote
                        )
                    )
                    val noVideoMsg = when (lang) {
                        ZoyaLanguage.BANGLA -> "Boss, ফেসবুকে আপলোড করার মতো কোনো রিয়েল MP4 ভিডিও তৈরি করা যায়নি (${genRes.statusNote}) — তাই খালি টেক্সট পোস্ট করিনি।"
                        ZoyaLanguage.HINDI -> "Boss, फेसबुक पर अपलोड के लिए असली MP4 वीडियो नहीं बन पाया (${genRes.statusNote}), इसलिए मैंने टेक्स्ट पोस्ट नहीं किया।"
                        ZoyaLanguage.ENGLISH -> "Boss, no real MP4 video could be rendered for Facebook upload (${genRes.statusNote}), so I did not post plain text instead."
                        ZoyaLanguage.BANGLISH -> "Boss, Facebook-e upload korar moto real MP4 video toiri hoyni (${genRes.statusNote}) — tai shudhu text post korini."
                    }
                    setSpeakerAndListeners(spokenByAgent.id)
                    appendMessage(appCtx, AgentMeetingMessage(speakerId = spokenByAgent.id, speakerName = spokenByAgent.name, text = noVideoMsg))
                    speakLineAndWait(appCtx, spokenByAgent, noVideoMsg)
                    _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
                    _activeSpeakerId.value = null
                    if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
                    return true
                }
            }
        }

        // Connected LIVE! Prepare caption/description & publish Video or Post
        val queuedPost = _dailyPosts.value.firstOrNull { !it.posted }
        val captionToPublish: String
        val thumbPath: String?
        if (queuedPost != null && !wantsVideoUpload) {
            captionToPublish = queuedPost.fullShareText()
            thumbPath = queuedPost.thumbnailPath
        } else {
            val draftSys = buildString {
                appendLine(
                    if (wantsVideoUpload) {
                        "Write ONE engaging short Facebook video description with 3-5 hashtags matching the user's request for niche: ${_channelNiche.value}."
                    } else {
                        "Write ONE ready-to-publish engaging Facebook Page post matching the user's request for niche: ${_channelNiche.value}."
                    }
                )
                appendLine("Language rule: ${lang.promptInstruction}")
                appendLine("Return ONLY the caption text with hashtags. No intro, no markdown, no quotes.")
            }
            val generated = callGemini(apiKey, draftSys, userPrompt, maxTokens = 450)?.trim()
            if (generated.isNullOrBlank() && !wantsVideoUpload) {
                val failMsg = when (lang) {
                    ZoyaLanguage.BANGLA -> "পোস্টের লেখা তৈরি করতে পারিনি — একটু পরে আবার বলুন Boss!"
                    ZoyaLanguage.ENGLISH -> "Couldn't generate the Facebook post text right now — please try again."
                    ZoyaLanguage.HINDI -> "अभी फेसबुक पोस्ट का टेक्स्ट नहीं बन पाया — कृपया फिर से कहें।"
                    ZoyaLanguage.BANGLISH -> "Post-er lekha ready korte parini Boss — ektu por abar bolun!"
                }
                val draftFailTask = createTrackedTask(
                    agent = workerAgent,
                    delegatedBy = "Aruhi",
                    status = AgentTaskStatus.FAILED,
                    title = "FB Caption Generation Failed",
                    platform = workerAgent.department,
                    output = failMsg,
                    failureReason = lastGeminiError?.take(100) ?: "Caption generation returned empty"
                )
                upsertTrackedTask(appCtx, draftFailTask)
                recordAgentMemory(appCtx, workerAgent, "FB caption generation failed", "FAILED")
                setSpeakerAndListeners(spokenByAgent.id)
                appendMessage(appCtx, AgentMeetingMessage(speakerId = spokenByAgent.id, speakerName = spokenByAgent.name, text = failMsg))
                speakLineAndWait(appCtx, spokenByAgent, failMsg)
                _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.IDLE }
                _activeSpeakerId.value = null
                return true
            }
            captionToPublish = generated ?: "${readyVideoTitle} #video #reels"
            thumbPath = null
        }

        val pubRes = LivePlatformConnectors.publishToFacebookPage(
            context = appCtx,
            message = captionToPublish,
            imagePath = if (readyVideoPath == null) thumbPath else null,
            videoPath = readyVideoPath,
            videoTitle = readyVideoTitle
        )

        if (pubRes.isSuccess) {
            if (queuedPost != null && !wantsVideoUpload) {
                val updated = _dailyPosts.value.map { item ->
                    if (item.id == queuedPost.id) item.copy(posted = true) else item
                }
                _dailyPosts.value = updated
                persistPosts(appCtx, updated)
            }
            val realSummary = pubRes.getOrNull().orEmpty()
            val spokenConfirm = when (lang) {
                ZoyaLanguage.BANGLA -> if (readyVideoPath != null) {
                    "কাজ হয়ে গেছে Boss! ${connState.fbPageName} ফেসবুক পেজে আসল MP4 ভিডিও লাইভ আপলোড করে দিয়েছি!"
                } else {
                    "কাজ হয়ে গেছে Boss! ${connState.fbPageName} ফেসবুক পেজে আসল পোস্ট লাইভ করে দিয়েছি!"
                }
                ZoyaLanguage.HINDI -> if (readyVideoPath != null) {
                    "हो गया Boss! ${connState.fbPageName} फेसबुक पेज पर असली MP4 वीडियो लाइव अपलोड कर दिया है!"
                } else {
                    "हो गया Boss! ${connState.fbPageName} फेसबुक पेज पर असली पोस्ट लाइव कर दी है!"
                }
                ZoyaLanguage.ENGLISH -> if (readyVideoPath != null) {
                    "Done Boss! Uploaded the MP4 video live to your Facebook Page (${connState.fbPageName})!"
                } else {
                    "Done Boss! Published live to your Facebook Page (${connState.fbPageName})!"
                }
                ZoyaLanguage.BANGLISH -> if (readyVideoPath != null) {
                    "Done Boss! ${connState.fbPageName} Facebook Page-e real MP4 video LIVE upload kore diyechi!"
                } else {
                    "Done Boss! ${connState.fbPageName} Facebook Page-e real post LIVE kore diyechi!"
                }
            }
            setSpeakerAndListeners(spokenByAgent.id)
            appendMessage(
                appCtx,
                AgentMeetingMessage(
                    speakerId = spokenByAgent.id,
                    speakerName = spokenByAgent.name,
                    text = "$spokenConfirm\n$realSummary"
                )
            )
            val liveFbTask = createTrackedTask(
                agent = workerAgent,
                delegatedBy = "Aruhi",
                status = AgentTaskStatus.COMPLETED,
                title = if (readyVideoPath != null) "FB VIDEO LIVE • ${connState.fbPageName}" else "FB LIVE • ${connState.fbPageName}",
                platform = workerAgent.department,
                output = "$realSummary\n\n$captionToPublish",
                thumbnailPath = thumbPath
            )
            upsertTrackedTask(appCtx, liveFbTask)
            recordAgentMemory(
                appCtx,
                workerAgent,
                if (readyVideoPath != null) "Uploaded live MP4 video to ${connState.fbPageName}" else "Published live post to ${connState.fbPageName}",
                "COMPLETED"
            )
            pinDecision(
                context = appCtx,
                title = if (readyVideoPath != null) "Uploaded Live Video on Facebook (${connState.fbPageName})" else "Published Live on Facebook (${connState.fbPageName})",
                details = realSummary,
                decidedBy = spokenByAgent.name,
                assignedTo = "Facebook Page"
            )
            speakLineAndWait(appCtx, spokenByAgent, spokenConfirm)
            _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
                other.id to if (other.id == spokenByAgent.id) AgentWorkStatus.DONE else AgentWorkStatus.LISTENING
            }
        } else {
            val errReason = pubRes.exceptionOrNull()?.localizedMessage ?: "Meta Graph API error"
            val honestFail = when (lang) {
                ZoyaLanguage.BANGLA -> if (readyVideoPath != null) "ফেসবুকে ভিডিও আপলোড করা যায়নি Boss: $errReason" else "ফেসবুকে পোস্ট করা যায়নি Boss: $errReason"
                ZoyaLanguage.HINDI -> if (readyVideoPath != null) "फेसबुक पर वीडियो अपलोड नहीं हो पाया Boss: $errReason" else "फेसबुक पर पोस्ट नहीं हो पाया Boss: $errReason"
                ZoyaLanguage.ENGLISH -> if (readyVideoPath != null) "Facebook video upload failed: $errReason" else "Facebook publish failed: $errReason"
                ZoyaLanguage.BANGLISH -> if (readyVideoPath != null) "Facebook-e video upload hoyni Boss — error: $errReason" else "Facebook-e post hoyni Boss — error: $errReason"
            }
            setSpeakerAndListeners(spokenByAgent.id)
            appendMessage(appCtx, AgentMeetingMessage(speakerId = spokenByAgent.id, speakerName = spokenByAgent.name, text = honestFail))
            val failedFbTask = createTrackedTask(
                agent = workerAgent,
                delegatedBy = "Aruhi",
                status = AgentTaskStatus.FAILED,
                title = if (readyVideoPath != null) "FB Video Upload Failed" else "FB Publish Failed",
                platform = workerAgent.department,
                output = honestFail,
                failureReason = errReason
            )
            upsertTrackedTask(appCtx, failedFbTask)
            recordAgentMemory(appCtx, workerAgent, "FB upload failed: $errReason", "FAILED")
            recordAgentMemory(appCtx, ZoyaAgentRoster.ARUHI, "Monitored failure in ${workerAgent.department}: $errReason", "FAILED")
            pinDecision(
                context = appCtx,
                title = "FB Publish Failure Logged",
                details = "${workerAgent.name} failed on Facebook: $errReason",
                decidedBy = "Aruhi (CEO)",
                assignedTo = workerAgent.name
            )
            speakLineAndWait(appCtx, spokenByAgent, honestFail)
            _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
                other.id to if (other.id == spokenByAgent.id) AgentWorkStatus.IDLE else AgentWorkStatus.LISTENING
            }
        }
        _activeSpeakerId.value = null
        if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
        return true
    }

    private fun buildStudioContextBrief(appCtx: Context): String {
        val prefs = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val userName = prefs.getString("user_name", "")?.trim().orEmpty().ifBlank { "Boss" }
        val today = todayDateKey()
        val todays = _dailyPosts.value.filter { it.dateKey == today }
        val postedCount = todays.count { it.posted }
        val pendingCount = todays.count { !it.posted }
        val scoutTopics = _tasks.value.count { it.agentId == "scout" }
        val koraEdits = _tasks.value.count { it.agentId == "kora" }
        val conn = LivePlatformConnectors.state.value
        val connectedList = buildList {
            if (conn.gmailReady) add("Gmail")
            if (conn.youtubeReady) add("YouTube(${conn.youtubeChannelName})")
            if (conn.fbConnected) add("FB Page(${conn.fbPageName})")
            if (conn.igConnected) add("IG(@${conn.igUsername})")
            if (conn.notificationAccessGranted && conn.autoReplyEnabled) add("AutoReply")
        }.ifEmpty { listOf("None connected yet") }
        val latestDecision = _decisions.value.firstOrNull()?.title ?: "None yet"
        return "Boss: $userName | Niche: ${_channelNiche.value} | Mimi Prepared Today: ${todays.size} video/post packages ($postedCount posted, $pendingCount pending) | Scout Research items: $scoutTopics | Kora Video Edits: $koraEdits | Live Apps: ${connectedList.joinToString(", ")} | Latest Decision: $latestDecision"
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

        // 1) Instant WhatsApp / Social auto-reply ON / OFF & Mode toggle
        val mentionsAutoReply = lower.contains("auto reply") ||
            lower.contains("auto-reply") ||
            lower.contains("autoreply") ||
            lower.contains("ato reply") ||
            lower.contains("reply mode") ||
            lower.contains("reply mood") ||
            lower.contains("অটো রিপ্লাই") ||
            lower.contains("রিপ্লাই মোড") ||
            ((lower.contains("whatsapp") || lower.contains("হোয়াটসঅ্যাপ")) && lower.contains("reply"))
        val asksOff = lower.contains("off") || lower.contains("stop") || lower.contains("disable") ||
            lower.contains("bondho") || lower.contains("bandh") || lower.contains("বন্ধ") || lower.contains("অফ")
        val asksOn = lower.contains("on") || lower.contains("enable") || lower.contains("start") ||
            lower.contains("chalu") || lower.contains("চালু") || lower.contains("অন")

        if (mentionsAutoReply && asksOff) {
            val res = LivePlatformConnectors.enableAllSocialAutoReply(appCtx, false)
            notes.add("AUTO-REPLY EXECUTED: $res")
        } else if (mentionsAutoReply && asksOn) {
            val fixedMode = lower.contains("fixed") || lower.contains("busy")
            val res = if (fixedMode) {
                com.example.features.ZoyaAutoReplyManager.setAutoReplyEnabled(
                    appCtx,
                    true,
                    mode = com.example.features.ZoyaAutoReplyManager.MODE_FIXED
                ).also { LivePlatformConnectors.refreshStatus(appCtx) }
            } else {
                LivePlatformConnectors.enableAllSocialAutoReply(appCtx, true)
            }
            notes.add("AUTO-REPLY EXECUTED: $res (Permission=${connState.notificationAccessGranted})")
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

        if (lower.contains("tiktok") || lower.contains("টিকটক") || agent.id == ZoyaAgentRoster.FINN.id) {
            notes.add(
                when {
                    connState.tiktokConnected && connState.tiktokHasToken ->
                        "TikTok API LIVE: @${connState.tiktokHandle}" + if (connState.tiktokFollowerCount.isNotBlank()) " (${connState.tiktokFollowerCount} followers)" else ""
                    connState.tiktokConnected ->
                        "TikTok Direct-Share Mode linked (@${connState.tiktokHandle}) — ready to launch & copy captions into TikTok."
                    else ->
                        "TikTok NOT linked yet (configure in Live Apps → TikTok Control System)."
                }
            )
        }

        if (lower.contains("velox") || lower.contains("gaming") || lower.contains("ভেলক্স") ||
            lower.contains("shizuku") || lower.contains("fps") || lower.contains("dpi") ||
            lower.contains("campaign") || agent.id == ZoyaAgentRoster.ARUHI.id
        ) {
            com.example.velox.VeloxTouchCampaignManager.ensureLoaded(appCtx)
            val vxToday = com.example.velox.VeloxTouchCampaignManager.todayVideos()
            val vxMode = com.example.velox.VeloxTouchCampaignManager.controlMode.value.label
            val vxUrl = com.example.velox.VeloxTouchCampaignManager.officialDownloadUrl.value
            val vxPassed = vxToday.count { it.qc.coreProductionPassed }
            val vxPublished = vxToday.count { it.status == com.example.velox.VeloxVideoStatus.PUBLISHED }
            val vxAwaiting = vxToday.count { it.status == com.example.velox.VeloxVideoStatus.AWAITING_APPROVAL }
            notes.add(
                "VELOX TOUCH CAMPAIGN CENTER (Real Status): Mode=$vxMode | Today Generated=${vxToday.size}/10 | QC Passed=$vxPassed | Awaiting Approval=$vxAwaiting | Published=$vxPublished | Official Download Link=${if (vxUrl.isBlank()) "NOT SET YET" else vxUrl}."
            )
        }

        notes.joinToString("\n").take(1500)
    }

    private suspend fun handleSingleAgentTask(
        appCtx: Context,
        apiKey: String,
        lang: ZoyaLanguage,
        requestedAgent: ZoyaAgentProfile,
        userPrompt: String,
        replyAsCeo: Boolean = false
    ) {
        val lowerPrompt = userPrompt.lowercase(Locale.ROOT)
        // Strict departmental rule: Specialists handle only their domain; Aruhi (CEO) talks to Boss
        // unless Boss explicitly called a specialist by name or selected them.
        val domainOwner = detectSpecialistForTopic(lowerPrompt)
        val agent: ZoyaAgentProfile
        val delegatedNote: String?

        // Allow Scout to directly write 10s Reel scripts when explicitly called without asking for MP4 rendering,
        // and allow Boss to route script-only requests directly to Scout while video rendering goes to Kora!
        val asksVideoRender = lowerPrompt.contains("ভিডিও") || lowerPrompt.contains("video") ||
            lowerPrompt.contains("রেন্ডার") || lowerPrompt.contains("export") ||
            lowerPrompt.contains("মেক") || lowerPrompt.contains("বানা") ||
            lowerPrompt.contains("তৈরি") || lowerPrompt.contains("make reel") || lowerPrompt.contains("create reel")
        val asksScriptWrite = lowerPrompt.contains("script") || lowerPrompt.contains("স্ক্রিপ্ট") ||
            lowerPrompt.contains("গল্প") || lowerPrompt.contains("কাহিনি") ||
            lowerPrompt.contains("ডায়লগ") || lowerPrompt.contains("dialogue") ||
            lowerPrompt.contains("sheru") || lowerPrompt.contains("শেরু") ||
            lowerPrompt.contains("শেরো") || lowerPrompt.contains("koraadi") || lowerPrompt.contains("কোরায়াডি")

        val isScriptOnlyCommand = asksScriptWrite && !asksVideoRender
        val effectiveDomainOwner = if (isScriptOnlyCommand && domainOwner?.id == ZoyaAgentRoster.KORA.id) {
            ZoyaAgentRoster.SCOUT
        } else {
            domainOwner
        }

        if (effectiveDomainOwner != null && effectiveDomainOwner.id != requestedAgent.id && requestedAgent.id != ZoyaAgentRoster.ARUHI.id) {
            if (!replyAsCeo) {
                val boundaryLine = when (lang) {
                    ZoyaLanguage.BANGLA -> "Boss, এটি ${effectiveDomainOwner.department} ডিপার্টমেন্টের কাজ — আমি (${requestedAgent.name}) রুল অনুযায়ী আরুহির মাধ্যমে ${effectiveDomainOwner.name}-কে ডেলিগেট করছি!"
                    ZoyaLanguage.HINDI -> "Boss, यह ${effectiveDomainOwner.department} डिपार्टमेंट का काम है — मैं (${requestedAgent.name}) आरुही के जरिए ${effectiveDomainOwner.name} को सौंप रही हूँ!"
                    ZoyaLanguage.ENGLISH -> "Boss, this belongs to ${effectiveDomainOwner.department} — routing through Aruhi so ${effectiveDomainOwner.name} owns it directly."
                    ZoyaLanguage.BANGLISH -> "Boss, eta ${effectiveDomainOwner.department} department-er kaj — ami (${requestedAgent.name}) Aruhi-r madhyome ${effectiveDomainOwner.name}-ke delegate korchi!"
                }
                setSpeakerAndListeners(requestedAgent.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = requestedAgent.id,
                        speakerName = requestedAgent.name,
                        text = boundaryLine,
                        targetAgentId = ZoyaAgentRoster.ARUHI.id,
                        targetAgentName = ZoyaAgentRoster.ARUHI.name,
                        channel = "VOICE"
                    )
                )
                speakLineAndWait(appCtx, requestedAgent, boundaryLine)
                if (_userIsSpeaking.value) return
            }
            agent = effectiveDomainOwner
            delegatedNote = "${requestedAgent.name} → Aruhi"
        } else if (requestedAgent.id == ZoyaAgentRoster.ARUHI.id && effectiveDomainOwner != null && effectiveDomainOwner.id != ZoyaAgentRoster.ARUHI.id) {
            if (!replyAsCeo) {
                // Only announce delegation aloud if Aruhi was explicitly asked as CEO; otherwise handle silently & report once!
                val aruhiDistributeLine = when (lang) {
                    ZoyaLanguage.BANGLA -> "জি Boss, এই ${effectiveDomainOwner.department} কাজটি আমি ${effectiveDomainOwner.name}-কে অ্যাসাইন করছি।"
                    ZoyaLanguage.HINDI -> "जी Boss, यह ${effectiveDomainOwner.department} का काम मैं ${effectiveDomainOwner.name} को दे रही हूँ।"
                    ZoyaLanguage.ENGLISH -> "On it, Boss — delegating this ${effectiveDomainOwner.department} task directly to ${effectiveDomainOwner.name}."
                    ZoyaLanguage.BANGLISH -> "Ji Boss, ei ${effectiveDomainOwner.department} kaj-ta ami ${effectiveDomainOwner.name}-ke assign korchi."
                }
                setSpeakerAndListeners(ZoyaAgentRoster.ARUHI.id)
                appendMessage(
                    appCtx,
                    AgentMeetingMessage(
                        speakerId = ZoyaAgentRoster.ARUHI.id,
                        speakerName = ZoyaAgentRoster.ARUHI.name,
                        text = aruhiDistributeLine,
                        targetAgentId = effectiveDomainOwner.id,
                        targetAgentName = effectiveDomainOwner.name,
                        channel = "VOICE"
                    )
                )
                speakLineAndWait(appCtx, ZoyaAgentRoster.ARUHI, aruhiDistributeLine)
                if (_userIsSpeaking.value) return
            }
            agent = effectiveDomainOwner
            delegatedNote = "Aruhi (CEO)"
        } else {
            agent = requestedAgent
            delegatedNote = if (agent.id == ZoyaAgentRoster.ARUHI.id) "Boss" else "Aruhi"
        }

        val responderAgent = if (replyAsCeo) ZoyaAgentRoster.ARUHI else agent

        if (requestedAgent.id == ZoyaAgentRoster.ARUHI.id &&
            (lowerPrompt.contains("banner") || lowerPrompt.contains("thumbnail") || lowerPrompt.contains("poster") ||
                lowerPrompt.contains("logo") || lowerPrompt.contains("design") || lowerPrompt.contains("video") ||
                lowerPrompt.contains("reel") || lowerPrompt.contains("ব্যানার") || lowerPrompt.contains("ভিডিও") ||
                lowerPrompt.contains("ডিজাইন") || lowerPrompt.contains("থাম্বনেল") || lowerPrompt.contains("লোগো"))
        ) {
            // Preserve Boss's EXACT visual/content instructions given to the CEO verbatim!
            lastCeoCreativeBrief = userPrompt.trim()
        }

        if (executeDirectFacebookPublishIfRequested(appCtx, apiKey, lang, workerAgent = agent, spokenByAgent = responderAgent, userPrompt = userPrompt)) {
            return
        }

        val liveContext = gatherLivePlatformContext(appCtx, agent, userPrompt)
        val studioBrief = buildStudioContextBrief(appCtx)
        val privateMemory = buildAgentPrivateMemoryPrompt(agent.id)
        val recentHistory = _messages.value.takeLast(6).map { it.speakerName to it.text }

        // Create real tracked task with owner & IN_PROGRESS status BEFORE execution
        var trackedTask = createTrackedTask(
            agent = agent,
            delegatedBy = delegatedNote,
            status = AgentTaskStatus.IN_PROGRESS,
            title = "${agent.name} • ${userPrompt.take(36)}",
            platform = agent.department,
            output = "In progress under ${agent.department}...",
            handoffFrom = delegatedNote
        )
        upsertTrackedTask(appCtx, trackedTask)
        setAgentStatus(agent.id, AgentWorkStatus.THINKING)

        // If Mimi creates creative graphics, obey Boss's EXACT prompt verbatim (no generic auto-style override!)
        var generatedPngPath: String? = null
        var mimiEngineLabel: String? = null
        var mimiFallbackNote: String? = null
        val isDesignRequest = lowerPrompt.contains("thumbnail") || lowerPrompt.contains("banner") ||
            lowerPrompt.contains("poster") || lowerPrompt.contains("logo") || lowerPrompt.contains("graphic") ||
            lowerPrompt.contains("cover") || lowerPrompt.contains("image") || lowerPrompt.contains("design") ||
            lowerPrompt.contains("pic") || lowerPrompt.contains("photo") || lowerPrompt.contains("ব্যানার") ||
            lowerPrompt.contains("ছবি") || lowerPrompt.contains("থাম্বনেল") || lowerPrompt.contains("থাম্বনেইল") ||
            lowerPrompt.contains("পোস্টার") || lowerPrompt.contains("লোগো") || lowerPrompt.contains("ডিজাইন")
        if (agent.id == ZoyaAgentRoster.MIMI.id && isDesignRequest) {
            val rawBrief = buildString {
                append(userPrompt.trim())
                if (lastCeoCreativeBrief.isNotBlank() && !userPrompt.contains(lastCeoCreativeBrief.take(20), ignoreCase = true)) {
                    append(" | CEO Brief from Boss: ")
                    append(lastCeoCreativeBrief)
                }
            }
            // Convert Bengali/Banglish instructions accurately into detailed English FLUX/Image prompt while keeping Boss's exact design intent
            val exactBrief = if (apiKey.isNotBlank()) {
                val refined = callGemini(
                    apiKey = apiKey,
                    systemPrompt = "Translate and refine the user's banner/poster/logo instruction into ONE vivid, exact English prompt for an AI image generator. Preserve EVERY requested subject, text/brand name in quotes, style, colors, and mood. Never add unrelated themes. Output ONLY the prompt sentence.",
                    userPrompt = rawBrief,
                    maxTokens = 220
                )?.trim()?.takeIf { it.length > 10 }
                refined ?: rawBrief
            } else {
                rawBrief
            }
            val headlineWords = userPrompt
                .replace(Regex("mimi|aruhi|ceo|thumbnail|banner|poster|logo|বানিয়ে|দাও|করে|create|make|design|please|bhai|একটা|for", RegexOption.IGNORE_CASE), " ")
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .take(5)
                .joinToString(" ")
                .ifBlank { userPrompt.take(36) }
            val imgRes = ZoyaAgentModelEngine.generateImageWithNanoBanana(
                context = appCtx,
                apiKey = apiKey,
                postId = UUID.randomUUID().toString(),
                imagePrompt = exactBrief,
                fallbackHeadline = headlineWords,
                fallbackBadge = "CUSTOM DESIGN",
                fallbackSlot = _channelNiche.value.take(18),
                paletteSeed = userPrompt.hashCode(),
                allowLocalFallback = false
            )
            generatedPngPath = imgRes.path
            mimiEngineLabel = imgRes.modelUsed
            mimiFallbackNote = imgRes.fallbackReason
            recordActiveModel(agent.id, imgRes.modelUsed, imgRes.fallbackReason)
            recordMediaAsset(
                appCtx,
                StudioMediaAsset(
                    id = "mimi_${System.currentTimeMillis()}",
                    mediaType = "BANNER",
                    title = headlineWords.take(44),
                    creatorAgentId = agent.id,
                    creatorAgentName = agent.name,
                    department = agent.department,
                    modelUsed = imgRes.modelUsed,
                    filePath = generatedPngPath,
                    isRealAiGenerated = imgRes.isRealAiImage,
                    statusNote = if (imgRes.isRealAiImage) "Generated from exact user prompt" else (imgRes.fallbackReason ?: "AI image failed — no fake demo created"),
                    caption = userPrompt.take(160)
                )
            )
            if (generatedPngPath != null) {
                _sharedPanel.value = AgentScreenShare(
                    agentId = agent.id,
                    agentName = agent.name,
                    agentRole = "${agent.department} • ${imgRes.modelUsed}",
                    title = "Custom Banner Ready • Saved to Gallery",
                    subtitle = headlineWords,
                    accentHex = agent.accentHex,
                    thumbnailPath = generatedPngPath,
                    highlights = listOf("Generated directly from your prompt via ${imgRes.modelUsed}", "Saved in Settings → Studio Media Gallery")
                )
            }
        }

        // If Scout writes a 10-second Sheru Bhai / Koraadi script, generate & save it directly onto the Board & lastWrittenReelScript
        // so Kora can render the exact 10s voiced video straight from that written script!
        var scoutScriptNote: String? = null
        if (agent.id == ZoyaAgentRoster.SCOUT.id && (asksScriptWrite || lowerPrompt.contains("idea") || lowerPrompt.contains("আইডিয়া"))) {
            val scriptSys = buildString {
                appendLine(ZoyaAgentRoster.SCOUT.specialtyPrompt)
                appendLine("Write ONE viral 10-SECOND animated 3D cartoon Reel script inspired by 'Sheru Bhai' (শেরু ভাই) & 'Koraadi' (কোরায়াডি) comedy/story style.")
                appendLine("Strict duration: spokenScript MUST be strictly 18-26 punchy words so it speaks cleanly inside 10 seconds (0-2.5s hook, 2.5-7.5s comedic clash, 7.5-10s twist).")
                appendLine("Language rule: ${lang.promptInstruction}")
                appendLine("""Return ONLY valid raw JSON: {"title":"short catchy reel title","hook":"2.5s opening hook","spokenScript":"exact 18-26 word voiceover script to speak aloud","editNotes":"0-3s scene | 3-7s scene | 7-10s twist","caption":"viral caption","hashtags":"#sherubhai #koraadi #10sreels #viral"}""")
            }
            val scriptRaw = callGemini(apiKey, scriptSys, userPrompt, maxTokens = 450, preferredAgent = ZoyaAgentRoster.SCOUT)
            val scriptObj = scriptRaw?.let { extractJsonObject(it) }
            val parsedScript = scriptObj?.optStringOrNull("spokenScript")
            if (!parsedScript.isNullOrBlank()) {
                val reelTitle = scriptObj.optStringOrNull("title") ?: "Sheru Bhai 10s Reel"
                val reelHook = scriptObj.optStringOrNull("hook") ?: parsedScript.take(48)
                val reelEditNotes = scriptObj.optStringOrNull("editNotes") ?: "0-3s Hook | 3-7s Action | 7-10s Twist"
                val reelCaption = scriptObj.optStringOrNull("caption") ?: reelTitle
                val reelHashtags = scriptObj.optStringOrNull("hashtags") ?: "#sherubhai #koraadi #10sreels #viral"
                saveLastReelScript(appCtx, reelTitle, parsedScript)

                val scriptPost = DailyPostPackage(
                    id = UUID.randomUUID().toString(),
                    dateKey = todayDateKey(),
                    slotLabel = "10s Script Ready",
                    title = reelTitle,
                    platforms = listOf("Facebook", "Instagram", "TikTok", "YouTube"),
                    hook = reelHook,
                    thumbnailHeadline = reelTitle.take(28).uppercase(Locale.ROOT),
                    thumbnailBadge = "10S REEL",
                    script = parsedScript,
                    editNotes = reelEditNotes,
                    caption = reelCaption,
                    hashtags = reelHashtags,
                    handoffChain = "Scout (Script) → Kora (10s Video)"
                )
                prependPosts(appCtx, listOf(scriptPost))
                _sharedPanel.value = AgentScreenShare(
                    agentId = ZoyaAgentRoster.SCOUT.id,
                    agentName = ZoyaAgentRoster.SCOUT.name,
                    agentRole = "${ZoyaAgentRoster.SCOUT.department} • 10s Script",
                    title = "10s Script Ready • $reelTitle",
                    subtitle = "Tap '10s Video' on Board or ask Kora to render from this script!",
                    accentHex = ZoyaAgentRoster.SCOUT.accentHex,
                    highlights = listOf(parsedScript, reelEditNotes),
                    shareText = "$reelTitle\n\n$parsedScript\n\n$reelHashtags"
                )
                scoutScriptNote = "10s Script Saved: $parsedScript"
            }
        }

        // If Kora is asked to produce a 10s AI Reel / video, follow the EXACT written script (Scout's or Boss's) + real voiceover!
        var koraEngineNote: String? = null
        val isVideoRequest = lowerPrompt.contains("video") || lowerPrompt.contains("reel") ||
            lowerPrompt.contains("short") || lowerPrompt.contains("clip") || lowerPrompt.contains("movie") ||
            lowerPrompt.contains("ভিডিও") || lowerPrompt.contains("রিল") || lowerPrompt.contains("ক্লিপ") ||
            lowerPrompt.contains("অ্যানিমেট") || lowerPrompt.contains("animate") || lowerPrompt.contains("বানা") || lowerPrompt.contains("মেক")
        if (agent.id == ZoyaAgentRoster.KORA.id && isVideoRequest) {
            val videoAssetId = "kora_${System.currentTimeMillis()}"
            val referencesSavedScript = lowerPrompt.contains("এই স্ক্রিপ্ট") || lowerPrompt.contains("ওই স্ক্রিপ্ট") ||
                lowerPrompt.contains("যে স্ক্রিপ্ট") || lowerPrompt.contains("একজনের") ||
                lowerPrompt.contains("ei script") || lowerPrompt.contains("oi script") ||
                lowerPrompt.contains("written script") || lowerPrompt.contains("same script") ||
                lowerPrompt.contains("that script") || lowerPrompt.contains("from script") ||
                lowerPrompt.contains("স্ক্রিপ্টে") || lowerPrompt.contains("script")

            val candidateSavedScript = lastWrittenReelScript.ifBlank {
                _dailyPosts.value.firstOrNull()?.script?.trim().orEmpty()
            }

            // Detect if Boss pasted a new custom script directly vs referencing Scout's/saved script
            val strippedCommandPrefix = userPrompt
                .replace(Regex("^(kora|aruhi|scout|এই স্ক্রিপ্টে|ওই স্ক্রিপ্ট দিয়ে|এই স্ক্রিপ্ট দিয়ে|ভিডিও বানাও|রিল বানাও|মেক করো|create video|make video)[:\\-–,\\s]*", RegexOption.IGNORE_CASE), "")
                .trim()
            val hasInlineCustomScript = strippedCommandPrefix.split(Regex("\\s+")).size >= 7 &&
                !lowerPrompt.contains("ওই স্ক্রিপ্ট") && !lowerPrompt.contains("একজনের") &&
                !lowerPrompt.contains("saved script") && !lowerPrompt.contains("same script")

            val resolvedScriptToSpeak: String = when {
                referencesSavedScript && candidateSavedScript.isNotBlank() && !hasInlineCustomScript -> candidateSavedScript
                hasInlineCustomScript -> {
                    // Preserve Boss's exact script/topic as a crisp 10s voiceover
                    val condensed = callGemini(
                        apiKey = apiKey,
                        systemPrompt = "Convert the Boss's Reel idea/script below into ONE exact 10-second spoken voiceover (18-26 punchy words in the same language, Sheru Bhai / Koraadi style comedy energy). Return ONLY the spoken lines, no labels or markdown.",
                        userPrompt = strippedCommandPrefix,
                        maxTokens = 140
                    )?.trim()?.takeIf { it.isNotBlank() } ?: strippedCommandPrefix.take(180)
                    saveLastReelScript(appCtx, strippedCommandPrefix.take(36), condensed)
                    condensed
                }
                candidateSavedScript.isNotBlank() -> candidateSavedScript
                else -> {
                    val auto10s = callGemini(
                        apiKey = apiKey,
                        systemPrompt = "Write ONE hilarious 10-second Sheru Bhai & Koraadi style spoken voiceover (18-26 punchy words) matching: ${userPrompt.trim()}. Return ONLY the spoken voiceover lines.",
                        userPrompt = userPrompt.trim(),
                        maxTokens = 140
                    )?.trim()?.takeIf { it.isNotBlank() } ?: "শেরু ভাই কয়: টাকা দিয়ে কী হবে? কোরায়াডি হাসি দিলেই রিলস ভাইরাল!"
                    saveLastReelScript(appCtx, userPrompt.take(36), auto10s)
                    auto10s
                }
            }

            val resolvedTitle = lastWrittenReelTitle.ifBlank { userPrompt.take(40) }
            val plannedScenes = buildScenesFromWrittenScript(apiKey, resolvedTitle, resolvedScriptToSpeak)
            val exactVideoPrompt = buildSheruVideoPromptFromScript(resolvedTitle, resolvedScriptToSpeak)

            val veoRes = ZoyaAgentModelEngine.requestVeoFastVideoGeneration(
                context = appCtx,
                apiKey = apiKey,
                assetId = videoAssetId,
                videoPrompt = exactVideoPrompt,
                sceneSpecs = plannedScenes,
                spokenScript = resolvedScriptToSpeak,
                targetSeconds = 10,
                voiceName = if (lowerPrompt.contains("girl") || lowerPrompt.contains("female") || lowerPrompt.contains("মেয়ে")) "Aoede" else "Fenrir",
                titleBadge = "SHERU REELS",
                onProgress = { progressLabel ->
                    trackedTask = trackedTask.copy(output = progressLabel)
                    upsertTrackedTask(appCtx, trackedTask)
                }
            )
            recordActiveModel(agent.id, veoRes.modelUsed, if (veoRes.isRealVideoFile) null else veoRes.statusNote)
            recordMediaAsset(
                appCtx,
                StudioMediaAsset(
                    id = videoAssetId,
                    mediaType = "VIDEO",
                    title = resolvedTitle.take(42).ifBlank { "10s Sheru Reel" },
                    creatorAgentId = agent.id,
                    creatorAgentName = agent.name,
                    department = agent.department,
                    modelUsed = veoRes.modelUsed,
                    filePath = veoRes.filePath,
                    isRealAiGenerated = veoRes.isRealVideoFile,
                    statusNote = veoRes.statusNote,
                    caption = resolvedScriptToSpeak.take(180)
                )
            )
            if (veoRes.isRealVideoFile && !veoRes.filePath.isNullOrBlank()) {
                _sharedPanel.value = AgentScreenShare(
                    agentId = agent.id,
                    agentName = agent.name,
                    agentRole = "${agent.department} • ${veoRes.modelUsed}",
                    title = "10s Voiced Reel MP4 Ready • ${resolvedTitle.take(30)}",
                    subtitle = veoRes.statusNote,
                    accentHex = agent.accentHex,
                    videoPath = veoRes.filePath,
                    highlights = listOf(
                        "Engine: ${veoRes.modelUsed}",
                        "Exact Script: $resolvedScriptToSpeak",
                        veoRes.statusNote
                    ),
                    shareText = "$resolvedScriptToSpeak\n\n#sherubhai #koraadi #10sreels"
                )
            }
            koraEngineNote = "Model: ${veoRes.modelUsed} • ${veoRes.statusNote}\nExact Script Used: $resolvedScriptToSpeak"
        }

        val modelProvenanceNote = buildString {
            if (!scoutScriptNote.isNullOrBlank()) {
                append(scoutScriptNote)
            }
            if (!mimiEngineLabel.isNullOrBlank()) {
                if (isNotEmpty()) append("\n")
                append("Engine: $mimiEngineLabel")
                if (!mimiFallbackNote.isNullOrBlank()) append(" (Error: $mimiFallbackNote)")
            }
            if (!koraEngineNote.isNullOrBlank()) {
                if (isNotEmpty()) append("\n")
                append(koraEngineNote)
            }
        }

        // Fast path: stream audio directly from pre-warmed Gemini Live API (zero text -> TTS delay!)
        // CEO-first rule: if Boss did not call a specialist by name, Aruhi (CEO) speaks and reports the specialist's work!
        val directMsgId = UUID.randomUUID().toString()
        val liveInstruction = buildString {
            if (replyAsCeo && agent.id != ZoyaAgentRoster.ARUHI.id) {
                append("You are Aruhi (আরুহি), CEO & Main Manager speaking directly to Boss. ")
                append("Your specialist ${agent.name} (${agent.department}) just executed this task silently in the background. ")
                append("Report the exact real outcome to Boss in 1-2 crisp executive sentences as Aruhi. ")
            } else {
                append("You are ${agent.name} (${agent.department}). ")
                append(agent.specialtyPrompt)
            }
            append(" Studio Context: $studioBrief. ")
            append(privateMemory)
            append(" STRICT REAL-TIME RULES: Answer ONLY using real executed results & live data below. ")
            append("NO demo filler, NO generic greetings, NO canned banter. ")
            append("Follow Boss's exact instructions verbatim — never substitute your own unrelated idea. ")
            append("If an image/video generation failed or an app is NOT CONNECTED, state the exact reason honestly in 1-2 crisp sentences. ")
            if (modelProvenanceNote.isNotBlank()) {
                append("\nREAL MODEL EXECUTION STATUS:\n$modelProvenanceNote\n")
            }
            if (liveContext.isNotBlank()) {
                append("\nREAL LIVE APP DATA:\n$liveContext\n")
            }
            append("Language rule: ${lang.promptInstruction}")
        }
        val liveTurn = AgentLiveFastAudioEngine.streamReplyDirectly(
            context = appCtx,
            apiKey = apiKey,
            agent = responderAgent,
            lang = lang,
            systemInstruction = liveInstruction,
            userPrompt = userPrompt,
            recentContext = recentHistory,
            speakAudio = _speakerEnabled.value,
            onStarted = {
                if (!_userIsSpeaking.value) setSpeakerAndListeners(responderAgent.id)
            },
            onTranscriptUpdate = { partial ->
                if (!_userIsSpeaking.value && partial.isNotBlank()) {
                    upsertStreamingMessage(appCtx, directMsgId, responderAgent, partial)
                }
            }
        )
        if (_userIsSpeaking.value) return
        if (liveTurn != null && (liveTurn.playedAudio || liveTurn.transcript.isNotBlank())) {
            val spokenText = liveTurn.transcript.ifBlank {
                if (replyAsCeo && agent.id != ZoyaAgentRoster.ARUHI.id) {
                    "Done Boss — ${agent.name} (${agent.department}) কাজটি কমপ্লিট করেছে।"
                } else {
                    "Done Boss — ${agent.name} completed the update."
                }
            }
            upsertStreamingMessage(appCtx, directMsgId, responderAgent, spokenText)
            val fullOutput = listOf(spokenText, modelProvenanceNote, liveContext)
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
            trackedTask = trackedTask.copy(
                status = AgentTaskStatus.COMPLETED,
                completed = true,
                thumbnailPath = generatedPngPath,
                output = fullOutput
            )
            upsertTrackedTask(appCtx, trackedTask)
            recordAgentMemory(appCtx, agent, "${userPrompt.take(45)} -> ${spokenText.take(90)}", "COMPLETED")

            if (responderAgent.id == ZoyaAgentRoster.ARUHI.id && (lowerPrompt.contains("plan") || lowerPrompt.contains("প্ল্যান") || lowerPrompt.contains("সিদ্ধান্ত") || lowerPrompt.contains("অবস্থা") || lowerPrompt.contains("status") || lowerPrompt.contains("report"))) {
                pinDecision(
                    context = appCtx,
                    title = "Aruhi Report • ${userPrompt.take(40)}",
                    details = spokenText,
                    decidedBy = "Aruhi (CEO)",
                    assignedTo = if (agent.id == ZoyaAgentRoster.ARUHI.id) "Team" else agent.name
                )
            }
            if (agent.id == ZoyaAgentRoster.BABLU.id) _babluConnected.value = true
            _inMeetingAgentIds.value = _inMeetingAgentIds.value + setOf(agent.id, responderAgent.id)
            _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
                other.id to if (other.id == agent.id || other.id == responderAgent.id) AgentWorkStatus.DONE else AgentWorkStatus.LISTENING
            }
            _activeSpeakerId.value = null
            _lastReplyCompletedMs.value = System.currentTimeMillis()
            return
        }

        // Fallback path only if direct Live API WebSocket is unreachable
        val sysPrompt = buildString {
            if (replyAsCeo && agent.id != ZoyaAgentRoster.ARUHI.id) {
                appendLine("You are Aruhi (CEO & Main Manager) reporting ${agent.name}'s (${agent.department}) completed work directly to Boss.")
                appendLine("Specialist context: ${agent.specialtyPrompt}")
            } else {
                appendLine(agent.specialtyPrompt)
            }
            appendLine(privateMemory)
            appendLine("Be sharp, respectful, and stay strictly inside ${agent.department}. Never invent fake metrics, fake counts, or fake sent emails.")
            if (modelProvenanceNote.isNotBlank()) {
                appendLine("REAL MODEL EXECUTION STATUS:")
                appendLine(modelProvenanceNote)
            }
            if (liveContext.isNotBlank()) {
                appendLine("REAL LIVE APP DATA:")
                appendLine(liveContext)
            }
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid raw JSON (no markdown fences):")
            appendLine("""{"title":"short task title","platform":"${agent.department}","thumbnailHeadline":"optional 3-5 bold words if graphic needed","summary":"1-2 natural executive spoken sentences","output":"full actionable deliverable"}""")
        }

        val raw = callGemini(apiKey, sysPrompt, userPrompt, maxTokens = 900, preferredAgent = responderAgent)
        if (_userIsSpeaking.value) return
        if (raw.isNullOrBlank()) {
            val detail = (AgentLiveFastAudioEngine.lastError ?: lastGeminiError)?.take(110) ?: "Gemini API unreachable"
            trackedTask = trackedTask.copy(
                status = AgentTaskStatus.FAILED,
                completed = false,
                failureReason = detail,
                output = "Task failed under ${agent.department}: $detail"
            )
            upsertTrackedTask(appCtx, trackedTask)
            recordAgentMemory(appCtx, agent, "Failed: $detail", "FAILED")
            reportFailureViaAruhi(appCtx, lang, agent, detail)
            return
        }

        val parsed = extractJsonObject(raw)
        val title = parsed?.optStringOrNull("title") ?: "${agent.department} Update"
        val platform = parsed?.optStringOrNull("platform") ?: agent.department
        val summary = parsed?.optStringOrNull("summary") ?: raw.take(180)
        val output = parsed?.optStringOrNull("output") ?: raw
        val thumbHeadline = parsed?.optStringOrNull("thumbnailHeadline")

        val generatedThumb = generatedPngPath

        val fullFallbackOutput = listOf(output, modelProvenanceNote)
            .filter { it.isNotBlank() }
            .joinToString("\n\n")

        trackedTask = trackedTask.copy(
            status = AgentTaskStatus.COMPLETED,
            completed = true,
            title = title,
            platform = platform,
            output = fullFallbackOutput,
            handoffTo = if (agent.id == "mimi") "Kora" else if (agent.id == "kora") "Finn" else if (agent.id == "scout") "Aruhi" else null,
            thumbnailPath = generatedThumb
        )
        upsertTrackedTask(appCtx, trackedTask)
        recordAgentMemory(appCtx, agent, "$title: ${summary.take(90)}", "COMPLETED")

        if (agent.id == "mimi" && generatedThumb != null) {
            _sharedPanel.value = AgentScreenShare(
                agentId = agent.id,
                agentName = agent.name,
                agentRole = agent.department,
                title = "Graphic Shared with Kora",
                subtitle = thumbHeadline ?: title,
                accentHex = agent.accentHex,
                thumbnailPath = generatedThumb,
                highlights = listOf("1280×720 PNG created locally", "Ready for Kora (Video Production)"),
                shareText = "$title\n\n$output"
            )
        } else if (agent.id == "bablu") {
            _babluConnected.value = true
            _sharedPanel.value = AgentScreenShare(
                agentId = agent.id,
                agentName = agent.name,
                agentRole = agent.department,
                title = title,
                subtitle = "Business & Brand Deals",
                accentHex = agent.accentHex,
                highlights = output.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(4),
                shareText = output
            )
        }
        setSpeakerAndListeners(responderAgent.id)
        appendMessage(appCtx, AgentMeetingMessage(speakerId = responderAgent.id, speakerName = responderAgent.name, text = summary))
        speakLineAndWait(appCtx, responderAgent, summary)
        _agentStatuses.value = ZoyaAgentRoster.all.associate { other ->
            other.id to if (other.id == agent.id || other.id == responderAgent.id) AgentWorkStatus.DONE else AgentWorkStatus.LISTENING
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
        val leadAgent = ZoyaAgentRoster.ARUHI
        if (executeDirectFacebookPublishIfRequested(appCtx, apiKey, lang, workerAgent = ZoyaAgentRoster.FINN, spokenByAgent = leadAgent, userPrompt = userPrompt)) {
            return
        }
        val liveContext = gatherLivePlatformContext(appCtx, leadAgent, userPrompt)
        val studioBrief = buildStudioContextBrief(appCtx)
        val privateMemory = buildAgentPrivateMemoryPrompt(leadAgent.id)
        val recentHistory = _messages.value.takeLast(6).map { it.speakerName to it.text }

        var aruhiTask = createTrackedTask(
            agent = leadAgent,
            delegatedBy = "Boss",
            status = AgentTaskStatus.IN_PROGRESS,
            title = "CEO Coordination • ${userPrompt.take(36)}",
            platform = leadAgent.department,
            output = "Coordinating across departments...",
            handoffFrom = "Boss"
        )
        upsertTrackedTask(appCtx, aruhiTask)

        // Fast path: Aruhi (CEO & Main Manager) replies IMMEDIATELY with consolidated executive briefing
        val directMsgId = UUID.randomUUID().toString()
        val fastTeamInstruction = buildString {
            append("You are Aruhi (আরুহি), CEO & Main Manager coordinating Scout (Research), Mimi (Creative Design), Kora (Video Production), Finn (Marketing & Publishing), and Bablu (Business & Communication). ")
            append("Address the user warmly as 'Boss'. Studio Context: $studioBrief. $privateMemory ")
            append("Deliver a sharp, intelligent executive response in 2 concise natural sentences covering progress, approvals, or failures. ")
            append("CRITICAL HONESTY RULE: Quote ONLY real counts and real status from Studio Context or REAL LIVE APP DATA; never invent fake videos, fake analytics, fake sent emails, or fake posts. ")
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
            val spokenText = liveTurn.transcript.ifBlank { "Got it Boss! Ami ar team ekhon-e kaj shuru korchi!" }
            upsertStreamingMessage(appCtx, directMsgId, leadAgent, spokenText)
            upsertTrackedTask(
                appCtx,
                aruhiTask.copy(
                    status = AgentTaskStatus.COMPLETED,
                    completed = true,
                    title = "Aruhi • Executive Update",
                    output = spokenText
                )
            )
            recordAgentMemory(appCtx, leadAgent, spokenText.take(100), "COMPLETED")
            pinDecision(
                context = appCtx,
                title = "CEO Briefing • ${userPrompt.take(40)}",
                details = spokenText,
                decidedBy = "Aruhi (CEO)",
                assignedTo = "Team"
            )
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.DONE }
            _activeSpeakerId.value = null
            _lastReplyCompletedMs.value = System.currentTimeMillis()
            return
        }

        // Fallback path only if direct Live API WebSocket is unreachable
        val sysPrompt = buildString {
            appendLine("You are Aruhi (CEO & Main Manager) coordinating a strict 6-department creator team where everyone listens while Boss speaks:")
            appendLine("- scout (Research Specialist): exclusively trending research, competitor analysis, audience insights, market research & content ideas.")
            appendLine("- mimi (Creative Design Specialist): thumbnails, banners, posters, logos, promotional graphics & brand identity.")
            appendLine("- kora (Video Production Specialist): AI video generation, scripts-to-video, scenes, video editing, voiceovers, subtitles & exports.")
            appendLine("- finn (Marketing & Social Media Publishing Specialist): FB, IG, TikTok & YouTube marketing, captions, hashtags, scheduling, publishing & engagement.")
            appendLine("- bablu (Business & Communication Specialist): Gmail & WhatsApp business, sponsorship research, brand deals, proposal drafts & client follow-ups.")
            appendLine("Never invent fake metrics, fake sent emails, or fake posts. Studio Context: $studioBrief.")
            if (liveContext.isNotBlank()) {
                appendLine("REAL LIVE APP DATA:\n$liveContext")
            }
            appendLine("Language rule: ${lang.promptInstruction}")
            appendLine("Return ONLY valid raw JSON (no markdown fences):")
            appendLine(
                """{"aruhiApproval":"1 short CEO coordination line","thumbnailHeadline":"optional 3-5 bold words","agents":[""" +
                    """{"id":"scout","title":"...","summary":"max 15-word Research update","output":"research findings"},""" +
                    """{"id":"mimi","title":"...","summary":"max 15-word Creative Design update","output":"graphic concept"},""" +
                    """{"id":"kora","title":"...","summary":"max 15-word Video Production update","output":"script & edit specs"},""" +
                    """{"id":"finn","title":"...","summary":"max 15-word Marketing update","output":"FB/IG/TikTok/YT plan"},""" +
                    """{"id":"bablu","title":"...","summary":"max 15-word Business & Comms update","output":"Gmail/WA/sponsor note"}]}"""
            )
        }

        val raw = callGemini(apiKey, sysPrompt, userPrompt, maxTokens = 1600)
        if (_userIsSpeaking.value) return
        if (raw.isNullOrBlank()) {
            val detail = (AgentLiveFastAudioEngine.lastError ?: lastGeminiError)?.take(120) ?: "Gemini unreachable"
            upsertTrackedTask(
                appCtx,
                aruhiTask.copy(
                    status = AgentTaskStatus.FAILED,
                    completed = false,
                    failureReason = detail,
                    output = "Coordination failed: $detail"
                )
            )
            recordAgentMemory(appCtx, leadAgent, "Coordination failed: $detail", "FAILED")
            reportFailureViaAruhi(appCtx, lang, leadAgent, detail)
            return
        }

        val root = extractJsonObject(raw)
        val aruhiApproval = root?.optStringOrNull("aruhiApproval")
            ?: "Boss, 6-department workflow plan approve kore prottek specialist-ke assign korchi!"
        upsertTrackedTask(
            appCtx,
            aruhiTask.copy(
                status = AgentTaskStatus.APPROVED,
                completed = true,
                title = "Aruhi Approved Plan",
                output = aruhiApproval
            )
        )
        recordAgentMemory(appCtx, leadAgent, "Approved plan: ${aruhiApproval.take(90)}", "APPROVED")
        setSpeakerAndListeners(leadAgent.id)
        appendMessage(appCtx, AgentMeetingMessage(speakerId = leadAgent.id, speakerName = leadAgent.name, text = aruhiApproval))
        speakLineAndWait(appCtx, leadAgent, aruhiApproval)

        val sharedThumbHeadline = root?.optStringOrNull("thumbnailHeadline")
        val sharedThumbPath: String? = null

        val agentArray = runCatching { root?.get("agents")?.jsonArray }.getOrNull()
        if (agentArray != null && agentArray.isNotEmpty()) {
            for (elem in agentArray) {
                if (_userIsSpeaking.value) return
                val obj = runCatching { elem.jsonObject }.getOrNull() ?: continue
                val id = obj.optStringOrNull("id")?.lowercase().orEmpty()
                val profile = ZoyaAgentRoster.byId(id) ?: continue
                val title = obj.optStringOrNull("title") ?: "${profile.department} Task"
                val summary = obj.optStringOrNull("summary") ?: "Ready on the board!"
                val output = obj.optStringOrNull("output") ?: summary

                val (fromAgent, toAgent) = when (profile.id) {
                    "scout" -> "Boss" to "Aruhi"
                    "mimi" -> "Aruhi" to "Kora"
                    "kora" -> "Mimi" to "Finn"
                    "finn" -> "Kora" to "Bablu"
                    "bablu" -> "Finn" to "Aruhi"
                    else -> "Boss" to null
                }

                val task = createTrackedTask(
                    agent = profile,
                    delegatedBy = "Aruhi (CEO)",
                    status = if (toAgent != null && toAgent != "Aruhi") AgentTaskStatus.HANDED_OFF else AgentTaskStatus.COMPLETED,
                    title = title,
                    platform = profile.department,
                    output = output,
                    handoffFrom = fromAgent,
                    handoffTo = toAgent,
                    thumbnailPath = if (profile.id == "mimi" || profile.id == "kora") sharedThumbPath else null
                )
                upsertTrackedTask(appCtx, task)
                recordAgentMemory(appCtx, profile, "$title: ${summary.take(90)}", task.status.name)

                if (profile.id == "mimi" && sharedThumbPath != null) {
                    _sharedPanel.value = AgentScreenShare(
                        agentId = profile.id,
                        agentName = profile.name,
                        agentRole = profile.department,
                        title = "Creative Design Shared with Kora",
                        subtitle = sharedThumbHeadline ?: title,
                        accentHex = profile.accentHex,
                        thumbnailPath = sharedThumbPath,
                        highlights = listOf("1280×720 PNG saved locally", "Passed to Kora (Video Production)")
                    )
                } else if (profile.id == "bablu") {
                    _babluConnected.value = true
                }

                // Quiet background execution by specialists — only CEO Aruhi speaks directly to Boss
                setAgentStatus(profile.id, AgentWorkStatus.DONE)
            }
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.DONE }
        } else {
            val cleanReply = raw.trim().take(280)
            val fallbackTask = createTrackedTask(
                agent = ZoyaAgentRoster.SCOUT,
                delegatedBy = "Aruhi (CEO)",
                status = AgentTaskStatus.COMPLETED,
                title = "Research & Content Brief",
                platform = ZoyaAgentRoster.SCOUT.department,
                output = raw.trim(),
                handoffFrom = "Aruhi",
                handoffTo = "Mimi"
            )
            upsertTrackedTask(appCtx, fallbackTask)
            recordAgentMemory(appCtx, ZoyaAgentRoster.SCOUT, cleanReply.take(90), "COMPLETED")
            setSpeakerAndListeners(leadAgent.id)
            appendMessage(appCtx, AgentMeetingMessage(speakerId = leadAgent.id, speakerName = leadAgent.name, text = cleanReply))
            speakLineAndWait(appCtx, leadAgent, cleanReply)
            _agentStatuses.value = ZoyaAgentRoster.all.associate { it.id to AgentWorkStatus.DONE }
        }

        _activeSpeakerId.value = null
        if (!_userIsSpeaking.value) _lastReplyCompletedMs.value = System.currentTimeMillis()
    }

    private suspend fun callGemini(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int,
        preferredAgent: ZoyaAgentProfile? = null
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

        if (preferredAgent == null && endpoints.firstOrNull() == "live_ws") {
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
            if (preferredAgent != null) {
                // Skip non-text generateContent endpoints for image/video-only models
                val agentTextCandidates = (listOf(preferredAgent.primaryModelId) + preferredAgent.fallbackModelIds)
                    .filterNot {
                        it.startsWith("veo-") ||
                            it.startsWith("agnes-") ||
                            it.startsWith("@cf/") ||
                            it.startsWith("flux-") ||
                            it.contains("-image") ||
                            it.contains("banana")
                    }
                for (m in agentTextCandidates) {
                    if (m !in this) add(m)
                }
            }
            if (cachedEndpointKey == apiKey && cachedRestModelId.isNotBlank() && cachedRestModelId in baseModels && cachedRestModelId !in this) {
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
                        if (preferredAgent != null &&
                            preferredAgent.id != ZoyaAgentRoster.MIMI.id &&
                            preferredAgent.id != ZoyaAgentRoster.KORA.id
                        ) {
                            val usedPrimary = modelId == preferredAgent.primaryModelId
                            val label = if (usedPrimary) preferredAgent.primaryModelLabel else "$modelId (Fallback)"
                            val note = if (usedPrimary) null else "${preferredAgent.primaryModelLabel} unavailable — routed via $modelId"
                            recordActiveModel(preferredAgent.id, label, note)
                        }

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

    private suspend fun buildScenesFromWrittenScript(
        apiKey: String,
        title: String,
        spokenScript: String
    ): List<Pair<String, String>> {
        if (apiKey.isNotBlank()) {
            val sceneSys = """
                Convert this EXACT 10-second spoken Reels script into a 3-scene vertical 9:16 3D Pixar-cartoon storyboard (Sheru Bhai & Koraadi comedy aesthetic: stylized 3D animated lion in royal suit/sunglasses & funny expressive 3D cartoon companion).
                Every scene must strictly illustrate the exact actions/words of this script.
                Return ONLY JSON: {"scenes":[{"prompt":"vivid English 3D animation frame prompt","caption":"short 3-5 word subtitle"}]}. Strictly 3 scenes.
            """.trimIndent()
            val raw = callGemini(apiKey, sceneSys, "Title: $title\nScript: $spokenScript", maxTokens = 450)
            val arr = raw?.let { extractJsonObject(it) }?.let { runCatching { it["scenes"]?.jsonArray }.getOrNull() }
            val parsed = arr?.mapNotNull { el ->
                val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                val p = o.optStringOrNull("prompt") ?: return@mapNotNull null
                val c = o.optStringOrNull("caption") ?: ""
                p to c
            }?.take(3).orEmpty()
            if (parsed.size >= 2) return parsed
        }
        return listOf(
            "Vertical 9:16 3D Pixar-style animated cartoon lion wearing royal coat & gold chain (Sheru Bhai style) + comical 3D sidekick, opening hook for: $spokenScript" to "0-3s • Sheru Bhai Hook",
            "Vertical 9:16 expressive 3D animated cartoon lion & Koraadi funny reaction scene matching dialogue: $spokenScript" to "3-7s • Comedy Beat",
            "Vertical 9:16 hilarious 3D animated finale twist pose, vibrant rim lighting, TikTok Reels viral frame for: $spokenScript" to "7-10s • Viral Twist"
        )
    }

    private fun buildSheruVideoPromptFromScript(title: String, spokenScript: String): String {
        return "Vertical 9:16 10-second Pixar-style 3D animated cartoon comedy Reel (Sheru Bhai royal lion & Koraadi parody vibe). Title: $title. Strictly animate this exact story/script beat-by-beat: $spokenScript"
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

    private fun createTrackedTask(
        agent: ZoyaAgentProfile,
        delegatedBy: String? = "Aruhi",
        status: AgentTaskStatus = AgentTaskStatus.QUEUED,
        title: String,
        platform: String = agent.department,
        output: String,
        failureReason: String? = null,
        handoffFrom: String? = null,
        handoffTo: String? = null,
        thumbnailPath: String? = null
    ): AgentTaskItem = AgentTaskItem(
        agentId = agent.id,
        department = agent.department,
        ownerId = agent.id,
        ownerName = agent.name,
        delegatedBy = delegatedBy,
        status = status,
        title = title,
        platform = platform,
        output = output,
        failureReason = failureReason,
        handoffFrom = handoffFrom,
        handoffTo = handoffTo,
        thumbnailPath = thumbnailPath,
        completed = status == AgentTaskStatus.COMPLETED || status == AgentTaskStatus.HANDED_OFF || status == AgentTaskStatus.APPROVED
    )

    private fun upsertTrackedTask(appCtx: Context, task: AgentTaskItem) {
        val current = _tasks.value
        val existingIdx = current.indexOfFirst { it.id == task.id }
        val updated = if (existingIdx >= 0) {
            current.toMutableList().apply { set(existingIdx, task) }
        } else {
            (listOf(task) + current).take(MAX_TASKS)
        }
        _tasks.value = updated
        rebuildCurrentTasksByAgent()
        persistTasks(appCtx, updated)
    }

    private fun rebuildCurrentTasksByAgent() {
        val latest = mutableMapOf<String, AgentTaskItem>()
        for (agent in ZoyaAgentRoster.all) {
            val match = _tasks.value.firstOrNull { it.ownerId == agent.id || it.agentId == agent.id }
            if (match != null) latest[agent.id] = match
        }
        _currentTasksByAgent.value = latest
    }

    private fun recordAgentMemory(appCtx: Context, agent: ZoyaAgentProfile, summary: String, status: String) {
        val entry = AgentMemoryEntry(
            agentId = agent.id,
            department = agent.department,
            summary = summary.take(220),
            status = status
        )
        val currentMap = _agentMemories.value.toMutableMap()
        val agentList = (listOf(entry) + (currentMap[agent.id].orEmpty())).take(MAX_MEMORIES_PER_AGENT)
        currentMap[agent.id] = agentList
        _agentMemories.value = currentMap
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_AGENT_MEMORIES_JSON, json.encodeToString(currentMap)).apply()
    }

    private fun recordActiveModel(agentId: String, modelLabel: String, note: String? = null) {
        _activeModelByAgent.value = _activeModelByAgent.value.toMutableMap().apply {
            put(agentId, modelLabel)
        }
        _modelNotesByAgent.value = _modelNotesByAgent.value.toMutableMap().apply {
            if (note.isNullOrBlank()) remove(agentId) else put(agentId, note)
        }
    }

    private fun buildAgentPrivateMemoryPrompt(agentId: String): String {
        val entries = _agentMemories.value[agentId].orEmpty().take(5)
        if (entries.isEmpty()) return ""
        return "YOUR SEPARATE DEPARTMENT MEMORY:\n" +
            entries.joinToString("\n") { "- [${it.status}] ${it.summary}" } + "\n"
    }

    private fun prependTasks(appCtx: Context, newItems: List<AgentTaskItem>) {
        val normalized = newItems.map { item ->
            val owner = ZoyaAgentRoster.byId(item.ownerId.ifBlank { item.agentId })
            item.copy(
                department = item.department.ifBlank { owner?.department ?: "" },
                ownerId = item.ownerId.ifBlank { item.agentId },
                ownerName = item.ownerName.ifBlank { owner?.name ?: item.agentId }
            )
        }
        val updated = (normalized + _tasks.value).take(MAX_TASKS)
        _tasks.value = updated
        rebuildCurrentTasksByAgent()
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

    private fun persistDecisions(appCtx: Context, list: List<MeetingDecisionItem>) {
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_DECISIONS_JSON, json.encodeToString(list)).apply()
    }
}
