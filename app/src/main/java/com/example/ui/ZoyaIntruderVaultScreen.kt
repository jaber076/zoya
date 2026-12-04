package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LockPerson
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.features.IntruderSelfieCapture
import com.example.features.ZoyaIntruderSelfieManager
import com.example.security.ZoyaDeviceAdminReceiver
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DockSurface
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IntruderSelfieVaultPageContent(
    onOpenPermissions: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val isEnabled by ZoyaIntruderSelfieManager.isEnabledFlow.collectAsState()
    val threshold by ZoyaIntruderSelfieManager.attemptThresholdFlow.collectAsState()
    val captureOnScreenWake by ZoyaIntruderSelfieManager.captureOnScreenWakeFlow.collectAsState()
    val unlockNotify by ZoyaIntruderSelfieManager.unlockNotifyEnabledFlow.collectAsState()
    val unlockVoiceWarn by ZoyaIntruderSelfieManager.unlockVoiceWarnEnabledFlow.collectAsState()
    val captures by ZoyaIntruderSelfieManager.capturesFlow.collectAsState()
    val lastEvent by ZoyaIntruderSelfieManager.lastEventStatusFlow.collectAsState()

    var statusRefreshTick by remember { mutableIntStateOf(0) }
    var inspectedCapture by remember { mutableStateOf<IntruderSelfieCapture?>(null) }

    val hasCameraPermission = remember(statusRefreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }
    val isDeviceAdminActive = remember(statusRefreshTick) {
        ZoyaDeviceAdminReceiver.isDeviceAdminActive(context)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        statusRefreshTick++
        Toast.makeText(
            context,
            if (granted) "Camera allowed — Intruder Selfie ready!" else "Camera permission denied",
            Toast.LENGTH_SHORT
        ).show()
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        statusRefreshTick++
        val active = ZoyaDeviceAdminReceiver.isDeviceAdminActive(context)
        Toast.makeText(
            context,
            if (active) "Device Admin Active — Wrong PIN/Password monitor chalu!" else "Device Admin activate kora hoyni",
            Toast.LENGTH_SHORT
        ).show()
    }

    LaunchedEffect(Unit) {
        ZoyaIntruderSelfieManager.syncPreferences(context)
        ZoyaIntruderSelfieManager.markVaultSeen(context)
        statusRefreshTick++
    }

    LaunchedEffect(captures.size) {
        if (captures.isNotEmpty()) {
            ZoyaIntruderSelfieManager.markVaultSeen(context)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                statusRefreshTick++
                ZoyaIntruderSelfieManager.refreshCaptures(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Hero Intruder Selfie Card
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent,
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    listOf(
                        if (isEnabled) CrimsonSoft.copy(alpha = 0.55f) else PearlWhite.copy(alpha = 0.16f),
                        PearlWhite.copy(alpha = 0.04f)
                    )
                )
            ),
            modifier = Modifier
                .fillMaxWidth()
                .shadow(12.dp, RoundedCornerShape(28.dp), ambientColor = ObsidianDeep, spotColor = ObsidianDeep)
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                    RoundedCornerShape(28.dp)
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ClaySquircleIconBadge(
                        icon = Icons.Rounded.CameraFront,
                        contentDescription = "Intruder Selfie Guard",
                        tint = if (isEnabled) CrimsonSoft else SkyGlowLight,
                        accentFill = isEnabled
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Intruder Selfie Guard",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                        Text(
                            text = if (isEnabled) {
                                "ACTIVE • Wrong password/PIN dile chupchap selfie tolbe"
                            } else {
                                "Chupchap chobi tule dhorbe ke tomar phone kholar chesta korche"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isEnabled) EmeraldGlow else SilverMuted
                        )
                    }
                }

                Text(
                    text = "Tomar phone lock thaka obosthay keu bhul PIN, Password ba Pattern dile front camera diye chupchap tar selfie tule ei private Vault-e save korbe — kono shutter sound charai!",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.5.sp,
                        lineHeight = 22.sp
                    ),
                    color = PearlWhite.copy(alpha = 0.90f)
                )

                // Master Switch Box
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Transparent,
                    border = BorderStroke(
                        1.dp,
                        if (isEnabled) CrimsonSoft.copy(alpha = 0.45f) else PearlWhite.copy(alpha = 0.10f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.verticalGradient(listOf(ObsidianElevated.copy(alpha = 0.85f), DockSurface)),
                            RoundedCornerShape(22.dp)
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Intruder Selfie chalu koro",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = "Voice-eo bolte paro: \"Intruder selfie on koro\" ba \"Keu amar phone kholar chesta korchilo?\"",
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                color = SilverMuted
                            )
                        }
                        ClayPillSwitch(
                            checked = isEnabled,
                            onCheckedChange = { next ->
                                if (next && !hasCameraPermission) {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                                val msg = ZoyaIntruderSelfieManager.setEnabled(context, next)
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("intruder_selfie_master_switch"),
                            contentDescription = "Intruder Selfie toggle"
                        )
                    }
                }
            }
        }

        // 2. Setup Readiness (Camera + Device Admin)
        PersonalSectionCard(
            icon = Icons.Rounded.AdminPanelSettings,
            title = "Lockscreen Monitor Setup",
            subtitle = "Sothikbhabe bhul password dhorar jonno niche dui-ta step check koro"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!hasCameraPermission) {
                    ProLockedInlineBanner(
                        title = "Camera Permission Needed",
                        subtitle = "Silent front-camera intruder photo tolar jonno Camera permission allow koro.",
                        buttonLabel = "Allow",
                        onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.testTag("intruder_allow_camera_banner")
                    )
                }

                if (!isDeviceAdminActive) {
                    ProLockedInlineBanner(
                        title = "Device Admin (Wrong PIN Hook)",
                        subtitle = "Bhul password/PIN/pattern dewar sathe sathe signal pete Zoya Login Monitor activate koro.",
                        buttonLabel = "Activate",
                        onClick = {
                            runCatching {
                                deviceAdminLauncher.launch(ZoyaDeviceAdminReceiver.createEnableAdminIntent(context))
                            }.onFailure {
                                Toast.makeText(context, "Device Admin screen open kora jayni", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.testTag("intruder_enable_admin_banner")
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    StatusReadinessPill(
                        label = if (hasCameraPermission) "Camera Ready ✓" else "Camera Missing",
                        ready = hasCameraPermission,
                        onClick = {
                            if (!hasCameraPermission) {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }
                    )
                    StatusReadinessPill(
                        label = if (isDeviceAdminActive) "Wrong PIN Monitor ✓" else "Setup Login Monitor",
                        ready = isDeviceAdminActive,
                        onClick = {
                            if (!isDeviceAdminActive) {
                                runCatching {
                                    deviceAdminLauncher.launch(ZoyaDeviceAdminReceiver.createEnableAdminIntent(context))
                                }
                            } else {
                                Toast.makeText(context, "Device Admin Watch-Login already active!", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }
        }

        // 3. Detection & Alert Rules
        PersonalSectionCard(
            icon = Icons.Rounded.Shield,
            title = "Trigger & Alert Settings",
            subtitle = "Koybar bhul dile chobi tolbe ar unlock korle kivabe janabe"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Koybar Bhul Password Dile Chobi Tolbe?",
                    style = MaterialTheme.typography.labelLarge,
                    color = SilverMuted
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf(
                        1 to "1st Wrong Try (Fastest)",
                        2 to "2 Wrong Tries",
                        3 to "3 Wrong Tries"
                    ).forEach { (count, label) ->
                        SelectableSoftChip(
                            label = label,
                            selected = threshold == count,
                            onClick = {
                                ZoyaIntruderSelfieManager.setAttemptThreshold(context, count)
                                Toast.makeText(context, "Intruder threshold: $label", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }

                SettingsToggleRow(
                    title = "Locked Screen Wake Peek Capture",
                    subtitle = "Password na diyeo keu lock thaka screen jagale silent chobi tolbe",
                    checked = captureOnScreenWake,
                    onCheckedChange = {
                        ZoyaIntruderSelfieManager.setCaptureOnScreenWake(context, it)
                    }
                )

                SettingsToggleRow(
                    title = "Unlock Notification Alert",
                    subtitle = "Tumi phone unlock korlei notification-e dekhabo keu chesta korechilo kina",
                    checked = unlockNotify,
                    onCheckedChange = {
                        ZoyaIntruderSelfieManager.setUnlockNotifyEnabled(context, it)
                    }
                )

                SettingsToggleRow(
                    title = "Zoya Voice Warning on Unlock",
                    subtitle = "Intruder dhora porle tumi unlock korar sathe sathe Zoya mukhe bole janabe",
                    checked = unlockVoiceWarn,
                    onCheckedChange = {
                        ZoyaIntruderSelfieManager.setUnlockVoiceWarnEnabled(context, it)
                    }
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectableSoftChip(
                        label = "Test Intruder Camera 📸",
                        selected = false,
                        onClick = {
                            if (!hasCameraPermission) {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            } else {
                                val msg = ZoyaIntruderSelfieManager.triggerManualTestCapture(context)
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                    SelectableSoftChip(
                        label = "Permissions",
                        selected = false,
                        onClick = onOpenPermissions
                    )
                }

                if (!lastEvent.isNullOrBlank()) {
                    Text(
                        text = "Last Event: $lastEvent",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberWarm
                    )
                }
            }
        }

        // 4. Private Intruder Selfie Vault
        PersonalSectionCard(
            icon = Icons.Rounded.LockPerson,
            title = "Intruder Selfie Vault (${captures.size})",
            subtitle = if (captures.isEmpty()) {
                "Ekhono kono intruder dhora poreni — vault porishkar ache"
            } else {
                "Chobi-te tap kore boro kore dekho ba Gallery-te save koro"
            }
        ) {
            if (captures.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianDeep.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = "Empty intruder vault",
                            tint = SilverMuted.copy(alpha = 0.7f),
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "Kono unauthorized attempt nei",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = PearlWhite
                        )
                        Text(
                            text = "Upore 'Test Intruder Camera' chepe ekhon-i front camera selfie test korte paro.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SilverMuted
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    captures.forEach { cap ->
                        IntruderCaptureCardRow(
                            capture = cap,
                            onInspect = { inspectedCapture = cap },
                            onDelete = {
                                ZoyaIntruderSelfieManager.deleteCapture(context, cap)
                                Toast.makeText(context, "Record deleted", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    SelectableSoftChip(
                        label = "Clear All Vault (${captures.size})",
                        selected = false,
                        onClick = {
                            ZoyaIntruderSelfieManager.clearAllCaptures(context)
                            Toast.makeText(context, "Intruder Vault cleared", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }
    }

    // Full-screen Photo Inspector Dialog
    inspectedCapture?.let { cap ->
        IntruderPhotoInspectDialog(
            capture = cap,
            onSaveToGallery = {
                val uri = ZoyaIntruderSelfieManager.saveCaptureToGallery(context, cap)
                Toast.makeText(
                    context,
                    if (uri != null) "Gallery-te save hoyeche (Pictures/Zoya/Intruder) ✓" else "Gallery-te save kora jayni",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDelete = {
                ZoyaIntruderSelfieManager.deleteCapture(context, cap)
                inspectedCapture = null
                Toast.makeText(context, "Intruder photo deleted", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { inspectedCapture = null }
        )
    }
}

@Composable
private fun StatusReadinessPill(
    label: String,
    ready: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (ready) EmeraldGlow.copy(alpha = 0.14f) else AmberWarm.copy(alpha = 0.14f),
        border = BorderStroke(
            1.dp,
            if (ready) EmeraldGlow.copy(alpha = 0.55f) else AmberWarm.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (ready) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = label,
                tint = if (ready) EmeraldGlow else AmberWarm,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (ready) EmeraldGlow else AmberWarm
            )
        }
    }
}

@Composable
private fun IntruderCaptureCardRow(
    capture: IntruderSelfieCapture,
    onInspect: () -> Unit,
    onDelete: () -> Unit
) {
    val bmp = remember(capture.filePath) {
        if (capture.hasPhoto && capture.filePath.isNotBlank()) {
            runCatching { BitmapFactory.decodeFile(capture.filePath) }.getOrNull()
        } else {
            null
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ObsidianDeep.copy(alpha = 0.72f),
        border = BorderStroke(
            1.dp,
            if (capture.hasPhoto) CrimsonSoft.copy(alpha = 0.28f) else AmberWarm.copy(alpha = 0.28f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onInspect)
            .testTag("intruder_capture_card_${capture.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Intruder selfie",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, PearlWhite.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianElevated)
                        .border(1.dp, AmberWarm.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = "Intruder attempt log",
                        tint = AmberWarm,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = capture.reason,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = capture.timestampLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = SilverMuted
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete record",
                    tint = SilverMuted
                )
            }
        }
    }
}

@Composable
private fun IntruderPhotoInspectDialog(
    capture: IntruderSelfieCapture,
    onSaveToGallery: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val bmp = remember(capture.filePath) {
        if (capture.hasPhoto && capture.filePath.isNotBlank()) {
            runCatching { BitmapFactory.decodeFile(capture.filePath) }.getOrNull()
        } else {
            null
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = ObsidianElevated,
            border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.16f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = capture.reason,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = capture.timestampLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = CrimsonSoft
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = PearlWhite
                        )
                    }
                }

                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Full intruder photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.75f)
                            .clip(RoundedCornerShape(18.dp))
                            .border(1.dp, PearlWhite.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(ObsidianDeep),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = "No photo saved",
                                tint = AmberWarm,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Chobi capture hoyni (camera busy ba permission off chilo)",
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverMuted
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (capture.hasPhoto) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SkyGlowPrimary,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(onClick = onSaveToGallery)
                                .testTag("intruder_save_gallery_btn")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = "Save to Gallery",
                                    tint = ObsidianDeep,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Save Gallery",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = ObsidianDeep
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = CrimsonSoft.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, CrimsonSoft.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onDelete)
                            .testTag("intruder_delete_photo_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete",
                                tint = CrimsonSoft,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Delete",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = CrimsonSoft
                            )
                        }
                    }
                }
            }
        }
    }
}
