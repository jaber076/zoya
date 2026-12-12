package com.example

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.brain.BrainCategory
import com.example.brain.ZoyaBrainRepository
import com.example.chat.ZoyaChatGptManager
import com.example.live.AudioPcmUtils
import com.example.live.EmotionalTone
import com.example.live.FallbackTtsSpeaker
import com.example.live.LiveSessionManager
import com.example.live.LlmTransport
import com.example.live.SttHttpExecutor
import com.example.live.SttHttpResponse
import com.example.live.TtsHttpExecutor
import com.example.live.TtsHttpResponse
import com.example.live.TtsQualityMode
import com.example.live.VoiceConfigManager
import com.example.live.VoiceDualTtsEngine
import com.example.live.VoiceLlmEngine
import com.example.live.VoiceSentenceChunker
import com.example.live.VoiceSourceMode
import com.example.live.VoiceSttEngine
import com.example.live.VoiceUtteranceSegmenter
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import com.example.live.ZoyaVoices
import com.example.live.DualModelRouter
import com.example.tools.ContactNameMatcher
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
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
        VoiceLlmEngine.resetEndpointCacheForTest()
    }

    private fun fakeTtsJsonResponse(pcmBytes: ByteArray = ByteArray(4800) { (it and 0x7F).toByte() }): String {
        val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
        return buildJsonObject {
            putJsonArray("candidates") {
                add(buildJsonObject {
                    putJsonObject("content") {
                        putJsonArray("parts") {
                            add(buildJsonObject {
                                putJsonObject("inlineData") {
                                    put("mimeType", "audio/L16;codec=pcm;rate=24000")
                                    put("data", b64)
                                }
                            })
                        }
                    }
                })
            }
        }.toString()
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

    @Test
    fun `tts quality and voice source settings persist cleanly`() {
        assertEquals(VoiceSourceMode.NATURAL_HD, VoiceConfigManager.getVoiceSourceMode(context))
        VoiceConfigManager.setVoiceSourceMode(context, VoiceSourceMode.DEVICE_OFFLINE)
        assertEquals(VoiceSourceMode.DEVICE_OFFLINE, VoiceConfigManager.getVoiceSourceMode(context))
        VoiceConfigManager.setVoiceSourceMode(context, VoiceSourceMode.NATURAL_HD)

        assertEquals(TtsQualityMode.FAST, VoiceConfigManager.getTtsQualityMode(context))
        assertEquals("gemini-2.5-flash-preview-tts", VoiceConfigManager.getTtsQualityMode(context).modelId)

        VoiceConfigManager.setTtsQualityMode(context, TtsQualityMode.PREMIUM)
        assertEquals(TtsQualityMode.PREMIUM, VoiceConfigManager.getTtsQualityMode(context))
        assertEquals("gemini-2.5-pro-preview-tts", VoiceConfigManager.getTtsQualityMode(context).modelId)
    }

    @Test
    fun `dual tts uses flash by default and automatically falls back from pro to flash on failure`() = runBlocking {
        val requestedModels = mutableListOf<String>()
        val requestedVoices = mutableListOf<String>()
        val jsonParser = Json { ignoreUnknownKeys = true }

        val engine = VoiceDualTtsEngine(
            executor = TtsHttpExecutor { _, modelId, _, jsonBody, _ ->
                requestedModels.add(modelId)
                val voiceName = jsonParser.parseToJsonElement(jsonBody).jsonObject["generationConfig"]
                    ?.jsonObject?.get("speechConfig")?.jsonObject?.get("voiceConfig")
                    ?.jsonObject?.get("prebuiltVoiceConfig")?.jsonObject?.get("voiceName")
                    ?.jsonPrimitive?.content.orEmpty()
                requestedVoices.add(voiceName)

                if (modelId == VoiceDualTtsEngine.MODEL_PREMIUM_TTS) {
                    TtsHttpResponse(code = 429, body = """{"error":{"message":"Pro quota exceeded"}}""")
                } else {
                    TtsHttpResponse(code = 200, body = fakeTtsJsonResponse())
                }
            }
        )

        // 1. FAST mode calls only gemini-2.5-flash-preview-tts
        val fastChunks = mutableListOf<ByteArray>()
        val fastRes = engine.synthesizeAndEmit(
            context = context,
            apiKey = testApiKey,
            spokenText = "হ্যালো! আমি জোয়া।",
            expectedGenerationId = engine.currentGenerationId(),
            qualityMode = TtsQualityMode.FAST,
            voiceOption = ZoyaVoices.findByVoiceName("Leda")
        ) { fastChunks.add(it) }

        assertNotNull(fastRes)
        assertEquals(VoiceDualTtsEngine.MODEL_FAST_TTS, fastRes?.modelUsed)
        assertFalse(fastRes?.usedFallbackToFlash ?: true)
        assertEquals(listOf("gemini-2.5-flash-preview-tts"), requestedModels)
        assertEquals(listOf("Leda"), requestedVoices)
        assertTrue(fastChunks.sumOf { it.size } == 4800)

        // 2. PREMIUM mode tries gemini-2.5-pro-preview-tts, then falls back cleanly to gemini-2.5-flash-preview-tts with same voice identity
        requestedModels.clear()
        requestedVoices.clear()
        val premiumFallbackChunks = mutableListOf<ByteArray>()
        val fallbackRes = engine.synthesizeAndEmit(
            context = context,
            apiKey = testApiKey,
            spokenText = "Tomar shob kaj ready achi!",
            expectedGenerationId = engine.currentGenerationId(),
            qualityMode = TtsQualityMode.PREMIUM,
            voiceOption = ZoyaVoices.findByVoiceName("Leda")
        ) { premiumFallbackChunks.add(it) }

        assertNotNull(fallbackRes)
        assertEquals(VoiceDualTtsEngine.MODEL_FAST_TTS, fallbackRes?.modelUsed)
        assertTrue(fallbackRes?.usedFallbackToFlash ?: false)
        assertEquals(
            listOf("gemini-2.5-pro-preview-tts", "gemini-2.5-flash-preview-tts"),
            requestedModels
        )
        assertEquals(listOf("Leda", "Leda"), requestedVoices)
        assertTrue(premiumFallbackChunks.sumOf { it.size } == 4800)
    }

    @Test
    fun `dual tts never executes or plays audio simultaneously across concurrent requests`() = runBlocking {
        val activeSyntheses = AtomicInteger(0)
        val maxConcurrentSyntheses = AtomicInteger(0)

        val engine = VoiceDualTtsEngine(
            executor = TtsHttpExecutor { _, _, _, _, _ ->
                val active = activeSyntheses.incrementAndGet()
                maxConcurrentSyntheses.updateAndGet { prev -> maxOf(prev, active) }
                Thread.sleep(40L)
                activeSyntheses.decrementAndGet()
                TtsHttpResponse(code = 200, body = fakeTtsJsonResponse(ByteArray(2400) { 1 }))
            }
        )

        val gen = engine.currentGenerationId()
        val job1 = async {
            engine.synthesizeAndEmit(
                context = context,
                apiKey = testApiKey,
                spokenText = "First sentence.",
                expectedGenerationId = gen,
                qualityMode = TtsQualityMode.FAST
            ) {}
        }
        val job2 = async {
            engine.synthesizeAndEmit(
                context = context,
                apiKey = testApiKey,
                spokenText = "Second sentence.",
                expectedGenerationId = gen,
                qualityMode = TtsQualityMode.PREMIUM
            ) {}
        }
        awaitAll(job1, job2)

        assertEquals(1, maxConcurrentSyntheses.get())
    }

    @Test
    fun `tts cancellation immediately aborts emission and WAV headers are stripped and resampled to 24k`() = runBlocking {
        // WAV at 12kHz -> resampled 2x to 24kHz
        val raw12k = ByteArray(1200) { (it and 0x3F).toByte() }
        val wav12k = AudioPcmUtils.wrapPcmAsWav(raw12k, sampleRate = 12000, channels = 1, bitsPerSample = 16)
        val normalized = VoiceDualTtsEngine.stripWavHeaderAndNormalizeTo24kPcm(wav12k, "audio/wav")
        assertEquals(2400, normalized.size)

        // Stale generation is cancelled immediately and never calls onPcmChunk
        val emitted = mutableListOf<ByteArray>()
        val engine = VoiceDualTtsEngine(
            executor = TtsHttpExecutor { _, _, _, _, _ ->
                TtsHttpResponse(code = 200, body = fakeTtsJsonResponse())
            }
        )
        val staleGen = engine.currentGenerationId()
        engine.cancelAndAdvanceGeneration()

        val result = engine.synthesizeAndEmit(
            context = context,
            apiKey = testApiKey,
            spokenText = "This should be cancelled immediately.",
            expectedGenerationId = staleGen
        ) { emitted.add(it) }

        assertNull(result)
        assertTrue(emitted.isEmpty())

        // Phonetic name + markdown cleanup check
        VoiceConfigManager.setUserName(context, "Jabed")
        VoiceConfigManager.setUserPhoneticName(context, "Jaa-bed")
        val cleaned = AudioPcmUtils.sanitizeTextForSpeech("**Hello** Jabed! [smiling] 😊")
        val phoneticOut = VoiceConfigManager.applyPhoneticNameToTtsText(context, cleaned)
        assertTrue(phoneticOut.contains("Jaa-bed"))
        assertFalse(phoneticOut.contains("**"))
        assertFalse(phoneticOut.contains("[smiling]"))
        assertFalse(phoneticOut.contains("😊"))

        // Verify local voice tone presets preserve the 5 named options with distinct pitch/rate tuning
        assertEquals(5, ZoyaVoices.all.size)
        assertTrue(ZoyaVoices.findByVoiceName("Leda").devicePitch > ZoyaVoices.findByVoiceName("Despina").devicePitch)

        // Verify Bengali script transliterates cleanly to speakable Latin fallback when offline bn pack is unavailable
        val transliterated = AudioPcmUtils.transliterateBengaliForSpeech("হ্যালো! আমি জোয়া।")
        assertTrue(transliterated.isNotBlank())
        assertFalse(AudioPcmUtils.containsBengaliScript(transliterated))
        assertTrue(transliterated.contains("Zoya", ignoreCase = true) || transliterated.contains("joya", ignoreCase = true))
    }

    @Test
    fun `stt uses gemini-3_5-transcribe filters noise and falls back on error`() {
        val sttModelsCalled = mutableListOf<String>()
        val sttEngine = VoiceSttEngine(
            executor = SttHttpExecutor { _, modelId, _, _, _ ->
                sttModelsCalled.add(modelId)
                when (modelId) {
                    VoiceSttEngine.PRIMARY_STT_MODEL ->
                        SttHttpResponse(200, fakeSttJsonResponse("Ami ekhon Dhaka te achi"))
                    else -> SttHttpResponse(500, "")
                }
            }
        )

        val pcm = ByteArray(6400) { 12 }
        val res = sttEngine.transcribePcm16(
            apiKey = testApiKey,
            pcm16Bytes = pcm,
            language = ZoyaLanguage.BANGLISH,
            contactHints = listOf("Arohi", "Ammu")
        )
        assertNotNull(res)
        assertEquals(listOf("gemini-3.5-transcribe"), sttModelsCalled)
        assertEquals("Ami ekhon Dhaka te achi", res?.text)
        assertFalse(res?.isNoiseOrEmpty ?: true)

        // Noise rejection check
        val noiseEngine = VoiceSttEngine(
            executor = SttHttpExecutor { _, _, _, _, _ ->
                SttHttpResponse(200, fakeSttJsonResponse("NOISE"))
            }
        )
        val noiseRes = noiseEngine.transcribePcm16(apiKey = testApiKey, pcm16Bytes = pcm)
        assertTrue(noiseRes?.isNoiseOrEmpty == true)
        assertEquals("", noiseRes?.text)

        // Fallback from gemini-3.5-transcribe to gemini-3.8-flash on 404
        val fallbackModelsCalled = mutableListOf<String>()
        val fbEngine = VoiceSttEngine(
            executor = SttHttpExecutor { _, modelId, _, _, _ ->
                fallbackModelsCalled.add(modelId)
                if (modelId == "gemini-3.5-transcribe") {
                    SttHttpResponse(404, "Not found")
                } else {
                    SttHttpResponse(200, fakeSttJsonResponse("হ্যালো জোয়া"))
                }
            }
        )
        val fbRes = fbEngine.transcribePcm16(apiKey = testApiKey, pcm16Bytes = pcm, language = ZoyaLanguage.BANGLA)
        assertEquals(listOf("gemini-3.5-transcribe", "gemini-3.8-flash"), fallbackModelsCalled)
        assertEquals("হ্যালো জোয়া", fbRes?.text)
    }

    @Test
    fun `llm sentence chunker and gemini-3_8-flash SSE streaming preserve context across turns`() = runBlocking {
        val chunker = VoiceSentenceChunker()
        val first = chunker.appendDelta("Version 3.8 is fast! আমি জোয়া বলছি। How are ")
        val rest = chunker.appendDelta("you?")
        val tail = chunker.flushRemaining()
        assertEquals(listOf("Version 3.8 is fast!", "আমি জোয়া বলছি।", "How are you?"), first + rest)
        assertNull(tail)

        val llmModelsCalled = mutableListOf<String>()
        val llmEngine = VoiceLlmEngine(
            context = context,
            transport = object : LlmTransport {
                override fun streamSse(
                    endpointMode: String,
                    modelId: String,
                    apiKey: String,
                    jsonBody: String,
                    onCallCreated: (Call?) -> Unit,
                    onLine: (String) -> Unit
                ): Int {
                    llmModelsCalled.add(modelId)
                    val s1 = """data: {"candidates":[{"content":{"parts":[{"text":"Kemon acho? "}]}}]}"""
                    val s2 = """data: {"candidates":[{"content":{"parts":[{"text":"Ami bhalo achi!"}]}}]}"""
                    onLine(s1)
                    onLine(s2)
                    return 200
                }

                override fun generateSync(
                    endpointMode: String,
                    modelId: String,
                    apiKey: String,
                    jsonBody: String,
                    onCallCreated: (Call?) -> Unit
                ): Pair<Int, String> = 200 to ""
            }
        )

        val emittedSentences = mutableListOf<String>()
        val toolEngine = ToolExecutionEngine(context)
        val out = llmEngine.generateStreamingTurn(
            apiKey = testApiKey,
            systemInstruction = "You are Zoya.",
            userDisplayText = "Hi Zoya",
            enrichedPromptText = "Hi Zoya",
            toolEngine = toolEngine,
            recentMessages = emptyList(),
            allowTools = false,
            isCancelled = { false },
            onSentenceReady = { emittedSentences.add(it) }
        )

        assertNotNull(out)
        assertEquals(listOf("gemini-3.8-flash"), llmModelsCalled)
        assertEquals(listOf("Kemon acho?", "Ami bhalo achi!"), emittedSentences)
        assertEquals(2, llmEngine.historySnapshot().size)

        // Simulate user interruption and ensure interrupted exchange stays in history
        llmEngine.recordInterruptedExchange("Tell me a story", "Once upon a time")
        assertEquals(4, llmEngine.historySnapshot().size)
        assertTrue(llmEngine.historySnapshot().last().text.contains("[interrupted by user]"))
    }

    @Test
    fun `live session full voice flow and immediate interruption preserve context and memory`() = runBlocking {
        // Verify Brain Memory still works and persists cleanly before LiveSessionManager starts
        val brainRepo = ZoyaBrainRepository(context)
        brainRepo.addMemory(BrainCategory.LIKE, "Black coffee without sugar")
        val memories = brainRepo.getMemoriesOnce()
        assertTrue(memories.any { it.content == "Black coffee without sugar" })

        val interruptCount = AtomicInteger(0)
        val emittedAudioChunks = CopyOnWriteArrayList<ByteArray>()
        var capturedSystemInstruction = ""

        val stt = VoiceSttEngine(
            executor = SttHttpExecutor { _, _, _, _, _ ->
                SttHttpResponse(200, fakeSttJsonResponse("হ্যালো জোয়া, আমার কি পছন্দ?"))
            }
        )

        val llm = VoiceLlmEngine(
            context = context,
            transport = object : LlmTransport {
                override fun streamSse(
                    endpointMode: String,
                    modelId: String,
                    apiKey: String,
                    jsonBody: String,
                    onCallCreated: (Call?) -> Unit,
                    onLine: (String) -> Unit
                ): Int {
                    capturedSystemInstruction = jsonBody
                    onLine("""data: {"candidates":[{"content":{"parts":[{"text":"তোমার ব্ল্যাক কফি খুব পছন্দ! "}]}}]}""")
                    onLine("""data: {"candidates":[{"content":{"parts":[{"text":"আর কিছু বলবে?"}]}}]}""")
                    return 200
                }

                override fun generateSync(
                    endpointMode: String,
                    modelId: String,
                    apiKey: String,
                    jsonBody: String,
                    onCallCreated: (Call?) -> Unit
                ): Pair<Int, String> = 200 to ""
            }
        )

        val spokenSentences = CopyOnWriteArrayList<String>()
        val fakeDeviceTts = object : FallbackTtsSpeaker {
            override suspend fun speakBlocking(
                context: Context,
                text: String,
                language: ZoyaLanguage,
                onStarted: () -> Unit,
                isCancelled: () -> Boolean
            ) {
                spokenSentences.add(text)
                onStarted()
                delay(25L)
            }

            override fun stop() {
                interruptCount.incrementAndGet()
            }
        }

        val dualTts = VoiceDualTtsEngine(
            executor = TtsHttpExecutor { _, _, _, _, _ ->
                TtsHttpResponse(200, fakeTtsJsonResponse(ByteArray(4800) { (it and 0x5F).toByte() }))
            }
        )

        val session = LiveSessionManager(
            context = context,
            toolEngine = ToolExecutionEngine(context),
            onAudioOut = { emittedAudioChunks.add(it) },
            onInterrupt = { interruptCount.incrementAndGet() },
            isAudioPlaybackBusy = { false },
            sttEngine = stt,
            llmEngine = llm,
            fallbackSpeaker = fakeDeviceTts,
            dualTtsEngine = dualTts
        )

        // Simulate an online Android device in Robolectric's ConnectivityManager
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val network = cm.activeNetwork
        if (network != null) {
            val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
            org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            org.robolectric.Shadows.shadowOf(cm).setNetworkCapabilities(network, caps)
        } else {
            val shadowCm = org.robolectric.Shadows.shadowOf(cm)
            val net = org.robolectric.shadows.ShadowNetwork.newInstance(100)
            val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
            org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowCm.setNetworkCapabilities(net, caps)
            shadowCm.setDefaultNetworkActive(true)
        }

        session.warmUpSession()
        delay(120L)
        session.startSession()
        delay(220L) // Let initial greeting settle cleanly

        spokenSentences.clear()
        emittedAudioChunks.clear()
        val speechUtterance = ByteArray(8000) { 42 }
        session.processUserUtterancePcm16(speechUtterance)
        val deadline = System.currentTimeMillis() + 2000L
        while (System.currentTimeMillis() < deadline &&
            (capturedSystemInstruction.isEmpty() || emittedAudioChunks.isEmpty())
        ) {
            delay(30L)
        }

        // Confirm Brain memory was included, Natural HD Cloud TTS emitted PCM chunks, and transcript updated
        assertTrue(capturedSystemInstruction.contains("Black coffee without sugar"))
        assertTrue(emittedAudioChunks.isNotEmpty())
        assertTrue(spokenSentences.isEmpty())
        assertEquals(VoiceDualTtsEngine.MODEL_FAST_TTS, session.activeTtsModel.value)
        val msgs = session.messages.value
        assertTrue(msgs.any { it.contains("You: হ্যালো জোয়া, আমার কি পছন্দ?") })
        assertTrue(msgs.any { it.contains("Zoya:") && it.contains("ব্ল্যাক কফি") })

        // Verify Offline Device TTS mode routes directly to fallbackSpeaker with zero cloud audio
        VoiceConfigManager.setVoiceSourceMode(context, VoiceSourceMode.DEVICE_OFFLINE)
        spokenSentences.clear()
        emittedAudioChunks.clear()
        session.processUserUtterancePcm16(speechUtterance)
        val offlineDeadline = System.currentTimeMillis() + 2000L
        while (System.currentTimeMillis() < offlineDeadline && spokenSentences.isEmpty()) {
            delay(30L)
        }
        assertTrue(spokenSentences.any { it.contains("ব্ল্যাক কফি") })
        assertTrue(emittedAudioChunks.isEmpty())
        assertEquals("device-tts", session.activeTtsModel.value)

        // Test immediate interruption resets to LISTENING cleanly and fires stop/onInterrupt
        val prevInterrupts = interruptCount.get()
        session.interruptCurrentPlayback()
        assertTrue(interruptCount.get() >= prevInterrupts + 2)
        assertEquals(ZoyaState.LISTENING, session.zoyaState.value)

        session.destroy()
        assertEquals(ZoyaState.IDLE, session.zoyaState.value)
    }

    @Test
    fun `utterance segmenter captures pre-roll triggers on silence and seeds barge-in speech`() {
        val segmenter = VoiceUtteranceSegmenter(
            sampleRate = 16000,
            frameSize = 320,
            silenceWindowMsProvider = { 300L }
        )

        // Feed voice-like 400Hz alternating waveform (above noise floor & within human speech ZCR)
        val speechFrame = ShortArray(320) { i ->
            if ((i / 10) % 2 == 0) 2400.toShort() else (-2400).toShort()
        }
        val silenceFrame = ShortArray(320) { 0 }

        var t = 1000L
        var completed: ByteArray? = null
        // 15 speech frames = 300ms
        repeat(15) {
            t += 20L
            val res = segmenter.processFrame(speechFrame, 320, t)
            if (res.completedUtterancePcm16 != null) completed = res.completedUtterancePcm16
        }
        assertNull(completed)

        // 30 frames of silence = 600ms (> hangover 240ms + silence window 300ms) -> utterance completes!
        repeat(30) {
            t += 20L
            val res = segmenter.processFrame(silenceFrame, 320, t)
            if (res.completedUtterancePcm16 != null) completed = res.completedUtterancePcm16
        }
        assertNotNull(completed)
        assertTrue(completed!!.size >= 6400)

        // Verify barge-in frame seeding preserves the interrupting speech level
        val level = segmenter.seedBargeInFrame(speechFrame, 320, t + 20L)
        assertTrue(level >= 0.28f)
    }

    @Test
    fun `chat manager helpers remain backwards compatible`() {
        assertEquals("AIzaTestKey123", ZoyaChatGptManager.sanitizeApiKey("  \"AIzaTestKey123\" "))
    }

    @Test
    fun `accuracy upgrades improve context-aware STT, Banglish routing, app queries, and contact matching`() = runBlocking {
        // 1. Context-aware STT prompting includes recent dialogue and domain vocabulary safely
        var capturedSttJson = ""
        val stt = VoiceSttEngine(
            executor = SttHttpExecutor { _, _, _, jsonBody, _ ->
                capturedSttJson = jsonBody
                SttHttpResponse(200, fakeSttJsonResponse("হ্যাঁ ওকে পাঠাও"))
            }
        )
        val res = stt.transcribePcm16(
            apiKey = testApiKey,
            pcm16Bytes = ByteArray(6400) { 9 },
            language = ZoyaLanguage.BANGLA,
            contactHints = listOf("Arohi", "রহিম"),
            recentContext = listOf("Zoya: রহিমকে কী মেসেজ পাঠাব?")
        )
        assertEquals("হ্যাঁ ওকে পাঠাও", res?.text)
        assertTrue(capturedSttJson.contains("রহিমকে কী মেসেজ পাঠাব"))
        assertTrue(capturedSttJson.contains("bKash"))

        // 2. Banglish / Bangla intent & follow-up tool attachment accuracy
        assertTrue(DualModelRouter.shouldAttachToolsForTurn("ফোনের চার্জ কেমন?"))
        assertTrue(DualModelRouter.shouldAttachToolsForTurn("একটু আলো জ্বালাও"))
        assertTrue(DualModelRouter.shouldAttachToolsForTurn("স্ক্রিনের আলো কমাও"))
        assertTrue(DualModelRouter.shouldAttachToolsForTurn("আমি কাল ঢাকা যাব এটা মনে রেখো"))
        assertTrue(
            DualModelRouter.shouldAttachToolsForTurn(
                rawText = "হ্যাঁ আমি আসছি",
                recentMessages = listOf("You: রহিমকে মেসেজ দাও", "Zoya: কী মেসেজ পাঠাব?")
            )
        )

        // 3. Question phrasing should NOT falsely trigger single-step app open
        val toolEngine = ToolExecutionEngine(context)
        assertNull(DualModelRouter.tryFastSingleStepAppOpenOrClose("YouTube কিভাবে খোলে?", toolEngine))

        // 4. Bangladeshi app query normalization & suffix stripping
        assertEquals("bkash", toolEngine.normalizeAppQuery("বিকাশটা একটু খোলো"))
        assertEquals("instagram", toolEngine.normalizeAppQuery("insta ta kholo"))
        assertEquals("whatsapp", toolEngine.normalizeAppQuery("হোয়াটসঅ্যাপ ওপেন করো"))
        assertEquals("yt music", toolEngine.normalizeAppQuery("ইউটিউব মিউজিক চালু করো"))

        // 5. Contact suffix stripping & Bangladeshi name transliteration
        assertEquals("Arohi", ContactNameMatcher.stripBanglaCaseSuffixes("Arohi-ke"))
        assertEquals("রহিম", ContactNameMatcher.stripBanglaCaseSuffixes("রহিমকে"))
        assertEquals("আম্মু", ContactNameMatcher.stripBanglaCaseSuffixes("আম্মুর"))
        assertTrue(ContactNameMatcher.matchesNotificationSender("তাসনিম", "tasnim"))
        assertTrue(ContactNameMatcher.matchesNotificationSender("সাব্বির", "sabbir"))
    }

    @Test
    fun `voice session stays strictly in Listening and Speaking and uses fallback TTS if cloud TTS fails`() = runBlocking {
        // Verify ZoyaState only has Listening, Speaking, and internal Idle (no Thinking state)
        val stateNames = ZoyaState.entries.map { it.name }
        assertFalse(stateNames.contains("THINKING"))
        assertTrue(stateNames.contains("LISTENING"))
        assertTrue(stateNames.contains("SPEAKING"))

        val observedStates = CopyOnWriteArrayList<ZoyaState>()
        val fallbackSpokenTexts = CopyOnWriteArrayList<String>()
        val fallbackStopCount = AtomicInteger(0)

        val fakeFallback = object : FallbackTtsSpeaker {
            override suspend fun speakBlocking(
                context: Context,
                text: String,
                language: ZoyaLanguage,
                onStarted: () -> Unit,
                isCancelled: () -> Boolean
            ) {
                fallbackSpokenTexts.add(text)
                onStarted()
                delay(40L)
            }

            override fun stop() {
                fallbackStopCount.incrementAndGet()
            }
        }

        val sttModels = CopyOnWriteArrayList<String>()
        val stt = VoiceSttEngine(
            executor = SttHttpExecutor { _, modelId, _, _, _ ->
                sttModels.add(modelId)
                if (modelId == "gemini-3.5-transcribe" || modelId == "gemini-3.8-flash") {
                    SttHttpResponse(404, "Model not found")
                } else {
                    SttHttpResponse(200, fakeSttJsonResponse("Zoya kemon acho?"))
                }
            }
        )

        val llmModels = CopyOnWriteArrayList<String>()
        val llm = VoiceLlmEngine(
            context = context,
            transport = object : LlmTransport {
                override fun streamSse(
                    endpointMode: String,
                    modelId: String,
                    apiKey: String,
                    jsonBody: String,
                    onCallCreated: (Call?) -> Unit,
                    onLine: (String) -> Unit
                ): Int {
                    llmModels.add(modelId)
                    if (modelId == "gemini-3.8-flash") {
                        return 404
                    }
                    onLine("""data: {"candidates":[{"content":{"parts":[{"text":"Ami bhalo achi!"}]}}]}""")
                    return 200
                }

                override fun generateSync(
                    endpointMode: String,
                    modelId: String,
                    apiKey: String,
                    jsonBody: String,
                    onCallCreated: (Call?) -> Unit
                ): Pair<Int, String> = 200 to ""
            }
        )

        val failingDualTts = VoiceDualTtsEngine(
            executor = TtsHttpExecutor { _, _, _, _, _ ->
                TtsHttpResponse(503, """{"error":{"message":"TTS unavailable"}}""")
            }
        )

        val session = LiveSessionManager(
            context = context,
            toolEngine = ToolExecutionEngine(context),
            onAudioOut = {},
            onInterrupt = {},
            isAudioPlaybackBusy = { false },
            sttEngine = stt,
            llmEngine = llm,
            fallbackSpeaker = fakeFallback,
            dualTtsEngine = failingDualTts
        )

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val net = cm.activeNetwork ?: org.robolectric.shadows.ShadowNetwork.newInstance(101)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        org.robolectric.Shadows.shadowOf(cm).setNetworkCapabilities(net, caps)

        session.startSession()
        val startStatesJob = async {
            var checks = 0
            while (checks < 25) {
                observedStates.add(session.zoyaState.value)
                delay(15L)
                checks++
            }
        }
        startStatesJob.await()

        // Greeting spoke via fallback TTS cleanly
        assertTrue(fallbackSpokenTexts.isNotEmpty())
        fallbackSpokenTexts.clear()

        // Run a voice turn where 3.8-flash & 3.5-transcribe return 404 -> falls back to gemini-3.5-flash-lite
        session.processUserUtterancePcm16(ByteArray(8000) { 33 })
        val deadline = System.currentTimeMillis() + 2500L
        while (System.currentTimeMillis() < deadline && fallbackSpokenTexts.isEmpty()) {
            observedStates.add(session.zoyaState.value)
            delay(20L)
        }

        assertTrue(sttModels.contains("gemini-3.5-flash-lite"))
        assertTrue(llmModels.contains("gemini-3.5-flash-lite"))
        assertTrue(fallbackSpokenTexts.any { it.contains("Ami bhalo achi!") })
        assertTrue(observedStates.all { it == ZoyaState.LISTENING || it == ZoyaState.SPEAKING })

        session.interruptCurrentPlayback()
        assertTrue(fallbackStopCount.get() >= 1)
        assertEquals(ZoyaState.LISTENING, session.zoyaState.value)
        session.destroy()
    }
}
