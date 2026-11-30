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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.live.VoicePreviewPlayer
import com.example.overlay.ZoyaOverlayManager
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

@Composable
internal fun OnboardingStep1ApiKey(
    accent: Color,
    secondaryAccent: Color,
    shimmerPulse: Float,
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Stylish step header with neon micro-chip
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.16f))
                    .border(
                        1.dp,
                        Brush.horizontalGradient(listOf(accent, secondaryAccent)),
                        RoundedCornerShape(50)
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = SkyGlowLight,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "GEMINI 2.5 LIVE • 100% FREE",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = SkyGlowLight,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp,
                        fontSize = 10.sp
                    )
                )
            }

            Text(
                text = "Zoya-r AI Brain Connect Koro",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Black,
                    color = PearlWhite
                )
            )
            Text(
                text = "Google-er free Gemini key dile Zoya super fast voice ar smart reply dite parbe.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = SilverMuted,
                    lineHeight = 20.sp
                )
            )
        }

        // Stylized 2x2 Frosted Glass Guide Grid with glowing icons
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickStepTile(
                    number = "01",
                    title = "AI Studio Kholo",
                    subtitle = "Niche 'Free Key Nao' tap koro",
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    accent = SkyGlowPrimary,
                    modifier = Modifier.weight(1f)
                )
                QuickStepTile(
                    number = "02",
                    title = "Google Sign-In",
                    subtitle = "Tomar Gmail diye login koro",
                    icon = Icons.Rounded.Person,
                    accent = AuroraViolet,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickStepTile(
                    number = "03",
                    title = "Create API Key",
                    subtitle = "Notun key banano hole copy koro",
                    icon = Icons.Rounded.Key,
                    accent = AuroraTeal,
                    modifier = Modifier.weight(1f)
                )
                QuickStepTile(
                    number = "04",
                    title = "Paste & Launch",
                    subtitle = "Ekhane paste kore Next-e jao",
                    icon = Icons.Rounded.Bolt,
                    accent = EmeraldGlow,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Cyber-Glass API Key Vault Card with animated glowing neon border
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            CardTopHighlight.copy(alpha = 0.85f),
                            ObsidianSurface.copy(alpha = 0.96f)
                        )
                    )
                )
                .border(
                    width = 1.4.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            accent.copy(alpha = 0.45f + 0.4f * shimmerPulse),
                            secondaryAccent.copy(alpha = 0.55f),
                            accent.copy(alpha = 0.25f)
                        )
                    ),
                    shape = RoundedCornerShape(24.dp)
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.2f))
                            .border(1.dp, accent.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = SkyGlowLight,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = "Gemini Key Vault",
                        style = MaterialTheme.typography.titleSmall.copy(
                            color = PearlWhite,
                            fontWeight = FontWeight.ExtraBold
                        )
                    )
                }

                // Inline Paste Pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(accent.copy(alpha = 0.24f), secondaryAccent.copy(alpha = 0.2f))
                            )
                        )
                        .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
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
                                feedbackMessage = "Clipboard theke key paste hoyeche!"
                                isFeedbackError = false
                            } else {
                                feedbackMessage = "Clipboard khali ache — age key copy koro."
                                isFeedbackError = true
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag("onboarding_paste_key_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = "Paste API Key",
                        tint = PearlWhite,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Paste",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PearlWhite,
                            fontWeight = FontWeight.Bold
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
                        text = "AQ. / AIzaSy... ekhane paste koro",
                        color = SilverMuted.copy(alpha = 0.65f)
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
                    focusedBorderColor = accent,
                    unfocusedBorderColor = HairlineBorder,
                    focusedTextColor = PearlWhite,
                    unfocusedTextColor = PearlWhite,
                    cursorColor = accent,
                    focusedContainerColor = ObsidianDeep.copy(alpha = 0.8f),
                    unfocusedContainerColor = ObsidianDeep.copy(alpha = 0.6f)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("onboarding_api_key_input")
            )

            feedbackMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = if (isFeedbackError) CrimsonSoft else EmeraldGlow,
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://aistudio.google.com/app/apikey")
                            )
                            context.startActivity(intent)
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        1.2.dp,
                        Brush.horizontalGradient(listOf(accent, secondaryAccent))
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PearlWhite),
                    contentPadding = PaddingValues(vertical = 13.dp, horizontal = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("onboarding_get_free_key_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = SkyGlowLight,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Free Key Nao", fontWeight = FontWeight.Bold, maxLines = 1)
                }

                DynamicGradientButton(
                    text = "Save & Next",
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    colors = listOf(SkyGlowLight, accent, secondaryAccent),
                    onClick = {
                        val cleaned = VoicePreviewPlayer.sanitizeApiKey(apiKeyText)
                        if (cleaned.length < 15) {
                            feedbackMessage = "Valid Gemini API key paste koro, ba niche Skip koro."
                            isFeedbackError = true
                        } else {
                            prefs.edit().putString("api_key", cleaned).apply()
                            onNextStep()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("onboarding_save_key_next_button")
                )
            }
        }

        // Bottom skip / already configured row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasBundledOrSavedKey) {
                TextButton(
                    onClick = onNextStep,
                    modifier = Modifier.testTag("onboarding_key_already_set_button")
                ) {
                    Text(
                        text = "Key agei ready ache →",
                        color = EmeraldGlow,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            TextButton(
                onClick = onNextStep,
                modifier = Modifier.testTag("onboarding_skip_step1_button")
            ) {
                Text(
                    text = "Ekhon skip koro",
                    color = SilverMuted,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun QuickStepTile(
    number: String,
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = 0.14f),
                        ObsidianSurface.copy(alpha = 0.92f)
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.45f), HairlineBorder)
                ),
                shape = RoundedCornerShape(20.dp)
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.2f))
                    .border(1.dp, accent.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp)
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(ObsidianDeep.copy(alpha = 0.65f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = number,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = accent,
                        fontWeight = FontWeight.Black,
                        fontSize = 10.sp
                    )
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(
                color = PearlWhite,
                fontWeight = FontWeight.ExtraBold
            ),
            maxLines = 1
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall.copy(
                color = SilverMuted,
                lineHeight = 15.sp,
                fontSize = 11.5.sp
            ),
            maxLines = 2
        )
    }
}

