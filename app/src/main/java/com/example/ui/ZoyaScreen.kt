package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.StopScreenShare
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.SwipeVertical
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.ZoyaForegroundService
import com.example.chat.ZoyaChatGptManager
import com.example.license.ZoyaAccessMode
import com.example.license.ZoyaFreeTrialManager
import com.example.license.ZoyaLicenseController
import com.example.license.ZoyaLicenseGateState
import com.example.live.EmotionalTone
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import com.example.live.ZoyaWakeWordEngine
import com.example.features.ZoyaCyberPowerManager
import com.example.features.ZoyaExtraPowerFeatures
import com.example.features.ZoyaRemoteBluetoothLightManager
import com.example.features.ZoyaRomanticFeaturesManager
import com.example.overlay.ZoyaChargingAnimationManager
import com.example.overlay.ZoyaOverlayManager
import com.example.screenshare.ZoyaScreenShareManager
import com.example.update.InAppDownloadState
import com.example.update.UpdateCheckResult
import com.example.update.ZoyaInAppUpdateManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DockSurface
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowDeep
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private enum class ZoyaTab {
    HOME,
    SCAN,
    PERSONA,
    CHAT
}

private enum class ZoyaSubScreen {
    NONE,
    VOICE_ENGINE,
    PERSONAL,
    SETTINGS,
    ALL_PERMISSIONS,
    TOOLS,
    NOTIFICATIONS,
    ALL_FEATURES_GUIDE,
    AGENT_TEAM
}

private data class QuickToolAction(
    val label: String,
    val subtitle: String,
    val command: String,
    val icon: ImageVector
)

