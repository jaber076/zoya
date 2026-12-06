package com.example.live

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class ZoyaVoiceOption(
    val label: String,
    val voiceName: String
)

object ZoyaVoices {
    val all: List<ZoyaVoiceOption> = listOf(
        ZoyaVoiceOption("Halki-phulki", "Aoede"),
        ZoyaVoiceOption("Damdaar", "Kore"),
        ZoyaVoiceOption("Jawaan", "Leda"),
        ZoyaVoiceOption("Chamakdaar", "Zephyr"),
        ZoyaVoiceOption("Josheeli", "Laomedeia"),
        ZoyaVoiceOption("Mulaayam", "Despina"),
        ZoyaVoiceOption("Saaf", "Erinome"),
        ZoyaVoiceOption("Befikar", "Callirrhoe"),
        ZoyaVoiceOption("Chamakdaar", "Autonoe"),
        ZoyaVoiceOption("Mature", "Gacrux"),
        ZoyaVoiceOption("Bebaak", "Pulcherrima"),
        ZoyaVoiceOption("Garmjoshi bhari", "Sulafat"),
        ZoyaVoiceOption("Komal", "Vindemiatrix")
    )
}

/**
 * Gemini Live Native-Audio preview player and API key validator.
 * Uses exclusively Gemini Live BidiGenerateContent native 24 kHz PCM streaming (no Android TextToSpeech).
 */
object VoicePreviewPlayer {
    private const val PREVIEW_MODEL = "models/gemini-2.5-flash-native-audio-preview-09-2025"
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val playerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeSocket: WebSocket? = null
    private var activeTrack: AudioTrack? = null
    private var activeJob: Job? = null
    private var fallbackTts: android.speech.tts.TextToSpeech? = null
    private var warmupTts: android.speech.tts.TextToSpeech? = null

