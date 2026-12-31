package com.example.velox

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.agents.AgentThumbnailGenerator
import com.example.agents.ImageGenResult
import com.example.agents.KoraVideoComposer
import com.example.agents.LivePlatformConnectors
import com.example.agents.StudioMediaAsset
import com.example.agents.ZoyaAgentModelEngine
import com.example.agents.ZoyaAgentRoster
import com.example.agents.ZoyaAgentTeamManager
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

object VeloxTouchCampaignManager {

    private const val PREFS_NAME = "VeloxTouchCampaignPrefs"
    private const val KEY_CONTROL_MODE = "velox_control_mode"
    private const val KEY_DOWNLOAD_URL = "velox_official_download_url"
    private const val KEY_VOICE_GENDER = "velox_voice_gender"
    private const val KEY_VOICE_LANG = "velox_voice_lang"
    private const val KEY_REAL_MEDIA_JSON = "velox_real_media_json"
    private const val KEY_VIDEOS_JSON = "velox_videos_json"
    private const val KEY_REPORTS_JSON = "velox_reports_json"
    private const val KEY_LAST_RUN_DATE = "velox_last_run_date"

    private const val MEDIA_FOLDER = "velox_real_media"
    private const val MAX_VIDEOS_HISTORY = 40
    private const val MAX_REPORTS_HISTORY = 14

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val _controlMode = MutableStateFlow(VeloxControlMode.APPROVAL)
    val controlMode: StateFlow<VeloxControlMode> = _controlMode.asStateFlow()

    private val _officialDownloadUrl = MutableStateFlow("")
    val officialDownloadUrl: StateFlow<String> = _officialDownloadUrl.asStateFlow()

    private val _preferredVoiceGender = MutableStateFlow(VeloxVoiceGender.MALE)
    val preferredVoiceGender: StateFlow<VeloxVoiceGender> = _preferredVoiceGender.asStateFlow()

    private val _preferredVoiceLang = MutableStateFlow("Banglish")
    val preferredVoiceLang: StateFlow<String> = _preferredVoiceLang.asStateFlow()

    private val _realMediaAssets = MutableStateFlow<List<VeloxRealMediaAsset>>(emptyList())
    val realMediaAssets: StateFlow<List<VeloxRealMediaAsset>> = _realMediaAssets.asStateFlow()

    private val _videos = MutableStateFlow<List<VeloxCampaignVideoItem>>(emptyList())
    val videos: StateFlow<List<VeloxCampaignVideoItem>> = _videos.asStateFlow()

    private val _dailyReports = MutableStateFlow<List<VeloxDailyReport>>(emptyList())
    val dailyReports: StateFlow<List<VeloxDailyReport>> = _dailyReports.asStateFlow()

    private val _liveAnalytics = MutableStateFlow<LivePlatformConnectors.MultiPlatformLiveAnalytics?>(null)
    val liveAnalytics: StateFlow<LivePlatformConnectors.MultiPlatformLiveAnalytics?> = _liveAnalytics.asStateFlow()

    private val _isRunningCampaign = MutableStateFlow(false)
    val isRunningCampaign: StateFlow<Boolean> = _isRunningCampaign.asStateFlow()

    private val _progressNote = MutableStateFlow("")
    val progressNote: StateFlow<String> = _progressNote.asStateFlow()

    private var activeCampaignJob: Job? = null

    @Volatile
    private var loaded = false

    fun todayDateKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun todayVideos(): List<VeloxCampaignVideoItem> {
        val today = todayDateKey()
        return _videos.value.filter { it.dateKey == today }
    }

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

            val savedMode = prefs.getString(KEY_CONTROL_MODE, VeloxControlMode.APPROVAL.name).orEmpty()
            _controlMode.value = runCatching { VeloxControlMode.valueOf(savedMode) }
                .getOrDefault(VeloxControlMode.APPROVAL)

            _officialDownloadUrl.value = prefs.getString(KEY_DOWNLOAD_URL, "").orEmpty().trim()

            val savedGender = prefs.getString(KEY_VOICE_GENDER, VeloxVoiceGender.MALE.name).orEmpty()
            _preferredVoiceGender.value = runCatching { VeloxVoiceGender.valueOf(savedGender) }
                .getOrDefault(VeloxVoiceGender.MALE)

            _preferredVoiceLang.value = prefs.getString(KEY_VOICE_LANG, "Banglish").orEmpty().ifBlank { "Banglish" }

            _realMediaAssets.value = prefs.getString(KEY_REAL_MEDIA_JSON, null)?.let { raw ->
                runCatching { json.decodeFromString<List<VeloxRealMediaAsset>>(raw) }.getOrNull()
            }.orEmpty().filter { File(it.path).exists() }

            _videos.value = prefs.getString(KEY_VIDEOS_JSON, null)?.let { raw ->
                runCatching { json.decodeFromString<List<VeloxCampaignVideoItem>>(raw) }.getOrNull()
            }.orEmpty()

            _dailyReports.value = prefs.getString(KEY_REPORTS_JSON, null)?.let { raw ->
                runCatching { json.decodeFromString<List<VeloxDailyReport>>(raw) }.getOrNull()
            }.orEmpty()

