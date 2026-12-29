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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import com.example.BuildConfig
import com.example.agents.LivePlatformConnectors
import com.example.agents.ZoyaAgentRoster
import com.example.agents.ZoyaAgentTeamManager
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ZoyaAgentSettingsSheet(
    onDismiss: () -> Unit,
    onSettingsSaved: () -> Unit,
    onRunDailyNow: () -> Unit,
    onOpenLiveApps: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }

    val connState by LivePlatformConnectors.state.collectAsStateWithLifecycle()
    val autoDailyEnabled by ZoyaAgentTeamManager.autoDailyEnabled.collectAsStateWithLifecycle()
    val dailyTargetCount by ZoyaAgentTeamManager.dailyTargetCount.collectAsStateWithLifecycle()
    val savedNiche by ZoyaAgentTeamManager.channelNiche.collectAsStateWithLifecycle()
    val lastAutoRunDate by ZoyaAgentTeamManager.lastAutoRunDate.collectAsStateWithLifecycle()
    val activeModelByAgent by ZoyaAgentTeamManager.activeModelByAgent.collectAsStateWithLifecycle()
    val modelNotesByAgent by ZoyaAgentTeamManager.modelNotesByAgent.collectAsStateWithLifecycle()

    var apiKeyInput by remember { mutableStateOf(prefs.getString("api_key", "") ?: "") }
    var showApiKey by remember { mutableStateOf(false) }
    var userNameInput by remember { mutableStateOf(prefs.getString("user_name", "") ?: "") }
    var nicheInput by remember(savedNiche) { mutableStateOf(savedNiche) }
    var selectedLang by remember {
        mutableStateOf(ZoyaLanguage.fromKey(prefs.getString("preferred_language", null)))
    }
    val hasBundledKey = remember {
        VoicePreviewPlayer.isValidGeminiKey(BuildConfig.GEMINI_API_KEY)
    }
    val hasActiveKey = remember(apiKeyInput, hasBundledKey) {
        VoicePreviewPlayer.isValidGeminiKey(apiKeyInput) || hasBundledKey
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF121322),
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = Color(0xFFA78BFA),
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Agent Studio Settings",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PearlWhite
                )
            }

            // Live Social & App Connectors quick card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = EmeraldGlow.copy(alpha = 0.12f),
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
                            text = "Connect Live Apps (${connState.activePlatformCount}/5 Active)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                        Text(
                            text = "WhatsApp • Instagram • Facebook • YouTube • Gmail",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldGlow
                        )
                    }
                    Text(
                        text = "Open",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = EmeraldGlow
                    )
                }
            }

            // Daily Auto-Pilot card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF191B2E),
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
                                    "Auto-creates posts, PNG thumbnails & edit plans daily"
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
                        text = "Daily Posts Target (Instagram • Facebook • YouTube)",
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
                                color = if (selected) Color(0xFF6D4AFF).copy(alpha = 0.28f) else Color(0xFF111220),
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
                        label = { Text("Content Niche / Topic", color = SilverMuted) },
                        singleLine = true,
                        colors = agentFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("agent_settings_niche_input")
                    )

                    Text(
                        text = "Connect official tokens inside Live Apps for live FB Page posting, YouTube stats, Gmail, and WhatsApp/IG auto-reply — or use 1-tap Share Sheet posting anytime.",
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                        color = Color(0xFFFBBF24).copy(alpha = 0.90f)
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
                        text = "Voice & Banter Language",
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
                            color = if (selected) Color(0xFF38BDF8).copy(alpha = 0.24f) else Color(0xFF191B2E),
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

            // Name & Gemini API Key
            OutlinedTextField(
                value = userNameInput,
                onValueChange = { userNameInput = it },
                label = { Text("Your Name (for the team)", color = SilverMuted) },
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
                                text = "Preview Gemini API key is already active! Leave blank to test now, or enter your own key below to override.",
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
                            if (hasBundledKey && apiKeyInput.isBlank()) {
                                "Custom Gemini API Key (optional)"
                            } else {
                                "Gemini API Key"
                            },
                            color = if (hasActiveKey) EmeraldGlow else SilverMuted
                        )
                    },
                    placeholder = {
                        if (hasBundledKey && apiKeyInput.isBlank()) {
                            Text(
                                "Built-in key active — no need to type",
                                color = SilverMuted.copy(alpha = 0.65f)
                            )
                        }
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
            }

            // AI Model Architecture (Per Agent) honest status overview
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF0E111E),
                border = BorderStroke(1.dp, Color(0xFF6366F1).copy(alpha = 0.32f)),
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
                        val activeLabel = activeModelByAgent[agent.id]
                        val fallbackNote = modelNotesByAgent[agent.id]
                        val hasFallback = !fallbackNote.isNullOrBlank() || (activeLabel?.contains("Fallback", ignoreCase = true) == true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF15192A))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (hasFallback) Color(0xFFFBBF24) else badgeColor)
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
                                    text = agent.primaryModelId,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.5.sp
                                    ),
                                    color = SilverMuted.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (hasFallback) {
                                    Text(
                                        text = "Active fallback: ${activeLabel ?: "Backup"} • ${fallbackNote ?: "endpoint unavailable"}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                        color = Color(0xFFFBBF24),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = activeLabel?.takeIf { it.isNotBlank() } ?: agent.primaryModelLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp
                                ),
                                color = if (hasFallback) Color(0xFFFDE68A) else PearlWhite,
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
                            .putString("user_name", userNameInput.trim())
                            .putString("preferred_language", selectedLang.key)
                            .apply()
                        ZoyaAgentTeamManager.setChannelNiche(context, nicheInput)
                        Toast.makeText(context, "Studio settings saved!", Toast.LENGTH_SHORT).show()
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
                                .putString("user_name", userNameInput.trim())
                                .putString("preferred_language", selectedLang.key)
                                .apply()
                            ZoyaAgentTeamManager.setChannelNiche(context, nicheInput)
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
private fun agentFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color(0xFFA78BFA),
    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
    focusedTextColor = PearlWhite,
    unfocusedTextColor = PearlWhite,
    focusedContainerColor = Color(0xFF171828),
    unfocusedContainerColor = Color(0xFF171828)
)
