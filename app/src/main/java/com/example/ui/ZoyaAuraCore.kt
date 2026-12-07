package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.live.ZoyaState
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val OrbCircuitViolet = Color(0xFFB794F4)
private val OrbCircuitLavender = Color(0xFFD6BCFA)
private val OrbRingTint = Color(0xFF9F7AEA)
private val WaterAbyssTop = Color(0xFF020B18)
private val WaterDeepMid = Color(0xFF06182E)
private val WaterLagoonLow = Color(0xFF071F3A)
private val WaterAbyssBottom = Color(0xFF020813)
private val AquaCausticCyan = Color(0xFF38BDF8)
private val AquaCrystalIce = Color(0xFF7DD3FC)
private val AquaBiolumTeal = Color(0xFF2DD4BF)

/**
 * Precomputed 3D unit-sphere circuit-maze topology + outer gyroscope tick-ring geometry.
 * Stored in flat FloatArrays so 120 FPS drawing allocates zero objects per frame.
 */
internal class CircuitSphereGeometry {
    // Each segment is 6 floats: x1, y1, z1, x2, y2, z2 on unit sphere
    val segments: FloatArray
    val segmentCount: Int

    // Glowing nodes on sphere intersections: 4 floats each (x, y, z, sizeWeight)
    val nodes: FloatArray
    val nodeCount: Int

    // Unit circle points for 3 orbital rings (96 steps -> 96 * 2 floats = cos, sin)
    val ringCos: FloatArray
    val ringSin: FloatArray
    val tickCos: FloatArray
    val tickSin: FloatArray
    val tickLength: FloatArray

    init {
        val latAnglesDeg = floatArrayOf(-68f, -48f, -29f, -10f, 10f, 29f, 48f, 68f)
        val lonSteps = 16
        val subDivs = 3

        val segList = ArrayList<Float>(160 * subDivs * 6)
        val nodeList = ArrayList<Float>(16 * 4)

        fun pushArc(lat1: Float, lon1: Float, lat2: Float, lon2: Float) {
            for (s in 0 until subDivs) {
                val t1 = s.toFloat() / subDivs
                val t2 = (s + 1).toFloat() / subDivs
                val la1 = lat1 + (lat2 - lat1) * t1
                val lo1 = lon1 + (lon2 - lon1) * t1
                val la2 = lat1 + (lat2 - lat1) * t2
                val lo2 = lon1 + (lon2 - lon1) * t2

                val cla1 = cos(la1)
                val cla2 = cos(la2)

                segList.add(cla1 * cos(lo1))
                segList.add(sin(la1))
                segList.add(cla1 * sin(lo1))

                segList.add(cla2 * cos(lo2))
                segList.add(sin(la2))
                segList.add(cla2 * sin(lo2))
            }
        }

        // Deterministic maze-like spherical circuit pattern matching the reference visual
        for (i in latAnglesDeg.indices) {
            val latRad = latAnglesDeg[i] * (PI.toFloat() / 180f)
            for (j in 0 until lonSteps) {
                val lon1 = j * (2f * PI.toFloat() / lonSteps)
                val lon2 = (j + 1) * (2f * PI.toFloat() / lonSteps)
                val hashH = ((i * 31 + j * 17 + i * j * 7) and 0x7FFFFFFF) % 10
                if (hashH < 6) {
                    pushArc(latRad, lon1, latRad, lon2)
                }

                if (i < latAnglesDeg.lastIndex) {
                    val nextLatRad = latAnglesDeg[i + 1] * (PI.toFloat() / 180f)
                    val hashV = ((i * 19 + j * 29 + 13) and 0x7FFFFFFF) % 10
                    if (hashV < 6) {
                        pushArc(latRad, lon1, nextLatRad, lon1)
                    }
                }
            }
        }

        // Add subtle polar cap connectors for cohesive sphere silhouette
        val topLat = latAnglesDeg.last() * (PI.toFloat() / 180f)
        val botLat = latAnglesDeg.first() * (PI.toFloat() / 180f)
        for (j in 0 until lonSteps step 2) {
            val lon1 = j * (2f * PI.toFloat() / lonSteps)
            val lon2 = (j + 1) * (2f * PI.toFloat() / lonSteps)
            pushArc(topLat, lon1, topLat, lon2)
            pushArc(botLat, lon1, botLat, lon2)
        }

        // Select crisp junction nodes across front & back of sphere
        val nodeCoords = arrayOf(
            intArrayOf(2, 2, 1),
            intArrayOf(5, 5, 2),
            intArrayOf(3, 8, 1),
            intArrayOf(6, 11, 1),
            intArrayOf(1, 13, 2),
            intArrayOf(4, 15, 1),
            intArrayOf(2, 6, 1),
            intArrayOf(5, 10, 1),
            intArrayOf(0, 4, 1),
            intArrayOf(7, 1, 1),
            intArrayOf(3, 3, 2),
            intArrayOf(4, 12, 1)
        )
        for (nc in nodeCoords) {
            val latRad = latAnglesDeg[nc[0]] * (PI.toFloat() / 180f)
            val lonRad = nc[1] * (2f * PI.toFloat() / lonSteps)
            val cl = cos(latRad)
            nodeList.add(cl * cos(lonRad))
            nodeList.add(sin(latRad))
            nodeList.add(cl * sin(lonRad))
            nodeList.add(nc[2].toFloat())
        }

        segments = segList.toFloatArray()
        segmentCount = segList.size / 6
        nodes = nodeList.toFloatArray()
        nodeCount = nodeList.size / 4

        val ringSteps = 64
        ringCos = FloatArray(ringSteps + 1)
        ringSin = FloatArray(ringSteps + 1)
        for (k in 0..ringSteps) {
            val a = k * (2f * PI.toFloat() / ringSteps)
            ringCos[k] = cos(a)
            ringSin[k] = sin(a)
        }

        val ticks = 36
        tickCos = FloatArray(ticks)
        tickSin = FloatArray(ticks)
        tickLength = FloatArray(ticks)
        for (t in 0 until ticks) {
            val a = t * (2f * PI.toFloat() / ticks)
            tickCos[t] = cos(a)
            tickSin[t] = sin(a)
            tickLength[t] = if (t % 3 == 0) 0.055f else 0.028f
        }
    }
}

