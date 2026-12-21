package com.example

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.brain.BrainCategory
import com.example.brain.ZoyaBrainRepository
import com.example.chat.ZoyaChatGptManager
import com.example.live.AudioPcmUtils
import com.example.live.DualModelRouter
import com.example.live.EmotionalContextHandler
import com.example.live.EmotionalTone
import com.example.live.LiveSessionManager
import com.example.live.MicrophoneAudioProcessor
import com.example.live.NoiseFilterProfile
import com.example.live.SttHttpExecutor
import com.example.live.SttHttpResponse
import com.example.live.VoiceConfigManager
import com.example.live.VoicePreviewPlayer
import com.example.live.VoiceSttEngine
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import com.example.live.ZoyaVoices
import com.example.live.ZoyaWakeWordEngine
import com.example.tools.ContactNameMatcher
import com.example.tools.ToolExecutionEngine
import com.example.ui.ZoyaOnboardingPrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoiceSystemTest {

    private lateinit var context: Context
    private val testApiKey = "AIzaSyTestFakeKey12345678901234567890"
    private val jsonParser = Json { ignoreUnknownKeys = true }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE).edit()
            .putString("api_key", testApiKey)
            .putString("voice_name", "Aoede")
            .putString("personality_mode", ZoyaPersonality.FRIENDLY.key)
            .putString("preferred_language", ZoyaLanguage.BANGLISH.key)
            .commit()
        VoiceSttEngine.resetEndpointCacheForTest()
        LiveSessionManager.resetEndpointCacheForTest()
        simulateOnlineNetwork()
    }

    private fun simulateOnlineNetwork() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val net = cm.activeNetwork ?: org.robolectric.shadows.ShadowNetwork.newInstance(100)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        org.robolectric.Shadows.shadowOf(cm).setNetworkCapabilities(net, caps)
        org.robolectric.Shadows.shadowOf(cm).setDefaultNetworkActive(true)
    }

    private fun fakeSttJsonResponse(transcript: String): String {
        return buildJsonObject {
            putJsonArray("candidates") {
                add(buildJsonObject {
                    putJsonObject("content") {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", transcript) })
                        }
                    }
                })
            }
        }.toString()
    }

    private class FakeLiveWebSocket(
        private val req: Request,
        private val listener: WebSocketListener,
        private val onClientSend: (FakeLiveWebSocket, String) -> Unit
    ) : WebSocket {
        val sentFrames = CopyOnWriteArrayList<String>()
        var isClosed = false

        fun triggerOpen() {
            val resp = Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(101)
                .message("Switching Protocols")
                .build()
            listener.onOpen(this, resp)
        }

        fun emitServerJson(text: String) {
            listener.onMessage(this, text)
        }

        fun failWith(message: String) {
            listener.onFailure(this, IllegalStateException(message), null)
        }

        override fun request(): Request = req
        override fun queueSize(): Long = 0L
        override fun send(text: String): Boolean {
            if (isClosed) return false
            sentFrames.add(text)
            onClientSend(this, text)
            return true
        }

        override fun send(bytes: ByteString): Boolean = send(bytes.utf8())
        override fun close(code: Int, reason: String?): Boolean {
            if (!isClosed) {
                isClosed = true
                listener.onClosed(this, code, reason.orEmpty())
            }
            return true
        }

        override fun cancel() {
            isClosed = true
        }
    }

    @Test
    fun `pcm normalization, phonetic name, and continuous mic processor preserve audio cleanly`() {
        // WAV at 12kHz -> resampled 2x to 24kHz
        val raw12k = ByteArray(1200) { (it and 0x3F).toByte() }
        val wav12k = AudioPcmUtils.wrapPcmAsWav(raw12k, sampleRate = 12000, channels = 1, bitsPerSample = 16)
        val normalized = AudioPcmUtils.stripWavHeaderAndNormalizeTo24kPcm(wav12k, "audio/wav")
        assertEquals(2400, normalized.size)

        // Phonetic name + markdown cleanup check
        VoiceConfigManager.setUserName(context, "Jabed")
        VoiceConfigManager.setUserPhoneticName(context, "Jaa-bed")
        val cleaned = AudioPcmUtils.sanitizeTextForSpeech("**Hello** Jabed! [smiling] 😊")
        val phoneticOut = VoiceConfigManager.applyPhoneticNameToTtsText(context, cleaned)
        assertTrue(phoneticOut.contains("Jaa-bed"))
        assertFalse(phoneticOut.contains("**"))
        assertFalse(phoneticOut.contains("[smiling]"))
        assertFalse(phoneticOut.contains("😊"))

        // Verify local voice tone presets preserve the 6 named options including Rocket Male (Fenrir)
        assertEquals(6, ZoyaVoices.all.size)
        assertTrue(ZoyaVoices.findByVoiceName("Leda").devicePitch > ZoyaVoices.findByVoiceName("Despina").devicePitch)
        val rocketVoice = ZoyaVoices.findByVoiceName("Fenrir")
        assertEquals("Fenrir", rocketVoice.voiceName)
        assertTrue(rocketVoice.isMaleVoice)
        assertTrue(rocketVoice.devicePitch < 0.92f)
        assertEquals("Fenrir", ZoyaVoices.findByVoiceName("Puck").voiceName)
        assertTrue(rocketVoice.label.contains("Rocket", ignoreCase = true))
        val rocketProsody = EmotionalContextHandler.resolveProsodyProfile(ZoyaPersonality.ROCKET, EmotionalTone.NEUTRAL)
        assertTrue(rocketProsody.speechRate > 1.05f)
        val rocketEnriched = EmotionalContextHandler.enrichTextTurnWithEmotionalContext(
            "Ei gadget ta fix koro",
            EmotionalTone.NEUTRAL,
            ZoyaPersonality.ROCKET,
            ZoyaLanguage.BANGLISH
        )
        assertTrue(rocketEnriched.contains("Mode=ROCKET_MALE"))

        // Verify Bengali script transliterates cleanly to speakable Latin fallback
        val transliterated = AudioPcmUtils.transliterateBengaliForSpeech("হ্যালো! আমি জোয়া।")
        assertTrue(transliterated.isNotBlank())
        assertFalse(AudioPcmUtils.containsBengaliScript(transliterated))
        assertTrue(transliterated.contains("Zoya", ignoreCase = true) || transliterated.contains("joya", ignoreCase = true))

        // Continuous MicrophoneAudioProcessor streams every 20ms frame without cutting off onset/tail
        val processor = MicrophoneAudioProcessor(sampleRate = 16000, frameSize = 320, continuousStreamMode = true)
        val speechFrame = ShortArray(320) { i ->
            if ((i / 10) % 2 == 0) 2400.toShort() else (-2400).toShort()
        }
        val silentFrame = ShortArray(320) { 0 }
        val speechOut = processor.process(speechFrame, 320, 1000L)
        assertTrue(speechOut.framesToSend.isNotEmpty())
        assertTrue(speechOut.isSpeechActive)
        assertTrue(speechOut.normalizedLevel > 0f)

        val quietOut = processor.process(silentFrame, 320, 2000L)
        assertTrue(quietOut.framesToSend.isNotEmpty())
    }

    @Test
    fun `gemini live websocket connects with brain memory tools voice streaming and native interruption`() = runBlocking {
        val brainRepo = ZoyaBrainRepository(context)
        brainRepo.addMemory(BrainCategory.LIKE, "Black coffee without sugar")
        val memories = brainRepo.getMemoriesOnce()
        assertTrue(memories.any { it.content == "Black coffee without sugar" })

        val interruptCount = AtomicInteger(0)
        val emittedAudioChunks = CopyOnWriteArrayList<ByteArray>()
        val requestedUrls = CopyOnWriteArrayList<String>()
        var capturedSetupJson = ""
        val sentRealtimePcmFrames = CopyOnWriteArrayList<String>()
        val sentToolResponses = CopyOnWriteArrayList<String>()
        var activeFakeSocket: FakeLiveWebSocket? = null
        val connectAttempt = AtomicInteger(0)

        val session = LiveSessionManager(
            context = context,
            toolEngine = ToolExecutionEngine(context),
            onAudioOut = { emittedAudioChunks.add(it) },
            onInterrupt = { interruptCount.incrementAndGet() },
            isAudioPlaybackBusy = { false },
            webSocketFactory = { req, listener ->
                requestedUrls.add(req.url.toString())
                val attempt = connectAttempt.incrementAndGet()
                val ws = FakeLiveWebSocket(req, listener) { socket, text ->
                    val root = jsonParser.parseToJsonElement(text).jsonObject
                    when {
                        root.containsKey("setup") -> {
                            capturedSetupJson = text
                            if (attempt == 1) {
                                // First endpoint fails -> automatic failover to next candidate!
                                socket.failWith("1008 model not found on v1beta")
                            } else {
                                socket.emitServerJson("""{"setupComplete":{}}""")
                            }
                        }
                        root.containsKey("realtimeInput") -> {
                            sentRealtimePcmFrames.add(text)
                        }
                        root.containsKey("toolResponse") -> {
                            sentToolResponses.add(text)
                        }
                    }
                }
                activeFakeSocket = ws
                ws.triggerOpen()
                ws
            }
        )

        // Check ZoyaState never includes THINKING
        val stateNames = ZoyaState.entries.map { it.name }
        assertFalse(stateNames.contains("THINKING"))
        assertTrue(stateNames.contains("LISTENING"))
        assertTrue(stateNames.contains("SPEAKING"))

        VoiceConfigManager.setListeningPatience(context, com.example.live.ListeningPatienceMode.FULL_CONTEXT)
        context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
            .edit().putString("voice_name", "Leda").apply()

        session.startSession()
        val readyDeadline = System.currentTimeMillis() + 2000L
        while (System.currentTimeMillis() < readyDeadline && !session.isSessionReady.value) {
            delay(20L)
        }

        assertTrue(session.isSessionReady.value)
        assertEquals(2, connectAttempt.get()) // Failed 1st, succeeded on 2nd candidate
        assertEquals(ZoyaState.LISTENING, session.zoyaState.value)
        assertNotNull(session.lastConnectLatencyMs.value)
        assertTrue((session.lastConnectLatencyMs.value ?: 0L) >= 1L)
        assertEquals(0f, VoicePreviewPlayer.previewAudioLevelFlow.value, 0.001f)

        // Verify setup payload includes voiceName, endOfSpeechSensitivity, activityHandling, prefixPaddingMs, tools, and Brain Memory
        val setupObj = jsonParser.parseToJsonElement(capturedSetupJson).jsonObject["setup"]!!.jsonObject
        val voiceName = setupObj["generationConfig"]?.jsonObject?.get("speechConfig")?.jsonObject
            ?.get("voiceConfig")?.jsonObject?.get("prebuiltVoiceConfig")?.jsonObject
            ?.get("voiceName")?.jsonPrimitive?.content
        assertEquals("Leda", voiceName)
        assertTrue(capturedSetupJson.contains("END_OF_SPEECH_SENSITIVITY_LOW"))
        assertTrue(capturedSetupJson.contains("START_OF_ACTIVITY_INTERRUPTS"))
        assertTrue(capturedSetupJson.contains("\"prefixPaddingMs\":180"))
        assertTrue(capturedSetupJson.contains("Black coffee without sugar"))
        assertTrue(capturedSetupJson.contains("openApp"))

        // Verify persisted working candidate index (index 1 succeeded after index 0 failed)
        val cachedIdx = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
            .getInt("live_cached_candidate_idx", -1)
        assertEquals(1, cachedIdx)

        // Stream a single 20ms 16 kHz PCM16 frame (640 bytes) -> zero-copy fast path dispatches immediately
        val pcmChunk = ShortArray(320) { (it * 15).toShort() }
        session.sendPcm16Chunk(pcmChunk, 320)
        assertEquals(1, sentRealtimePcmFrames.size)
        assertTrue(sentRealtimePcmFrames.first().contains("audio/pcm;rate=16000"))

        // Simulate Gemini Live server audio + transcriptions + turnComplete
        val sampleOutPcm = ByteArray(4800) { (it and 0x5F).toByte() }
        val b64Out = Base64.encodeToString(sampleOutPcm, Base64.NO_WRAP)
        activeFakeSocket!!.emitServerJson(
            """
            {
              "serverContent": {
                "inputTranscription": { "text": "Amar ki coffee pochondo?" },
                "outputTranscription": { "text": "Tomar black coffee khub pochondo!" },
                "modelTurn": {
                  "parts": [
                    { "inlineData": { "mimeType": "audio/pcm;rate=24000", "data": "$b64Out" } }
                  ]
                }
              }
            }
            """.trimIndent()
        )
        assertEquals(ZoyaState.SPEAKING, session.zoyaState.value)
        assertEquals(1, emittedAudioChunks.size)
        assertEquals(4800, emittedAudioChunks.first().size)

        // Simulate native serverContent.interrupted -> immediate barge-in & return to LISTENING
        val prevInterrupts = interruptCount.get()
        activeFakeSocket!!.emitServerJson("""{"serverContent":{"interrupted":true}}""")
        assertTrue(interruptCount.get() > prevInterrupts)
        assertEquals(ZoyaState.LISTENING, session.zoyaState.value)

        val msgs = session.messages.value
        assertTrue(msgs.any { it.contains("You: Amar ki coffee pochondo?") })
        assertTrue(msgs.any { it.contains("Zoya: Tomar black coffee khub pochondo!") })

        // Simulate direct toolCall -> toolResponse execution
        activeFakeSocket!!.emitServerJson(
            """
            {
              "toolCall": {
                "functionCalls": [
                  { "id": "call-1", "name": "getBatteryAndTime", "args": {} }
                ]
              }
            }
            """.trimIndent()
        )
        val toolDeadline = System.currentTimeMillis() + 1500L
        while (System.currentTimeMillis() < toolDeadline && sentToolResponses.isEmpty()) {
            delay(20L)
        }
        assertTrue(sentToolResponses.isNotEmpty())
        assertTrue(sentToolResponses.first().contains("call-1"))
        assertTrue(sentToolResponses.first().contains("getBatteryAndTime"))

        session.destroy()
        assertEquals(ZoyaState.IDLE, session.zoyaState.value)
    }

    @Test
    fun `stt engine for wake word filters noise and falls back on error`() {
        val sttModelsCalled = mutableListOf<String>()
        val sttEngine = VoiceSttEngine(
            executor = SttHttpExecutor { _, modelId, _, _, _ ->
                sttModelsCalled.add(modelId)
                when (modelId) {
                    VoiceSttEngine.PRIMARY_STT_MODEL ->
                        SttHttpResponse(200, fakeSttJsonResponse("Hey Jervis"))
                    else -> SttHttpResponse(500, "")
                }
            }
        )

        val pcm = ByteArray(6400) { 12 }
        val res = sttEngine.transcribePcm16(
            apiKey = testApiKey,
            pcm16Bytes = pcm,
            language = ZoyaLanguage.BANGLISH,
            wakeWordMode = true
        )
        assertNotNull(res)
        assertEquals(listOf("gemini-3.5-transcribe"), sttModelsCalled)
        assertEquals("Hey Jervis", res?.text)
        assertFalse(res?.isNoiseOrEmpty ?: true)

        // Verify wake-word matcher accepts ONLY Hey Jervis (and phonetic/Bangla variants) and rejects removed phrases
        assertEquals("Hey Jervis", ZoyaWakeWordEngine.matchWakePhrase("Hey Jervis"))
        assertEquals("Hey Jervis", ZoyaWakeWordEngine.matchWakePhrase("Hey Jarvis"))
        assertEquals("Hey Jervis", ZoyaWakeWordEngine.matchWakePhrase("হেই জার্ভিস"))
        assertEquals("Hey Jervis", ZoyaWakeWordEngine.matchWakePhrase("হে জেরভিস"))
        assertEquals("Hey Jervis", ZoyaWakeWordEngine.matchWakePhrase("Hi jarvish"))
        assertEquals("Hey Jervis", ZoyaWakeWordEngine.matchWakePhrase("hey jar vis"))
        assertEquals("Hey Jervis", ZoyaWakeWordEngine.matchWakePhrase("Jervis"))
        assertEquals("Hey Jervis", ZoyaWakeWordEngine.matchWakePhrase("জার্ভিস"))

        assertNull(ZoyaWakeWordEngine.matchWakePhrase("Hey Zoya"))
        assertNull(ZoyaWakeWordEngine.matchWakePhrase("Wake up Zoya"))
        assertNull(ZoyaWakeWordEngine.matchWakePhrase("Hey Arohi"))
        assertNull(ZoyaWakeWordEngine.matchWakePhrase("Zoya"))
        assertNull(ZoyaWakeWordEngine.matchWakePhrase("Arohi"))
        assertNull(ZoyaWakeWordEngine.matchWakePhrase("customer service please"))

        val wakePrompt = sttEngine.buildSttPrompt(ZoyaLanguage.BANGLISH, emptyList(), wakeWordMode = true)
        assertTrue(wakePrompt.contains("Hey Jervis"))
        assertFalse(wakePrompt.contains("Hey Zoya"))
        assertFalse(wakePrompt.contains("Wake up Zoya"))
        assertFalse(wakePrompt.contains("Hey Arohi"))

        val noiseEngine = VoiceSttEngine(
            executor = SttHttpExecutor { _, _, _, _, _ ->
                SttHttpResponse(200, fakeSttJsonResponse("NOISE"))
            }
        )
        val noiseRes = noiseEngine.transcribePcm16(apiKey = testApiKey, pcm16Bytes = pcm)
        assertTrue(noiseRes?.isNoiseOrEmpty == true)
        assertEquals("", noiseRes?.text)
    }

    @Test
    fun `chat manager and routing helpers remain intact`() = runBlocking {
        assertEquals("AIzaTestKey123", ZoyaChatGptManager.sanitizeApiKey("  \"AIzaTestKey123\" "))

        assertTrue(DualModelRouter.shouldAttachToolsForTurn("ফোনের চার্জ কেমন?"))
        assertTrue(DualModelRouter.shouldAttachToolsForTurn("একটু আলো জ্বালাও"))
        assertTrue(DualModelRouter.shouldAttachToolsForTurn("আমি কাল ঢাকা যাব এটা মনে রেখো"))

        val toolEngine = ToolExecutionEngine(context)
        assertNull(DualModelRouter.tryFastSingleStepAppOpenOrClose("YouTube কিভাবে খোলে?", toolEngine))

        assertEquals("bkash", toolEngine.normalizeAppQuery("বিকাশটা একটু খোলো"))
        assertEquals("instagram", toolEngine.normalizeAppQuery("insta ta kholo"))
        assertEquals("whatsapp", toolEngine.normalizeAppQuery("হোয়াটসঅ্যাপ ওপেন করো"))
        assertEquals("yt music", toolEngine.normalizeAppQuery("ইউটিউব মিউজিক চালু করো"))

        assertEquals("Arohi", ContactNameMatcher.stripBanglaCaseSuffixes("Arohi-ke"))
        assertEquals("রহিম", ContactNameMatcher.stripBanglaCaseSuffixes("রহিমকে"))
        assertTrue(ContactNameMatcher.matchesNotificationSender("তাসনিম", "tasnim"))
        assertTrue(ContactNameMatcher.matchesNotificationSender("সাব্বির", "sabbir"))
    }

    @Test
    fun `voice emotion detection and environment noise filter adapt dsp and gemini live setup`() {
        // Defaults
        assertEquals(NoiseFilterProfile.FAN_INDOOR, VoiceConfigManager.getNoiseFilterProfile(context))
        assertTrue(VoiceConfigManager.isVoiceEmotionDetectionEnabled(context))

        // Persist changes
        VoiceConfigManager.setNoiseFilterProfile(context, NoiseFilterProfile.STREET_OUTDOOR)
        assertEquals(NoiseFilterProfile.STREET_OUTDOOR, VoiceConfigManager.getNoiseFilterProfile(context))
        VoiceConfigManager.setVoiceEmotionDetectionEnabled(context, false)
        assertFalse(VoiceConfigManager.isVoiceEmotionDetectionEnabled(context))
        VoiceConfigManager.setVoiceEmotionDetectionEnabled(context, true)
        assertTrue(VoiceConfigManager.isVoiceEmotionDetectionEnabled(context))

        // DSP comparison: 75 Hz traffic rumble frame should be attenuated significantly more in STREET_OUTDOOR than QUIET_ROOM
        fun frameRms(samples: ShortArray): Double {
            var sum = 0.0
            for (s in samples) {
                val d = s.toDouble()
                sum += d * d
            }
            return kotlin.math.sqrt(sum / samples.size)
        }

        val rumbleFrames = Array(8) { frameIdx ->
            ShortArray(320) { i ->
                val sampleIdx = frameIdx * 320 + i
                (kotlin.math.sin(2.0 * kotlin.math.PI * 75.0 * sampleIdx / 16000.0) * 1400.0)
                    .toInt()
                    .toShort()
            }
        }

        val quietProc = MicrophoneAudioProcessor(sampleRate = 16000, frameSize = 320, continuousStreamMode = true)
        quietProc.setNoiseProfile(NoiseFilterProfile.QUIET_ROOM)
        var quietOutRms = 0.0
        for (idx in rumbleFrames.indices) {
            val out = quietProc.process(rumbleFrames[idx], 320, 1000L + idx * 20L)
            if (idx == rumbleFrames.lastIndex) {
                quietOutRms = frameRms(out.framesToSend.last())
            }
        }

        val streetProc = MicrophoneAudioProcessor(sampleRate = 16000, frameSize = 320, continuousStreamMode = true)
        streetProc.setNoiseProfile(NoiseFilterProfile.STREET_OUTDOOR)
        var streetOutRms = 0.0
        for (idx in rumbleFrames.indices) {
            val out = streetProc.process(rumbleFrames[idx], 320, 1000L + idx * 20L)
            if (idx == rumbleFrames.lastIndex) {
                streetOutRms = frameRms(out.framesToSend.last())
            }
        }
        assertTrue(
            "Expected STREET_OUTDOOR rumble RMS ($streetOutRms) < QUIET_ROOM ($quietOutRms) * 0.55",
            streetOutRms < quietOutRms * 0.55
        )

        // Speech still passes cleanly in STREET_OUTDOOR after 2-frame onset
        val speechFrame = ShortArray(320) { i ->
            (kotlin.math.sin(2.0 * kotlin.math.PI * 650.0 * i / 16000.0) * 2800.0).toInt().toShort()
        }
        streetProc.process(speechFrame, 320, 2000L)
        val speechOut = streetProc.process(speechFrame, 320, 2020L)
        assertTrue(speechOut.isSpeechActive)
        assertTrue(speechOut.framesToSend.isNotEmpty())

        // Verify LiveSessionManager setup payload for affective v1alpha vs standard v1beta & noise sensitivity
        val session = LiveSessionManager(context = context, toolEngine = ToolExecutionEngine(context))
        val affectiveCandidate = LiveSessionManager.LIVE_CANDIDATES.first()
        val betaCandidate = LiveSessionManager.LIVE_CANDIDATES[1]

        assertTrue(affectiveCandidate.supportsAffectiveDialog)
        assertFalse(betaCandidate.supportsAffectiveDialog)

        // Emotion ON + STREET_OUTDOOR
        val streetAffectivePayload = session.buildLiveSetupPayload(affectiveCandidate)
        assertTrue(streetAffectivePayload.contains("\"enableAffectiveDialog\":true"))
        assertTrue(streetAffectivePayload.contains("START_OF_SPEECH_SENSITIVITY_LOW"))
        assertTrue(streetAffectivePayload.contains("VOCAL EMOTION SENSITIVITY"))

        // Standard v1beta fallback candidate omits enableAffectiveDialog so v1beta never rejects unknown field
        val betaFallbackPayload = session.buildLiveSetupPayload(betaCandidate)
        assertFalse(betaFallbackPayload.contains("enableAffectiveDialog"))
        assertTrue(betaFallbackPayload.contains("START_OF_SPEECH_SENSITIVITY_LOW"))

        // Emotion OFF + QUIET_ROOM
        VoiceConfigManager.setVoiceEmotionDetectionEnabled(context, false)
        VoiceConfigManager.setNoiseFilterProfile(context, NoiseFilterProfile.QUIET_ROOM)
        val quietNoEmotionPayload = session.buildLiveSetupPayload(affectiveCandidate)
        assertFalse(quietNoEmotionPayload.contains("enableAffectiveDialog"))
        assertFalse(quietNoEmotionPayload.contains("VOCAL EMOTION SENSITIVITY"))
        assertTrue(quietNoEmotionPayload.contains("START_OF_SPEECH_SENSITIVITY_HIGH"))

        session.destroy()
    }

    @Test
    fun `welcome api key validation and cute welcome greeting rotation work cleanly`() {
        assertFalse(VoicePreviewPlayer.isValidGeminiKey("MY_WELCOME_GEMINI_API_KEY"))
        assertFalse(VoicePreviewPlayer.isValidGeminiKey("MY_GEMINI_API_KEY"))
        assertTrue(VoicePreviewPlayer.isValidGeminiKey(testApiKey))

        // Welcome key falls back cleanly to saved user key when WELCOME_GEMINI_API_KEY is unset placeholder
        val resolvedWelcome = VoicePreviewPlayer.resolveWelcomeApiKey(context)
        assertTrue(VoicePreviewPlayer.isValidGeminiKey(resolvedWelcome))

        // Welcome greeting rotates smoothly across 3 distinct cute greetings
        assertEquals(0, ZoyaOnboardingPrefs.nextWelcomeVariant(context))
        assertEquals(1, ZoyaOnboardingPrefs.nextWelcomeVariant(context))
        assertEquals(2, ZoyaOnboardingPrefs.nextWelcomeVariant(context))
        assertEquals(0, ZoyaOnboardingPrefs.nextWelcomeVariant(context))
    }
}