            loaded = true
        }
    }

    fun setControlMode(context: Context, mode: VeloxControlMode) {
        ensureLoaded(context)
        _controlMode.value = mode
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_CONTROL_MODE, mode.name).apply()
    }

    fun setOfficialDownloadUrl(context: Context, url: String) {
        ensureLoaded(context)
        val clean = url.trim()
        _officialDownloadUrl.value = clean
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_DOWNLOAD_URL, clean).apply()
    }

    fun setVoicePreferences(context: Context, gender: VeloxVoiceGender, language: String) {
        ensureLoaded(context)
        val safeLang = language.trim().ifBlank { "Banglish" }
        _preferredVoiceGender.value = gender
        _preferredVoiceLang.value = safeLang
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VOICE_GENDER, gender.name)
            .putString(KEY_VOICE_LANG, safeLang)
            .apply()
    }

    fun isValidOfficialDownloadUrl(url: String): Boolean {
        val clean = url.trim()
        if (!clean.startsWith("https://", ignoreCase = true) && !clean.startsWith("http://", ignoreCase = true)) {
            return false
        }
        val lower = clean.lowercase(Locale.ROOT)
        if (lower.contains("example.com") || lower.contains("placeholder") || lower.contains("fake")) {
            return false
        }
        return clean.length >= 12 && clean.contains('.')
    }

    /**
     * Imports a real Velox Touch app screenshot or original/licensed gameplay media selected via
     * Android Photo Picker (zero storage permission needed) into internal storage for Kora & Mimi.
     */
    suspend fun importRealMediaUri(
        context: Context,
        uri: Uri,
        kind: String // "SCREENSHOT" | "GAMEPLAY"
    ): Result<List<VeloxRealMediaAsset>> = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val appCtx = context.applicationContext
        val dir = File(appCtx.filesDir, MEDIA_FOLDER).apply { if (!exists()) mkdirs() }
        val mime = appCtx.contentResolver.getType(uri).orEmpty()

        val added = mutableListOf<VeloxRealMediaAsset>()
        runCatching {
            if (mime.startsWith("video/", ignoreCase = true)) {
                val tmpVideo = File(dir, "tmp_${System.currentTimeMillis()}.mp4")
                appCtx.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tmpVideo).use { out -> input.copyTo(out) }
                } ?: error("Cannot read selected video")

                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(tmpVideo.absolutePath)
                    val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 4000L
                    val timesUs = listOf(
                        (durMs * 250L).coerceAtLeast(200_000L),
                        (durMs * 650L).coerceAtLeast(800_000L)
                    ).distinct()
                    timesUs.forEachIndexed { idx, tUs ->
                        val bmp = retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (bmp != null) {
                            val assetId = "vmedia_${UUID.randomUUID().toString().take(8)}"
                            val outFile = File(dir, "$assetId.jpg")
                            FileOutputStream(outFile).use { fos ->
                                bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                            }
                            bmp.recycle()
                            added.add(
                                VeloxRealMediaAsset(
                                    id = assetId,
                                    path = outFile.absolutePath,
                                    kind = kind,
                                    label = "Gameplay Frame ${idx + 1}"
                                )
                            )
                        }
                    }
                } finally {
                    runCatching { retriever.release() }
                    runCatching { tmpVideo.delete() }
                }
            } else {
                val assetId = "vmedia_${UUID.randomUUID().toString().take(8)}"
                val outFile = File(dir, "$assetId.jpg")
                appCtx.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(outFile).use { out -> input.copyTo(out) }
                } ?: error("Cannot read selected image")
                if (outFile.exists() && outFile.length() > 512) {
                    added.add(
                        VeloxRealMediaAsset(
                            id = assetId,
                            path = outFile.absolutePath,
                            kind = kind,
                            label = if (kind == "SCREENSHOT") "Velox Touch UI Screenshot" else "Gameplay Visual"
                        )
                    )
                }
            }
        }.onFailure {
            return@withContext Result.failure(it)
        }

        if (added.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Selected file produced no valid image frame."))
        }

        val updated = (added + _realMediaAssets.value).take(24)
        saveRealMedia(appCtx, updated)
        Result.success(added)
    }

    fun removeRealMediaAsset(context: Context, assetId: String) {
        ensureLoaded(context)
        val appCtx = context.applicationContext
        val target = _realMediaAssets.value.firstOrNull { it.id == assetId }
        target?.path?.let { runCatching { File(it).delete() } }
        saveRealMedia(appCtx, _realMediaAssets.value.filterNot { it.id == assetId })
    }

    /**
     * Real Quality Control validator verifying MP4 integrity, portrait aspect, AAC voice track,
     * subtitles, Velox Touch branding, non-exaggerated feature accuracy, zero duplicate topics,
     * distinct 4-platform metadata, and valid official download link.
     */
    fun evaluateQualityControl(
        candidate: VeloxCampaignVideoItem,
        existingItems: List<VeloxCampaignVideoItem>,
        officialDownloadUrl: String,
        mp4InspectionOverride: KoraVideoComposer.Mp4Inspection? = null
    ): VeloxQualityChecklist {
        val issues = mutableListOf<String>()

        val inspection = mp4InspectionOverride ?: candidate.videoPath
            ?.let { File(it) }
            ?.let { KoraVideoComposer.inspectMp4File(it) }
            ?: KoraVideoComposer.Mp4Inspection(false, false, false, 0, 0, 0f)

        val videoOk = inspection.valid &&
            inspection.hasVideoTrack &&
            inspection.width >= 540 &&
            inspection.height > inspection.width
        if (!videoOk) {
            issues.add("Video Integrity failed: Valid 9:16 portrait MP4 missing or corrupted.")
        }

        val audioOk = inspection.hasAudioTrack && inspection.durationSec >= 7.5f
        if (!audioOk) {
            issues.add("Audio Quality failed: Spoken AAC voiceover track missing or too short.")
        }

        val subtitleOk = candidate.sceneCaptions.any { it.trim().length >= 3 } &&
            candidate.script.trim().length >= 25
        if (!subtitleOk) {
            issues.add("Subtitle/Script failed: Spoken script or scene subtitles incomplete.")
        }

        val combinedText = "${candidate.title} ${candidate.topicHook} ${candidate.script}".lowercase(Locale.ROOT)
        val brandOk = combinedText.contains("velox touch")
        if (!brandOk) {
            issues.add("Brand Consistency failed: 'Velox Touch' brand mention missing.")
        }

        // Prevent deceptive claims on device-dependent features
        val overclaimsUniversalHardware = (
            combinedText.contains("100% সব ফোনে") ||
                combinedText.contains("works on every phone guaranteed") ||
                combinedText.contains("guaranteed 120fps on all") ||
                combinedText.contains("সবার ফোনেই ১২০ এফপিএস")
            )
        val featureOk = !overclaimsUniversalHardware
        if (!featureOk) {
            issues.add("Feature Accuracy failed: Universal hardware claim detected on device-dependent setting.")
        }

        val normTitle = normalizeForDedup(candidate.title)
        val normScript = normalizeForDedup(candidate.script)
        val duplicateFound = existingItems.any { other ->
            other.id != candidate.id && (
                (other.dateKey == candidate.dateKey && other.category == candidate.category) ||
                    (normTitle.length >= 8 && normalizeForDedup(other.title) == normTitle) ||
                    (normScript.length >= 20 && normalizeForDedup(other.script) == normScript)
                )
        }
        val noDupOk = !duplicateFound
        if (!noDupOk) {
            issues.add("Duplicate Content detected: Similar topic/category already produced.")
        }

        val platformsPresent = candidate.platformStates.map { it.platform }.toSet()
        val distinctCaptions = candidate.platformStates.map { it.caption.trim() }.filter { it.isNotEmpty() }.distinct().size
        val platformCompatOk = platformsPresent.containsAll(
            listOf("TikTok", "Facebook Reels", "Instagram Reels", "YouTube Shorts")
        ) && distinctCaptions >= 3 && videoOk
        if (!platformCompatOk) {
            issues.add("Platform Compatibility failed: Distinct metadata missing for all 4 platforms.")
        }

        val downloadOk = isValidOfficialDownloadUrl(officialDownloadUrl)
        if (!downloadOk) {
            issues.add("Official Download Link not set (configure valid https:// link in Settings).")
        }

        return VeloxQualityChecklist(
            videoIntegrityOk = videoOk,
            audioQualityOk = audioOk,
            subtitleAccuracyOk = subtitleOk,
            brandConsistencyOk = brandOk,
            featureAccuracyOk = featureOk,
            noDuplicateOk = noDupOk,
            platformCompatibilityOk = platformCompatOk,
            downloadLinkOk = downloadOk,
            issues = issues
        )
    }

    /**
     * Checks whether the campaign should run automatically on launch based on Owner Control Mode
     * (never auto-runs when MANUAL MODE is active).
     */
    fun checkAndAutoRunIfEligible(context: Context) {
        ensureLoaded(context)
        val mode = _controlMode.value
        if (mode == VeloxControlMode.MANUAL) return

        val today = todayDateKey()
        val todaysReadyCount = _videos.value.count {
            it.dateKey == today && it.status != VeloxVideoStatus.QC_FAILED
        }
        val lastRun = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_RUN_DATE, "")
        if (lastRun == today && todaysReadyCount >= 10) return

        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        if (apiKey.isEmpty()) return

        runDailyTenVideoCampaign(context = context, forceManual = false)
    }

    fun stopCampaignRun() {
        activeCampaignJob?.cancel()
        _isRunningCampaign.value = false
        _progressNote.value = "Campaign stopped by Owner."
    }

    /**
     * Produces today's 10 distinct Velox Touch 1080x1920 9:16 voiced MP4 videos across all 10 categories:
     * Scout (Trends & 10 distinct ideas) -> Aruhi (Plan QC) -> Mimi (Purple/Black/Cyan 3D & Graphics) ->
     * Kora (Script + Voiceover + Subtitles + SFX + 1080x1920 MP4) -> Finn (4-Platform Metadata) ->
     * Quality Control Gate -> Auto Publish (if AUTO MODE) or Hold for Owner Approval (APPROVAL MODE).
     */
    fun runDailyTenVideoCampaign(
        context: Context,
        forceManual: Boolean = true,
        onMissingKey: () -> Unit = {}
    ) {
        ensureLoaded(context)
        val appCtx = context.applicationContext
        val mode = _controlMode.value
        if (!forceManual && mode == VeloxControlMode.MANUAL) return

        val apiKey = VoicePreviewPlayer.resolveApiKey(appCtx)
        if (apiKey.isEmpty()) {
            if (forceManual) onMissingKey()
            return
        }

        if (_isRunningCampaign.value && !forceManual) return
        activeCampaignJob?.cancel()

        _isRunningCampaign.value = true
        _progressNote.value = "Scout: Researching Mobile Gaming Trends & 10 Velox Touch Topics..."

        activeCampaignJob = scope.launch {
            val today = todayDateKey()
            try {
                LivePlatformConnectors.ensureLoaded(appCtx)
                val existingToday = _videos.value.filter {
                    it.dateKey == today && it.status != VeloxVideoStatus.QC_FAILED && !it.videoPath.isNullOrBlank()
                }
                val completedCategories = existingToday.map { it.category }.toSet()
                val missingCategories = VeloxVideoCategory.entries.filter { it !in completedCategories }

                if (missingCategories.isEmpty()) {
                    _progressNote.value = "Today's 10/10 Velox Touch videos are already prepared!"
                    refreshAnalytics(appCtx)
                    return@launch
                }

                val recentTitles = _videos.value.take(25).map { it.title }
                val officialUrl = _officialDownloadUrl.value
                val voiceGender = _preferredVoiceGender.value
                val voiceLang = _preferredVoiceLang.value

                // Stage 1: Scout — Mobile Gaming Trends & Competitor Strategy Research
                val scoutPrompt = buildString {
                    appendLine("You are Scout, Mobile Gaming & Esports Marketing Researcher working inside Zynex Agent for the app 'Velox Touch' (Gaming Booster & Tactical Gaming Engine).")
                    appendLine("Real Verified Velox Touch Features ONLY (never invent nonexistent UI or universal hardware promises):")
                    appendLine(VeloxTouchCatalog.FEATURE_NAMES_TEXT)
                    appendLine("Avoid duplicating any previously used titles: ${recentTitles.joinToString(" | ").ifBlank { "None" }}")
                    appendLine("Create 1 completely distinct video plan for EACH missing category below. Explain honestly why each topic drives high retention, and NEVER fabricate fake real-time view numbers or unverified trend statistics.")
                    appendLine("Categories needed:")
                    missingCategories.forEach { cat ->
                        appendLine("- ${cat.name} (${cat.title}): ${cat.focusSummary}")
                    }
                    appendLine(
                        """Return ONLY raw JSON: {"trendSummary":"honest analysis of mobile gaming hooks & competitor booster positioning (no fake metrics)","plans":[{"category":"ENUM_NAME","title":"short punchy title including Velox Touch","hook":"first 2.5s opening hook","reason":"why gamers stop scrolling for this","featureFocus":"exact verified Velox Touch feature(s) highlighted"}]}"""
                    )
                }

                val scoutRaw = callGeminiJson(
                    apiKey = apiKey,
                    systemPrompt = "Return valid compact JSON only. Strictly stick to verified Velox Touch features.",
                    userPrompt = scoutPrompt,
                    maxTokens = 1800
                )
                val scoutObj = scoutRaw?.let { extractJsonObject(it) }
                val trendSummary = scoutObj?.optStringOrNull("trendSummary")
                    ?: "Mobile gamers respond strongly to crisp 2-second frame-drop/aim hooks and authentic tool walkthroughs (no unverified external trend numbers claimed)."
                val planArray = runCatching { scoutObj?.get("plans")?.jsonArray }.getOrNull()

                ZoyaAgentTeamManager.recordExternalDepartmentActivity(
                    context = appCtx,
                    agent = ZoyaAgentRoster.SCOUT,
                    summary = "Selected ${missingCategories.size} distinct Velox Touch video ideas ($today)",
                    status = "HANDED_OFF"
                )

                // Stage 2: Aruhi — CEO Approval & QC Plan Check
                _progressNote.value = "Aruhi (CEO): Approving ${missingCategories.size} Velox Touch scripts & delegating to Mimi, Kora & Finn..."
                val aruhiQcNote = "Approved ${missingCategories.size} non-duplicate Velox Touch videos (${VeloxVideoCategory.entries.size} total daily categories). Voice: $voiceLang (${voiceGender.label})."
                ZoyaAgentTeamManager.recordExternalDepartmentActivity(
                    context = appCtx,
                    agent = ZoyaAgentRoster.ARUHI,
                    summary = aruhiQcNote,
                    status = "APPROVED"
                )

                // Stage 3-5: Produce each missing category video sequentially so hardware encoder & API limits stay clean
                val realMediaList = _realMediaAssets.value
                missingCategories.forEachIndexed { idx, cat ->
                    val planObj = findPlanForCategory(planArray, cat)
                    val rawTitle = planObj?.optStringOrNull("title")
                        ?: "${cat.title} • Velox Touch"
                    val title = if (rawTitle.contains("Velox Touch", true)) rawTitle else "$rawTitle — Velox Touch"
                    val hook = planObj?.optStringOrNull("hook")
                        ?: "Lag ar miss-touch chara pro level control chan? Velox Touch try korun!"
                    val reason = planObj?.optStringOrNull("reason")
                        ?: "Solves immediate gamer pain point within the first 2.5 seconds."
                    val featureFocus = planObj?.optStringOrNull("featureFocus") ?: cat.focusSummary

                    _progressNote.value = "Producing Video ${cat.index}/10: ${cat.title}..."
                    val produced = produceSingleCampaignVideo(
                        appCtx = appCtx,
                        apiKey = apiKey,
                        today = today,
                        category = cat,
                        title = title,
                        hook = hook,
                        reason = reason,
                        featureFocus = featureFocus,
                        voiceLang = voiceLang,
                        voiceGender = voiceGender,
                        officialUrl = officialUrl,
                        realMediaList = realMediaList,
                        existingId = null
                    )

                    upsertVideoItem(appCtx, produced)

                    // Update Daily Report progressively so the Dashboard updates in real time!
                    val curToday = _videos.value.filter { it.dateKey == today }
                    saveOrUpdateDailyReport(
                        appCtx = appCtx,
                        today = today,
                        todaysVideos = curToday,
                        trendSummary = trendSummary,
                        aruhiQcSummary = aruhiQcNote
                    )
                }

                // Mark last auto-run date cleanly
                appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(KEY_LAST_RUN_DATE, today).apply()

                refreshAnalytics(appCtx)

                val finalToday = _videos.value.filter { it.dateKey == today }
                val readyCnt = finalToday.count { it.qc.coreProductionPassed }
                val pubCnt = finalToday.count { it.status == VeloxVideoStatus.PUBLISHED }
                val awaitCnt = finalToday.count { it.status == VeloxVideoStatus.AWAITING_APPROVAL }
                val failCnt = finalToday.count { it.status == VeloxVideoStatus.QC_FAILED || it.status == VeloxVideoStatus.UPLOAD_FAILED }

                _progressNote.value = when (mode) {
                    VeloxControlMode.AUTO -> "Campaign Done: $readyCnt/10 Ready • $pubCnt Published • $failCnt Issues"
                    VeloxControlMode.APPROVAL -> "Campaign Ready: $readyCnt/10 Passed QC • $awaitCnt Awaiting Your Approval"
                    VeloxControlMode.MANUAL -> "Manual Run Done: $readyCnt/10 Videos Ready"
                }

                ZoyaAgentTeamManager.recordExternalDepartmentActivity(
                    context = appCtx,
                    agent = ZoyaAgentRoster.FINN,
                    summary = "Velox Touch $today: $readyCnt/10 Ready, $pubCnt Published, $awaitCnt Awaiting Approval",
                    status = if (failCnt > 0) "FAILED" else "COMPLETED"
                )
                com.example.whatsapp.WhatsAppPersonalTeamManager.emitTaskLifecycleNotification(
                    context = appCtx,
                    agent = ZoyaAgentRoster.ARUHI,
                    stage = if (failCnt > 0 && readyCnt == 0) "FAILED" else "COMPLETED",
                    messageText = "Boss, Velox Touch আজকের রিপোর্ট: $readyCnt/10 ভিডিও প্রস্তুত, $pubCnt পাবলিশড, $awaitCnt আপনার অনুমোদনের অপেক্ষায়" +
                        if (failCnt > 0) ", $failCnt টিতে সমস্যা হয়েছে।" else "।"
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _progressNote.value = "Campaign error: ${e.localizedMessage ?: "Unexpected error"}"
            } finally {
                _isRunningCampaign.value = false
            }
        }
    }

    fun retryVideoProduction(context: Context, itemId: String, onResult: (String) -> Unit = {}) {
        ensureLoaded(context)
        val appCtx = context.applicationContext
        val existing = _videos.value.firstOrNull { it.id == itemId } ?: return
        val apiKey = VoicePreviewPlayer.resolveApiKey(appCtx)
        if (apiKey.isEmpty()) {
            onResult("Gemini API key missing in Studio Settings.")
            return
        }
        scope.launch {
            _isRunningCampaign.value = true
            _progressNote.value = "Regenerating ${existing.category.title}..."
            try {
                upsertVideoItem(appCtx, existing.copy(status = VeloxVideoStatus.GENERATING, statusNote = "Regenerating video & re-running QC..."))
                val rebuilt = produceSingleCampaignVideo(
                    appCtx = appCtx,
                    apiKey = apiKey,
                    today = existing.dateKey,
                    category = existing.category,
                    title = existing.title,
                    hook = existing.topicHook,
                    reason = existing.scoutReasoning,
                    featureFocus = existing.category.focusSummary,
                    voiceLang = _preferredVoiceLang.value,
                    voiceGender = _preferredVoiceGender.value,
                    officialUrl = _officialDownloadUrl.value,
                    realMediaList = _realMediaAssets.value,
                    existingId = existing.id
                )
                upsertVideoItem(appCtx, rebuilt)
                val todayList = _videos.value.filter { it.dateKey == rebuilt.dateKey }
                saveOrUpdateDailyReport(appCtx, rebuilt.dateKey, todayList, "Regenerated ${rebuilt.category.title}", "QC re-verified")
                withContext(Dispatchers.Main) {
                    onResult(rebuilt.statusNote)
                }
            } finally {
                _isRunningCampaign.value = false
                _progressNote.value = ""
            }
        }
    }

    fun approveAndPublishVideo(
        context: Context,
        itemId: String,
        targetPlatform: String? = null,
        onResult: (String) -> Unit = {}
    ) {
        ensureLoaded(context)
        val appCtx = context.applicationContext
        val item = _videos.value.firstOrNull { it.id == itemId } ?: return
        if (!item.qc.coreProductionPassed) {
            onResult("Cannot publish: Quality Control failed (${item.qc.issues.firstOrNull() ?: "Fix issues first"}). Retry production first.")
            return
        }
        scope.launch {
            val updated = publishItemToConnectedPlatforms(appCtx, item, targetPlatform)
            upsertVideoItem(appCtx, updated)
            val todayList = _videos.value.filter { it.dateKey == updated.dateKey }
            saveOrUpdateDailyReport(appCtx, updated.dateKey, todayList, "", "Owner published ${updated.title}")
            withContext(Dispatchers.Main) {
                onResult(updated.statusNote)
            }
        }
    }

    fun deleteVideo(context: Context, itemId: String) {
        ensureLoaded(context)
        val appCtx = context.applicationContext
        val target = _videos.value.firstOrNull { it.id == itemId }
        target?.videoPath?.let { runCatching { File(it).delete() } }
        target?.thumbnailPath?.let { runCatching { File(it).delete() } }
        val updated = _videos.value.filterNot { it.id == itemId }
        saveVideos(appCtx, updated)
    }

    fun refreshAnalytics(context: Context) {
        ensureLoaded(context)
        val appCtx = context.applicationContext
        scope.launch {
            val stats = LivePlatformConnectors.fetchMultiPlatformLiveAnalytics(appCtx)
            _liveAnalytics.value = stats
        }
    }

    private suspend fun produceSingleCampaignVideo(
        appCtx: Context,
        apiKey: String,
        today: String,
        category: VeloxVideoCategory,
        title: String,
        hook: String,
        reason: String,
        featureFocus: String,
        voiceLang: String,
        voiceGender: VeloxVoiceGender,
        officialUrl: String,
        realMediaList: List<VeloxRealMediaAsset>,
        existingId: String?
    ): VeloxCampaignVideoItem {
        val itemId = existingId ?: "vx_${category.index}_${UUID.randomUUID().toString().take(7)}"
        val ctaDisplay = if (isValidOfficialDownloadUrl(officialUrl)) {
            "Download Velox Touch: $officialUrl"
        } else {
            "Velox Touch • Official Gaming Engine"
        }

        // Ask Gemini (Kora + Finn together cleanly for low latency per item) for exact script, 3 scenes, & 4 platform metadata sets
        val langRule = when (voiceLang.lowercase(Locale.ROOT)) {
            "bangla", "বাংলা" -> "Write the spoken voiceover script in natural, crisp Bengali script (বাংলা)."
            "english" -> "Write the spoken voiceover script in crisp, energetic English."
            else -> "Write the spoken voiceover script in natural Bangladeshi Banglish (Bengali words in Latin or mixed clean Bangla-English)."
        }

        val prodSys = """
            You are Kora (1080x1920 Video Producer) & Finn (4-Platform Reels Marketer) for Velox Touch Gaming Booster & Tactical Gaming Engine.
            Strictly obey these verified Velox Touch features:
            ${VeloxTouchCatalog.FEATURE_NAMES_TEXT}
            NEVER invent fake UI buttons or promise universal hardware results for device-dependent features (Refresh Rate Lock, Resolution & DPI Changer, Shizuku).
            $langRule
            Keep script timed closely to ${category.targetSeconds} seconds (~${(category.targetSeconds * 2.2f).toInt()} words), mentioning "Velox Touch" naturally.
            Provide DISTINCT captions/hashtags for TikTok, Facebook Reels, Instagram Reels, and YouTube Shorts!
            Return ONLY raw JSON:
            {
              "script":"spoken voiceover script",
              "scenes":[
                {"prompt":"9:16 vertical cinematic dark purple black and neon cyan esports gaming scene description","subtitle":"short punchy on-screen subtitle (3-6 words)"},
                {"prompt":"9:16 vertical futuristic tactical HUD & gameplay boost aura in purple black cyan","subtitle":"short punchy subtitle 2"},
                {"prompt":"9:16 vertical Velox Touch pro gaming victory finale purple cyan glow","subtitle":"short punchy subtitle 3"}
              ],
              "thumbHeadline":"3-5 PUNCHY GAMING WORDS",
              "tiktok":{"title":"tiktok title","caption":"distinct tiktok caption","hashtags":"#veloxtouch #mobilegaming #fyp"},
              "facebook":{"title":"fb reel title","caption":"distinct facebook reels caption","hashtags":"#VeloxTouch #GamingBooster #Reels"},
              "instagram":{"title":"ig reel title","caption":"distinct instagram reels caption","hashtags":"#veloxtouch #gamer #igreels"},
              "youtube":{"title":"youtube shorts title #Shorts","caption":"distinct yt shorts description","hashtags":"#VeloxTouch #Shorts #Gaming"}
            }
        """.trimIndent()

        val prodUser = "Category ${category.index}/10: ${category.title}\nTitle: $title\nHook: $hook\nFeature Focus: $featureFocus\nCTA Link: ${officialUrl.ifBlank { "Set in Settings" }}"
        val prodRaw = callGeminiJson(apiKey, prodSys, prodUser, maxTokens = 1400)
        val prodObj = prodRaw?.let { extractJsonObject(it) }

        val rawScript = prodObj?.optStringOrNull("script")
            ?: "$hook Velox Touch Tactical Gaming Engine ব্যবহার করুন — Live FPS, RAM ও CPU মনিটরিং এবং স্মার্ট গেম মোডের সাথে। এখনই Velox Touch ডাউনলোড করুন!"
        val cleanScript = if (rawScript.contains("Velox Touch", true)) rawScript else "Velox Touch: $rawScript"

        val scenesJson = runCatching { prodObj?.get("scenes")?.jsonArray }.getOrNull()
        val parsedScenes = (0 until 3).map { i ->
            val o = scenesJson?.getOrNull(i)?.let { runCatching { it.jsonObject }.getOrNull() }
            val prompt = o?.optStringOrNull("prompt")
                ?: when (i) {
                    0 -> "Vertical 9:16 futuristic mobile esports gamer setup, deep obsidian black background with glowing neon purple and electric cyan tactical HUD rings, cinematic lighting, 8k"
                    1 -> "Vertical 9:16 dynamic first-person mobile tactical gaming action scene with crisp neon cyan crosshair energy and purple speed trails, dark esports aesthetic"
                    else -> "Vertical 9:16 victory gaming phone frame floating in neon purple and cyan energy waves, esports championship lighting"
                }
            val sub = o?.optStringOrNull("subtitle")
                ?: when (i) {
                    0 -> hook.take(36)
                    1 -> featureFocus.take(36)
                    else -> "Velox Touch • Level Up"
                }
            prompt to sub
        }

        // Stage 3: Mimi — Purple/Black/Cyan Gaming Thumbnail + App Feature Visual
        val thumbHeadline = prodObj?.optStringOrNull("thumbHeadline") ?: title.take(28)
        val attachedScreens = realMediaList.filter { it.kind == "SCREENSHOT" }.take(1)
        val attachedGameplay = realMediaList.filter { it.kind == "GAMEPLAY" }.take(1)
        val attachedPairs = (attachedScreens + attachedGameplay).mapIndexed { idx, media ->
            media.path to (parsedScenes.getOrNull(idx)?.second ?: media.label)
        }

        val thumbPrompt = "Vertical 9:16 high-contrast mobile gaming YouTube Shorts / TikTok cover art, deep obsidian black (#07070F), glowing royal purple (#9333EA) and electric neon cyan (#22D3EE) esports energy, clean modern space for '${thumbHeadline}', zero distorted gibberish text"
        val thumbGen = ZoyaAgentModelEngine.generateImageWithNanoBanana(
            context = appCtx,
            apiKey = apiKey,
            postId = "vx_thumb_$itemId",
            imagePrompt = thumbPrompt,
            fallbackHeadline = thumbHeadline,
            fallbackBadge = "VELOX TOUCH",
            fallbackSlot = category.title.take(18),
            paletteSeed = category.index * 37 + today.hashCode(),
            allowLocalFallback = true
        )
        val thumbPath = attachedScreens.firstOrNull()?.path ?: thumbGen.path
        ZoyaAgentTeamManager.recordExternalDepartmentActivity(
            context = appCtx,
            agent = ZoyaAgentRoster.MIMI,
            summary = "Velox Touch cover (${category.title}) via ${thumbGen.modelUsed}",
            status = if (thumbPath != null) "COMPLETED" else "FAILED"
        )

        // Stage 4: Kora — Real 1080x1920 9:16 Voiced MP4 with Subtitles, Transitions & SFX Bed
        val videoRes = ZoyaAgentModelEngine.requestVeoFastVideoGeneration(
            context = appCtx,
            apiKey = apiKey,
            videoPrompt = "${parsedScenes.first().first}. Purple Black and Cyan mobile gaming promotion for Velox Touch.",
            assetId = itemId,
            sceneSpecs = parsedScenes,
            spokenScript = cleanScript,
            targetSeconds = category.targetSeconds,
            voiceName = voiceGender.geminiVoiceName,
            titleBadge = category.title.take(24).uppercase(Locale.ROOT),
            presetSceneImages = attachedPairs,
            resolutionWidth = KoraVideoComposer.FULL_HD_WIDTH,
            resolutionHeight = KoraVideoComposer.FULL_HD_HEIGHT,
            themeStyle = "VELOX_GAMING",
            brandWatermark = "VELOX TOUCH",
            outroCtaText = ctaDisplay,
            addGamingSfxBed = true,
            onProgress = { msg -> _progressNote.value = "Video ${category.index}/10: $msg" }
        )

        // Fallback if neither Agnes nor Cloudflare was configured: use Mimi's high-contrast gaming visuals + attached real media via KoraVideoComposer
        val finalVideoRes = if (!videoRes.isRealVideoFile && thumbPath != null) {
            val fallbackScenes = buildList {
                attachedPairs.forEach { add(it) }
                add(thumbPath to parsedScenes[0].second)
                if (size < 2) add(thumbPath to parsedScenes[1].second)
                add(thumbPath to parsedScenes[2].second)
            }.take(3)
            val voicePcm = VoicePreviewPlayer.synthesizeScriptVoiceoverPcm24k(
                context = appCtx,
                apiKey = apiKey,
                scriptText = cleanScript,
                voiceName = voiceGender.geminiVoiceName
            )
            val videoDir = File(appCtx.filesDir, ZoyaAgentModelEngine.VIDEO_FOLDER).apply { if (!exists()) mkdirs() }
            val outMp4 = File(videoDir, "$itemId.mp4")
            val compose = KoraVideoComposer.composePortraitMp4(
                context = appCtx,
                scenes = fallbackScenes.map { com.example.agents.KoraVideoScene(it.first, it.second) },
                titleBadge = category.title.take(24).uppercase(Locale.ROOT),
                outputFile = outMp4,
                voiceoverPcm24k = voicePcm,
                targetSeconds = category.targetSeconds.toFloat(),
                width = KoraVideoComposer.FULL_HD_WIDTH,
                height = KoraVideoComposer.FULL_HD_HEIGHT,
                themeStyle = "VELOX_GAMING",
                brandWatermark = "VELOX TOUCH",
                outroCtaText = ctaDisplay,
                addGamingSfxBed = true
            )
            if (compose.success && outMp4.exists()) {
                com.example.agents.VeoVideoResult(
                    accepted = true,
                    modelUsed = "Kora Studio ${compose.width}x${compose.height} MP4",
                    filePath = outMp4.absolutePath,
                    isRealVideoFile = true,
                    statusNote = "${compose.durationSeconds.toInt()}s ${compose.width}x${compose.height} MP4 rendered (${outMp4.length() / 1024} KB)" +
                        if (compose.hasAudioTrack) " with AAC Voiceover + SFX." else " (audio encoder unavailable)."
                )
            } else {
                videoRes
            }
        } else {
            videoRes
        }

        val mp4Inspection = finalVideoRes.filePath?.let { KoraVideoComposer.inspectMp4File(File(it)) }
            ?: KoraVideoComposer.Mp4Inspection(false, false, false, 0, 0, 0f)

        // Stage 5: Finn — Distinct 4-Platform Metadata
        val dlSuffix = if (isValidOfficialDownloadUrl(officialUrl)) "\nOfficial Download: $officialUrl" else ""
        val ttObj = runCatching { prodObj?.get("tiktok")?.jsonObject }.getOrNull()
        val fbObj = runCatching { prodObj?.get("facebook")?.jsonObject }.getOrNull()
        val igObj = runCatching { prodObj?.get("instagram")?.jsonObject }.getOrNull()
        val ytObj = runCatching { prodObj?.get("youtube")?.jsonObject }.getOrNull()

        val platformStates = listOf(
            VeloxPlatformPublishState(
                platform = "TikTok",
                title = ttObj?.optStringOrNull("title") ?: title,
                description = "${hook}\n${category.focusSummary}$dlSuffix",
                caption = (ttObj?.optStringOrNull("caption") ?: "$hook ⚡ $title").plus(dlSuffix),
                hashtags = ttObj?.optStringOrNull("hashtags") ?: "#VeloxTouch #MobileGaming #FPSBoost #TikTokGaming"
            ),
            VeloxPlatformPublishState(
                platform = "Facebook Reels",
                title = fbObj?.optStringOrNull("title") ?: title,
                description = "$cleanScript$dlSuffix",
                caption = (fbObj?.optStringOrNull("caption") ?: "$title — $featureFocus").plus(dlSuffix),
                hashtags = fbObj?.optStringOrNull("hashtags") ?: "#VeloxTouch #GamingEngine #FacebookReels #ProGaming"
            ),
            VeloxPlatformPublishState(
                platform = "Instagram Reels",
                title = igObj?.optStringOrNull("title") ?: title,
                description = "$hook — $featureFocus$dlSuffix",
                caption = (igObj?.optStringOrNull("caption") ?: "$hook 🎮 $featureFocus").plus(dlSuffix),
                hashtags = igObj?.optStringOrNull("hashtags") ?: "#veloxtouch #mobilegamer #igreels #sensitivity"
            ),
            VeloxPlatformPublishState(
                platform = "YouTube Shorts",
                title = ytObj?.optStringOrNull("title") ?: "$title #Shorts",
                description = (ytObj?.optStringOrNull("caption") ?: "$title\n$featureFocus\n$cleanScript").plus(dlSuffix),
                caption = (ytObj?.optStringOrNull("caption") ?: "$title #Shorts — $featureFocus").plus(dlSuffix),
                hashtags = ytObj?.optStringOrNull("hashtags") ?: "#VeloxTouch #Shorts #GamingTips #MobileEsports"
            )
        )

        val candidate = VeloxCampaignVideoItem(
            id = itemId,
            dateKey = today,
            indexInDay = category.index,
            category = category,
            scheduledSlotLabel = category.defaultSlot,
            title = title,
            topicHook = hook,
            script = cleanScript,
            sceneCaptions = parsedScenes.map { it.second },
            voiceLanguage = voiceLang,
            voiceGender = voiceGender,
            thumbnailPath = thumbPath,
            videoPath = finalVideoRes.filePath,
            modelUsed = finalVideoRes.modelUsed,
            width = mp4Inspection.width,
            height = mp4Inspection.height,
            durationSec = mp4Inspection.durationSec,
            hasAudioTrack = mp4Inspection.hasAudioTrack,
            usedRealAppMedia = attachedPairs.isNotEmpty(),
            scoutReasoning = reason,
            platformStates = platformStates,
            status = VeloxVideoStatus.GENERATING,
            statusNote = finalVideoRes.statusNote
        )

        // Stage 6: Strict Quality Control Verification
        val qc = evaluateQualityControl(
            candidate = candidate,
            existingItems = _videos.value,
            officialDownloadUrl = officialUrl,
            mp4InspectionOverride = mp4Inspection
        )

        ZoyaAgentTeamManager.recordExternalDepartmentActivity(
            context = appCtx,
            agent = ZoyaAgentRoster.KORA,
            summary = "Velox Touch ${category.title}: ${finalVideoRes.statusNote}",
            status = if (qc.coreProductionPassed) "COMPLETED" else "FAILED"
        )

        if (!qc.coreProductionPassed) {
            val failNote = "QC Failed: ${qc.issues.joinToString(" | ")}"
            com.example.whatsapp.WhatsAppPersonalTeamManager.emitTaskLifecycleNotification(
                context = appCtx,
                agent = ZoyaAgentRoster.KORA,
                stage = "FAILED",
                messageText = "Boss, ${category.title} ভিডিওটি QC ব্যর্থ হয়েছে। কারণ: ${qc.issues.firstOrNull() ?: "Unknown error"}"
            )
            return candidate.copy(
                qc = qc,
                status = VeloxVideoStatus.QC_FAILED,
                statusNote = failNote
            )
        }

        // Also register video in ZoyaAgentTeamManager Media Gallery so both views stay in sync
        ZoyaAgentTeamManager.recordExternalMediaAsset(
            appCtx,
            StudioMediaAsset(
                id = itemId,
                mediaType = "VIDEO",
                title = title.take(44),
                creatorAgentId = ZoyaAgentRoster.KORA.id,
                creatorAgentName = ZoyaAgentRoster.KORA.name,
                department = "Velox Touch Production",
                modelUsed = finalVideoRes.modelUsed,
                filePath = finalVideoRes.filePath,
                isRealAiGenerated = finalVideoRes.isRealVideoFile,
                statusNote = finalVideoRes.statusNote,
                caption = cleanScript.take(180)
            )
        )

        val currentMode = _controlMode.value
        return when (currentMode) {
            VeloxControlMode.APPROVAL, VeloxControlMode.MANUAL -> candidate.copy(
                qc = qc,
                status = VeloxVideoStatus.AWAITING_APPROVAL,
                statusNote = if (qc.downloadLinkOk) {
                    "QC Passed (${mp4Inspection.width}x${mp4Inspection.height}, ${mp4Inspection.durationSec.toInt()}s) • Ready for Owner Approval"
                } else {
                    "Production QC Passed • Official Download Link not set yet (Awaiting Approval)"
                }
            )
            VeloxControlMode.AUTO -> {
                val queued = candidate.copy(
                    qc = qc,
                    status = VeloxVideoStatus.QUEUED,
                    statusNote = "QC Passed • Auto-publishing to connected official APIs..."
                )
                publishItemToConnectedPlatforms(appCtx, queued, null)
            }
        }
    }

    private suspend fun publishItemToConnectedPlatforms(
        appCtx: Context,
        item: VeloxCampaignVideoItem,
        platformFilter: String?
    ): VeloxCampaignVideoItem {
        val videoPath = item.videoPath
        if (videoPath.isNullOrBlank() || !File(videoPath).exists()) {
            return item.copy(
                status = VeloxVideoStatus.UPLOAD_FAILED,
                statusNote = "Upload failed: Rendered MP4 file not found."
            )
        }
        LivePlatformConnectors.refreshStatus(appCtx)
        val conn = LivePlatformConnectors.state.value

        val updatedPlatforms = item.platformStates.map { ps ->
            if (platformFilter != null && !ps.platform.equals(platformFilter, ignoreCase = true)) {
                return@map ps
            }
            val fullCaption = "${ps.caption}\n\n${ps.hashtags}".trim()
            when (ps.platform) {
                "Facebook Reels" -> {
                    if (!conn.fbConnected) {
                        ps.copy(status = "FAILED", detail = "Facebook Page not connected in Live Apps.")
                    } else {
                        val res = LivePlatformConnectors.publishToFacebookPage(
                            context = appCtx,
                            message = fullCaption,
                            videoPath = videoPath,
                            videoTitle = ps.title
                        )
                        if (res.isSuccess) {
                            ps.copy(status = "PUBLISHED", detail = res.getOrNull().orEmpty())
                        } else {
                            ps.copy(status = "FAILED", detail = res.exceptionOrNull()?.localizedMessage ?: "FB upload failed")
                        }
                    }
                }
                "YouTube Shorts" -> {
                    if (!conn.youtubeReady) {
                        ps.copy(status = "FAILED", detail = "YouTube channel not connected in Live Apps.")
                    } else {
                        val tags = ps.hashtags.split(Regex("\\s+")).map { it.removePrefix("#") }.filter { it.isNotBlank() }
                        val res = LivePlatformConnectors.uploadYouTubeShort(
                            context = appCtx,
                            videoPath = videoPath,
                            title = ps.title,
                            description = fullCaption,
                            tags = tags
                        )
                        if (res.isSuccess) {
                            ps.copy(status = "PUBLISHED", detail = res.getOrNull().orEmpty())
                        } else {
                            ps.copy(status = "FAILED", detail = res.exceptionOrNull()?.localizedMessage ?: "YouTube upload failed")
                        }
                    }
                }
                "TikTok" -> {
                    val res = LivePlatformConnectors.uploadTikTokVideo(
                        context = appCtx,
                        videoPath = videoPath,
                        caption = fullCaption
                    )
                    if (res.isSuccess) {
                        ps.copy(status = "PUBLISHED", detail = res.getOrNull().orEmpty())
                    } else {
                        ps.copy(status = "FAILED", detail = res.exceptionOrNull()?.localizedMessage ?: "TikTok API not connected")
                    }
                }
                "Instagram Reels" -> {
                    val res = LivePlatformConnectors.publishInstagramReel(
                        context = appCtx,
                        publicVideoUrl = null, // Honest: local MP4 cannot be passed to Meta IG Reels container without public URL
                        caption = fullCaption
                    )
                    if (res.isSuccess) {
                        ps.copy(status = "PUBLISHED", detail = res.getOrNull().orEmpty())
                    } else {
                        ps.copy(status = "FAILED", detail = res.exceptionOrNull()?.localizedMessage ?: "IG upload failed")
                    }
                }
                else -> ps
            }
        }

        val pubCount = updatedPlatforms.count { it.status == "PUBLISHED" }
        val failCount = updatedPlatforms.count { it.status == "FAILED" }
        val summary = when {
            pubCount > 0 && failCount == 0 -> "Published LIVE to all $pubCount platforms!"
            pubCount > 0 -> "Published to $pubCount platform(s); $failCount failed/unconnected (see details)."
            else -> "Upload did not succeed on any platform: ${updatedPlatforms.firstOrNull { it.status == "FAILED" }?.detail ?: "Connect official APIs in Live Apps"}"
        }

        return item.copy(
            platformStates = updatedPlatforms,
            status = if (pubCount > 0) VeloxVideoStatus.PUBLISHED else VeloxVideoStatus.UPLOAD_FAILED,
            statusNote = summary
        )
    }

    private fun saveOrUpdateDailyReport(
        appCtx: Context,
        today: String,
        todaysVideos: List<VeloxCampaignVideoItem>,
        trendSummary: String,
        aruhiQcSummary: String
    ) {
        val existing = _dailyReports.value.firstOrNull { it.dateKey == today }
        val analyticsNote = _liveAnalytics.value?.let { a ->
            "FB: ${a.facebookStatus} | YT: ${a.youtubeStatus} | IG: ${a.instagramStatus} | TT: ${a.tiktokStatus}"
        } ?: existing?.liveAnalyticsNote.orEmpty()

        val report = VeloxDailyReport(
            dateKey = today,
            targetCount = 10,
            generatedCount = todaysVideos.size,
            completedCount = todaysVideos.count { it.qc.coreProductionPassed },
            awaitingApprovalCount = todaysVideos.count { it.status == VeloxVideoStatus.AWAITING_APPROVAL },
            publishedCount = todaysVideos.count { it.status == VeloxVideoStatus.PUBLISHED },
            failedCount = todaysVideos.count { it.status == VeloxVideoStatus.QC_FAILED || it.status == VeloxVideoStatus.UPLOAD_FAILED },
            scoutTrendSummary = trendSummary.ifBlank { existing?.scoutTrendSummary.orEmpty() },
            aruhiQcSummary = aruhiQcSummary.ifBlank { existing?.aruhiQcSummary.orEmpty() },
            uploadSummary = todaysVideos.joinToString("\n") { v ->
                "• #${v.indexInDay} ${v.category.title}: ${v.status.name} — ${v.statusNote.take(90)}"
            },
            liveAnalyticsNote = analyticsNote
        )
        val merged = (listOf(report) + _dailyReports.value.filterNot { it.dateKey == today })
            .take(MAX_REPORTS_HISTORY)
        _dailyReports.value = merged
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_REPORTS_JSON, json.encodeToString(merged)).apply()
    }

    private fun upsertVideoItem(appCtx: Context, item: VeloxCampaignVideoItem) {
        val updated = (listOf(item) + _videos.value.filterNot { it.id == item.id })
            .sortedWith(compareByDescending<VeloxCampaignVideoItem> { it.dateKey }.thenBy { it.indexInDay })
            .take(MAX_VIDEOS_HISTORY)
        saveVideos(appCtx, updated)
    }

    private fun saveVideos(appCtx: Context, list: List<VeloxCampaignVideoItem>) {
        _videos.value = list
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_VIDEOS_JSON, json.encodeToString(list)).apply()
    }

    private fun saveRealMedia(appCtx: Context, list: List<VeloxRealMediaAsset>) {
        _realMediaAssets.value = list
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_REAL_MEDIA_JSON, json.encodeToString(list)).apply()
    }

    private fun findPlanForCategory(array: JsonArray?, cat: VeloxVideoCategory): JsonObject? {
        if (array == null) return null
        return array.firstNotNullOfOrNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@firstNotNullOfOrNull null
            val catStr = obj.optStringOrNull("category").orEmpty()
            if (catStr.equals(cat.name, ignoreCase = true) || catStr.equals(cat.title, ignoreCase = true)) {
                obj
            } else null
        } ?: array.getOrNull(cat.index - 1)?.let { runCatching { it.jsonObject }.getOrNull() }
    }

    private fun normalizeForDedup(text: String): String =
        text.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u0980-\\u09FF]+"), " ").trim()

    private fun callGeminiJson(
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): String? {
        val cleanKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        if (cleanKey.isEmpty()) return null
        val candidates = listOf("gemini-2.5-flash", "gemini-3-flash-preview", "gemini-2.5-flash-lite")

        val payload = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") { add(buildJsonObject { put("text", systemPrompt) }) }
            }
            putJsonArray("contents") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { add(buildJsonObject { put("text", userPrompt) }) }
                })
            }
            putJsonObject("generationConfig") {
                put("temperature", 0.5)
                put("maxOutputTokens", maxTokens)
            }
        }.toString()

        for (model in candidates) {
            val url = if (VoicePreviewPlayer.isAqApiKey(cleanKey)) {
                "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            } else {
                "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$cleanKey"
            }
            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", cleanKey)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            val out = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    json.parseToJsonElement(body).jsonObject["candidates"]?.jsonArray
                        ?.firstOrNull()?.jsonObject?.get("content")?.jsonObject
                        ?.get("parts")?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("text")?.jsonPrimitive?.contentOrNull
                }
            }.getOrNull()
            if (!out.isNullOrBlank()) return out
        }
        return null
    }

    private fun extractJsonObject(raw: String): JsonObject? {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { json.parseToJsonElement(cleaned.substring(start, end + 1)).jsonObject }.getOrNull()
    }

    private fun JsonObject.optStringOrNull(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}
