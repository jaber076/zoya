package com.example.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.license.ZoyaLicenseController
import com.example.license.ZoyaLicenseGateState
import com.example.ui.theme.AuroraTeal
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
    isZoyaRunning: Boolean = false,
    isZoyaPaused: Boolean = false,
    availableUpdateTag: String? = null,
    onToggleBackgroundZoya: (Boolean) -> Unit = {},
    onCheckAppUpdates: () -> Unit = {},
    onRefreshServer: () -> Unit = {},
    onLogoutLicense: () -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val isSyncBusy by ZoyaLicenseController.isActionBusy.collectAsStateWithLifecycle()
    val notifications = licenseState.announcements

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
                horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                        text = "Notifications",
                        style = MaterialTheme.typography.titleLarge,
                        color = PearlWhite,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Official updates & notices",
                        style = MaterialTheme.typography.bodySmall,
                        color = SilverMuted
                    )
                }

                if (notifications.isNotEmpty()) {
                    Surface(
                        color = CrimsonSoft.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, CrimsonSoft.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .minimumInteractiveComponentSize()
                            .clickable {
                                ZoyaLicenseController.clearAllAnnouncements(context)
                                Toast.makeText(context, "Notifications cleared", Toast.LENGTH_SHORT).show()
                            }
                            .testTag("clear_all_notifications_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = "Clear all notifications",
                                tint = CrimsonSoft,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Clear",
                                style = MaterialTheme.typography.labelMedium,
                                color = CrimsonSoft,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Surface(
                    color = ObsidianSurfaceVariant.copy(alpha = 0.85f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    IconButton(
                        onClick = onRefreshServer,
                        enabled = !isSyncBusy,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("refresh_notifications_button")
                    ) {
                        if (isSyncBusy) {
                            CircularProgressIndicator(
                                color = SkyGlowLight,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh notifications",
                                tint = SkyGlowLight
                            )
                        }
                    }
                }
            }

            if (notifications.isEmpty() && availableUpdateTag == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = ObsidianSurface.copy(alpha = 0.88f),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(SkyGlowPrimary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsNone,
                                    contentDescription = "No notifications",
                                    tint = SkyGlowLight,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Text(
                                text = "No Notifications Yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = PearlWhite,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Notun kono announcement ba notice ashle ekhane dekhabe.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (availableUpdateTag != null) {
                        item(key = "app_update_banner") {
                            Surface(
                                color = ObsidianElevated.copy(alpha = 0.96f),
                                shape = RoundedCornerShape(20.dp),
                                border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable(onClick = onCheckAppUpdates)
                                    .testTag("notifications_update_banner")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(EmeraldGlow.copy(alpha = 0.18f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SystemUpdate,
                                            contentDescription = "App update available",
                                            tint = EmeraldGlow,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "New Zoya Update: $availableUpdateTag",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = PearlWhite,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "1-tap direct APK download korte ekhane tap koro",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Brush.horizontalGradient(listOf(EmeraldGlow, AuroraTeal)))
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Update",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ObsidianDeep,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                    items(
                        items = notifications,
                        key = { it.id }
                    ) { announcement ->
                        val accent = when (announcement.category.uppercase()) {
                            "ALERT", "URGENT" -> CrimsonSoft
                            "UPDATE" -> EmeraldGlow
                            else -> SkyGlowLight
                        }
                        Surface(
                            color = ObsidianElevated.copy(alpha = 0.94f),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.38f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(accent.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.NotificationsActive,
                                                contentDescription = null,
                                                tint = accent,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Text(
                                            text = announcement.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = PearlWhite,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Surface(
                                            color = accent.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Text(
                                                text = announcement.category,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = accent,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }

                                        IconButton(
                                            onClick = {
                                                ZoyaLicenseController.dismissAnnouncement(context, announcement.id)
                                            },
                                            modifier = Modifier
                                                .size(32.dp)
                                                .testTag("dismiss_notification_${announcement.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Clear notification",
                                                tint = SilverMuted,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }

                                if (announcement.message.isNotBlank()) {
                                    Text(
                                        text = announcement.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SilverMuted
                                    )
                                }

                                announcement.createdAt?.take(10)?.let { date ->
                                    Spacer(modifier = Modifier.height(2.dp))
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
            }
        }
    }
}