@Composable
fun ZoyaScreen(
    openNotificationsTrigger: Int = 0,
    openIntruderVaultTrigger: Int = 0,
    accessMode: ZoyaAccessMode
) {
    val context = LocalContext.current
    val fullLicenseState = (accessMode as? ZoyaAccessMode.FullLicense)?.state
    val isFreeTrial = accessMode is ZoyaAccessMode.FreeVoiceTrial
    val freeTrialRemainingMs = (accessMode as? ZoyaAccessMode.FreeVoiceTrial)?.remainingMs ?: 0L
    val aiEnabledByOwner = fullLicenseState?.remoteConfig?.aiServiceEnabled ?: (freeTrialRemainingMs > 0L)
    var lockedFeaturePrompt by remember { mutableStateOf<String?>(null) }

    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }
    val buildConfigKey = remember {
        VoicePreviewPlayer.sanitizeApiKey(BuildConfig.GEMINI_API_KEY).takeIf {
            VoicePreviewPlayer.isValidGeminiKey(it)
        } ?: ""
    }
    var apiKey by remember {
        mutableStateOf(VoicePreviewPlayer.resolveApiKey(context))
    }
    var showApiKeyDialog by remember { mutableStateOf(apiKey.isEmpty()) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showRulesDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showOverlayPermissionDialog by remember { mutableStateOf(false) }
    var hasOverlayPermission by remember { mutableStateOf(ZoyaOverlayManager.canDrawOverlays(context)) }
    var floatingOrbEnabled by remember { mutableStateOf(ZoyaOverlayManager.isFloatingOrbEnabled(context)) }
    var permissionsSummary by remember { mutableStateOf(countGrantedPermissions(context)) }
    var activeSubScreen by remember { mutableStateOf(ZoyaSubScreen.NONE) }
    var pendingSettingsDetailPage by remember { mutableStateOf(SettingsDetailPage.HUB) }
    val updateResult by ZoyaInAppUpdateManager.checkResultFlow.collectAsStateWithLifecycle()
    val updateDownloadState by ZoyaInAppUpdateManager.downloadStateFlow.collectAsStateWithLifecycle()
    val updateLastCheckedMs by ZoyaInAppUpdateManager.lastCheckedAtMsFlow.collectAsStateWithLifecycle()
    val updateAutoCheckEnabled by ZoyaInAppUpdateManager.autoCheckEnabledFlow.collectAsStateWithLifecycle()
    var bannerDismissedForSession by remember { mutableStateOf(false) }
    val availableRelease = (updateResult as? UpdateCheckResult.Success)?.release?.takeIf { it.isUpdateAvailable }
    val availableUpdateTag = availableRelease?.tagName
    val coroutineScope = rememberCoroutineScope()
    var currentTab by remember { mutableStateOf(ZoyaTab.HOME) }
    val zoyaState by ZoyaForegroundService.stateFlow.collectAsState()
    val isZoyaPaused by ZoyaForegroundService.isPausedFlow.collectAsState()
    val isScreenSharing by ZoyaScreenShareManager.isSharingFlow.collectAsState()
    val screenShareFrames by ZoyaScreenShareManager.framesSentFlow.collectAsState()
    val voicePhotoReq by ZoyaExtraPowerFeatures.voicePhotoRequestFlow.collectAsState()
    val isFindMyPhoneActive by ZoyaExtraPowerFeatures.isFindMyPhoneActiveFlow.collectAsState()
    val isAntiTheftArmed by ZoyaCyberPowerManager.isAntiTheftArmedFlow.collectAsState()
    val isTouchGuardArmed by com.example.features.ZoyaTouchGuardManager.isArmedFlow.collectAsState()
    val unseenIntruderCount by com.example.features.ZoyaIntruderSelfieManager.unseenAlertCountFlow.collectAsState()
    val isReelsAutoScrollRunning by com.example.features.ZoyaReelsAutoScrollManager.isRunningFlow.collectAsState()
    val isAutoReplyEnabled by com.example.features.ZoyaAutoReplyManager.isEnabledFlow.collectAsState()
    val isClapWhistleActive by ZoyaRemoteBluetoothLightManager.clapWhistleEnabledFlow.collectAsState()
    val romanticOverlayState by ZoyaRomanticFeaturesManager.heartOverlayFlow.collectAsState()
    val chargingAnimState by com.example.overlay.ZoyaChargingAnimationManager.chargingStateFlow.collectAsState()
    var serviceStarted by remember { mutableStateOf(ZoyaForegroundService.activeService != null) }
    LaunchedEffect(isZoyaPaused, zoyaState) {
        serviceStarted = ZoyaForegroundService.activeService != null
    }
    var promptDraft by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var isBossWelcomeSpeaking by remember { mutableStateOf(false) }
    var bossWelcomeAudioLevel by remember { mutableStateOf(0f) }

    LaunchedEffect(Unit) {
        if (ZoyaOnboardingPrefs.consumePendingBossWelcome(context)) {
            kotlinx.coroutines.delay(50L)
            val preferredVoice = com.example.live.ZoyaVoices.normalizeVoiceName(
                prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" }
            )
            VoicePreviewPlayer.speakGuideText(
                context = context,
                cacheKey = "${preferredVoice}_home_cute_welcome_v5",
                spokenText = "Yay! Shob ready hoye geche! Ami Zoya ekhon tomar sathei achi—ja kaj, gaan ba golpo lagbe shudhu bolo, ami chotpot kore debo!",
                voiceName = preferredVoice,
                bengaliText = "ইয়েস! সব রেডি হয়ে গেছে! আমি জোয়া এখন তোমার সাথেই আছি—যা কাজ, গান বা গল্প লাগবে শুধু বলো, আমি চটপট করে দেব!",
                englishText = "Yay, everything is all set! I'm Zoya and I'm right here with you—just tell me whatever you need, and I'll take care of it!",
                useWelcomeKey = true,
                cuteWelcomeStyle = true,
                onStarted = { isBossWelcomeSpeaking = true },
                onAudioLevel = { level -> bossWelcomeAudioLevel = level },
                onFinished = {
                    bossWelcomeAudioLevel = 0f
                    isBossWelcomeSpeaking = false
                }
            )
        }
    }

    // Auto-start silent Wake-Word Sleep Standby if enabled and permissions/key are ready
    LaunchedEffect(aiEnabledByOwner, apiKey, isBossWelcomeSpeaking) {
        if (isBossWelcomeSpeaking) return@LaunchedEffect
        kotlinx.coroutines.delay(550L)
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (
            hasMic &&
            aiEnabledByOwner &&
            apiKey.isNotEmpty() &&
            ZoyaWakeWordEngine.isEnabled(context) &&
            ZoyaForegroundService.activeService == null &&
            !ZoyaForegroundService.wasStoppedByUser &&
            (!isFreeTrial || freeTrialRemainingMs > 0L)
        ) {
            try {
                val sleepIntent = Intent(context, ZoyaForegroundService::class.java).apply {
                    action = ZoyaForegroundService.ACTION_START_SLEEP_MODE
                }
                ContextCompat.startForegroundService(context, sleepIntent)
                serviceStarted = true
            } catch (_: Exception) {}
        }
    }

    fun requireFullLicenseOrRun(featureName: String, action: () -> Unit) {
        if (isFreeTrial) {
            lockedFeaturePrompt = featureName
        } else {
            action()
        }
    }

    LaunchedEffect(voicePhotoReq?.requestId) {
        if (voicePhotoReq != null) {
            activeSubScreen = ZoyaSubScreen.NONE
            currentTab = ZoyaTab.SCAN
        }
    }

    LaunchedEffect(Unit) {
        com.example.features.ZoyaIntruderSelfieManager.syncPreferences(context)
    }

    LaunchedEffect(openNotificationsTrigger) {
        if (openNotificationsTrigger > 0) {
            activeSubScreen = ZoyaSubScreen.NOTIFICATIONS
        }
    }

    LaunchedEffect(openIntruderVaultTrigger) {
        if (openIntruderVaultTrigger > 0) {
            pendingSettingsDetailPage = SettingsDetailPage.INTRUDER_SELFIE
            activeSubScreen = ZoyaSubScreen.SETTINGS
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = ZoyaOverlayManager.canDrawOverlays(context)
                floatingOrbEnabled = ZoyaOverlayManager.isFloatingOrbEnabled(context)
                permissionsSummary = countGrantedPermissions(context)
                serviceStarted = ZoyaForegroundService.activeService != null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun triggerUpdateCheck(autoShowOnlyIfAvailable: Boolean = false) {
        if (!autoShowOnlyIfAvailable) {
            showUpdateDialog = true
        }
        ZoyaInAppUpdateManager.checkForUpdates(
            context = context,
            manual = !autoShowOnlyIfAvailable,
            onResult = { res ->
                if (res is UpdateCheckResult.Success && res.release.isUpdateAvailable) {
                    val skipped = !res.release.isMandatory &&
                        ZoyaInAppUpdateManager.isVersionSkipped(context, res.release.tagName)
                    if (res.release.isMandatory || (!skipped && !autoShowOnlyIfAvailable)) {
                        showUpdateDialog = true
                    } else if (!skipped && autoShowOnlyIfAvailable) {
                        bannerDismissedForSession = false
                    }
                }
            }
        )
    }

    LaunchedEffect(
        fullLicenseState?.remoteConfig?.updatePublished,
        fullLicenseState?.remoteConfig?.minAppVersionCode,
        fullLicenseState?.remoteConfig?.latestAppVersion,
        fullLicenseState?.remoteConfig?.latestAppVersionCode,
        fullLicenseState?.remoteConfig?.updateNotes,
        fullLicenseState?.remoteConfig?.updateUrl
    ) {
        val rc = fullLicenseState?.remoteConfig
        if (rc != null) {
            val evaluated = ZoyaInAppUpdateManager.applyRemoteConfigUpdate(context, rc)
            if (evaluated is UpdateCheckResult.Success && evaluated.release.isUpdateAvailable) {
                if (evaluated.release.isMandatory) {
                    showUpdateDialog = true
                }
                if (rc.updateUrl.isNullOrBlank()) {
                    triggerUpdateCheck(autoShowOnlyIfAvailable = true)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        ZoyaInAppUpdateManager.ensureInitialized(context)
        kotlinx.coroutines.delay(500L)
        triggerUpdateCheck(autoShowOnlyIfAvailable = true)
    }

    LaunchedEffect(aiEnabledByOwner) {
        if (!aiEnabledByOwner && ZoyaForegroundService.activeService != null) {
            context.stopService(Intent(context, ZoyaForegroundService::class.java))
            serviceStarted = false
        }
    }

    val hasUnreadNotifications = availableUpdateTag != null ||
        (fullLicenseState?.announcements?.isNotEmpty() == true)

    val emotionalToneState = ZoyaForegroundService.activeService?.liveSessionManager?.emotionalTone?.collectAsState()
    val currentEmotion = emotionalToneState?.value ?: EmotionalTone.NEUTRAL

    BackHandler(enabled = activeSubScreen == ZoyaSubScreen.NONE && currentTab != ZoyaTab.HOME) {
        currentTab = ZoyaTab.HOME
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.RECORD_AUDIO] == true) {
            val intent = Intent(context, ZoyaForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
            serviceStarted = true
        } else {
            Toast.makeText(context, "Microphone permission is required", Toast.LENGTH_SHORT).show()
        }
    }

    fun launchZoyaService() {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasContacts = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val hasPhone = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

        if (hasMic && hasContacts && hasPhone) {
            val intent = Intent(context, ZoyaForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
            serviceStarted = true
            if (!ZoyaOverlayManager.canDrawOverlays(context) &&
                floatingOrbEnabled &&
                !prefs.getBoolean("overlay_prompt_shown", false)
            ) {
                prefs.edit().putBoolean("overlay_prompt_shown", true).apply()
                showOverlayPermissionDialog = true
            }
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.CALL_PHONE
                )
            )
        }
    }

    fun handleCenterMicTap() {
        when {
            isFreeTrial && freeTrialRemainingMs <= 0L -> {
                ZoyaLicenseController.openLicenseActivation(
                    context,
                    reason = "Apnar 10 minute free voice trial shesh hoye geche. License Key buy kore activate korun."
                )
            }
            !aiEnabledByOwner -> {
                Toast.makeText(context, "Owner ne AI service abhi OFF kar rakha hai", Toast.LENGTH_SHORT).show()
                ZoyaLicenseController.refreshLiveStatus(context, force = true)
            }
            apiKey.isEmpty() -> showApiKeyDialog = true
            !serviceStarted -> launchZoyaService()
            isZoyaPaused -> {
                val active = ZoyaForegroundService.activeService
                if (active != null) active.resumeZoyaInBackground() else launchZoyaService()
            }
            zoyaState == ZoyaState.IDLE -> {
                val active = ZoyaForegroundService.activeService
                if (active != null) active.reconnectSession() else launchZoyaService()
            }
            else -> {
                val active = ZoyaForegroundService.activeService
                if (active != null && ZoyaWakeWordEngine.isEnabled(context)) {
                    active.pauseZoyaInBackground()
                    Toast.makeText(
                        context,
                        "Zoya ghumacche \uD83D\uDE34 — 'Hey Jervis' bolo",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    context.stopService(Intent(context, ZoyaForegroundService::class.java))
                    serviceStarted = false
                }
            }
        }
    }

    fun isSleepCommand(command: String): Boolean {
        val lower = command.lowercase().trim()
        return lower.contains("ghumao") ||
            lower.contains("gomaw") ||
            lower.contains("ghumiye") ||
            lower.contains("ghumate") ||
            lower.contains("chole jao") ||
            lower.contains("sole jao") ||
            lower.contains("ekhon jao") ||
            lower.contains("go to sleep") ||
            lower.contains("sleep mode") ||
            lower.contains("bye zoya") ||
            lower.contains("tata zoya")
    }

    fun isFreeConversationCommand(command: String): Boolean {
        val lower = command.lowercase()
        return isSleepCommand(lower) ||
            lower.contains("kemon acho") ||
            lower.contains("developer ke") ||
            lower.contains("গল্প koro") ||
            lower.contains("website")
    }

    fun sendCommandOrWake(command: String) {
        val normalized = command.trim()
        if (normalized.isEmpty()) return
        if (isSleepCommand(normalized)) {
            val active = ZoyaForegroundService.activeService
            if (active != null && !isZoyaPaused && zoyaState != ZoyaState.IDLE) {
                active.sendTextMessage(normalized)
            } else {
                com.example.overlay.ZoyaOverlayManager.hide()
                active?.pauseZoyaInBackground()
                Toast.makeText(
                    context,
                    "Zoya ghumacche \uD83D\uDE34 — 'Hey Jervis' bolo",
                    Toast.LENGTH_SHORT
                ).show()
            }
            return
        }
        if (isFreeTrial && !isFreeConversationCommand(normalized)) {
            lockedFeaturePrompt = "Zoya Pro Features (Kotha bola chara baki sob feature)"
            return
        }
        if (!aiEnabledByOwner) {
            Toast.makeText(context, "Owner ne AI service abhi OFF kar rakha hai", Toast.LENGTH_SHORT).show()
            ZoyaLicenseController.refreshLiveStatus(context, force = true)
            return
        }
        val lower = normalized.lowercase()
        if (lower == "screen share on koro" || lower == "start screen share") {
            if (isFreeTrial) {
                lockedFeaturePrompt = "Live Screen Share (Pro Feature)"
                return
            }
            if (apiKey.isEmpty()) {
                showApiKeyDialog = true
                return
            }
            if (ZoyaForegroundService.activeService == null || zoyaState == ZoyaState.IDLE) {
                launchZoyaService()
            }
            ZoyaScreenShareManager.requestStartScreenShare(context)
            return
        }
        if (lower == "screen share off koro" || lower == "stop screen share") {
            ZoyaScreenShareManager.stopScreenShare(notifyAi = true)
            Toast.makeText(context, "Screen Share OFF", Toast.LENGTH_SHORT).show()
            return
        }
        val activeService = ZoyaForegroundService.activeService
        if (activeService != null && zoyaState != ZoyaState.IDLE) {
            activeService.sendTextMessage(normalized)
            Toast.makeText(context, "Sent to Zoya", Toast.LENGTH_SHORT).show()
        } else if (apiKey.isEmpty()) {
            showApiKeyDialog = true
        } else {
            launchZoyaService()
            Toast.makeText(context, "Waking Zoya...", Toast.LENGTH_SHORT).show()
        }
    }

    val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianAuroraBackdrop(state = zoyaState)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
            ) {
                if (!aiEnabledByOwner && !isFreeTrial) {
                    Surface(
                        color = AmberWarm.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AmberWarm.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "AI Service Paused by Owner",
                                style = MaterialTheme.typography.labelMedium,
                                color = AmberWarm,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Refresh",
                                style = MaterialTheme.typography.labelMedium,
                                color = PearlWhite,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        ZoyaLicenseController.refreshLiveStatus(context, force = true)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (isScreenSharing) {
                    Surface(
                        color = EmeraldGlow.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                ZoyaScreenShareManager.stopScreenShare(notifyAi = true)
                                Toast.makeText(context, "Screen Share OFF", Toast.LENGTH_SHORT).show()
                            }
                            .testTag("home_screen_share_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ScreenShare,
                                    contentDescription = "Screen Share Live",
                                    tint = EmeraldGlow,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Screen Share ON (#$screenShareFrames) • Zoya screen dekhche",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldGlow,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "STOP",
                                style = MaterialTheme.typography.labelSmall,
                                color = PearlWhite,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }

                if (isFindMyPhoneActive) {
                    Surface(
                        color = CrimsonSoft.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, CrimsonSoft),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                ZoyaExtraPowerFeatures.stopFindMyPhoneSiren(context)
                                Toast.makeText(context, "Find My Phone Siren Stopped", Toast.LENGTH_SHORT).show()
                            }
                            .testTag("home_find_my_phone_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Find My Phone Siren & Flashlight ON • Tap to Stop",
                                style = MaterialTheme.typography.labelMedium,
                                color = PearlWhite,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "STOP",
                                style = MaterialTheme.typography.labelSmall,
                                color = CrimsonSoft,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                if (unseenIntruderCount > 0) {
                    Surface(
                        color = CrimsonSoft.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, CrimsonSoft),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                pendingSettingsDetailPage = SettingsDetailPage.INTRUDER_SELFIE
                                activeSubScreen = ZoyaSubScreen.SETTINGS
                            }
                            .testTag("home_intruder_alert_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "🚨 Intruder Alert: $unseenIntruderCount bhul password chobi • Tap kore Vault dekho",
                                style = MaterialTheme.typography.labelMedium,
                                color = PearlWhite,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "VIEW",
                                style = MaterialTheme.typography.labelSmall,
                                color = CrimsonSoft,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                if (isAntiTheftArmed || isTouchGuardArmed || isClapWhistleActive || isReelsAutoScrollRunning || isAutoReplyEnabled) {
                    Surface(
                        color = AuroraViolet.copy(alpha = 0.20f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AuroraViolet.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (isAntiTheftArmed) {
                                    ZoyaCyberPowerManager.setAntiTheftGuard(context, false)
                                }
                                if (isTouchGuardArmed) {
                                    com.example.features.ZoyaTouchGuardManager.setTouchGuardArmed(
                                        context,
                                        armed = false,
                                        fromVoice = false
                                    )
                                }
                                if (isClapWhistleActive) {
                                    ZoyaRemoteBluetoothLightManager.setClapWhistleFinderEnabled(context, false)
                                }
                                if (isReelsAutoScrollRunning) {
                                    com.example.features.ZoyaReelsAutoScrollManager.setAutoScrollEnabled(
                                        context,
                                        enabled = false
                                    )
                                }
                                if (isAutoReplyEnabled) {
                                    com.example.features.ZoyaAutoReplyManager.setAutoReplyEnabled(
                                        context,
                                        enabled = false
                                    )
                                }
                                Toast.makeText(context, "Active Guards / Auto-Reply Stopped", Toast.LENGTH_SHORT).show()
                            }
                            .testTag("home_cyber_guard_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val activeLabels = buildList {
                                if (isTouchGuardArmed) add("Touch Guard ARMED")
                                if (isAntiTheftArmed) add("Anti-Theft ARMED")
                                if (isAutoReplyEnabled) add("WhatsApp Auto-Reply ON")
                                if (isClapWhistleActive) add("Clap & Whistle Finder ON")
                                if (isReelsAutoScrollRunning) add("Reels Auto-Scroll ON")
                            }
                            Text(
                                text = "${activeLabels.joinToString(" • ")} • Tap to Off",
                                style = MaterialTheme.typography.labelMedium,
                                color = PearlWhite,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "STOP",
                                style = MaterialTheme.typography.labelSmall,
                                color = SkyGlowLight,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                if (isBossWelcomeSpeaking) {
                    Surface(
                        color = SkyGlowPrimary.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.2.dp, SkyGlowLight.copy(alpha = 0.72f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                VoicePreviewPlayer.stopPreview()
                                bossWelcomeAudioLevel = 0f
                                isBossWelcomeSpeaking = false
                            }
                            .testTag("home_boss_welcome_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 13.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = EmeraldGlow,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Welcome Boss! Apnar mobile ekhon pura hacking level-er — ja kaj lagbe sudhu amake bolben, mobile-e hat deyar-o dorkar nei!",
                                style = MaterialTheme.typography.labelMedium,
                                color = PearlWhite,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                val activeUpdateRelease = availableRelease
                val showBanner = activeUpdateRelease != null &&
                    !showUpdateDialog &&
                    (activeUpdateRelease.isMandatory ||
                        (!bannerDismissedForSession && !ZoyaInAppUpdateManager.isVersionSkipped(context, activeUpdateRelease.tagName)))
                AnimatedVisibility(visible = showBanner && activeUpdateRelease != null) {
                    activeUpdateRelease?.let { rel ->
                        InAppUpdateBanner(
                            versionTag = rel.tagName,
                            isMandatory = rel.isMandatory,
                            downloadState = updateDownloadState,
                            onOpenUpdate = { showUpdateDialog = true },
                            onDismiss = { bannerDismissedForSession = true },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }

                // Main Content Area above the Floating Dock
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when (currentTab) {
                        ZoyaTab.HOME -> HomeTabContent(
                            zoyaState = if (isBossWelcomeSpeaking) ZoyaState.SPEAKING else zoyaState,
                            audioLevelProvider = {
                                if (isBossWelcomeSpeaking) {
                                    maxOf(bossWelcomeAudioLevel, 0.36f)
                                } else {
                                    ZoyaForegroundService.audioLevelFlow.value
                                }
                            },
                            serviceStarted = serviceStarted,
                            isZoyaPaused = if (isBossWelcomeSpeaking) false else isZoyaPaused,
                            currentEmotion = currentEmotion,
                            isFreeTrial = isFreeTrial,
                            freeTrialRemainingMs = freeTrialRemainingMs,
                            proUserEmail = fullLicenseState?.userEmail,
                            onUnlockPro = {
                                ZoyaLicenseController.openLicenseActivation(context)
                            },
                            promptDraft = promptDraft,
                            onPromptChange = { promptDraft = it },
                            onSendPrompt = {
                                val text = promptDraft.trim()
                                if (text.isNotEmpty()) {
                                    sendCommandOrWake(text)
                                    promptDraft = ""
                                }
                            },
                            onTriggerCommand = { cmd -> sendCommandOrWake(cmd) },
                            onOpenNotifications = { activeSubScreen = ZoyaSubScreen.NOTIFICATIONS },
                            hasUnreadNotifications = hasUnreadNotifications,
                            onOpenMenu = { showMenu = true },
                            onOpenPersonal = { activeSubScreen = ZoyaSubScreen.PERSONAL },
                            onOpenAgentTeam = { activeSubScreen = ZoyaSubScreen.AGENT_TEAM },
                            onCheckUpdates = {
                                val currentRes = updateResult
                                if (currentRes is UpdateCheckResult.Success && currentRes.release.isUpdateAvailable) {
                                    showUpdateDialog = true
                                } else {
                                    triggerUpdateCheck()
                                }
                            },
                            availableUpdateTag = availableUpdateTag
                        )

                        ZoyaTab.SCAN -> ZoyaVisionTabContent(
                            zoyaState = zoyaState,
                            serviceStarted = serviceStarted,
                            apiKeyMissing = apiKey.isEmpty(),
                            onStartVoiceSession = {
                                if (!aiEnabledByOwner) {
                                    Toast.makeText(context, "Owner ne AI service abhi OFF kar rakha hai", Toast.LENGTH_SHORT).show()
                                } else {
                                    val active = ZoyaForegroundService.activeService
                                    if (active != null && serviceStarted) {
                                        active.reconnectSession()
                                    } else {
                                        launchZoyaService()
                                    }
                                }
                            },
                            onRequestApiKey = { showApiKeyDialog = true },
                            onOpenTools = {
                                requireFullLicenseOrRun("Mobile Control Commands") {
                                    activeSubScreen = ZoyaSubScreen.TOOLS
                                }
                            }
                        )

                        ZoyaTab.PERSONA -> ZoyaBrainTabContent(
                            onRefreshLiveBrain = {
                                ZoyaForegroundService.activeService?.refreshSession()
                            }
                        )

                        ZoyaTab.CHAT -> ChatTabContent(
                            promptDraft = promptDraft,
                            onPromptChange = { promptDraft = it },
                            isImeVisible = isImeVisible,
                            onSendPrompt = {
                                val text = promptDraft.trim()
                                if (text.isNotEmpty()) {
                                    if (!aiEnabledByOwner) {
                                        Toast.makeText(context, "Owner ne AI service abhi OFF kar rakha hai", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val hasKey = ZoyaChatGptManager.resolveApiKey(context).isNotEmpty()
                                        if (!hasKey) {
                                            Toast.makeText(
                                                context,
                                                "Gemini API Key add koro",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            showApiKeyDialog = true
                                        } else {
                                            ZoyaChatGptManager.sendUserMessage(context, text)
                                            promptDraft = ""
                                        }
                                    }
                                }
                            }
                        )
                    }
                }

                // Signature Floating Bottom Curved Dock — collapses while typing so chat stays fully visible
                AnimatedVisibility(
                    visible = !isImeVisible,
                    enter = fadeIn(tween(150)) + expandVertically(expandFrom = Alignment.Bottom),
                    exit = fadeOut(tween(90)) + shrinkVertically(shrinkTowards = Alignment.Bottom)
                ) {
                    BottomFloatingDock(
                        currentTab = currentTab,
                        zoyaState = zoyaState,
                        serviceStarted = serviceStarted,
                        apiKeyMissing = apiKey.isEmpty(),
                        isFreeTrialLocked = false,
                        onSelectTab = { tab -> currentTab = tab },
                        onCenterMicClick = {
                            if (isBossWelcomeSpeaking) {
                                VoicePreviewPlayer.stopPreview()
                                bossWelcomeAudioLevel = 0f
                                isBossWelcomeSpeaking = false
                            }
                            handleCenterMicTap()
                        }
                    )
                }
            }
        }

        ZoyaSettingsDrawer(
            visible = showMenu,
            availableUpdateTag = availableUpdateTag,
            hasUnreadNotifications = hasUnreadNotifications,
            isFreeTrial = isFreeTrial,
            onDismiss = { showMenu = false },
            onOpenPersonal = { activeSubScreen = ZoyaSubScreen.PERSONAL },
            onOpenVoiceEngine = { activeSubScreen = ZoyaSubScreen.VOICE_ENGINE },
            onOpenAgentTeam = { activeSubScreen = ZoyaSubScreen.AGENT_TEAM },
            onOpenAllFeaturesGuide = { activeSubScreen = ZoyaSubScreen.ALL_FEATURES_GUIDE },
            onOpenAllPermissions = { activeSubScreen = ZoyaSubScreen.ALL_PERMISSIONS },
            onOpenSettings = { activeSubScreen = ZoyaSubScreen.SETTINGS },
            onOpenApiKey = { showApiKeyDialog = true },
            onOpenAppUpdate = {
                if (updateResult is UpdateCheckResult.Idle || updateResult is UpdateCheckResult.Error) {
                    triggerUpdateCheck()
                } else {
                    showUpdateDialog = true
                }
            },
            onOpenNotifications = { activeSubScreen = ZoyaSubScreen.NOTIFICATIONS },
            onOpenRules = { showRulesDialog = true },
            onOpenAbout = { showAboutDialog = true }
        )

        AnimatedContent(
            targetState = activeSubScreen,
            transitionSpec = {
                if (targetState != ZoyaSubScreen.NONE && initialState == ZoyaSubScreen.NONE) {
                    (slideInHorizontally(
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                        initialOffsetX = { it / 4 }
                    ) + fadeIn(tween(180)) + scaleIn(
                        initialScale = 0.97f,
                        animationSpec = tween(220, easing = FastOutSlowInEasing)
                    )) togetherWith fadeOut(tween(130))
                } else if (targetState == ZoyaSubScreen.NONE && initialState != ZoyaSubScreen.NONE) {
                    fadeIn(tween(150)) togetherWith (slideOutHorizontally(
                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                        targetOffsetX = { it / 4 }
                    ) + fadeOut(tween(170)) + scaleOut(
                        targetScale = 0.97f,
                        animationSpec = tween(200, easing = FastOutSlowInEasing)
                    ))
                } else {
                    (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { it / 5 } +
                        fadeIn(tween(170))) togetherWith
                        (slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -it / 6 } +
                            fadeOut(tween(130)))
                }
            },
            label = "subScreen120fpsTransition"
        ) { screen ->
            when (screen) {
                ZoyaSubScreen.ALL_FEATURES_GUIDE -> ZoyaAllFeaturesGuideScreen(
                    isFreeTrial = isFreeTrial,
                    onRunCommand = { cmd ->
                        if (isFreeTrial && !isFreeConversationCommand(cmd)) {
                            lockedFeaturePrompt = "Zoya Pro Features (Kotha bola chara baki sob feature)"
                        } else {
                            activeSubScreen = ZoyaSubScreen.NONE
                            sendCommandOrWake(cmd)
                        }
                    },
                    onUnlockPro = {
                        ZoyaLicenseController.openLicenseActivation(
                            context,
                            reason = "Kotha bola chara Zoya-r baki sob Romantic, Cyber o Control feature use korte Pro License Key activate korun."
                        )
                    },
                    onBack = { activeSubScreen = ZoyaSubScreen.NONE }
                )
                ZoyaSubScreen.VOICE_ENGINE -> VoiceEngineScreen(
                    onBack = { activeSubScreen = ZoyaSubScreen.NONE }
                )
                ZoyaSubScreen.AGENT_TEAM -> ZoyaAgentTeamScreen(
                    onOpenApiKey = { showApiKeyDialog = true },
                    onBack = { activeSubScreen = ZoyaSubScreen.NONE }
                )
                ZoyaSubScreen.PERSONAL -> PersonalSettingsScreen(
                    initialApiKey = apiKey,
                    onApiKeySaved = { saved ->
                        apiKey = saved.ifEmpty { buildConfigKey }
                    },
                    onBack = { activeSubScreen = ZoyaSubScreen.NONE }
                )
                ZoyaSubScreen.SETTINGS -> ZoyaSettingsScreen(
                    floatingOrbEnabled = floatingOrbEnabled,
                    hasOverlayPermission = hasOverlayPermission,
                    permissionsSummary = permissionsSummary,
                    isFreeTrial = isFreeTrial,
                    initialDetailPage = pendingSettingsDetailPage,
                    onUnlockPro = { featureName ->
                        lockedFeaturePrompt = featureName
                    },
                    onToggleFloatingOrb = { next ->
                        floatingOrbEnabled = next
                        ZoyaOverlayManager.setFloatingOrbEnabled(context, next)
                    },
                    onRequestOverlayPermission = {
                        ZoyaOverlayManager.openOverlayPermissionSettings(context)
                    },
                    onOpenPersonal = { activeSubScreen = ZoyaSubScreen.PERSONAL },
                    onOpenVoiceEngine = { activeSubScreen = ZoyaSubScreen.VOICE_ENGINE },
                    onOpenAllPermissions = { activeSubScreen = ZoyaSubScreen.ALL_PERMISSIONS },
                    onOpenAllFeaturesGuide = { activeSubScreen = ZoyaSubScreen.ALL_FEATURES_GUIDE },
                    onOpenApiKey = { showApiKeyDialog = true },
                    onOpenAppUpdate = {
                        if (updateResult is UpdateCheckResult.Idle || updateResult is UpdateCheckResult.Error) {
                            triggerUpdateCheck()
                        } else {
                            showUpdateDialog = true
                        }
                    },
                    onOpenNotifications = { activeSubScreen = ZoyaSubScreen.NOTIFICATIONS },
                    onOpenBrain = {
                        activeSubScreen = ZoyaSubScreen.NONE
                        currentTab = ZoyaTab.PERSONA
                    },
                    onBack = {
                        pendingSettingsDetailPage = SettingsDetailPage.HUB
                        activeSubScreen = ZoyaSubScreen.NONE
                    }
                )
                ZoyaSubScreen.ALL_PERMISSIONS -> AllPermissionsScreen(
                    onBack = {
                        permissionsSummary = countGrantedPermissions(context)
                        hasOverlayPermission = ZoyaOverlayManager.canDrawOverlays(context)
                        activeSubScreen = ZoyaSubScreen.SETTINGS
                    }
                )
                ZoyaSubScreen.TOOLS -> ToolsSubScreen(
                    isFreeTrial = isFreeTrial,
                    onRunCommand = { cmd -> sendCommandOrWake(cmd) },
                    onOpenAccessibility = {
                        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        context.startActivity(intent)
                    },
                    onOpenApiKey = { showApiKeyDialog = true },
                    onCheckUpdates = { triggerUpdateCheck() },
                    onBack = { activeSubScreen = ZoyaSubScreen.NONE }
                )
                ZoyaSubScreen.NOTIFICATIONS -> {
                    val displayLicenseState = fullLicenseState ?: ZoyaLicenseGateState.Unlocked(
                        userEmail = "Free 10-Min Trial (${ZoyaFreeTrialManager.formatCountdown(freeTrialRemainingMs)} left)",
                        subscription = com.example.license.ZoyaSubscriptionInfo(
                            planName = "Free Trial (Mobile Control Locked)",
                            status = "trial"
                        ),
                        remoteConfig = com.example.license.ZoyaRemoteConfig(aiServiceEnabled = true),
                        announcements = emptyList(),
                        lastVerifiedAtMs = System.currentTimeMillis()
                    )
                    ZoyaNotificationsScreen(
                        licenseState = displayLicenseState,
                        isZoyaRunning = serviceStarted || ZoyaForegroundService.activeService != null,
                        isZoyaPaused = isZoyaPaused,
                        availableUpdateTag = availableUpdateTag,
                        onToggleBackgroundZoya = { turnOn ->
                            if (turnOn) {
                                if (!aiEnabledByOwner) {
                                    Toast.makeText(context, "Owner ne AI service abhi OFF kar rakha hai", Toast.LENGTH_SHORT).show()
                                } else if (apiKey.isEmpty()) {
                                    showApiKeyDialog = true
                                } else {
                                    val active = ZoyaForegroundService.activeService
                                    if (active != null) {
                                        active.resumeZoyaInBackground()
                                    } else {
                                        launchZoyaService()
                                    }
                                }
                            } else {
                                val active = ZoyaForegroundService.activeService
                                if (active != null) {
                                    active.pauseZoyaInBackground()
                                } else {
                                    serviceStarted = false
                                }
                            }
                        },
                        onCheckAppUpdates = {
                            if (updateResult is UpdateCheckResult.Idle || updateResult is UpdateCheckResult.Error) {
                                triggerUpdateCheck()
                            } else {
                                showUpdateDialog = true
                            }
                        },
                        onRefreshServer = {
                            if (isFreeTrial) {
                                ZoyaLicenseController.openLicenseActivation(context)
                            } else {
                                ZoyaLicenseController.refreshLiveStatus(context, force = true)
                                Toast.makeText(context, "Syncing with Zoya Server...", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onLogoutLicense = {
                            if (isFreeTrial) {
                                ZoyaLicenseController.openLicenseActivation(context)
                            } else {
                                ZoyaLicenseController.logout(context)
                            }
                        },
                        onBack = { activeSubScreen = ZoyaSubScreen.NONE }
                    )
                }
                ZoyaSubScreen.NONE -> {}
            }
        }
    }

    if (showApiKeyDialog) {
        var tempKey by remember { mutableStateOf(apiKey) }
        AlertDialog(
            containerColor = ObsidianElevated,
            titleContentColor = PearlWhite,
            textContentColor = SilverMuted,
            onDismissRequest = { showApiKeyDialog = false },
            title = {
                Text(
                    text = "Gemini API Key",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PearlWhite
                )
            },
            text = {
                Column {
                    Text(
                        text = "Enter your Gemini API key ('AIza...' or 'AQ.') to activate streaming voice and chat.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextField(
                        value = tempKey,
                        onValueChange = { tempKey = it },
                        placeholder = { Text("AIza... / AQ....") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        trailingIcon = {
                            if (tempKey.isNotEmpty()) {
                                IconButton(onClick = { tempKey = "" }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Clear,
                                        contentDescription = "Clear key"
                                    )
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Get your Gemini API key",
                        style = MaterialTheme.typography.labelMedium,
                        color = SkyGlowLight,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey"))
                                context.startActivity(intent)
                            }
                            .padding(vertical = 4.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = VoicePreviewPlayer.sanitizeApiKey(tempKey)
                        if (cleaned.isNotEmpty() && !VoicePreviewPlayer.isValidGeminiKey(cleaned)) {
                            Toast.makeText(context, "Valid Gemini key ('AIza...' ya 'AQ.') paste karo", Toast.LENGTH_SHORT).show()
                            return@TextButton
                        }
                        prefs.edit().putString("api_key", cleaned).apply()
                        apiKey = cleaned.ifEmpty { buildConfigKey }
                        ZoyaChatGptManager.syncKeyState(context)
                        showApiKeyDialog = false
                    }
                ) {
                    Text("Save", color = SkyGlowLight)
                }
            },
            dismissButton = {
                TextButton(onClick = { showApiKeyDialog = false }) {
                    Text("Cancel", color = SilverMuted)
                }
            }
        )
    }

    if (showUpdateDialog) {
        AppUpdateCardDialog(
            result = updateResult,
            downloadState = updateDownloadState,
            lastCheckedAtMs = updateLastCheckedMs,
            autoCheckEnabled = updateAutoCheckEnabled,
            onToggleAutoCheck = { enabled ->
                ZoyaInAppUpdateManager.setAutoCheckEnabled(context, enabled)
            },
            onCheckNow = { triggerUpdateCheck(autoShowOnlyIfAvailable = false) },
            onStartDownload = { rel ->
                ZoyaInAppUpdateManager.startInAppDownload(context, rel)
            },
            onCancelDownload = {
                ZoyaInAppUpdateManager.cancelActiveDownload(context)
            },
            onOpenDownloads = {
                ZoyaInAppUpdateManager.openDownloadsApp(context)
            },
            onOpenUrl = { url ->
                ZoyaInAppUpdateManager.openSafeExternalUrl(context, url)
            },
            onSkipVersion = { tag ->
                ZoyaInAppUpdateManager.skipVersion(context, tag)
                bannerDismissedForSession = true
                showUpdateDialog = false
            },
            onDismiss = {
                if (availableRelease?.isMandatory != true) {
                    showUpdateDialog = false
                }
            }
        )
    }

    if (showRulesDialog) {
        ZoyaRulesDialog(onDismiss = { showRulesDialog = false })
    }

    if (showAboutDialog) {
        AboutZoyaDialog(onDismiss = { showAboutDialog = false })
    }

    if (showOverlayPermissionDialog) {
        FloatingOrbPermissionDialog(
            onAllow = {
                showOverlayPermissionDialog = false
                ZoyaOverlayManager.openOverlayPermissionSettings(context)
            },
            onDismiss = { showOverlayPermissionDialog = false }
        )
    }

    lockedFeaturePrompt?.let { featureTitle ->
        AlertDialog(
            containerColor = ObsidianElevated,
            titleContentColor = PearlWhite,
            textContentColor = SilverMuted,
            onDismissRequest = { lockedFeaturePrompt = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "License key required",
                    tint = AmberWarm
                )
            },
            title = {
                Text(
                    text = "License Key Required",
                    style = MaterialTheme.typography.titleLarge,
                    color = PearlWhite,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Free trial-e shudhu Zoya-r sathe kotha bola free. Kotha bola chara baki sob Romantic, Cyber, Screen Share o Mobile Control feature shudhu Zoya Pro License Key-te paben.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PearlWhite
                    )
                    Text(
                        text = "Free 10-minute voice trial (${ZoyaFreeTrialManager.formatCountdown(freeTrialRemainingMs)} baki ache). Pro License Key activate kore sob 38+ feature unlock korun!",
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverMuted
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        lockedFeaturePrompt = null
                        ZoyaLicenseController.openLicenseActivation(
                            context,
                            reason = "$featureTitle unlock korte apnar License Key din."
                        )
                    },
                    modifier = Modifier.testTag("dialog_activate_license_button")
                ) {
                    Text("Activate Key", color = SkyGlowLight, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            lockedFeaturePrompt = null
                            openLicenseWebsite(context)
                        },
                        modifier = Modifier.testTag("dialog_buy_license_button")
                    ) {
                        Text("Buy Key", color = EmeraldGlow, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { lockedFeaturePrompt = null }) {
                        Text("Later", color = SilverMuted)
                    }
                }
            }
        )
    }

    romanticOverlayState?.let { romanticState ->
        Surface(
            color = ObsidianDeep.copy(alpha = 0.88f),
            modifier = Modifier
                .fillMaxSize()
                .clickable { ZoyaRomanticFeaturesManager.dismissRomanticOverlay() }
                .testTag("romantic_heart_overlay")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                RoseSilk.copy(alpha = if (romanticState.isCandlelightDate) 0.42f else 0.34f),
                                AmberWarm.copy(alpha = if (romanticState.isCandlelightDate) 0.22f else 0.08f),
                                Color.Transparent
                            )
                        )
                    )
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = ObsidianElevated.copy(alpha = 0.94f),
                    border = BorderStroke(1.5.dp, RoseSilk.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = "Romantic Heartbeat",
                            tint = RoseSilk,
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = romanticState.title,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                        Text(
                            text = romanticState.subtitle,
                            style = MaterialTheme.typography.bodyLarge,
                            color = SilverMuted
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        SoftClayPillButton(
                            label = "Close Love Mode",
                            icon = Icons.Rounded.Favorite,
                            modifier = Modifier.width(190.dp),
                            onClick = { ZoyaRomanticFeaturesManager.dismissRomanticOverlay() }
                        )
                    }
                }
            }
        }
    }

    ZoyaChargingOverlay(
        state = chargingAnimState,
        onDismiss = { com.example.overlay.ZoyaChargingAnimationManager.dismiss() }
    )
}

@Composable
private fun HomeTabContent(
    zoyaState: ZoyaState,
    audioLevelProvider: () -> Float,
    serviceStarted: Boolean,
    isZoyaPaused: Boolean,
    currentEmotion: EmotionalTone,
    isFreeTrial: Boolean,
    freeTrialRemainingMs: Long,
    proUserEmail: String?,
    onUnlockPro: () -> Unit,
    promptDraft: String,
    onPromptChange: (String) -> Unit,
    onSendPrompt: () -> Unit,
    onTriggerCommand: (String) -> Unit,
    onOpenNotifications: () -> Unit,
    hasUnreadNotifications: Boolean,
    onOpenMenu: () -> Unit,
    onOpenPersonal: () -> Unit = {},
    onOpenAgentTeam: () -> Unit = {},
    onCheckUpdates: () -> Unit,
    availableUpdateTag: String?
) {
    val context = LocalContext.current
    val localPrefs = remember(context) {
        context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
    }
    var savedUserName by remember {
        mutableStateOf(localPrefs.getString("user_name", "")?.trim().orEmpty())
    }
    val lifecycleOwnerHome = LocalLifecycleOwner.current
    DisposableEffect(localPrefs, lifecycleOwnerHome) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == "user_name") {
                savedUserName = prefs.getString("user_name", "")?.trim().orEmpty()
            }
        }
        val lifecycleObs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                savedUserName = localPrefs.getString("user_name", "")?.trim().orEmpty()
            }
        }
        localPrefs.registerOnSharedPreferenceChangeListener(listener)
        lifecycleOwnerHome.lifecycle.addObserver(lifecycleObs)
        savedUserName = localPrefs.getString("user_name", "")?.trim().orEmpty()
        onDispose {
            localPrefs.unregisterOnSharedPreferenceChangeListener(listener)
            lifecycleOwnerHome.lifecycle.removeObserver(lifecycleObs)
        }
    }

    // Real-time ticking clock + live battery telemetry (lightweight 10s cadence for 90fps UI)
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var batteryPercent by remember { mutableIntStateOf(80) }
    var isCharging by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            runCatching {
                val batteryIntent = context.applicationContext.registerReceiver(
                    null,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED)
                )
                val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = (batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
                if (level >= 0) {
                    batteryPercent = ((level * 100f) / scale).toInt().coerceIn(0, 100)
                }
                val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
            delay(10_000L)
        }
    }

    val calendar = remember(nowMillis) {
        Calendar.getInstance().apply { timeInMillis = nowMillis }
    }
    val dayNumber = remember(nowMillis) { SimpleDateFormat("d", Locale.getDefault()).format(calendar.time) }
    val dayMonthText = remember(nowMillis) { SimpleDateFormat("EEE, MMM", Locale.getDefault()).format(calendar.time) }
    val timeText = remember(nowMillis) { SimpleDateFormat("hh:mm", Locale.getDefault()).format(calendar.time) }
    val amPmText = remember(nowMillis) { SimpleDateFormat("a", Locale.getDefault()).format(calendar.time) }

    val greetingLabel = remember(nowMillis) {
        when (calendar.get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning,"
            in 12..16 -> "Good afternoon,"
            in 17..20 -> "Good evening,"
            else -> "Good night,"
        }
    }

    val customerName = remember(savedUserName, proUserEmail) {
        if (savedUserName.isNotEmpty()) {
            savedUserName
        } else {
            val emailPrefix = proUserEmail?.substringBefore("@")?.trim().orEmpty()
            if (emailPrefix.isNotEmpty()) {
                emailPrefix.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            } else {
                "Boss"
            }
        }
    }

    val stateAccent by animateColorAsState(
        targetValue = when {
            isZoyaPaused -> AuroraViolet
            zoyaState == ZoyaState.SPEAKING -> EmeraldGlow
            else -> SkyGlowPrimary
        },
        animationSpec = tween(420),
        label = "homeAccent"
    )

    val moodAccent by animateColorAsState(
        targetValue = when (currentEmotion) {
            EmotionalTone.NEUTRAL -> RoseSilk
            EmotionalTone.HAPPY -> ChampagneGold
            EmotionalTone.SAD -> SkyGlowLight
            EmotionalTone.STRESSED -> AuroraTeal
            EmotionalTone.TIRED -> AuroraViolet
            EmotionalTone.GRATEFUL -> EmeraldGlow
        },
        animationSpec = tween(420),
        label = "moodAccent"
    )

    val batteryAccent = when {
        isCharging -> EmeraldGlow
        batteryPercent <= 20 -> AmberWarm
        else -> AuroraTeal
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Grouped Top Section so Greeting + User Name stays cleanly anchored at the top
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top Header: Liquid-Water Crystal Zoya Logo + "ZOYA" / "ASSISTANT • AQUA" on Left, Water-Droplet 3-dot Menu on Right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .shadow(
                                elevation = 14.dp,
                                shape = RoundedCornerShape(18.dp),
                                ambientColor = SkyGlowLight.copy(alpha = 0.55f),
                                spotColor = AuroraTeal.copy(alpha = 0.55f)
                            )
                            .clip(RoundedCornerShape(18.dp))
                            .border(
                                width = 1.4.dp,
                                brush = Brush.linearGradient(
                                    listOf(
                                        PearlWhite.copy(alpha = 0.78f),
                                        SkyGlowLight.copy(alpha = 0.72f),
                                        AuroraTeal.copy(alpha = 0.58f)
                                    )
                                ),
                                shape = RoundedCornerShape(18.dp)
                            )
                            .clickable(onClick = onOpenMenu),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.zoya_brand_logo),
                            contentDescription = "Zoya Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        // Specular water-droplet top-left meniscus glint over logo glass
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        PearlWhite.copy(alpha = 0.30f),
                                        Color.Transparent
                                    ),
                                    center = Offset(size.width * 0.22f, size.height * 0.18f),
                                    radius = size.minDimension * 0.45f
                                ),
                                center = Offset(size.width * 0.22f, size.height * 0.18f),
                                radius = size.minDimension * 0.45f
                            )
                        }
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "ZOYA",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 23.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.7.sp
                                ),
                                color = PearlWhite
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(
                                                SkyGlowLight.copy(alpha = 0.22f),
                                                AuroraTeal.copy(alpha = 0.18f)
                                            )
                                        )
                                    )
                                    .border(
                                        0.8.dp,
                                        SkyGlowLight.copy(alpha = 0.45f),
                                        RoundedCornerShape(50)
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.WaterDrop,
                                        contentDescription = null,
                                        tint = SkyGlowLight,
                                        modifier = Modifier.size(10.dp)
                                    )
                                    Text(
                                        text = "AQUA",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            letterSpacing = 0.8.sp
                                        ),
                                        color = SkyGlowLight
                                    )
                                }
                            }
                        }
                        Text(
                            text = "ASSISTANT",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 2.8.sp
                            ),
                            color = SkyGlowLight.copy(alpha = 0.88f)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = onOpenAgentTeam,
                        color = AuroraViolet.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.2.dp, AuroraViolet.copy(alpha = 0.60f)),
                        modifier = Modifier
                            .size(52.dp)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(18.dp))
                            .testTag("home_agent_team_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Groups,
                                contentDescription = "Agent Team Room",
                                tint = PearlWhite,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                    }

                    val menuButtonInteraction = remember { MutableInteractionSource() }
                    val isMenuBtnPressed by menuButtonInteraction.collectIsPressedAsState()
                    val menuBtnScale by animateFloatAsState(
                        targetValue = if (isMenuBtnPressed) 0.90f else 1f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 850f),
                        label = "menuBtnScale"
                    )
                    Surface(
                        onClick = onOpenMenu,
                    interactionSource = menuButtonInteraction,
                    color = Color.Transparent,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(
                        1.2.dp,
                        Brush.verticalGradient(
                            listOf(
                                PearlWhite.copy(alpha = 0.48f),
                                SkyGlowLight.copy(alpha = 0.34f),
                                AuroraTeal.copy(alpha = 0.18f)
                            )
                        )
                    ),
                    modifier = Modifier
                        .size(52.dp)
                        .minimumInteractiveComponentSize()
                        .graphicsLayer {
                            scaleX = menuBtnScale
                            scaleY = menuBtnScale
                        }
                        .shadow(
                            elevation = 10.dp,
                            shape = RoundedCornerShape(18.dp),
                            ambientColor = SkyGlowPrimary.copy(alpha = 0.35f),
                            spotColor = SkyGlowLight.copy(alpha = 0.40f)
                        )
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xFF0E2A4A).copy(alpha = 0.86f),
                                    Color(0xFF061529).copy(alpha = 0.94f)
                                )
                            ),
                            RoundedCornerShape(18.dp)
                        )
                        .drawBehind {
                            // Water droplet top meniscus specular highlight
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        SkyGlowLight.copy(alpha = 0.28f),
                                        Color.Transparent
                                    ),
                                    center = Offset(size.width * 0.28f, size.height * 0.20f),
                                    radius = size.minDimension * 0.68f
                                )
                            )
                            drawLine(
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        Color.Transparent,
                                        PearlWhite.copy(alpha = 0.42f),
                                        Color.Transparent
                                    )
                                ),
                                start = Offset(size.width * 0.18f, 2.dp.toPx()),
                                end = Offset(size.width * 0.82f, 2.dp.toPx()),
                                strokeWidth = 1.2.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        .testTag("settings_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Settings",
                            tint = PearlWhite,
                            modifier = Modifier.size(24.dp)
                        )
                        if (hasUnreadNotifications || availableUpdateTag != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 10.dp, end = 10.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldGlow)
                            )
                        }
                    }
                }
                }
            }

            // Second Row: Luminous Liquid-Water Greeting + Personalized User Name
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenPersonal)
                    .testTag("home_user_name_greeting"),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WaterDrop,
                        contentDescription = null,
                        tint = SkyGlowLight.copy(alpha = 0.86f),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = greetingLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = SkyGlowLight.copy(alpha = 0.90f),
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = customerName,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 30.sp,
                        letterSpacing = (-0.6).sp,
                        brush = Brush.horizontalGradient(
                            colors = listOf(PearlWhite, SkyGlowLight, AuroraTeal)
                        )
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Centerpiece Orb suspended above a live 120 FPS Liquid-Water Ripple Pool
        val waterRippleTransition = rememberInfiniteTransition(label = "orbWaterPool")
        val poolWavePhase by waterRippleTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(3800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "poolWavePhase"
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            // Concentric Hydro-Crystal Water Ripples & Droplet Meniscus Halo around the Orb
            Canvas(
                modifier = Modifier.size(236.dp)
            ) {
                val c = center
                val baseR = size.minDimension * 0.34f
                for (i in 0 until 3) {
                    val p = (poolWavePhase + i * 0.333f) % 1f
                    val r = baseR * (1.02f + p * 0.44f)
                    val alpha = (1f - p) * (1f - p) * 0.24f
                    drawCircle(
                        color = stateAccent.copy(alpha = alpha),
                        radius = r,
                        center = c,
                        style = Stroke(width = (1.5f - p * 0.7f).dp.toPx())
                    )
                }
                // Subtle glass-droplet outer meniscus ring
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            PearlWhite.copy(alpha = 0.18f),
                            stateAccent.copy(alpha = 0.14f),
                            Color.Transparent
                        )
                    ),
                    radius = baseR * 1.18f,
                    center = c,
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            ZoyaAuraCore(
                state = zoyaState,
                isPaused = isZoyaPaused,
                audioLevelProvider = audioLevelProvider
            )
        }

        // Live Audio Transcription Pill (shows real-time inputAudioTranscription & outputAudioTranscription)
        val liveTranscriptMessages by ZoyaForegroundService.messages.collectAsState()
        val latestLiveLine = remember(liveTranscriptMessages) {
            liveTranscriptMessages.lastOrNull {
                it.startsWith("You:") || it.startsWith("Zoya:")
            }?.trim().orEmpty()
        }
        if (latestLiveLine.isNotEmpty() && serviceStarted && !isZoyaPaused) {
            val isUserLine = latestLiveLine.startsWith("You:")
            val lineTint = if (isUserLine) SkyGlowLight else EmeraldGlow
            Surface(
                color = Color(0xFF0A213D).copy(alpha = 0.78f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(
                    1.dp,
                    lineTint.copy(alpha = 0.42f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
                    .testTag("home_live_transcript_pill")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isUserLine) Icons.Rounded.Mic else Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = lineTint,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = latestLiveLine,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = PearlWhite,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Lower Luxury Liquid-Water Bento Section (Pro Key directly above Aaj + 3 Water-Glass Cards + Liquid Prompt Capsule)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Pro Key (Buy / Activate) / Pro Unlocked full-width Liquid-Aqua Capsule Bar
            val proCardAccent = if (isFreeTrial) ChampagneGold else EmeraldGlow
            val proCardInteraction = remember { MutableInteractionSource() }
            val proPressed by proCardInteraction.collectIsPressedAsState()
            val proScale by animateFloatAsState(
                targetValue = if (proPressed) 0.97f else 1f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                label = "proCardScale"
            )
            val proWavePath = remember { Path() }
            Surface(
                color = Color.Transparent,
                shape = RoundedCornerShape(50),
                border = BorderStroke(
                    1.2.dp,
                    Brush.horizontalGradient(
                        colors = listOf(
                            PearlWhite.copy(alpha = 0.46f),
                            proCardAccent.copy(alpha = 0.65f),
                            SkyGlowLight.copy(alpha = 0.38f),
                            proCardAccent.copy(alpha = 0.45f)
                        )
                    )
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .graphicsLayer {
                        scaleX = proScale
                        scaleY = proScale
                    }
                    .shadow(
                        elevation = 12.dp,
                        shape = RoundedCornerShape(50),
                        ambientColor = proCardAccent.copy(alpha = 0.28f),
                        spotColor = SkyGlowLight.copy(alpha = 0.36f)
                    )
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF0E294B).copy(alpha = 0.90f),
                                Color(0xFF061528).copy(alpha = 0.96f)
                            )
                        ),
                        RoundedCornerShape(50)
                    )
                    .drawBehind {
                        // Left caustic water glow
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(proCardAccent.copy(alpha = 0.22f), Color.Transparent),
                                center = Offset(size.width * 0.14f, size.height * 0.5f),
                                radius = size.width * 0.45f
                            )
                        )
                        // Internal liquid water wave fill along bottom of capsule
                        proWavePath.reset()
                        proWavePath.moveTo(0f, size.height * 0.66f)
                        proWavePath.cubicTo(
                            size.width * 0.28f, size.height * 0.46f,
                            size.width * 0.68f, size.height * 0.86f,
                            size.width, size.height * 0.58f
                        )
                        proWavePath.lineTo(size.width, size.height)
                        proWavePath.lineTo(0f, size.height)
                        proWavePath.close()
                        drawPath(
                            path = proWavePath,
                            brush = Brush.horizontalGradient(
                                listOf(
                                    SkyGlowLight.copy(alpha = 0.10f),
                                    proCardAccent.copy(alpha = 0.12f),
                                    AuroraTeal.copy(alpha = 0.10f)
                                )
                            )
                        )
                        // Top water-meniscus specular reflection line
                        drawLine(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    PearlWhite.copy(alpha = 0.40f),
                                    SkyGlowLight.copy(alpha = 0.28f),
                                    Color.Transparent
                                )
                            ),
                            start = Offset(size.width * 0.10f, 2.dp.toPx()),
                            end = Offset(size.width * 0.90f, 2.dp.toPx()),
                            strokeWidth = 1.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    .clickable(
                        interactionSource = proCardInteraction,
                        indication = null
                    ) {
                        if (isFreeTrial) {
                            onUnlockPro()
                        }
                    }
                    .testTag("home_status_energy_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 10.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(
                                            proCardAccent.copy(alpha = 0.28f),
                                            proCardAccent.copy(alpha = 0.10f)
                                        )
                                    )
                                )
                                .border(
                                    1.dp,
                                    Brush.linearGradient(
                                        listOf(PearlWhite.copy(alpha = 0.55f), proCardAccent.copy(alpha = 0.55f))
                                    ),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isFreeTrial) Icons.Rounded.Key else Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = proCardAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = if (isFreeTrial) "Pro Key" else "Zoya Pro",
                                style = MaterialTheme.typography.titleSmall,
                                color = PearlWhite,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                            Text(
                                text = if (isFreeTrial) "Buy / Activate Unlimited Access" else "Unlimited Access Active",
                                style = MaterialTheme.typography.labelSmall,
                                color = SkyGlowLight.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (isFreeTrial) {
                                    Brush.horizontalGradient(listOf(ChampagneGold, AmberWarm))
                                } else {
                                    Brush.horizontalGradient(listOf(EmeraldGlow, AuroraTeal))
                                }
                            )
                            .border(
                                1.dp,
                                PearlWhite.copy(alpha = 0.42f),
                                RoundedCornerShape(50)
                            )
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isFreeTrial) "Activate" else "Unlocked",
                            style = MaterialTheme.typography.labelMedium,
                            color = ObsidianDeep,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // 3 Live Liquid-Water Glass Bento Cards (Live Somoy, Aaj + Battery, Emotion-Reactive Mood)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Card 1: Somoy (Real-time ticking clock + live Zoya status)
                SoftClayBentoCard(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    accentColor = stateAccent,
                    onClick = { onTriggerCommand("Zoya, kemon acho?") }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(stateAccent.copy(alpha = 0.28f), stateAccent.copy(alpha = 0.10f))
                                    )
                                )
                                .border(0.8.dp, PearlWhite.copy(alpha = 0.35f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (zoyaState == ZoyaState.SPEAKING) Icons.Rounded.MicOff else Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = stateAccent,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = "Somoy",
                            style = MaterialTheme.typography.labelMedium,
                            color = SkyGlowLight.copy(alpha = 0.90f),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp
                        ),
                        color = PearlWhite,
                        maxLines = 1
                    )
                    Text(
                        text = if (zoyaState == ZoyaState.SPEAKING) "Mic Muted" else "$amPmText • Live",
                        style = MaterialTheme.typography.labelMedium,
                        color = SilverMuted.copy(alpha = 0.92f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(stateAccent)
                        )
                        Text(
                            text = when {
                                isZoyaPaused -> "Sleeping"
                                zoyaState == ZoyaState.SPEAKING -> "Speaking"
                                serviceStarted -> "Listening"
                                else -> "Standby"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = stateAccent,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Card 2: Aaj (Date + Live Battery Telemetry)
                SoftClayBentoCard(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    accentColor = batteryAccent,
                    onClick = { onTriggerCommand("Zoya, ajker tarikh koto?") }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(batteryAccent.copy(alpha = 0.28f), batteryAccent.copy(alpha = 0.10f))
                                    )
                                )
                                .border(0.8.dp, PearlWhite.copy(alpha = 0.35f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CalendarToday,
                                contentDescription = null,
                                tint = batteryAccent,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = "Aaj",
                            style = MaterialTheme.typography.labelMedium,
                            color = SkyGlowLight.copy(alpha = 0.90f),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = dayNumber,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = PearlWhite
                    )
                    Text(
                        text = dayMonthText,
                        style = MaterialTheme.typography.labelMedium,
                        color = SilverMuted.copy(alpha = 0.92f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = "Battery",
                            tint = batteryAccent,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (isCharging) "$batteryPercent% Fast" else "$batteryPercent%",
                            style = MaterialTheme.typography.labelSmall,
                            color = batteryAccent,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                // Card 3: Mood (Emotion-reactive color aura + glowing heart watermark)
                SoftClayBentoCard(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    accentColor = moodAccent,
                    onClick = { onTriggerCommand("Zoya, amar mood ta bhalo kore dao") }
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = moodAccent.copy(alpha = 0.24f),
                            modifier = Modifier
                                .size(62.dp)
                                .align(Alignment.CenterEnd)
                                .offset(x = 8.dp, y = 14.dp)
                        )
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.radialGradient(
                                                listOf(moodAccent.copy(alpha = 0.28f), moodAccent.copy(alpha = 0.10f))
                                            )
                                        )
                                        .border(0.8.dp, PearlWhite.copy(alpha = 0.35f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Favorite,
                                        contentDescription = null,
                                        tint = moodAccent,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                Text(
                                    text = "Mood",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SkyGlowLight.copy(alpha = 0.90f),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = when (currentEmotion) {
                                    EmotionalTone.NEUTRAL -> "Pyaar..."
                                    EmotionalTone.HAPPY -> "Khushi"
                                    EmotionalTone.SAD -> "Gentle"
                                    EmotionalTone.STRESSED -> "Calm"
                                    EmotionalTone.TIRED -> "Cozy"
                                    EmotionalTone.GRATEFUL -> "Sweet"
                                },
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = PearlWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when (currentEmotion) {
                                    EmotionalTone.NEUTRAL -> "Sab bhalo"
                                    else -> currentEmotion.label
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = moodAccent.copy(alpha = 0.95f),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }
                }
            }

            // Row 3: Dynamic Liquid-Water Capsule Prompt Input Bar
            PromptCapsuleBar(
                value = promptDraft,
                onValueChange = onPromptChange,
                onSend = onSendPrompt
            )
        }
    }
}

@Composable
private fun SoftClayPillButton(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accentColor: Color = SkyGlowLight,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "pillScale"
    )

    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(
                    PearlWhite.copy(alpha = 0.42f),
                    accentColor.copy(alpha = 0.48f),
                    accentColor.copy(alpha = 0.16f)
                )
            )
        ),
        modifier = modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(50))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF0E294B).copy(alpha = 0.90f),
                        Color(0xFF061528).copy(alpha = 0.96f)
                    )
                ),
                RoundedCornerShape(50)
            )
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(28.dp.toPx(), size.height * 0.5f),
                        radius = size.height * 1.1f
                    )
                )
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .padding(start = 8.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.18f))
                    .border(1.dp, accentColor.copy(alpha = 0.36f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = PearlWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun SoftClayBentoCard(
    modifier: Modifier = Modifier,
    accentColor: Color = SkyGlowPrimary,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (onClick != null && isPressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "bentoScale"
    )
    val cardWavePath = remember { Path() }
    val cardWaveCrest = remember { Path() }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.2.dp,
            Brush.verticalGradient(
                listOf(
                    PearlWhite.copy(alpha = 0.44f),
                    accentColor.copy(alpha = 0.48f),
                    SkyGlowLight.copy(alpha = 0.22f),
                    PearlWhite.copy(alpha = 0.08f)
                )
            )
        ),
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(26.dp),
                ambientColor = SkyGlowPrimary.copy(alpha = 0.25f),
                spotColor = accentColor.copy(alpha = 0.32f)
            )
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF0E2B4E).copy(alpha = 0.86f),
                        Color(0xFF081C36).copy(alpha = 0.91f),
                        Color(0xFF051224).copy(alpha = 0.96f)
                    )
                ),
                RoundedCornerShape(26.dp)
            )
            .drawBehind {
                // 1. Top-left water-droplet caustic bloom
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.24f),
                            SkyGlowLight.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.20f, size.height * 0.16f),
                        radius = size.maxDimension * 0.82f
                    )
                )

                // 2. Internal liquid water wave along bottom third of the Bento card
                cardWavePath.reset()
                cardWaveCrest.reset()
                val startY = size.height * 0.72f
                cardWavePath.moveTo(0f, startY)
                cardWaveCrest.moveTo(0f, startY)
                cardWavePath.cubicTo(
                    size.width * 0.32f, size.height * 0.60f,
                    size.width * 0.66f, size.height * 0.84f,
                    size.width, size.height * 0.68f
                )
                cardWaveCrest.cubicTo(
                    size.width * 0.32f, size.height * 0.60f,
                    size.width * 0.66f, size.height * 0.84f,
                    size.width, size.height * 0.68f
                )
                cardWavePath.lineTo(size.width, size.height)
                cardWavePath.lineTo(0f, size.height)
                cardWavePath.close()

                drawPath(
                    path = cardWavePath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.16f),
                            SkyGlowLight.copy(alpha = 0.07f)
                        ),
                        startY = size.height * 0.60f,
                        endY = size.height
                    )
                )
                drawPath(
                    path = cardWaveCrest,
                    color = PearlWhite.copy(alpha = 0.18f),
                    style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                )

                // 3. Top water-droplet meniscus specular highlight arc
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            PearlWhite.copy(alpha = 0.45f),
                            SkyGlowLight.copy(alpha = 0.30f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(size.width * 0.16f, 2.dp.toPx()),
                    end = Offset(size.width * 0.84f, 2.dp.toPx()),
                    strokeWidth = 1.3.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // 4. Two micro water-droplet bubbles with specular glints
                val b1 = Offset(size.width * 0.84f, size.height * 0.24f)
                val r1 = 3.2.dp.toPx()
                drawCircle(color = SkyGlowLight.copy(alpha = 0.18f), radius = r1, center = b1)
                drawCircle(
                    color = PearlWhite.copy(alpha = 0.42f),
                    radius = r1 * 0.38f,
                    center = Offset(b1.x - r1 * 0.28f, b1.y - r1 * 0.28f)
                )

                val b2 = Offset(size.width * 0.76f, size.height * 0.36f)
                val r2 = 2.0.dp.toPx()
                drawCircle(color = accentColor.copy(alpha = 0.20f), radius = r2, center = b2)
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 14.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun PromptCapsuleBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit
) {
    val hasText = value.isNotBlank()
    val borderAccent by animateColorAsState(
        targetValue = if (hasText) SkyGlowLight.copy(alpha = 0.78f) else SkyGlowLight.copy(alpha = 0.36f),
        animationSpec = tween(250),
        label = "promptBorder"
    )
    val iconAccent by animateColorAsState(
        targetValue = if (hasText) SkyGlowLight else SkyGlowLight.copy(alpha = 0.80f),
        animationSpec = tween(250),
        label = "promptIconTint"
    )
    val promptWavePath = remember { Path() }

    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(
            1.2.dp,
            Brush.horizontalGradient(
                listOf(
                    PearlWhite.copy(alpha = 0.42f),
                    borderAccent,
                    AuroraTeal.copy(alpha = if (hasText) 0.62f else 0.28f),
                    borderAccent.copy(alpha = 0.60f)
                )
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .shadow(
                elevation = if (hasText) 14.dp else 8.dp,
                shape = RoundedCornerShape(50),
                ambientColor = SkyGlowPrimary.copy(alpha = if (hasText) 0.42f else 0.22f),
                spotColor = AuroraTeal.copy(alpha = if (hasText) 0.42f else 0.20f)
            )
            .clip(RoundedCornerShape(50))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF0E2A4C).copy(alpha = 0.88f),
                        Color(0xFF061427).copy(alpha = 0.96f)
                    )
                ),
                RoundedCornerShape(50)
            )
            .drawBehind {
                // Subtle liquid water wave reflection inside prompt capsule
                promptWavePath.reset()
                promptWavePath.moveTo(0f, size.height * 0.68f)
                promptWavePath.cubicTo(
                    size.width * 0.35f, size.height * 0.50f,
                    size.width * 0.68f, size.height * 0.86f,
                    size.width, size.height * 0.62f
                )
                promptWavePath.lineTo(size.width, size.height)
                promptWavePath.lineTo(0f, size.height)
                promptWavePath.close()
                drawPath(
                    path = promptWavePath,
                    brush = Brush.horizontalGradient(
                        listOf(
                            SkyGlowLight.copy(alpha = 0.09f),
                            AuroraTeal.copy(alpha = 0.11f),
                            SkyGlowPrimary.copy(alpha = 0.08f)
                        )
                    )
                )
                // Top water-meniscus specular reflection line
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            PearlWhite.copy(alpha = 0.42f),
                            SkyGlowLight.copy(alpha = 0.28f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(size.width * 0.10f, 2.dp.toPx()),
                    end = Offset(size.width * 0.90f, 2.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = iconAccent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = "Zoya se kuch bhi poochho...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = SkyGlowLight.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = PearlWhite),
                    cursorBrush = SolidColor(SkyGlowLight),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (hasText) {
                            Brush.linearGradient(listOf(SkyGlowLight, AuroraTeal))
                        } else {
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xFF143864),
                                    Color(0xFF0A1F3B)
                                )
                            )
                        }
                    )
                    .border(
                        1.dp,
                        if (hasText) PearlWhite.copy(alpha = 0.55f) else SkyGlowLight.copy(alpha = 0.34f),
                        CircleShape
                    )
                    .clickable(onClick = onSend),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send to Zoya",
                    tint = if (hasText) ObsidianDeep else SkyGlowLight,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun BottomFloatingDock(
    currentTab: ZoyaTab,
    zoyaState: ZoyaState,
    serviceStarted: Boolean,
    apiKeyMissing: Boolean,
    isFreeTrialLocked: Boolean = false,
    onSelectTab: (ZoyaTab) -> Unit,
    onCenterMicClick: () -> Unit
) {
    val isSpeaking = zoyaState == ZoyaState.SPEAKING
    val isActive = serviceStarted && zoyaState != ZoyaState.IDLE

    val centerTopColor by animateColorAsState(
        targetValue = when {
            isSpeaking -> EmeraldGlow
            isActive -> AuroraViolet
            else -> SkyGlowLight
        },
        animationSpec = tween(360),
        label = "micTopColor"
    )
    val centerBottomColor by animateColorAsState(
        targetValue = when {
            isSpeaking -> AuroraTeal
            isActive -> SkyGlowDeep
            else -> SkyGlowPrimary
        },
        animationSpec = tween(360),
        label = "micBottomColor"
    )

    val dockPulse = rememberInfiniteTransition(label = "dockMicPulse")
    val haloScale by dockPulse.animateFloat(
        initialValue = 0.94f,
        targetValue = if (isActive) 1.12f else 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isActive) 1150 else 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dockHaloScale"
    )

    val micInteraction = remember { MutableInteractionSource() }
    val micPressed by micInteraction.collectIsPressedAsState()
    val micPressScale by animateFloatAsState(
        targetValue = if (micPressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "micPressScale"
    )

    val centerTag = when {
        apiKeyMissing -> "setup_api_button"
        !serviceStarted -> "start_zoya_button"
        zoyaState == ZoyaState.IDLE -> "reconnect_button"
        else -> "disconnect_button"
    }

    val dockWavePath = remember { Path() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        // Floating Liquid-Water Crystal Glass Dock Container
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = Color.Transparent,
            border = BorderStroke(
                1.2.dp,
                Brush.verticalGradient(
                    listOf(
                        PearlWhite.copy(alpha = 0.44f),
                        SkyGlowLight.copy(alpha = 0.36f),
                        AuroraTeal.copy(alpha = 0.18f),
                        PearlWhite.copy(alpha = 0.08f)
                    )
                )
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .shadow(
                    elevation = 18.dp,
                    shape = RoundedCornerShape(32.dp),
                    ambientColor = ObsidianDeep,
                    spotColor = SkyGlowLight.copy(alpha = 0.42f)
                )
                .clip(RoundedCornerShape(32.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF0E2B4E).copy(alpha = 0.90f),
                            Color(0xFF071932).copy(alpha = 0.95f),
                            Color(0xFF040E1F).copy(alpha = 0.98f)
                        )
                    ),
                    RoundedCornerShape(32.dp)
                )
                .drawBehind {
                    // Internal liquid water wave shimmer along bottom of dock
                    dockWavePath.reset()
                    dockWavePath.moveTo(0f, size.height * 0.66f)
                    dockWavePath.cubicTo(
                        size.width * 0.30f, size.height * 0.46f,
                        size.width * 0.70f, size.height * 0.88f,
                        size.width, size.height * 0.60f
                    )
                    dockWavePath.lineTo(size.width, size.height)
                    dockWavePath.lineTo(0f, size.height)
                    dockWavePath.close()
                    drawPath(
                        path = dockWavePath,
                        brush = Brush.horizontalGradient(
                            listOf(
                                SkyGlowLight.copy(alpha = 0.10f),
                                AuroraTeal.copy(alpha = 0.12f),
                                SkyGlowPrimary.copy(alpha = 0.10f)
                            )
                        )
                    )
                    // Top water-meniscus specular reflection line
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                PearlWhite.copy(alpha = 0.42f),
                                SkyGlowLight.copy(alpha = 0.30f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(size.width * 0.12f, 2.dp.toPx()),
                        end = Offset(size.width * 0.88f, 2.dp.toPx()),
                        strokeWidth = 1.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockNavItem(
                    label = "Home",
                    icon = Icons.Rounded.Home,
                    selected = currentTab == ZoyaTab.HOME,
                    locked = false,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTab(ZoyaTab.HOME) }
                )
                DockNavItem(
                    label = "Scan",
                    icon = Icons.Rounded.QrCodeScanner,
                    selected = currentTab == ZoyaTab.SCAN,
                    locked = isFreeTrialLocked,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scan_tab_button"),
                    onClick = { onSelectTab(ZoyaTab.SCAN) }
                )

                // Space reserved for protruding center mic button
                Spacer(modifier = Modifier.width(74.dp))

                DockNavItem(
                    label = "Yaadein",
                    icon = Icons.Rounded.Psychology,
                    selected = currentTab == ZoyaTab.PERSONA,
                    locked = isFreeTrialLocked,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTab(ZoyaTab.PERSONA) }
                )
                DockNavItem(
                    label = "Chat",
                    icon = Icons.AutoMirrored.Rounded.Chat,
                    selected = currentTab == ZoyaTab.CHAT,
                    locked = isFreeTrialLocked,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("logs_button"),
                    onClick = { onSelectTab(ZoyaTab.CHAT) }
                )
            }
        }

        // Protruding Liquid-Water Droplet Center Mic FAB
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-15).dp),
            contentAlignment = Alignment.Center
        ) {
            // Breathing outer water-ripple halo
            Canvas(
                modifier = Modifier
                    .size(88.dp)
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                    }
            ) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            centerTopColor.copy(alpha = if (isActive) 0.58f else 0.42f),
                            centerBottomColor.copy(alpha = 0.18f),
                            Color.Transparent
                        )
                    )
                )
                drawCircle(
                    color = SkyGlowLight.copy(alpha = 0.25f),
                    radius = size.minDimension * 0.44f,
                    style = Stroke(width = 1.1.dp.toPx())
                )
            }

            Box(
                modifier = Modifier
                    .size(66.dp)
                    .graphicsLayer {
                        scaleX = micPressScale
                        scaleY = micPressScale
                    }
                    .shadow(16.dp, CircleShape, ambientColor = centerBottomColor, spotColor = centerTopColor)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(centerTopColor, centerBottomColor)))
                    .border(
                        2.dp,
                        Brush.verticalGradient(
                            listOf(PearlWhite.copy(alpha = 0.72f), SkyGlowLight.copy(alpha = 0.36f))
                        ),
                        CircleShape
                    )
                    .clickable(
                        interactionSource = micInteraction,
                        indication = null,
                        onClick = onCenterMicClick
                    )
                    .testTag(centerTag),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(PearlWhite),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isSpeaking) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        contentDescription = if (isActive) "Stop or Manage Zoya" else "Wake Zoya",
                        tint = if (isSpeaking) EmeraldGlow else SkyGlowDeep,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DockNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    locked: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val itemScale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "dockItemScale"
    )

    Box(
        modifier = modifier
            .height(58.dp)
            .padding(horizontal = 3.dp)
            .graphicsLayer {
                scaleX = itemScale
                scaleY = itemScale
            }
            .clip(RoundedCornerShape(22.dp))
            .then(
                if (selected) {
                    Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(SkyGlowLight, SkyGlowPrimary, AuroraTeal.copy(alpha = 0.92f))
                            )
                        )
                        .border(
                            1.2.dp,
                            Brush.verticalGradient(
                                listOf(PearlWhite.copy(alpha = 0.65f), PearlWhite.copy(alpha = 0.25f))
                            ),
                            RoundedCornerShape(22.dp)
                        )
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                Icon(
                    imageVector = icon,
                    contentDescription = if (locked) "$label (License Key Required)" else label,
                    tint = if (selected) ObsidianDeep else SkyGlowLight.copy(alpha = if (locked) 0.50f else 0.88f),
                    modifier = Modifier.size(22.dp)
                )
                if (locked) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Locked",
                        tint = ChampagneGold,
                        modifier = Modifier
                            .offset(x = 6.dp, y = (-3).dp)
                            .size(11.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                ),
                color = if (selected) ObsidianDeep else SkyGlowLight.copy(alpha = if (locked) 0.50f else 0.85f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ToolsSubScreen(
    isFreeTrial: Boolean = false,
    onRunCommand: (String) -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenApiKey: () -> Unit,
    onCheckUpdates: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianAuroraBackdrop(state = ZoyaState.IDLE)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter)
        ) {
            SubScreenTopBar(
                title = "Zoya Tools",
                onBack = onBack,
                backTestTag = "tools_back_button",
                trailingIcon = Icons.Rounded.Key,
                trailingDescription = "Gemini API Key",
                onTrailingClick = onOpenApiKey
            )
            Box(modifier = Modifier.weight(1f)) {
                ToolsTabContent(
                    isFreeTrial = isFreeTrial,
                    onRunCommand = onRunCommand,
                    onOpenAccessibility = onOpenAccessibility,
                    onOpenApiKey = onOpenApiKey,
                    onCheckUpdates = onCheckUpdates
                )
            }
        }
    }
}

