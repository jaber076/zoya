package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.accessibility.ZoyaAccessibilityService
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import com.example.overlay.ZoyaOverlayManager
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

private data class PermissionEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val isGranted: Boolean,
    val runtimePermission: String? = null,
    val onOpenSpecialSettings: (() -> Unit)? = null
)

internal fun isAccessibilityEnabled(context: Context): Boolean {
    if (ZoyaAccessibilityService.instance != null) return true
    return try {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        enabledServices.contains(context.packageName, ignoreCase = true)
    } catch (_: Exception) {
        false
    }
}

internal fun countGrantedPermissions(context: Context): Pair<Int, Int> {
    val runtimePerms = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.CAMERA)
        add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val runtimeGranted = runtimePerms.count {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    val overlayGranted = if (ZoyaOverlayManager.canDrawOverlays(context)) 1 else 0
    val accessGranted = if (isAccessibilityEnabled(context)) 1 else 0
    val writeSettingsGranted = if (Settings.System.canWrite(context)) 1 else 0
    val batteryGranted = if (
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
    ) 1 else 0
    val notifListenerGranted = if (
        (Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: "")
            .contains(context.packageName)
    ) 1 else 0
    val total = runtimePerms.size + 5
    val granted = runtimeGranted + overlayGranted + accessGranted + writeSettingsGranted + batteryGranted + notifListenerGranted
    return granted to total
}

private data class SettingsHubRowData(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val keywords: String = "",
    val showProBadge: Boolean = false,
    val isProLocked: Boolean = false,
    val testTag: String = "",
    val onClick: () -> Unit
)

private data class SettingsHubSectionData(
    val header: String,
    val items: List<SettingsHubRowData>
)

