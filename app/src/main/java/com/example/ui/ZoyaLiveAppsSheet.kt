package com.example.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agents.LivePlatformConnectors
import com.example.features.ZoyaAutoReplyManager
import com.example.features.ZoyaSmartFeaturesManager
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ZoyaLiveAppsSheet(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connState by LivePlatformConnectors.state.collectAsStateWithLifecycle()
    val recentNotifications by ZoyaSmartFeaturesManager.recentNotificationsFlow.collectAsStateWithLifecycle()
    val autoReplyMode by ZoyaAutoReplyManager.replyModeFlow.collectAsStateWithLifecycle()
    val allowedReplyApps by ZoyaAutoReplyManager.allowedAppsFlow.collectAsStateWithLifecycle()

    var googleClientId by remember(connState.googleClientId) { mutableStateOf(connState.googleClientId) }
    var googleClientSecret by remember(connState.googleClientSecret) { mutableStateOf(connState.googleClientSecret) }
    var googleAccessToken by remember { mutableStateOf("") }
    var metaToken by remember(connState.metaAccessToken) { mutableStateOf(connState.metaAccessToken) }
    var showMetaToken by remember { mutableStateOf(false) }
    var fbPageId by remember(connState.fbPageId) { mutableStateOf(connState.fbPageId) }
    var igUserId by remember(connState.igUserId) { mutableStateOf(connState.igUserId) }
    var tiktokHandle by remember(connState.tiktokHandle) { mutableStateOf(connState.tiktokHandle) }
    var tiktokToken by remember { mutableStateOf("") }
    var showTiktokToken by remember { mutableStateOf(false) }

    var actionFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    LaunchedEffect(Unit) {
        LivePlatformConnectors.refreshStatus(context)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF101320),
        contentColor = PearlWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Hub,
                        contentDescription = null,
                        tint = EmeraldGlow,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Live Social & App Connectors",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                        Text(
                            text = "${connState.activePlatformCount} / 6 live channels configured",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (connState.activePlatformCount > 0) EmeraldGlow else SilverMuted
                        )
                    }
                }
                IconButton(
                    onClick = { LivePlatformConnectors.refreshStatus(context) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("live_apps_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh live app status",
                        tint = Color(0xFF38BDF8)
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("live_apps_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Live Apps",
                        tint = SilverMuted
                    )
                }
            }

            // 5 Platform Live Badges Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LiveChannelBadge("WhatsApp / DM", connState.notificationAccessGranted && connState.autoReplyEnabled, Color(0xFF22C55E))
                LiveChannelBadge("Instagram", connState.igConnected || (connState.notificationAccessGranted && connState.autoReplyEnabled), Color(0xFFFB7185))
                LiveChannelBadge("Facebook", connState.fbConnected, Color(0xFF38BDF8))
                LiveChannelBadge("TikTok", connState.tiktokConnected, Color(0xFF2DD4BF))
                LiveChannelBadge("YouTube", connState.youtubeReady, Color(0xFFEF4444))
                LiveChannelBadge("Gmail", connState.gmailReady, Color(0xFFA78BFA))
            }

            // Honest verification feedback banner
            val displayNote = actionFeedback?.second ?: connState.lastStatusNote.takeIf { it.isNotBlank() }
            val noteIsOk = actionFeedback?.first ?: (!connState.lastStatusNote.contains("failed", true) && !connState.lastStatusNote.contains("error", true))
            if (!displayNote.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (noteIsOk) EmeraldGlow.copy(alpha = 0.14f) else Color(0xFFEF4444).copy(alpha = 0.16f),
                    border = BorderStroke(
                        1.dp,
                        if (noteIsOk) EmeraldGlow.copy(alpha = 0.45f) else Color(0xFFF87171).copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = displayNote,
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                        color = if (noteIsOk) EmeraldGlow else Color(0xFFFECACA),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
            }

            // ---------------------------------------------------------------
            // 1. WhatsApp, Instagram DM, Messenger, Gmail Auto-Reply
            // ---------------------------------------------------------------
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF171B2B),
                border = BorderStroke(1.dp, Color(0xFF22C55E).copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = Color(0xFF22C55E),
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "WhatsApp, IG DM, Messenger & Gmail Live Reply",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = if (connState.notificationAccessGranted) {
                                    "Notification Listener GRANTED • Agents can read & reply live"
                                } else {
                                    "Requires Android Notification Access to read & auto-reply"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (connState.notificationAccessGranted) EmeraldGlow else Color(0xFFFBBF24)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { LivePlatformConnectors.openNotificationAccessSettings(context) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (connState.notificationAccessGranted) Color(0xFF1E293B) else Color(0xFF22C55E)
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("live_apps_notif_permission_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = if (connState.notificationAccessGranted) EmeraldGlow else Color(0xFF06120B),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = if (connState.notificationAccessGranted) "Access Granted" else "Grant Notification Access",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (connState.notificationAccessGranted) PearlWhite else Color(0xFF06120B),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Smart AI Auto-Reply (WA • IG • FB • Gmail)",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = PearlWhite
                            )
                            Text(
                                text = "Uses Gemini to reply automatically when messages arrive",
                                style = MaterialTheme.typography.labelSmall,
                                color = SilverMuted
                            )
                        }
                        Switch(
                            checked = connState.autoReplyEnabled,
                            onCheckedChange = { checked ->
                                val msg = ZoyaAutoReplyManager.setAutoReplyEnabled(context, checked, mode = autoReplyMode)
                                LivePlatformConnectors.refreshStatus(context)
                                actionFeedback = true to msg
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF22C55E)
                            ),
                            modifier = Modifier.testTag("live_apps_autoreply_switch")
                        )
                    }

                    // Mode Pills: OFF / AI Smart / Fixed Busy
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val modes = listOf(
                            Triple("OFF", "OFF", !connState.autoReplyEnabled),
                            Triple(
                                ZoyaAutoReplyManager.MODE_AI_SMART,
                                "AI Smart",
                                connState.autoReplyEnabled && autoReplyMode == ZoyaAutoReplyManager.MODE_AI_SMART
                            ),
                            Triple(
                                ZoyaAutoReplyManager.MODE_FIXED,
                                "Fixed Busy",
                                connState.autoReplyEnabled && autoReplyMode == ZoyaAutoReplyManager.MODE_FIXED
                            )
                        )
                        modes.forEach { (key, label, selected) ->
                            val accent = if (key == "OFF") Color(0xFFF87171) else Color(0xFF22C55E)
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) accent.copy(alpha = 0.22f) else Color(0xFF0D101B),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) accent else Color.White.copy(alpha = 0.12f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        val msg = if (key == "OFF") {
                                            ZoyaAutoReplyManager.setAutoReplyEnabled(context, false)
                                        } else {
                                            ZoyaAutoReplyManager.setAutoReplyEnabled(context, true, mode = key)
                                        }
                                        LivePlatformConnectors.refreshStatus(context)
                                        actionFeedback = true to msg
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                    .testTag("live_apps_autoreply_mode_$key")
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) PearlWhite else SilverMuted,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    // Per-App Target Filter (WhatsApp, Instagram, Messenger, Gmail)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ZoyaAutoReplyManager.SUPPORTED_APPS.forEach { appName ->
                            val active = allowedReplyApps.contains(appName)
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (active) Color(0xFF22C55E).copy(alpha = 0.18f) else Color(0xFF0D101B),
                                border = BorderStroke(
                                    1.dp,
                                    if (active) Color(0xFF22C55E).copy(alpha = 0.7f) else Color.White.copy(alpha = 0.10f)
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        ZoyaAutoReplyManager.toggleAllowedApp(context, appName)
                                        LivePlatformConnectors.refreshStatus(context)
                                    }
                                    .testTag("live_apps_autoreply_app_$appName")
                            ) {
                                Text(
                                    text = if (active) "✓ $appName" else appName,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 10.5.sp
                                    ),
                                    color = if (active) Color(0xFF4ADE80) else SilverMuted,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (recentNotifications.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0D101B))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Live Captured Notifications (${recentNotifications.size})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFF38BDF8)
                            )
                            recentNotifications.take(3).forEach { n ->
                                Text(
                                    text = "• [${n.appLabel}] ${n.senderOrTitle}: ${n.messageText}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PearlWhite.copy(alpha = 0.88f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // ---------------------------------------------------------------
            // 2. Google OAuth2 (Live Gmail & YouTube)
            // ---------------------------------------------------------------
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF171B2B),
                border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Email,
                            contentDescription = null,
                            tint = Color(0xFFA78BFA),
                            modifier = Modifier.size(20.dp)
                        )
                        Icon(
                            imageVector = Icons.Rounded.PlayCircle,
                            contentDescription = null,
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Google Live (Gmail & YouTube)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            val subtitle = when {
                                connState.googleConnected -> buildString {
                                    if (connState.googleAccountEmail.isNotBlank()) append(connState.googleAccountEmail)
                                    if (connState.youtubeReady) append(" • YT: ${connState.youtubeChannelName} (${connState.youtubeSubscribers} subs)")
                                }.ifBlank { "Google OAuth active" }
                                else -> "Connect via OAuth Client ID or direct Access Token"
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (connState.googleConnected) EmeraldGlow else SilverMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = "Tip: Pick 'Desktop app' in Google Cloud (avoids SHA-1/package conflict!) and paste Client ID + Client Secret below.",
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
                        color = Color(0xFFC4B5FD)
                    )

                    OutlinedTextField(
                        value = googleClientId,
                        onValueChange = { googleClientId = it },
                        label = { Text("Google OAuth Client ID (Desktop or Android)", color = SilverMuted) },
                        placeholder = { Text("xxxx.apps.googleusercontent.com", color = SilverMuted.copy(alpha = 0.55f)) },
                        singleLine = true,
                        colors = liveFieldColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("live_apps_google_client_id")
                    )

                    OutlinedTextField(
                        value = googleClientSecret,
                        onValueChange = { googleClientSecret = it },
                        label = { Text("Client Secret (required for Desktop app)", color = SilverMuted) },
                        placeholder = { Text("GOCSPX-... (leave blank if Android client)", color = SilverMuted.copy(alpha = 0.55f)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = liveFieldColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("live_apps_google_client_secret")
                    )

                    Button(
                        onClick = {
                            val res = LivePlatformConnectors.startGoogleOAuthBrowserFlow(
                                context = context,
                                clientIdInput = googleClientId,
                                clientSecretInput = googleClientSecret
                            )
                            res.onSuccess { msg ->
                                actionFeedback = true to msg
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }.onFailure { err ->
                                actionFeedback = false to (err.localizedMessage ?: "Google OAuth failed")
                            }
                        },
                        enabled = !connState.isVerifying,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("live_apps_google_oauth_btn")
                    ) {
                        Text("Sign in with Google (Gmail + YouTube)", fontWeight = FontWeight.Bold, color = Color.White)
                    }

                    OutlinedTextField(
                        value = googleAccessToken,
                        onValueChange = { googleAccessToken = it },
                        label = { Text("Or Paste Google OAuth Access Token", color = SilverMuted) },
                        placeholder = { Text("ya29.a0...", color = SilverMuted.copy(alpha = 0.55f)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = liveFieldColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("live_apps_google_token_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val res = LivePlatformConnectors.verifyAndConnectGoogleAccessToken(context, googleAccessToken)
                                    res.onSuccess {
                                        googleAccessToken = ""
                                        actionFeedback = true to it
                                    }.onFailure {
                                        actionFeedback = false to (it.localizedMessage ?: "Verification failed")
                                    }
                                }
                            },
                            enabled = !connState.isVerifying,
                            border = BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.65f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("live_apps_google_verify_token_btn")
                        ) {
                            if (connState.isVerifying) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = PearlWhite)
                            } else {
                                Text("Verify & Connect", color = PearlWhite, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        if (connState.googleConnected) {
                            OutlinedButton(
                                onClick = {
                                    LivePlatformConnectors.disconnectGoogle(context)
                                    actionFeedback = true to "Google disconnected."
                                },
                                border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("live_apps_google_disconnect_btn")
                            ) {
                                Text("Disconnect", color = Color(0xFFF87171))
                            }
                        }
                    }
                }
            }

            // ---------------------------------------------------------------
            // 3. Meta Graph API (Live Facebook Page & Instagram Business)
            // ---------------------------------------------------------------
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF171B2B),
                border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Facebook Page & Instagram Graph API",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            val metaSubtitle = buildList {
                                if (connState.fbConnected) add("FB: ${connState.fbPageName}")
                                if (connState.igConnected) add("IG: @${connState.igUsername}")
                            }.joinToString(" • ").ifBlank { "Paste Meta Page Token to auto-detect FB Page & IG" }
                            Text(
                                text = metaSubtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (connState.fbConnected || connState.igConnected) EmeraldGlow else SilverMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = "Graph API Explorer tip: Add 'pages_show_list' + 'pages_read_engagement' + 'pages_manage_posts', click Generate Access Token, then pick your Page under 'User or Page'. Leave FB Page ID blank for auto-detect (never paste your personal Profile ID).",
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
                        color = Color(0xFF93C5FD)
                    )

                    OutlinedTextField(
                        value = metaToken,
                        onValueChange = { metaToken = it },
                        label = { Text("Meta Graph Access Token", color = SilverMuted) },
                        placeholder = { Text("EAAG... / EAA...", color = SilverMuted.copy(alpha = 0.55f)) },
                        trailingIcon = {
                            IconButton(
                                onClick = { showMetaToken = !showMetaToken },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = if (showMetaToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showMetaToken) "Hide token" else "Show token",
                                    tint = SilverMuted
                                )
                            }
                        },
                        singleLine = true,
                        visualTransformation = if (showMetaToken) VisualTransformation.None else PasswordVisualTransformation(),
                        colors = liveFieldColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("live_apps_meta_token_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = fbPageId,
                            onValueChange = { fbPageId = it },
                            label = { Text("FB Page ID (opt)", color = SilverMuted) },
                            singleLine = true,
                            colors = liveFieldColors(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("live_apps_fb_page_id_input")
                        )
                        OutlinedTextField(
                            value = igUserId,
                            onValueChange = { igUserId = it },
                            label = { Text("IG Business ID (opt)", color = SilverMuted) },
                            singleLine = true,
                            colors = liveFieldColors(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("live_apps_ig_user_id_input")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val res = LivePlatformConnectors.verifyAndConnectMeta(
                                        context = context,
                                        accessTokenInput = metaToken,
                                        pageIdInput = fbPageId,
                                        igUserIdInput = igUserId
                                    )
                                    res.onSuccess {
                                        actionFeedback = true to it
                                    }.onFailure {
                                        actionFeedback = false to (it.localizedMessage ?: "Meta verification failed")
                                    }
                                }
                            },
                            enabled = !connState.isVerifying,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("live_apps_meta_connect_btn")
                        ) {
                            if (connState.isVerifying) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = PearlWhite)
                            } else {
                                Text("Auto-Detect & Connect", fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }

                        if (connState.fbConnected || connState.igConnected) {
                            OutlinedButton(
                                onClick = {
                                    LivePlatformConnectors.disconnectMeta(context)
                                    metaToken = ""
                                    fbPageId = ""
                                    igUserId = ""
                                    actionFeedback = true to "Facebook & Instagram disconnected."
                                },
                                border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("live_apps_meta_disconnect_btn")
                            ) {
                                Text("Disconnect", color = Color(0xFFF87171))
                            }
                        }
                    }
                }
            }

            // ---------------------------------------------------------------
            // 4. TikTok Control System (Direct-Share + Open API v2 Token)
            // ---------------------------------------------------------------
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF171B2B),
                border = BorderStroke(1.dp, Color(0xFF2DD4BF).copy(alpha = 0.30f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("live_apps_tiktok_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            tint = Color(0xFF2DD4BF),
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "TikTok Control System",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            val ttSub = when {
                                connState.tiktokConnected && connState.tiktokHasToken ->
                                    "API LIVE • @${connState.tiktokHandle}" + if (connState.tiktokFollowerCount.isNotBlank()) " (${connState.tiktokFollowerCount} followers)" else ""
                                connState.tiktokConnected ->
                                    "Direct-Share Mode • @${connState.tiktokHandle} (1-tap launch & caption copy)"
                                else ->
                                    "Link @handle for 1-tap TikTok posting or paste Open API v2 token"
                            }
                            Text(
                                text = ttSub,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (connState.tiktokConnected) Color(0xFF5EEAD4) else SilverMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    OutlinedTextField(
                        value = tiktokHandle,
                        onValueChange = { tiktokHandle = it },
                        label = { Text("TikTok @handle (e.g. @sherubhaireels)", color = SilverMuted) },
                        singleLine = true,
                        colors = liveFieldColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("live_apps_tiktok_handle_input")
                    )

                    OutlinedTextField(
                        value = tiktokToken,
                        onValueChange = { tiktokToken = it },
                        label = { Text("TikTok Open API v2 Token (optional)", color = SilverMuted) },
                        placeholder = { Text("act.xxxxx (verified live against TikTok API)", color = SilverMuted.copy(alpha = 0.55f)) },
                        trailingIcon = {
                            IconButton(
                                onClick = { showTiktokToken = !showTiktokToken },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = if (showTiktokToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showTiktokToken) "Hide TikTok token" else "Show TikTok token",
                                    tint = SilverMuted
                                )
                            }
                        },
                        singleLine = true,
                        visualTransformation = if (showTiktokToken) VisualTransformation.None else PasswordVisualTransformation(),
                        colors = liveFieldColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("live_apps_tiktok_token_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val res = LivePlatformConnectors.connectTikTok(
                                        context = context,
                                        handleInput = tiktokHandle,
                                        accessTokenInput = tiktokToken
                                    )
                                    res.onSuccess {
                                        tiktokToken = ""
                                        actionFeedback = true to it
                                    }.onFailure {
                                        actionFeedback = false to (it.localizedMessage ?: "TikTok connection failed")
                                    }
                                }
                            },
                            enabled = !connState.isVerifying,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("live_apps_tiktok_connect_btn")
                        ) {
                            Text(
                                text = if (tiktokToken.isNotBlank()) "Verify API & Link" else "Link TikTok",
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                val msg = LivePlatformConnectors.openTikTokToPost(context)
                                actionFeedback = true to msg
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            border = BorderStroke(1.dp, Color(0xFF2DD4BF).copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("live_apps_tiktok_open_btn")
                        ) {
                            Text("Open", color = Color(0xFF5EEAD4), fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (connState.tiktokConnected) {
                        OutlinedButton(
                            onClick = {
                                LivePlatformConnectors.disconnectTikTok(context)
                                tiktokHandle = ""
                                tiktokToken = ""
                                actionFeedback = true to "TikTok disconnected."
                            },
                            border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("live_apps_tiktok_disconnect_btn")
                        ) {
                            Text("Disconnect TikTok", color = Color(0xFFF87171))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun LiveChannelBadge(
    label: String,
    active: Boolean,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (active) accent.copy(alpha = 0.18f) else Color(0xFF191C2B),
        border = BorderStroke(1.dp, if (active) accent.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.1f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (active) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(13.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(SilverMuted.copy(alpha = 0.45f))
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (active) PearlWhite else SilverMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun liveFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color(0xFF38BDF8),
    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
    focusedTextColor = PearlWhite,
    unfocusedTextColor = PearlWhite,
    focusedContainerColor = Color(0xFF10131F),
    unfocusedContainerColor = Color(0xFF10131F)
)
