package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.agents.AgentWorkStatus
import com.example.agents.ZoyaAgentProfile
import com.example.agents.ZoyaAgentRoster
import com.example.agents.ZoyaAgentTeamManager
import com.example.live.ZoyaLanguage
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZoyaAgentTeamScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }
    var settingsRefreshTick by remember { mutableIntStateOf(0) }

    val userName = remember(settingsRefreshTick) {
        prefs.getString("user_name", "")?.trim().orEmpty()
    }
    val hostInitial = remember(userName) {
        userName.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
    }
    val speechLangTag = remember(settingsRefreshTick) {
        when (ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))) {
            ZoyaLanguage.BANGLA -> "bn-BD"
            ZoyaLanguage.HINDI -> "hi-IN"
            ZoyaLanguage.BANGLISH -> "en-IN"
            ZoyaLanguage.ENGLISH -> "en-US"
        }
    }

    val statuses by ZoyaAgentTeamManager.agentStatuses.collectAsStateWithLifecycle()
    val activeSpeakerId by ZoyaAgentTeamManager.activeSpeakerId.collectAsStateWithLifecycle()
    val messages by ZoyaAgentTeamManager.messages.collectAsStateWithLifecycle()
    val tasks by ZoyaAgentTeamManager.tasks.collectAsStateWithLifecycle()
    val dailyPosts by ZoyaAgentTeamManager.dailyPosts.collectAsStateWithLifecycle()
    val dailyTargetCount by ZoyaAgentTeamManager.dailyTargetCount.collectAsStateWithLifecycle()
    val isBusy by ZoyaAgentTeamManager.isBusy.collectAsStateWithLifecycle()
    val isRunningPipeline by ZoyaAgentTeamManager.isRunningPipeline.collectAsStateWithLifecycle()
    val speakerEnabled by ZoyaAgentTeamManager.speakerEnabled.collectAsStateWithLifecycle()

    val todayKey = remember { ZoyaAgentTeamManager.todayDateKey() }
    val todayPostsCount = remember(dailyPosts, todayKey) {
        dailyPosts.count { it.dateKey == todayKey }
    }

    var showBoardView by remember { mutableStateOf(false) }
    var selectedAgentId by remember { mutableStateOf<String?>(null) }
    var boardFilterAgentId by remember { mutableStateOf<String?>(null) }
    var showComposer by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var isMicActive by remember { mutableStateOf(false) }
    var partialTranscript by remember { mutableStateOf("") }
    var composerText by remember { mutableStateOf("") }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var speechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    val currentSelectedAgentId by rememberUpdatedState(selectedAgentId)

    LaunchedEffect(Unit) {
        ZoyaAgentTeamManager.ensureLoaded(context)
        ZoyaAgentTeamManager.checkAndRunDailyPipelineIfDue(context)
    }

    fun stopInAppListening() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            runCatching { speechRecognizer?.cancel() }
            isMicActive = false
            partialTranscript = ""
            ZoyaAgentTeamManager.exitUserListeningMode()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            mainHandler.post {
                runCatching { speechRecognizer?.cancel() }
                runCatching { speechRecognizer?.destroy() }
                speechRecognizer = null
            }
            ZoyaAgentTeamManager.stopSpeakingOnly()
        }
    }

    BackHandler(enabled = showBoardView || showComposer || isMicActive) {
        when {
            isMicActive -> stopInAppListening()
            showComposer -> showComposer = false
            showBoardView -> showBoardView = false
        }
    }

    fun triggerDailyBatch() {
        ZoyaAgentTeamManager.runDailyPipelineNow(
            context = context,
            isAutoLaunch = false,
            onMissingKey = {
                Toast.makeText(context, "Add your Gemini API key in Studio Settings first.", Toast.LENGTH_SHORT).show()
                showSettingsSheet = true
            }
        )
    }

    fun dispatchCommand(prompt: String, targetId: String? = selectedAgentId) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return
        ZoyaAgentTeamManager.sendMeetingCommand(
            context = context,
            promptText = trimmed,
            targetAgentId = targetId,
            onMissingKey = {
                Toast.makeText(context, "Add your Gemini API key in Studio Settings first.", Toast.LENGTH_SHORT).show()
                showSettingsSheet = true
            }
        )
        composerText = ""
        showComposer = false
    }

    fun launchInAppSpeech() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            showComposer = true
            Toast.makeText(context, "Voice input unavailable — type your message below.", Toast.LENGTH_SHORT).show()
            return
        }

        // Strict silent mode: immediately stop EVERY agent from talking so they listen quietly
        ZoyaAgentTeamManager.enterStrictUserListeningMode()

        mainHandler.post {
            runCatching {
                val recognizer = speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(context.applicationContext).also { created ->
                    created.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            isMicActive = true
                            partialTranscript = ""
                        }

                        override fun onBeginningOfSpeech() {
                            isMicActive = true
                        }

                        override fun onRmsChanged(rmsdB: Float) = Unit
                        override fun onBufferReceived(buffer: ByteArray?) = Unit
                        override fun onEndOfSpeech() = Unit
                        override fun onEvent(eventType: Int, params: Bundle?) = Unit

                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                ?.trim()
                                .orEmpty()
                            if (partial.isNotEmpty()) partialTranscript = partial
                        }

                        override fun onResults(results: Bundle?) {
                            val spoken = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                ?.trim()
                                .orEmpty()
                            isMicActive = false
                            partialTranscript = ""
                            ZoyaAgentTeamManager.exitUserListeningMode()
                            if (spoken.isNotEmpty()) {
                                dispatchCommand(spoken, currentSelectedAgentId)
                            }
                        }

                        override fun onError(error: Int) {
                            isMicActive = false
                            partialTranscript = ""
                            ZoyaAgentTeamManager.exitUserListeningMode()
                            when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH,
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                                    Toast.makeText(context, "Kichu shona jayni — abar mic tap kore bolo.", Toast.LENGTH_SHORT).show()
                                }
                                SpeechRecognizer.ERROR_CLIENT -> Unit
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                    showComposer = true
                                    Toast.makeText(context, "Microphone permission allow koro.", Toast.LENGTH_SHORT).show()
                                }
                                else -> {
                                    showComposer = true
                                    Toast.makeText(context, "Voice listener problem — niche type kore bolo.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    })
                    speechRecognizer = created
                }

                val listenIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLangTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, speechLangTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                }

                isMicActive = true
                partialTranscript = ""
                recognizer.startListening(listenIntent)
            }.onFailure {
                isMicActive = false
                partialTranscript = ""
                ZoyaAgentTeamManager.exitUserListeningMode()
                showComposer = true
                Toast.makeText(context, "Voice input unavailable — type your message below.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchInAppSpeech()
        } else {
            isMicActive = false
            showComposer = true
            Toast.makeText(context, "Microphone permission lagbe voice meeting-er jonno.", Toast.LENGTH_SHORT).show()
        }
    }

    fun startVoicePrompt() {
        if (isMicActive) {
            stopInAppListening()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchInAppSpeech()
        } else {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val focusedAgent = ZoyaAgentRoster.byId(selectedAgentId)
    val latestMessage = messages.lastOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A0914), Color(0xFF0E0D1B), Color(0xFF090912))
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .widthIn(max = 580.dp)
                .align(Alignment.TopCenter)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Compact Studio Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (isMicActive) Color(0xFF8B5CF6) else EmeraldGlow)
                    )
                    Text(
                        text = "Zoya Agents",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.2.sp
                        ),
                        color = PearlWhite
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (todayPostsCount >= dailyTargetCount) {
                            EmeraldGlow.copy(alpha = 0.16f)
                        } else {
                            Color(0xFF1A1B2E)
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (todayPostsCount >= dailyTargetCount) {
                                EmeraldGlow.copy(alpha = 0.45f)
                            } else {
                                Color(0xFFA78BFA).copy(alpha = 0.30f)
                            }
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable { showBoardView = true }
                            .testTag("studio_daily_quota_pill")
                    ) {
                        Text(
                            text = "$todayPostsCount/$dailyTargetCount Today",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            color = if (todayPostsCount >= dailyTargetCount) EmeraldGlow else Color(0xFFC4B5FD),
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                        )
                    }

                    IconButton(
                        onClick = { showSettingsSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("studio_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Agent Studio Settings",
                            tint = PearlWhite,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = showBoardView,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "agent_view_switch",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { isBoard ->
                if (isBoard) {
                    AgentTaskBoardView(
                        dailyPosts = dailyPosts,
                        tasks = tasks,
                        filterAgentId = boardFilterAgentId,
                        isRunningPipeline = isRunningPipeline,
                        onSelectFilter = { boardFilterAgentId = it },
                        onTogglePostPosted = { ZoyaAgentTeamManager.togglePostPosted(context, it) },
                        onDeletePost = { ZoyaAgentTeamManager.deletePost(context, it) },
                        onToggleComplete = { ZoyaAgentTeamManager.toggleTaskCompleted(context, it) },
                        onDeleteTask = { ZoyaAgentTeamManager.deleteTask(context, it) },
                        onRunDailyPipeline = { triggerDailyBatch() },
                        onRunPreset = { preset -> dispatchCommand(preset, targetId = null) }
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HostSpeakerBanner(
                            initial = hostInitial,
                            targetLabel = when {
                                isMicActive -> "Everyone listening quietly..."
                                isRunningPipeline -> "Running daily pipeline..."
                                isBusy -> "Team replying..."
                                focusedAgent != null -> "To: ${focusedAgent.name}"
                                else -> "Tap to speak"
                            },
                            isHighlighted = isMicActive || isBusy,
                            onClick = { startVoicePrompt() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.92f)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1.1f),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AgentPortraitTile(
                                agent = ZoyaAgentRoster.SCOUT,
                                status = if (isMicActive) AgentWorkStatus.LISTENING else (statuses[ZoyaAgentRoster.SCOUT.id] ?: AgentWorkStatus.IDLE),
                                isSelected = selectedAgentId == ZoyaAgentRoster.SCOUT.id,
                                isSpeaking = !isMicActive && activeSpeakerId == ZoyaAgentRoster.SCOUT.id,
                                onClick = {
                                    selectedAgentId = if (selectedAgentId == ZoyaAgentRoster.SCOUT.id) null else ZoyaAgentRoster.SCOUT.id
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                            )
                            AgentPortraitTile(
                                agent = ZoyaAgentRoster.MIMI,
                                status = if (isMicActive) AgentWorkStatus.LISTENING else (statuses[ZoyaAgentRoster.MIMI.id] ?: AgentWorkStatus.IDLE),
                                isSelected = selectedAgentId == ZoyaAgentRoster.MIMI.id,
                                isSpeaking = !isMicActive && activeSpeakerId == ZoyaAgentRoster.MIMI.id,
                                onClick = {
                                    selectedAgentId = if (selectedAgentId == ZoyaAgentRoster.MIMI.id) null else ZoyaAgentRoster.MIMI.id
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1.1f),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AgentPortraitTile(
                                agent = ZoyaAgentRoster.KORA,
                                status = if (isMicActive) AgentWorkStatus.LISTENING else (statuses[ZoyaAgentRoster.KORA.id] ?: AgentWorkStatus.IDLE),
                                isSelected = selectedAgentId == ZoyaAgentRoster.KORA.id,
                                isSpeaking = !isMicActive && activeSpeakerId == ZoyaAgentRoster.KORA.id,
                                onClick = {
                                    selectedAgentId = if (selectedAgentId == ZoyaAgentRoster.KORA.id) null else ZoyaAgentRoster.KORA.id
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                            )
                            AgentPortraitTile(
                                agent = ZoyaAgentRoster.FINN,
                                status = if (isMicActive) AgentWorkStatus.LISTENING else (statuses[ZoyaAgentRoster.FINN.id] ?: AgentWorkStatus.IDLE),
                                isSelected = selectedAgentId == ZoyaAgentRoster.FINN.id,
                                isSpeaking = !isMicActive && activeSpeakerId == ZoyaAgentRoster.FINN.id,
                                onClick = {
                                    selectedAgentId = if (selectedAgentId == ZoyaAgentRoster.FINN.id) null else ZoyaAgentRoster.FINN.id
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                            )
                        }
                    }
                }
            }

            // Live transcript / comment bar
            LiveMeetingCaptionCard(
                headerTitle = when {
                    isMicActive -> "Listening quietly ($speechLangTag)"
                    showBoardView -> "Studio Board • $todayPostsCount/$dailyTargetCount Today"
                    focusedAgent != null -> "${focusedAgent.name} / ${focusedAgent.role}"
                    else -> "Zoya Agents / Voice Room"
                },
                captionText = when {
                    isMicActive && partialTranscript.isNotBlank() -> "\"$partialTranscript\""
                    isMicActive -> "Speak now — nobody will interrupt. Scout, Mimi, Kora & Finn are listening..."
                    isRunningPipeline -> "Scout → Mimi (PNG Thumbnail) → Kora (Video Edit) → Finn (IG/FB/YT)..."
                    isBusy && activeSpeakerId == "manager" -> "Team is putting together a fun response for you..."
                    isBusy && focusedAgent != null -> "${focusedAgent.name} is thinking..."
                    latestMessage != null -> "${latestMessage.speakerName}: ${latestMessage.text}"
                    else -> "Tap the mic to talk, or tap ••• to run today's 2–3 post batch!"
                },
                isAnimating = isBusy || activeSpeakerId != null || isMicActive,
                onClick = { showComposer = !showComposer }
            )

            AnimatedVisibility(visible = showComposer) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = composerText,
                        onValueChange = { composerText = it },
                        placeholder = {
                            Text(
                                text = if (focusedAgent != null) {
                                    "Talk to ${focusedAgent.name}..."
                                } else {
                                    "Tell the team what to make..."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverMuted
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { dispatchCommand(composerText) }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF9F7AEA),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                            focusedTextColor = PearlWhite,
                            unfocusedTextColor = PearlWhite,
                            focusedContainerColor = Color(0xFF151624),
                            unfocusedContainerColor = Color(0xFF151624)
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("agent_team_composer_input")
                    )
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF6D4AFF),
                        modifier = Modifier
                            .size(50.dp)
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .clickable { dispatchCommand(composerText) }
                            .testTag("agent_team_send_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Send to team",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Bottom 5-button studio dock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MeetingDockCircleButton(
                    icon = if (speakerEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                    contentDescription = if (speakerEnabled) "Mute team audio" else "Unmute team audio",
                    containerColor = Color(0xFF232534),
                    iconTint = PearlWhite,
                    onClick = { ZoyaAgentTeamManager.toggleSpeaker(context) },
                    testTag = "agent_dock_speaker"
                )
                MeetingDockCircleButton(
                    icon = if (isMicActive) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                    contentDescription = "Speak to team",
                    containerColor = if (isMicActive) Color(0xFF6D4AFF) else Color(0xFF232534),
                    iconTint = PearlWhite,
                    onClick = { startVoicePrompt() },
                    testTag = "agent_dock_mic"
                )
                MeetingDockCircleButton(
                    icon = if (showBoardView) Icons.Rounded.RecordVoiceOver else Icons.Rounded.ViewKanban,
                    contentDescription = if (showBoardView) "Switch to voice room" else "Open daily board",
                    containerColor = Color(0xFF6A4C9C),
                    iconTint = Color(0xFFEBDFFF),
                    sizeDp = 58,
                    onClick = { showBoardView = !showBoardView },
                    testTag = "agent_dock_mode_toggle"
                )
                MeetingDockCircleButton(
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = "Studio quick actions",
                    containerColor = Color(0xFF232534),
                    iconTint = PearlWhite,
                    onClick = { showOptionsSheet = true },
                    testTag = "agent_dock_more"
                )
                MeetingDockCircleButton(
                    icon = if (isBusy) Icons.Rounded.Stop else Icons.Rounded.RocketLaunch,
                    contentDescription = if (isBusy) "Stop team speech" else "Run daily post batch",
                    containerColor = if (isBusy) Color(0xFFEF4444) else EmeraldGlow.copy(alpha = 0.22f),
                    iconTint = if (isBusy) Color.White else EmeraldGlow,
                    onClick = {
                        if (isBusy) {
                            ZoyaAgentTeamManager.stopSpeakingOnly()
                        } else {
                            triggerDailyBatch()
                        }
                    },
                    testTag = "agent_dock_action"
                )
            }
        }

        if (showOptionsSheet) {
            ModalBottomSheet(
                onDismissRequest = { showOptionsSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color(0xFF131422),
                contentColor = PearlWhite
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Studio Quick Actions",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.RocketLaunch,
                        label = "Run today's $dailyTargetCount-post pipeline (IG, FB, YT)",
                        accent = EmeraldGlow,
                        onClick = {
                            showOptionsSheet = false
                            triggerDailyBatch()
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.AutoAwesome,
                        label = "Playful team check-in (talk together)",
                        accent = Color(0xFF38BDF8),
                        onClick = {
                            showOptionsSheet = false
                            ZoyaAgentTeamManager.playTeamWelcomeRollCall(context)
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.EditNote,
                        label = "Mimi: Create thumbnail & hand off to Kora",
                        accent = Color(0xFFFB7185),
                        onClick = {
                            showOptionsSheet = false
                            dispatchCommand(
                                "Design a bold viral thumbnail headline for our next Instagram/Facebook/YouTube video and hand it off to Kora.",
                                targetId = ZoyaAgentRoster.MIMI.id
                            )
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.Forum,
                        label = "Mimi: Smart comment & DM replies",
                        accent = Color(0xFFA78BFA),
                        onClick = {
                            showOptionsSheet = false
                            dispatchCommand(
                                "Draft fun, natural replies for common comments and DMs on Instagram, Facebook, and YouTube.",
                                targetId = ZoyaAgentRoster.MIMI.id
                            )
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.Schedule,
                        label = "Studio Settings (API Key, Auto-Daily, Niche)",
                        accent = Color(0xFFFBBF24),
                        onClick = {
                            showOptionsSheet = false
                            showSettingsSheet = true
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.DeleteSweep,
                        label = "Clear meeting messages",
                        accent = Color(0xFF94A3B8),
                        onClick = {
                            showOptionsSheet = false
                            ZoyaAgentTeamManager.clearSession(context)
                        }
                    )
                    if (messages.isNotEmpty()) {
                        Text(
                            text = "Recent Studio Banter",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = SilverMuted,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                        MeetingHistoryList(
                            messages = messages,
                            modifier = Modifier.height(170.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }

        if (showSettingsSheet) {
            ZoyaAgentSettingsSheet(
                onDismiss = { showSettingsSheet = false },
                onSettingsSaved = { settingsRefreshTick++ },
                onRunDailyNow = { triggerDailyBatch() }
            )
        }
    }
}

@Composable
private fun HostSpeakerBanner(
    initial: String,
    targetLabel: String,
    isHighlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pulseTransition = rememberInfiniteTransition(label = "host_pulse")
    val ringScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isHighlighted) 1.12f else 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "host_ring_scale"
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(
            width = if (isHighlighted) 1.4.dp else 1.dp,
            color = if (isHighlighted) Color(0xFF8B5CF6).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.14f)
        ),
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF19152E), Color(0xFF171E2E), Color(0xFF111827))
                )
            )
            .clickable(onClick = onClick)
            .testTag("agent_host_banner")
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(84.dp)
                    .graphicsLayer {
                        scaleX = ringScale
                        scaleY = ringScale
                    }
                    .clip(CircleShape)
                    .background(Color(0xFF6D28D9).copy(alpha = if (isHighlighted) 0.30f else 0.16f))
            )

            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1B1932))
                    .border(
                        width = 1.6.dp,
                        color = Color(0xFF7C3AED).copy(alpha = 0.65f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 27.sp
                    ),
                    color = PearlWhite
                )
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xFF0A0A14).copy(alpha = 0.85f),
                modifier = Modifier.align(Alignment.BottomStart)
            ) {
                Text(
                    text = "You • Director",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    ),
                    color = PearlWhite,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }

            Text(
                text = targetLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = if (isHighlighted) Color(0xFFC4B5FD) else SilverMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 4.dp, end = 2.dp)
            )
        }
    }
}

