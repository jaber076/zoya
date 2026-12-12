package com.example.live

import android.content.Context
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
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
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

data class TtsSynthesisResult(
    val pcm24kBytes: ByteArray,
    val modelUsed: String,
    val usedFallbackToFlash: Boolean,
    val requestedQuality: TtsQualityMode
)

fun interface TtsHttpExecutor {
    fun execute(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String,
        onCallCreated: (Call?) -> Unit
    ): TtsHttpResponse
}

data class TtsHttpResponse(
    val code: Int,
    val body: String,
    val errorMessage: String? = null
) {
    val isSuccessful: Boolean get() = code in 200..299
}

/**
 * Dual-Engine Gemini TTS Engine for Zoya AI:
 * - PRIMARY FAST TTS:    `gemini-2.5-flash-preview-tts`
 * - PREMIUM QUALITY TTS: `gemini-2.5-pro-preview-tts`
 *
 * Guarantees:
 * 1. User-selectable quality (`TtsQualityMode.FAST` vs `TtsQualityMode.PREMIUM`).
 * 2. Automatic sequential fallback from Pro TTS -> Flash TTS if Pro fails (quota, 4xx/5xx,
 *    timeout, network failure, or empty audio), plus Bidi Live WebSocket audio fallback when
 *    REST TTS endpoints are restricted.
 * 3. Mutual exclusion (`synthesisMutex` + `activeConcurrentOutputs` guard + `generationId`) so
 *    both TTS engines NEVER run or emit audio simultaneously.
 * 4. Instant cancellation via `cancelAndAdvanceGeneration()` cancelling active HTTP/WS calls and
 *    gating any late PCM emission so user interruption stops audio immediately.
 * 5. Consistent female voice identity (`Aoede`, `Kore`, `Leda`, `Zephyr`, `Despina`), style,
 *    and Bangla/Banglish/English pronunciation across both models.
 */
