package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.agents.AgentMeetingMessage
import com.example.agents.AgentTaskItem
import com.example.agents.ZoyaAgentProfile
import com.example.agents.ZoyaAgentRoster
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted

@Composable
internal fun AgentTaskBoardView(
    tasks: List<AgentTaskItem>,
    filterAgentId: String?,
    onSelectFilter: (String?) -> Unit,
    onToggleComplete: (String) -> Unit,
    onDeleteTask: (String) -> Unit,
    onRunPreset: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val filtered = if (filterAgentId == null) tasks else tasks.filter { it.agentId == filterAgentId }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BoardFilterChip(
                label = "All",
                selected = filterAgentId == null,
                accent = Color(0xFFA78BFA),
                onClick = { onSelectFilter(null) }
            )
            ZoyaAgentRoster.all.forEach { agent ->
                BoardFilterChip(
                    label = agent.name,
                    selected = filterAgentId == agent.id,
                    accent = Color(agent.accentHex),
                    onClick = {
                        onSelectFilter(if (filterAgentId == agent.id) null else agent.id)
                    }
                )
            }
        }

        if (filtered.isEmpty()) {
            EmptyBoardCard(
                onRunPreset = onRunPreset,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    val agent = ZoyaAgentRoster.byId(item.agentId) ?: ZoyaAgentRoster.KORA
                    AgentTaskOutputCard(
                        task = item,
                        agent = agent,
                        onToggleComplete = { onToggleComplete(item.id) },
                        onCopy = { copyAgentOutput(context, item.title, item.output) },
                        onDelete = { onDeleteTask(item.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BoardFilterChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) accent.copy(alpha = 0.22f) else Color(0xFF161726),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) accent.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.08f)
        ),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 11.sp
            ),
            color = if (selected) PearlWhite else SilverMuted,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun EmptyBoardCard(
    onRunPreset: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF141522),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = "Empty task board",
                    tint = Color(0xFFA78BFA),
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    text = "Team Board Ready",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite
                )
                Text(
                    text = "Assign a goal to the team manager. Scout, Kora, Mimi, and Finn will share their work right here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverMuted
                )
                QuickPresetRow(
                    icon = Icons.Rounded.Schedule,
                    label = "Daily 3-Video Content Plan",
                    accent = Color(0xFFFBBF24),
                    onClick = {
                        onRunPreset("Create a daily 3-video content plan for YouTube Shorts, Instagram Reels, TikTok, and Facebook with ideas, scripts, thumbnail text, and posting times.")
                    }
                )
                QuickPresetRow(
                    icon = Icons.Rounded.Forum,
                    label = "Comment & DM Reply Pack",
                    accent = Color(0xFFFB7185),
                    onClick = {
                        onRunPreset("Create a friendly and witty comment and DM reply template pack for my social media followers.")
                    }
                )
            }
        }
    }
}

@Composable
internal fun QuickPresetRow(
    icon: ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = PearlWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun AgentTaskOutputCard(
    task: AgentTaskItem,
    agent: ZoyaAgentProfile,
    onToggleComplete: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = Color(agent.accentHex)
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(agent.avatarRes)
    } else {
        null
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF141522),
        border = BorderStroke(
            width = 1.dp,
            color = if (task.completed) EmeraldGlow.copy(alpha = 0.35f) else accent.copy(alpha = 0.25f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("agent_task_card_${agent.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AsyncImage(
                    model = agent.avatarRes,
                    contentDescription = "${agent.name} avatar",
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, accent.copy(alpha = 0.8f), CircleShape)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${agent.name} • ${agent.role} • ${task.platform}",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onToggleComplete,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = if (task.completed) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = if (task.completed) "Mark incomplete" else "Mark done",
                        tint = if (task.completed) EmeraldGlow else SilverMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianDeep.copy(alpha = 0.65f))
                    .padding(12.dp)
            ) {
                Text(
                    text = task.output,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                    color = PearlWhite.copy(alpha = 0.90f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy output",
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(2.dp))
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete task",
                        tint = SilverMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun MeetingHistoryList(
    messages: List<AgentMeetingMessage>,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 6.dp)
    ) {
        items(messages.takeLast(14), key = { it.id }) { msg ->
            val agent = ZoyaAgentRoster.byId(msg.speakerId)
            val tint = when {
                msg.speakerId == "user" -> Color(0xFF818CF8)
                msg.speakerId == "manager" -> Color(0xFFC084FC)
                agent != null -> Color(agent.accentHex)
                else -> SilverMuted
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(tint.copy(alpha = 0.14f), Color(0xFF141522))
                        )
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = msg.speakerName,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = tint
                )
                Text(
                    text = msg.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = PearlWhite.copy(alpha = 0.90f),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun copyAgentOutput(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
}
