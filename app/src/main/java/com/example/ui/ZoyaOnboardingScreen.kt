package com.example.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object ZoyaOnboardingPrefs {
    private const val PREFS_NAME = "ZoyaPrefs"
    private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed_v4"
    private const val KEY_PENDING_BOSS_WELCOME = "pending_boss_welcome"
    private const val KEY_WELCOME_VARIANT_INDEX = "zoya_welcome_variant_idx"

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

    fun nextWelcomeVariant(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getInt(KEY_WELCOME_VARIANT_INDEX, 0).coerceAtLeast(0) % 3
        prefs.edit().putInt(KEY_WELCOME_VARIANT_INDEX, (current + 1) % 3).apply()
        return current
    }
}

private data class OnboardingVoiceScript(
    val banglish: String,
    val bengali: String,
    val english: String
)

private class OnboardingVoiceController(
    private val context: Context,
    private val onSpeakingChanged: (Boolean) -> Unit
) {
    var enabled: Boolean = true

    fun warmUp() {
        VoicePreviewPlayer.warmUpWelcomeAudio(context)
    }

    private fun preferredVoice(): String {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        return prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede"
    }

    fun speak(cacheKey: String, script: OnboardingVoiceScript) {
        if (!enabled) return
        val voice = preferredVoice()
        VoicePreviewPlayer.speakGuideText(
            context = context,
            cacheKey = "${voice}_welcome_v5_$cacheKey",
            spokenText = script.banglish,
            voiceName = voice,
            bengaliText = script.bengali,
            englishText = script.english,
            useWelcomeKey = true,
            cuteWelcomeStyle = true,
            onStarted = { onSpeakingChanged(true) },
            onAudioLevel = {},
            onFinished = { onSpeakingChanged(false) }
        )
    }

    fun prefetch(cacheKey: String, script: OnboardingVoiceScript) {
        val voice = preferredVoice()
        VoicePreviewPlayer.prefetchGuideText(
            context = context,
            cacheKey = "${voice}_welcome_v5_$cacheKey",
            spokenText = script.banglish,
            voiceName = voice,
            bengaliText = script.bengali,
            englishText = script.english,
            useWelcomeKey = true,
            cuteWelcomeStyle = true
        )
    }

    fun stop() {
        VoicePreviewPlayer.stopPreview()
        onSpeakingChanged(false)
    }
}

private fun voiceScriptForStep(step: Int, welcomeVariant: Int = 0): OnboardingVoiceScript = when (step) {
    1 -> when (welcomeVariant % 3) {
        0 -> OnboardingVoiceScript(
            banglish = "Hii! Ami Zoya, tomar notun cute AI shongi! Tomar sathe dekha hoye khub bhalo lagche—cholo free API key-ta boshiye eksathe shuru kori!",
            bengali = "হাই! আমি জোয়া, তোমার নতুন কিউট এআই সঙ্গী! তোমার সাথে দেখা হয়ে খুব ভালো লাগছে—চলো ফ্রি এপিআই কি-টা বসিয়ে একসাথে শুরু করি!",
            english = "Hii! I'm Zoya, your cute new AI companion! So happy to meet you—let's drop in your free API key and begin together!"
        )
        1 -> OnboardingVoiceScript(
            banglish = "Are hello! Obosheshe tumi eshecho! Ami Zoya—aj theke tomar shob kaj ar golper shathi amii. Chotpot free API key-ta boshiye dao, tarpor eksathe shuru kori!",
            bengali = "আরে হ্যালো! অবশেষে তুমি এসেছো! আমি জোয়া—আজ থেকে তোমার সব কাজ আর গল্পের সাথী আমিই। চটপট ফ্রি এপিআই কি-টা বসিয়ে দাও, তারপর একসাথে শুরু করি!",
            english = "Oh hello, you're finally here! I'm Zoya—your buddy for everything starting today. Pop in your free API key real quick and let's start together!"
        )
        else -> OnboardingVoiceScript(
            banglish = "Heyy, welcome! Ami Zoya, tomar smart bondhu! Matro koyek seconde setup-ta sere feli—prothome free Gemini key-ta paste kore dao!",
            bengali = "হেই, ওয়েলকাম! আমি জোয়া, তোমার স্মার্ট বন্ধু! মাত্র কয়েক সেকেন্ডে সেটআপটা সেরে ফেলি—প্রথমে ফ্রি জেমিনি কি-টা পেস্ট করে দাও!",
            english = "Heyy, welcome! I'm Zoya, your smart buddy! Let's finish setup in just a few seconds—paste your free Gemini key to start!"
        )
    }
    2 -> OnboardingVoiceScript(
        banglish = "Darun! Ebar shudhu microphone ar phone permission-gulo allow kore dao, taholei ami tomar kotha shune chotpot shob kaj kore dite parbo!",
        bengali = "দারুণ! এবার শুধু মাইক্রোফোন আর ফোনের পারমিশনগুলো অ্যালাউ করে দাও, তাহলেই আমি তোমার কথা শুনে চটপট সব কাজ করে দিতে পারব!",
        english = "Awesome! Now just allow microphone and phone permissions so I can hear your voice and help with everything right away!"
    )
    else -> OnboardingVoiceScript(
        banglish = "Yay, pray shesh! Battery ar Floating Orb on kore Start Zoya chapo—tarpori amader golpo shuru!",
        bengali = "ইয়েস, প্রায় শেষ! ব্যাটারি আর ফ্লোটিং অর্ব চালু করে স্টার্ট জোয়া চাপো—তারপরই আমাদের গল্প শুরু!",
        english = "Yay, almost done! Enable battery unrestricted and the floating orb, then tap Start Zoya—and let's start talking!"
    )
}