class VoiceDualTtsEngine(
    private val httpClient: OkHttpClient = defaultClient,
    private val executor: TtsHttpExecutor? = null
) {
    companion object {
        private const val TAG = "ZoyaDualTts"
        const val OUTPUT_SAMPLE_RATE = 24000
        const val MODEL_FAST_TTS = TtsQualityMode.FAST_MODEL_ID
        const val MODEL_PREMIUM_TTS = TtsQualityMode.PREMIUM_MODEL_ID

        @Volatile
        private var cachedEndpointKey: String = ""

        @Volatile
        private var cachedEndpointMode: String = ""

        @Volatile
        private var cachedWsKey: String = ""

        @Volatile
        private var cachedWsCandidateIdx: Int = 0

        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(22, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .build()
        }

        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Cleans Markdown, bracketed stage directions, links, and emojis so speech sounds natural
         * in Bangla, Banglish, and English without robotic artifact pronunciation.
         */
        fun sanitizeTextForSpeech(rawText: String): String = AudioPcmUtils.sanitizeTextForSpeech(rawText)

        fun stripWavHeaderAndNormalizeTo24kPcm(rawBytes: ByteArray, mimeType: String): ByteArray {
            if (rawBytes.size < 4) return ByteArray(0)
            var sourceSampleRate = parseSampleRateFromMime(mimeType) ?: OUTPUT_SAMPLE_RATE
            var pcmStart = 0
            var pcmLen = rawBytes.size

            // Detect RIFF...WAVE header cleanly and locate "data" subchunk
            if (rawBytes.size > 44 &&
                rawBytes[0] == 'R'.code.toByte() &&
                rawBytes[1] == 'I'.code.toByte() &&
                rawBytes[2] == 'F'.code.toByte() &&
                rawBytes[3] == 'F'.code.toByte()
            ) {
                runCatching {
                    val headerBuf = ByteBuffer.wrap(rawBytes, 0, minOf(rawBytes.size, 64)).order(ByteOrder.LITTLE_ENDIAN)
                    val sr = headerBuf.getInt(24)
                    if (sr in 8000..48000) {
                        sourceSampleRate = sr
                    }
                    var pos = 12
                    while (pos + 8 <= rawBytes.size) {
                        val id0 = rawBytes[pos].toInt().toChar()
                        val id1 = rawBytes[pos + 1].toInt().toChar()
                        val id2 = rawBytes[pos + 2].toInt().toChar()
                        val id3 = rawBytes[pos + 3].toInt().toChar()
                        val chunkSize = ByteBuffer.wrap(rawBytes, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                        val safeSize = chunkSize.coerceAtLeast(0)
                        if (id0 == 'd' && id1 == 'a' && id2 == 't' && id3 == 'a') {
                            pcmStart = pos + 8
                            pcmLen = minOf(safeSize, rawBytes.size - pcmStart).coerceAtLeast(0)
                            break
                        }
                        pos += 8 + safeSize + (safeSize and 1)
                    }
                }
            }

            val alignedLen = pcmLen - (pcmLen and 1)
            if (alignedLen <= 0 || pcmStart + alignedLen > rawBytes.size) return ByteArray(0)

            val pcm = if (pcmStart == 0 && alignedLen == rawBytes.size) {
                rawBytes
            } else {
                rawBytes.copyOfRange(pcmStart, pcmStart + alignedLen)
            }

            return if (sourceSampleRate == OUTPUT_SAMPLE_RATE) {
                pcm
            } else {
                resamplePcm16Mono(pcm, sourceSampleRate, OUTPUT_SAMPLE_RATE)
            }
        }

        private fun parseSampleRateFromMime(mimeType: String): Int? {
            val m = Regex("rate=(\\d{4,6})", RegexOption.IGNORE_CASE).find(mimeType)
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
            return m?.takeIf { it in 8000..48000 }
        }

        internal fun resamplePcm16Mono(pcmBytes: ByteArray, srcRate: Int, dstRate: Int): ByteArray {
            if (srcRate <= 0 || dstRate <= 0 || srcRate == dstRate || pcmBytes.size < 4) return pcmBytes
            val srcSamples = pcmBytes.size / 2
            val dstSamples = ((srcSamples.toLong() * dstRate) / srcRate).toInt().coerceAtLeast(1)
            val out = ByteArray(dstSamples * 2)
            val ratio = (srcSamples - 1).toDouble() / (dstSamples - 1).coerceAtLeast(1)

            for (i in 0 until dstSamples) {
                val srcPos = i * ratio
                val idx0 = srcPos.toInt().coerceIn(0, srcSamples - 1)
                val idx1 = (idx0 + 1).coerceIn(0, srcSamples - 1)
                val frac = srcPos - idx0

                val lo0 = pcmBytes[idx0 * 2].toInt() and 0xFF
                val hi0 = pcmBytes[idx0 * 2 + 1].toInt() shl 8
                val s0 = (hi0 or lo0).toShort().toDouble()

                val lo1 = pcmBytes[idx1 * 2].toInt() and 0xFF
                val hi1 = pcmBytes[idx1 * 2 + 1].toInt() shl 8
                val s1 = (hi1 or lo1).toShort().toDouble()

                val interpolated = (s0 + (s1 - s0) * frac).toInt().coerceIn(-32768, 32767)
                out[i * 2] = (interpolated and 0xFF).toByte()
                out[i * 2 + 1] = (interpolated shr 8).toByte()
            }
            return out
        }
    }

    private val synthesisMutex = Mutex()
    private val generationCounter = AtomicLong(0L)
    private val activeCallRef = AtomicReference<Call?>(null)
    private val activeWebSocketRef = AtomicReference<WebSocket?>(null)
    private val activeEngineModelRef = AtomicReference<String?>(null)
    private val concurrentEmitGuard = AtomicInteger(0)

    fun currentGenerationId(): Long = generationCounter.get()

    fun activeEngineModel(): String? = activeEngineModelRef.get()

    /**
     * Immediately invalidates ongoing TTS synthesis and cancels the active network request.
     * Returns the new generation token so subsequent speech can proceed safely.
     */
    fun cancelAndAdvanceGeneration(): Long {
        val nextGen = generationCounter.incrementAndGet()
        activeCallRef.getAndSet(null)?.let { call ->
            runCatching { call.cancel() }
        }
        activeWebSocketRef.getAndSet(null)?.let { ws ->
            runCatching { ws.cancel() }
        }
        activeEngineModelRef.set(null)
        return nextGen
    }

    fun resolveEngineSequence(qualityMode: TtsQualityMode): List<String> {
        return when (qualityMode) {
            TtsQualityMode.PREMIUM -> listOf(MODEL_PREMIUM_TTS, MODEL_FAST_TTS)
            TtsQualityMode.FAST -> listOf(MODEL_FAST_TTS)
        }
    }

    fun buildConsistentSpeechPrompt(
        context: Context,
        spokenText: String,
        voiceOption: ZoyaVoiceOption,
        personality: ZoyaPersonality,
        language: ZoyaLanguage,
        tone: EmotionalTone = EmotionalTone.NEUTRAL,
        speedPreset: TtsSpeedPreset = VoiceConfigManager.getTtsSpeedPreset(context)
    ): String {
        val cleanText = VoiceConfigManager.applyPhoneticNameToTtsText(
            context,
            sanitizeTextForSpeech(spokenText)
        )
        if (cleanText.isEmpty()) return ""

        val pacePhrase = when (speedPreset) {
            TtsSpeedPreset.RELAXED -> "slightly relaxed, unhurried pace"
            TtsSpeedPreset.NATURAL -> "natural, smooth conversational pace"
            TtsSpeedPreset.BRISK -> "brisk, lively conversational pace"
        }

        val vibePhrase = when (personality) {
            ZoyaPersonality.GIRLFRIEND -> when (tone) {
                EmotionalTone.SAD, EmotionalTone.TIRED -> "soft, tender, comforting, affectionate female voice"
                EmotionalTone.STRESSED -> "calm, reassuring, gentle, affectionate female voice"
                EmotionalTone.HAPPY, EmotionalTone.GRATEFUL -> "sweet, smiling, warm, expressive female voice"
                EmotionalTone.NEUTRAL -> "warm, cute, expressive, natural female voice"
            }
            ZoyaPersonality.FRIENDLY -> when (tone) {
                EmotionalTone.SAD, EmotionalTone.TIRED -> "gentle, empathetic, caring female friend voice"
                EmotionalTone.STRESSED -> "calm, steady, supportive female voice"
                EmotionalTone.HAPPY, EmotionalTone.GRATEFUL -> "bright, cheerful, smiling, friendly female voice"
                EmotionalTone.NEUTRAL -> "warm, natural, friendly female voice"
            }
            ZoyaPersonality.PROFESSIONAL -> "clear, polite, confident, crisp studio female voice"
        }

        val langCue = when (language) {
            ZoyaLanguage.BANGLA -> "with authentic, natural Bengali pronunciation"
            ZoyaLanguage.BANGLISH -> "with natural Banglish and Bengali pronunciation"
            ZoyaLanguage.ENGLISH -> "with clear, natural English pronunciation"
            ZoyaLanguage.HINDI -> "with natural Hindi pronunciation"
        }

        // Keep exact vocal style consistent between gemini-2.5-flash-preview-tts and gemini-2.5-pro-preview-tts
        return "Say in a $vibePhrase (${voiceOption.vocalStylePrompt.trimEnd('.')}), at a $pacePhrase, $langCue: $cleanText"
    }

    internal fun buildTtsRequestPayload(
        promptedText: String,
        voiceName: String
    ): String {
        return buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", promptedText) })
                    }
                })
            }
            putJsonObject("generationConfig") {
                putJsonArray("responseModalities") { add("AUDIO") }
                putJsonObject("speechConfig") {
                    putJsonObject("voiceConfig") {
                        putJsonObject("prebuiltVoiceConfig") {
                            put("voiceName", voiceName)
                        }
                    }
                }
            }
        }.toString()
    }

    /**
     * Synthesizes [spokenText] strictly under mutual exclusion and streams 24 kHz PCM16 chunks
     * to [onPcmChunk] only while [expectedGenerationId] remains the active generation.
     *
     * Never plays audio from Flash TTS and Pro TTS simultaneously.
     */
    suspend fun synthesizeAndEmit(
        context: Context,
        apiKey: String,
        spokenText: String,
        expectedGenerationId: Long,
        qualityMode: TtsQualityMode = VoiceConfigManager.getTtsQualityMode(context),
        voiceOption: ZoyaVoiceOption = ZoyaVoices.all.first(),
        personality: ZoyaPersonality = ZoyaPersonality.FRIENDLY,
        language: ZoyaLanguage = ZoyaLanguage.BANGLISH,
        tone: EmotionalTone = EmotionalTone.NEUTRAL,
        speedPreset: TtsSpeedPreset = VoiceConfigManager.getTtsSpeedPreset(context),
        chunkEmitSizeBytes: Int = 2400,
        onFirstAudioReady: (modelUsed: String, usedFallback: Boolean) -> Unit = { _, _ -> },
        onPcmChunk: (ByteArray) -> Unit
    ): TtsSynthesisResult? {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        if (!VoicePreviewPlayer.isValidGeminiKey(cleanedKey)) return null
        if (generationCounter.get() != expectedGenerationId) return null

        val promptedText = buildConsistentSpeechPrompt(
            context = context,
            spokenText = spokenText,
            voiceOption = voiceOption,
            personality = personality,
            language = language,
            tone = tone,
            speedPreset = speedPreset
        )
        if (promptedText.isEmpty()) return null

        return synthesisMutex.withLock {
            if (generationCounter.get() != expectedGenerationId) return@withLock null

            val result = synthesizeLockedInternal(
                apiKey = cleanedKey,
                promptedText = promptedText,
                voiceName = voiceOption.voiceName,
                qualityMode = qualityMode,
                expectedGenerationId = expectedGenerationId
            ) ?: return@withLock null

            if (generationCounter.get() != expectedGenerationId) return@withLock null

            val activeCount = concurrentEmitGuard.incrementAndGet()
            try {
                check(activeCount == 1) { "Simultaneous dual TTS playback violation detected!" }
                activeEngineModelRef.set(result.modelUsed)
                onFirstAudioReady(result.modelUsed, result.usedFallbackToFlash)

                val pcm = result.pcm24kBytes
                var offset = 0
                val safeChunk = chunkEmitSizeBytes.coerceAtLeast(960).let { it - (it and 1) }
                while (offset < pcm.size) {
                    if (generationCounter.get() != expectedGenerationId) {
                        return@withLock null
                    }
                    val len = minOf(safeChunk, pcm.size - offset)
                    val slice = if (offset == 0 && len == pcm.size) pcm else pcm.copyOfRange(offset, offset + len)
                    onPcmChunk(slice)
                    offset += len
                }
            } finally {
                activeEngineModelRef.set(null)
                concurrentEmitGuard.decrementAndGet()
            }

            result
        }
    }

    /**
     * Synthesizes without emitting chunks (used by caching preview helper while still serialized
     * under [synthesisMutex] and respecting [expectedGenerationId]).
     */
    suspend fun synthesizeSingleClip(
        context: Context,
        apiKey: String,
        spokenText: String,
        expectedGenerationId: Long = currentGenerationId(),
        qualityMode: TtsQualityMode = VoiceConfigManager.getTtsQualityMode(context),
        voiceOption: ZoyaVoiceOption = ZoyaVoices.all.first(),
        personality: ZoyaPersonality = ZoyaPersonality.FRIENDLY,
        language: ZoyaLanguage = ZoyaLanguage.BANGLISH,
        tone: EmotionalTone = EmotionalTone.NEUTRAL
    ): TtsSynthesisResult? {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        if (!VoicePreviewPlayer.isValidGeminiKey(cleanedKey)) return null
        val promptedText = buildConsistentSpeechPrompt(
            context = context,
            spokenText = spokenText,
            voiceOption = voiceOption,
            personality = personality,
            language = language,
            tone = tone
        )
        if (promptedText.isEmpty()) return null

        return synthesisMutex.withLock {
            if (generationCounter.get() != expectedGenerationId) return@withLock null
            synthesizeLockedInternal(
                apiKey = cleanedKey,
                promptedText = promptedText,
                voiceName = voiceOption.voiceName,
                qualityMode = qualityMode,
                expectedGenerationId = expectedGenerationId
            )
        }
    }

    private suspend fun synthesizeLockedInternal(
        apiKey: String,
        promptedText: String,
        voiceName: String,
        qualityMode: TtsQualityMode,
        expectedGenerationId: Long
    ): TtsSynthesisResult? {
        val models = resolveEngineSequence(qualityMode)
        val isAq = VoicePreviewPlayer.isAqApiKey(apiKey)
        val endpointOrder = when {
            !isAq -> listOf("gemini")
            cachedEndpointKey == apiKey && cachedEndpointMode == "vertex" -> listOf("vertex", "gemini")
            else -> listOf("gemini", "vertex")
        }
        val payload = buildTtsRequestPayload(promptedText, voiceName)

        for ((modelIdx, modelId) in models.withIndex()) {
            if (generationCounter.get() != expectedGenerationId) return null

            for (endpointMode in endpointOrder) {
                if (generationCounter.get() != expectedGenerationId) return null

                val response = executeRequest(
                    endpointMode = endpointMode,
                    modelId = modelId,
                    apiKey = apiKey,
                    jsonBody = payload
                )

                if (generationCounter.get() != expectedGenerationId) return null

                if (!response.isSuccessful) {
                    Log.w(
                        TAG,
                        "TTS $modelId ($endpointMode) failed HTTP ${response.code}: ${response.errorMessage ?: response.body.take(140)}"
                    )
                    if (response.code == 401 || response.code == 403) {
                        continue
                    }
                    if (!isAq) break else continue
                }

                val pcm = extractNormalizedPcm24k(response.body)
                if (pcm.isNotEmpty()) {
                    cachedEndpointKey = apiKey
                    cachedEndpointMode = endpointMode
                    val fellBack = qualityMode == TtsQualityMode.PREMIUM && modelIdx > 0
                    if (fellBack) {
                        Log.i(TAG, "Premium Pro TTS unavailable; automatically fell back to $modelId")
                    }
                    return TtsSynthesisResult(
                        pcm24kBytes = pcm,
                        modelUsed = modelId,
                        usedFallbackToFlash = fellBack,
                        requestedQuality = qualityMode
                    )
                } else {
                    Log.w(TAG, "TTS $modelId ($endpointMode) returned empty audio")
                }
            }
        }

        // Only try Bidi Live WebSocket audio fallback when executing against real Gemini network (executor == null)
        if (executor == null && generationCounter.get() == expectedGenerationId) {
            return synthesizeViaLiveWebSocketFallback(
                apiKey = apiKey,
                promptedText = promptedText,
                voiceName = voiceName,
                qualityMode = qualityMode,
                expectedGenerationId = expectedGenerationId
            )
        }
        return null
    }

    private suspend fun synthesizeViaLiveWebSocketFallback(
        apiKey: String,
        promptedText: String,
        voiceName: String,
        qualityMode: TtsQualityMode,
        expectedGenerationId: Long
    ): TtsSynthesisResult? {
        val candidates = listOf(
            "v1beta" to "models/gemini-2.5-flash-native-audio-preview-09-2025",
            "v1alpha" to "models/gemini-2.5-flash-native-audio-preview-09-2025",
            "v1beta" to "models/gemini-3.1-flash-live-preview",
            "v1beta" to "models/gemini-3.8-live"
        )
        val orderedIndices = buildList {
            if (cachedWsKey == apiKey && cachedWsCandidateIdx in candidates.indices) {
                add(cachedWsCandidateIdx)
            }
            for (idx in candidates.indices) {
                if (idx !in this) add(idx)
            }
        }

        val cleanText = promptedText.substringAfter(": ").trim().ifEmpty { promptedText }
        val systemReadAloud = "You are a voice synthesizer for Zoya. Read the user's exact text aloud verbatim with natural warm female intonation and zero extra commentary, greetings, or changes."

        for (idx in orderedIndices) {
            if (generationCounter.get() != expectedGenerationId) return null
            val (versionPath, modelName) = candidates[idx]
            val pcmBytes = withTimeoutOrNull(9_000L) {
                kotlinx.coroutines.suspendCancellableCoroutine<ByteArray> { cont ->
                    val out = ByteArrayOutputStream()
                    val req = AudioPcmUtils.buildGeminiBidiWebSocketRequest(versionPath, apiKey)
                    val ws = httpClient.newWebSocket(req, object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                            if (generationCounter.get() != expectedGenerationId) {
                                runCatching { webSocket.cancel() }
                                if (cont.isActive) cont.resume(ByteArray(0))
                                return
                            }
                            val setup = buildJsonObject {
                                putJsonObject("setup") {
                                    put("model", modelName)
                                    putJsonObject("generationConfig") {
                                        putJsonArray("responseModalities") { add("AUDIO") }
                                        put("temperature", 0.35)
                                        putJsonObject("speechConfig") {
                                            putJsonObject("voiceConfig") {
                                                putJsonObject("prebuiltVoiceConfig") {
                                                    put("voiceName", voiceName)
                                                }
                                            }
                                        }
                                        if (!modelName.contains("3.8-live")) {
                                            putJsonObject("thinkingConfig") {
                                                put("thinkingBudget", 0)
                                            }
                                        }
                                    }
                                    putJsonObject("systemInstruction") {
                                        putJsonArray("parts") {
                                            add(buildJsonObject { put("text", systemReadAloud) })
                                        }
                                    }
                                }
                            }
                            webSocket.send(setup.toString())
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            handleWsMessage(webSocket, text)
                        }

                        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                            handleWsMessage(webSocket, bytes.utf8())
                        }

                        private fun handleWsMessage(webSocket: WebSocket, raw: String) {
                            if (generationCounter.get() != expectedGenerationId) {
                                runCatching { webSocket.cancel() }
                                if (cont.isActive) cont.resume(ByteArray(0))
                                return
                            }
                            runCatching {
                                val obj = json.parseToJsonElement(raw).jsonObject
                                if (obj.containsKey("setupComplete")) {
                                    val turn = buildJsonObject {
                                        putJsonObject("clientContent") {
                                            putJsonArray("turns") {
                                                add(buildJsonObject {
                                                    put("role", "user")
                                                    putJsonArray("parts") {
                                                        add(buildJsonObject {
                                                            put("text", "Speak this exact line naturally: $cleanText")
                                                        })
                                                    }
                                                })
                                            }
                                            put("turnComplete", true)
                                        }
                                    }
                                    webSocket.send(turn.toString())
                                    return
                                }
                                val serverContent = obj["serverContent"]?.jsonObject
                                serverContent?.get("modelTurn")?.jsonObject
                                    ?.get("parts")?.jsonArray
                                    ?.forEach { partEl ->
                                        val inline = partEl.jsonObject["inlineData"]?.jsonObject ?: return@forEach
                                        val mime = inline["mimeType"]?.jsonPrimitive?.content.orEmpty()
                                        val b64 = inline["data"]?.jsonPrimitive?.content.orEmpty()
                                        if (b64.isNotEmpty()) {
                                            val decoded = Base64.decode(b64, Base64.DEFAULT)
                                            val pcm = stripWavHeaderAndNormalizeTo24kPcm(decoded, mime)
                                            if (pcm.isNotEmpty()) out.write(pcm)
                                        }
                                    }
                                val turnDone = serverContent?.get("turnComplete")?.jsonPrimitive?.content == "true"
                                if (turnDone) {
                                    runCatching { webSocket.close(1000, "TTS done") }
                                    if (cont.isActive) cont.resume(out.toByteArray())
                                }
                            }
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
                            Log.w(TAG, "Live WS TTS failure ($versionPath/$modelName): ${t.message}")
                            if (cont.isActive) cont.resume(out.toByteArray())
                        }

                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            if (cont.isActive) cont.resume(out.toByteArray())
                        }
                    })
                    activeWebSocketRef.set(ws)
                    cont.invokeOnCancellation {
                        activeWebSocketRef.compareAndSet(ws, null)
                        runCatching { ws.cancel() }
                    }
                }
            } ?: ByteArray(0)
            activeWebSocketRef.set(null)

            if (generationCounter.get() != expectedGenerationId) return null
            if (pcmBytes.isNotEmpty()) {
                cachedWsKey = apiKey
                cachedWsCandidateIdx = idx
                val shortModel = modelName.removePrefix("models/")
                Log.i(TAG, "Live WS TTS succeeded via $shortModel ($versionPath)")
                return TtsSynthesisResult(
                    pcm24kBytes = pcmBytes,
                    modelUsed = shortModel,
                    usedFallbackToFlash = true,
                    requestedQuality = qualityMode
                )
            }
        }
        return null
    }

    internal fun extractNormalizedPcm24k(responseBody: String): ByteArray {
        return runCatching {
            val root = json.parseToJsonElement(responseBody).jsonObject
            val parts = root["candidates"]
                ?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("content")
                ?.jsonObject?.get("parts")
                ?.jsonArray
                ?: return ByteArray(0)

            val out = ByteArrayOutputStream()
            for (partEl in parts) {
                val inline = partEl.jsonObject["inlineData"]?.jsonObject ?: continue
                val mime = inline["mimeType"]?.jsonPrimitive?.content.orEmpty()
                val b64 = inline["data"]?.jsonPrimitive?.content.orEmpty()
                if (b64.isEmpty()) continue
                val decoded = Base64.decode(b64, Base64.DEFAULT)
                val normalized = stripWavHeaderAndNormalizeTo24kPcm(decoded, mime)
                if (normalized.isNotEmpty()) {
                    out.write(normalized)
                }
            }
            out.toByteArray()
        }.getOrElse {
            Log.w(TAG, "Failed to parse TTS audio response: ${it.message}")
            ByteArray(0)
        }
    }

    private fun executeRequest(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String
    ): TtsHttpResponse {
        if (executor != null) {
            return executor.execute(endpointMode, modelId, apiKey, jsonBody) { call ->
                activeCallRef.set(call)
            }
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
                TtsHttpResponse(
                    code = resp.code,
                    body = resp.body?.string().orEmpty()
                )
            }
        } catch (e: Exception) {
            TtsHttpResponse(
                code = -1,
                body = "",
                errorMessage = e.message ?: "Network error"
            )
        } finally {
            activeCallRef.set(null)
        }
    }
}
