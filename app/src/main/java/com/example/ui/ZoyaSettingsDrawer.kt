package com.example.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.BuildConfig
import com.example.R
import com.example.update.UpdateCheckResult
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DockSurface
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight

private data class DrawerMenuItemData(
    val title: String,
    val section: String,
    val icon: ImageVector,
    val badge: String? = null,
    val showIndicatorDot: Boolean = false,
    val dotColor: Color = AmberWarm,
    val isProBadge: Boolean = false,
    val isLocked: Boolean = false,
    val onClick: () -> Unit
)

@Composable
fun ZoyaSettingsDrawer(
    visible: Boolean,
    availableUpdateTag: String?,
    hasUnreadNotifications: Boolean = false,
    isFreeTrial: Boolean = false,
    onDismiss: () -> Unit,
    onOpenPersonal: () -> Unit,
    onOpenVoiceEngine: () -> Unit,
    onOpenAllFeaturesGuide: () -> Unit = {},
    onOpenAllPermissions: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenApiKey: () -> Unit,
    onOpenAppUpdate: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    onOpenRules: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    val allItems = remember(availableUpdateTag, hasUnreadNotifications, isFreeTrial) {
        listOf(
            DrawerMenuItemData(
                title = "Personal",
                section = "TOP",
                icon = Icons.Rounded.Person,
                onClick = {
                    onDismiss()
                    onOpenPersonal()
                }
            ),
            DrawerMenuItemData(
                title = "Voice engine",
                section = "TOP",
                icon = Icons.Rounded.GraphicEq,
                onClick = {
                    onDismiss()
                    onOpenVoiceEngine()
                }
            ),
            DrawerMenuItemData(
                title = "Skills",
                section = "TOP",
                icon = Icons.Rounded.Bolt,
                onClick = {
                    onDismiss()
                    onOpenAllFeaturesGuide()
                }
            ),
            DrawerMenuItemData(
                title = "All Permissions",
                section = "TOP",
                icon = Icons.Rounded.Tune,
                onClick = {
                    onDismiss()
                    onOpenAllPermissions()
                }
            ),
            DrawerMenuItemData(
                title = "Accessibility",
                section = "TOP",
                icon = Icons.Rounded.AccessibilityNew,
                onClick = {
                    onDismiss()
                    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }
                }
            ),
            DrawerMenuItemData(
                title = "Settings",
                section = "SYSTEM",
                icon = Icons.Rounded.Settings,
                onClick = {
                    onDismiss()
                    onOpenSettings()
                }
            ),
            DrawerMenuItemData(
                title = "Zoya ke rules",
                section = "SYSTEM",
                icon = Icons.Rounded.VerifiedUser,
                onClick = {
                    onDismiss()
                    onOpenRules()
                }
            ),
            DrawerMenuItemData(
                title = "API Key",
                section = "SYSTEM",
                icon = Icons.Rounded.Key,
                onClick = {
                    onDismiss()
                    onOpenApiKey()
                }
            ),
            DrawerMenuItemData(
                title = "Privacy Policy",
                section = "AUR",
                icon = Icons.Rounded.Lock,
                onClick = {
                    onDismiss()
                    showPrivacyDialog = true
                }
            ),
            DrawerMenuItemData(
                title = "About",
                section = "AUR",
                icon = Icons.Rounded.Info,
                onClick = {
                    onDismiss()
                    onOpenAbout()
                }
            ),
            DrawerMenuItemData(
                title = "Upgrade",
                section = "AUR",
                icon = Icons.Rounded.Star,
                badge = availableUpdateTag,
                showIndicatorDot = availableUpdateTag != null,
                dotColor = AmberWarm,
                onClick = {
                    onDismiss()
                    onOpenAppUpdate()
                }
            ),
            DrawerMenuItemData(
                title = "Notifications",
                section = "AUR",
                icon = Icons.Rounded.NotificationsNone,
                showIndicatorDot = hasUnreadNotifications,
                dotColor = SkyGlowLight,
                onClick = {
                    onDismiss()
                    onOpenNotifications()
                }
            )
        )
    }

    val filteredItems = remember(searchQuery, allItems) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) allItems else allItems.filter { it.title.lowercase().contains(q) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Scrim
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.58f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        // Slide-out Left Panel matching reference UI
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(initialOffsetX = { -it }),
            exit = slideOutHorizontally(targetOffsetX = { -it })
        ) {
            Surface(
                shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
                color = Color.Transparent,
                border = BorderStroke(
                    1.dp,
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, PearlWhite.copy(alpha = 0.14f))
                    )
                ),
                modifier = Modifier
                    .width(296.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp))
                    .background(
                        Brush.verticalGradient(listOf(ObsidianSurface, ObsidianDeep))
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    // Drawer Brand Header
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, PearlWhite.copy(alpha = 0.28f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.zoya_brand_logo),
                                contentDescription = "Zoya Logo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Zoya",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = "by Jaber Sir",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverMuted
                            )
                        }
                        ProBadgePill(
                            isLocked = isFreeTrial,
                            compact = true,
                            modifier = Modifier.testTag("drawer_subscription_status_badge")
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Search Bar ("Settings me dhundo")
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = ObsidianDeep.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.10f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search settings",
                                tint = SilverMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Settings me dhundo",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SilverMuted.copy(alpha = 0.8f)
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = PearlWhite),
                                    cursorBrush = SolidColor(SkyGlowLight),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear search",
                                        tint = SilverMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Scrollable Categorized Tactile Pills matching screenshot
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val topItems = filteredItems.filter { it.section == "TOP" }
                        topItems.forEach { item ->
                            DrawerPillItem(item = item)
                        }

                        val systemItems = filteredItems.filter { it.section == "SYSTEM" }
                        if (systemItems.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            DrawerSectionHeader("SYSTEM")
                            systemItems.forEach { item ->
                                DrawerPillItem(item = item)
                            }
                        }

                        val moreItems = filteredItems.filter { it.section == "AUR" }
                        if (moreItems.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            DrawerSectionHeader("AUR")
                            moreItems.forEach { item ->
                                DrawerPillItem(item = item)
                            }
                        }
                    }

                    // Footer matching screenshot ("v1.2 • Jaber Sir")
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}  •  Jaber Sir",
                        style = MaterialTheme.typography.labelMedium,
                        color = SilverMuted.copy(alpha = 0.78f),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }

    if (showPrivacyDialog) {
        ZoyaPrivacyDialog(onDismiss = { showPrivacyDialog = false })
    }
}

