package com.example.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }

    BackHandler(enabled = visible) {
        onDismiss()
    }

    val openProgress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (visible) {
            spring(dampingRatio = 0.88f, stiffness = 560f)
        } else {
            tween(durationMillis = 200, easing = FastOutSlowInEasing)
        },
        label = "drawerOpenProgress120fps"
    )
    val smoothDragOffset by animateFloatAsState(
        targetValue = dragOffsetPx,
        animationSpec = spring(dampingRatio = 0.90f, stiffness = 920f),
        label = "drawerSwipeOffset120fps"
    )

    val isClosedAndIdle = !visible && openProgress <= 0.005f
    LaunchedEffect(visible, isClosedAndIdle) {
        if (isClosedAndIdle) {
            dragOffsetPx = 0f
            searchQuery = ""
        }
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

    if (visible || openProgress > 0.005f) {
        val listState = rememberLazyListState()
        val pulseTransition = rememberInfiniteTransition(label = "drawerIndicators")
        val dotPulse by pulseTransition.animateFloat(
            initialValue = 0.72f,
            targetValue = 1.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(950, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dotPulse"
        )

        Box(modifier = Modifier.fillMaxSize()) {
            // GPU-Composited Deep Obsidian Velvet Scrim
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = openProgress.coerceIn(0f, 1f)
                    }
                    .background(Color(0xFF02040B).copy(alpha = 0.74f))
                    .clickable(
                        enabled = visible,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )

            // GPU-Accelerated Right-Anchored Luxury Atelier Command Panel (supports 120fps swipe-to-close)
            val panelShape = RoundedCornerShape(topStart = 34.dp, bottomStart = 34.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(0.88f)
                    .widthIn(max = 352.dp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val clamped = openProgress.coerceIn(0f, 1f)
                        val slide = (1f - clamped) * size.width
                        translationX = slide + smoothDragOffset
                        alpha = (clamped * 1.28f).coerceIn(0f, 1f)
                        val scale = 0.965f + 0.035f * clamped
                        scaleX = scale
                        scaleY = scale
                    }
                    .draggable(
                        orientation = Orientation.Horizontal,
                        enabled = visible,
                        state = rememberDraggableState { delta ->
                            dragOffsetPx = (dragOffsetPx + delta).coerceAtLeast(0f)
                        },
                        onDragStopped = { velocity ->
                            if (dragOffsetPx > 110f || velocity > 620f) {
                                onDismiss()
                            } else {
                                dragOffsetPx = 0f
                            }
                        }
                    )
            ) {
                Surface(
                    shape = panelShape,
                    color = Color.Transparent,
                    border = BorderStroke(
                        1.1.dp,
                        Brush.verticalGradient(
                            listOf(
                                ChampagneGold.copy(alpha = 0.36f),
                                SkyGlowLight.copy(alpha = 0.18f),
                                AuroraViolet.copy(alpha = 0.14f),
                                PearlWhite.copy(alpha = 0.05f)
                            )
                        )
                    ),
                    modifier = Modifier
                        .fillMaxSize()
                        .shadow(24.dp, panelShape, ambientColor = Color.Black, spotColor = SkyGlowPrimary)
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
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val topGoldCenter = Offset(size.width * 0.18f, size.height * 0.06f)
                                val topGoldRadius = size.width * 0.72f
                                val topGoldBrush = Brush.radialGradient(
                                    colors = listOf(ChampagneGold.copy(alpha = 0.12f), Color.Transparent),
                                    center = topGoldCenter,
                                    radius = topGoldRadius
                                )

                                val midSkyCenter = Offset(size.width * 0.92f, size.height * 0.38f)
                                val midSkyRadius = size.width * 0.65f
                                val midSkyBrush = Brush.radialGradient(
                                    colors = listOf(SkyGlowPrimary.copy(alpha = 0.13f), Color.Transparent),
                                    center = midSkyCenter,
                                    radius = midSkyRadius
                                )

                                val bottomVioletCenter = Offset(size.width * 0.25f, size.height * 0.90f)
                                val bottomVioletRadius = size.width * 0.58f
                                val bottomVioletBrush = Brush.radialGradient(
                                    colors = listOf(AuroraViolet.copy(alpha = 0.11f), Color.Transparent),
                                    center = bottomVioletCenter,
                                    radius = bottomVioletRadius
                                )

                                val ringCenter = Offset(size.width * 0.95f, size.height * 0.08f)
                                val ringRadius = size.width * 0.55f

                                onDrawBehind {
                                    drawCircle(topGoldBrush, radius = topGoldRadius, center = topGoldCenter)
                                    drawCircle(midSkyBrush, radius = midSkyRadius, center = midSkyCenter)
                                    drawCircle(bottomVioletBrush, radius = bottomVioletRadius, center = bottomVioletCenter)
                                    drawCircle(
                                        color = PearlWhite.copy(alpha = 0.04f),
                                        radius = ringRadius,
                                        center = ringCenter,
                                        style = Stroke(width = 1.2f)
                                    )
                                }
                            }
                    ) {
                        // Subtle left-edge swipe indicator pill
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 5.dp)
                                .size(width = 3.dp, height = 42.dp)
                                .clip(RoundedCornerShape(50))
                                .background(PearlWhite.copy(alpha = 0.14f))
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(horizontal = 18.dp, vertical = 14.dp)
                        ) {
                            // Staggered Header Card
                            Box(
                                modifier = Modifier.staggeredDrawerReveal(
                                    progressProvider = { openProgress },
                                    startAt = 0.0f,
                                    endAt = 0.72f
                                )
                            ) {
                                AtelierDrawerHeader(
                                    isFreeTrial = isFreeTrial,
                                    onDismiss = onDismiss
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // Staggered Sleek Frosted Search Capsule
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = ObsidianDeep.copy(alpha = 0.64f),
                                border = BorderStroke(
                                    1.dp,
                                    Brush.horizontalGradient(
                                        listOf(
                                            ChampagneGold.copy(alpha = 0.24f),
                                            PearlWhite.copy(alpha = 0.08f)
                                        )
                                    )
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .staggeredDrawerReveal(
                                        progressProvider = { openProgress },
                                        startAt = 0.05f,
                                        endAt = 0.78f
                                    )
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

                            Spacer(modifier = Modifier.height(12.dp))

                            // 120fps LazyColumn Atelier Command Content with Smooth Search Transitions
                            AnimatedContent(
                                targetState = searchQuery.isNotBlank(),
                                transitionSpec = {
                                    (fadeIn(tween(150)) + scaleIn(initialScale = 0.97f, animationSpec = tween(150))) togetherWith
                                        fadeOut(tween(110))
                                },
                                modifier = Modifier.weight(1f),
                                label = "drawerSearchSwap"
                            ) { isSearching ->
                                if (isSearching) {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(bottom = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        if (filteredItems.isEmpty()) {
                                            item(key = "empty_search") {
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
                                            }
                                        } else {
                                            item(key = "search_title") {
                                                DrawerAtelierSectionTitle(
                                                    title = "SEARCH RESULTS",
                                                    accent = SkyGlowLight
                                                )
                                            }
                                            item(key = "search_rail") {
                                                AtelierGroupedRail(items = filteredItems)
                                            }
                                        }
                                    }
                                } else {
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(bottom = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        // 1. Quick-Studio 2x2 Bento Grid
                                        item(key = "bento_section") {
                                            val bentoItems = remember(allItems) { allItems.filter { it.section == "BENTO" } }
                                            Column(
                                                modifier = Modifier.staggeredDrawerReveal(
                                                    progressProvider = { openProgress },
                                                    startAt = 0.10f,
                                                    endAt = 0.85f
                                                ),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                DrawerAtelierSectionTitle(
                                                    title = "STUDIO ESSENTIALS",
                                                    accent = ChampagneGold
                                                )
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
                                        }

                                        // 2. Unified Frosted Glass System Rail
                                        item(key = "system_section") {
                                            val systemItems = remember(allItems) { allItems.filter { it.section == "SYSTEM" } }
                                            Column(
                                                modifier = Modifier.staggeredDrawerReveal(
                                                    progressProvider = { openProgress },
                                                    startAt = 0.18f,
                                                    endAt = 0.92f
                                                ),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                DrawerAtelierSectionTitle(
                                                    title = "CORE & SYSTEM",
                                                    accent = SkyGlowLight
                                                )
                                                AtelierGroupedRail(items = systemItems)
                                            }
                                        }

                                        // 3. Highlight Concierge Cards (Upgrade + Notifications)
                                        item(key = "concierge_section") {
                                            val conciergeItems = remember(allItems) { allItems.filter { it.section == "CONCIERGE" } }
                                            Column(
                                                modifier = Modifier.staggeredDrawerReveal(
                                                    progressProvider = { openProgress },
                                                    startAt = 0.24f,
                                                    endAt = 0.97f
                                                ),
                                                verticalArrangement = Arrangement.spacedBy(9.dp)
                                            ) {
                                                DrawerAtelierSectionTitle(
                                                    title = "CONCIERGE",
                                                    accent = EmeraldGlow
                                                )
                                                conciergeItems.forEach { item ->
                                                    AtelierHighlightCard(
                                                        item = item,
                                                        dotPulse = dotPulse
                                                    )
                                                }
                                            }
                                        }

                                        // 4. Dual Architectural Footer Strip (Privacy + About)
                                        item(key = "footer_actions") {
                                            val footerItems = remember(allItems) { allItems.filter { it.section == "FOOTER" } }
                                            if (footerItems.size >= 2) {
                                                Box(
                                                    modifier = Modifier.staggeredDrawerReveal(
                                                        progressProvider = { openProgress },
                                                        startAt = 0.28f,
                                                        endAt = 1.0f
                                                    )
                                                ) {
                                                    AtelierDualActionBar(
                                                        leftItem = footerItems[0],
                                                        rightItem = footerItems[1]
                                                    )
                                                }
                                            }
                                        }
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
    }

    if (showPrivacyDialog) {
        ZoyaPrivacyDialog(onDismiss = { showPrivacyDialog = false })
    }
}

private fun Modifier.staggeredDrawerReveal(
    progressProvider: () -> Float,
    startAt: Float,
    endAt: Float
): Modifier = this.graphicsLayer {
    val raw = progressProvider().coerceIn(0f, 1f)
    val span = (endAt - startAt).coerceAtLeast(0.01f)
    val local = ((raw - startAt) / span).coerceIn(0f, 1f)
    translationX = (1f - local) * 32f
    alpha = local
}

@Composable
private fun Modifier.zoyaSpringPress(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.68f,
            stiffness = 820f
        ),
        label = "zoyaSpringPress"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
private fun AtelierDrawerHeader(
    isFreeTrial: Boolean,
    onDismiss: () -> Unit
) {
    val closeInteraction = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.horizontalGradient(
                listOf(
                    ChampagneGold.copy(alpha = 0.34f),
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
                        ObsidianElevated.copy(alpha = 0.88f),
                        CardBottomShade.copy(alpha = 0.94f)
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
                onClick = onDismiss,
                interactionSource = closeInteraction,
                shape = CircleShape,
                color = ObsidianDeep.copy(alpha = 0.62f),
                border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.16f)),
                modifier = Modifier
                    .size(48.dp)
                    .minimumInteractiveComponentSize()
                    .zoyaSpringPress(closeInteraction, pressedScale = 0.90f)
                    .testTag("drawer_close_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close menu",
                        tint = PearlWhite.copy(alpha = 0.92f),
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
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(
                    item.accent.copy(alpha = 0.38f),
                    PearlWhite.copy(alpha = 0.06f)
                )
            )
        ),
        modifier = modifier
            .height(94.dp)
            .minimumInteractiveComponentSize()
            .zoyaSpringPress(interactionSource, pressedScale = 0.95f)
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
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = item.accent),
                onClick = item.onClick
            )
            .testTag("drawer_item_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val center = Offset(size.width * 0.92f, size.height * 0.12f)
                    val radius = size.width * 0.45f
                    val glow = Brush.radialGradient(
                        colors = listOf(item.accent.copy(alpha = 0.22f), Color.Transparent),
                        center = center,
                        radius = radius
                    )
                    onDrawBehind {
                        drawCircle(glow, radius = radius, center = center)
                    }
                }
        ) {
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
                val rowInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .zoyaSpringPress(rowInteraction, pressedScale = 0.98f)
                        .clickable(
                            interactionSource = rowInteraction,
                            indication = androidx.compose.material3.ripple(color = item.accent),
                            onClick = item.onClick
                        )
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
private fun AtelierHighlightCard(
    item: DrawerMenuItemData,
    dotPulse: Float = 1f
) {
    val hasAlert = item.showIndicatorDot || !item.badge.isNullOrBlank()
    val shape = RoundedCornerShape(20.dp)
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(
            1.dp,
            if (hasAlert) {
                Brush.horizontalGradient(
                    listOf(
                        item.accent.copy(alpha = 0.58f),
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
            .zoyaSpringPress(interactionSource, pressedScale = 0.97f)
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
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = item.accent),
                onClick = item.onClick
            )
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
                        .graphicsLayer {
                            scaleX = dotPulse
                            scaleY = dotPulse
                        }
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
    val leftInteraction = remember { MutableInteractionSource() }
    val rightInteraction = remember { MutableInteractionSource() }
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
                    .zoyaSpringPress(leftInteraction, pressedScale = 0.96f)
                    .clickable(
                        interactionSource = leftInteraction,
                        indication = androidx.compose.material3.ripple(color = leftItem.accent),
                        onClick = leftItem.onClick
                    )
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
                    .zoyaSpringPress(rightInteraction, pressedScale = 0.96f)
                    .clickable(
                        interactionSource = rightInteraction,
                        indication = androidx.compose.material3.ripple(color = rightItem.accent),
                        onClick = rightItem.onClick
                    )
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
private fun ZoyaDialogEntranceContainer(
    accent: Color,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        entrance.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = 0.82f,
                stiffness = 540f
            )
        )
    }
    val shape = RoundedCornerShape(30.dp)
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(
            1.1.dp,
            Brush.linearGradient(
                listOf(
                    accent.copy(alpha = 0.50f),
                    SkyGlowLight.copy(alpha = 0.22f),
                    PearlWhite.copy(alpha = 0.06f)
                )
            )
        ),
        shadowElevation = 24.dp,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = entrance.value.coerceIn(0f, 1.1f)
                val s = 0.90f + 0.10f * p
                scaleX = s
                scaleY = s
                alpha = p.coerceIn(0f, 1f)
                translationY = (1f - p.coerceIn(0f, 1f)) * 28f
            }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF101933),
                        ObsidianSurface.copy(alpha = 0.98f),
                        ObsidianDeep
                    )
                )
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawWithCache {
                    val topCenter = Offset(size.width * 0.5f, -size.height * 0.05f)
                    val topRadius = size.width * 0.72f
                    val topAura = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.18f), Color.Transparent),
                        center = topCenter,
                        radius = topRadius
                    )
                    val cornerCenter = Offset(size.width * 0.92f, size.height * 0.92f)
                    val cornerRadius = size.width * 0.45f
                    val cornerAura = Brush.radialGradient(
                        colors = listOf(AuroraViolet.copy(alpha = 0.11f), Color.Transparent),
                        center = cornerCenter,
                        radius = cornerRadius
                    )
                    onDrawBehind {
                        drawCircle(topAura, radius = topRadius, center = topCenter)
                        drawCircle(cornerAura, radius = cornerRadius, center = cornerCenter)
                    }
                }
        ) {
            content()

            val closeInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = onDismiss,
                interactionSource = closeInteraction,
                shape = CircleShape,
                color = ObsidianDeep.copy(alpha = 0.58f),
                border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 12.dp)
                    .size(40.dp)
                    .minimumInteractiveComponentSize()
                    .zoyaSpringPress(closeInteraction, pressedScale = 0.90f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close dialog",
                        tint = SilverMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoyaPrivacyDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        ZoyaDialogEntranceContainer(accent = AuroraTeal, onDismiss = onDismiss) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(end = 36.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(AuroraTeal.copy(alpha = 0.18f))
                            .border(1.dp, AuroraTeal.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = AuroraTeal,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = "Privacy Policy",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite
                    )
                }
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
                    SoftClayUpdateActionButton(label = "Theek ache", accent = AuroraTeal, onClick = onDismiss)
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
    val isUpdateReady = result is UpdateCheckResult.Success && result.release.isUpdateAvailable
    val isLoading = result is UpdateCheckResult.Loading
    val isError = result is UpdateCheckResult.Error
    val accent = when {
        isError -> CrimsonSoft
        isUpdateReady -> ChampagneGold
        isLoading -> SkyGlowLight
        else -> EmeraldGlow
    }

    val orbitTransition = rememberInfiniteTransition(label = "updateOrbit120fps")
    val orbitAngle by orbitTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isLoading) 1600 else 6500, easing = LinearEasing),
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

    Dialog(onDismissRequest = onDismiss) {
        ZoyaDialogEntranceContainer(accent = accent, onDismiss = onDismiss) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Orbital Rotating Emblem Badge
                Box(
                    modifier = Modifier.size(84.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationZ = orbitAngle
                            }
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
                            .size(64.dp)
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

                // Luxury Gradient Header Title
                Text(
                    text = "Zoya Update",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        brush = Brush.horizontalGradient(
                            listOf(PearlWhite, SkyGlowLight, ChampagneGold)
                        )
                    ),
                    textAlign = TextAlign.Center
                )

                // Sleek Build Version Capsule
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ObsidianDeep.copy(alpha = 0.68f),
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
                            text = if (isUpdateReady && result is UpdateCheckResult.Success) {
                                "v${BuildConfig.VERSION_NAME}  →  ${result.release.tagName}"
                            } else {
                                "BUILD v${BuildConfig.VERSION_NAME}"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.9.sp
                            ),
                            color = PearlWhite
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = accent.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = when {
                                    isUpdateReady -> "NEW"
                                    isLoading -> "SYNC"
                                    isError -> "RETRY"
                                    else -> "LATEST"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.8.sp
                                ),
                                color = accent,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Inner Frosted Status Card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianDeep.copy(alpha = 0.54f),
                    border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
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
                                    text = "Zoya server theke latest build check kora hochhe...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SkyGlowLight,
                                    textAlign = TextAlign.Center
                                )
                            }

                            is UpdateCheckResult.Success -> {
                                val release = result.release
                                if (release.isUpdateAvailable) {
                                    Text(
                                        text = "Naya update ready: ${release.tagName}",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = ChampagneGold,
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
                                            maxLines = 8,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "Sobcheye latest version cholche ✨",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = EmeraldGlow,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "Abhi check kiya — tum already latest build par ho.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SilverMuted,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            is UpdateCheckResult.NoReleases -> {
                                Text(
                                    text = "Sobcheye latest version cholche ✨",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = EmeraldGlow,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "Abhi check kiya — tum already latest build par ho.",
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

                Spacer(modifier = Modifier.height(2.dp))

                // Tactile Gradient CTA Pill
                if (result is UpdateCheckResult.Success && result.release.isUpdateAvailable) {
                    val targetUrl = result.release.apkDownloadUrl ?: result.release.htmlUrl
                    SoftClayUpdateActionButton(
                        label = if (result.release.apkDownloadUrl != null) "Update Download Koro" else "Release Page Kholo",
                        icon = Icons.Rounded.SystemUpdate,
                        accent = EmeraldGlow,
                        fillWidth = true,
                        onClick = { onOpenUrl(targetUrl) }
                    )
                } else {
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
        }
    }
}

@Composable
private fun SoftClayUpdateActionButton(
    label: String,
    icon: ImageVector? = null,
    accent: Color = SkyGlowLight,
    fillWidth: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(
            1.1.dp,
            Brush.horizontalGradient(
                listOf(
                    accent.copy(alpha = 0.65f),
                    AuroraViolet.copy(alpha = 0.45f),
                    PearlWhite.copy(alpha = 0.14f)
                )
            )
        ),
        modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .minimumInteractiveComponentSize()
            .zoyaSpringPress(interactionSource, pressedScale = 0.96f)
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        accent.copy(alpha = 0.28f),
                        AuroraViolet.copy(alpha = 0.22f),
                        ObsidianElevated.copy(alpha = 0.95f)
                    )
                ),
                shape
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = PearlWhite,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.2.sp
                ),
                color = PearlWhite
            )
        }
    }
}

