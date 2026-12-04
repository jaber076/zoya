package com.example.live

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.util.ArrayDeque
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

internal class VertexExpressSessionRunner(
    private val context: Context,
    private val toolEngine: ToolExecutionEngine,
    private val zoyaState: MutableStateFlow<ZoyaState>,
    private val onLogMessage: (String) -> Unit,
    private val onEmotionDetected: (EmotionalTone) -> Unit
) {
    private data class StreamAttempt(
        val endpointMode: String, // "gemini" or "vertex"
        val modelId: String,
        val includeThinking: Boolean,
        val includeTools: Boolean
    )

    private data class StreamTurnResult(
        val fullText: String,
        val rawParts: List<JsonObject>,
        val functionCalls: List<JsonObject>,
        val streamedToTts: Boolean
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private var runnerScope: CoroutineScope? = null
    private var ttsWatchdogJob: Job? = null
    private val turnMutex = Mutex()
    private val historyLock = Any()
    private val conversationHistory = mutableListOf<JsonObject>()
    private val streamGeneration = AtomicLong(0L)

    @Volatile
    private var activeHttpCall: Call? = null

    @Volatile
    private var cachedWorkingAttempt: StreamAttempt? = null

    @Volatile
    private var active = false

    @Volatile
    private var apiKey: String = ""

    @Volatile
    private var systemPrompt: String = ""

    @Volatile
    private var toolsJson: JsonObject = buildJsonObject { }

    @Volatile
    private var currentPersonality: ZoyaPersonality = ZoyaPersonality.GIRLFRIEND

    @Volatile
    private var currentLanguage: ZoyaLanguage = ZoyaLanguage.BANGLISH

    @Volatile
    private var currentDetectedTone: EmotionalTone = EmotionalTone.NEUTRAL

    @Volatile
    private var silenceWindowMs: Long = 920L

    @Volatile
    private var latestVisionJpeg: ByteArray? = null

    @Volatile
    private var latestVisionMs: Long = 0L

    @Volatile
    private var lastNaturalTtsEndMs: Long = 0L

    @Volatile
    private var lastSelectedTtsBengali: Boolean? = null

    // Audio turn accumulator (synchronized via audioLock)
    private val audioLock = Any()
    private val preRollFrames = ArrayDeque<ByteArray>(18)
    private val speechBuffer = ByteArrayOutputStream(32_768)
    private var speechActive = false
    private var consecutiveVoicedFrames = 0
    private var lastVoiceMs = 0L

    // Android Text-to-Speech engine for low-latency clause-pipelined emotional replies
    private val ttsLock = Any()
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    @Volatile
    private var activeFinalUtteranceId: String = ""
    @Volatile
    private var streamCompletedForTurn = true

    fun start(
        apiKey: String,
        systemPrompt: String,
        toolsJson: JsonObject,
        personality: ZoyaPersonality,
        language: ZoyaLanguage,
        silenceMs: Long,
        greetingInstruction: String
    ) {
        stop()
        this.apiKey = apiKey
        val emotionDirective = if (personality == ZoyaPersonality.PROFESSIONAL) {
            "- Keep spoken replies concise, crisp, calm, and clear without extra emotional filler (1 to 2 short sentences)."
        } else {
            "- Speak with rich, genuine human emotion, warmth, gentle expression, and heartfelt feeling matching your ${personality.label} persona (1 to 3 short natural sentences)."
        }
        this.systemPrompt = """
            $systemPrompt

            STREAMING VOICE STYLE & ACTIVE LISTENING:
            $emotionDirective
            - Process the user's complete thought and recent conversation context before responding so you answer every nuance naturally.
            - Start naturally with smooth, complete spoken sentences so the listener hears expressive, uninterrupted human flow right away.
            - Use plain spoken words only without markdown formatting, asterisks, or bullet symbols.
        """.trimIndent()
        this.toolsJson = toolsJson
        this.currentPersonality = personality
        this.currentLanguage = language
        this.currentDetectedTone = EmotionalTone.NEUTRAL
        this.silenceWindowMs = silenceMs.coerceIn(450L, 1200L)
        this.active = true
        this.runnerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        synchronized(historyLock) {
            conversationHistory.clear()
        }
        resetAudioBuffers()
        initTts(personality, language)

        zoyaState.value = ZoyaState.LISTENING
        val modeTag = if (VoicePreviewPlayer.isAqApiKey(apiKey)) "Gemini Streaming (AQ.)" else "Gemini Streaming Live"
        onLogMessage("$modeTag Connected")

        runnerScope?.launch {
            executePromptTurn(
                displayUserLog = null,
                userParts = listOf(buildJsonObject { put("text", greetingInstruction) }),
                historySummaryText = "Greeting requested"
            )
        }
    }

    fun stop() {
        active = false
        streamGeneration.incrementAndGet()
        runCatching { activeHttpCall?.cancel() }
        activeHttpCall = null
        ttsWatchdogJob?.cancel()
        ttsWatchdogJob = null
        try {
            runnerScope?.cancel()
        } catch (_: Exception) {}
        runnerScope = null
        resetAudioBuffers()
        latestVisionJpeg = null
        latestVisionMs = 0L
        shutdownTts()
        if (zoyaState.value != ZoyaState.IDLE) {
            zoyaState.value = ZoyaState.IDLE
        }
    }

    fun interruptSpeech() {
        streamGeneration.incrementAndGet()
        runCatching { activeHttpCall?.cancel() }
        activeHttpCall = null
        ttsWatchdogJob?.cancel()
        ttsWatchdogJob = null
        activeFinalUtteranceId = ""
        streamCompletedForTurn = true
        // Clear natural echo settle guard on intentional barge-in so user's immediate speech is captured cleanly
        lastNaturalTtsEndMs = 0L
        synchronized(ttsLock) {
            try { tts?.stop() } catch (_: Exception) {}
        }
        if (active && zoyaState.value == ZoyaState.SPEAKING) {
            zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun onVideoFrame(jpegBytes: ByteArray) {
        if (!active) return
        latestVisionJpeg = jpegBytes
        latestVisionMs = System.currentTimeMillis()
    }

    fun sendTextMessage(text: String) {
        if (!active || text.isBlank()) return
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        currentPersonality = personality
        currentLanguage = language
        val detectedTone = EmotionalContextHandler.detectTone(text)
        currentDetectedTone = detectedTone
        onEmotionDetected(detectedTone)
        val isTaskTurn = DualModelRouter.isLikelyDeviceTask(text)
        val enriched = EmotionalContextHandler.enrichTextTurnWithEmotionalContext(
            text, detectedTone, personality, language
        )
        val parts = mutableListOf<JsonObject>()
        parts.add(buildJsonObject { put("text", enriched) })
        attachFreshVisionFrameIfPresent(parts)

        val isInternalSystemPrompt = text.startsWith("[System Notification]:") ||
            text.startsWith("[Background Auto-Reply Report]:")
        runnerScope?.launch {
            executePromptTurn(
                displayUserLog = if (isInternalSystemPrompt) null else "You: $text",
                userParts = parts,
                historySummaryText = text,
                turnToolsOverride = if (isTaskTurn && !isInternalSystemPrompt) DualModelRouter.actionToolsJson else null,
                preferPureTalk = !isTaskTurn || isInternalSystemPrompt
            )
        }
    }

    fun onAudioData(pcmData: ShortArray, length: Int) {
        if (!active || length <= 0) return
        val state = zoyaState.value
        val now = System.currentTimeMillis()
        if (state != ZoyaState.LISTENING || (lastNaturalTtsEndMs > 0L && (now - lastNaturalTtsEndMs) < 220L)) {
            resetAudioBuffers()
            return
        }

        val byteArray = ByteArray(length * 2)
        var sumSq = 0.0
        for (i in 0 until length) {
            val s = pcmData[i]
            val si = s.toInt()
            sumSq += s.toDouble() * s.toDouble()
            byteArray[i * 2] = (si and 0x00FF).toByte()
            byteArray[i * 2 + 1] = (si shr 8).toByte()
        }
        val rms = sqrt(sumSq / length.coerceAtLeast(1))

        var readyAudioToSend: ByteArray? = null
        synchronized(audioLock) {
            if (rms > 165.0) {
                consecutiveVoicedFrames++
                if (!speechActive) {
                    while (preRollFrames.size >= 16) {
                        preRollFrames.removeFirst()
                    }
                    preRollFrames.addLast(byteArray)
                    val neededFrames = if (rms >= 260.0) 3 else 4
                    if (consecutiveVoicedFrames >= neededFrames) {
                        speechActive = true
                        lastVoiceMs = now
                        while (preRollFrames.isNotEmpty()) {
                            val pre = preRollFrames.removeFirst()
                            speechBuffer.write(pre, 0, pre.size)
                        }
                    }
                } else {
                    lastVoiceMs = now
                    if (speechBuffer.size() < 640_000) {
                        speechBuffer.write(byteArray, 0, byteArray.size)
                    } else {
                        readyAudioToSend = speechBuffer.toByteArray()
                        speechBuffer.reset()
                        speechActive = false
                        consecutiveVoicedFrames = 0
                    }
                }
            } else {
                consecutiveVoicedFrames = 0
                if (speechActive) {
                    if (speechBuffer.size() < 640_000) {
                        speechBuffer.write(byteArray, 0, byteArray.size)
                    }
                    if ((now - lastVoiceMs) >= silenceWindowMs) {
                        val captured = speechBuffer.toByteArray()
                        speechBuffer.reset()
                        speechActive = false
                        // Require ~340ms+ of speech+padding (11,000 bytes at 16kHz PCM16) to ignore pops/clicks
                        if (captured.size >= 11_000) {
                            readyAudioToSend = captured
                        }
                    }
                } else {
                    while (preRollFrames.size >= 16) {
                        preRollFrames.removeFirst()
                    }
                    preRollFrames.addLast(byteArray)
                }
            }
        }

        val audioChunk = readyAudioToSend ?: return
        val wavBytes = AudioPcmUtils.wrapPcmAsWav(audioChunk)
        val wavBase64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
        val parts = mutableListOf<JsonObject>()
        val expressPrompt = if (currentPersonality == ZoyaPersonality.PROFESSIONAL) {
            "User spoke via microphone. Sense their tone and understand accurately. If the audio is faint noise, background chatter, or unclear murmurs, do NOT call any tool and ask briefly to repeat. Only execute a tool when clearly and explicitly requested, and reply crisply."
        } else {
            "User spoke via microphone. Sense the real emotion in their voice and understand accurately. If the audio is faint noise, background chatter, or unclear murmurs, do NOT call any tool and gently ask them to repeat. Only execute a tool when clearly and explicitly requested, and mirror their emotion with warm, heartfelt human feeling."
        }
        parts.add(buildJsonObject { put("text", expressPrompt) })
        parts.add(
            buildJsonObject {
                putJsonObject("inlineData") {
                    put("mimeType", "audio/wav")
                    put("data", wavBase64)
                }
            }
        )
        attachFreshVisionFrameIfPresent(parts)

        runnerScope?.launch {
            executePromptTurn(
                displayUserLog = "You: [Voice message]",
                userParts = parts,
                historySummaryText = "[User spoke a voice message]"
            )
        }
    }

    private fun attachFreshVisionFrameIfPresent(parts: MutableList<JsonObject>) {
        val frame = latestVisionJpeg ?: return
        val ageMs = System.currentTimeMillis() - latestVisionMs
        if (ageMs <= 6000L) {
            parts.add(
                buildJsonObject {
                    putJsonObject("inlineData") {
                        put("mimeType", "image/jpeg")
                        put("data", Base64.encodeToString(frame, Base64.NO_WRAP))
                    }
                }
            )
        }
    }

    private suspend fun executePromptTurn(
        displayUserLog: String?,
        userParts: List<JsonObject>,
        historySummaryText: String,
        turnToolsOverride: JsonObject? = toolsJson,
        preferPureTalk: Boolean = false
    ) {
        val generation = streamGeneration.incrementAndGet()
        turnMutex.withLock {
            if (!active || streamGeneration.get() != generation) return
            if (!displayUserLog.isNullOrBlank()) {
                onLogMessage(displayUserLog)
            }
            zoyaState.value = ZoyaState.THINKING

            val workingContents = mutableListOf<JsonObject>()
            synchronized(historyLock) {
                workingContents.addAll(conversationHistory.takeLast(12))
            }
            workingContents.add(
                buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        userParts.forEach { add(it) }
                    }
                }
            )

            var finalReplyText = ""
            var alreadyStreamedVoice = false
            var toolSteps = 0

            while (active && streamGeneration.get() == generation && toolSteps < 5) {
                val streamResult = callStreamingGenerateContent(
                    contents = workingContents,
                    generation = generation,
                    turnTools = turnToolsOverride,
                    preferPureTalk = preferPureTalk
                )
                val turnResult = streamResult.getOrElse { err ->
                    if (streamGeneration.get() == generation) {
                        Log.e("GeminiStreamRunner", "Gemini streaming failed: ${err.message}")
                        onLogMessage("Gemini Stream Error: ${err.message}")
                        if (active) {
                            zoyaState.value = ZoyaState.LISTENING
                        }
                    }
                    return
                }

                if (turnResult.rawParts.isEmpty()) {
                    break
                }

                workingContents.add(
                    buildJsonObject {
                        put("role", "model")
                        putJsonArray("parts") {
                            turnResult.rawParts.forEach { add(it) }
                        }
                    }
                )

                if (turnResult.functionCalls.isEmpty()) {
                    finalReplyText = turnResult.fullText
                    alreadyStreamedVoice = turnResult.streamedToTts
                    break
                }

                val responseParts = mutableListOf<JsonObject>()
                for (fc in turnResult.functionCalls) {
                    val fnName = fc["name"]?.jsonPrimitive?.content ?: continue
                    val fnArgs = fc["args"]?.jsonObject ?: buildJsonObject { }
                    val toolResult = if (fnName == "delegatePhoneTask") {
                        val taskCmd = fnArgs["taskCommand"]?.jsonPrimitive?.content.orEmpty()
                        val recentSnippets = synchronized(historyLock) {
                            conversationHistory.takeLast(4).mapNotNull { item ->
                                item["parts"]?.jsonArray?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.content
                            }
                        }
                        try {
                            DualModelRouter.executeActionTask(
                                context = context,
                                apiKey = apiKey,
                                taskCommand = taskCmd,
                                toolEngine = toolEngine,
                                recentContext = recentSnippets
                            )
                        } catch (e: Exception) {
                            "Action router error: ${e.message}"
                        }
                    } else {
                        try {
                            toolEngine.execute(fnName, fnArgs)
                        } catch (e: Exception) {
                            "Error executing $fnName: ${e.message}"
                        }
                    }
                    responseParts.add(
                        buildJsonObject {
                            putJsonObject("functionResponse") {
                                put("name", fnName)
                                putJsonObject("response") {
                                    put("result", toolResult)
                                }
                            }
                        }
                    )
                }

                workingContents.add(
                    buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            responseParts.forEach { add(it) }
                        }
                    }
                )
                toolSteps += 1
            }

            if (!active || streamGeneration.get() != generation) return

            val cleanReply = cleanTextForTts(finalReplyText)
            if (cleanReply.isNotEmpty()) {
                synchronized(historyLock) {
                    conversationHistory.add(
                        buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", historySummaryText) })
                            }
                        }
                    )
                    conversationHistory.add(
                        buildJsonObject {
                            put("role", "model")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", cleanReply) })
                            }
                        }
                    )
                    while (conversationHistory.size > 16) {
                        conversationHistory.removeAt(0)
                    }
                }
                onLogMessage("Zoya: $cleanReply")
                if (!alreadyStreamedVoice) {
                    speakSingleResponse(cleanReply)
                }
            } else if (!alreadyStreamedVoice) {
                zoyaState.value = ZoyaState.LISTENING
            }
        }
    }

    private suspend fun callStreamingGenerateContent(
        contents: List<JsonObject>,
        generation: Long,
        turnTools: JsonObject? = toolsJson,
        preferPureTalk: Boolean = false
    ): Result<StreamTurnResult> = withContext(Dispatchers.IO) {
        val isAq = VoicePreviewPlayer.isAqApiKey(apiKey)
        val allowTools = turnTools != null
        val defaultAttempts = buildList {
            if (isAq) {
                if (!allowTools && preferPureTalk) {
                    add(StreamAttempt("gemini", "gemini-2.5-flash-lite", includeThinking = false, includeTools = false))
                }
                add(StreamAttempt("gemini", "gemini-2.5-flash", includeThinking = true, includeTools = allowTools))
                add(StreamAttempt("vertex", "gemini-2.5-flash", includeThinking = true, includeTools = allowTools))
                add(StreamAttempt("gemini", "gemini-2.5-flash", includeThinking = false, includeTools = allowTools))
                add(StreamAttempt("vertex", "gemini-2.5-flash", includeThinking = false, includeTools = allowTools))
                add(StreamAttempt("vertex", "gemini-2.0-flash", includeThinking = false, includeTools = allowTools))
                add(StreamAttempt("vertex", "gemini-2.0-flash", includeThinking = false, includeTools = false))
            } else {
                if (!allowTools && preferPureTalk) {
                    add(StreamAttempt("gemini", "gemini-2.5-flash-lite", includeThinking = false, includeTools = false))
                }
                add(StreamAttempt("gemini", "gemini-2.5-flash", includeThinking = true, includeTools = allowTools))
                add(StreamAttempt("gemini", "gemini-2.5-flash", includeThinking = false, includeTools = allowTools))
                add(StreamAttempt("gemini", "gemini-2.0-flash", includeThinking = false, includeTools = allowTools))
                add(StreamAttempt("gemini", "gemini-2.0-flash", includeThinking = false, includeTools = false))
            }
        }
        val cached = cachedWorkingAttempt?.takeIf { it.includeTools == allowTools }
        val attempts = if (cached != null) {
            listOf(cached) + defaultAttempts.filterNot { it == cached }
        } else {
            defaultAttempts
        }

        var lastError: Throwable? = null
        for (attempt in attempts) {
            if (!active || streamGeneration.get() != generation) {
                return@withContext Result.failure(IllegalStateException("Stream interrupted"))
            }
            val payload = buildJsonObject {
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", systemPrompt) })
                    }
                }
                putJsonArray("contents") {
                    contents.forEach { add(it) }
                }
                if (attempt.includeTools && turnTools != null) {
                    putJsonArray("tools") {
                        add(turnTools)
                    }
                }
                putJsonObject("generationConfig") {
                    put("temperature", 0.65)
                    put("maxOutputTokens", 240)
                    if (attempt.includeThinking) {
                        putJsonObject("thinkingConfig") {
                            put("thinkingBudget", 0)
                        }
                    }
                }
            }

            val req = AudioPcmUtils.buildGeminiRestStreamRequest(
                endpointMode = attempt.endpointMode,
                modelId = attempt.modelId,
                apiKey = apiKey,
                jsonBody = payload.toString()
            )

            try {
                val call = httpClient.newCall(req)
                activeHttpCall = call
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty()
                        val errMsg = extractApiError(errBody) ?: "HTTP ${resp.code}"
                        lastError = IllegalStateException("(${attempt.endpointMode}/${attempt.modelId}) $errMsg")
                        if (!isAq && (resp.code == 401 || resp.code == 403)) {
                            return@withContext Result.failure(lastError!!)
                        }
                        return@use
                    }

                    cachedWorkingAttempt = attempt
                    val reader = resp.body?.charStream()?.buffered()
                        ?: return@withContext Result.failure(IllegalStateException("Empty stream body"))

                    val fullText = StringBuilder()
                    val clauseBuffer = StringBuilder()
                    val rawParts = mutableListOf<JsonObject>()
                    val functionCalls = mutableListOf<JsonObject>()
                    var firstClauseQueued = false
                    var lastFinalUtteranceId = ""
                    streamCompletedForTurn = false

                    reader.useLines { lines ->
                        for (rawLine in lines) {
                            if (!active || streamGeneration.get() != generation) break
                            if (!rawLine.startsWith("data:")) continue
                            val dataPayload = rawLine.removePrefix("data:").trim()
                            if (dataPayload.isEmpty() || dataPayload == "[DONE]") continue

                            val eventObj = runCatching {
                                json.parseToJsonElement(dataPayload).jsonObject
                            }.getOrNull() ?: continue

                            val modelParts = eventObj["candidates"]
                                ?.jsonArray?.firstOrNull()
                                ?.jsonObject?.get("content")
                                ?.jsonObject?.get("parts")
                                ?.jsonArray ?: continue

                            for (el in modelParts) {
                                val partObj = el.jsonObject
                                rawParts.add(partObj)
                                partObj["functionCall"]?.jsonObject?.let { fc ->
                                    functionCalls.add(fc)
                                    if (firstClauseQueued) {
                                        synchronized(ttsLock) { runCatching { tts?.stop() } }
                                        firstClauseQueued = false
                                        lastFinalUtteranceId = ""
                                        activeFinalUtteranceId = ""
                                    }
                                }
                                val deltaText = partObj["text"]?.jsonPrimitive?.content
                                if (!deltaText.isNullOrEmpty()) {
                                    fullText.append(deltaText)
                                    // Stream clause-by-clause into TTS immediately when no tool call is present
                                    if (functionCalls.isEmpty()) {
                                        clauseBuffer.append(deltaText)
                                        var nextClause = popReadySpeechClause(clauseBuffer, flushRemaining = false)
                                        while (nextClause != null) {
                                            val queuedId = enqueueStreamingSpeechClause(
                                                clause = nextClause,
                                                isFirstClause = !firstClauseQueued,
                                                isFinalClause = false
                                            )
                                            if (queuedId != null) {
                                                firstClauseQueued = true
                                                lastFinalUtteranceId = queuedId
                                            }
                                            nextClause = popReadySpeechClause(clauseBuffer, flushRemaining = false)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!active || streamGeneration.get() != generation) {
                        return@withContext Result.failure(IllegalStateException("Stream cancelled"))
                    }

                    // Flush remaining tail text if this turn produced spoken text (no tool calls)
                    if (functionCalls.isEmpty()) {
                        val tailClause = popReadySpeechClause(clauseBuffer, flushRemaining = true)
                        if (tailClause != null) {
                            val queuedId = enqueueStreamingSpeechClause(
                                clause = tailClause,
                                isFirstClause = !firstClauseQueued,
                                isFinalClause = true
                            )
                            if (queuedId != null) {
                                firstClauseQueued = true
                                lastFinalUtteranceId = queuedId
                            }
                        } else if (lastFinalUtteranceId.isNotEmpty()) {
                            activeFinalUtteranceId = lastFinalUtteranceId
                        }
                    }
                    streamCompletedForTurn = true
                    if (firstClauseQueued) {
                        armStreamingTtsWatchdog(generation, fullText.length)
                    }

                    return@withContext Result.success(
                        StreamTurnResult(
                            fullText = fullText.toString().trim(),
                            rawParts = rawParts,
                            functionCalls = functionCalls,
                            streamedToTts = firstClauseQueued
                        )
                    )
                }
            } catch (e: Exception) {
                lastError = e
            } finally {
                activeHttpCall = null
            }
        }
        Result.failure(lastError ?: IllegalStateException("Gemini streaming request failed"))
    }

    private fun popReadySpeechClause(buffer: StringBuilder, flushRemaining: Boolean): String? {
        val raw = buffer.toString()
        if (raw.isBlank()) {
            if (flushRemaining) buffer.clear()
            return null
        }

        if (flushRemaining) {
            buffer.clear()
            return cleanTextForTts(raw).takeIf { it.isNotEmpty() }
        }

        // Wait for complete natural sentences or long breath pauses so TTS flows smoothly without staccato breaks
        for (i in raw.indices) {
            val ch = raw[i]
            val atEnd = i == raw.lastIndex
            val followedBySpace = !atEnd && raw[i + 1].isWhitespace()
            if ((ch == '.' || ch == '!' || ch == '?' || ch == '।' || ch == '\n') && (followedBySpace || atEnd) && i >= 18) {
                val slice = raw.substring(0, i + 1)
                buffer.delete(0, i + 1)
                return cleanTextForTts(slice).takeIf { it.isNotEmpty() }
            }
            if ((ch == ',' || ch == ';' || ch == ':' || ch == '—') && (followedBySpace || atEnd) && i >= 52) {
                val slice = raw.substring(0, i + 1)
                buffer.delete(0, i + 1)
                return cleanTextForTts(slice).takeIf { it.isNotEmpty() }
            }
        }

        // Fallback split at word boundary if a single sentence runs very long
        if (raw.length >= 115) {
            val splitIdx = raw.lastIndexOf(' ', startIndex = 110)
            if (splitIdx >= 48) {
                val slice = raw.substring(0, splitIdx)
                buffer.delete(0, splitIdx + 1)
                return cleanTextForTts(slice).takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private suspend fun ensureTtsReady(): TextToSpeech? {
        var waitedMs = 0L
        while (active && !ttsReady && waitedMs < 1400L) {
            val hasEngine = synchronized(ttsLock) { tts != null }
            if (!hasEngine) break
            delay(45L)
            waitedMs += 45L
        }
        return synchronized(ttsLock) { if (ttsReady) tts else null }
    }

    private suspend fun enqueueStreamingSpeechClause(
        clause: String,
        isFirstClause: Boolean,
        isFinalClause: Boolean
    ): String? {
        val currentTts = ensureTtsReady() ?: return null
        if (!active || clause.isBlank()) return null

        val spokenClause = VoiceConfigManager.applyPhoneticNameToTtsText(context, clause)
        val clauseTone = EmotionalContextHandler.detectTone(clause)
        val effectiveTone = if (clauseTone != EmotionalTone.NEUTRAL) clauseTone else currentDetectedTone
        if (clauseTone != EmotionalTone.NEUTRAL) {
            currentDetectedTone = clauseTone
            onEmotionDetected(clauseTone)
        }
        val prosody = EmotionalContextHandler.resolveProsodyProfile(currentPersonality, effectiveTone)
        val userRateScale = VoiceConfigManager.getTtsRateMultiplier(context)
        val finalRate = (prosody.speechRate * userRateScale).coerceIn(0.80f, 1.30f)

        val hasBengaliScript = spokenClause.any { it in '\u0980'..'\u09FF' }
        val utteranceId = UUID.randomUUID().toString()
        if (isFinalClause) {
            activeFinalUtteranceId = utteranceId
        }
        zoyaState.value = ZoyaState.SPEAKING

        synchronized(ttsLock) {
            if (tts !== currentTts || !active) return null
            if (lastSelectedTtsBengali != hasBengaliScript) {
                runCatching {
                    VoicePreviewPlayer.selectNaturalFemaleVoice(
                        engine = currentTts,
                        preferNetwork = true,
                        hasBengaliScript = hasBengaliScript
                    )
                }
                lastSelectedTtsBengali = hasBengaliScript
            }
            currentTts.setSpeechRate(finalRate)
            currentTts.setPitch(prosody.pitch)
            val queueMode = if (isFirstClause) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val result = currentTts.speak(spokenClause, queueMode, Bundle(), utteranceId)
            if (result == TextToSpeech.ERROR) {
                return null
            }
        }
        return utteranceId
    }

    private fun armStreamingTtsWatchdog(generation: Long, totalChars: Int) {
        ttsWatchdogJob?.cancel()
        val maxWaitMs = (totalChars * 80L + 1800L).coerceIn(2200L, 18000L)
        ttsWatchdogJob = runnerScope?.launch {
            delay(750L)
            var elapsed = 750L
            while (active && streamGeneration.get() == generation && zoyaState.value == ZoyaState.SPEAKING && elapsed < maxWaitMs) {
                val speakingNow = synchronized(ttsLock) {
                    try { tts?.isSpeaking == true } catch (_: Exception) { false }
                }
                if (!speakingNow && streamCompletedForTurn) {
                    break
                }
                delay(200L)
                elapsed += 200L
            }
            if (active && streamGeneration.get() == generation && zoyaState.value == ZoyaState.SPEAKING) {
                lastNaturalTtsEndMs = System.currentTimeMillis()
                zoyaState.value = ZoyaState.LISTENING
            }
        }
    }

    private suspend fun speakSingleResponse(text: String) {
        val currentTts = ensureTtsReady()
        if (!active || currentTts == null) {
            lastNaturalTtsEndMs = System.currentTimeMillis()
            if (active) zoyaState.value = ZoyaState.LISTENING
            return
        }
        streamCompletedForTurn = true
        val queuedId = enqueueStreamingSpeechClause(
            clause = text,
            isFirstClause = true,
            isFinalClause = true
        )
        if (queuedId == null) {
            lastNaturalTtsEndMs = System.currentTimeMillis()
            if (active) zoyaState.value = ZoyaState.LISTENING
            return
        }
        armStreamingTtsWatchdog(streamGeneration.get(), text.length)
    }

    private fun extractApiError(body: String): String? {
        return try {
            json.parseToJsonElement(body).jsonObject["error"]
                ?.jsonObject?.get("message")
                ?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
    }

    private fun initTts(personality: ZoyaPersonality, language: ZoyaLanguage) {
        shutdownTts()
        val appContext = context.applicationContext
        var createdEngine: TextToSpeech? = null
        val listener = TextToSpeech.OnInitListener { status ->
            val engineRef = createdEngine ?: synchronized(ttsLock) { tts } ?: return@OnInitListener
            if (!active || synchronized(ttsLock) { tts !== engineRef }) {
                runCatching { engineRef.shutdown() }
                return@OnInitListener
            }
            if (status == TextToSpeech.SUCCESS) {
                val hasBengaliPreference = language == ZoyaLanguage.BANGLA
                VoicePreviewPlayer.selectNaturalFemaleVoice(
                    engine = engineRef,
                    preferNetwork = true,
                    hasBengaliScript = hasBengaliPreference
                )
                lastSelectedTtsBengali = hasBengaliPreference
                val initialProsody = EmotionalContextHandler.resolveProsodyProfile(personality, currentDetectedTone)
                val initialRate = (initialProsody.speechRate * VoiceConfigManager.getTtsRateMultiplier(context))
                    .coerceIn(0.80f, 1.30f)
                engineRef.setSpeechRate(initialRate)
                engineRef.setPitch(initialProsody.pitch)
                engineRef.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                engineRef.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (active) {
                            zoyaState.value = ZoyaState.SPEAKING
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        if (streamCompletedForTurn && (utteranceId == null || utteranceId == activeFinalUtteranceId || activeFinalUtteranceId.isEmpty())) {
                            ttsWatchdogJob?.cancel()
                            lastNaturalTtsEndMs = System.currentTimeMillis()
                            if (active && zoyaState.value == ZoyaState.SPEAKING) {
                                zoyaState.value = ZoyaState.LISTENING
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (streamCompletedForTurn && (utteranceId == null || utteranceId == activeFinalUtteranceId || activeFinalUtteranceId.isEmpty())) {
                            ttsWatchdogJob?.cancel()
                            lastNaturalTtsEndMs = System.currentTimeMillis()
                            if (active && zoyaState.value == ZoyaState.SPEAKING) {
                                zoyaState.value = ZoyaState.LISTENING
                            }
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (streamCompletedForTurn && (utteranceId == null || utteranceId == activeFinalUtteranceId || activeFinalUtteranceId.isEmpty())) {
                            ttsWatchdogJob?.cancel()
                            lastNaturalTtsEndMs = System.currentTimeMillis()
                            if (active && zoyaState.value == ZoyaState.SPEAKING) {
                                zoyaState.value = ZoyaState.LISTENING
                            }
                        }
                    }
                })
                ttsReady = true
            } else {
                Log.w("GeminiStreamRunner", "TextToSpeech init failed with status=$status")
                ttsReady = false
            }
        }
        createdEngine = runCatching {
            TextToSpeech(appContext, listener, "com.google.android.tts")
        }.getOrElse {
            runCatching { TextToSpeech(appContext, listener) }.getOrNull()
        }
        synchronized(ttsLock) {
            tts = createdEngine
        }
    }

    private fun shutdownTts() {
        ttsWatchdogJob?.cancel()
        ttsWatchdogJob = null
        ttsReady = false
        lastSelectedTtsBengali = null
        activeFinalUtteranceId = ""
        synchronized(ttsLock) {
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {}
            tts = null
        }
    }

    private fun resetAudioBuffers() {
        synchronized(audioLock) {
            preRollFrames.clear()
            speechBuffer.reset()
            speechActive = false
            consecutiveVoicedFrames = 0
            lastVoiceMs = 0L
        }
    }

    private fun cleanTextForTts(raw: String): String {
        return raw
            .replace(Regex("[*_`#]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