@Composable
private fun ToolsTabContent(
    isFreeTrial: Boolean = false,
    onRunCommand: (String) -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenApiKey: () -> Unit,
    onCheckUpdates: () -> Unit
) {
    val tools = remember {
        listOf(
            QuickToolAction("Virtual Hug & Heartbeat", "আসল হার্টবিট ভাইব্রেশনসহ রোমান্টিক আদর ও হাগ", "Zoya, amake ektu ador koro aar hug dao", Icons.Rounded.Favorite),
            QuickToolAction("Romantic Shayari & Love Note", "বাংলা/হিন্দি রোমান্টিক শায়েরি ও লাভ মেসেজ লেখো", "Zoya, ekta mishti romantic shayari bolo", Icons.Rounded.AutoAwesome),
            QuickToolAction("Zoya VIP Boss Briefing", "Time, battery, RAM, khoroch ও security report এক কথায়", "Zoya, Boss Briefing dao", Icons.Rounded.AutoAwesome),
            QuickToolAction("Live Screen Share", "Zoya apnar mobile-er pora screen dekhbe", "Screen share on koro", Icons.Rounded.ScreenShare),
            QuickToolAction("Smart Bluetooth Connect", "মুখে বলেই Headphone, Speaker, Watch ও Bluetooth ডিভাইস কানেক্ট করো", "Zoya, Bluetooth on kore headphone connect koro", Icons.Rounded.AutoAwesome),
            QuickToolAction("Clap & Whistle to Find Phone", "২ বার তালি (👏) বা শিস বাজালেই ফ্ল্যাশলাইট জ্বলবে আর যোয়া ডাকবে 'Boss, ami ekhane!'", "Zoya, clap and whistle phone finder on koro", Icons.Rounded.NotificationsActive),
            QuickToolAction("WhatsApp & Messenger Direct Sender", "অ্যাপ না খুলেই মুখে বলে হোয়াটসঅ্যাপ ও মেসেঞ্জারে সরাসরি মেসেজ পাঠাও", "Zoya, Ammuke WhatsApp-e lekho ami 10 minute-e aschi", Icons.AutoMirrored.Rounded.Send),
            QuickToolAction("Voice Auto-Typing Anywhere", "WhatsApp, FB, Chrome-er যেকোনো বক্সে মুখে বলে টাইপ", "Box-e type koro Assalamu Alaikum kemon achen", Icons.AutoMirrored.Rounded.Send),
            QuickToolAction("Hands-Free Auto Scroll", "Voice diye Reels, TikTok, FB scroll ও Back/Home control", "Screen niche scroll koro", Icons.Rounded.SwipeVertical),
            QuickToolAction("Double-Tap Like & Screen Lock", "Voice দিয়ে Reels-এ Like দাও বা স্ক্রিন লক করো", "Ei video-te double tap like dao", Icons.Rounded.Favorite),
            QuickToolAction("Voice Selfie & Camera", "3 second countdown diye auto selfie তোলো", "Ekta selfie tolo", Icons.Rounded.CameraAlt),
            QuickToolAction("Hands-Free Call Answer/Reject", "মুখে বলেই Incoming Call রিসিভ বা স্পিকার অন করো", "Speaker on kore call receive koro", Icons.Rounded.Call),
            QuickToolAction("Media Player Control", "Gaan বা ভিডিও Pause, Play, Next বা Previous করো", "Gaan pause koro", Icons.Rounded.MusicNote),
            QuickToolAction("Daily Expense & Hisab Khata", "প্রতিদিনের খরচের হিসাব রাখো ও মোট হিসাব জানো", "Ajker mot khoroch koto hoyeche hisab bolo", Icons.Rounded.CalendarToday),
            QuickToolAction("Anti-Theft Motion Security", "কেউ পকেট বা চার্জার থেকে ফোন ধরলেই সাইরেন বাজবে", "Anti-theft motion security guard on koro", Icons.Rounded.Lock),
            QuickToolAction("Cyber System Radar & Booster", "RAM, Storage, CPU তাপমাত্রা ও Wi-Fi স্পিড চেক ও বুস্ট", "Phone-er full cyber system report dao aar boost koro", Icons.Rounded.GraphicEq),
            QuickToolAction("Currency & Math Converter", "Dollar, Riyal, Dirham, Euro থেকে বাংলাদেশি টাকায় হিসাব", "100 Dollar aar 500 Saudi Riyal-e koto Bangladeshi Taka hoy bolo", Icons.Rounded.AutoAwesome),
            QuickToolAction("Smart Busy Auto-Reply Mode", "ঘুমানোর বা ব্যস্ত থাকার সময় অটো রিপ্লাই মোড", "Busy auto reply mode on koro", Icons.AutoMirrored.Rounded.Chat),
            QuickToolAction("Screen Highlight & Clipboard Genie", "স্ক্রিনের লেখা বা কপি করা লিংক মেমোরিতে সেভ করো", "Clipboard-e ki copy kora ache poro", Icons.Rounded.Translate),
            QuickToolAction("Emergency Danger SOS", "বিপদে পড়লে এক কথায় SOS সাইরেন ও ইমার্জেন্সি অ্যালার্ট", "Zoya Emergency SOS", Icons.Rounded.NotificationsActive),
            QuickToolAction("Find My Phone Siren", "Flashlight জ্বালিয়ে full volume-e alarm বাজাবে", "Zoya tumi kothay? Find my phone", Icons.Rounded.NotificationsActive),
            QuickToolAction("Live Weather & Rain Alert", "Ajker live tapmatra ও brishtir khobor", "Ajker abohawa kemon aar brishti hobe ki na bolo", Icons.Rounded.Cloud),
            QuickToolAction("Screen Reader & Translator", "Screen-er lekha Bangla-y onubad kore porbe", "Screen-e ki lekha ache banglay translate kore poro", Icons.Rounded.Translate),
            QuickToolAction("Voice Notification Reader", "WhatsApp, SMS ও Caller-er nam pore shonabe", "Amar latest WhatsApp ba message notification gulo poro", Icons.Rounded.NotificationsActive),
            QuickToolAction("Namaz & Prayer Schedule", "Ajker 5 Waqt Namaz ও Iftar-er somoy", "Ajker namajer somoy bolo", Icons.Rounded.CalendarToday),
            QuickToolAction("Voice Reminder & Alarm", "Voice diye reminder ও alarm set koro", "10 minute por pani khawar reminder set koro", Icons.Rounded.Timer),
            QuickToolAction("Battery & Charging Alert", "Battery charge ও temperature check koro", "Amar phone-e charge koto ache bolo", Icons.Rounded.BatteryChargingFull),
            QuickToolAction("Good Night Routine", "Ek kothay brightness, volume ও alarm set", "Good Night routine chalu koro", Icons.Rounded.Bedtime)
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Zoya Tools",
                        style = MaterialTheme.typography.displayMedium,
                        color = PearlWhite
                    )
                    Text(
                        text = if (isFreeTrial) {
                            "Free mode-e shudhu kotha bola jay. Tools unlock korte Pro lagbe."
                        } else {
                            "Tap any tool or speak your command naturally."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted
                    )
                }
                ProBadgePill(isLocked = isFreeTrial)
            }
            if (isFreeTrial) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.48f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Pro Tools Locked",
                            tint = Color(0xFFFBBF24),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "All Zoya Tools are Pro-only. Tap any locked tool to unlock your Pro subscription.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFDE68A),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        items(tools) { tool ->
            val cardBg = if (isFreeTrial) ObsidianSurface.copy(alpha = 0.72f) else ObsidianSurface
            val cardBorder = if (isFreeTrial) {
                Color(0xFFF59E0B).copy(alpha = 0.36f)
            } else {
                HairlineBorder
            }
            Surface(
                onClick = { onRunCommand(tool.command) },
                color = cardBg,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tool_card_${tool.label.lowercase().replace(" ", "_")}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Surface(
                            color = if (isFreeTrial) {
                                Color(0xFFF59E0B).copy(alpha = 0.14f)
                            } else {
                                SkyGlowPrimary.copy(alpha = 0.18f)
                            },
                            shape = CircleShape
                        ) {
                            Icon(
                                imageVector = tool.icon,
                                contentDescription = tool.label,
                                tint = if (isFreeTrial) {
                                    SilverMuted.copy(alpha = 0.75f)
                                } else {
                                    SkyGlowLight
                                },
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(22.dp)
                            )
                        }
                        if (isFreeTrial) {
                            Surface(
                                color = Color(0xFF1F1607),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.8f)),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(18.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "Locked",
                                        tint = Color(0xFFFBBF24),
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = tool.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isFreeTrial) PearlWhite.copy(alpha = 0.78f) else PearlWhite,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            ProBadgePill(isLocked = isFreeTrial, compact = true)
                        }
                        Text(
                            text = tool.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isFreeTrial) SilverMuted.copy(alpha = 0.72f) else SilverMuted
                        )
                        if (isFreeTrial) {
                            Text(
                                text = "Pro subscription required • Tap to unlock",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFFBBF24)
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SoftClayPillButton(
                    label = "Auto-Click",
                    icon = Icons.Rounded.AccessibilityNew,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenAccessibility
                )
                SoftClayPillButton(
                    label = "API Key",
                    icon = Icons.Rounded.Key,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenApiKey
                )
            }
        }

        item {
            SoftClayPillButton(
                label = "Check App Updates",
                icon = Icons.Rounded.SystemUpdate,
                modifier = Modifier.fillMaxWidth(),
                onClick = onCheckUpdates
            )
        }
    }
}

