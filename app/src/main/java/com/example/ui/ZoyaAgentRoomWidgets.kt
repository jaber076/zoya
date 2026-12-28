package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PresentToAll
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.agents.AgentScreenShare
import com.example.agents.AgentTaskItem
import com.example.agents.AgentTaskStatus
import com.example.agents.AgentThumbnailGenerator
import com.example.agents.AgentWorkStatus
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

@Composable
internal fun HostMeetingCard(
    hostName: String,
    hostInitial: String,
    statusLabel: String,
    isSpeaking: Boolean,
    isBusy: Boolean,
    audioLevel: Float = 0f,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pulseTransition = rememberInfiniteTransition(label = "host_ring")
    val ringScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isSpeaking) 1.16f else 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "host_ring_scale"
    )
    val dynamicRingScale = if (isSpeaking) {
        ringScale + (audioLevel.coerceIn(0f, 1f) * 0.28f)
    } else {
        ringScale
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(
            width = if (isSpeaking) 2.dp else 1.2.dp,
            color = if (isSpeaking) Color(0xFF34D399) else Color(0xFF8B5CF6).copy(alpha = 0.45f)
        ),
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF2D1B4E), Color(0xFF18223C), Color(0xFF0F172A))
                )
            )
            .clickable(onClick = onClick)
            .testTag("agent_host_banner")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(92.dp)
                    .graphicsLayer {
                        scaleX = dynamicRingScale
                        scaleY = dynamicRingScale
                    }
                    .clip(CircleShape)
                    .background(
                        if (isSpeaking) Color(0xFF34D399).copy(alpha = (0.24f + audioLevel.coerceIn(0f, 1f) * 0.25f))
                        else Color(0xFFC084FC).copy(alpha = 0.16f)
                    )
            )

            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(70.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF141824))
                    .border(
                        width = 2.2.dp,
                        color = if (isSpeaking) Color(0xFF34D399) else Color(0xFFC084FC).copy(alpha = 0.85f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = hostInitial,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 28.sp
                    ),
                    color = PearlWhite
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF0A0D16).copy(alpha = 0.88f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                modifier = Modifier.align(Alignment.BottomStart)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isSpeaking) Color(0xFF34D399) else Color(0xFF38BDF8))
                    )
                    Text(
                        text = "$hostName • Host",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        ),
                        color = PearlWhite,
                        maxLines = 1
                    )
                    AnimatedSoundWaveBars(
                        color = if (isSpeaking) Color(0xFF34D399) else Color(0xFF38BDF8),
                        isAnimating = isSpeaking,
                        barCount = 4,
                        maxHeightDp = 13,
                        barWidthDp = 2.2f.toInt(),
                        audioLevel = audioLevel
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF0F1420).copy(alpha = 0.82f),
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = when {
                        isSpeaking -> Color(0xFF34D399)
                        isBusy -> Color(0xFFFBBF24)
                        else -> SilverMuted
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
internal fun MeetingAgentTile(
    agent: ZoyaAgentProfile,
    status: AgentWorkStatus,
    isSelected: Boolean,
    isSpeaking: Boolean,
    isCompactRow: Boolean,
    inMeeting: Boolean = false,
    currentTask: AgentTaskItem? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val accent = Color(agent.accentHex)
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(agent.avatarRes)
    } else null
    val active = isSpeaking || status == AgentWorkStatus.THINKING || status == AgentWorkStatus.SPEAKING
    val isFailed = currentTask?.status == AgentTaskStatus.FAILED

    val pulseTransition = rememberInfiniteTransition(label = "tile_pulse_${agent.id}")
    val pulse by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (active) 1.08f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tile_scale_${agent.id}"
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = when {
            isFailed -> Color(0xFFEF4444).copy(alpha = 0.12f)
            active -> accent.copy(alpha = 0.16f)
            else -> Color(0xFF131722)
        },
        border = BorderStroke(
            width = if (active || isSelected || isFailed) 2.dp else 1.2.dp,
            color = when {
                isFailed -> Color(0xFFF87171)
                active -> accent
                isSelected -> accent.copy(alpha = 0.85f)
                inMeeting -> Color(0xFF34D399).copy(alpha = 0.55f)
                else -> Color.White.copy(alpha = 0.10f)
            }
        ),
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("agent_tile_${agent.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            if (active) {
                AnimatedSoundWaveBars(
                    color = accent,
                    isAnimating = true,
                    barCount = 4,
                    maxHeightDp = 13,
                    barWidthDp = 2,
                    modifier = Modifier.align(Alignment.TopStart)
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MicOff,
                    contentDescription = "${agent.name} listening",
                    tint = SilverMuted.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(13.dp)
                )
            }

            val taskBadgeColor = when (currentTask?.status) {
                AgentTaskStatus.FAILED -> Color(0xFFF87171)
                AgentTaskStatus.IN_PROGRESS, AgentTaskStatus.QUEUED -> Color(0xFFFBBF24)
                AgentTaskStatus.APPROVED -> Color(0xFFC084FC)
                AgentTaskStatus.HANDED_OFF, AgentTaskStatus.COMPLETED -> Color(0xFF34D399)
                null -> if (inMeeting) Color(0xFF34D399) else SilverMuted
            }
            if (agent.id == "aruhi") {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accent.copy(alpha = 0.28f),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Text(
                        text = "CEO",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = accent,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            } else if (currentTask != null || inMeeting) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(taskBadgeColor)
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(top = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (isCompactRow) 48.dp else 54.dp)
                        .aspectRatio(1f)
                        .graphicsLayer {
                            scaleX = pulse
                            scaleY = pulse
                        }
                        .shadow(
                            elevation = if (active) 12.dp else 4.dp,
                            shape = CircleShape,
                            ambientColor = accent.copy(alpha = 0.5f),
                            spotColor = accent.copy(alpha = 0.5f)
                        )
                        .clip(CircleShape)
                        .border(
                            width = if (active) 2.2.dp else 1.5.dp,
                            color = accent.copy(alpha = if (active) 1f else 0.8f),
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

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(1.5.dp)
                ) {
                    Text(
                        text = agent.name,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = if (isCompactRow) 12.5.sp else 13.5.sp
                        ),
                        color = PearlWhite,
                        maxLines = 1
                    )
                    Text(
                        text = agent.department,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (active) accent else SilverMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    val taskStatusLine = when {
                        isSpeaking -> "Speaking live"
                        status == AgentWorkStatus.THINKING -> "Working..."
                        currentTask != null -> {
                            val shortTitle = currentTask.title
                                .removePrefix("${agent.name} • ")
                                .trim()
                            "${currentTask.status.name.lowercase().replace('_', ' ')}: $shortTitle"
                        }
                        else -> "Ready • Idle"
                    }
                    Text(
                        text = taskStatusLine,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.5.sp
                        ),
                        color = when {
                            isFailed -> Color(0xFFFCA5A5)
                            active -> accent
                            currentTask != null -> taskBadgeColor.copy(alpha = 0.95f)
                            else -> SilverMuted.copy(alpha = 0.75f)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
internal fun ConnectingAgentTile(
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "connecting_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.42f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "connecting_alpha"
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF131620),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f * alpha))
            ) {
                Text(
                    text = "?",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite.copy(alpha = alpha)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Connecting...",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = SilverMuted.copy(alpha = alpha)
            )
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

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF121521),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.72f)),
        modifier = modifier
            .fillMaxWidth()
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
                        .weight(1f)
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
                color = Color(0xFF0A0C14),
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

            if (!panel.shareText.isNullOrBlank() || thumbFile != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                            AgentThumbnailGenerator.sharePostPackage(
                                context = context,
                                title = panel.title,
                                captionAndTags = panel.shareText ?: panel.subtitle,
                                thumbnailPath = panel.thumbnailPath
                            )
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
