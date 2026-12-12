package com.example.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.ContactsContract
import android.util.Log
import com.example.brain.BrainCategory
import com.example.brain.BrainMemory
import com.example.brain.ZoyaBrainRepository
import com.example.features.ZoyaRomanticFeaturesManager
import com.example.tools.ContactNameMatcher
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.atomic.AtomicReference

enum class ZoyaState {
    IDLE,
    LISTENING,
    SPEAKING
}

interface FallbackTtsSpeaker {
    suspend fun speakBlocking(
        context: Context,
        text: String,
        language: ZoyaLanguage,
        onStarted: () -> Unit,
        isCancelled: () -> Boolean
    )

    fun stop()
}

class AndroidFallbackTtsSpeaker : FallbackTtsSpeaker {
    private val activeTtsRef = AtomicReference<TextToSpeech?>(null)
    private val activeCompletionRef = AtomicReference<CompletableDeferred<Unit>?>(null)

    override suspend fun speakBlocking(
        context: Context,
        text: String,
        language: ZoyaLanguage,
        onStarted: () -> Unit,
        isCancelled: () -> Boolean
    ) {
        val clean = VoiceDualTtsEngine.sanitizeTextForSpeech(text)
        if (clean.isEmpty() || isCancelled()) return

        stop()
        val done = CompletableDeferred<Unit>()
        activeCompletionRef.set(done)
        val hasBengaliScript = clean.any { it in '\u0980'..'\u09FF' }

        val startedSignaled = AtomicBoolean(false)
        val ttsInstance = runCatching {
            AudioPcmUtils.speakOneShotTts(
                context = context,
                text = clean,
                bengaliText = if (hasBengaliScript) clean else null,
                englishText = if (!hasBengaliScript) clean else null,
                onStarted = {
                    if (!isCancelled() && startedSignaled.compareAndSet(false, true)) {
                        onStarted()
                    }
                },
                onFinished = {
                    done.complete(Unit)
                }
            )
        }.getOrNull()

        if (ttsInstance == null) {
            done.complete(Unit)
            activeCompletionRef.compareAndSet(done, null)
            return
        }
        activeTtsRef.set(ttsInstance)

        if (!isCancelled() && startedSignaled.compareAndSet(false, true)) {
            onStarted()
        }

        try {
            withTimeoutOrNull(14_000L) {
                done.await()
            }
        } finally {
            activeCompletionRef.compareAndSet(done, null)
            if (activeTtsRef.compareAndSet(ttsInstance, null)) {
                runCatching { ttsInstance.stop() }
                runCatching { ttsInstance.shutdown() }
            }
        }
    }

    override fun stop() {
        activeCompletionRef.getAndSet(null)?.complete(Unit)
        activeTtsRef.getAndSet(null)?.let { tts ->
            runCatching { tts.stop() }
            runCatching { tts.shutdown() }
        }
    }
}

/**
 * Modular, Low-Latency Zoya Voice Session Orchestrator:
 *   Mic VAD (VoiceUtteranceSegmenter)
 *     -> STT (`gemini-3.5-transcribe` via VoiceSttEngine)
 *     -> Streaming LLM + Tools (`gemini-3.8-flash` SSE via VoiceLlmEngine)
 *     -> Exclusive Dual-Engine TTS (`gemini-2.5-flash-preview-tts` / `gemini-2.5-pro-preview-tts`
 *        with automatic Android TextToSpeech fallback if cloud TTS is unavailable)
 *
 * Guarantees:
 * - Active conversation uses strictly LISTENING and SPEAKING states (no Thinking/Idle flicker).
 * - Instant user interruption cancels STT/LLM/TTS HTTP calls, fallback TTS, & AudioTrack immediately.
 * - Never allows simultaneous dual TTS playback.
 */