@Composable
fun ZoyaSettingsScreen(
    floatingOrbEnabled: Boolean,
    hasOverlayPermission: Boolean,
    permissionsSummary: Pair<Int, Int>,
    isFreeTrial: Boolean = false,
    initialDetailPage: SettingsDetailPage = SettingsDetailPage.HUB,
    onUnlockPro: (String) -> Unit = {},
    onToggleFloatingOrb: (Boolean) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenPersonal: () -> Unit,
    onOpenVoiceEngine: () -> Unit,
    onOpenAllPermissions: () -> Unit,
    onOpenAllFeaturesGuide: () -> Unit = {},
    onOpenApiKey: () -> Unit,
    onOpenAppUpdate: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    onOpenBrain: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }

    var activeDetailPage by remember { mutableStateOf(initialDetailPage) }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(initialDetailPage) {
        if (initialDetailPage != SettingsDetailPage.HUB) {
            activeDetailPage = initialDetailPage
        }
    }

    var assistantName by remember {
        mutableStateOf(prefs.getString("assistant_name", "Zoya")?.ifBlank { "Zoya" } ?: "Zoya")
    }
    var selectedPersonality by remember(activeDetailPage) {
        mutableStateOf(
            ZoyaPersonality.fromKey(prefs.getString("personality_mode", ZoyaPersonality.GIRLFRIEND.key))
        )
    }
    var autoMemoryEnabled by remember {
        mutableStateOf(com.example.brain.ZoyaBrainRepository.isAutoMemoryEnabled(context))
    }
    val touchGuardEnabled by com.example.features.ZoyaTouchGuardManager.isMasterEnabledFlow.collectAsState()
    val intruderEnabled by com.example.features.ZoyaIntruderSelfieManager.isEnabledFlow.collectAsState()
    val intruderUnseenCount by com.example.features.ZoyaIntruderSelfieManager.unseenAlertCountFlow.collectAsState()
    val reelsRunning by com.example.features.ZoyaReelsAutoScrollManager.isRunningFlow.collectAsState()
    val reelsIntervalSec by com.example.features.ZoyaReelsAutoScrollManager.intervalSecFlow.collectAsState()
    val autoReplyEnabled by com.example.features.ZoyaAutoReplyManager.isEnabledFlow.collectAsState()
    val autoReplyMode by com.example.features.ZoyaAutoReplyManager.replyModeFlow.collectAsState()

    LaunchedEffect(Unit) {
        com.example.features.ZoyaTouchGuardManager.syncPreferences(context)
        com.example.features.ZoyaIntruderSelfieManager.syncPreferences(context)
        com.example.features.ZoyaReelsAutoScrollManager.syncPreferences(context)
        com.example.features.ZoyaAutoReplyManager.syncPreferences(context)
        com.example.features.ZoyaRemoteBluetoothLightManager.syncPreferences(context)
    }

    val selectedLanguage = remember(activeDetailPage) {
        ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
    }
    val activeVoice = remember(activeDetailPage) {
        com.example.live.ZoyaVoices.normalizeVoiceName(
            prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" }
        )
    }

    AnimatedContent(
        targetState = activeDetailPage,
        transitionSpec = {
            if (targetState != SettingsDetailPage.HUB) {
                (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { it / 5 } +
                    fadeIn(tween(180))) togetherWith
                    (slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -it / 6 } +
                        fadeOut(tween(140)))
            } else {
                (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 5 } +
                    fadeIn(tween(180))) togetherWith
                    (slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { it / 5 } +
                        fadeOut(tween(140)))
            }
        },
        label = "settings_page_transition"
    ) { detailPage ->
        if (detailPage != SettingsDetailPage.HUB) {
            ZoyaSettingsDetailPageHost(
                page = detailPage,
                floatingOrbEnabled = floatingOrbEnabled,
                hasOverlayPermission = hasOverlayPermission,
                isFreeTrial = isFreeTrial,
                onUnlockPro = onUnlockPro,
                onToggleFloatingOrb = onToggleFloatingOrb,
                onRequestOverlayPermission = onRequestOverlayPermission,
                onOpenAllPermissions = onOpenAllPermissions,
                onOpenApiKey = onOpenApiKey,
                onOpenNotifications = onOpenNotifications,
                onBackToHub = { activeDetailPage = SettingsDetailPage.HUB }
            )
            return@AnimatedContent
        }

        BackHandler(onBack = onBack)

        val sections = remember(
            selectedPersonality,
            selectedLanguage,
            activeVoice,
            permissionsSummary,
            isFreeTrial,
            floatingOrbEnabled,
            hasOverlayPermission,
            touchGuardEnabled,
            intruderEnabled,
            intruderUnseenCount,
            autoReplyEnabled
        ) {
            listOf(
                SettingsHubSectionData(
                    header = "ACCOUNT",
                    items = listOf(
                        SettingsHubRowData(
                            id = "personal",
                            title = "Personal",
                            subtitle = "Tumhara naam, music aur Gemini API key",
                            icon = Icons.Rounded.Person,
                            keywords = "name gender language phone music spotify youtube key",
                            testTag = "settings_row_personal",
                            onClick = onOpenPersonal
                        ),
                        SettingsHubRowData(
                            id = "pro_plan",
                            title = if (isFreeTrial) "Pro Subscription" else "Zoya Pro Active",
                            subtitle = if (isFreeTrial) {
                                "Free Trial active • Romantic, Cyber Security aur Control unlock karo"
                            } else {
                                "Pro license active • Announcements aur account status dekho"
                            },
                            icon = Icons.Rounded.AutoAwesome,
                            keywords = "pro license subscription upgrade unlock key plan",
                            showProBadge = true,
                            isProLocked = isFreeTrial,
                            testTag = "settings_pro_upgrade_banner",
                            onClick = {
                                if (isFreeTrial) {
                                    onUnlockPro("Zoya Pro Settings")
                                } else {
                                    onOpenNotifications()
                                }
                            }
                        )
                    )
                ),
                SettingsHubSectionData(
                    header = "ASSISTANT",
                    items = listOf(
                        SettingsHubRowData(
                            id = "zoya_persona",
                            title = "Zoya",
                            subtitle = "Persona (${selectedPersonality.label}), bhasha (${selectedLanguage.label})",
                            icon = Icons.Rounded.Psychology,
                            keywords = "persona personality mood girlfriend best friend bangla hindi english",
                            testTag = "settings_row_persona",
                            onClick = { activeDetailPage = SettingsDetailPage.PERSONA_LANGUAGE }
                        ),
                        SettingsHubRowData(
                            id = "voice_engine",
                            title = "Voice engine",
                            subtitle = "Awaaz ($activeVoice) — wo kaise sunti, sochti aur bolti hai",
                            icon = Icons.Rounded.GraphicEq,
                            keywords = "voice audio aoede kore preview sound",
                            testTag = "settings_row_voice",
                            onClick = onOpenVoiceEngine
                        ),
                        SettingsHubRowData(
                            id = "wake_orb",
                            title = "Wake-Word & Floating Orb",
                            subtitle = if (hasOverlayPermission && floatingOrbEnabled) {
                                "Floating Siri Orb active • Sleep 'Hey Jervis' wake-word"
                            } else {
                                "Sleep 'Hey Jervis' wake-word aur Floating Siri Orb"
                            },
                            icon = Icons.Rounded.Mic,
                            keywords = "orb siri overlay wake word hey jervis jarvis ghumao sleep",
                            testTag = "settings_row_wake_orb",
                            onClick = { activeDetailPage = SettingsDetailPage.WAKE_AND_ORB }
                        ),
                        SettingsHubRowData(
                            id = "secret_settings",
                            title = "Secret settings",
                            subtitle = "Girlfriend mode, Nickname, Jealous & Heartbeat",
                            icon = Icons.Rounded.Lock,
                            keywords = "romantic girlfriend nickname jaan shona jealous whisper kiss hug anniversary",
                            showProBadge = true,
                            isProLocked = isFreeTrial,
                            testTag = "settings_row_secret",
                            onClick = { activeDetailPage = SettingsDetailPage.ROMANTIC }
                        ),
                        SettingsHubRowData(
                            id = "skills",
                            title = "Skills",
                            subtitle = "Zoya ke saare voice commands aur feature guide",
                            icon = Icons.Rounded.Bolt,
                            keywords = "skills commands guide help features playbook",
                            testTag = "settings_row_skills",
                            onClick = onOpenAllFeaturesGuide
                        )
                    )
                ),
                SettingsHubSectionData(
                    header = "KAAM AUR MESSAGES",
                    items = listOf(
                        SettingsHubRowData(
                            id = "messages_whatsapp",
                            title = "Messages aur WhatsApp",
                            subtitle = if (autoReplyEnabled) {
                                "WhatsApp Auto-Reply ON • Background me khud jawab degi"
                            } else {
                                "Voice message reader, caller announce aur WhatsApp auto-reply"
                            },
                            icon = Icons.AutoMirrored.Rounded.Chat,
                            keywords = "whatsapp sms message notification reader caller auto reply busy background talk",
                            showProBadge = true,
                            isProLocked = isFreeTrial,
                            testTag = "settings_row_messages",
                            onClick = { activeDetailPage = SettingsDetailPage.MESSAGES_AND_ALERTS }
                        ),
                        SettingsHubRowData(
                            id = "reels_auto_scroll",
                            title = "Reels auto-scroll",
                            subtitle = "Kya Zoya khud Instagram ka Auto scroll on kare (${reelsIntervalSec}s)",
                            icon = Icons.Rounded.PlayArrow,
                            keywords = "reels instagram tiktok shorts auto scroll swipe interval",
                            testTag = "settings_row_reels_scroll",
                            onClick = { activeDetailPage = SettingsDetailPage.REELS_AUTO_SCROLL }
                        ),
                        SettingsHubRowData(
                            id = "screen_control",
                            title = "Mobile Control & Bluetooth",
                            subtitle = "Live Screen Share, Accessibility Auto-Click & Smart Bluetooth Connect",
                            icon = Icons.Rounded.ScreenShare,
                            keywords = "screen share accessibility auto click mobile control bluetooth headphone speaker",
                            showProBadge = true,
                            isProLocked = isFreeTrial,
                            testTag = "settings_row_screen_control",
                            onClick = { activeDetailPage = SettingsDetailPage.SCREEN_AND_CONTROL }
                        )
                    )
                ),
                SettingsHubSectionData(
                    header = "PRIVACY & SECURITY",
                    items = listOf(
                        SettingsHubRowData(
                            id = "touch_guard",
                            title = "Touch Guard",
                            subtitle = if (touchGuardEnabled) {
                                "Chalu hai • Screen wake, motion & charger unplug photo + siren alert"
                            } else {
                                "Tum paas na ho tab phone pe nazar rakhta hai (Front camera photo & siren)"
                            },
                            icon = Icons.Rounded.PanTool,
                            keywords = "touch guard intruder photo front camera charger unplug screen wake siren",
                            testTag = "settings_row_touch_guard",
                            onClick = { activeDetailPage = SettingsDetailPage.TOUCH_GUARD }
                        ),
                        SettingsHubRowData(
                            id = "intruder_selfie",
                            title = if (intruderUnseenCount > 0) "Intruder Selfie Vault ($intruderUnseenCount)" else "Intruder Selfie Vault",
                            subtitle = if (intruderEnabled) {
                                "ACTIVE • Wrong PIN/password dile chupchap selfie vault-e save korbe"
                            } else {
                                "Keu bhul password ba pattern dile front camera diye gopon chobi tolbe"
                            },
                            icon = Icons.Rounded.CameraFront,
                            keywords = "intruder selfie wrong password pin pattern vault photo lockscreen security",
                            testTag = "settings_row_intruder_selfie",
                            onClick = { activeDetailPage = SettingsDetailPage.INTRUDER_SELFIE }
                        ),
                        SettingsHubRowData(
                            id = "cyber_guard",
                            title = "Anti-Theft & Clap Finder",
                            subtitle = "Clap & Whistle to Find Phone & Anti-Theft Pocket Siren Guard",
                            icon = Icons.Rounded.Security,
                            keywords = "security anti theft siren pocket charger clap whistle tali shis find phone",
                            showProBadge = true,
                            isProLocked = isFreeTrial,
                            testTag = "settings_row_security",
                            onClick = { activeDetailPage = SettingsDetailPage.SECURITY_GUARD }
                        )
                    )
                ),
                SettingsHubSectionData(
                    header = "YAADEIN AUR DATA",
                    items = listOf(
                        SettingsHubRowData(
                            id = "yaadein",
                            title = "Yaadein (Zoya Brain)",
                            subtitle = "Apni on-device yaadein, pasand aur napasand dekho",
                            icon = Icons.Rounded.Psychology,
                            keywords = "yaadein memory brain like dislike data export",
                            testTag = "settings_row_yaadein",
                            onClick = onOpenBrain
                        )
                    )
                ),
                SettingsHubSectionData(
                    header = "SYSTEM",
                    items = listOf(
                        SettingsHubRowData(
                            id = "permissions",
                            title = "All Permissions",
                            subtitle = "${permissionsSummary.first} / ${permissionsSummary.second} granted — Mic, Overlay, Accessibility",
                            icon = Icons.Rounded.Tune,
                            keywords = "permission mic contacts camera call overlay accessibility",
                            testTag = "settings_row_permissions",
                            onClick = onOpenAllPermissions
                        ),
                        SettingsHubRowData(
                            id = "api_keys",
                            title = "API Keys",
                            subtitle = "Voice aur Chat system ke liye Gemini API key",
                            icon = Icons.Rounded.Key,
                            keywords = "api key gemini voice chat aq aiza",
                            testTag = "settings_row_api_keys",
                            onClick = { activeDetailPage = SettingsDetailPage.API_KEYS }
                        ),
                        SettingsHubRowData(
                            id = "battery_saver",
                            title = "Battery Saver",
                            subtitle = "Background-e Zoya-ke active rakhar battery optimization control",
                            icon = Icons.Rounded.BatteryChargingFull,
                            keywords = "battery saver optimization background",
                            testTag = "settings_row_battery",
                            onClick = { activeDetailPage = SettingsDetailPage.BATTERY_CHARGING }
                        ),
                        SettingsHubRowData(
                            id = "app_update",
                            title = "App Update",
                            subtitle = "Abhi: v${BuildConfig.VERSION_NAME} • Naya update check karo",
                            icon = Icons.Rounded.SystemUpdate,
                            keywords = "update version upgrade github release",
                            testTag = "settings_row_update",
                            onClick = onOpenAppUpdate
                        )
                    )
                )
            )
        }

        val filteredSections = remember(searchQuery, sections) {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) {
                sections
            } else {
                sections.mapNotNull { section ->
                    val matching = section.items.filter { item ->
                        item.title.lowercase().contains(q) ||
                            item.subtitle.lowercase().contains(q) ||
                            item.keywords.lowercase().contains(q) ||
                            section.header.lowercase().contains(q)
                    }
                    if (matching.isEmpty()) null else section.copy(items = matching)
                }
            }
        }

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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = ObsidianSurfaceVariant.copy(alpha = 0.9f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f))
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_sub_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = PearlWhite
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Text(
                        text = assistantName.trim().ifEmpty { "Zoya" },
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Surface(
                        color = ObsidianSurfaceVariant.copy(alpha = 0.9f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f))
                    ) {
                        IconButton(
                            onClick = onOpenNotifications,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_notifications_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsNone,
                                contentDescription = "Notifications",
                                tint = PearlWhite
                            )
                        }
                    }
                }

                SettingsHubSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    if (searchQuery.isBlank()) {
                        AssistantProfileStudioSection(
                            assistantName = assistantName,
                            onAssistantNameChange = { nextName ->
                                assistantName = nextName
                                val clean = nextName.trim().ifEmpty { "Zoya" }
                                prefs.edit().putString("assistant_name", clean).apply()
                                com.example.ZoyaForegroundService.activeService?.refreshSession()
                            },
                            selectedPersonality = selectedPersonality,
                            onPersonalitySelected = { persona ->
                                selectedPersonality = persona
                                val editor = prefs.edit().putString("personality_mode", persona.key)
                                if (persona == ZoyaPersonality.ROCKET) {
                                    editor.putString("voice_name", "Fenrir")
                                    editor.putString("selected_voice", "Fenrir")
                                } else if (prefs.getString("voice_name", null).equals("Fenrir", ignoreCase = true)) {
                                    editor.putString("voice_name", "Aoede")
                                    editor.putString("selected_voice", "Aoede")
                                }
                                editor.apply()
                                com.example.ZoyaForegroundService.activeService?.refreshSession()
                                val label = if (persona == ZoyaPersonality.ROCKET) "Rocket Male" else "${assistantName.ifBlank { "Zoya" }} (${persona.label})"
                                Toast.makeText(context, "$label active!", Toast.LENGTH_SHORT).show()
                            },
                            autoMemoryEnabled = autoMemoryEnabled,
                            onAutoMemoryToggle = { enabled ->
                                autoMemoryEnabled = enabled
                                com.example.brain.ZoyaBrainRepository.setAutoMemoryEnabled(context, enabled)
                                com.example.ZoyaForegroundService.activeService?.refreshSession()
                            },
                            touchGuardEnabled = touchGuardEnabled,
                            reelsEnabled = reelsRunning,
                            reelsIntervalSec = reelsIntervalSec,
                            autoReplyEnabled = autoReplyEnabled,
                            autoReplyMode = autoReplyMode,
                            intruderEnabled = intruderEnabled,
                            intruderUnseenCount = intruderUnseenCount,
                            onOpenSecretSettings = { activeDetailPage = SettingsDetailPage.ROMANTIC },
                            onOpenBrain = onOpenBrain,
                            onOpenVoiceEngine = onOpenVoiceEngine,
                            onOpenMessagesAndWhatsApp = { activeDetailPage = SettingsDetailPage.MESSAGES_AND_ALERTS },
                            onOpenReelsAutoScroll = { activeDetailPage = SettingsDetailPage.REELS_AUTO_SCROLL },
                            onOpenTouchGuard = { activeDetailPage = SettingsDetailPage.TOUCH_GUARD },
                            onOpenIntruderSelfie = { activeDetailPage = SettingsDetailPage.INTRUDER_SELFIE }
                        )
                    }

                    val sectionsToRender = if (searchQuery.isBlank()) {
                        val hiddenIdsInStudio = setOf(
                            "zoya_persona",
                            "voice_engine",
                            "secret_settings",
                            "messages_whatsapp",
                            "reels_auto_scroll",
                            "touch_guard",
                            "intruder_selfie",
                            "yaadein"
                        )
                        filteredSections.mapNotNull { sec ->
                            val kept = sec.items.filterNot { it.id in hiddenIdsInStudio }
                            if (kept.isEmpty()) null else sec.copy(items = kept)
                        }
                    } else {
                        filteredSections
                    }

                    if (sectionsToRender.isEmpty() && searchQuery.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.10f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                                    RoundedCornerShape(24.dp)
                                )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "No settings found",
                                    tint = SkyGlowLight,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = "Koi setting nahi mili",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = PearlWhite
                                )
                                Text(
                                    text = "\"$searchQuery\" ke liye koi option nahi hai",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SilverMuted
                                )
                            }
                        }
                    } else {
                        sectionsToRender.forEach { section ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = section.header,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        letterSpacing = 1.3.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = SilverMuted.copy(alpha = 0.88f),
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )

                                SettingsHubGroupCard(items = section.items)
                            }
                        }
                    }

                    Text(
                        text = "Zoya v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium,
                        color = SilverMuted.copy(alpha = 0.72f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenAppUpdate)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingsHubSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = ObsidianSurfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(PearlWhite.copy(alpha = 0.14f), PearlWhite.copy(alpha = 0.05f))
            )
        ),
        modifier = modifier.height(48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Search settings",
                tint = SilverMuted,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Settings me dhundo",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SilverMuted.copy(alpha = 0.85f)
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = PearlWhite),
                    cursorBrush = SolidColor(SkyGlowLight),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_search_input")
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = SilverMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsHubGroupCard(
    items: List<SettingsHubRowData>
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(PearlWhite.copy(alpha = 0.14f), PearlWhite.copy(alpha = 0.04f))
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                RoundedCornerShape(24.dp)
            )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            items.forEachIndexed { index, item ->
                SettingsHubItemRow(item = item)
                if (index < items.lastIndex) {
                    HorizontalDivider(
                        color = PearlWhite.copy(alpha = 0.08f),
                        thickness = 1.dp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsHubItemRow(
    item: SettingsHubRowData
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(onClick = item.onClick)
            .then(if (item.testTag.isNotEmpty()) Modifier.testTag(item.testTag) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ObsidianElevated.copy(alpha = 0.92f))
                .border(1.dp, PearlWhite.copy(alpha = 0.10f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = item.title,
                tint = SkyGlowLight,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    ),
                    color = PearlWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.showProBadge) {
                    ProBadgePill(isLocked = item.isProLocked, compact = true)
                }
            }
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                ),
                color = SilverMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = "Open ${item.title}",
            tint = SilverMuted.copy(alpha = 0.72f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun AllPermissionsScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshTick++
    }

    val entries = remember(refreshTick) {
        buildList {
            add(
                PermissionEntry(
                    id = "mic",
                    title = "Microphone",
                    subtitle = "Zoya ke saath live voice baat karne ke liye",
                    icon = Icons.Rounded.Mic,
                    isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                    runtimePermission = Manifest.permission.RECORD_AUDIO
                )
            )
            add(
                PermissionEntry(
                    id = "contacts",
                    title = "Contacts",
                    subtitle = "Naam bolkar call karne ke liye",
                    icon = Icons.Rounded.Contacts,
                    isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED,
                    runtimePermission = Manifest.permission.READ_CONTACTS
                )
            )
            add(
                PermissionEntry(
                    id = "call",
                    title = "Phone Call",
                    subtitle = "Direct call lagane ke liye",
                    icon = Icons.Rounded.Call,
                    isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED,
                    runtimePermission = Manifest.permission.CALL_PHONE
                )
            )
            add(
                PermissionEntry(
                    id = "camera",
                    title = "Camera & Torch",
                    subtitle = "Flashlight on/off aur camera control ke liye",
                    icon = Icons.Rounded.CameraAlt,
                    isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
                    runtimePermission = Manifest.permission.CAMERA
                )
            )
            add(
                PermissionEntry(
                    id = "phone_state",
                    title = "Phone State",
                    subtitle = "Incoming/ongoing call status detect karne ke liye",
                    icon = Icons.Rounded.PhoneAndroid,
                    isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED,
                    runtimePermission = Manifest.permission.READ_PHONE_STATE
                )
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(
                    PermissionEntry(
                        id = "notifications",
                        title = "Notifications",
                        subtitle = "Background assistant active status dikhane ke liye",
                        icon = Icons.Rounded.NotificationsActive,
                        isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
                        runtimePermission = Manifest.permission.POST_NOTIFICATIONS
                    )
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(
                    PermissionEntry(
                        id = "bluetooth_connect",
                        title = "Bluetooth Connect & Smart Light",
                        subtitle = "Headphone, Speaker, Watch o Smart RGB Light connect korar jonno",
                        icon = Icons.Rounded.AutoAwesome,
                        isGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED,
                        runtimePermission = Manifest.permission.BLUETOOTH_CONNECT,
                        onOpenSpecialSettings = {
                            runtimePermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.BLUETOOTH_CONNECT,
                                    Manifest.permission.BLUETOOTH_SCAN
                                )
                            )
                        }
                    )
                )
            }
            add(
                PermissionEntry(
                    id = "overlay",
                    title = "Display Over Other Apps",
                    subtitle = "App se bahar Siri jaisa floating orb dikhane ke liye",
                    icon = Icons.Rounded.AutoAwesome,
                    isGranted = ZoyaOverlayManager.canDrawOverlays(context),
                    onOpenSpecialSettings = { ZoyaOverlayManager.openOverlayPermissionSettings(context) }
                )
            )
            add(
                PermissionEntry(
                    id = "accessibility",
                    title = "Accessibility Service",
                    subtitle = "WhatsApp aur apps me auto actions karne ke liye",
                    icon = Icons.Rounded.AccessibilityNew,
                    isGranted = isAccessibilityEnabled(context),
                    onOpenSpecialSettings = {
                        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                )
            )
            add(
                PermissionEntry(
                    id = "write_settings",
                    title = "Modify System Settings",
                    subtitle = "Screen brightness control karne ke liye",
                    icon = Icons.Rounded.Settings,
                    isGranted = Settings.System.canWrite(context),
                    onOpenSpecialSettings = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        ).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                )
            )
            add(
                PermissionEntry(
                    id = "battery",
                    title = "Battery Unrestricted",
                    subtitle = "Screen off thakleo background-e wake-word active rakhar jonno",
                    icon = Icons.Rounded.BatteryChargingFull,
                    isGranted = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                        ?.isIgnoringBatteryOptimizations(context.packageName) == true,
                    onOpenSpecialSettings = {
                        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(intent) }.onFailure {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:${context.packageName}")
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    }
                )
            )
            add(
                PermissionEntry(
                    id = "notif_reader",
                    title = "Notification Reader",
                    subtitle = "WhatsApp, call ar SMS notification pore shonanor jonno",
                    icon = Icons.Rounded.NotificationsActive,
                    isGranted = (Settings.Secure.getString(
                        context.contentResolver,
                        "enabled_notification_listeners"
                    ) ?: "").contains(context.packageName),
                    onOpenSpecialSettings = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        }
                    }
                )
            )
        }
    }

    val grantedCount = entries.count { it.isGranted }
    val totalCount = entries.size
    val missingRuntimePerms = entries.filter { !it.isGranted && it.runtimePermission != null }
        .mapNotNull { it.runtimePermission }

    BackHandler(onBack = onBack)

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
                title = "All Permission",
                onBack = onBack,
                backTestTag = "all_permissions_back_button",
                trailingIcon = Icons.Rounded.Security,
                trailingDescription = "Grant missing permissions",
                onTrailingClick = {
                    if (missingRuntimePerms.isNotEmpty()) {
                        runtimePermissionLauncher.launch(missingRuntimePerms.toTypedArray())
                    } else {
                        val nextSpecial = entries.firstOrNull { !it.isGranted && it.onOpenSpecialSettings != null }
                        if (nextSpecial != null) {
                            nextSpecial.onOpenSpecialSettings?.invoke()
                        } else {
                            Toast.makeText(context, "Sob permissions granted ache!", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            Brush.verticalGradient(
                                listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.04f))
                            )
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(
                                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                                RoundedCornerShape(24.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$grantedCount / $totalCount Granted",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (grantedCount == totalCount) EmeraldGlow else PearlWhite
                                )
                                Text(
                                    text = if (grantedCount == totalCount) {
                                        "Sob permission ready ache"
                                    } else {
                                        "Baki permission ek tap e allow koro"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SilverMuted
                                )
                            }

                            if (grantedCount < totalCount) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.Transparent,
                                    modifier = Modifier
                                        .shadow(8.dp, RoundedCornerShape(16.dp), ambientColor = SkyGlowPrimary, spotColor = SkyGlowPrimary)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(
                                            Brush.verticalGradient(listOf(SkyGlowLight, SkyGlowPrimary)),
                                            RoundedCornerShape(16.dp)
                                        )
                                        .clickable {
                                            if (missingRuntimePerms.isNotEmpty()) {
                                                runtimePermissionLauncher.launch(missingRuntimePerms.toTypedArray())
                                            } else {
                                                entries.firstOrNull { !it.isGranted }?.onOpenSpecialSettings?.invoke()
                                            }
                                        }
                                        .testTag("allow_all_permissions_button")
                                ) {
                                    Text(
                                        text = "Allow All",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = ObsidianDeep,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "All granted",
                                    tint = EmeraldGlow,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }
                }

                items(entries, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            Brush.verticalGradient(
                                listOf(PearlWhite.copy(alpha = 0.14f), PearlWhite.copy(alpha = 0.03f))
                            )
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                                RoundedCornerShape(22.dp)
                            )
                            .clickable(enabled = !item.isGranted) {
                                if (item.runtimePermission != null) {
                                    runtimePermissionLauncher.launch(arrayOf(item.runtimePermission))
                                } else {
                                    item.onOpenSpecialSettings?.invoke()
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(ObsidianElevated),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.title,
                                    tint = if (item.isGranted) EmeraldGlow else SkyGlowLight,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = PearlWhite
                                )
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SilverMuted
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (item.isGranted) {
                                    EmeraldGlow.copy(alpha = 0.16f)
                                } else {
                                    SkyGlowPrimary.copy(alpha = 0.22f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (item.isGranted) EmeraldGlow.copy(alpha = 0.45f) else SkyGlowLight.copy(alpha = 0.55f)
                                )
                            ) {
                                Text(
                                    text = if (item.isGranted) "Granted" else "Allow",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (item.isGranted) EmeraldGlow else SkyGlowLight,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }
        }
    }
}