@Composable
private fun ChatTabContent(
    promptDraft: String,
    onPromptChange: (String) -> Unit,
    isImeVisible: Boolean,
    onSendPrompt: () -> Unit
) {
    val context = LocalContext.current
    val messages by ZoyaChatGptManager.messages.collectAsStateWithLifecycle()
    val isSending by ZoyaChatGptManager.isSending.collectAsStateWithLifecycle()
    val configuredKey by ZoyaChatGptManager.configuredKey.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        ZoyaChatGptManager.syncKeyState(context)
    }

    val coroutineScope = rememberCoroutineScope()
    var showClearChatDialog by remember { mutableStateOf(false) }
    val isWaitingForReply = isSending && messages.lastOrNull()?.isTyping != true
    val isActivelyTyping = messages.lastOrNull()?.isTyping == true

    LaunchedEffect(messages.size, isWaitingForReply, isImeVisible) {
        val totalItems = messages.size + if (isWaitingForReply) 1 else 0
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    val hasChatGptKey = configuredKey.isNotEmpty()
    val chatTransition = rememberInfiniteTransition(label = "zoyaChat120fps")
    val cursorAlpha by chatTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(460, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "cursorAlpha"
    )
    val dotPhase by chatTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * kotlin.math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dotPhase"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Zoya Chat",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PearlWhite
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isWaitingForReply || isActivelyTyping -> AmberWarm
                                    hasChatGptKey -> AuroraTeal
                                    else -> CrimsonSoft
                                }
                            )
                    )
                    Text(
                        text = when {
                            isWaitingForReply || isActivelyTyping -> "Tomar jonno likhchi..."
                            hasChatGptKey -> "Always here for you ♡"
                            else -> "Key add korlei kotha hobe ♡"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            isWaitingForReply || isActivelyTyping -> AmberWarm
                            hasChatGptKey -> AuroraTeal
                            else -> CrimsonSoft
                        }
                    )
                }
            }

            AnimatedVisibility(
                visible = messages.isNotEmpty() || isSending,
                enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.88f, animationSpec = spring(stiffness = Spring.StiffnessMedium)),
                exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.88f)
            ) {
                ZoyaClearChatPill(
                    onClick = { showClearChatDialog = true }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = SkyGlowLight.copy(alpha = 0.7f),
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = if (hasChatGptKey) "Kotha bolba naki? ♡" else "API Key Set Koro",
                        style = MaterialTheme.typography.titleMedium,
                        color = PearlWhite
                    )
                    Text(
                        text = if (hasChatGptKey) {
                            "Mon ja chay niche likhe pathao, ami pashei achi."
                        } else {
                            "Voice ar Chat duitar jonnoi apnar API Key save koro."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted
                    )
                }
            }
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val maxBubbleWidth = (maxWidth * 0.82f).coerceAtMost(420.dp)
                val totalListItems = messages.size + if (isWaitingForReply) 1 else 0

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(messages, key = { it.id }) { message ->
                        ZoyaDynamicChatBubble(
                            message = message,
                            maxBubbleWidth = maxBubbleWidth,
                            cursorAlpha = cursorAlpha,
                            onTypingProgress = {
                                if (totalListItems > 0) {
                                    coroutineScope.launch {
                                        listState.scrollToItem(totalListItems - 1, 100_000)
                                    }
                                }
                            },
                            onTypingFinished = { msgId ->
                                ZoyaChatGptManager.markMessageTyped(msgId)
                            }
                        )
                    }

                    if (isWaitingForReply) {
                        item(key = "zoya_typing_indicator") {
                            ZoyaTypingDotsBubble(
                                maxBubbleWidth = maxBubbleWidth,
                                dotPhase = dotPhase
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        PromptCapsuleBar(
            value = promptDraft,
            onValueChange = onPromptChange,
            onSend = onSendPrompt
        )
    }

    if (showClearChatDialog) {
        ZoyaClearChatDialog(
            onDismiss = { showClearChatDialog = false },
            onConfirmClear = {
                ZoyaChatGptManager.clearChatHistory()
                showClearChatDialog = false
                Toast.makeText(context, "Chat clear kora hoyeche ✨", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun ZoyaClearChatPill(
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "clearPillScale"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                listOf(
                    RoseSilk.copy(alpha = 0.55f),
                    AuroraViolet.copy(alpha = 0.35f)
                )
            )
        ),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .testTag("clear_chat_button")
    ) {
        Row(
            modifier = Modifier
                .background(
                    brush = Brush.horizontalGradient(
                        listOf(
                            ObsidianElevated.copy(alpha = 0.88f),
                            RoseSilk.copy(alpha = 0.16f)
                        )
                    )
                )
                .padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteSweep,
                contentDescription = "Clear chat history",
                tint = RoseSilk,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Clear",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.3.sp
                ),
                color = PearlWhite
            )
        }
    }
}

@Composable
private fun ZoyaClearChatDialog(
    onDismiss: () -> Unit,
    onConfirmClear: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = ObsidianSurface.copy(alpha = 0.96f),
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        RoseSilk.copy(alpha = 0.45f),
                        SkyGlowLight.copy(alpha = 0.25f),
                        HairlineBorder
                    )
                )
            ),
            shadowElevation = 18.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .background(
                        brush = Brush.verticalGradient(
                            listOf(
                                RoseSilk.copy(alpha = 0.09f),
                                Color.Transparent,
                                ObsidianDeep.copy(alpha = 0.55f)
                            )
                        )
                    )
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(
                            brush = Brush.radialGradient(
                                listOf(
                                    RoseSilk.copy(alpha = 0.28f),
                                    CrimsonSoft.copy(alpha = 0.10f)
                                )
                            )
                        )
                        .border(1.dp, RoseSilk.copy(alpha = 0.48f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        tint = RoseSilk,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Chat Clear Korba?",
                    style = MaterialTheme.typography.titleLarge,
                    color = PearlWhite,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Shob purono kotha muche giye Zoya-er sathe notun kore chat shuru hobe.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverMuted,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(50),
                        color = ObsidianElevated.copy(alpha = 0.8f),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("cancel_clear_chat_button")
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Thak",
                                style = MaterialTheme.typography.labelLarge,
                                color = PearlWhite.copy(alpha = 0.85f)
                            )
                        }
                    }

                    Surface(
                        onClick = onConfirmClear,
                        shape = RoundedCornerShape(50),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, RoseSilk.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("confirm_clear_chat_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .background(
                                    brush = Brush.horizontalGradient(
                                        listOf(
                                            RoseSilk.copy(alpha = 0.85f),
                                            CrimsonSoft.copy(alpha = 0.9f)
                                        )
                                    )
                                )
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Clear Chat",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoyaDynamicChatBubble(
    message: com.example.chat.ChatGptMessage,
    maxBubbleWidth: Dp,
    cursorAlpha: Float,
    onTypingProgress: () -> Unit,
    onTypingFinished: (String) -> Unit
) {
    val isUser = message.role == "user"
    val isZoya = message.role == "assistant"
    val isError = message.role == "error"

    var visibleProgress by remember(message.id) {
        mutableFloatStateOf(if (isZoya && message.isTyping) 0f else message.text.length.toFloat())
    }
    var lastReportedChars by remember(message.id) {
        mutableIntStateOf(if (isZoya && message.isTyping) 0 else message.text.length)
    }

    LaunchedEffect(message.id, message.isTyping, message.text) {
        val fullText = message.text
        if (!isZoya || !message.isTyping) {
            visibleProgress = fullText.length.toFloat()
            return@LaunchedEffect
        }
        if (fullText.isEmpty()) {
            onTypingFinished(message.id)
            return@LaunchedEffect
        }
        var startNanos = 0L
        // Slow, natural, effortless pace driven on every native 120Hz display frame
        val charsPerSecond = when {
            fullText.length <= 70 -> 17f
            fullText.length <= 200 -> 23f
            else -> 32f
        }
        while (visibleProgress < fullText.length.toFloat()) {
            withFrameNanos { frameNanos ->
                if (startNanos == 0L) startNanos = frameNanos
                val elapsedSec = ((frameNanos - startNanos) / 1_000_000_000f).coerceAtLeast(0f)
                val target = (elapsedSec * charsPerSecond).coerceIn(0f, fullText.length.toFloat())
                visibleProgress = target
                val currentInt = target.toInt()
                if (currentInt >= lastReportedChars + 8 || (currentInt == fullText.length && currentInt != lastReportedChars)) {
                    lastReportedChars = currentInt
                    onTypingProgress()
                }
            }
        }
        visibleProgress = fullText.length.toFloat()
        onTypingFinished(message.id)
    }

    val bubbleShape = when {
        isUser -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
        isZoya -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp)
        else -> RoundedCornerShape(18.dp)
    }
    val textColor = if (isError) CrimsonSoft else PearlWhite.copy(alpha = 0.95f)
    val fullLen = message.text.length
    val solidChars = visibleProgress.toInt().coerceIn(0, fullLen)
    val nextCharFraction = (visibleProgress - solidChars).coerceIn(0f, 1f)
    val stillTyping = isZoya && message.isTyping && solidChars < fullLen

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = when {
                isUser -> SkyGlowPrimary.copy(alpha = 0.22f)
                isZoya -> AuroraTeal.copy(alpha = 0.14f)
                isError -> CrimsonSoft.copy(alpha = 0.16f)
                else -> ObsidianSurfaceVariant.copy(alpha = 0.78f)
            },
            shape = bubbleShape,
            border = BorderStroke(
                1.dp,
                when {
                    isUser -> SkyGlowLight.copy(alpha = 0.42f)
                    isZoya -> AuroraTeal.copy(alpha = 0.34f)
                    isError -> CrimsonSoft.copy(alpha = 0.48f)
                    else -> HairlineBorder
                }
            ),
            modifier = Modifier
                .widthIn(min = 52.dp, max = maxBubbleWidth)
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (isZoya) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (stillTyping) AmberWarm else AuroraTeal)
                        )
                        Text(
                            text = "Zoya",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.5.sp
                            ),
                            color = AuroraTeal
                        )
                    }
                }

                val renderedText = if (!isZoya || !message.isTyping) {
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = textColor)) {
                            append(message.text)
                        }
                    }
                } else {
                    buildAnnotatedString {
                        if (solidChars > 0) {
                            withStyle(SpanStyle(color = textColor)) {
                                append(message.text.substring(0, solidChars))
                            }
                        }
                        if (solidChars < fullLen && nextCharFraction > 0.04f) {
                            withStyle(SpanStyle(color = textColor.copy(alpha = 0.25f + 0.75f * nextCharFraction))) {
                                append(message.text[solidChars])
                            }
                        }
                        if (stillTyping) {
                            withStyle(SpanStyle(color = SkyGlowLight.copy(alpha = cursorAlpha))) {
                                append(" ▌")
                            }
                        }
                    }
                }

                Text(
                    text = renderedText,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
private fun ZoyaTypingDotsBubble(
    maxBubbleWidth: Dp,
    dotPhase: Float
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            color = AuroraTeal.copy(alpha = 0.14f),
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp),
            border = BorderStroke(1.dp, AuroraTeal.copy(alpha = 0.34f)),
            modifier = Modifier.widthIn(min = 76.dp, max = maxBubbleWidth)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (i in 0 until 3) {
                    val wave = kotlin.math.sin((dotPhase - i * 0.85f).toDouble()).toFloat()
                    val yOffsetPx = -wave.coerceAtLeast(0f) * 6f
                    val dotAlpha = 0.38f + 0.62f * ((wave + 1f) * 0.5f)
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .graphicsLayer {
                                translationY = yOffsetPx
                                alpha = dotAlpha
                            }
                            .clip(CircleShape)
                            .background(SkyGlowLight)
                    )
                }
            }
        }
    }
}

