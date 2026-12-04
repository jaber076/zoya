package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.ZoyaForegroundService
import com.example.chat.ZoyaChatGptManager
import com.example.features.ZoyaCyberPowerManager
import com.example.features.ZoyaRemoteBluetoothLightManager
import com.example.features.ZoyaRomanticFeaturesManager
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import com.example.live.ZoyaWakeWordEngine
import com.example.screenshare.ZoyaScreenShareManager
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

enum class SettingsDetailPage(val title: String) {
    HUB("Settings"),
    PERSONA_LANGUAGE("Zoya Persona & Bhasha"),
    WAKE_AND_ORB("Wake-Word & Floating Orb"),
    ROMANTIC("Secret Settings"),
    MESSAGES_AND_ALERTS("Messages aur WhatsApp"),
    SCREEN_AND_CONTROL("Screen & Mobile Control"),
    SECURITY_GUARD("Security & Sensor Guard"),
    TOUCH_GUARD("Touch Guard"),
    INTRUDER_SELFIE("Intruder Selfie Vault"),
    REELS_AUTO_SCROLL("Reels auto-scroll"),
    API_KEYS("API Keys"),
    BATTERY_CHARGING("Battery Saver & Charging")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ZoyaSettingsDetailPageHost(
    page: SettingsDetailPage,
    floatingOrbEnabled: Boolean,
    hasOverlayPermission: Boolean,
    isFreeTrial: Boolean,
    onUnlockPro: (String) -> Unit,
    onToggleFloatingOrb: (Boolean) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenAllPermissions: () -> Unit,
    onOpenApiKey: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    onBackToHub: () -> Unit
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
    var notificationReaderEnabled by remember {
        mutableStateOf(com.example.features.ZoyaSmartFeaturesManager.isVoiceNotificationReaderEnabled(context))
    }
    var batteryVoiceAlertEnabled by remember {
        mutableStateOf(prefs.getBoolean("zoya_battery_voice_alert", true))
    }
    var chatGptKeyInput by remember {
        mutableStateOf(ZoyaChatGptManager.resolveApiKey(context))
    }
    var hideChatGptKey by remember { mutableStateOf(true) }
    var chatGptStatusMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    BackHandler(onBack = onBackToHub)

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianAuroraBackdrop(state = ZoyaState.IDLE)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter)
        ) {
            val useBellTrailing = page == SettingsDetailPage.TOUCH_GUARD ||
                page == SettingsDetailPage.INTRUDER_SELFIE ||
                page == SettingsDetailPage.REELS_AUTO_SCROLL
            SubScreenTopBar(
                title = page.title,
                onBack = onBackToHub,
                backTestTag = "settings_detail_back_button",
                trailingIcon = if (useBellTrailing) Icons.Rounded.NotificationsNone else Icons.Rounded.Security,
                trailingDescription = if (useBellTrailing) "Notifications" else "All Permissions",
                onTrailingClick = if (useBellTrailing) onOpenNotifications else onOpenAllPermissions
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (page) {
                    SettingsDetailPage.PERSONA_LANGUAGE -> {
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
                                            prefs.edit().putString("personality_mode", personality.key).apply()
                                            ZoyaForegroundService.activeService?.refreshSession()
                                            Toast.makeText(context, "Zoya (${personality.label}) active!", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        }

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
                    }

                    SettingsDetailPage.WAKE_AND_ORB -> {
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

                        val isWakeListeningLive by ZoyaWakeWordEngine.isListeningFlow.collectAsState()
                        val lastHeardWakeText by ZoyaWakeWordEngine.lastHeardTextFlow.collectAsState()
                        PersonalSectionCard(
                            icon = Icons.Rounded.Mic,
                            title = "Silent Zero-Beep Wake-Word",
                            subtitle = "Kono 'ton-ton' sound charai background-e nirobe shune • 'Hey Zoya' bole jagao"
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
                                                isWakeListeningLive -> "Silent VAD Listening (Zero Beep!)"
                                                else -> "Silent Mode Ready (No Ton-Ton Sound)"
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
                                                Toast.makeText(context, "Age Microphone permission allow koro", Toast.LENGTH_SHORT).show()
                                                onOpenAllPermissions()
                                            } else {
                                                val intent = Intent(context, ZoyaForegroundService::class.java).apply {
                                                    action = ZoyaForegroundService.ACTION_START_SLEEP_MODE
                                                }
                                                ContextCompat.startForegroundService(context, intent)
                                                Toast.makeText(context, "Sleep Notification chalu hoyeche \uD83D\uDE34", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }

                    SettingsDetailPage.ROMANTIC -> {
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

                                    var closenessLevel by remember {
                                        mutableStateOf(
                                            prefs.getString("secret_closeness_level", "romantic")?.ifBlank { "romantic" } ?: "romantic"
                                        )
                                    }
                                    Text(
                                        text = "Closeness Level (Kitni kareeb rahe)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = SilverMuted
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        listOf(
                                            "friendly" to "Friendly",
                                            "romantic" to "Romantic",
                                            "deep_care" to "Deep Care (Sweet GF)"
                                        ).forEach { (key, label) ->
                                            SelectableSoftChip(
                                                label = label,
                                                selected = closenessLevel.equals(key, ignoreCase = true),
                                                onClick = {
                                                    if (isFreeTrial && key != "friendly") {
                                                        onUnlockPro("Secret Closeness Mode")
                                                    } else {
                                                        closenessLevel = key
                                                        prefs.edit().putString("secret_closeness_level", key).apply()
                                                        ZoyaForegroundService.activeService?.refreshSession()
                                                        Toast.makeText(context, "Closeness: $label", Toast.LENGTH_SHORT).show()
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
                                            .then(if (isFreeTrial) Modifier.clickable { onUnlockPro("Anniversary Tracker") } else Modifier)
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
                                        onLockedClick = { onUnlockPro("Virtual Hug Heartbeat") },
                                        onCheckedChange = {
                                            heartbeatHapticsEnabled = it
                                            prefs.edit().putBoolean(ZoyaRomanticFeaturesManager.KEY_HEARTBEAT_HAPTICS, it).apply()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    SettingsDetailPage.MESSAGES_AND_ALERTS -> {
                        MessagesAutoReplyPageContent(
                            isFreeTrial = isFreeTrial,
                            onUnlockPro = onUnlockPro
                        )

                        PersonalSectionCard(
                            icon = Icons.Rounded.NotificationsActive,
                            title = "Voice Notification & Caller Reader",
                            subtitle = if (isFreeTrial) {
                                "Pro Subscription Required • Live Incoming Message Reader"
                            } else {
                                "Live thakle WhatsApp, SMS & Caller-er nam mukhe pore shonabe"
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
                                SettingsToggleRow(
                                    title = "Voice Notification & Caller Reader",
                                    subtitle = "WhatsApp, SMS o Caller-er nam pore shonabe",
                                    checked = notificationReaderEnabled,
                                    isProFeature = true,
                                    isLocked = isFreeTrial,
                                    onLockedClick = { onUnlockPro("Voice Notification Reader") },
                                    onCheckedChange = {
                                        notificationReaderEnabled = it
                                        com.example.features.ZoyaSmartFeaturesManager.setVoiceNotificationReaderEnabled(context, it)
                                    }
                                )
                            }
                        }

                        var directRecipient by remember { mutableStateOf("") }
                        var directMessageText by remember { mutableStateOf("") }
                        var selectedPlatform by remember { mutableStateOf("WhatsApp") }
                        val cachedReplyTargets = remember {
                            com.example.features.ZoyaSmartFeaturesManager.getAvailableDirectReplyContacts()
                        }

                        PersonalSectionCard(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "WhatsApp & Messenger Direct Sender",
                            subtitle = "App na khulei mukhe bole ba ekhan theke direct WhatsApp, Messenger o Telegram-e message pathao",
                            isLocked = isFreeTrial,
                            badge = {
                                ProBadgePill(isLocked = isFreeTrial)
                            }
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.alpha(if (isFreeTrial) 0.58f else 1f)
                            ) {
                                Text(
                                    text = "Voice command example: \"Zoya, Ammuke WhatsApp-e lekho ami 10 minute-e aschi\"",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SkyGlowLight
                                )

                                if (cachedReplyTargets.isNotEmpty()) {
                                    Text(
                                        text = "Instant Background Reply Ready (App na khulei jabe):",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = EmeraldGlow
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        cachedReplyTargets.take(5).forEach { (sender, app) ->
                                            SelectableSoftChip(
                                                label = "$sender ($app)",
                                                selected = directRecipient.equals(sender, ignoreCase = true),
                                                onClick = {
                                                    directRecipient = sender
                                                    selectedPlatform = app
                                                }
                                            )
                                        }
                                    }
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    listOf("WhatsApp", "Messenger", "Telegram", "SMS").forEach { appName ->
                                        SelectableSoftChip(
                                            label = appName,
                                            selected = selectedPlatform.equals(appName, ignoreCase = true),
                                            onClick = { selectedPlatform = appName }
                                        )
                                    }
                                }

                                RecessedInputBox(
                                    value = directRecipient,
                                    onValueChange = { directRecipient = it },
                                    placeholder = "Contact Name or Number (e.g. Ammu, Abbu, Jaan, 017...)"
                                )

                                RecessedInputBox(
                                    value = directMessageText,
                                    onValueChange = { directMessageText = it },
                                    placeholder = "Message lekho (e.g. Ami 10 minute-e aschi)"
                                )

                                SelectableSoftChip(
                                    label = "Send Direct Message Now",
                                    selected = true,
                                    onClick = {
                                        if (isFreeTrial) {
                                            onUnlockPro("WhatsApp & Messenger Direct Sender")
                                        } else if (directRecipient.isBlank() || directMessageText.isBlank()) {
                                            Toast.makeText(
                                                context,
                                                "Contact name ebong message lekho",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } else {
                                            val result = com.example.tools.ToolExecutionEngine(context).sendDirectMessage(
                                                nameOrNumber = directRecipient.trim(),
                                                message = directMessageText.trim(),
                                                platformRaw = selectedPlatform
                                            )
                                            Toast.makeText(context, result, Toast.LENGTH_SHORT).show()
                                            directMessageText = ""
                                        }
                                    }
                                )
                            }
                        }
                    }

                    SettingsDetailPage.SCREEN_AND_CONTROL -> {
                        PersonalSectionCard(
                            icon = Icons.Rounded.ScreenShare,
                            title = "Live Screen & Mobile Control",
                            subtitle = if (isFreeTrial) {
                                "Pro Subscription Required • Live Screen Share & Accessibility"
                            } else {
                                "Screen Share & Accessibility auto-click controls"
                            },
                            isLocked = isFreeTrial,
                            badge = {
                                ProBadgePill(isLocked = isFreeTrial)
                            }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (isFreeTrial) {
                                    ProLockedInlineBanner(
                                        title = "Pro Subscription Required",
                                        subtitle = "Live Screen Share ও Mobile Control ফিচারগুলো শুধু Pro-তে চলবে।",
                                        buttonLabel = "Unlock",
                                        onClick = { onUnlockPro("Smart Assistant & Control") }
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(if (isFreeTrial) 0.58f else 1f)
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

                        // 1. Other Mobile Remote Control (Phone ⇄ Phone Link)
                        var remoteEnabled by remember {
                            mutableStateOf(ZoyaRemoteBluetoothLightManager.isRemoteControlEnabled(context))
                        }
                        var remotePin by remember {
                            mutableStateOf(ZoyaRemoteBluetoothLightManager.getRemoteControlPin(context))
                        }
                        var remoteTargetContact by remember {
                            mutableStateOf(ZoyaRemoteBluetoothLightManager.getTrustedRemoteContact(context))
                        }
                        var remoteCustomSpeech by remember {
                            mutableStateOf("Boss dakche, phone dhoro!")
                        }
                        val lastRemoteCommandLog by ZoyaRemoteBluetoothLightManager.lastRemoteCommandLogFlow.collectAsState()

                        PersonalSectionCard(
                            icon = Icons.Rounded.ScreenShare,
                            title = "Onno Mobile Remote Control (Phone ⇄ Phone)",
                            subtitle = "WhatsApp, Messenger ba SMS diye onno phone-er Torch, Siren, Camera, Lock o Voice দূর থেকে control koro",
                            isLocked = isFreeTrial,
                            badge = { ProBadgePill(isLocked = isFreeTrial) }
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.alpha(if (isFreeTrial) 0.58f else 1f)
                            ) {
                                SettingsToggleRow(
                                    title = "Allow Incoming Remote Control (#ZOYA-CMD)",
                                    subtitle = "Sothik Secret PIN soho message ashle ei phone auto execute korbe",
                                    checked = remoteEnabled,
                                    isProFeature = true,
                                    isLocked = isFreeTrial,
                                    onLockedClick = { onUnlockPro("Other Mobile Remote Control") },
                                    onCheckedChange = {
                                        remoteEnabled = it
                                        ZoyaRemoteBluetoothLightManager.setRemoteControlEnabled(context, it)
                                    }
                                )

                                Text(
                                    text = "Secret Remote PIN (Dui phone-ei eki PIN rakho)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SilverMuted
                                )
                                RecessedInputBox(
                                    value = remotePin,
                                    onValueChange = {
                                        if (isFreeTrial) {
                                            onUnlockPro("Other Mobile Remote Control")
                                        } else {
                                            remotePin = it.filter { ch -> ch.isDigit() }.take(8)
                                            if (remotePin.length >= 4) {
                                                ZoyaRemoteBluetoothLightManager.setRemoteControlPin(context, remotePin)
                                            }
                                        }
                                    },
                                    placeholder = "2580"
                                )

                                Text(
                                    text = "Target Phone Contact Name ba Number (Jemon: Ammu / 017...)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SilverMuted
                                )
                                RecessedInputBox(
                                    value = remoteTargetContact,
                                    onValueChange = {
                                        if (isFreeTrial) {
                                            onUnlockPro("Other Mobile Remote Control")
                                        } else {
                                            remoteTargetContact = it
                                            ZoyaRemoteBluetoothLightManager.setTrustedRemoteContact(context, it)
                                        }
                                    },
                                    placeholder = "Contact name or 'last' for recent chat"
                                )

                                Text(
                                    text = "1-Tap Remote Actions (Onno Phone Control):",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SkyGlowLight
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val remoteButtons = listOf(
                                        "Torch ON 🔦" to "TORCH_ON",
                                        "Torch OFF" to "TORCH_OFF",
                                        "Ring Siren 🚨" to "RING_SIREN",
                                        "Take Photo 📸" to "TAKE_PHOTO",
                                        "Lock Screen 🔒" to "LOCK_SCREEN",
                                        "Check Battery 🔋" to "BATTERY_REPORT"
                                    )
                                    remoteButtons.forEach { (label, cmd) ->
                                        SelectableSoftChip(
                                            label = label,
                                            selected = false,
                                            onClick = {
                                                if (isFreeTrial) {
                                                    onUnlockPro("Other Mobile Remote Control")
                                                } else {
                                                    val target = remoteTargetContact.ifBlank { "last" }
                                                    val res = ZoyaRemoteBluetoothLightManager.sendRemoteCommandToOtherPhone(
                                                        context = context,
                                                        targetContactRaw = target,
                                                        remoteActionRaw = cmd,
                                                        parameterRaw = "",
                                                        platformRaw = "auto"
                                                    )
                                                    Toast.makeText(context, res, Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        )
                                    }
                                }

                                RecessedInputBox(
                                    value = remoteCustomSpeech,
                                    onValueChange = { remoteCustomSpeech = it },
                                    placeholder = "Onno phone-e Zoya ki bolbe..."
                                )
                                SelectableSoftChip(
                                    label = "Speak Aloud on Other Phone 🔊",
                                    selected = true,
                                    onClick = {
                                        if (isFreeTrial) {
                                            onUnlockPro("Other Mobile Remote Control")
                                        } else {
                                            val target = remoteTargetContact.ifBlank { "last" }
                                            val res = ZoyaRemoteBluetoothLightManager.sendRemoteCommandToOtherPhone(
                                                context = context,
                                                targetContactRaw = target,
                                                remoteActionRaw = "SPEAK_TEXT",
                                                parameterRaw = remoteCustomSpeech,
                                                platformRaw = "auto"
                                            )
                                            Toast.makeText(context, res, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )

                                Text(
                                    text = "Status: $lastRemoteCommandLog",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldGlow
                                )
                            }
                        }

                        // 2. Smart Bluetooth Connect & Scanner
                        val btStatus by ZoyaRemoteBluetoothLightManager.bluetoothStatusFlow.collectAsState()
                        val btDevices by ZoyaRemoteBluetoothLightManager.pairedDevicesFlow.collectAsState()
                        val isBleScanning by ZoyaRemoteBluetoothLightManager.isScanningBleFlow.collectAsState()

                        PersonalSectionCard(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "Smart Bluetooth Connect & Scanner",
                            subtitle = "Voice bole ba tap kore Headphone, Speaker, Watch o Bluetooth device connect koro"
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = btStatus,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SkyGlowLight
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    SelectableSoftChip(
                                        label = "Bluetooth ON",
                                        selected = false,
                                        onClick = {
                                            val msg = ZoyaRemoteBluetoothLightManager.controlBluetoothConnection(context, "on")
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    SelectableSoftChip(
                                        label = if (isBleScanning) "Scanning..." else "Scan Nearby 🔍",
                                        selected = isBleScanning,
                                        onClick = {
                                            val msg = ZoyaRemoteBluetoothLightManager.controlBluetoothConnection(context, "scan")
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    SelectableSoftChip(
                                        label = "Refresh Paired",
                                        selected = false,
                                        onClick = {
                                            ZoyaRemoteBluetoothLightManager.refreshPairedBluetoothDevices(context)
                                        }
                                    )
                                    SelectableSoftChip(
                                        label = "Bluetooth Settings",
                                        selected = false,
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                )
                                            }
                                        }
                                    )
                                }

                                if (btDevices.isNotEmpty()) {
                                    Text(
                                        text = "Tap any device to connect (${btDevices.size} found):",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = EmeraldGlow
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        btDevices.take(8).forEach { dev ->
                                            val tag = if (dev.isSmartLightCandidate) "💡 " else "🎧 "
                                            SelectableSoftChip(
                                                label = "$tag${dev.name}",
                                                selected = dev.isConnected,
                                                onClick = {
                                                    val msg = if (dev.isSmartLightCandidate) {
                                                        ZoyaRemoteBluetoothLightManager.connectToBleSmartLight(context, dev.address, dev.name)
                                                    } else {
                                                        ZoyaRemoteBluetoothLightManager.controlBluetoothConnection(context, "connect", dev.name)
                                                    }
                                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 3. Smart Bluetooth RGB Light & Room Bulb Controller
                        val lightState by ZoyaRemoteBluetoothLightManager.smartLightStateFlow.collectAsState()

                        PersonalSectionCard(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "Bluetooth RGB Light & Room Glow",
                            subtitle = "Bluetooth RGB Bulb/LED Strip ebong Full-Screen Ambient Room Light voice ba tap kore control koro"
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Voice command: \"Zoya, light blue koro\" / \"Room light lal koro\" / \"Light off koro\"",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SkyGlowLight
                                )
                                Text(
                                    text = "Active Color: ${lightState.colorName} • Brightness: ${lightState.brightnessPercent}% • ${if (lightState.connectedBleName != null) "BLE: ${lightState.connectedBleName}" else "BLE + Ambient Screen Glow Ready"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldGlow
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    ZoyaRemoteBluetoothLightManager.LIGHT_COLOR_PRESETS.forEach { preset ->
                                        SelectableSoftChip(
                                            label = preset.label,
                                            selected = lightState.isOn && lightState.colorName == preset.label,
                                            onClick = {
                                                val msg = ZoyaRemoteBluetoothLightManager.controlSmartLight(
                                                    context = context,
                                                    actionOrColorRaw = preset.label,
                                                    brightnessPercent = 100,
                                                    showAmbientGlow = true
                                                )
                                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                            }
                                        )
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    SelectableSoftChip(
                                        label = "Ambient Room Light ON ✨",
                                        selected = lightState.isOn,
                                        onClick = {
                                            ZoyaRemoteBluetoothLightManager.controlSmartLight(
                                                context = context,
                                                actionOrColorRaw = lightState.colorName,
                                                brightnessPercent = 100,
                                                showAmbientGlow = true
                                            )
                                        }
                                    )
                                    SelectableSoftChip(
                                        label = "Light OFF",
                                        selected = !lightState.isOn,
                                        onClick = {
                                            val msg = ZoyaRemoteBluetoothLightManager.controlSmartLight(
                                                context = context,
                                                actionOrColorRaw = "off"
                                            )
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    SelectableSoftChip(
                                        label = "Scan BLE Smart Bulbs 💡",
                                        selected = false,
                                        onClick = {
                                            val msg = ZoyaRemoteBluetoothLightManager.startBleLightAndDeviceScan(context)
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    SettingsDetailPage.SECURITY_GUARD -> {
                        LaunchedEffect(Unit) {
                            ZoyaRemoteBluetoothLightManager.syncPreferences(context)
                        }
                        var localAntiTheft by remember(isAntiTheftArmed) { mutableStateOf(isAntiTheftArmed) }
                        var localHandWave by remember(isHandWaveActive) { mutableStateOf(isHandWaveActive) }
                        val localClapWhistle by ZoyaRemoteBluetoothLightManager.clapWhistleEnabledFlow.collectAsState()
                        val lastClapWhistleEvent by ZoyaRemoteBluetoothLightManager.lastClapWhistleEventFlow.collectAsState()

                        PersonalSectionCard(
                            icon = Icons.Rounded.Security,
                            title = "Cyber & Sensor Security",
                            subtitle = if (isFreeTrial) {
                                "Pro Subscription Required • Anti-Theft, Hand-Wave & Clap Finder"
                            } else {
                                "Pocket Siren Guard, Proximity Torch Magic & Clap/Whistle Phone Finder"
                            },
                            isLocked = isFreeTrial,
                            badge = {
                                ProBadgePill(isLocked = isFreeTrial)
                            }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (isFreeTrial) {
                                    ProLockedInlineBanner(
                                        title = "Pro Subscription Required",
                                        subtitle = "Anti-Theft Security ও Sensor Guards আনলক করতে Pro অ্যাক্টিভ করুন।",
                                        buttonLabel = "Unlock",
                                        onClick = { onUnlockPro("Cyber & Zoya Security") },
                                        modifier = Modifier.testTag("settings_cyber_locked_banner")
                                    )
                                }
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
                                        title = "Clap & Whistle to Find Phone (#15)",
                                        subtitle = "Default OFF • On korle 2 bar tali (👏) ba shis (😗) bajale Torch flash korbe ar Zoya bolbe 'Boss, ami ekhane!'",
                                        checked = localClapWhistle,
                                        isProFeature = false,
                                        isLocked = false,
                                        onLockedClick = {},
                                        onCheckedChange = {
                                            ZoyaRemoteBluetoothLightManager.setClapWhistleFinderEnabled(context, it)
                                            Toast.makeText(
                                                context,
                                                if (it) "Clap & Whistle Phone Finder ON 👏" else "Clap & Whistle Finder OFF",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        SelectableSoftChip(
                                            label = "Test Clap & Whistle Response 👏🔦",
                                            selected = false,
                                            onClick = {
                                                ZoyaRemoteBluetoothLightManager.triggerClapOrWhistleResponse(
                                                    context = context,
                                                    detectedBy = "Manual Clap Test"
                                                )
                                            }
                                        )
                                    }
                                    if (lastClapWhistleEvent.isNotBlank()) {
                                        Text(
                                            text = "Last Trigger: $lastClapWhistleEvent",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = EmeraldGlow
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SettingsDetailPage.API_KEYS -> {
                        PersonalSectionCard(
                            icon = Icons.Rounded.Key,
                            title = "Gemini Voice API Key",
                            subtitle = "Zoya-r live voice ebong dimaag chalanor AQ. key"
                        ) {
                            SelectableSoftChip(
                                label = "Gemini Voice API Key Setup",
                                selected = true,
                                onClick = onOpenApiKey
                            )
                        }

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
                    }

                    SettingsDetailPage.BATTERY_CHARGING -> {
                        val isBatteryUnrestricted = remember {
                            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                                ?.isIgnoringBatteryOptimizations(context.packageName) == true
                        }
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
                                        label = "Preview Animation ⚡",
                                        selected = false,
                                        onClick = {
                                            com.example.overlay.ZoyaChargingAnimationManager.showPreview(context)
                                        }
                                    )
                                    SelectableSoftChip(
                                        label = if (isBatteryUnrestricted) "Battery Unrestricted ✓" else "Battery Optimization Off",
                                        selected = isBatteryUnrestricted,
                                        onClick = {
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
                                }
                            }
                        }
                    }

                    SettingsDetailPage.TOUCH_GUARD -> {
                        TouchGuardPageContent(onOpenPermissions = onOpenAllPermissions)
                    }

                    SettingsDetailPage.INTRUDER_SELFIE -> {
                        IntruderSelfieVaultPageContent(onOpenPermissions = onOpenAllPermissions)
                    }

                    SettingsDetailPage.REELS_AUTO_SCROLL -> {
                        ReelsAutoScrollPageContent()
                    }

                    SettingsDetailPage.HUB -> Unit
                }

                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

@Composable
internal fun ProLockedInlineBanner(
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
internal fun SettingsToggleRow(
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
