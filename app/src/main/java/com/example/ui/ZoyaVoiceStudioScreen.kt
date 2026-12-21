package com.example.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ZoyaForegroundService
import com.example.live.ListeningPatienceMode
import com.example.live.NoiseFilterProfile
import com.example.live.TtsSpeedPreset
import com.example.live.VoiceConfigManager
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import com.example.live.ZoyaVoiceOption
import com.example.live.ZoyaVoices
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DockSurface
import com.example.ui.theme.EmeraldGlow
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private fun voiceAccentColor(voiceName: String): Color = when (voiceName.lowercase()) {
    "aoede" -> SkyGlowLight
    "kore" -> SkyGlowPrimary
    "leda" -> RoseSilk
    "zephyr" -> AmberWarm
    "despina" -> EmeraldGlow
    "fenrir", "puck" -> CrimsonSoft
    else -> SkyGlowLight
}

private fun voiceEmblemIcon(voiceName: String): ImageVector = when (voiceName.lowercase()) {
    "aoede" -> Icons.Rounded.AutoAwesome
    "kore" -> Icons.Rounded.GraphicEq
    "leda" -> Icons.Rounded.Favorite
    "zephyr" -> Icons.Rounded.Bolt
    "despina" -> Icons.AutoMirrored.Rounded.VolumeUp
    "fenrir", "puck" -> Icons.Rounded.RocketLaunch
    else -> Icons.Rounded.GraphicEq
}

