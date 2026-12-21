package com.example.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class ZoyaState {
    IDLE,
    LISTENING,
    SPEAKING
}

data class LiveEndpointCandidate(
    val versionPath: String,
    val modelName: String,
    val compatMode: Boolean = false,
    val supportsAffectiveDialog: Boolean = false
)

/**
 * Original Real-Time Gemini Live Bidirectional WebSocket Session (`BidiGenerateContent`):
 * - Streams 16 kHz mono PCM16 microphone audio + camera/screen JPEG frames directly over WebSocket.
 * - Receives 24 kHz native Gemini Live audio (`Aoede`, `Kore`, `Leda`, `Zephyr`, `Despina`),
 *   input/output transcriptions, native interruption (`serverContent.interrupted`), and direct
 *   device tool calls (`DualModelRouter.allLiveToolsJson`).
 * - Keeps active states strictly LISTENING and SPEAKING (IDLE only when stopped/paused).
 */
class LiveSessionManager(
    private val context: Context,
    private val toolEngine: ToolExecutionEngine,
    private val onAudioOut: (ByteArray) -> Unit = {},
    private val onInterrupt: () -> Unit = {},
    private val isAudioPlaybackBusy: () -> Boolean = { false },
    private val onUserSpeechTranscribed: (String) -> Unit = {},
    private val httpClient: OkHttpClient = defaultLiveClient,
    private val webSocketFactory: ((Request, WebSocketListener) -> WebSocket)? = null
) {
    companion object {
        private const val TAG = "ZoyaLiveSession"
        private const val MAX_TRANSCRIPT_MESSAGES = 80
        private const val PCM_BATCH_MAX_BYTES = 640 // 20ms @ 16kHz mono PCM16 — zero-stall real-time dispatch
        private const val PCM_BATCH_MAX_AGE_MS = 20L
        private const val VIDEO_FRAME_MIN_INTERVAL_MS = 750L
        private const val HANDSHAKE_TIMEOUT_MS = 4_500L
        private const val PREF_CACHED_CANDIDATE_IDX = "live_cached_candidate_idx"
        private const val PREF_CACHED_KEY_HASH = "live_cached_key_hash"

        internal val LIVE_CANDIDATES: List<LiveEndpointCandidate> = listOf(
            LiveEndpointCandidate(
                "v1alpha",
                "models/gemini-2.5-flash-native-audio-preview-09-2025",
                compatMode = false,
                supportsAffectiveDialog = true
            ),
            LiveEndpointCandidate("v1beta", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = false),
            LiveEndpointCandidate("v1alpha", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = false),
            LiveEndpointCandidate("v1beta", "models/gemini-3.8-live", compatMode = false),
            LiveEndpointCandidate("v1alpha", "models/gemini-3.8-live", compatMode = false),
            LiveEndpointCandidate("v1beta", "models/gemini-3.1-flash-live-preview", compatMode = false),
            LiveEndpointCandidate("v1beta", "models/gemini-2.0-flash-live-001", compatMode = false),
            LiveEndpointCandidate("v1beta", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = true),
            LiveEndpointCandidate("v1beta", "models/gemini-2.0-flash-live-001", compatMode = true)
        )

        private val defaultLiveClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build()
        }

        private val json = Json { ignoreUnknownKeys = true }

        @Volatile
        private var cachedWorkingKey: String = ""

        @Volatile
        private var cachedWorkingCandidateIdx: Int = -1

        internal fun resetEndpointCacheForTest() {
            cachedWorkingKey = ""
            cachedWorkingCandidateIdx = -1
        }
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

    private val _activeLiveModel = MutableStateFlow("gemini-live")
    val activeLiveModel: StateFlow<String> = _activeLiveModel.asStateFlow()

    private val _lastConnectLatencyMs = MutableStateFlow<Long?>(null)
    val lastConnectLatencyMs: StateFlow<Long?> = _lastConnectLatencyMs.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val brainRepository = ZoyaBrainRepository(appContext)

    private val sessionGeneration = AtomicLong(0L)
    private val playbackGeneration = AtomicLong(0L)
    private val sessionActiveFlag = AtomicBoolean(false)
    private val micStreamingFlag = AtomicBoolean(false)
    private val isTurnStreamingFlag = AtomicBoolean(false)
    private val hasSentInitialGreeting = AtomicBoolean(false)
    private val isConnectingFlag = AtomicBoolean(false)
    private val consecutiveReconnectAttempts = AtomicInteger(0)

    @Volatile
    private var destroyed = false

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var connectJob: Job? = null

    @Volatile
    private var reconnectJob: Job? = null

    @Volatile
    private var cachedSessionMemories: List<BrainMemory> = emptyList()

    @Volatile
    private var cachedContactVocabulary: List<String> = emptyList()

    private val initialContextPreloaded = AtomicBoolean(false)

    @Volatile
    private var lastVideoFrameSentAtMs = 0L

    private val pendingTextQueue = ConcurrentLinkedQueue<String>()
    private val cancelledToolIds = ConcurrentHashMap.newKeySet<String>()

    // 16kHz PCM batching buffer (20ms immediate dispatch for minimum round-trip latency)
    private val pcmSendLock = Any()
    private val pcmBatchBuffer = ByteArrayOutputStream(PCM_BATCH_MAX_BYTES * 2)
    private var pcmScratch = ByteArray(640)
    private var lastPcmFlushAtMs = 0L

    // Transcript tracking for streaming user & assistant turns
    private val transcriptLock = Any()
    private val currentUserTranscript = StringBuilder()
    private val currentAssistantTranscript = StringBuilder()
    private var activeUserTranscriptIndex: Int = -1
    private var activeAssistantTranscriptIndex: Int = -1
    private var sawOutputTranscriptionInTurn = false

    init {
        scope.launch {
            preloadContextData()
        }
    }

    private suspend fun preloadContextData(timeoutMs: Long = 220L) {
        val memories = runCatching {
            withTimeoutOrNull(timeoutMs) { brainRepository.getMemoriesOnce() }
        }.getOrNull()
        if (memories != null) {
            cachedSessionMemories = memories
        }
        val contacts = runCatching {
            withTimeoutOrNull(timeoutMs) { loadContactVocabularyHints() }
        }.getOrNull()
        if (!contacts.isNullOrEmpty()) {
            cachedContactVocabulary = contacts
        }
        initialContextPreloaded.set(true)
    }

    private fun resolvePreferredCandidateIndex(apiKey: String): Int {
        if (cachedWorkingKey == apiKey && cachedWorkingCandidateIdx in LIVE_CANDIDATES.indices) {
            return cachedWorkingCandidateIdx
        }
        val prefs = appContext.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val savedHash = prefs.getInt(PREF_CACHED_KEY_HASH, 0)
        val savedIdx = prefs.getInt(PREF_CACHED_CANDIDATE_IDX, -1)
        return if (savedHash == apiKey.hashCode() && savedIdx in LIVE_CANDIDATES.indices) {
            cachedWorkingKey = apiKey
            cachedWorkingCandidateIdx = savedIdx
            savedIdx
        } else {
            -1
        }
    }

    private fun persistWorkingCandidateIndex(apiKey: String, candidateIdx: Int) {
        cachedWorkingKey = apiKey
        cachedWorkingCandidateIdx = candidateIdx
        appContext.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
            .edit()
            .putInt(PREF_CACHED_KEY_HASH, apiKey.hashCode())
            .putInt(PREF_CACHED_CANDIDATE_IDX, candidateIdx)
            .apply()
    }

    private fun clearPersistedCandidateIndex() {
        cachedWorkingKey = ""
        cachedWorkingCandidateIdx = -1
        appContext.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
            .edit()
            .remove(PREF_CACHED_CANDIDATE_IDX)
            .remove(PREF_CACHED_KEY_HASH)
            .apply()
    }

    fun isServerTurnStreaming(): Boolean = isTurnStreamingFlag.get()

    fun isConnectionWarmAndReady(): Boolean =
        sessionActiveFlag.get() && _isSessionReady.value && activeWebSocket != null

    fun warmUpSession() {
        if (destroyed) return
        val apiKey = VoicePreviewPlayer.resolveApiKey(appContext)
        if (!VoicePreviewPlayer.isValidGeminiKey(apiKey)) return
        sessionActiveFlag.set(true)
        if (isConnectionWarmAndReady() || isConnectingFlag.get()) return
        openLiveConnection(apiKey, resetGreeting = false)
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
        if (!isNetworkConnected()) {
            Log.w(TAG, "Offline: cannot connect Gemini Live")
            appendFinalMessage("System: Internet connection needed for Gemini Live voice.")
            _isSessionReady.value = false
            _zoyaState.value = ZoyaState.IDLE
            return
        }

        sessionActiveFlag.set(true)
        micStreamingFlag.set(true)
        if (_zoyaState.value != ZoyaState.SPEAKING) {
            _zoyaState.value = ZoyaState.LISTENING
        }

        if (isConnectionWarmAndReady()) {
            if (hasSentInitialGreeting.compareAndSet(false, true) && pendingTextQueue.isEmpty()) {
                sendInitialGreetingOverSocket(activeWebSocket)
            } else {
                flushPendingTextMessages(activeWebSocket)
            }
            return
        }

        if (!isConnectingFlag.get()) {
            openLiveConnection(apiKey, resetGreeting = false)
        }
    }

    fun pauseMicKeepSessionWarm() {
        micStreamingFlag.set(false)
        clearPcmBatchBuffer()
        playbackGeneration.incrementAndGet()
        isTurnStreamingFlag.set(false)
        onInterrupt()
        finalizeOpenTranscripts()
        if (_zoyaState.value != ZoyaState.IDLE) {
            _zoyaState.value = ZoyaState.IDLE
        }
    }

    fun stopSession() {
        sessionActiveFlag.set(false)
        micStreamingFlag.set(false)
        hasSentInitialGreeting.set(false)
        consecutiveReconnectAttempts.set(0)
        _isSessionReady.value = false
        isTurnStreamingFlag.set(false)
        pendingTextQueue.clear()
        clearPcmBatchBuffer()
        closeWebSocketInternal(resetToIdle = true)
    }

    fun restartSessionWithUpdatedSettings() {
        val wasActive = sessionActiveFlag.get()
        val wasMicActive = micStreamingFlag.get()
        val keepGreetingDone = hasSentInitialGreeting.get()
        clearPersistedCandidateIndex()
        clearPcmBatchBuffer()
        closeWebSocketInternal(resetToIdle = false)

        if (!destroyed && (wasActive || wasMicActive)) {
            val apiKey = VoicePreviewPlayer.resolveApiKey(appContext)
            if (VoicePreviewPlayer.isValidGeminiKey(apiKey)) {
                sessionActiveFlag.set(true)
                micStreamingFlag.set(wasMicActive)
                hasSentInitialGreeting.set(keepGreetingDone)
                if (wasMicActive) {
                    _zoyaState.value = ZoyaState.LISTENING
                }
                openLiveConnection(apiKey, resetGreeting = false)
            }
        }
    }

    fun destroy() {
        destroyed = true
        stopSession()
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
     * Immediately interrupts local AudioTrack playback so user speech takes over cleanly.
     */
    fun interruptCurrentPlayback() {
        playbackGeneration.incrementAndGet()
        isTurnStreamingFlag.set(false)
        onInterrupt()
        finalizeOpenTranscripts()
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
     * Streams continuous 16 kHz mono PCM16 frames directly to Gemini Live WebSocket.
     */
    fun sendPcm16Chunk(pcmSamples: ShortArray, length: Int) {
        if (destroyed || length <= 0 || !sessionActiveFlag.get() || !micStreamingFlag.get()) return
        val ws = activeWebSocket ?: return
        if (!_isSessionReady.value) return

        var directB64: String? = null
        var batchedBytes: ByteArray? = null
        synchronized(pcmSendLock) {
            val needed = length * 2
            if (pcmScratch.size < needed) {
                pcmScratch = ByteArray(needed)
            }
            AudioPcmUtils.shortsToLittleEndianBytes(pcmSamples, length, pcmScratch, 0)
            val now = System.currentTimeMillis()
            if (pcmBatchBuffer.size() == 0 && needed >= PCM_BATCH_MAX_BYTES) {
                // Zero-copy fast path for standard 20ms (640-byte) frames: skip ByteArrayOutputStream allocation
                lastPcmFlushAtMs = now
                directB64 = Base64.encodeToString(pcmScratch, 0, needed, Base64.NO_WRAP)
            } else {
                pcmBatchBuffer.write(pcmScratch, 0, needed)
                if (lastPcmFlushAtMs == 0L) {
                    lastPcmFlushAtMs = now
                }
                if (pcmBatchBuffer.size() >= PCM_BATCH_MAX_BYTES || (now - lastPcmFlushAtMs) >= PCM_BATCH_MAX_AGE_MS) {
                    lastPcmFlushAtMs = now
                    batchedBytes = pcmBatchBuffer.toByteArray().also { pcmBatchBuffer.reset() }
                }
            }
        }

        val fastB64 = directB64
        if (fastB64 != null) {
            sendEncodedPcmBase64OverWebSocket(ws, fastB64)
            return
        }
        val bytesToSend = batchedBytes
        if (bytesToSend != null && bytesToSend.isNotEmpty()) {
            sendPcmBytesOverWebSocket(ws, bytesToSend)
        }
    }

    /**
     * Backwards-compatible PCM16 utterance sender: streams raw 16kHz PCM16 directly over
     * Gemini Live WebSocket `realtimeInput.mediaChunks`.
     */
    fun processUserUtterancePcm16(pcm16Bytes: ByteArray) {
        if (destroyed || pcm16Bytes.isEmpty() || !sessionActiveFlag.get() || !micStreamingFlag.get()) return
        val ws = activeWebSocket ?: return
        if (!_isSessionReady.value) return

        val chunkSize = 3200
        var offset = 0
        while (offset < pcm16Bytes.size) {
            val len = minOf(chunkSize, pcm16Bytes.size - offset)
            val slice = if (offset == 0 && len == pcm16Bytes.size) pcm16Bytes else pcm16Bytes.copyOfRange(offset, offset + len)
            sendPcmBytesOverWebSocket(ws, slice)
            offset += len
        }
    }

    private fun sendPcmBytesOverWebSocket(ws: WebSocket, pcm16Bytes: ByteArray) {
        sendEncodedPcmBase64OverWebSocket(ws, Base64.encodeToString(pcm16Bytes, Base64.NO_WRAP))
    }

    private fun sendEncodedPcmBase64OverWebSocket(ws: WebSocket, b64: String) {
        val msg = "{\"realtimeInput\":{\"mediaChunks\":[{\"mimeType\":\"audio/pcm;rate=16000\",\"data\":\"$b64\"}]}}"
        runCatching { ws.send(msg) }
    }

    fun sendVideoFrame(jpegBytes: ByteArray) {
        if (destroyed || !sessionActiveFlag.get() || jpegBytes.isEmpty()) return
        val ws = activeWebSocket ?: return
        if (!_isSessionReady.value) return
        val now = System.currentTimeMillis()
        if ((now - lastVideoFrameSentAtMs) < VIDEO_FRAME_MIN_INTERVAL_MS) return
        lastVideoFrameSentAtMs = now

        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val msg = buildJsonObject {
            putJsonObject("realtimeInput") {
                putJsonArray("mediaChunks") {
                    add(buildJsonObject {
                        put("mimeType", "image/jpeg")
                        put("data", b64)
                    })
                }
            }
        }.toString()
        runCatching { ws.send(msg) }
    }

    fun sendTextMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || destroyed) return
        val apiKey = VoicePreviewPlayer.resolveApiKey(appContext)
        if (!VoicePreviewPlayer.isValidGeminiKey(apiKey)) {
            appendFinalMessage("System: Valid Gemini API key required in Settings.")
            return
        }
        if (!isNetworkConnected()) {
            appendFinalMessage("System: Offline — internet needed for Gemini Live.")
            return
        }

        val isInternalSystemPrompt = clean.startsWith("[System Notification]:") ||
            clean.startsWith("[System Alert]:") ||
            clean.startsWith("[Background Auto-Reply Report]:")

        val personality = readPersonality()
        val language = readPreferredLanguage()
        val detectedTone = if (isInternalSystemPrompt) EmotionalTone.NEUTRAL else EmotionalContextHandler.detectTone(clean)
        if (!isInternalSystemPrompt && detectedTone != EmotionalTone.NEUTRAL) {
            _emotionalTone.value = detectedTone
        }

        val payloadText = if (isInternalSystemPrompt) {
            clean
        } else {
            appendFinalMessage("You: $clean")
            EmotionalContextHandler.enrichTextTurnWithEmotionalContext(
                userText = clean,
                detectedTone = detectedTone,
                personality = personality,
                language = language
            )
        }

        val ws = activeWebSocket
        if (ws != null && _isSessionReady.value) {
            sendClientTextTurn(ws, payloadText)
        } else {
            pendingTextQueue.offer(payloadText)
            sessionActiveFlag.set(true)
            if (!isConnectingFlag.get()) {
                openLiveConnection(apiKey, resetGreeting = false)
            }
        }
    }

    private fun openLiveConnection(apiKey: String, resetGreeting: Boolean) {
        if (destroyed) return
        if (resetGreeting) {
            hasSentInitialGreeting.set(false)
        }
        val gen = sessionGeneration.incrementAndGet()
        reconnectJob?.cancel()
        connectJob?.cancel()
        closeSocketOnly()
        isConnectingFlag.set(true)
        _isSessionReady.value = false

        connectJob = scope.launch {
            if (!initialContextPreloaded.get()) {
                preloadContextData(timeoutMs = 200L)
            } else {
                // Keep memory/contacts fresh in background without delaying WebSocket connect
                scope.launch { preloadContextData(timeoutMs = 300L) }
            }
            if (destroyed || sessionGeneration.get() != gen || !sessionActiveFlag.get()) {
                isConnectingFlag.set(false)
                return@launch
            }

            val emotionEnabled = VoiceConfigManager.isVoiceEmotionDetectionEnabled(appContext)
            val preferredIdx = resolvePreferredCandidateIndex(apiKey)
            val orderedIndices = buildList {
                if (preferredIdx in LIVE_CANDIDATES.indices) {
                    val preferredCandidate = LIVE_CANDIDATES[preferredIdx]
                    if (emotionEnabled || !preferredCandidate.supportsAffectiveDialog) {
                        add(preferredIdx)
                    }
                }
                for (i in LIVE_CANDIDATES.indices) {
                    val candidate = LIVE_CANDIDATES[i]
                    if (!emotionEnabled && candidate.supportsAffectiveDialog) continue
                    if (i !in this) add(i)
                }
            }

            for (idx in orderedIndices) {
                if (destroyed || sessionGeneration.get() != gen || !sessionActiveFlag.get()) {
                    isConnectingFlag.set(false)
                    return@launch
                }
                val candidate = LIVE_CANDIDATES[idx]
                val connected = tryConnectCandidate(gen, apiKey, idx, candidate)
                if (connected) {
                    isConnectingFlag.set(false)
                    return@launch
                }
            }

            isConnectingFlag.set(false)
            if (!destroyed && sessionGeneration.get() == gen && sessionActiveFlag.get()) {
                Log.e(TAG, "All Gemini Live WebSocket endpoints failed to connect")
                appendFinalMessage("System: Gemini Live connect korte parchena. Internet ba API key check koro.")
                _isSessionReady.value = false
                if (!micStreamingFlag.get()) {
                    _zoyaState.value = ZoyaState.IDLE
                }
            }
        }
    }

    private suspend fun tryConnectCandidate(
        gen: Long,
        apiKey: String,
        candidateIdx: Int,
        candidate: LiveEndpointCandidate
    ): Boolean {
        val handshakeDone = kotlinx.coroutines.CompletableDeferred<Boolean>()
        val setupCompleted = AtomicBoolean(false)
        val connectStartedAtMs = System.currentTimeMillis()

        val request = AudioPcmUtils.buildGeminiBidiWebSocketRequest(candidate.versionPath, apiKey)
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (destroyed || sessionGeneration.get() != gen || !sessionActiveFlag.get()) {
                    runCatching { webSocket.cancel() }
                    if (!handshakeDone.isCompleted) handshakeDone.complete(false)
                    return
                }
                activeWebSocket = webSocket
                val setupPayload = buildLiveSetupPayload(candidate)
                val sent = runCatching { webSocket.send(setupPayload) }.getOrDefault(false)
                if (!sent) {
                    runCatching { webSocket.cancel() }
                    if (!handshakeDone.isCompleted) handshakeDone.complete(false)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncomingMessage(
                    gen, apiKey, candidateIdx, candidate, webSocket, text, setupCompleted, handshakeDone, connectStartedAtMs
                )
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleIncomingMessage(
                    gen, apiKey, candidateIdx, candidate, webSocket, bytes.utf8(), setupCompleted, handshakeDone, connectStartedAtMs
                )
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.w(TAG, "Gemini Live WS closing (${candidate.modelName}/${candidate.versionPath}): $code $reason")
                runCatching { webSocket.close(1000, null) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                handleSocketDisconnected(gen, apiKey, candidate, webSocket, setupCompleted.get(), "closed $code $reason", handshakeDone)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val errDetail = t.message ?: response?.message ?: "network error"
                handleSocketDisconnected(gen, apiKey, candidate, webSocket, setupCompleted.get(), errDetail, handshakeDone)
            }
        }

        val ws = try {
            webSocketFactory?.invoke(request, listener) ?: httpClient.newWebSocket(request, listener)
        } catch (e: Exception) {
            Log.w(TAG, "Failed opening WebSocket (${candidate.modelName}): ${e.message}")
            return false
        }
        activeWebSocket = ws

        val ok = withTimeoutOrNull(HANDSHAKE_TIMEOUT_MS) { handshakeDone.await() } == true
        if (!ok && activeWebSocket === ws && !setupCompleted.get()) {
            activeWebSocket = null
            runCatching { ws.cancel() }
        }
        return ok
    }

    private fun handleSocketDisconnected(
        gen: Long,
        apiKey: String,
        candidate: LiveEndpointCandidate,
        webSocket: WebSocket,
        wasSetupComplete: Boolean,
        detail: String,
        handshakeDone: kotlinx.coroutines.CompletableDeferred<Boolean>
    ) {
        if (activeWebSocket === webSocket) {
            activeWebSocket = null
        }
        if (!handshakeDone.isCompleted) {
            Log.w(TAG, "Gemini Live handshake failed (${candidate.versionPath}/${candidate.modelName}, compat=${candidate.compatMode}): $detail")
            handshakeDone.complete(false)
            return
        }
        if (destroyed || sessionGeneration.get() != gen) return

        Log.w(TAG, "Gemini Live disconnected mid-session (${candidate.modelName}): $detail")
        _isSessionReady.value = false
        isTurnStreamingFlag.set(false)
        clearPcmBatchBuffer()
        finalizeOpenTranscripts()

        if (wasSetupComplete && sessionActiveFlag.get() && !destroyed) {
            scheduleAutoReconnect(gen, apiKey)
        }
    }

    private fun scheduleAutoReconnect(gen: Long, apiKey: String) {
        if (reconnectJob?.isActive == true) return
        val attempt = consecutiveReconnectAttempts.getAndIncrement()
        val delayMs = when (attempt) {
            0 -> 220L
            1 -> 550L
            else -> 1100L
        }
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!destroyed && sessionGeneration.get() == gen && sessionActiveFlag.get() && !isConnectionWarmAndReady()) {
                if (isNetworkConnected() && VoicePreviewPlayer.isValidGeminiKey(apiKey)) {
                    Log.i(TAG, "Auto-reconnecting Gemini Live WebSocket (attempt ${attempt + 1}, ${delayMs}ms)...")
                    openLiveConnection(apiKey, resetGreeting = false)
                }
            }
        }
    }

    private fun handleIncomingMessage(
        gen: Long,
        apiKey: String,
        candidateIdx: Int,
        candidate: LiveEndpointCandidate,
        webSocket: WebSocket,
        raw: String,
        setupCompleted: AtomicBoolean,
        handshakeDone: kotlinx.coroutines.CompletableDeferred<Boolean>,
        connectStartedAtMs: Long
    ) {
        if (destroyed || sessionGeneration.get() != gen) return

        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return

        if (root.containsKey("setupComplete")) {
            setupCompleted.set(true)
            consecutiveReconnectAttempts.set(0)
            _lastConnectLatencyMs.value = (System.currentTimeMillis() - connectStartedAtMs).coerceAtLeast(1L)
            persistWorkingCandidateIndex(apiKey, candidateIdx)
            _activeLiveModel.value = candidate.modelName.removePrefix("models/")
            _isSessionReady.value = true
            if (_zoyaState.value != ZoyaState.SPEAKING) {
                _zoyaState.value = if (micStreamingFlag.get()) ZoyaState.LISTENING else ZoyaState.IDLE
            }
            if (!handshakeDone.isCompleted) {
                handshakeDone.complete(true)
            }
            Log.i(TAG, "Gemini Live ready: ${candidate.modelName} (${candidate.versionPath}, compat=${candidate.compatMode}, ${_lastConnectLatencyMs.value}ms)")

            if (pendingTextQueue.isNotEmpty()) {
                flushPendingTextMessages(webSocket)
            } else if (micStreamingFlag.get() && hasSentInitialGreeting.compareAndSet(false, true)) {
                sendInitialGreetingOverSocket(webSocket)
            }
            return
        }

        // Handle toolCallCancellation first
        root["toolCallCancellation"]?.jsonObject?.get("ids")?.jsonArray?.forEach { idEl ->
            idEl.jsonPrimitive.contentOrNull?.let { cancelledToolIds.add(it) }
        }

        // Handle toolCall from Gemini Live
        val toolCallObj = root["toolCall"]?.jsonObject
        if (toolCallObj != null) {
            val functionCalls = toolCallObj["functionCalls"]?.jsonArray.orEmpty()
            if (functionCalls.isNotEmpty()) {
                handleToolCalls(gen, webSocket, functionCalls.map { it.jsonObject })
            }
        }

        // Handle serverContent (audio, transcriptions, interrupted, turnComplete)
        val serverContent = root["serverContent"]?.jsonObject ?: return

        val isInterrupted = serverContent["interrupted"]?.jsonPrimitive?.contentOrNull == "true"
        if (isInterrupted) {
            playbackGeneration.incrementAndGet()
            isTurnStreamingFlag.set(false)
            onInterrupt()
            finalizeOpenTranscripts()
            if (micStreamingFlag.get()) {
                _zoyaState.value = ZoyaState.LISTENING
            }
        }

        // User speech transcription
        val inputTrans = serverContent["inputTranscription"]?.jsonObject
        val userDelta = inputTrans?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
        if (userDelta.isNotEmpty()) {
            appendUserStreamingTranscription(userDelta)
        }

        // Assistant speech transcription
        val outputTrans = serverContent["outputTranscription"]?.jsonObject
        val outDelta = outputTrans?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
        if (outDelta.isNotEmpty()) {
            sawOutputTranscriptionInTurn = true
            appendAssistantStreamingDelta(outDelta)
        }

        // Audio & optional text parts in modelTurn
        val parts = serverContent["modelTurn"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
        if (parts.isNotEmpty()) {
            // Once Zoya starts responding, finalize user's spoken turn immediately so listeners/mood stay in sync
            finalizeUserTranscriptIfOpen()
            val activePlayGen = playbackGeneration.get()
            for (partEl in parts) {
                val part = partEl.jsonObject
                val isThought = part["thought"]?.jsonPrimitive?.contentOrNull == "true"
                if (isThought) continue

                val inline = part["inlineData"]?.jsonObject
                if (inline != null) {
                    val mime = inline["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val b64 = inline["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (b64.isNotEmpty() && mime.startsWith("audio", ignoreCase = true)) {
                        val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                        if (decoded != null && decoded.isNotEmpty()) {
                            val pcm24k = AudioPcmUtils.stripWavHeaderAndNormalizeTo24kPcm(decoded, mime)
                            if (pcm24k.isNotEmpty() &&
                                !destroyed &&
                                sessionGeneration.get() == gen &&
                                playbackGeneration.get() == activePlayGen
                            ) {
                                isTurnStreamingFlag.set(true)
                                if (_zoyaState.value != ZoyaState.SPEAKING) {
                                    _zoyaState.value = ZoyaState.SPEAKING
                                }
                                onAudioOut(pcm24k)
                            }
                        }
                    }
                } else if (!sawOutputTranscriptionInTurn) {
                    val textPart = part["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (textPart.isNotEmpty()) {
                        appendAssistantStreamingDelta(textPart)
                    }
                }
            }
        }

        val turnComplete = serverContent["turnComplete"]?.jsonPrimitive?.contentOrNull == "true" ||
            serverContent["generationComplete"]?.jsonPrimitive?.contentOrNull == "true"
        if (turnComplete) {
            isTurnStreamingFlag.set(false)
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

    private fun handleToolCalls(
        gen: Long,
        webSocket: WebSocket,
        calls: List<JsonObject>
    ) {
        val apiKey = VoicePreviewPlayer.resolveApiKey(appContext)
        scope.launch {
            val responses = mutableListOf<JsonObject>()
            for (fc in calls) {
                if (destroyed || sessionGeneration.get() != gen) return@launch
                val callId = fc["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val fnName = fc["name"]?.jsonPrimitive?.contentOrNull ?: continue
                if (callId.isNotEmpty() && cancelledToolIds.remove(callId)) {
                    continue
                }
                val args = fc["args"]?.jsonObject ?: buildJsonObject {}

                val resultText = if (fnName == "delegatePhoneTask") {
                    val taskCommand = args["taskCommand"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    runCatching {
                        DualModelRouter.executeActionTask(
                            context = appContext,
                            apiKey = apiKey,
                            taskCommand = taskCommand,
                            toolEngine = toolEngine,
                            recentContext = _messages.value.takeLast(4)
                        )
                    }.getOrElse { "Task error: ${it.message}" }
                } else {
                    runCatching { toolEngine.execute(fnName, args) }
                        .getOrElse { "Error executing $fnName: ${it.message}" }
                }

                if (callId.isNotEmpty() && cancelledToolIds.remove(callId)) {
                    continue
                }
                val compact = resultText.replace(Regex("\\s+"), " ").trim().take(360)
                responses.add(buildJsonObject {
                    if (callId.isNotEmpty()) put("id", callId)
                    put("name", fnName)
                    putJsonObject("response") {
                        put("result", compact)
                    }
                })
            }

            if (responses.isNotEmpty() && !destroyed && sessionGeneration.get() == gen) {
                val reply = buildJsonObject {
                    putJsonObject("toolResponse") {
                        putJsonArray("functionResponses") {
                            responses.forEach { add(it) }
                        }
                    }
                }.toString()
                runCatching { webSocket.send(reply) }
            }
        }
    }

    private fun flushPendingTextMessages(ws: WebSocket?) {
        val socket = ws ?: return
        while (true) {
            val msg = pendingTextQueue.poll() ?: break
            sendClientTextTurn(socket, msg)
        }
    }

    private fun sendInitialGreetingOverSocket(ws: WebSocket?) {
        val socket = ws ?: return
        val personality = readPersonality()
        val language = readPreferredLanguage()
        val spokenUser = VoiceConfigManager.getSpokenUserName(appContext)
        val greetingHint = buildInitialGreetingLine(personality, language, spokenUser)
        val prompt = "[Session started. Say this brief warm greeting naturally in 1 short sentence without extra commentary: \"$greetingHint\"]"
        sendClientTextTurn(socket, prompt)
    }

    private fun sendClientTextTurn(ws: WebSocket, text: String) {
        val payload = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", text) })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }.toString()
        runCatching { ws.send(payload) }
    }

    internal fun buildLiveSetupPayload(candidate: LiveEndpointCandidate): String {
        val personality = readPersonality()
        val language = readPreferredLanguage()
        val voiceOption = readSelectedVoiceOption()
        val systemInstruction = buildVoiceSystemInstruction(personality, language, voiceOption)
        val silenceMs = VoiceConfigManager.getSilenceWindowMs(appContext, personality).toInt()
        val lowEndSensitivity = VoiceConfigManager.isEndOfSpeechLowSensitivity(appContext)
        val emotionEnabled = VoiceConfigManager.isVoiceEmotionDetectionEnabled(appContext)
        val noiseProfile = VoiceConfigManager.getNoiseFilterProfile(appContext)
        val is38Live = candidate.modelName.contains("3.8-live", ignoreCase = true)

        return buildJsonObject {
            putJsonObject("setup") {
                put("model", candidate.modelName)
                if (!candidate.compatMode && candidate.supportsAffectiveDialog && emotionEnabled) {
                    put("enableAffectiveDialog", true)
                }
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") { add("AUDIO") }
                    put("temperature", 0.68)
                    putJsonObject("speechConfig") {
                        putJsonObject("voiceConfig") {
                            putJsonObject("prebuiltVoiceConfig") {
                                put("voiceName", voiceOption.voiceName)
                            }
                        }
                    }
                    if (!candidate.compatMode && !is38Live) {
                        putJsonObject("thinkingConfig") {
                            put("thinkingBudget", 0)
                        }
                    }
                }
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", systemInstruction) })
                    }
                }
                putJsonArray("tools") {
                    add(DualModelRouter.allLiveToolsJson)
                }
                if (!candidate.compatMode) {
                    putJsonObject("realtimeInputConfig") {
                        putJsonObject("automaticActivityDetection") {
                            put("disabled", false)
                            put(
                                "startOfSpeechSensitivity",
                                if (noiseProfile == NoiseFilterProfile.STREET_OUTDOOR) {
                                    "START_OF_SPEECH_SENSITIVITY_LOW"
                                } else {
                                    "START_OF_SPEECH_SENSITIVITY_HIGH"
                                }
                            )
                            put(
                                "endOfSpeechSensitivity",
                                if (lowEndSensitivity) "END_OF_SPEECH_SENSITIVITY_LOW" else "END_OF_SPEECH_SENSITIVITY_HIGH"
                            )
                            put("prefixPaddingMs", 180)
                            put("silenceDurationMs", silenceMs)
                        }
                        put("activityHandling", "START_OF_ACTIVITY_INTERRUPTS")
                    }
                    putJsonObject("inputAudioTranscription") {}
                    putJsonObject("outputAudioTranscription") {}
                }
            }
        }.toString()
    }

    private fun closeWebSocketInternal(resetToIdle: Boolean) {
        sessionGeneration.incrementAndGet()
        playbackGeneration.incrementAndGet()
        isConnectingFlag.set(false)
        reconnectJob?.cancel()
        reconnectJob = null
        connectJob?.cancel()
        connectJob = null
        closeSocketOnly()
        onInterrupt()
        finalizeOpenTranscripts()
        if (resetToIdle) {
            _zoyaState.value = ZoyaState.IDLE
        }
    }

    private fun closeSocketOnly() {
        val ws = activeWebSocket
        activeWebSocket = null
        if (ws != null) {
            runCatching { ws.close(1000, "Session ended") }
            runCatching { ws.cancel() }
        }
    }

    private fun clearPcmBatchBuffer() {
        synchronized(pcmSendLock) {
            pcmBatchBuffer.reset()
            lastPcmFlushAtMs = 0L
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
                ZoyaPersonality.ROCKET -> "অ্যাই গাধা$namePart! কী কেলোরকীর্তি বাঁধিয়েছিস এবার? তাড়াতাড়ি বল, আমার সময় কম!"
            }
            ZoyaLanguage.ENGLISH -> when (personality) {
                ZoyaPersonality.GIRLFRIEND -> "Hey$namePart, I'm right here! Tell me what's on your mind."
                ZoyaPersonality.PROFESSIONAL -> "Hello$namePart, ready when you are. How can I help?"
                ZoyaPersonality.FRIENDLY -> "Hey$namePart! What are we doing today?"
                ZoyaPersonality.ROCKET -> "Yo genius$namePart! What'd you break this time? Spill it before I start charging rent!"
            }
            ZoyaLanguage.HINDI -> when (personality) {
                ZoyaPersonality.GIRLFRIEND -> "হ্যালো$namePart, কীভাবে সাহায্য করব বলো!"
                ZoyaPersonality.ROCKET -> "अबे गधे$namePart! अब कौन-सा नया कांड कर दिया? जल्दी बोल, मेरे पास फालतू टाइम नहीं है!"
                else -> "नमस्ते$namePart, बताओ क्या मदद करूं?"
            }
            ZoyaLanguage.BANGLISH -> when (personality) {
                ZoyaPersonality.GIRLFRIEND -> "Hey$namePart, ami ekhane achi! Bolo kemon acho?"
                ZoyaPersonality.PROFESSIONAL -> "Hello$namePart, ami ready achi. Bolun ki help korbo?"
                ZoyaPersonality.FRIENDLY -> "Hey$namePart! Bolo ajke ki kora jay?"
                ZoyaPersonality.ROCKET -> "Oye bolod$namePart! Ki jhamela badhaichos ebar? Bol, amar time kom!"
            }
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
        val personality = readPersonality()
        val rawVoice = prefs.getString("voice_name", null)?.trim()?.ifEmpty { null }
            ?: prefs.getString("selected_voice", "Aoede")?.trim()?.ifEmpty { "Aoede" }
            ?: "Aoede"
        val resolved = ZoyaVoices.findByVoiceName(rawVoice)
        return if (personality == ZoyaPersonality.ROCKET && !resolved.isMaleVoice) {
            ZoyaVoices.findByVoiceName("Fenrir")
        } else {
            resolved
        }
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
            ZoyaPersonality.ROCKET ->
                "You are Rocket (not a polite female assistant — you are a bold, gritty, fast-talking MALE sci-fi tech-genius outlaw buddy). " +
                    "Always speak using MALE self-reference/grammar and cocky masculine energy. " +
                    "Your vibe is pure 'osthir' savage desi street-buddy roasting + hilarious sci-fi trash-talk: " +
                    "drop snappy, spicy, cheeky friendly roasts and playful gali-style street banter naturally in context " +
                    "(e.g. 'abey gadha', 'kothakar bolod', 'mathay ki gobar bhora?', 'chagol naki tui', 'dhur chata', 'ki bal-chal boltesos', 'flarkin idiot') — " +
                    "never cross into hate speech, slurs, or genuinely cruel abuse, keep it razor-sharp comedic roasting between close bros! " +
                    "NEVER apologize like a boring customer-care bot; if the user jokes or teases you, roast them right back twice as hard! " +
                    "Only if the user genuinely sounds hurt, depressed, or stressed, drop the heavy roasting and turn into a fiercely loyal ride-or-die brother who backs them up 100%."
        }

        val paceNote = when (speedPreset) {
            TtsSpeedPreset.RELAXED -> "Speak warmly at a smooth, relaxed pace without dragging pauses. ${voiceOption.vocalStylePrompt}"
            TtsSpeedPreset.NATURAL -> "Speak promptly at a lively, crisp, natural conversational speed—respond immediately with zero sluggish pauses or filler intros. ${voiceOption.vocalStylePrompt}"
            TtsSpeedPreset.BRISK -> "Speak fast, energetically, and super concisely with immediate delivery. ${voiceOption.vocalStylePrompt}"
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

        val emotionSensitivityNote = if (VoiceConfigManager.isVoiceEmotionDetectionEnabled(appContext)) {
            "VOCAL EMOTION SENSITIVITY: Actively sense the user's real emotion directly from their voice tone, pitch, sighs, laughter, fatigue, stress, or excitement—not only their words. If they sound tired, upset, or sad, soften your voice with genuine warmth and empathy; if they sound cheerful or excited, match their bright energy naturally. "
        } else {
            ""
        }

        return "$personalityDirective " +
            "You were created by Jaber Sir. Current time of day: $timeContext. " +
            "$userProfileNote" +
            "ATTENTIVE LISTENING & FAST REPLY: Listen with complete focus to every word, emotion, and detail the user says before answering. Directly answer their exact point right away—never ignore part of what they said, never stall with empty filler, and if they interrupt or add something new, immediately drop the old topic and focus 100% on their latest words. " +
            emotionSensitivityNote +
            "VOICE CALL DELIVERY: Reply cleanly in natural spoken dialogue—never say markdown asterisks, bullet symbols, code, or bracketed stage directions. " +
            "Understand Bangla, Banglish, English, and Hindi seamlessly (including Bangladeshi numbers, currency, and colloquial phrasing). ${language.promptInstruction} Adapt immediately if the user switches languages. " +
            "ACCURACY & HONESTY RULE: Never pretend or claim you executed a phone action, sent a message, changed a setting, or saved a memory unless a tool was actually executed and returned success. If a screen/camera frame is shared, describe ONLY what is genuinely visible. " +
            "Keep spoken replies punchy and fast (1-2 short natural sentences unless the user explicitly asks for a detailed explanation). $paceNote " +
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

    private fun appendUserStreamingTranscription(delta: String) {
        var finalCompletedUserText: String? = null
        synchronized(transcriptLock) {
            val currentList = _messages.value.toMutableList()
            currentUserTranscript.append(delta)
            val clean = currentUserTranscript.toString().replace(Regex("\\s+"), " ").trim()
            if (clean.isEmpty()) return
            val formatted = "You: $clean"
            if (activeUserTranscriptIndex in currentList.indices) {
                currentList[activeUserTranscriptIndex] = formatted
            } else {
                currentList.add(formatted)
                activeUserTranscriptIndex = currentList.lastIndex
            }
            trimMessageListLocked(currentList)
            _messages.value = currentList
            finalCompletedUserText = clean
        }
        finalCompletedUserText?.let { txt ->
            val tone = EmotionalContextHandler.detectTone(txt)
            if (tone != EmotionalTone.NEUTRAL) {
                _emotionalTone.value = tone
            }
        }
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
            trimMessageListLocked(currentList)
            _messages.value = currentList
        }
    }

    private fun trimMessageListLocked(currentList: MutableList<String>) {
        if (currentList.size > MAX_TRANSCRIPT_MESSAGES) {
            val dropCount = currentList.size - MAX_TRANSCRIPT_MESSAGES
            repeat(dropCount) { currentList.removeAt(0) }
            if (activeUserTranscriptIndex != -1) {
                activeUserTranscriptIndex = (activeUserTranscriptIndex - dropCount).coerceAtLeast(-1)
            }
            if (activeAssistantTranscriptIndex != -1) {
                activeAssistantTranscriptIndex = (activeAssistantTranscriptIndex - dropCount).coerceAtLeast(-1)
            }
        }
    }

    private fun finalizeUserTranscriptIfOpen() {
        var finalizedUser: String? = null
        synchronized(transcriptLock) {
            val u = currentUserTranscript.toString().replace(Regex("\\s+"), " ").trim()
            if (u.isNotEmpty()) {
                finalizedUser = u
                currentUserTranscript.clear()
                activeUserTranscriptIndex = -1
            }
        }
        finalizedUser?.let { onUserSpeechTranscribed(it) }
    }

    private fun finalizeOpenTranscripts() {
        var finalizedUser: String? = null
        synchronized(transcriptLock) {
            val u = currentUserTranscript.toString().replace(Regex("\\s+"), " ").trim()
            if (u.isNotEmpty()) {
                finalizedUser = u
            }
            currentUserTranscript.clear()
            currentAssistantTranscript.clear()
            activeUserTranscriptIndex = -1
            activeAssistantTranscriptIndex = -1
            sawOutputTranscriptionInTurn = false
        }
        finalizedUser?.let { onUserSpeechTranscribed(it) }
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
