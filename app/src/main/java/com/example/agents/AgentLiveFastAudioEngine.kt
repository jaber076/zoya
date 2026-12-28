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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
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
 * 3) Pre-warms and keeps a ready `BidiGenerateContent` WebSocket open from call start.
 * 4) Starts `AudioTrack.play()` + `write()` on the very first arriving audio chunk.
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

    // Fastest native-audio Live endpoints first, with compat fallback for strict endpoints
    private val LIVE_CANDIDATES: List<LiveEndpointCandidate> = listOf(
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

    @Volatile
    private var warmSession: WarmSession? = null

    @Volatile
    private var activeSession: WarmSession? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    private val turnEpoch = AtomicLong(0L)

    @Volatile
    private var cachedCandidateIdx: Int = -1

    @Volatile
    private var cachedKeyHash: Int = 0

    @Volatile
    private var prewarmInFlight: Boolean = false

    @Volatile
    var lastError: String? = null
        private set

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
     * Opens and completes a Gemini Live handshake right when the call screen starts so the
     * user's first question gets instant audio with zero connection delay.
     */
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
        val existing = warmSession
        if (existing != null &&
            existing.openForUse.get() &&
            existing.voiceName.equals(voiceName, ignoreCase = true) &&
            existing.langKey == resolvedLang.key &&
            existing.apiKeyHash == apiKey.hashCode()
        ) {
            return
        }
        if (prewarmInFlight) return
        prewarmInFlight = true
        engineScope.launch {
            try {
                val created = openReadySession(appCtx, apiKey, voiceName, resolvedLang)
                if (created != null) {
                    val stale = synchronized(lock) {
                        val prev = warmSession
                        warmSession = created
                        prev
                    }
                    stale?.let { runCatching { it.ws.close(1000, "Replaced") } }
                    Log.d(TAG, "Warm Live session ready (voice=$voiceName, candidate=${created.candidateIdx})")
                }
            } finally {
                prewarmInFlight = false
            }
        }
    }

    /**
     * Immediately halts any currently playing direct-Live audio turn (barge-in / user speaking).
     */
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
        VoicePreviewPlayer.publishExternalAudioLevel(0f)
    }

    /**
     * Closes both active playback and the pre-warmed socket when leaving the meeting screen.
     */
    fun closeAll() {
        interruptPlayback()
        val oldWarm = synchronized(lock) {
            val s = warmSession
            warmSession = null
            s
        }
        oldWarm?.let {
            runCatching { it.ws.close(1000, "Screen closed") }
            runCatching { it.ws.cancel() }
        }
    }

    data class LiveTurnResult(
        val playedAudio: Boolean,
        val transcript: String
    )

    /**
     * Streams a direct spoken answer from Gemini Live API (`responseModalities: ["AUDIO"]`),
     * playing the very first arriving PCM chunk immediately through `AudioTrack` and emitting
     * live `outputTranscription` text while speaking.
     *
     * Automatically re-warms a fresh Live socket in the background after the turn finishes.
     */
    suspend fun streamReplyDirectly(
        context: Context,
        apiKey: String,
        agent: ZoyaAgentProfile,
        lang: ZoyaLanguage,
        systemInstruction: String,
        userPrompt: String,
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
            VoicePreviewPlayer.publishExternalAudioStatus(
                label = if (volumeZero) "Volume 0% — Turn up media" else "Live AI connecting...",
                isPlaying = false,
                isLiveAi = true,
                isError = volumeZero
            )
        }

        // Reuse the pre-warmed open socket immediately if voice/key/language match!
        val reused: WarmSession? = synchronized(lock) {
            val candidate = warmSession
            if (candidate != null &&
                candidate.openForUse.get() &&
                candidate.readyOk.get() &&
                candidate.voiceName.equals(agent.voiceName, ignoreCase = true) &&
                candidate.langKey == lang.key &&
                candidate.apiKeyHash == apiKey.hashCode()
            ) {
                warmSession = null
                candidate.openForUse.set(false)
                candidate
            } else {
                null
            }
        }

        val session = reused ?: openReadySession(appCtx, apiKey, agent.voiceName, lang)
            ?: return@withContext null

        if (isCancelled()) {
            runCatching { session.ws.close(1000, "Cancelled") }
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

        // Send concise role directive + user question directly over the open WebSocket (0ms handshake!)
        val turnText = buildString {
            append(systemInstruction)
            append("\nUser says: ")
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
            return@withContext null
        }

        var track: AudioTrack? = null
        var playedAny = false
        try {
            if (!speakAudio) {
                // Speaker muted by user: just wait for transcript stream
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

            // Wait quickly for the very first audio chunk and play it IMMEDIATELY (zero extra buffering)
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
                label = if (volumeZero) "Volume 0% — Turn up media" else "AI Live • ${agent.voiceName}",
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
            VoicePreviewPlayer.publishExternalAudioLevel(0f)
            if (speakAudio && !isCancelled()) {
                VoicePreviewPlayer.publishExternalAudioStatus(
                    label = if (volumeZero) "Volume 0% — Turn up media" else "Ready",
                    isPlaying = false,
                    isLiveAi = false,
                    isError = volumeZero
                )
            }
            // Immediately pre-warm the next Live connection in the background for zero-lag follow-ups
            prewarm(appCtx, agent.voiceName, lang)
        }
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
                runCatching { t.stop() }
                delay(160L)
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
        // Compact 100ms-scale stream buffer so first PCM chunk starts outputting instantaneously
        val bufSize = if (minBuf > 0) maxOf(minBuf, 4800) else 4800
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
                    put("temperature", 0.72)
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
                                "You are a witty, super-fast creator studio teammate on a live voice call. " +
                                    "Language rule: ${lang.promptInstruction} " +
                                    "Start speaking immediately in 1-2 crisp, funny, punchy natural sentences. " +
                                    "Never output markdown, asterisks, or long lists."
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