private data class RuntimePermItem(
    val permission: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tint: Color,
    val required: Boolean = false
)

@Composable
internal fun OnboardingStep2Permissions(
    accent: Color,
    secondaryAccent: Color,
    onNextStep: () -> Unit
) {
    val context = LocalContext.current
    var refreshTick by remember { mutableIntStateOf(0) }

    val items = remember {
        buildList {
            add(
                RuntimePermItem(
                    permission = Manifest.permission.RECORD_AUDIO,
                    title = "Microphone",
                    subtitle = "Zoya-r sathe voice-e kotha bolar jonno. Eta oboshshoi lagbe.",
                    icon = Icons.Rounded.Mic,
                    tint = SkyGlowPrimary,
                    required = true
                )
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(
                    RuntimePermItem(
                        permission = Manifest.permission.POST_NOTIFICATIONS,
                        title = "Notifications",
                        subtitle = "Zoya-ke background ar Sleep Wake-Word mode-e active rakhar jonno.",
                        icon = Icons.Rounded.NotificationsActive,
                        tint = AuroraViolet
                    )
                )
            }
            add(
                RuntimePermItem(
                    permission = Manifest.permission.CAMERA,
                    title = "Camera Vision",
                    subtitle = "Live camera diye kichu dekhale Zoya jeno chine nite pare.",
                    icon = Icons.Rounded.CameraAlt,
                    tint = RoseSilk
                )
            )
            add(
                RuntimePermItem(
                    permission = Manifest.permission.CALL_PHONE,
                    title = "Phone Calls",
                    subtitle = "Bollei Zoya jeno tomar hoye direct call lagate pare.",
                    icon = Icons.Rounded.Call,
                    tint = EmeraldGlow
                )
            )
            add(
                RuntimePermItem(
                    permission = Manifest.permission.READ_CONTACTS,
                    title = "Contacts",
                    subtitle = "Sudhu naam bollei Zoya number khuje call ba message korbe.",
                    icon = Icons.Rounded.Contacts,
                    tint = AuroraTeal
                )
            )
            add(
                RuntimePermItem(
                    permission = Manifest.permission.READ_PHONE_STATE,
                    title = "Call Status",
                    subtitle = "Incoming call asle Zoya jeno smartly handle korte pare.",
                    icon = Icons.Rounded.PhoneInTalk,
                    tint = AmberWarm
                )
            )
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
    val readinessFraction = if (items.isEmpty()) 1f else grantedCount.toFloat() / items.size.toFloat()

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Dynamic Header with Circular Readiness Gauge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                accent.copy(alpha = 0.14f),
                                ObsidianSurface.copy(alpha = 0.88f)
                            )
                        )
                    )
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Phone Access Allow Koro",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Black,
                            color = PearlWhite
                        )
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Ek tap-ei sob allow hobe • Sudhu Mic compulsory",
                        style = MaterialTheme.typography.bodySmall.copy(color = SilverMuted)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                DynamicReadinessRing(
                    progress = readinessFraction,
                    label = "$grantedCount/${items.size}",
                    accent = accent,
                    secondaryAccent = secondaryAccent
                )
            }

            items.forEach { item ->
                val granted = grantedMap[item.permission] == true
                OnboardingPermissionCard(
                    title = item.title,
                    subtitle = item.subtitle,
                    icon = item.icon,
                    iconTint = item.tint,
                    granted = granted,
                    badgeLabel = if (item.required) "Required" else "Allow",
                    onClick = {
                        if (!granted) {
                            singlePermLauncher.launch(item.permission)
                        }
                    },
                    testTag = "onboarding_perm_${item.title.lowercase().replace(" ", "_")}"
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
        }

        // Sticky dynamic action dock
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (missingPermissions.isNotEmpty()) {
                    DynamicGradientButton(
                        text = "Sob Allow Koro",
                        icon = Icons.Rounded.Check,
                        colors = listOf(EmeraldGlow, AuroraTeal),
                        onClick = {
                            multiPermLauncher.launch(missingPermissions.toTypedArray())
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("onboarding_allow_all_button")
                    )
                }

                Button(
                    onClick = onNextStep,
                    enabled = micGranted,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (missingPermissions.isEmpty()) accent else ObsidianElevated,
                        contentColor = if (missingPermissions.isEmpty()) ObsidianDeep else PearlWhite,
                        disabledContainerColor = ObsidianSurfaceVariant.copy(alpha = 0.6f),
                        disabledContentColor = SilverMuted.copy(alpha = 0.55f)
                    ),
                    contentPadding = PaddingValues(vertical = 14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("onboarding_step2_next_button")
                ) {
                    Text("Next Step", fontWeight = FontWeight.ExtraBold)
                    Spacer(modifier = Modifier.width(5.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            if (!micGranted) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Microphone allow korlei 'Next Step' khulbe.",
                        style = MaterialTheme.typography.labelSmall.copy(color = SilverMuted),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onNextStep,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("onboarding_skip_step2_button")
                    ) {
                        Text("Skip", color = SilverMuted, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

private data class SpecialPermItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tint: Color,
    val granted: Boolean,
    val badgeLabel: String,
    val onOpenSettings: () -> Unit
)

@Composable
internal fun OnboardingStep3Background(
    accent: Color,
    secondaryAccent: Color,
    shimmerPulse: Float,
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
    val isNotifListenerGranted = remember(refreshTick) {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: ""
        flat.contains(context.packageName)
    }
    val isAccessibilityGranted = remember(refreshTick) { isAccessibilityEnabled(context) }
    val isWriteSettingsGranted = remember(refreshTick) { Settings.System.canWrite(context) }

    val items = listOf(
        SpecialPermItem(
            id = "battery",
            title = "Battery Unrestricted",
            subtitle = "Screen off thakleo Zoya background-e sleep wake-word shunte parbe.",
            icon = Icons.Rounded.BatteryChargingFull,
            tint = EmeraldGlow,
            granted = isBatteryUnrestricted,
            badgeLabel = "Recommended",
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
        SpecialPermItem(
            id = "overlay",
            title = "Floating Home Orb",
            subtitle = "Onno app chalate chalateo display-te Zoya-r dynamic glowing orb dekhabe.",
            icon = Icons.Rounded.Layers,
            tint = SkyGlowPrimary,
            granted = isOverlayGranted,
            badgeLabel = "Allow",
            onOpenSettings = { ZoyaOverlayManager.openOverlayPermissionSettings(context) }
        ),
        SpecialPermItem(
            id = "notifications",
            title = "Notification Reader",
            subtitle = "WhatsApp, call ba message asle Zoya pore shonate parbe. List-e 'Zoya' on koro.",
            icon = Icons.Rounded.NotificationsActive,
            tint = AuroraViolet,
            granted = isNotifListenerGranted,
            badgeLabel = "Allow",
            onOpenSettings = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        ),
        SpecialPermItem(
            id = "accessibility",
            title = "Accessibility Automation",
            subtitle = "App khola, auto tap ar hands-free screen control-er jonno 'Zoya' on koro.",
            icon = Icons.Rounded.AccessibilityNew,
            tint = RoseSilk,
            granted = isAccessibilityGranted,
            badgeLabel = "Allow",
            onOpenSettings = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        ),
        SpecialPermItem(
            id = "system",
            title = "Brightness & System Control",
            subtitle = "Voice diye brightness ar phone setting control korar jonno.",
            icon = Icons.Rounded.Tune,
            tint = AmberWarm,
            granted = isWriteSettingsGranted,
            badgeLabel = "Optional",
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

    val activePowerCount = items.count { it.granted }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Dynamic Always-On Power Score Banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                accent.copy(alpha = 0.16f),
                                secondaryAccent.copy(alpha = 0.08f),
                                ObsidianSurface.copy(alpha = 0.92f)
                            )
                        )
                    )
                    .border(
                        1.dp,
                        Brush.horizontalGradient(
                            listOf(accent.copy(alpha = 0.55f), secondaryAccent.copy(alpha = 0.35f))
                        ),
                        RoundedCornerShape(20.dp)
                    )
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Always-On Power Core",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Black,
                            color = PearlWhite
                        )
                    )
                    Text(
                        text = "$activePowerCount / ${items.size} Active",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = if (activePowerCount > 0) EmeraldGlow else AmberWarm,
                            fontWeight = FontWeight.ExtraBold
                        )
                    )
                }

                // Glowing 5-segment power bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items.forEach { item ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (item.granted) {
                                        Brush.horizontalGradient(listOf(EmeraldGlow, AuroraTeal))
                                    } else {
                                        Brush.horizontalGradient(
                                            listOf(HairlineBorder, HairlineBorder)
                                        )
                                    }
                                )
                        )
                    }
                }

                Text(
                    text = "Card-e tap kore settings-e on korlei status auto green hoye jabe.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = SilverMuted,
                        lineHeight = 16.sp
                    )
                )
            }

            items.forEach { item ->
                OnboardingPermissionCard(
                    title = item.title,
                    subtitle = item.subtitle,
                    icon = item.icon,
                    iconTint = item.tint,
                    granted = item.granted,
                    badgeLabel = item.badgeLabel,
                    onClick = item.onOpenSettings,
                    testTag = "onboarding_special_${item.id}"
                )
            }

            Text(
                text = "Egulo poreo jekono somoy Settings → Permissions theke change korte parbe.",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = SilverMuted.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Luminous animated gradient launch button
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            accent.copy(alpha = 0.88f + 0.12f * shimmerPulse),
                            AuroraViolet,
                            SkyGlowPrimary
                        )
                    )
                )
                .border(
                    width = 1.2.dp,
                    color = PearlWhite.copy(alpha = 0.35f + 0.25f * shimmerPulse),
                    shape = RoundedCornerShape(20.dp)
                )
                .clickable(enabled = !isFinishing, onClick = onFinishSetup)
                .padding(vertical = 15.dp)
                .testTag("onboarding_finish_button"),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.RocketLaunch,
                    contentDescription = null,
                    tint = PearlWhite,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (isFinishing) "Zoya shuru hocche..." else "Zoya Shuru Koro",
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = PearlWhite,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.5.sp
                    )
                )
            }
        }
    }
}

