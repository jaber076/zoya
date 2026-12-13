package com.example.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.live.VoicePreviewPlayer
import com.example.overlay.ZoyaOverlayManager
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

@Composable
internal fun OnboardingStep1ApiKey(
    onNextStep: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
    }
    val prefilledKey = remember(context) {
        VoicePreviewPlayer.sanitizeApiKey(prefs.getString("api_key", "") ?: "")
    }
    val hasBundledOrSavedKey = remember(context) {
        VoicePreviewPlayer.resolveAnyGeminiKey(context).isNotBlank()
    }

    var apiKeyText by remember { mutableStateOf(prefilledKey) }
    var showKey by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var isFeedbackError by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "Welcome to Zoya",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = PearlWhite,
                    letterSpacing = (-0.5).sp
                )
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Free Gemini API key connect koro, ba chaile ekhon skip koreo shuru korte paro.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = SilverMuted,
                    lineHeight = 22.sp
                )
            )

            Spacer(modifier = Modifier.height(26.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(ObsidianSurface.copy(alpha = 0.82f))
                    .border(1.dp, PearlWhite.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Gemini API Key",
                        style = MaterialTheme.typography.titleSmall.copy(
                            color = PearlWhite,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(PearlWhite.copy(alpha = 0.07f))
                            .clickable {
                                val clipboard =
                                    context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val pasted = clipboard?.primaryClip
                                    ?.takeIf { it.itemCount > 0 }
                                    ?.getItemAt(0)
                                    ?.coerceToText(context)
                                    ?.toString()
                                    ?.trim()
                                    .orEmpty()
                                if (pasted.isNotBlank()) {
                                    apiKeyText = VoicePreviewPlayer.sanitizeApiKey(pasted)
                                    feedbackMessage = "Key paste hoyeche!"
                                    isFeedbackError = false
                                } else {
                                    feedbackMessage = "Clipboard khali ache."
                                    isFeedbackError = true
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("onboarding_paste_key_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = "Paste API Key",
                            tint = SkyGlowLight,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Paste",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = PearlWhite,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = apiKeyText,
                    onValueChange = {
                        apiKeyText = it
                        feedbackMessage = null
                    },
                    placeholder = {
                        Text(
                            text = "AIzaSy... / AQ... ekhane paste koro",
                            color = SilverMuted.copy(alpha = 0.6f)
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    trailingIcon = {
                        IconButton(
                            onClick = { showKey = !showKey },
                            modifier = Modifier.testTag("onboarding_toggle_key_visibility")
                        ) {
                            Icon(
                                imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showKey) "Hide key" else "Show key",
                                tint = SilverMuted
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SkyGlowLight,
                        unfocusedBorderColor = PearlWhite.copy(alpha = 0.1f),
                        focusedTextColor = PearlWhite,
                        unfocusedTextColor = PearlWhite,
                        cursorColor = SkyGlowLight,
                        focusedContainerColor = ObsidianDeep.copy(alpha = 0.7f),
                        unfocusedContainerColor = ObsidianDeep.copy(alpha = 0.5f)
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_api_key_input")
                )

                feedbackMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = if (isFeedbackError) CrimsonSoft else EmeraldGlow
                        )
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            runCatching {
                                val intent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://aistudio.google.com/app/apikey")
                                )
                                context.startActivity(intent)
                            }
                        }
                        .padding(vertical = 8.dp)
                        .testTag("onboarding_get_free_key_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Key nei? Google AI Studio theke free nao",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = SkyGlowLight,
                            fontWeight = FontWeight.Medium
                        )
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Open Google AI Studio",
                        tint = SkyGlowLight,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CleanPrimaryButton(
                text = if (apiKeyText.isNotBlank()) "Save & Continue" else "Continue",
                onClick = {
                    val cleaned = VoicePreviewPlayer.sanitizeApiKey(apiKeyText)
                    if (cleaned.isNotEmpty()) {
                        if (cleaned.length < 15) {
                            feedbackMessage = "Valid key paste koro, ba khali rekhe skip koro."
                            isFeedbackError = true
                            return@CleanPrimaryButton
                        }
                        prefs.edit().putString("api_key", cleaned).apply()
                    }
                    onNextStep()
                },
                testTag = "onboarding_save_key_next_button"
            )

            TextButton(
                onClick = onNextStep,
                modifier = Modifier.testTag("onboarding_skip_step1_button")
            ) {
                Text(
                    text = if (hasBundledOrSavedKey) "Key ready ache • Skip" else "Skip for now",
                    color = SilverMuted,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

private data class CleanRuntimePerm(
    val permission: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val required: Boolean = false
)

@Composable
internal fun OnboardingStep2Permissions(
    onNextStep: () -> Unit
) {
    val context = LocalContext.current
    var refreshTick by remember { mutableIntStateOf(0) }

    val items = remember {
        buildList {
            add(
                CleanRuntimePerm(
                    permission = Manifest.permission.RECORD_AUDIO,
                    title = "Microphone",
                    subtitle = "Zoya-r sathe voice-e kotha bolar jonno",
                    icon = Icons.Rounded.Mic,
                    required = true
                )
            )
            add(
                CleanRuntimePerm(
                    permission = Manifest.permission.READ_CONTACTS,
                    title = "Contacts",
                    subtitle = "Naam bollei number khuje call korar jonno",
                    icon = Icons.Rounded.Contacts
                )
            )
            add(
                CleanRuntimePerm(
                    permission = Manifest.permission.CALL_PHONE,
                    title = "Phone Calls",
                    subtitle = "Voice command diye direct call laganor jonno",
                    icon = Icons.Rounded.Call
                )
            )
            add(
                CleanRuntimePerm(
                    permission = Manifest.permission.CAMERA,
                    title = "Camera & Torch",
                    subtitle = "Live camera vision ar flashlight control-er jonno",
                    icon = Icons.Rounded.CameraAlt
                )
            )
            add(
                CleanRuntimePerm(
                    permission = Manifest.permission.READ_PHONE_STATE,
                    title = "Call Status",
                    subtitle = "Incoming call detect o handle korar jonno",
                    icon = Icons.Rounded.PhoneInTalk
                )
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(
                    CleanRuntimePerm(
                        permission = Manifest.permission.POST_NOTIFICATIONS,
                        title = "Notifications",
                        subtitle = "Background ar Sleep Wake-Word active rakhar jonno",
                        icon = Icons.Rounded.NotificationsActive
                    )
                )
            }
        }
    }

    val singlePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshTick++ }

    val multiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshTick++ }

    val grantedMap = remember(refreshTick) {
        items.associate { item ->
            item.permission to (
                ContextCompat.checkSelfPermission(context, item.permission) ==
                    PackageManager.PERMISSION_GRANTED
                )
        }
    }

    val grantedCount = grantedMap.values.count { it }
    val micGranted = grantedMap[Manifest.permission.RECORD_AUDIO] == true
    val missingPermissions = items.filter { grantedMap[it.permission] != true }.map { it.permission }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "All Permissions",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = PearlWhite,
                        letterSpacing = (-0.5).sp
                    )
                )
                Text(
                    text = "$grantedCount/${items.size}",
                    style = MaterialTheme.typography.labelLarge.copy(
                        color = if (grantedCount == items.size) EmeraldGlow else SkyGlowLight,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Ek tap-ei sob app permission allow koro.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = SilverMuted,
                    lineHeight = 20.sp
                )
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Single Unified Clean List Card (all runtime permissions, zero visual bloat)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(ObsidianSurface.copy(alpha = 0.82f))
                    .border(1.dp, PearlWhite.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
            ) {
                items.forEachIndexed { index, item ->
                    val granted = grantedMap[item.permission] == true
                    CleanOptionRow(
                        icon = item.icon,
                        title = item.title,
                        subtitle = item.subtitle,
                        isDone = granted,
                        actionLabel = if (item.required) "Required" else "Allow",
                        onClick = {
                            if (!granted) {
                                singlePermLauncher.launch(item.permission)
                            }
                        },
                        testTag = "onboarding_perm_${item.title.lowercase().replace(" ", "_")}"
                    )
                    if (index < items.lastIndex) {
                        HorizontalDivider(
                            color = PearlWhite.copy(alpha = 0.06f),
                            modifier = Modifier.padding(horizontal = 18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (missingPermissions.isNotEmpty()) {
                CleanPrimaryButton(
                    text = "Allow All (${missingPermissions.size})",
                    onClick = { multiPermLauncher.launch(missingPermissions.toTypedArray()) },
                    testTag = "onboarding_allow_all_button"
                )
                TextButton(
                    onClick = onNextStep,
                    modifier = Modifier.testTag("onboarding_step2_next_button")
                ) {
                    Text(
                        text = if (micGranted) "Continue to next step →" else "Skip for now",
                        color = if (micGranted) SkyGlowLight else SilverMuted,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            } else {
                CleanPrimaryButton(
                    text = "Continue",
                    onClick = onNextStep,
                    testTag = "onboarding_step2_next_button"
                )
            }
        }
    }
}

private data class CleanSpecialPerm(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val isGranted: Boolean,
    val onOpenSettings: () -> Unit
)

@Composable
internal fun OnboardingStep3Background(
    isFinishing: Boolean,
    onFinishSetup: () -> Unit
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
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isBatteryUnrestricted = remember(refreshTick) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    val isOverlayGranted = remember(refreshTick) { Settings.canDrawOverlays(context) }
    val isAccessibilityGranted = remember(refreshTick) { isAccessibilityEnabled(context) }
    val isNotifListenerGranted = remember(refreshTick) {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: ""
        flat.contains(context.packageName)
    }
    val isWriteSettingsGranted = remember(refreshTick) { Settings.System.canWrite(context) }

    val specialItems = listOf(
        CleanSpecialPerm(
            id = "battery",
            title = "Battery Unrestricted",
            subtitle = "Screen off thakleo 'Hey Jervis' shunte parbe",
            icon = Icons.Rounded.BatteryChargingFull,
            isGranted = isBatteryUnrestricted,
            onOpenSettings = {
                val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
        ),
        CleanSpecialPerm(
            id = "overlay",
            title = "Floating Orb",
            subtitle = "Onno app-er upor Zoya orb dekhanor jonno",
            icon = Icons.Rounded.Layers,
            isGranted = isOverlayGranted,
            onOpenSettings = { ZoyaOverlayManager.openOverlayPermissionSettings(context) }
        ),
        CleanSpecialPerm(
            id = "accessibility",
            title = "Accessibility Control",
            subtitle = "Auto tap, scroll ar hands-free control-er jonno",
            icon = Icons.Rounded.AccessibilityNew,
            isGranted = isAccessibilityGranted,
            onOpenSettings = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        ),
        CleanSpecialPerm(
            id = "notifications",
            title = "Notification Reader",
            subtitle = "WhatsApp, call ar SMS pore shonanor jonno",
            icon = Icons.Rounded.NotificationsActive,
            isGranted = isNotifListenerGranted,
            onOpenSettings = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        ),
        CleanSpecialPerm(
            id = "system",
            title = "Modify System Settings",
            subtitle = "Voice diye brightness control korar jonno",
            icon = Icons.Rounded.Tune,
            isGranted = isWriteSettingsGranted,
            onOpenSettings = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        )
    )

    val grantedCount = specialItems.count { it.isGranted }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "System Access",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = PearlWhite,
                        letterSpacing = (-0.5).sp
                    )
                )
                Text(
                    text = "$grantedCount/${specialItems.size}",
                    style = MaterialTheme.typography.labelLarge.copy(
                        color = if (grantedCount == specialItems.size) EmeraldGlow else SkyGlowLight,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Tap kore system settings-e on korlei auto Done hobe.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = SilverMuted,
                    lineHeight = 20.sp
                )
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Single Unified Clean List Card (all 5 special system permissions)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(ObsidianSurface.copy(alpha = 0.82f))
                    .border(1.dp, PearlWhite.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
            ) {
                specialItems.forEachIndexed { index, item ->
                    CleanOptionRow(
                        icon = item.icon,
                        title = item.title,
                        subtitle = item.subtitle,
                        isDone = item.isGranted,
                        actionLabel = "Enable",
                        onClick = {
                            if (!item.isGranted) item.onOpenSettings()
                        },
                        testTag = "onboarding_special_${item.id}"
                    )
                    if (index < specialItems.lastIndex) {
                        HorizontalDivider(
                            color = PearlWhite.copy(alpha = 0.06f),
                            modifier = Modifier.padding(horizontal = 18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CleanPrimaryButton(
                text = if (isFinishing) "Starting Zoya..." else "Start Zoya",
                enabled = !isFinishing,
                onClick = onFinishSetup,
                testTag = "onboarding_finish_start_zoya_button"
            )
        }
    }
}

@Composable
private fun CleanOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isDone: Boolean,
    actionLabel: String,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isDone, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (isDone) EmeraldGlow.copy(alpha = 0.14f)
                    else PearlWhite.copy(alpha = 0.06f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isDone) Icons.Rounded.Check else icon,
                contentDescription = title,
                tint = if (isDone) EmeraldGlow else SkyGlowLight,
                modifier = Modifier.size(19.dp)
            )
        }

        Spacer(modifier = Modifier.width(13.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    color = PearlWhite,
                    fontWeight = FontWeight.SemiBold
                )
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = SilverMuted,
                    lineHeight = 16.sp
                )
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Text(
            text = if (isDone) "Done" else actionLabel,
            style = MaterialTheme.typography.labelMedium.copy(
                color = if (isDone) EmeraldGlow else SkyGlowLight,
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

@Composable
private fun CleanPrimaryButton(
    text: String,
    onClick: () -> Unit,
    testTag: String,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = SkyGlowPrimary,
            contentColor = PearlWhite,
            disabledContainerColor = ObsidianSurfaceVariant,
            disabledContentColor = SilverMuted
        ),
        contentPadding = PaddingValues(vertical = 15.dp, horizontal = 20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag(testTag)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp
            )
        )
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
    }
}
