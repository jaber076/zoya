package com.example.live

import android.content.Context
import android.util.Base64
import android.util.Log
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
 * Ultra-low-latency Gemini Live API (BidiGenerateContent) native-audio WebSocket manager.
 *
 * - Warms up and keeps one persistent WebSocket session open across turns; reconnects only if dropped.
 * - Streams 16 kHz, 16-bit mono PCM microphone chunks (20 ms) directly to Gemini Live with zero batching.
 * - Receives 24 kHz, 16-bit mono PCM audio chunks and forwards them immediately to [onAudioOut].
 * - Configures server-side VAD with sensitive start-of-speech (`START_SENSITIVITY_HIGH`) and
 *   short end-of-speech silence (`silenceDurationMs = 350`, within 300-500 ms).
 * - Disables model thinking (`thinkingBudget = 0`) and uses a short system instruction asking for brief replies.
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
        private const val PRIMARY_LIVE_MODEL = "models/gemini-2.5-flash-native-audio-preview-09-2025"
        private const val FALLBACK_LIVE_MODEL = "models/gemini-2.0-flash-live-001"
        const val VAD_SILENCE_DURATION_MS = 350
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

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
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
    private var isServerTurnStreamingFlag = false

    @Volatile
    private var activeModelName = PRIMARY_LIVE_MODEL

    @Volatile
    private var activeVersionPath = "v1beta"

    @Volatile
    private var reconnectAttemptCount = 0

    private var reconnectJob: Job? = null
    private var setupWatchdogJob: Job? = null

    // Reusable PCM -> byte conversion buffer for 20-40ms chunks (zero per-frame heap allocation)
    private val pcmScratchLock = Any()
    private var pcmByteScratch = ByteArray(2048)

    // Real-time live transcript accumulators for both user and assistant
    private val transcriptLock = Any()
    private val currentUserTranscript = StringBuilder()
    private val currentAssistantTranscript = StringBuilder()
    private var activeUserTranscriptIndex: Int = -1
    private var activeAssistantTranscriptIndex: Int = -1

    fun isServerTurnStreaming(): Boolean = isServerTurnStreamingFlag

    fun isConnectionWarmAndReady(): Boolean = webSocket != null && isSetupComplete

    /**
     * Warms up the Gemini Live WebSocket connection in the background without activating mic state,
     * so the session handshake is already complete before the user speaks.
     */
    fun warmUpSession() {
        if (destroyed) return
        shouldStayConnected = true
        ensureWebSocketConnected()
    }

    /**
     * Starts or resumes active voice interaction over the persistent Live API session.
     * If the session is already warmed up, transitions to [ZoyaState.LISTENING] in 0 ms.
     */
    fun startSession() {
        if (destroyed) return
        shouldStayConnected = true
        micStreamingActive = true
        if (webSocket != null && isSetupComplete) {
            if (_zoyaState.value == ZoyaState.IDLE) {
                _zoyaState.value = ZoyaState.LISTENING
            }
            return
        }
        ensureWebSocketConnected()
    }

    /**
     * Pauses microphone streaming while keeping the underlying Live API WebSocket open and warm
     * between turns/pauses so the next interaction has zero connection latency.
     */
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
        openWebSocket(
            apiKey = apiKey,
            versionPath = activeVersionPath,
            modelName = activeModelName
        )
    }

    fun stopSession() {
        shouldStayConnected = false
        micStreamingActive = false
        isConnecting = false
        isSetupComplete = false
        _isSessionReady.value = false
        isServerTurnStreamingFlag = false
        reconnectAttemptCount = 0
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
        if (!destroyed && wasConnected) {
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
        if (micStreamingActive && isSetupComplete && _zoyaState.value == ZoyaState.LISTENING) {
            _zoyaState.value = ZoyaState.THINKING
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

    /**
     * Streams a 20-40ms 16kHz 16-bit mono PCM chunk directly to Gemini Live over the open WebSocket
     * with zero buffering/batching and zero JsonObject allocation overhead.
     */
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

        ws.send(
            "{\"realtimeInput\":{\"mediaChunks\":[{\"mimeType\":\"audio/pcm;rate=16000\",\"data\":\"$base64Audio\"}]}}"
        )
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
            clean.startsWith("[Background Auto-Reply Report]:")
        if (!isInternalSystemPrompt) {
            finalizeOpenTranscripts()
            appendFinalMessage("You: $clean")
        }

        onInterrupt()
        _zoyaState.value = ZoyaState.THINKING

        val clientContentMsg = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", clean) })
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
        return when {
            failedModel == PRIMARY_LIVE_MODEL && failedVersion == "v1beta" -> {
                isConnecting = true
                openWebSocket(apiKey, "v1alpha", PRIMARY_LIVE_MODEL)
                true
            }
            failedModel == PRIMARY_LIVE_MODEL && failedVersion == "v1alpha" -> {
                isConnecting = true
                openWebSocket(apiKey, "v1beta", FALLBACK_LIVE_MODEL)
                true
            }
            failedModel == FALLBACK_LIVE_MODEL && failedVersion == "v1beta" -> {
                isConnecting = true
                openWebSocket(apiKey, "v1alpha", FALLBACK_LIVE_MODEL)
                true
            }
            else -> {
                activeModelName = PRIMARY_LIVE_MODEL
                activeVersionPath = "v1beta"
                false
            }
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
            delay(3200L)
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
            0 -> 300L
            1 -> 700L
            2 -> 1500L
            else -> 2800L
        }
        _zoyaState.value = ZoyaState.IDLE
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
        val selectedVoice = prefs.getString("selected_voice", "Aoede")?.trim()?.ifEmpty { "Aoede" } ?: "Aoede"
        val isNativeAudio25 = modelName.contains("2.5")

        val shortSystemPrompt = buildConciseLiveSystemInstruction(personality, language)

        val setupJson = buildJsonObject {
            putJsonObject("setup") {
                put("model", modelName)
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") {
                        add("AUDIO")
                    }
                    put("temperature", 0.6)
                    if (isNativeAudio25) {
                        putJsonObject("thinkingConfig") {
                            put("thinkingBudget", 0)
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
                putJsonObject("realtimeInputConfig") {
                    putJsonObject("automaticActivityDetection") {
                        put("disabled", false)
                        put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                        put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                        put("prefixPaddingMs", 80)
                        put("silenceDurationMs", VAD_SILENCE_DURATION_MS)
                    }
                }
                putJsonObject("inputAudioTranscription") {}
                putJsonObject("outputAudioTranscription") {}
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", shortSystemPrompt) })
                    }
                }
                putJsonArray("tools") {
                    add(DualModelRouter.talkRouterToolsJson)
                }
            }
        }

        ws.send(setupJson.toString())
    }

    private fun buildConciseLiveSystemInstruction(
        personality: ZoyaPersonality,
        language: ZoyaLanguage
    ): String {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val assistantName = prefs.getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
        val role = when (personality) {
            ZoyaPersonality.GIRLFRIEND -> "warm, affectionate girlfriend companion"
            ZoyaPersonality.FRIENDLY -> "cheerful, caring best friend"
            ZoyaPersonality.PROFESSIONAL -> "crisp, direct voice assistant"
        }
        return "You are $assistantName, a $role created by Jaber Sir. " +
            "Reply in the same language the user speaks (Bangla, English, or Hindi; default ${language.label}). " +
            "Keep replies very brief and conversational (1 short sentence) for instant response. " +
            "Use openApp, closeApp, or delegatePhoneTask for device actions."
    }

    private fun handleServerMessage(sourceWs: WebSocket, rawJson: String) {
        if (destroyed || this.webSocket !== sourceWs) return
        try {
            val root = json.parseToJsonElement(rawJson).jsonObject

            // 1. Setup handshake complete
            if (root.containsKey("setupComplete")) {
                setupWatchdogJob?.cancel()
                isSetupComplete = true
                _isSessionReady.value = true
                reconnectAttemptCount = 0
                _zoyaState.value = if (micStreamingActive) ZoyaState.LISTENING else ZoyaState.IDLE
                Log.i(TAG, "Gemini Live setupComplete — session warm and ready (micActive=$micStreamingActive)")
                return
            }

            // 2. Server GoAway notice — reconnect smoothly before deadline
            if (root.containsKey("goAway")) {
                Log.i(TAG, "Received goAway from Gemini Live server — cycling connection")
                sourceWs.close(1000, "GoAway reconnect")
                return
            }

            // 3. Server Content (Native Audio chunks, Barge-In interruption, Live Transcriptions)
            root["serverContent"]?.jsonObject?.let { serverContent ->
                val interrupted = serverContent["interrupted"]?.jsonPrimitive?.booleanOrNull == true
                if (interrupted) {
                    isServerTurnStreamingFlag = false
                    onInterrupt()
                    finalizeOpenTranscripts()
                    _zoyaState.value = if (micStreamingActive) ZoyaState.LISTENING else ZoyaState.IDLE
                    return
                }

                // Live user speech transcript (inputTranscription)
                serverContent["inputTranscription"]?.jsonObject?.let { inputTrans ->
                    val chunk = inputTrans["text"]?.jsonPrimitive?.content.orEmpty()
                    if (chunk.isNotEmpty()) {
                        onUserSpeechTranscribed(chunk)
                        appendStreamingTranscript(isUser = true, delta = chunk)
                        val tone = EmotionalContextHandler.detectTone(chunk)
                        if (tone != EmotionalTone.NEUTRAL) {
                            _emotionalTone.value = tone
                        }
                    }
                }

                // Live assistant speech transcript (outputTranscription)
                serverContent["outputTranscription"]?.jsonObject?.let { outputTrans ->
                    val chunk = outputTrans["text"]?.jsonPrimitive?.content.orEmpty()
                    if (chunk.isNotEmpty()) {
                        appendStreamingTranscript(isUser = false, delta = chunk)
                    }
                }

                // Model audio turn parts (24 kHz 16-bit PCM mono audio)
                serverContent["modelTurn"]?.jsonObject?.get("parts")?.jsonArray?.forEach { partEl ->
                    val part = partEl.jsonObject
                    val isThought = part["thought"]?.jsonPrimitive?.booleanOrNull == true
                    if (!isThought) {
                        part["inlineData"]?.jsonObject?.let { inlineData ->
                            val mimeType = inlineData["mimeType"]?.jsonPrimitive?.content.orEmpty()
                            val b64Data = inlineData["data"]?.jsonPrimitive?.content.orEmpty()
                            if (mimeType.startsWith("audio/pcm") && b64Data.isNotEmpty()) {
                                val pcmBytes = Base64.decode(b64Data, Base64.DEFAULT)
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
                    finalizeOpenTranscripts()
                    if (!isAudioPlaybackBusy()) {
                        _zoyaState.value = if (micStreamingActive) ZoyaState.LISTENING else ZoyaState.IDLE
                    }
                }
            }

            // 4. Tool Calls from Gemini Live
            root["toolCall"]?.jsonObject?.let { toolCallObj ->
                val functionCalls = toolCallObj["functionCalls"]?.jsonArray ?: return@let
                if (functionCalls.isNotEmpty()) {
                    _zoyaState.value = ZoyaState.THINKING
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

                val resultText = if (fnName == "delegatePhoneTask") {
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

                responses.add(
                    buildJsonObject {
                        if (callId.isNotEmpty()) {
                            put("id", callId)
                        }
                        put("name", fnName)
                        putJsonObject("response") {
                            put("result", resultText)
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

    private fun appendStreamingTranscript(isUser: Boolean, delta: String) {
        synchronized(transcriptLock) {
            val currentList = _messages.value.toMutableList()
            if (isUser) {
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
