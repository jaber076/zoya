package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agents.ZoyaAgentRoster
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import com.example.whatsapp.WasenderConnectionStatus
import com.example.whatsapp.WhatsAppChatMessage
import com.example.whatsapp.WhatsAppCloudApiClient
import com.example.whatsapp.WhatsAppConnectionStatus
import com.example.whatsapp.WhatsAppMessageDirection
import com.example.whatsapp.WhatsAppPersonalTeamManager
import com.example.whatsapp.WhatsAppSecureVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val WaDarkBg = Color(0xFF06110D)
private val WaCardBg = Color(0xFF0D1D17)
private val WaElevatedBg = Color(0xFF132620)
private val WaGreen = Color(0xFF25D366)
private val WaTeal = Color(0xFF2DD4BF)
private val WaAmber = Color(0xFFFBBF24)
private val WaRed = Color(0xFFF87171)

@Composable
internal fun WhatsAppAiTeamDashboard(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        WhatsAppPersonalTeamManager.ensureLoaded(context)
        WhatsAppSecureVault.ensureAuditLogsLoaded(context)
    }

    val cloudConfig by WhatsAppPersonalTeamManager.cloudConfig.collectAsStateWithLifecycle()
    val wasenderConfig by WhatsAppPersonalTeamManager.wasenderConfig.collectAsStateWithLifecycle()
    val activeAgentId by WhatsAppPersonalTeamManager.activeAgentId.collectAsStateWithLifecycle()
    val memory by WhatsAppPersonalTeamManager.personalMemory.collectAsStateWithLifecycle()
    val notifPrefs by WhatsAppPersonalTeamManager.notificationPrefs.collectAsStateWithLifecycle()
    val chatMessages by WhatsAppPersonalTeamManager.messages.collectAsStateWithLifecycle()
    val activities by WhatsAppPersonalTeamManager.activities.collectAsStateWithLifecycle()
    val verification by WhatsAppPersonalTeamManager.verificationReport.collectAsStateWithLifecycle()
    val auditLogs by WhatsAppSecureVault.auditLogs.collectAsStateWithLifecycle()
    val isProcessing by WhatsAppPersonalTeamManager.isProcessing.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Chat & Test, 1=Memory & Rules, 2=API & Security
    var testInput by remember { mutableStateOf("") }
    var sendLiveCloudToggle by remember { mutableStateOf(false) }

    // Editable Meta Cloud API Configuration state (secrets never displayed back unmasked)
    var phoneNumberIdInput by remember(cloudConfig.phoneNumberId) { mutableStateOf(cloudConfig.phoneNumberId) }
    var wabaIdInput by remember(cloudConfig.wabaId) { mutableStateOf(cloudConfig.wabaId) }
    var businessDisplayInput by remember(cloudConfig.businessDisplayNumber) { mutableStateOf(cloudConfig.businessDisplayNumber) }
    var ownerPhoneInput by remember(cloudConfig.authorizedOwnerPhone) { mutableStateOf(cloudConfig.authorizedOwnerPhone) }
    var webhookRelayInput by remember(cloudConfig.webhookRelayUrl) { mutableStateOf(cloudConfig.webhookRelayUrl) }
    var metaAppIdInput by remember(cloudConfig.metaAppId) { mutableStateOf(cloudConfig.metaAppId) }
    var accessTokenInput by remember { mutableStateOf("") }
    var appSecretInput by remember { mutableStateOf("") }
    var verifyTokenInput by remember { mutableStateOf("") }
    var showTokenMask by remember { mutableStateOf(false) }
    var isConnectingApi by remember { mutableStateOf(false) }

    // Separate WasenderAPI Configuration state (API key stored ONLY in backend encrypted vault)
    var wasenderApiKeyInput by remember { mutableStateOf("") }
    var wasenderWebhookUrlInput by remember(wasenderConfig.webhookUrl) { mutableStateOf(wasenderConfig.webhookUrl) }
    var wasenderWebhookSecretInput by remember { mutableStateOf("") }
    var showWasenderKeyMask by remember { mutableStateOf(false) }
    var isTestingWasender by remember { mutableStateOf(false) }

    // Personal Memory edit fields
    var ownerNameInput by remember(memory.ownerName) { mutableStateOf(memory.ownerName) }
    var newProjectInput by remember { mutableStateOf("") }
    var newInstructionInput by remember { mutableStateOf("") }
    var templateNameInput by remember(notifPrefs.defaultTemplateName) { mutableStateOf(notifPrefs.defaultTemplateName) }

    // Voice Sandbox recorder
    var isRecordingVoice by remember { mutableStateOf(false) }
    var activeAudioRecord by remember { mutableStateOf<AudioRecord?>(null) }
    var recordedPcmStream by remember { mutableStateOf<ByteArrayOutputStream?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeAudioRecord?.stop() }
            runCatching { activeAudioRecord?.release() }
            runCatching { mediaPlayer?.release() }
        }
    }

    fun playReplyAudio(path: String) {
        runCatching {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setDataSource(path)
                prepare()
                start()
            }
        }.onFailure {
            Toast.makeText(context, "Unable to play voice note.", Toast.LENGTH_SHORT).show()
        }
    }

    fun startVoiceSandboxRecording() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            Toast.makeText(context, "Allow Microphone permission first.", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch(Dispatchers.IO) {
            val sampleRate = 16_000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)
            val rec = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
            }.getOrNull()
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Microphone unavailable on this device.", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            val bos = ByteArrayOutputStream()
            activeAudioRecord = rec
            recordedPcmStream = bos
            isRecordingVoice = true
            rec.startRecording()
            val buf = ByteArray(2048)
            while (isRecordingVoice) {
                val read = rec.read(buf, 0, buf.size)
                if (read > 0) bos.write(buf, 0, read)
            }
            runCatching { rec.stop() }
            runCatching { rec.release() }
            activeAudioRecord = null

            val pcm = bos.toByteArray()
            if (pcm.size > 1600) {
                val wavBytes = wrapPcm16ToWav(pcm, sampleRate = 16_000)
                val res = WhatsAppPersonalTeamManager.handleIncomingVoiceBytes(
                    context = context,
                    audioBytes = wavBytes,
                    mimeType = "audio/wav",
                    sendViaCloudApi = sendLiveCloudToggle
                )
                withContext(Dispatchers.Main) {
                    if (res.isFailure) {
                        Toast.makeText(
                            context,
                            res.exceptionOrNull()?.localizedMessage ?: "Voice note failed",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }

    val recordPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceSandboxRecording()
    }

    val activeAgent = ZoyaAgentRoster.byId(activeAgentId) ?: ZoyaAgentRoster.ARUHI
    val statusColor = when (cloudConfig.connectionStatus) {
        WhatsAppConnectionStatus.LIVE_CONNECTED -> WaGreen
        WhatsAppConnectionStatus.SANDBOX_CONFIGURED -> WaTeal
        WhatsAppConnectionStatus.ERROR -> WaRed
        WhatsAppConnectionStatus.DISCONNECTED -> WaAmber
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(colors = listOf(WaDarkBg, Color(0xFF071913), Color(0xFF040A08)))
            )
            .testTag("whatsapp_ai_team_dashboard")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .widthIn(max = 640.dp)
                .align(Alignment.TopCenter)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("whatsapp_dashboard_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = PearlWhite
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "WhatsApp AI Team",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                        color = WaGreen
                    )
                    Text(
                        text = "Meta: ${cloudConfig.connectionStatus.label} • Wasender: ${wasenderConfig.connectionStatus.label} • ${activeAgent.name}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = if (wasenderConfig.isConnected || cloudConfig.connectionStatus == WhatsAppConnectionStatus.LIVE_CONNECTED) WaGreen else statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (verification.productionReady) WaGreen.copy(alpha = 0.2f) else WaAmber.copy(alpha = 0.16f),
                    border = BorderStroke(
                        1.dp,
                        if (verification.productionReady) WaGreen else WaAmber
                    )
                ) {
                    Text(
                        text = if (verification.productionReady) "PROD READY" else "SANDBOX",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold, fontSize = 9.5.sp),
                        color = if (verification.productionReady) WaGreen else WaAmber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Status + Agent Selection + Quick Toggles
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = WaCardBg,
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Business: ${cloudConfig.businessDisplayNumber.ifBlank { "Not configured" }}",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = PearlWhite
                                    )
                                    Text(
                                        text = "Owner Chat: ${cloudConfig.authorizedOwnerPhone.ifBlank { "Set your personal WhatsApp number" }} • ${cloudConfig.coexistenceStatus.label}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SilverMuted
                                    )
                                }
                            }

                            if (cloudConfig.lastError.isNotBlank()) {
                                Text(
                                    text = cloudConfig.lastError,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = WaRed
                                )
                            }

                            Text(
                                text = "Active WhatsApp Agent (/aruhi, /scout, /finn, /mimi, /kora, /bablu)",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = WaTeal
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ZoyaAgentRoster.all.forEach { agent ->
                                    val selected = agent.id == activeAgentId
                                    val accent = Color(agent.accentHex)
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = if (selected) accent.copy(alpha = 0.25f) else WaDarkBg,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) accent else Color.White.copy(alpha = 0.14f)
                                        ),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(50))
                                            .clickable {
                                                WhatsAppPersonalTeamManager.selectActiveAgent(context, agent.id)
                                            }
                                            .testTag("whatsapp_agent_chip_${agent.id}")
                                    ) {
                                        Text(
                                            text = "${agent.name} (${agent.voiceName})",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (selected) PearlWhite else SilverMuted,
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                WaQuickSwitchTile(
                                    label = "Voice Reply",
                                    checked = notifPrefs.voiceReplyEnabled,
                                    onToggle = {
                                        WhatsAppPersonalTeamManager.updateNotificationPrefs(
                                            context,
                                            notifPrefs.copy(voiceReplyEnabled = it)
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                    testTag = "whatsapp_voice_reply_switch"
                                )
                                WaQuickSwitchTile(
                                    label = "Memory",
                                    checked = notifPrefs.memoryEnabled,
                                    onToggle = {
                                        WhatsAppPersonalTeamManager.updateNotificationPrefs(
                                            context,
                                            notifPrefs.copy(memoryEnabled = it)
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                    testTag = "whatsapp_memory_switch"
                                )
                            }
                        }
                    }
                }

                // 3 Dashboard Tabs
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val tabs = listOf(
                            Triple(0, "Chat & Test", Icons.Rounded.History),
                            Triple(1, "Memory & Alerts", Icons.Rounded.Psychology),
                            Triple(2, "API & Verify", Icons.Rounded.Security)
                        )
                        tabs.forEach { (idx, label, icon) ->
                            val selected = selectedTab == idx
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (selected) WaGreen.copy(alpha = 0.22f) else WaCardBg,
                                border = BorderStroke(1.dp, if (selected) WaGreen else Color.White.copy(alpha = 0.12f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable { selectedTab = idx }
                                    .testTag("whatsapp_tab_$idx")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = if (selected) WaGreen else SilverMuted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 10.5.sp
                                        ),
                                        color = if (selected) PearlWhite else SilverMuted,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                when (selectedTab) {
                    // TAB 0: Conversation History, Sandbox / Cloud Test Message & Agent Activity
                    0 -> {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = WaCardBg,
                                border = BorderStroke(1.dp, WaGreen.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Test Message & Voice Sandbox",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = PearlWhite
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "Send Live",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SilverMuted
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Switch(
                                                checked = sendLiveCloudToggle,
                                                onCheckedChange = { sendLiveCloudToggle = it },
                                                colors = SwitchDefaults.colors(checkedTrackColor = WaGreen)
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(
                                            "আৰুহি, আজকে কী কাজ চলছে?",
                                            "/scout Velox Touch ট্রেন্ড খুঁজে দাও",
                                            "/mimi Velox Touch Thumbnail তৈরি করো",
                                            "/kora Gaming Ad ভিডিও বানাও",
                                            "/bablu আজকের ব্যবসার রিপোর্ট দাও"
                                        ).forEach { sample ->
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = WaElevatedBg,
                                                border = BorderStroke(1.dp, WaTeal.copy(alpha = 0.35f)),
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .clip(RoundedCornerShape(50))
                                                    .clickable { testInput = sample }
                                            ) {
                                                Text(
                                                    text = sample,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = PearlWhite,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                                )
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = testInput,
                                            onValueChange = { testInput = it },
                                            placeholder = {
                                                Text(
                                                    text = "বাংলা, Banglish বা /kora কমান্ড লিখুন...",
                                                    color = SilverMuted,
                                                    fontSize = 12.sp
                                                )
                                            },
                                            singleLine = true,
                                            colors = waFieldColors(),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("whatsapp_test_message_input")
                                        )

                                        IconButton(
                                            onClick = {
                                                if (isRecordingVoice) {
                                                    isRecordingVoice = false
                                                } else {
                                                    val granted = ContextCompat.checkSelfPermission(
                                                        context,
                                                        Manifest.permission.RECORD_AUDIO
                                                    ) == PackageManager.PERMISSION_GRANTED
                                                    if (granted) startVoiceSandboxRecording()
                                                    else recordPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                }
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clip(CircleShape)
                                                .background(if (isRecordingVoice) WaRed.copy(alpha = 0.25f) else WaElevatedBg)
                                                .testTag("whatsapp_voice_record_button")
                                        ) {
                                            Icon(
                                                imageVector = if (isRecordingVoice) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                                contentDescription = if (isRecordingVoice) "Stop voice note" else "Record voice note",
                                                tint = if (isRecordingVoice) WaRed else WaTeal
                                            )
                                        }

                                        IconButton(
                                            onClick = {
                                                val msg = testInput.trim()
                                                if (msg.isNotEmpty() && !isProcessing) {
                                                    testInput = ""
                                                    scope.launch {
                                                        val res = WhatsAppPersonalTeamManager.handleIncomingUserMessage(
                                                            context = context,
                                                            rawText = msg,
                                                            sendViaCloudApi = sendLiveCloudToggle,
                                                            isSandbox = !sendLiveCloudToggle
                                                        )
                                                        if (res.isFailure) {
                                                            Toast.makeText(
                                                                context,
                                                                res.exceptionOrNull()?.localizedMessage ?: "Failed",
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        }
                                                    }
                                                }
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clip(CircleShape)
                                                .background(WaGreen)
                                                .testTag("whatsapp_test_send_button")
                                        ) {
                                            if (isProcessing) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = WaDarkBg
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                                    contentDescription = "Send test message",
                                                    tint = WaDarkBg
                                                )
                                            }
                                        }
                                    }

                                    if (cloudConfig.webhookRelayUrl.isNotBlank() || wasenderConfig.webhookUrl.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = WaElevatedBg,
                                            border = BorderStroke(1.dp, WaTeal.copy(alpha = 0.4f)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    scope.launch {
                                                        var total = 0
                                                        val errors = mutableListOf<String>()
                                                        if (cloudConfig.webhookRelayUrl.isNotBlank()) {
                                                            val mRes = WhatsAppPersonalTeamManager.syncFromWebhookRelay(context)
                                                            if (mRes.isSuccess) total += mRes.getOrDefault(0)
                                                            else mRes.exceptionOrNull()?.localizedMessage?.let { errors.add("Meta: $it") }
                                                        }
                                                        if (wasenderConfig.webhookUrl.isNotBlank()) {
                                                            val wRes = WhatsAppPersonalTeamManager.syncFromWasenderWebhook(context)
                                                            if (wRes.isSuccess) total += wRes.getOrDefault(0)
                                                            else wRes.exceptionOrNull()?.localizedMessage?.let { errors.add("Wasender: $it") }
                                                        }
                                                        val msg = if (errors.isEmpty()) {
                                                            "Synced $total inbound WhatsApp message(s)."
                                                        } else {
                                                            "Synced $total • ${errors.joinToString("; ")}"
                                                        }
                                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Refresh,
                                                    contentDescription = null,
                                                    tint = WaTeal,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "Sync Incoming Messages from Configured Webhooks",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = PearlWhite
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Conversation History
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Conversation History (${chatMessages.size})",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = PearlWhite
                                )
                                if (chatMessages.isNotEmpty()) {
                                    Text(
                                        text = "Clear Chat",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = WaRed,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clickable { WhatsAppPersonalTeamManager.clearConversationHistory(context) }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        if (chatMessages.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = WaCardBg,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "এখনো কোনো WhatsApp মেসেজ নেই। উপরে একটি টেস্ট মেসেজ পাঠিয়ে আরুহি বা টিমের সাথে কথা বলে দেখুন!",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverMuted,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        } else {
                            items(chatMessages.reversed(), key = { it.id }) { msg ->
                                WhatsAppBubbleCard(msg = msg, onPlayVoice = { playReplyAudio(it) })
                            }
                        }

                        // Agent Activity Log
                        item {
                            Text(
                                text = "Agent Activity (${activities.size})",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = WaTeal,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(activities.take(15), key = { it.id }) { act ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = WaCardBg,
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "${act.agentName} • ${act.action} [${act.status}]",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = WaGreen
                                    )
                                    Text(
                                        text = act.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SilverMuted
                                    )
                                }
                            }
                        }
                    }

                    // TAB 1: Personal Memory System (View / Edit / Delete) & Task Notification Settings
                    1 -> {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = WaCardBg,
                                border = BorderStroke(1.dp, WaTeal.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("whatsapp_personal_memory_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Personal Memory System",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = WaTeal
                                        )
                                        Text(
                                            text = "Clear Memory",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = WaRed,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable {
                                                    WhatsAppPersonalTeamManager.clearPersonalMemory(context)
                                                    Toast.makeText(context, "Personal Memory cleared.", Toast.LENGTH_SHORT).show()
                                                }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                                .testTag("whatsapp_clear_memory_button")
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = ownerNameInput,
                                            onValueChange = { ownerNameInput = it },
                                            label = { Text("Your Name / Address", color = SilverMuted) },
                                            singleLine = true,
                                            colors = waFieldColors(),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = {
                                                WhatsAppPersonalTeamManager.updatePersonalMemory(
                                                    context,
                                                    memory.copy(ownerName = ownerNameInput.trim().ifBlank { "Boss" })
                                                )
                                                Toast.makeText(context, "Saved name", Toast.LENGTH_SHORT).show()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = WaGreen),
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Text("Save", color = WaDarkBg, fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    Text(
                                        text = "Active Projects (${memory.activeProjects.size})",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = PearlWhite
                                    )
                                    memory.activeProjects.forEach { proj ->
                                        MemoryItemRow(
                                            text = proj,
                                            onDelete = {
                                                WhatsAppPersonalTeamManager.updatePersonalMemory(
                                                    context,
                                                    memory.copy(activeProjects = memory.activeProjects.filterNot { it == proj })
                                                )
                                            }
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = newProjectInput,
                                            onValueChange = { newProjectInput = it },
                                            placeholder = { Text("Add project...", color = SilverMuted) },
                                            singleLine = true,
                                            colors = waFieldColors(),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = {
                                                val p = newProjectInput.trim()
                                                if (p.isNotEmpty()) {
                                                    WhatsAppPersonalTeamManager.updatePersonalMemory(
                                                        context,
                                                        memory.copy(activeProjects = (memory.activeProjects + p).distinct())
                                                    )
                                                    newProjectInput = ""
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = WaTeal),
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Text("Add", color = WaDarkBg, fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    Text(
                                        text = "Persistent Instructions (${memory.customInstructions.size})",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = PearlWhite
                                    )
                                    memory.customInstructions.forEach { inst ->
                                        MemoryItemRow(
                                            text = inst,
                                            onDelete = {
                                                WhatsAppPersonalTeamManager.updatePersonalMemory(
                                                    context,
                                                    memory.copy(customInstructions = memory.customInstructions.filterNot { it == inst })
                                                )
                                            }
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = newInstructionInput,
                                            onValueChange = { newInstructionInput = it },
                                            placeholder = { Text("Add standing instruction...", color = SilverMuted) },
                                            singleLine = true,
                                            colors = waFieldColors(),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = {
                                                val ins = newInstructionInput.trim()
                                                if (ins.isNotEmpty()) {
                                                    WhatsAppPersonalTeamManager.updatePersonalMemory(
                                                        context,
                                                        memory.copy(customInstructions = (memory.customInstructions + ins).distinct())
                                                    )
                                                    newInstructionInput = ""
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = WaTeal),
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Text("Add", color = WaDarkBg, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        // Notification Settings
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = WaCardBg,
                                border = BorderStroke(1.dp, WaGreen.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Task Notification Settings",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = WaGreen
                                    )
                                    WaNotifToggle("Notify on Task Started", notifPrefs.notifyOnStart) {
                                        WhatsAppPersonalTeamManager.updateNotificationPrefs(context, notifPrefs.copy(notifyOnStart = it))
                                    }
                                    WaNotifToggle("Notify on Task Progress", notifPrefs.notifyOnProgress) {
                                        WhatsAppPersonalTeamManager.updateNotificationPrefs(context, notifPrefs.copy(notifyOnProgress = it))
                                    }
                                    WaNotifToggle("Notify on Task Completed", notifPrefs.notifyOnComplete) {
                                        WhatsAppPersonalTeamManager.updateNotificationPrefs(context, notifPrefs.copy(notifyOnComplete = it))
                                    }
                                    WaNotifToggle("Notify on Failure (Exact Reason)", notifPrefs.notifyOnFailure) {
                                        WhatsAppPersonalTeamManager.updateNotificationPrefs(context, notifPrefs.copy(notifyOnFailure = it))
                                    }
                                    OutlinedTextField(
                                        value = templateNameInput,
                                        onValueChange = { templateNameInput = it },
                                        label = { Text("Approved Meta Template (outside 24h window)", color = SilverMuted) },
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        onClick = {
                                            WhatsAppPersonalTeamManager.updateNotificationPrefs(
                                                context,
                                                notifPrefs.copy(defaultTemplateName = templateNameInput.trim().ifBlank { "hello_world" })
                                            )
                                            Toast.makeText(context, "Notification rules saved", Toast.LENGTH_SHORT).show()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = WaGreen),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Save Notification Settings", color = WaDarkBg, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    // TAB 2: Official Meta Cloud API Config, Encrypted Vault, Coexistence, 10-Point Verification & Audit
                    2 -> {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = WaCardBg,
                                border = BorderStroke(1.dp, WaGreen.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("whatsapp_api_config_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Meta Official WhatsApp Cloud API Config",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = WaGreen
                                    )
                                    Text(
                                        text = "Tokens are encrypted with Android Keystore AES-256-GCM. Only your Authorized Owner number can talk to ZYNEX agents.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SilverMuted
                                    )

                                    OutlinedTextField(
                                        value = phoneNumberIdInput,
                                        onValueChange = { phoneNumberIdInput = it },
                                        label = { Text("Meta Phone Number ID", color = SilverMuted) },
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier.fillMaxWidth().testTag("whatsapp_phone_id_input")
                                    )
                                    OutlinedTextField(
                                        value = businessDisplayInput,
                                        onValueChange = { businessDisplayInput = it },
                                        label = { Text("ZYNEX Business Number (e.g. +1555...)", color = SilverMuted) },
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = ownerPhoneInput,
                                        onValueChange = { ownerPhoneInput = it },
                                        label = { Text("Your Personal WhatsApp Number (Authorized Owner)", color = SilverMuted) },
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier.fillMaxWidth().testTag("whatsapp_owner_phone_input")
                                    )
                                    OutlinedTextField(
                                        value = wabaIdInput,
                                        onValueChange = { wabaIdInput = it },
                                        label = { Text("WhatsApp Business Account ID (WABA)", color = SilverMuted) },
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = webhookRelayInput,
                                        onValueChange = { webhookRelayInput = it },
                                        label = { Text("Secure Webhook Relay URL (https://...)", color = SilverMuted) },
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = metaAppIdInput,
                                        onValueChange = { metaAppIdInput = it },
                                        label = { Text("Meta App ID (for Official OAuth)", color = SilverMuted) },
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = accessTokenInput,
                                        onValueChange = { accessTokenInput = it },
                                        label = {
                                            Text(
                                                if (cloudConfig.hasAccessToken && accessTokenInput.isBlank()) {
                                                    "Meta Access Token (Encrypted in Vault — paste to replace)"
                                                } else {
                                                    "Meta Cloud API Access Token"
                                                },
                                                color = if (cloudConfig.hasAccessToken) WaGreen else SilverMuted
                                            )
                                        },
                                        trailingIcon = {
                                            IconButton(
                                                onClick = { showTokenMask = !showTokenMask },
                                                modifier = Modifier.minimumInteractiveComponentSize()
                                            ) {
                                                Icon(
                                                    imageVector = if (showTokenMask) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = "Toggle token visibility",
                                                    tint = SilverMuted
                                                )
                                            }
                                        },
                                        visualTransformation = if (showTokenMask) VisualTransformation.None else PasswordVisualTransformation(),
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier.fillMaxWidth().testTag("whatsapp_access_token_input")
                                    )

                                    OutlinedTextField(
                                        value = appSecretInput,
                                        onValueChange = { appSecretInput = it },
                                        label = {
                                            Text(
                                                if (cloudConfig.hasAppSecret && appSecretInput.isBlank()) {
                                                    "Meta App Secret (Encrypted — HMAC-SHA256)"
                                                } else {
                                                    "Meta App Secret (for X-Hub-Signature-256)"
                                                },
                                                color = SilverMuted
                                            )
                                        },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedTextField(
                                        value = verifyTokenInput,
                                        onValueChange = { verifyTokenInput = it },
                                        label = {
                                            Text(
                                                if (cloudConfig.hasVerifyToken && verifyTokenInput.isBlank()) {
                                                    "Webhook Verify Token (Encrypted)"
                                                } else {
                                                    "Webhook Verify Token"
                                                },
                                                color = SilverMuted
                                            )
                                        },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                val saveRes = WhatsAppPersonalTeamManager.saveConfiguration(
                                                    context = context,
                                                    phoneNumberId = phoneNumberIdInput,
                                                    wabaId = wabaIdInput,
                                                    businessDisplayNumber = businessDisplayInput,
                                                    authorizedOwnerPhone = ownerPhoneInput,
                                                    webhookRelayUrl = webhookRelayInput,
                                                    metaAppId = metaAppIdInput,
                                                    accessTokenInput = accessTokenInput.ifBlank { null },
                                                    appSecretInput = appSecretInput.ifBlank { null },
                                                    verifyTokenInput = verifyTokenInput.ifBlank { null }
                                                )
                                                if (saveRes.isFailure) {
                                                    Toast.makeText(
                                                        context,
                                                        saveRes.exceptionOrNull()?.localizedMessage ?: "Save error",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                } else {
                                                    accessTokenInput = ""
                                                    appSecretInput = ""
                                                    verifyTokenInput = ""
                                                    isConnectingApi = true
                                                    scope.launch {
                                                        val vRes = WhatsAppPersonalTeamManager.connectAndVerifyWhatsApp(context)
                                                        isConnectingApi = false
                                                        Toast.makeText(
                                                            context,
                                                            if (vRes.isSuccess) vRes.getOrNull()?.statusDetail
                                                            else vRes.exceptionOrNull()?.localizedMessage ?: "Verify failed",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = WaGreen),
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .testTag("whatsapp_connect_button")
                                        ) {
                                            if (isConnectingApi) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = WaDarkBg)
                                            } else {
                                                Text("Connect WhatsApp", color = WaDarkBg, fontWeight = FontWeight.Bold)
                                            }
                                        }

                                        Button(
                                            onClick = {
                                                WhatsAppPersonalTeamManager.disconnectWhatsApp(context)
                                                Toast.makeText(context, "WhatsApp disconnected & keys wiped.", Toast.LENGTH_SHORT).show()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = WaRed.copy(alpha = 0.22f)),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("whatsapp_disconnect_button")
                                        ) {
                                            Icon(Icons.Rounded.LinkOff, contentDescription = "Disconnect", tint = WaRed, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Disconnect", color = WaRed, fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    if (metaAppIdInput.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = WaElevatedBg,
                                            border = BorderStroke(1.dp, WaTeal.copy(alpha = 0.4f)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    val oauthUrl = WhatsAppCloudApiClient.buildMetaWhatsAppOAuthUrl(
                                                        metaAppIdInput,
                                                        "https://www.facebook.com/connect/login_success.html"
                                                    )
                                                    runCatching {
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(oauthUrl)))
                                                    }
                                                }
                                        ) {
                                            Text(
                                                text = "Launch Official Meta Business OAuth Flow",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = WaTeal,
                                                modifier = Modifier.padding(10.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Separate WasenderAPI Gateway Integration Card
                        item {
                            val wasenderStatusColor = when (wasenderConfig.connectionStatus) {
                                WasenderConnectionStatus.CONNECTED -> WaGreen
                                WasenderConnectionStatus.CONNECTING -> WaTeal
                                WasenderConnectionStatus.NEED_SCAN,
                                WasenderConnectionStatus.NEED_PASSKEY,
                                WasenderConnectionStatus.DISCONNECTED -> WaAmber
                                WasenderConnectionStatus.ERROR -> WaRed
                            }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = WaCardBg,
                                border = BorderStroke(1.dp, wasenderStatusColor.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("wasender_api_config_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "WasenderAPI Integration (Separate Gateway)",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                color = WaTeal
                                            )
                                            Text(
                                                text = "Session API Key is encrypted in backend Keystore only — never stored in frontend state.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SilverMuted
                                            )
                                        }
                                    }

                                    // WhatsApp Connection Status
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = wasenderStatusColor.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, wasenderStatusColor.copy(alpha = 0.5f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("wasender_connection_status_badge")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "WhatsApp Connection Status: ${wasenderConfig.connectionStatus.label}" +
                                                    if (wasenderConfig.sessionPhone.isNotBlank()) " • ${wasenderConfig.sessionPhone}" else "",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = wasenderStatusColor
                                            )
                                            if (wasenderConfig.lastError.isNotBlank()) {
                                                Text(
                                                    text = wasenderConfig.lastError,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = WaRed
                                                )
                                            } else if (wasenderConfig.rawStatusLabel.isNotBlank()) {
                                                Text(
                                                    text = "Session state: ${wasenderConfig.rawStatusLabel} • Aruhi commands & progress notifications ready",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = SilverMuted
                                                )
                                            }
                                        }
                                    }

                                    // WasenderAPI Session API Key (Write-only masked input)
                                    OutlinedTextField(
                                        value = wasenderApiKeyInput,
                                        onValueChange = { wasenderApiKeyInput = it },
                                        label = {
                                            Text(
                                                if (wasenderConfig.hasApiKey && wasenderApiKeyInput.isBlank()) {
                                                    "WasenderAPI Session API Key (Stored in Encrypted Backend — paste to replace)"
                                                } else {
                                                    "WasenderAPI Session API Key"
                                                },
                                                color = if (wasenderConfig.hasApiKey) WaGreen else SilverMuted
                                            )
                                        },
                                        trailingIcon = {
                                            IconButton(
                                                onClick = { showWasenderKeyMask = !showWasenderKeyMask },
                                                modifier = Modifier.minimumInteractiveComponentSize()
                                            ) {
                                                Icon(
                                                    imageVector = if (showWasenderKeyMask) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                    contentDescription = "Toggle WasenderAPI key visibility",
                                                    tint = SilverMuted
                                                )
                                            }
                                        },
                                        visualTransformation = if (showWasenderKeyMask) VisualTransformation.None else PasswordVisualTransformation(),
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("wasender_api_key_input")
                                    )

                                    // Webhook URL
                                    OutlinedTextField(
                                        value = wasenderWebhookUrlInput,
                                        onValueChange = { wasenderWebhookUrlInput = it },
                                        label = { Text("Webhook URL (https://...)", color = SilverMuted) },
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("wasender_webhook_url_input")
                                    )

                                    // Optional Webhook Secret
                                    OutlinedTextField(
                                        value = wasenderWebhookSecretInput,
                                        onValueChange = { wasenderWebhookSecretInput = it },
                                        label = {
                                            Text(
                                                if (wasenderConfig.hasWebhookSecret && wasenderWebhookSecretInput.isBlank()) {
                                                    "Webhook Secret (Encrypted for X-Webhook-Signature)"
                                                } else {
                                                    "Webhook Secret (Optional X-Webhook-Signature)"
                                                },
                                                color = SilverMuted
                                            )
                                        },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        colors = waFieldColors(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("wasender_webhook_secret_input")
                                    )

                                    if (cloudConfig.authorizedOwnerPhone.isBlank()) {
                                        Text(
                                            text = "Note: Enter Your Personal WhatsApp Number above so Aruhi knows which WhatsApp number may issue commands and receive updates.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = WaAmber
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                val saveRes = WhatsAppPersonalTeamManager.saveWasenderConfiguration(
                                                    context = context,
                                                    sessionApiKeyInput = wasenderApiKeyInput.ifBlank { null },
                                                    webhookUrl = wasenderWebhookUrlInput,
                                                    webhookSecretInput = wasenderWebhookSecretInput.ifBlank { null }
                                                )
                                                if (saveRes.isFailure) {
                                                    Toast.makeText(
                                                        context,
                                                        saveRes.exceptionOrNull()?.localizedMessage ?: "Invalid WasenderAPI config",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                } else {
                                                    wasenderApiKeyInput = ""
                                                    wasenderWebhookSecretInput = ""
                                                    isTestingWasender = true
                                                    scope.launch {
                                                        val tRes = WhatsAppPersonalTeamManager.testWasenderConnection(context)
                                                        isTestingWasender = false
                                                        val msg = if (tRes.isSuccess) {
                                                            tRes.getOrNull()?.detail ?: "Status updated"
                                                        } else {
                                                            tRes.exceptionOrNull()?.localizedMessage ?: "Connection test failed"
                                                        }
                                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = WaTeal),
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .testTag("wasender_test_connection_button")
                                        ) {
                                            if (isTestingWasender) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = WaDarkBg
                                                )
                                            } else {
                                                Text("Test Connection", color = WaDarkBg, fontWeight = FontWeight.Bold)
                                            }
                                        }

                                        Button(
                                            onClick = {
                                                WhatsAppPersonalTeamManager.disconnectWasender(context)
                                                wasenderApiKeyInput = ""
                                                wasenderWebhookSecretInput = ""
                                                Toast.makeText(
                                                    context,
                                                    "WasenderAPI disconnected & encrypted key wiped.",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = WaRed.copy(alpha = 0.22f)),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("wasender_disconnect_button")
                                        ) {
                                            Icon(
                                                Icons.Rounded.LinkOff,
                                                contentDescription = "Disconnect WasenderAPI",
                                                tint = WaRed,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Clear", color = WaRed, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        // 10-Point Sandbox Verification & Production Readiness Gate
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = WaCardBg,
                                border = BorderStroke(1.dp, if (verification.productionReady) WaGreen else WaAmber),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("whatsapp_verification_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "10-Point Sandbox Verification (${verification.passedCount}/${verification.totalCount})",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = PearlWhite
                                        )
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    val rep = WhatsAppPersonalTeamManager.runTenPointVerificationSuite(context)
                                                    Toast.makeText(context, rep.summary, Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = WaTeal),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("whatsapp_run_verification_button")
                                        ) {
                                            Text("Run Tests", color = WaDarkBg, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                        }
                                    }
                                    Text(
                                        text = verification.summary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (verification.productionReady) WaGreen else WaAmber
                                    )
                                    verification.results.forEach { tc ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (tc.passed) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                                contentDescription = null,
                                                tint = if (tc.passed) WaGreen else WaRed,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = tc.title,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = PearlWhite
                                                )
                                                Text(
                                                    text = tc.detail,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = SilverMuted
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Security Audit Logs
                        item {
                            Text(
                                text = "Security Audit Logs (${auditLogs.size})",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = PearlWhite
                            )
                        }
                        items(auditLogs.take(15), key = { it.id }) { log ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = WaCardBg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "[${log.category}:${log.outcome}] ${log.message}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp
                                    ),
                                    color = if (log.outcome == "BLOCK" || log.outcome == "ERROR") WaRed else SilverMuted,
                                    modifier = Modifier.padding(9.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WaQuickSwitchTile(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = WaDarkBg,
        border = BorderStroke(1.dp, if (checked) WaGreen.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.1f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = PearlWhite
            )
            Switch(
                checked = checked,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedTrackColor = WaGreen),
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}

@Composable
private fun WaNotifToggle(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = PearlWhite)
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = WaGreen)
        )
    }
}

@Composable
private fun MemoryItemRow(
    text: String,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = WaDarkBg,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = PearlWhite,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDelete,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete memory item",
                    tint = WaRed,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun WhatsAppBubbleCard(
    msg: WhatsAppChatMessage,
    onPlayVoice: (String) -> Unit
) {
    val isBoss = msg.direction == WhatsAppMessageDirection.INCOMING_BOSS
    val isNotif = msg.direction == WhatsAppMessageDirection.SYSTEM_NOTIFICATION
    val bg = when {
        isBoss -> Color(0xFF0E3A2B)
        isNotif -> Color(0xFF201A0A)
        else -> WaElevatedBg
    }
    val border = when {
        isBoss -> WaGreen.copy(alpha = 0.4f)
        isNotif -> WaAmber.copy(alpha = 0.45f)
        else -> WaTeal.copy(alpha = 0.35f)
    }
    val timeStr = remember(msg.timestampMs) {
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(msg.timestampMs))
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isBoss) "Boss → ${msg.activeAgentName}" else "${msg.activeAgentName} • ${msg.messageType.name}",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isBoss) WaGreen else if (isNotif) WaAmber else WaTeal
                )
                Text(
                    text = "$timeStr • ${msg.deliveryStatus}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = SilverMuted
                )
            }
            Text(
                text = msg.text,
                style = MaterialTheme.typography.bodySmall,
                color = PearlWhite
            )
            val audioPath = msg.audioFilePath
            if (!audioPath.isNullOrBlank() && File(audioPath).exists()) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = WaGreen.copy(alpha = 0.2f),
                    border = BorderStroke(1.dp, WaGreen),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable { onPlayVoice(audioPath) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play voice reply",
                            tint = WaGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Play ${msg.activeAgentName} Voice Reply",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = PearlWhite
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun waFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = WaGreen,
    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
    focusedTextColor = PearlWhite,
    unfocusedTextColor = PearlWhite,
    focusedContainerColor = WaDarkBg,
    unfocusedContainerColor = WaDarkBg
)

private fun wrapPcm16ToWav(pcmBytes: ByteArray, sampleRate: Int): ByteArray {
    val totalDataLen = pcmBytes.size + 36
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray(Charsets.US_ASCII))
    header.putInt(totalDataLen)
    header.put("WAVE".toByteArray(Charsets.US_ASCII))
    header.put("fmt ".toByteArray(Charsets.US_ASCII))
    header.putInt(16)
    header.putShort(1)
    header.putShort(1)
    header.putInt(sampleRate)
    header.putInt(sampleRate * 2)
    header.putShort(2)
    header.putShort(16)
    header.put("data".toByteArray(Charsets.US_ASCII))
    header.putInt(pcmBytes.size)
    return header.array() + pcmBytes
}
