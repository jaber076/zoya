package com.example.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.overlay.ChargingAnimationState
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary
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
        enter = fadeIn(tween(240)) + scaleIn(
            initialScale = 0.92f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        ),
        exit = fadeOut(tween(200)) + scaleOut(
            targetScale = 0.95f,
            animationSpec = tween(200, easing = FastOutSlowInEasing)
        )
    ) {
        val activeState = state ?: return@AnimatedVisibility
        ChargingOverlayContent(
            state = activeState,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun rememberChamferedShape(cutDp: Dp): Shape {
    val cutPx = with(LocalDensity.current) { cutDp.toPx() }
    return remember(cutPx) {
        GenericShape { size, _ ->
            val c = cutPx.coerceAtMost(minOf(size.width, size.height) * 0.35f)
            moveTo(c, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, size.height - c)
            lineTo(size.width - c, size.height)
            lineTo(0f, size.height)
            lineTo(0f, c)
            close()
        }
    }
}

@Composable
private fun ChargingOverlayContent(
    state: ChargingAnimationState,
    onDismiss: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "zoyaGamingChargingInfinite")
    val spinAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "reactorSpin"
    )
    val scannerAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "reactorScanner"
    )
    val particlePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "reactorParticles"
    )
    val pulseGlow by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "reactorPulse"
    )

    var targetProgress by remember(state.batteryPercent) { mutableFloatStateOf(0f) }
    LaunchedEffect(state.batteryPercent) {
        targetProgress = (state.batteryPercent / 100f).coerceIn(0.02f, 1f)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        label = "batterySweep"
    )

    val accentPrimary = if (state.isFull) EmeraldGlow else SkyGlowPrimary
    val accentSecondary = if (state.isFull) AuroraTeal else EmeraldGlow
    val accentHighlight = if (state.isFull) ChampagneGold else SkyGlowLight
    val interactionSource = remember { MutableInteractionSource() }
    val hudPlateShape = rememberChamferedShape(14.dp)
    val chipShape = rememberChamferedShape(8.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        ObsidianSurface.copy(alpha = 0.96f),
                        ObsidianDeep.copy(alpha = 0.95f)
                    )
                )
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onDismiss
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 18.dp)
            .testTag("zoya_charging_animation_overlay"),
        contentAlignment = Alignment.Center
    ) {
        // Subtle cyber tactical background grid + HUD corner reticles
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gridStep = 34.dp.toPx()
            val gridColor = accentHighlight.copy(alpha = 0.04f)
            var x = gridStep
            while (x < size.width) {
                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                x += gridStep
            }
            var y = gridStep
            while (y < size.height) {
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                y += gridStep
            }

            // Corner tactical brackets
            val m = 8.dp.toPx()
            val len = 24.dp.toPx()
            val stroke = 2.dp.toPx()
            val bracketColor = accentSecondary.copy(alpha = 0.50f)
            // Top-Left
            drawLine(bracketColor, Offset(m, m), Offset(m + len, m), stroke)
            drawLine(bracketColor, Offset(m, m), Offset(m, m + len), stroke)
            // Top-Right
            drawLine(bracketColor, Offset(size.width - m, m), Offset(size.width - m - len, m), stroke)
            drawLine(bracketColor, Offset(size.width - m, m), Offset(size.width - m, m + len), stroke)
            // Bottom-Left
            drawLine(bracketColor, Offset(m, size.height - m), Offset(m + len, size.height - m), stroke)
            drawLine(bracketColor, Offset(m, size.height - m), Offset(m, size.height - m - len), stroke)
            // Bottom-Right
            drawLine(bracketColor, Offset(size.width - m, size.height - m), Offset(size.width - m - len, size.height - m), stroke)
            drawLine(bracketColor, Offset(size.width - m, size.height - m), Offset(size.width - m, size.height - m - len), stroke)
        }

        Column(
            modifier = Modifier.widthIn(max = 390.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Top Gaming Header Pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accentSecondary)
                )
                Text(
                    text = if (state.isFull) "ZOYA HYPERCORE // MAX OUTPUT" else "ZOYA HYPERCORE // TURBO LINK",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    ),
                    color = accentHighlight.copy(alpha = 0.90f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Multi-layered Gaming Reactor Turbine Core
            Box(
                modifier = Modifier.size(292.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val ringR = size.minDimension * 0.34f

                    // 1. Deep reactor bloom halo
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentSecondary.copy(alpha = 0.30f),
                                accentPrimary.copy(alpha = 0.14f),
                                Color.Transparent
                            ),
                            center = Offset(cx, cy),
                            radius = size.minDimension * 0.52f * pulseGlow
                        ),
                        radius = size.minDimension * 0.52f * pulseGlow,
                        center = Offset(cx, cy)
                    )

                    // 2. Rotating radar scanner sweep wedge inside core
                    rotate(degrees = scannerAngle, pivot = Offset(cx, cy)) {
                        drawCircle(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.72f to Color.Transparent,
                                0.94f to accentSecondary.copy(alpha = 0.14f),
                                1.0f to accentHighlight.copy(alpha = 0.28f),
                                center = Offset(cx, cy)
                            ),
                            radius = ringR * 0.88f,
                            center = Offset(cx, cy)
                        )
                    }

                    // 3. Outer segmented precision tachometer ticks (40 laser ticks)
                    val totalTicks = 40
                    val litTicks = (animatedProgress * totalTicks).toInt()
                    val tickInnerR = ringR * 1.15f
                    for (t in 0 until totalTicks) {
                        val deg = -90f + (t * (360f / totalTicks))
                        val rad = deg * (PI / 180.0).toFloat()
                        val isMajor = t % 5 == 0
                        val tickLen = if (isMajor) 9.dp.toPx() else 5.dp.toPx()
                        val rOut = tickInnerR + tickLen
                        val x1 = cx + cos(rad) * tickInnerR
                        val y1 = cy + sin(rad) * tickInnerR
                        val x2 = cx + cos(rad) * rOut
                        val y2 = cy + sin(rad) * rOut
                        val isLit = t <= litTicks
                        val tickColor = if (isLit) {
                            (if (state.isFull && isMajor) accentHighlight else accentSecondary).copy(alpha = 0.92f)
                        } else {
                            PearlWhite.copy(alpha = 0.14f)
                        }
                        drawLine(
                            color = tickColor,
                            start = Offset(x1, y1),
                            end = Offset(x2, y2),
                            strokeWidth = if (isMajor) 2.2.dp.toPx() else 1.4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // 4. Outer counter-rotating armor shroud arcs
                    val armorR = ringR * 1.32f
                    val armorStroke = 2.4.dp.toPx()
                    for (seg in 0 until 4) {
                        drawArc(
                            color = accentHighlight.copy(alpha = if (seg % 2 == 0) 0.62f else 0.30f),
                            startAngle = spinAngle + seg * 90f,
                            sweepAngle = 46f,
                            useCenter = false,
                            topLeft = Offset(cx - armorR, cy - armorR),
                            size = Size(armorR * 2f, armorR * 2f),
                            style = Stroke(width = armorStroke, cap = StrokeCap.Butt)
                        )
                    }

                    // 5. Inner gyroscopic telemetry ring
                    val innerR = ringR * 0.80f
                    for (seg in 0 until 3) {
                        drawArc(
                            color = accentPrimary.copy(alpha = 0.45f),
                            startAngle = -spinAngle * 1.45f + seg * 120f,
                            sweepAngle = 68f,
                            useCenter = false,
                            topLeft = Offset(cx - innerR, cy - innerR),
                            size = Size(innerR * 2f, innerR * 2f),
                            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }

                    // 6. Spiraling inward plasma warp particles + streak trails
                    for (i in 0 until 20) {
                        val p = (particlePhase + i / 20f) % 1f
                        val spiralAngle = (i * 0.92f) + (spinAngle * 0.02f) + (p * 0.45f)
                        val distHead = ringR * (1.52f - p * 0.56f)
                        val distTail = distHead + (10.dp.toPx() * (1f - p * 0.4f))
                        val alpha = (sin(p * PI.toFloat()) * 0.86f).coerceIn(0f, 1f)
                        val col = when {
                            i % 5 == 0 -> accentHighlight
                            i % 2 == 0 -> accentSecondary
                            else -> accentPrimary
                        }.copy(alpha = alpha)

                        val hx = cx + cos(spiralAngle) * distHead
                        val hy = cy + sin(spiralAngle) * distHead
                        val tx = cx + cos(spiralAngle - 0.05f) * distTail
                        val ty = cy + sin(spiralAngle - 0.05f) * distTail
                        drawLine(
                            color = col,
                            start = Offset(tx, ty),
                            end = Offset(hx, hy),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawCircle(
                            color = col,
                            radius = (2.0.dp.toPx() + (1f - p) * 1.6.dp.toPx()),
                            center = Offset(hx, hy)
                        )
                    }

                    // 7. Main battery ring track
                    drawCircle(
                        color = PearlWhite.copy(alpha = 0.10f),
                        radius = ringR,
                        center = Offset(cx, cy),
                        style = Stroke(width = 10.dp.toPx())
                    )

                    // 8. Soft bloom glow under sweep arc
                    val sweepDeg = animatedProgress * 360f
                    drawArc(
                        color = accentSecondary.copy(alpha = 0.24f),
                        startAngle = -90f,
                        sweepAngle = sweepDeg,
                        useCenter = false,
                        topLeft = Offset(cx - ringR, cy - ringR),
                        size = Size(ringR * 2f, ringR * 2f),
                        style = Stroke(width = 20.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // 9. Crisp gradient energy sweep arc
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(accentPrimary, accentSecondary, accentHighlight, accentPrimary),
                            center = Offset(cx, cy)
                        ),
                        startAngle = -90f,
                        sweepAngle = sweepDeg,
                        useCenter = false,
                        topLeft = Offset(cx - ringR, cy - ringR),
                        size = Size(ringR * 2f, ringR * 2f),
                        style = Stroke(width = 9.5.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // 10. Bright plasma tip orb at end of charge arc
                    val tipRad = ((-90f + sweepDeg) * (PI / 180.0)).toFloat()
                    val tipX = cx + cos(tipRad) * ringR
                    val tipY = cy + sin(tipRad) * ringR
                    drawCircle(
                        color = accentHighlight.copy(alpha = 0.45f),
                        radius = 10.dp.toPx(),
                        center = Offset(tipX, tipY)
                    )
                    drawCircle(
                        color = PearlWhite,
                        radius = 4.5.dp.toPx(),
                        center = Offset(tipX, tipY)
                    )
                }

                // Core Telemetry Readout
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .graphicsLayer {
                                scaleX = pulseGlow
                                scaleY = pulseGlow
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(accentSecondary.copy(alpha = 0.18f))
                        )
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = "Charging",
                            tint = accentHighlight,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = "${state.batteryPercent}%",
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-1.5).sp
                        ),
                        color = PearlWhite
                    )
                    Text(
                        text = when {
                            state.isFull -> "OVERDRIVE 100%"
                            state.isFastCharging -> "HYPER CHARGE"
                            else -> "ACTIVE CHARGE"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp
                        ),
                        color = accentSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Compact Gaming Telemetry Micro-Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                GamingTelemetryChip(
                    label = "TEMP",
                    value = "${String.format(Locale.US, "%.1f", state.temperatureC)}°C",
                    accent = accentHighlight,
                    shape = chipShape,
                    modifier = Modifier.weight(1f)
                )
                GamingTelemetryChip(
                    label = "POWER",
                    value = when {
                        state.isFull -> "MAXED"
                        state.isFastCharging -> "TURBO"
                        else -> "STEADY"
                    },
                    accent = accentSecondary,
                    shape = chipShape,
                    modifier = Modifier.weight(1f)
                )
                GamingTelemetryChip(
                    label = "CORE",
                    value = if (state.isFull) "READY" else "BOOST",
                    accent = accentPrimary,
                    shape = chipShape,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Chamfered Cyber-Gaming HUD Dialogue Plate
            Surface(
                shape = hudPlateShape,
                color = ObsidianElevated.copy(alpha = 0.88f),
                border = BorderStroke(
                    width = 1.2.dp,
                    brush = Brush.horizontalGradient(
                        listOf(
                            accentPrimary.copy(alpha = 0.72f),
                            accentSecondary.copy(alpha = 0.82f),
                            accentHighlight.copy(alpha = 0.55f)
                        )
                    )
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(accentSecondary)
                            )
                            Text(
                                text = "ZOYA // LIVE STATUS",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp
                                ),
                                color = SilverMuted
                            )
                        }
                        Text(
                            text = if (state.isFull) "FULL" else "CHARGING",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            ),
                            color = accentHighlight
                        )
                    }
                    Text(
                        text = state.zoyaLine,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 20.sp
                        ),
                        color = PearlWhite,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = if (state.isPreview) "PREVIEW MODE • TAP ANYWHERE TO CLOSE" else "TAP ANYWHERE TO DISMISS",
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 1.4.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = SilverMuted.copy(alpha = 0.72f)
            )
        }
    }
}

@Composable
private fun GamingTelemetryChip(
    label: String,
    value: String,
    accent: Color,
    shape: Shape,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = shape,
        color = ObsidianSurfaceVariant.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.34f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp
                ),
                color = SilverMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp
                ),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