private fun noiseProfileIcon(profile: NoiseFilterProfile): ImageVector = when (profile) {
    NoiseFilterProfile.QUIET_ROOM -> Icons.Rounded.NightsStay
    NoiseFilterProfile.FAN_INDOOR -> Icons.Rounded.Air
    NoiseFilterProfile.STREET_OUTDOOR -> Icons.Rounded.DirectionsCar
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceEngineScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }

    var selectedVoice by remember {
        mutableStateOf(
            ZoyaVoices.normalizeVoiceName(
                prefs.getString("voice_name", null)?.trim()?.ifEmpty { null }
                    ?: prefs.getString("selected_voice", "Aoede")
            )
        )
    }
    var userNameInput by remember { mutableStateOf(VoiceConfigManager.getUserName(context)) }
    var phoneticNameInput by remember { mutableStateOf(VoiceConfigManager.getUserPhoneticName(context)) }
    var listeningMode by remember { mutableStateOf(VoiceConfigManager.getListeningPatience(context)) }
    var antiInterruptShield by remember { mutableStateOf(VoiceConfigManager.isAntiInterruptShieldEnabled(context)) }
    var ttsSpeedPreset by remember { mutableStateOf(VoiceConfigManager.getTtsSpeedPreset(context)) }
    var noiseFilterProfile by remember { mutableStateOf(VoiceConfigManager.getNoiseFilterProfile(context)) }
    var voiceEmotionEnabled by remember { mutableStateOf(VoiceConfigManager.isVoiceEmotionDetectionEnabled(context)) }
    var previewingVoiceName by remember { mutableStateOf<String?>(null) }
    var isTestingName by remember { mutableStateOf(false) }
    var pronunciationExpanded by remember { mutableStateOf(false) }

    val zoyaState by ZoyaForegroundService.stateFlow.collectAsStateWithLifecycle()
    val isPaused by ZoyaForegroundService.isPausedFlow.collectAsStateWithLifecycle()
    val liveAudioLevel by ZoyaForegroundService.audioLevelFlow.collectAsStateWithLifecycle()
    val previewAudioLevel by VoicePreviewPlayer.previewAudioLevelFlow.collectAsStateWithLifecycle()
    val connectLatencyMs by ZoyaForegroundService.connectLatencyMsFlow.collectAsStateWithLifecycle()

    val selectedVoiceOption = remember(selectedVoice) { ZoyaVoices.findByVoiceName(selectedVoice) }
    val activeAccent by animateColorAsState(
        targetValue = voiceAccentColor(selectedVoice),
        animationSpec = tween(durationMillis = 360),
        label = "voice_studio_accent"
    )
    val effectiveAudioLevel = maxOf(liveAudioLevel, previewAudioLevel)
    val isVisualizerActive = previewingVoiceName != null ||
        isTestingName ||
        zoyaState == ZoyaState.SPEAKING ||
        (zoyaState == ZoyaState.LISTENING && !isPaused && liveAudioLevel > 0.06f)

    LaunchedEffect(Unit) {
        VoicePreviewPlayer.warmUpPreviewConnection(context)
    }

    BackHandler {
        VoicePreviewPlayer.stopPreview()
        onBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            VoicePreviewPlayer.stopPreview()
        }
    }

    fun applyLiveVoiceUpdate(toastMsg: String) {
        ZoyaForegroundService.activeService?.syncNoiseFilterProfile()
        ZoyaForegroundService.activeService?.refreshSession()
        Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
    }

    fun selectVoice(voice: ZoyaVoiceOption) {
        selectedVoice = voice.voiceName
        val editor = prefs.edit()
            .putString("voice_name", voice.voiceName)
            .putString("selected_voice", voice.voiceName)
        if (voice.isMaleVoice) {
            editor.putString("personality_mode", ZoyaPersonality.ROCKET.key)
            editor.apply()
            applyLiveVoiceUpdate("Rocket Male Mode Active! (${voice.voiceName} কণ্ঠ সেভ হয়েছে)")
        } else {
            val currentMode = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
            if (currentMode == ZoyaPersonality.ROCKET) {
                editor.putString("personality_mode", ZoyaPersonality.FRIENDLY.key)
            }
            editor.apply()
            applyLiveVoiceUpdate("${voice.voiceName} কণ্ঠ সেভ ও লাইভ আপডেট হয়েছে")
        }
    }

    fun toggleVoicePreview(voice: ZoyaVoiceOption) {
        if (previewingVoiceName == voice.voiceName) {
            VoicePreviewPlayer.stopPreview()
            previewingVoiceName = null
        } else {
            previewingVoiceName = voice.voiceName
            isTestingName = false
            VoicePreviewPlayer.previewVoice(
                context = context,
                voiceName = voice.voiceName,
                onStarted = { previewingVoiceName = voice.voiceName },
                onFinished = {
                    if (previewingVoiceName == voice.voiceName) {
                        previewingVoiceName = null
                    }
                },
                onError = { err ->
                    previewingVoiceName = null
                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        ObsidianSurface,
                        ObsidianDeep,
                        Color(0xFF05080F)
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            VoiceStudioTopBar(
                accent = activeAccent,
                isPreviewing = previewingVoiceName != null || isTestingName,
                zoyaState = zoyaState,
                isPaused = isPaused,
                onBack = {
                    VoicePreviewPlayer.stopPreview()
                    onBack()
                }
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 620.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Hero Live Acoustic Studio Console
                    item(key = "hero_console") {
                        VoiceStudioHeroConsole(
                            activeVoice = selectedVoiceOption,
                            accent = activeAccent,
                            audioLevel = effectiveAudioLevel,
                            isAnimating = isVisualizerActive,
                            isPreviewingActive = previewingVoiceName == selectedVoiceOption.voiceName,
                            noiseProfile = noiseFilterProfile,
                            emotionEnabled = voiceEmotionEnabled,
                            connectLatencyMs = connectLatencyMs,
                            onToggleHeroPreview = { toggleVoicePreview(selectedVoiceOption) }
                        )
                    }

                    // 2. Voice Persona Section Header
                    item(key = "voice_section_header") {
                        VoiceStudioSectionHeader(
                            title = "Voice Personas",
                            subtitle = "Gemini Live 24 kHz Native Audio — ট্যাপ করে সিলেক্ট বা প্রিভিউ শোনো",
                            accent = activeAccent
                        )
                    }

                    // 3. 5 Stylized Voice Persona Cards
                    items(ZoyaVoices.all, key = { it.voiceName }) { voice ->
                        val isSelected = selectedVoice.equals(voice.voiceName, ignoreCase = true)
                        val isPreviewing = previewingVoiceName == voice.voiceName
                        VoiceStudioPersonaCard(
                            voice = voice,
                            accent = voiceAccentColor(voice.voiceName),
                            selected = isSelected,
                            isPreviewing = isPreviewing,
                            previewLevel = if (isPreviewing) previewAudioLevel else 0f,
                            onSelect = { selectVoice(voice) },
                            onTogglePreview = { toggleVoicePreview(voice) }
                        )
                    }

                    // 4. Environment Noise Filter Studio
                    item(key = "noise_filter_studio") {
                        VoiceStudioGlassCard(
                            icon = Icons.Rounded.Hearing,
                            title = "Environment Noise Filter",
                            subtitle = "পরিবেশ অনুযায়ী মাইক DSP টিউন করো",
                            accent = SkyGlowLight
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                NoiseFilterProfile.entries.forEach { profile ->
                                    val isSelected = noiseFilterProfile == profile
                                    NoiseProfileStudioTile(
                                        profile = profile,
                                        selected = isSelected,
                                        accent = SkyGlowLight,
                                        onClick = {
                                            noiseFilterProfile = profile
                                            VoiceConfigManager.setNoiseFilterProfile(context, profile)
                                            applyLiveVoiceUpdate("Noise Filter: ${profile.label}")
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("noise_profile_${profile.key}")
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ObsidianDeep.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, SkyGlowLight.copy(alpha = 0.16f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = noiseProfileIcon(noiseFilterProfile),
                                        contentDescription = noiseFilterProfile.label,
                                        tint = SkyGlowLight,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = noiseFilterProfile.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PearlWhite.copy(alpha = 0.88f)
                                    )
                                }
                            }
                        }
                    }

                    // 5. Listening Speed & Speaking Pace Studio
                    item(key = "timing_pace_studio") {
                        VoiceStudioGlassCard(
                            icon = Icons.Rounded.Speed,
                            title = "Response & Speaking Pace",
                            subtitle = "শোনার ধৈর্য ও কথা বলার গতি কাস্টমাইজ করো",
                            accent = EmeraldGlow
                        ) {
                            // Listening Patience segmented row
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Listening Patience",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = PearlWhite
                                    )
                                    Text(
                                        text = "${listeningMode.silenceMs} ms pause",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = EmeraldGlow
                                    )
                                }

                                SegmentedStudioBar {
                                    ListeningPatienceMode.entries.forEach { mode ->
                                        val shortLabel = when (mode) {
                                            ListeningPatienceMode.FULL_CONTEXT -> "Full"
                                            ListeningPatienceMode.BALANCED -> "Balanced"
                                            ListeningPatienceMode.FAST -> "Fast"
                                        }
                                        SegmentedStudioOption(
                                            label = shortLabel,
                                            selected = listeningMode == mode,
                                            accent = EmeraldGlow,
                                            onClick = {
                                                listeningMode = mode
                                                VoiceConfigManager.setListeningPatience(context, mode)
                                                applyLiveVoiceUpdate("Listening mode: ${mode.label}")
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("listening_mode_${mode.key}")
                                        )
                                    }
                                }
                            }

                            // Speaking Speed segmented row
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Speaking Speed",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = PearlWhite
                                    )
                                    Text(
                                        text = String.format("%.2fx", ttsSpeedPreset.rateMultiplier),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = SkyGlowLight
                                    )
                                }

                                SegmentedStudioBar {
                                    TtsSpeedPreset.entries.forEach { preset ->
                                        SegmentedStudioOption(
                                            label = preset.label,
                                            selected = ttsSpeedPreset == preset,
                                            accent = SkyGlowLight,
                                            onClick = {
                                                ttsSpeedPreset = preset
                                                VoiceConfigManager.setTtsSpeedPreset(context, preset)
                                                applyLiveVoiceUpdate("Voice speed: ${preset.label}")
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("tts_speed_${preset.key}")
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 6. Smart Acoustic Shields (Emotion AI + Anti-Interrupt)
                    item(key = "smart_shields_studio") {
                        VoiceStudioGlassCard(
                            icon = Icons.Rounded.Shield,
                            title = "Acoustic Intelligence",
                            subtitle = "রিয়েল-টাইম ইমোশন ও ইকো-প্রোটেকশন শিল্ড",
                            accent = RoseSilk
                        ) {
                            VoiceStudioToggleRow(
                                icon = Icons.Rounded.Psychology,
                                accent = RoseSilk,
                                title = "Voice Emotion Detection",
                                description = "কণ্ঠের টোন শুনে রাগ, কষ্ট বা খুশি বুঝে সেভাবেই উত্তর দেবে",
                                checked = voiceEmotionEnabled,
                                testTag = "voice_emotion_detection_toggle",
                                onCheckedChange = { enabled ->
                                    voiceEmotionEnabled = enabled
                                    VoiceConfigManager.setVoiceEmotionDetectionEnabled(context, enabled)
                                    applyLiveVoiceUpdate(
                                        if (enabled) "Voice Emotion Detection চালু হয়েছে"
                                        else "Voice Emotion Detection বন্ধ করা হয়েছে"
                                    )
                                }
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(PearlWhite.copy(alpha = 0.06f))
                            )

                            VoiceStudioToggleRow(
                                icon = Icons.Rounded.Shield,
                                accent = AmberWarm,
                                title = "Anti-Interruption Shield",
                                description = "জোয়া কথা বলার সময় স্পিকার ইকো বা আশেপাশের শব্দে থেমে যাবে না",
                                checked = antiInterruptShield,
                                testTag = "anti_interrupt_shield_toggle",
                                onCheckedChange = { enabled ->
                                    antiInterruptShield = enabled
                                    VoiceConfigManager.setAntiInterruptShieldEnabled(context, enabled)
                                    applyLiveVoiceUpdate(
                                        if (enabled) "Anti-Interrupt Shield চালু হয়েছে"
                                        else "Instant interruption mode চালু হয়েছে"
                                    )
                                }
                            )
                        }
                    }

                    // 7. Collapsible Name Pronunciation Studio
                    item(key = "name_pronunciation_studio") {
                        val spokenPreviewName = phoneticNameInput.trim().ifEmpty {
                            userNameInput.trim().ifEmpty { "সেট করা নেই" }
                        }
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = Color.Transparent,
                            border = BorderStroke(
                                1.dp,
                                if (pronunciationExpanded) SkyGlowLight.copy(alpha = 0.35f)
                                else PearlWhite.copy(alpha = 0.11f)
                            ),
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
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { pronunciationExpanded = !pronunciationExpanded }
                                        .testTag("voice_pronunciation_expand_toggle"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(SkyGlowLight.copy(alpha = 0.14f))
                                            .border(1.dp, SkyGlowLight.copy(alpha = 0.32f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.RecordVoiceOver,
                                            contentDescription = "Name pronunciation",
                                            tint = SkyGlowLight,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Name Pronunciation Studio",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = PearlWhite
                                        )
                                        Text(
                                            text = "জোয়া তোমাকে ডাকবে: $spokenPreviewName",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Icon(
                                        imageVector = if (pronunciationExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = if (pronunciationExpanded) "Collapse" else "Expand",
                                        tint = SilverMuted,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }

                                AnimatedVisibility(
                                    visible = pronunciationExpanded,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            text = "যদি জোয়া তোমার নাম ভুল উচ্চারণ করে, Phonetic স্পেলিং লিখে টেস্ট করো।",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted
                                        )

                                        RecessedInputBox(
                                            value = userNameInput,
                                            onValueChange = {
                                                userNameInput = it
                                                VoiceConfigManager.setUserName(context, it)
                                            },
                                            placeholder = "Written Name (e.g. Jabed)",
                                            modifier = Modifier.testTag("tts_user_name_input")
                                        )

                                        RecessedInputBox(
                                            value = phoneticNameInput,
                                            onValueChange = {
                                                phoneticNameInput = it
                                                VoiceConfigManager.setUserPhoneticName(context, it)
                                            },
                                            placeholder = "Phonetic Spelling (e.g. Jaa-bed বা জাবেদ)",
                                            modifier = Modifier.testTag("tts_phonetic_name_input")
                                        )

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(16.dp),
                                                color = Color.Transparent,
                                                border = BorderStroke(1.dp, SkyGlowLight.copy(alpha = 0.50f)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(
                                                        Brush.horizontalGradient(listOf(SkyGlowLight, SkyGlowPrimary)),
                                                        RoundedCornerShape(16.dp)
                                                    )
                                                    .clickable {
                                                        VoiceConfigManager.setUserName(context, userNameInput)
                                                        VoiceConfigManager.setUserPhoneticName(context, phoneticNameInput)
                                                        if (isTestingName) {
                                                            VoicePreviewPlayer.stopPreview()
                                                            isTestingName = false
                                                        } else {
                                                            previewingVoiceName = null
                                                            isTestingName = true
                                                            VoicePreviewPlayer.testNamePronunciation(
                                                                context = context,
                                                                writtenName = userNameInput,
                                                                phoneticName = phoneticNameInput,
                                                                onStarted = { isTestingName = true },
                                                                onFinished = { isTestingName = false },
                                                                onError = { err ->
                                                                    isTestingName = false
                                                                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                                                }
                                                            )
                                                        }
                                                    }
                                                    .testTag("tts_test_name_button")
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxSize(),
                                                    horizontalArrangement = Arrangement.Center,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        imageVector = if (isTestingName) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                                        contentDescription = "Test pronunciation",
                                                        tint = ObsidianDeep,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = if (isTestingName) "Stop" else "Test Name",
                                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                        color = ObsidianDeep
                                                    )
                                                }
                                            }

                                            Surface(
                                                shape = RoundedCornerShape(16.dp),
                                                color = ObsidianElevated,
                                                border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.14f)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .clickable {
                                                        VoiceConfigManager.setUserName(context, userNameInput)
                                                        VoiceConfigManager.setUserPhoneticName(context, phoneticNameInput)
                                                        applyLiveVoiceUpdate("উচ্চারণ সেভ ও লাইভ আপডেট হয়েছে!")
                                                    }
                                                    .testTag("tts_apply_live_button")
                                            ) {
                                                Box(
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = "Apply Live",
                                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                        color = PearlWhite
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating Live Acoustic Status Dock at bottom
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            VoiceStudioStatusDock(
                activeVoiceName = selectedVoiceOption.voiceName,
                previewingVoiceName = previewingVoiceName,
                isTestingName = isTestingName,
                zoyaState = zoyaState,
                isPaused = isPaused,
                accent = activeAccent
            )
        }
    }
}

@Composable
private fun VoiceStudioTopBar(
    accent: Color,
    isPreviewing: Boolean,
    zoyaState: ZoyaState,
    isPaused: Boolean,
    onBack: () -> Unit
) {
    val badgeText = when {
        isPreviewing -> "PREVIEW"
        zoyaState == ZoyaState.SPEAKING -> "LIVE OUT"
        zoyaState == ZoyaState.LISTENING && !isPaused -> "MIC LIVE"
        else -> "24kHz HD"
    }
    val badgeColor = when {
        isPreviewing -> accent
        zoyaState == ZoyaState.SPEAKING -> EmeraldGlow
        zoyaState == ZoyaState.LISTENING && !isPaused -> SkyGlowLight
        else -> SilverMuted
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = ObsidianSurfaceVariant.copy(alpha = 0.92f),
            shape = CircleShape,
            border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f))
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("voice_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = PearlWhite
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Voice Studio",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.3).sp
                ),
                color = PearlWhite
            )
            Text(
                text = "Gemini Live Acoustic Engine",
                style = MaterialTheme.typography.labelMedium,
                color = SilverMuted
            )
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = badgeColor.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                )
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.7.sp,
                        fontSize = 10.sp
                    ),
                    color = badgeColor
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceStudioHeroConsole(
    activeVoice: ZoyaVoiceOption,
    accent: Color,
    audioLevel: Float,
    isAnimating: Boolean,
    isPreviewingActive: Boolean,
    noiseProfile: NoiseFilterProfile,
    emotionEnabled: Boolean,
    connectLatencyMs: Long?,
    onToggleHeroPreview: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.2.dp,
            Brush.verticalGradient(
                listOf(
                    accent.copy(alpha = 0.55f),
                    PearlWhite.copy(alpha = 0.08f)
                )
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.22f),
                        ObsidianElevated.copy(alpha = 0.94f),
                        ObsidianDeep.copy(alpha = 0.98f)
                    ),
                    radius = 700f
                ),
                RoundedCornerShape(28.dp)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top active voice identity + quick Preview CTA
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(accent.copy(alpha = 0.35f), ObsidianDeep)
                            )
                        )
                        .border(1.5.dp, accent.copy(alpha = 0.65f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = voiceEmblemIcon(activeVoice.voiceName),
                        contentDescription = activeVoice.voiceName,
                        tint = accent,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            text = activeVoice.voiceName,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.2).sp
                            ),
                            color = PearlWhite
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = accent.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = activeVoice.badge,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp,
                                    letterSpacing = 0.5.sp
                                ),
                                color = accent,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = activeVoice.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            if (isPreviewingActive) {
                                Brush.horizontalGradient(listOf(RoseSilk, accent))
                            } else {
                                Brush.horizontalGradient(listOf(accent, SkyGlowPrimary))
                            },
                            RoundedCornerShape(18.dp)
                        )
                        .clickable(onClick = onToggleHeroPreview)
                        .testTag("voice_studio_hero_preview_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (isPreviewingActive) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPreviewingActive) "Stop preview" else "Preview active voice",
                            tint = ObsidianDeep,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isPreviewingActive) "Stop" else "Test",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = ObsidianDeep
                        )
                    }
                }
            }

            // Live 28-bar reactive spectrum analyzer
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(ObsidianDeep.copy(alpha = 0.72f))
                    .border(1.dp, PearlWhite.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                VoiceStudioSpectrumVisualizer(
                    accent = accent,
                    audioLevel = audioLevel,
                    isActive = isAnimating,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Live engine telemetry strip
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryPill(
                    icon = Icons.Rounded.GraphicEq,
                    label = "24kHz Native",
                    tint = accent
                )
                TelemetryPill(
                    icon = noiseProfileIcon(noiseProfile),
                    label = noiseProfile.label,
                    tint = SkyGlowLight
                )
                TelemetryPill(
                    icon = Icons.Rounded.Psychology,
                    label = if (emotionEnabled) "Emotion AI" else "Neutral Tone",
                    tint = if (emotionEnabled) RoseSilk else SilverMuted
                )
                TelemetryPill(
                    icon = Icons.Rounded.Bolt,
                    label = connectLatencyMs?.let { "${it}ms Live" } ?: "Hey Jervis",
                    tint = EmeraldGlow
                )
            }
        }
    }
}

