package com.example.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaState
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object ZoyaOnboardingPrefs {
    private const val PREFS_NAME = "ZoyaPrefs"
    private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed_v4"
    private const val KEY_PENDING_BOSS_WELCOME = "pending_boss_welcome"

    fun isCompleted(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ONBOARDING_COMPLETED, false)
    }

    fun markCompleted(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ONBOARDING_COMPLETED, true)
            .apply()
    }

    fun markPendingBossWelcome(context: Context, pending: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PENDING_BOSS_WELCOME, pending)
            .apply()
    }

    fun consumePendingBossWelcome(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pending = prefs.getBoolean(KEY_PENDING_BOSS_WELCOME, false)
        if (pending) {
            prefs.edit().putBoolean(KEY_PENDING_BOSS_WELCOME, false).apply()
        }
        return pending
    }
}

private class OnboardingVoiceController(
    private val context: Context,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onAudioLevelChanged: (Float) -> Unit
) {
    var enabled: Boolean = true

    fun speak(cacheKey: String, text: String) {
        if (!enabled) return
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val preferredVoice = prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede"
        VoicePreviewPlayer.speakGuideText(
            context = context,
            cacheKey = "${preferredVoice}_$cacheKey",
            spokenText = text,
            voiceName = preferredVoice,
            onStarted = { onSpeakingChanged(true) },
            onAudioLevel = { level -> onAudioLevelChanged(level) },
            onFinished = {
                onAudioLevelChanged(0f)
                onSpeakingChanged(false)
            }
        )
    }

    fun stop() {
        VoicePreviewPlayer.stopPreview()
        onAudioLevelChanged(0f)
        onSpeakingChanged(false)
    }

    fun shutdown() {
        stop()
    }
}

private data class StepVoiceScript(
    val shortCaption: String,
    val spokenText: String
)

private fun voiceScriptForStep(step: Int): StepVoiceScript = when (step) {
    1 -> StepVoiceScript(
        shortCaption = "Welcome to Zoya Assistant! Ami Zoya — tomar AI companion. Prothome free Gemini key connect koro, ba skip koreo agote paro.",
        spokenText = "Welcome to Zoya Assistant! Ami Zoya, tomar cute personal AI companion. Cholo matro tin-ti shohoj dhape amake set up kore nei. Prothome, Google AI Studio theke free Gemini API key ene ekhane paste koro — othoba chaile ekhon skip-o korte paro."
    )
    2 -> StepVoiceScript(
        shortCaption = "Ebar voice, call, camera ar notification access dao — sudhu Mic allow korlei porer dhape jete parbe.",
        spokenText = "Darun! Ebar dwitiyo dhap. Tomar kotha shona, call kora, camera ar notification-er jonno koyekti permission lagbe. Niche Sob Allow Koro button-e tap koro — sudhu Microphone allow korlei amra age barte parbo."
    )
    else -> StepVoiceScript(
        shortCaption = "Shesh dhap! Battery ar Floating Orb on kore dao jeno screen off thakleo ami active thaki.",
        spokenText = "Shesh dhap! Screen off thakleo jeno ami background-e active thaki ar Floating Orb dekha jay, tai Battery ar Overlay permission on kore dao. Tarpor Zoya Shuru Koro button-e tap koro!"
    )
}