@Composable
private fun DynamicReadinessRing(
    progress: Float,
    label: String,
    accent: Color,
    secondaryAccent: Color
) {
    val animProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 220f),
        label = "readinessArc"
    )

    Box(
        modifier = Modifier.size(54.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 4.5.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = HairlineBorder,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(listOf(accent, secondaryAccent, accent)),
                startAngle = -90f,
                sweepAngle = 360f * animProgress,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = PearlWhite,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 11.sp
            )
        )
    }
}

@Composable
private fun DynamicGradientButton(
    text: String,
    icon: ImageVector,
    colors: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(colors))
            .border(1.dp, PearlWhite.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 13.5.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(
                    color = ObsidianDeep,
                    fontWeight = FontWeight.Black
                ),
                maxLines = 1
            )
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ObsidianDeep,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

@Composable
private fun OnboardingPermissionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconTint: Color,
    granted: Boolean,
    badgeLabel: String,
    onClick: () -> Unit,
    testTag: String
) {
    val activeTint = if (granted) EmeraldGlow else iconTint
    val borderBrush = if (granted) {
        Brush.horizontalGradient(listOf(EmeraldGlow.copy(alpha = 0.75f), AuroraTeal.copy(alpha = 0.35f)))
    } else {
        Brush.horizontalGradient(listOf(iconTint.copy(alpha = 0.4f), HairlineBorder))
    }
    val bgBrush = if (granted) {
        Brush.horizontalGradient(
            listOf(EmeraldGlow.copy(alpha = 0.16f), ObsidianSurface.copy(alpha = 0.94f))
        )
    } else {
        Brush.horizontalGradient(
            listOf(CardTopHighlight.copy(alpha = 0.62f), CardBottomShade.copy(alpha = 0.92f))
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(bgBrush)
            .border(1.1.dp, borderBrush, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(end = 14.dp, top = 11.dp, bottom = 11.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left vertical glowing neon accent stripe
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(40.dp)
                .clip(RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
                .background(activeTint)
        )

        Spacer(modifier = Modifier.width(12.dp))

        // Dual-ring glowing icon orb
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(activeTint.copy(alpha = 0.18f))
                .border(1.2.dp, activeTint.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = activeTint,
                modifier = Modifier.size(21.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    color = PearlWhite,
                    fontWeight = FontWeight.ExtraBold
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

        AnimatedContent(
            targetState = granted,
            transitionSpec = {
                (scaleIn(spring(dampingRatio = 0.6f)) + fadeIn()) togetherWith fadeOut()
            },
            label = "permBadgeState"
        ) { isAllowed ->
            if (isAllowed) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(EmeraldGlow.copy(alpha = 0.22f))
                        .border(1.2.dp, EmeraldGlow, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Granted",
                        tint = EmeraldGlow,
                        modifier = Modifier.size(17.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AmberWarm.copy(alpha = 0.16f))
                        .border(1.dp, AmberWarm.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = AmberWarm,
                            fontWeight = FontWeight.ExtraBold
                        )
                    )
                }
            }
        }
    }
}
