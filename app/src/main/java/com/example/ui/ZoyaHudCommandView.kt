package com.example.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.AttachMoney
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agents.AgentWorkStatus
import com.example.agents.ZoyaAgentProfile
import com.example.agents.ZoyaAgentRoster
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val HudBgDeep = Color(0xFF020812)
private val HudBgMid = Color(0xFF051829)
private val HudCyan = Color(0xFF00F0FF)
private val HudCyanSoft = Color(0xFF22D3EE)
private val HudBlue = Color(0xFF0EA5E9)
private val HudEmerald = Color(0xFF34D399)
private val HudAmber = Color(0xFFFBBF24)
private val HudError = Color(0xFFF87171)
private val HudCardFill = Color(0xCC061C2C)

private data class HudDot3D(val latRad: Float, val lonRad: Float, val landBoost: Float)

private fun buildHologramGlobeDots(): List<HudDot3D> {
    val dots = mutableListOf<HudDot3D>()
    val latSteps = 17
    for (i in 1 until latSteps) {
        val lat = (-78f + (156f * i) / latSteps) * (PI.toFloat() / 180f)
        val ringCount = (cos(lat) * 38f).toInt().coerceAtLeast(8)
        for (j in 0 until ringCount) {
            val lon = (j.toFloat() / ringCount) * (2f * PI.toFloat())
            // Deterministic procedural continent-like density mask (pure geometric globe art)
            val wave1 = sin(lon * 2.0f + 0.6f) * cos(lat * 2.1f - 0.3f)
            val wave2 = cos(lon * 3.0f - lat * 1.6f) * 0.5f
            val wave3 = sin(lon * 5.0f + lat * 3.0f) * 0.25f
            val mask = wave1 + wave2 + wave3
            if (mask > -0.10f) {
                dots.add(HudDot3D(lat, lon, if (mask > 0.35f) 1.0f else 0.52f))
            }
        }
    }
    return dots
}

private fun iconForAgent(agentId: String): ImageVector = when (agentId) {
    "scout" -> Icons.Rounded.Search
    "finn" -> Icons.Rounded.Language
    "bablu" -> Icons.Rounded.AttachMoney
    "mimi" -> Icons.Rounded.Palette
    "kora" -> Icons.Rounded.Videocam
    else -> Icons.Rounded.Language
}

private fun shortModelLabel(full: String): String = when {
    full.contains("Deep Research", ignoreCase = true) -> "Deep Research"
    full.contains("Nano Banana", ignoreCase = true) -> "Nano Banana 2"
    full.contains("Veo", ignoreCase = true) -> "Veo 3.1 Fast"
    else -> full
}

