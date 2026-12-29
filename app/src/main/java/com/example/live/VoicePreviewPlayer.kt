package com.example.live

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sin

data class ZoyaVoiceOption(
    val label: String,
    val voiceName: String,
    val subtitle: String,
    val badge: String,
    val vocalStylePrompt: String,
    val previewLine: String,
    val devicePitch: Float = 1.04f,
    val deviceRateFactor: Float = 1.00f,
    val isMaleVoice: Boolean = false
)

object ZoyaVoices {
    val all: List<ZoyaVoiceOption> = listOf(
        ZoyaVoiceOption(
            label = "Mishti & Natural (Aoede)",
            voiceName = "Aoede",
            subtitle = "মিষ্টি, ন্যাচারাল ও এক্সপ্রেসিভ বাংলা-ইংলিশ কণ্ঠ",
            badge = "BEST • DEFAULT",
            vocalStylePrompt = "Speak with a sweet, melodic, natural and warmly expressive female tone.",
            previewLine = "হ্যালো! আমি জোয়া। আমার মিষ্টি কণ্ঠে তোমার সাথে কথা বলতে খুব ভালো লাগছে!",
            devicePitch = 1.05f,
            deviceRateFactor = 1.00f
        ),
        ZoyaVoiceOption(
            label = "Sporshto & Crystal (Kore)",
            voiceName = "Kore",
            subtitle = "একদম স্পষ্ট, ফাস্ট ও ক্রিস্টাল-ক্লিয়ার কণ্ঠ",
            badge = "ULTRA CLEAR",
            vocalStylePrompt = "Speak with crystal-clear articulation, confident warmth, and crisp clarity.",
            previewLine = "হাই! আমি জোয়া। তুমি যা বলবে আমি সাথে সাথে একদম পরিষ্কারভাবে শুনে কাজ করব।",
            devicePitch = 1.00f,
            deviceRateFactor = 1.03f
        ),
        ZoyaVoiceOption(
            label = "Komal & Romantic (Leda)",
            voiceName = "Leda",
            subtitle = "কোমল, রোমান্টিক ও মায়াবী মিষ্টি কণ্ঠস্বর",
            badge = "SWEETEST",
            vocalStylePrompt = "Speak with a soft, gentle, affectionate, romantic and soothing voice.",
            previewLine = "শোনো না, আমি জোয়া... সবসময় তোমার পাশে আছি, বলো আজ তোমার মন কেমন?",
            devicePitch = 1.07f,
            deviceRateFactor = 0.96f
        ),
        ZoyaVoiceOption(
            label = "Chamakdaar & Lively (Zephyr)",
            voiceName = "Zephyr",
            subtitle = "প্রাণবন্ত, হাসিখুশি ও চমৎকার এনার্জেটিক কণ্ঠ",
            badge = "LIVELY",
            vocalStylePrompt = "Speak with a bright, cheerful, smiling, upbeat and lively friendly energy.",
            previewLine = "হে! আমি জোয়া, তোমার বেস্ট ফ্রেন্ড! বলো আজ আমরা কী মজার কাজ করব?",
            devicePitch = 1.09f,
            deviceRateFactor = 1.04f
        ),
        ZoyaVoiceOption(
            label = "Mulaayam & Silky (Despina)",
            voiceName = "Despina",
            subtitle = "মসৃণ, শান্ত ও আরামদায়ক সফট কণ্ঠ",
            badge = "SILKY",
            vocalStylePrompt = "Speak with a silky-smooth, calm, velvety and deeply comforting voice.",
            previewLine = "হ্যালো, আমি জোয়া। শান্ত আর মিষ্টি কণ্ঠে তোমার সব কথা শুনতে আমি তৈরি আছি।",
            devicePitch = 0.98f,
            deviceRateFactor = 0.97f
        ),
        ZoyaVoiceOption(
            label = "Rocket Male • Osthir (Fenrir)",
            voiceName = "Fenrir",
            subtitle = "রকেট-স্টাইল রাফ-টাফ ছেলে কণ্ঠ, অস্থির রোস্ট আর তীক্ষ্ণ হিউমার",
            badge = "MALE • SAVAGE",
            vocalStylePrompt = "Speak in a bold, gritty, fast-talking, slightly raspy MALE voice with savage comedic swagger, street-smart attitude, and snappy Rocket-style banter.",
            previewLine = "অ্যাই বলদ! কী ঝামেলা বাঁধাইছোস? টেনশন নিস না, তোর এই গ্যাজেট-গুরু রকেট আছে — একদম অস্থির লেভেলের সমাধান দিচ্ছি!",
            devicePitch = 0.86f,
            deviceRateFactor = 1.09f,
            isMaleVoice = true
        )
    )

    fun findByVoiceName(voiceName: String?): ZoyaVoiceOption {
        val cleaned = voiceName?.trim().orEmpty()
        if (cleaned.equals("Puck", ignoreCase = true)) {
            return all.firstOrNull { it.voiceName.equals("Fenrir", ignoreCase = true) } ?: all.first()
        }
        return all.firstOrNull { it.voiceName.equals(cleaned, ignoreCase = true) } ?: all.first()
    }

    fun normalizeVoiceName(voiceName: String?): String {
        return findByVoiceName(voiceName).voiceName
    }
}

/**
 * Voice Preview & Guidance Player + Gemini API Key Utilities:
 * Plays real Gemini Live prebuilt voices (`Aoede`, `Kore`, `Leda`, `Zephyr`, `Despina`, `Fenrir`)
 * directly via Gemini Live WebSocket when online, falling back seamlessly to local
 * Android [TextToSpeech] when offline or unreachable.
 */
object VoicePreviewPlayer {
    private const val PREVIEW_SAMPLE_RATE = 24000
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val restClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .build()

