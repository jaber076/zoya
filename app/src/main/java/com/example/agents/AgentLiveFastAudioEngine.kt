package com.example.agents

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import android.util.Log
import com.example.live.AudioPcmUtils
import com.example.live.LiveEndpointCandidate
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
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
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/**
 * Low-latency direct Gemini Live API audio engine for Zoya Agents.
 *
 * 1) Streams AI replies directly as 24kHz PCM16 audio (no text -> TTS double roundtrip).
 * 2) Disables/minimizes reasoning latency (`thinkingBudget = 0` on supported Live models).
 * 3) Pre-warms and keeps per-voice `BidiGenerateContent` WebSockets open across all 5 agents.
 * 4) Starts `AudioTrack.play()` + `write()` on the very first arriving audio chunk with AudioFocus.
 */
object AgentLiveFastAudioEngine {
    private const val TAG = "AgentLiveFastAudio"
    private const val SAMPLE_RATE = 24000
    private const val PREFS_NAME = "ZoyaAgentLiveCache"
    private const val KEY_CANDIDATE_IDX = "cached_candidate_idx"
    private const val KEY_KEY_HASH = "cached_key_hash"

    private val json = Json { ignoreUnknownKeys = true }
    private val engineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val wsClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    // Fastest expressive native-audio Live endpoints first, with compat fallback for strict endpoints
    private val LIVE_CANDIDATES: List<LiveEndpointCandidate> = listOf(
        LiveEndpointCandidate("v1alpha", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = false, supportsAffectiveDialog = true),
        LiveEndpointCandidate("v1beta", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = false),
        LiveEndpointCandidate("v1alpha", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = false),
        LiveEndpointCandidate("v1beta", "models/gemini-3.8-live", compatMode = false),
        LiveEndpointCandidate("v1alpha", "models/gemini-3.8-live", compatMode = false),
        LiveEndpointCandidate("v1beta", "models/gemini-3.1-flash-live-preview", compatMode = false),
        LiveEndpointCandidate("v1beta", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = true),
        LiveEndpointCandidate("v1beta", "models/gemini-2.0-flash-live-001", compatMode = false)
    )

    private class WarmSession(
        val voiceName: String,
        val langKey: String,
        val apiKeyHash: Int,
        val candidateIdx: Int,
        val ws: WebSocket,
        val ready: CompletableDeferred<Boolean> = CompletableDeferred(),
        val readyOk: AtomicBoolean = AtomicBoolean(false),
        val openForUse: AtomicBoolean = AtomicBoolean(true),
        @Volatile var activeListener: TurnStreamListener? = null
    )

    private interface TurnStreamListener {
        fun onAudioChunk(pcm24k: ByteArray)
        fun onTranscript(chunk: String)
        fun onTurnComplete()
        fun onClosedOrFailed(reason: String?)
    }

    private val lock = Any()

    // Multi-voice pre-warmed socket pool keyed by voiceName.lowercase()
    private val warmSessionPool = ConcurrentHashMap<String, WarmSession>()
    private val prewarmInFlightVoices = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var activeSession: WarmSession? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var activeFocusRequest: AudioFocusRequest? = null

    @Volatile
    private var activeFocusContext: Context? = null

    private val turnEpoch = AtomicLong(0L)

    @Volatile
    private var cachedCandidateIdx: Int = -1

    @Volatile
    private var cachedKeyHash: Int = 0

    @Volatile
    var lastError: String? = null
        private set

    private fun requestTransientAudioFocus(appCtx: Context) {
        runCatching {
            val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            activeFocusContext = appCtx
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (activeFocusRequest != null) return
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .build()
                am.requestAudioFocus(req)
                activeFocusRequest = req
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        }
    }

    private fun abandonTransientAudioFocus() {
        runCatching {
            val ctx = activeFocusContext ?: return
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                activeFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                activeFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
            activeFocusContext = null
        }
    }

