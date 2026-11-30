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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.ZoyaForegroundService
import com.example.accessibility.ZoyaAccessibilityService
import androidx.compose.ui.draw.alpha
import com.example.chat.ZoyaChatGptManager
import com.example.features.ZoyaCyberPowerManager
import com.example.features.ZoyaRomanticFeaturesManager
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import com.example.live.ZoyaWakeWordEngine
import com.example.overlay.ZoyaOverlayManager
import com.example.screenshare.ZoyaScreenShareManager
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZoyaSettingsScreen(
    floatingOrbEnabled: Boolean,
    hasOverlayPermission: Boolean,
    permissionsSummary: Pair<Int, Int>,
    isFreeTrial: Boolean = false,
    onUnlockPro: (String) -> Unit = {},
    onToggleFloatingOrb: (Boolean) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenPersonal: () -> Unit,
    onOpenVoiceEngine: () -> Unit,
    onOpenAllPermissions: () -> Unit,
    onOpenAllFeaturesGuide: () -> Unit = {},
    onOpenApiKey: () -> Unit,
    onOpenAppUpdate: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }

    var selectedPersonality by remember {
        mutableStateOf(
            ZoyaPersonality.fromKey(prefs.getString("personality_mode", ZoyaPersonality.GIRLFRIEND.key))
        )
    }
    var selectedLanguage by remember {
        mutableStateOf(ZoyaLanguage.fromKey(prefs.getString("preferred_language", null)))
    }
    val activeVoice = remember {
        prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede"
    }
    var sleepWakeWordEnabled by remember {
        mutableStateOf(ZoyaWakeWordEngine.isEnabled(context))
    }
    var chargingAnimEnabled by remember {
        mutableStateOf(com.example.overlay.ZoyaChargingAnimationManager.isEnabled(context))
    }
    var romanticNickname by remember {
        mutableStateOf(ZoyaRomanticFeaturesManager.getCustomNickname(context))
    }
    var anniversaryDate by remember {
        mutableStateOf(prefs.getString(ZoyaRomanticFeaturesManager.KEY_ANNIVERSARY_DATE, "") ?: "")
    }
    var jealousModeEnabled by remember {
        mutableStateOf(ZoyaRomanticFeaturesManager.isJealousModeEnabled(context))
    }
    var lateNightWhisperEnabled by remember {
        mutableStateOf(ZoyaRomanticFeaturesManager.isLateNightWhisperEnabled(context))
    }
    var missYouCheckInEnabled by remember {
        mutableStateOf(ZoyaRomanticFeaturesManager.isMissYouCheckInEnabled(context))
    }
    var heartbeatHapticsEnabled by remember {
        mutableStateOf(ZoyaRomanticFeaturesManager.isHeartbeatHapticsEnabled(context))
    }
    val isAntiTheftArmed = ZoyaCyberPowerManager.isAntiTheftArmedFlow.value
    val isHandWaveActive = ZoyaCyberPowerManager.isHandWaveMagicFlow.value
    var busyAutoReplyEnabled by remember {
        mutableStateOf(prefs.getBoolean("zoya_auto_reply_enabled", false))
    }
    var notificationReaderEnabled by remember {
        mutableStateOf(prefs.getBoolean("zoya_notif_reader_enabled", true))
    }
    var batteryVoiceAlertEnabled by remember {
        mutableStateOf(prefs.getBoolean("zoya_battery_voice_alert", true))
    }
    var chatGptKeyInput by remember {
        mutableStateOf(ZoyaChatGptManager.resolveApiKey(context))
    }
    var hideChatGptKey by remember { mutableStateOf(true) }
    var chatGptStatusMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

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
                title = "Settings",
                onBack = onBack,
                backTestTag = "settings_sub_back_button",
                trailingIcon = Icons.Rounded.Security,
                trailingDescription = "All Permissions",
                onTrailingClick = onOpenAllPermissions
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (isFreeTrial) {
                    ProLockedInlineBanner(
                        title = "Free Mode • Pro Settings Locked",
                        subtitle = "Romantic, Cyber Security ও Smart Control ফিচারগুলো Pro সাবস্ক্রিপশনে আনলক হবে।",
                        buttonLabel = "Unlock Pro",
                        onClick = { onUnlockPro("Zoya Pro Settings") },
                        modifier = Modifier.testTag("settings_pro_upgrade_banner")
                    )
                }

                // 0. All Permission (inside Settings)
                PersonalSectionCard(
                    icon = Icons.Rounded.Security,
                    title = "All Permission",
                    subtitle = "${permissionsSummary.first} / ${permissionsSummary.second} permissions granted"
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (permissionsSummary.first == permissionsSummary.second) {
                                "Sob permissions ready ache"
                            } else {
                                "Mic, Overlay, Accessibility & more"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (permissionsSummary.first == permissionsSummary.second) EmeraldGlow else SilverMuted
                        )
                        SelectableSoftChip(
                            label = if (permissionsSummary.first == permissionsSummary.second) "View All" else "Allow Now",
                            selected = permissionsSummary.first < permissionsSummary.second,
                            onClick = onOpenAllPermissions
                        )
                    }
                }

                // 1. Floating Siri Orb
                PersonalSectionCard(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Floating Siri Orb",
                    subtitle = if (hasOverlayPermission) {
                        "Zoya start thakle app theke ber hole orb bhashe"
                    } else {
                        "Overlay permission allow koro orb dekhanor jonno"
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = when {
                                !hasOverlayPermission -> "Permission dorkar"
                                floatingOrbEnabled -> "Active when outside app"
                                else -> "Disabled"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (hasOverlayPermission && floatingOrbEnabled) EmeraldGlow else SilverMuted
                        )

                        if (!hasOverlayPermission) {
                            SelectableSoftChip(
                                label = "Allow karo",
                                selected = true,
                                onClick = onRequestOverlayPermission
                            )
                        } else {
                            Switch(
                                checked = floatingOrbEnabled,
                                onCheckedChange = onToggleFloatingOrb,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianDeep,
                                    checkedTrackColor = SkyGlowLight,
                                    uncheckedThumbColor = PearlWhite,
                                    uncheckedTrackColor = ObsidianElevated
                                ),
                                modifier = Modifier.testTag("settings_floating_orb_switch")
                            )
                        }
                    }
                }

                // 1B. Sleep Mode & Background Wake-Word
                val isWakeListeningLive by ZoyaWakeWordEngine.isListeningFlow.collectAsState()
                val lastHeardWakeText by ZoyaWakeWordEngine.lastHeardTextFlow.collectAsState()
                PersonalSectionCard(
                    icon = Icons.Rounded.Mic,
                    title = "Sleep Wake-Word Mode",
                    subtitle = "'Ghumao' / 'Chole jao' bolle sleep hobe o Orb lukabe • 'Hey Zoya' bole abar jagao"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when {
                                        !sleepWakeWordEnabled -> "Disabled (Manual 'Chalu koro' only)"
                                        isWakeListeningLive -> "Live Mic Listening (Ready to Wake!)"
                                        else -> "Active in Sleep Mode"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (sleepWakeWordEnabled) EmeraldGlow else SilverMuted
                                )
                                Text(
                                    text = "Wake phrases: Hey Zoya • Wake up Zoya • Hey Arohi",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SilverMuted
                                )
                                if (sleepWakeWordEnabled && !lastHeardWakeText.isNullOrBlank()) {
                                    Text(
                                        text = "Last heard: \"$lastHeardWakeText\"",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SkyGlowLight
                                    )
                                }
                            }
                            Switch(
                                checked = sleepWakeWordEnabled,
                                onCheckedChange = { enabled ->
                                    sleepWakeWordEnabled = enabled
                                    ZoyaWakeWordEngine.setEnabled(context, enabled)
                                    ZoyaForegroundService.activeService?.onSleepWakeWordPreferenceChanged(enabled)
                                    Toast.makeText(
                                        context,
                                        if (enabled) "Sleep Wake-Word ON" else "Sleep Wake-Word OFF",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianDeep,
                                    checkedTrackColor = SkyGlowLight,
                                    uncheckedThumbColor = PearlWhite,
                                    uncheckedTrackColor = ObsidianElevated
                                ),
                                modifier = Modifier.testTag("settings_sleep_wake_word_switch")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SelectableSoftChip(
                                label = "Ghumao Ekhon (Sleep)",
                                selected = false,
                                onClick = {
                                    val active = ZoyaForegroundService.activeService
                                    if (active != null) {
                                        active.pauseZoyaInBackground()
                                        Toast.makeText(
                                            context,
                                            "Zoya ghumacche \uD83D\uDE34 — Notification-e 'Chalu koro' ba wake word bolo",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        val hasMic = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (!hasMic) {
                                            Toast.makeText(
                                                context,
                                                "Age Microphone permission allow koro",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            onOpenAllPermissions()
                                        } else {
                                            val intent = Intent(context, ZoyaForegroundService::class.java).apply {
                                                action = ZoyaForegroundService.ACTION_START_SLEEP_MODE
                                            }
                                            ContextCompat.startForegroundService(context, intent)
                                            Toast.makeText(
                                                context,
                                                "Sleep Notification chalu hoyeche \uD83D\uDE34",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            )
                        }
                    }
                }

                // 1C. Cool Charging Animation + Voice Reaction
                PersonalSectionCard(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = "Charging Animation & Voice",
                    subtitle = "Charger lagalei glowing animation dekhabe ar Zoya mishti golay react korbe"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (chargingAnimEnabled) {
                                        "Active (Plug-in & 100% Full Alert)"
                                    } else {
                                        "Disabled"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (chargingAnimEnabled) EmeraldGlow else SilverMuted
                                )
                                Text(
                                    text = "Overlay ON thakle Home screen-eo glowing animation dekhabe",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SilverMuted
                                )
                            }
                            Switch(
                                checked = chargingAnimEnabled,
                                onCheckedChange = { enabled ->
                                    chargingAnimEnabled = enabled
                                    com.example.overlay.ZoyaChargingAnimationManager.setEnabled(context, enabled)
                                    Toast.makeText(
                                        context,
                                        if (enabled) "Charging Animation ON ⚡" else "Charging Animation OFF",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianDeep,
                                    checkedTrackColor = SkyGlowLight,
                                    uncheckedThumbColor = PearlWhite,
                                    uncheckedTrackColor = ObsidianElevated
                                ),
                                modifier = Modifier.testTag("settings_charging_anim_switch")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SelectableSoftChip(
                                label = "Preview Animation ⚡",
                                selected = false,
                                onClick = {
                                    com.example.overlay.ZoyaChargingAnimationManager.showPreview(context)
                                }
                            )
                        }
                    }
                }

                // 2. Zoya Personality Mode
                PersonalSectionCard(
                    icon = Icons.Rounded.Psychology,
                    title = "Zoya Personality",
                    subtitle = "${selectedPersonality.label} • ${selectedPersonality.description}"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ZoyaPersonality.entries.forEach { personality ->
                            SelectableSoftChip(
                                label = personality.label,
                                selected = selectedPersonality == personality,
                                onClick = {
                                    selectedPersonality = personality
                                    prefs.edit()
                                        .putString("personality_mode", personality.key)
                                        .apply()
                                    ZoyaForegroundService.activeService?.refreshSession()
                                    Toast.makeText(context, "Zoya (${personality.label}) active!", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }

                // 3. Language
                PersonalSectionCard(
                    icon = Icons.Rounded.Language,
                    title = "Language",
                    subtitle = "Zoya kis bhasha me baat karegi (${selectedLanguage.label})"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ZoyaLanguage.entries.forEach { lang ->
                            SelectableSoftChip(
                                label = lang.label,
                                selected = selectedLanguage == lang,
                                onClick = {
                                    selectedLanguage = lang
                                    prefs.edit().putString("preferred_language", lang.key).apply()
                                    ZoyaForegroundService.activeService?.refreshSession()
                                    Toast.makeText(context, "Language: ${lang.label}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }

                // 4. ChatGPT API Key (Chat System Only — Voice system remains unchanged)
                PersonalSectionCard(
                    icon = Icons.Rounded.Key,
                    title = "ChatGPT API Key (Chat System)",
                    subtitle = if (chatGptKeyInput.isNotBlank()) {
                        "Active for Chat tab only • Voice uses existing setup"
                    } else {
                        "Shudhu Chat system-er jonno OpenAI ChatGPT API key (sk-...)"
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "ChatGPT Key New (OpenAI theke key nao)",
                            style = MaterialTheme.typography.labelLarge,
                            color = SkyGlowLight,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    runCatching {
                                        val intent = Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://platform.openai.com/api-keys")
                                        )
                                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(intent)
                                    }.onFailure {
                                        Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(vertical = 4.dp)
                                .testTag("get_chatgpt_api_key_link")
                        )

                        RecessedInputBox(
                            value = chatGptKeyInput,
                            onValueChange = {
                                chatGptKeyInput = it
                                chatGptStatusMessage = null
                            },
                            placeholder = "sk-proj-...",
                            visualTransformation = if (hideChatGptKey) {
                                PasswordVisualTransformation()
                            } else {
                                VisualTransformation.None
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { hideChatGptKey = !hideChatGptKey },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = if (hideChatGptKey) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                        contentDescription = if (hideChatGptKey) "Show ChatGPT API key" else "Hide ChatGPT API key",
                                        tint = SilverMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        )

                        chatGptStatusMessage?.let { (ok, msg) ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (ok) EmeraldGlow else CrimsonSoft
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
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
                                        val saved = ZoyaChatGptManager.saveApiKey(context, chatGptKeyInput)
                                        chatGptKeyInput = saved
                                        chatGptStatusMessage = if (saved.isNotEmpty()) {
                                            true to "ChatGPT API key saved for Chat system!"
                                        } else {
                                            false to "ChatGPT API key cleared."
                                        }
                                        Toast.makeText(
                                            context,
                                            if (saved.isNotEmpty()) "ChatGPT API key saved!" else "ChatGPT API key cleared",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                    .testTag("save_chatgpt_api_key_button")
                            ) {
                                Text(
                                    text = "Save ChatGPT Key",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = ObsidianDeep,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                                )
                            }

                            SelectableSoftChip(
                                label = "ChatGPT Key New",
                                selected = false,
                                onClick = {
                                    runCatching {
                                        val intent = Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://platform.openai.com/api-keys")
                                        )
                                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(intent)
                                    }.onFailure {
                                        Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )

                            if (chatGptKeyInput.isNotEmpty()) {
                                SelectableSoftChip(
                                    label = "Clear",
                                    selected = false,
                                    onClick = {
                                        ZoyaChatGptManager.clearApiKey(context)
                                        chatGptKeyInput = ""
                                        chatGptStatusMessage = false to "ChatGPT API key cleared."
                                        Toast.makeText(context, "ChatGPT key cleared", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }

                // 4B. Category 1: Romantic Girlfriend Features Settings
                PersonalSectionCard(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Romantic Girlfriend Features",
                    subtitle = if (isFreeTrial) {
                        "Pro Subscription Required • Nickname, Jealous Mode & Heartbeat"
                    } else {
                        "Nickname ($romanticNickname), Jealous Mode, Heartbeat & Whisper"
                    },
                    isLocked = isFreeTrial,
                    badge = {
                        ProBadgePill(
                            isLocked = isFreeTrial,
                            modifier = Modifier.testTag("settings_romantic_pro_badge")
                        )
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isFreeTrial) {
                            ProLockedInlineBanner(
                                title = "Pro Subscription Required",
                                subtitle = "Romantic Girlfriend settings আনলক করতে Pro License অ্যাক্টিভ করুন।",
                                buttonLabel = "Unlock",
                                onClick = { onUnlockPro("Romantic Girlfriend Features") },
                                modifier = Modifier.testTag("settings_romantic_locked_banner")
                            )
                        }

                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.alpha(if (isFreeTrial) 0.58f else 1f)
                        ) {
                            Text(
                                text = "Adorer Nickname (Zoya ki bole dakbe)",
                                style = MaterialTheme.typography.labelLarge,
                                color = SilverMuted
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                listOf("Jaan", "Shona", "Baby", "Babu", "Kolija").forEach { petName ->
                                    SelectableSoftChip(
                                        label = petName,
                                        selected = !isFreeTrial && romanticNickname.equals(petName, ignoreCase = true),
                                        onClick = {
                                            if (isFreeTrial) {
                                                onUnlockPro("Custom Romantic Nickname")
                                            } else {
                                                romanticNickname = petName
                                                ZoyaRomanticFeaturesManager.setCustomNickname(context, petName)
                                                ZoyaForegroundService.activeService?.refreshSession()
                                                Toast.makeText(context, "Nickname: $petName", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    )
                                }
                            }

                            Text(
                                text = "Special Anniversary / First Talk Date (YYYY-MM-DD)",
                                style = MaterialTheme.typography.labelLarge,
                                color = SilverMuted
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isFreeTrial) {
                                            Modifier.clickable { onUnlockPro("Anniversary Tracker") }
                                        } else {
                                            Modifier
                                        }
                                    )
                            ) {
                                RecessedInputBox(
                                    value = anniversaryDate,
                                    onValueChange = {
                                        if (isFreeTrial) {
                                            onUnlockPro("Anniversary Tracker")
                                        } else {
                                            anniversaryDate = it
                                            prefs.edit().putString(ZoyaRomanticFeaturesManager.KEY_ANNIVERSARY_DATE, it.trim()).apply()
                                        }
                                    },
                                    placeholder = if (isFreeTrial) "Pro Required (e.g. 2025-02-14)" else "e.g. 2025-02-14"
                                )
                            }

                            SettingsToggleRow(
                                title = "Jealous & Possessive GF Mode",
                                subtitle = "Onno meye ba Siri-r nam bolle mishti abhiman korbe",
                                checked = jealousModeEnabled,
                                isProFeature = true,
                                isLocked = isFreeTrial,
                                onLockedClick = { onUnlockPro("Jealous & Possessive GF Mode") },
                                onCheckedChange = {
                                    jealousModeEnabled = it
                                    prefs.edit().putBoolean(ZoyaRomanticFeaturesManager.KEY_JEALOUS_MODE, it).apply()
                                }
                            )
                            SettingsToggleRow(
                                title = "Late-Night Whisper & Lullaby Mode",
                                subtitle = "Raat-e fisfis kore ghum parani kotha bolbe",
                                checked = lateNightWhisperEnabled,
                                isProFeature = true,
                                isLocked = isFreeTrial,
                                onLockedClick = { onUnlockPro("Late-Night Whisper & Lullaby Mode") },
                                onCheckedChange = {
                                    lateNightWhisperEnabled = it
                                    prefs.edit().putBoolean(ZoyaRomanticFeaturesManager.KEY_LATE_NIGHT_WHISPER, it).apply()
                                }
                            )
                            SettingsToggleRow(
                                title = "Sweet 'Miss You' Check-in Alerts",
                                subtitle = "Kotha na bolle nije theke khoj nibe",
                                checked = missYouCheckInEnabled,
                                isProFeature = true,
                                isLocked = isFreeTrial,
                                onLockedClick = { onUnlockPro("Sweet Miss You Check-in") },
                                onCheckedChange = {
                                    missYouCheckInEnabled = it
                                    prefs.edit().putBoolean(ZoyaRomanticFeaturesManager.KEY_MISS_YOU_CHECKIN, it).apply()
                                }
                            )
                            SettingsToggleRow(
                                title = "Virtual Hug Heartbeat Vibration",
                                subtitle = "Hug ba kiss dile Lub-Dub heartbeat vibrate korbe",
                                checked = heartbeatHapticsEnabled,
                                isProFeature = true,
                                isLocked = isFreeTrial,
                                onLockedClick = { onUnlockPro("Virtual Hug Heartbeat Vibration") },
                                onCheckedChange = {
                                    heartbeatHapticsEnabled = it
                                    prefs.edit().putBoolean(ZoyaRomanticFeaturesManager.KEY_HEARTBEAT_HAPTICS, it).apply()
                                }
                            )
                        }
                    }
                }

                // 4C. Category 2: Cyber & Zoya Security Guards
                PersonalSectionCard(
                    icon = Icons.Rounded.Security,
                    title = "Cyber & Zoya Security",
                    subtitle = if (isFreeTrial) {
                        "Pro Subscription Required • Anti-Theft, Hand-Wave & Auto-Reply"
                    } else {
                        "Anti-Theft Motion Guard, Hand-Wave Torch & Busy Auto-Reply"
                    },
                    isLocked = isFreeTrial,
                    badge = {
                        ProBadgePill(
                            isLocked = isFreeTrial,
                            modifier = Modifier.testTag("settings_cyber_pro_badge")
                        )
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isFreeTrial) {
                            ProLockedInlineBanner(
                                title = "Pro Subscription Required",
                                subtitle = "Cyber Security ও Sensor Guards আনলক করতে Pro অ্যাক্টিভ করুন।",
                                buttonLabel = "Unlock",
                                onClick = { onUnlockPro("Cyber & Zoya Security") },
                                modifier = Modifier.testTag("settings_cyber_locked_banner")
                            )
                        }

                        var localAntiTheft by remember(isAntiTheftArmed) { mutableStateOf(isAntiTheftArmed) }
                        var localHandWave by remember(isHandWaveActive) { mutableStateOf(isHandWaveActive) }

                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.alpha(if (isFreeTrial) 0.58f else 1f)
                        ) {
                            SettingsToggleRow(
                                title = "Anti-Theft Pocket & Charger Guard",
                                subtitle = "Phone dhorlei 100% siren o voice warning bajabe",
                                checked = localAntiTheft,
                                isProFeature = true,
                                isLocked = isFreeTrial,
                                onLockedClick = { onUnlockPro("Anti-Theft Pocket & Charger Guard") },
                                onCheckedChange = {
                                    localAntiTheft = it
                                    val msg = ZoyaCyberPowerManager.setAntiTheftGuard(context, it)
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            )
                            SettingsToggleRow(
                                title = "Hand-Wave Proximity Sensor Magic",
                                subtitle = "Phone na chuye upor diye haat narlei Torch jwolbe",
                                checked = localHandWave,
                                isProFeature = true,
                                isLocked = isFreeTrial,
                                onLockedClick = { onUnlockPro("Hand-Wave Proximity Sensor Magic") },
                                onCheckedChange = {
                                    localHandWave = it
                                    val msg = ZoyaCyberPowerManager.setHandWaveMagicMode(context, it)
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            )
                            SettingsToggleRow(
                                title = "Smart Busy / Sleeping Auto-Reply",
                                subtitle = "Busy thakle message notification-e auto status bolbe",
                                checked = busyAutoReplyEnabled,
                                isProFeature = true,
                                isLocked = isFreeTrial,
                                onLockedClick = { onUnlockPro("Smart Busy Auto-Reply") },
                                onCheckedChange = {
                                    busyAutoReplyEnabled = it
                                    ZoyaCyberPowerManager.setAutoReplyBotMode(context, it, "")
                                }
                            )
                        }
                    }
                }

                // 4D. Category 3: Smart Assistant & Mobile Control Settings
                PersonalSectionCard(
                    icon = Icons.Rounded.NotificationsActive,
                    title = "Smart Assistant & Control",
                    subtitle = if (isFreeTrial) {
                        "Pro Subscription Required • Screen Share, Reader & Control"
                    } else {
                        "Screen Share, Notification Reader, Battery Alert & Accessibility"
                    },
                    isLocked = isFreeTrial,
                    badge = {
                        ProBadgePill(
                            isLocked = isFreeTrial,
                            modifier = Modifier.testTag("settings_control_pro_badge")
                        )
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isFreeTrial) {
                            ProLockedInlineBanner(
                                title = "Pro Subscription Required",
                                subtitle = "Live Screen Share ও Mobile Control ফিচারগুলো শুধু Pro-তে চলবে।",
                                buttonLabel = "Unlock",
                                onClick = { onUnlockPro("Smart Assistant & Control") },
                                modifier = Modifier.testTag("settings_control_locked_banner")
                            )
                        }

                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.alpha(if (isFreeTrial) 0.58f else 1f)
                        ) {
                            SettingsToggleRow(
                                title = "Voice Notification & Caller Reader",
                                subtitle = "WhatsApp, SMS o Caller-er nam pore shonabe",
                                checked = notificationReaderEnabled,
                                isProFeature = true,
                                isLocked = isFreeTrial,
                                onLockedClick = { onUnlockPro("Voice Notification Reader") },
                                onCheckedChange = {
                                    notificationReaderEnabled = it
                                    prefs.edit().putBoolean("zoya_notif_reader_enabled", it).apply()
                                }
                            )
                            SettingsToggleRow(
                                title = "Smart Battery & Charging Voice Alerts",
                                subtitle = "Charger lagale, 100% full hole ba low battery-te bolbe",
                                checked = batteryVoiceAlertEnabled,
                                isProFeature = true,
                                isLocked = isFreeTrial,
                                onLockedClick = { onUnlockPro("Smart Battery Voice Alerts") },
                                onCheckedChange = {
                                    batteryVoiceAlertEnabled = it
                                    prefs.edit().putBoolean("zoya_battery_voice_alert", it).apply()
                                }
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                SelectableSoftChip(
                                    label = if (isFreeTrial) "Start Live Screen Share (PRO)" else "Start Live Screen Share",
                                    selected = false,
                                    onClick = {
                                        if (isFreeTrial) {
                                            onUnlockPro("Live Screen Share")
                                        } else {
                                            ZoyaScreenShareManager.requestStartScreenShare(context)
                                        }
                                    }
                                )
                                SelectableSoftChip(
                                    label = "Accessibility Auto-Click",
                                    selected = isAccessibilityEnabled(context),
                                    onClick = {
                                        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    }
                                )
                            }
                        }
                    }
                }

                // 5. Quick Links (Voice, Personal, Permissions, API Key, Update)
                PersonalSectionCard(
                    icon = Icons.Rounded.Tune,
                    title = "Quick controls",
                    subtitle = "Voice ($activeVoice), permissions & updates"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SelectableSoftChip(
                            label = "Voice engine",
                            selected = false,
                            onClick = onOpenVoiceEngine
                        )
                        SelectableSoftChip(
                            label = "Personal",
                            selected = false,
                            onClick = onOpenPersonal
                        )
                        SelectableSoftChip(
                            label = "All Permission",
                            selected = false,
                            onClick = onOpenAllPermissions
                        )
                        SelectableSoftChip(
                            label = "Voice API Key",
                            selected = false,
                            onClick = onOpenApiKey
                        )
                        SelectableSoftChip(
                            label = "Upgrade (v${BuildConfig.VERSION_NAME})",
                            selected = false,
                            onClick = onOpenAppUpdate
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ProLockedInlineBanner(
    title: String,
    subtitle: String,
    buttonLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = AmberWarm.copy(alpha = 0.13f),
        border = BorderStroke(1.dp, AmberWarm.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(AmberWarm.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "Pro Subscription Required",
                    tint = AmberWarm,
                    modifier = Modifier.size(16.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = AmberWarm
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = PearlWhite.copy(alpha = 0.85f)
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = AmberWarm,
                modifier = Modifier.clip(RoundedCornerShape(50))
            ) {
                Text(
                    text = buttonLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                    color = ObsidianDeep,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    isProFeature: Boolean = false,
    isLocked: Boolean = false,
    onLockedClick: (() -> Unit)? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (isLocked && onLockedClick != null) {
                    Modifier.clickable(onClick = onLockedClick)
                } else {
                    Modifier
                }
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isLocked) PearlWhite.copy(alpha = 0.78f) else PearlWhite,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isProFeature) {
                    ProBadgePill(isLocked = isLocked, compact = true)
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SilverMuted
            )
        }
        if (isLocked) {
            Surface(
                shape = CircleShape,
                color = AmberWarm.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, AmberWarm.copy(alpha = 0.45f)),
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable { onLockedClick?.invoke() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Locked Pro setting",
                        tint = AmberWarm,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        } else {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = ObsidianDeep,
                    checkedTrackColor = SkyGlowLight,
                    uncheckedThumbColor = PearlWhite,
                    uncheckedTrackColor = ObsidianElevated
                )
            )
        }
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
