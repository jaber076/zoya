package com.example.ui

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.agents.AgentTaskItem
import com.example.agents.AgentTaskStatus
import com.example.agents.AgentWorkStatus
import com.example.agents.ZoyaAgentProfile
import com.example.agents.ZoyaAgentRoster
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun ZoyaNightOffice3DCard(
    statuses: Map<String, AgentWorkStatus>,
    activeSpeakerId: String?,
    selectedAgentId: String?,
    isMicActive: Boolean,
    isMeetingMode: Boolean,
    babluConnected: Boolean,
    activeModelByAgent: Map<String, String>,
    modelNotesByAgent: Map<String, String>,
    currentTasksByAgent: Map<String, AgentTaskItem>,
    onAgentSelected: (String) -> Unit,
    onToggleMeetingMode: () -> Unit,
    onSwitchToCompactDeck: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPreview = LocalInspectionMode.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val currentOnAgentSelected by rememberUpdatedState(onAgentSelected)
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }

    val stateJson = remember(
        statuses,
        activeSpeakerId,
        selectedAgentId,
        isMicActive,
        isMeetingMode,
        babluConnected,
        activeModelByAgent,
        modelNotesByAgent,
        currentTasksByAgent
    ) {
        val failedIds = currentTasksByAgent.values
            .filter { it.status == AgentTaskStatus.FAILED }
            .map { it.agentId }
            .distinct()
        val fallbackIds = ZoyaAgentRoster.all.filter { ag ->
            val note = modelNotesByAgent[ag.id]
            val activeLbl = activeModelByAgent[ag.id]
            !note.isNullOrBlank() ||
                (activeLbl?.contains("Fallback", ignoreCase = true) == true) ||
                (activeLbl?.contains("Canvas", ignoreCase = true) == true)
        }.map { it.id }

        buildJsonObject {
            if (selectedAgentId != null) put("selectedAgentId", selectedAgentId)
            if (activeSpeakerId != null) put("activeSpeakerId", activeSpeakerId)
            put("isMicActive", isMicActive)
            put("isMeetingMode", isMeetingMode)
            putJsonObject("statuses") {
                ZoyaAgentRoster.all.forEach { ag ->
                    put(ag.id, (statuses[ag.id] ?: AgentWorkStatus.IDLE).name)
                }
            }
            putJsonObject("tasks") {
                ZoyaAgentRoster.all.forEach { ag ->
                    val t = currentTasksByAgent[ag.id]
                    val shortTitle = t?.title
                        ?.removePrefix("${ag.name} • ")
                        ?.trim()
                        ?.take(34)
                        .orEmpty()
                    put(ag.id, shortTitle)
                }
            }
            put("failedIds", buildJsonArray { failedIds.forEach { add(it) } })
            put("fallbackIds", buildJsonArray { fallbackIds.forEach { add(it) } })
            put("standbyIds", buildJsonArray { if (!babluConnected) add(ZoyaAgentRoster.BABLU.id) })
        }.toString()
    }

    LaunchedEffect(stateJson, pageReady, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (!pageReady) return@LaunchedEffect
        val escaped = stateJson
            .replace("\\", "\\\\")
            .replace("'", "\\'")
        wv.evaluateJavascript("window.updateOfficeState && window.updateOfficeState('$escaped');", null)
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    val hudAgent: ZoyaAgentProfile = remember(activeSpeakerId, selectedAgentId, isMicActive) {
        when {
            !isMicActive && activeSpeakerId != null -> ZoyaAgentRoster.byId(activeSpeakerId) ?: ZoyaAgentRoster.ARUHI
            selectedAgentId != null -> ZoyaAgentRoster.byId(selectedAgentId) ?: ZoyaAgentRoster.ARUHI
            else -> ZoyaAgentRoster.ARUHI
        }
    }
    val hudAccent = Color(hudAgent.badgeHex)
    val hudModel = activeModelByAgent[hudAgent.id]?.takeIf { it.isNotBlank() } ?: hudAgent.primaryModelLabel
    val hudFallbackNote = modelNotesByAgent[hudAgent.id]
    val hudIsFallback = !hudFallbackNote.isNullOrBlank() ||
        hudModel.contains("Fallback", ignoreCase = true) ||
        hudModel.contains("Canvas", ignoreCase = true)
    val hudTask = currentTasksByAgent[hudAgent.id]
    val hudIsSpeaking = !isMicActive && activeSpeakerId == hudAgent.id
    val hudPreviewPainter = if (isPreview) painterResource(hudAgent.avatarRes) else null

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF080D21),
        border = BorderStroke(
            width = if (isMicActive || isMeetingMode) 1.5.dp else 1.dp,
            color = when {
                isMicActive -> Color(0xFF34D399).copy(alpha = 0.72f)
                isMeetingMode -> Color(0xFF34D399).copy(alpha = 0.45f)
                else -> Color(0xFF6366F1).copy(alpha = 0.30f)
            }
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .testTag("night_office_3d_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF152050), Color(0xFF0A1029), Color(0xFF050814))
                    )
                )
        ) {
            if (!isPreview) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(AndroidColor.TRANSPARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.cacheMode = WebSettings.LOAD_DEFAULT
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.setSupportZoom(false)
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    pageReady = true
                                }
                            }
                            addJavascriptInterface(object {
                                @JavascriptInterface
                                fun onAgentClicked(agentId: String) {
                                    mainHandler.post {
                                        currentOnAgentSelected(agentId)
                                    }
                                }
                            }, "ZoyaOfficeBridge")

                            setOnTouchListener { v, event ->
                                when (event.actionMasked) {
                                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                                        v.parent?.requestDisallowInterceptTouchEvent(true)
                                    }
                                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                        v.parent?.requestDisallowInterceptTouchEvent(false)
                                    }
                                }
                                false
                            }

                            loadUrl("file:///android_asset/zoya_night_office.html")
                            webViewRef = this
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Zynex Tech 3D Office",
                        color = PearlWhite.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            // Minimal top-right controls only (no "রাতের AI অফিস" label blocking the scene!)
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isMeetingMode) Color(0xFF10B981).copy(alpha = 0.24f) else Color(0xFF070C1D).copy(alpha = 0.76f),
                    border = BorderStroke(
                        0.9.dp,
                        if (isMeetingMode) Color(0xFF34D399).copy(alpha = 0.7f) else Color.White.copy(alpha = 0.14f)
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onToggleMeetingMode)
                        .testTag("office_meeting_toggle_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isMeetingMode) Icons.Rounded.Workspaces else Icons.Rounded.Groups,
                            contentDescription = if (isMeetingMode) "Send agents back to work desks" else "Call all agents to meeting table",
                            tint = if (isMeetingMode) Color(0xFF6EE7B7) else Color(0xFF38BDF8),
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = if (isMeetingMode) "Work" else "Meeting",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            ),
                            color = if (isMeetingMode) Color(0xFF6EE7B7) else PearlWhite
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xFF070C1D).copy(alpha = 0.76f),
                    border = BorderStroke(0.9.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onSwitchToCompactDeck)
                        .testTag("toggle_home_deck_mode_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ViewAgenda,
                            contentDescription = "Switch to compact list view",
                            tint = Color(0xFF93C5FD),
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "List",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            ),
                            color = PearlWhite
                        )
                    }
                }
            }

            // Ultra-slim bottom HUD showing focused/speaking agent + smart model
            AnimatedContent(
                targetState = Triple(hudAgent.id, hudModel, hudIsSpeaking),
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                label = "office_hud_agent",
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp, vertical = 8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF070C1B).copy(alpha = 0.84f),
                    border = BorderStroke(
                        width = if (hudIsSpeaking || selectedAgentId == hudAgent.id) 1.2.dp else 0.8.dp,
                        color = if (hudTask?.status == AgentTaskStatus.FAILED) Color(0xFFF87171) else hudAccent.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAgentSelected(hudAgent.id) }
                        .testTag("office_hud_selected_agent")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .aspectRatio(1f)
                                .clip(CircleShape)
                                .border(1.2.dp, hudAccent, CircleShape)
                        ) {
                            AsyncImage(
                                model = hudAgent.avatarRes,
                                contentDescription = "${hudAgent.name} avatar",
                                placeholder = hudPreviewPainter,
                                error = hudPreviewPainter,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(0.5.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = hudAgent.name,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp
                                    ),
                                    color = PearlWhite,
                                    maxLines = 1
                                )
                                Text(
                                    text = hudAgent.capabilityTag,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = hudAccent,
                                    maxLines = 1
                                )
                                if (hudIsFallback) {
                                    Text(
                                        text = "• Fallback",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = Color(0xFFFBBF24),
                                        maxLines = 1
                                    )
                                }
                            }
                            Text(
                                text = when {
                                    hudIsSpeaking -> "Speaking live • $hudModel"
                                    hudTask != null -> "$hudModel • ${hudTask.title.removePrefix("${hudAgent.name} • ").trim()}"
                                    else -> hudModel
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = if (hudIsSpeaking) Color(0xFF6EE7B7) else SilverMuted.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (hudIsSpeaking) {
                            AnimatedSoundWaveBars(
                                color = hudAccent,
                                isAnimating = true,
                                barCount = 4,
                                maxHeightDp = 11,
                                barWidthDp = 2
                            )
                        }
                    }
                }
            }
        }
    }
}