    private fun loadCachedCandidate(appCtx: Context, apiKey: String) {
        val hash = apiKey.hashCode()
        if (cachedKeyHash == hash && cachedCandidateIdx in LIVE_CANDIDATES.indices) return
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_KEY_HASH, 0) == hash) {
            val saved = prefs.getInt(KEY_CANDIDATE_IDX, -1)
            if (saved in LIVE_CANDIDATES.indices) {
                cachedKeyHash = hash
                cachedCandidateIdx = saved
            }
        }
    }

    private fun saveCachedCandidate(appCtx: Context, apiKey: String, idx: Int) {
        val hash = apiKey.hashCode()
        cachedKeyHash = hash
        cachedCandidateIdx = idx
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_KEY_HASH, hash)
            .putInt(KEY_CANDIDATE_IDX, idx)
            .apply()
    }

    private fun orderedCandidates(appCtx: Context, apiKey: String): List<Int> {
        loadCachedCandidate(appCtx, apiKey)
        val pref = if (cachedKeyHash == apiKey.hashCode() && cachedCandidateIdx in LIVE_CANDIDATES.indices) {
            cachedCandidateIdx
        } else {
            -1
        }
        return buildList {
            if (pref >= 0) add(pref)
            for (i in LIVE_CANDIDATES.indices) {
                if (i !in this) add(i)
            }
        }
    }

    /**
     * Pre-warms warm ready Live sockets IN PARALLEL across all distinct agent voices so calling ANY
     * agent by name (Scout, Finn, Mimi, Kora, or Bablu) connects with zero handshake lag.
     */
    fun prewarmRoster(
        context: Context,
        voiceNames: List<String>,
        lang: ZoyaLanguage? = null
    ) {
        val appCtx = context.applicationContext
        val apiKey = VoicePreviewPlayer.resolveApiKey(appCtx)
        if (apiKey.isEmpty()) return
        val resolvedLang = lang ?: ZoyaLanguage.fromKey(
            appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                .getString("preferred_language", null)
        )
        val uniqueVoices = voiceNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        engineScope.launch {
            coroutineScope {
                uniqueVoices.map { vName ->
                    async { prewarmSingleVoiceSuspend(appCtx, apiKey, vName, resolvedLang) }
                }.awaitAll()
            }
        }
    }

    fun prewarm(
        context: Context,
        voiceName: String = ZoyaAgentRoster.SCOUT.voiceName,
        lang: ZoyaLanguage? = null
    ) {
        val appCtx = context.applicationContext
        val apiKey = VoicePreviewPlayer.resolveApiKey(appCtx)
        if (apiKey.isEmpty()) return
        val resolvedLang = lang ?: ZoyaLanguage.fromKey(
            appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                .getString("preferred_language", null)
        )
        engineScope.launch {
            prewarmSingleVoiceSuspend(appCtx, apiKey, voiceName, resolvedLang)
        }
    }

    private suspend fun prewarmSingleVoiceSuspend(
        appCtx: Context,
        apiKey: String,
        voiceName: String,
        resolvedLang: ZoyaLanguage
    ) {
        val key = voiceName.lowercase()
        val existing = warmSessionPool[key]
        if (existing != null &&
            existing.openForUse.get() &&
            existing.readyOk.get() &&
            existing.langKey == resolvedLang.key &&
            existing.apiKeyHash == apiKey.hashCode()
        ) {
            return
        }
        if (!prewarmInFlightVoices.add(key)) return
        try {
            val created = openReadySession(appCtx, apiKey, voiceName, resolvedLang)
            if (created != null) {
                val prev = warmSessionPool.put(key, created)
                if (prev != null && prev !== created) {
                    runCatching { prev.ws.close(1000, "Replaced") }
                }
                Log.d(TAG, "Warm Live session ready (voice=$voiceName, candidate=${created.candidateIdx})")
            }
        } finally {
            prewarmInFlightVoices.remove(key)
        }
    }

    fun interruptPlayback() {
        turnEpoch.incrementAndGet()
        val oldActive = synchronized(lock) {
            val s = activeSession
            activeSession = null
            s
        }
        oldActive?.activeListener = null
        oldActive?.let {
            runCatching { it.ws.close(1000, "Interrupted") }
            runCatching { it.ws.cancel() }
        }
        activeTrack?.let { t ->
            runCatching { t.pause() }
            runCatching { t.flush() }
            runCatching { t.stop() }
            runCatching { t.release() }
            if (activeTrack === t) activeTrack = null
        }
        abandonTransientAudioFocus()
        VoicePreviewPlayer.publishExternalAudioLevel(0f)
    }

    fun closeAll() {
        interruptPlayback()
        val pooled = warmSessionPool.values.toList()
        warmSessionPool.clear()
        pooled.forEach { s ->
            runCatching { s.ws.close(1000, "Screen closed") }
            runCatching { s.ws.cancel() }
        }
    }

    data class LiveTurnResult(
        val playedAudio: Boolean,
        val transcript: String
    )

    suspend fun streamReplyDirectly(
        context: Context,
        apiKey: String,
        agent: ZoyaAgentProfile,
        lang: ZoyaLanguage,
        systemInstruction: String,
        userPrompt: String,
        recentContext: List<Pair<String, String>> = emptyList(),
        speakAudio: Boolean,
        onStarted: () -> Unit,
        onTranscriptUpdate: (String) -> Unit
    ): LiveTurnResult? = withContext(Dispatchers.IO) {
        lastError = null
        val myEpoch = turnEpoch.incrementAndGet()
        val appCtx = context.applicationContext
        val volumeZero = VoicePreviewPlayer.isMediaVolumeZero(appCtx)

        fun isCancelled(): Boolean = turnEpoch.get() != myEpoch

        if (speakAudio) {
            requestTransientAudioFocus(appCtx)
            VoicePreviewPlayer.publishExternalAudioStatus(
                label = if (volumeZero) "Volume 0% — Turn up media" else "${agent.name} Live...",
                isPlaying = false,
                isLiveAi = true,
                isError = volumeZero
            )
        }

        val voiceKey = agent.voiceName.lowercase()
        val candidate = warmSessionPool.remove(voiceKey)
        val reused: WarmSession? = if (
            candidate != null &&
            candidate.openForUse.compareAndSet(true, false) &&
            candidate.readyOk.get() &&
            candidate.langKey == lang.key &&
            candidate.apiKeyHash == apiKey.hashCode()
        ) {
            candidate
        } else {
            candidate?.let { runCatching { it.ws.close(1000, "Stale") } }
            null
        }

        val session = reused ?: openReadySession(appCtx, apiKey, agent.voiceName, lang)
            ?: run {
                abandonTransientAudioFocus()
                return@withContext null
            }

        // Immediately start warming the next socket for this voice in parallel with playback
        prewarm(appCtx, agent.voiceName, lang)

        if (isCancelled()) {
            runCatching { session.ws.close(1000, "Cancelled") }
            abandonTransientAudioFocus()
            return@withContext null
        }

        synchronized(lock) { activeSession = session }

        val audioChannel = Channel<ByteArray>(Channel.UNLIMITED)
        val transcriptBuf = StringBuilder()
        val turnDone = CompletableDeferred<Boolean>()
        val startedAnyAudio = AtomicBoolean(false)

        session.activeListener = object : TurnStreamListener {
            override fun onAudioChunk(pcm24k: ByteArray) {
                if (isCancelled()) return
                startedAnyAudio.set(true)
                audioChannel.trySend(pcm24k)
            }

            override fun onTranscript(chunk: String) {
                if (isCancelled() || chunk.isEmpty()) return
                synchronized(transcriptBuf) {
                    transcriptBuf.append(chunk)
                    onTranscriptUpdate(transcriptBuf.toString().trim())
                }
            }

            override fun onTurnComplete() {
                audioChannel.close()
                if (!turnDone.isCompleted) turnDone.complete(startedAnyAudio.get())
            }

            override fun onClosedOrFailed(reason: String?) {
                if (!startedAnyAudio.get() && !reason.isNullOrBlank()) {
                    lastError = reason
                }
                audioChannel.close()
                if (!turnDone.isCompleted) turnDone.complete(startedAnyAudio.get())
            }
        }

        val turnText = buildString {
            appendLine(systemInstruction)
            if (recentContext.isNotEmpty()) {
                appendLine("Recent meeting context:")
                recentContext.takeLast(5).forEach { (spk, txt) ->
                    appendLine("- $spk: ${txt.take(120)}")
                }
            }
            append("User now says: ")
            append(userPrompt)
        }
        val clientPayload = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", turnText) })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }.toString()

        val sent = runCatching { session.ws.send(clientPayload) }.getOrDefault(false)
        if (!sent) {
            lastError = "Live send failed"
            cleanupSession(session, drain = false, track = null)
            abandonTransientAudioFocus()
            return@withContext null
        }

        var track: AudioTrack? = null
        var playedAny = false
        try {
            if (!speakAudio) {
                withTimeoutOrNull(14_000L) {
                    for (@Suppress("UNUSED_VARIABLE") ignored in audioChannel) {
                        if (isCancelled()) break
                    }
                }
                val finalText = synchronized(transcriptBuf) { transcriptBuf.toString().trim() }
                return@withContext if (finalText.isNotEmpty()) {
                    LiveTurnResult(playedAudio = false, transcript = finalText)
                } else {
                    null
                }
            }

            val firstChunk = withTimeoutOrNull(5_500L) {
                audioChannel.receiveCatching().getOrNull()
            } ?: run {
                val finalText = synchronized(transcriptBuf) { transcriptBuf.toString().trim() }
                return@withContext if (finalText.isNotEmpty()) {
                    LiveTurnResult(playedAudio = false, transcript = finalText)
                } else {
                    lastError = lastError ?: "Live audio timeout"
                    null
                }
            }

            if (isCancelled()) return@withContext null

            val created = buildInstantAudioTrack() ?: return@withContext null
            track = created
            activeTrack = created
            created.play()

            val firstOut = firstChunk.copyOf()
            AudioPcmUtils.applyTurnStartSoftFadeIn(firstOut, SAMPLE_RATE)
            AudioPcmUtils.applySoftSpeakerBoost(firstOut, gain = 1.15f)
            val firstLevel = AudioPcmUtils.computePcm16BytesLevel(firstOut)

            onStarted()
            VoicePreviewPlayer.publishExternalAudioStatus(
                label = if (volumeZero) "Volume 0% — Turn up media" else "${agent.name} • Live",
                isPlaying = !volumeZero,
                isLiveAi = true,
                isError = volumeZero
            )
            VoicePreviewPlayer.publishExternalAudioLevel(firstLevel)
            created.write(firstOut, 0, firstOut.size, AudioTrack.WRITE_BLOCKING)
            playedAny = true

            withTimeoutOrNull(28_000L) {
                for (chunk in audioChannel) {
                    if (isCancelled()) break
                    val playOut = chunk.copyOf()
                    AudioPcmUtils.applySoftSpeakerBoost(playOut, gain = 1.15f)
                    val level = AudioPcmUtils.computePcm16BytesLevel(playOut)
                    VoicePreviewPlayer.publishExternalAudioLevel(level)
                    created.write(playOut, 0, playOut.size, AudioTrack.WRITE_BLOCKING)
                }
            }

            val finalText = synchronized(transcriptBuf) { transcriptBuf.toString().trim() }
            return@withContext LiveTurnResult(playedAudio = playedAny, transcript = finalText)
        } finally {
            cleanupSession(session, drain = playedAny && !isCancelled(), track = track)
            abandonTransientAudioFocus()
            VoicePreviewPlayer.publishExternalAudioLevel(0f)
            if (speakAudio && !isCancelled()) {
                VoicePreviewPlayer.publishExternalAudioStatus(
                    label = if (volumeZero) "Volume 0% — Turn up media" else "Ready",
                    isPlaying = false,
                    isLiveAi = false,
                    isError = volumeZero
                )
            }
            // Ensure voice socket stays warm for rapid follow-ups
            prewarm(appCtx, agent.voiceName, lang)
        }
    }

    /**
     * Speaks a pre-composed line immediately using the pre-warmed Gemini Live neural voice pool
     * so deterministic messages (roll call, FB confirmation, errors) never sound robotic.
     */
    suspend fun speakExactLineFast(
        context: Context,
        apiKey: String,
        agent: ZoyaAgentProfile,
        lang: ZoyaLanguage,
        exactText: String,
        onStarted: () -> Unit = {}
    ): Boolean {
        val clean = exactText.trim().take(240)
        if (clean.isEmpty() || apiKey.isEmpty()) return false
        val instruction = "${agent.voiceStylePrompt} ${lang.promptInstruction} " +
            "Speak ONLY the exact line provided warmly, clearly, and like a real human studio professional — " +
            "zero robotic monotony, zero extra commentary."
        val res = streamReplyDirectly(
            context = context,
            apiKey = apiKey,
            agent = agent,
            lang = lang,
            systemInstruction = instruction,
            userPrompt = "Say this exact line naturally right away: $clean",
            recentContext = emptyList(),
            speakAudio = true,
            onStarted = onStarted,
            onTranscriptUpdate = {}
        )
        return res?.playedAudio == true
    }

    private suspend fun cleanupSession(session: WarmSession, drain: Boolean, track: AudioTrack?) {
        session.activeListener = null
        synchronized(lock) {
            if (activeSession === session) activeSession = null
        }
        runCatching { session.ws.close(1000, "Turn done") }
        runCatching { session.ws.cancel() }
        track?.let { t ->
            if (drain) {
                runCatching {
                    t.stop()
                    // Wait smoothly while AudioTrack drains remaining buffered audio so final words aren't cut off
                    var prevHead = -1
                    var stagnantTicks = 0
                    val startMs = System.currentTimeMillis()
                    while (System.currentTimeMillis() - startMs < 700L && stagnantTicks < 2) {
                        delay(35L)
                        val head = runCatching { t.playbackHeadPosition }.getOrDefault(0)
                        if (head == prevHead) stagnantTicks++ else stagnantTicks = 0
                        prevHead = head
                    }
                }
            } else {
                runCatching { t.pause() }
                runCatching { t.flush() }
                runCatching { t.stop() }
            }
            runCatching { t.release() }
            if (activeTrack === t) activeTrack = null
        }
    }

    private fun buildInstantAudioTrack(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        // 400ms ring headroom prevents network jitter underruns/robotic chop while starting instantly on first write
        val bufSize = if (minBuf > 0) maxOf(minBuf * 2, 19200) else 19200
        val created = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        return if (created.state == AudioTrack.STATE_INITIALIZED) {
            created.setVolume(1.0f)
            created
        } else {
            runCatching { created.release() }
            null
        }
    }

    private suspend fun openReadySession(
        appCtx: Context,
        apiKey: String,
        voiceName: String,
        lang: ZoyaLanguage
    ): WarmSession? {
        val indices = orderedCandidates(appCtx, apiKey)
        for (idx in indices) {
            val candidate = LIVE_CANDIDATES[idx]
            val created = tryOpenCandidate(apiKey, idx, candidate, voiceName, lang)
            if (created != null) {
                saveCachedCandidate(appCtx, apiKey, idx)
                return created
            }
        }
        return null
    }

    private suspend fun tryOpenCandidate(
        apiKey: String,
        candidateIdx: Int,
        candidate: LiveEndpointCandidate,
        voiceName: String,
        lang: ZoyaLanguage
    ): WarmSession? {
        val skipThinking = candidate.compatMode || candidate.modelName.contains("3.8-live", ignoreCase = true)
        val setupJson = buildJsonObject {
            putJsonObject("setup") {
                put("model", candidate.modelName)
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") { add("AUDIO") }
                    put("temperature", 0.65)
                    if (candidate.supportsAffectiveDialog) {
                        put("enableAffectiveDialog", true)
                    }
                    putJsonObject("speechConfig") {
                        putJsonObject("voiceConfig") {
                            putJsonObject("prebuiltVoiceConfig") {
                                put("voiceName", voiceName)
                            }
                        }
                    }
                    // Turn thinking OFF for fastest time-to-first-audio on Live models
                    if (!skipThinking) {
                        putJsonObject("thinkingConfig") {
                            put("thinkingBudget", 0)
                        }
                    }
                }
                putJsonObject("outputAudioTranscription") {}
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject {
                            put(
                                "text",
                                "You are a sharp, intelligent, composed creator studio specialist on a live voice call. " +
                                    "Language rule: ${lang.promptInstruction} " +
                                    "Speak with natural human warmth, crisp pacing, and executive clarity — never sound robotic or silly. " +
                                    "Start answering immediately with high-value actionable insight in 1-2 tight sentences. " +
                                    "Never output markdown, asterisks, or long bullet lists."
                            )
                        })
                    }
                }
            }
        }.toString()

        val req = AudioPcmUtils.buildGeminiBidiWebSocketRequest(candidate.versionPath, apiKey)
        val holderRef = java.util.concurrent.atomic.AtomicReference<WarmSession?>(null)
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                runCatching { webSocket.send(setupJson) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                holderRef.get()?.let { handleIncoming(it, text) }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                holderRef.get()?.let { handleIncoming(it, bytes.utf8()) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                val h = holderRef.get() ?: return
                if (!h.ready.isCompleted) h.ready.complete(false)
                h.openForUse.set(false)
                h.activeListener?.onClosedOrFailed(if (code != 1000) "WS $code" else null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val msg = "${response?.code?.let { "HTTP $it " }.orEmpty()}${t.message?.take(40) ?: "WS error"}"
                lastError = msg
                Log.w(TAG, "Open WS fail (${candidate.versionPath}/${candidate.modelName}): $msg")
                val h = holderRef.get() ?: return
                if (!h.ready.isCompleted) h.ready.complete(false)
                h.openForUse.set(false)
                h.activeListener?.onClosedOrFailed(msg)
            }
        }

        val ws = runCatching { wsClient.newWebSocket(req, listener) }.getOrNull() ?: return null
        val holder = WarmSession(
            voiceName = voiceName,
            langKey = lang.key,
            apiKeyHash = apiKey.hashCode(),
            candidateIdx = candidateIdx,
            ws = ws
        )
        holderRef.set(holder)

        val setupOk = withTimeoutOrNull(4_000L) { holder.ready.await() } ?: false
        if (!setupOk) {
            runCatching { ws.close(1000, "Setup timeout") }
            runCatching { ws.cancel() }
            return null
        }
        return holder
    }

    private fun handleIncoming(session: WarmSession, raw: String) {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        if (root.containsKey("error")) {
            val errMsg = root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
            lastError = errMsg?.take(50) ?: "Live error"
            Log.w(TAG, "WS error frame: $errMsg")
            if (!session.ready.isCompleted) session.ready.complete(false)
            session.openForUse.set(false)
            session.activeListener?.onClosedOrFailed(lastError)
            return
        }
        if (root.containsKey("setupComplete")) {
            session.readyOk.set(true)
            if (!session.ready.isCompleted) session.ready.complete(true)
            return
        }

        val serverContent = root["serverContent"]?.jsonObject ?: return
        val listener = session.activeListener

        serverContent["outputTranscription"]?.jsonObject
            ?.get("text")?.jsonPrimitive?.contentOrNull
            ?.let { listener?.onTranscript(it) }

        val parts = serverContent["modelTurn"]?.jsonObject?.get("parts")?.jsonArray.orEmpty()
        for (partEl in parts) {
            val inline = partEl.jsonObject["inlineData"]?.jsonObject ?: continue
            val mime = inline["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val b64 = inline["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (b64.isNotEmpty() && mime.startsWith("audio", ignoreCase = true)) {
                val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                if (decoded != null && decoded.isNotEmpty()) {
                    val pcm24k = AudioPcmUtils.stripWavHeaderAndNormalizeTo24kPcm(decoded, mime)
                    if (pcm24k.isNotEmpty()) {
                        listener?.onAudioChunk(pcm24k)
                    }
                }
            }
        }

        val done = serverContent["turnComplete"]?.jsonPrimitive?.contentOrNull == "true" ||
            serverContent["generationComplete"]?.jsonPrimitive?.contentOrNull == "true"
        if (done) {
            listener?.onTurnComplete()
        }
    }
}
