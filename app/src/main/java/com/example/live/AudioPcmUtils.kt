package com.example.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Shared zero-duplication PCM16 / WAV / TTS / Gemini WebSocket helpers for Zoya's voice pipeline.
 */
object AudioPcmUtils {

    private val mainHandler = Handler(Looper.getMainLooper())

    fun wrapPcmAsWav(
        pcmBytes: ByteArray,
        sampleRate: Int = 16000,
        channels: Int = 1,
        bitsPerSample: Int = 16
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataSize = pcmBytes.size
        val totalDataLen = dataSize + 36
        val out = ByteArray(44 + dataSize)
        val header = ByteBuffer.wrap(out, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        header.put('R'.code.toByte())
        header.put('I'.code.toByte())
        header.put('F'.code.toByte())
        header.put('F'.code.toByte())
        header.putInt(totalDataLen)
        header.put('W'.code.toByte())
        header.put('A'.code.toByte())
        header.put('V'.code.toByte())
        header.put('E'.code.toByte())
        header.put('f'.code.toByte())
        header.put('m'.code.toByte())
        header.put('t'.code.toByte())
        header.put(' '.code.toByte())
        header.putInt(16) // PCM fmt chunk size
        header.putShort(1.toShort()) // AudioFormat = PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort((channels * bitsPerSample / 8).toShort())
        header.putShort(bitsPerSample.toShort())
        header.put('d'.code.toByte())
        header.put('a'.code.toByte())
        header.put('t'.code.toByte())
        header.put('a'.code.toByte())
        header.putInt(dataSize)
        System.arraycopy(pcmBytes, 0, out, 44, dataSize)
        return out
    }

    fun shortsToLittleEndianBytes(
        src: ShortArray,
        length: Int,
        dst: ByteArray,
        dstOffset: Int = 0
    ) {
        var idx = dstOffset
        for (i in 0 until length) {
            val s = src[i].toInt()
            dst[idx] = (s and 0xFF).toByte()
            dst[idx + 1] = (s shr 8).toByte()
            idx += 2
        }
    }

    fun appendShortsLittleEndian(
        out: ByteArrayOutputStream,
        shorts: ShortArray,
        scratch: ByteArray
    ) {
        val needed = shorts.size * 2
        val buf = if (scratch.size >= needed) scratch else ByteArray(needed)
        shortsToLittleEndianBytes(shorts, shorts.size, buf, 0)
        out.write(buf, 0, needed)
    }

    fun applyTurnStartSoftFadeIn(pcmBytes: ByteArray, sampleRate: Int = 24000) {
        // 5ms fade-in to eliminate initial speaker pop/click without cutting speech attack
        val fadeSamples = minOf((sampleRate * 5) / 1000, pcmBytes.size / 2)
        if (fadeSamples <= 1) return
        val denom = fadeSamples.toFloat()
        for (i in 0 until fadeSamples) {
            val gain = i.toFloat() / denom
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt() shl 8
            val sample = ((hi or lo).toShort() * gain).toInt().coerceIn(-32768, 32767)
            pcmBytes[i * 2] = (sample and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = (sample shr 8).toByte()
        }
    }

    /**
     * Applies clean software gain with soft peak limiting for loudspeaker clarity without
     * attaching hardware LoudnessEnhancer effects that can glitch or stutter on some OEM HALs.
     */
    fun applySoftSpeakerBoost(pcmBytes: ByteArray, gain: Float = 1.18f) {
        if (gain <= 1.01f || pcmBytes.size < 2) return
        var i = 0
        while (i + 1 < pcmBytes.size) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt() shl 8
            val amplified = (hi or lo).toShort().toFloat() * gain
            val limited = when {
                amplified > 27000f -> 27000f + ((amplified - 27000f) * 0.30f).coerceAtMost(5600f)
                amplified < -27000f -> -27000f - ((-amplified - 27000f) * 0.30f).coerceAtMost(5600f)
                else -> amplified
            }
            val sample = limited.toInt().coerceIn(-32768, 32767)
            pcmBytes[i] = (sample and 0xFF).toByte()
            pcmBytes[i + 1] = (sample shr 8).toByte()
            i += 2
        }
    }

    /**
     * Computes normalized 0..1 visual meter amplitude from 16-bit little-endian PCM bytes.
     */
    fun computePcm16BytesLevel(
        pcmBytes: ByteArray,
        offset: Int = 0,
        length: Int = pcmBytes.size - offset
    ): Float {
        if (length < 2 || offset < 0 || offset + length > pcmBytes.size) return 0f
        var sumSq = 0.0
        var samples = 0
        var i = offset
        val end = offset + length - 1
        val step = if (length > 1024) 4 else 2 // Fast stride=2 samples on larger playback chunks
        while (i < end) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt() shl 8
            val sample = (hi or lo).toShort().toDouble()
            sumSq += sample * sample
            samples++
            i += step
        }
        if (samples == 0) return 0f
        val rms = sqrt(sumSq / samples)
        return ((ln(1.0 + rms / 100.0) / ln(1.0 + 5500.0 / 100.0)).toFloat()).coerceIn(0f, 1f)
    }

