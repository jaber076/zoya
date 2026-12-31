package com.example.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.agents.LivePlatformConnectors
import com.example.agents.StudioMediaAsset
import com.example.agents.ZoyaAgentModelEngine
import com.example.agents.ZoyaAgentRoster
import com.example.agents.ZoyaAgentTeamManager
import com.example.features.ZoyaAutoReplyManager
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.velox.VeloxTouchCampaignManager
import com.example.velox.VeloxVoiceGender
import com.example.whatsapp.WhatsAppPersonalTeamManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ZoyaAgentSettingsSheet(
    onDismiss: () -> Unit,
    onSettingsSaved: () -> Unit,
    onRunDailyNow: () -> Unit,
    onOpenLiveApps: () -> Unit = {},
    onOpenVeloxDashboard: () -> Unit = {},
    onOpenWhatsAppTeam: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        VeloxTouchCampaignManager.ensureLoaded(context)
        WhatsAppPersonalTeamManager.ensureLoaded(context)
    }

    val connState by LivePlatformConnectors.state.collectAsStateWithLifecycle()
    val autoDailyEnabled by ZoyaAgentTeamManager.autoDailyEnabled.collectAsStateWithLifecycle()
    val dailyTargetCount by ZoyaAgentTeamManager.dailyTargetCount.collectAsStateWithLifecycle()
    val savedNiche by ZoyaAgentTeamManager.channelNiche.collectAsStateWithLifecycle()
    val lastAutoRunDate by ZoyaAgentTeamManager.lastAutoRunDate.collectAsStateWithLifecycle()
    val activeModelByAgent by ZoyaAgentTeamManager.activeModelByAgent.collectAsStateWithLifecycle()
    val modelNotesByAgent by ZoyaAgentTeamManager.modelNotesByAgent.collectAsStateWithLifecycle()
    val mediaAssets by ZoyaAgentTeamManager.mediaAssets.collectAsStateWithLifecycle()
    val autoReplyEnabled by ZoyaAutoReplyManager.isEnabledFlow.collectAsStateWithLifecycle()
    val autoReplyMode by ZoyaAutoReplyManager.replyModeFlow.collectAsStateWithLifecycle()
    val veloxSavedUrl by VeloxTouchCampaignManager.officialDownloadUrl.collectAsStateWithLifecycle()
    val veloxSavedGender by VeloxTouchCampaignManager.preferredVoiceGender.collectAsStateWithLifecycle()
    val veloxSavedVoiceLang by VeloxTouchCampaignManager.preferredVoiceLang.collectAsStateWithLifecycle()
    val waCloudConfig by WhatsAppPersonalTeamManager.cloudConfig.collectAsStateWithLifecycle()
    val waWasenderConfig by WhatsAppPersonalTeamManager.wasenderConfig.collectAsStateWithLifecycle()
    val waActiveAgentId by WhatsAppPersonalTeamManager.activeAgentId.collectAsStateWithLifecycle()
    val waNotifPrefs by WhatsAppPersonalTeamManager.notificationPrefs.collectAsStateWithLifecycle()

    var apiKeyInput by remember { mutableStateOf(prefs.getString("api_key", "") ?: "") }
    var showApiKey by remember { mutableStateOf(false) }
    var cfAccountIdInput by remember { mutableStateOf(prefs.getString("cf_account_id", "") ?: "") }
    var cfApiTokenInput by remember { mutableStateOf(prefs.getString("cf_api_token", "") ?: "") }
    var showCfToken by remember { mutableStateOf(false) }
    var agnesKeyInput by remember { mutableStateOf(prefs.getString("agnes_api_key", "") ?: "") }
    var showAgnesKey by remember { mutableStateOf(false) }
    var userNameInput by remember { mutableStateOf(prefs.getString("user_name", "") ?: "") }
    var nicheInput by remember(savedNiche) { mutableStateOf(savedNiche) }
    var veloxUrlInput by remember(veloxSavedUrl) { mutableStateOf(veloxSavedUrl) }
    var veloxVoiceGender by remember(veloxSavedGender) { mutableStateOf(veloxSavedGender) }
    var veloxVoiceLang by remember(veloxSavedVoiceLang) { mutableStateOf(veloxSavedVoiceLang) }
    var selectedLang by remember {
        mutableStateOf(ZoyaLanguage.fromKey(prefs.getString("preferred_language", null)))
    }
    var mediaFilter by remember { mutableStateOf("ALL") } // "ALL" | "VIDEO" | "BANNER"

    val hasBundledKey = remember {
        VoicePreviewPlayer.isValidGeminiKey(BuildConfig.GEMINI_API_KEY)
    }
    val hasBundledCloudflare = remember {
        BuildConfig.CLOUDFLARE_ACCOUNT_ID.length >= 12 &&
            !BuildConfig.CLOUDFLARE_ACCOUNT_ID.contains("MY_CLOUDFLARE", ignoreCase = true) &&
            BuildConfig.CLOUDFLARE_API_TOKEN.length >= 12 &&
            !BuildConfig.CLOUDFLARE_API_TOKEN.contains("MY_CLOUDFLARE", ignoreCase = true)
    }
    val hasActiveCloudflare = remember(cfAccountIdInput, cfApiTokenInput, hasBundledCloudflare) {
        (cfAccountIdInput.trim().length >= 12 && cfApiTokenInput.trim().length >= 12) || hasBundledCloudflare
    }
    val hasBundledAgnes = remember {
        BuildConfig.AGNES_API_KEY.length >= 12 &&
            !BuildConfig.AGNES_API_KEY.contains("MY_AGNES", ignoreCase = true)
    }
    val hasActiveAgnes = remember(agnesKeyInput, hasBundledAgnes) {
        agnesKeyInput.trim().length >= 12 || hasBundledAgnes
    }
    val hasActiveKey = remember(apiKeyInput, hasBundledKey) {
        VoicePreviewPlayer.isValidGeminiKey(apiKeyInput) || hasBundledKey
    }

    val realVideoCount = remember(mediaAssets) {
        mediaAssets.count { it.mediaType == "VIDEO" && it.isRealAiGenerated && !it.filePath.isNullOrBlank() }
    }
    val bannerCount = remember(mediaAssets) {
        mediaAssets.count { it.mediaType == "BANNER" }
    }
    val filteredAssets = remember(mediaAssets, mediaFilter) {
        when (mediaFilter) {
            "VIDEO" -> mediaAssets.filter { it.mediaType == "VIDEO" }
            "BANNER" -> mediaAssets.filter { it.mediaType == "BANNER" }
            else -> mediaAssets
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF0E1120),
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
            // Executive Studio Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(Color(0xFF6366F1).copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color(0xFFA78BFA),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Sheru Reels Studio",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                        Text(
                            text = "10s AI Reels • Voiceover • Channels • Models",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = SilverMuted
                        )
                    }
                }
            }

            // Executive KPI Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioKpiTile("Real Videos", "$realVideoCount", Color(0xFF10B981), Modifier.weight(1f))
                StudioKpiTile("Banners", "$bannerCount", Color(0xFFA855F7), Modifier.weight(1f))
                StudioKpiTile("Channels", "${connState.activePlatformCount}/6", Color(0xFF38BDF8), Modifier.weight(1f))
            }

            // Connected Live Apps & TikTok card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = EmeraldGlow.copy(alpha = 0.11f),
                border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.42f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable {
                        onDismiss()
                        onOpenLiveApps()
                    }
                    .testTag("agent_settings_open_live_apps")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Hub,
                        contentDescription = null,
                        tint = EmeraldGlow,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Live Apps & TikTok Control (${connState.activePlatformCount}/6)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                        Text(
                            text = "WhatsApp • IG • FB • TikTok • YouTube • Gmail",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldGlow
                        )
                    }
                    Text(
                        text = "Manage",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = EmeraldGlow
                    )
                }
            }

            // VELOX TOUCH Official Config & Campaign Center Shortcut
            val isUrlValid = VeloxTouchCampaignManager.isValidOfficialDownloadUrl(veloxUrlInput)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF0B0A18),
                border = BorderStroke(1.dp, Color(0xFF9333EA).copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("agent_settings_velox_config_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "VELOX TOUCH • Official Marketing Setup",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFF22D3EE)
                            )
                            Text(
                                text = "10 daily 1080×1920 videos • Purple/Black/Cyan theme",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = SilverMuted
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xFF9333EA).copy(alpha = 0.24f),
                            border = BorderStroke(1.dp, Color(0xFF22D3EE).copy(alpha = 0.55f)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    VeloxTouchCampaignManager.setOfficialDownloadUrl(context, veloxUrlInput)
                                    VeloxTouchCampaignManager.setVoicePreferences(context, veloxVoiceGender, veloxVoiceLang)
                                    onDismiss()
                                    onOpenVeloxDashboard()
                                }
                                .testTag("velox_settings_open_dashboard_button")
                        ) {
                            Text(
                                text = "Open Center",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = veloxUrlInput,
                        onValueChange = { veloxUrlInput = it },
                        label = {
                            Text(
                                text = "Official Velox Touch Download Link (HTTPS)",
                                color = if (isUrlValid) Color(0xFF22D3EE) else Color(0xFFFBBF24)
                            )
                        },
                        placeholder = {
                            Text(
                                text = "https://play.google.com/store/apps/details?id=...",
                                color = SilverMuted.copy(alpha = 0.6f),
                                fontSize = 12.sp
                            )
                        },
                        singleLine = true,
                        colors = agentFieldColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("velox_settings_download_url_input")
                    )

                    Text(
                        text = if (isUrlValid) {
                            "Verified HTTPS download link — Finn will attach it to every caption & CTA."
                        } else {
                            "No valid link set yet — we never fabricate a fake download link. Paste your real URL above."
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (isUrlValid) Color(0xFF4ADE80) else Color(0xFFFCD34D)
                    )

                    Text(
                        text = "Velox Touch Voiceover (Gender & Language)",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = SilverMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VeloxVoiceGender.entries.forEach { gender ->
                            val selected = veloxVoiceGender == gender
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) Color(0xFF9333EA).copy(alpha = 0.28f) else Color(0xFF14182B),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Color(0xFFC084FC) else Color.White.copy(alpha = 0.12f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { veloxVoiceGender = gender }
                                    .testTag("velox_voice_gender_${gender.name.lowercase()}")
                            ) {
                                Text(
                                    text = "${gender.label} (${gender.geminiVoiceName})",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 10.5.sp
                                    ),
                                    color = if (selected) PearlWhite else SilverMuted,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("Banglish", "Bangla", "English").forEach { vLang ->
                            val selected = veloxVoiceLang.equals(vLang, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) Color(0xFF22D3EE).copy(alpha = 0.22f) else Color(0xFF14182B),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Color(0xFF22D3EE) else Color.White.copy(alpha = 0.12f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { veloxVoiceLang = vLang }
                                    .testTag("velox_voice_lang_${vLang.lowercase()}")
                            ) {
                                Text(
                                    text = vLang,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 10.5.sp
                                    ),
                                    color = if (selected) PearlWhite else SilverMuted,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }
            }

            // WhatsApp Personal AI Team (Aruhi & All 6 Agents via Official Meta Cloud API)
            val waActiveAgentName = ZoyaAgentRoster.byId(waActiveAgentId)?.name ?: "Aruhi"
            val anyWaConnected = waCloudConfig.connectionStatus.name == "LIVE_CONNECTED" || waWasenderConfig.isConnected
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF0A1B18),
                border = BorderStroke(
                    1.2.dp,
                    if (anyWaConnected) {
                        Color(0xFF10B981).copy(alpha = 0.72f)
                    } else {
                        Color(0xFF2DD4BF).copy(alpha = 0.45f)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("agent_settings_whatsapp_ai_team_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "WhatsApp AI Team • Personal Assistant",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = "Meta: ${waCloudConfig.connectionStatus.label} • WasenderAPI: ${waWasenderConfig.connectionStatus.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF34D399)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xFF10B981).copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.6f)),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable {
                                    onDismiss()
                                    onOpenWhatsAppTeam()
                                }
                                .testTag("whatsapp_settings_open_dashboard_button")
                        ) {
                            Text(
                                text = "Manage / Test",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                    Text(
                        text = buildString {
                            append("Agent: $waActiveAgentName • Voice: ${if (waNotifPrefs.voiceReplyEnabled) "ON" else "OFF"} • Memory: ${if (waNotifPrefs.memoryEnabled) "ON" else "OFF"}\n")
                            append("Business: ")
                            append(waCloudConfig.businessDisplayNumber.ifBlank { waWasenderConfig.sessionPhone.ifBlank { "Not connected" } })
                            append(" • Boss: ")
                            append(waCloudConfig.authorizedOwnerPhone.ifBlank { "Set owner number" })
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = SilverMuted
                    )
                }
            }

            // WhatsApp & Social Auto-Reply Quick ON / OFF & Mode Control
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF101926),
                border = BorderStroke(
                    1.dp,
                    if (autoReplyEnabled) Color(0xFF22C55E).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("agent_settings_whatsapp_autoreply_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "WhatsApp Auto-Reply Mode",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = when {
                                    !autoReplyEnabled -> "OFF • Auto-reply is turned off"
                                    autoReplyMode == ZoyaAutoReplyManager.MODE_FIXED -> "ON • Fixed Busy Message"
                                    else -> "ON • AI Smart Reply (WA / IG / FB)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (autoReplyEnabled) Color(0xFF4ADE80) else SilverMuted
                            )
                        }
                        Switch(
                            checked = autoReplyEnabled,
                            onCheckedChange = { checked ->
                                val msg = ZoyaAutoReplyManager.setAutoReplyEnabled(
                                    context = context,
                                    enabled = checked,
                                    mode = autoReplyMode
                                )
                                LivePlatformConnectors.refreshStatus(context)
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF22C55E)
                            ),
                            modifier = Modifier.testTag("settings_whatsapp_autoreply_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val modeOptions = listOf(
                            Triple("OFF", "OFF", !autoReplyEnabled),
                            Triple(
                                ZoyaAutoReplyManager.MODE_AI_SMART,
                                "AI Smart",
                                autoReplyEnabled && autoReplyMode == ZoyaAutoReplyManager.MODE_AI_SMART
                            ),
                            Triple(
                                ZoyaAutoReplyManager.MODE_FIXED,
                                "Fixed Busy",
                                autoReplyEnabled && autoReplyMode == ZoyaAutoReplyManager.MODE_FIXED
                            )
                        )
                        modeOptions.forEach { (key, label, selected) ->
                            val accent = if (key == "OFF") Color(0xFFF87171) else Color(0xFF22C55E)
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) accent.copy(alpha = 0.22f) else Color(0xFF0C101C),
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
                                            LivePlatformConnectors.enableAllSocialAutoReply(context, true)
                                            ZoyaAutoReplyManager.setAutoReplyEnabled(context, true, mode = key)
                                        }
                                        LivePlatformConnectors.refreshStatus(context)
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                    .testTag("settings_autoreply_mode_$key")
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 10.5.sp
                                    ),
                                    color = if (selected) PearlWhite else SilverMuted,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    if (autoReplyEnabled && !connState.notificationAccessGranted) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFFBBF24).copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, Color(0xFFFBBF24).copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { LivePlatformConnectors.openNotificationAccessSettings(context) }
                        ) {
                            Text(
                                text = "Notification Access needed for WhatsApp auto-reply — Tap to enable",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color(0xFFFDE68A),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            // -----------------------------------------------------------------
            // STUDIO MEDIA & VIDEO EDITING GALLERY (Who edited/created each!)
            // -----------------------------------------------------------------
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF14182B),
                border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.28f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("agent_settings_media_gallery_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Studio Media & Video Edits",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = "Every generated video & banner with creator attribution",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = SilverMuted
                            )
                        }
                    }

                    // Filter tabs: All / Videos / Banners
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "ALL" to "All (${mediaAssets.size})",
                            "VIDEO" to "Videos (${mediaAssets.count { it.mediaType == "VIDEO" }})",
                            "BANNER" to "Banners ($bannerCount)"
                        ).forEach { (key, label) ->
                            val selected = mediaFilter == key
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) Color(0xFF38BDF8).copy(alpha = 0.24f) else Color(0xFF0E1120),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.10f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { mediaFilter = key }
                                    .testTag("media_filter_$key")
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 10.5.sp
                                    ),
                                    color = if (selected) PearlWhite else SilverMuted,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    if (filteredAssets.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0C0F1C))
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (mediaFilter) {
                                    "VIDEO" -> "No 10s video renders yet. Ask Kora to turn a script into a voiced Reel or tap Run Now."
                                    "BANNER" -> "No 3D covers/thumbnails yet. Ask Mimi to design Sheru Bhai cover art or tap Run Now."
                                    else -> "Your generated 10s voiced Reels and 3D covers will appear here with creator & voice details."
                                },
                                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                                color = SilverMuted
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            filteredAssets.take(12).forEach { asset ->
                                StudioMediaAssetRow(
                                    asset = asset,
                                    onOpen = {
                                        val path = asset.filePath
                                        if (path.isNullOrBlank() || !File(path).exists()) {
                                            Toast.makeText(context, asset.statusNote.ifBlank { "No saved file for this entry." }, Toast.LENGTH_SHORT).show()
                                        } else {
                                            val mime = if (asset.mediaType == "VIDEO") "video/mp4" else "image/*"
                                            val ok = ZoyaAgentModelEngine.openMediaFile(context, path, mime)
                                            if (!ok) Toast.makeText(context, "No viewer app found for this file.", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onShare = {
                                        val path = asset.filePath
                                        if (path.isNullOrBlank() || !File(path).exists()) {
                                            Toast.makeText(context, "No rendered file to share yet.", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val mime = if (asset.mediaType == "VIDEO") "video/mp4" else "image/*"
                                            ZoyaAgentModelEngine.shareMediaFile(context, path, mime, asset.caption.ifBlank { asset.title })
                                        }
                                    },
                                    onTikTok = {
                                        val mime = if (asset.mediaType == "VIDEO") "video/mp4" else "image/*"
                                        val msg = LivePlatformConnectors.openTikTokToPost(
                                            context = context,
                                            caption = asset.caption.ifBlank { asset.title },
                                            mediaPath = asset.filePath,
                                            mimeType = mime
                                        )
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    },
                                    onDelete = {
                                        ZoyaAgentTeamManager.deleteMediaAsset(context, asset.id)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Daily Auto-Pilot card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF14182B),
                border = BorderStroke(1.dp, Color(0xFFA78BFA).copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Daily Auto-Pilot",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                            Text(
                                text = if (lastAutoRunDate.isNotBlank()) {
                                    "Last run: $lastAutoRunDate • Runs once daily on launch"
                                } else {
                                    "Auto-creates posts, FLUX.1 banners & Agnes MP4 Reels daily"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = SilverMuted
                            )
                        }
                        Switch(
                            checked = autoDailyEnabled,
                            onCheckedChange = { ZoyaAgentTeamManager.setAutoDailyEnabled(context, it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = Color(0xFF7C3AED)
                            ),
                            modifier = Modifier.testTag("agent_settings_auto_switch")
                        )
                    }

                    Text(
                        text = "Daily Posts Target (FB • IG • TikTok • YT)",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = SilverMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        listOf(2 to "2 Posts / Day", 3 to "3 Posts / Day").forEach { (count, label) ->
                            val selected = dailyTargetCount == count
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) Color(0xFF6D4AFF).copy(alpha = 0.28f) else Color(0xFF0E1120),
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (selected) Color(0xFFA78BFA) else Color.White.copy(alpha = 0.1f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { ZoyaAgentTeamManager.setDailyTargetCount(context, count) }
                                    .testTag("agent_target_$count")
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) PearlWhite else SilverMuted,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = nicheInput,
                        onValueChange = { nicheInput = it },
                        label = { Text("Reels Style / Niche (Sheru Bhai, Koraadi)", color = SilverMuted) },
                        singleLine = true,
                        colors = agentFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("agent_settings_niche_input")
                    )
                }
            }

            // Language picker
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Team Communication Language",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = PearlWhite
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ZoyaLanguage.entries.forEach { lang ->
                        val selected = selectedLang == lang
                        val shortLabel = when (lang) {
                            ZoyaLanguage.BANGLISH -> "Banglish"
                            ZoyaLanguage.BANGLA -> "বাংলা"
                            ZoyaLanguage.HINDI -> "हिन्दी"
                            ZoyaLanguage.ENGLISH -> "English"
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (selected) Color(0xFF38BDF8).copy(alpha = 0.24f) else Color(0xFF14182B),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (selected) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.1f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable { selectedLang = lang }
                                .testTag("agent_lang_${lang.key}")
                        ) {
                            Text(
                                text = shortLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 11.sp
                                ),
                                color = if (selected) PearlWhite else SilverMuted,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }

            // Owner Profile & Gemini API Key
            OutlinedTextField(
                value = userNameInput,
                onValueChange = { userNameInput = it },
                label = { Text("Executive Name (how team addresses you)", color = SilverMuted) },
                singleLine = true,
                colors = agentFieldColors(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("agent_settings_name_input")
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (hasBundledKey && apiKeyInput.isBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = EmeraldGlow.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.38f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("agent_settings_bundled_key_status")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldGlow,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Built-in Gemini voice/chat key active. Set Agnes AI below for MP4 videos & Cloudflare FLUX.1 for free banners.",
                                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                                color = EmeraldGlow
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = {
                        Text(
                            if (hasBundledKey && apiKeyInput.isBlank()) "Custom Gemini API Key (optional)" else "Gemini API Key (Voice & Chat)",
                            color = if (hasActiveKey) EmeraldGlow else SilverMuted
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = if (hasActiveKey) EmeraldGlow else Color(0xFFFBBF24)
                        )
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = { showApiKey = !showApiKey },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showApiKey) "Hide API key" else "Show API key",
                                tint = SilverMuted
                            )
                        }
                    },
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    colors = agentFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("agent_settings_api_key_input")
                )

                // Agnes AI Video Engine (agnes-video-2.5-flash) for Kora Video Studio
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF141129),
                    border = BorderStroke(
                        1.dp,
                        if (hasActiveAgnes) Color(0xFFA78BFA).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.12f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("agent_settings_agnes_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Agnes AI Video (agnes-video-2.5-flash)",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFFC4B5FD)
                            )
                            Text(
                                text = if (hasActiveAgnes) "Active" else "Optional",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (hasActiveAgnes) EmeraldGlow else SilverMuted
                            )
                        }
                        Text(
                            text = if (hasBundledAgnes && agnesKeyInput.isBlank()) {
                                "Built-in AGNES_API_KEY active for Kora MP4 video generation."
                            } else {
                                "Powers Kora's direct AI MP4 video generation via apihub.agnes-ai.com."
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = SilverMuted
                        )
                        OutlinedTextField(
                            value = agnesKeyInput,
                            onValueChange = { agnesKeyInput = it },
                            label = {
                                Text(
                                    if (hasBundledAgnes && agnesKeyInput.isBlank()) "Custom Agnes API Key (optional)" else "Agnes AI API Key (sk-...)",
                                    color = SilverMuted
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.MovieCreation,
                                    contentDescription = null,
                                    tint = if (hasActiveAgnes) Color(0xFFA78BFA) else SilverMuted
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showAgnesKey = !showAgnesKey },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = if (showAgnesKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (showAgnesKey) "Hide Agnes key" else "Show Agnes key",
                                        tint = SilverMuted
                                    )
                                }
                            },
                            visualTransformation = if (showAgnesKey) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            colors = agentFieldColors(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("agent_settings_agnes_key_input")
                        )
                    }
                }

                // Free AI Image & Video Engine (Cloudflare Workers AI — FLUX.1 Schnell)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF0C1526),
                    border = BorderStroke(
                        1.dp,
                        if (hasActiveCloudflare) Color(0xFF22D3EE).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("agent_settings_cloudflare_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Free Image & Video (Cloudflare FLUX.1)",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFF67E8F9)
                            )
                            Text(
                                text = if (hasActiveCloudflare) "Active" else "Optional",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (hasActiveCloudflare) EmeraldGlow else SilverMuted
                            )
                        }
                        Text(
                            text = "Zero-billing 10,000 neurons/day for Mimi FLUX banners & Kora MP4 Reels.",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = SilverMuted
                        )
                        OutlinedTextField(
                            value = cfAccountIdInput,
                            onValueChange = { cfAccountIdInput = it },
                            label = { Text("Cloudflare Account ID", color = SilverMuted) },
                            singleLine = true,
                            colors = agentFieldColors(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("agent_settings_cf_account_input")
                        )
                        OutlinedTextField(
                            value = cfApiTokenInput,
                            onValueChange = { cfApiTokenInput = it },
                            label = { Text("Cloudflare API Token", color = SilverMuted) },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showCfToken = !showCfToken },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = if (showCfToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (showCfToken) "Hide token" else "Show token",
                                        tint = SilverMuted
                                    )
                                }
                            },
                            visualTransformation = if (showCfToken) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            colors = agentFieldColors(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("agent_settings_cf_token_input")
                        )
                    }
                }
            }

            // AI Model Architecture (Per Agent) honest status overview
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF0C0F1C),
                border = BorderStroke(1.dp, Color(0xFF6366F1).copy(alpha = 0.30f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("agent_settings_model_architecture_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color(0xFF4ADE80),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "AI Model Architecture (Per Agent)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                    }
                    ZoyaAgentRoster.all.forEach { agent ->
                        val badgeColor = Color(agent.badgeHex)
                        val recordedLabel = activeModelByAgent[agent.id]
                        val fallbackNote = modelNotesByAgent[agent.id]

                        val (displayModelId, defaultLiveLabel, missingSetup) = when (agent.id) {
                            ZoyaAgentRoster.MIMI.id -> when {
                                hasActiveCloudflare -> Triple("@cf/black-forest-labs/flux-1-schnell", "FLUX.1 Schnell (Free)", false)
                                else -> Triple("@cf/black-forest-labs/flux-1-schnell", "FLUX Key Needed", true)
                            }
                            ZoyaAgentRoster.KORA.id -> when {
                                hasActiveAgnes -> Triple("agnes-video-2.5-flash", "Agnes Video 2.5 Flash", false)
                                hasActiveCloudflare -> Triple("@cf/flux-1 + kora-mp4", "FLUX.1 + Kora MP4 (Free)", false)
                                else -> Triple("agnes-video-2.5-flash", "Agnes Key Needed", true)
                            }
                            else -> Triple(agent.primaryModelId, agent.primaryModelLabel, false)
                        }

                        val shownLabel = when {
                            !recordedLabel.isNullOrBlank() &&
                                (agent.id == ZoyaAgentRoster.MIMI.id || agent.id == ZoyaAgentRoster.KORA.id) &&
                                !recordedLabel.contains("Veo", ignoreCase = true) &&
                                !recordedLabel.contains("Nano Banana", ignoreCase = true) &&
                                !recordedLabel.contains("Fallback", ignoreCase = true) -> recordedLabel
                            !recordedLabel.isNullOrBlank() &&
                                agent.id != ZoyaAgentRoster.MIMI.id &&
                                agent.id != ZoyaAgentRoster.KORA.id -> recordedLabel
                            else -> defaultLiveLabel
                        }

                        val hasWarning = missingSetup || !fallbackNote.isNullOrBlank() ||
                            shownLabel.contains("Needed", ignoreCase = true) ||
                            shownLabel.contains("Failed", ignoreCase = true) ||
                            shownLabel.contains("Fallback", ignoreCase = true)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF14182B))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (hasWarning) Color(0xFFFBBF24) else badgeColor)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = agent.name,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = PearlWhite
                                    )
                                    Text(
                                        text = agent.capabilityTag,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = badgeColor
                                    )
                                }
                                Text(
                                    text = displayModelId,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.5.sp
                                    ),
                                    color = SilverMuted.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (hasWarning) {
                                    Text(
                                        text = fallbackNote ?: if (agent.id == ZoyaAgentRoster.KORA.id) {
                                            "Paste Agnes AI Key above (or Cloudflare) & Save Settings"
                                        } else {
                                            "Paste Cloudflare Account ID + Token above & Save Settings"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                        color = Color(0xFFFBBF24),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = shownLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                ),
                                color = if (hasWarning) Color(0xFFFDE68A) else PearlWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        prefs.edit()
                            .putString("api_key", apiKeyInput.trim())
                            .putString("cf_account_id", cfAccountIdInput.trim())
                            .putString("cf_api_token", cfApiTokenInput.trim())
                            .putString("agnes_api_key", agnesKeyInput.trim())
                            .putString("user_name", userNameInput.trim())
                            .putString("preferred_language", selectedLang.key)
                            .apply()
                        ZoyaAgentTeamManager.setChannelNiche(context, nicheInput)
                        VeloxTouchCampaignManager.setOfficialDownloadUrl(context, veloxUrlInput)
                        VeloxTouchCampaignManager.setVoicePreferences(context, veloxVoiceGender, veloxVoiceLang)
                        Toast.makeText(context, "Studio & Velox Touch settings saved!", Toast.LENGTH_SHORT).show()
                        onSettingsSaved()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6D4AFF)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("agent_settings_save_button")
                ) {
                    Text("Save Settings", fontWeight = FontWeight.Bold, color = Color.White)
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = EmeraldGlow.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .height(50.dp)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            prefs.edit()
                                .putString("api_key", apiKeyInput.trim())
                                .putString("cf_account_id", cfAccountIdInput.trim())
                                .putString("cf_api_token", cfApiTokenInput.trim())
                                .putString("agnes_api_key", agnesKeyInput.trim())
                                .putString("user_name", userNameInput.trim())
                                .putString("preferred_language", selectedLang.key)
                                .apply()
                            ZoyaAgentTeamManager.setChannelNiche(context, nicheInput)
                            VeloxTouchCampaignManager.setOfficialDownloadUrl(context, veloxUrlInput)
                            VeloxTouchCampaignManager.setVoicePreferences(context, veloxVoiceGender, veloxVoiceLang)
                            onSettingsSaved()
                            onDismiss()
                            onRunDailyNow()
                        }
                        .testTag("agent_settings_run_daily_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RocketLaunch,
                            contentDescription = "Run daily batch",
                            tint = EmeraldGlow,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Run Now",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = EmeraldGlow
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun StudioKpiTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF14182B),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                color = accent,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = SilverMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StudioMediaAssetRow(
    asset: StudioMediaAsset,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onTikTok: () -> Unit,
    onDelete: () -> Unit
) {
    val isVideo = asset.mediaType == "VIDEO"
    val fileObj = remember(asset.filePath) { asset.filePath?.let { File(it) }?.takeIf { it.exists() } }
    val sizeKb = fileObj?.length()?.div(1024) ?: 0L
    val timeLabel = remember(asset.createdAtMs) {
        SimpleDateFormat("MMM d • hh:mm a", Locale.getDefault()).format(Date(asset.createdAtMs))
    }
    val accent = if (isVideo) Color(0xFF10B981) else Color(0xFFA855F7)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF0C0F1C),
        border = BorderStroke(
            1.dp,
            if (isVideo && fileObj == null) Color(0xFFF59E0B).copy(alpha = 0.45f) else accent.copy(alpha = 0.25f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Visual preview box (real banner image or video icon)
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .clickable { onOpen() },
                    contentAlignment = Alignment.Center
                ) {
                    if (!isVideo && fileObj != null) {
                        AsyncImage(
                            model = fileObj,
                            contentDescription = asset.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = when {
                                isVideo && fileObj != null -> Icons.Rounded.PlayArrow
                                isVideo -> Icons.Rounded.WarningAmber
                                else -> Icons.Rounded.Image
                            },
                            contentDescription = if (isVideo) "Video asset" else "Banner asset",
                            tint = if (isVideo && fileObj == null) Color(0xFFFBBF24) else accent,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = asset.title,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${if (isVideo) "Edited by" else "Designed by"} ${asset.creatorAgentName} • ${asset.modelUsed}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(timeLabel)
                            if (fileObj != null) append(" • ${sizeKb} KB")
                            else if (asset.statusNote.isNotBlank()) append(" • ${asset.statusNote}")
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = if (isVideo && fileObj == null) Color(0xFFFCD34D) else SilverMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete media item",
                        tint = SilverMuted.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (fileObj != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MediaMiniAction(
                        label = if (isVideo) "Play" else "Open",
                        icon = if (isVideo) Icons.Rounded.PlayArrow else Icons.Rounded.OpenInNew,
                        accent = accent,
                        onClick = onOpen,
                        modifier = Modifier.weight(1f)
                    )
                    MediaMiniAction(
                        label = "TikTok",
                        icon = Icons.Rounded.MovieCreation,
                        accent = Color(0xFF2DD4BF),
                        onClick = onTikTok,
                        modifier = Modifier.weight(1f)
                    )
                    MediaMiniAction(
                        label = "Share",
                        icon = Icons.Rounded.Share,
                        accent = Color(0xFF38BDF8),
                        onClick = onShare,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaMiniAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(0.8.dp, accent.copy(alpha = 0.40f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                ),
                color = PearlWhite,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun agentFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color(0xFFA78BFA),
    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
    focusedTextColor = PearlWhite,
    unfocusedTextColor = PearlWhite,
    focusedContainerColor = Color(0xFF14182B),
    unfocusedContainerColor = Color(0xFF14182B)
)