@Composable
internal fun ZoyaHudCommandCard(
    statuses: Map<String, AgentWorkStatus>,
    activeSpeakerId: String?,
    selectedAgentId: String?,
    isMicActive: Boolean,
    isMeetingMode: Boolean,
    micRmsLevel: Float,
    activeModelByAgent: Map<String, String>,
    modelNotesByAgent: Map<String, String>,
    currentTasksByAgent: Map<String, String>,
    onAgentSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ceo = ZoyaAgentRoster.ARUHI
    val specialists = remember {
        listOf(
            ZoyaAgentRoster.SCOUT,
            ZoyaAgentRoster.FINN,
            ZoyaAgentRoster.BABLU,
            ZoyaAgentRoster.MIMI,
            ZoyaAgentRoster.KORA
        )
    }
    val globeDots = remember { buildHologramGlobeDots() }

    val infinite = rememberInfiniteTransition(label = "hud_orbital_motion")
    val spinSlow by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(22000, easing = LinearEasing)),
        label = "spin_slow"
    )
    val spinReverse by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(15000, easing = LinearEasing)),
        label = "spin_reverse"
    )
    val globeRot by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI.toFloat()),
        animationSpec = infiniteRepeatable(tween(18000, easing = LinearEasing)),
        label = "globe_rot"
    )
    val pulsePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "data_pulse"
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.86f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "core_breathe"
    )

    val ceoStatus = statuses[ceo.id] ?: AgentWorkStatus.IDLE
    val ceoSpeaking = !isMicActive && activeSpeakerId == ceo.id
    val ceoWorking = ceoStatus == AgentWorkStatus.THINKING || ceoStatus == AgentWorkStatus.SPEAKING
    val ceoSelected = selectedAgentId == ceo.id
    val ceoAccent = when {
        ceoSpeaking -> HudEmerald
        ceoWorking -> HudAmber
        ceoSelected -> HudCyan
        isMeetingMode -> HudEmerald
        else -> HudCyan
    }
    val micBoost = if (isMicActive) micRmsLevel.coerceIn(0f, 1f) * 0.25f else 0f

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF072B3F), HudBgMid, HudBgDeep),
                    center = Offset(240f, 480f),
                    radius = 900f
                )
            )
            .testTag("zoya_hud_command_card")
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val heightPx = with(density) { maxHeight.toPx() }

            // Core geometry anchored cleanly to fill the full frameless HUD card
            val contentTopPx = with(density) { 26.dp.toPx() }
            val contentBottomPx = heightPx - with(density) { 14.dp.toPx() }
            val usableH = (contentBottomPx - contentTopPx).coerceAtLeast(180f)
            val centerY = contentTopPx + usableH * 0.50f

            // Big glowing CEO globe on the left (partially framing left margin just like reference)
            val globeRadius = min(widthPx * 0.265f, usableH * 0.265f).coerceIn(58f, 130f)
            val globeCenter = Offset(
                x = (globeRadius * 0.90f).coerceAtLeast(widthPx * 0.22f),
                y = centerY
            )
            val arcRadius = globeRadius * 1.46f
            val nodeAnglesDeg = remember { listOf(-60f, -30f, 0f, 30f, 60f) }

            val nodeDiameterDp = if (maxWidth < 360.dp) 34.dp else 40.dp
            val nodeRadiusPx = with(density) { (nodeDiameterDp / 2).toPx() }

            val nodeCenters = remember(globeCenter, arcRadius) {
                nodeAnglesDeg.map { deg ->
                    val rad = deg * (PI.toFloat() / 180f)
                    Offset(
                        x = globeCenter.x + cos(rad) * arcRadius,
                        y = globeCenter.y + sin(rad) * arcRadius
                    )
                }
            }

            // 5 staggered hexagonal cards on the right side
            val cardHeightDp = (usableH / density.density / 5.75f).dp.coerceIn(54.dp, 78.dp)
            val cardHeightPx = with(density) { cardHeightDp.toPx() }
            val cardRightEdgePx = widthPx - with(density) { 10.dp.toPx() }
            val rowSpacingPx = (usableH - cardHeightPx * 5f) / 4f
            // Stagger pattern matches reference image (01 & 05 slightly inward, 02/04 mid, 03 furthest right)
            val staggerOffsetsPx = remember(widthPx) {
                listOf(
                    with(density) { 14.dp.toPx() },
                    with(density) { 6.dp.toPx() },
                    0f,
                    with(density) { 6.dp.toPx() },
                    with(density) { 14.dp.toPx() }
                )
            }
            val cardMinLeftPx = (globeCenter.x + arcRadius + nodeRadiusPx + with(density) { 18.dp.toPx() })
            val cardRects = remember(widthPx, heightPx, cardHeightPx, cardMinLeftPx) {
                specialists.indices.map { i ->
                    val right = cardRightEdgePx - staggerOffsetsPx[i] * 0.4f
                    val baseLeft = (cardMinLeftPx + (staggerOffsetsPx[2] - staggerOffsetsPx[i]) * 0.25f)
                        .coerceAtMost(right - with(density) { 132.dp.toPx() })
                    val top = contentTopPx + i * (cardHeightPx + rowSpacingPx.coerceAtLeast(6f))
                    Pair(Offset(baseLeft, top), Size((right - baseLeft).coerceAtLeast(132f), cardHeightPx))
                }
            }

            // Background canvas: grid, rotating dotted globe, layered HUD arcs & animated circuit links
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Subtle futuristic horizon dot grid
                val gridStep = 28.dp.toPx()
                val gridColor = HudCyan.copy(alpha = 0.045f)
                var gx = 0f
                while (gx < size.width) {
                    drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 0.8f)
                    gx += gridStep
                }
                var gy = 0f
                while (gy < size.height) {
                    drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 0.8f)
                    gy += gridStep
                }

                // Ambient glow behind Aruhi's CEO Globe
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ceoAccent.copy(alpha = (0.30f + micBoost) * breathe),
                            HudBlue.copy(alpha = 0.14f),
                            Color.Transparent
                        ),
                        center = globeCenter,
                        radius = globeRadius * 2.15f
                    ),
                    radius = globeRadius * 2.15f,
                    center = globeCenter
                )

                // Draw animated circuit connector lines behind nodes & cards
                specialists.forEachIndexed { i, agent ->
                    val nodeC = nodeCenters[i]
                    val (cardTopLeft, cardSize) = cardRects[i]
                    val cardMidY = cardTopLeft.y + cardSize.height / 2f
                    val cardEntry = Offset(cardTopLeft.x + 2f, cardMidY)

                    val st = statuses[agent.id] ?: AgentWorkStatus.IDLE
                    val isSpeak = !isMicActive && activeSpeakerId == agent.id
                    val isWork = st == AgentWorkStatus.THINKING || st == AgentWorkStatus.SPEAKING
                    val isSel = selectedAgentId == agent.id
                    val isFail = !modelNotesByAgent[agent.id].isNullOrBlank() && st == AgentWorkStatus.IDLE &&
                        modelNotesByAgent[agent.id]!!.contains("fail", ignoreCase = true)

                    val lineColor = when {
                        isFail -> HudError
                        isSpeak -> HudEmerald
                        isWork -> HudAmber
                        isSel -> Color(agent.accentHex)
                        isMeetingMode -> HudEmerald.copy(alpha = 0.72f)
                        else -> HudCyan.copy(alpha = 0.42f)
                    }

                    // Inner spoke from CEO globe rim to circular node
                    val spokeAngle = nodeAnglesDeg[i] * (PI.toFloat() / 180f)
                    val rimPt = Offset(
                        globeCenter.x + cos(spokeAngle) * (globeRadius * 1.16f),
                        globeCenter.y + sin(spokeAngle) * (globeRadius * 1.16f)
                    )
                    drawLine(
                        color = lineColor.copy(alpha = 0.55f),
                        start = rimPt,
                        end = nodeC,
                        strokeWidth = if (isSpeak || isWork || isSel) 2.2f else 1.3f
                    )

                    // Elbow circuit trace from node -> hexagonal card tip
                    val kneeX = (nodeC.x + cardEntry.x) * 0.52f
                    val p0 = Offset(nodeC.x + nodeRadiusPx * 0.85f, nodeC.y)
                    val p1 = Offset(kneeX, cardEntry.y)
                    val p2 = cardEntry
                    val circuitPath = Path().apply {
                        moveTo(p0.x, p0.y)
                        lineTo(p1.x, p1.y)
                        lineTo(p2.x, p2.y)
                    }
                    drawPath(
                        path = circuitPath,
                        color = lineColor,
                        style = Stroke(
                            width = if (isSpeak || isWork || isSel) 2.4f else 1.35f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                    drawCircle(color = lineColor, radius = 3.2f, center = p2)

                    // Animated data packet pulse streaming outward from CEO -> Node -> Card
                    val t = (pulsePhase + i * 0.19f) % 1f
                    val speedBoost = if (isSpeak || isWork) ((pulsePhase * 2.2f + i * 0.17f) % 1f) else t
                    val pulsePos = if (speedBoost < 0.5f) {
                        val u = speedBoost / 0.5f
                        Offset(p0.x + (p1.x - p0.x) * u, p0.y + (p1.y - p0.y) * u)
                    } else {
                        val u = (speedBoost - 0.5f) / 0.5f
                        Offset(p1.x + (p2.x - p1.x) * u, p1.y + (p2.y - p1.y) * u)
                    }
                    drawCircle(
                        color = lineColor.copy(alpha = 0.35f),
                        radius = if (isSpeak || isWork) 8.5f else 5.5f,
                        center = pulsePos
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = if (isSpeak || isWork) 0.96f else 0.78f),
                        radius = if (isSpeak || isWork) 3.4f else 2.2f,
                        center = pulsePos
                    )
                }

                // Draw layered animated orbital rings around Aruhi's CEO Globe
                drawCeoOrbitalRings(
                    center = globeCenter,
                    radius = globeRadius * (1f + micBoost * 0.15f),
                    accent = ceoAccent,
                    spinSlow = spinSlow,
                    spinReverse = spinReverse,
                    breathe = breathe,
                    isSpeaking = ceoSpeaking || isMicActive
                )

                // Draw glowing dotted 3D holographic globe inside CEO core
                drawHolographicGlobe(
                    center = globeCenter,
                    radius = globeRadius * 0.80f,
                    dots = globeDots,
                    rotRad = globeRot,
                    accent = ceoAccent,
                    breathe = breathe
                )
            }

            // Invisible accessible tap target over Aruhi's giant CEO Globe + centered CEO badge
            val globeTapSizeDp = with(density) { (globeRadius * 2.15f).toDp() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (globeCenter.x - globeRadius * 1.075f).roundToInt(),
                            (globeCenter.y - globeRadius * 1.075f).roundToInt()
                        )
                    }
                    .size(globeTapSizeDp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onAgentSelected(ceo.id) }
                    )
                    .testTag("hud_agent_ceo_aruhi"),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xD8041524),
                    border = BorderStroke(
                        1.1.dp,
                        ceoAccent.copy(alpha = if (ceoSpeaking || ceoSelected) 0.95f else 0.65f)
                    ),
                    modifier = Modifier.padding(bottom = 2.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(ceoAccent)
                            )
                            Text(
                                text = "ARUHI • CEO",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 9.5.sp,
                                    letterSpacing = 0.6.sp
                                )
                            )
                        }
                        Text(
                            text = when {
                                isMicActive -> "Listening..."
                                ceoSpeaking -> "Speaking live"
                                ceoWorking -> "Directing..."
                                else -> shortModelLabel(activeModelByAgent[ceo.id] ?: ceo.primaryModelLabel)
                            },
                            color = HudCyanSoft,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                    }
                }
            }

            // 5 Circular Glowing Icon Nodes hugging the curved right perimeter of Aruhi's CEO Globe
            specialists.forEachIndexed { i, agent ->
                val nodeC = nodeCenters[i]
                val st = statuses[agent.id] ?: AgentWorkStatus.IDLE
                val isSpeak = !isMicActive && activeSpeakerId == agent.id
                val isWork = st == AgentWorkStatus.THINKING || st == AgentWorkStatus.SPEAKING
                val isSel = selectedAgentId == agent.id
                val accent = when {
                    isSpeak -> HudEmerald
                    isWork -> HudAmber
                    isSel -> Color(agent.accentHex)
                    else -> HudCyan
                }
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (nodeC.x - with(density) { 24.dp.toPx() }).roundToInt(),
                                (nodeC.y - with(density) { 24.dp.toPx() }).roundToInt()
                            )
                        }
                        .size(48.dp) // 48.dp accessible touch target!
                        .clip(CircleShape)
                        .clickable { onAgentSelected(agent.id) }
                        .testTag("hud_node_${agent.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xE6041726),
                        border = BorderStroke(
                            width = if (isSpeak || isWork || isSel) 2.2.dp else 1.5.dp,
                            color = accent.copy(alpha = if (isSpeak || isWork || isSel) 1f else 0.78f)
                        ),
                        shadowElevation = if (isSpeak || isWork || isSel) 10.dp else 4.dp,
                        modifier = Modifier.size(nodeDiameterDp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = iconForAgent(agent.id),
                                contentDescription = "${agent.name} (${agent.role})",
                                tint = accent,
                                modifier = Modifier.size(if (nodeDiameterDp < 38.dp) 17.dp else 19.dp)
                            )
                        }
                    }
                }
            }

            // 5 Beveled Hexagonal Cyber-HUD Agent Cards (01 - 05)
            specialists.forEachIndexed { i, agent ->
                val (topLeft, sizePx) = cardRects[i]
                val cardWidthDp = with(density) { sizePx.width.toDp() }
                val cardHeightLocalDp = with(density) { sizePx.height.toDp() }
                val st = statuses[agent.id] ?: AgentWorkStatus.IDLE
                val isSpeak = !isMicActive && activeSpeakerId == agent.id
                val isWork = st == AgentWorkStatus.THINKING || st == AgentWorkStatus.SPEAKING
                val isSel = selectedAgentId == agent.id
                val taskLine = currentTasksByAgent[agent.id].orEmpty()
                val note = modelNotesByAgent[agent.id].orEmpty()
                val isFailed = note.contains("fail", ignoreCase = true) || taskLine.contains("fail", ignoreCase = true)

                val accent = when {
                    isFailed -> HudError
                    isSpeak -> HudEmerald
                    isWork -> HudAmber
                    isSel -> Color(agent.accentHex)
                    else -> HudCyan
                }
                val liveStatus = when {
                    isSpeak -> "Speaking live..."
                    isWork -> "Working now..."
                    isFailed -> note.ifBlank { taskLine }.take(28)
                    taskLine.isNotBlank() -> taskLine.take(28)
                    isMeetingMode -> "In meeting"
                    else -> "Ready"
                }

                HexAgentHudCard(
                    indexLabel = "0${i + 1}",
                    agent = agent,
                    modelLabel = shortModelLabel(activeModelByAgent[agent.id] ?: agent.primaryModelLabel),
                    statusText = liveStatus,
                    accent = accent,
                    isActive = isSpeak || isWork || isSel,
                    isError = isFailed,
                    shimmer = (pulsePhase + i * 0.2f) % 1f,
                    onClick = { onAgentSelected(agent.id) },
                    modifier = Modifier
                        .offset { IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()) }
                        .width(cardWidthDp)
                        .height(cardHeightLocalDp)
                        .testTag("hud_card_${agent.id}")
                )
            }

            // Subtle top-left live core caption (clean edge-to-edge HUD with no clutter)
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isMicActive || ceoSpeaking) HudEmerald else HudCyan)
                )
                Text(
                    text = if (isMeetingMode) "CEO SYNC • MEETING" else "CEO COMMAND HUB",
                    color = HudCyan.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp,
                        letterSpacing = 1.0.sp
                    )
                )
            }
        }
    }
}