@Composable
private fun AgentPortraitTile(
    agent: ZoyaAgentProfile,
    status: AgentWorkStatus,
    isSelected: Boolean,
    isSpeaking: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = Color(agent.accentHex)
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(agent.avatarRes)
    } else null
    val active = isSpeaking || status == AgentWorkStatus.THINKING || status == AgentWorkStatus.SPEAKING
    val isListening = !active && status == AgentWorkStatus.LISTENING

    val pulseTransition = rememberInfiniteTransition(label = "agent_pulse_${agent.id}")
    val pulse by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (active) 1.07f else if (isListening) 1.02f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "agent_halo_${agent.id}"
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF131420),
        border = BorderStroke(
            width = if (isSelected || active) 1.5.dp else 1.dp,
            color = when {
                isSelected || active -> accent.copy(alpha = 0.78f)
                isListening -> Color(0xFF94A3B8).copy(alpha = 0.35f)
                else -> Color.White.copy(alpha = 0.10f)
            }
        ),
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .testTag("agent_tile_${agent.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(11.dp)
        ) {
            Icon(
                imageVector = when {
                    active -> Icons.Rounded.Mic
                    isListening -> Icons.Rounded.Hearing
                    else -> Icons.Rounded.MicOff
                },
                contentDescription = "${agent.name} status",
                tint = when {
                    active -> accent
                    isListening -> accent.copy(alpha = 0.72f)
                    else -> SilverMuted.copy(alpha = 0.65f)
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(18.dp)
            )

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(25.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = agent.gender.symbol,
                    color = accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .aspectRatio(1f)
                        .graphicsLayer {
                            scaleX = pulse
                            scaleY = pulse
                        }
                        .shadow(
                            elevation = if (active) 14.dp else 6.dp,
                            shape = CircleShape,
                            ambientColor = accent.copy(alpha = 0.4f),
                            spotColor = accent.copy(alpha = 0.45f)
                        )
                        .clip(CircleShape)
                        .border(2.dp, accent.copy(alpha = 0.85f), CircleShape)
                ) {
                    AsyncImage(
                        model = agent.avatarRes,
                        contentDescription = "${agent.name} 3D avatar",
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = agent.name,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp
                        ),
                        color = PearlWhite,
                        maxLines = 1
                    )
                    Text(
                        text = when {
                            isSpeaking -> "Speaking..."
                            status == AgentWorkStatus.THINKING -> "Working..."
                            status == AgentWorkStatus.LISTENING -> "Listening..."
                            status == AgentWorkStatus.DONE -> "${agent.role} • Done"
                            else -> agent.role
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        ),
                        color = when {
                            active -> accent
                            isListening -> accent.copy(alpha = 0.82f)
                            else -> SilverMuted
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveMeetingCaptionCard(
    headerTitle: String,
    captionText: String,
    isAnimating: Boolean,
    onClick: () -> Unit
) {
    val waveTransition = rememberInfiniteTransition(label = "caption_dots")
    val wave by waveTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(680, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "caption_dot_alpha"
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF131422),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("agent_caption_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                repeat(4) { idx ->
                    val dotAlpha = if (isAnimating) {
                        ((wave + idx * 0.18f) % 1f).coerceIn(0.35f, 1f)
                    } else {
                        0.45f
                    }
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFA78BFA).copy(alpha = dotAlpha))
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    color = Color(0xFFA78BFA),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = captionText,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                ),
                color = PearlWhite.copy(alpha = 0.94f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MeetingDockCircleButton(
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    iconTint: Color,
    sizeDp: Int = 54,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(sizeDp.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(23.dp)
            )
        }
    }
}
