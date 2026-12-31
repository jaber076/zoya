package com.example.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.agents.LivePlatformConnectors
import com.example.agents.ZoyaAgentModelEngine
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.velox.VeloxCampaignVideoItem
import com.example.velox.VeloxControlMode
import com.example.velox.VeloxDailyReport
import com.example.velox.VeloxQualityChecklist
import com.example.velox.VeloxTouchCampaignManager
import com.example.velox.VeloxTouchCatalog
import com.example.velox.VeloxVideoCategory
import com.example.velox.VeloxVideoStatus
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val VeloxObsidian = Color(0xFF07070F)
private val VeloxSurface = Color(0xFF0F0D1D)
private val VeloxCardBg = Color(0xFF141126)
private val VeloxPurple = Color(0xFF9333EA)
private val VeloxPurpleLight = Color(0xFFC084FC)
private val VeloxCyan = Color(0xFF22D3EE)
private val VeloxGreen = Color(0xFF10B981)
private val VeloxAmber = Color(0xFFFBBF24)
private val VeloxRed = Color(0xFFF87171)

@Composable
internal fun VeloxTouchDashboard(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLiveApps: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        VeloxTouchCampaignManager.ensureLoaded(context)
        LivePlatformConnectors.refreshStatus(context)
        VeloxTouchCampaignManager.refreshAnalytics(context)
    }

    val controlMode by VeloxTouchCampaignManager.controlMode.collectAsStateWithLifecycle()
    val officialUrl by VeloxTouchCampaignManager.officialDownloadUrl.collectAsStateWithLifecycle()
    val voiceGender by VeloxTouchCampaignManager.preferredVoiceGender.collectAsStateWithLifecycle()
    val voiceLang by VeloxTouchCampaignManager.preferredVoiceLang.collectAsStateWithLifecycle()
    val realMediaAssets by VeloxTouchCampaignManager.realMediaAssets.collectAsStateWithLifecycle()
    val allVideos by VeloxTouchCampaignManager.videos.collectAsStateWithLifecycle()
    val dailyReports by VeloxTouchCampaignManager.dailyReports.collectAsStateWithLifecycle()
    val liveAnalytics by VeloxTouchCampaignManager.liveAnalytics.collectAsStateWithLifecycle()
    val isRunning by VeloxTouchCampaignManager.isRunningCampaign.collectAsStateWithLifecycle()
    val progressNote by VeloxTouchCampaignManager.progressNote.collectAsStateWithLifecycle()
    val connState by LivePlatformConnectors.state.collectAsStateWithLifecycle()

    val todayKey = remember { VeloxTouchCampaignManager.todayDateKey() }
    val todayVideos = remember(allVideos, todayKey) { allVideos.filter { it.dateKey == todayKey } }
    val generatedCount = todayVideos.size
    val completedQcCount = todayVideos.count { it.qc.coreProductionPassed }
    val awaitingCount = todayVideos.count { it.status == VeloxVideoStatus.AWAITING_APPROVAL }
    val publishedCount = todayVideos.count { it.status == VeloxVideoStatus.PUBLISHED }
    val failedCount = todayVideos.count {
        it.status == VeloxVideoStatus.QC_FAILED || it.status == VeloxVideoStatus.UPLOAD_FAILED
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Queue & Preview, 1 = Calendar, 2 = Analytics & Reports
    var pendingPickKind by remember { mutableStateOf("SCREENSHOT") }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = VeloxTouchCampaignManager.importRealMediaUri(context, uri, pendingPickKind)
                if (res.isSuccess) {
                    val count = res.getOrNull()?.size ?: 1
                    Toast.makeText(
                        context,
                        "Imported $count real ${pendingPickKind.lowercase()} frame(s) for Velox Touch!",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        context,
                        res.exceptionOrNull()?.localizedMessage ?: "Failed to import selected media.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(VeloxObsidian, Color(0xFF100824), Color(0xFF050912))
                )
            )
            .testTag("velox_campaign_center_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter)
        ) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("velox_dashboard_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Studio",
                        tint = PearlWhite
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "VELOX TOUCH CAMPAIGN CENTER",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        ),
                        color = VeloxCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "1080×1920 9:16 AI Gaming Production • $voiceLang (${voiceGender.label})",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = SilverMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("velox_dashboard_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Velox Touch Settings",
                        tint = VeloxPurpleLight
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isRunning) VeloxRed.copy(alpha = 0.22f) else VeloxPurple,
                    border = BorderStroke(1.dp, if (isRunning) VeloxRed else VeloxCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            if (isRunning) {
                                VeloxTouchCampaignManager.stopCampaignRun()
                            } else {
                                VeloxTouchCampaignManager.runDailyTenVideoCampaign(
                                    context = context,
                                    forceManual = true,
                                    onMissingKey = {
                                        Toast.makeText(
                                            context,
                                            "Add your Gemini API Key in Settings first.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        onOpenSettings()
                                    }
                                )
                            }
                        }
                        .testTag("velox_run_campaign_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (isRunning) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Stop campaign",
                                tint = VeloxRed,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Stop",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.RocketLaunch,
                                contentDescription = "Generate 10 videos",
                                tint = PearlWhite,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Run 10/Day",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live Running Progress Banner
                if (isRunning || progressNote.isNotBlank()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = VeloxCardBg,
                            border = BorderStroke(1.dp, if (isRunning) VeloxCyan else VeloxPurple.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (isRunning) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = VeloxCyan
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.VerifiedUser,
                                        contentDescription = null,
                                        tint = VeloxCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = progressNote.ifBlank { "Campaign active..." },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PearlWhite
                                )
                            }
                        }
                    }
                }

                // 6-Tile Executive KPI Grid
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VeloxKpiCard("Today's Target", "10", VeloxPurpleLight, Modifier.weight(1f))
                            VeloxKpiCard("Generated", "$generatedCount", VeloxCyan, Modifier.weight(1f))
                            VeloxKpiCard("QC Passed", "$completedQcCount", VeloxGreen, Modifier.weight(1f))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VeloxKpiCard("Awaiting Approval", "$awaitingCount", VeloxAmber, Modifier.weight(1f))
                            VeloxKpiCard("Published", "$publishedCount", Color(0xFF38BDF8), Modifier.weight(1f))
                            VeloxKpiCard("Failed / Issues", "$failedCount", VeloxRed, Modifier.weight(1f))
                        }
                    }
                }

                // Owner Control Mode Selector
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = VeloxSurface,
                        border = BorderStroke(1.dp, VeloxPurple.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("velox_control_mode_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Owner Control Mode",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VeloxControlMode.entries.forEach { mode ->
                                    val selected = controlMode == mode
                                    val accent = when (mode) {
                                        VeloxControlMode.AUTO -> VeloxGreen
                                        VeloxControlMode.APPROVAL -> VeloxCyan
                                        VeloxControlMode.MANUAL -> VeloxAmber
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) accent.copy(alpha = 0.22f) else VeloxObsidian,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) accent else Color.White.copy(alpha = 0.12f)
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                VeloxTouchCampaignManager.setControlMode(context, mode)
                                                Toast.makeText(context, "${mode.label} active", Toast.LENGTH_SHORT).show()
                                            }
                                            .testTag("velox_mode_${mode.name.lowercase()}")
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 9.dp)
                                        ) {
                                            Text(
                                                text = mode.label,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 10.sp
                                                ),
                                                color = if (selected) accent else SilverMuted,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = controlMode.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = SilverMuted
                            )
                        }
                    }
                }

                // 4-Platform Connection Strip + Official Download Link Status
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = VeloxSurface,
                        border = BorderStroke(1.dp, VeloxCyan.copy(alpha = 0.30f)),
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
                                    text = "Multi-Platform Live Status",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = PearlWhite
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = VeloxCyan.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, VeloxCyan.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(50))
                                        .clickable(onClick = onOpenLiveApps)
                                        .testTag("velox_open_live_apps_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Hub,
                                            contentDescription = "Manage Live Platforms",
                                            tint = VeloxCyan,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Connect APIs",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = VeloxCyan
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PlatformConnectionBadge(
                                    name = "TikTok",
                                    connected = connState.tiktokHasToken,
                                    note = when {
                                        connState.tiktokHasToken -> "API Ready"
                                        connState.tiktokConnected -> "Direct Share"
                                        else -> "Not Connected"
                                    }
                                )
                                PlatformConnectionBadge(
                                    name = "Facebook",
                                    connected = connState.fbConnected,
                                    note = if (connState.fbConnected) connState.fbPageName.ifBlank { "Live" } else "Not Connected"
                                )
                                PlatformConnectionBadge(
                                    name = "Instagram",
                                    connected = connState.igConnected,
                                    note = if (connState.igConnected) "API (HTTPS req)" else "Direct Share"
                                )
                                PlatformConnectionBadge(
                                    name = "YouTube",
                                    connected = connState.youtubeReady,
                                    note = if (connState.youtubeReady) "Shorts API Ready" else "Not Connected"
                                )
                            }

                            val hasValidLink = VeloxTouchCampaignManager.isValidOfficialDownloadUrl(officialUrl)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (hasValidLink) VeloxGreen.copy(alpha = 0.12f) else VeloxAmber.copy(alpha = 0.12f),
                                border = BorderStroke(
                                    1.dp,
                                    if (hasValidLink) VeloxGreen.copy(alpha = 0.4f) else VeloxAmber.copy(alpha = 0.45f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(onClick = onOpenSettings)
                                    .testTag("velox_official_link_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Link,
                                        contentDescription = null,
                                        tint = if (hasValidLink) VeloxGreen else VeloxAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (hasValidLink) {
                                            "Official Download Link: $officialUrl"
                                        } else {
                                            "Official Download Link Not Set — Tap to configure in Settings (never faked)"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (hasValidLink) Color(0xFFA7F3D0) else Color(0xFFFDE68A),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                // Real Velox Touch App Screenshots & Gameplay Media Importer (Zero-Permission Photo Picker)
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = VeloxSurface,
                        border = BorderStroke(1.dp, VeloxPurple.copy(alpha = 0.40f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("velox_real_media_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Real App Screenshots & Licensed Gameplay (${realMediaAssets.size})",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = "Kora blends your real Velox Touch screenshots & gameplay clips directly into 1080×1920 MP4 scenes (zero fake app UI).",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = SilverMuted
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = VeloxPurple.copy(alpha = 0.22f),
                                    border = BorderStroke(1.dp, VeloxPurpleLight.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            pendingPickKind = "SCREENSHOT"
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        }
                                        .testTag("velox_pick_screenshot_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AddPhotoAlternate,
                                            contentDescription = "Add real Velox Touch screenshot",
                                            tint = VeloxPurpleLight,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "App Screenshot",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = PearlWhite
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = VeloxCyan.copy(alpha = 0.16f),
                                    border = BorderStroke(1.dp, VeloxCyan.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            pendingPickKind = "GAMEPLAY"
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                            )
                                        }
                                        .testTag("velox_pick_gameplay_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MovieCreation,
                                            contentDescription = "Add gameplay footage or frame",
                                            tint = VeloxCyan,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Gameplay Clip/Img",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = PearlWhite
                                        )
                                    }
                                }
                            }

                            if (realMediaAssets.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    realMediaAssets.forEach { media ->
                                        Box(
                                            modifier = Modifier
                                                .size(68.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .border(
                                                    1.dp,
                                                    if (media.kind == "SCREENSHOT") VeloxPurpleLight else VeloxCyan,
                                                    RoundedCornerShape(10.dp)
                                                )
                                        ) {
                                            AsyncImage(
                                                model = File(media.path),
                                                contentDescription = media.label,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(2.dp)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .clickable {
                                                        VeloxTouchCampaignManager.removeRealMediaAsset(context, media.id)
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Remove real asset",
                                                    tint = VeloxRed,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3 Dashboard Section Tabs
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val tabs = listOf(
                            Triple(0, "Queue (${todayVideos.size}/10)", Icons.Rounded.VideoLibrary),
                            Triple(1, "Calendar", Icons.Rounded.CalendarMonth),
                            Triple(2, "Analytics & QC", Icons.Rounded.Analytics)
                        )
                        tabs.forEach { (idx, label, icon) ->
                            val selected = selectedTab == idx
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) VeloxPurple.copy(alpha = 0.30f) else VeloxSurface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) VeloxCyan else Color.White.copy(alpha = 0.12f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { selectedTab = idx }
                                    .testTag("velox_tab_$idx")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = if (selected) VeloxCyan else SilverMuted,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 10.5.sp
                                        ),
                                        color = if (selected) PearlWhite else SilverMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Tab Content
                when (selectedTab) {
                    0 -> {
                        if (allVideos.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = VeloxCardBg,
                                    border = BorderStroke(1.dp, VeloxPurple.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MovieCreation,
                                            contentDescription = null,
                                            tint = VeloxCyan,
                                            modifier = Modifier.size(34.dp)
                                        )
                                        Text(
                                            text = "No Velox Touch Videos Produced Today Yet",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = PearlWhite
                                        )
                                        Text(
                                            text = "Tap 'Run 10/Day' above to have Scout research trends, Mimi design Purple/Black/Cyan thumbnails, Kora render 1080×1920 9:16 voiced MP4s, and Finn prepare 4-platform metadata.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted
                                        )
                                        Button(
                                            onClick = {
                                                VeloxTouchCampaignManager.runDailyTenVideoCampaign(
                                                    context = context,
                                                    forceManual = true,
                                                    onMissingKey = {
                                                        Toast.makeText(
                                                            context,
                                                            "Add Gemini API Key in Studio Settings first.",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                        onOpenSettings()
                                                    }
                                                )
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = VeloxPurple),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("velox_empty_generate_button")
                                        ) {
                                            Text("Generate 10 Velox Touch Videos", fontWeight = FontWeight.Bold, color = Color.White)
                                        }
                                    }
                                }
                            }
                        } else {
                            items(allVideos, key = { it.id }) { item ->
                                VeloxVideoProductionCard(
                                    item = item,
                                    onPlay = {
                                        val path = item.videoPath
                                        if (path.isNullOrBlank() || !File(path).exists()) {
                                            Toast.makeText(context, "MP4 file missing — tap Retry to re-render.", Toast.LENGTH_SHORT).show()
                                        } else {
                                            ZoyaAgentModelEngine.openMediaFile(context, path, "video/mp4")
                                        }
                                    },
                                    onShare = {
                                        val path = item.videoPath
                                        if (path.isNullOrBlank() || !File(path).exists()) {
                                            Toast.makeText(context, "No MP4 file to share.", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val firstCap = item.platformStates.firstOrNull()?.caption ?: item.title
                                            ZoyaAgentModelEngine.shareMediaFile(context, path, "video/mp4", firstCap)
                                        }
                                    },
                                    onTikTokDirectShare = {
                                        val ttCap = item.platformStates.firstOrNull { it.platform == "TikTok" }?.let {
                                            "${it.caption}\n${it.hashtags}".trim()
                                        } ?: item.title
                                        val msg = LivePlatformConnectors.openTikTokToPost(
                                            context = context,
                                            caption = ttCap,
                                            mediaPath = item.videoPath,
                                            mimeType = "video/mp4"
                                        )
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    },
                                    onApproveAndPublish = { platformFilter ->
                                        VeloxTouchCampaignManager.approveAndPublishVideo(
                                            context = context,
                                            itemId = item.id,
                                            targetPlatform = platformFilter
                                        ) { msg ->
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }
                                    },
                                    onRetry = {
                                        VeloxTouchCampaignManager.retryVideoProduction(context, item.id) { msg ->
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onDelete = {
                                        VeloxTouchCampaignManager.deleteVideo(context, item.id)
                                    }
                                )
                            }
                        }
                    }

                    1 -> {
                        items(VeloxVideoCategory.entries, key = { it.name }) { category ->
                            val matchedToday = todayVideos.firstOrNull { it.category == category }
                            VeloxCalendarSlotCard(category = category, todayItem = matchedToday)
                        }
                    }

                    2 -> {
                        // Live Multi-Platform Analytics Card (Real API only)
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = VeloxCardBg,
                                border = BorderStroke(1.dp, VeloxCyan.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("velox_live_analytics_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Live Platform Analytics (Real API Only)",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                color = VeloxCyan
                                            )
                                            val updatedLabel = liveAnalytics?.fetchedAtMs?.let {
                                                "Updated ${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(it))}"
                                            } ?: "Zero fabricated metrics"
                                            Text(
                                                text = updatedLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SilverMuted
                                            )
                                        }
                                        IconButton(
                                            onClick = { VeloxTouchCampaignManager.refreshAnalytics(context) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("velox_refresh_analytics_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = "Refresh live analytics",
                                                tint = VeloxCyan
                                            )
                                        }
                                    }

                                    AnalyticsLine("Facebook Page", liveAnalytics?.facebookStatus ?: "Tap refresh to check Facebook Graph API")
                                    AnalyticsLine("YouTube Channel", liveAnalytics?.youtubeStatus ?: "Tap refresh to check YouTube Data API")
                                    AnalyticsLine("Instagram", liveAnalytics?.instagramStatus ?: "Tap refresh to check Instagram Graph API")
                                    AnalyticsLine("TikTok", liveAnalytics?.tiktokStatus ?: "Tap refresh to check TikTok API")
                                }
                            }
                        }

                        // Daily Reports (Scout Research + Aruhi QC + Upload Logs)
                        if (dailyReports.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = VeloxSurface,
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Daily Scout research & Finn upload reports will appear here after your first campaign run.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverMuted,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        } else {
                            items(dailyReports, key = { it.dateKey }) { report ->
                                VeloxDailyReportCard(report)
                            }
                        }

                        // Verified 13 Velox Touch Features Reference
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = VeloxSurface,
                                border = BorderStroke(1.dp, VeloxPurple.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Verified Velox Touch Features (Marketing Rules)",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = VeloxPurpleLight
                                    )
                                    VeloxTouchCatalog.VERIFIED_FEATURES.forEach { feat ->
                                        Text(
                                            text = if (feat.deviceDependent) {
                                                "• ${feat.name} (Device/Shizuku dependent) — ${feat.summary}"
                                            } else {
                                                "• ${feat.name} — ${feat.summary}"
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                                            color = SilverMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VeloxKpiCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = VeloxCardBg,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.38f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                color = accent,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = SilverMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PlatformConnectionBadge(
    name: String,
    connected: Boolean,
    note: String
) {
    val accent = if (connected) VeloxGreen else Color(0xFF94A3B8)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.42f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Column {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                    color = PearlWhite
                )
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = accent,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun VeloxVideoProductionCard(
    item: VeloxCampaignVideoItem,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onTikTokDirectShare: () -> Unit,
    onApproveAndPublish: (String?) -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val statusAccent = when (item.status) {
        VeloxVideoStatus.PUBLISHED -> VeloxGreen
        VeloxVideoStatus.AWAITING_APPROVAL -> VeloxCyan
        VeloxVideoStatus.QC_FAILED, VeloxVideoStatus.UPLOAD_FAILED -> VeloxRed
        VeloxVideoStatus.GENERATING, VeloxVideoStatus.QUEUED, VeloxVideoStatus.PUBLISHING -> VeloxAmber
    }
    val thumbFile = remember(item.thumbnailPath) { item.thumbnailPath?.let { File(it) }?.takeIf { it.exists() } }
    val videoFile = remember(item.videoPath) { item.videoPath?.let { File(it) }?.takeIf { it.exists() } }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = VeloxCardBg,
        border = BorderStroke(1.dp, statusAccent.copy(alpha = 0.48f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("velox_video_card_${item.indexInDay}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(56.dp)
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(VeloxObsidian)
                        .border(1.dp, VeloxPurple.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .clickable { onPlay() },
                    contentAlignment = Alignment.Center
                ) {
                    if (thumbFile != null) {
                        AsyncImage(
                            model = thumbFile,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.62f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Preview video",
                            tint = VeloxCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "#${item.indexInDay} • ${item.scheduledSlotLabel}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            ),
                            color = VeloxCyan
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = statusAccent.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = item.status.name.replace('_', ' '),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp
                                ),
                                color = statusAccent,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${item.category.title} • ${item.width}×${item.height} • ${item.durationSec.toInt()}s • ${item.voiceGender.label} (${item.voiceLanguage})",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = SilverMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.usedRealAppMedia) {
                        Text(
                            text = "Real Velox Touch App Screenshot/Gameplay Included",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                            color = VeloxPurpleLight
                        )
                    }
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete video item",
                        tint = SilverMuted.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (item.statusNote.isNotBlank()) {
                Text(
                    text = item.statusNote,
                    style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
                    color = if (item.status == VeloxVideoStatus.QC_FAILED || item.status == VeloxVideoStatus.UPLOAD_FAILED) {
                        Color(0xFFFCA5A5)
                    } else {
                        SilverMuted
                    }
                )
            }

            // Quality Control & Details toggle
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = VeloxObsidian,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { expanded = !expanded }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (item.qc.passedAll) {
                            "QC Verified: 8/8 Checks Passed"
                        } else if (item.qc.coreProductionPassed) {
                            "Production QC Passed (7/7) • Check Download Link"
                        } else {
                            "QC Failed (${item.qc.issues.size} issue${if (item.qc.issues.size == 1) "" else "s"})"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (item.qc.coreProductionPassed) VeloxGreen else VeloxRed
                    )
                    Text(
                        text = if (expanded) "Hide Details" else "Script, QC & 4 Platforms",
                        style = MaterialTheme.typography.labelSmall,
                        color = VeloxCyan
                    )
                }
            }

            if (expanded) {
                VeloxQcChecklistPanel(qc = item.qc)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = VeloxObsidian,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Scout Reasoning: ${item.scoutReasoning}",
                            style = MaterialTheme.typography.labelSmall,
                            color = VeloxPurpleLight
                        )
                        Text(
                            text = "Script (${item.voiceLanguage}): ${item.script}",
                            style = MaterialTheme.typography.bodySmall,
                            color = PearlWhite
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.platformStates.forEach { ps ->
                        val pColor = when (ps.status) {
                            "PUBLISHED" -> VeloxGreen
                            "FAILED" -> VeloxRed
                            else -> VeloxCyan
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = VeloxObsidian,
                            border = BorderStroke(1.dp, pColor.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(9.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${ps.platform} • ${ps.status}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = pColor
                                    )
                                    if (ps.status != "PUBLISHED" && item.qc.coreProductionPassed) {
                                        Text(
                                            text = if (ps.platform == "TikTok" || ps.platform == "Instagram Reels") "Upload / Direct" else "Publish",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = VeloxCyan,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable {
                                                    if (ps.platform == "TikTok") onTikTokDirectShare()
                                                    else onApproveAndPublish(ps.platform)
                                                }
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${ps.caption}\n${ps.hashtags}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SilverMuted,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (ps.detail.isNotBlank()) {
                                    Text(
                                        text = ps.detail,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                        color = pColor
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Action Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (videoFile != null) {
                    VeloxActionChip(
                        label = "Play",
                        icon = Icons.Rounded.PlayArrow,
                        accent = VeloxCyan,
                        onClick = onPlay,
                        modifier = Modifier.weight(1f)
                    )
                    VeloxActionChip(
                        label = "Share",
                        icon = Icons.Rounded.Share,
                        accent = Color(0xFF38BDF8),
                        onClick = onShare,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (item.qc.coreProductionPassed && item.status != VeloxVideoStatus.PUBLISHED) {
                    VeloxActionChip(
                        label = "Publish",
                        icon = Icons.Rounded.CloudUpload,
                        accent = VeloxGreen,
                        onClick = { onApproveAndPublish(null) },
                        modifier = Modifier.weight(1f)
                    )
                }
                VeloxActionChip(
                    label = "Retry",
                    icon = Icons.Rounded.Refresh,
                    accent = VeloxPurpleLight,
                    onClick = onRetry,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun VeloxQcChecklistPanel(qc: VeloxQualityChecklist) {
    val rows = listOf(
        "1080×1920 9:16 Video Integrity" to qc.videoIntegrityOk,
        "Spoken Voiceover Audio Track" to qc.audioQualityOk,
        "Subtitles & Script Completeness" to qc.subtitleAccuracyOk,
        "Velox Touch Brand Presence" to qc.brandConsistencyOk,
        "Honest Feature Accuracy (No Overclaim)" to qc.featureAccuracyOk,
        "Zero Duplicate Topic/Script" to qc.noDuplicateOk,
        "4-Platform Metadata Readiness" to qc.platformCompatibilityOk,
        "Official Download Link Verified" to qc.downloadLinkOk
    )
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = VeloxObsidian,
        border = BorderStroke(1.dp, VeloxPurple.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            rows.forEach { (title, ok) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = if (ok) VeloxGreen else VeloxRed,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (ok) PearlWhite else Color(0xFFFCA5A5)
                    )
                }
            }
        }
    }
}

@Composable
private fun VeloxActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.44f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                color = PearlWhite,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun VeloxCalendarSlotCard(
    category: VeloxVideoCategory,
    todayItem: VeloxCampaignVideoItem?
) {
    val accent = when (todayItem?.status) {
        VeloxVideoStatus.PUBLISHED -> VeloxGreen
        VeloxVideoStatus.AWAITING_APPROVAL -> VeloxCyan
        VeloxVideoStatus.QC_FAILED, VeloxVideoStatus.UPLOAD_FAILED -> VeloxRed
        VeloxVideoStatus.GENERATING, VeloxVideoStatus.QUEUED, VeloxVideoStatus.PUBLISHING -> VeloxAmber
        null -> Color(0xFF64748B)
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = VeloxSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.38f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${category.index}",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = accent
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${category.defaultSlot} • ${category.title}",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite
                )
                Text(
                    text = category.focusSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = SilverMuted
                )
            }
            Text(
                text = todayItem?.status?.name?.replace('_', ' ') ?: "PENDING",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 9.5.sp),
                color = accent
            )
        }
    }
}

@Composable
private fun AnalyticsLine(platform: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = platform,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = VeloxPurpleLight
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = PearlWhite
        )
    }
}

@Composable
private fun VeloxDailyReportCard(report: VeloxDailyReport) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = VeloxSurface,
        border = BorderStroke(1.dp, VeloxPurple.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "Daily Report • ${report.dateKey} (${report.generatedCount}/${report.targetCount})",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = VeloxCyan
            )
            Text(
                text = "QC Passed: ${report.completedCount} • Awaiting Approval: ${report.awaitingApprovalCount} • Published: ${report.publishedCount} • Failed: ${report.failedCount}",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = PearlWhite
            )
            if (report.scoutTrendSummary.isNotBlank()) {
                Text(
                    text = "Scout Trend Research: ${report.scoutTrendSummary}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverMuted
                )
            }
            if (report.aruhiQcSummary.isNotBlank()) {
                Text(
                    text = "Aruhi QC Audit: ${report.aruhiQcSummary}",
                    style = MaterialTheme.typography.bodySmall,
                    color = VeloxPurpleLight
                )
            }
            if (report.uploadSummary.isNotBlank()) {
                Text(
                    text = report.uploadSummary,
                    style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                    color = SilverMuted
                )
            }
        }
    }
}
