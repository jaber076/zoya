package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.overlay.ChargingAnimationState
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ZoyaChargingOverlay(
    state: ChargingAnimationState?,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = state != null,
        enter = fadeIn(tween(240)) + scaleIn(initialScale = 0.94f, animationSpec = tween(260, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(220)) + scaleOut(targetScale = 0.96f, animationSpec = tween(220))
    ) {
        val activeState = state ?: return@AnimatedVisibility
        ChargingOverlayContent(
            state = activeState,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun ChargingOverlayContent(
    state: ChargingAnimationState,
    onDismiss: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "zoyaChargingInfinite")
    val spinAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "chargingSpin"
    )
    val particlePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "chargingParticles"
    )
    val boltPulse by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.10f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 720, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "chargingBoltPulse"
    )

    var targetProgress by remember(state.batteryPercent) { mutableFloatStateOf(0f) }
    LaunchedEffect(state.batteryPercent) {
        targetProgress = (state.batteryPercent / 100f).coerceIn(0.02f, 1f)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing),
        label = "chargingPctSweep"
    )

    val accentPrimary = if (state.isFull) EmeraldGlow else SkyGlowLight
    val accentSecondary = if (state.isFull) AuroraTeal else EmeraldGlow
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep.copy(alpha = 0.90f))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onDismiss
            )
            .padding(24.dp)
            .testTag("zoya_charging_animation_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 380.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(276.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val ringR = size.minDimension * 0.36f

                    // Volumetric aura behind ring
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentSecondary.copy(alpha = 0.34f),
                                accentPrimary.copy(alpha = 0.14f),
                                Color.Transparent
                            ),
                            center = Offset(cx, cy),
                            radius = size.minDimension * 0.52f
                        ),
                        radius = size.minDimension * 0.52f,
                        center = Offset(cx, cy)
                    )

                    // Inward-flowing quantum energy particles
                    for (i in 0 until 16) {
                        val p = (particlePhase + i / 16f) % 1f
                        val angle = (i * 0.88f) + (spinAngle * 0.015f)
                        val dist = ringR * (1.42f - p * 0.44f)
                        val px = cx + cos(angle) * dist
                        val py = cy + sin(angle) * dist
                        val alpha = (sin(p * PI.toFloat()) * 0.82f).coerceIn(0f, 1f)
                        drawCircle(
                            color = (if (i % 2 == 0) accentSecondary else accentPrimary).copy(alpha = alpha),
                            radius = (2.4.dp.toPx() + (1f - p) * 2.0.dp.toPx()),
                            center = Offset(px, py)
                        )
                    }

                    // Outer rotating orbital arcs
                    val outerR = ringR * 1.18f
                    drawArc(
                        color = accentPrimary.copy(alpha = 0.55f),
                        startAngle = spinAngle,
                        sweepAngle = 105f,
                        useCenter = false,
                        topLeft = Offset(cx - outerR, cy - outerR),
                        size = Size(outerR * 2f, outerR * 2f),
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = accentSecondary.copy(alpha = 0.45f),
                        startAngle = spinAngle + 180f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = Offset(cx - outerR, cy - outerR),
                        size = Size(outerR * 2f, outerR * 2f),
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // Inner counter-rotating orbit
                    val innerR = ringR * 0.85f
                    drawArc(
                        color = AuroraTeal.copy(alpha = 0.42f),
                        startAngle = -spinAngle * 1.4f,
                        sweepAngle = 125f,
                        useCenter = false,
                        topLeft = Offset(cx - innerR, cy - innerR),
                        size = Size(innerR * 2f, innerR * 2f),
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // Background track ring
                    drawCircle(
                        color = PearlWhite.copy(alpha = 0.12f),
                        radius = ringR,
                        center = Offset(cx, cy),
                        style = Stroke(width = 9.dp.toPx())
                    )

                    // Luminous battery sweep arc
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(accentPrimary, accentSecondary, AuroraTeal, accentPrimary),
                            center = Offset(cx, cy)
                        ),
                        startAngle = -90f,
                        sweepAngle = animatedProgress * 360f,
                        useCenter = false,
                        topLeft = Offset(cx - ringR, cy - ringR),
                        size = Size(ringR * 2f, ringR * 2f),
                        style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = "Charging",
                        tint = accentSecondary,
                        modifier = Modifier
                            .size(34.dp)
                            .graphicsLayer {
                                scaleX = boltPulse
                                scaleY = boltPulse
                            }
                    )
                    Text(
                        text = "${state.batteryPercent}%",
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-1).sp
                        ),
                        color = PearlWhite
                    )
                    Text(
                        text = when {
                            state.isFull -> "FULL CHARGED"
                            state.isFastCharging -> "FAST CHARGING • ${String.format(Locale.US, "%.1f", state.temperatureC)}°C"
                            else -> "CHARGING • ${String.format(Locale.US, "%.1f", state.temperatureC)}°C"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp
                        ),
                        color = accentSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Zoya's glowing voice reaction capsule
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = ObsidianElevated.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, accentSecondary.copy(alpha = 0.42f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = state.zoyaLine,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium
                        ),
                        color = PearlWhite,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = if (state.isPreview) "Preview Mode • Tap anywhere to close" else "Tap anywhere to dismiss",
                style = MaterialTheme.typography.labelSmall,
                color = SilverMuted.copy(alpha = 0.78f)
            )
        }
    }
}