@Composable
private fun VoiceStudioSpectrumVisualizer(
    accent: Color,
    audioLevel: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val smoothedLevel by animateFloatAsState(
        targetValue = if (isActive) audioLevel.coerceIn(0.18f, 1f) else 0.14f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "spectrum_level"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "spectrum_wave")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 1150 else 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spectrum_phase"
    )

    Canvas(modifier = modifier) {
        val barCount = 28
        val totalWidth = size.width
        val totalHeight = size.height
        val slotWidth = totalWidth / barCount
        val barWidth = (slotWidth * 0.48f).coerceIn(3f, 8f)
        val centerY = totalHeight / 2f
        val centerIdx = (barCount - 1) / 2f

        for (i in 0 until barCount) {
            val normDist = abs(i - centerIdx) / centerIdx
            // Smooth acoustic bell envelope strongest near center
            val envelope = (1f - normDist * normDist * 0.72f).coerceIn(0.22f, 1f)
            val harmonic = 0.5f + 0.5f * sin(phase + i * 0.48f)
            val secondary = 0.5f + 0.5f * sin(phase * 1.7f - i * 0.31f)
            val waveMix = if (isActive) {
                (0.28f + 0.72f * (harmonic * 0.65f + secondary * 0.35f)) * smoothedLevel
            } else {
                0.14f + 0.16f * harmonic
            }
            val barHeight = (totalHeight * (0.14f + 0.86f * waveMix * envelope))
                .coerceIn(6f, totalHeight)
            val left = i * slotWidth + (slotWidth - barWidth) / 2f
            val top = centerY - barHeight / 2f
            val alpha = if (isActive) {
                (0.45f + 0.55f * envelope * smoothedLevel).coerceIn(0.35f, 1f)
            } else {
                (0.25f + 0.30f * envelope).coerceIn(0.22f, 0.55f)
            }

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = alpha),
                        SkyGlowPrimary.copy(alpha = alpha * 0.75f),
                        accent.copy(alpha = alpha)
                    ),
                    startY = top,
                    endY = top + barHeight
                ),
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
private fun TelemetryPill(
    icon: ImageVector,
    label: String,
    tint: Color
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = ObsidianDeep.copy(alpha = 0.76f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp
                ),
                color = PearlWhite.copy(alpha = 0.90f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun VoiceStudioSectionHeader(
    title: String,
    subtitle: String,
    accent: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Brush.verticalGradient(listOf(accent, accent.copy(alpha = 0.25f))))
        )
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                color = PearlWhite
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SilverMuted
            )
        }
    }
}