@Composable
fun ZoyaRulesDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        ZoyaDialogEntranceContainer(accent = EmeraldGlow, onDismiss = onDismiss) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(end = 36.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(EmeraldGlow.copy(alpha = 0.18f))
                            .border(1.dp, EmeraldGlow.copy(alpha = 0.45f), RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = EmeraldGlow,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = "Zoya ke rules",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite
                    )
                }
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
                    SoftClayUpdateActionButton(label = "Theek ache", accent = EmeraldGlow, onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
fun AboutZoyaDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        ZoyaDialogEntranceContainer(accent = ChampagneGold, onDismiss = onDismiss) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.2.dp, ChampagneGold.copy(alpha = 0.55f), RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.zoya_brand_logo),
                        contentDescription = "Zoya Logo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Text(
                    text = "Zoya Assistant",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                        brush = Brush.horizontalGradient(listOf(PearlWhite, ChampagneGold))
                    )
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ChampagneGold.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.40f))
                ) {
                    Text(
                        text = "Version v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = ChampagneGold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = "Created with ♥ by Jaber Sir",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SilverMuted
                )
                Spacer(modifier = Modifier.height(6.dp))
                SoftClayUpdateActionButton(label = "Close", accent = ChampagneGold, onClick = onDismiss)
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
        ZoyaDialogEntranceContainer(accent = SkyGlowLight, onDismiss = onDismiss) {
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
                    SoftClayUpdateActionButton(label = "Baad me", accent = SilverMuted, onClick = onDismiss)
                    SoftClayUpdateActionButton(label = "Allow karo", accent = SkyGlowLight, onClick = onAllow)
                }
            }
        }
    }
}

