package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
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
import com.example.features.ZoyaRomanticFeaturesManager
import com.example.overlay.ZoyaOverlayManager
import com.example.screenshare.ZoyaScreenShareManager
import com.example.update.GitHubUpdateChecker
import com.example.update.UpdateCheckResult
import kotlinx.coroutines.launch
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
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
    ALL_FEATURES_GUIDE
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
            it.startsWith("AQ.")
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
    var updateResult by remember { mutableStateOf<UpdateCheckResult>(UpdateCheckResult.Idle) }
    var availableUpdateTag by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()
    var currentTab by remember { mutableStateOf(ZoyaTab.HOME) }
    val zoyaState by ZoyaForegroundService.stateFlow.collectAsState()
    val isZoyaPaused by ZoyaForegroundService.isPausedFlow.collectAsState()
    val audioLevel by ZoyaForegroundService.audioLevelFlow.collectAsState()
    val isScreenSharing by ZoyaScreenShareManager.isSharingFlow.collectAsState()
    val screenShareFrames by ZoyaScreenShareManager.framesSentFlow.collectAsState()
    val voicePhotoReq by ZoyaExtraPowerFeatures.voicePhotoRequestFlow.collectAsState()
    val isFindMyPhoneActive by ZoyaExtraPowerFeatures.isFindMyPhoneActiveFlow.collectAsState()
    val isAntiTheftArmed by ZoyaCyberPowerManager.isAntiTheftArmedFlow.collectAsState()
    val isHandWaveMagicActive by ZoyaCyberPowerManager.isHandWaveMagicFlow.collectAsState()
    val fakeCallState by ZoyaCyberPowerManager.fakeCallStateFlow.collectAsState()
    val romanticOverlayState by ZoyaRomanticFeaturesManager.heartOverlayFlow.collectAsState()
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
            kotlinx.coroutines.delay(320L)
            val preferredVoice = prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede"
            VoicePreviewPlayer.speakGuideText(
                context = context,
                cacheKey = "${preferredVoice}_home_boss_welcome",
                spokenText = "Welcome Boss! Ekhon theke apnar mobile ar shadharon mobile nei, pura hacking level-er hoye geche! Ami sathe achi — ja help ba kaj kora lagbe amake bolben, ami sob korbo, apnar mobile-e hat deyar-o dorkar nei!",
                voiceName = preferredVoice,
                onStarted = { isBossWelcomeSpeaking = true },
                onAudioLevel = { level -> bossWelcomeAudioLevel = level },
                onFinished = {
                    bossWelcomeAudioLevel = 0f
                    isBossWelcomeSpeaking = false
                }
            )
        }
    }

    // Auto-arm Sleep Wake-Word standby so "Hey Zoya", "Wake up Zoya" & "Hey Arohi" work right away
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

    LaunchedEffect(openNotificationsTrigger) {
        if (openNotificationsTrigger > 0) {
            activeSubScreen = ZoyaSubScreen.NOTIFICATIONS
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
            updateResult = UpdateCheckResult.Loading
        }
        coroutineScope.launch {
            val res = GitHubUpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
            updateResult = res
            if (res is UpdateCheckResult.Success && res.release.isUpdateAvailable) {
                availableUpdateTag = res.release.tagName
                showUpdateDialog = true
            } else if (res is UpdateCheckResult.Success) {
                availableUpdateTag = null
            }
        }
    }

    LaunchedEffect(Unit) {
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
                        "Zoya ghumacche \uD83D\uDE34 — 'Hey Zoya', 'Wake up Zoya' ba 'Hey Arohi' bolo",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    context.stopService(Intent(context, ZoyaForegroundService::class.java))
                    serviceStarted = false
                }
            }
        }
    }

    fun isFreeConversationCommand(command: String): Boolean {
        val lower = command.lowercase()
        return lower.contains("kemon acho") ||
            lower.contains("developer ke") ||
            lower.contains("গল্প koro") ||
            lower.contains("website")
    }

    fun sendCommandOrWake(command: String) {
        if (isFreeTrial && !isFreeConversationCommand(command)) {
            lockedFeaturePrompt = "Zoya Pro Features (Kotha bola chara baki sob feature)"
            return
        }
        if (!aiEnabledByOwner) {
            Toast.makeText(context, "Owner ne AI service abhi OFF kar rakha hai", Toast.LENGTH_SHORT).show()
            ZoyaLicenseController.refreshLiveStatus(context, force = true)
            return
        }
        val normalized = command.trim()
        if (normalized.isEmpty()) return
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

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianAuroraBackdrop(state = zoyaState)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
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

                if (isAntiTheftArmed || isHandWaveMagicActive) {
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
                                if (isHandWaveMagicActive) {
                                    ZoyaCyberPowerManager.setHandWaveMagicMode(context, false)
                                }
                                Toast.makeText(context, "Sensor Guards Disarmed", Toast.LENGTH_SHORT).show()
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
                            val labelText = buildString {
                                if (isAntiTheftArmed) append("Anti-Theft Motion Guard ARMED")
                                if (isAntiTheftArmed && isHandWaveMagicActive) append(" • ")
                                if (isHandWaveMagicActive) append("Hand-Wave Torch ON")
                            }
                            Text(
                                text = "$labelText • Tap to Off",
                                style = MaterialTheme.typography.labelMedium,
                                color = PearlWhite,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "DISARM",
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

                // Main Content Area above the Floating Dock
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when (currentTab) {
                        ZoyaTab.HOME -> HomeTabContent(
                            zoyaState = if (isBossWelcomeSpeaking) ZoyaState.SPEAKING else zoyaState,
                            audioLevel = if (isBossWelcomeSpeaking) {
                                maxOf(bossWelcomeAudioLevel, 0.36f)
                            } else {
                                audioLevel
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
                            onCheckUpdates = { triggerUpdateCheck() },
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
                                                "Settings-er bhitor ChatGPT API Key add koro",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            activeSubScreen = ZoyaSubScreen.SETTINGS
                                        } else {
                                            ZoyaChatGptManager.sendUserMessage(context, text)
                                            promptDraft = ""
                                        }
                                    }
                                }
                            },
                            onOpenChatGptSettings = {
                                activeSubScreen = ZoyaSubScreen.SETTINGS
                            }
                        )
                    }
                }

                // Signature Floating Bottom Curved Dock with Protruding Center Mic FAB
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

        ZoyaSettingsDrawer(
            visible = showMenu,
            availableUpdateTag = availableUpdateTag,
            isFreeTrial = isFreeTrial,
            onDismiss = { showMenu = false },
            onOpenPersonal = { activeSubScreen = ZoyaSubScreen.PERSONAL },
            onOpenVoiceEngine = { activeSubScreen = ZoyaSubScreen.VOICE_ENGINE },
            onOpenSettings = { activeSubScreen = ZoyaSubScreen.SETTINGS },
            onOpenApiKey = { showApiKeyDialog = true },
            onOpenAppUpdate = {
                if (updateResult is UpdateCheckResult.Idle || updateResult is UpdateCheckResult.Error) {
                    triggerUpdateCheck()
                } else {
                    showUpdateDialog = true
                }
            },
            onOpenRules = { showRulesDialog = true },
            onOpenAbout = { showAboutDialog = true }
        )

        when (activeSubScreen) {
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
                onBack = { activeSubScreen = ZoyaSubScreen.NONE }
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

    if (showApiKeyDialog) {
        var tempKey by remember { mutableStateOf(apiKey) }
        AlertDialog(
            containerColor = ObsidianElevated,
            titleContentColor = PearlWhite,
            textContentColor = SilverMuted,
            onDismissRequest = { showApiKeyDialog = false },
            title = {
                Text(
                    text = "Gemini API Key (AQ.)",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PearlWhite
                )
            },
            text = {
                Column {
                    Text(
                        text = "Enter your 'AQ.' Gemini API key to activate Zoya.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextField(
                        value = tempKey,
                        onValueChange = { tempKey = it },
                        placeholder = { Text("AQ....") },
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
                        text = "Get your 'AQ.' API key",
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
                        if (cleaned.isNotEmpty() && !VoicePreviewPlayer.isVertexExpressKey(cleaned)) {
                            Toast.makeText(context, "Sirf 'AQ.' key paste karo", Toast.LENGTH_SHORT).show()
                            return@TextButton
                        }
                        prefs.edit().putString("api_key", cleaned).apply()
                        apiKey = cleaned.ifEmpty { buildConfigKey }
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
            onCheckNow = { triggerUpdateCheck() },
            onOpenUrl = { url ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            },
            onDismiss = { showUpdateDialog = false }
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

    fakeCallState?.let { callState ->
        Surface(
            color = ObsidianDeep.copy(alpha = 0.98f),
            modifier = Modifier
                .fillMaxSize()
                .testTag("fake_incoming_call_overlay")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 28.dp, vertical = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (callState.isAnswered) "Call in Progress • 00:14" else "Incoming Call...",
                        style = MaterialTheme.typography.labelLarge,
                        color = EmeraldGlow
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    Surface(
                        color = SkyGlowPrimary.copy(alpha = 0.22f),
                        shape = CircleShape,
                        border = BorderStroke(2.dp, SkyGlowLight.copy(alpha = 0.6f)),
                        modifier = Modifier.size(96.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = "Caller Avatar",
                                tint = PearlWhite,
                                modifier = Modifier.size(48.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = callState.callerName,
                        style = MaterialTheme.typography.displayMedium,
                        color = PearlWhite,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = callState.callerNumber,
                        style = MaterialTheme.typography.bodyLarge,
                        color = SilverMuted
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            color = CrimsonSoft,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .clickable { ZoyaCyberPowerManager.dismissFakeIncomingCall() }
                                .testTag("fake_call_decline_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Clear,
                                    contentDescription = "Decline Call",
                                    tint = PearlWhite,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (callState.isAnswered) "End Call" else "Decline",
                            style = MaterialTheme.typography.labelMedium,
                            color = PearlWhite
                        )
                    }

                    if (!callState.isAnswered) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                color = EmeraldGlow,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .clickable { ZoyaCyberPowerManager.answerFakeIncomingCall() }
                                    .testTag("fake_call_answer_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Call,
                                        contentDescription = "Answer Call",
                                        tint = ObsidianDeep,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Answer",
                                style = MaterialTheme.typography.labelMedium,
                                color = PearlWhite
                            )
                        }
                    }
                }
            }
        }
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
}

@Composable
private fun HomeTabContent(
    zoyaState: ZoyaState,
    audioLevel: Float,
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
    val calendar = remember { Calendar.getInstance() }
    val dayNumber = remember { SimpleDateFormat("d", Locale.getDefault()).format(calendar.time) }
    val dayMonthText = remember { SimpleDateFormat("EEE, MMM", Locale.getDefault()).format(calendar.time) }
    val timeText = remember { SimpleDateFormat("hh:mm", Locale.getDefault()).format(calendar.time) }
    val amPmText = remember { SimpleDateFormat("a", Locale.getDefault()).format(calendar.time) }

    val greetingLabel = remember {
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

    val timeLeft = ZoyaFreeTrialManager.formatCountdown(freeTrialRemainingMs)
    val isLowTime = freeTrialRemainingMs <= 120_000L
    val trialAccent = if (isLowTime) AmberWarm else SkyGlowLight

    val stateAccent by animateColorAsState(
        targetValue = when (zoyaState) {
            ZoyaState.IDLE -> SkyGlowLight
            ZoyaState.LISTENING -> SkyGlowPrimary
            ZoyaState.THINKING -> AmberWarm
            ZoyaState.SPEAKING -> EmeraldGlow
        },
        animationSpec = tween(400),
        label = "homeAccent"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Grouped Top Section so Greeting + User Name stays tightly positioned at the top
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
        // Top Header (Zoya + Free Time beside Zoya + Notifications & Menu)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (serviceStarted && zoyaState != ZoyaState.IDLE) stateAccent else SilverMuted.copy(alpha = 0.5f))
                )
                Text(
                    text = "Zoya",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PearlWhite
                )
                if (isFreeTrial) {
                    Surface(
                        color = trialAccent.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, trialAccent.copy(alpha = 0.50f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onUnlockPro)
                            .testTag("home_free_time_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = "Free Trial Time",
                                tint = trialAccent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "$timeLeft Free",
                                style = MaterialTheme.typography.labelSmall,
                                color = trialAccent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else {
                    Surface(
                        color = EmeraldGlow.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.50f))
                    ) {
                        Text(
                            text = "PRO",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldGlow,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (availableUpdateTag != null) {
                    Surface(
                        color = EmeraldGlow.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onCheckUpdates)
                    ) {
                        Text(
                            text = "Update $availableUpdateTag",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldGlow,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                Surface(
                    color = ObsidianSurfaceVariant.copy(alpha = 0.8f),
                    shape = CircleShape,
                    border = BorderStroke(
                        1.dp,
                        if (hasUnreadNotifications) EmeraldGlow.copy(alpha = 0.6f) else HairlineBorder
                    )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        IconButton(
                            onClick = onOpenNotifications,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("notifications_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = "Notifications and updates",
                                tint = if (hasUnreadNotifications) EmeraldGlow else PearlWhite
                            )
                        }
                        if (hasUnreadNotifications) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 10.dp, end = 10.dp)
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldGlow)
                            )
                        }
                    }
                }

                Surface(
                    color = ObsidianSurfaceVariant.copy(alpha = 0.8f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    IconButton(
                        onClick = onOpenMenu,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Settings",
                            tint = PearlWhite
                        )
                    }
                }
            }
        }

        // Second Row: Greeting + User Name from Personal ("Tumhara naam")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 0.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenPersonal)
                    .testTag("home_user_name_greeting"),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = greetingLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = SilverMuted,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = customerName,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 28.sp
                    ),
                    color = PearlWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Right Status / Buy Key Squircle Card (matching the right badge in the screenshot)
            Surface(
                color = Color.Transparent,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(
                    1.dp,
                    if (isFreeTrial) SkyGlowLight.copy(alpha = 0.45f) else EmeraldGlow.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .shadow(
                        elevation = 8.dp,
                        shape = RoundedCornerShape(20.dp),
                        ambientColor = SkyGlowPrimary.copy(alpha = 0.35f),
                        spotColor = SkyGlowLight.copy(alpha = 0.35f)
                    )
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF1E2D52).copy(alpha = 0.95f),
                                Color(0xFF121C36).copy(alpha = 0.95f)
                            )
                        ),
                        RoundedCornerShape(20.dp)
                    )
                    .clickable {
                        if (isFreeTrial) {
                            onUnlockPro()
                        }
                    }
                    .testTag("home_status_energy_card")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isFreeTrial) Icons.Rounded.Key else Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (isFreeTrial) AmberWarm else EmeraldGlow,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = if (isFreeTrial) "Pro Key" else "Pro",
                            style = MaterialTheme.typography.titleSmall,
                            color = PearlWhite,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = if (isFreeTrial) "Buy / Activate" else "Unlocked",
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverMuted
                        )
                    }
                }
            }
        }
        }

        // Centerpiece Orb + Wake-Word Status
        val isWakeWordActive by ZoyaWakeWordEngine.isListeningFlow.collectAsState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ZoyaAuraCore(state = zoyaState, audioLevel = audioLevel, isPaused = isZoyaPaused)
            Spacer(modifier = Modifier.height(6.dp))
            val orbStatusText = when {
                isZoyaPaused && isWakeWordActive -> "Standby ON • 'Hey Zoya', 'Wake up Zoya' ba 'Hey Arohi' bolo"
                isZoyaPaused -> "Zoya ghumacche \uD83D\uDE34 — 'Hey Zoya', 'Wake up Zoya' ba 'Hey Arohi' bolo"
                !serviceStarted || zoyaState == ZoyaState.IDLE -> ""
                zoyaState == ZoyaState.LISTENING -> "Bolun Sunchi"
                zoyaState == ZoyaState.THINKING -> "Thinking..."
                zoyaState == ZoyaState.SPEAKING -> "Speaking"
                else -> ""
            }
            Text(
                text = orbStatusText,
                style = MaterialTheme.typography.labelLarge,
                color = if (isZoyaPaused && isWakeWordActive) SkyGlowLight else if (isZoyaPaused) SilverMuted else stateAccent,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // Lower Reference Bento Section (3 Pills + 3 Squircle Cards + Capsule Input)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Row 1: 3 Tactile Pill Buttons (Gaane, Creator, Torch)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val localPrefs = remember(context) {
                    context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                }
                SoftClayPillButton(
                    label = "Gaane",
                    icon = Icons.Rounded.MusicNote,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val favSong = localPrefs.getString("favorite_song", "")?.trim().orEmpty()
                        val musicApp = localPrefs.getString("preferred_music_app", "YT Music") ?: "YT Music"
                        if (favSong.isNotEmpty()) {
                            onTriggerCommand("Zoya, $musicApp par mera favourite gaana '$favSong' bajao")
                        } else {
                            onTriggerCommand("Zoya, play a relaxing song")
                        }
                    }
                )
                SoftClayPillButton(
                    label = "Creator",
                    icon = Icons.Rounded.AutoAwesome,
                    modifier = Modifier.weight(1f),
                    onClick = { onTriggerCommand("Zoya, tomar developer ke?") }
                )
                SoftClayPillButton(
                    label = "Torch",
                    icon = Icons.Rounded.FlashlightOn,
                    modifier = Modifier.weight(1f),
                    onClick = { onTriggerCommand("Zoya, turn on torch") }
                )
            }

            // Row 2: 3 Square Squircle Cards (Time/Mic, Aaj, Mood)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Card 1: Somoy / Voice Status
                SoftClayBentoCard(
                    modifier = Modifier.weight(1f),
                    onClick = { onTriggerCommand("Zoya, kemon acho?") }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (zoyaState == ZoyaState.SPEAKING) Icons.Rounded.MicOff else Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = SilverMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Somoy",
                            style = MaterialTheme.typography.labelMedium,
                            color = SilverMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp),
                        color = PearlWhite,
                        maxLines = 1
                    )
                    Text(
                        text = if (zoyaState == ZoyaState.SPEAKING) "Mic Muted" else "$amPmText • Ready",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WaterDrop,
                            contentDescription = null,
                            tint = stateAccent,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = if (serviceStarted) zoyaState.name.lowercase().replaceFirstChar { it.uppercase() } else "Standby",
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverMuted
                        )
                    }
                }

                // Card 2: Aaj (Today)
                SoftClayBentoCard(
                    modifier = Modifier.weight(1f),
                    onClick = { onTriggerCommand("Zoya, ajker tarikh koto?") }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarToday,
                            contentDescription = null,
                            tint = SilverMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Aaj",
                            style = MaterialTheme.typography.labelMedium,
                            color = SilverMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = dayNumber,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                        color = PearlWhite
                    )
                    Text(
                        text = dayMonthText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                }

                // Card 3: Mood (with heart watermark like reference)
                SoftClayBentoCard(
                    modifier = Modifier.weight(1f),
                    onClick = { onTriggerCommand("Zoya, amar mood ta bhalo kore dao") }
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = null,
                            tint = RoseSilk.copy(alpha = 0.20f),
                            modifier = Modifier
                                .size(62.dp)
                                .align(Alignment.CenterEnd)
                                .offset(x = 6.dp, y = 12.dp)
                        )
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = null,
                                    tint = RoseSilk.copy(alpha = 0.85f),
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Mood",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SilverMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = when (currentEmotion) {
                                    EmotionalTone.NEUTRAL -> "Pyaar..."
                                    EmotionalTone.HAPPY -> "Khushi"
                                    EmotionalTone.SAD -> "Gentle"
                                    EmotionalTone.STRESSED -> "Calm"
                                    EmotionalTone.TIRED -> "Cozy"
                                    EmotionalTone.GRATEFUL -> "Sweet"
                                },
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                                color = PearlWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when (currentEmotion) {
                                    EmotionalTone.NEUTRAL -> "Sab bhalo"
                                    else -> currentEmotion.label
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                        }
                    }
                }
            }

            // Row 3: Capsule Prompt Input Bar ("Zoya se kuch bhi poochho...")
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
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.03f))
            )
        ),
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = SkyGlowLight,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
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
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(PearlWhite.copy(alpha = 0.14f), PearlWhite.copy(alpha = 0.03f))
            )
        ),
        modifier = modifier
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                RoundedCornerShape(26.dp)
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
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
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(PearlWhite.copy(alpha = 0.15f), PearlWhite.copy(alpha = 0.04f))
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.verticalGradient(listOf(ObsidianSurfaceVariant, CardBottomShade)),
                RoundedCornerShape(50)
            )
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
                tint = SilverMuted,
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
                        color = SilverMuted.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = PearlWhite),
                    cursorBrush = SolidColor(SkyGlowLight),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                color = ObsidianElevated,
                shape = CircleShape,
                border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f))
            ) {
                IconButton(
                    onClick = onSend,
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send to Zoya",
                        tint = SkyGlowLight,
                        modifier = Modifier.size(18.dp)
                    )
                }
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

    val centerTopColor = when {
        isSpeaking -> EmeraldGlow
        isActive -> AuroraViolet
        else -> SkyGlowLight
    }
    val centerBottomColor = when {
        isSpeaking -> AuroraTeal
        isActive -> SkyGlowDeep
        else -> SkyGlowPrimary
    }

    val centerTag = when {
        apiKeyMissing -> "setup_api_button"
        !serviceStarted -> "start_zoya_button"
        zoyaState == ZoyaState.IDLE -> "reconnect_button"
        else -> "disconnect_button"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        // Floating Dock Container
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = Color.Transparent,
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.04f))
                )
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(
                    Brush.verticalGradient(listOf(ObsidianSurfaceVariant, DockSurface)),
                    RoundedCornerShape(32.dp)
                )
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

        // Protruding Glowing Center Mic FAB
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-14).dp),
            contentAlignment = Alignment.Center
        ) {
            // Soft outer aura halo
            Canvas(modifier = Modifier.size(80.dp)) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            centerBottomColor.copy(alpha = 0.45f),
                            Color.Transparent
                        )
                    )
                )
            }

            Box(
                modifier = Modifier
                    .size(66.dp)
                    .shadow(14.dp, CircleShape, ambientColor = centerBottomColor, spotColor = centerBottomColor)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(centerTopColor, centerBottomColor)))
                    .border(2.dp, PearlWhite.copy(alpha = 0.25f), CircleShape)
                    .clickable(onClick = onCenterMicClick)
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
    Box(
        modifier = modifier
            .height(58.dp)
            .padding(horizontal = 3.dp)
            .clip(RoundedCornerShape(20.dp))
            .then(
                if (selected) {
                    Modifier.background(
                        Brush.verticalGradient(listOf(SkyGlowLight, SkyGlowPrimary))
                    )
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick),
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
                    tint = if (selected) ObsidianDeep else SilverMuted.copy(alpha = if (locked) 0.55f else 1f),
                    modifier = Modifier.size(22.dp)
                )
                if (locked) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Locked",
                        tint = AmberWarm,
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
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) ObsidianDeep else SilverMuted.copy(alpha = if (locked) 0.55f else 1f),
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
            QuickToolAction("Candlelight Date & Lullaby", "রোমান্টিক ক্যান্ডেল-লাইট ডেট বা রাতের ঘুম পাড়ানি ফিসফিসানি", "Zoya, cholo candlelight date-e jai", Icons.Rounded.Favorite),
            QuickToolAction("Romantic Shayari & Love Note", "বাংলা/হিন্দি রোমান্টিক শায়েরি ও লাভ মেসেজ লেখো", "Zoya, ekta mishti romantic shayari bolo", Icons.Rounded.AutoAwesome),
            QuickToolAction("Couple Truth-or-Dare Game", "দুষ্টু-মিষ্টি রোমান্টিক Truth or Dare ও Love Quiz", "Zoya, cholo romantic Truth or Dare game kheli", Icons.Rounded.Favorite),
            QuickToolAction("Jealous Girlfriend & Love Meter", "অভিমানী গার্লফ্রেন্ড মোড ও লাভ ক্যালকুলেটর", "Zoya, amader love percentage koto?", Icons.Rounded.Favorite),
            QuickToolAction("Zoya VIP Boss Briefing", "Time, battery, RAM, khoroch ও security report এক কথায়", "Zoya, Boss Briefing dao", Icons.Rounded.AutoAwesome),
            QuickToolAction("Live Screen Share", "Zoya apnar mobile-er pora screen dekhbe", "Screen share on koro", Icons.Rounded.ScreenShare),
            QuickToolAction("Voice Auto-Typing Anywhere", "WhatsApp, FB, Chrome-er যেকোনো বক্সে মুখে বলে টাইপ", "Box-e type koro Assalamu Alaikum kemon achen", Icons.AutoMirrored.Rounded.Send),
            QuickToolAction("Hands-Free Auto Scroll", "Voice diye Reels, TikTok, FB scroll ও Back/Home control", "Screen niche scroll koro", Icons.Rounded.SwipeVertical),
            QuickToolAction("Double-Tap Like & Screen Lock", "Voice দিয়ে Reels-এ Like দাও বা স্ক্রিন লক করো", "Ei video-te double tap like dao", Icons.Rounded.Favorite),
            QuickToolAction("Voice Selfie & Camera", "3 second countdown diye auto selfie তোলো", "Ekta selfie tolo", Icons.Rounded.CameraAlt),
            QuickToolAction("Hands-Free Call Answer/Reject", "মুখে বলেই Incoming Call রিসিভ বা স্পিকার অন করো", "Speaker on kore call receive koro", Icons.Rounded.Call),
            QuickToolAction("Media Player Control", "Gaan বা ভিডিও Pause, Play, Next বা Previous করো", "Gaan pause koro", Icons.Rounded.MusicNote),
            QuickToolAction("Daily Expense & Hisab Khata", "প্রতিদিনের খরচের হিসাব রাখো ও মোট হিসাব জানো", "Ajker mot khoroch koto hoyeche hisab bolo", Icons.Rounded.CalendarToday),
            QuickToolAction("Anti-Theft Motion Security", "কেউ পকেট বা চার্জার থেকে ফোন ধরলেই সাইরেন বাজবে", "Anti-theft motion security guard on koro", Icons.Rounded.Lock),
            QuickToolAction("Cyber System Radar & Booster", "RAM, Storage, CPU তাপমাত্রা ও Wi-Fi স্পিড চেক ও বুস্ট", "Phone-er full cyber system report dao aar boost koro", Icons.Rounded.GraphicEq),
            QuickToolAction("Stealth Blackout Mode", "১ সেকেন্ডে ব্রাইটনেস ১% ও মিউট করে সিক্রেট মোড", "Stealth blackout mode on koro", Icons.Rounded.Bedtime),
            QuickToolAction("Escape Fake Incoming Call", "৫ সেকেন্ড পর আসল রিংটোনসহ ফেইক ইনকামিং কল আসবে", "5 second por Boss Office theke ekta fake call dao", Icons.Rounded.Call),
            QuickToolAction("Hand-Wave Sensor Magic", "ফোন না ছুঁয়ে উপর দিয়ে হাত নাড়লেই ফ্ল্যাশলাইট জ্বলবে", "Hand wave magic mode on koro", Icons.Rounded.FlashlightOn),
            QuickToolAction("Cyber Voice FX & DJ Mode", "Robot, Anime বা Deep Boss গলায় কথা ও মিমিক্রি", "Robot voice-e bolo I am Zoya Cyber Assistant", Icons.Rounded.GraphicEq),
            QuickToolAction("Currency & Math Converter", "Dollar, Riyal, Dirham, Euro থেকে বাংলাদেশি টাকায় হিসাব", "100 Dollar aar 500 Saudi Riyal-e koto Bangladeshi Taka hoy bolo", Icons.Rounded.AutoAwesome),
            QuickToolAction("Smart Busy Auto-Reply Mode", "ঘুমানোর বা ব্যস্ত থাকার সময় অটো রিপ্লাই মোড", "Busy auto reply mode on koro", Icons.AutoMirrored.Rounded.Chat),
            QuickToolAction("Screen Highlight & Clipboard Genie", "স্ক্রিনের লেখা বা কপি করা লিংক মেমোরিতে সেভ করো", "Clipboard-e ki copy kora ache poro", Icons.Rounded.Translate),
            QuickToolAction("Secret Voice Vault & Time Capsule", "গোপন পাসওয়ার্ড বা ডায়েরি ভল্টে সেভ করে রাখো", "Amar secret vault-e ki ki save ache bolo", Icons.Rounded.Key),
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
    onSendPrompt: () -> Unit,
    onOpenChatGptSettings: () -> Unit
) {
    val context = LocalContext.current
    val messages by ZoyaChatGptManager.messages.collectAsStateWithLifecycle()
    val isSending by ZoyaChatGptManager.isSending.collectAsStateWithLifecycle()
    val configuredKey by ZoyaChatGptManager.configuredKey.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        ZoyaChatGptManager.syncKeyState(context)
    }

    LaunchedEffect(messages.size, isSending) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val hasChatGptKey = configuredKey.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Zoya Chat",
                    style = MaterialTheme.typography.headlineMedium,
                    color = PearlWhite
                )
                Text(
                    text = when {
                        isSending -> "Zoya typing..."
                        hasChatGptKey -> "ChatGPT Ready"
                        else -> "ChatGPT API Key required in Settings"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = when {
                        isSending -> AmberWarm
                        hasChatGptKey -> EmeraldGlow
                        else -> CrimsonSoft
                    }
                )
            }
            SoftClayPillButton(
                label = if (hasChatGptKey) "ChatGPT Key" else "Add Key",
                icon = Icons.Rounded.Key,
                modifier = Modifier.width(142.dp),
                onClick = onOpenChatGptSettings
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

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
                        text = if (hasChatGptKey) "Start chatting with Zoya" else "ChatGPT API Key Set Koro",
                        style = MaterialTheme.typography.titleMedium,
                        color = PearlWhite
                    )
                    Text(
                        text = if (hasChatGptKey) {
                            "Niche message likhe Zoya-er sathe chat koro."
                        } else {
                            "Settings-er bhitor ChatGPT API Key option-e apnar 'sk-...' key save koro."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { message ->
                    val isUser = message.role == "user"
                    val isZoya = message.role == "assistant"
                    val isError = message.role == "error"
                    val displayLabel = when {
                        isUser -> "You: ${message.text}"
                        isZoya -> "Zoya: ${message.text}"
                        else -> message.text
                    }
                    Surface(
                        color = when {
                            isUser -> SkyGlowPrimary.copy(alpha = 0.18f)
                            isZoya -> AuroraTeal.copy(alpha = 0.14f)
                            isError -> CrimsonSoft.copy(alpha = 0.16f)
                            else -> ObsidianSurfaceVariant.copy(alpha = 0.78f)
                        },
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(
                            1.dp,
                            when {
                                isUser -> SkyGlowLight.copy(alpha = 0.35f)
                                isZoya -> AuroraTeal.copy(alpha = 0.30f)
                                isError -> CrimsonSoft.copy(alpha = 0.45f)
                                else -> HairlineBorder
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = displayLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isError) CrimsonSoft else PearlWhite.copy(alpha = 0.94f),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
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
}

