package com.example.live

import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt

/**
 * High-clarity, noise-immune 16kHz PCM16 speech front-end processor:
 * 1. First-order high-pass filter (~90 Hz) removes fan hum, AC rumble, wind, and DC bias.
 * 2. Multi-frame onset confirmation (3 consecutive voice frames / 60ms) + strict adaptive
 *    noise floor prevents clicks, breathing, fan bursts, and room chatter from falsely
 *    opening the voice gate or triggering phantom AI commands.
 * 3. Pre-roll ring buffer preserves the leading consonant/syllable once genuine speech begins.
 * 4. Balanced soft AGC (capped at 2.5x) lifts soft speech cleanly without amplifying background noise.
 * 5. Clean post-speaker pre-roll clearing prevents Zoya's own speaker echo from feeding back.
 */
class MicrophoneAudioProcessor(
    private val sampleRate: Int = 16000,
    private val frameSize: Int = 320,
    private val preRollFramesCount: Int = 10,
    private val speechHangoverMs: Long = 220L,
    private val minOnsetFrames: Int = 3
) {
    data class FrameOutput(
        val framesToSend: List<ShortArray>,
        val isSpeechActive: Boolean,
        val normalizedLevel: Float,
        val speechRms: Double
    )

    // High-pass filter state (~90 Hz cutoff at 16 kHz -> alpha ~= 0.966)
    private val hpAlpha = 0.966f
    private var prevRawSample = 0f
    private var prevFilteredSample = 0f

    // Adaptive ambient noise floor tracker (tuned to reject room noise & breathing)
    private var noiseFloorRms = 78.0
    private var speechGateOpen = false
    private var consecutiveVoiceFrames = 0
    private var lastSpeechActiveMs = 0L

    // Balanced software AGC state (avoids boosting faint noise into speech)
    private var currentGain = 1.15f
    private val targetSpeechRms = 2350f
    private val maxSoftGain = 2.5f

    // Pre-roll ring buffer holding recent cleaned frames before speech triggers
    private val preRollQueue = ArrayDeque<ShortArray>(preRollFramesCount + 1)
    private val silentFrame = ShortArray(frameSize)
    private var smoothedUiLevel = 0f
    private var lastKeepaliveSilenceSentMs = 0L

    fun reset() {
        prevRawSample = 0f
        prevFilteredSample = 0f
        noiseFloorRms = 78.0
        speechGateOpen = false
        consecutiveVoiceFrames = 0
        lastSpeechActiveMs = 0L
        currentGain = 1.15f
        smoothedUiLevel = 0f
        lastKeepaliveSilenceSentMs = 0L
        preRollQueue.clear()
    }

    /**
     * Soft reset used during/right after speaker playback: keeps DC filter and noise floor
     * calibrated, optionally wiping pre-roll so residual speaker echo never leaks into the next turn.
     */
    fun softResetGateOnly(clearPreRoll: Boolean = false) {
        speechGateOpen = false
        consecutiveVoiceFrames = 0
        lastSpeechActiveMs = 0L
        smoothedUiLevel = 0f
        if (clearPreRoll) {
            preRollQueue.clear()
        }
    }

    fun process(rawInput: ShortArray, length: Int, nowMs: Long = System.currentTimeMillis()): FrameOutput {
        val cleaned = ShortArray(length)
        var sumSq = 0.0
        var zeroCrossings = 0
        var prevSign = 0

        // Pass 1: High-pass filter (removes DC offset & <90Hz fan/AC rumble) + energy/ZCR metrics
        for (i in 0 until length) {
            val x = rawInput[i].toFloat()
            val y = hpAlpha * (prevFilteredSample + x - prevRawSample)
            prevRawSample = x
            prevFilteredSample = y

            val clamped = y.toInt().coerceIn(-32768, 32767).toShort()
            cleaned[i] = clamped

            val d = clamped.toDouble()
            sumSq += d * d

            val sign = if (clamped >= 0) 1 else -1
            if (prevSign != 0 && sign != prevSign) {
                zeroCrossings++
            }
            prevSign = sign
        }

        val rms = sqrt(sumSq / length.coerceAtLeast(1))
        val zcrRatio = zeroCrossings.toDouble() / length.coerceAtLeast(1)

        // Human speech band at 16kHz: reject pure low-freq hum and high-freq static hiss
        val isPlausibleVoiceBand = zcrRatio in 0.014..0.46 || rms > maxOf(340.0, noiseFloorRms * 2.8)

        // Strict adaptive thresholds so breathing, fan hum, and faint room noise stay gated out
        val openThreshold = maxOf(145.0, noiseFloorRms * 2.10)
        val holdThreshold = maxOf(95.0, noiseFloorRms * 1.48)

        val wasGateOpen = speechGateOpen
        val isFrameVoiceCandidate = isPlausibleVoiceBand && (
            if (speechGateOpen) rms >= holdThreshold else rms >= openThreshold
        )

        if (isFrameVoiceCandidate) {
            consecutiveVoiceFrames++
        } else if (!speechGateOpen) {
            consecutiveVoiceFrames = 0
        }

        // Fast 2-frame (40ms) onset for clear loud voice; 3-frame (60ms) onset for softer speech
        val requiredOnset = if (rms >= 320.0) 2 else minOnsetFrames
        val confirmedSpeechNow = speechGateOpen || consecutiveVoiceFrames >= requiredOnset
        val framesToSend = ArrayList<ShortArray>(preRollFramesCount + 1)

        if (isFrameVoiceCandidate && confirmedSpeechNow) {
            speechGateOpen = true
            lastSpeechActiveMs = nowMs

            // Flush pre-roll frames first so the very first consonant/syllable is NEVER clipped
            if (!wasGateOpen && preRollQueue.isNotEmpty()) {
                while (preRollQueue.isNotEmpty()) {
                    val pre = preRollQueue.removeFirst()
                    framesToSend.add(applySmoothGain(pre, rms))
                }
            }
            framesToSend.add(applySmoothGain(cleaned, rms))
        } else {
            // Update ambient noise floor cleanly during non-speech
            if (!speechGateOpen) {
                if (rms < noiseFloorRms) {
                    noiseFloorRms = (noiseFloorRms * 0.85 + rms * 0.15).coerceIn(50.0, 450.0)
                } else if (rms < openThreshold) {
                    noiseFloorRms = (noiseFloorRms * 0.985 + rms * 0.015).coerceIn(50.0, 450.0)
                }
            }

            if (speechGateOpen && (nowMs - lastSpeechActiveMs) <= speechHangoverMs) {
                // Keep natural inter-word pauses smooth, then taper quickly into clean silence
                val elapsed = nowMs - lastSpeechActiveMs
                val tailScale = if (elapsed > speechHangoverMs - 60L) {
                    ((speechHangoverMs - elapsed).coerceAtLeast(0L) / 60f).coerceIn(0.10f, 1f)
                } else {
                    1f
                }
                framesToSend.add(applySmoothGain(cleaned, rms, extraScale = tailScale))
            } else {
                speechGateOpen = false
                if (!isFrameVoiceCandidate) {
                    consecutiveVoiceFrames = 0
                }
                // Store cleaned audio into pre-roll ring buffer for the next confirmed onset
                if (preRollQueue.size >= preRollFramesCount) {
                    preRollQueue.removeFirst()
                }
                preRollQueue.addLast(cleaned)

                // Gently relax AGC gain back toward 1.15 during silence
                currentGain = currentGain * 0.92f + 1.15f * 0.08f

                // Send continuous digital silence for 750ms after speech closes so server VAD triggers fast,
                // then drop to a 1Hz lightweight keepalive packet so dead air never causes hallucinations.
                val msSinceSpeech = if (lastSpeechActiveMs > 0L) nowMs - lastSpeechActiveMs else Long.MAX_VALUE
                val shouldSendSilenceNow = msSinceSpeech <= 750L || (nowMs - lastKeepaliveSilenceSentMs) >= 850L
                if (shouldSendSilenceNow) {
                    lastKeepaliveSilenceSentMs = nowMs
                    if (length == silentFrame.size) {
                        framesToSend.add(silentFrame)
                    } else {
                        framesToSend.add(ShortArray(length))
                    }
                }
            }
        }

        // Compute smooth 0..1 visual meter for UI orb
        val rawLevel = if (speechGateOpen) {
            ((ln(1.0 + rms / 90.0) / ln(1.0 + 4400.0 / 90.0)).toFloat()).coerceIn(0.10f, 1f)
        } else {
            0f
        }
        smoothedUiLevel = if (rawLevel > smoothedUiLevel) {
            smoothedUiLevel * 0.35f + rawLevel * 0.65f
        } else {
            smoothedUiLevel * 0.72f + rawLevel * 0.28f
        }

        return FrameOutput(
            framesToSend = framesToSend,
            isSpeechActive = speechGateOpen,
            normalizedLevel = smoothedUiLevel,
            speechRms = rms
        )
    }

    private fun applySmoothGain(frame: ShortArray, frameRms: Double, extraScale: Float = 1f): ShortArray {
        val desiredGain = if (frameRms > 90.0) {
            (targetSpeechRms / frameRms.toFloat()).coerceIn(0.88f, maxSoftGain)
        } else {
            1.15f
        }
        val alpha = if (desiredGain < currentGain) 0.36f else 0.20f
        currentGain = currentGain * (1f - alpha) + desiredGain * alpha

        val totalGain = currentGain * extraScale
        if (abs(totalGain - 1f) < 0.03f) {
            return frame
        }

        val out = ShortArray(frame.size)
        for (i in frame.indices) {
            val amplified = frame[i] * totalGain
            val limited = when {
                amplified > 26000f -> 26000f + min(6500f, (amplified - 26000f) * 0.35f)
                amplified < -26000f -> -26000f - min(6500f, (-amplified - 26000f) * 0.35f)
                else -> amplified
            }
            out[i] = limited.toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    companion object {
        /**
         * Computes a normalized 0..1 visual amplitude from 24kHz PCM16 little-endian playback bytes.
         */
        fun computePcm16BytesLevel(pcmBytes: ByteArray): Float {
            if (pcmBytes.size < 2) return 0f
            var sumSq = 0.0
            val sampleCount = pcmBytes.size / 2
            var i = 0
            while (i + 1 < pcmBytes.size) {
                val lo = pcmBytes[i].toInt() and 0xFF
                val hi = pcmBytes[i + 1].toInt() shl 8
                val sample = (hi or lo).toShort().toDouble()
                sumSq += sample * sample
                i += 2
            }
            val rms = sqrt(sumSq / sampleCount.coerceAtLeast(1))
            return ((ln(1.0 + rms / 100.0) / ln(1.0 + 5500.0 / 100.0)).toFloat()).coerceIn(0f, 1f)
        }
    }
}
