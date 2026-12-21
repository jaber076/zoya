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
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.update.GitHubReleaseInfo
import com.example.update.InAppDownloadState
import com.example.update.UpdateCheckResult
import com.example.update.ZoyaInAppUpdateManager

@Composable
fun AppUpdateCardDialog(
    result: UpdateCheckResult,
    downloadState: InAppDownloadState = InAppDownloadState.Idle,
    lastCheckedAtMs: Long = 0L,
    autoCheckEnabled: Boolean = true,
    onToggleAutoCheck: (Boolean) -> Unit = {},
    onCheckNow: () -> Unit,
    onStartDownload: (GitHubReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenUrl: (String) -> Unit,
    onSkipVersion: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val release = (result as? UpdateCheckResult.Success)?.release?.takeIf { it.isUpdateAvailable }
    val isUpdateReady = release != null
    val isMandatory = release?.isMandatory == true
    val isLoading = result is UpdateCheckResult.Loading
    val isError = result is UpdateCheckResult.Error || downloadState is InAppDownloadState.Failed
    val isDownloading = downloadState is InAppDownloadState.Starting || downloadState is InAppDownloadState.Downloading
    val isDownloaded = downloadState is InAppDownloadState.Downloaded

    val accent = when {
        isDownloaded -> EmeraldGlow
        isError -> CrimsonSoft
        isMandatory -> CrimsonSoft
        isDownloading -> SkyGlowLight
        isUpdateReady -> ChampagneGold
        isLoading -> SkyGlowLight
        else -> EmeraldGlow
    }

    val orbitTransition = rememberInfiniteTransition(label = "updateOrbit120fps")
    val orbitAngle by orbitTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isLoading || isDownloading) 1400 else 6500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbitAngle"
    )
    val emblemPulse by orbitTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "emblemPulse"
    )

    Dialog(
        onDismissRequest = { if (!isMandatory) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isMandatory,
            dismissOnClickOutside = !isMandatory
        )
    ) {
        ZoyaDialogEntranceContainer(
            accent = accent,
            onDismiss = { if (!isMandatory) onDismiss() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Orbital Rotating Emblem Badge
                Box(
                    modifier = Modifier.size(80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { rotationZ = orbitAngle }
                    ) {
                        val strokePx = 2.6.dp.toPx()
                        drawArc(
                            brush = Brush.sweepGradient(
                                listOf(
                                    Color.Transparent,
                                    accent.copy(alpha = 0.95f),
                                    SkyGlowLight.copy(alpha = 0.65f),
                                    Color.Transparent
                                )
                            ),
                            startAngle = 0f,
                            sweepAngle = 250f,
                            useCenter = false,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .graphicsLayer {
                                scaleX = emblemPulse
                                scaleY = emblemPulse
                            }
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        accent.copy(alpha = 0.30f),
                                        ObsidianElevated.copy(alpha = 0.90f)
                                    )
                                )
                            )
                            .border(1.2.dp, accent.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                isDownloaded -> Icons.Rounded.CheckCircle
                                isMandatory -> Icons.Rounded.WarningAmber
                                isDownloading -> Icons.Rounded.Download
                                isUpdateReady -> Icons.Rounded.SystemUpdate
                                isLoading -> Icons.Rounded.AutoAwesome
                                isError -> Icons.Rounded.Info
                                else -> Icons.Rounded.VerifiedUser
                            },
                            contentDescription = "App update status",
                            tint = accent,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                // Header Title
                Text(
                    text = if (isMandatory) "Required Update" else "In-App Update",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 25.sp,
                        brush = Brush.horizontalGradient(
                            if (isMandatory) {
                                listOf(PearlWhite, CrimsonSoft, ChampagneGold)
                            } else {
                                listOf(PearlWhite, SkyGlowLight, ChampagneGold)
                            }
                        )
                    ),
                    textAlign = TextAlign.Center
                )

                // Version Capsule + Source Pill
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ObsidianDeep.copy(alpha = 0.72f),
                    border = BorderStroke(
                        1.dp,
                        Brush.horizontalGradient(
                            listOf(accent.copy(alpha = 0.50f), PearlWhite.copy(alpha = 0.10f))
                        )
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Text(
                            text = if (release != null) {
                                "v${BuildConfig.VERSION_NAME}  →  ${release.tagName}"
                            } else {
                                "BUILD v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            ),
                            color = PearlWhite
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = accent.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = when {
                                    isDownloaded -> "READY"
                                    isMandatory -> "REQUIRED"
                                    isDownloading -> "DL"
                                    isUpdateReady -> "NEW"
                                    isLoading -> "SYNC"
                                    isError -> "RETRY"
                                    else -> "LATEST"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.7.sp
                                ),
                                color = accent,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Meta Info Row (source, size, last checked)
                if (release != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UpdateMetaBadge(label = release.source)
                        release.apkSizeBytes?.let { bytes ->
                            UpdateMetaBadge(label = ZoyaInAppUpdateManager.formatBytes(bytes))
                        }
                        release.publishedDate?.takeIf { it.isNotBlank() }?.let { date ->
                            UpdateMetaBadge(label = date)
                        }
                    }
                }

                // Main Frosted Status & Changelog Card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianDeep.copy(alpha = 0.56f),
                    border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 190.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        when (result) {
                            UpdateCheckResult.Idle -> {
                                Text(
                                    text = "Notun version ba feature esheche kina check korte niche tap koro.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SilverMuted,
                                    textAlign = TextAlign.Center
                                )
                            }

                            UpdateCheckResult.Loading -> {
                                Text(
                                    text = "Zoya server o GitHub release check kora hochhe...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SkyGlowLight,
                                    textAlign = TextAlign.Center
                                )
                            }

                            is UpdateCheckResult.Success -> {
                                val r = result.release
                                if (r.isUpdateAvailable) {
                                    Text(
                                        text = if (r.isMandatory) {
                                            "Mandatory update available: ${r.tagName}"
                                        } else {
                                            "Notun update ready: ${r.tagName}"
                                        },
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (r.isMandatory) CrimsonSoft else ChampagneGold,
                                        textAlign = TextAlign.Center
                                    )
                                    if (r.title.isNotBlank() && !r.title.equals("Zoya ${r.tagName}", ignoreCase = true)) {
                                        Text(
                                            text = r.title,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = SkyGlowLight,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                    if (r.releaseNotes.isNotBlank()) {
                                        Text(
                                            text = r.releaseNotes,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = PearlWhite.copy(alpha = 0.90f),
                                            textAlign = TextAlign.Start,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "Sobcheye latest version cholche",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = EmeraldGlow,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "Tumi already Zoya-r latest build e acho.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SilverMuted,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            is UpdateCheckResult.NoReleases -> {
                                Text(
                                    text = "Sobcheye latest version cholche",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = EmeraldGlow,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "Tumi already Zoya-r latest build e acho.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SilverMuted,
                                    textAlign = TextAlign.Center
                                )
                            }

                            is UpdateCheckResult.Error -> {
                                Text(
                                    text = result.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CrimsonSoft,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // Live In-App Download Progress Panel
                AnimatedVisibility(
                    visible = downloadState !is InAppDownloadState.Idle,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    InAppDownloadProgressCard(
                        downloadState = downloadState,
                        accent = accent
                    )
                }

                // Primary Action Button Area
                when {
                    downloadState is InAppDownloadState.Downloaded -> {
                        SoftClayUpdateActionButton(
                            label = "Downloads Khule Install Koro",
                            icon = Icons.Rounded.FolderOpen,
                            accent = EmeraldGlow,
                            fillWidth = true,
                            onClick = onOpenDownloads
                        )
                        if (release != null) {
                            TextButton(
                                onClick = { onOpenUrl(release.htmlUrl) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("update_open_release_page_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInBrowser,
                                    contentDescription = "Open release page",
                                    tint = SkyGlowLight,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Release Page Kholo",
                                    color = SkyGlowLight,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }

                    isDownloading -> {
                        SoftClayUpdateActionButton(
                            label = "Cancel Download",
                            icon = Icons.Rounded.Close,
                            accent = CrimsonSoft,
                            fillWidth = true,
                            onClick = onCancelDownload
                        )
                    }

                    release != null -> {
                        val hasDirectApk = !release.apkDownloadUrl.isNullOrBlank()
                        SoftClayUpdateActionButton(
                            label = when {
                                downloadState is InAppDownloadState.Failed && hasDirectApk -> "Retry Download"
                                hasDirectApk -> "Update Download Koro"
                                else -> "Release Page Kholo"
                            },
                            icon = if (hasDirectApk) Icons.Rounded.Download else Icons.Rounded.OpenInBrowser,
                            accent = if (isMandatory) CrimsonSoft else EmeraldGlow,
                            fillWidth = true,
                            onClick = {
                                if (hasDirectApk) {
                                    onStartDownload(release)
                                } else {
                                    onOpenUrl(release.htmlUrl)
                                }
                            }
                        )

                        if (hasDirectApk) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isMandatory) Arrangement.Center else Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { onOpenUrl(release.htmlUrl) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("update_browser_fallback_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.OpenInBrowser,
                                        contentDescription = "Open in browser",
                                        tint = SkyGlowLight,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Browser",
                                        color = SkyGlowLight,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }

                                if (!isMandatory) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(
                                            onClick = { onSkipVersion(release.tagName) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("update_skip_version_button")
                                        ) {
                                            Text(
                                                text = "Skip",
                                                color = SilverMuted,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                        TextButton(
                                            onClick = onDismiss,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("update_later_button")
                                        ) {
                                            Text(
                                                text = "Later",
                                                color = PearlWhite.copy(alpha = 0.85f),
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                            )
                                        }
                                    }
                                }
                            }
                        } else if (!isMandatory) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                TextButton(
                                    onClick = { onSkipVersion(release.tagName) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text("Skip ${release.tagName}", color = SilverMuted, style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(
                                    onClick = onDismiss,
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text("Later", color = PearlWhite, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    else -> {
                        SoftClayUpdateActionButton(
                            label = if (isLoading) "Checking..." else "Update Check Koro",
                            icon = Icons.Rounded.Refresh,
                            accent = if (isError) CrimsonSoft else SkyGlowLight,
                            fillWidth = true,
                            enabled = !isLoading,
                            onClick = onCheckNow
                        )
                    }
                }

                // Auto-check toggle & last checked footer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-check updates",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = PearlWhite.copy(alpha = 0.88f)
                        )
                        Text(
                            text = "Last checked: ${ZoyaInAppUpdateManager.formatLastChecked(lastCheckedAtMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverMuted
                        )
                    }

                    Switch(
                        checked = autoCheckEnabled,
                        onCheckedChange = onToggleAutoCheck,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianDeep,
                            checkedTrackColor = SkyGlowLight,
                            uncheckedThumbColor = SilverMuted,
                            uncheckedTrackColor = ObsidianDeep,
                            uncheckedBorderColor = PearlWhite.copy(alpha = 0.2f)
                        ),
                        modifier = Modifier.testTag("update_auto_check_toggle")
                    )
                }
            }
        }
    }
}

@Composable
private fun InAppDownloadProgressCard(
    downloadState: InAppDownloadState,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianDeep.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (downloadState) {
                InAppDownloadState.Idle -> {}
                InAppDownloadState.Starting -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Starting secure download...",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = SkyGlowLight
                        )
                    }
                    LinearProgressIndicator(
                        color = SkyGlowLight,
                        trackColor = PearlWhite.copy(alpha = 0.10f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }

                is InAppDownloadState.Downloading -> {
                    val animProgress by animateFloatAsState(
                        targetValue = (downloadState.percent / 100f).coerceIn(0f, 1f),
                        animationSpec = tween(250),
                        label = "dl_progress"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Downloading... ${downloadState.percent}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = SkyGlowLight
                        )
                        Text(
                            text = ZoyaInAppUpdateManager.formatSpeed(downloadState.speedBytesPerSec),
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverMuted
                        )
                    }
                    if (downloadState.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { animProgress },
                            color = SkyGlowLight,
                            trackColor = PearlWhite.copy(alpha = 0.12f),
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(50))
                        )
                        Text(
                            text = "${ZoyaInAppUpdateManager.formatBytes(downloadState.downloadedBytes)} / ${ZoyaInAppUpdateManager.formatBytes(downloadState.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverMuted
                        )
                    } else {
                        LinearProgressIndicator(
                            color = SkyGlowLight,
                            trackColor = PearlWhite.copy(alpha = 0.12f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(50))
                        )
                    }
                }

                is InAppDownloadState.Downloaded -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Download complete",
                            tint = EmeraldGlow,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Saved to Downloads: ${downloadState.displayFileName}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = EmeraldGlow,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${ZoyaInAppUpdateManager.formatBytes(downloadState.totalBytes)} • Tap niche Downloads e giye install koro",
                                style = MaterialTheme.typography.labelSmall,
                                color = SilverMuted
                            )
                        }
                    }
                }

                is InAppDownloadState.Failed -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Download error",
                            tint = CrimsonSoft,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = downloadState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = CrimsonSoft,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateMetaBadge(label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = ObsidianDeep.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = SilverMuted,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            maxLines = 1
        )
    }
}

@Composable
fun InAppUpdateBanner(
    versionTag: String,
    isMandatory: Boolean,
    downloadState: InAppDownloadState,
    onOpenUpdate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (isMandatory) CrimsonSoft else ChampagneGold
    val subtitle = when (downloadState) {
        is InAppDownloadState.Downloading -> "Downloading update... ${downloadState.percent}%"
        is InAppDownloadState.Downloaded -> "Ready in Downloads — tap to install"
        is InAppDownloadState.Starting -> "Starting update download..."
        else -> if (isMandatory) "Required update — tap to update now" else "Tap to view what's new & download"
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        accent.copy(alpha = 0.18f),
                        ObsidianElevated.copy(alpha = 0.94f),
                        ObsidianDeep.copy(alpha = 0.96f)
                    )
                ),
                RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onOpenUpdate)
            .testTag("in_app_update_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.18f))
                    .border(1.dp, accent.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (downloadState is InAppDownloadState.Downloaded) {
                        Icons.Rounded.CheckCircle
                    } else {
                        Icons.Rounded.SystemUpdate
                    },
                    contentDescription = "Update available",
                    tint = accent,
                    modifier = Modifier.size(19.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Zoya $versionTag Available",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = SilverMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isMandatory) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("in_app_update_banner_dismiss")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss update banner",
                        tint = SilverMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
