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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.DockSurface
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

private data class DrawerMenuItemData(
    val id: String,
    val title: String,
    val subtitle: String,
    val section: String,
    val icon: ImageVector,
    val accent: Color,
    val badge: String? = null,
    val showIndicatorDot: Boolean = false,
    val dotColor: Color = AmberWarm,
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
                id = "personal",
                title = "Personal",
                subtitle = "Profile & vibe",
                section = "BENTO",
                icon = Icons.Rounded.Person,
                accent = RoseSilk,
                onClick = {
                    onDismiss()
                    onOpenPersonal()
                }
            ),
            DrawerMenuItemData(
                id = "voice_engine",
                title = "Voice Engine",
                subtitle = "Live acoustic",
                section = "BENTO",
                icon = Icons.Rounded.GraphicEq,
                accent = SkyGlowLight,
                onClick = {
                    onDismiss()
                    onOpenVoiceEngine()
                }
            ),
            DrawerMenuItemData(
                id = "skills",
                title = "Skills",
                subtitle = "Power commands",
                section = "BENTO",
                icon = Icons.Rounded.Bolt,
                accent = AuroraViolet,
                onClick = {
                    onDismiss()
                    onOpenAllFeaturesGuide()
                }
            ),
            DrawerMenuItemData(
                id = "permissions",
                title = "Permissions",
                subtitle = "Device access",
                section = "BENTO",
                icon = Icons.Rounded.Tune,
                accent = AuroraTeal,
                onClick = {
                    onDismiss()
                    onOpenAllPermissions()
                }
            ),
            DrawerMenuItemData(
                id = "accessibility",
                title = "Accessibility",
                subtitle = "Auto-tap & screen service",
                section = "SYSTEM",
                icon = Icons.Rounded.AccessibilityNew,
                accent = SkyGlowLight,
                onClick = {
                    onDismiss()
                    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }
                }
            ),
            DrawerMenuItemData(
                id = "settings",
                title = "Settings",
                subtitle = "Orb, wake word & controls",
                section = "SYSTEM",
                icon = Icons.Rounded.Settings,
                accent = AuroraViolet,
                onClick = {
                    onDismiss()
                    onOpenSettings()
                }
            ),
            DrawerMenuItemData(
                id = "api_key",
                title = "API Key",
                subtitle = "Gemini neural link key",
                section = "SYSTEM",
                icon = Icons.Rounded.Key,
                accent = ChampagneGold,
                onClick = {
                    onDismiss()
                    onOpenApiKey()
                }
            ),
            DrawerMenuItemData(
                id = "rules",
                title = "Zoya ke rules",
                subtitle = "Voice etiquette & guide",
                section = "SYSTEM",
                icon = Icons.Rounded.VerifiedUser,
                accent = EmeraldGlow,
                onClick = {
                    onDismiss()
                    onOpenRules()
                }
            ),
            DrawerMenuItemData(
                id = "upgrade",
                title = "Upgrade",
                subtitle = if (availableUpdateTag != null) "Ready to install" else "Check latest build",
                section = "CONCIERGE",
                icon = Icons.Rounded.Star,
                accent = AmberWarm,
                badge = availableUpdateTag,
                showIndicatorDot = availableUpdateTag != null,
                dotColor = AmberWarm,
                onClick = {
                    onDismiss()
                    onOpenAppUpdate()
                }
            ),
            DrawerMenuItemData(
                id = "notifications",
                title = "Notifications",
                subtitle = if (hasUnreadNotifications) "New alerts waiting" else "Updates & alerts",
                section = "CONCIERGE",
                icon = Icons.Rounded.NotificationsNone,
                accent = SkyGlowLight,
                showIndicatorDot = hasUnreadNotifications,
                dotColor = SkyGlowLight,
                onClick = {
                    onDismiss()
                    onOpenNotifications()
                }
            ),
            DrawerMenuItemData(
                id = "privacy",
                title = "Privacy Policy",
                subtitle = "On-device memory safety",
                section = "FOOTER",
                icon = Icons.Rounded.Lock,
                accent = AuroraTeal,
                onClick = {
                    onDismiss()
                    showPrivacyDialog = true
                }
            ),
            DrawerMenuItemData(
                id = "about",
                title = "About",
                subtitle = "v${BuildConfig.VERSION_NAME} • Jaber Sir",
                section = "FOOTER",
                icon = Icons.Rounded.Info,
                accent = ChampagneGold,
                onClick = {
                    onDismiss()
                    onOpenAbout()
                }
            )
        )
    }

    val filteredItems = remember(searchQuery, allItems) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            allItems
        } else {
            allItems.filter {
                it.title.lowercase().contains(q) || it.subtitle.lowercase().contains(q)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Deep Obsidian Velvet Scrim
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF02040B).copy(alpha = 0.72f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        // Right-Anchored Luxury Atelier Command Panel (anchored to the 3-dot trigger)
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = spring(
                    dampingRatio = 0.86f,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + fadeIn(),
            exit = slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = spring(stiffness = Spring.StiffnessMedium)
            ) + fadeOut()
        ) {
            val panelShape = RoundedCornerShape(topStart = 34.dp, bottomStart = 34.dp)
            Surface(
                shape = panelShape,
                color = Color.Transparent,
                border = BorderStroke(
                    1.1.dp,
                    Brush.verticalGradient(
                        listOf(
                            ChampagneGold.copy(alpha = 0.34f),
                            SkyGlowLight.copy(alpha = 0.16f),
                            AuroraViolet.copy(alpha = 0.12f),
                            PearlWhite.copy(alpha = 0.05f)
                        )
                    )
                ),
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .widthIn(max = 348.dp)
                    .fillMaxHeight()
                    .shadow(28.dp, panelShape, ambientColor = Color.Black, spotColor = SkyGlowPrimary)
                    .clip(panelShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xFF0E152B),
                                ObsidianSurface,
                                ObsidianDeep
                            )
                        )
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Celestial Aurora & Subtle Geometric Hairline Canvas
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ChampagneGold.copy(alpha = 0.11f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.18f, size.height * 0.06f),
                                radius = size.width * 0.72f
                            ),
                            center = Offset(size.width * 0.18f, size.height * 0.06f),
                            radius = size.width * 0.72f
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    SkyGlowPrimary.copy(alpha = 0.12f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.92f, size.height * 0.38f),
                                radius = size.width * 0.65f
                            ),
                            center = Offset(size.width * 0.92f, size.height * 0.38f),
                            radius = size.width * 0.65f
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    AuroraViolet.copy(alpha = 0.10f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.25f, size.height * 0.90f),
                                radius = size.width * 0.58f
                            ),
                            center = Offset(size.width * 0.25f, size.height * 0.90f),
                            radius = size.width * 0.58f
                        )
                        drawCircle(
                            color = PearlWhite.copy(alpha = 0.035f),
                            radius = size.width * 0.55f,
                            center = Offset(size.width * 0.95f, size.height * 0.08f),
                            style = Stroke(width = 1.2f)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        // Atelier Brand Header Card
                        AtelierDrawerHeader(
                            isFreeTrial = isFreeTrial,
                            onDismiss = onDismiss
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // Sleek Frosted Search Capsule
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = ObsidianDeep.copy(alpha = 0.64f),
                            border = BorderStroke(
                                1.dp,
                                Brush.horizontalGradient(
                                    listOf(
                                        ChampagneGold.copy(alpha = 0.22f),
                                        PearlWhite.copy(alpha = 0.08f)
                                    )
                                )
                            ),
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
                                    tint = ChampagneGold.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Settings me dhundo...",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = SilverMuted.copy(alpha = 0.78f)
                                        )
                                    }
                                    BasicTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = PearlWhite),
                                        cursorBrush = SolidColor(ChampagneGold),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("drawer_search_input")
                                    )
                                }
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.size(30.dp)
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

                        // Scrollable Atelier Command Content
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (searchQuery.isNotBlank()) {
                                if (filteredItems.isEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(22.dp),
                                        color = ObsidianElevated.copy(alpha = 0.36f),
                                        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.08f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(22.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Search,
                                                contentDescription = "No search match",
                                                tint = SilverMuted,
                                                modifier = Modifier.size(28.dp)
                                            )
                                            Text(
                                                text = "Kuch nahi mila",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = PearlWhite
                                            )
                                            Text(
                                                text = "Alag keyword try karo, jaise Voice, API, ya Rules.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = SilverMuted,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                } else {
                                    DrawerAtelierSectionTitle(
                                        title = "SEARCH RESULTS",
                                        accent = SkyGlowLight
                                    )
                                    AtelierGroupedRail(items = filteredItems)
                                }
                            } else {
                                // 1. Quick-Studio 2x2 Bento Grid
                                val bentoItems = allItems.filter { it.section == "BENTO" }
                                DrawerAtelierSectionTitle(
                                    title = "STUDIO ESSENTIALS",
                                    accent = ChampagneGold
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    bentoItems.chunked(2).forEach { rowPair ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            rowPair.forEach { item ->
                                                AtelierBentoTile(
                                                    item = item,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            if (rowPair.size == 1) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }

                                // 2. Unified Frosted Glass System Rail
                                val systemItems = allItems.filter { it.section == "SYSTEM" }
                                DrawerAtelierSectionTitle(
                                    title = "CORE & SYSTEM",
                                    accent = SkyGlowLight
                                )
                                AtelierGroupedRail(items = systemItems)

                                // 3. Highlight Concierge Cards (Upgrade + Notifications)
                                val conciergeItems = allItems.filter { it.section == "CONCIERGE" }
                                DrawerAtelierSectionTitle(
                                    title = "CONCIERGE",
                                    accent = EmeraldGlow
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                    conciergeItems.forEach { item ->
                                        AtelierHighlightCard(item = item)
                                    }
                                }

                                // 4. Dual Architectural Footer Strip (Privacy + About)
                                val footerItems = allItems.filter { it.section == "FOOTER" }
                                if (footerItems.size >= 2) {
                                    AtelierDualActionBar(
                                        leftItem = footerItems[0],
                                        rightItem = footerItems[1]
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Metallic Hairline Atelier Footer
                        HorizontalDivider(
                            thickness = 0.8.dp,
                            color = ChampagneGold.copy(alpha = 0.16f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = ChampagneGold.copy(alpha = 0.10f),
                                border = BorderStroke(0.8.dp, ChampagneGold.copy(alpha = 0.30f))
                            ) {
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp
                                    ),
                                    color = ChampagneGold,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                            Text(
                                text = "Crafted by Jaber Sir",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    letterSpacing = 0.4.sp
                                ),
                                color = SilverMuted.copy(alpha = 0.84f)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPrivacyDialog) {
        ZoyaPrivacyDialog(onDismiss = { showPrivacyDialog = false })
    }
}

@Composable
private fun AtelierDrawerHeader(
    isFreeTrial: Boolean,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.horizontalGradient(
                listOf(
                    ChampagneGold.copy(alpha = 0.32f),
                    PearlWhite.copy(alpha = 0.10f)
                )
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        ObsidianElevated.copy(alpha = 0.86f),
                        CardBottomShade.copy(alpha = 0.92f)
                    )
                )
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                ChampagneGold.copy(alpha = 0.25f),
                                SkyGlowPrimary.copy(alpha = 0.20f)
                            )
                        )
                    )
                    .border(1.2.dp, ChampagneGold.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    .padding(2.dp)
                    .clip(RoundedCornerShape(14.dp)),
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Zoya",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = DisplayFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 24.sp
                        ),
                        color = PearlWhite
                    )
                    ProBadgePill(
                        isLocked = isFreeTrial,
                        compact = true,
                        modifier = Modifier.testTag("drawer_subscription_status_badge")
                    )
                }
                Text(
                    text = "ATELIER • JABER SIR",
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp
                    ),
                    color = ChampagneGold.copy(alpha = 0.88f)
                )
            }

            Surface(
                shape = CircleShape,
                color = ObsidianDeep.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.14f)),
                modifier = Modifier
                    .size(48.dp)
                    .minimumInteractiveComponentSize()
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("drawer_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close menu",
                        tint = PearlWhite.copy(alpha = 0.90f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerAtelierSectionTitle(title: String, accent: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 14.dp, height = 2.dp)
                .clip(RoundedCornerShape(50))
                .background(accent.copy(alpha = 0.85f))
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 1.8.sp,
                fontWeight = FontWeight.Bold,
                fontSize = 10.5.sp
            ),
            color = SilverMuted.copy(alpha = 0.92f)
        )
    }
}