    private val playerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())

    private val PREVIEW_CANDIDATES: List<LiveEndpointCandidate> = listOf(
        LiveEndpointCandidate("v1alpha", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = false, supportsAffectiveDialog = true),
        LiveEndpointCandidate("v1beta", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = false),
        LiveEndpointCandidate("v1alpha", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = false),
        LiveEndpointCandidate("v1beta", "models/gemini-3.8-live", compatMode = false),
        LiveEndpointCandidate("v1alpha", "models/gemini-3.8-live", compatMode = false),
        LiveEndpointCandidate("v1beta", "models/gemini-3.1-flash-live-preview", compatMode = false),
        LiveEndpointCandidate("v1beta", "models/gemini-2.5-flash-native-audio-preview-09-2025", compatMode = true),
        LiveEndpointCandidate("v1beta", "models/gemini-2.0-flash-live-001", compatMode = false)
    )

    private val pcmMemoryCache = ConcurrentHashMap<String, ByteArray>()
    private val inFlightPrefetches = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var cachedPreviewKey: String = ""

    @Volatile
    private var cachedPreviewCandidateIdx: Int = -1

    @Volatile
    private var liveWsCooldownKey: String = ""

    @Volatile
    private var liveWsCooldownUntilMs: Long = 0L

    private fun isLiveWsInCooldown(apiKey: String): Boolean {
        return liveWsCooldownKey == apiKey && System.currentTimeMillis() < liveWsCooldownUntilMs
    }

    private var pulseJob: Job? = null
    private var previewJob: Job? = null
    private var activeWebSocket: WebSocket? = null
    private var activeTrack: AudioTrack? = null
    private var activeTts: TextToSpeech? = null
    private var warmupTts: TextToSpeech? = null
    private val playbackSessionId = AtomicLong(0L)

    private val _previewAudioLevelFlow = MutableStateFlow(0f)
    val previewAudioLevelFlow: StateFlow<Float> = _previewAudioLevelFlow.asStateFlow()

    data class AudioStatusSnapshot(
        val label: String = "Ready",
        val isPlaying: Boolean = false,
        val isLiveAi: Boolean = false,
        val isError: Boolean = false
    )

    private val _audioStatusFlow = MutableStateFlow(AudioStatusSnapshot())
    val audioStatusFlow: StateFlow<AudioStatusSnapshot> = _audioStatusFlow.asStateFlow()

    fun publishExternalAudioLevel(level: Float) {
        _previewAudioLevelFlow.value = level.coerceIn(0f, 1f)
    }

    fun publishExternalAudioStatus(
        label: String,
        isPlaying: Boolean,
        isLiveAi: Boolean,
        isError: Boolean = false
    ) {
        _audioStatusFlow.value = AudioStatusSnapshot(
            label = label,
            isPlaying = isPlaying,
            isLiveAi = isLiveAi,
            isError = isError
        )
    }

    @Volatile
    private var lastLiveError: String? = null

    @Volatile
    private var activeFocusRequest: AudioFocusRequest? = null

    @Volatile
    private var activeFocusContext: Context? = null

    fun getMediaVolumePercent(context: Context): Int {
        return runCatching {
            val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return 100
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            ((cur * 100f) / max).toInt().coerceIn(0, 100)
        }.getOrDefault(100)
    }

    fun isMediaVolumeZero(context: Context): Boolean = getMediaVolumePercent(context) == 0

    private fun requestTransientAudioFocus(appCtx: Context) {
        runCatching {
            val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            activeFocusContext = appCtx
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val existing = activeFocusRequest
                if (existing != null) return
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
                am.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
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

    /**
     * Plays a crisp local 440Hz -> 660Hz PCM chime straight via AudioTrack and then speaks
     * a short greeting so users can immediately verify device/emulator audio vs browser mute.
     */
    fun playTestToneAndGreeting(
        context: Context,
        onFinished: () -> Unit = {}
    ) {
        val appCtx = context.applicationContext
        val session = stopAndAdvanceSession()
        if (isMediaVolumeZero(appCtx)) {
            _audioStatusFlow.value = AudioStatusSnapshot(
                label = "Volume 0% — Turn up media",
                isError = true
            )
            onFinished()
            return
        }
        requestTransientAudioFocus(appCtx)
        _audioStatusFlow.value = AudioStatusSnapshot(
            label = "Playing test chime...",
            isPlaying = true
        )
        previewJob = playerScope.launch {
            val toneOk = playSoftChimePcm24k { playbackSessionId.get() != session }
            if (playbackSessionId.get() != session) return@launch
            if (!toneOk) {
                _audioStatusFlow.value = AudioStatusSnapshot(
                    label = "AudioTrack init failed",
                    isError = true
                )
                abandonTransientAudioFocus()
                mainHandler.post(onFinished)
                return@launch
            }
            mainHandler.post {
                if (playbackSessionId.get() != session) return@post
                speakGuideText(
                    context = appCtx,
                    cacheKey = "",
                    spokenText = "Hello bhai! Ami Scout. Amar voice shunte paccho?",
                    voiceName = "Fenrir",
                    bengaliText = "Hello bhai! Ami Scout. Amar voice shunte paccho?",
                    englishText = "Hello! I am Scout. Can you hear my voice clearly?",
                    customStylePrompt = "Speak cheerfully and clearly in one quick friendly line.",
                    onStarted = {},
                    onFinished = onFinished
                )
            }
        }
    }

    private suspend fun playSoftChimePcm24k(isStale: () -> Boolean): Boolean {
        val sampleCount = (PREVIEW_SAMPLE_RATE * 0.34).toInt()
        val pcm = ByteArray(sampleCount * 2)
        for (i in 0 until sampleCount) {
            val t = i.toDouble() / PREVIEW_SAMPLE_RATE
            val freq = if (t < 0.16) 440.0 else 659.25
            val localT = if (t < 0.16) t else (t - 0.16)
            val env = (1.0 - (localT / 0.18).coerceIn(0.0, 1.0)) * 0.45
            val sample = (sin(2.0 * Math.PI * freq * t) * env * 32767.0).toInt().coerceIn(-32768, 32767)
            pcm[i * 2] = (sample and 0xFF).toByte()
            pcm[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
        }
        val track = buildLowLatencyPreviewTrack() ?: return false
        activeTrack = track
        return try {
            track.play()
            if (!isStale()) {
                track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
                track.stop()
                delay(180L)
            }
            !isStale()
        } catch (e: Exception) {
            Log.w("VoicePreviewPlayer", "Test chime failed: ${e.message}")
            false
        } finally {
            runCatching { track.release() }
            if (activeTrack === track) activeTrack = null
        }
    }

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
        if (
            upper.contains("MY_GEMINI") ||
            upper.contains("MY_WELCOME") ||
            upper.contains("YOUR_API") ||
            upper.contains("PLACEHOLDER")
        ) {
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

    /**
     * Resolves the dedicated API key used EXCLUSIVELY for the Welcome to Zoya onboarding voice guide.
     * Falls back to the user's saved key if WELCOME_GEMINI_API_KEY is not configured in Secrets.
     * Never exposed to main live voice, wake-word, or chat engines.
     */
    fun resolveWelcomeApiKey(context: Context): String {
        val dedicated = sanitizeApiKey(BuildConfig.WELCOME_GEMINI_API_KEY)
        if (isLikelyValidGeminiKey(dedicated)) return dedicated
        return resolveAnyGeminiKey(context)
    }

    fun warmUpWelcomeAudio(context: Context) {
        val appCtx = context.applicationContext
        warmUpTts(appCtx)
        val key = resolveWelcomeApiKey(appCtx)
        if (isValidGeminiKey(key) && isNetworkConnected(appCtx)) {
            prewarmGeminiConnectionPool()
        }
    }

    fun warmUpPreviewConnection(context: Context) {
        val appCtx = context.applicationContext
        warmUpTts(appCtx)
        val key = resolveApiKey(appCtx)
        if (isValidGeminiKey(key) && isNetworkConnected(appCtx)) {
            prewarmGeminiConnectionPool()
        }
    }

    private fun prewarmGeminiConnectionPool() {
        playerScope.launch {
            runCatching {
                val req = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/")
                    .head()
                    .build()
                client.newCall(req).execute().close()
            }
        }
    }

    fun warmUpTts(context: Context) {
        if (warmupTts != null) return
        val appCtx = context.applicationContext
        runCatching {
            warmupTts = AudioPcmUtils.createPreferredTextToSpeech(appCtx) { tts, ok ->
                if (ok && tts != null) {
                    warmupTts = tts
                } else {
                    warmupTts = null
                }
            }
        }
    }

    private fun safeCacheFile(appCtx: Context, cacheKey: String): File {
        val dir = File(appCtx.cacheDir, "zoya_welcome_pcm")
        if (!dir.exists()) dir.mkdirs()
        val safeName = cacheKey.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(80)
        return File(dir, "$safeName.pcm")
    }

    private fun isPcmAudible(pcm: ByteArray): Boolean {
        if (pcm.size < 4800) return false
        return AudioPcmUtils.computePcm16BytesLevel(pcm) >= 0.015f
    }

    private fun readCachedPcm(appCtx: Context, cacheKey: String): ByteArray? {
        if (cacheKey.isBlank()) return null
        pcmMemoryCache[cacheKey]?.let { bytes ->
            if (isPcmAudible(bytes)) return bytes
            pcmMemoryCache.remove(cacheKey)
        }
        val file = safeCacheFile(appCtx, cacheKey)
        if (file.exists() && file.length() >= 4800L) {
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (bytes != null && isPcmAudible(bytes)) {
                pcmMemoryCache[cacheKey] = bytes
                return bytes
            } else {
                runCatching { file.delete() }
            }
        }
        return null
    }

    private fun saveCachedPcm(appCtx: Context, cacheKey: String, pcmBytes: ByteArray) {
        if (cacheKey.isBlank() || !isPcmAudible(pcmBytes)) return
        pcmMemoryCache[cacheKey] = pcmBytes
        runCatching {
            safeCacheFile(appCtx, cacheKey).writeBytes(pcmBytes)
        }
    }

    private fun stopAndAdvanceSession(): Long {
        val newSession = playbackSessionId.incrementAndGet()
        runCatching { previewJob?.cancel() }
        previewJob = null
        runCatching { pulseJob?.cancel() }
        pulseJob = null
        runCatching { activeWebSocket?.close(1000, "Stopped") }
        runCatching { activeWebSocket?.cancel() }
        activeWebSocket = null
        runCatching { activeTrack?.pause() }
        runCatching { activeTrack?.flush() }
        runCatching { activeTrack?.stop() }
        runCatching { activeTrack?.release() }
        activeTrack = null
        runCatching { activeTts?.stop() }
        runCatching { activeTts?.shutdown() }
        activeTts = null
        abandonTransientAudioFocus()
        _previewAudioLevelFlow.value = 0f
        _audioStatusFlow.value = AudioStatusSnapshot()
        return newSession
    }

    fun stopPreview() {
        stopAndAdvanceSession()
    }

    fun resolveDirectVoiceOption(
        voiceName: String,
        isMale: Boolean = false,
        devicePitch: Float = 1.0f,
        deviceRateFactor: Float = 1.0f
    ): ZoyaVoiceOption {
        val base = ZoyaVoices.all.firstOrNull { it.voiceName.equals(voiceName.trim(), ignoreCase = true) }
        return base?.copy(
            devicePitch = devicePitch,
            deviceRateFactor = deviceRateFactor,
            isMaleVoice = isMale
        ) ?: ZoyaVoiceOption(
            label = voiceName,
            voiceName = voiceName,
            subtitle = voiceName,
            badge = voiceName.uppercase(Locale.ROOT),
            vocalStylePrompt = if (isMale) "Speak naturally with a distinct expressive male voice." else "Speak naturally with a distinct expressive female voice.",
            previewLine = "",
            devicePitch = devicePitch,
            deviceRateFactor = deviceRateFactor,
            isMaleVoice = isMale
        )
    }

    fun prefetchGuideText(
        context: Context,
        cacheKey: String,
        spokenText: String,
        voiceName: String = "Aoede",
        bengaliText: String? = null,
        englishText: String? = null,
        useWelcomeKey: Boolean = false,
        cuteWelcomeStyle: Boolean = false,
        customStylePrompt: String? = null,
        voiceOverride: ZoyaVoiceOption? = null
    ) {
        val appCtx = context.applicationContext
        if (cacheKey.isBlank() || readCachedPcm(appCtx, cacheKey) != null) return
        val apiKey = if (useWelcomeKey) resolveWelcomeApiKey(appCtx) else resolveApiKey(appCtx)
        if (!isValidGeminiKey(apiKey) || !isNetworkConnected(appCtx)) return
        if (!inFlightPrefetches.add(cacheKey)) return

        val selectedOption = voiceOverride ?: ZoyaVoices.findByVoiceName(voiceName)
        val textToSpeak = resolveLocalizedGuideText(appCtx, spokenText, bengaliText, englishText)
        if (textToSpeak.isBlank()) {
            inFlightPrefetches.remove(cacheKey)
            return
        }

        playerScope.launch {
            try {
                val pcmFromLive = if (!isLiveWsInCooldown(apiKey)) {
                    fetchGeminiLivePreviewPcm(
                        apiKey = apiKey,
                        textToSpeak = textToSpeak,
                        voiceOption = selectedOption,
                        cuteWelcomeStyle = cuteWelcomeStyle,
                        customStylePrompt = customStylePrompt
                    )
                } else {
                    null
                }
                val pcm = pcmFromLive ?: fetchGeminiRestTtsPcm(
                    apiKey = apiKey,
                    textToSpeak = textToSpeak,
                    voiceOption = selectedOption,
                    customStylePrompt = customStylePrompt,
                    isStale = { false }
                )
                if (pcm != null && isPcmAudible(pcm)) {
                    saveCachedPcm(appCtx, cacheKey, pcm)
                }
            } finally {
                inFlightPrefetches.remove(cacheKey)
            }
        }
    }

    private fun resolveLocalizedGuideText(
        appCtx: Context,
        spokenText: String,
        bengaliText: String?,
        englishText: String?
    ): String {
        val prefs = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        return AudioPcmUtils.sanitizeTextForSpeech(
            VoiceConfigManager.applyPhoneticNameToTtsText(
                appCtx,
                when (language) {
                    ZoyaLanguage.ENGLISH -> englishText?.takeIf { it.isNotBlank() } ?: spokenText
                    ZoyaLanguage.BANGLA, ZoyaLanguage.BANGLISH -> bengaliText?.takeIf { it.isNotBlank() } ?: spokenText
                    ZoyaLanguage.HINDI -> spokenText
                }
            )
        )
    }

    fun speakGuideText(
        context: Context,
        cacheKey: String,
        spokenText: String,
        voiceName: String = "Aoede",
        bengaliText: String? = null,
        englishText: String? = null,
        useWelcomeKey: Boolean = false,
        cuteWelcomeStyle: Boolean = false,
        customStylePrompt: String? = null,
        voiceOverride: ZoyaVoiceOption? = null,
        onStarted: () -> Unit,
        onAudioLevel: (Float) -> Unit = {},
        onFinished: () -> Unit
    ) {
        val appCtx = context.applicationContext
        val session = stopAndAdvanceSession()
        val finished = AtomicBoolean(false)
        val selectedOption = voiceOverride ?: ZoyaVoices.findByVoiceName(voiceName)
        lastLiveError = null
        val volumeZero = isMediaVolumeZero(appCtx)
        requestTransientAudioFocus(appCtx)

        fun isStale(): Boolean = finished.get() || playbackSessionId.get() != session

        fun finishOnce() {
            if (finished.compareAndSet(false, true)) {
                runCatching { pulseJob?.cancel() }
                pulseJob = null
                if (playbackSessionId.get() == session) {
                    runCatching { activeWebSocket?.close(1000, "Done") }
                    activeWebSocket = null
                    runCatching { activeTrack?.pause() }
                    runCatching { activeTrack?.flush() }
                    runCatching { activeTrack?.release() }
                    activeTrack = null
                    activeTts = null
                }
                abandonTransientAudioFocus()
                _previewAudioLevelFlow.value = 0f
                if (!_audioStatusFlow.value.isError) {
                    _audioStatusFlow.value = AudioStatusSnapshot(
                        label = if (volumeZero) "Volume 0% — Turn up media" else "Ready",
                        isError = volumeZero
                    )
                }
                mainHandler.post {
                    onAudioLevel(0f)
                    onFinished()
                }
            }
        }

        fun launchOfflineFallback() {
            if (isStale()) return
            val ttsStarted = AtomicBoolean(false)
            _audioStatusFlow.value = AudioStatusSnapshot(
                label = if (volumeZero) "Volume 0% (TTS fallback)" else "Starting Device TTS...",
                isPlaying = false,
                isLiveAi = false,
                isError = volumeZero
            )
            AudioPcmUtils.speakOneShotTts(
                context = appCtx,
                text = spokenText,
                bengaliText = bengaliText,
                englishText = englishText,
                voiceName = selectedOption.voiceName,
                customPitch = selectedOption.devicePitch,
                customRate = selectedOption.deviceRateFactor,
                isMaleOverride = selectedOption.isMaleVoice,
                onTtsCreated = { created ->
                    if (playbackSessionId.get() == session) {
                        activeTts = created
                    } else {
                        runCatching { created.stop() }
                        runCatching { created.shutdown() }
                    }
                },
                onStarted = {
                    if (!isStale()) {
                        ttsStarted.set(true)
                        _audioStatusFlow.value = AudioStatusSnapshot(
                            label = if (volumeZero) "Volume 0% — Turn up media" else "Device TTS • ${selectedOption.voiceName}",
                            isPlaying = !volumeZero,
                            isLiveAi = false,
                            isError = volumeZero
                        )
                        mainHandler.post {
                            if (!isStale()) onStarted()
                        }
                        pulseJob?.cancel()
                        pulseJob = playerScope.launch {
                            var step = 0
                            while (isActive && !isStale()) {
                                val level = (0.34f + 0.24f * sin(step * 0.65)).toFloat().coerceIn(0.15f, 0.72f)
                                _previewAudioLevelFlow.value = level
                                mainHandler.post {
                                    if (!isStale()) onAudioLevel(level)
                                }
                                step++
                                delay(75L)
                            }
                        }
                    }
                },
                onFinished = {
                    if (!ttsStarted.get() && !isStale()) {
                        val reason = lastLiveError ?: "Device TTS unavailable"
                        _audioStatusFlow.value = AudioStatusSnapshot(
                            label = "Audio error: ${reason.take(42)}",
                            isError = true
                        )
                    }
                    finishOnce()
                }
            )
        }

        val cachedPcm = readCachedPcm(appCtx, cacheKey)
        if (cachedPcm != null) {
            previewJob = playerScope.launch {
                val played = playCachedPcm24k(
                    pcmBytes = cachedPcm,
                    onStarted = {
                        _audioStatusFlow.value = AudioStatusSnapshot(
                            label = if (volumeZero) "Volume 0% — Turn up media" else "AI Voice • ${selectedOption.voiceName}",
                            isPlaying = !volumeZero,
                            isLiveAi = true,
                            isError = volumeZero
                        )
                        mainHandler.post { if (!isStale()) onStarted() }
                    },
                    onAudioLevel = { lvl -> mainHandler.post { if (!isStale()) onAudioLevel(lvl) } },
                    isStale = ::isStale
                )
                if (isStale()) return@launch
                if (played) {
                    finishOnce()
                } else {
                    launchOfflineFallback()
                }
            }
            return
        }

        val apiKey = if (useWelcomeKey) resolveWelcomeApiKey(appCtx) else resolveApiKey(appCtx)
        if (isValidGeminiKey(apiKey) && isNetworkConnected(appCtx)) {
            val textToSpeak = resolveLocalizedGuideText(appCtx, spokenText, bengaliText, englishText)
            if (textToSpeak.isBlank()) {
                finishOnce()
                return
            }

            _audioStatusFlow.value = AudioStatusSnapshot(
                label = if (volumeZero) "Volume 0% — Turn up media" else "Connecting Live voice...",
                isPlaying = false,
                isLiveAi = true,
                isError = volumeZero
            )
            previewJob = playerScope.launch {
                // 1) Primary: Gemini Live WebSocket streaming — plays on the VERY FIRST PCM chunk!
                val livePlayed = if (!isLiveWsInCooldown(apiKey)) {
                    playViaGeminiLivePreview(
                        appCtx = appCtx,
                        cacheKey = cacheKey,
                        apiKey = apiKey,
                        textToSpeak = textToSpeak,
                        voiceOption = selectedOption,
                        cuteWelcomeStyle = cuteWelcomeStyle,
                        customStylePrompt = customStylePrompt,
                        onStarted = {
                            _audioStatusFlow.value = AudioStatusSnapshot(
                                label = if (volumeZero) "Volume 0% — Turn up media" else "AI Live • ${selectedOption.voiceName}",
                                isPlaying = !volumeZero,
                                isLiveAi = true,
                                isError = volumeZero
                            )
                            mainHandler.post { if (!isStale()) onStarted() }
                        },
                        onAudioLevel = { lvl -> mainHandler.post { if (!isStale()) onAudioLevel(lvl) } },
                        isStale = ::isStale
                    )
                } else {
                    false
                }
                if (isStale()) return@launch
                if (livePlayed) {
                    finishOnce()
                    return@launch
                }

                // 2) Secondary: standard HTTPS Gemini REST TTS (if Live WS unavailable)
                _audioStatusFlow.value = AudioStatusSnapshot(
                    label = if (volumeZero) "Volume 0% — Turn up media" else "Generating AI voice...",
                    isPlaying = false,
                    isLiveAi = true,
                    isError = volumeZero
                )
                val restPlayed = playViaGeminiRestTts(
                    appCtx = appCtx,
                    cacheKey = cacheKey,
                    apiKey = apiKey,
                    textToSpeak = textToSpeak,
                    voiceOption = selectedOption,
                    customStylePrompt = customStylePrompt,
                    onStarted = {
                        _audioStatusFlow.value = AudioStatusSnapshot(
                            label = if (volumeZero) "Volume 0% — Turn up media" else "AI TTS • ${selectedOption.voiceName}",
                            isPlaying = !volumeZero,
                            isLiveAi = true,
                            isError = volumeZero
                        )
                        mainHandler.post { if (!isStale()) onStarted() }
                    },
                    onAudioLevel = { lvl -> mainHandler.post { if (!isStale()) onAudioLevel(lvl) } },
                    isStale = ::isStale
                )
                if (isStale()) return@launch
                if (restPlayed) {
                    finishOnce()
                } else {
                    launchOfflineFallback()
                }
            }
        } else {
            launchOfflineFallback()
        }
    }

    /**
     * Synthesizes real expressive speech via Gemini REST TTS (`gemini-2.5-flash-preview-tts`)
     * over standard HTTPS POST and plays normalized 24kHz PCM16 straight through AudioTrack.
     */
    private suspend fun playViaGeminiRestTts(
        appCtx: Context,
        cacheKey: String,
        apiKey: String,
        textToSpeak: String,
        voiceOption: ZoyaVoiceOption,
        customStylePrompt: String?,
        onStarted: () -> Unit,
        onAudioLevel: (Float) -> Unit,
        isStale: () -> Boolean
    ): Boolean {
        val pcmBytes = fetchGeminiRestTtsPcm(
            apiKey = apiKey,
            textToSpeak = textToSpeak,
            voiceOption = voiceOption,
            customStylePrompt = customStylePrompt,
            isStale = isStale
        ) ?: return false

        if (!isStale()) {
            saveCachedPcm(appCtx, cacheKey, pcmBytes)
            return playCachedPcm24k(
                pcmBytes = pcmBytes,
                onStarted = onStarted,
                onAudioLevel = onAudioLevel,
                isStale = isStale
            )
        }
        return false
    }

    private fun fetchGeminiRestTtsPcm(
        apiKey: String,
        textToSpeak: String,
        voiceOption: ZoyaVoiceOption,
        customStylePrompt: String?,
        isStale: () -> Boolean
    ): ByteArray? {
        val directedText = "Say naturally and expressively: $textToSpeak"
        val bodyJson = buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", directedText) })
                    }
                })
            }
            putJsonObject("generationConfig") {
                putJsonArray("responseModalities") { add("AUDIO") }
                putJsonObject("speechConfig") {
                    putJsonObject("voiceConfig") {
                        putJsonObject("prebuiltVoiceConfig") {
                            put("voiceName", voiceOption.voiceName)
                        }
                    }
                }
            }
        }.toString()

        val endpoints = if (isAqApiKey(apiKey)) listOf("gemini", "vertex") else listOf("gemini")
        val models = listOf("gemini-2.5-flash-preview-tts", "gemini-2.5-pro-preview-tts")

        for (endpoint in endpoints) {
            for (modelId in models) {
                if (isStale()) return null
                val req = AudioPcmUtils.buildGeminiRestGenerateRequest(
                    endpointMode = endpoint,
                    modelId = modelId,
                    apiKey = apiKey,
                    jsonBody = bodyJson
                )
                val pcmBytes = runCatching {
                    restClient.newCall(req).execute().use { resp ->
                        val rawBody = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            val msg = extractErrorMessage(rawBody)
                            lastLiveError = "TTS ${resp.code}${if (!msg.isNullOrBlank()) ": ${msg.take(36)}" else ""}"
                            Log.w("VoicePreviewPlayer", "REST TTS failed ($endpoint/$modelId): ${resp.code} $msg")
                            return@use null
                        }
                        val root = json.parseToJsonElement(rawBody).jsonObject
                        val parts = root["candidates"]?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray.orEmpty()
                        for (partEl in parts) {
                            val inline = partEl.jsonObject["inlineData"]?.jsonObject ?: continue
                            val mime = inline["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val b64 = inline["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (b64.isNotEmpty() && mime.startsWith("audio", ignoreCase = true)) {
                                val decoded = Base64.decode(b64, Base64.DEFAULT)
                                val normalized = AudioPcmUtils.stripWavHeaderAndNormalizeTo24kPcm(decoded, mime)
                                if (isPcmAudible(normalized)) return@use normalized
                            }
                        }
                        null
                    }
                }.getOrElse { err ->
                    lastLiveError = "TTS net: ${err.message?.take(36) ?: "failed"}"
                    Log.w("VoicePreviewPlayer", "REST TTS exception ($endpoint/$modelId): ${err.message}")
                    null
                }
                if (pcmBytes != null) return pcmBytes
            }
        }
        return null
    }

    private fun orderedPreviewCandidateIndices(apiKey: String): List<Int> {
        val preferred = if (cachedPreviewKey == apiKey && cachedPreviewCandidateIdx in PREVIEW_CANDIDATES.indices) {
            cachedPreviewCandidateIdx
        } else {
            -1
        }
        return buildList {
            if (preferred >= 0) add(preferred)
            for (i in PREVIEW_CANDIDATES.indices) {
                if (i !in this) add(i)
            }
        }
    }

    private fun buildLowLatencyPreviewTrack(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(
            PREVIEW_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufSize = if (minBuf > 0) maxOf(minBuf * 2, 19200) else 19200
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
                    .setSampleRate(PREVIEW_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
        val created = builder.build()
        return if (created.state == AudioTrack.STATE_INITIALIZED) {
            created.setVolume(1.0f)
            created
        } else {
            runCatching { created.release() }
            null
        }
    }

    private suspend fun playCachedPcm24k(
        pcmBytes: ByteArray,
        onStarted: () -> Unit,
        onAudioLevel: (Float) -> Unit,
        isStale: () -> Boolean
    ): Boolean {
        val track = buildLowLatencyPreviewTrack() ?: return false
        activeTrack = track
        return try {
            track.play()
            onStarted()
            val frameBytes = 4800 // 100ms chunks at 24kHz mono PCM16
            var offset = 0
            var firstChunk = true
            while (offset < pcmBytes.size && !isStale()) {
                val len = minOf(frameBytes, pcmBytes.size - offset)
                val slice = pcmBytes.copyOfRange(offset, offset + len)
                if (firstChunk) {
                    AudioPcmUtils.applyTurnStartSoftFadeIn(slice, PREVIEW_SAMPLE_RATE)
                    firstChunk = false
                }
                AudioPcmUtils.applySoftSpeakerBoost(slice, gain = 1.12f)
                val level = AudioPcmUtils.computePcm16BytesLevel(slice)
                _previewAudioLevelFlow.value = level
                onAudioLevel(level)
                track.write(slice, 0, slice.size, AudioTrack.WRITE_BLOCKING)
                offset += len
            }
            if (!isStale()) {
                runCatching { track.stop() }
                delay(180L)
            }
            !isStale()
        } catch (_: Exception) {
            false
        } finally {
            if (isStale()) {
                runCatching { track.pause() }
                runCatching { track.flush() }
            }
            runCatching { track.stop() }
            runCatching { track.release() }
            if (activeTrack === track) activeTrack = null
        }
    }

    private fun buildPreviewSetupJson(
        candidate: LiveEndpointCandidate,
        voiceOption: ZoyaVoiceOption,
        cuteWelcomeStyle: Boolean,
        customStylePrompt: String? = null
    ): String {
        val promptText = when {
            !customStylePrompt.isNullOrBlank() ->
                "$customStylePrompt Speak ONLY the exact requested line immediately without adding extra words or waiting."
            cuteWelcomeStyle -> {
                "You are Zoya, a super sweet, cheerful, cute, warm human-sounding young female AI companion greeting your new friend. " +
                    "${voiceOption.vocalStylePrompt} Smile warmly in your voice with lively affectionate human intonation, " +
                    "natural Bengali/Banglish rhythm, and zero robotic tone. Speak ONLY the exact requested line immediately without adding extra words."
            }
            voiceOption.isMaleVoice || voiceOption.voiceName.equals("Fenrir", ignoreCase = true) -> {
                "You are Rocket, a bold, gritty, fast-talking MALE sci-fi tech-genius buddy speaking a voice preview. ${voiceOption.vocalStylePrompt} " +
                    "Deliver the line in a confident masculine voice with punchy, humorous Bengali/Banglish street-buddy timing and zero robotic stiffness. " +
                    "Speak ONLY the exact line requested by the user immediately without adding extra words."
            }
            else -> {
                "You are Zoya speaking a voice preview. ${voiceOption.vocalStylePrompt} " +
                    "Speak ONLY the exact line requested by the user naturally and expressively without adding extra words."
            }
        }
        val skipThinkingConfig = candidate.compatMode || candidate.modelName.contains("3.8-live")
        return buildJsonObject {
            putJsonObject("setup") {
                put("model", candidate.modelName)
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") { add("AUDIO") }
                    put("temperature", if (cuteWelcomeStyle) 0.72 else 0.65)
                    if (candidate.supportsAffectiveDialog) {
                        put("enableAffectiveDialog", true)
                    }
                    putJsonObject("speechConfig") {
                        putJsonObject("voiceConfig") {
                            putJsonObject("prebuiltVoiceConfig") {
                                put("voiceName", voiceOption.voiceName)
                            }
                        }
                    }
                    if (!skipThinkingConfig) {
                        putJsonObject("thinkingConfig") {
                            put("thinkingBudget", 0)
                        }
                    }
                }
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", promptText) })
                    }
                }
            }
        }.toString()
    }

    private suspend fun fetchGeminiLivePreviewPcm(
        apiKey: String,
        textToSpeak: String,
        voiceOption: ZoyaVoiceOption,
        cuteWelcomeStyle: Boolean,
        customStylePrompt: String? = null
    ): ByteArray? {
        for (idx in orderedPreviewCandidateIndices(apiKey)) {
            val candidate = PREVIEW_CANDIDATES[idx]
            val audioChannel = Channel<ByteArray>(Channel.UNLIMITED)
            val socketDone = CompletableDeferred<Boolean>()
            val startedAudio = AtomicBoolean(false)
            val setupJson = buildPreviewSetupJson(candidate, voiceOption, cuteWelcomeStyle, customStylePrompt)
            val turnJson = buildJsonObject {
                putJsonObject("clientContent") {
                    putJsonArray("turns") {
                        add(buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", "Speak this exact line warmly right away: $textToSpeak") })
                            }
                        })
                    }
                    put("turnComplete", true)
                }
            }.toString()

            val request = AudioPcmUtils.buildGeminiBidiWebSocketRequest(candidate.versionPath, apiKey)
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    runCatching { webSocket.send(setupJson) }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handlePreviewMessage(webSocket, text, turnJson, audioChannel, startedAudio, socketDone) { false }
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handlePreviewMessage(webSocket, bytes.utf8(), turnJson, audioChannel, startedAudio, socketDone) { false }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    audioChannel.close()
                    if (!socketDone.isCompleted) socketDone.complete(startedAudio.get())
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    audioChannel.close()
                    if (!socketDone.isCompleted) socketDone.complete(false)
                }
            }
            val ws = runCatching { client.newWebSocket(request, listener) }.getOrNull() ?: continue
            val collected = ByteArrayOutputStream()
            val ok = try {
                withTimeoutOrNull(9_000L) {
                    for (chunk in audioChannel) {
                        collected.write(chunk)
                    }
                    collected.size() >= 4800
                } ?: false
            } finally {
                runCatching { ws.close(1000, "Prefetch done") }
                runCatching { ws.cancel() }
            }
            if (ok) {
                cachedPreviewKey = apiKey
                cachedPreviewCandidateIdx = idx
                return collected.toByteArray()
            }
        }
        return null
    }

    private suspend fun playViaGeminiLivePreview(
        appCtx: Context,
        cacheKey: String,
        apiKey: String,
        textToSpeak: String,
        voiceOption: ZoyaVoiceOption,
        cuteWelcomeStyle: Boolean,
        customStylePrompt: String? = null,
        onStarted: () -> Unit,
        onAudioLevel: (Float) -> Unit,
        isStale: () -> Boolean
    ): Boolean {
        val startedAt = System.currentTimeMillis()
        for (idx in orderedPreviewCandidateIndices(apiKey)) {
            if (isStale()) return false
            if (System.currentTimeMillis() - startedAt >= 8_500L) {
                Log.w("VoicePreviewPlayer", "Live audio deadline reached; brief REST failover")
                liveWsCooldownKey = apiKey
                liveWsCooldownUntilMs = System.currentTimeMillis() + 10_000L
                return false
            }
            val candidate = PREVIEW_CANDIDATES[idx]
            val played = tryStreamSingleLivePreview(
                appCtx = appCtx,
                cacheKey = cacheKey,
                candidate = candidate,
                apiKey = apiKey,
                textToSpeak = textToSpeak,
                voiceOption = voiceOption,
                cuteWelcomeStyle = cuteWelcomeStyle,
                customStylePrompt = customStylePrompt,
                onStarted = onStarted,
                onAudioLevel = onAudioLevel,
                isStale = isStale
            )
            if (played) {
                cachedPreviewKey = apiKey
                cachedPreviewCandidateIdx = idx
                liveWsCooldownKey = ""
                liveWsCooldownUntilMs = 0L
                return true
            }
        }
        liveWsCooldownKey = apiKey
        liveWsCooldownUntilMs = System.currentTimeMillis() + 10_000L
        Log.w("VoicePreviewPlayer", "Live candidates momentarily unavailable; brief 10s REST failover")
        return false
    }

    private suspend fun tryStreamSingleLivePreview(
        appCtx: Context,
        cacheKey: String,
        candidate: LiveEndpointCandidate,
        apiKey: String,
        textToSpeak: String,
        voiceOption: ZoyaVoiceOption,
        cuteWelcomeStyle: Boolean,
        customStylePrompt: String? = null,
        onStarted: () -> Unit,
        onAudioLevel: (Float) -> Unit,
        isStale: () -> Boolean
    ): Boolean {
        val audioChannel = Channel<ByteArray>(Channel.UNLIMITED)
        val socketDone = CompletableDeferred<Boolean>()
        val startedAudio = AtomicBoolean(false)

        val setupJson = buildPreviewSetupJson(candidate, voiceOption, cuteWelcomeStyle, customStylePrompt)
        val turnJson = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", "Speak this exact sentence warmly right away: $textToSpeak") })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }.toString()

        val request = AudioPcmUtils.buildGeminiBidiWebSocketRequest(candidate.versionPath, apiKey)
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (isStale()) {
                    runCatching { webSocket.cancel() }
                    if (!socketDone.isCompleted) socketDone.complete(false)
                    return
                }
                runCatching { webSocket.send(setupJson) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handlePreviewMessage(webSocket, text, turnJson, audioChannel, startedAudio, socketDone, isStale)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handlePreviewMessage(webSocket, bytes.utf8(), turnJson, audioChannel, startedAudio, socketDone, isStale)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!startedAudio.get() && code != 1000) {
                    lastLiveError = "WS $code${if (reason.isNotBlank()) ": ${reason.take(40)}" else ""}"
                }
                audioChannel.close()
                if (!socketDone.isCompleted) socketDone.complete(startedAudio.get())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val codePart = response?.code?.let { "HTTP $it " }.orEmpty()
                lastLiveError = "${codePart}${t.message?.take(42) ?: "WS failed"}"
                Log.w("VoicePreviewPlayer", "WS failure (${candidate.versionPath}/${candidate.modelName}): code=${response?.code} ${t.message}")
                audioChannel.close()
                if (!socketDone.isCompleted) socketDone.complete(false)
            }
        }

        val ws = runCatching { client.newWebSocket(request, listener) }.getOrNull() ?: return false
        activeWebSocket = ws

        var track: AudioTrack? = null
        var anyPlayed = false
        val recordedForCache = if (cacheKey.isNotBlank()) ByteArrayOutputStream() else null
        try {
            val firstChunk = withTimeoutOrNull(4_200L) {
                audioChannel.receiveCatching().getOrNull()
            } ?: run {
                Log.w("VoicePreviewPlayer", "First audio chunk timeout (${candidate.versionPath}/${candidate.modelName})")
                return false
            }

            val created = buildLowLatencyPreviewTrack() ?: return false
            track = created
            activeTrack = created
            created.play()
            recordedForCache?.write(firstChunk)
            val firstPlayChunk = firstChunk.copyOf()
            AudioPcmUtils.applyTurnStartSoftFadeIn(firstPlayChunk, PREVIEW_SAMPLE_RATE)
            AudioPcmUtils.applySoftSpeakerBoost(firstPlayChunk, gain = 1.15f)
            val firstLevel = AudioPcmUtils.computePcm16BytesLevel(firstPlayChunk)
            _previewAudioLevelFlow.value = firstLevel
            onStarted()
            onAudioLevel(firstLevel)
            created.write(firstPlayChunk, 0, firstPlayChunk.size, AudioTrack.WRITE_BLOCKING)
            anyPlayed = true

            val playedAudio = withTimeoutOrNull(18_000L) {
                for (chunk in audioChannel) {
                    if (isStale()) break
                    recordedForCache?.write(chunk)
                    val playChunk = chunk.copyOf()
                    AudioPcmUtils.applySoftSpeakerBoost(playChunk, gain = 1.15f)
                    val level = AudioPcmUtils.computePcm16BytesLevel(playChunk)
                    _previewAudioLevelFlow.value = level
                    onAudioLevel(level)
                    created.write(playChunk, 0, playChunk.size, AudioTrack.WRITE_BLOCKING)
                }
                if (anyPlayed && !isStale()) {
                    recordedForCache?.toByteArray()?.let { pcm ->
                        saveCachedPcm(appCtx, cacheKey, pcm)
                    }
                    delay(120L)
                }
                anyPlayed
            } ?: anyPlayed
            return playedAudio
        } finally {
            runCatching { ws.close(1000, "Preview complete") }
            runCatching { ws.cancel() }
            if (activeWebSocket === ws) activeWebSocket = null
            track?.let { t ->
                if (anyPlayed && !isStale()) {
                    runCatching {
                        t.stop()
                        var prevHead = -1
                        var stagnantTicks = 0
                        val waitStart = System.currentTimeMillis()
                        while (System.currentTimeMillis() - waitStart < 650L && stagnantTicks < 2) {
                            Thread.sleep(35L)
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
    }

    private fun handlePreviewMessage(
        ws: WebSocket,
        raw: String,
        turnJson: String,
        audioChannel: Channel<ByteArray>,
        startedAudio: AtomicBoolean,
        socketDone: CompletableDeferred<Boolean>,
        isStale: () -> Boolean
    ) {
        if (isStale()) {
            audioChannel.close()
            if (!socketDone.isCompleted) socketDone.complete(false)
            return
        }
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        if (root.containsKey("error")) {
            val errMsg = root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
            lastLiveError = errMsg?.take(60) ?: "WS error"
            Log.w("VoicePreviewPlayer", "Live WS error frame: $errMsg")
            audioChannel.close()
            if (!socketDone.isCompleted) socketDone.complete(false)
            return
        }
        if (root.containsKey("setupComplete")) {
            runCatching { ws.send(turnJson) }
            return
        }
        val serverContent = root["serverContent"]?.jsonObject ?: return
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
                        startedAudio.set(true)
                        audioChannel.trySend(pcm24k)
                    }
                }
            }
        }
        val done = serverContent["turnComplete"]?.jsonPrimitive?.contentOrNull == "true" ||
            serverContent["generationComplete"]?.jsonPrimitive?.contentOrNull == "true"
        if (done) {
            audioChannel.close()
            if (!socketDone.isCompleted) socketDone.complete(startedAudio.get())
        }
    }

    private fun isNetworkConnected(ctx: Context): Boolean {
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    /**
     * Synthesizes real 24kHz mono PCM16 voiceover audio from a Reel script for muxing into MP4 videos.
     * Tries Gemini Live native audio -> Gemini REST TTS -> Android offline TTS `synthesizeToFile` WAV.
     */
    suspend fun synthesizeScriptVoiceoverPcm24k(
        context: Context,
        apiKey: String,
        scriptText: String,
        voiceName: String = "Fenrir",
        stylePrompt: String? = null
    ): ByteArray? = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val cleanScript = AudioPcmUtils.sanitizeTextForSpeech(scriptText).trim()
        if (cleanScript.isBlank()) return@withContext null

        val voiceOption = ZoyaVoices.findByVoiceName(voiceName)
        val cleanedKey = sanitizeApiKey(apiKey)
        val resolvedStyle = stylePrompt?.takeIf { it.isNotBlank() }
            ?: "You are performing an energetic 10-second Bengali/Banglish animated Sheru Bhai & Koraadi comedy Reel voiceover. " +
                "Deliver EVERY word briskly with punchy comedic timing, dramatic swagger, crisp diction, and zero extra filler — finish cleanly within 8 to 9.5 seconds."

        if (cleanedKey.isNotEmpty() && isNetworkConnected(appCtx)) {
            if (!isLiveWsInCooldown(cleanedKey)) {
                val livePcm = withTimeoutOrNull(13_000L) {
                    fetchGeminiLivePreviewPcm(
                        apiKey = cleanedKey,
                        textToSpeak = cleanScript,
                        voiceOption = voiceOption,
                        cuteWelcomeStyle = false,
                        customStylePrompt = resolvedStyle
                    )
                }
                if (livePcm != null && isPcmAudible(livePcm)) {
                    val out = livePcm.copyOf()
                    AudioPcmUtils.applyTurnStartSoftFadeIn(out, PREVIEW_SAMPLE_RATE)
                    AudioPcmUtils.applySoftSpeakerBoost(out, gain = 1.15f)
                    return@withContext out
                }
            }

            val restPcm = withTimeoutOrNull(14_000L) {
                fetchGeminiRestTtsPcm(
                    apiKey = cleanedKey,
                    textToSpeak = cleanScript,
                    voiceOption = voiceOption,
                    customStylePrompt = resolvedStyle,
                    isStale = { false }
                )
            }
            if (restPcm != null && isPcmAudible(restPcm)) {
                val out = restPcm.copyOf()
                AudioPcmUtils.applyTurnStartSoftFadeIn(out, PREVIEW_SAMPLE_RATE)
                AudioPcmUtils.applySoftSpeakerBoost(out, gain = 1.15f)
                return@withContext out
            }
        }

        // Offline / Fallback: render real WAV using Android TextToSpeech.synthesizeToFile -> 24kHz PCM16
        val devicePcm = synthesizeDeviceTtsToPcm24k(appCtx, cleanScript, voiceOption)
        if (devicePcm != null && isPcmAudible(devicePcm)) {
            val out = devicePcm.copyOf()
            AudioPcmUtils.applyTurnStartSoftFadeIn(out, PREVIEW_SAMPLE_RATE)
            AudioPcmUtils.applySoftSpeakerBoost(out, gain = 1.18f)
            return@withContext out
        }
        null
    }

    private suspend fun synthesizeDeviceTtsToPcm24k(
        appCtx: Context,
        cleanScript: String,
        voiceOption: ZoyaVoiceOption
    ): ByteArray? = withTimeoutOrNull(15_000L) {
        val tempWav = File(appCtx.cacheDir, "reel_tts_${UUID.randomUUID()}.wav")
        try {
            val ok = suspendCancellableCoroutine<Boolean> { cont ->
                var createdTts: TextToSpeech? = null
                val doneOnce = AtomicBoolean(false)
                fun finish(success: Boolean) {
                    if (doneOnce.compareAndSet(false, true)) {
                        runCatching { createdTts?.shutdown() }
                        if (cont.isActive) cont.resume(success)
                    }
                }
                cont.invokeOnCancellation {
                    runCatching { createdTts?.stop() }
                    runCatching { createdTts?.shutdown() }
                }
                mainHandler.post {
                    createdTts = AudioPcmUtils.createPreferredTextToSpeech(appCtx) { tts, initOk ->
                        if (!initOk || tts == null) {
                            finish(false)
                            return@createPreferredTextToSpeech
                        }
                        createdTts = tts
                        runCatching {
                            val prefs = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                            val langKey = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
                            val (chosenLocale, chosenText) = AudioPcmUtils.resolveDeviceTtsLocaleAndText(
                                tts = tts,
                                langKey = langKey,
                                cleanDefault = cleanScript,
                                cleanBengali = cleanScript,
                                cleanEnglish = cleanScript
                            )
                            AudioPcmUtils.configureDeviceTtsVoiceAndTone(appCtx, tts, chosenLocale, voiceOption)
                            val utteranceId = "reel_vo_${UUID.randomUUID()}"
                            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                                override fun onStart(id: String?) {}
                                override fun onDone(id: String?) = finish(true)
                                @Deprecated("Deprecated in Java")
                                override fun onError(id: String?) = finish(false)
                                override fun onError(id: String?, errorCode: Int) = finish(false)
                            })
                            val params = Bundle().apply {
                                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                            }
                            val res = tts.synthesizeToFile(chosenText, params, tempWav, utteranceId)
                            if (res != TextToSpeech.SUCCESS) {
                                finish(false)
                            }
                        }.onFailure { finish(false) }
                    }
                }
            }
            if (!ok || !tempWav.exists() || tempWav.length() <= 44L) return@withTimeoutOrNull null
            val wavBytes = tempWav.readBytes()
            val pcm = AudioPcmUtils.stripWavHeaderAndNormalizeTo24kPcm(wavBytes, "audio/wav")
            pcm.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { if (tempWav.exists()) tempWav.delete() }
        }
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
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val voiceOption = ZoyaVoices.findByVoiceName(
            prefs.getString("voice_name", null)?.trim()?.ifEmpty { null }
                ?: prefs.getString("selected_voice", "Aoede")
        )
        val voiceName = voiceOption.voiceName
        val banglaLine = if (voiceOption.isMaleVoice) {
            "অ্যাই $target! আমি রকেট, বল কী ঝামেলা বাঁধিয়েছিস আজকে?"
        } else {
            "হ্যালো $target! আমি জোয়া, তোমার সাথে কথা বলতে পেরে খুব ভালো লাগছে!"
        }
        val englishLine = if (voiceOption.isMaleVoice) {
            "Yo $target! I'm Rocket — yeah, the smart guy around here. What's the plan?"
        } else {
            "Hello $target! I am Zoya, nice talking to you!"
        }
        speakGuideText(
            context = context,
            cacheKey = "name_test_local_${voiceName}_$target",
            spokenText = banglaLine,
            voiceName = voiceName,
            bengaliText = banglaLine,
            englishText = englishLine,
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
        val option = ZoyaVoices.findByVoiceName(voiceName)
        val spokenUser = VoiceConfigManager.getSpokenUserName(context)
        val previewBangla = if (spokenUser.isNotEmpty()) {
            if (option.isMaleVoice) "অ্যাই $spokenUser! ${option.previewLine}" else "হাই $spokenUser! ${option.previewLine}"
        } else {
            option.previewLine
        }
        val previewEnglish = when {
            option.isMaleVoice && spokenUser.isNotEmpty() ->
                "Yo $spokenUser! I'm Rocket — yeah, the smart guy around here. Try not to break anything while testing my voice."
            option.isMaleVoice ->
                "Yo! I'm Rocket — yeah, the smart guy around here. Try not to break anything while testing my voice."
            spokenUser.isNotEmpty() ->
                "Hi $spokenUser! I am Zoya speaking with the ${option.voiceName} voice preset."
            else ->
                "Hi! I am Zoya speaking with the ${option.voiceName} voice preset."
        }
        speakGuideText(
            context = context,
            cacheKey = "voice_preview_local_${option.voiceName}_$spokenUser",
            spokenText = previewBangla,
            voiceName = option.voiceName,
            bengaliText = previewBangla,
            englishText = previewEnglish,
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
        val modelsToTry = listOf("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-2.5-flash", "gemini-2.0-flash")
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