@Composable
fun ZoyaOnboardingScreen(
    onCompleted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentStep by remember { mutableIntStateOf(1) }
    var welcomeVariant by remember { mutableIntStateOf(ZoyaOnboardingPrefs.nextWelcomeVariant(context)) }
    var isVoiceEnabled by remember { mutableStateOf(true) }
    var isSpeaking by remember { mutableStateOf(false) }
    var isFinishing by remember { mutableStateOf(false) }

    val voiceController = remember(context) {
        OnboardingVoiceController(
            context = context,
            onSpeakingChanged = { speaking -> isSpeaking = speaking }
        )
    }

    fun cacheKeyFor(step: Int, variant: Int): String =
        if (step == 1) "step_1_v$variant" else "step_$step"

    DisposableEffect(voiceController) {
        voiceController.warmUp()
        onDispose { voiceController.stop() }
    }

    // Trigger Step 1 welcome IMMEDIATELY on screen entry with zero artificial delay,
    // and pre-fetch Steps 2 & 3 in background so transitions speak instantaneously.
    LaunchedEffect(currentStep) {
        if (isVoiceEnabled) {
            if (currentStep > 1) {
                delay(30L)
            }
            voiceController.speak(
                cacheKeyFor(currentStep, welcomeVariant),
                voiceScriptForStep(currentStep, welcomeVariant)
            )
        }
        if (currentStep == 1) {
            voiceController.prefetch("step_2", voiceScriptForStep(2))
            voiceController.prefetch("step_3", voiceScriptForStep(3))
        }
    }

    BackHandler(enabled = currentStep > 1 && !isFinishing) {
        currentStep -= 1
    }

    // Zero-recomposition static GPU ambient wash — silky 90/120fps locked
    val ambientGlowColor = remember { SkyGlowPrimary.copy(alpha = 0.14f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ambientGlowColor, Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.14f),
                        radius = size.width * 0.85f
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.14f),
                    radius = size.width * 0.85f
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            // Minimalist Top Navigation Bar: Back | Expanding 3-Dot Indicator | Mute/Replay
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.CenterStart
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
                    } else {
                        Text(
                            text = "Zoya",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = PearlWhite.copy(alpha = 0.9f),
                                letterSpacing = 0.5.sp
                            )
                        )
                    }
                }

                MinimalStepDots(
                    currentStep = currentStep,
                    onSelectStep = { step ->
                        if (!isFinishing && step < currentStep) currentStep = step
                    }
                )

                IconButton(
                    onClick = {
                        if (!isVoiceEnabled) {
                            isVoiceEnabled = true
                            voiceController.enabled = true
                            voiceController.speak(
                                cacheKeyFor(currentStep, welcomeVariant),
                                voiceScriptForStep(currentStep, welcomeVariant)
                            )
                        } else if (isSpeaking) {
                            isVoiceEnabled = false
                            voiceController.enabled = false
                            voiceController.stop()
                        } else {
                            if (currentStep == 1) {
                                welcomeVariant = (welcomeVariant + 1) % 3
                            }
                            voiceController.speak(
                                cacheKeyFor(currentStep, welcomeVariant),
                                voiceScriptForStep(currentStep, welcomeVariant)
                            )
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(ObsidianSurface.copy(alpha = 0.72f))
                        .border(
                            width = 1.dp,
                            color = if (isSpeaking) EmeraldGlow.copy(alpha = 0.55f) else PearlWhite.copy(alpha = 0.08f),
                            shape = CircleShape
                        )
                        .testTag("onboarding_voice_toggle_button")
                ) {
                    Icon(
                        imageVector = if (isVoiceEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                        contentDescription = if (isVoiceEnabled) "Voice guide active" else "Enable voice guide",
                        tint = when {
                            !isVoiceEnabled -> SilverMuted
                            isSpeaking -> EmeraldGlow
                            else -> PearlWhite
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Clean Compact Zoya Presence Pill (isolated GPU breathing pulse only while speaking)
            MinimalZoyaVoiceHeader(
                isSpeaking = isSpeaking,
                isVoiceEnabled = isVoiceEnabled,
                step = currentStep,
                onReplay = {
                    isVoiceEnabled = true
                    voiceController.enabled = true
                    if (currentStep == 1) {
                        welcomeVariant = (welcomeVariant + 1) % 3
                    }
                    voiceController.speak(
                        cacheKeyFor(currentStep, welcomeVariant),
                        voiceScriptForStep(currentStep, welcomeVariant)
                    )
                }
            )

            Spacer(modifier = Modifier.height(22.dp))

            // Fast, silky 90fps horizontal step transition
            AnimatedContent(
                targetState = currentStep,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    val forward = targetState > initialState
                    (slideInHorizontally(
                        animationSpec = tween(220, easing = FastOutSlowInEasing)
                    ) { if (forward) it / 6 else -it / 6 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(
                            animationSpec = tween(180, easing = FastOutSlowInEasing)
                        ) { if (forward) -it / 6 else it / 6 } + fadeOut(tween(140)))
                },
                label = "cleanOnboardingStep"
            ) { step ->
                when (step) {
                    1 -> OnboardingStep1ApiKey(
                        onNextStep = { currentStep = 2 }
                    )
                    2 -> OnboardingStep2Permissions(
                        onNextStep = { currentStep = 3 }
                    )
                    else -> OnboardingStep3Background(
                        isFinishing = isFinishing,
                        onFinishSetup = {
                            if (isFinishing) return@OnboardingStep3Background
                            isFinishing = true
                            voiceController.stop()
                            ZoyaOnboardingPrefs.markCompleted(context)
                            ZoyaOnboardingPrefs.markPendingBossWelcome(context, true)
                            scope.launch {
                                delay(100L)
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
private fun MinimalStepDots(
    currentStep: Int,
    onSelectStep: (Int) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (step in 1..3) {
            val isActive = step == currentStep
            val isCompleted = step < currentStep
            val dotWidth by animateDpAsState(
                targetValue = if (isActive) 26.dp else 8.dp,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 460f),
                label = "stepDotWidth_$step"
            )
            val dotColor by animateColorAsState(
                targetValue = when {
                    isActive -> SkyGlowLight
                    isCompleted -> EmeraldGlow
                    else -> PearlWhite.copy(alpha = 0.2f)
                },
                animationSpec = tween(200),
                label = "stepDotColor_$step"
            )
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(dotWidth)
                    .clip(CircleShape)
                    .background(dotColor)
                    .clickable { onSelectStep(step) }
                    .testTag("onboarding_step_pill_$step")
            )
        }
    }
}

@Composable
private fun MinimalZoyaVoiceHeader(
    isSpeaking: Boolean,
    isVoiceEnabled: Boolean,
    step: Int,
    onReplay: () -> Unit
) {
    val scale = if (isSpeaking && isVoiceEnabled) {
        val pulse = rememberInfiniteTransition(label = "zoyaGentlePulse")
        pulse.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                animation = tween(650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "avatarScale"
        ).value
    } else {
        1.0f
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(ObsidianSurface.copy(alpha = 0.72f))
            .border(
                width = 1.dp,
                color = if (isSpeaking) SkyGlowLight.copy(alpha = 0.45f) else PearlWhite.copy(alpha = 0.08f),
                shape = RoundedCornerShape(50)
            )
            .clickable(onClick = onReplay)
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp)
            .testTag("onboarding_voice_hero_card"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(id = R.drawable.zoya_brand_logo),
            contentDescription = "Zoya",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(34.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = when {
                !isVoiceEnabled -> "Voice off • Tap to listen"
                isSpeaking -> "Zoya bolche..."
                else -> "Step $step of 3 • Tap to replay"
            },
            style = MaterialTheme.typography.labelMedium.copy(
                color = if (isSpeaking) SkyGlowLight else SilverMuted,
                fontWeight = FontWeight.Medium
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