@Composable
private fun AtelierBentoTile(
    item: DrawerMenuItemData,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(22.dp)
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(
                    item.accent.copy(alpha = 0.36f),
                    PearlWhite.copy(alpha = 0.06f)
                )
            )
        ),
        modifier = modifier
            .height(94.dp)
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        item.accent.copy(alpha = 0.14f),
                        CardTopHighlight.copy(alpha = 0.92f),
                        CardBottomShade
                    )
                ),
                shape
            )
            .clickable(onClick = item.onClick)
            .testTag("drawer_item_${item.id}")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Subtle top-right corner specular gleam
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(item.accent.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.92f, size.height * 0.12f),
                        radius = size.width * 0.45f
                    ),
                    center = Offset(size.width * 0.92f, size.height * 0.12f),
                    radius = size.width * 0.45f
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 13.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(item.accent.copy(alpha = 0.18f))
                            .border(0.9.dp, item.accent.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.title,
                            tint = item.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(item.accent.copy(alpha = 0.65f))
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        ),
                        color = PearlWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = SilverMuted.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun AtelierGroupedRail(items: List<DrawerMenuItemData>) {
    val shape = RoundedCornerShape(24.dp)
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(
                    PearlWhite.copy(alpha = 0.15f),
                    PearlWhite.copy(alpha = 0.04f)
                )
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        CardTopHighlight.copy(alpha = 0.78f),
                        CardBottomShade.copy(alpha = 0.94f)
                    )
                )
            )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            items.forEachIndexed { idx, item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = item.onClick)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("drawer_item_${item.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(item.accent.copy(alpha = 0.14f))
                            .border(0.8.dp, item.accent.copy(alpha = 0.36f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.title,
                            tint = item.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            ),
                            color = PearlWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            color = SilverMuted.copy(alpha = 0.80f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (!item.badge.isNullOrBlank()) {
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
                    } else if (item.showIndicatorDot) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(item.dotColor)
                        )
                    }

                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = SilverMuted.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (idx < items.lastIndex) {
                    HorizontalDivider(
                        thickness = 0.7.dp,
                        color = PearlWhite.copy(alpha = 0.07f),
                        modifier = Modifier.padding(start = 62.dp, end = 14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AtelierHighlightCard(item: DrawerMenuItemData) {
    val hasAlert = item.showIndicatorDot || !item.badge.isNullOrBlank()
    val shape = RoundedCornerShape(20.dp)
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            if (hasAlert) {
                Brush.horizontalGradient(
                    listOf(
                        item.accent.copy(alpha = 0.55f),
                        PearlWhite.copy(alpha = 0.10f)
                    )
                )
            } else {
                Brush.horizontalGradient(
                    listOf(
                        PearlWhite.copy(alpha = 0.14f),
                        PearlWhite.copy(alpha = 0.04f)
                    )
                )
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        item.accent.copy(alpha = if (hasAlert) 0.18f else 0.09f),
                        CardTopHighlight.copy(alpha = 0.85f),
                        CardBottomShade
                    )
                ),
                shape
            )
            .clickable(onClick = item.onClick)
            .testTag("drawer_item_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(item.accent.copy(alpha = 0.18f))
                    .border(1.dp, item.accent.copy(alpha = 0.48f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.title,
                    tint = item.accent,
                    modifier = Modifier.size(19.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    ),
                    color = PearlWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = SilverMuted.copy(alpha = 0.86f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!item.badge.isNullOrBlank()) {
                Surface(
                    color = EmeraldGlow.copy(alpha = 0.20f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = item.badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = EmeraldGlow,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
            if (item.showIndicatorDot) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(item.dotColor)
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = SilverMuted.copy(alpha = 0.70f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun AtelierDualActionBar(
    leftItem: DrawerMenuItemData,
    rightItem: DrawerMenuItemData
) {
    val shape = RoundedCornerShape(18.dp)
    Surface(
        shape = shape,
        color = ObsidianSurfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.10f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = leftItem.onClick)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .testTag("drawer_item_${leftItem.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                Icon(
                    imageVector = leftItem.icon,
                    contentDescription = leftItem.title,
                    tint = leftItem.accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = leftItem.title,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    color = PearlWhite.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            VerticalDivider(
                thickness = 0.8.dp,
                color = PearlWhite.copy(alpha = 0.12f),
                modifier = Modifier.padding(vertical = 10.dp)
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = rightItem.onClick)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .testTag("drawer_item_${rightItem.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                Icon(
                    imageVector = rightItem.icon,
                    contentDescription = rightItem.title,
                    tint = rightItem.accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = rightItem.title,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    color = PearlWhite.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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