    private val guideAudioCache = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean {
            return size > 12
        }
    }
    private val trackLock = Any()
    private val playbackSessionId = AtomicLong(0L)

    fun sanitizeApiKey(raw: String): String {
        return raw.trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")
            .replace(Regex("\\s+"), "")
    }

    fun isAqApiKey(apiKey: String): Boolean {
        return sanitizeApiKey(apiKey).startsWith("AQ.")
    }

    fun isVertexExpressKey(apiKey: String): Boolean = isAqApiKey(apiKey)

    fun isValidGeminiKey(apiKey: String): Boolean = isLikelyValidGeminiKey(apiKey)

    private fun isLikelyValidGeminiKey(raw: String): Boolean {
        val cleaned = sanitizeApiKey(raw)
        if (cleaned.length < 20) return false
        val upper = cleaned.uppercase(Locale.ROOT)
        if (upper.contains("MY_GEMINI") || upper.contains("YOUR_API") || upper.contains("PLACEHOLDER")) {
            return false
        }
        return cleaned.startsWith("AQ.") || cleaned.startsWith("AIza")
    }

    fun resolveApiKey(context: Context): String = resolveAnyGeminiKey(context)

    fun resolveAnyGeminiKey(context: Context): String {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val saved = sanitizeApiKey(prefs.getString("api_key", "") ?: "")
        if (isLikelyValidGeminiKey(saved)) return saved
        val bundled = sanitizeApiKey(BuildConfig.GEMINI_API_KEY)
        if (isLikelyValidGeminiKey(bundled)) return bundled
        return ""
    }

    fun warmUpTts(context: Context) {
        if (warmupTts != null) return
        val appCtx = context.applicationContext
        runCatching {
            warmupTts = android.speech.tts.TextToSpeech(appCtx) { status ->
                if (status != android.speech.tts.TextToSpeech.SUCCESS) {
                    runCatching { warmupTts?.shutdown() }
                    warmupTts = null
                }
            }
        }
    }

    private fun releaseActiveTrackSafely() {
        synchronized(trackLock) {
            val track = activeTrack
            activeTrack = null
            if (track != null) {
                runCatching {
                    if (track.state == AudioTrack.STATE_INITIALIZED &&
                        track.playState == AudioTrack.PLAYSTATE_PLAYING
                    ) {
                        track.pause()
                        track.flush()
                        track.stop()
                    }
                }
                runCatching { track.release() }
            }
        }
    }

    private fun setActiveTrackSafely(expectedSession: Long, track: AudioTrack): Boolean {
        synchronized(trackLock) {
            if (playbackSessionId.get() != expectedSession) {
                runCatching { track.release() }
                return false
            }
            releaseActiveTrackSafely()
            activeTrack = track
            return true
        }
    }

    private fun writePcmSafely(expectedSession: Long, data: ByteArray, offset: Int, length: Int): Boolean {
        synchronized(trackLock) {
            if (playbackSessionId.get() != expectedSession) return false
            val track = activeTrack ?: return false
            if (track.state != AudioTrack.STATE_INITIALIZED) return false
            return runCatching {
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    track.play()
                }
                track.write(data, offset, length) >= 0
            }.getOrDefault(false)
        }
    }

    private fun stopAndAdvanceSession(): Long {
        val newSession = playbackSessionId.incrementAndGet()
        try {
            activeJob?.cancel()
        } catch (_: Exception) {}
        activeJob = null
        try {
            activeSocket?.close(1000, "Stopped")
        } catch (_: Exception) {}
        activeSocket = null
        runCatching { fallbackTts?.stop() }
        runCatching { fallbackTts?.shutdown() }
        fallbackTts = null
        releaseActiveTrackSafely()
        return newSession
    }

    fun stopPreview() {
        stopAndAdvanceSession()
    }

    @Suppress("UNUSED_PARAMETER")
    fun speakGuideText(
        context: Context,
        cacheKey: String,
        spokenText: String,
        voiceName: String = "Aoede",
        bengaliText: String? = null,
        englishText: String? = null,
        onStarted: () -> Unit,
        onAudioLevel: (Float) -> Unit = {},
        onFinished: () -> Unit
    ) {
        val session = stopAndAdvanceSession()
        val finished = AtomicBoolean(false)

        fun isStale(): Boolean = finished.get() || playbackSessionId.get() != session

        fun finishOnce() {
            if (finished.compareAndSet(false, true)) {
                if (playbackSessionId.get() == session) {
                    stopAndAdvanceSession()
                }
                mainHandler.post {
                    onAudioLevel(0f)
                    onFinished()
                }
            }
        }

        val cachedPcm = synchronized(guideAudioCache) { guideAudioCache[cacheKey] }
        if (cachedPcm != null && cachedPcm.isNotEmpty()) {
            activeJob = playerScope.launch {
                try {
                    val track = createSpeechTrack()
                    if (!setActiveTrackSafely(session, track)) return@launch
                    mainHandler.post {
                        if (!isStale()) onStarted()
                    }
                    val chunkSize = 2400
                    var offset = 0
                    while (offset < cachedPcm.size && !isStale()) {
                        val len = minOf(chunkSize, cachedPcm.size - offset)
                        if (!writePcmSafely(session, cachedPcm, offset, len)) break
                        val level = AudioPcmUtils.computePcm16BytesLevel(cachedPcm, offset, len)
                        mainHandler.post {
                            if (!isStale()) onAudioLevel(level)
                        }
                        offset += len
                    }
                    delay(350L)
                } catch (e: Exception) {
                    Log.w("VoicePreviewPlayer", "Cached guide playback failed", e)
                } finally {
                    finishOnce()
                }
            }
            return
        }

        fun triggerFallbackTts() {
            if (isStale()) return
            fallbackTts = AudioPcmUtils.speakOneShotTts(
                context = context,
                text = spokenText,
                bengaliText = bengaliText,
                englishText = englishText,
                onStarted = {
                    if (!isStale()) {
                        mainHandler.post {
                            if (!isStale()) onStarted()
                        }
                    }
                },
                onFinished = {
                    finishOnce()
                }
            )
        }

        val apiKey = resolveAnyGeminiKey(context)
        if (apiKey.isBlank()) {
            triggerFallbackTts()
            return
        }

        val gotAudio = AtomicBoolean(false)
        val pcmBuffer = ByteArrayOutputStream()

        val track = try {
            createSpeechTrack()
        } catch (e: Exception) {
            Log.w("VoicePreviewPlayer", "AudioTrack init failed: ${e.message}")
            triggerFallbackTts()
            return
        }
        if (!setActiveTrackSafely(session, track)) return

        activeJob = playerScope.launch {
            delay(5000L)
            if (!gotAudio.get() && !isStale()) {
                runCatching { activeSocket?.close(1000, "Fallback") }
                activeSocket = null
                mainHandler.post { triggerFallbackTts() }
            } else {
                delay(18000L)
                finishOnce()
            }
        }

        fun openGuideSocket(useV1Beta: Boolean) {
            if (isStale()) return
            val versionPath = if (useV1Beta) "v1beta" else "v1alpha"
            val request = AudioPcmUtils.buildGeminiBidiWebSocketRequest(versionPath, apiKey)

            activeSocket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (isStale() || activeSocket !== webSocket) {
                        runCatching { webSocket.close(1000, "Stale") }
                        return
                    }
                    val setupMsg = buildJsonObject {
                        putJsonObject("setup") {
                            put("model", PREVIEW_MODEL)
                            putJsonObject("generationConfig") {
                                putJsonArray("responseModalities") { add("AUDIO") }
                                putJsonObject("thinkingConfig") {
                                    put("thinkingBudget", 0)
                                }
                                putJsonObject("speechConfig") {
                                    putJsonObject("voiceConfig") {
                                        putJsonObject("prebuiltVoiceConfig") {
                                            put("voiceName", voiceName)
                                        }
                                    }
                                }
                            }
                            putJsonObject("systemInstruction") {
                                putJsonArray("parts") {
                                    add(
                                        buildJsonObject {
                                            put(
                                                "text",
                                                "You are Zoya. Read ONLY the exact user message warmly and briefly."
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                    webSocket.send(setupMsg.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleGuideMessage(webSocket, text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                    handleGuideMessage(webSocket, bytes.utf8())
                }

                private fun handleGuideMessage(ws: WebSocket, payload: String) {
                    if (isStale() || activeSocket !== ws) return
                    try {
                        val obj = json.parseToJsonElement(payload).jsonObject
                        if (obj.containsKey("setupComplete")) {
                            val promptMsg = buildJsonObject {
                                putJsonObject("clientContent") {
                                    putJsonArray("turns") {
                                        add(
                                            buildJsonObject {
                                                put("role", "user")
                                                putJsonArray("parts") {
                                                    add(
                                                        buildJsonObject {
                                                            put("text", "Say this warmly right now: $spokenText")
                                                        }
                                                    )
                                                }
                                            }
                                        )
                                    }
                                    put("turnComplete", true)
                                }
                            }
                            if (!isStale()) ws.send(promptMsg.toString())
                        }

                        val serverContent = obj["serverContent"]?.jsonObject
                        val parts = serverContent?.get("modelTurn")?.jsonObject?.get("parts")?.jsonArray
                        parts?.forEach { partEl ->
                            if (isStale()) return
                            val isThought = partEl.jsonObject["thought"]?.jsonPrimitive?.booleanOrNull == true
                            if (!isThought) {
                                val dataBase64 =
                                    partEl.jsonObject["inlineData"]?.jsonObject?.get("data")?.jsonPrimitive?.content
                                if (!dataBase64.isNullOrEmpty()) {
                                    val raw = Base64.decode(dataBase64, Base64.NO_WRAP)
                                    val wrote = writePcmSafely(session, raw, 0, raw.size)
                                    if (wrote) {
                                        if (gotAudio.compareAndSet(false, true)) {
                                            mainHandler.post {
                                                if (!isStale()) onStarted()
                                            }
                                        }
                                        pcmBuffer.write(raw)
                                        val level = AudioPcmUtils.computePcm16BytesLevel(raw, 0, raw.size)
                                        mainHandler.post {
                                            if (!isStale()) onAudioLevel(level)
                                        }
                                    }
                                }
                            }
                        }

                        val turnComplete = serverContent?.get("turnComplete")?.jsonPrimitive?.booleanOrNull == true ||
                            serverContent?.get("turnComplete")?.jsonPrimitive?.content == "true"
                        if (turnComplete && !isStale()) {
                            val fullBytes = pcmBuffer.toByteArray()
                            if (fullBytes.isNotEmpty()) {
                                synchronized(guideAudioCache) { guideAudioCache[cacheKey] = fullBytes }
                            }
                            playerScope.launch {
                                delay(500L)
                                finishOnce()
                            }
                        }
                    } catch (e: Exception) {
                        if (!isStale()) {
                            Log.e("VoicePreviewPlayer", "Guide parse error", e)
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (isStale() || activeSocket !== webSocket) return
                    if (!gotAudio.get() && useV1Beta) {
                        openGuideSocket(useV1Beta = false)
                    } else {
                        finishOnce()
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (isStale() || activeSocket !== webSocket) return
                    if (!gotAudio.get() && code != 1000 && useV1Beta) {
                        openGuideSocket(useV1Beta = false)
                    } else {
                        finishOnce()
                    }
                }
            })
        }

        openGuideSocket(useV1Beta = true)
    }

    private fun createSpeechTrack(): AudioTrack {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferBytes = if (minBuf > 0) maxOf(minBuf, 2400) else 2400
        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val track = builder.build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            throw IllegalStateException("AudioTrack failed to initialize")
        }
        return track
    }

    fun testNamePronunciation(
        context: Context,
        writtenName: String,
        phoneticName: String,
        onStarted: () -> Unit,
        onFinished: () -> Unit,
        onError: (String) -> Unit
    ) {
        val target = phoneticName.trim().ifEmpty { writtenName.trim() }
        if (target.isEmpty()) {
            onError("Pehle apna naam ya phonetic spelling likho.")
            return
        }
        val apiKey = resolveApiKey(context)
        if (!isValidGeminiKey(apiKey)) {
            onError("Pehle Personal me valid Gemini API key ('AIza...' ya 'AQ.') save karo.")
            return
        }
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val voiceName = prefs.getString("voice_name", null)?.trim()?.ifEmpty { null }
            ?: prefs.getString("selected_voice", "Aoede")?.trim()?.ifEmpty { "Aoede" }
            ?: "Aoede"
        val sampleLine = "Hi $target, I am Zoya. Nice to talk with you!"
        speakGuideText(
            context = context,
            cacheKey = "name_test_${voiceName}_$target",
            spokenText = sampleLine,
            voiceName = voiceName,
            onStarted = onStarted,
            onFinished = onFinished
        )
    }

    fun previewVoice(
        context: Context,
        voiceName: String,
        onStarted: () -> Unit,
        onFinished: () -> Unit,
        onError: (String) -> Unit
    ) {
        val apiKey = resolveApiKey(context)
        if (!isValidGeminiKey(apiKey)) {
            onError("Pehle Personal me valid Gemini API key ('AIza...' ya 'AQ.') save karo.")
            return
        }
        val spokenUser = VoiceConfigManager.getSpokenUserName(context)
        val greetingPrefix = if (spokenUser.isNotEmpty()) "Hi $spokenUser! " else "Namaste! "
        speakGuideText(
            context = context,
            cacheKey = "voice_preview_${voiceName}_$spokenUser",
            spokenText = "${greetingPrefix}Main Zoya hoon, aapki dost.",
            voiceName = voiceName,
            onStarted = onStarted,
            onFinished = onFinished
        )
    }

    suspend fun testGeminiApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val cleaned = sanitizeApiKey(apiKey)
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Pehle apni Gemini API key paste karo."))
        }
        if (!isValidGeminiKey(cleaned)) {
            return@withContext Result.failure(
                IllegalArgumentException("Valid Gemini API key paste karo ('AIza...' ya 'AQ.' se shuru hone wali).")
            )
        }

        val geminiResult = testGeminiRestEndpoint(cleaned)
        if (geminiResult.isSuccess) {
            return@withContext geminiResult
        }

        if (isAqApiKey(cleaned)) {
            val vertexResult = testVertexExpressEndpoint(cleaned)
            if (vertexResult.isSuccess) {
                return@withContext vertexResult
            }
        }

        geminiResult
    }

    private fun testGeminiRestEndpoint(cleanedKey: String): Result<String> {
        return try {
            val url = if (isAqApiKey(cleanedKey)) {
                "https://generativelanguage.googleapis.com/v1beta/models"
            } else {
                "https://generativelanguage.googleapis.com/v1beta/models?key=$cleanedKey"
            }
            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", cleanedKey)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    Result.success("Gemini API key bilkul sahi kaam kar rahi hai!")
                } else {
                    val bodyStr = resp.body?.string().orEmpty()
                    val apiMsg = extractErrorMessage(bodyStr)
                    val reason = when (resp.code) {
                        401 -> "API key unauthorized hai (HTTP 401). Nayi valid key paste karo."
                        403 -> "API key blocked ya permission nahi hai (HTTP 403): ${apiMsg ?: "API access check karo"}"
                        400 -> "API key format galat hai (HTTP 400): ${apiMsg ?: "Poori key copy karo"}"
                        else -> "API key test fail (HTTP ${resp.code})${if (!apiMsg.isNullOrBlank()) ": $apiMsg" else ""}"
                    }
                    Result.failure(IllegalStateException(reason))
                }
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Network error: ${e.localizedMessage ?: "Check internet"}"))
        }
    }

    private fun testVertexExpressEndpoint(cleanedKey: String): Result<String> {
        val modelsToTry = listOf("gemini-3.5-flash-lite", "gemini-2.5-flash", "gemini-2.0-flash")
        var lastResult: Result<String>? = null
        val bodyJson = buildJsonObject {
            putJsonArray("contents") {
                add(
                    buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", "hi") })
                        }
                    }
                )
            }
            putJsonObject("generationConfig") {
                put("maxOutputTokens", 8)
            }
        }.toString()

        for (model in modelsToTry) {
            try {
                val req = Request.Builder()
                    .url("https://aiplatform.googleapis.com/v1beta1/publishers/google/models/$model:generateContent")
                    .header("x-goog-api-key", cleanedKey)
                    .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        return Result.success("AQ. Vertex Express key bilkul sahi kaam kar rahi hai!")
                    }
                    val apiMsg = extractErrorMessage(resp.body?.string().orEmpty())
                    lastResult = Result.failure(
                        IllegalStateException("Vertex Express (HTTP ${resp.code})${if (!apiMsg.isNullOrBlank()) ": $apiMsg" else ""}")
                    )
                    if (resp.code == 401 || resp.code == 403) return lastResult!!
                }
            } catch (e: Exception) {
                lastResult = Result.failure(IllegalStateException("Network error: ${e.localizedMessage ?: "Check internet"}"))
            }
        }
        return lastResult ?: Result.failure(IllegalStateException("AQ. key verify nahi ho payi"))
    }

    private fun extractErrorMessage(bodyStr: String): String? {
        return try {
            json.parseToJsonElement(bodyStr)
                .jsonObject["error"]
                ?.jsonObject?.get("message")
                ?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
    }
}
