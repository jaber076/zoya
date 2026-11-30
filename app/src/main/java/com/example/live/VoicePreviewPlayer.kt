package com.example.live

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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

object VoicePreviewPlayer {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private var activeSocket: WebSocket? = null
    private var activeTrack: AudioTrack? = null
    private var activeJob: Job? = null
    private var activeTts: TextToSpeech? = null
    private val guideAudioCache = mutableMapOf<String, ByteArray>()
    private val trackLock = Any()
    private val playbackSessionId = java.util.concurrent.atomic.AtomicLong(0L)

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

    fun resolveApiKey(context: Context): String {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val saved = sanitizeApiKey(prefs.getString("api_key", "") ?: "")
        if (saved.startsWith("AQ.")) return saved
        return sanitizeApiKey(BuildConfig.GEMINI_API_KEY).takeIf {
            it.startsWith("AQ.")
        } ?: ""
    }

    fun resolveAnyGeminiKey(context: Context): String {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val saved = sanitizeApiKey(prefs.getString("api_key", "") ?: "")
        if (saved.length >= 15) return saved
        val bundled = sanitizeApiKey(BuildConfig.GEMINI_API_KEY)
        if (bundled.length >= 15) return bundled
        return ""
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
        releaseActiveTrackSafely()
        try {
            activeTts?.stop()
            activeTts?.shutdown()
        } catch (_: Exception) {}
        activeTts = null
        return newSession
    }

    fun stopPreview() {
        stopAndAdvanceSession()
    }

