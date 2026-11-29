package com.example.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.notifications.ZoyaNotificationHelper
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
    isZoyaRunning: Boolean,
    isZoyaPaused: Boolean,
    availableUpdateTag: String?,
    onToggleBackgroundZoya: (Boolean) -> Unit,
    onCheckAppUpdates: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current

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

    val zoyaActiveInBg = isZoyaRunning && !isZoyaPaused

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
                        text = "Notifications & Controls",
                        style = MaterialTheme.typography.titleLarge,
                        color = PearlWhite,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Zoya background controls & app updates",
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
                                            text = if (zoyaActiveInBg) "Zoya Background: ON" else "Zoya Background: OFF",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (zoyaActiveInBg) EmeraldGlow else PearlWhite,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Background-e thaka obosthay phone-er notification bar thekei Zoya ON/OFF kora jabe",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = zoyaActiveInBg,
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
}