private fun DrawScope.drawCeoOrbitalRings(
    center: Offset,
    radius: Float,
    accent: Color,
    spinSlow: Float,
    spinReverse: Float,
    breathe: Float,
    isSpeaking: Boolean
) {
    // Outer soft dashed blue ring
    drawCircle(
        color = HudBlue.copy(alpha = 0.34f),
        radius = radius * 1.24f,
        center = center,
        style = Stroke(
            width = 1.4f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), spinSlow * 0.5f)
        )
    )

    // Thick glowing rotating outer arc segments (matches the reference's bright cyan arc!)
    val outerArcR = radius * 1.15f
    val arcRectTopLeft = Offset(center.x - outerArcR, center.y - outerArcR)
    val arcSize = Size(outerArcR * 2f, outerArcR * 2f)
    drawArc(
        color = accent.copy(alpha = if (isSpeaking) 1.0f else 0.92f),
        startAngle = spinSlow + 125f,
        sweepAngle = 78f,
        useCenter = false,
        topLeft = arcRectTopLeft,
        size = arcSize,
        style = Stroke(width = if (isSpeaking) 8.5f else 6.5f, cap = StrokeCap.Butt)
    )
    drawArc(
        color = HudBlue.copy(alpha = 0.72f),
        startAngle = spinSlow + 215f,
        sweepAngle = 92f,
        useCenter = false,
        topLeft = arcRectTopLeft,
        size = arcSize,
        style = Stroke(width = 4.2f, cap = StrokeCap.Butt)
    )
    drawArc(
        color = accent.copy(alpha = 0.60f),
        startAngle = spinReverse + 10f,
        sweepAngle = 110f,
        useCenter = false,
        topLeft = Offset(center.x - radius * 1.04f, center.y - radius * 1.04f),
        size = Size(radius * 2.08f, radius * 2.08f),
        style = Stroke(width = 3.2f, cap = StrokeCap.Round)
    )

    // Crisp HUD tick ring
    val tickCount = 36
    val tickIn = radius * 0.90f
    val tickOut = radius * 0.98f
    for (t in 0 until tickCount) {
        val ang = (t * (360f / tickCount) + spinReverse * 0.4f) * (PI.toFloat() / 180f)
        val maj = t % 3 == 0
        drawLine(
            color = accent.copy(alpha = if (maj) 0.52f * breathe else 0.22f),
            start = Offset(center.x + cos(ang) * tickIn, center.y + sin(ang) * tickIn),
            end = Offset(center.x + cos(ang) * (if (maj) tickOut + 3f else tickOut), center.y + sin(ang) * (if (maj) tickOut + 3f else tickOut)),
            strokeWidth = if (maj) 1.6f else 0.9f
        )
    }

    // Inner bright horizon rim around the globe
    drawCircle(
        color = accent.copy(alpha = 0.85f),
        radius = radius * 0.83f,
        center = center,
        style = Stroke(width = 2.0f)
    )
}

