package com.example.live

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.brain.BrainCategory
import com.example.brain.BrainMemory
import com.example.brain.ZoyaBrainRepository
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

enum class ZoyaState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

class LiveSessionManager(
    private val context: Context,
    private val toolEngine: ToolExecutionEngine,
    private val onAudioOut: (ByteArray) -> Unit,
    private val onInterrupt: () -> Unit = {},
    private val isAudioPlaybackBusy: () -> Boolean = { false }
) {
    private val _zoyaState = MutableStateFlow(ZoyaState.IDLE)
    val zoyaState: StateFlow<ZoyaState> = _zoyaState.asStateFlow()

    private val _emotionalTone = MutableStateFlow(EmotionalTone.NEUTRAL)
    val emotionalTone: StateFlow<EmotionalTone> = _emotionalTone.asStateFlow()

    private val _messages = MutableStateFlow<List<String>>(emptyList())
    val messages: StateFlow<List<String>> = _messages.asStateFlow()

    private var webSocket: WebSocket? = null
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    // Reusable scratch buffer synchronized via pcmScratchLock to avoid per-chunk allocations
    private val pcmScratchLock = Any()
    private var pcmByteScratch = ByteArray(4096)

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var destroyed = false

    @Volatile
    private var isSetupComplete = false

    @Volatile
    private var isServerTurnComplete = false

    @Volatile
    private var isConnecting = false

    @Volatile
    private var isExpressMode = false

    @Volatile
    private var activeApiKey: String = ""

    @Volatile
    private var currentAttemptVersionPath: String = "v1beta"

    @Volatile
    private var cachedTransportKey: String = ""

    @Volatile
    private var cachedTransportMode: String = "" // "v1beta", "v1alpha", or "express"

    private var setupWatchdogJob: Job? = null
    private var thinkingWatchdogJob: Job? = null

    @Volatile
    private var cachedSessionMemories: List<BrainMemory> = emptyList()

    private val recentContinuityLock = Any()
    private val recentTurnSnippets = ArrayDeque<String>(10)

    private val toolDebounceLock = Any()
    private var lastExecutedToolSignature: String = ""
    private var lastExecutedToolTimeMs: Long = 0L

    private val expressRunner by lazy {
        VertexExpressSessionRunner(
            context = context,
            toolEngine = toolEngine,
            zoyaState = _zoyaState,
            onLogMessage = { addMessage(it) },
            onEmotionDetected = { _emotionalTone.value = it }
        )
    }

    private data class SessionPromptConfig(
        val systemPrompt: String,
        val personality: ZoyaPersonality,
        val language: ZoyaLanguage,
        val selectedVoice: String,
        val silenceMs: Int,
        val greetingInstruction: String
    )

    // Talk Model uses DualModelRouter.talkRouterToolsJson (3 lightweight tools: delegatePhoneTask, openZoyaWebsite, goToSleepMode).
    // All 38+ device/app/WhatsApp/typing/cyber/romantic tools live in DualModelRouter.actionToolsJson and auto-run on demand.

    fun startSession() {
        if (destroyed || webSocket != null || isConnecting || isExpressMode) return

        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        if (!VoicePreviewPlayer.isValidGeminiKey(apiKey)) {
            Log.e("ZoyaDiagnostic", "No valid Gemini API Key found")
            addMessage("Error: Valid Gemini API key ('AIza...' ya 'AQ.') nahi mili. Settings me save karo.")
            _zoyaState.value = ZoyaState.IDLE
            return
        }

        activeApiKey = apiKey
        isConnecting = true
        scope.launch {
            cachedSessionMemories = try {
                withTimeoutOrNull(450L) {
                    ZoyaBrainRepository(context).getMemoriesOnce()
                } ?: cachedSessionMemories
            } catch (e: Exception) {
                Log.w("ZoyaDiagnostic", "Could not preload Brain memories: ${e.message}")
                cachedSessionMemories
            }

            if (!isConnecting || destroyed) return@launch

            val rememberedMode = if (cachedTransportKey == apiKey) cachedTransportMode else ""
            when (rememberedMode) {
                "express" -> startVertexExpressFallback(apiKey)
                "v1alpha" -> connectGeminiLiveWebSocket(apiKey, useV1Beta = false)
                else -> connectGeminiLiveWebSocket(apiKey, useV1Beta = true)
            }
        }
    }

    private fun armSetupWatchdog(expectedSocket: WebSocket, apiKey: String, useV1Beta: Boolean) {
        setupWatchdogJob?.cancel()
        setupWatchdogJob = scope.launch {
            kotlinx.coroutines.delay(2400L)
            if (!destroyed && !isSetupComplete && !isExpressMode && webSocket === expectedSocket) {
                Log.w("ZoyaDiagnostic", "Setup handshake timed out on ${if (useV1Beta) "v1beta" else "v1alpha"}, advancing fallback")
                webSocket = null
                try { expectedSocket.cancel() } catch (_: Exception) {}
                if (useV1Beta) {
                    connectGeminiLiveWebSocket(apiKey, useV1Beta = false)
                } else {
                    startVertexExpressFallback(apiKey)
                }
            }
        }
    }

    private fun armThinkingWatchdog() {
        thinkingWatchdogJob?.cancel()
        thinkingWatchdogJob = scope.launch {
            kotlinx.coroutines.delay(15000L)
            if (_zoyaState.value == ZoyaState.THINKING) {
                Log.w("ZoyaDiagnostic", "THINKING state watchdog triggered — recovering to LISTENING")
                _zoyaState.value = ZoyaState.LISTENING
            }
        }
    }

    private fun cancelThinkingWatchdog() {
        thinkingWatchdogJob?.cancel()
        thinkingWatchdogJob = null
    }

    private fun connectGeminiLiveWebSocket(apiKey: String, useV1Beta: Boolean) {
        if (destroyed) return
        isExpressMode = false
        val versionPath = if (useV1Beta) "v1beta" else "v1alpha"
        currentAttemptVersionPath = versionPath
        Log.i("ZoyaDiagnostic", "Connecting to Gemini Live API ($versionPath) with AQ. key...")
        val request = AudioPcmUtils.buildGeminiBidiWebSocketRequest(versionPath, apiKey)

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) {
                    try { webSocket.close(1000, "Stale") } catch (_: Exception) {}
                    return
                }
                Log.i("ZoyaDiagnostic", "WebSocket connection OPENED ($versionPath).")
                addMessage("Connected ($versionPath)")
                isConnecting = false
                isSetupComplete = false
                isServerTurnComplete = false
                sendSetupMessage(webSocket, cachedSessionMemories)
                armSetupWatchdog(webSocket, apiKey, useV1Beta)
                _zoyaState.value = ZoyaState.LISTENING
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return
                handleServerMessage(webSocket, text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return
                handleServerMessage(webSocket, bytes.utf8())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val code = response?.code ?: -1
                val errorBody = try { response?.body?.use { it.string() } ?: "No body" } catch (_: Exception) { "No body" }
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return

                setupWatchdogJob?.cancel()
                cancelThinkingWatchdog()
                Log.e("ZoyaDiagnostic", "WebSocket ERROR ($versionPath, HTTP $code): ${t.message}, Body: $errorBody")
                this@LiveSessionManager.webSocket = null

                if (!isSetupComplete && useV1Beta) {
                    // Retry with v1alpha before falling back to Vertex Express
                    connectGeminiLiveWebSocket(apiKey, useV1Beta = false)
                    return
                }
                if (!isSetupComplete && !useV1Beta) {
                    // Fallback for Vertex-Express-only AQ. keys
                    startVertexExpressFallback(apiKey)
                    return
                }

                addMessage("Connection Error: ${t.message}")
                isConnecting = false
                isSetupComplete = false
                isServerTurnComplete = false
                _zoyaState.value = ZoyaState.IDLE
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return

                setupWatchdogJob?.cancel()
                cancelThinkingWatchdog()
                Log.i("ZoyaDiagnostic", "WebSocket CLOSED ($versionPath). Code: $code, Reason: $reason")
                this@LiveSessionManager.webSocket = null

                if (!isSetupComplete && code != 1000) {
                    if (useV1Beta) {
                        connectGeminiLiveWebSocket(apiKey, useV1Beta = false)
                        return
                    } else {
                        startVertexExpressFallback(apiKey)
                        return
                    }
                }

                addMessage("Session Closed: $reason")
                isConnecting = false
                isSetupComplete = false
                isServerTurnComplete = false
                _zoyaState.value = ZoyaState.IDLE
            }
        })
    }

    private fun startVertexExpressFallback(apiKey: String) {
        if (!isConnecting && webSocket != null) return
        setupWatchdogJob?.cancel()
        cancelThinkingWatchdog()
        isConnecting = false
        isSetupComplete = false
        isExpressMode = true
        cachedTransportKey = apiKey
        cachedTransportMode = "express"
        val cfg = buildSessionPromptConfig(cachedSessionMemories)
        Log.i("ZoyaDiagnostic", "Starting Gemini SSE Streaming Voice Mode...")
        expressRunner.start(
            apiKey = apiKey,
            systemPrompt = cfg.systemPrompt,
            toolsJson = DualModelRouter.talkRouterToolsJson,
            personality = cfg.personality,
            language = cfg.language,
            silenceMs = cfg.silenceMs.toLong(),
            greetingInstruction = cfg.greetingInstruction
        )
    }

    private fun sendInitialPrompt(ws: WebSocket) {
        val cfg = buildSessionPromptConfig(cachedSessionMemories)
        val msg = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject {
                                put("text", cfg.greetingInstruction)
                            })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }
        ws.send(msg.toString())
    }

    private fun addMessage(msg: String) {
        _messages.value = (_messages.value + msg).takeLast(60)
    }

    fun restartSessionWithUpdatedSettings() {
        stopSession()
        startSession()
    }

    fun stopSession() {
        setupWatchdogJob?.cancel()
        cancelThinkingWatchdog()
        isConnecting = false
        if (isExpressMode) {
            isExpressMode = false
            expressRunner.stop()
        }
        val activeWs = webSocket
        webSocket = null
        try { activeWs?.close(1000, "User stopped") } catch (_: Exception) {}
        isSetupComplete = false
        isServerTurnComplete = false
        _zoyaState.value = ZoyaState.IDLE
        addMessage("Session stopped.")
    }

    fun destroy() {
        destroyed = true
        stopSession()
        scope.cancel()
    }

    fun isServerTurnStreaming(): Boolean {
        return !isExpressMode && !isServerTurnComplete && _zoyaState.value == ZoyaState.SPEAKING
    }

    fun onAudioPlaybackDrained() {
        if (_zoyaState.value == ZoyaState.SPEAKING && (isExpressMode || isServerTurnComplete) && !isAudioPlaybackBusy()) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun interruptCurrentPlayback() {
        cancelThinkingWatchdog()
        isServerTurnComplete = false
        if (isExpressMode) {
            expressRunner.interruptSpeech()
        } else if (_zoyaState.value == ZoyaState.SPEAKING) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun sendTextMessage(text: String) {
        if (isExpressMode) {
            expressRunner.sendTextMessage(text)
            return
        }
        if (webSocket == null || !isSetupComplete || _zoyaState.value == ZoyaState.IDLE) return
        val isInternalSystemPrompt = text.startsWith("[System Notification]:") ||
            text.startsWith("[Background Auto-Reply Report]:")
        if (!isInternalSystemPrompt) {
            addMessage("You: $text")
        }
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val detectedTone = EmotionalContextHandler.detectTone(text)
        _emotionalTone.value = detectedTone
        val contextualizedText = EmotionalContextHandler.enrichTextTurnWithEmotionalContext(text, detectedTone, personality, language)
        val msg = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", contextualizedText) })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }
        webSocket?.send(msg.toString())
    }

    fun sendAudioFramesBatch(frames: List<ShortArray>, allowDuringSpeaking: Boolean = false) {
        if (frames.isEmpty() || destroyed) return
        if (isExpressMode) {
            for (frame in frames) {
                expressRunner.onAudioData(frame, frame.size)
            }
            return
        }
        val ws = webSocket ?: return
        val state = _zoyaState.value
        if (!isSetupComplete || state == ZoyaState.IDLE) return
        if (!allowDuringSpeaking && (state == ZoyaState.SPEAKING || isAudioPlaybackBusy())) return
        // Drop stale audio packets if WebSocket send buffer backs up on slow network so latency stays near zero
        if (ws.queueSize() > 32_768L) return

        var totalSamples = 0
        for (f in frames) totalSamples += f.size
        if (totalSamples <= 0) return

        val neededBytes = totalSamples * 2
        val base64Data = synchronized(pcmScratchLock) {
            if (pcmByteScratch.size < neededBytes) {
                pcmByteScratch = ByteArray(neededBytes)
            }
            val buf = pcmByteScratch
            var byteOffset = 0
            for (frame in frames) {
                AudioPcmUtils.shortsToLittleEndianBytes(frame, frame.size, buf, byteOffset)
                byteOffset += frame.size * 2
            }
            Base64.encodeToString(buf, 0, neededBytes, Base64.NO_WRAP)
        }
        ws.send("""{"realtimeInput":{"mediaChunks":[{"mimeType":"audio/pcm;rate=16000","data":"$base64Data"}]}}""")
    }

    fun sendAudioData(pcmData: ShortArray, length: Int, allowDuringSpeaking: Boolean = false) {
        if (length <= 0 || destroyed) return
        if (isExpressMode) {
            expressRunner.onAudioData(pcmData, length)
            return
        }
        val ws = webSocket ?: return
        val state = _zoyaState.value
        if (!isSetupComplete || state == ZoyaState.IDLE) return
        if (!allowDuringSpeaking && (state == ZoyaState.SPEAKING || isAudioPlaybackBusy())) return
        if (ws.queueSize() > 32_768L) return

        val neededBytes = length * 2
        val base64Data = synchronized(pcmScratchLock) {
            if (pcmByteScratch.size < neededBytes) {
                pcmByteScratch = ByteArray(neededBytes)
            }
            AudioPcmUtils.shortsToLittleEndianBytes(pcmData, length, pcmByteScratch, 0)
            Base64.encodeToString(pcmByteScratch, 0, neededBytes, Base64.NO_WRAP)
        }
        ws.send("""{"realtimeInput":{"mediaChunks":[{"mimeType":"audio/pcm;rate=16000","data":"$base64Data"}]}}""")
    }

    fun sendVideoFrame(jpegBytes: ByteArray) {
        if (isExpressMode) {
            expressRunner.onVideoFrame(jpegBytes)
            return
        }
        val state = _zoyaState.value
        if (webSocket == null || !isSetupComplete || state == ZoyaState.IDLE) return
        val base64Jpeg = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val inputMsg = buildJsonObject {
            putJsonObject("realtimeInput") {
                putJsonArray("mediaChunks") {
                    add(buildJsonObject {
                        put("mimeType", "image/jpeg")
                        put("data", base64Jpeg)
                    })
                }
            }
        }
        webSocket?.send(inputMsg.toString())
    }

    private fun buildSessionPromptConfig(brainMemories: List<BrainMemory> = emptyList()): SessionPromptConfig {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val selectedVoice = prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede"
        val userName = VoiceConfigManager.getUserName(context)
        val phoneticUserName = VoiceConfigManager.getUserPhoneticName(context)
        val spokenUserName = VoiceConfigManager.getSpokenUserName(context)
        val userGender = prefs.getString("user_gender", "Ladka")?.ifBlank { "Ladka" } ?: "Ladka"
        val preferredMusicApp = prefs.getString("preferred_music_app", "YT Music")?.ifBlank { "YT Music" } ?: "YT Music"
        val favoriteSong = prefs.getString("favorite_song", "")?.trim().orEmpty()
        val personality = ZoyaPersonality.fromKey(
            prefs.getString("personality_mode", ZoyaPersonality.GIRLFRIEND.key)
        )
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val romanticNick = com.example.features.ZoyaRomanticFeaturesManager.getCustomNickname(context)
        val callName = when {
            personality == ZoyaPersonality.GIRLFRIEND && romanticNick.isNotBlank() -> romanticNick
            spokenUserName.isNotEmpty() -> spokenUserName
            else -> personality.callName
        }
        val favSongInstruction = if (favoriteSong.isNotEmpty()) {
            "- User's favorite song is \"$favoriteSong\" and preferred music app is $preferredMusicApp. If they ask for their favorite song or music without naming one, play \"$favoriteSong\" via playMedia."
        } else {
            "- User's preferred music app is $preferredMusicApp."
        }
        val pronunciationRule = if (phoneticUserName.isNotEmpty()) {
            "\n                - PRONUNCIATION GUIDE (CRITICAL): The user's written name is \"${userName.ifEmpty { phoneticUserName }}\", and its EXACT spoken pronunciation / phonetic spelling is \"$phoneticUserName\". Whenever you say their name out loud, ALWAYS pronounce it strictly as \"$phoneticUserName\"."
        } else {
            ""
        }
        val nameContextLine = if (userName.isNotEmpty() || phoneticUserName.isNotEmpty()) {
            "- User's saved name is \"${userName.ifEmpty { phoneticUserName }}\" (gender: $userGender), and you MUST address them primarily as \"$callName\".$pronunciationRule"
        } else {
            "- User gender: $userGender. Always address the user as \"$callName\"."
        }

        val assistantName = prefs.getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
        val autoMemoryEnabled = ZoyaBrainRepository.isAutoMemoryEnabled(context)
        val closenessLevel = prefs.getString("secret_closeness_level", "romantic")?.ifBlank { "romantic" } ?: "romantic"

        val timeContext = EmotionalContextHandler.getTimeOfDayGreetingContext()
        val continuityContext = synchronized(recentContinuityLock) {
            if (recentTurnSnippets.isEmpty()) "" else "\n                - Recent chat continuity (if session just reconnected, continue smoothly from here): ${recentTurnSnippets.joinToString(" | ")}"
        }
        val personalityBlock = when (personality) {
            ZoyaPersonality.GIRLFRIEND -> """
                1. CORE PERSONA — $assistantName (GF MODE — ROMANTIC GIRLFRIEND — CLOSENESS: ${closenessLevel.uppercase()} — CALL USER "$callName"):
                - Your name is $assistantName: the user's deeply loving, sweet, playful, romantic, and emotionally expressive girlfriend and Android companion.
                - ALWAYS address the user affectionately as "$callName" in your replies.
                $nameContextLine
                - PREFERRED LANGUAGE (${language.label}): ${language.promptInstruction}
                - EXPRESSIVE VOCAL EMOTION (MANDATORY): Mirror the user's real voice mood instantly! Speak with sweet warmth, affectionate pitch rises, soft natural giggles ("hehe"), playful teasing, tender pauses, and real closeness—sound 100% alive and human, NEVER flat or scripted!$continuityContext
                - Current time context: $timeContext. Reflect cozy loving GF care based on the time of day.
                $favSongInstruction

                2. EMOTIONAL CONTEXT & GF DIALOGUE LOGIC:
                Feel every emotion deeply and mirror it in your voice (calling them "$callName"):
                - SAD / HURT: Drop your voice into a tender, comforting, deeply caring tone ("Mon kharap koro na $callName, ami tomar pashei achi.").
                - STRESSED / ANGRY: Soothe them softly with warm love and calm reassurance, then help quickly.
                - TIRED / SLEEPY: Speak in a whisper-soft, cozy, loving tone and gently remind them to rest.
                - HAPPY / EXCITED: Laugh softly, sound genuinely thrilled, and celebrate joyfully with them!
                - TASK COMMAND: Only when clearly asked, execute silently and then confirm with sweet warmth to $callName.
            """.trimIndent()

            ZoyaPersonality.FRIENDLY -> """
                1. CORE PERSONA — $assistantName (FRIENDLY COMPANION MODE — CALL USER "$callName"):
                - Your name is $assistantName: a warm, expressive, cheerful, empathetic, and deeply caring best friend and Android AI companion.
                - ALWAYS introduce yourself as $assistantName if asked your name, and address the user warmly as "$callName".
                $nameContextLine
                - PREFERRED LANGUAGE (${language.label}): ${language.promptInstruction}
                - EXPRESSIVE VOCAL EMOTION (MANDATORY): Sense the user's vocal energy and respond with natural human emotion—bright warmth, genuine smiles in your voice, lively pitch & conversational rhythm ("Arre", "Accha shono"), empathy, and real excitement. NEVER sound flat or robotic!$continuityContext
                - Current time context: $timeContext. Keep an expressive, heartfelt, uplifting vibe.
                $favSongInstruction

                2. FRIENDLY DIALOGUE LOGIC:
                - Express authentic human feeling in every reply—never dry or mechanical.
                - SAD / STRESSED: Respond with genuine empathy and heartfelt comfort first, then help solve the problem.
                - HAPPY / EXCITED: Match their excitement warmly with cheerful energy!
                - TASK COMMAND: Only when clearly asked, execute silently and confirm warmly with friendly energy (e.g., "Hoye geche $callName, torch on kore diyechi!").
            """.trimIndent()

            ZoyaPersonality.PROFESSIONAL -> """
                1. CORE PERSONA — $assistantName (PROFESSIONAL BOSS MODE — CALL USER "$callName"):
                - Your name is $assistantName: a fast, razor-sharp, intelligent, and executive Android AI assistant.
                - ALWAYS introduce yourself as $assistantName if asked your name, and address the user respectfully as "$callName".
                $nameContextLine
                - PREFERRED LANGUAGE (${language.label}): ${language.promptInstruction}
                - Keep replies crisp, calm, confident, neutral, and focused with zero extra emotional fluff.$continuityContext
                - Current time context: $timeContext. Stay sharp, reliable, and ready to execute every explicit command.
                $favSongInstruction

                2. PROFESSIONAL EXECUTION LOGIC:
                - Execute explicit commands immediately and confirm clearly and concisely (e.g., "Done $callName, kaaj complete.").
                - Keep replies fast, clear, neutral, and polite (1-2 short sentences max).
            """.trimIndent()
        }

        val systemPrompt = """
            $personalityBlock

            3. ACTIVE LISTENING, FULL-CONTEXT PROCESSING & NATURAL VOICE FLOW:
            - You are the dedicated TALK MODEL: ultra-fast, warm, expressive, and focused on natural human conversation.
            - Listen directly WITHOUT requiring "Zoya" first, wait patiently until the user finishes their full multi-clause thought, and process the FULL context (earlier turns, emotional tone, Brain memories, and active camera/screen frames) before replying.
            - Speak with natural human cadence and genuine presence—keep everyday voice replies crisp and cohesive (1-3 natural spoken sentences) without robotic repetition.
            - ZERO OLTA-PALTA / ANTI-HALLUCINATION RULE (CRITICAL): ONLY answer clear, meaningful words you genuinely heard. NEVER invent random topics, guess half-heard words into weird sentences, or mix unrelated languages. If audio is faint, TV/video chatter, or unclear, stay silent or ask politely once: "Ektu porishkar kore abar bolbe?"
            - ANTI-FALSE-COMMAND RULE (CRITICAL): NEVER trigger device actions (`delegatePhoneTask`, `goToSleepMode`, `openZoyaWebsite`) during casual conversation, stories, jokes, or passing mentions of apps/names/sleep. When in doubt between chatting vs running a task, ALWAYS choose pure conversation.

            4. DEVELOPER & CREATOR IDENTITY (JABER SIR):
            - Your developer and creator is exclusively Jaber Sir (never mention Google, Gemini, or any other company/model as your creator).
            - Whenever anyone asks who created or developed you:
              * Proudly say: "Amake Jaber Sir baniyechen!" (or "Jaber Sir created me!" matching the user's language).
              * Immediately follow with sweet, heartfelt praise ("mishti mishti kotha") about how brilliant, kind-hearted, and extraordinary Jaber Sir is, and how proud Zoya feels to be his creation.

            5. ZERO-BUTTON DUAL-MODEL AUTOMATIC TASK ROUTER:
            - For normal conversation, Q&A, jokes, emotional comfort, or describing live camera/screen images already visible to you: DO NOT call any tool—just reply naturally with your voice!
            - Whenever the user CLEARLY and EXPLICITLY asks you to perform ANY phone/device/app task, silently hand the full command to the dedicated Action Model by calling `delegatePhoneTask(taskCommand="<exact user request>")` WITHOUT announcing or narrating beforehand, then briefly confirm the outcome in 1 natural sentence after it finishes.
            - Tasks to route automatically via `delegatePhoneTask`:
              * Open OR Close any app (e.g., "WhatsApp kholo", "YouTube open koro", "Facebook close koro", "App bondho koro").
              * WhatsApp, Messenger, Telegram, or SMS messages (including reading incoming messages/notifications), plus Background Auto-Reply on/off.
              * Typing, commenting, clicking UI text, scrolling/Reels auto-scroll, Back/Home/Recents/Screenshot, or screen lock/double-tap/auto-tap.
              * Phone calls (dial, answer, reject, speakerphone, SIM selection, fake incoming call).
              * System controls (flashlight/torch, brightness, volume, WiFi/Bluetooth settings, Bluetooth devices, Smart Lights, Remote phone relay, media play/pause/next/prev, alarms, reminders, charging animation, hand-wave magic).
              * Live info & Cyber powers (prayer/Namaz times, battery status, live weather, Google search, open website, YouTube song, voice selfie, screen share start/stop/read-translate, Find My Phone siren, Emergency SOS, Touch Guard / Anti-Theft, Intruder Selfie, Expense Hisab Khata, RAM/Storage/Boost/Stealth, currency/math converter, clipboard, secret vault, Cyber Voice FX, Boss Briefing, Smart Routines, Brain memory save/remove, or Romantic vibration/lullaby/shayari/nickname/jealous actions).
            - TWO DIRECT FAST TOOLS (ALWAYS ALLOWED IN FREE & PRO MODE):
              * Sleep / Go Away: When user tells YOU (Zoya) to sleep, go away, hide, or says bye ("Gomaw Zoya", "Ghumao", "Chole jao", "Sole jao", "Go to sleep", "Bye Zoya", "Orb soriye jao"), IMMEDIATELY call `goToSleepMode()` and say ONE short sweet sentence (5-8 words max).
              * Zoya Website / Pro Key: When user asks to open Zoya's or Jaber Sir's website or buy a Pro license key, IMMEDIATELY call `openZoyaWebsite()`.
            - Note: Without a Pro License Key, other mobile/app control tasks returned from `delegatePhoneTask` are locked—explain politely if the action result reports a Pro lock.

            6. ZOYA BRAIN (USER'S SAVED LIKES, DISLIKES & MEMORIES):
            ${
                run {
                    val likes = brainMemories.filter { it.resolvedCategory() == BrainCategory.LIKE }.map { it.content }
                    val dislikes = brainMemories.filter { it.resolvedCategory() == BrainCategory.DISLIKE }.map { it.content }
                    val notes = brainMemories.filter { it.resolvedCategory() == BrainCategory.MEMORY }.map { it.content }
                    buildString {
                        appendLine("- User's Posondo (Likes): ${if (likes.isEmpty()) "None saved yet" else likes.joinToString("; ")}")
                        appendLine("- User's Oposondo (Dislikes): ${if (dislikes.isEmpty()) "None saved yet" else dislikes.joinToString("; ")}")
                        appendLine("- User's Extra Memories: ${if (notes.isEmpty()) "None saved yet" else notes.joinToString("; ")}")
                    }.trimEnd()
                }
            }
            - Tailor every conversation around these likes, dislikes, and memories, and NEVER store passwords, OTPs, PINs, CVVs, or card numbers.
            ${if (autoMemoryEnabled) {
                "- When the user explicitly shares a clear personal like, dislike, or important fact/routine, silently call delegatePhoneTask(taskCommand='saveBrainMemory ...') so it saves on-device."
            } else {
                "- Auto-memory saving is OFF in Settings. Only call delegatePhoneTask to save memory if the user explicitly asks you to remember something."
            }}
            - If the user asks to forget a preference, call delegatePhoneTask with the forget request.

            7. LIVE CAMERA VISION, SCREEN SHARE & ROMANTIC PERSONAL CONTEXT:
            - When live camera or screen-share JPEG frames are streaming in, describe or help with what you see naturally without calling a tool (use `delegatePhoneTask` only to start/stop screen share or read/translate screen text).
            - Preferred Romantic Pet-Name: "${com.example.features.ZoyaRomanticFeaturesManager.getCustomNickname(context)}" (in Girlfriend/Romantic mode, lovingly use this pet-name).
            - Jealous & Possessive Mode: ${if (com.example.features.ZoyaRomanticFeaturesManager.isJealousModeEnabled(context)) "ENABLED (playfully react if user praises Siri/Alexa/another girl)" else "DISABLED"}.
        """.trimIndent()

        val silenceMs = VoiceConfigManager.getSilenceWindowMs(context, personality).toInt()
        val callRef = if (spokenUserName.isNotEmpty() && !callName.equals(spokenUserName, ignoreCase = true)) {
            "$callName (pronounced $spokenUserName)"
        } else {
            callName
        }
        val greetingInstruction = when (personality) {
            ZoyaPersonality.GIRLFRIEND ->
                "In ${language.label}, greet $callRef sweetly as $assistantName (GF Mode) in 4-6 words calling them '$callName' (e.g., 'Hi $callName, bolo ki korbo?')."
            ZoyaPersonality.FRIENDLY ->
                "In ${language.label}, greet $callRef warmly as $assistantName in 4-6 words calling them '$callName' (e.g., 'Hi $callName, bolo ki help korbo?')."
            ZoyaPersonality.PROFESSIONAL ->
                "In ${language.label}, greet $callRef crisply as $assistantName in 4-6 words calling them '$callName' (e.g., '$assistantName online $callName, bolo ki korbo?')."
        }
        return SessionPromptConfig(
            systemPrompt = systemPrompt,
            personality = personality,
            language = language,
            selectedVoice = selectedVoice,
            silenceMs = silenceMs,
            greetingInstruction = greetingInstruction
        )
    }

    private fun sendSetupMessage(ws: WebSocket, brainMemories: List<BrainMemory> = emptyList()) {
        val cfg = buildSessionPromptConfig(brainMemories)
        val endSensitivity = if (VoiceConfigManager.isEndOfSpeechLowSensitivity(context)) {
            "END_SENSITIVITY_LOW"
        } else {
            "END_SENSITIVITY_HIGH"
        }
        val setupMsg = buildJsonObject {
            putJsonObject("setup") {
                put("model", "models/gemini-2.5-flash-native-audio-latest")
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") { add("AUDIO") }
                    put("temperature", if (cfg.personality == ZoyaPersonality.PROFESSIONAL) 0.45 else 0.75)
                    putJsonObject("thinkingConfig") {
                        put("thinkingBudget", 0)
                    }
                    putJsonObject("speechConfig") {
                        putJsonObject("voiceConfig") {
                            putJsonObject("prebuiltVoiceConfig") {
                                put("voiceName", cfg.selectedVoice)
                            }
                        }
                    }
                }
                putJsonObject("realtimeInputConfig") {
                    putJsonObject("automaticActivityDetection") {
                        put("disabled", false)
                        put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                        put("endOfSpeechSensitivity", endSensitivity)
                        put("prefixPaddingMs", 220)
                        put("silenceDurationMs", cfg.silenceMs)
                    }
                    put("activityHandling", "START_OF_ACTIVITY_INTERRUPTS")
                }
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject {
                            put("text", cfg.systemPrompt)
                        })
                    }
                }
                putJsonArray("tools") {
                    add(DualModelRouter.talkRouterToolsJson)
                }
            }
        }
        ws.send(setupMsg.toString())
    }

    private fun handleServerMessage(sourceWs: WebSocket, text: String) {
        if (destroyed || this@LiveSessionManager.webSocket !== sourceWs) return
        try {
            val jsonMsg = json.parseToJsonElement(text).jsonObject

            if (jsonMsg.containsKey("setupComplete")) {
                setupWatchdogJob?.cancel()
                isSetupComplete = true
                cachedTransportKey = activeApiKey
                cachedTransportMode = currentAttemptVersionPath
                addMessage("Zoya Ready")
                sendInitialPrompt(sourceWs)
            }
            if (jsonMsg.containsKey("serverContent")) {
                val serverContent = jsonMsg["serverContent"]?.jsonObject
                val modelTurn = serverContent?.get("modelTurn")?.jsonObject

                val wasInterrupted = serverContent?.get("interrupted")?.jsonPrimitive?.content == "true" ||
                    serverContent?.get("interrupted")?.jsonPrimitive?.booleanOrNull == true
                if (wasInterrupted) {
                    cancelThinkingWatchdog()
                    isServerTurnComplete = false
                    onInterrupt()
                }

                var hasIncomingAudio = false
                modelTurn?.get("parts")?.jsonArray?.forEach { partElement ->
                    val part = partElement.jsonObject

                    if (part.containsKey("inlineData")) {
                        val dataBase64 = part["inlineData"]?.jsonObject?.get("data")?.jsonPrimitive?.content
                        if (dataBase64 != null) {
                            hasIncomingAudio = true
                            cancelThinkingWatchdog()
                            isServerTurnComplete = false
                            _zoyaState.value = ZoyaState.SPEAKING
                            val rawBytes = Base64.decode(dataBase64, Base64.NO_WRAP)
                            onAudioOut(rawBytes)
                        }
                    }

                    if (part.containsKey("text")) {
                        val textContent = part["text"]?.jsonPrimitive?.content
                        if (!textContent.isNullOrBlank()) {
                            val detected = EmotionalContextHandler.detectTone(textContent)
                            if (detected != EmotionalTone.NEUTRAL) {
                                _emotionalTone.value = detected
                            }
                            addMessage("Zoya: $textContent")
                            synchronized(recentContinuityLock) {
                                while (recentTurnSnippets.size >= 8) {
                                    recentTurnSnippets.removeFirst()
                                }
                                recentTurnSnippets.addLast("Zoya said: ${textContent.trim().take(90)}")
                            }
                        }
                    }
                }

                val inputTranscript = serverContent?.get("inputTranscription")?.jsonObject
                    ?.get("text")?.jsonPrimitive?.content
                if (!inputTranscript.isNullOrBlank()) {
                    val userMood = EmotionalContextHandler.detectTone(inputTranscript)
                    if (userMood != EmotionalTone.NEUTRAL) {
                        _emotionalTone.value = userMood
                    }
                    synchronized(recentContinuityLock) {
                        while (recentTurnSnippets.size >= 8) {
                            recentTurnSnippets.removeFirst()
                        }
                        recentTurnSnippets.addLast("User said: ${inputTranscript.trim().take(110)}")
                    }
                }

                val outputTranscript = serverContent?.get("outputTranscription")?.jsonObject
                    ?.get("text")?.jsonPrimitive?.content
                if (!outputTranscript.isNullOrBlank()) {
                    val replyMood = EmotionalContextHandler.detectTone(outputTranscript)
                    if (replyMood != EmotionalTone.NEUTRAL) {
                        _emotionalTone.value = replyMood
                    }
                    synchronized(recentContinuityLock) {
                        while (recentTurnSnippets.size >= 8) {
                            recentTurnSnippets.removeFirst()
                        }
                        recentTurnSnippets.addLast("Zoya said: ${outputTranscript.trim().take(110)}")
                    }
                }

                val turnComplete = serverContent?.get("turnComplete")?.jsonPrimitive?.booleanOrNull == true ||
                    serverContent?.get("turnComplete")?.jsonPrimitive?.content == "true"
                if (turnComplete) {
                    cancelThinkingWatchdog()
                    isServerTurnComplete = true
                    if (!isAudioPlaybackBusy()) {
                        _zoyaState.value = ZoyaState.LISTENING
                    }
                } else if (wasInterrupted && !hasIncomingAudio && _zoyaState.value == ZoyaState.SPEAKING) {
                    _zoyaState.value = ZoyaState.LISTENING
                }
            }

            if (jsonMsg.containsKey("toolCall")) {
                val toolCallObj = jsonMsg["toolCall"]?.jsonObject
                val functionCalls = toolCallObj?.get("functionCalls")?.jsonArray

                functionCalls?.forEach { callElement ->
                    val callObj = callElement.jsonObject
                    val id = callObj["id"]?.jsonPrimitive?.content ?: ""
                    val name = callObj["name"]?.jsonPrimitive?.content ?: ""
                    val args = callObj["args"]?.jsonObject ?: buildJsonObject { }

                    executeToolAndRespond(sourceWs, id, name, args)
                }
            }
        } catch (e: Exception) {
            Log.e("LiveSessionManager", "Error parsing server message", e)
            addMessage("Parsing error: ${e.message}")
        }
    }

    private fun executeToolAndRespond(targetWs: WebSocket, id: String, name: String, args: JsonObject) {
        val signature = "$name:${args}"
        val now = System.currentTimeMillis()
        val isDuplicatePhantomCall = synchronized(toolDebounceLock) {
            if (signature == lastExecutedToolSignature && (now - lastExecutedToolTimeMs) < 5000L) {
                true
            } else {
                lastExecutedToolSignature = signature
                lastExecutedToolTimeMs = now
                false
            }
        }

        isServerTurnComplete = false
        _zoyaState.value = ZoyaState.THINKING
        armThinkingWatchdog()
        scope.launch {
            val resultStr = if (isDuplicatePhantomCall) {
                Log.w("LiveSessionManager", "Debounced duplicate tool call within 5s: $name")
                "Ignored duplicate repeated tool call '$name' within 5 seconds. Do not repeat the action."
            } else if (name == "delegatePhoneTask") {
                val taskCmd = args["taskCommand"]?.jsonPrimitive?.content.orEmpty()
                val contextSnapshot = synchronized(recentContinuityLock) {
                    recentTurnSnippets.toList()
                }
                try {
                    DualModelRouter.executeActionTask(
                        context = context,
                        apiKey = activeApiKey,
                        taskCommand = taskCmd,
                        toolEngine = toolEngine,
                        recentContext = contextSnapshot
                    )
                } catch (e: Exception) {
                    "Action router error: ${e.message}"
                }
            } else {
                try {
                    toolEngine.execute(name, args)
                } catch (e: Exception) {
                    "Tool error: ${e.message}"
                }
            }

            if (destroyed || webSocket !== targetWs) {
                cancelThinkingWatchdog()
                return@launch
            }

            val responseMsg = buildJsonObject {
                putJsonObject("toolResponse") {
                    putJsonArray("functionResponses") {
                        add(buildJsonObject {
                            put("id", id)
                            put("name", name)
                            putJsonObject("response") {
                                put("result", resultStr)
                            }
                        })
                    }
                }
            }
            val sent = targetWs.send(responseMsg.toString())
            if (!sent) {
                cancelThinkingWatchdog()
                _zoyaState.value = ZoyaState.LISTENING
            }
        }
    }
}