    fun buildGeminiBidiWebSocketRequest(versionPath: String, apiKey: String): Request {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        val baseUrl =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.$versionPath.GenerativeService.BidiGenerateContent"
        val url = if (VoicePreviewPlayer.isAqApiKey(cleanedKey)) {
            baseUrl
        } else {
            "$baseUrl?key=$cleanedKey"
        }
        return Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanedKey)
            .build()
    }

    fun buildGeminiRestStreamRequest(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String
    ): Request {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        val url = when {
            endpointMode == "vertex" ->
                "https://aiplatform.googleapis.com/v1beta1/publishers/google/models/$modelId:streamGenerateContent?alt=sse"
            VoicePreviewPlayer.isAqApiKey(cleanedKey) ->
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:streamGenerateContent?alt=sse"
            else ->
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:streamGenerateContent?alt=sse&key=$cleanedKey"
        }
        return Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanedKey)
            .header("Accept", "text/event-stream")
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    fun buildGeminiRestGenerateRequest(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String
    ): Request {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        val url = when {
            endpointMode == "vertex" ->
                "https://aiplatform.googleapis.com/v1beta1/publishers/google/models/$modelId:generateContent"
            VoicePreviewPlayer.isAqApiKey(cleanedKey) ->
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"
            else ->
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$cleanedKey"
        }
        return Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanedKey)
            .header("Accept", "application/json")
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    /**
     * Speaks a one-shot announcement and shuts down the temporary TextToSpeech engine
     * immediately on utterance completion/error (or safety timeout) so binders never leak.
     */
    fun speakOneShotTts(
        context: Context,
        text: String,
        locale: Locale,
        pitch: Float = 1.0f,
        speechRate: Float = 1.0f,
        utterancePrefix: String = "zoya_oneshot",
        onEngineCreated: (TextToSpeech?) -> Unit = {}
    ) {
        val appCtx = context.applicationContext
        mainHandler.post {
            var engineRef: TextToSpeech? = null
            val cleanupRunnable = Runnable {
                runCatching { engineRef?.stop() }
                runCatching { engineRef?.shutdown() }
            }
            engineRef = runCatching {
                TextToSpeech(appCtx) { status ->
                    val tts = engineRef ?: return@TextToSpeech
                    if (status == TextToSpeech.SUCCESS) {
                        val utteranceId = "${utterancePrefix}_${System.currentTimeMillis()}"
                        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(id: String?) {}
                            override fun onDone(id: String?) {
                                if (id == utteranceId) {
                                    mainHandler.removeCallbacks(cleanupRunnable)
                                    mainHandler.post(cleanupRunnable)
                                }
                            }
                            @Deprecated("Deprecated in Java")
                            override fun onError(id: String?) {
                                if (id == utteranceId) {
                                    mainHandler.removeCallbacks(cleanupRunnable)
                                    mainHandler.post(cleanupRunnable)
                                }
                            }
                            override fun onError(id: String?, errorCode: Int) {
                                if (id == utteranceId) {
                                    mainHandler.removeCallbacks(cleanupRunnable)
                                    mainHandler.post(cleanupRunnable)
                                }
                            }
                        })
                        tts.language = locale
                        tts.setPitch(pitch)
                        val adjustedRate = (speechRate * VoiceConfigManager.getTtsRateMultiplier(appCtx))
                            .coerceIn(0.75f, 1.45f)
                        tts.setSpeechRate(adjustedRate)
                        val spokenText = VoiceConfigManager.applyPhoneticNameToTtsText(appCtx, text)
                        val res = runCatching {
                            tts.speak(spokenText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                        }.getOrDefault(TextToSpeech.ERROR)
                        if (res == TextToSpeech.ERROR) {
                            mainHandler.removeCallbacks(cleanupRunnable)
                            mainHandler.post(cleanupRunnable)
                        } else {
                            mainHandler.postDelayed(cleanupRunnable, 15_000L)
                        }
                    } else {
                        mainHandler.removeCallbacks(cleanupRunnable)
                        mainHandler.post(cleanupRunnable)
                    }
                }
            }.getOrNull()
            onEngineCreated(engineRef)
        }
    }
}