@Composable
private fun DrawerSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall.copy(
            letterSpacing = 1.4.sp,
            fontWeight = FontWeight.SemiBold
        ),
        color = SilverMuted.copy(alpha = 0.85f),
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun DrawerPillItem(item: DrawerMenuItemData) {
    val borderBrush = if (item.isProBadge && item.isLocked) {
        Brush.horizontalGradient(
            listOf(AmberWarm.copy(alpha = 0.55f), AmberWarm.copy(alpha = 0.22f))
        )
    } else {
        Brush.verticalGradient(
            listOf(PearlWhite.copy(alpha = 0.14f), PearlWhite.copy(alpha = 0.03f))
        )
    }

    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(1.dp, borderBrush),
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .minimumInteractiveComponentSize()
            .shadow(4.dp, RoundedCornerShape(50), ambientColor = ObsidianDeep, spotColor = ObsidianDeep)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                RoundedCornerShape(50)
            )
            .clickable(onClick = item.onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = if (item.isProBadge && item.isLocked) Icons.Rounded.Lock else item.icon,
                contentDescription = item.title,
                tint = if (item.isProBadge && item.isLocked) AmberWarm else SkyGlowLight,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = PearlWhite,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.isProBadge) {
                ProBadgePill(
                    isLocked = item.isLocked,
                    compact = true,
                    modifier = Modifier.testTag("drawer_pro_feature_badge")
                )
            } else if (!item.badge.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = EmeraldGlow.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = item.badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldGlow,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (item.showIndicatorDot) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(item.dotColor)
                        )
                    }
                }
            } else if (item.showIndicatorDot) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(item.dotColor)
                )
            }
        }
    }
}

