package com.example.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.license.ZoyaLicenseController
import com.example.license.ZoyaLicenseGateState
import com.example.notifications.ZoyaNotificationHelper
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

@Composable
fun ZoyaNotificationsScreen(
    licenseState: ZoyaLicenseGateState.Unlocked,
    isZoyaRunning: Boolean,
    isZoyaPaused: Boolean,
    availableUpdateTag: String?,
    onToggleBackgroundZoya: (Boolean) -> Unit,
    onCheckAppUpdates: () -> Unit,
    onRefreshServer: () -> Unit,
    onLogoutLicense: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val isSyncBusy by ZoyaLicenseController.isActionBusy.collectAsStateWithLifecycle()
    val deviceShortId by ZoyaLicenseController.deviceShortId.collectAsStateWithLifecycle()
    var showLogoutConfirm by remember { mutableStateOf(false) }

    var updatesEnabled by remember {
        mutableStateOf(ZoyaNotificationHelper.isUpdateNotificationsEnabled(context))
    }
    var hasPostPermission by remember {
        mutableStateOf(ZoyaNotificationHelper.canPostSystemNotifications(context))
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPostPermission = granted
        if (granted) {
            updatesEnabled = true
            ZoyaNotificationHelper.setUpdateNotificationsEnabled(context, true)
            Toast.makeText(context, "Notifications ON", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Notification permission allow koro", Toast.LENGTH_SHORT).show()
        }
    }

    val aiEnabledByOwner = licenseState.remoteConfig.aiServiceEnabled
    val zoyaActiveInBg = isZoyaRunning && !isZoyaPaused && aiEnabledByOwner

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ObsidianDeep, Color(0xFF0A1020), ObsidianDeep)
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = ObsidianSurfaceVariant.copy(alpha = 0.85f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("notifications_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = PearlWhite
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Notifications & License",
                        style = MaterialTheme.typography.titleLarge,
                        color = PearlWhite,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "License status, owner notices & background controls",
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverMuted
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Active License & Owner Server Status Card
                item(key = "license_status_card") {
                    Surface(
                        color = ObsidianSurface.copy(alpha = 0.94f),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(
                            1.dp,
                            if (aiEnabledByOwner) EmeraldGlow.copy(alpha = 0.42f) else AmberWarm.copy(alpha = 0.5f)
                        ),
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(EmeraldGlow.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.VerifiedUser,
                                            contentDescription = "Verified license",
                                            tint = EmeraldGlow
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = licenseState.subscription.planName,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = PearlWhite,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = licenseState.userEmail.ifBlank { "Verified License" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted
                                        )
                                    }
                                }

                                Surface(
                                    color = if (aiEnabledByOwner) EmeraldGlow.copy(alpha = 0.16f) else AmberWarm.copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(
                                        1.dp,
                                        if (aiEnabledByOwner) EmeraldGlow.copy(alpha = 0.5f) else AmberWarm.copy(alpha = 0.55f)
                                    )
                                ) {
                                    Text(
                                        text = if (aiEnabledByOwner) "AI ON" else "AI PAUSED",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (aiEnabledByOwner) EmeraldGlow else AmberWarm,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                licenseState.subscription.licenseKeyMasked?.let { masked ->
                                    Text(
                                        text = "Key: $masked",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                        color = SilverMuted
                                    )
                                }
                                licenseState.subscription.expiresAt?.let { expiry ->
                                    Text(
                                        text = "Valid Until: ${expiry.take(10)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = SilverMuted
                                    )
                                }
                                if (deviceShortId.isNotBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                clipboard?.setPrimaryClip(ClipData.newPlainText("Zoya Device ID", deviceShortId))
                                                Toast.makeText(context, "Device ID copied", Toast.LENGTH_SHORT).show()
                                            }
                                            .padding(vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "Device ID: $deviceShortId",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                            color = SkyGlowLight
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy device ID",
                                            tint = SkyGlowLight,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onRefreshServer,
                                    enabled = !isSyncBusy,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SkyGlowPrimary,
                                        contentColor = ObsidianDeep
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("sync_license_server_button")
                                ) {
                                    if (isSyncBusy) {
                                        CircularProgressIndicator(
                                            color = ObsidianDeep,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Sync Server", fontWeight = FontWeight.Bold)
                                    }
                                }

                                OutlinedButton(
                                    onClick = { showLogoutConfirm = true },
                                    enabled = !isSyncBusy,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, CrimsonSoft.copy(alpha = 0.5f)),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("logout_license_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Logout,
                                        contentDescription = "Logout license",
                                        tint = CrimsonSoft,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Logout", color = CrimsonSoft, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                // Owner Announcements from Vercel Dashboard
                if (licenseState.announcements.isNotEmpty()) {
                    item(key = "announcements_header") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Campaign,
                                contentDescription = null,
                                tint = SkyGlowLight,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Owner Announcements (${licenseState.announcements.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = PearlWhite,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    items(
                        items = licenseState.announcements,
                        key = { it.id }
                    ) { announcement ->
                        val accent = when (announcement.category.uppercase()) {
                            "ALERT", "URGENT" -> CrimsonSoft
                            "UPDATE" -> EmeraldGlow
                            else -> SkyGlowLight
                        }
                        Surface(
                            color = ObsidianElevated.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = announcement.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = PearlWhite,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        color = accent.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = announcement.category,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accent,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                if (announcement.message.isNotBlank()) {
                                    Text(
                                        text = announcement.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverMuted
                                    )
                                }
                                announcement.createdAt?.take(10)?.let { date ->
                                    Text(
                                        text = date,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SilverMuted.copy(alpha = 0.7f)
                                    )
                                }
                            }
                        }
                    }
                }

                // Local Background Controls Card
                item(key = "controls_card") {
                    Surface(
                        color = ObsidianSurface.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(SkyGlowPrimary.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (updatesEnabled && hasPostPermission) {
                                                Icons.Rounded.NotificationsActive
                                            } else {
                                                Icons.Rounded.NotificationsOff
                                            },
                                            contentDescription = "App notifications",
                                            tint = if (updatesEnabled && hasPostPermission) SkyGlowLight else SilverMuted
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "App Notifications",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = PearlWhite,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Notification bar theke Zoya control korar permission",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = updatesEnabled && hasPostPermission,
                                    onCheckedChange = { checked ->
                                        if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPostPermission) {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            updatesEnabled = checked
                                            ZoyaNotificationHelper.setUpdateNotificationsEnabled(context, checked)
                                        }
                                    },
                                    modifier = Modifier.testTag("updates_notification_switch"),
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = PearlWhite,
                                        checkedTrackColor = SkyGlowPrimary
                                    )
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(HairlineBorder)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (zoyaActiveInBg) EmeraldGlow.copy(alpha = 0.16f)
                                                else ObsidianSurfaceVariant
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Mic,
                                            contentDescription = "Zoya background state",
                                            tint = if (zoyaActiveInBg) EmeraldGlow else SilverMuted
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = when {
                                                !aiEnabledByOwner -> "Zoya AI Paused by Owner"
                                                zoyaActiveInBg -> "Zoya Background: ON"
                                                else -> "Zoya Background: OFF"
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            color = when {
                                                !aiEnabledByOwner -> AmberWarm
                                                zoyaActiveInBg -> EmeraldGlow
                                                else -> PearlWhite
                                            },
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (aiEnabledByOwner) {
                                                "Background-e thaka obosthay phone-er notification bar thekei Zoya ON/OFF kora jabe"
                                            } else {
                                                "Owner dashboard theke AI service abhi OFF kora ache"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = zoyaActiveInBg,
                                    enabled = aiEnabledByOwner,
                                    onCheckedChange = { next -> onToggleBackgroundZoya(next) },
                                    modifier = Modifier.testTag("background_zoya_switch"),
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = PearlWhite,
                                        checkedTrackColor = EmeraldGlow
                                    )
                                )
                            }
                        }
                    }
                }

                // GitHub App Update Card
                item(key = "app_update_card") {
                    Surface(
                        color = ObsidianElevated.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(
                            1.dp,
                            if (availableUpdateTag != null) EmeraldGlow.copy(alpha = 0.5f) else HairlineBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SystemUpdate,
                                    contentDescription = "App update",
                                    tint = if (availableUpdateTag != null) EmeraldGlow else SkyGlowLight
                                )
                                Column {
                                    Text(
                                        text = if (availableUpdateTag != null) {
                                            "New Update Ready ($availableUpdateTag)"
                                        } else {
                                            "Zoya v${BuildConfig.VERSION_NAME}"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = PearlWhite,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "GitHub Release theke latest APK update check koro",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverMuted
                                    )
                                }
                            }

                            Button(
                                onClick = onCheckAppUpdates,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (availableUpdateTag != null) EmeraldGlow else SkyGlowPrimary,
                                    contentColor = ObsidianDeep
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("notifications_check_update_button")
                            ) {
                                Text(
                                    text = if (availableUpdateTag != null) "Download Update" else "Check for Updates",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLogoutConfirm) {
        AlertDialog(
            containerColor = ObsidianElevated,
            titleContentColor = PearlWhite,
            textContentColor = SilverMuted,
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("Logout & Lock Device?") },
            text = {
                Text(
                    "Ei device theke active session logout hoye jabe. Abar use korte license key diye activate korte hobe."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutConfirm = false
                        onLogoutLicense()
                    }
                ) {
                    Text("Logout", color = CrimsonSoft, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) {
                    Text("Cancel", color = SilverMuted)
                }
            }
        )
    }
}
