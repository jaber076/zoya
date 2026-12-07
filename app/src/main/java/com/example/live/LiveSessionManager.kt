package com.example.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.util.Base64
import android.util.Log
import com.example.brain.BrainCategory
import com.example.brain.BrainMemory
import com.example.brain.ZoyaBrainRepository
import com.example.features.ZoyaRomanticFeaturesManager
import com.example.tools.ContactNameMatcher
import com.example.tools.ToolExecutionEngine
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

enum class ZoyaState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

/**
 * Original Zoya Gemini Live (BidiGenerateContent) native-audio WebSocket manager:
 * - Restores personalized Brain memories, EmotionalContextHandler personality & time-of-day tone,
 *   user gender/music preferences, and VoiceConfigManager silence/sensitivity controls.
 * - Fixes voice preference lookup ("voice_name" with fallback to "selected_voice" / "Aoede").
 * - Streams 16 kHz PCM16 audio frames to Gemini Live and outputs 24 kHz PCM16 native audio.
 * - Supports instant barge-in, tool routing via DualModelRouter, and clean reconnect/fallback.
 */
class LiveSessionManager(
    private val context: Context,
    private val toolEngine: ToolExecutionEngine,
    private val onAudioOut: (ByteArray) -> Unit,
    private val onInterrupt: () -> Unit = {},
    private val isAudioPlaybackBusy: () -> Boolean = { false },
    private val onUserSpeechTranscribed: (String) -> Unit = {}
) {
    companion object {
        private const val TAG = "GeminiLiveSession"
        private const val PRIMARY_LIVE_MODEL = "models/gemini-3.8-live"
        private const val SECONDARY_NATIVE_LIVE_MODEL = "models/gemini-2.5-flash-native-audio-preview-09-2025"
        private const val TERTIARY_FLASH_LIVE_MODEL = "models/gemini-3.1-flash-live-preview"
        private const val LEGACY_NON_THINKING_LIVE_MODEL = "models/gemini-2.0-flash-live-001"

        @Volatile
        private var cachedWorkingModelName: String = PRIMARY_LIVE_MODEL

        @Volatile
        private var cachedWorkingVersionPath: String = "v1beta"
    }

    private val _zoyaState = MutableStateFlow(ZoyaState.IDLE)
    val zoyaState: StateFlow<ZoyaState> = _zoyaState.asStateFlow()

    private val _isSessionReady = MutableStateFlow(false)
    val isSessionReady: StateFlow<Boolean> = _isSessionReady.asStateFlow()

    private val _emotionalTone = MutableStateFlow(EmotionalTone.NEUTRAL)
    val emotionalTone: StateFlow<EmotionalTone> = _emotionalTone.asStateFlow()

    private val _messages = MutableStateFlow<List<String>>(emptyList())
    val messages: StateFlow<List<String>> = _messages.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val json = Json { ignoreUnknownKeys = true }
    private val brainRepository = ZoyaBrainRepository(context.applicationContext)

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var destroyed = false

    @Volatile
    private var shouldStayConnected = false

    @Volatile
    private var micStreamingActive = false

    @Volatile
    private var isConnecting = false

    @Volatile
    private var isSetupComplete = false

    @Volatile
    private var hasSentInitialGreeting = false

    @Volatile
    private var isServerTurnStreamingFlag = false

    @Volatile
    private var activeModelName = cachedWorkingModelName

    @Volatile
    private var activeVersionPath = cachedWorkingVersionPath

    @Volatile
    private var reconnectAttemptCount = 0

    @Volatile
    private var cachedSessionMemories: List<BrainMemory> = emptyList()

    @Volatile
    private var cachedContactVocabulary: List<String> = emptyList()

    private var reconnectJob: Job? = null
    private var setupWatchdogJob: Job? = null
    private var connectJob: Job? = null

    // Reusable PCM -> byte conversion buffer
    private val pcmScratchLock = Any()
    private var pcmByteScratch = ByteArray(4096)

    // Real-time live transcript accumulators for both user and assistant
    private val transcriptLock = Any()
    private val currentUserTranscript = StringBuilder()
    private val currentAssistantTranscript = StringBuilder()
    private val pendingTurnUserTranscript = StringBuilder()
    private var activeUserTranscriptIndex: Int = -1
    private var activeAssistantTranscriptIndex: Int = -1

    @Volatile
    private var toolCalledInCurrentTurn = false

    init {
        scope.launch {
            val preloaded = runCatching { brainRepository.getMemoriesOnce() }.getOrNull()
            if (preloaded != null) {
                cachedSessionMemories = preloaded
            }
            val contacts = runCatching { loadContactVocabularyHints() }.getOrNull()
            if (!contacts.isNullOrEmpty()) {
                cachedContactVocabulary = contacts
            }
        }
    }

    fun isServerTurnStreaming(): Boolean = isServerTurnStreamingFlag

    fun isConnectionWarmAndReady(): Boolean = webSocket != null && isSetupComplete

    fun warmUpSession() {
        if (destroyed) return
        shouldStayConnected = true
        ensureWebSocketConnected()
    }

    fun startSession() {
        if (destroyed) return
        shouldStayConnected = true
        micStreamingActive = true
        val ws = webSocket
        if (ws != null && isSetupComplete) {
            if (_zoyaState.value == ZoyaState.IDLE) {
                _zoyaState.value = ZoyaState.LISTENING
            }
            if (!hasSentInitialGreeting) {
                hasSentInitialGreeting = true
                sendInitialShortGreetingTrigger(ws)
            }
            return
        }
        ensureWebSocketConnected()
    }

    fun pauseMicKeepSessionWarm() {
        micStreamingActive = false
        isServerTurnStreamingFlag = false
        finalizeOpenTranscripts()
        _zoyaState.value = ZoyaState.IDLE
    }

    private fun ensureWebSocketConnected() {
        if (destroyed || !shouldStayConnected) return
        if (webSocket != null || isConnecting) return

        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        if (!VoicePreviewPlayer.isValidGeminiKey(apiKey)) {
            Log.e(TAG, "Missing or invalid Gemini API Key")
            if (micStreamingActive) {
                appendFinalMessage("System: Valid Gemini API key required in Settings.")
            }
            _zoyaState.value = ZoyaState.IDLE
            return
        }

        isConnecting = true
        reconnectJob?.cancel()
        connectJob?.cancel()
        connectJob = scope.launch {
            if (cachedSessionMemories.isEmpty()) {
                val loadedMemories = runCatching {
                    withTimeoutOrNull(120L) { brainRepository.getMemoriesOnce() }
                }.getOrNull()
                if (loadedMemories != null) {
                    cachedSessionMemories = loadedMemories
                }
            }
            if (cachedContactVocabulary.isEmpty()) {
                val loadedContacts = runCatching {
                    withTimeoutOrNull(140L) { loadContactVocabularyHints() }
                }.getOrNull()
                if (!loadedContacts.isNullOrEmpty()) {
                    cachedContactVocabulary = loadedContacts
                }
            }
            if (!destroyed && shouldStayConnected && webSocket == null) {
                openWebSocket(
                    apiKey = apiKey,
                    versionPath = activeVersionPath,
                    modelName = activeModelName
                )
            } else {
                isConnecting = false
            }
        }
    }

    fun stopSession() {
        shouldStayConnected = false
        micStreamingActive = false
        isConnecting = false
        isSetupComplete = false
        hasSentInitialGreeting = false
        _isSessionReady.value = false
        isServerTurnStreamingFlag = false
        reconnectAttemptCount = 0
        connectJob?.cancel()
        connectJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        setupWatchdogJob?.cancel()
        setupWatchdogJob = null

        val ws = webSocket
        webSocket = null
        if (ws != null) {
            runCatching { ws.close(1000, "Session stopped by user") }
        }
        finalizeOpenTranscripts()
        _zoyaState.value = ZoyaState.IDLE
    }

    fun restartSessionWithUpdatedSettings() {
        val wasConnected = shouldStayConnected
        val wasMicActive = micStreamingActive
        stopSession()
        if (!destroyed && (wasConnected || wasMicActive)) {
            shouldStayConnected = true
            micStreamingActive = wasMicActive
            ensureWebSocketConnected()
        }
    }

    fun destroy() {
        destroyed = true
        stopSession()
        scope.cancel()
    }

    fun markThinkingIfListening() {
        // Thinking state disabled: keep Zoya in continuous LISTENING until she actually speaks
        if (micStreamingActive && isSetupComplete && _zoyaState.value != ZoyaState.SPEAKING) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun markListeningIfThinking() {
        if (micStreamingActive && isSetupComplete && !isServerTurnStreamingFlag && _zoyaState.value != ZoyaState.SPEAKING) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun interruptCurrentPlayback() {
        isServerTurnStreamingFlag = false
        onInterrupt()
        finalizeOpenTranscripts()
        if (shouldStayConnected && isSetupComplete && micStreamingActive) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun onAudioPlaybackDrained() {
        if (!isServerTurnStreamingFlag && shouldStayConnected && isSetupComplete) {
            if (_zoyaState.value == ZoyaState.SPEAKING) {
                _zoyaState.value = if (micStreamingActive) ZoyaState.LISTENING else ZoyaState.IDLE
            }
        }
    }

    fun sendPcm16Chunk(pcmSamples: ShortArray, length: Int) {
        if (!micStreamingActive || !isSetupComplete || length <= 0) return
        val ws = webSocket ?: return

        val byteLen = length * 2
        val base64Audio = synchronized(pcmScratchLock) {
            if (pcmByteScratch.size < byteLen) {
                pcmByteScratch = ByteArray(byteLen)
            }
            AudioPcmUtils.shortsToLittleEndianBytes(pcmSamples, length, pcmByteScratch, 0)
            Base64.encodeToString(pcmByteScratch, 0, byteLen, Base64.NO_WRAP)
        }

        val payload = StringBuilder(base64Audio.length + 76)
            .append("{\"realtimeInput\":{\"mediaChunks\":[{\"mimeType\":\"audio/pcm;rate=16000\",\"data\":\"")
            .append(base64Audio)
            .append("\"}]}}")
            .toString()
        ws.send(payload)
    }

    fun sendVideoFrame(jpegBytes: ByteArray) {
        val ws = webSocket ?: return
        if (!isSetupComplete || jpegBytes.isEmpty()) return
        val base64Jpeg = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        ws.send(
            "{\"realtimeInput\":{\"mediaChunks\":[{\"mimeType\":\"image/jpeg\",\"data\":\"$base64Jpeg\"}]}}"
        )
    }

    fun sendTextMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || destroyed) return
        val ws = webSocket
        if (ws == null || !isSetupComplete) {
            startSession()
            return
        }

        val isInternalSystemPrompt = clean.startsWith("[System Notification]:") ||
            clean.startsWith("[System Alert]:") ||
            clean.startsWith("[Background Auto-Reply Report]:")

        val payloadText = if (isInternalSystemPrompt) {
            clean
        } else {
            finalizeOpenTranscripts()
            appendFinalMessage("You: $clean")
            val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
            val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
            val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
            val detectedTone = EmotionalContextHandler.detectTone(clean)
            if (detectedTone != EmotionalTone.NEUTRAL) {
                _emotionalTone.value = detectedTone
            }
            EmotionalContextHandler.enrichTextTurnWithEmotionalContext(
                userText = clean,
                detectedTone = detectedTone,
                personality = personality,
                language = language
            )
        }

        onInterrupt()
        if (_zoyaState.value != ZoyaState.SPEAKING) {
            _zoyaState.value = ZoyaState.LISTENING
        }

        val clientContentMsg = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", payloadText) })
                            }
                        }
                    )
                }
                put("turnComplete", true)
            }
        }
        ws.send(clientContentMsg.toString())
    }

    private fun openWebSocket(
        apiKey: String,
        versionPath: String,
        modelName: String
    ) {
        if (destroyed || !shouldStayConnected) {
            isConnecting = false
            return
        }

        activeVersionPath = versionPath
        activeModelName = modelName
        val request = AudioPcmUtils.buildGeminiBidiWebSocketRequest(versionPath, apiKey)

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (destroyed || !shouldStayConnected || this@LiveSessionManager.webSocket !== webSocket) {
                    runCatching { webSocket.close(1000, "Stale") }
                    return
                }
                Log.i(TAG, "Gemini Live WebSocket opened ($versionPath / $modelName)")
                isConnecting = false
                isSetupComplete = false
                _isSessionReady.value = false
                isServerTurnStreamingFlag = false
                sendSetupConfiguration(webSocket, modelName)
                armSetupWatchdog(webSocket, apiKey, versionPath, modelName)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return
                handleServerMessage(webSocket, text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return
                handleServerMessage(webSocket, bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (this@LiveSessionManager.webSocket === webSocket) {
                    runCatching { webSocket.close(code, reason) }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return
                this@LiveSessionManager.webSocket = null
                setupWatchdogJob?.cancel()
                isConnecting = false
                val hadCompletedSetup = isSetupComplete
                isSetupComplete = false
                _isSessionReady.value = false
                isServerTurnStreamingFlag = false
                finalizeOpenTranscripts()

                if (!shouldStayConnected) {
                    _zoyaState.value = ZoyaState.IDLE
                    return
                }

                if (!hadCompletedSetup && tryNextSetupFallback(apiKey, versionPath, modelName)) {
                    return
                }

                scheduleAutoReconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return
                this@LiveSessionManager.webSocket = null
                setupWatchdogJob?.cancel()
                isConnecting = false
                val hadCompletedSetup = isSetupComplete
                isSetupComplete = false
                _isSessionReady.value = false
                isServerTurnStreamingFlag = false
                finalizeOpenTranscripts()

                Log.w(TAG, "WebSocket failure ($versionPath/$modelName, HTTP ${response?.code}): ${t.message}")

                if (!shouldStayConnected) {
                    _zoyaState.value = ZoyaState.IDLE
                    return
                }

                if (!hadCompletedSetup && tryNextSetupFallback(apiKey, versionPath, modelName)) {
                    return
                }

                scheduleAutoReconnect()
            }
        })
    }

    private fun tryNextSetupFallback(
        apiKey: String,
        failedVersion: String,
        failedModel: String
    ): Boolean {
        if (!shouldStayConnected || destroyed) return false
        val candidates = listOf(
            "v1beta" to PRIMARY_LIVE_MODEL,
            "v1alpha" to PRIMARY_LIVE_MODEL,
            "v1beta" to SECONDARY_NATIVE_LIVE_MODEL,
            "v1alpha" to SECONDARY_NATIVE_LIVE_MODEL,
            "v1beta" to TERTIARY_FLASH_LIVE_MODEL,
            "v1alpha" to TERTIARY_FLASH_LIVE_MODEL,
            "v1beta" to LEGACY_NON_THINKING_LIVE_MODEL
        )
        val currentIdx = candidates.indexOfFirst { it.first == failedVersion && it.second == failedModel }
        val nextIdx = currentIdx + 1
        return if (currentIdx >= 0 && nextIdx in candidates.indices) {
            val (nextVer, nextModel) = candidates[nextIdx]
            isConnecting = true
            openWebSocket(apiKey, nextVer, nextModel)
            true
        } else if (failedModel != PRIMARY_LIVE_MODEL && cachedWorkingModelName != PRIMARY_LIVE_MODEL) {
            cachedWorkingModelName = PRIMARY_LIVE_MODEL
            cachedWorkingVersionPath = "v1beta"
            isConnecting = true
            openWebSocket(apiKey, "v1beta", PRIMARY_LIVE_MODEL)
            true
        } else {
            activeModelName = cachedWorkingModelName
            activeVersionPath = cachedWorkingVersionPath
            false
        }
    }

    private fun armSetupWatchdog(
        expectedSocket: WebSocket,
        apiKey: String,
        versionPath: String,
        modelName: String
    ) {
        setupWatchdogJob?.cancel()
        setupWatchdogJob = scope.launch {
            delay(2400L)
            if (!destroyed && shouldStayConnected && !isSetupComplete && webSocket === expectedSocket) {
                Log.w(TAG, "Setup timeout on $versionPath/$modelName — advancing fallback")
                webSocket = null
                runCatching { expectedSocket.cancel() }
                if (!tryNextSetupFallback(apiKey, versionPath, modelName)) {
                    scheduleAutoReconnect()
                }
            }
        }
    }

    private fun scheduleAutoReconnect() {
        if (destroyed || !shouldStayConnected) return
        reconnectJob?.cancel()
        val attempt = reconnectAttemptCount.coerceAtMost(5)
        reconnectAttemptCount++
        val delayMs = when (attempt) {
            0 -> 250L
            1 -> 650L
            2 -> 1400L
            else -> 2800L
        }
        // Keep LISTENING active visually on rapid 1st-attempt recovery so voice conversations feel seamless
        if (attempt >= 1 || !micStreamingActive) {
            _zoyaState.value = ZoyaState.IDLE
        }
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!destroyed && shouldStayConnected && webSocket == null && !isConnecting) {
                ensureWebSocketConnected()
            }
        }
    }

    private fun sendSetupConfiguration(ws: WebSocket, modelName: String) {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val rawVoice = prefs.getString("voice_name", null)?.trim()?.ifEmpty { null }
            ?: prefs.getString("selected_voice", "Aoede")?.trim()?.ifEmpty { "Aoede" }
            ?: "Aoede"
        val voiceOption = ZoyaVoices.findByVoiceName(rawVoice)
        val selectedVoice = voiceOption.voiceName
        // gemini-3.8-live is natively zero-thinking; attach thinkingBudget=0 for 2.5/3.1 preview models
        val supportsGenerationThinkingConfig = !modelName.contains("2.0") &&
            !modelName.contains("3.8-live") && (
            modelName.contains("2.5") ||
                modelName.contains("3.1") ||
                modelName.contains("native-audio") ||
                modelName.contains("live-preview")
            )

        val fullSystemPrompt = buildOriginalLiveSystemInstruction(personality, language, voiceOption)

        val setupJson = buildJsonObject {
            putJsonObject("setup") {
                put("model", modelName)
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") {
                        add("AUDIO")
                    }
                    put("temperature", 0.78)
                    if (supportsGenerationThinkingConfig) {
                        putJsonObject("thinkingConfig") {
                            put("thinkingBudget", 0)
                            put("includeThoughts", false)
                        }
                    }
                    putJsonObject("speechConfig") {
                        putJsonObject("voiceConfig") {
                            putJsonObject("prebuiltVoiceConfig") {
                                put("voiceName", selectedVoice)
                            }
                        }
                    }
                }
                val patienceMode = VoiceConfigManager.getListeningPatience(context)
                val silenceWindowMs = VoiceConfigManager.getSilenceWindowMs(context, personality)
                val endSensitivity = if (patienceMode == ListeningPatienceMode.FULL_CONTEXT) {
                    "END_SENSITIVITY_LOW"
                } else {
                    "END_SENSITIVITY_HIGH"
                }
                putJsonObject("realtimeInputConfig") {
                    putJsonObject("automaticActivityDetection") {
                        put("disabled", false)
                        put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                        put("endOfSpeechSensitivity", endSensitivity)
                        put("prefixPaddingMs", 100)
                        put("silenceDurationMs", silenceWindowMs)
                    }
                }
                putJsonObject("inputAudioTranscription") {}
                putJsonObject("outputAudioTranscription") {}
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", fullSystemPrompt) })
                    }
                }
                putJsonArray("tools") {
                    add(DualModelRouter.talkRouterToolsJson)
                }
            }
        }

        ws.send(setupJson.toString())
    }

    private fun buildOriginalLiveSystemInstruction(
        personality: ZoyaPersonality,
        language: ZoyaLanguage,
        voiceOption: ZoyaVoiceOption = ZoyaVoices.all.first()
    ): String {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val assistantName = prefs.getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
        val spokenUser = VoiceConfigManager.getSpokenUserName(context)
        val userGender = prefs.getString("user_gender", "Ladka")?.trim()?.ifEmpty { "Ladka" } ?: "Ladka"
        val preferredMusicApp = prefs.getString("preferred_music_app", "YT Music")?.trim()?.ifEmpty { "YT Music" } ?: "YT Music"
        val favoriteSong = prefs.getString("favorite_song", "")?.trim().orEmpty()
        val romanticNickname = ZoyaRomanticFeaturesManager.getCustomNickname(context)
        val speedPreset = VoiceConfigManager.getTtsSpeedPreset(context)
        val timeContext = EmotionalContextHandler.getTimeOfDayGreetingContext()

        val personalityDirective = when (personality) {
            ZoyaPersonality.GIRLFRIEND ->
                "You are $assistantName, a deeply affectionate, sweet, caring, slightly playful romantic girlfriend companion. " +
                    "Address the user lovingly (sometimes '$romanticNickname' or by name, but don't repeat it in every sentence). " +
                    "Speak gently like an expressive real human girl."
            ZoyaPersonality.FRIENDLY ->
                "You are $assistantName, a cheerful, caring, warm best friend and companion. " +
                    "Speak naturally like a real human friend with empathy, warmth, and energy."
            ZoyaPersonality.PROFESSIONAL ->
                "You are $assistantName, a crisp, intelligent, efficient voice assistant. " +
                    "Keep responses direct, accurate, and polite without unnecessary fluff."
        }

        val paceNote = when (speedPreset) {
            TtsSpeedPreset.RELAXED -> "Speak at a slightly relaxed, gentle pace. ${voiceOption.vocalStylePrompt}"
            TtsSpeedPreset.NATURAL -> "Speak at a natural human conversational pace. ${voiceOption.vocalStylePrompt}"
            TtsSpeedPreset.BRISK -> "Speak briskly and concisely. ${voiceOption.vocalStylePrompt}"
        }

        val genderNote = if (userGender.equals("Ladki", ignoreCase = true)) {
            "The user is female (use natural feminine pronouns/grammar in Bangla/Banglish/Hindi)."
        } else {
            "The user is male (use natural masculine/friendly grammar in Bangla/Banglish/Hindi)."
        }

        val userProfileNote = buildString {
            if (spokenUser.isNotEmpty()) {
                append("User's name: $spokenUser. ")
            }
            append("$genderNote ")
            append("Preferred music app: $preferredMusicApp. ")
            if (favoriteSong.isNotEmpty()) {
                append("User's favorite song: $favoriteSong. ")
            }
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
            "\nPhone Contact Vocabulary Hint (use to accurately recognize spoken contact names that exist on this phone; NEVER substitute one name for a different spoken name): " +
                cachedContactVocabulary.joinToString(", ") + ".\n"
        } else {
            ""
        }

        val banglaPhoneticHint = "\nSPEECH LISTENING ACCURACY GUIDE (Bangla / Banglish / English / Hindi):\n" +
            "- Listen carefully to Bangladeshi & Indian Bangla colloquial pronunciation and soft consonants (e.g., 'chole jao'/'sole jao' = চলে যাও, 'ghumao'/'gomaw' = ঘুমাও, 'kholo'/'khulo'/'kola' = খোলো, 'bondho koro'/'bandho koro' = বন্ধ করো, 'pathao'/'pataw' = পাঠাও, 'msg'/'smg'/'message' = মেসেজ, 'sarj'/'search' = সার্চ).\n" +
            "- Reconstruct slightly soft or fast-spoken Bangla/Banglish words from full sentence context before responding so you always understand the user's exact intent on the first try.\n"

        return "$personalityDirective " +
            "You were created by Jaber Sir. Current time of day: $timeContext. " +
            "$userProfileNote" +
            "VOICE CALL BOND: Talk like a real human on an intimate, natural 1-on-1 voice call—with a super cute, sweet, smiling, expressive voice cadence (never flat, stiff, or robotic). " +
            "Never speak bracketed labels, stage directions, or markdown aloud. " +
            "The user speaks Bangla and English. Understand both. Always reply in the exact language and vibe the user spoke. " +
            "${language.promptInstruction} Also seamlessly adapt if the user switches between Bangla, Banglish, English, or Hindi. " +
            "Reply immediately without overthinking. Keep answers to 1-2 short natural sentences unless the user asks for details. $paceNote " +
            "Before a slow tool runs, say a short filler like 'ek second', then call `openApp`, `closeApp`, `goToSleepMode`, `openZoyaWebsite`, or `delegatePhoneTask` immediately and confirm briefly after it runs. " +
            "STRICT CONTACT RULE: Never guess, invent, or swap a spoken contact name (like Arohi) with another person from history or notifications. Always pass the exact spoken name; if the tool says the name was not found ('Ami ... paini'), tell the user clearly 'Ami ei name paini'." +
            banglaPhoneticHint +
            contactVocabularySection +
            memoriesSection
    }

    private fun loadContactVocabularyHints(): List<String> {
        val appCtx = context.applicationContext
        if (appCtx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val names = LinkedHashSet<String>()
        runCatching {
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            appCtx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                if (nameIdx >= 0) {
                    while (cursor.moveToNext() && names.size < 45) {
                        val rawName = cursor.getString(nameIdx)?.trim().orEmpty()
                        if (rawName.length in 2..32) {
                            if (ContactNameMatcher.containsBengali(rawName)) {
                                val phonetic = ContactNameMatcher.bengaliToPhoneticLatin(rawName).trim()
                                if (phonetic.isNotEmpty()) {
                                    names.add("$rawName ($phonetic)")
                                } else {
                                    names.add(rawName)
                                }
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

    private fun sendInitialShortGreetingTrigger(ws: WebSocket) {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val spokenUser = VoiceConfigManager.getSpokenUserName(context)
        val userRef = if (spokenUser.isNotEmpty()) " $spokenUser" else ""
        val triggerPrompt = "[System Notification]: You just woke up and started listening in ${language.label} (${personality.label} mode). Give a super short, warm, natural 4-6 word greeting to$userRef right now."

        val msg = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", triggerPrompt) })
                            }
                        }
                    )
                }
                put("turnComplete", true)
            }
        }
        ws.send(msg.toString())
    }

    private fun handleServerMessage(sourceWs: WebSocket, rawJson: String) {
        if (destroyed || this.webSocket !== sourceWs) return
        try {
            val root = json.parseToJsonElement(rawJson).jsonObject

            if (root.containsKey("setupComplete")) {
                setupWatchdogJob?.cancel()
                isSetupComplete = true
                _isSessionReady.value = true
                reconnectAttemptCount = 0
                cachedWorkingModelName = activeModelName
                cachedWorkingVersionPath = activeVersionPath
                _zoyaState.value = if (micStreamingActive) ZoyaState.LISTENING else ZoyaState.IDLE
                Log.i(TAG, "Gemini Live setupComplete ($activeVersionPath/$activeModelName, micActive=$micStreamingActive)")
                if (micStreamingActive && !hasSentInitialGreeting) {
                    hasSentInitialGreeting = true
                    sendInitialShortGreetingTrigger(sourceWs)
                }
                return
            }

            if (root.containsKey("goAway")) {
                Log.i(TAG, "Received goAway from Gemini Live server — cycling connection")
                sourceWs.close(1000, "GoAway reconnect")
                return
            }

            root["serverContent"]?.jsonObject?.let { serverContent ->
                val interrupted = serverContent["interrupted"]?.jsonPrimitive?.booleanOrNull == true
                if (interrupted) {
                    isServerTurnStreamingFlag = false
                    synchronized(transcriptLock) {
                        pendingTurnUserTranscript.setLength(0)
                    }
                    toolCalledInCurrentTurn = false
                    onInterrupt()
                    finalizeOpenTranscripts()
                    _zoyaState.value = if (micStreamingActive) ZoyaState.LISTENING else ZoyaState.IDLE
                    return
                }

                // Real-time interim STT preview as the user speaks (Gemini 3.8 Live)
                serverContent["interimInputTranscription"]?.jsonObject?.let { interimTrans ->
                    val partial = interimTrans["text"]?.jsonPrimitive?.content.orEmpty()
                    if (partial.isNotEmpty()) {
                        updateStreamingInterimUserTranscript(partial)
                    }
                }

                serverContent["inputTranscription"]?.jsonObject?.let { inputTrans ->
                    val chunk = inputTrans["text"]?.jsonPrimitive?.content.orEmpty()
                    if (chunk.isNotEmpty()) {
                        synchronized(transcriptLock) {
                            pendingTurnUserTranscript.append(chunk)
                        }
                        onUserSpeechTranscribed(chunk)
                        appendStreamingTranscript(isUser = true, delta = chunk)
                        val tone = EmotionalContextHandler.detectTone(chunk)
                        if (tone != EmotionalTone.NEUTRAL) {
                            _emotionalTone.value = tone
                        }
                    }
                }

                serverContent["outputTranscription"]?.jsonObject?.let { outputTrans ->
                    val chunk = outputTrans["text"]?.jsonPrimitive?.content.orEmpty()
                    if (chunk.isNotEmpty()) {
                        appendStreamingTranscript(isUser = false, delta = chunk)
                    }
                }

                serverContent["modelTurn"]?.jsonObject?.get("parts")?.jsonArray?.forEach { partEl ->
                    val part = partEl.jsonObject
                    val isThought = part["thought"]?.jsonPrimitive?.booleanOrNull == true
                    if (!isThought) {
                        part["inlineData"]?.jsonObject?.let { inlineData ->
                            val mimeType = inlineData["mimeType"]?.jsonPrimitive?.content.orEmpty()
                            val b64Data = inlineData["data"]?.jsonPrimitive?.content.orEmpty()
                            if (mimeType.startsWith("audio/pcm") && b64Data.isNotEmpty()) {
                                val pcmBytes = Base64.decode(b64Data, Base64.NO_WRAP)
                                if (pcmBytes.isNotEmpty()) {
                                    isServerTurnStreamingFlag = true
                                    if (_zoyaState.value != ZoyaState.SPEAKING) {
                                        _zoyaState.value = ZoyaState.SPEAKING
                                    }
                                    onAudioOut(pcmBytes)
                                }
                            }
                        }
                    }
                }

                val turnComplete = serverContent["turnComplete"]?.jsonPrimitive?.booleanOrNull == true
                if (turnComplete) {
                    isServerTurnStreamingFlag = false
                    val unexecutedSpokenCommand = synchronized(transcriptLock) {
                        val text = pendingTurnUserTranscript.toString().trim()
                        pendingTurnUserTranscript.setLength(0)
                        text
                    }
                    val hadToolCall = toolCalledInCurrentTurn
                    toolCalledInCurrentTurn = false
                    finalizeOpenTranscripts()
                    if (!hadToolCall && unexecutedSpokenCommand.length >= 3 && DualModelRouter.isLikelyDeviceTask(unexecutedSpokenCommand)) {
                        scope.launch {
                            runCatching {
                                DualModelRouter.tryFastExecuteDeviceCommand(
                                    rawCommand = unexecutedSpokenCommand,
                                    toolEngine = toolEngine
                                )
                            }
                        }
                    }
                    if (!isAudioPlaybackBusy()) {
                        _zoyaState.value = if (micStreamingActive) ZoyaState.LISTENING else ZoyaState.IDLE
                    }
                }
            }

            root["toolCall"]?.jsonObject?.let { toolCallObj ->
                val functionCalls = toolCallObj["functionCalls"]?.jsonArray ?: return@let
                if (functionCalls.isNotEmpty()) {
                    toolCalledInCurrentTurn = true
                    synchronized(transcriptLock) {
                        pendingTurnUserTranscript.setLength(0)
                    }
                    handleToolCalls(sourceWs, functionCalls.map { it.jsonObject })
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error handling Gemini Live message: ${e.message}")
        }
    }

    private fun handleToolCalls(sourceWs: WebSocket, functionCalls: List<JsonObject>) {
        scope.launch {
            val responses = mutableListOf<JsonObject>()
            for (fc in functionCalls) {
                val callId = fc["id"]?.jsonPrimitive?.content.orEmpty()
                val fnName = fc["name"]?.jsonPrimitive?.content ?: continue
                val fnArgs = fc["args"]?.jsonObject ?: buildJsonObject {}

                val rawResultText = if (fnName == "delegatePhoneTask") {
                    val taskCommand = fnArgs["taskCommand"]?.jsonPrimitive?.content.orEmpty()
                    val apiKey = VoicePreviewPlayer.resolveApiKey(context)
                    runCatching {
                        DualModelRouter.executeActionTask(
                            context = context,
                            apiKey = apiKey,
                            taskCommand = taskCommand,
                            toolEngine = toolEngine,
                            recentContext = _messages.value.takeLast(4)
                        )
                    }.getOrElse { "Task error: ${it.message}" }
                } else {
                    runCatching {
                        toolEngine.execute(fnName, fnArgs)
                    }.getOrElse { "Error executing $fnName: ${it.message}" }
                }
                // Keep tool/function responses small and fast (single line, max 180 chars)
                val compactResult = rawResultText
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(180)

                responses.add(
                    buildJsonObject {
                        if (callId.isNotEmpty()) {
                            put("id", callId)
                        }
                        put("name", fnName)
                        putJsonObject("response") {
                            put("result", compactResult)
                        }
                    }
                )
            }

            if (!destroyed && webSocket === sourceWs && responses.isNotEmpty()) {
                val toolResponsePayload = buildJsonObject {
                    putJsonObject("toolResponse") {
                        putJsonArray("functionResponses") {
                            responses.forEach { add(it) }
                        }
                    }
                }
                sourceWs.send(toolResponsePayload.toString())
            }
        }
    }

    private var hasReceivedFinalInputChunkForTurn = false

    private fun updateStreamingInterimUserTranscript(partialText: String) {
        val cleaned = partialText.trim()
        if (cleaned.isEmpty()) return
        synchronized(transcriptLock) {
            if (hasReceivedFinalInputChunkForTurn) return
            val currentList = _messages.value.toMutableList()
            if (activeAssistantTranscriptIndex != -1) {
                currentAssistantTranscript.clear()
                activeAssistantTranscriptIndex = -1
            }
            val formatted = "You: $cleaned"
            if (activeUserTranscriptIndex in currentList.indices) {
                currentList[activeUserTranscriptIndex] = formatted
            } else {
                currentList.add(formatted)
                activeUserTranscriptIndex = currentList.lastIndex
                if (currentList.size > 80) {
                    val dropCount = currentList.size - 80
                    repeat(dropCount) { currentList.removeAt(0) }
                    activeUserTranscriptIndex = (activeUserTranscriptIndex - dropCount).coerceAtLeast(-1)
                }
            }
            _messages.value = currentList
        }
    }

    private fun appendStreamingTranscript(isUser: Boolean, delta: String) {
        synchronized(transcriptLock) {
            val currentList = _messages.value.toMutableList()
            if (isUser) {
                hasReceivedFinalInputChunkForTurn = true
                if (activeAssistantTranscriptIndex != -1) {
                    currentAssistantTranscript.clear()
                    activeAssistantTranscriptIndex = -1
                }
                currentUserTranscript.append(delta)
                val formatted = "You: ${currentUserTranscript.toString().trim()}"
                if (activeUserTranscriptIndex in currentList.indices) {
                    currentList[activeUserTranscriptIndex] = formatted
                } else {
                    currentList.add(formatted)
                    activeUserTranscriptIndex = currentList.lastIndex
                }
            } else {
                hasReceivedFinalInputChunkForTurn = false
                if (activeUserTranscriptIndex != -1) {
                    currentUserTranscript.clear()
                    activeUserTranscriptIndex = -1
                }
                currentAssistantTranscript.append(delta)
                val formatted = "Zoya: ${currentAssistantTranscript.toString().trim()}"
                if (activeAssistantTranscriptIndex in currentList.indices) {
                    currentList[activeAssistantTranscriptIndex] = formatted
                } else {
                    currentList.add(formatted)
                    activeAssistantTranscriptIndex = currentList.lastIndex
                }
            }
            if (currentList.size > 80) {
                val dropCount = currentList.size - 80
                repeat(dropCount) { currentList.removeAt(0) }
                if (activeUserTranscriptIndex != -1) {
                    activeUserTranscriptIndex = (activeUserTranscriptIndex - dropCount).coerceAtLeast(-1)
                }
                if (activeAssistantTranscriptIndex != -1) {
                    activeAssistantTranscriptIndex = (activeAssistantTranscriptIndex - dropCount).coerceAtLeast(-1)
                }
            }
            _messages.value = currentList
        }
    }

    private fun finalizeOpenTranscripts() {
        synchronized(transcriptLock) {
            hasReceivedFinalInputChunkForTurn = false
            currentUserTranscript.clear()
            currentAssistantTranscript.clear()
            activeUserTranscriptIndex = -1
            activeAssistantTranscriptIndex = -1
        }
    }

    private fun appendFinalMessage(message: String) {
        synchronized(transcriptLock) {
            finalizeOpenTranscripts()
            val currentList = _messages.value
            val updated = if (currentList.size >= 80) {
                currentList.drop(currentList.size - 79) + message
            } else {
                currentList + message
            }
            _messages.value = updated
        }
    }
}