private fun DrawScope.drawHolographicGlobe(
    center: Offset,
    radius: Float,
    dots: List<HudDot3D>,
    rotRad: Float,
    accent: Color,
    breathe: Float
) {
    // Deep spherical inner gradient
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                accent.copy(alpha = 0.24f * breathe),
                Color(0xFF06253A),
                Color(0xFF020B17)
            ),
            center = Offset(center.x - radius * 0.22f, center.y - radius * 0.22f),
            radius = radius * 1.15f
        ),
        radius = radius,
        center = center
    )

    // Subtle longitude ellipses for crisp 3D depth
    drawCircle(
        color = accent.copy(alpha = 0.14f),
        radius = radius * 0.96f,
        center = center,
        style = Stroke(width = 1f)
    )

    // Dotted rotating continents
    for (dot in dots) {
        val lon = dot.lonRad + rotRad
        val cosLat = cos(dot.latRad)
        val z = cosLat * cos(lon)
        if (z <= -0.15f) continue // hide rear hemisphere
        val x = cosLat * sin(lon)
        val y = -sin(dot.latRad)
        val depthAlpha = ((z + 0.15f) / 1.15f).coerceIn(0f, 1f)
        val px = center.x + x * radius * 0.94f
        val py = center.y + y * radius * 0.94f
        val dotR = (1.1f + dot.landBoost * 1.15f) * (0.65f + depthAlpha * 0.55f)
        drawCircle(
            color = accent.copy(alpha = (0.18f + depthAlpha * 0.72f) * dot.landBoost),
            radius = dotR,
            center = Offset(px, py)
        )
    }

    // Subtle equator scanning line
    drawArc(
        color = Color.White.copy(alpha = 0.26f),
        startAngle = -140f,
        sweepAngle = 70f,
        useCenter = false,
        topLeft = Offset(center.x - radius * 0.88f, center.y - radius * 0.88f),
        size = Size(radius * 1.76f, radius * 1.76f),
        style = Stroke(width = 1.6f, cap = StrokeCap.Round)
    )
}