@Composable
private fun ZoyaPrivacyDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent,
            border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.14f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(CardTopHighlight, DockSurface)))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Privacy Policy",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite
                )
                Text(
                    text = "• Tumhari Yaadein (Zoya Brain) aur personal preferences sirf tumhare phone ke andar store rehte hain.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PearlWhite.copy(alpha = 0.9f)
                )
                Text(
                    text = "• Mic, Camera, Accessibility aur Screen Share sirf tab kaam karte hain jab tum khud permission dete ho.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PearlWhite.copy(alpha = 0.9f)
                )
                Text(
                    text = "• Tumhari API key sirf tumhare device par encrypted/saved rehti hai.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SkyGlowLight
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    SoftClayUpdateActionButton(label = "Theek ache", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
fun AppUpdateCardDialog(
    result: UpdateCheckResult,
    onCheckNow: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent,
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.04f))
                )
            ),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.verticalGradient(listOf(CardTopHighlight, DockSurface)),
                    RoundedCornerShape(28.dp)
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "App update",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = PearlWhite,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Abhi: v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = SilverMuted,
                    textAlign = TextAlign.Center
                )

                when (result) {
                    UpdateCheckResult.Idle -> {
                        Text(
                            text = "Naya update check karne ke liye niche dabao.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SilverMuted,
                            textAlign = TextAlign.Center
                        )
                    }

                    UpdateCheckResult.Loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CircularProgressIndicator(
                                color = SkyGlowLight,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Update check ho raha hai...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverMuted
                            )
                        }
                    }

                    is UpdateCheckResult.Success -> {
                        val release = result.release
                        if (release.isUpdateAvailable) {
                            Text(
                                text = "Naya update aa gaya hai: ${release.tagName}",
                                style = MaterialTheme.typography.titleMedium,
                                color = EmeraldGlow,
                                textAlign = TextAlign.Center
                            )
                            if (release.title.isNotBlank() && !release.title.equals("Zoya ${release.tagName}", ignoreCase = true)) {
                                Text(
                                    text = release.title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = SkyGlowLight,
                                    textAlign = TextAlign.Center
                                )
                            }
                            if (release.releaseNotes.isNotBlank()) {
                                Text(
                                    text = release.releaseNotes,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = PearlWhite.copy(alpha = 0.90f),
                                    textAlign = TextAlign.Center,
                                    maxLines = 10,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Text(
                                text = "Abhi check kiya. Tum latest version par ho.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = SilverMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    is UpdateCheckResult.NoReleases -> {
                        Text(
                            text = "Abhi check kiya. Tum latest version par ho.",
                            style = MaterialTheme.typography.bodyLarge,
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

                Spacer(modifier = Modifier.height(4.dp))

                if (result is UpdateCheckResult.Success && result.release.isUpdateAvailable) {
                    val targetUrl = result.release.apkDownloadUrl ?: result.release.htmlUrl
                    SoftClayUpdateActionButton(
                        label = if (result.release.apkDownloadUrl != null) "Update download karo" else "Owner panel kholo",
                        onClick = { onOpenUrl(targetUrl) }
                    )
                } else {
                    SoftClayUpdateActionButton(
                        label = "Update check karo",
                        onClick = onCheckNow
                    )
                }
            }
        }
    }
}

@Composable
private fun SoftClayUpdateActionButton(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(PearlWhite.copy(alpha = 0.20f), PearlWhite.copy(alpha = 0.04f))
            )
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(listOf(ObsidianElevated, CardBottomShade)),
                RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = PearlWhite,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
        )
    }
}

@Composable
fun ZoyaRulesDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent,
            border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.14f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(CardTopHighlight, DockSurface)))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Zoya ke rules",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite
                )
                Text(
                    text = "1. Direct kotha bollei Zoya shune kaj korbe — alada kore 'Zoya' bola lagbe na.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PearlWhite.copy(alpha = 0.9f)
                )
                Text(
                    text = "2. Zoya kotha bola shuru korle mic auto-mute thake ebong background noise ignore kore.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PearlWhite.copy(alpha = 0.9f)
                )
                Text(
                    text = "3. Developer: Jaber Sir.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SkyGlowLight
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    SoftClayUpdateActionButton(label = "Theek ache", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
fun AboutZoyaDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent,
            border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.14f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(CardTopHighlight, DockSurface)))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Zoya Assistant",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite
                )
                Text(
                    text = "Version v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SkyGlowLight
                )
                Text(
                    text = "Created by Jaber Sir",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverMuted
                )
                Spacer(modifier = Modifier.height(6.dp))
                SoftClayUpdateActionButton(label = "Close", onClick = onDismiss)
            }
        }
    }
}

@Composable
fun FloatingOrbPermissionDialog(
    onAllow: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent,
            border = BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    listOf(PearlWhite.copy(alpha = 0.16f), PearlWhite.copy(alpha = 0.04f))
                )
            ),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(CardTopHighlight, DockSurface)))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = "Floating Siri Orb",
                    tint = SkyGlowLight,
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    text = "Floating Siri Orb",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "App theke ber hole iPhone Siri-r moto Zoya Orb screen e dekhanor jonno 'Display over other apps' permission allow koro.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PearlWhite.copy(alpha = 0.88f),
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                ) {
                    SoftClayUpdateActionButton(label = "Baad me", onClick = onDismiss)
                    SoftClayUpdateActionButton(label = "Allow karo", onClick = onAllow)
                }
            }
        }
    }
}