class LiveSessionManager(
    private val context: Context,
    private val toolEngine: ToolExecutionEngine,
    private val onAudioOut: (ByteArray) -> Unit,
    private val onInterrupt: () -> Unit = {},
    private val isAudioPlaybackBusy: () -> Boolean = { false },
    private val onUserSpeechTranscribed: (String) -> Unit = {},
    private val sttEngine: VoiceSttEngine = VoiceSttEngine(),
    private val llmEngine: VoiceLlmEngine = VoiceLlmEngine(context.applicationContext),
    private val ttsEngine: VoiceDualTtsEngine = VoiceDualTtsEngine(),
    private val fallbackSpeaker: FallbackTtsSpeaker = AndroidFallbackTtsSpeaker()
) {
    companion object {
        private const val TAG = "ZoyaVoiceSession"
        private const val MAX_TRANSCRIPT_MESSAGES = 80
        private const val TURN_TIMEOUT_MS = 38_000L
    }

    private val appContext = context.applicationContext
    private val _zoyaState = MutableStateFlow(ZoyaState.IDLE)
    val zoyaState: StateFlow<ZoyaState> = _zoyaState.asStateFlow()

    private val _isSessionReady = MutableStateFlow(false)
    val isSessionReady: StateFlow<Boolean> = _isSessionReady.asStateFlow()

    private val _emotionalTone = MutableStateFlow(EmotionalTone.NEUTRAL)
    val emotionalTone: StateFlow<EmotionalTone> = _emotionalTone.asStateFlow()

    private val _messages = MutableStateFlow<List<String>>(emptyList())
    val messages: StateFlow<List<String>> = _messages.asStateFlow()

    private val _activeTtsModel = MutableStateFlow(TtsQualityMode.FAST_MODEL_ID)
    val activeTtsModel: StateFlow<String> = _activeTtsModel.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val brainRepository = ZoyaBrainRepository(appContext)

    private val turnSequence = AtomicLong(0L)
    private val sessionActiveFlag = AtomicBoolean(false)
    private val micStreamingFlag = AtomicBoolean(false)
    private val isTurnStreamingFlag = AtomicBoolean(false)
    private val hasSentInitialGreeting = AtomicBoolean(false)

    @Volatile
    private var destroyed = false

    @Volatile
    private var activeTurnJob: Job? = null

    @Volatile
    private var warmupJob: Job? = null

    @Volatile
    private var cachedSessionMemories: List<BrainMemory> = emptyList()

    @Volatile
    private var cachedContactVocabulary: List<String> = emptyList()

    // Fallback utterance accumulator if a caller feeds raw 16kHz PCM frames via sendPcm16Chunk
    private var fallbackSegmenter: VoiceUtteranceSegmenter? = null

    // Transcript & active turn tracking for seamless interruption preservation
    private val transcriptLock = Any()
    private val currentAssistantTranscript = StringBuilder()
    private var activeAssistantTranscriptIndex: Int = -1
    private var activeTurnUserDisplayText: String = ""

    init {
        scope.launch {
            preloadContextData()
        }
    }

    private suspend fun preloadContextData() {
        val memories = runCatching {
            withTimeoutOrNull(450L) { brainRepository.getMemoriesOnce() }
        }.getOrNull()
        if (memories != null) {
            cachedSessionMemories = memories
        }
        val contacts = runCatching {
            withTimeoutOrNull(450L) { loadContactVocabularyHints() }
        }.getOrNull()
        if (!contacts.isNullOrEmpty()) {
            cachedContactVocabulary = contacts
        }
    }

    fun isServerTurnStreaming(): Boolean = isTurnStreamingFlag.get()

    fun isConnectionWarmAndReady(): Boolean = sessionActiveFlag.get() && _isSessionReady.value

    fun warmUpSession() {
        if (destroyed) return
        sessionActiveFlag.set(true)
        warmupJob?.cancel()
        warmupJob = scope.launch {
            preloadContextData()
            val apiKey = VoicePreviewPlayer.resolveApiKey(appContext)
            if (VoicePreviewPlayer.isValidGeminiKey(apiKey) && !destroyed && sessionActiveFlag.get()) {
                _isSessionReady.value = true
            }
        }
    }

    fun startSession() {
        if (destroyed) return
        val apiKey = VoicePreviewPlayer.resolveApiKey(appContext)
        if (!VoicePreviewPlayer.isValidGeminiKey(apiKey)) {
            Log.e(TAG, "Missing or invalid Gemini API Key")
            appendFinalMessage("System: Valid Gemini API key required in Settings.")
            _isSessionReady.value = false
            _zoyaState.value = ZoyaState.IDLE
            return
        }

        sessionActiveFlag.set(true)
        micStreamingFlag.set(true)
        _isSessionReady.value = true
        if (_zoyaState.value != ZoyaState.SPEAKING) {
            _zoyaState.value = ZoyaState.LISTENING
        }

        scope.launch {
            preloadContextData()
        }

        warmupJob?.cancel()
        warmupJob = scope.launch {
            if (!destroyed && sessionActiveFlag.get() && micStreamingFlag.get()) {
                if (hasSentInitialGreeting.compareAndSet(false, true)) {
                    triggerInitialGreeting(apiKey)
                }
            }
        }
    }

    fun pauseMicKeepSessionWarm() {
        micStreamingFlag.set(false)
        cancelOngoingTurnInternal(preservePartialContext = true, resetToIdle = true)
        fallbackSegmenter?.reset(clearPreRoll = true)
    }

    fun stopSession() {
        sessionActiveFlag.set(false)
        micStreamingFlag.set(false)
        hasSentInitialGreeting.set(false)
        _isSessionReady.value = false
        warmupJob?.cancel()
        warmupJob = null
        cancelOngoingTurnInternal(preservePartialContext = false, resetToIdle = true)
        fallbackSegmenter?.reset(clearPreRoll = true)
    }

    fun restartSessionWithUpdatedSettings() {
        val wasActive = sessionActiveFlag.get()
        val wasMicActive = micStreamingFlag.get()
        val keepGreetingDone = hasSentInitialGreeting.get()
        cancelOngoingTurnInternal(preservePartialContext = true, resetToIdle = false)
        fallbackSegmenter?.reset(clearPreRoll = true)
        scope.launch {
            preloadContextData()
        }
        if (!destroyed && (wasActive || wasMicActive)) {
            sessionActiveFlag.set(true)
            micStreamingFlag.set(wasMicActive)
            hasSentInitialGreeting.set(keepGreetingDone)
            val apiKey = VoicePreviewPlayer.resolveApiKey(appContext)
            _isSessionReady.value = VoicePreviewPlayer.isValidGeminiKey(apiKey)
            if (wasMicActive && _isSessionReady.value) {
                _zoyaState.value = ZoyaState.LISTENING
            }
        }
    }

    fun destroy() {
        destroyed = true
        stopSession()
        llmEngine.clearVisionFrame()
        llmEngine.clearHistory()
        scope.cancel()
    }

    fun markThinkingIfListening() {
        if (micStreamingFlag.get() && _isSessionReady.value && _zoyaState.value != ZoyaState.SPEAKING) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun markListeningIfThinking() {
        if (micStreamingFlag.get() && _isSessionReady.value && !isTurnStreamingFlag.get() && _zoyaState.value != ZoyaState.SPEAKING) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    /**
     * Immediately interrupts Zoya's active TTS/LLM/STT turn, cancels HTTP calls and AudioTrack
     * output, preserves partial conversational context, and returns Zoya to LISTENING state.
     */
    fun interruptCurrentPlayback() {
        cancelOngoingTurnInternal(preservePartialContext = true, resetToIdle = false)
        if (!destroyed && sessionActiveFlag.get() && micStreamingFlag.get()) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun onAudioPlaybackDrained() {
        if (!isTurnStreamingFlag.get() && sessionActiveFlag.get() && _isSessionReady.value) {
            if (_zoyaState.value == ZoyaState.SPEAKING) {
                _zoyaState.value = if (micStreamingFlag.get()) ZoyaState.LISTENING else ZoyaState.IDLE
            }
        }
    }

    /**
     * Processes a complete 16kHz mono PCM16 user speech utterance captured by VAD
     * (`VoiceUtteranceSegmenter`).
     */
    fun processUserUtterancePcm16(pcm16Bytes: ByteArray) {
        if (destroyed || pcm16Bytes.size < 3200 || !sessionActiveFlag.get() || !micStreamingFlag.get()) {
            return
        }
        val apiKey = VoicePreviewPlayer.resolveApiKey(appContext)
        if (!VoicePreviewPlayer.isValidGeminiKey(apiKey)) {
            appendFinalMessage("System: Valid Gemini API key required in Settings.")
            _zoyaState.value = ZoyaState.IDLE
            return
        }
        if (!isNetworkConnected()) {
            Log.w(TAG, "Offline: skipping voice turn cleanly")
            _zoyaState.value = if (micStreamingFlag.get()) ZoyaState.LISTENING else ZoyaState.IDLE
            return
        }

        val turnId = prepareNewTurn()
        val language = readPreferredLanguage()
        val personality = readPersonality()
        val voiceOption = readSelectedVoiceOption()
        val qualityMode = VoiceConfigManager.getTtsQualityMode(appContext)

        activeTurnJob = scope.launch {
            isTurnStreamingFlag.set(true)
            var currentUserText = ""
            try {
                if (turnSequence.get() != turnId || destroyed) return@launch
                if (_zoyaState.value != ZoyaState.SPEAKING) {
                    _zoyaState.value = ZoyaState.LISTENING
                }

                val sttResult = withTimeoutOrNull(12_000L) {
                    sttEngine.transcribePcm16(
                        apiKey = apiKey,
                        pcm16Bytes = pcm16Bytes,
                        sampleRate = 16000,
                        language = language,
                        contactHints = cachedContactVocabulary,
                        wakeWordMode = false,
                        recentContext = _messages.value.takeLast(3)
                    )
                }

                if (turnSequence.get() != turnId || destroyed) return@launch

                if (sttResult == null) {
                    Log.w(TAG, "All STT models failed on turn=$turnId; speaking recovery prompt")
                    val sttErrLine = buildRecoveryLine(language, isNetworkOrApiError = true)
                    val ttsGen = ttsEngine.currentGenerationId()
                    speakSentenceWithDualOrFallbackTts(
                        turnId = turnId,
                        ttsGen = ttsGen,
                        apiKey = apiKey,
                        sentence = sttErrLine,
                        qualityMode = qualityMode,
                        voiceOption = voiceOption,
                        personality = personality,
                        language = language,
                        tone = EmotionalTone.NEUTRAL
                    )
                    return@launch
                }

                val userText = sttResult.text.trim()
                if (userText.isEmpty()) {
                    Log.d(TAG, "STT filtered noise/silence (model=${sttResult.modelUsed})")
                    return@launch
                }

                currentUserText = userText
                synchronized(transcriptLock) {
                    activeTurnUserDisplayText = userText
                }
                appendFinalMessage("You: $userText")
                onUserSpeechTranscribed(userText)

                val detectedTone = EmotionalContextHandler.detectTone(userText)
                if (detectedTone != EmotionalTone.NEUTRAL) {
                    _emotionalTone.value = detectedTone
                }

                val enrichedPrompt = EmotionalContextHandler.enrichTextTurnWithEmotionalContext(
                    userText = userText,
                    detectedTone = detectedTone,
                    personality = personality,
                    language = language
                )

                val systemPrompt = buildVoiceSystemInstruction(personality, language, voiceOption)
                val ttsGen = ttsEngine.currentGenerationId()

                val llmOutput = withTimeoutOrNull(TURN_TIMEOUT_MS) {
                    llmEngine.generateStreamingTurn(
                        apiKey = apiKey,
                        systemInstruction = systemPrompt,
                        userDisplayText = userText,
                        enrichedPromptText = enrichedPrompt,
                        toolEngine = toolEngine,
                        recentMessages = _messages.value.takeLast(6),
                        allowTools = true,
                        isCancelled = { turnSequence.get() != turnId || destroyed },
                        onTextDelta = { delta ->
                            if (turnSequence.get() == turnId && !destroyed) {
                                appendAssistantStreamingDelta(delta)
                            }
                        },
                        onSentenceReady = { sentence ->
                            speakSentenceWithDualOrFallbackTts(
                                turnId = turnId,
                                ttsGen = ttsGen,
                                apiKey = apiKey,
                                sentence = sentence,
                                qualityMode = qualityMode,
                                voiceOption = voiceOption,
                                personality = personality,
                                language = language,
                                tone = detectedTone
                            )
                        }
                    )
                }

                if (turnSequence.get() == turnId && llmOutput == null && currentUserText.isNotEmpty() && !destroyed) {
                    Log.w(TAG, "LLM returned null for turn=$turnId; speaking audible recovery")
                    val recovery = buildRecoveryLine(language, isNetworkOrApiError = true)
                    appendAssistantStreamingDelta(recovery)
                    speakSentenceWithDualOrFallbackTts(
                        turnId = turnId,
                        ttsGen = ttsGen,
                        apiKey = apiKey,
                        sentence = recovery,
                        qualityMode = qualityMode,
                        voiceOption = voiceOption,
                        personality = personality,
                        language = language,
                        tone = EmotionalTone.NEUTRAL
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e(TAG, "Voice turn failure: ${e.message}", e)
            } finally {
                isTurnStreamingFlag.set(false)
                if (turnSequence.get() == turnId) {
                    finalizeOpenTranscripts()
                    if (!isAudioPlaybackBusy()) {
                        _zoyaState.value = if (!destroyed && sessionActiveFlag.get() && micStreamingFlag.get()) {
                            ZoyaState.LISTENING
                        } else {
                            ZoyaState.IDLE
                        }
                    }
                }
            }
        }
    }

    /**
     * Backwards-compatible raw 16kHz PCM16 frame entry point. Segments frames internally via
     * [VoiceUtteranceSegmenter] if audio isn't already segmented upstream.
     */
    fun sendPcm16Chunk(pcmSamples: ShortArray, length: Int) {
        if (!micStreamingFlag.get() || !_isSessionReady.value || length <= 0 || destroyed) return
        val segmenter = fallbackSegmenter ?: VoiceUtteranceSegmenter(
            silenceWindowMsProvider = {
                VoiceConfigManager.getSilenceWindowMs(appContext, readPersonality())
            }
        ).also { fallbackSegmenter = it }
        val result = segmenter.processFrame(pcmSamples, length)
        val completed = result.completedUtterancePcm16
        if (completed != null) {
            processUserUtterancePcm16(completed)
        }
    }

    fun sendVideoFrame(jpegBytes: ByteArray) {
        if (!sessionActiveFlag.get() || jpegBytes.isEmpty() || destroyed) return
        llmEngine.attachVisionFrame(jpegBytes)
    }

    fun sendTextMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || destroyed) return
        val apiKey = VoicePreviewPlayer.resolveApiKey(appContext)
        if (!VoicePreviewPlayer.isValidGeminiKey(apiKey)) {
            startSession()
            return
        }
        if (!sessionActiveFlag.get()) {
            sessionActiveFlag.set(true)
            _isSessionReady.value = true
        }
        if (!isNetworkConnected()) {
            appendFinalMessage("System: Offline — cannot process voice message right now.")
            return
        }

        val isInternalSystemPrompt = clean.startsWith("[System Notification]:") ||
            clean.startsWith("[System Alert]:") ||
            clean.startsWith("[Background Auto-Reply Report]:")

        val personality = readPersonality()
        val language = readPreferredLanguage()
        val voiceOption = readSelectedVoiceOption()
        val qualityMode = VoiceConfigManager.getTtsQualityMode(appContext)

        val turnId = prepareNewTurn()
        val detectedTone = if (isInternalSystemPrompt) EmotionalTone.NEUTRAL else EmotionalContextHandler.detectTone(clean)
        if (!isInternalSystemPrompt && detectedTone != EmotionalTone.NEUTRAL) {
            _emotionalTone.value = detectedTone
        }

        val payloadText = if (isInternalSystemPrompt) {
            clean
        } else {
            appendFinalMessage("You: $clean")
            synchronized(transcriptLock) {
                activeTurnUserDisplayText = clean
            }
            EmotionalContextHandler.enrichTextTurnWithEmotionalContext(
                userText = clean,
                detectedTone = detectedTone,
                personality = personality,
                language = language
            )
        }

        activeTurnJob = scope.launch {
            isTurnStreamingFlag.set(true)
            try {
                if (turnSequence.get() != turnId || destroyed) return@launch
                if (_zoyaState.value != ZoyaState.SPEAKING) {
                    _zoyaState.value = ZoyaState.LISTENING
                }

                val systemPrompt = buildVoiceSystemInstruction(personality, language, voiceOption)
                val ttsGen = ttsEngine.currentGenerationId()

                val llmOut = withTimeoutOrNull(TURN_TIMEOUT_MS) {
                    llmEngine.generateStreamingTurn(
                        apiKey = apiKey,
                        systemInstruction = systemPrompt,
                        userDisplayText = if (isInternalSystemPrompt) "[System]" else clean,
                        enrichedPromptText = payloadText,
                        toolEngine = toolEngine,
                        recentMessages = _messages.value.takeLast(6),
                        allowTools = !isInternalSystemPrompt,
                        isCancelled = { turnSequence.get() != turnId || destroyed },
                        onTextDelta = { delta ->
                            if (turnSequence.get() == turnId && !destroyed) {
                                appendAssistantStreamingDelta(delta)
                            }
                        },
                        onSentenceReady = { sentence ->
                            speakSentenceWithDualOrFallbackTts(
                                turnId = turnId,
                                ttsGen = ttsGen,
                                apiKey = apiKey,
                                sentence = sentence,
                                qualityMode = qualityMode,
                                voiceOption = voiceOption,
                                personality = personality,
                                language = language,
                                tone = detectedTone
                            )
                        }
                    )
                }

                if (turnSequence.get() == turnId && llmOut == null && !destroyed) {
                    val recovery = buildRecoveryLine(language, isNetworkOrApiError = true)
                    appendAssistantStreamingDelta(recovery)
                    speakSentenceWithDualOrFallbackTts(
                        turnId = turnId,
                        ttsGen = ttsGen,
                        apiKey = apiKey,
                        sentence = recovery,
                        qualityMode = qualityMode,
                        voiceOption = voiceOption,
                        personality = personality,
                        language = language,
                        tone = EmotionalTone.NEUTRAL
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e(TAG, "sendTextMessage turn error: ${e.message}", e)
            } finally {
                isTurnStreamingFlag.set(false)
                if (turnSequence.get() == turnId) {
                    finalizeOpenTranscripts()
                    if (!isAudioPlaybackBusy()) {
                        _zoyaState.value = if (!destroyed && sessionActiveFlag.get() && micStreamingFlag.get()) {
                            ZoyaState.LISTENING
                        } else {
                            ZoyaState.IDLE
                        }
                    }
                }
            }
        }
    }

    private suspend fun triggerInitialGreeting(apiKey: String) {
        val turnId = turnSequence.incrementAndGet()
        val personality = readPersonality()
        val language = readPreferredLanguage()
        val voiceOption = readSelectedVoiceOption()
        val qualityMode = VoiceConfigManager.getTtsQualityMode(appContext)
        val spokenUser = VoiceConfigManager.getSpokenUserName(appContext)
        val greeting = buildInitialGreetingLine(personality, language, spokenUser)

        isTurnStreamingFlag.set(true)
        try {
            val ttsGen = ttsEngine.currentGenerationId()
            appendAssistantStreamingDelta(greeting)
            if (isNetworkConnected()) {
                speakSentenceWithDualOrFallbackTts(
                    turnId = turnId,
                    ttsGen = ttsGen,
                    apiKey = apiKey,
                    sentence = greeting,
                    qualityMode = qualityMode,
                    voiceOption = voiceOption,
                    personality = personality,
                    language = language,
                    tone = EmotionalTone.HAPPY
                )
            } else {
                fallbackSpeaker.speakBlocking(
                    context = appContext,
                    text = greeting,
                    language = language,
                    onStarted = {
                        if (turnSequence.get() == turnId && !destroyed) {
                            _activeTtsModel.value = "device-tts"
                            _zoyaState.value = ZoyaState.SPEAKING
                        }
                    },
                    isCancelled = { turnSequence.get() != turnId || destroyed }
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Initial greeting warning: ${e.message}")
        } finally {
            isTurnStreamingFlag.set(false)
            if (turnSequence.get() == turnId) {
                finalizeOpenTranscripts()
                if (!isAudioPlaybackBusy()) {
                    _zoyaState.value = if (!destroyed && sessionActiveFlag.get() && micStreamingFlag.get()) {
                        ZoyaState.LISTENING
                    } else {
                        ZoyaState.IDLE
                    }
                }
            }
        }
    }

    private suspend fun speakSentenceWithDualOrFallbackTts(
        turnId: Long,
        ttsGen: Long,
        apiKey: String,
        sentence: String,
        qualityMode: TtsQualityMode,
        voiceOption: ZoyaVoiceOption,
        personality: ZoyaPersonality,
        language: ZoyaLanguage,
        tone: EmotionalTone
    ) {
        if (turnSequence.get() != turnId || destroyed || sentence.isBlank()) return

        val cloudResult = ttsEngine.synthesizeAndEmit(
            context = appContext,
            apiKey = apiKey,
            spokenText = sentence,
            expectedGenerationId = ttsGen,
            qualityMode = qualityMode,
            voiceOption = voiceOption,
            personality = personality,
            language = language,
            tone = tone,
            onFirstAudioReady = { modelUsed, _ ->
                if (turnSequence.get() == turnId && !destroyed) {
                    _activeTtsModel.value = modelUsed
                    if (_zoyaState.value != ZoyaState.SPEAKING) {
                        _zoyaState.value = ZoyaState.SPEAKING
                    }
                }
            },
            onPcmChunk = { pcm24k ->
                if (turnSequence.get() == turnId && !destroyed) {
                    onAudioOut(pcm24k)
                }
            }
        )

        if (cloudResult == null && turnSequence.get() == turnId && !destroyed) {
            Log.w(TAG, "Cloud Gemini TTS unavailable/failed; falling back to device TTS")
            fallbackSpeaker.speakBlocking(
                context = appContext,
                text = sentence,
                language = language,
                onStarted = {
                    if (turnSequence.get() == turnId && !destroyed) {
                        _activeTtsModel.value = "device-tts"
                        if (_zoyaState.value != ZoyaState.SPEAKING) {
                            _zoyaState.value = ZoyaState.SPEAKING
                        }
                    }
                },
                isCancelled = { turnSequence.get() != turnId || destroyed }
            )
        }
    }

    private fun buildRecoveryLine(language: ZoyaLanguage, isNetworkOrApiError: Boolean): String {
        return if (!isNetworkOrApiError) {
            when (language) {
                ZoyaLanguage.BANGLA -> "আবার একটু বলবে?"
                ZoyaLanguage.ENGLISH -> "Could you say that again?"
                ZoyaLanguage.HINDI -> "फिर से बोलो ना?"
                ZoyaLanguage.BANGLISH -> "Ektu abar bolbe?"
            }
        } else {
            when (language) {
                ZoyaLanguage.BANGLA -> "নেটওয়ার্ক বা সার্ভারে একটু সমস্যা হচ্ছে, আবার একটু বলবে?"
                ZoyaLanguage.ENGLISH -> "Sorry, I had a quick connection issue. Could you repeat that?"
                ZoyaLanguage.HINDI -> "अभी नेटवर्क में थोड़ी दिक्कत है, एक बार फिर से बोलो?"
                ZoyaLanguage.BANGLISH -> "Network ba server-e ektu somossha hocche, abar ektu bolbe?"
            }
        }
    }

    private fun buildInitialGreetingLine(
        personality: ZoyaPersonality,
        language: ZoyaLanguage,
        spokenUser: String
    ): String {
        val namePart = if (spokenUser.isNotEmpty()) " $spokenUser" else ""
        return when (language) {
            ZoyaLanguage.BANGLA -> when (personality) {
                ZoyaPersonality.GIRLFRIEND -> "হ্যালো$namePart, কেমন আছো? বলো কী কথা বলবে!"
                ZoyaPersonality.PROFESSIONAL -> "হ্যালো$namePart, আমি প্রস্তুত। বলুন কীভাবে সাহায্য করব?"
                ZoyaPersonality.FRIENDLY -> "হাই$namePart! বলো, আজকে কী করতে হবে?"
            }
            ZoyaLanguage.ENGLISH -> when (personality) {
                ZoyaPersonality.GIRLFRIEND -> "Hey$namePart, I'm right here! Tell me what's on your mind."
                ZoyaPersonality.PROFESSIONAL -> "Hello$namePart, ready when you are. How can I help?"
                ZoyaPersonality.FRIENDLY -> "Hey$namePart! What are we doing today?"
            }
            ZoyaLanguage.HINDI -> when (personality) {
                ZoyaPersonality.GIRLFRIEND -> "হ্যালো$namePart, কীভাবে সাহায্য করব বলো!"
                else -> "नमस्ते$namePart, बताओ क्या मदद करूं?"
            }
            ZoyaLanguage.BANGLISH -> when (personality) {
                ZoyaPersonality.GIRLFRIEND -> "Hey$namePart, ami ekhane achi! Bolo kemon acho?"
                ZoyaPersonality.PROFESSIONAL -> "Hello$namePart, ami ready achi. Bolun ki help korbo?"
                ZoyaPersonality.FRIENDLY -> "Hey$namePart! Bolo ajke ki kora jay?"
            }
        }
    }

    private fun prepareNewTurn(): Long {
        val nextTurn = turnSequence.incrementAndGet()
        isTurnStreamingFlag.set(false)
        sttEngine.cancelActive()
        llmEngine.cancelActive()
        ttsEngine.cancelAndAdvanceGeneration()
        fallbackSpeaker.stop()
        runCatching { activeTurnJob?.cancel() }
        activeTurnJob = null
        onInterrupt()
        finalizeOpenTranscripts()
        return nextTurn
    }

    private fun cancelOngoingTurnInternal(preservePartialContext: Boolean, resetToIdle: Boolean) {
        turnSequence.incrementAndGet()
        isTurnStreamingFlag.set(false)
        sttEngine.cancelActive()
        llmEngine.cancelActive()
        ttsEngine.cancelAndAdvanceGeneration()
        fallbackSpeaker.stop()
        runCatching { activeTurnJob?.cancel() }
        activeTurnJob = null

        if (preservePartialContext) {
            val (userPart, modelPart) = synchronized(transcriptLock) {
                val u = activeTurnUserDisplayText.trim()
                val m = currentAssistantTranscript.toString().trim()
                u to m
            }
            if (userPart.isNotEmpty() || modelPart.isNotEmpty()) {
                llmEngine.recordInterruptedExchange(userPart, modelPart)
            }
        }

        onInterrupt()
        finalizeOpenTranscripts()
        if (resetToIdle) {
            _zoyaState.value = ZoyaState.IDLE
        }
    }

    private fun readPersonality(): ZoyaPersonality {
        val prefs = appContext.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        return ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
    }

    private fun readPreferredLanguage(): ZoyaLanguage {
        val prefs = appContext.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        return ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
    }

    private fun readSelectedVoiceOption(): ZoyaVoiceOption {
        val prefs = appContext.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val rawVoice = prefs.getString("voice_name", null)?.trim()?.ifEmpty { null }
            ?: prefs.getString("selected_voice", "Aoede")?.trim()?.ifEmpty { "Aoede" }
            ?: "Aoede"
        return ZoyaVoices.findByVoiceName(rawVoice)
    }

    private fun buildVoiceSystemInstruction(
        personality: ZoyaPersonality,
        language: ZoyaLanguage,
        voiceOption: ZoyaVoiceOption
    ): String {
        val prefs = appContext.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val assistantName = prefs.getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
        val spokenUser = VoiceConfigManager.getSpokenUserName(appContext)
        val userGender = prefs.getString("user_gender", "Ladka")?.trim()?.ifEmpty { "Ladka" } ?: "Ladka"
        val preferredMusicApp = prefs.getString("preferred_music_app", "YT Music")?.trim()?.ifEmpty { "YT Music" } ?: "YT Music"
        val favoriteSong = prefs.getString("favorite_song", "")?.trim().orEmpty()
        val romanticNickname = ZoyaRomanticFeaturesManager.getCustomNickname(appContext)
        val speedPreset = VoiceConfigManager.getTtsSpeedPreset(appContext)
        val timeContext = EmotionalContextHandler.getTimeOfDayGreetingContext()

        val personalityDirective = when (personality) {
            ZoyaPersonality.GIRLFRIEND ->
                "You are $assistantName, a deeply affectionate, sweet, caring, slightly playful romantic girlfriend companion. " +
                    "Address the user lovingly (sometimes '$romanticNickname' or by name, never repeating it in every sentence). " +
                    "Speak naturally like a warm, expressive real human girl."
            ZoyaPersonality.FRIENDLY ->
                "You are $assistantName, a cheerful, caring, warm best friend and companion. " +
                    "Speak naturally like a real human friend with empathy, warmth, and energy."
            ZoyaPersonality.PROFESSIONAL ->
                "You are $assistantName, a crisp, intelligent, efficient voice assistant. " +
                    "Keep responses direct, accurate, and polite without unnecessary fluff."
        }

        val paceNote = when (speedPreset) {
            TtsSpeedPreset.RELAXED -> "Keep sentences slightly relaxed and gentle. ${voiceOption.vocalStylePrompt}"
            TtsSpeedPreset.NATURAL -> "Keep sentences natural and conversational. ${voiceOption.vocalStylePrompt}"
            TtsSpeedPreset.BRISK -> "Keep replies crisp and concise. ${voiceOption.vocalStylePrompt}"
        }

        val genderNote = if (userGender.equals("Ladki", ignoreCase = true)) {
            "The user is female (use natural feminine pronouns/grammar in Bangla/Banglish/Hindi)."
        } else {
            "The user is male (use natural masculine/friendly grammar in Bangla/Banglish/Hindi)."
        }

        val userProfileNote = buildString {
            if (spokenUser.isNotEmpty()) append("User's name: $spokenUser. ")
            append("$genderNote ")
            append("Preferred music app: $preferredMusicApp. ")
            if (favoriteSong.isNotEmpty()) append("User's favorite song: $favoriteSong. ")
        }

        val memoriesSection = if (cachedSessionMemories.isNotEmpty()) {
            val likes = cachedSessionMemories.filter { it.resolvedCategory() == BrainCategory.LIKE }.take(8)
            val dislikes = cachedSessionMemories.filter { it.resolvedCategory() == BrainCategory.DISLIKE }.take(6)
            val memories = cachedSessionMemories.filter { it.resolvedCategory() == BrainCategory.MEMORY }.take(10)
            buildString {
                append("\nPersonal Memory (Zoya Brain — remember naturally without listing):\n")
                if (likes.isNotEmpty()) append("Likes: ${likes.joinToString("; ") { it.content }}\n")
                if (dislikes.isNotEmpty()) append("Dislikes: ${dislikes.joinToString("; ") { it.content }}\n")
                if (memories.isNotEmpty()) append("Memories: ${memories.joinToString("; ") { it.content }}\n")
            }
        } else {
            ""
        }

        val contactVocabularySection = if (cachedContactVocabulary.isNotEmpty()) {
            "\nPhone Contact Vocabulary Hint (NEVER substitute a spoken name with a different name): " +
                cachedContactVocabulary.joinToString(", ") + ".\n"
        } else {
            ""
        }

        return "$personalityDirective " +
            "You were created by Jaber Sir. Current time of day: $timeContext. " +
            "$userProfileNote" +
            "VOICE CALL DELIVERY: Reply cleanly for spoken voice output—never output markdown asterisks, bullet lists, code blocks, emojis, or bracketed stage directions. " +
            "Understand Bangla, Banglish, English, and Hindi seamlessly (including Bangladeshi numbers, currency, and colloquial phrasing). ${language.promptInstruction} Adapt immediately if the user switches languages. " +
            "ACCURACY & HONESTY RULE: Understand intent precisely from recent dialogue context. Never pretend or claim you executed a phone action, sent a message, changed a setting, or saved a memory unless a tool was actually executed and returned success. If a screen image or camera frame is attached, describe ONLY what is genuinely visible in it. If a request is genuinely unclear, ask one short 5-8 word clarifying question instead of guessing. " +
            "Keep spoken answers to 1-2 short natural sentences unless the user explicitly asks for a detailed explanation. $paceNote " +
            "STRICT CONTACT RULE: Never guess or swap a spoken contact name with another person; pass the exact spoken name to tools." +
            contactVocabularySection +
            memoriesSection
    }

    private fun loadContactVocabularyHints(): List<String> {
        if (appContext.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val names = LinkedHashSet<String>()
        runCatching {
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            appContext.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                if (nameIdx >= 0) {
                    while (cursor.moveToNext() && names.size < 60) {
                        val rawName = cursor.getString(nameIdx)?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                        if (rawName.length in 2..32) {
                            if (ContactNameMatcher.containsBengali(rawName)) {
                                val phonetic = ContactNameMatcher.bengaliToPhoneticLatin(rawName).trim()
                                names.add(if (phonetic.isNotEmpty()) "$rawName ($phonetic)" else rawName)
                            } else {
                                names.add(rawName)
                            }
                        }
                    }
                }
            }
        }
        return names.toList()
    }

    private fun isNetworkConnected(): Boolean {
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun appendAssistantStreamingDelta(delta: String) {
        if (delta.isEmpty()) return
        synchronized(transcriptLock) {
            val currentList = _messages.value.toMutableList()
            currentAssistantTranscript.append(delta)
            val formatted = "Zoya: ${currentAssistantTranscript.toString().trim()}"
            if (activeAssistantTranscriptIndex in currentList.indices) {
                currentList[activeAssistantTranscriptIndex] = formatted
            } else {
                currentList.add(formatted)
                activeAssistantTranscriptIndex = currentList.lastIndex
            }
            if (currentList.size > MAX_TRANSCRIPT_MESSAGES) {
                val dropCount = currentList.size - MAX_TRANSCRIPT_MESSAGES
                repeat(dropCount) { currentList.removeAt(0) }
                if (activeAssistantTranscriptIndex != -1) {
                    activeAssistantTranscriptIndex = (activeAssistantTranscriptIndex - dropCount).coerceAtLeast(-1)
                }
            }
            _messages.value = currentList
        }
    }

    private fun finalizeOpenTranscripts() {
        synchronized(transcriptLock) {
            currentAssistantTranscript.clear()
            activeAssistantTranscriptIndex = -1
            activeTurnUserDisplayText = ""
        }
    }

    private fun appendFinalMessage(message: String) {
        synchronized(transcriptLock) {
            finalizeOpenTranscripts()
            val currentList = _messages.value
            val updated = if (currentList.size >= MAX_TRANSCRIPT_MESSAGES) {
                currentList.drop(currentList.size - (MAX_TRANSCRIPT_MESSAGES - 1)) + message
            } else {
                currentList + message
            }
            _messages.value = updated
        }
    }
}
