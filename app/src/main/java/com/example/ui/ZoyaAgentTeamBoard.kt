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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.agents.AgentMeetingMessage
import com.example.agents.AgentMemoryEntry
import com.example.agents.AgentTaskItem
import com.example.agents.AgentTaskStatus
import com.example.agents.AgentThumbnailGenerator
import com.example.agents.DailyPostPackage
import com.example.agents.LivePlatformConnectors
import com.example.agents.MeetingDecisionItem
import com.example.agents.ZoyaAgentProfile
import com.example.agents.ZoyaAgentRoster
import com.example.agents.ZoyaAgentTeamManager
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun AgentTaskBoardView(
    dailyPosts: List<DailyPostPackage>,
    tasks: List<AgentTaskItem>,
    decisions: List<MeetingDecisionItem>,
    messages: List<AgentMeetingMessage>,
    agentMemories: Map<String, List<AgentMemoryEntry>> = emptyMap(),
    filterAgentId: String?,
    initialTab: Int = 0,
    isRunningPipeline: Boolean,
    onSelectFilter: (String?) -> Unit,
    onTogglePostPosted: (String) -> Unit,
    onDeletePost: (String) -> Unit,
    onToggleComplete: (String) -> Unit,
    onDeleteTask: (String) -> Unit,
    onPinDecision: (String, String) -> Unit,
    onDeleteDecision: (String) -> Unit,
    onRunDailyPipeline: () -> Unit,
    onRunPreset: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val connState by LivePlatformConnectors.state.collectAsStateWithLifecycle()
    var publishingPostId by remember { mutableStateOf<String?>(null) }
    var generatingVideoPostId by remember { mutableStateOf<String?>(null) }
    var activeTab by remember { mutableIntStateOf(initialTab) } // 0 = Daily Posts, 1 = Handoffs, 2 = Decisions & Log

    LaunchedEffect(initialTab) {
        activeTab = initialTab
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Primary mode tabs: Daily Posts vs Handoffs vs Decisions & Log
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF141524))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            BoardMainTab(
                label = "Posts (${dailyPosts.size})",
                selected = activeTab == 0,
                accent = Color(0xFF38BDF8),
                onClick = { activeTab = 0 },
                modifier = Modifier.weight(1f),
                testTag = "board_tab_daily_posts"
            )
            BoardMainTab(
                label = "Handoffs (${tasks.size})",
                selected = activeTab == 1,
                accent = Color(0xFFA78BFA),
                onClick = { activeTab = 1 },
                modifier = Modifier.weight(1f),
                testTag = "board_tab_handoffs"
            )
            BoardMainTab(
                label = "Decisions (${decisions.size})",
                selected = activeTab == 2,
                accent = EmeraldGlow,
                onClick = { activeTab = 2 },
                modifier = Modifier.weight(1f),
                testTag = "board_tab_decisions"
            )
        }

        if (activeTab == 0) {
            if (dailyPosts.isEmpty()) {
                EmptyDailyPostsCard(
                    isRunningPipeline = isRunningPipeline,
                    onRunDailyPipeline = onRunDailyPipeline,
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF16182A),
                            border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = !isRunningPipeline, onClick = onRunDailyPipeline)
                                .testTag("board_generate_daily_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RocketLaunch,
                                        contentDescription = null,
                                        tint = EmeraldGlow,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (isRunningPipeline) "Team is creating today's batch..." else "Generate New Daily Batch",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = PearlWhite
                                    )
                                }
                                Text(
                                    text = "FB • IG • TikTok • YT",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = EmeraldGlow
                                )
                            }
                        }
                    }

                    items(dailyPosts, key = { it.id }) { post ->
                        DailyPostPackageCard(
                            post = post,
                            fbConnected = connState.fbConnected,
                            isPublishingFb = publishingPostId == post.id,
                            isGeneratingVideo = generatingVideoPostId == post.id,
                            onGenerate10sVideo = {
                                generatingVideoPostId = post.id
                                ZoyaAgentTeamManager.generateReelFromPost(context, post) { res ->
                                    generatingVideoPostId = null
                                    Toast.makeText(
                                        context,
                                        res.getOrElse { it.localizedMessage ?: "10s Reel creation failed" },
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            onPublishFb = {
                                publishingPostId = post.id
                                ZoyaAgentTeamManager.publishPostLiveToFacebook(context, post) { res ->
                                    publishingPostId = null
                                    Toast.makeText(
                                        context,
                                        res.getOrElse { it.localizedMessage ?: "Facebook publish failed" },
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            onTogglePosted = { onTogglePostPosted(post.id) },
                            onShare = {
                                AgentThumbnailGenerator.sharePostPackage(
                                    context = context,
                                    title = post.title,
                                    captionAndTags = post.fullShareText(),
                                    thumbnailPath = post.thumbnailPath
                                )
                            },
                            onCopyScript = {
                                copyAgentOutput(
                                    context,
                                    post.title,
                                    "HOOK: ${post.hook}\n\nSCRIPT:\n${post.script}\n\nEDIT NOTES (Kora):\n${post.editNotes}\n\nCAPTION:\n${post.fullShareText()}"
                                )
                            },
                            onDelete = { onDeletePost(post.id) }
                        )
                    }
                }
            }
        } else if (activeTab == 1) {
            val selectedAgentProfile = filterAgentId?.let { ZoyaAgentRoster.byId(it) }
            val filtered = if (filterAgentId == null) {
                tasks
            } else {
                tasks.filter { it.ownerId == filterAgentId || it.agentId == filterAgentId }
            }
            val selectedMemories = filterAgentId?.let { agentMemories[it].orEmpty() }.orEmpty()

            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    BoardFilterChip(
                        label = "All",
                        selected = filterAgentId == null,
                        accent = Color(0xFFA78BFA),
                        onClick = { onSelectFilter(null) }
                    )
                }
                items(ZoyaAgentRoster.all, key = { it.id }) { agent ->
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

            if (selectedAgentProfile != null) {
                AgentDepartmentMemoryCard(
                    agent = selectedAgentProfile,
                    memories = selectedMemories
                )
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
                        val agent = ZoyaAgentRoster.byId(item.ownerId.ifBlank { item.agentId }) ?: ZoyaAgentRoster.KORA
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
        } else {
            DecisionsAndTranscriptTab(
                decisions = decisions,
                messages = messages,
                onPinDecision = onPinDecision,
                onDeleteDecision = onDeleteDecision,
                onCopyMinutes = {
                    copyAgentOutput(
                        context = context,
                        label = "Zoya Studio Meeting Minutes",
                        text = ZoyaAgentTeamManager.buildExportMinutesText()
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }
}

@Composable
private fun BoardMainTab(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.55f)) else null,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) PearlWhite else SilverMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DailyPostPackageCard(
    post: DailyPostPackage,
    fbConnected: Boolean,
    isPublishingFb: Boolean,
    isGeneratingVideo: Boolean,
    onGenerate10sVideo: () -> Unit,
    onPublishFb: () -> Unit,
    onTogglePosted: () -> Unit,
    onShare: () -> Unit,
    onCopyScript: () -> Unit,
    onDelete: () -> Unit
) {
    val thumbFile = remember(post.thumbnailPath) {
        post.thumbnailPath?.let { File(it) }?.takeIf { it.exists() }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF141524),
        border = BorderStroke(
            width = 1.dp,
            color = if (post.posted) EmeraldGlow.copy(alpha = 0.48f) else Color(0xFFA78BFA).copy(alpha = 0.28f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("daily_post_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top slot & status row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xFF38BDF8).copy(alpha = 0.16f)
                ) {
                    Text(
                        text = post.slotLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color(0xFF38BDF8),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                Text(
                    text = post.handoffChain,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = Color(0xFFC4B5FD),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Real generated thumbnail preview (Mimi -> Kora)
            if (thumbFile != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                ) {
                    AsyncImage(
                        model = thumbFile,
                        contentDescription = "Thumbnail created by Mimi for ${post.title}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Text(
                text = post.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = PearlWhite,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // Platform pills
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                post.platforms.forEach { platform ->
                    val chipColor = when (platform.lowercase()) {
                        "instagram" -> Color(0xFFFB7185)
                        "facebook" -> Color(0xFF38BDF8)
                        "tiktok" -> Color(0xFF2DD4BF)
                        "youtube" -> Color(0xFFEF4444)
                        else -> Color(0xFFA78BFA)
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = chipColor.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = platform,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = chipColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Kora edit & 10s spoken script summary box
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianDeep.copy(alpha = 0.7f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = "Hook: ${post.hook}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = PearlWhite
                )
                if (post.script.isNotBlank()) {
                    Text(
                        text = "10s Script (Voiceover): ${post.script}",
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                        color = EmeraldGlow,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "Kora Edit: ${post.editNotes}",
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                    color = Color(0xFFC4B5FD),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = post.caption,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                    color = SilverMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Action row: 10s Voiced Video, Share, Post FB, Copy Script, Mark Posted, Delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onGenerate10sVideo,
                    enabled = !isGeneratingVideo,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("post_make_10s_video_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MovieCreation,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (isGeneratingVideo) "Making..." else "10s Video",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = onShare,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6D4AFF)),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("post_share_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Share",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1
                    )
                }

                if (fbConnected && !post.posted) {
                    Button(
                        onClick = onPublishFb,
                        enabled = !isPublishingFb,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("post_live_fb_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = "Publish live to Facebook Page",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isPublishingFb) "..." else "Post FB",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }

                IconButton(
                    onClick = onCopyScript,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy script and caption",
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(19.dp)
                    )
                }

                IconButton(
                    onClick = onTogglePosted,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = if (post.posted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = if (post.posted) "Posted" else "Mark posted",
                        tint = if (post.posted) EmeraldGlow else SilverMuted,
                        modifier = Modifier.size(21.dp)
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete post",
                        tint = SilverMuted,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyDailyPostsCard(
    isRunningPipeline: Boolean,
    onRunDailyPipeline: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF141524),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.RocketLaunch,
                    contentDescription = "Daily pipeline",
                    tint = Color(0xFF38BDF8),
                    modifier = Modifier.size(36.dp)
                )
                Text(
                    text = "10s Reels Queue Empty",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite
                )
                Text(
                    text = "Scout writes 10s Sheru Bhai / Koraadi scripts → Aruhi approves → Mimi renders 3D covers → Kora creates 10s voiced MP4 Reels from the exact script → Finn prepares FB, IG, TikTok & YT uploads.",
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                    color = SilverMuted
                )
                Button(
                    onClick = onRunDailyPipeline,
                    enabled = !isRunningPipeline,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6D4AFF)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("empty_run_daily_button")
                ) {
                    Text(
                        text = if (isRunningPipeline) "Team Working..." else "Run Daily Pipeline Now",
                        fontWeight = FontWeight.Bold,
                        color = Color.White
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
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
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
                    contentDescription = "Empty handoffs board",
                    tint = Color(0xFFA78BFA),
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    text = "10s Reels Handoffs Ready",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite
                )
                Text(
                    text = "Watch Scout pass 10s Sheru Bhai & Koraadi scripts to Mimi & Kora, and Kora build voiced 10s MP4 Reels straight from the script.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverMuted
                )
                QuickPresetRow(
                    icon = Icons.Rounded.Schedule,
                    label = "Write 10s Sheru Bhai & Koraadi Script",
                    accent = Color(0xFFFBBF24),
                    onClick = {
                        onRunPreset("Write a funny 10-second Sheru Bhai and Koraadi 3D cartoon Reel script with 0-2.5s hook, 2.5-7.5s clash, and 7.5-10s twist punchline.")
                    }
                )
                QuickPresetRow(
                    icon = Icons.Rounded.MovieCreation,
                    label = "Build 10s Voiced Reel from Written Script",
                    accent = Color(0xFF10B981),
                    onClick = {
                        onRunPreset("Kora: এই লেখা স্ক্রিপ্টে ১০ সেকেন্ডের ভয়েসসহ রিলস ভিডিও তৈরি করো।")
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
private fun AgentDepartmentMemoryCard(
    agent: ZoyaAgentProfile,
    memories: List<AgentMemoryEntry>
) {
    val accent = Color(agent.accentHex)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = accent.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("agent_memory_card_${agent.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = "${agent.name} • ${agent.department}",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = accent
            )
            Text(
                text = "Scope: ${agent.responsibilities.joinToString(" • ")}",
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
                color = PearlWhite.copy(alpha = 0.85f)
            )
            if (memories.isNotEmpty()) {
                Text(
                    text = "Separate Memory (${memories.size}): ${memories.take(2).joinToString(" | ") { "[${it.status}] ${it.summary}" }}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = SilverMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = "Separate Memory: No department runs recorded yet.",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = SilverMuted
                )
            }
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
    } else null
    val thumbFile = remember(task.thumbnailPath) {
        task.thumbnailPath?.let { File(it) }?.takeIf { it.exists() }
    }
    val statusColor = when (task.status) {
        AgentTaskStatus.FAILED -> Color(0xFFF87171)
        AgentTaskStatus.IN_PROGRESS, AgentTaskStatus.QUEUED -> Color(0xFFFBBF24)
        AgentTaskStatus.APPROVED -> Color(0xFFC084FC)
        AgentTaskStatus.HANDED_OFF, AgentTaskStatus.COMPLETED -> EmeraldGlow
    }
    val ownerDisplay = task.ownerName.ifBlank { agent.name }
    val deptDisplay = task.department.ifBlank { agent.department }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF141522),
        border = BorderStroke(
            width = 1.dp,
            color = when (task.status) {
                AgentTaskStatus.FAILED -> Color(0xFFF87171).copy(alpha = 0.55f)
                AgentTaskStatus.COMPLETED, AgentTaskStatus.HANDED_OFF -> EmeraldGlow.copy(alpha = 0.35f)
                else -> accent.copy(alpha = 0.32f)
            }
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
                        text = "Owner: $ownerDisplay • $deptDisplay",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = task.status.name.replace('_', ' '),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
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

            if (!task.failureReason.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFEF4444).copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Aruhi Failure Alert: ${task.failureReason}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFCA5A5),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            if (task.delegatedBy != null || task.handoffFrom != null || task.handoffTo != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!task.delegatedBy.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFC084FC).copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "By ${task.delegatedBy}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = Color(0xFFC084FC),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (task.handoffFrom != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color.White.copy(alpha = 0.08f)
                        ) {
                            Text(
                                text = "From ${task.handoffFrom}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = SilverMuted,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (task.handoffFrom != null && task.handoffTo != null) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    if (task.handoffTo != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = accent.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "Passed to ${task.handoffTo}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = accent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            if (thumbFile != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    AsyncImage(
                        model = thumbFile,
                        contentDescription = "Generated graphic preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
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
private fun DecisionsAndTranscriptTab(
    decisions: List<MeetingDecisionItem>,
    messages: List<AgentMeetingMessage>,
    onPinDecision: (String, String) -> Unit,
    onDeleteDecision: (String) -> Unit,
    onCopyMinutes: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draftDecisionTitle by remember { mutableStateOf("") }
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF141524),
                border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Meeting Decisions (${decisions.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = EmeraldGlow.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onCopyMinutes)
                                .testTag("copy_meeting_minutes_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy meeting minutes",
                                    tint = EmeraldGlow,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Copy Minutes",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = EmeraldGlow
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = draftDecisionTitle,
                            onValueChange = { draftDecisionTitle = it },
                            placeholder = {
                                Text(
                                    text = "Pin a new meeting decision...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SilverMuted
                                )
                            },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = EmeraldGlow,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                focusedTextColor = PearlWhite,
                                unfocusedTextColor = PearlWhite,
                                focusedContainerColor = ObsidianDeep,
                                unfocusedContainerColor = ObsidianDeep
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pin_decision_input")
                        )
                        Button(
                            onClick = {
                                val text = draftDecisionTitle.trim()
                                if (text.isNotEmpty()) {
                                    onPinDecision(text.take(65), text)
                                    draftDecisionTitle = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGlow),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("pin_decision_submit")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BookmarkAdd,
                                contentDescription = "Save decision",
                                tint = Color(0xFF0A0E12),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (decisions.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF141524),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No decisions pinned yet. Say \"Decision: ...\" in the meeting or add one above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverMuted,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(decisions, key = { it.id }) { decision ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF141625),
                    border = BorderStroke(1.dp, Color(0xFFC084FC).copy(alpha = 0.28f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("decision_card_${decision.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = decision.title,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = decision.details,
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                                color = SilverMuted
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${decision.decidedBy} • ${dateFmt.format(Date(decision.timestampMs))}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = Color(0xFFC084FC)
                                )
                                if (!decision.assignedTo.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = EmeraldGlow.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = "→ ${decision.assignedTo}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = EmeraldGlow,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                        IconButton(
                            onClick = { onDeleteDecision(decision.id) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete decision",
                                tint = SilverMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Saved Meeting Transcript (${messages.size})",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = PearlWhite,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        if (messages.isEmpty()) {
            item {
                Text(
                    text = "No conversation recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverMuted,
                    modifier = Modifier.padding(8.dp)
                )
            }
        } else {
            items(messages.asReversed().take(120), key = { it.id }) { msg ->
                TranscriptMessageRow(msg = msg, timeLabel = dateFmt.format(Date(msg.timestampMs)))
            }
        }
    }
}

@Composable
internal fun MeetingHistoryList(
    messages: List<AgentMeetingMessage>,
    modifier: Modifier = Modifier
) {
    val timeFmt = remember { SimpleDateFormat("hh:mm a", Locale.getDefault()) }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 6.dp)
    ) {
        items(messages.takeLast(24).asReversed(), key = { it.id }) { msg ->
            TranscriptMessageRow(msg = msg, timeLabel = timeFmt.format(Date(msg.timestampMs)))
        }
    }
}

@Composable
private fun TranscriptMessageRow(
    msg: AgentMeetingMessage,
    timeLabel: String
) {
    val agent = ZoyaAgentRoster.byId(msg.speakerId)
    val tint = when {
        msg.speakerId == "user" -> Color(0xFF818CF8)
        msg.speakerId == "manager" || msg.speakerId == "aruhi" -> Color(0xFFC084FC)
        agent != null -> Color(agent.accentHex)
        else -> SilverMuted
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(tint.copy(alpha = 0.14f), Color(0xFF141522))
                )
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = if (msg.targetAgentName != null) "${msg.speakerName} → ${msg.targetAgentName}" else msg.speakerName,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (msg.channel == "TEXT") Color(0xFF38BDF8).copy(alpha = 0.15f) else Color(0xFF34D399).copy(alpha = 0.15f)
                ) {
                    Text(
                        text = msg.channel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = if (msg.channel == "TEXT") Color(0xFF38BDF8) else Color(0xFF34D399),
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                if (msg.isDecision) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xFFFBBF24).copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = "DECISION",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = Color(0xFFFBBF24),
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = SilverMuted
            )
        }
        Text(
            text = msg.text,
            style = MaterialTheme.typography.bodySmall,
            color = PearlWhite.copy(alpha = 0.92f)
        )
    }
}

private fun copyAgentOutput(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
}