@Composable
fun ZoyaOnboardingScreen(
    onCompleted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentStep by remember { mutableIntStateOf(1) }
    var isVoiceEnabled by remember { mutableStateOf(true) }
    var isSpeaking by remember { mutableStateOf(false) }
    var liveAudioLevel by remember { mutableFloatStateOf(0f) }
    var isFinishing by remember { mutableStateOf(false) }

    val voiceController = remember(context) {
        OnboardingVoiceController(
            context = context,
            onSpeakingChanged = { speaking -> isSpeaking = speaking },
            onAudioLevelChanged = { level -> liveAudioLevel = level }
        )
    }

    DisposableEffect(voiceController) {
        onDispose {
            voiceController.shutdown()
        }
    }

    LaunchedEffect(currentStep) {
        if (isVoiceEnabled) {
            delay(if (currentStep == 1) 260L else 160L)
            voiceController.speak("step_$currentStep", voiceScriptForStep(currentStep).spokenText)
        }
    }

    BackHandler(enabled = currentStep > 1 && !isFinishing) {
        currentStep -= 1
    }

    val primaryAccent by animateColorAsState(
        targetValue = when (currentStep) {
            1 -> SkyGlowPrimary
            2 -> EmeraldGlow
            else -> RoseSilk
        },
        animationSpec = tween(550),
        label = "stepPrimaryAccent"
    )
    val secondaryAccent by animateColorAsState(
        targetValue = when (currentStep) {
            1 -> AuroraViolet
            2 -> AuroraTeal
            else -> AmberWarm
        },
        animationSpec = tween(550),
        label = "stepSecondaryAccent"
    )

    val ambientTransition = rememberInfiniteTransition(label = "onboardingAmbient")
    val nebulaPhase by ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "nebulaPhase"
    )
    val shimmerPulse by ambientTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmerPulse"
    )
    val simulatedAudioLevel by ambientTransition.animateFloat(
        initialValue = 0.24f,
        targetValue = 0.90f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "simulatedVoiceAmp"
    )

    val script = voiceScriptForStep(currentStep)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
    ) {
        // Dynamic animated cosmic aurora nebula + orbital rings + twinkling stardust
        DynamicAuroraBackdrop(
            primaryAccent = primaryAccent,
            secondaryAccent = secondaryAccent,
            phase = nebulaPhase,
            pulse = shimmerPulse
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            // Top bar: Back (step 2/3) + glowing Zoya crest + title + live voice equalizer toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (currentStep > 1) {
                    IconButton(
                        onClick = { if (!isFinishing) currentStep -= 1 },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("onboarding_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Previous step",
                            tint = PearlWhite
                        )
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                }

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(ObsidianSurface)
                        .border(
                            width = 1.4.dp,
                            brush = Brush.linearGradient(
                                listOf(primaryAccent, secondaryAccent)
                            ),
                            shape = RoundedCornerShape(15.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.zoya_brand_logo),
                        contentDescription = "Zoya Logo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "ZOYA",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.6.sp,
                                color = PearlWhite
                            )
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(primaryAccent.copy(alpha = 0.2f))
                                .border(
                                    0.8.dp,
                                    primaryAccent.copy(alpha = 0.55f),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "STEP $currentStep/3",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = primaryAccent,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 10.sp
                                )
                            )
                        }
                    }
                    Text(
                        text = "Interactive Voice Welcome",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = SilverMuted,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                VoiceGuideToggleButton(
                    isVoiceEnabled = isVoiceEnabled,
                    isSpeaking = isSpeaking,
                    accent = primaryAccent,
                    secondaryAccent = secondaryAccent,
                    onClick = {
                        if (!isVoiceEnabled) {
                            isVoiceEnabled = true
                            voiceController.enabled = true
                            voiceController.speak("step_$currentStep", script.spokenText)
                        } else if (isSpeaking) {
                            isVoiceEnabled = false
                            voiceController.enabled = false
                            voiceController.stop()
                        } else {
                            voiceController.speak("step_$currentStep", script.spokenText)
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Dynamic kinetic 3-step glowing rail + interactive step pills
            ZoyaDynamicStepRail(
                currentStep = currentStep,
                primaryAccent = primaryAccent,
                secondaryAccent = secondaryAccent,
                onSelectStep = { step ->
                    if (!isFinishing) {
                        currentStep = step
                    }
                }
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Upgraded Holographic Voice Guide Hero Card
            ZoyaVoiceGuideHeroCard(
                caption = script.shortCaption,
                isSpeaking = isSpeaking,
                isVoiceEnabled = isVoiceEnabled,
                audioLevel = if (isSpeaking) {
                    if (liveAudioLevel > 0.05f) liveAudioLevel else simulatedAudioLevel
                } else {
                    0.08f
                },
                accent = primaryAccent,
                secondaryAccent = secondaryAccent,
                shimmerPulse = shimmerPulse,
                onReplayTap = {
                    isVoiceEnabled = true
                    voiceController.enabled = true
                    voiceController.speak("step_$currentStep", script.spokenText)
                }
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Smooth spring-feeling horizontal transition between steps
            AnimatedContent(
                targetState = currentStep,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    val forward = targetState > initialState
                    (slideInHorizontally(tween(340, easing = FastOutSlowInEasing)) {
                        if (forward) it / 3 else -it / 3
                    } + fadeIn(tween(280))) togetherWith
                        (slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) {
                            if (forward) -it / 3 else it / 3
                        } + fadeOut(tween(200)))
                },
                label = "onboardingStepContent"
            ) { step ->
                when (step) {
                    1 -> OnboardingStep1ApiKey(
                        accent = primaryAccent,
                        secondaryAccent = secondaryAccent,
                        shimmerPulse = shimmerPulse,
                        onNextStep = { currentStep = 2 }
                    )
                    2 -> OnboardingStep2Permissions(
                        accent = primaryAccent,
                        secondaryAccent = secondaryAccent,
                        onNextStep = { currentStep = 3 }
                    )
                    else -> OnboardingStep3Background(
                        accent = primaryAccent,
                        secondaryAccent = secondaryAccent,
                        shimmerPulse = shimmerPulse,
                        isFinishing = isFinishing,
                        onFinishSetup = {
                            if (isFinishing) return@OnboardingStep3Background
                            isFinishing = true
                            voiceController.stop()
                            ZoyaOnboardingPrefs.markCompleted(context)
                            ZoyaOnboardingPrefs.markPendingBossWelcome(context, true)
                            scope.launch {
                                delay(140L)
                                onCompleted()
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DynamicAuroraBackdrop(
    primaryAccent: Color,
    secondaryAccent: Color,
    phase: Float,
    pulse: Float
) {
    val stars = remember {
        listOf(
            Triple(0.12f, 0.14f, 0.0f),
            Triple(0.88f, 0.18f, 1.4f),
            Triple(0.28f, 0.34f, 2.7f),
            Triple(0.74f, 0.42f, 0.9f),
            Triple(0.16f, 0.62f, 3.8f),
            Triple(0.91f, 0.58f, 2.1f),
            Triple(0.42f, 0.78f, 4.9f),
            Triple(0.82f, 0.86f, 1.8f),
            Triple(0.08f, 0.88f, 5.2f)
        )
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Drifting top-right primary aurora cloud
        val topCenter = Offset(
            x = w * (0.78f + 0.12f * cos(phase)),
            y = h * (0.11f + 0.04f * sin(phase * 1.2f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryAccent.copy(alpha = 0.28f + 0.06f * pulse),
                    primaryAccent.copy(alpha = 0.07f),
                    Color.Transparent
                ),
                center = topCenter,
                radius = size.maxDimension * 0.60f
            ),
            center = topCenter,
            radius = size.maxDimension * 0.60f
        )

        // Drifting bottom-left secondary aurora cloud
        val bottomCenter = Offset(
            x = w * (0.18f + 0.10f * sin(phase)),
            y = h * (0.85f + 0.05f * cos(phase))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    secondaryAccent.copy(alpha = 0.22f + 0.05f * pulse),
                    secondaryAccent.copy(alpha = 0.05f),
                    Color.Transparent
                ),
                center = bottomCenter,
                radius = size.maxDimension * 0.54f
            ),
            center = bottomCenter,
            radius = size.maxDimension * 0.54f
        )

        // Subtle futuristic concentric orbital arcs
        drawCircle(
            color = primaryAccent.copy(alpha = 0.07f),
            radius = w * 0.62f,
            center = Offset(w * 0.5f, h * 0.18f),
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(
            color = secondaryAccent.copy(alpha = 0.05f),
            radius = w * 0.92f,
            center = Offset(w * 0.5f, h * 0.18f),
            style = Stroke(width = 1.dp.toPx())
        )

        // Softly twinkling starfield
        stars.forEach { (sx, sy, offset) ->
            val twinkle = 0.22f + 0.55f * ((sin(phase * 2f + offset) + 1f) * 0.5f)
            val radius = (1.3f + twinkle * 1.4f).dp.toPx()
            drawCircle(
                color = PearlWhite.copy(alpha = twinkle * 0.45f),
                radius = radius,
                center = Offset(w * sx, h * sy)
            )
        }
    }
}

private data class StepPillMeta(
    val number: Int,
    val label: String,
    val icon: ImageVector
)

@Composable
private fun ZoyaDynamicStepRail(
    currentStep: Int,
    primaryAccent: Color,
    secondaryAccent: Color,
    onSelectStep: (Int) -> Unit
) {
    val steps = remember {
        listOf(
            StepPillMeta(1, "AI Brain", Icons.Rounded.Key),
            StepPillMeta(2, "Access", Icons.Rounded.Shield),
            StepPillMeta(3, "Always-On", Icons.Rounded.Bolt)
        )
    }

    val progressFraction by animateFloatAsState(
        targetValue = when (currentStep) {
            1 -> 0.33f
            2 -> 0.67f
            else -> 1.0f
        },
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 260f),
        label = "stepRailProgress"
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Animated laser progress bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(ObsidianSurface.copy(alpha = 0.9f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progressFraction)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(primaryAccent, secondaryAccent, SkyGlowLight)
                        )
                    )
            )
        }

        // Interactive kinetic step pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            steps.forEach { meta ->
                val completed = meta.number < currentStep
                val active = meta.number == currentStep

                val pillScale by animateFloatAsState(
                    targetValue = if (active) 1.02f else 0.98f,
                    animationSpec = spring(dampingRatio = 0.7f, stiffness = 320f),
                    label = "pillScale_${meta.number}"
                )

                val bgBrush = when {
                    active -> Brush.linearGradient(
                        listOf(
                            primaryAccent.copy(alpha = 0.28f),
                            secondaryAccent.copy(alpha = 0.16f)
                        )
                    )
                    completed -> Brush.linearGradient(
                        listOf(
                            EmeraldGlow.copy(alpha = 0.18f),
                            EmeraldGlow.copy(alpha = 0.08f)
                        )
                    )
                    else -> Brush.linearGradient(
                        listOf(
                            ObsidianSurface.copy(alpha = 0.75f),
                            ObsidianSurface.copy(alpha = 0.55f)
                        )
                    )
                }

                val borderBrush = when {
                    active -> Brush.linearGradient(listOf(primaryAccent, secondaryAccent))
                    completed -> Brush.linearGradient(
                        listOf(EmeraldGlow.copy(alpha = 0.7f), EmeraldGlow.copy(alpha = 0.35f))
                    )
                    else -> Brush.linearGradient(listOf(HairlineBorder, HairlineBorder))
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .scale(pillScale)
                        .clip(RoundedCornerShape(16.dp))
                        .background(bgBrush)
                        .border(
                            width = if (active) 1.4.dp else 1.dp,
                            brush = borderBrush,
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable { onSelectStep(meta.number) }
                        .padding(horizontal = 8.dp, vertical = 9.dp)
                        .testTag("onboarding_step_pill_${meta.number}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    completed -> EmeraldGlow.copy(alpha = 0.25f)
                                    active -> primaryAccent.copy(alpha = 0.28f)
                                    else -> HairlineBorder
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (completed) Icons.Rounded.Check else meta.icon,
                            contentDescription = null,
                            tint = when {
                                completed -> EmeraldGlow
                                active -> PearlWhite
                                else -> SilverMuted
                            },
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = meta.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = when {
                                completed -> EmeraldGlow
                                active -> PearlWhite
                                else -> SilverMuted
                            },
                            fontWeight = if (active || completed) FontWeight.ExtraBold else FontWeight.Medium
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoyaVoiceGuideHeroCard(
    caption: String,
    isSpeaking: Boolean,
    isVoiceEnabled: Boolean,
    audioLevel: Float,
    accent: Color,
    secondaryAccent: Color,
    shimmerPulse: Float,
    onReplayTap: () -> Unit
) {
    val waveBars = rememberInfiniteTransition(label = "heroMiniWave")
    val w1 by waveBars.animateFloat(
        initialValue = 0.3f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(280), RepeatMode.Reverse), label = "w1"
    )
    val w2 by waveBars.animateFloat(
        initialValue = 1.0f, targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(340), RepeatMode.Reverse), label = "w2"
    )
    val w3 by waveBars.animateFloat(
        initialValue = 0.4f, targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(240), RepeatMode.Reverse), label = "w3"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        CardTopHighlight.copy(alpha = 0.92f),
                        CardBottomShade.copy(alpha = 0.95f),
                        accent.copy(alpha = 0.14f)
                    )
                )
            )
            .border(
                width = if (isSpeaking) 1.5.dp else 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = if (isSpeaking) 0.55f + 0.4f * shimmerPulse else 0.42f),
                        secondaryAccent.copy(alpha = if (isSpeaking) 0.75f else 0.25f),
                        HairlineBorder
                    )
                ),
                shape = RoundedCornerShape(24.dp)
            )
            .clickable(onClick = onReplayTap)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("onboarding_voice_hero_card"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Live mini 3D holographic Zoya Orb synced to real PCM audio
        Box(
            modifier = Modifier.size(66.dp),
            contentAlignment = Alignment.Center
        ) {
            ZoyaAuraCore(
                state = if (isSpeaking) ZoyaState.SPEAKING else ZoyaState.IDLE,
                audioLevel = audioLevel,
                isPaused = !isVoiceEnabled,
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                !isVoiceEnabled -> SilverMuted
                                isSpeaking -> EmeraldGlow
                                else -> accent
                            }
                        )
                )
                Text(
                    text = when {
                        !isVoiceEnabled -> "Voice Muted • Tap to listen"
                        isSpeaking -> "Zoya bolche"
                        else -> "Zoya Voice • Tap to replay"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (isSpeaking) EmeraldGlow else SkyGlowLight,
                        fontWeight = FontWeight.ExtraBold
                    )
                )
                if (isSpeaking && isVoiceEnabled) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(w1, w2, w3, w2 * 0.8f, w1 * 0.7f).forEach { h ->
                            Box(
                                modifier = Modifier
                                    .width(2.5.dp)
                                    .height((12f * h).dp)
                                    .clip(CircleShape)
                                    .background(EmeraldGlow)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = PearlWhite.copy(alpha = 0.94f),
                    lineHeight = 18.sp
                ),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun VoiceGuideToggleButton(
    isVoiceEnabled: Boolean,
    isSpeaking: Boolean,
    accent: Color,
    secondaryAccent: Color,
    onClick: () -> Unit
) {
    val eqTransition = rememberInfiniteTransition(label = "voiceEq")
    val bar1 by eqTransition.animateFloat(
        initialValue = 0.35f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(290), RepeatMode.Reverse), label = "eqBar1"
    )
    val bar2 by eqTransition.animateFloat(
        initialValue = 0.95f, targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(340), RepeatMode.Reverse), label = "eqBar2"
    )
    val bar3 by eqTransition.animateFloat(
        initialValue = 0.45f, targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(260), RepeatMode.Reverse), label = "eqBar3"
    )

    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(
                if (isVoiceEnabled) {
                    Brush.linearGradient(
                        listOf(accent.copy(alpha = 0.26f), secondaryAccent.copy(alpha = 0.16f))
                    )
                } else {
                    Brush.linearGradient(listOf(ObsidianSurface, ObsidianSurface))
                }
            )
            .border(
                width = 1.3.dp,
                brush = Brush.linearGradient(
                    if (isSpeaking) listOf(EmeraldGlow, AuroraTeal)
                    else listOf(accent.copy(alpha = 0.7f), secondaryAccent.copy(alpha = 0.4f))
                ),
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .testTag("onboarding_voice_toggle_button"),
        contentAlignment = Alignment.Center
    ) {
        when {
            !isVoiceEnabled -> {
                Icon(
                    imageVector = Icons.Rounded.VolumeOff,
                    contentDescription = "Enable voice guide",
                    tint = SilverMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
            isSpeaking -> {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(bar1, bar2, bar3, bar2 * 0.85f).forEach { fraction ->
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height((18f * fraction).dp)
                                .clip(CircleShape)
                                .background(EmeraldGlow)
                        )
                    }
                }
            }
            else -> {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Replay voice guide",
                    tint = PearlWhite,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}