@Composable
private fun HexAgentHudCard(
    indexLabel: String,
    agent: ZoyaAgentProfile,
    modelLabel: String,
    statusText: String,
    accent: Color,
    isActive: Boolean,
    isError: Boolean,
    shimmer: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clickable(onClick = onClick)
    ) {
        // Custom chamfered hexagonal frame + inner circuit accents
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val tip = (h * 0.25f).coerceIn(12f, 20f)
            val hexPath = Path().apply {
                moveTo(tip, 0f)
                lineTo(w - tip, 0f)
                lineTo(w, h / 2f)
                lineTo(w - tip, h)
                lineTo(tip, h)
                lineTo(0f, h / 2f)
                close()
            }
            drawPath(
                path = hexPath,
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        if (isActive) accent.copy(alpha = 0.24f) else Color(0xD9052333),
                        HudCardFill,
                        if (isActive) accent.copy(alpha = 0.14f) else Color(0xCC041826)
                    )
                )
            )
            // Outer border
            drawPath(
                path = hexPath,
                color = accent.copy(alpha = if (isActive) 0.95f else 0.56f),
                style = Stroke(width = if (isActive) 2.2f else 1.35f, join = StrokeJoin.Round)
            )
            // Top & bottom glowing circuit accent bars
            val barLen = w * 0.42f
            val sx = tip + 12f
            drawLine(
                color = accent.copy(alpha = 0.65f),
                start = Offset(sx, 3.2f),
                end = Offset(sx + barLen, 3.2f),
                strokeWidth = 2.0f
            )
            drawLine(
                color = accent.copy(alpha = 0.65f),
                start = Offset(w - tip - 12f - barLen * 0.65f, h - 3.2f),
                end = Offset(w - tip - 12f, h - 3.2f),
                strokeWidth = 2.0f
            )
            // Animated subtle sheen traveling along top edge when active
            if (isActive) {
                val sheenX = tip + (w - tip * 2f) * shimmer
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = 2.6f,
                    center = Offset(sheenX, 0.8f)
                )
            }
        }

        // Content row: glowing hexagon number badge (01..05) + name/model/live status
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier.size(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = size.minDimension * 0.48f
                    val p = Path()
                    for (k in 0..5) {
                        val ang = (k * 60f - 30f) * (PI.toFloat() / 180f)
                        val vx = cx + cos(ang) * r
                        val vy = cy + sin(ang) * r
                        if (k == 0) p.moveTo(vx, vy) else p.lineTo(vx, vy)
                    }
                    p.close()
                    drawPath(p, color = accent.copy(alpha = if (isActive) 0.96f else 0.84f))
                    drawPath(p, color = Color.White.copy(alpha = 0.4f), style = Stroke(width = 1f))
                }
                Text(
                    text = indexLabel,
                    color = Color(0xFF03101B),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = 11.5.sp
                    )
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = agent.name,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.5.sp
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = "• ${agent.role.substringBefore(" &").substringBefore(" Specialist")}",
                        color = accent.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 9.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = statusText,
                    color = if (isError) HudError else Color(0xFFD1E9F6),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = modelLabel,
                    color = Color(agent.accentHex).copy(alpha = 0.82f),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

