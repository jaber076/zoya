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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PresentToAll
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ViewKanban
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
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agents.AgentWorkStatus
import com.example.agents.LivePlatformConnectors
import com.example.agents.ZoyaAgentRoster
import com.example.agents.ZoyaAgentTeamManager
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.SilverMuted
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZoyaAgentTeamScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE) }
    var settingsRefreshTick by remember { mutableIntStateOf(0) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }

    val rawUserName = remember(settingsRefreshTick) {
        prefs.getString("user_name", "")?.trim().orEmpty()
    }
    val hostDisplayName = remember(rawUserName) {
        rawUserName.ifBlank { "You" }
    }
    val teamHeaderTitle = remember(rawUserName) {
        if (rawUserName.isNotBlank()) "${rawUserName}'s AI Team" else "Zoya AI Team"
    }
    val hostInitial = remember(rawUserName) {
        rawUserName.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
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
    val decisions by ZoyaAgentTeamManager.decisions.collectAsStateWithLifecycle()
    val inMeetingAgentIds by ZoyaAgentTeamManager.inMeetingAgentIds.collectAsStateWithLifecycle()
    val currentTasksByAgent by ZoyaAgentTeamManager.currentTasksByAgent.collectAsStateWithLifecycle()
    val agentMemories by ZoyaAgentTeamManager.agentMemories.collectAsStateWithLifecycle()
    val activeModelByAgent by ZoyaAgentTeamManager.activeModelByAgent.collectAsStateWithLifecycle()
    val modelNotesByAgent by ZoyaAgentTeamManager.modelNotesByAgent.collectAsStateWithLifecycle()
    val dailyTargetCount by ZoyaAgentTeamManager.dailyTargetCount.collectAsStateWithLifecycle()
    val isBusy by ZoyaAgentTeamManager.isBusy.collectAsStateWithLifecycle()
    val isRunningPipeline by ZoyaAgentTeamManager.isRunningPipeline.collectAsStateWithLifecycle()
    val speakerEnabled by ZoyaAgentTeamManager.speakerEnabled.collectAsStateWithLifecycle()
    val sharedPanel by ZoyaAgentTeamManager.sharedPanel.collectAsStateWithLifecycle()
    val babluConnected by ZoyaAgentTeamManager.babluConnected.collectAsStateWithLifecycle()
    val lastReplyCompletedMs by ZoyaAgentTeamManager.lastReplyCompletedMs.collectAsStateWithLifecycle()
    val liveConnState by LivePlatformConnectors.state.collectAsStateWithLifecycle()
    val hasGeminiKey = remember(settingsRefreshTick) {
        VoicePreviewPlayer.resolveApiKey(context).isNotEmpty()
    }
    val audioStatus by VoicePreviewPlayer.audioStatusFlow.collectAsStateWithLifecycle()
    val previewAudioLevel by VoicePreviewPlayer.previewAudioLevelFlow.collectAsStateWithLifecycle()
    var mediaVolumePercent by remember { mutableIntStateOf(VoicePreviewPlayer.getMediaVolumePercent(context)) }

    var showBoardView by remember { mutableStateOf(false) }
    var boardInitialTab by remember { mutableIntStateOf(0) }
    var selectedAgentId by remember { mutableStateOf<String?>(null) }
    var boardFilterAgentId by remember { mutableStateOf<String?>(null) }
    var showComposer by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showLiveAppsSheet by remember { mutableStateOf(false) }
    var isMicActive by remember { mutableStateOf(false) }
    var micRmsLevel by remember { mutableFloatStateOf(0f) }
    var handsFreeEnabled by remember { mutableStateOf(false) }
    var lastInputWasVoice by remember { mutableStateOf(false) }
    var lastHandledReplyMs by remember { mutableLongStateOf(0L) }
    var partialTranscript by remember { mutableStateOf("") }
    var accumulatedSpeech by remember { mutableStateOf("") }
    var keepListeningSession by remember { mutableStateOf(false) }
    var pendingCommitRunnable by remember { mutableStateOf<Runnable?>(null) }
    var activeListenIntent by remember { mutableStateOf<Intent?>(null) }
    var composerText by remember { mutableStateOf("") }
    var a2aFromId by remember { mutableStateOf(ZoyaAgentRoster.ARUHI.id) }
    var a2aToId by remember { mutableStateOf(ZoyaAgentRoster.KORA.id) }
    var a2aIsVoice by remember { mutableStateOf(true) }
    var a2aMessageText by remember { mutableStateOf("") }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var speechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    val currentSelectedAgentId by rememberUpdatedState(selectedAgentId)

    // Live ticking meeting timer (00:00, 00:01...) + periodic media volume check
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            elapsedSeconds++
            if (elapsedSeconds % 2 == 0) {
                mediaVolumePercent = VoicePreviewPlayer.getMediaVolumePercent(context)
            }
        }
    }

    LaunchedEffect(Unit) {
        ZoyaAgentTeamManager.ensureLoaded(context)
        kotlinx.coroutines.delay(900L)
        ZoyaAgentTeamManager.checkAndRunDailyPipelineIfDue(context)
    }

    fun dispatchCommand(prompt: String, targetId: String? = selectedAgentId, fromVoice: Boolean = false) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return
        val spokenNamedAgent = ZoyaAgentTeamManager.detectAddressedAgent(trimmed)
        if (spokenNamedAgent != null) {
            selectedAgentId = spokenNamedAgent.id
        }
        val effectiveTargetId = spokenNamedAgent?.id ?: targetId
        lastInputWasVoice = fromVoice
        ZoyaAgentTeamManager.sendMeetingCommand(
            context = context,
            promptText = trimmed,
            targetAgentId = effectiveTargetId,
            onMissingKey = {
                lastInputWasVoice = false
                Toast.makeText(context, "Add your Gemini API key in Studio Settings first.", Toast.LENGTH_SHORT).show()
                showSettingsSheet = true
            }
        )
        composerText = ""
        showComposer = false
    }

    fun clearPendingVoiceCommit() {
        pendingCommitRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingCommitRunnable = null
    }

    fun finalizeAndDispatchVoice(discardOnly: Boolean = false) {
        val finalText = listOf(accumulatedSpeech.trim(), partialTranscript.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()
        clearPendingVoiceCommit()
        keepListeningSession = false
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            runCatching { speechRecognizer?.cancel() }
            isMicActive = false
            micRmsLevel = 0f
            partialTranscript = ""
            accumulatedSpeech = ""
            ZoyaAgentTeamManager.exitUserListeningMode()
            if (!discardOnly && finalText.isNotEmpty()) {
                dispatchCommand(finalText, currentSelectedAgentId, fromVoice = true)
            }
        }
    }

    fun stopInAppListening() {
        val hasBufferedWords = accumulatedSpeech.isNotBlank() || partialTranscript.isNotBlank()
        // If user already spoke words, tapping mic sends their complete sentence immediately!
        finalizeAndDispatchVoice(discardOnly = !hasBufferedWords)
    }

    DisposableEffect(Unit) {
        onDispose {
            clearPendingVoiceCommit()
            keepListeningSession = false
            mainHandler.post {
                runCatching { speechRecognizer?.cancel() }
                runCatching { speechRecognizer?.destroy() }
                speechRecognizer = null
            }
            ZoyaAgentTeamManager.stopSpeakingOnly()
            ZoyaAgentTeamManager.closeLiveConnections()
        }
    }

    BackHandler(enabled = showBoardView || showComposer || isMicActive || sharedPanel != null) {
        when {
            isMicActive -> finalizeAndDispatchVoice(discardOnly = true)
            showComposer -> showComposer = false
            sharedPanel != null -> ZoyaAgentTeamManager.dismissSharedPanel()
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

    fun selectClearestTranscript(results: Bundle?): String {
        val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        if (candidates.isEmpty()) return ""
        val confidences = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
        if (confidences != null && confidences.size == candidates.size) {
            val bestIdx = candidates.indices.maxByOrNull { idx ->
                val conf = confidences[idx].takeIf { it >= 0f } ?: 0f
                // Prefer higher confidence; gently reward fuller phrases on close ties
                conf + (candidates[idx].trim().length.coerceAtMost(80) * 0.001f)
            } ?: 0
            return candidates[bestIdx].trim()
        }
        return candidates.maxByOrNull { it.trim().length }?.trim().orEmpty()
    }

    fun scheduleVoiceCommitOrContinue(delayMs: Long = 2200L) {
        clearPendingVoiceCommit()
        val task = Runnable {
            if (accumulatedSpeech.isNotBlank() || partialTranscript.isNotBlank()) {
                finalizeAndDispatchVoice(discardOnly = false)
            } else {
                finalizeAndDispatchVoice(discardOnly = true)
            }
        }
        pendingCommitRunnable = task
        mainHandler.postDelayed(task, delayMs)
    }

    fun launchInAppSpeech() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            showComposer = true
            Toast.makeText(context, "Voice input unavailable — type your message below.", Toast.LENGTH_SHORT).show()
            return
        }

        // Strict silent mode: immediately stop EVERY agent from talking so they listen quietly
        ZoyaAgentTeamManager.enterStrictUserListeningMode()
        clearPendingVoiceCommit()
        accumulatedSpeech = ""
        partialTranscript = ""
        keepListeningSession = true

        val listenIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLangTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, speechLangTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 15000L)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        activeListenIntent = listenIntent

        mainHandler.post {
            runCatching {
                val recognizer = speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(context.applicationContext).also { created ->
                    created.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            isMicActive = true
                        }

                        override fun onBeginningOfSpeech() {
                            isMicActive = true
                            // User resumed speaking — never cut off mid-sentence!
                            clearPendingVoiceCommit()
                        }

                        override fun onRmsChanged(rmsdB: Float) {
                            micRmsLevel = ((rmsdB + 2f) / 10f).coerceIn(0f, 1f)
                        }
                        override fun onBufferReceived(buffer: ByteArray?) = Unit
                        override fun onEndOfSpeech() {
                            micRmsLevel = 0f
                        }
                        override fun onEvent(eventType: Int, params: Bundle?) = Unit

                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = selectClearestTranscript(partialResults)
                            if (partial.isNotEmpty()) {
                                partialTranscript = partial
                                clearPendingVoiceCommit()
                            }
                        }

                        override fun onResults(results: Bundle?) {
                            val spoken = selectClearestTranscript(results).ifBlank { partialTranscript.trim() }
                            partialTranscript = ""
                            if (spoken.isNotEmpty()) {
                                accumulatedSpeech = listOf(accumulatedSpeech.trim(), spoken)
                                    .filter { it.isNotEmpty() }
                                    .joinToString(" ")
                                    .replace(Regex("\\s+"), " ")
                                    .trim()
                            }
                            if (keepListeningSession) {
                                // Hold open a gentle 2.2s pause window & re-arm mic so user can finish long sentences!
                                scheduleVoiceCommitOrContinue(2200L)
                                val intentToUse = activeListenIntent
                                if (intentToUse != null) {
                                    mainHandler.postDelayed({
                                        if (keepListeningSession && isMicActive) {
                                            runCatching { created.startListening(intentToUse) }
                                        }
                                    }, 180L)
                                }
                            } else {
                                finalizeAndDispatchVoice(discardOnly = accumulatedSpeech.isBlank())
                            }
                        }

                        override fun onError(error: Int) {
                            val hasText = accumulatedSpeech.isNotBlank() || partialTranscript.isNotBlank()
                            when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH,
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                                    if (hasText) {
                                        // User finished speaking — dispatch full buffered sentence!
                                        finalizeAndDispatchVoice(discardOnly = false)
                                    } else if (keepListeningSession && pendingCommitRunnable == null) {
                                        finalizeAndDispatchVoice(discardOnly = true)
                                        Toast.makeText(context, "Kichu shona jayni — abar mic tap kore bolo.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                                    if (keepListeningSession && activeListenIntent != null) {
                                        mainHandler.postDelayed({
                                            if (keepListeningSession) {
                                                runCatching { created.startListening(activeListenIntent!!) }
                                            }
                                        }, 240L)
                                    }
                                }
                                SpeechRecognizer.ERROR_CLIENT -> Unit
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                    finalizeAndDispatchVoice(discardOnly = true)
                                    showComposer = true
                                    Toast.makeText(context, "Microphone permission allow koro.", Toast.LENGTH_SHORT).show()
                                }
                                else -> {
                                    if (hasText) {
                                        finalizeAndDispatchVoice(discardOnly = false)
                                    } else {
                                        finalizeAndDispatchVoice(discardOnly = true)
                                        showComposer = true
                                        Toast.makeText(context, "Voice listener problem — niche type kore bolo.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    })
                    speechRecognizer = created
                }

                isMicActive = true
                recognizer.startListening(listenIntent)
            }.onFailure {
                finalizeAndDispatchVoice(discardOnly = true)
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

    LaunchedEffect(lastReplyCompletedMs, handsFreeEnabled) {
        if (handsFreeEnabled && lastInputWasVoice && lastReplyCompletedMs > lastHandledReplyMs) {
            lastHandledReplyMs = lastReplyCompletedMs
            lastInputWasVoice = false
            delay(200L)
            if (!isMicActive && !isBusy && !showLiveAppsSheet && !showSettingsSheet && !showOptionsSheet) {
                startVoicePrompt()
            }
        }
    }

    val formattedTimer = remember(elapsedSeconds) {
        String.format(Locale.US, "%02d:%02d", elapsedSeconds / 60, elapsedSeconds % 60)
    }

    val focusedAgent = ZoyaAgentRoster.byId(selectedAgentId)
    val latestMessage = messages.lastOrNull()
    val captionAgent = latestMessage?.let { ZoyaAgentRoster.byId(it.speakerId) }
    val captionAccent = when {
        isMicActive -> Color(0xFF34D399)
        activeSpeakerId != null -> Color(ZoyaAgentRoster.byId(activeSpeakerId)?.accentHex ?: 0xFFA78BFA)
        captionAgent != null -> Color(captionAgent.accentHex)
        else -> Color(0xFF34D399)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF030508), Color(0xFF070A12), Color(0xFF030407))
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
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Video-style Live Meeting Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (showBoardView) {
                        IconButton(
                            onClick = { showBoardView = false },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to meeting",
                                tint = PearlWhite
                            )
                        }
                    }
                    Text(
                        text = if (showBoardView) "Daily Studio Board" else teamHeaderTitle,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        ),
                        color = PearlWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF151923))
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isMicActive) Color(0xFF34D399) else Color(0xFF22C55E))
                        )
                        Text(
                            text = formattedTimer,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            color = PearlWhite
                        )
                    }

                    AnimatedSoundWaveBars(
                        color = if (mediaVolumePercent == 0 || audioStatus.isError) Color(0xFFFBBF24) else Color(0xFF34D399),
                        isAnimating = isMicActive || (audioStatus.isPlaying && previewAudioLevel > 0.03f),
                        barCount = 4,
                        maxHeightDp = 16,
                        barWidthDp = 3,
                        audioLevel = if (isMicActive) micRmsLevel else previewAudioLevel
                    )

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (liveConnState.activePlatformCount > 0) EmeraldGlow.copy(alpha = 0.16f) else Color(0xFF151923),
                        border = BorderStroke(
                            1.dp,
                            if (liveConnState.activePlatformCount > 0) EmeraldGlow.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f)
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable { showLiveAppsSheet = true }
                            .testTag("live_apps_topbar_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Hub,
                                contentDescription = "Live Social & App Connectors",
                                tint = if (liveConnState.activePlatformCount > 0) EmeraldGlow else Color(0xFF38BDF8),
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Live ${liveConnState.activePlatformCount}/6",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                ),
                                color = PearlWhite,
                                maxLines = 1
                            )
                        }
                    }

                    IconButton(
                        onClick = { showSettingsSheet = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("studio_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Studio Settings",
                            tint = PearlWhite,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (mediaVolumePercent == 0) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFEF4444).copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            mediaVolumePercent = VoicePreviewPlayer.getMediaVolumePercent(context)
                            VoicePreviewPlayer.playTestToneAndGreeting(context)
                        }
                        .testTag("media_volume_zero_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                            contentDescription = null,
                            tint = Color(0xFFF87171),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Media volume is 0% — Turn up phone/browser volume to hear agents",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color(0xFFFECACA),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (!hasGeminiKey) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFFBBF24).copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Color(0xFFFBBF24).copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { showSettingsSheet = true }
                        .testTag("missing_api_key_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = Color(0xFFFBBF24),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Tap to add your Gemini API Key for live AI replies & daily posts",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color(0xFFFDE68A),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                        decisions = decisions,
                        messages = messages,
                        agentMemories = agentMemories,
                        filterAgentId = boardFilterAgentId,
                        initialTab = boardInitialTab,
                        isRunningPipeline = isRunningPipeline,
                        onSelectFilter = { boardFilterAgentId = it },
                        onTogglePostPosted = { ZoyaAgentTeamManager.togglePostPosted(context, it) },
                        onDeletePost = { ZoyaAgentTeamManager.deletePost(context, it) },
                        onToggleComplete = { ZoyaAgentTeamManager.toggleTaskCompleted(context, it) },
                        onDeleteTask = { ZoyaAgentTeamManager.deleteTask(context, it) },
                        onPinDecision = { title, details ->
                            ZoyaAgentTeamManager.pinDecision(
                                context = context,
                                title = title,
                                details = details,
                                decidedBy = "$hostDisplayName (Boss)"
                            )
                        },
                        onDeleteDecision = { ZoyaAgentTeamManager.deleteDecision(context, it) },
                        onRunDailyPipeline = { triggerDailyBatch() },
                        onRunPreset = { preset -> dispatchCommand(preset, targetId = null) }
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Live Screen Share Card OR Clean Full-Height Animated CEO HUD
                        AnimatedContent(
                            targetState = if (sharedPanel != null) "share" else "hud",
                            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(160)) },
                            label = "home_mode_switch",
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) { mode ->
                            val isMeetingMode = inMeetingAgentIds.size >= 2

                            when (mode) {
                                "share" -> {
                                    sharedPanel?.let { activeShare ->
                                        LiveScreenShareCard(
                                            panel = activeShare,
                                            onDismiss = { ZoyaAgentTeamManager.dismissSharedPanel() },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                else -> {
                                    ZoyaHudCommandCard(
                                        statuses = statuses,
                                        activeSpeakerId = activeSpeakerId,
                                        selectedAgentId = selectedAgentId,
                                        isMicActive = isMicActive,
                                        isMeetingMode = isMeetingMode,
                                        micRmsLevel = micRmsLevel,
                                        activeModelByAgent = activeModelByAgent,
                                        modelNotesByAgent = modelNotesByAgent,
                                        currentTasksByAgent = currentTasksByAgent.mapValues { it.value.title },
                                        onAgentSelected = { clickedId ->
                                            selectedAgentId = if (selectedAgentId == clickedId) null else clickedId
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Live Caption Card with active speaker equalizer
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF0C1019),
                border = BorderStroke(1.dp, captionAccent.copy(alpha = if (isBusy || isMicActive) 0.48f else 0.14f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { showComposer = !showComposer }
                    .testTag("agent_caption_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 15.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            AnimatedSoundWaveBars(
                                color = captionAccent,
                                isAnimating = isMicActive || (audioStatus.isPlaying && previewAudioLevel > 0.03f),
                                barCount = 4,
                                maxHeightDp = 12,
                                barWidthDp = 2
                            )
                            Text(
                                text = when {
                                    isMicActive -> "$hostDisplayName / Host"
                                    activeSpeakerId != null -> {
                                        val spk = ZoyaAgentRoster.byId(activeSpeakerId)
                                        if (spk != null) "${spk.name} / ${spk.role}" else "Aruhi / CEO"
                                    }
                                    latestMessage?.targetAgentName != null -> {
                                        "${latestMessage.speakerName} → ${latestMessage.targetAgentName} • ${latestMessage.channel}"
                                    }
                                    captionAgent != null -> "${captionAgent.name} / ${captionAgent.role}"
                                    else -> "$hostDisplayName / AI Team"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = captionAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (decisions.isNotEmpty()) Color(0xFFC084FC).copy(alpha = 0.16f) else Color(0xFF1D2231),
                                border = BorderStroke(
                                    1.dp,
                                    if (decisions.isNotEmpty()) Color(0xFFC084FC).copy(alpha = 0.5f) else Color.White.copy(alpha = 0.12f)
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        boardInitialTab = 2
                                        showBoardView = true
                                    }
                                    .testTag("open_decisions_pill_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bookmark,
                                        contentDescription = "Open meeting transcript and decisions",
                                        tint = Color(0xFFC084FC),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "${decisions.size}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = PearlWhite
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (handsFreeEnabled) EmeraldGlow.copy(alpha = 0.18f) else Color(0xFF1D2231),
                                border = BorderStroke(
                                    1.dp,
                                    if (handsFreeEnabled) EmeraldGlow.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f)
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        handsFreeEnabled = !handsFreeEnabled
                                        Toast.makeText(
                                            context,
                                            if (handsFreeEnabled) "Hands-Free ON — mic auto-listens after replies" else "Hands-Free OFF",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                    .testTag("hands_free_toggle_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Hearing,
                                        contentDescription = "Toggle Hands-Free auto listen",
                                        tint = if (handsFreeEnabled) EmeraldGlow else SilverMuted,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = if (handsFreeEnabled) "Auto ON" else "Auto",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = if (handsFreeEnabled) EmeraldGlow else SilverMuted
                                    )
                                }
                            }

                            // Real audio engine status + 1-tap chime & voice test pill
                            val pillColor = when {
                                audioStatus.isError -> Color(0xFFF87171)
                                audioStatus.isPlaying && audioStatus.isLiveAi -> Color(0xFF34D399)
                                audioStatus.isPlaying -> Color(0xFF38BDF8)
                                else -> SilverMuted
                            }
                            val pillText = when {
                                !speakerEnabled -> "Muted"
                                audioStatus.label == "Ready" -> "Test Sound"
                                else -> audioStatus.label
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = pillColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, pillColor.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        if (!speakerEnabled) {
                                            ZoyaAgentTeamManager.toggleSpeaker(context)
                                        }
                                        mediaVolumePercent = VoicePreviewPlayer.getMediaVolumePercent(context)
                                        VoicePreviewPlayer.playTestToneAndGreeting(context)
                                    }
                                    .testTag("agent_test_voice_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = "Test voice sound",
                                        tint = pillColor,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = pillText,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = pillColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    val liveSpokenPreview = listOf(accumulatedSpeech.trim(), partialTranscript.trim())
                        .filter { it.isNotEmpty() }
                        .joinToString(" ")
                    Text(
                        text = when {
                            isMicActive && liveSpokenPreview.isNotBlank() -> liveSpokenPreview
                            isMicActive -> "Shunchi — tomar puro kotha bole ses koro..."
                            isRunningPipeline -> "Scout → Mimi (Prep) → Kora (Video) → Finn (Schedule)..."
                            latestMessage != null -> latestMessage.text
                            else -> "Ask CEO or any agent directly, or tap mic to speak!"
                        },
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 21.sp
                        ),
                        color = PearlWhite,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            AnimatedVisibility(visible = showComposer) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = composerText,
                        onValueChange = { updated ->
                            composerText = updated
                            if (updated.isNotEmpty() && isBusy) {
                                ZoyaAgentTeamManager.stopSpeakingOnly()
                            }
                        },
                        placeholder = {
                            Text(
                                text = if (focusedAgent != null) "Ask ${focusedAgent.name} directly..." else "Ask Aruhi or any agent...",
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverMuted
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { dispatchCommand(composerText) }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF34D399),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                            focusedTextColor = PearlWhite,
                            unfocusedTextColor = PearlWhite,
                            focusedContainerColor = Color(0xFF151822),
                            unfocusedContainerColor = Color(0xFF151822)
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("agent_team_composer_input")
                    )
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF34D399),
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
                                contentDescription = "Send message",
                                tint = Color(0xFF0A0E12),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Video-style 5-button Meeting Dock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MeetingDockCircleButton(
                    icon = if (showBoardView) Icons.Rounded.RecordVoiceOver else Icons.Rounded.ViewKanban,
                    contentDescription = if (showBoardView) "Back to voice meeting" else "Open daily board",
                    containerColor = Color(0xFF131826),
                    iconTint = PearlWhite,
                    onClick = {
                        if (!showBoardView) boardInitialTab = 0
                        showBoardView = !showBoardView
                    },
                    testTag = "agent_dock_mode_toggle"
                )
                MeetingDockCircleButton(
                    icon = if (isMicActive) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                    contentDescription = "Speak to team",
                    containerColor = if (isMicActive) Color(0xFF34D399) else Color(0xFF131826),
                    iconTint = if (isMicActive) Color(0xFF0A0E12) else PearlWhite,
                    onClick = { startVoicePrompt() },
                    testTag = "agent_dock_mic"
                )
                MeetingDockCircleButton(
                    icon = Icons.Rounded.Mood,
                    contentDescription = "Start playful team banter",
                    containerColor = Color(0xFF131826),
                    iconTint = PearlWhite,
                    onClick = { ZoyaAgentTeamManager.playTeamWelcomeRollCall(context) },
                    testTag = "agent_dock_banter"
                )
                MeetingDockCircleButton(
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = "Meeting actions",
                    containerColor = Color(0xFF131826),
                    iconTint = PearlWhite,
                    onClick = { showOptionsSheet = true },
                    testTag = "agent_dock_more"
                )
                MeetingDockCircleButton(
                    icon = Icons.Rounded.CallEnd,
                    contentDescription = if (isBusy) "Stop team speech" else "Mute or unmute speaker",
                    containerColor = Color(0xFFE53935),
                    iconTint = Color.White,
                    widthDp = 64,
                    onClick = {
                        lastInputWasVoice = false
                        if (isBusy) {
                            ZoyaAgentTeamManager.stopSpeakingOnly()
                        } else {
                            ZoyaAgentTeamManager.toggleSpeaker(context)
                            Toast.makeText(
                                context,
                                if (!speakerEnabled) "Team audio ON" else "Team audio MUTED",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    testTag = "agent_dock_end"
                )
            }
        }

        if (showOptionsSheet) {
            ModalBottomSheet(
                onDismissRequest = { showOptionsSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color(0xFF121520),
                contentColor = PearlWhite
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "AI Team Actions",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = PearlWhite
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.Groups,
                        label = "Aruhi (CEO): Call everyone to Meeting Room",
                        accent = Color(0xFFC084FC),
                        onClick = {
                            showOptionsSheet = false
                            showBoardView = false
                            dispatchCommand("সবাই Meeting-এ আসো।", targetId = ZoyaAgentRoster.ARUHI.id)
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.Bookmark,
                        label = "Meeting Transcript & Decisions (${decisions.size} saved)",
                        accent = EmeraldGlow,
                        onClick = {
                            showOptionsSheet = false
                            boardInitialTab = 2
                            showBoardView = true
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.Hub,
                        label = "Connect Live Apps (${liveConnState.activePlatformCount}/6 • WA, IG, FB, TikTok, YT, Gmail)",
                        accent = Color(0xFF22C55E),
                        onClick = {
                            showOptionsSheet = false
                            showLiveAppsSheet = true
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.RocketLaunch,
                        label = "Run 6-Agent Workflow ($dailyTargetCount posts: Scout → Aruhi → Mimi → Kora → Finn → Bablu)",
                        accent = EmeraldGlow,
                        onClick = {
                            showOptionsSheet = false
                            triggerDailyBatch()
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.PresentToAll,
                        label = "Finn: Share today's live post queue",
                        accent = Color(0xFF34D399),
                        onClick = {
                            showOptionsSheet = false
                            showBoardView = false
                            ZoyaAgentTeamManager.showTodayQueueShare()
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.EditNote,
                        label = "Mimi: Design thumbnail & hand to Kora",
                        accent = Color(0xFF2DD4BF),
                        onClick = {
                            showOptionsSheet = false
                            dispatchCommand(
                                "Design a bold viral thumbnail headline for our next Instagram, Facebook & YouTube video and share it with Kora.",
                                targetId = ZoyaAgentRoster.MIMI.id
                            )
                        }
                    )
                    QuickPresetRow(
                        icon = Icons.Rounded.Handshake,
                        label = "Bablu: Draft a Brand Deal sponsor pitch",
                        accent = Color(0xFFA78BFA),
                        onClick = {
                            showOptionsSheet = false
                            dispatchCommand(
                                "Draft a crisp, professional yet friendly brand collaboration outreach email for a tech/creator sponsor deal.",
                                targetId = ZoyaAgentRoster.BABLU.id
                            )
                        }
                    )

                    // Agent <-> Agent Direct Voice / Text Messaging Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF171A29),
                        border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.28f)),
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
                                    text = "Agent ↔ Agent Message",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = PearlWhite
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(true to "Voice", false to "Text").forEach { (voiceFlag, modeLabel) ->
                                        val selectedMode = a2aIsVoice == voiceFlag
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (selectedMode) Color(0xFF34D399).copy(alpha = 0.2f) else Color(0xFF0E111B),
                                            border = BorderStroke(
                                                1.dp,
                                                if (selectedMode) Color(0xFF34D399) else Color.White.copy(alpha = 0.14f)
                                            ),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(50))
                                                .clickable { a2aIsVoice = voiceFlag }
                                                .testTag(if (voiceFlag) "a2a_mode_voice" else "a2a_mode_text")
                                        ) {
                                            Text(
                                                text = modeLabel,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = if (selectedMode) Color(0xFF34D399) else SilverMuted,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Text(
                                text = "From:",
                                style = MaterialTheme.typography.labelSmall,
                                color = SilverMuted
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                ZoyaAgentRoster.all.forEach { agent ->
                                    val picked = a2aFromId == agent.id
                                    val accent = Color(agent.accentHex)
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (picked) accent.copy(alpha = 0.24f) else Color(0xFF0E111B),
                                        border = BorderStroke(
                                            1.dp,
                                            if (picked) accent else Color.White.copy(alpha = 0.1f)
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { a2aFromId = agent.id }
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                                            Text(
                                                text = agent.name,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium
                                                ),
                                                color = if (picked) PearlWhite else SilverMuted,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            Text(
                                text = "To:",
                                style = MaterialTheme.typography.labelSmall,
                                color = SilverMuted
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                ZoyaAgentRoster.all.forEach { agent ->
                                    val picked = a2aToId == agent.id
                                    val accent = Color(agent.accentHex)
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (picked) accent.copy(alpha = 0.24f) else Color(0xFF0E111B),
                                        border = BorderStroke(
                                            1.dp,
                                            if (picked) accent else Color.White.copy(alpha = 0.1f)
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { a2aToId = agent.id }
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                                            Text(
                                                text = agent.name,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium
                                                ),
                                                color = if (picked) PearlWhite else SilverMuted,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = a2aMessageText,
                                    onValueChange = { a2aMessageText = it },
                                    placeholder = {
                                        Text(
                                            text = "Message from ${ZoyaAgentRoster.byId(a2aFromId)?.name ?: "Agent"}...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SilverMuted
                                        )
                                    },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color(0xFF38BDF8),
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                        focusedTextColor = PearlWhite,
                                        unfocusedTextColor = PearlWhite,
                                        focusedContainerColor = Color(0xFF0E111B),
                                        unfocusedContainerColor = Color(0xFF0E111B)
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("a2a_message_input")
                                )
                                Button(
                                    onClick = {
                                        val msg = a2aMessageText.trim()
                                        if (msg.isNotEmpty()) {
                                            ZoyaAgentTeamManager.sendAgentToAgentMessage(
                                                context = context,
                                                fromAgentId = a2aFromId,
                                                toAgentId = a2aToId,
                                                messageText = msg,
                                                isVoice = a2aIsVoice,
                                                onMissingKey = {
                                                    Toast.makeText(
                                                        context,
                                                        "Add your Gemini API key in Studio Settings first.",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                    showSettingsSheet = true
                                                }
                                            )
                                            a2aMessageText = ""
                                            showOptionsSheet = false
                                            showBoardView = false
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("a2a_send_button")
                                ) {
                                    Text(
                                        text = "Send",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color(0xFF0A0E12)
                                    )
                                }
                            }
                        }
                    }

                    QuickPresetRow(
                        icon = if (speakerEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        label = if (speakerEnabled) "Speaker audio: ON (tap to mute)" else "Speaker audio: MUTED (tap to unmute)",
                        accent = Color(0xFF38BDF8),
                        onClick = {
                            ZoyaAgentTeamManager.toggleSpeaker(context)
                            showOptionsSheet = false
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
                            text = "Recent Call Transcript",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = SilverMuted,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                        MeetingHistoryList(
                            messages = messages,
                            modifier = Modifier.height(165.dp)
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
                onRunDailyNow = { triggerDailyBatch() },
                onOpenLiveApps = { showLiveAppsSheet = true }
            )
        }

        if (showLiveAppsSheet) {
            ZoyaLiveAppsSheet(
                onDismiss = {
                    showLiveAppsSheet = false
                    LivePlatformConnectors.refreshStatus(context)
                }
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
    widthDp: Int = 52,
    heightDp: Int = 50,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = containerColor,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .width(widthDp.dp)
            .height(heightDp.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