@Composable
private fun VoiceStudioPersonaCard(
    voice: ZoyaVoiceOption,
    accent: Color,
    selected: Boolean,
    isPreviewing: Boolean,
    previewLevel: Float,
    onSelect: () -> Unit,
    onTogglePreview: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = when {
            isPreviewing -> accent.copy(alpha = 0.85f)
            selected -> accent.copy(alpha = 0.65f)
            else -> PearlWhite.copy(alpha = 0.10f)
        },
        animationSpec = tween(250),
        label = "persona_border"
    )
    val bgBrush = if (selected || isPreviewing) {
        Brush.horizontalGradient(
            listOf(
                accent.copy(alpha = 0.16f),
                ObsidianElevated.copy(alpha = 0.96f),
                CardBottomShade
            )
        )
    } else {
        Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade))
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        border = BorderStroke(if (selected || isPreviewing) 1.3.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(bgBrush, RoundedCornerShape(22.dp))
            .clickable(onClick = onSelect)
            .testTag("voice_option_${voice.voiceName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Accent Voice Orb Icon
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(
                                accent.copy(alpha = if (selected || isPreviewing) 0.34f else 0.16f),
                                ObsidianDeep
                            )
                        )
                    )
                    .border(
                        1.dp,
                        accent.copy(alpha = if (selected || isPreviewing) 0.65f else 0.25f),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isPreviewing) {
                    MiniEqualizerBars(accent = accent, level = previewLevel)
                } else {
                    Icon(
                        imageVector = voiceEmblemIcon(voice.voiceName),
                        contentDescription = voice.label,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Voice details
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        text = voice.label,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) accent.copy(alpha = 0.20f) else ObsidianDeep.copy(alpha = 0.72f),
                        border = BorderStroke(
                            1.dp,
                            if (selected) accent.copy(alpha = 0.45f) else PearlWhite.copy(alpha = 0.12f)
                        )
                    ) {
                        Text(
                            text = voice.badge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                letterSpacing = 0.4.sp
                            ),
                            color = if (selected) accent else SilverMuted,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            maxLines = 1
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = voice.subtitle.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Preview orb button (48dp accessible touch target)
            Surface(
                shape = CircleShape,
                color = if (isPreviewing) accent.copy(alpha = 0.22f) else ObsidianDeep.copy(alpha = 0.85f),
                border = BorderStroke(
                    1.dp,
                    if (isPreviewing) accent.copy(alpha = 0.65f) else PearlWhite.copy(alpha = 0.14f)
                )
            ) {
                IconButton(
                    onClick = onTogglePreview,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPreviewing) "Stop preview" else "Play ${voice.label}",
                        tint = if (isPreviewing || selected) accent else PearlWhite,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Selected voice",
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniEqualizerBars(
    accent: Color,
    level: Float
) {
    val infinite = rememberInfiniteTransition(label = "mini_eq")
    val tick by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "mini_eq_tick"
    )
    Canvas(modifier = Modifier.size(20.dp)) {
        val barCount = 4
        val gap = 2.5f
        val barW = (size.width - gap * (barCount - 1)) / barCount
        val energy = level.coerceIn(0.28f, 1f)
        for (i in 0 until barCount) {
            val wave = 0.35f + 0.65f * abs(sin(tick + i * 0.9f))
            val h = (size.height * wave * energy).coerceIn(4f, size.height)
            val x = i * (barW + gap)
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = accent,
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

@Composable
private fun NoiseProfileStudioTile(
    profile: NoiseFilterProfile,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shortTitle = when (profile) {
        NoiseFilterProfile.QUIET_ROOM -> "Quiet"
        NoiseFilterProfile.FAN_INDOOR -> "Indoor"
        NoiseFilterProfile.STREET_OUTDOOR -> "Street"
    }
    val subLabel = when (profile) {
        NoiseFilterProfile.QUIET_ROOM -> "55Hz Cut"
        NoiseFilterProfile.FAN_INDOOR -> "105Hz Cut"
        NoiseFilterProfile.STREET_OUTDOOR -> "160Hz 2x"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        border = BorderStroke(
            if (selected) 1.3.dp else 1.dp,
            if (selected) accent.copy(alpha = 0.72f) else PearlWhite.copy(alpha = 0.10f)
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (selected) {
                    Brush.verticalGradient(listOf(accent.copy(alpha = 0.24f), SkyGlowDeep.copy(alpha = 0.45f)))
                } else {
                    Brush.verticalGradient(listOf(ObsidianElevated.copy(alpha = 0.75f), ObsidianDeep.copy(alpha = 0.90f)))
                },
                RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = noiseProfileIcon(profile),
                contentDescription = profile.label,
                tint = if (selected) accent else SilverMuted,
                modifier = Modifier.size(21.dp)
            )
            Text(
                text = shortTitle,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (selected) PearlWhite else SilverMuted,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
            Text(
                text = subLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = if (selected) accent else SilverMuted.copy(alpha = 0.75f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SegmentedStudioBar(
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianDeep.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            content = content
        )
    }
}

@Composable
private fun SegmentedStudioOption(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accent else Color.Transparent,
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                ),
                color = if (selected) ObsidianDeep else SilverMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun VoiceStudioToggleRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    description: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = if (checked) 0.18f else 0.08f))
                .border(1.dp, accent.copy(alpha = if (checked) 0.45f else 0.16f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (checked) accent else SilverMuted,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = PearlWhite
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = SilverMuted
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianDeep,
                checkedTrackColor = accent,
                uncheckedThumbColor = SilverMuted,
                uncheckedTrackColor = ObsidianDeep,
                uncheckedBorderColor = PearlWhite.copy(alpha = 0.20f)
            )
        )
    }
}

@Composable
private fun VoiceStudioGlassCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(accent.copy(alpha = 0.28f), PearlWhite.copy(alpha = 0.06f))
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.15f))
                        .border(1.dp, accent.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverMuted
                    )
                }
            }

            content()
        }
    }
}

@Composable
private fun VoiceStudioStatusDock(
    activeVoiceName: String,
    previewingVoiceName: String?,
    isTestingName: Boolean,
    zoyaState: ZoyaState,
    isPaused: Boolean,
    accent: Color
) {
    val dotColor = when {
        previewingVoiceName != null || isTestingName -> accent
        zoyaState == ZoyaState.SPEAKING -> EmeraldGlow
        zoyaState == ZoyaState.LISTENING && !isPaused -> SkyGlowLight
        else -> SilverMuted
    }
    val statusText = when {
        previewingVoiceName != null -> "Previewing $previewingVoiceName • 24kHz Audio"
        isTestingName -> "Testing name pronunciation..."
        zoyaState == ZoyaState.SPEAKING -> "Zoya Speaking • $activeVoiceName Active"
        zoyaState == ZoyaState.LISTENING && !isPaused -> "Listening Live • $activeVoiceName Ready"
        else -> "Standby • Say \"Hey Jervis\" to wake"
    }

    Surface(
        shape = RoundedCornerShape(50),
        color = DockSurface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.38f)),
        shadowElevation = 10.dp,
        modifier = Modifier.widthIn(max = 520.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = "Voice status",
                tint = dotColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = PearlWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
