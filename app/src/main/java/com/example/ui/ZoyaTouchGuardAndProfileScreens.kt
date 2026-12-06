package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.ZoyaForegroundService
import com.example.brain.ZoyaBrainRepository
import com.example.features.AutoReplyLogEntry
import com.example.features.TouchGuardCapture
import com.example.features.ZoyaAutoReplyManager
import com.example.features.ZoyaIntruderSelfieManager
import com.example.features.ZoyaReelsAutoScrollManager
import com.example.features.ZoyaTouchGuardManager
import com.example.live.ZoyaPersonality
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DockSurface
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowDeep
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

@Composable
internal fun ClaySquircleIconBadge(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = SkyGlowLight,
    accentFill: Boolean = false
) {
    val bgBrush = if (accentFill) {
        Brush.verticalGradient(listOf(SkyGlowPrimary.copy(alpha = 0.85f), SkyGlowDeep))
    } else {
        Brush.verticalGradient(listOf(ObsidianElevated, CardBottomShade))
    }
    Box(
        modifier = Modifier
            .size(44.dp)
            .shadow(6.dp, RoundedCornerShape(14.dp), ambientColor = ObsidianDeep, spotColor = ObsidianDeep)
            .clip(RoundedCornerShape(14.dp))
            .background(bgBrush, RoundedCornerShape(14.dp))
            .border(
                1.dp,
                PearlWhite.copy(alpha = if (accentFill) 0.28f else 0.12f),
                RoundedCornerShape(14.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (accentFill) PearlWhite else tint,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
internal fun ClayPillSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = "Toggle"
) {
    val trackBrush = if (checked) {
        Brush.horizontalGradient(listOf(SkyGlowPrimary, SkyGlowLight))
    } else {
        Brush.verticalGradient(listOf(ObsidianDeep.copy(alpha = 0.9f), ObsidianElevated.copy(alpha = 0.65f)))
    }
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 3.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "clay_switch_offset"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) SkyGlowLight.copy(alpha = 0.7f) else PearlWhite.copy(alpha = 0.12f),
        label = "clay_switch_border"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .width(58.dp)
            .height(34.dp)
            .shadow(if (checked) 10.dp else 4.dp, RoundedCornerShape(50), ambientColor = SkyGlowPrimary, spotColor = SkyGlowPrimary)
            .clip(RoundedCornerShape(50))
            .background(trackBrush, RoundedCornerShape(50))
            .border(1.dp, borderColor, RoundedCornerShape(50))
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(26.dp)
                .shadow(6.dp, CircleShape, ambientColor = ObsidianDeep, spotColor = ObsidianDeep)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        if (checked) listOf(PearlWhite, Color(0xFFDCEBFF))
                        else listOf(Color(0xFF4A5B8C), Color(0xFF28355E))
                    )
                )
        )
    }
}

