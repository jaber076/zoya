package com.example.live

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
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

object VoicePreviewPlayer {
    private const val GOOGLE_TTS_PACKAGE = "com.google.android.tts"
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private var activeSocket: WebSocket? = null
    private var activeTrack: AudioTrack? = null
    private var activeJob: Job? = null

    // Persistent warm TTS engine so fresh-install voice discovery never returns an empty voice list
    private val ttsLock = Any()
    private var sharedTts: TextToSpeech? = null
    @Volatile
    private var sharedTtsReady = false
    private val pendingTtsCallbacks = mutableListOf<(TextToSpeech?) -> Unit>()

    private val guideAudioCache = mutableMapOf<String, ByteArray>()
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

    private fun isLikelyValidGeminiKey(raw: String): Boolean {
        val cleaned = sanitizeApiKey(raw)
        if (cleaned.length < 20) return false
        val upper = cleaned.uppercase(Locale.ROOT)
        if (upper.contains("MY_GEMINI") || upper.contains("YOUR_API") || upper.contains("PLACEHOLDER")) {
            return false
        }
        return cleaned.startsWith("AQ.") || cleaned.startsWith("AIza")
    }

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
        if (isLikelyValidGeminiKey(saved)) return saved
        val bundled = sanitizeApiKey(BuildConfig.GEMINI_API_KEY)
        if (isLikelyValidGeminiKey(bundled)) return bundled
        return ""
    }

    /**
     * Pre-warms Google Speech Services TTS engine in the background so fresh-install onboarding
     * immediately has the full Neural female voice list populated before Step 1 speaks.
     */
    fun warmUpTts(context: Context) {
        ensureSharedTts(context.applicationContext) { /* warmed up */ }
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }

    private fun isNetworkConnected(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    private fun ensureSharedTts(context: Context, onReady: (TextToSpeech?) -> Unit) {
        val appContext = context.applicationContext
        val readyEngine: TextToSpeech?
        val shouldInit: Boolean
        synchronized(ttsLock) {
            if (sharedTtsReady && sharedTts != null) {
                readyEngine = sharedTts
                shouldInit = false
            } else {
                readyEngine = null
                pendingTtsCallbacks.add(onReady)
                shouldInit = sharedTts == null
                if (shouldInit) {
                    val preferGoogle = isPackageInstalled(appContext, GOOGLE_TTS_PACKAGE)
                    initTtsEngineLocked(appContext, useGoogleEngine = preferGoogle)
                }
            }
        }
        if (readyEngine != null) {
            onReady(readyEngine)
        }
    }

    private fun initTtsEngineLocked(appContext: Context, useGoogleEngine: Boolean) {
        var created: TextToSpeech? = null
        val listener = TextToSpeech.OnInitListener { status ->
            val engine = created ?: synchronized(ttsLock) { sharedTts }
            if (status == TextToSpeech.SUCCESS && engine != null) {
                runCatching {
                    engine.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                }
                val callbacks: List<(TextToSpeech?) -> Unit>
                synchronized(ttsLock) {
                    sharedTts = engine
                    sharedTtsReady = true
                    callbacks = pendingTtsCallbacks.toList()
                    pendingTtsCallbacks.clear()
                }
                callbacks.forEach { cb -> cb(engine) }
            } else if (useGoogleEngine) {
                // Google engine failed to bind; gracefully fall back to system default TTS
                runCatching { engine?.shutdown() }
                synchronized(ttsLock) {
                    sharedTts = null
                    sharedTtsReady = false
                    initTtsEngineLocked(appContext, useGoogleEngine = false)
                }
            } else {
                runCatching { engine?.shutdown() }
                val callbacks: List<(TextToSpeech?) -> Unit>
                synchronized(ttsLock) {
                    sharedTts = null
                    sharedTtsReady = false
                    callbacks = pendingTtsCallbacks.toList()
                    pendingTtsCallbacks.clear()
                }
                callbacks.forEach { cb -> cb(null) }
            }
        }
        created = try {
            if (useGoogleEngine) {
                TextToSpeech(appContext, listener, GOOGLE_TTS_PACKAGE)
            } else {
                TextToSpeech(appContext, listener)
            }
        } catch (e: Exception) {
            Log.w("VoicePreviewPlayer", "TTS constructor failed (google=$useGoogleEngine): ${e.message}")
            if (useGoogleEngine) {
                runCatching { TextToSpeech(appContext, listener) }.getOrNull()
            } else {
                null
            }
        }
        sharedTts = created
        if (created == null) {
            val callbacks = pendingTtsCallbacks.toList()
            pendingTtsCallbacks.clear()
            callbacks.forEach { cb -> cb(null) }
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
        releaseActiveTrackSafely()
        synchronized(ttsLock) {
            runCatching { sharedTts?.stop() }
        }
        return newSession
    }

    fun stopPreview() {
        stopAndAdvanceSession()
    }

    /**
     * Speaks onboarding/welcome guidance using Zoya's real Gemini Native Audio cute female voice
     * (Aoede / Leda) whenever a valid Gemini key is configured, streaming 24kHz PCM with live
     * audio amplitude callbacks and caching each step's audio for instant replay.
     *
     * On fresh install (before the user enters an API key) or while offline, uses Google Speech
     * Services Neural Female TTS at natural pitch (zero robotic pitch-shifting) and automatically
     * matches the spoken script (Bengali Unicode vs clean English) to the selected voice language.
     */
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
                CoroutineScope(Dispatchers.Main).launch {
                    onAudioLevel(0f)
                    onFinished()
                }
            }
        }

        // 1. Instant replay from in-memory PCM cache if already synthesized via Gemini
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
                    delay(450L)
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
            speakNaturalFemaleFallbackTts(
                context = context,
                session = session,
                spokenText = spokenText,
                bengaliText = bengaliText,
                englishText = englishText,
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
            Log.w("VoicePreviewPlayer", "AudioTrack init failed, falling back to natural TTS", e)
            speakNaturalFemaleFallbackTts(
                context = context,
                session = session,
                spokenText = spokenText,
                bengaliText = bengaliText,
                englishText = englishText,
                finished = finished,
                onStarted = onStarted,
                onFinished = { finishOnce() }
            )
            return
        }
        if (!setActiveTrackSafely(session, track)) return

        fun triggerTtsFallback(reason: String) {
            if (isStale() || gotAudio.get()) return
            Log.w("VoicePreviewPlayer", "$reason — switching to natural female TTS")
            runCatching { activeSocket?.close(1000, "Fallback") }
            activeSocket = null
            releaseActiveTrackSafely()
            speakNaturalFemaleFallbackTts(
                context = context,
                session = session,
                spokenText = spokenText,
                bengaliText = bengaliText,
                englishText = englishText,
                finished = finished,
                onStarted = onStarted,
                onFinished = { finishOnce() }
            )
        }

        // Guard against stalled network: fall back cleanly to natural female TTS if audio doesn't arrive within 6s
        activeJob = CoroutineScope(Dispatchers.IO).launch {
            delay(6000L)
            if (!gotAudio.get() && !isStale()) {
                triggerTtsFallback("Gemini guide audio timeout")
            } else {
                delay(24000L)
                finishOnce()
            }
        }

        fun openGuideSocket(useV1Beta: Boolean) {
            if (isStale()) return
            val versionPath = if (useV1Beta) "v1beta" else "v1alpha"
            val url =
                "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.$versionPath.GenerativeService.BidiGenerateContent?key=$apiKey"
            val request = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey)
                .build()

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
                                            "You are Zoya, a sweet, warm, natural young woman AI assistant. Speak smoothly with a gentle, adorable feminine Bengali-English (Banglish) accent. Read ONLY the exact message provided by the user with warm friendliness. Do not add extra greetings or commentary."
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
                                                    put("text", "Say this warmly and naturally right now: $spokenText")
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
                            val dataBase64 =
                                partEl.jsonObject["inlineData"]?.jsonObject?.get("data")?.jsonPrimitive?.content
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
                                delay(850L)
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
                        if (useV1Beta) {
                            openGuideSocket(useV1Beta = false)
                        } else {
                            triggerTtsFallback("Gemini guide WS failed (${t.message})")
                        }
                    } else {
                        finishOnce()
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (isStale()) return
                    if (!gotAudio.get() && code != 1000) {
                        if (useV1Beta) {
                            openGuideSocket(useV1Beta = false)
                        } else {
                            triggerTtsFallback("Gemini guide WS closed ($code: $reason)")
                        }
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
        // Do not call track.play() yet — writePcmSafely starts playback on the first real PCM chunk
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

    private data class SelectedVoiceResult(
        val languageCode: String,
        val isNetworkVoice: Boolean
    )

    private fun speakNaturalFemaleFallbackTts(
        context: Context,
        session: Long,
        spokenText: String,
        bengaliText: String?,
        englishText: String?,
        finished: AtomicBoolean,
        onStarted: () -> Unit,
        onFinished: () -> Unit
    ) {
        if (finished.get() || playbackSessionId.get() != session) return
        val appContext = context.applicationContext
        val online = isNetworkConnected(appContext)

        ensureSharedTts(appContext) { engine ->
            if (engine == null || finished.get() || playbackSessionId.get() != session) {
                onFinished()
                return@ensureSharedTts
            }

            CoroutineScope(Dispatchers.IO).launch {
                // On fresh cold install, Google TTS may populate engine.voices ~50-150ms after onInit
                var attempts = 0
                while (attempts < 4 && !finished.get() && playbackSessionId.get() == session) {
                    val voicesCount = runCatching { engine.voices?.size ?: 0 }.getOrDefault(0)
                    if (voicesCount > 0) break
                    delay(50L)
                    attempts++
                }
                if (finished.get() || playbackSessionId.get() != session) return@launch

                fun speakWithPreference(preferNetwork: Boolean, allowRetryOffline: Boolean) {
                    if (finished.get() || playbackSessionId.get() != session) return
                    val selection = selectNaturalFemaleVoice(
                        engine = engine,
                        preferNetwork = preferNetwork,
                        hasBengaliScript = !bengaliText.isNullOrBlank()
                    )

                    // Match text script to the chosen neural voice's native language so it NEVER
                    // tries to read Latin Banglish with a Bengali-script voice or vice versa!
                    val textToSpeak = when (selection.languageCode) {
                        "bn" -> bengaliText?.takeIf { it.isNotBlank() } ?: spokenText
                        "en" -> englishText?.takeIf { it.isNotBlank() } ?: spokenText
                        else -> spokenText
                    }

                    // Natural human female tone — NO 1.32f metallic robot pitch shifting!
                    engine.setPitch(1.03f)
                    engine.setSpeechRate(if (selection.languageCode == "bn") 0.98f else 1.00f)

                    val utteranceId = "zoya_guide_tts_${UUID.randomUUID()}"
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {
                            if (id == utteranceId && !finished.get() && playbackSessionId.get() == session) {
                                CoroutineScope(Dispatchers.Main).launch { onStarted() }
                            }
                        }

                        override fun onDone(id: String?) {
                            if (id == utteranceId) onFinished()
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) {
                            if (id != utteranceId) return
                            if (allowRetryOffline && selection.isNetworkVoice) {
                                CoroutineScope(Dispatchers.IO).launch {
                                    speakWithPreference(preferNetwork = false, allowRetryOffline = false)
                                }
                            } else {
                                onFinished()
                            }
                        }

                        override fun onError(id: String?, errorCode: Int) {
                            if (id != utteranceId) return
                            if (allowRetryOffline && selection.isNetworkVoice) {
                                CoroutineScope(Dispatchers.IO).launch {
                                    speakWithPreference(preferNetwork = false, allowRetryOffline = false)
                                }
                            } else {
                                onFinished()
                            }
                        }
                    })

                    val params = Bundle().apply {
                        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
                    }
                    val result = runCatching {
                        engine.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                    }.getOrDefault(TextToSpeech.ERROR)

                    if (result == TextToSpeech.ERROR) {
                        if (allowRetryOffline && selection.isNetworkVoice) {
                            speakWithPreference(preferNetwork = false, allowRetryOffline = false)
                        } else {
                            onFinished()
                        }
                    }
                }

                speakWithPreference(preferNetwork = online, allowRetryOffline = online)
            }
        }
    }

    private fun selectNaturalFemaleVoice(
        engine: TextToSpeech,
        preferNetwork: Boolean,
        hasBengaliScript: Boolean
    ): SelectedVoiceResult {
        return runCatching {
            val allVoices = engine.voices?.toList().orEmpty()

            // Verified Google Speech Services Neural female & male voice identifiers
            val femaleHints = listOf(
                "female", "#female", "-f-", "_f_",
                // Bengali female (BD & IN)
                "bn-bd-x-ban", "bn-in-x-bnf", "bn-in-x-bna", "bn-in-x-bnc",
                "-ban-", "-bnf-", "-bna-", "-bnc-",
                // Indian English female (super smooth & natural)
                "en-in-x-ena", "en-in-x-enc", "en-in-x-ahp",
                "-ena-", "-enc-", "-ahp-",
                // Hindi female
                "hi-in-x-hia", "hi-in-x-hic", "hi-in-x-hie",
                "-hia-", "-hic-", "-hie-",
                // US / UK English female Neural
                "en-us-x-tpf", "en-us-x-sfg", "en-us-x-iob", "en-us-x-iog", "en-us-x-tpc", "en-us-x-sfb", "en-us-x-sfh",
                "en-gb-x-gba", "en-gb-x-gbc", "en-gb-x-rjs",
                "-tpf-", "-sfg-", "-iob-", "-iog-", "-tpc-", "-gba-", "-gbc-"
            )
            val maleHints = listOf(
                "male", "#male", "-m-", "_m_",
                // Bengali male
                "bn-bd-x-bab", "bn-in-x-bnd", "bn-in-x-bnx",
                "-bab-", "-bnd-", "-bnx-",
                // Indian English male
                "en-in-x-enb", "en-in-x-end", "en-in-x-ene",
                "-enb-", "-end-", "-ene-",
                // Hindi male
                "hi-in-x-hib", "hi-in-x-hid",
                "-hib-", "-hid-",
                // US / UK English male
                "en-us-x-iom", "en-us-x-iol", "en-us-x-tpd", "en-gb-x-gbb", "en-gb-x-gbd",
                "-iom-", "-iol-", "-tpd-", "-gbb-", "-gbd-"
            )
            val roboticHints = listOf("espeak", "pico", "svox", "classic", "legacy", "robot")

            val preferredLangs = if (hasBengaliScript) {
                listOf("bn", "en", "hi")
            } else {
                listOf("en", "hi", "bn")
            }

            val candidates = allVoices.filter { v ->
                val lang = v.locale?.language?.lowercase(Locale.ROOT)
                val features = v.features.orEmpty()
                val notInstalled = features.any {
                    it.equals(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED, ignoreCase = true)
                }
                lang in preferredLangs && !notInstalled && (!v.isNetworkConnectionRequired || preferNetwork)
            }

            val bestFemale = candidates.maxByOrNull { voice ->
                val name = voice.name.lowercase(Locale.ROOT)
                val features = voice.features?.joinToString(" ")?.lowercase(Locale.ROOT).orEmpty()
                val combined = "$name $features"
                val lang = voice.locale?.language?.lowercase(Locale.ROOT).orEmpty()
                val country = voice.locale?.country?.lowercase(Locale.ROOT).orEmpty()

                var score = 0
                val isRobotic = roboticHints.any { combined.contains(it) }
                val isExplicitFemale = femaleHints.any { combined.contains(it) }
                val isExplicitMale = maleHints.any { combined.contains(it) } && !combined.contains("female")

                if (isRobotic) score -= 1200
                if (isExplicitFemale) score += 360
                if (isExplicitMale) score -= 600

                // Quality matters hugely for human vs robotic sound
                when {
                    voice.quality >= Voice.QUALITY_VERY_HIGH -> score += 200
                    voice.quality >= Voice.QUALITY_HIGH -> score += 130
                    voice.quality >= Voice.QUALITY_NORMAL -> score += 30
                    else -> score -= 220
                }

                // Prefer Google Neural HD network voices when online; strictly prefer local when offline
                if (preferNetwork) {
                    if (voice.isNetworkConnectionRequired || name.contains("network")) {
                        score += 85
                    }
                } else {
                    if (!voice.isNetworkConnectionRequired) {
                        score += 120
                    }
                }

                // Language match score
                if (hasBengaliScript && lang == "bn") {
                    score += if (country == "bd") 95 else 85
                } else if (lang == "en" && country == "in") {
                    score += 75
                } else if (lang == "en" && country == "us") {
                    score += 65
                } else if (lang == "en") {
                    score += 55
                } else if (lang == "hi") {
                    score += 45
                }

                score
            }

            if (bestFemale != null) {
                engine.language = bestFemale.locale
                engine.voice = bestFemale
                val langCode = bestFemale.locale?.language?.lowercase(Locale.ROOT).orEmpty().ifBlank { "en" }
                Log.d(
                    "VoicePreviewPlayer",
                    "Selected natural TTS voice: ${bestFemale.name} (lang=$langCode, quality=${bestFemale.quality}, net=${bestFemale.isNetworkConnectionRequired})"
                )
                SelectedVoiceResult(
                    languageCode = langCode,
                    isNetworkVoice = bestFemale.isNetworkConnectionRequired
                )
            } else {
                // Clean fallback when voice list is unavailable: try en-IN then en-US (never raw bn with Latin text)
                val enInRes = engine.setLanguage(Locale("en", "IN"))
                if (enInRes == TextToSpeech.LANG_MISSING_DATA || enInRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(Locale.US)
                }
                SelectedVoiceResult(languageCode = "en", isNetworkVoice = false)
            }
        }.getOrElse {
            runCatching { engine.setLanguage(Locale("en", "IN")) }
            SelectedVoiceResult(languageCode = "en", isNetworkVoice = false)
        }
    }

    fun previewVoice(
        context: Context,
        voiceName: String,
        onStarted: () -> Unit,
        onFinished: () -> Unit,
        onError: (String) -> Unit
    ) {
        val previewSession = stopAndAdvanceSession()
        val apiKey = resolveApiKey(context)
        if (!isAqApiKey(apiKey)) {
            onError("Pehle Personal me 'AQ.' API key save karo.")
            return
        }

        val finished = AtomicBoolean(false)
        val gotAudio = AtomicBoolean(false)

        fun finishOnce() {
            if (finished.compareAndSet(false, true)) {
                if (playbackSessionId.get() == previewSession) {
                    stopAndAdvanceSession()
                }
                CoroutineScope(Dispatchers.Main).launch { onFinished() }
            }
        }

        fun errorOnce(msg: String) {
            if (finished.compareAndSet(false, true)) {
                if (playbackSessionId.get() == previewSession) {
                    stopAndAdvanceSession()
                }
                CoroutineScope(Dispatchers.Main).launch { onError(msg) }
            }
        }

        fun fallbackToTtsPreview() {
            if (finished.get() || playbackSessionId.get() != previewSession) return
            runCatching { activeSocket?.close(1000, "Fallback") }
            activeSocket = null
            releaseActiveTrackSafely()
            speakNaturalFemaleFallbackTts(
                context = context,
                session = previewSession,
                spokenText = "Namaste! Main Zoya hoon, aapki har baat sunne ke liye tayyar hoon.",
                bengaliText = "হ্যালো! আমি জোয়া, তোমার সব কথা শোনার জন্য একদম রেডি।",
                englishText = "Hello! I am Zoya, always ready to listen and help you.",
                finished = finished,
                onStarted = onStarted,
                onFinished = { finishOnce() }
            )
        }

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
                if (finished.get() || playbackSessionId.get() != previewSession) return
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
                            delay(800)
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