@Composable
fun ObsidianAuroraBackdrop(
    state: ZoyaState,
    modifier: Modifier = Modifier
) {
    val accentColor = animateColorAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> AquaCausticCyan
            ZoyaState.LISTENING -> AquaCrystalIce
            ZoyaState.THINKING -> AmberWarm
            ZoyaState.SPEAKING -> EmeraldGlow
        },
        animationSpec = tween(700),
        label = "backdropAccent"
    )
    val secondaryColor = animateColorAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> AquaBiolumTeal
            ZoyaState.LISTENING -> SkyGlowPrimary
            ZoyaState.THINKING -> RoseSilk
            ZoyaState.SPEAKING -> AquaCausticCyan
        },
        animationSpec = tween(700),
        label = "backdropSecondary"
    )
    val tertiaryColor = animateColorAsState(
        targetValue = when (state) {
            ZoyaState.IDLE -> SkyGlowLight
            ZoyaState.LISTENING -> AquaBiolumTeal
            ZoyaState.THINKING -> AuroraViolet
            ZoyaState.SPEAKING -> SkyGlowLight
        },
        animationSpec = tween(700),
        label = "backdropTertiary"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "liquidWaterDrift")
    val driftState: State<Float> = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(14000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "driftPhase"
    )
    val rippleCycleState: State<Float> = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "waterRippleCycle"
    )

    val bgGradient = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to WaterAbyssTop,
                0.32f to WaterDeepMid,
                0.68f to WaterLagoonLow,
                1.0f to WaterAbyssBottom
            )
        )
    }

    // Reusable Path & deterministic micro-droplet seeds for zero-allocation 120 FPS water rendering
    val wavePath = remember { Path() }
    val crestPath = remember { Path() }
    val dropletSeeds = remember {
        // 14 rising micro-bubbles: xRatio, speedFactor, phaseOffset, radiusDp
        floatArrayOf(
            0.12f, 0.7f, 0.10f, 2.2f,
            0.22f, 1.1f, 0.45f, 1.6f,
            0.31f, 0.8f, 0.78f, 2.8f,
            0.44f, 1.2f, 0.22f, 1.5f,
            0.55f, 0.9f, 0.64f, 2.4f,
            0.67f, 1.0f, 0.33f, 1.8f,
            0.76f, 0.75f, 0.85f, 2.6f,
            0.88f, 1.15f, 0.51f, 1.9f,
            0.18f, 0.85f, 0.92f, 2.1f,
            0.61f, 0.95f, 0.14f, 3.0f,
            0.83f, 0.70f, 0.39f, 1.7f,
            0.37f, 1.05f, 0.58f, 2.0f
        )
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val drift = driftState.value
        val rippleProgress = rippleCycleState.value
        val accent = accentColor.value
        val secondary = secondaryColor.value
        val tertiary = tertiaryColor.value

        // 1. Deep Abyssal Liquid-Water Vertical Backdrop
        drawRect(brush = bgGradient)

        // 2. Top Surface Water Caustic Refraction Plume
        val topGlowCenter = Offset(
            x = size.width * (0.50f + 0.15f * cos(drift)),
            y = size.height * (0.14f + 0.03f * sin(drift))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    accent.copy(alpha = 0.26f),
                    secondary.copy(alpha = 0.10f),
                    Color.Transparent
                ),
                center = topGlowCenter,
                radius = size.maxDimension * 0.58f
            ),
            center = topGlowCenter,
            radius = size.maxDimension * 0.58f
        )

        // 3. Mid-Water Bioluminescent Lagoon Glow behind the Orb
        val orbPoolCenter = Offset(size.width * 0.5f, size.height * 0.34f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    tertiary.copy(alpha = 0.18f),
                    accent.copy(alpha = 0.07f),
                    Color.Transparent
                ),
                center = orbPoolCenter,
                radius = size.width * 0.68f
            ),
            center = orbPoolCenter,
            radius = size.width * 0.68f
        )

        // 4. Concentric Expanding Water Surface Ripples framing the Centerpiece Orb
        for (ringIdx in 0 until 4) {
            val phase = (rippleProgress + ringIdx * 0.25f) % 1f
            val ringRadius = size.width * (0.20f + phase * 0.62f)
            val fade = (1f - phase) * (1f - phase)
            drawCircle(
                color = tertiary.copy(alpha = (0.11f * fade).coerceIn(0f, 0.12f)),
                radius = ringRadius,
                center = orbPoolCenter,
                style = Stroke(width = (1.4f - phase * 0.6f).dp.toPx())
            )
        }

        // 5. Three Layered Undulating Liquid-Water Waves (Zero allocation Path reuse)
        val waveConfigs = 3
        for (w in 0 until waveConfigs) {
            val baseYRatio = when (w) {
                0 -> 0.46f
                1 -> 0.64f
                else -> 0.81f
            }
            val ampPx = size.height * when (w) {
                0 -> 0.018f
                1 -> 0.022f
                else -> 0.016f
            }
            val freq = when (w) {
                0 -> 1.8f
                1 -> 2.3f
                else -> 2.7f
            }
            val phaseShift = drift * (if (w == 1) -1.2f else 1f) + w * 1.4f
            val waveTint = when (w) {
                0 -> accent
                1 -> secondary
                else -> tertiary
            }

            wavePath.reset()
            crestPath.reset()

            val steps = 28
            val stepWidth = size.width / steps
            for (s in 0..steps) {
                val x = s * stepWidth
                val normX = s.toFloat() / steps
                val angle1 = normX * freq * (2f * PI.toFloat()) + phaseShift
                val angle2 = normX * (freq * 1.6f) * (2f * PI.toFloat()) - phaseShift * 0.7f
                val y = size.height * baseYRatio +
                    sin(angle1) * ampPx +
                    cos(angle2) * (ampPx * 0.42f)
                if (s == 0) {
                    wavePath.moveTo(x, y)
                    crestPath.moveTo(x, y)
                } else {
                    wavePath.lineTo(x, y)
                    crestPath.lineTo(x, y)
                }
            }
            wavePath.lineTo(size.width, size.height)
            wavePath.lineTo(0f, size.height)
            wavePath.close()

            drawPath(
                path = wavePath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        waveTint.copy(alpha = 0.075f - w * 0.012f),
                        Color.Transparent
                    ),
                    startY = size.height * (baseYRatio - 0.03f),
                    endY = size.height
                )
            )
            drawPath(
                path = crestPath,
                color = PearlWhite.copy(alpha = 0.085f - w * 0.015f),
                style = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // 6. Rising Luminous Micro-Water Droplets / Oxygen Bubbles
        var bIdx = 0
        while (bIdx < dropletSeeds.size) {
            val xRatio = dropletSeeds[bIdx]
            val speed = dropletSeeds[bIdx + 1]
            val offset = dropletSeeds[bIdx + 2]
            val radiusDp = dropletSeeds[bIdx + 3]
            bIdx += 4

            val cycle = ((rippleProgress * speed) + offset) % 1f
            val yPos = size.height * (0.94f - cycle * 0.82f)
            val xWobble = sin(drift * speed + offset * 6.28f) * 10.dp.toPx()
            val xPos = size.width * xRatio + xWobble
            val bubbleAlpha = sin(cycle * PI.toFloat()).coerceIn(0f, 1f) * 0.24f
            val rPx = radiusDp.dp.toPx()

            // Outer water bubble rim
            drawCircle(
                color = tertiary.copy(alpha = bubbleAlpha),
                radius = rPx,
                center = Offset(xPos, yPos)
            )
            // Specular droplet glint
            drawCircle(
                color = PearlWhite.copy(alpha = bubbleAlpha * 1.35f),
                radius = rPx * 0.42f,
                center = Offset(xPos - rPx * 0.28f, yPos - rPx * 0.28f)
            )
        }

        // 7. Bottom Liquid Dock Reflection Glow
        val bottomGlowCenter = Offset(
            x = size.width * (0.52f + 0.12f * sin(drift)),
            y = size.height * (0.89f + 0.02f * cos(drift))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    secondary.copy(alpha = 0.22f),
                    accent.copy(alpha = 0.06f),
                    Color.Transparent
                ),
                center = bottomGlowCenter,
                radius = size.maxDimension * 0.48f
            ),
            center = bottomGlowCenter,
            radius = size.maxDimension * 0.48f
        )
    }
}