@Composable
internal fun ClayActionSurfaceCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String = "",
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(PearlWhite.copy(alpha = 0.15f), PearlWhite.copy(alpha = 0.04f))
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .shadow(8.dp, RoundedCornerShape(26.dp), ambientColor = ObsidianDeep, spotColor = ObsidianDeep)
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                RoundedCornerShape(26.dp)
            )
            .clickable(onClick = onClick)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ClaySquircleIconBadge(
                icon = icon,
                contentDescription = title,
                tint = SkyGlowLight
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    ),
                    color = PearlWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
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
                contentDescription = "Open $title",
                tint = SilverMuted.copy(alpha = 0.78f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
internal fun AssistantProfileStudioSection(
    assistantName: String,
    onAssistantNameChange: (String) -> Unit,
    selectedPersonality: ZoyaPersonality,
    onPersonalitySelected: (ZoyaPersonality) -> Unit,
    autoMemoryEnabled: Boolean,
    onAutoMemoryToggle: (Boolean) -> Unit,
    touchGuardEnabled: Boolean,
    reelsEnabled: Boolean,
    reelsIntervalSec: Int,
    autoReplyEnabled: Boolean = false,
    autoReplyMode: String = ZoyaAutoReplyManager.MODE_AI_SMART,
    intruderEnabled: Boolean = false,
    intruderUnseenCount: Int = 0,
    onOpenSecretSettings: () -> Unit,
    onOpenBrain: () -> Unit,
    onOpenVoiceEngine: () -> Unit,
    onOpenMessagesAndWhatsApp: () -> Unit,
    onOpenReelsAutoScroll: () -> Unit,
    onOpenTouchGuard: () -> Unit,
    onOpenIntruderSelfie: () -> Unit = {}
) {
    var personaMenuExpanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Assistant ka naam
        PersonalSectionCard(
            icon = Icons.Rounded.Person,
            title = "Assistant ka naam",
            subtitle = "Tum use kya bulate ho"
        ) {
            RecessedInputBox(
                value = assistantName,
                onValueChange = onAssistantNameChange,
                placeholder = "jaise Zoya, Maya, Aria, Jarvis..."
            )
        }

        // 2. Persona Dropdown Card
        PersonalSectionCard(
            icon = Icons.Rounded.Favorite,
            title = "Persona",
            subtitle = "Uska overall vibe"
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ObsidianDeep.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.10f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { personaMenuExpanded = true }
                        .testTag("settings_persona_dropdown")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${selectedPersonality.label} • ${selectedPersonality.description}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = PearlWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Choose Persona",
                            tint = SilverMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                DropdownMenu(
                    expanded = personaMenuExpanded,
                    onDismissRequest = { personaMenuExpanded = false },
                    modifier = Modifier.background(ObsidianElevated)
                ) {
                    ZoyaPersonality.entries.forEach { persona ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = persona.label,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (persona == selectedPersonality) SkyGlowLight else PearlWhite
                                    )
                                    Text(
                                        text = persona.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverMuted
                                    )
                                }
                            },
                            onClick = {
                                personaMenuExpanded = false
                                onPersonalitySelected(persona)
                            }
                        )
                    }
                }
            }
        }

        // 3. Secret settings Card
        PersonalSectionCard(
            icon = Icons.Rounded.Lock,
            title = "Secret settings",
            subtitle = "Girlfriend mode, Romantic, Deep Care"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    text = "${assistantName.ifBlank { "Zoya" }} kitni kareeb hai — Friendly, Romantic ya Deep Care — nickname, jealous mode aur heartbeat control.",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = PearlWhite.copy(alpha = 0.88f)
                )
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.Transparent,
                    border = BorderStroke(
                        1.dp,
                        Brush.verticalGradient(
                            listOf(PearlWhite.copy(alpha = 0.18f), PearlWhite.copy(alpha = 0.04f))
                        )
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .minimumInteractiveComponentSize()
                        .shadow(8.dp, RoundedCornerShape(18.dp), ambientColor = ObsidianDeep, spotColor = ObsidianDeep)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(listOf(ObsidianElevated, CardBottomShade)),
                            RoundedCornerShape(18.dp)
                        )
                        .clickable(onClick = onOpenSecretSettings)
                        .testTag("open_secret_settings_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Secret settings kholo",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                    }
                }
            }
        }

        // 4. Yaaddasht (Memory + Privacy Guard)
        val displayAssistant = assistantName.ifBlank { "Zoya" }
        PersonalSectionCard(
            icon = Icons.Rounded.Psychology,
            title = "Yaaddasht",
            subtitle = "$displayAssistant kya yaad rakh sakti hai"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.09f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.verticalGradient(listOf(ObsidianElevated.copy(alpha = 0.72f), DockSurface)),
                            RoundedCornerShape(20.dp)
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "$displayAssistant ko khud se yaad rakhne do",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                ),
                                color = PearlWhite
                            )
                            Text(
                                text = "Jo kaam ki baatein wo pakadti hai unhe save karti hai — log, pasand, routine.",
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                color = SilverMuted
                            )
                        }
                        ClayPillSwitch(
                            checked = autoMemoryEnabled,
                            onCheckedChange = onAutoMemoryToggle,
                            modifier = Modifier.testTag("auto_memory_toggle_switch"),
                            contentDescription = "Auto memory toggle"
                        )
                    }
                }

                // Green-dot local privacy notice matching Screenshot 2
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.08f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.verticalGradient(listOf(ObsidianElevated.copy(alpha = 0.58f), DockSurface)),
                            RoundedCornerShape(20.dp)
                        )
                        .clickable(onClick = onOpenBrain)
                        .testTag("yaaddasht_privacy_open_brain")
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
                                .size(11.dp)
                                .shadow(6.dp, CircleShape, ambientColor = EmeraldGlow, spotColor = EmeraldGlow)
                                .clip(CircleShape)
                                .background(EmeraldGlow)
                        )
                        Text(
                            text = "Passwords, OTP, PIN aur card numbers kabhi save nahi hote, ye chahe jaise bhi set ho. Tumhari yaadein isi phone pe rehti hain — sab Yaadein me dekh lo.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = PearlWhite.copy(alpha = 0.92f)
                        )
                    }
                }
            }
        }

        // 5. Voice engine
        ClayActionSurfaceCard(
            icon = Icons.Rounded.Favorite,
            title = "Voice engine",
            subtitle = "Normal ya Advanced Agentic, aur awaaz — wo kaise sunti, sochti aur bolti hai",
            testTag = "settings_row_voice_card",
            onClick = onOpenVoiceEngine
        )

        // 6. Messages aur WhatsApp
        ClayActionSurfaceCard(
            icon = Icons.Rounded.NotificationsActive,
            title = "Messages aur WhatsApp",
            subtitle = if (autoReplyEnabled) {
                val modeText = if (autoReplyMode == ZoyaAutoReplyManager.MODE_AI_SMART) "AI Smart Talk" else "Busy Fixed"
                "Auto-Reply ON ($modeText) • Background me message aane par reply degi"
            } else {
                "Message alerts, kaunse apps wo announce kare, WhatsApp auto-reply"
            },
            testTag = "settings_row_messages_card",
            onClick = onOpenMessagesAndWhatsApp
        )

        // 7. Reels auto-scroll
        ClayActionSurfaceCard(
            icon = Icons.Rounded.PlayArrow,
            title = "Reels auto-scroll",
            subtitle = if (reelsEnabled) {
                "Active (${reelsIntervalSec}s interval) • Tap karke timing badlo ya band karo"
            } else {
                "Kya $displayAssistant khud Instagram ka Auto scroll on kare — aur kitni der baad next reel aaye"
            },
            testTag = "settings_row_reels_card",
            onClick = onOpenReelsAutoScroll
        )

        // 8. Touch Guard
        ClayActionSurfaceCard(
            icon = Icons.Rounded.PanTool,
            title = "Touch Guard",
            subtitle = if (touchGuardEnabled) {
                "Chalu hai • Screen jagne, phone uthane ya charger nikalne par photo aur siren alert"
            } else {
                "Tum paas na ho tab phone pe nazar rakhta hai — front camera photo, warning & siren"
            },
            testTag = "settings_row_touch_guard_card",
            onClick = onOpenTouchGuard
        )

        // 9. Intruder Selfie Vault
        ClayActionSurfaceCard(
            icon = Icons.Rounded.CameraFront,
            title = if (intruderUnseenCount > 0) "Intruder Selfie Vault ($intruderUnseenCount new)" else "Intruder Selfie Vault",
            subtitle = when {
                intruderUnseenCount > 0 ->
                    "Alert! $intruderUnseenCount bar bhul password chobi dhora poreche • Tap kore dekho"
                intruderEnabled ->
                    "ACTIVE • Bhul PIN/password dile chupchap selfie tule vault-e rakhbe"
                else ->
                    "Keu bhul password ba pattern dile front camera diye gopon chobi tolbe"
            },
            testTag = "settings_row_intruder_selfie_card",
            onClick = onOpenIntruderSelfie
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TouchGuardPageContent(
    onOpenPermissions: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }
    val assistantName = remember {
        prefs.getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
    }

    val isMasterEnabled by ZoyaTouchGuardManager.isMasterEnabledFlow.collectAsState()
    val isArmed by ZoyaTouchGuardManager.isArmedFlow.collectAsState()
    val lastAlert by ZoyaTouchGuardManager.lastAlertFlow.collectAsState()
    val captures by ZoyaTouchGuardManager.capturesFlow.collectAsState()
    var autoDisarmOnUnlock by remember {
        mutableStateOf(ZoyaTouchGuardManager.isAutoDisarmOnUnlock(context))
    }
    var cameraPermTick by remember { mutableIntStateOf(0) }
    val hasCameraPermission = remember(cameraPermTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraPermTick++
        Toast.makeText(
            context,
            if (granted) "Camera allowed — Touch Guard photo ready!" else "Camera permission denied",
            Toast.LENGTH_SHORT
        ).show()
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Main Touch Guard Card matching Screenshot 1
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent,
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.04f))
                )
            ),
            modifier = Modifier
                .fillMaxWidth()
                .shadow(12.dp, RoundedCornerShape(28.dp), ambientColor = ObsidianDeep, spotColor = ObsidianDeep)
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                    RoundedCornerShape(28.dp)
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ClaySquircleIconBadge(
                        icon = Icons.Rounded.PanTool,
                        contentDescription = "Touch Guard",
                        accentFill = true
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Touch Guard",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                        Text(
                            text = "Tum paas na ho tab phone pe nazar rakhta hai",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SilverMuted
                        )
                    }
                }

                Text(
                    text = "Armed hone par jo bhi screen jagaye, phone uthaye ya charger nikale, uski front camera se photo li jaati hai. Phir $assistantName tumhe zor se batati hai ki kisi ne tumhara phone chhua, phone pakadne wale ko warning deti hai, aur siren bajati hai. Band karne ke liye bolo \"touch guard band karo\" — phone unlock karke, ya awaaz enrolled ho to waise hi.",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        lineHeight = 23.sp
                    ),
                    color = PearlWhite.copy(alpha = 0.90f)
                )

                // Nested Toggle Card matching Screenshot 1
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Transparent,
                    border = BorderStroke(
                        1.dp,
                        if (isMasterEnabled) SkyGlowLight.copy(alpha = 0.35f) else PearlWhite.copy(alpha = 0.10f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.verticalGradient(listOf(ObsidianElevated.copy(alpha = 0.85f), DockSurface)),
                            RoundedCornerShape(22.dp)
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Touch Guard chalu karo",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = "Default me off. Ek baar yahan on karo — uske baad bas bolna: \"touch guard on karo\" aur \"touch guard band karo\".",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp
                                ),
                                color = SilverMuted
                            )
                        }
                        ClayPillSwitch(
                            checked = isMasterEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled && !hasCameraPermission) {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                                val msg = ZoyaTouchGuardManager.setMasterEnabled(context, enabled)
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("touch_guard_master_switch"),
                            contentDescription = "Touch Guard chalu karo"
                        )
                    }
                }
            }
        }

        // Live Guard Status & Quick Controls
        PersonalSectionCard(
            icon = Icons.Rounded.Shield,
            title = if (isArmed) "Guard Status: ARMED" else "Guard Status: Standby",
            subtitle = if (isArmed) {
                "Screen wake, pickup motion & charger unplug monitoring live hai"
            } else {
                "Voice se 'touch guard on karo' bolkar bhi arm kar sakte ho"
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!hasCameraPermission) {
                    ProLockedInlineBanner(
                        title = "Camera Permission Needed",
                        subtitle = "Front camera se intruder photo lene ke liye Camera allow karo",
                        buttonLabel = "Allow",
                        onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) }
                    )
                }

                SettingsToggleRow(
                    title = "Phone unlock hone par auto band ho",
                    subtitle = "Screen unlock karte hi Touch Guard aur siren turant band ho jayega",
                    checked = autoDisarmOnUnlock,
                    onCheckedChange = { enabled ->
                        autoDisarmOnUnlock = enabled
                        ZoyaTouchGuardManager.setAutoDisarmOnUnlock(context, enabled)
                    }
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectableSoftChip(
                        label = if (isArmed) "Disarm Guard Now" else "Arm Guard Now",
                        selected = isArmed,
                        onClick = {
                            val next = !isArmed
                            if (next && !hasCameraPermission) {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                            val msg = ZoyaTouchGuardManager.setTouchGuardArmed(context, next, fromVoice = false)
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    )
                    SelectableSoftChip(
                        label = "Test Alert & Photo 📸",
                        selected = false,
                        onClick = {
                            ZoyaTouchGuardManager.triggerTouchGuardAlert(context, "Manual Touch Guard Test")
                        }
                    )
                    SelectableSoftChip(
                        label = "Permissions",
                        selected = false,
                        onClick = onOpenPermissions
                    )
                }

                if (!lastAlert.isNullOrBlank()) {
                    Text(
                        text = "Last Alert: $lastAlert",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberWarm
                    )
                }
            }
        }

        // Captured Front Camera Intruder Photos
        if (captures.isNotEmpty()) {
            PersonalSectionCard(
                icon = Icons.Rounded.CameraAlt,
                title = "Captured Touch Alerts (${captures.size})",
                subtitle = "Jisne bhi phone chhua ya screen jagaya uski front camera photo"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    captures.take(5).forEach { cap ->
                        TouchGuardCaptureRow(cap)
                    }
                    SelectableSoftChip(
                        label = "Clear All Photos",
                        selected = false,
                        onClick = {
                            ZoyaTouchGuardManager.clearCapturedPhotos(context)
                            Toast.makeText(context, "Touch Guard photos cleared", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TouchGuardCaptureRow(capture: TouchGuardCapture) {
    val bmp = remember(capture.filePath) {
        runCatching { BitmapFactory.decodeFile(capture.filePath) }.getOrNull()
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianDeep.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.10f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Captured touch alert photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianElevated),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = "Alert photo",
                        tint = CrimsonSoft
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = capture.reason,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = PearlWhite
                )
                Text(
                    text = capture.timestampLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverMuted
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReelsAutoScrollPageContent() {
    val context = LocalContext.current
    val isRunning by ZoyaReelsAutoScrollManager.isRunningFlow.collectAsState()
    val intervalSec by ZoyaReelsAutoScrollManager.intervalSecFlow.collectAsState()
    val accessEnabled = isAccessibilityEnabled(context)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PersonalSectionCard(
            icon = Icons.Rounded.PlayArrow,
            title = "Reels Auto-Scroll",
            subtitle = "Instagram Reels, TikTok ya YouTube Shorts bina haath lagaye khud swipe hoga"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (!accessEnabled) {
                    ProLockedInlineBanner(
                        title = "Accessibility Service Required",
                        subtitle = "Auto-scroll chalane ke liye Zoya Automation Accessibility ON karo",
                        buttonLabel = "Enable",
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        }
                    )
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.09f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.verticalGradient(listOf(ObsidianElevated.copy(alpha = 0.78f), DockSurface)),
                            RoundedCornerShape(20.dp)
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-scroll chalu karo",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = if (isRunning) {
                                    "Har $intervalSec second me next reel swipe ho rahi hai"
                                } else {
                                    "Voice se bhi bol sakte ho: \"Reels auto scroll on koro\""
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isRunning) EmeraldGlow else SilverMuted
                            )
                        }
                        ClayPillSwitch(
                            checked = isRunning,
                            onCheckedChange = { next ->
                                val msg = ZoyaReelsAutoScrollManager.setAutoScrollEnabled(context, next)
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("reels_auto_scroll_switch"),
                            contentDescription = "Reels auto scroll toggle"
                        )
                    }
                }

                Text(
                    text = "Next Reel Delay (Kitni der baad swipe ho)",
                    style = MaterialTheme.typography.labelLarge,
                    color = SilverMuted
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf(5, 8, 12, 18, 25).forEach { sec ->
                        SelectableSoftChip(
                            label = "${sec}s",
                            selected = intervalSec == sec,
                            onClick = {
                                ZoyaReelsAutoScrollManager.setIntervalSeconds(context, sec)
                                Toast.makeText(context, "Reel interval set to ${sec}s", Toast.LENGTH_SHORT).show()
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
                        label = "Open Instagram",
                        selected = false,
                        onClick = {
                            val launch = context.packageManager.getLaunchIntentForPackage("com.instagram.android")
                            if (launch != null) {
                                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(launch)
                            } else {
                                Toast.makeText(context, "Instagram installed nahi mila", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                    SelectableSoftChip(
                        label = if (accessEnabled) "Accessibility Active ✓" else "Enable Accessibility",
                        selected = accessEnabled,
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MessagesAutoReplyPageContent(
    isFreeTrial: Boolean,
    onUnlockPro: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }
    val assistantName = remember {
        prefs.getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
    }
    val ownerName = remember {
        prefs.getString("user_name", "")?.trim()?.ifEmpty { "Boss" } ?: "Boss"
    }

    LaunchedEffect(Unit) {
        ZoyaAutoReplyManager.syncPreferences(context)
    }

    val autoReplyEnabled by ZoyaAutoReplyManager.isEnabledFlow.collectAsState()
    val replyMode by ZoyaAutoReplyManager.replyModeFlow.collectAsState()
    val busyMessage by ZoyaAutoReplyManager.busyMessageFlow.collectAsState()
    val allowedApps by ZoyaAutoReplyManager.allowedAppsFlow.collectAsState()
    val replyInGroups by ZoyaAutoReplyManager.replyInGroupsFlow.collectAsState()
    val voiceAnnounce by ZoyaAutoReplyManager.voiceAnnounceFlow.collectAsState()
    val replyLogs by ZoyaAutoReplyManager.replyLogFlow.collectAsState()

    var busyDraft by remember(busyMessage) { mutableStateOf(busyMessage) }
    var testSampleMsg by remember { mutableStateOf("Tumi ke?") }
    var testPreviewResult by remember { mutableStateOf<String?>(null) }
    var isTestingPreview by remember { mutableStateOf(false) }

    val hasNotificationAccess = remember(autoReplyEnabled) {
        (Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: "").contains(context.packageName)
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PersonalSectionCard(
            icon = Icons.Rounded.NotificationsActive,
            title = "WhatsApp Background Auto-Reply",
            subtitle = if (isFreeTrial) {
                "Pro Subscription Required • Busy Auto-Reply & AI Talk"
            } else {
                "Tum busy ho tab $assistantName khud background me baat karegi"
            },
            isLocked = isFreeTrial,
            badge = {
                ProBadgePill(isLocked = isFreeTrial)
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (isFreeTrial) {
                    ProLockedInlineBanner(
                        title = "Pro Subscription Required",
                        subtitle = "WhatsApp Background Auto-Reply অ্যাক্টিভ করতে Pro আনলক করুন।",
                        buttonLabel = "Unlock",
                        onClick = { onUnlockPro("WhatsApp Background Auto-Reply") }
                    )
                }

                Text(
                    text = "Isko on karne ke baad jab bhi WhatsApp par koi naya message aayega, $assistantName bina app khole background me khud reply degi. Voice se bhi bol sakte ho: \"Ami busy, WhatsApp-e message asle nije theke kotha bolo\".",
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                    color = PearlWhite.copy(alpha = 0.88f)
                )

                // Master Auto-Reply Switch
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Transparent,
                    border = BorderStroke(
                        1.dp,
                        if (autoReplyEnabled) EmeraldGlow.copy(alpha = 0.45f) else PearlWhite.copy(alpha = 0.09f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (isFreeTrial) 0.58f else 1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.verticalGradient(listOf(ObsidianElevated.copy(alpha = 0.85f), DockSurface)),
                            RoundedCornerShape(22.dp)
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Background Auto-Reply chalu karo",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                ),
                                color = PearlWhite
                            )
                            Text(
                                text = if (autoReplyEnabled) {
                                    if (replyMode == ZoyaAutoReplyManager.MODE_AI_SMART) {
                                        "ON • $assistantName ($ownerName-er AI) manush-er moto kotha bolbe"
                                    } else {
                                        "ON • Fixed busy message background me bhejegi"
                                    }
                                } else {
                                    "Off hai • Zaroorat ho toh yahan se ya bolke on karo"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (autoReplyEnabled) EmeraldGlow else SilverMuted
                            )
                        }
                        ClayPillSwitch(
                            checked = autoReplyEnabled,
                            onCheckedChange = { next ->
                                if (isFreeTrial) {
                                    onUnlockPro("WhatsApp Background Auto-Reply")
                                } else {
                                    val msg = ZoyaAutoReplyManager.setAutoReplyEnabled(
                                        context = context,
                                        enabled = next,
                                        customMessage = busyDraft,
                                        mode = replyMode
                                    )
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.testTag("whatsapp_auto_reply_switch"),
                            contentDescription = "WhatsApp background auto reply toggle"
                        )
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.alpha(if (isFreeTrial) 0.58f else 1f)
                ) {
                    // Reply Mode Choice
                    Text(
                        text = "Reply Mode (Kivabe reply dibe)",
                        style = MaterialTheme.typography.labelLarge,
                        color = SilverMuted
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SelectableSoftChip(
                            label = "Human Style AI ($assistantName Porichoy + Sob Ans)",
                            selected = replyMode == ZoyaAutoReplyManager.MODE_AI_SMART,
                            onClick = {
                                if (isFreeTrial) {
                                    onUnlockPro("AI Smart Auto-Reply")
                                } else {
                                    ZoyaAutoReplyManager.setReplyMode(context, ZoyaAutoReplyManager.MODE_AI_SMART)
                                }
                            }
                        )
                        SelectableSoftChip(
                            label = "Fixed Busy Status",
                            selected = replyMode == ZoyaAutoReplyManager.MODE_FIXED,
                            onClick = {
                                if (isFreeTrial) {
                                    onUnlockPro("Fixed Busy Auto-Reply")
                                } else {
                                    ZoyaAutoReplyManager.setReplyMode(context, ZoyaAutoReplyManager.MODE_FIXED)
                                }
                            }
                        )
                    }

                    if (replyMode == ZoyaAutoReplyManager.MODE_AI_SMART) {
                        Text(
                            text = "Kew \"Tumi ke?\" bolle $assistantName porichoy dibe: \"Ami $assistantName, $ownerName-er personal AI assistant\" — ar baki sob kothar ekdom manush-er moto natural ans dibe.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SkyGlowLight
                        )
                    } else {
                        // Busy Reason / Custom Reply for Fixed Busy Status
                        Text(
                            text = "Fixed Busy Reply Text",
                            style = MaterialTheme.typography.labelLarge,
                            color = SilverMuted
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf(
                                "Busy achi" to "Ami ekhon ektu busy achi, kaj sesh kore apnake call ba message korchi.",
                                "Sleeping" to "Ami ekhon ghumacchi, sokale uthe apnake reply debo.",
                                "Driving / Bike" to "Ami ekhon bike/gari chalacchi, safe jaygay giye reply korchi.",
                                "Meeting / Class" to "Ami ekhon meeting/class-e achi, free hoye kotha bolchi."
                            ).forEach { (chipLabel, presetText) ->
                                SelectableSoftChip(
                                    label = chipLabel,
                                    selected = busyDraft.equals(presetText, ignoreCase = true),
                                    onClick = {
                                        if (!isFreeTrial) {
                                            busyDraft = presetText
                                            ZoyaAutoReplyManager.setBusyMessage(context, presetText)
                                        }
                                    }
                                )
                            }
                        }

                        RecessedInputBox(
                            value = busyDraft,
                            onValueChange = { busyDraft = it },
                            placeholder = "Apna fixed busy reply likho..."
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (replyMode == ZoyaAutoReplyManager.MODE_FIXED) {
                            SelectableSoftChip(
                                label = "Save Busy Note",
                                selected = true,
                                onClick = {
                                    if (!isFreeTrial) {
                                        ZoyaAutoReplyManager.setBusyMessage(context, busyDraft)
                                        Toast.makeText(context, "Busy message saved ✓", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                        SelectableSoftChip(
                            label = if (hasNotificationAccess) "Notification Access ✓" else "Grant Notification Access",
                            selected = hasNotificationAccess,
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            }
                        )
                    }

                    // Target Apps Filter
                    Text(
                        text = "Kaunse Apps me Auto-Reply chale",
                        style = MaterialTheme.typography.labelLarge,
                        color = SilverMuted
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ZoyaAutoReplyManager.SUPPORTED_APPS.forEach { app ->
                            SelectableSoftChip(
                                label = app,
                                selected = app in allowedApps,
                                onClick = {
                                    if (!isFreeTrial) {
                                        ZoyaAutoReplyManager.toggleAllowedApp(context, app)
                                    }
                                }
                            )
                        }
                    }

                    SettingsToggleRow(
                        title = "Group chat-eo auto-reply dao",
                        subtitle = "Off rakhle shudhu personal chat-e reply jabe (recommended)",
                        checked = replyInGroups,
                        isProFeature = true,
                        isLocked = isFreeTrial,
                        onLockedClick = { onUnlockPro("Group Chat Auto-Reply") },
                        onCheckedChange = { ZoyaAutoReplyManager.setReplyInGroups(context, it) }
                    )

                    SettingsToggleRow(
                        title = "Reply dile voice-e chupchap janao",
                        subtitle = "Live thakle Zoya bolbe kake ki reply dilo (off = 100% silent)",
                        checked = voiceAnnounce,
                        isProFeature = true,
                        isLocked = isFreeTrial,
                        onLockedClick = { onUnlockPro("Voice Auto-Reply Report") },
                        onCheckedChange = { ZoyaAutoReplyManager.setVoiceAnnounce(context, it) }
                    )
                }
            }
        }

        // Test & Preview Card
        PersonalSectionCard(
            icon = Icons.Rounded.AutoAwesome,
            title = "Auto-Reply Test & History",
            subtitle = "Dekho message aale $assistantName background me ki reply bhejegi"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RecessedInputBox(
                    value = testSampleMsg,
                    onValueChange = { testSampleMsg = it },
                    placeholder = "Test msg (e.g. Tumi ke? / Kemon acho?)"
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectableSoftChip(
                        label = if (isTestingPreview) "Generating..." else "Test Reply Preview",
                        selected = true,
                        onClick = {
                            if (!isTestingPreview) {
                                isTestingPreview = true
                                scope.launch {
                                    val (reply, usedAi) = ZoyaAutoReplyManager.previewAutoReply(
                                        context = context,
                                        senderName = "Friend",
                                        sampleIncoming = testSampleMsg
                                    )
                                    val tag = when {
                                        usedAi -> "$assistantName AI"
                                        replyMode == ZoyaAutoReplyManager.MODE_FIXED -> "Fixed"
                                        else -> "Smart Fallback"
                                    }
                                    testPreviewResult = "[$tag]: $reply"
                                    isTestingPreview = false
                                }
                            }
                        }
                    )
                    if (replyLogs.isNotEmpty()) {
                        SelectableSoftChip(
                            label = "Clear History",
                            selected = false,
                            onClick = {
                                ZoyaAutoReplyManager.clearLogs(context)
                                Toast.makeText(context, "Auto-reply log cleared", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }

                testPreviewResult?.let { preview ->
                    Surface(
                        color = SkyGlowPrimary.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SkyGlowPrimary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = preview,
                            style = MaterialTheme.typography.bodySmall,
                            color = PearlWhite,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (replyLogs.isNotEmpty()) {
                    Text(
                        text = "Recent Background Auto-Replies (${replyLogs.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = EmeraldGlow
                    )
                    replyLogs.take(6).forEach { entry ->
                        AutoReplyLogRow(entry = entry)
                    }
                } else {
                    Text(
                        text = "Abhi tak koi background auto-reply nahi bheja gaya.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoReplyLogRow(entry: AutoReplyLogEntry) {
    Surface(
        color = DockSurface.copy(alpha = 0.78f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${entry.senderName} (${entry.appLabel})",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite
                )
                Text(
                    text = "${if (entry.usedAi) "AI" else "Fixed"} • ${entry.timestampLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SkyGlowLight
                )
            }
            Text(
                text = "Msg: \"${entry.incomingMessage}\"",
                style = MaterialTheme.typography.bodySmall,
                color = SilverMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Reply: \"${entry.sentReply}\"",
                style = MaterialTheme.typography.bodySmall,
                color = EmeraldGlow,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

