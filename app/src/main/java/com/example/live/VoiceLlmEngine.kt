package com.example.live

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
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
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class VoiceConversationTurn(
    val role: String, // "user" or "model"
    val text: String
)

data class LlmTurnOutput(
    val fullReplyText: String,
    val modelUsed: String,
    val toolCalled: Boolean
)

/**
 * Splits streaming text tokens into natural, low-latency speakable sentences so the first
 * sentence reaches TTS immediately while remaining tokens continue streaming from Gemini 3.8 Flash.
 */
class VoiceSentenceChunker {
    private val buffer = StringBuilder()

    fun appendDelta(delta: String): List<String> {
        if (delta.isEmpty()) return emptyList()
        buffer.append(delta)
        val ready = mutableListOf<String>()
        while (true) {
            val idx = findSplitIndex(buffer)
            if (idx <= 0) break
            val sentence = buffer.substring(0, idx).trim()
            buffer.delete(0, idx)
            if (sentence.isNotEmpty()) {
                ready.add(sentence)
            }
        }
        return ready
    }

    fun flushRemaining(): String? {
        val rem = buffer.toString().trim()
        buffer.clear()
        return rem.ifEmpty { null }
    }

    fun snapshot(): String = buffer.toString().trim()

    fun clear() {
        buffer.clear()
    }

    private fun findSplitIndex(sb: StringBuilder): Int {
        val len = sb.length
        for (i in 0 until len) {
            val c = sb[i]
            val isSentenceEnd = c == '।' || c == '!' || c == '?' || c == '\n' ||
                (c == '.' && isRealSentencePeriod(sb, i))
            if (isSentenceEnd && i >= 6) {
                return i + 1
            }
        }
        // If a very long clause builds up without terminal punctuation, split softly at a comma/semicolon
        if (len >= 95) {
            for (i in 52 until len) {
                val c = sb[i]
                if (c == ',' || c == ';' || c == '—') {
                    return i + 1
                }
            }
        }
        return -1
    }

    private fun isRealSentencePeriod(sb: StringBuilder, idx: Int): Boolean {
        val prev = if (idx > 0) sb[idx - 1] else ' '
        val next = if (idx + 1 < sb.length) sb[idx + 1] else ' '
        // Avoid splitting numbers like 3.8 or abbreviations if next char isn't whitespace/end
        if (prev.isDigit() && next.isDigit()) return false
        if (idx + 1 < sb.length && !next.isWhitespace()) return false
        return true
    }
}

interface LlmTransport {
    fun streamSse(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String,
        onCallCreated: (Call?) -> Unit,
        onLine: (String) -> Unit
    ): Int

    fun generateSync(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String,
        onCallCreated: (Call?) -> Unit
    ): Pair<Int, String>
}

/**
 * Conversational + Tool-Calling Voice LLM Engine powered primarily by `gemini-3.8-flash`
 * (with `gemini-2.5-flash` fallback), supporting multi-turn conversation history,
 * incremental SSE sentence streaming, vision frames, and Zoya's full device toolset.
 */