@Composable
fun ZoyaAuraCore(
    state: ZoyaState,
    audioLevel: Float = 0f,
    isPaused: Boolean = false,
    audioLevelProvider: () -> Float = { audioLevel },
    modifier: Modifier = Modifier
) {
    val geometry = remember { CircuitSphereGeometry() }

    val lineAccentState = animateColorAsState(
        targetValue = when {
            isPaused -> Color(0xFF94A3B8)
            state == ZoyaState.IDLE -> OrbCircuitViolet
            state == ZoyaState.LISTENING -> OrbCircuitLavender
            state == ZoyaState.THINKING -> Color(0xFFFDE68A)
            else -> Color(0xFFA5F3FC)
        },
        animationSpec = tween(420),
        label = "orbCircuitAccent"
    )
    val haloTintState = animateColorAsState(
        targetValue = when {
            isPaused -> Color(0xFF6366F1)
            state == ZoyaState.IDLE -> OrbRingTint
            state == ZoyaState.LISTENING -> SkyGlowLight
            state == ZoyaState.THINKING -> AmberWarm
            else -> EmeraldGlow
        },
        animationSpec = tween(420),
        label = "orbHaloTint"
    )
    val secondaryPlasmaState = animateColorAsState(
        targetValue = when {
            isPaused -> Color(0xFF4F46E5)
            state == ZoyaState.IDLE -> SkyGlowPrimary
            state == ZoyaState.LISTENING -> Color(0xFF22D3EE)
            state == ZoyaState.THINKING -> RoseSilk
            else -> AuroraTeal
        },
        animationSpec = tween(420),
        label = "orbSecondaryPlasma"
    )

    val scaleAnim = remember { Animatable(1f) }
    LaunchedEffect(state, isPaused) {
        val targetScale = when {
            isPaused -> 0.91f
            state == ZoyaState.IDLE -> 0.98f
            state == ZoyaState.LISTENING -> 1.03f
            state == ZoyaState.THINKING -> 1.02f
            else -> 1.07f
        }
        scaleAnim.animateTo(
            targetValue = targetScale,
            animationSpec = spring(dampingRatio = 0.68f, stiffness = 220f)
        )
    }

    val baseSpeed by animateFloatAsState(
        targetValue = when {
            isPaused -> 0.16f
            state == ZoyaState.IDLE -> 0.45f
            state == ZoyaState.LISTENING -> 0.92f
            state == ZoyaState.THINKING -> 1.75f
            else -> 1.32f
        },
        animationSpec = tween(220),
        label = "orbBaseSpeed"
    )

    val latestState by rememberUpdatedState(state)
    val latestPaused by rememberUpdatedState(isPaused)
    val latestBaseSpeed by rememberUpdatedState(baseSpeed)
    val latestAudioProvider by rememberUpdatedState(audioLevelProvider)

    // Frame-synced delta-time accumulators: true 60/90/120Hz with zero Compose recompositions
    val phaseState = remember { mutableFloatStateOf(0f) }
    val pulseState = remember { mutableFloatStateOf(0f) }
    val rippleState = remember { mutableFloatStateOf(0f) }
    val smoothAudioState = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val pausedNow = latestPaused
                    val rawLevel = if (pausedNow) 0f else latestAudioProvider().coerceIn(0f, 1f)
                    val audioBlend = (dt * 16f).coerceIn(0f, 1f)
                    val smoothed = smoothAudioState.floatValue + (rawLevel - smoothAudioState.floatValue) * audioBlend
                    smoothAudioState.floatValue = smoothed

                    val dynamicSpeed = latestBaseSpeed + when {
                        pausedNow -> 0f
                        latestState == ZoyaState.LISTENING -> smoothed * 1.15f
                        latestState == ZoyaState.SPEAKING -> smoothed * 0.95f
                        else -> 0f
                    }
                    phaseState.floatValue = (phaseState.floatValue + dt * dynamicSpeed) % (200f * PI.toFloat())
                    pulseState.floatValue = (pulseState.floatValue + dt * 2.5f) % (2f * PI.toFloat())
                    val rippleRate = if (pausedNow) 0.25f else (0.65f + smoothed * 0.85f)
                    rippleState.floatValue = (rippleState.floatValue + dt * rippleRate) % 1f
                }
                lastNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier.size(204.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val yaw = phaseState.floatValue
            val pulse = pulseState.floatValue
            val ripplePhase = rippleState.floatValue
            val smoothLevel = smoothAudioState.floatValue
            val lineColor = lineAccentState.value
            val haloColor = haloTintState.value
            val plasmaSecondary = secondaryPlasmaState.value
            val currentScale = scaleAnim.value
            val isActiveVoice = !isPaused && (state == ZoyaState.LISTENING || state == ZoyaState.SPEAKING)
            val voiceBoost = if (isActiveVoice) smoothLevel * 0.13f else 0f

            val breathing = 1f + voiceBoost + when {
                isPaused -> 0.012f * sin(pulse * 0.6f)
                state == ZoyaState.SPEAKING -> 0.028f * sin(pulse * 2.2f)
                state == ZoyaState.LISTENING -> 0.018f * sin(pulse * 1.5f)
                else -> 0.011f * sin(pulse)
            }
            val sphereRadius = size.minDimension * 0.33f * currentScale * breathing

            // 1. Volumetric outer aurora halo (expands dynamically with voice amplitude)
            val haloRadius = sphereRadius * (1.56f + smoothLevel * 0.26f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        haloColor.copy(alpha = (if (isPaused) 0.14f else 0.26f + smoothLevel * 0.26f).coerceAtMost(0.56f)),
                        plasmaSecondary.copy(alpha = (if (isPaused) 0.06f else 0.12f + smoothLevel * 0.14f).coerceAtMost(0.28f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = haloRadius
                ),
                center = center,
                radius = haloRadius
            )

            // 2. Swirling dual-polar volumetric plasma wisps inside the core
            val wispOrbit = sphereRadius * (0.28f + smoothLevel * 0.10f)
            val wisp1Center = Offset(
                x = center.x + cos(yaw * 1.4f) * wispOrbit,
                y = center.y + sin(yaw * 1.4f) * wispOrbit * 0.85f
            )
            val wisp2Center = Offset(
                x = center.x - cos(yaw * 1.15f + 1.2f) * wispOrbit,
                y = center.y + sin(yaw * 1.15f + 1.2f) * wispOrbit * 0.9f
            )
            val wispRadius = sphereRadius * (0.86f + smoothLevel * 0.16f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        haloColor.copy(alpha = if (isPaused) 0.12f else (0.28f + smoothLevel * 0.22f).coerceAtMost(0.52f)),
                        Color.Transparent
                    ),
                    center = wisp1Center,
                    radius = wispRadius
                ),
                center = wisp1Center,
                radius = wispRadius
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        plasmaSecondary.copy(alpha = if (isPaused) 0.10f else (0.24f + smoothLevel * 0.22f).coerceAtMost(0.48f)),
                        Color.Transparent
                    ),
                    center = wisp2Center,
                    radius = wispRadius * 0.92f
                ),
                center = wisp2Center,
                radius = wispRadius * 0.92f
            )

            // 3. Dynamic voice-reactive acoustic ripple waves
            if (isActiveVoice || (!isPaused && state == ZoyaState.THINKING)) {
                val rippleCount = if (isActiveVoice) 2 else 1
                val waveEnergy = if (state == ZoyaState.THINKING) 0.55f else (0.35f + smoothLevel * 0.65f)
                for (w in 0 until rippleCount) {
                    val progress = (ripplePhase + w * 0.5f) % 1f
                    val r = sphereRadius * (1.06f + progress * (0.46f + smoothLevel * 0.18f))
                    val alpha = ((1f - progress) * (1f - progress) * 0.45f * waveEnergy).coerceIn(0f, 0.48f)
                    if (alpha > 0.01f) {
                        drawCircle(
                            color = (if (w == 0) haloColor else plasmaSecondary).copy(alpha = alpha),
                            radius = r,
                            center = center,
                            style = Stroke(width = (1.6.dp.toPx() * (1f - progress * 0.5f)))
                        )
                    }
                }
            }

            // Precompute trig for sphere rotation (Y-axis spin + dynamic axial wobble)
            val tiltX = 0.28f + 0.05f * sin(pulse * 0.5f)
            val cosTilt = cos(tiltX)
            val sinTilt = sin(tiltX)
            val cosYaw = cos(yaw)
            val sinYaw = sin(yaw)

            val segs = geometry.segments
            val frontStroke = (1.65.dp.toPx() + smoothLevel * 0.45.dp.toPx())
            val glowStroke = frontStroke * 2.5f
            val backStroke = 0.95.dp.toPx()

            // Pass 1: Back-hemisphere circuit traces (depth layer)
            var idx = 0
            while (idx < geometry.segmentCount * 6) {
                val x1 = segs[idx]
                val y1 = segs[idx + 1]
                val z1 = segs[idx + 2]
                val x2 = segs[idx + 3]
                val y2 = segs[idx + 4]
                val z2 = segs[idx + 5]
                idx += 6

                val rx1 = x1 * cosYaw + z1 * sinYaw
                val rz1 = -x1 * sinYaw + z1 * cosYaw
                val rx2 = x2 * cosYaw + z2 * sinYaw
                val rz2 = -x2 * sinYaw + z2 * cosYaw

                val ty1 = y1 * cosTilt - rz1 * sinTilt
                val tz1 = y1 * sinTilt + rz1 * cosTilt
                val ty2 = y2 * cosTilt - rz2 * sinTilt
                val tz2 = y2 * sinTilt + rz2 * cosTilt

                val avgZ = (tz1 + tz2) * 0.5f
                if (avgZ < 0f) {
                    val alpha = (0.10f + (avgZ + 1f) * 0.14f).coerceIn(0.08f, 0.24f) * (if (isPaused) 0.65f else 1f)
                    drawLine(
                        color = lineColor.copy(alpha = alpha),
                        start = Offset(center.x + rx1 * sphereRadius, center.y - ty1 * sphereRadius),
                        end = Offset(center.x + rx2 * sphereRadius, center.y - ty2 * sphereRadius),
                        strokeWidth = backStroke,
                        cap = StrokeCap.Round
                    )
                }
            }

            // Pass 2: Front-hemisphere luminous circuit traces with subtle voice bloom
            idx = 0
            while (idx < geometry.segmentCount * 6) {
                val x1 = segs[idx]
                val y1 = segs[idx + 1]
                val z1 = segs[idx + 2]
                val x2 = segs[idx + 3]
                val y2 = segs[idx + 4]
                val z2 = segs[idx + 5]
                idx += 6

                val rx1 = x1 * cosYaw + z1 * sinYaw
                val rz1 = -x1 * sinYaw + z1 * cosYaw
                val rx2 = x2 * cosYaw + z2 * sinYaw
                val rz2 = -x2 * sinYaw + z2 * cosYaw

                val ty1 = y1 * cosTilt - rz1 * sinTilt
                val tz1 = y1 * sinTilt + rz1 * cosTilt
                val ty2 = y2 * cosTilt - rz2 * sinTilt
                val tz2 = y2 * sinTilt + rz2 * cosTilt

                val avgZ = (tz1 + tz2) * 0.5f
                if (avgZ >= 0f) {
                    val startPt = Offset(center.x + rx1 * sphereRadius, center.y - ty1 * sphereRadius)
                    val endPt = Offset(center.x + rx2 * sphereRadius, center.y - ty2 * sphereRadius)
                    val alpha = (0.38f + avgZ * 0.58f).coerceIn(0.36f, 0.96f) * (if (isPaused) 0.68f else 1f)

                    if (!isPaused && avgZ > 0.35f && (smoothLevel > 0.08f || state == ZoyaState.SPEAKING)) {
                        drawLine(
                            color = haloColor.copy(alpha = (0.14f + smoothLevel * 0.22f) * avgZ),
                            start = startPt,
                            end = endPt,
                            strokeWidth = glowStroke,
                            cap = StrokeCap.Round
                        )
                    }
                    drawLine(
                        color = lineColor.copy(alpha = alpha),
                        start = startPt,
                        end = endPt,
                        strokeWidth = frontStroke,
                        cap = StrokeCap.Round
                    )
                }
            }

            // Pass 3: Glowing quantum junction nodes
            val nodes = geometry.nodes
            var nIdx = 0
            while (nIdx < geometry.nodeCount * 4) {
                val nx = nodes[nIdx]
                val ny = nodes[nIdx + 1]
                val nz = nodes[nIdx + 2]
                val weight = nodes[nIdx + 3]
                nIdx += 4

                val rx = nx * cosYaw + nz * sinYaw
                val rz = -nx * sinYaw + nz * cosYaw
                val ty = ny * cosTilt - rz * sinTilt
                val tz = ny * sinTilt + rz * cosTilt

                if (tz > -0.15f) {
                    val screenPos = Offset(center.x + rx * sphereRadius, center.y - ty * sphereRadius)
                    val depthAlpha = ((tz + 0.15f) / 1.15f).coerceIn(0.15f, 1f) * (if (isPaused) 0.65f else 1f)
                    val twinkle = 0.78f + 0.22f * sin(pulse + nIdx)

                    if (weight > 1.5f) {
                        drawCircle(
                            color = haloColor.copy(alpha = (0.28f + smoothLevel * 0.18f) * depthAlpha * twinkle),
                            radius = (7.8f + smoothLevel * 2.5f).dp.toPx(),
                            center = screenPos
                        )
                        drawCircle(
                            color = PearlWhite.copy(alpha = 0.97f * depthAlpha),
                            radius = 3.1.dp.toPx(),
                            center = screenPos
                        )
                    } else {
                        drawCircle(
                            color = PearlWhite.copy(alpha = 0.86f * depthAlpha * twinkle),
                            radius = 1.9.dp.toPx(),
                            center = screenPos
                        )
                    }
                }
            }

            // Pass 4: 3 tilted precision astro-gyroscope orbital rings + orbiting energy comets
            val ringStroke = 1.0.dp.toPx()
            val tickStroke = 0.85.dp.toPx()
            val ringCount = 3
            for (rIndex in 0 until ringCount) {
                val ringRadius = sphereRadius * when (rIndex) {
                    0 -> 1.17f
                    1 -> 1.25f
                    else -> 1.33f
                }
                val tiltA = when (rIndex) {
                    0 -> 0.98f
                    1 -> -0.82f
                    else -> 1.18f
                }
                val tiltB = when (rIndex) {
                    0 -> 0.42f
                    1 -> -0.58f
                    else -> 0.14f
                }
                val ringSpin = yaw * when (rIndex) {
                    0 -> 0.58f
                    1 -> -0.48f
                    else -> 0.36f
                }

                val cSpin = cos(ringSpin)
                val sSpin = sin(ringSpin)
                val cA = cos(tiltA)
                val sA = sin(tiltA)
                val cB = cos(tiltB)
                val sB = sin(tiltB)

                val rCos = geometry.ringCos
                val rSin = geometry.ringSin
                val steps = rCos.size - 1
                val baseRingColor = when (rIndex) {
                    0 -> lineColor
                    1 -> haloColor
                    else -> plasmaSecondary
                }

                var prevX = 0f
                var prevY = 0f
                for (k in 0..steps) {
                    val lx = rCos[k] * cSpin - rSin[k] * sSpin
                    val ly = rCos[k] * sSpin + rSin[k] * cSpin
                    val yA = ly * cA
                    val zA = ly * sA
                    val fx = lx * cB - yA * sB
                    val fy = lx * sB + yA * cB

                    val sx = center.x + fx * ringRadius
                    val sy = center.y - fy * ringRadius
                    if (k > 0) {
                        val depthAlpha = (0.24f + ((zA + 1f) * 0.5f) * 0.36f).coerceIn(0.18f, 0.62f) *
                            (if (isPaused) 0.6f else 1f)
                        drawLine(
                            color = baseRingColor.copy(alpha = depthAlpha),
                            start = Offset(prevX, prevY),
                            end = Offset(sx, sy),
                            strokeWidth = ringStroke
                        )
                    }
                    prevX = sx
                    prevY = sy
                }

                // Radial precision tick marks along each tilted ring
                val tCos = geometry.tickCos
                val tSin = geometry.tickSin
                val tLen = geometry.tickLength
                for (t in tCos.indices) {
                    val lx = tCos[t] * cSpin - tSin[t] * sSpin
                    val ly = tCos[t] * sSpin + tSin[t] * cSpin
                    val yA = ly * cA
                    val zA = ly * sA
                    val fx = lx * cB - yA * sB
                    val fy = lx * sB + yA * cB

                    val innerScale = 1f - tLen[t]
                    val sx1 = center.x + fx * ringRadius
                    val sy1 = center.y - fy * ringRadius
                    val sx2 = center.x + fx * (ringRadius * innerScale)
                    val sy2 = center.y - fy * (ringRadius * innerScale)

                    val tickAlpha = (0.22f + ((zA + 1f) * 0.5f) * 0.42f).coerceIn(0.18f, 0.64f) *
                        (if (isPaused) 0.55f else 1f)
                    drawLine(
                        color = PearlWhite.copy(alpha = tickAlpha),
                        start = Offset(sx1, sy1),
                        end = Offset(sx2, sy2),
                        strokeWidth = tickStroke,
                        cap = StrokeCap.Round
                    )
                }

                // Orbiting luminous energy comet riding each tilted ring
                if (!isPaused) {
                    val cometAngle = yaw * (1.35f + rIndex * 0.35f) * (if (rIndex == 1) -1f else 1f) + rIndex * 2.1f
                    for (tail in 0..3) {
                        val a = cometAngle - tail * 0.085f * (if (rIndex == 1) -1f else 1f)
                        val lx = cos(a)
                        val ly = sin(a)
                        val yA = ly * cA
                        val zA = ly * sA
                        val fx = lx * cB - yA * sB
                        val fy = lx * sB + yA * cB
                        val cxPos = Offset(center.x + fx * ringRadius, center.y - fy * ringRadius)
                        val tailFade = (1f - tail * 0.24f).coerceAtLeast(0.15f)
                        val depthFactor = (0.45f + ((zA + 1f) * 0.5f) * 0.55f)
                        if (tail == 0) {
                            drawCircle(
                                color = baseRingColor.copy(alpha = 0.42f * depthFactor),
                                radius = (5.2f + smoothLevel * 2.0f).dp.toPx(),
                                center = cxPos
                            )
                            drawCircle(
                                color = PearlWhite.copy(alpha = 0.96f * depthFactor),
                                radius = 2.1.dp.toPx(),
                                center = cxPos
                            )
                        } else {
                            drawCircle(
                                color = baseRingColor.copy(alpha = 0.55f * tailFade * depthFactor),
                                radius = (1.6f * tailFade).dp.toPx(),
                                center = cxPos
                            )
                        }
                    }
                }
            }
        }
    }
}
