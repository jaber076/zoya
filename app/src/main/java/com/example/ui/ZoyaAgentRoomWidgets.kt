package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PresentToAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.agents.AgentScreenShare
import com.example.agents.AgentTaskItem
import com.example.agents.AgentTaskStatus
import com.example.agents.AgentThumbnailGenerator
import com.example.agents.AgentWorkStatus
import com.example.agents.ZoyaAgentModelEngine
import com.example.agents.ZoyaAgentProfile
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import java.io.File

@Composable
internal fun AnimatedSoundWaveBars(
    color: Color,
    isAnimating: Boolean,
    barCount: Int = 4,
    maxHeightDp: Int = 14,
    barWidthDp: Int = 3,
    audioLevel: Float = 0f,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "eq_bars")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(560, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "eq_phase"
    )
    val clampedLevel = audioLevel.coerceIn(0f, 1f)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        repeat(barCount) { index ->
            val offsetPhase = (phase + index * 0.27f) % 1f
            val frac = if (isAnimating) {
                val baseWave = 0.28f + 0.72f * kotlin.math.abs(offsetPhase * 2f - 1f)
                val boosted = if (clampedLevel > 0.04f) {
                    (0.32f + clampedLevel * 0.68f) * (0.65f + 0.35f * kotlin.math.abs(offsetPhase * 2f - 1f))
                } else {
                    baseWave
                }
                boosted.coerceIn(0.24f, 1f)
            } else {
                0.35f + (index % 2) * 0.22f
            }
            Box(
                modifier = Modifier
                    .width(barWidthDp.dp)
                    .height((maxHeightDp * frac).dp)
                    .clip(RoundedCornerShape(50))
                    .background(color)
            )
        }
    }
}

/**
 * Slim single-row Command Hub bar for the top of the compact Home UI.
 * Keeps Host voice orb, reactive equalizer, and tap-to-speak / interrupt control in ~62.dp height.
 */