    /**
     * Speaks onboarding/welcome guidance using Zoya's real Gemini Native Audio cute female voice
     * (Aoede / Leda), streaming 24kHz PCM with live audio amplitude callbacks and caching each
     * step's audio for instant replay. Falls back to a verified female Android TTS voice only if
     * offline or no Gemini key is available.
     */
    fun speakGuideText(
        context: Context,
        cacheKey: String,
        spokenText: String,
        voiceName: String = "Aoede",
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
                CoroutineScope(Dispatchers.Main).launch {
                    onAudioLevel(0f)
                    onFinished()
                }
            }
        }

        // 1. Instant replay from in-memory PCM cache if already synthesized
        val cachedPcm = synchronized(guideAudioCache) { guideAudioCache[cacheKey] }
        if (cachedPcm != null && cachedPcm.isNotEmpty()) {
            activeJob = CoroutineScope(Dispatchers.IO).launch {
                try {
                    val track = createSpeechTrack()
                    if (!setActiveTrackSafely(session, track)) return@launch
                    withContext(Dispatchers.Main) {
                        if (!isStale()) onStarted()
                    }
                    val chunkSize = 2400
                    var offset = 0
                    while (offset < cachedPcm.size && !isStale()) {
                        val len = minOf(chunkSize, cachedPcm.size - offset)
                        if (!writePcmSafely(session, cachedPcm, offset, len)) break
                        val level = computePcmLevel(cachedPcm, offset, len)
                        withContext(Dispatchers.Main) {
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

        val apiKey = resolveAnyGeminiKey(context)
        if (apiKey.isBlank()) {
            speakFemaleFallbackTts(
                context = context,
                spokenText = spokenText,
                finished = finished,
                onStarted = onStarted,
                onFinished = { finishOnce() }
            )
            return
        }

        val gotAudio = AtomicBoolean(false)
        val pcmBuffer = java.io.ByteArrayOutputStream()

        val track = try {
            createSpeechTrack()
        } catch (e: Exception) {
            Log.w("VoicePreviewPlayer", "AudioTrack init failed, falling back to TTS", e)
            speakFemaleFallbackTts(
                context = context,
                spokenText = spokenText,
                finished = finished,
                onStarted = onStarted,
                onFinished = { finishOnce() }
            )
            return
        }
        if (!setActiveTrackSafely(session, track)) return

        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .build()

        // Guard against stalled network: fall back cleanly to female TTS if audio doesn't arrive within 6.5s
        activeJob = CoroutineScope(Dispatchers.IO).launch {
            delay(6500L)
            if (!gotAudio.get() && !isStale()) {
                Log.w("VoicePreviewPlayer", "Gemini guide audio timeout, switching to female TTS fallback")
                try { activeSocket?.close(1000, "Timeout") } catch (_: Exception) {}
                activeSocket = null
                releaseActiveTrackSafely()
                speakFemaleFallbackTts(
                    context = context,
                    spokenText = spokenText,
                    finished = finished,
                    onStarted = onStarted,
                    onFinished = { finishOnce() }
                )
            } else {
                // Max total utterance safety cap
                delay(24000L)
                finishOnce()
            }
        }

        activeSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (isStale()) {
                    runCatching { webSocket.close(1000, "Stale") }
                    return
                }
                val setupMsg = buildJsonObject {
                    putJsonObject("setup") {
                        put("model", "models/gemini-2.5-flash-native-audio-latest")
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
                        putJsonObject("systemInstruction") {
                            putJsonArray("parts") {
                                add(buildJsonObject {
                                    put(
                                        "text",
                                        "You are Zoya, a super cute, sweet, cheerful young girl AI assistant. Speak naturally with a warm, adorable feminine Bengali-English (Banglish) accent. Read ONLY the exact message provided by the user, with cute warmth and friendly energy. Do not add extra greetings or commentary."
                                    )
                                })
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
                if (isStale()) return
                try {
                    val obj = json.parseToJsonElement(payload).jsonObject
                    if (obj.containsKey("setupComplete")) {
                        val promptMsg = buildJsonObject {
                            putJsonObject("clientContent") {
                                putJsonArray("turns") {
                                    add(buildJsonObject {
                                        put("role", "user")
                                        putJsonArray("parts") {
                                            add(buildJsonObject {
                                                put("text", "Say this warmly and cutely right now: $spokenText")
                                            })
                                        }
                                    })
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
                        val dataBase64 = partEl.jsonObject["inlineData"]?.jsonObject?.get("data")?.jsonPrimitive?.content
                        if (!dataBase64.isNullOrEmpty()) {
                            val raw = Base64.decode(dataBase64, Base64.NO_WRAP)
                            val wrote = writePcmSafely(session, raw, 0, raw.size)
                            if (wrote) {
                                if (gotAudio.compareAndSet(false, true)) {
                                    CoroutineScope(Dispatchers.Main).launch {
                                        if (!isStale()) onStarted()
                                    }
                                }
                                pcmBuffer.write(raw)
                                val level = computePcmLevel(raw, 0, raw.size)
                                CoroutineScope(Dispatchers.Main).launch {
                                    if (!isStale()) onAudioLevel(level)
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
                        CoroutineScope(Dispatchers.IO).launch {
                            delay(550L)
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
                if (isStale()) return
                if (!gotAudio.get()) {
                    Log.w("VoicePreviewPlayer", "Gemini guide WS failed, falling back to female TTS: ${t.message}")
                    releaseActiveTrackSafely()
                    speakFemaleFallbackTts(
                        context = context,
                        spokenText = spokenText,
                        finished = finished,
                        onStarted = onStarted,
                        onFinished = { finishOnce() }
                    )
                } else {
                    finishOnce()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (isStale()) return
                if (!gotAudio.get() && code != 1000) {
                    releaseActiveTrackSafely()
                    speakFemaleFallbackTts(
                        context = context,
                        spokenText = spokenText,
                        finished = finished,
                        onStarted = onStarted,
                        onFinished = { finishOnce() }
                    )
                } else {
                    finishOnce()
                }
            }
        })
    }

    private fun createSpeechTrack(): AudioTrack {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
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
            .setBufferSizeInBytes(if (minBuf > 0) minBuf * 4 else 16384)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            throw IllegalStateException("AudioTrack failed to initialize")
        }
        track.play()
        return track
    }

    private fun computePcmLevel(pcm: ByteArray, offset: Int, length: Int): Float {
        if (length < 2) return 0f
        var sumSq = 0.0
        var samples = 0
        var i = offset
        val end = offset + length - 1
        while (i < end) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = (hi shl 8) or lo
            sumSq += sample * sample
            samples++
            i += 4 // stride 2 samples for speed
        }
        if (samples == 0) return 0f
        val rms = kotlin.math.sqrt(sumSq / samples) / 14000.0
        return rms.toFloat().coerceIn(0.08f, 1.0f)
    }

    private fun speakFemaleFallbackTts(
        context: Context,
        spokenText: String,
        finished: AtomicBoolean,
        onStarted: () -> Unit,
        onFinished: () -> Unit
    ) {
        if (finished.get()) return
        var createdTts: TextToSpeech? = null
        createdTts = TextToSpeech(context.applicationContext) { status ->
            val engine = createdTts ?: activeTts
            if (status == TextToSpeech.SUCCESS && engine != null && !finished.get()) {
                selectStrictFemaleVoice(engine)
                engine.setPitch(1.32f)
                engine.setSpeechRate(0.95f)
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        CoroutineScope(Dispatchers.Main).launch { onStarted() }
                    }

                    override fun onDone(utteranceId: String?) {
                        onFinished()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        onFinished()
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        onFinished()
                    }
                })
                engine.speak(
                    spokenText,
                    TextToSpeech.QUEUE_FLUSH,
                    Bundle(),
                    "zoya_guide_tts_${UUID.randomUUID()}"
                )
            } else {
                onFinished()
            }
        }
        activeTts = createdTts
    }

    private fun selectStrictFemaleVoice(engine: TextToSpeech) {
        runCatching {
            val voices = engine.voices?.toList().orEmpty()
            val femaleHints = listOf(
                "female", "#female", "-f-", "_f_",
                "bnf", "bna", "bnc",
                "hia", "hic", "hie",
                "ena", "enc", "ene", "ahp",
                "sfg", "tpf", "iob", "iog", "sfh", "tpc"
            )
            val maleHints = listOf(
                "male", "#male", "-m-", "_m_",
                "bnd", "bab", "hib", "hid", "enb", "end", "iom", "iol", "tpd", "iol", "espeak"
            )

            // Search across bn, hi, en-IN, en-US to guarantee picking a real FEMALE voice over a male robot voice
            val preferredLangs = listOf("bn", "hi", "en")
            val bestFemale = voices
                .filter { v ->
                    val lang = v.locale?.language?.lowercase(Locale.ROOT)
                    lang in preferredLangs
                }
                .maxByOrNull { voice ->
                    val name = voice.name.lowercase(Locale.ROOT)
                    val features = voice.features?.joinToString(" ")?.lowercase(Locale.ROOT).orEmpty()
                    val combined = "$name $features"
                    val lang = voice.locale?.language?.lowercase(Locale.ROOT).orEmpty()
                    val country = voice.locale?.country?.lowercase(Locale.ROOT).orEmpty()

                    var score = 0
                    val isExplicitFemale = femaleHints.any { combined.contains(it) }
                    val isExplicitMale = maleHints.any { combined.contains(it) } && !combined.contains("female")

                    if (isExplicitFemale) score += 300
                    if (isExplicitMale) score -= 400
                    if (lang == "bn") score += 45
                    else if (lang == "hi") score += 35
                    else if (lang == "en" && country == "in") score += 30
                    else if (lang == "en") score += 20
                    if (!voice.isNetworkConnectionRequired) score += 25
                    if (voice.quality >= android.speech.tts.Voice.QUALITY_HIGH) score += 20
                    score
                }

            if (bestFemale != null) {
                engine.language = bestFemale.locale
                engine.voice = bestFemale
            } else {
                engine.setLanguage(Locale("en", "IN"))
            }
        }
    }

    fun previewVoice(
        context: Context,
        voiceName: String,
        onStarted: () -> Unit,
        onFinished: () -> Unit,
        onError: (String) -> Unit
    ) {
        stopPreview()
        val apiKey = resolveApiKey(context)
        if (!isAqApiKey(apiKey)) {
            onError("Pehle Personal me 'AQ.' API key save karo.")
            return
        }

        val finished = AtomicBoolean(false)
        val gotAudio = AtomicBoolean(false)

        fun finishOnce() {
            if (finished.compareAndSet(false, true)) {
                stopPreview()
                CoroutineScope(Dispatchers.Main).launch { onFinished() }
            }
        }

        fun errorOnce(msg: String) {
            if (finished.compareAndSet(false, true)) {
                stopPreview()
                CoroutineScope(Dispatchers.Main).launch { onError(msg) }
            }
        }

        fun fallbackToTtsPreview() {
            if (finished.get()) return
            try { activeSocket?.close(1000, "Fallback") } catch (_: Exception) {}
            activeSocket = null
            try { activeTrack?.stop(); activeTrack?.release() } catch (_: Exception) {}
            activeTrack = null

            var createdTts: TextToSpeech? = null
            createdTts = TextToSpeech(context.applicationContext) { status ->
                val engine = createdTts ?: activeTts
                if (status == TextToSpeech.SUCCESS && engine != null) {
                    engine.setLanguage(Locale("hi", "IN"))
                    engine.setSpeechRate(if (voiceName == "Kore") 1.05f else 0.98f)
                    engine.setPitch(1.06f)
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            CoroutineScope(Dispatchers.Main).launch { onStarted() }
                        }

                        override fun onDone(utteranceId: String?) {
                            finishOnce()
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            errorOnce("Voice preview error")
                        }
                    })
                    engine.speak(
                        "Namaste! Main Zoya hoon, aapki har baat sunne ke liye tayyar hoon.",
                        TextToSpeech.QUEUE_FLUSH,
                        Bundle(),
                        UUID.randomUUID().toString()
                    )
                } else {
                    errorOnce("Voice preview available nahi hai")
                }
            }
            activeTts = createdTts
        }

        val previewSession = playbackSessionId.get()
        try {
            val track = createSpeechTrack()
            if (!setActiveTrackSafely(previewSession, track)) return
        } catch (e: Exception) {
            fallbackToTtsPreview()
            return
        }

        CoroutineScope(Dispatchers.Main).launch { onStarted() }

        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .build()

        activeJob = CoroutineScope(Dispatchers.IO).launch {
            delay(16000)
            finishOnce()
        }

        activeSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setupMsg = buildJsonObject {
                    putJsonObject("setup") {
                        put("model", "models/gemini-2.5-flash-native-audio-latest")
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
                    }
                }
                webSocket.send(setupMsg.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleMessage(webSocket, text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                handleMessage(webSocket, bytes.utf8())
            }

            private fun handleMessage(ws: WebSocket, payload: String) {
                try {
                    val obj = json.parseToJsonElement(payload).jsonObject
                    if (obj.containsKey("setupComplete")) {
                        val promptMsg = buildJsonObject {
                            putJsonObject("clientContent") {
                                putJsonArray("turns") {
                                    add(buildJsonObject {
                                        put("role", "user")
                                        putJsonArray("parts") {
                                            add(buildJsonObject {
                                                put(
                                                    "text",
                                                    "Say warmly and briefly in one short sentence: Namaste! Main Zoya hoon, aapki dost."
                                                )
                                            })
                                        }
                                    })
                                }
                                put("turnComplete", true)
                            }
                        }
                        ws.send(promptMsg.toString())
                    }

                    val serverContent = obj["serverContent"]?.jsonObject
                    val parts = serverContent?.get("modelTurn")?.jsonObject?.get("parts")?.jsonArray
                    parts?.forEach { partEl ->
                        val dataBase64 = partEl.jsonObject["inlineData"]?.jsonObject?.get("data")?.jsonPrimitive?.content
                        if (!dataBase64.isNullOrEmpty()) {
                            gotAudio.set(true)
                            val raw = Base64.decode(dataBase64, Base64.NO_WRAP)
                            writePcmSafely(previewSession, raw, 0, raw.size)
                        }
                    }

                    val turnComplete = serverContent?.get("turnComplete")?.jsonPrimitive?.booleanOrNull == true ||
                        serverContent?.get("turnComplete")?.jsonPrimitive?.content == "true"
                    if (turnComplete) {
                        CoroutineScope(Dispatchers.IO).launch {
                            delay(600)
                            finishOnce()
                        }
                    }
                } catch (e: Exception) {
                    Log.e("VoicePreviewPlayer", "Parse error", e)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!gotAudio.get()) {
                    fallbackToTtsPreview()
                } else {
                    finishOnce()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!gotAudio.get() && code != 1000) {
                    fallbackToTtsPreview()
                } else {
                    finishOnce()
                }
            }
        })
    }

    suspend fun testGeminiApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val cleaned = sanitizeApiKey(apiKey)
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Pehle 'AQ.' API key paste karo."))
        }
        if (!cleaned.startsWith("AQ.")) {
            return@withContext Result.failure(
                IllegalArgumentException("Sirf 'AQ.' key chalega — 'AQ...' se shuru hone wali key paste karo.")
            )
        }

        // 1. Primary check: Gemini API (generativelanguage.googleapis.com) — Google AI Studio's new AQ. keys work here natively!
        val geminiResult = testGeminiRestEndpoint(cleaned)
        if (geminiResult.isSuccess) {
            return@withContext geminiResult
        }

        // 2. Fallback check: Vertex Express (aiplatform.googleapis.com) — in case key is from a Vertex-only project
        val vertexResult = testVertexExpressEndpoint(cleaned)
        if (vertexResult.isSuccess) {
            return@withContext vertexResult
        }

        // Prefer the clearer error message (Gemini API error when available)
        geminiResult
    }

    private fun testGeminiRestEndpoint(cleanedKey: String): Result<String> {
        return try {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models")
                .header("x-goog-api-key", cleanedKey)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    Result.success("AQ. API key bilkul sahi kaam kar rahi hai!")
                } else {
                    val bodyStr = resp.body?.string().orEmpty()
                    val apiMsg = extractErrorMessage(bodyStr)
                    val reason = when (resp.code) {
                        401 -> "AQ. key unauthorized hai (HTTP 401). Nayi valid 'AQ.' key paste karo."
                        403 -> "AQ. key blocked ya permission nahi hai (HTTP 403): ${apiMsg ?: "API access check karo"}"
                        400 -> "AQ. key format galat hai (HTTP 400): ${apiMsg ?: "Poori 'AQ.' key copy karo"}"
                        else -> "AQ. key test fail (HTTP ${resp.code})${if (!apiMsg.isNullOrBlank()) ": $apiMsg" else ""}"
                    }
                    Result.failure(IllegalStateException(reason))
                }
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Network error: ${e.localizedMessage ?: "Check internet"}"))
        }
    }

    private fun testVertexExpressEndpoint(cleanedKey: String): Result<String> {
        val modelsToTry = listOf("gemini-2.5-flash", "gemini-2.0-flash")
        var lastResult: Result<String>? = null
        val bodyJson = buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", "hi") })
                    }
                })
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
