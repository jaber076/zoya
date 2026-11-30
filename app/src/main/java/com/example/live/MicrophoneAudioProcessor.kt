package com.example.live

import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Low-latency 16kHz PCM16 speech front-end processor:
 * 1. First-order high-pass filter (~90 Hz) removes fan hum, AC rumble, wind, and DC bias.
 * 2. High-sensitivity adaptive dual-speed noise floor estimator with hysteresis catches
 *    soft, quick, and distant voices while rejecting steady background hum.
 * 3. Pre-roll ring buffer guarantees the first consonant/syllable of every utterance
 *    is transmitted intact when speech starts.
 * 4. Fast automatic speech gain + soft limiter brings quiet voices to an optimal level
 *    without distortion.
 * 5. Ultra-crisp hangover tail (150ms) feeds clean digital silence quickly after speech ends
 *    so end-of-turn VAD triggers an immediate reply.
 */
class MicrophoneAudioProcessor(
    private val sampleRate: Int = 16000,
    private val frameSize: Int = 320,
    private val preRollFramesCount: Int = 7,
    private val speechHangoverMs: Long = 150L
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

    // Adaptive ambient noise floor tracker (tuned for high sensitivity to soft voices)
    private var noiseFloorRms = 52.0
    private var speechGateOpen = false
    private var lastSpeechActiveMs = 0L

    // Smooth software AGC state
    private var currentGain = 1.25f
    private val targetSpeechRms = 2850f
    private val maxSoftGain = 4.4f

    // Pre-roll ring buffer holding recent cleaned frames before speech triggers
    private val preRollQueue = ArrayDeque<ShortArray>(preRollFramesCount + 1)
    private val silentFrame = ShortArray(frameSize)
    private var smoothedUiLevel = 0f

    fun reset() {
        prevRawSample = 0f
        prevFilteredSample = 0f
        speechGateOpen = false
        lastSpeechActiveMs = 0L
        currentGain = 1.25f
        smoothedUiLevel = 0f
        preRollQueue.clear()
    }

    /**
     * Soft reset used right after speaker playback finishes: keeps DC filter and noise floor
     * calibrated and preserves pre-roll so the user's immediate reply isn't clipped.
     */
    fun softResetGateOnly() {
        speechGateOpen = false
        lastSpeechActiveMs = 0L
        smoothedUiLevel = 0f
    }

    fun process(rawInput: ShortArray, length: Int, nowMs: Long = System.currentTimeMillis()): FrameOutput {
        val cleaned = ShortArray(length)
        var sumSq = 0.0
        var peakAbs = 0
        var zeroCrossings = 0
        var prevSign = 0

        // Pass 1: High-pass filter (removes DC offset & <90Hz fan/AC rumble) + energy/ZCR metrics
        for (i in 0 until length) {
            val x = rawInput[i].toFloat()
            val y = hpAlpha * (prevFilteredSample + x - prevRawSample)
            prevRawSample = x
            prevFilteredSample = y

            val clampedInt = y.toInt().coerceIn(-32768, 32767)
            val absVal = abs(clampedInt)
            if (absVal > peakAbs) peakAbs = absVal

            val clamped = clampedInt.toShort()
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

        // Human voice at 16kHz spans vowels & fricatives (0.008..0.58 ZCR) or clear vocal peaks
        val isPlausibleVoiceBand = zcrRatio in 0.008..0.58 || rms > 260.0 || peakAbs > 900

        // High-sensitivity adaptive speech thresholds so quiet/fast speech triggers immediately
        val openThreshold = maxOf(62.0, noiseFloorRms * 1.42)
        val holdThreshold = maxOf(44.0, noiseFloorRms * 1.18)

        val wasGateOpen = speechGateOpen
        val isInstantVoice = isPlausibleVoiceBand && (
            if (speechGateOpen) rms >= holdThreshold else rms >= openThreshold
        )

        val framesToSend = ArrayList<ShortArray>(preRollFramesCount + 1)

        if (isInstantVoice) {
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
            // Update ambient noise floor quickly downward, very conservatively upward
            if (rms < noiseFloorRms) {
                noiseFloorRms = (noiseFloorRms * 0.80 + rms * 0.20).coerceIn(32.0, 185.0)
            } else if (!speechGateOpen && rms < openThreshold) {
                noiseFloorRms = (noiseFloorRms * 0.992 + rms * 0.008).coerceIn(32.0, 185.0)
            }

            if (speechGateOpen && (nowMs - lastSpeechActiveMs) <= speechHangoverMs) {
                // Keep short inter-word pauses natural, then fade rapidly into silence for fast VAD
                val elapsed = nowMs - lastSpeechActiveMs
                val tailScale = if (elapsed > speechHangoverMs - 50L) {
                    ((speechHangoverMs - elapsed).coerceAtLeast(0L) / 50f).coerceIn(0.10f, 1f)
                } else {
                    1f
                }
                framesToSend.add(applySmoothGain(cleaned, rms, extraScale = tailScale))
            } else {
                speechGateOpen = false
                // Store cleaned audio into pre-roll ring buffer for the next word onset
                if (preRollQueue.size >= preRollFramesCount) {
                    preRollQueue.removeFirst()
                }
                preRollQueue.addLast(cleaned)

                // Gently relax AGC gain back toward 1.25 during silence
                currentGain = currentGain * 0.92f + 1.25f * 0.08f

                // Send crisp digital silence so server VAD closes user turn immediately
                if (length == silentFrame.size) {
                    framesToSend.add(silentFrame)
                } else {
                    framesToSend.add(ShortArray(length))
                }
            }
        }

        // Compute smooth 0..1 visual meter for UI orb
        val rawLevel = if (speechGateOpen) {
            ((ln(1.0 + rms / 70.0) / ln(1.0 + 4200.0 / 70.0)).toFloat()).coerceIn(0.10f, 1f)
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
        val desiredGain = if (frameRms > 38.0) {
            (targetSpeechRms / frameRms.toFloat()).coerceIn(0.90f, maxSoftGain)
        } else {
            1.25f
        }
        // Fast attack to boost soft speech and prevent clipping
        val alpha = if (desiredGain < currentGain) 0.38f else 0.22f
        currentGain = currentGain * (1f - alpha) + desiredGain * alpha

        val totalGain = currentGain * extraScale
        if (abs(totalGain - 1f) < 0.03f) {
            return frame
        }

        val out = ShortArray(frame.size)
        for (i in frame.indices) {
            val amplified = frame[i] * totalGain
            // Soft knee limiter above 26000 to keep loud speech warm and undistorted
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