@Composable
internal fun CompactIntelligenceStrip(
    hostName: String,
    hostInitial: String,
    statusLabel: String,
    isSpeaking: Boolean,
    isBusy: Boolean,
    activeModelCount: Int = 6,
    audioLevel: Float = 0f,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pulseTransition = rememberInfiniteTransition(label = "compact_hub_ring")
    val ringScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isSpeaking) 1.22f else 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(880, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "compact_hub_scale"
    )
    val dynamicRingScale = if (isSpeaking) {
        ringScale + (audioLevel.coerceIn(0f, 1f) * 0.20f)
    } else {
        ringScale
    }

    val borderColor = when {
        isSpeaking -> Color(0xFF34D399)
        isBusy -> Color(0xFF818CF8)
        else -> Color(0xFF6366F1).copy(alpha = 0.40f)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        border = BorderStroke(width = if (isSpeaking) 1.6.dp else 1.dp, color = borderColor),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFF1E1B42),
                        Color(0xFF11162C),
                        Color(0xFF0B101E)
                    )
                )
            )
            .clickable(onClick = onClick)
            .testTag("agent_host_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .graphicsLayer {
                                scaleX = dynamicRingScale
                                scaleY = dynamicRingScale
                            }
                            .clip(CircleShape)
                            .background(
                                if (isSpeaking) Color(0xFF34D399).copy(alpha = 0.26f)
                                else Color(0xFF818CF8).copy(alpha = 0.16f)
                            )
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0F1426))
                            .border(
                                width = 1.6.dp,
                                color = if (isSpeaking) Color(0xFF34D399) else Color(0xFFA78BFA),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = hostInitial,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            ),
                            color = PearlWhite
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "$hostName • Main AI",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            ),
                            color = PearlWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xFF16A34A).copy(alpha = 0.22f),
                            border = BorderStroke(0.7.dp, Color(0xFF22C55E).copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = Color(0xFF4ADE80),
                                    modifier = Modifier.size(9.dp)
                                )
                                Text(
                                    text = "$activeModelCount AI",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = Color(0xFF4ADE80)
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AnimatedSoundWaveBars(
                            color = if (isSpeaking) Color(0xFF34D399) else Color(0xFF818CF8),
                            isAnimating = isSpeaking || isBusy,
                            barCount = 3,
                            maxHeightDp = 9,
                            barWidthDp = 2,
                            audioLevel = audioLevel
                        )
                        Text(
                            text = if (isSpeaking) "Agents paused • Listening" else "Central AI Model Architecture",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = SilverMuted.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = if (isSpeaking) Color(0xFF34D399).copy(alpha = 0.20f) else Color(0xFF0A0E1B),
                border = BorderStroke(
                    1.dp,
                    if (isSpeaking) Color(0xFF34D399).copy(alpha = 0.6f) else Color.White.copy(alpha = 0.14f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = when {
                            isSpeaking -> Color(0xFF34D399)
                            isBusy -> Color(0xFFFBBF24)
                            else -> Color(0xFF93C5FD)
                        },
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = when {
                            isSpeaking -> Color(0xFF6EE7B7)
                            isBusy -> Color(0xFFFDE68A)
                            else -> PearlWhite
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Slim obsidian "Command Deck" row for a single specialized AI agent (~54.dp collapsed).
 * Tapping smoothly expands its department capability summary and current task note.
 */
@Composable
internal fun CompactAgentDeckRow(
    agent: ZoyaAgentProfile,
    status: AgentWorkStatus,
    isSelected: Boolean,
    isSpeaking: Boolean,
    inMeeting: Boolean = false,
    isStandby: Boolean = false,
    activeModelLabel: String? = null,
    modelNote: String? = null,
    currentTask: AgentTaskItem? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val badgeColor = Color(agent.badgeHex)
    val accent = Color(agent.accentHex)
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(agent.avatarRes)
    } else null
    val active = isSpeaking || status == AgentWorkStatus.THINKING || status == AgentWorkStatus.SPEAKING
    val isFailed = currentTask?.status == AgentTaskStatus.FAILED
    val displayModel = activeModelLabel?.takeIf { it.isNotBlank() } ?: agent.primaryModelLabel
    val isFallback = !modelNote.isNullOrBlank() ||
        displayModel.contains("Fallback", ignoreCase = true) ||
        displayModel.contains("Canvas", ignoreCase = true)

    val pulseTransition = rememberInfiniteTransition(label = "deck_pulse_${agent.id}")
    val avatarScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (active) 1.09f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(640, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "deck_scale_${agent.id}"
    )

    val borderColor = when {
        isFailed -> Color(0xFFF87171).copy(alpha = 0.85f)
        active -> badgeColor
        isSelected -> badgeColor.copy(alpha = 0.80f)
        inMeeting -> badgeColor.copy(alpha = 0.34f)
        else -> Color.White.copy(alpha = 0.09f)
    }

    val statusDotColor = when {
        active -> badgeColor
        isFailed -> Color(0xFFF87171)
        currentTask?.status == AgentTaskStatus.IN_PROGRESS || currentTask?.status == AgentTaskStatus.QUEUED -> Color(0xFFFBBF24)
        currentTask?.status == AgentTaskStatus.APPROVED -> Color(0xFFC084FC)
        currentTask?.status == AgentTaskStatus.HANDED_OFF || currentTask?.status == AgentTaskStatus.COMPLETED -> Color(0xFF34D399)
        isStandby -> Color(0xFFFBBF24).copy(alpha = 0.78f)
        inMeeting -> Color(0xFF34D399).copy(alpha = 0.85f)
        else -> SilverMuted.copy(alpha = 0.45f)
    }

    val shortStatus = when {
        isSpeaking -> "Speaking"
        status == AgentWorkStatus.THINKING -> "Working"
        isFailed -> "Failed"
        currentTask?.status == AgentTaskStatus.IN_PROGRESS -> "Active"
        currentTask?.status == AgentTaskStatus.HANDED_OFF -> "Sent"
        currentTask?.status == AgentTaskStatus.COMPLETED -> "Done"
        currentTask?.status == AgentTaskStatus.APPROVED -> "Approved"
        isStandby -> "Standby"
        inMeeting -> "Live"
        else -> "Ready"
    }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = Color.Transparent,
        border = BorderStroke(width = if (active || isSelected || isFailed) 1.4.dp else 0.9.dp, color = borderColor),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(
                Brush.horizontalGradient(
                    colors = when {
                        isFailed -> listOf(Color(0xFF271116), Color(0xFF0E0A0E))
                        active -> listOf(badgeColor.copy(alpha = 0.16f), Color(0xFF0A0D15))
                        isSelected -> listOf(badgeColor.copy(alpha = 0.11f), Color(0xFF090C14))
                        else -> listOf(Color(0xFF101420), Color(0xFF080B12))
                    }
                )
            )
            .clickable(onClick = onClick)
            .testTag("agent_tile_${agent.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Luminous left status rail inside row
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height(28.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (active || isSelected || isFailed) borderColor else badgeColor.copy(alpha = 0.45f))
                )

                // Compact 3D Avatar Orb with subtle presence dot
                Box(modifier = Modifier.size(36.dp)) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = avatarScale
                                scaleY = avatarScale
                            }
                            .shadow(
                                elevation = if (active) 8.dp else 2.dp,
                                shape = CircleShape,
                                ambientColor = badgeColor.copy(alpha = 0.55f),
                                spotColor = badgeColor.copy(alpha = 0.55f)
                            )
                            .clip(CircleShape)
                            .border(
                                width = if (active) 1.8.dp else 1.2.dp,
                                color = if (active) badgeColor else accent.copy(alpha = 0.72f),
                                shape = CircleShape
                            )
                    ) {
                        AsyncImage(
                            model = agent.avatarRes,
                            contentDescription = "${agent.name} 3D avatar",
                            placeholder = previewPainter,
                            error = previewPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF070A12))
                            .padding(1.5.dp)
                            .clip(CircleShape)
                            .background(statusDotColor)
                    )
                }

                // Name + Role Pill + Smart Model
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = agent.name,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp
                            ),
                            color = PearlWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = badgeColor.copy(alpha = 0.18f),
                            border = BorderStroke(0.6.dp, badgeColor.copy(alpha = 0.36f))
                        ) {
                            Text(
                                text = agent.capabilityTag,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = badgeColor,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                            )
                        }
                        if (isFallback) {
                            Text(
                                text = "Fallback",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = Color(0xFFFBBF24),
                                maxLines = 1
                            )
                        }
                    }

                    Text(
                        text = displayModel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = SilverMuted.copy(alpha = 0.92f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Right live equalizer or sleek status chip
                if (active) {
                    AnimatedSoundWaveBars(
                        color = badgeColor,
                        isAnimating = true,
                        barCount = 4,
                        maxHeightDp = 14,
                        barWidthDp = 2
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusDotColor.copy(alpha = 0.13f),
                        border = BorderStroke(0.7.dp, statusDotColor.copy(alpha = 0.30f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isFailed) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = "Task failed",
                                    tint = Color(0xFFF87171),
                                    modifier = Modifier.size(10.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(statusDotColor)
                                )
                            }
                            Text(
                                text = shortStatus,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = if (isFailed) Color(0xFFFCA5A5) else statusDotColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Expandable detail line on tap (keeps default UI ultra-slim!)
            AnimatedVisibility(
                visible = isSelected,
                enter = fadeIn(tween(150)) + expandVertically(tween(180)),
                exit = fadeOut(tween(120)) + shrinkVertically(tween(160))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 13.dp, top = 2.dp, bottom = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = agent.capabilitySummary,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp
                        ),
                        color = PearlWhite.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val detailLine = when {
                        currentTask != null -> "Task: ${currentTask.title.removePrefix("${agent.name} • ").trim()}"
                        isFallback -> "Fallback note: ${modelNote ?: "API limit"}"
                        else -> "Engine: ${agent.primaryModelId}"
                    }
                    Text(
                        text = detailLine,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = if (currentTask == null && !isFallback) FontFamily.Monospace else FontFamily.Default,
                            fontSize = 9.5.sp
                        ),
                        color = if (isFallback) Color(0xFFFBBF24) else SilverMuted.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun LiveScreenShareCard(
    panel: AgentScreenShare,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val accent = Color(panel.accentHex)
    val thumbFile = remember(panel.thumbnailPath) {
        panel.thumbnailPath?.let { File(it) }?.takeIf { it.exists() }
    }
    val videoFile = remember(panel.videoPath) {
        panel.videoPath?.let { File(it) }?.takeIf { it.exists() }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF0E121D),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.72f)),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 250.dp)
            .testTag("agent_screen_share_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PresentToAll,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${panel.agentName} is sharing • ${panel.agentRole}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close screen share",
                        tint = SilverMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (thumbFile != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                ) {
                    AsyncImage(
                        model = thumbFile,
                        contentDescription = panel.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF070A12),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = panel.title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (panel.highlights.isNotEmpty()) {
                        panel.highlights.take(3).forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = SilverMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Text(
                            text = panel.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = SilverMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (!panel.shareText.isNullOrBlank() || thumbFile != null || videoFile != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (videoFile != null) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = accent.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    val opened = ZoyaAgentModelEngine.openMediaFile(
                                        context,
                                        videoFile.absolutePath,
                                        "video/mp4"
                                    )
                                    if (!opened) {
                                        Toast.makeText(context, "No video player found.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .testTag("screen_share_play_mp4_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Play generated MP4 video",
                                    tint = accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Play MP4",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = PearlWhite
                                )
                            }
                        }
                    }
                    if (!panel.shareText.isNullOrBlank()) {
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText(panel.title, panel.shareText))
                                Toast.makeText(context, "Copied to clipboard!", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy shared content",
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (videoFile != null) {
                                ZoyaAgentModelEngine.shareMediaFile(
                                    context = context,
                                    filePath = videoFile.absolutePath,
                                    mimeType = "video/mp4",
                                    caption = panel.shareText ?: panel.subtitle
                                )
                            } else {
                                AgentThumbnailGenerator.sharePostPackage(
                                    context = context,
                                    title = panel.title,
                                    captionAndTags = panel.shareText ?: panel.subtitle,
                                    thumbnailPath = panel.thumbnailPath
                                )
                            }
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share to Instagram, Facebook or YouTube",
                            tint = PearlWhite,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