class VoiceLlmEngine(
    private val context: Context,
    private val httpClient: OkHttpClient = defaultClient,
    private val transport: LlmTransport? = null
) {
    companion object {
        private const val TAG = "ZoyaVoiceLlm"
        const val PRIMARY_LLM_MODEL = "gemini-3.8-flash"
        private const val FALLBACK_LLM_MODEL = "gemini-2.5-flash"
        private val MODEL_CHAIN = listOf(
            PRIMARY_LLM_MODEL,
            "gemini-3.5-flash-lite",
            FALLBACK_LLM_MODEL,
            "gemini-3-flash-preview",
            "gemini-2.5-flash-lite",
            "gemini-2.0-flash"
        )
        private const val MAX_HISTORY_TURNS = 24
        private const val VISION_FRAME_TTL_MS = 15_000L

        @Volatile
        private var cachedModelKey: String = ""

        @Volatile
        private var cachedWorkingModel: String = ""

        @Volatile
        private var cachedEndpointKey: String = ""

        @Volatile
        private var cachedEndpointMode: String = ""

        internal fun resetEndpointCacheForTest() {
            cachedModelKey = ""
            cachedWorkingModel = ""
            cachedEndpointKey = ""
            cachedEndpointMode = ""
        }

        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .build()
        }

        private val json = Json { ignoreUnknownKeys = true }

        fun parseSseChunk(dataPayload: String): ParsedSseChunk {
            if (dataPayload.isBlank() || dataPayload == "[DONE]") return ParsedSseChunk()
            return runCatching {
                val root = json.parseToJsonElement(dataPayload).jsonObject
                val parts = root["candidates"]
                    ?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("content")
                    ?.jsonObject?.get("parts")
                    ?.jsonArray
                    ?: return ParsedSseChunk()

                val textDelta = StringBuilder()
                val toolCalls = mutableListOf<JsonObject>()
                for (partEl in parts) {
                    val part = partEl.jsonObject
                    val t = part["text"]?.jsonPrimitive?.content.orEmpty()
                    if (t.isNotEmpty()) {
                        textDelta.append(t)
                    }
                    part["functionCall"]?.jsonObject?.let { fc ->
                        toolCalls.add(fc)
                    }
                }
                ParsedSseChunk(
                    textDelta = textDelta.toString(),
                    functionCalls = toolCalls
                )
            }.getOrElse { ParsedSseChunk() }
        }
    }

    data class ParsedSseChunk(
        val textDelta: String = "",
        val functionCalls: List<JsonObject> = emptyList()
    )

    private val historyLock = Any()
    private val history = mutableListOf<VoiceConversationTurn>()
    private val activeCallRef = AtomicReference<Call?>(null)

    @Volatile
    private var latestVisionJpeg: ByteArray? = null

    @Volatile
    private var latestVisionTimestampMs: Long = 0L

    fun attachVisionFrame(jpegBytes: ByteArray) {
        if (jpegBytes.isEmpty()) return
        latestVisionJpeg = jpegBytes
        latestVisionTimestampMs = System.currentTimeMillis()
    }

    fun clearVisionFrame() {
        latestVisionJpeg = null
        latestVisionTimestampMs = 0L
    }

    fun clearHistory() {
        synchronized(historyLock) {
            history.clear()
        }
    }

    fun historySnapshot(): List<VoiceConversationTurn> {
        synchronized(historyLock) {
            return history.toList()
        }
    }

    /**
     * Records a partial assistant reply when the user interrupts Zoya mid-speech,
     * preserving natural conversational continuity across interruptions.
     */
    fun recordInterruptedExchange(userText: String, partialAssistantReply: String) {
        val cleanUser = userText.trim()
        val cleanModel = partialAssistantReply.trim()
        if (cleanUser.isEmpty() && cleanModel.isEmpty()) return
        synchronized(historyLock) {
            if (cleanUser.isNotEmpty()) {
                val last = history.lastOrNull()
                if (last == null || last.role != "user" || last.text != cleanUser) {
                    history.add(VoiceConversationTurn(role = "user", text = cleanUser))
                }
            }
            if (cleanModel.isNotEmpty()) {
                history.add(VoiceConversationTurn(role = "model", text = "$cleanModel [interrupted by user]"))
            }
            trimHistoryLocked()
        }
    }

    fun cancelActive() {
        activeCallRef.getAndSet(null)?.let { call ->
            runCatching { call.cancel() }
        }
    }

    suspend fun generateStreamingTurn(
        apiKey: String,
        systemInstruction: String,
        userDisplayText: String,
        enrichedPromptText: String,
        toolEngine: ToolExecutionEngine,
        recentMessages: List<String>,
        allowTools: Boolean = true,
        isCancelled: () -> Boolean,
        onSentenceReady: suspend (String) -> Unit,
        onTextDelta: (String) -> Unit = {}
    ): LlmTurnOutput? {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        if (!VoicePreviewPlayer.isValidGeminiKey(cleanedKey)) return null

        val attachedFrame = latestVisionJpeg?.takeIf {
            (System.currentTimeMillis() - latestVisionTimestampMs) <= VISION_FRAME_TTL_MS
        }

        // Fast local path: if clearly a direct device automation phrase, run 0ms local executor first
        if (allowTools && DualModelRouter.isLikelyDeviceTask(userDisplayText)) {
            val fastResult = runCatching {
                DualModelRouter.tryFastExecuteDeviceCommand(userDisplayText, toolEngine)
            }.getOrNull()
            if (!fastResult.isNullOrBlank()) {
                val fastPrompt = "$enrichedPromptText\n[Device Action Already Executed Result: $fastResult. Confirm briefly and naturally to the user in 1 short sentence.]"
                return runConversationalStreamOnly(
                    apiKey = cleanedKey,
                    systemInstruction = systemInstruction,
                    userHistoryText = userDisplayText,
                    promptText = fastPrompt,
                    visionJpeg = attachedFrame,
                    includeTools = false,
                    toolCalled = true,
                    isCancelled = isCancelled,
                    onSentenceReady = onSentenceReady,
                    onTextDelta = onTextDelta
                )
            }
        }

        // When prompt looks like a device task, memory save, or follow-up clarification, allow full tool-calling execution
        val shouldAttachTools = allowTools && DualModelRouter.shouldAttachToolsForTurn(userDisplayText, recentMessages)
        if (shouldAttachTools) {
            return runToolAwareTurn(
                apiKey = cleanedKey,
                systemInstruction = systemInstruction,
                userDisplayText = userDisplayText,
                promptText = enrichedPromptText,
                visionJpeg = attachedFrame,
                toolEngine = toolEngine,
                recentMessages = recentMessages,
                isCancelled = isCancelled,
                onSentenceReady = onSentenceReady,
                onTextDelta = onTextDelta
            )
        }

        // Default: ultra-fast SSE streaming response from gemini-3.8-flash
        return runConversationalStreamOnly(
            apiKey = cleanedKey,
            systemInstruction = systemInstruction,
            userHistoryText = userDisplayText,
            promptText = enrichedPromptText,
            visionJpeg = attachedFrame,
            includeTools = false,
            toolCalled = false,
            isCancelled = isCancelled,
            onSentenceReady = onSentenceReady,
            onTextDelta = onTextDelta
        )
    }

    private fun orderedModelsForKey(apiKey: String): List<String> = buildList {
        if (cachedModelKey == apiKey && cachedWorkingModel.isNotBlank()) {
            add(cachedWorkingModel)
        }
        for (m in MODEL_CHAIN) {
            if (m !in this) add(m)
        }
    }

    private fun orderedEndpointsForKey(apiKey: String): List<String> {
        val isAq = VoicePreviewPlayer.isAqApiKey(apiKey)
        if (!isAq) return listOf("gemini")
        return if (cachedEndpointKey == apiKey && cachedEndpointMode == "vertex") {
            listOf("vertex", "gemini")
        } else {
            listOf("gemini", "vertex")
        }
    }

    private suspend fun runConversationalStreamOnly(
        apiKey: String,
        systemInstruction: String,
        userHistoryText: String,
        promptText: String,
        visionJpeg: ByteArray?,
        includeTools: Boolean,
        toolCalled: Boolean,
        isCancelled: () -> Boolean,
        onSentenceReady: suspend (String) -> Unit,
        onTextDelta: (String) -> Unit
    ): LlmTurnOutput? {
        val endpoints = orderedEndpointsForKey(apiKey)
        val models = orderedModelsForKey(apiKey)

        val fullReply = StringBuilder()
        val chunker = VoiceSentenceChunker()

        for (endpointMode in endpoints) {
            var authRejected = false
            for (modelId in models) {
                if (isCancelled()) return null
                val includeThinkingFirst = modelId == FALLBACK_LLM_MODEL
                val attemptThinkingFlags = if (includeThinkingFirst) listOf(true, false) else listOf(false)

                for (includeThinking in attemptThinkingFlags) {
                    if (isCancelled()) return null
                    fullReply.clear()
                    chunker.clear()
                    val capturedCalls = mutableListOf<JsonObject>()
                    val sentenceChannel = Channel<String>(Channel.UNLIMITED)

                    val requestBody = buildGeneratePayload(
                        systemInstruction = systemInstruction,
                        promptText = promptText,
                        visionJpeg = visionJpeg,
                        includeTools = includeTools,
                        includeThinkingDisable = includeThinking
                    )

                    val code = coroutineScope {
                        val consumerJob = launch {
                            for (sentence in sentenceChannel) {
                                if (isCancelled()) break
                                onSentenceReady(sentence)
                            }
                        }

                        val httpCode = executeSse(
                            endpointMode = endpointMode,
                            modelId = modelId,
                            apiKey = apiKey,
                            jsonBody = requestBody
                        ) { line ->
                            if (isCancelled()) return@executeSse
                            if (!line.startsWith("data:")) return@executeSse
                            val data = line.removePrefix("data:").trim()
                            val parsed = parseSseChunk(data)
                            if (parsed.functionCalls.isNotEmpty()) {
                                capturedCalls.addAll(parsed.functionCalls)
                            }
                            if (parsed.textDelta.isNotEmpty()) {
                                fullReply.append(parsed.textDelta)
                                onTextDelta(parsed.textDelta)
                                for (ready in chunker.appendDelta(parsed.textDelta)) {
                                    sentenceChannel.trySend(ready)
                                }
                            }
                        }

                        if (httpCode in 200..299 && fullReply.isNotEmpty() && !isCancelled()) {
                            chunker.flushRemaining()?.let { tail ->
                                sentenceChannel.trySend(tail)
                            }
                        }
                        sentenceChannel.close()
                        consumerJob.join()
                        httpCode
                    }

                    if (code in 200..299 && fullReply.isNotEmpty()) {
                        cachedEndpointKey = apiKey
                        cachedEndpointMode = endpointMode
                        cachedModelKey = apiKey
                        cachedWorkingModel = modelId
                        val finalText = fullReply.toString().trim()
                        if (!isCancelled() && finalText.isNotEmpty()) {
                            appendExchangeToHistory(userHistoryText, finalText)
                        }
                        return LlmTurnOutput(
                            fullReplyText = finalText,
                            modelUsed = modelId,
                            toolCalled = toolCalled || capturedCalls.isNotEmpty()
                        )
                    }
                    Log.w(TAG, "LLM stream $modelId ($endpointMode, thinking=$includeThinking) failed HTTP $code")
                    if (code == 401 || code == 403) {
                        authRejected = true
                        break
                    }
                    if (code != 400) break
                }
                if (authRejected) break
            }
        }
        return null
    }

    private suspend fun runToolAwareTurn(
        apiKey: String,
        systemInstruction: String,
        userDisplayText: String,
        promptText: String,
        visionJpeg: ByteArray?,
        toolEngine: ToolExecutionEngine,
        recentMessages: List<String>,
        isCancelled: () -> Boolean,
        onSentenceReady: suspend (String) -> Unit,
        onTextDelta: (String) -> Unit
    ): LlmTurnOutput? {
        val endpoints = orderedEndpointsForKey(apiKey)
        val models = orderedModelsForKey(apiKey)

        val turnContents = buildBaseContentsJson(promptText, visionJpeg).toMutableList()
        var invokedAnyTool = false

        for (step in 0..3) {
            if (isCancelled()) return null
            var stepResponseJson: String? = null
            var usedModel = PRIMARY_LLM_MODEL
            for (endpointMode in endpoints) {
                var authRejected = false
                for (modelId in models) {
                    if (isCancelled()) return null
                    val includeThinkingFirst = modelId == FALLBACK_LLM_MODEL
                    val attemptThinkingFlags = if (includeThinkingFirst) listOf(true, false) else listOf(false)
                    for (includeThinking in attemptThinkingFlags) {
                        if (isCancelled()) return null
                        val payload = buildJsonObject {
                            putJsonObject("systemInstruction") {
                                putJsonArray("parts") {
                                    add(buildJsonObject { put("text", systemInstruction) })
                                }
                            }
                            putJsonArray("contents") {
                                turnContents.forEach { add(it) }
                            }
                            putJsonArray("tools") {
                                add(DualModelRouter.allLiveToolsJson)
                            }
                            putJsonObject("generationConfig") {
                                put("temperature", 0.72)
                                put("maxOutputTokens", 380)
                                if (includeThinking) {
                                    putJsonObject("thinkingConfig") {
                                        put("thinkingBudget", 0)
                                    }
                                }
                            }
                        }.toString()

                        val (code, body) = executeSync(endpointMode, modelId, apiKey, payload)
                        if (code in 200..299 && body.isNotBlank()) {
                            cachedEndpointKey = apiKey
                            cachedEndpointMode = endpointMode
                            cachedModelKey = apiKey
                            cachedWorkingModel = modelId
                            stepResponseJson = body
                            usedModel = modelId
                            break
                        }
                        Log.w(TAG, "LLM tool turn $modelId ($endpointMode, thinking=$includeThinking) failed HTTP $code: ${body.take(120)}")
                        if (code == 401 || code == 403) {
                            authRejected = true
                            break
                        }
                        if (code != 400) break
                    }
                    if (stepResponseJson != null || authRejected) break
                }
                if (stepResponseJson != null) break
            }

            if (stepResponseJson == null) return null

            val root = runCatching { json.parseToJsonElement(stepResponseJson).jsonObject }.getOrNull() ?: return null
            val contentObj = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject?.get("content")?.jsonObject
                ?: return null
            val parts = contentObj["parts"]?.jsonArray.orEmpty()

            val functionCalls = parts.mapNotNull { it.jsonObject["functionCall"]?.jsonObject }
            val textParts = parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }.joinToString(" ").trim()

            if (functionCalls.isEmpty()) {
                if (textParts.isNotEmpty()) {
                    onTextDelta(textParts)
                    val chunker = VoiceSentenceChunker()
                    for (sentence in chunker.appendDelta(textParts)) {
                        if (isCancelled()) return null
                        onSentenceReady(sentence)
                    }
                    chunker.flushRemaining()?.let {
                        if (!isCancelled()) onSentenceReady(it)
                    }
                    if (!isCancelled()) {
                        appendExchangeToHistory(userDisplayText, textParts)
                    }
                    return LlmTurnOutput(
                        fullReplyText = textParts,
                        modelUsed = usedModel,
                        toolCalled = invokedAnyTool
                    )
                }
                return null
            }

            // Append model tool-call turn and execute each function call
            turnContents.add(buildJsonObject {
                put("role", "model")
                putJsonArray("parts") {
                    parts.forEach { add(it) }
                }
            })

            invokedAnyTool = true
            val responseParts = mutableListOf<JsonObject>()
            for (fc in functionCalls) {
                if (isCancelled()) return null
                val fnName = fc["name"]?.jsonPrimitive?.content ?: continue
                val fnArgs = fc["args"]?.jsonObject ?: buildJsonObject {}
                val resultText = if (fnName == "delegatePhoneTask") {
                    val taskCommand = fnArgs["taskCommand"]?.jsonPrimitive?.content.orEmpty()
                    runCatching {
                        DualModelRouter.executeActionTask(
                            context = context,
                            apiKey = apiKey,
                            taskCommand = taskCommand,
                            toolEngine = toolEngine,
                            recentContext = recentMessages.takeLast(4)
                        )
                    }.getOrElse { "Task error: ${it.message}" }
                } else {
                    runCatching { toolEngine.execute(fnName, fnArgs) }
                        .getOrElse { "Error executing $fnName: ${it.message}" }
                }
                val compact = resultText.replace(Regex("\\s+"), " ").trim().take(240)
                responseParts.add(buildJsonObject {
                    putJsonObject("functionResponse") {
                        put("name", fnName)
                        putJsonObject("response") {
                            put("result", compact)
                        }
                    }
                })
            }

            turnContents.add(buildJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    responseParts.forEach { add(it) }
                }
            })
        }
        return null
    }

    internal fun buildGeneratePayload(
        systemInstruction: String,
        promptText: String,
        visionJpeg: ByteArray? = null,
        includeTools: Boolean = false,
        includeThinkingDisable: Boolean = false
    ): String {
        val contents = buildBaseContentsJson(promptText, visionJpeg)
        return buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", systemInstruction) })
                }
            }
            putJsonArray("contents") {
                contents.forEach { add(it) }
            }
            if (includeTools) {
                putJsonArray("tools") {
                    add(DualModelRouter.talkRouterToolsJson)
                }
            }
            putJsonObject("generationConfig") {
                put("temperature", 0.78)
                put("maxOutputTokens", 380)
                if (includeThinkingDisable) {
                    putJsonObject("thinkingConfig") {
                        put("thinkingBudget", 0)
                    }
                }
            }
        }.toString()
    }

    private fun buildBaseContentsJson(promptText: String, visionJpeg: ByteArray?): List<JsonObject> {
        val snapshot = historySnapshot()
        val list = mutableListOf<JsonObject>()
        for (turn in snapshot) {
            list.add(buildJsonObject {
                put("role", turn.role)
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", turn.text) })
                }
            })
        }
        list.add(buildJsonObject {
            put("role", "user")
            putJsonArray("parts") {
                add(buildJsonObject { put("text", promptText) })
                if (visionJpeg != null && visionJpeg.isNotEmpty()) {
                    add(buildJsonObject {
                        putJsonObject("inlineData") {
                            put("mimeType", "image/jpeg")
                            put("data", Base64.encodeToString(visionJpeg, Base64.NO_WRAP))
                        }
                    })
                }
            }
        })
        return list
    }

    private fun appendExchangeToHistory(userText: String, assistantText: String) {
        val cleanUser = userText.trim()
        val cleanAssistant = assistantText.trim()
        if (cleanUser.isEmpty() && cleanAssistant.isEmpty()) return
        synchronized(historyLock) {
            if (cleanUser.isNotEmpty() && !cleanUser.startsWith("[System Notification]:")) {
                history.add(VoiceConversationTurn(role = "user", text = cleanUser))
            }
            if (cleanAssistant.isNotEmpty()) {
                history.add(VoiceConversationTurn(role = "model", text = cleanAssistant))
            }
            trimHistoryLocked()
        }
    }

    private fun trimHistoryLocked() {
        while (history.size > MAX_HISTORY_TURNS) {
            history.removeAt(0)
        }
    }

    private fun executeSse(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String,
        onLine: (String) -> Unit
    ): Int {
        if (transport != null) {
            return transport.streamSse(endpointMode, modelId, apiKey, jsonBody, { activeCallRef.set(it) }, onLine)
        }
        return try {
            val req = AudioPcmUtils.buildGeminiRestStreamRequest(
                endpointMode = endpointMode,
                modelId = modelId,
                apiKey = apiKey,
                jsonBody = jsonBody
            )
            val call = httpClient.newCall(req)
            activeCallRef.set(call)
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = runCatching { resp.body?.string()?.take(160) }.getOrNull().orEmpty()
                    Log.w(TAG, "SSE HTTP ${resp.code} ($endpointMode/$modelId): $err")
                    return resp.code
                }
                val stream = resp.body?.byteStream() ?: return resp.code
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        onLine(line)
                        line = reader.readLine()
                    }
                }
                resp.code
            }
        } catch (e: Exception) {
            Log.w(TAG, "SSE exception ($endpointMode/$modelId): ${e.message}")
            -1
        } finally {
            activeCallRef.set(null)
        }
    }

    private fun executeSync(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String
    ): Pair<Int, String> {
        if (transport != null) {
            return transport.generateSync(endpointMode, modelId, apiKey, jsonBody) { activeCallRef.set(it) }
        }
        return try {
            val req = AudioPcmUtils.buildGeminiRestGenerateRequest(
                endpointMode = endpointMode,
                modelId = modelId,
                apiKey = apiKey,
                jsonBody = jsonBody
            )
            val call = httpClient.newCall(req)
            activeCallRef.set(call)
            call.execute().use { resp ->
                resp.code to resp.body?.string().orEmpty()
            }
        } catch (e: Exception) {
            -1 to (e.message ?: "Network error")
        } finally {
            activeCallRef.set(null)
        }
    }
}
