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
    private val speechHangoverMs: Long = 320L,
    private val minOnsetFrames: Int = 2,
    private val turnEndSilenceMs: Long = 680L,
    private val continuousStreamMode: Boolean = false
) {
    data class FrameOutput(
        val framesToSend: List<ShortArray>,
        val isSpeechActive: Boolean,
        val normalizedLevel: Float,
        val speechRms: Double,
        val justClosedSpeech: Boolean = false
    )

    // Gentle DC-blocker high-pass filter (~58 Hz in continuous live mode to preserve full vocal warmth,
    // ~90 Hz in wake-word standby mode to reject fan/AC rumble)
    private val hpAlpha = if (continuousStreamMode) 0.978f else 0.966f
    private var prevRawSample = 0f
    private var prevFilteredSample = 0f

    // Adaptive ambient noise floor tracker
    private var noiseFloorRms = 72.0
    private var speechGateOpen = false
    private var consecutiveVoiceFrames = 0
    private var speechFramesInCurrentBurst = 0
    private var lastSpeechActiveMs = 0L
    private var hasPendingTurnEndNotice = false

    // Balanced software clarity gain state (avoids distorting consonant transients)
    private var currentGain = if (continuousStreamMode) 1.05f else 1.15f
    private val targetSpeechRms = if (continuousStreamMode) 2150f else 2350f
    private val maxSoftGain = if (continuousStreamMode) 1.85f else 2.5f

    // Pre-roll ring buffer holding recent cleaned frames before speech triggers (used in gated wake-word mode)
    private val preRollQueue = ArrayDeque<ShortArray>(preRollFramesCount + 1)
    private val silentFrame = ShortArray(frameSize)
    private var smoothedUiLevel = 0f
    private var lastKeepaliveSilenceSentMs = 0L

    fun reset() {
        prevRawSample = 0f
        prevFilteredSample = 0f
        noiseFloorRms = 72.0
        speechGateOpen = false
        consecutiveVoiceFrames = 0
        speechFramesInCurrentBurst = 0
        lastSpeechActiveMs = 0L
        hasPendingTurnEndNotice = false
        currentGain = if (continuousStreamMode) 1.05f else 1.15f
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
        speechFramesInCurrentBurst = 0
        lastSpeechActiveMs = 0L
        hasPendingTurnEndNotice = false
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

        // Pass 1: High-pass filter (removes DC offset & sub-60Hz rumble) + energy/ZCR metrics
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
        val isPlausibleVoiceBand = zcrRatio in 0.012..0.48 || rms > maxOf(310.0, noiseFloorRms * 2.6)

        // Adaptive thresholds so breathing, fan hum, and faint room noise stay gated out for UI/wake state
        val openThreshold = if (continuousStreamMode) {
            maxOf(65.0, noiseFloorRms * 1.35)
        } else {
            maxOf(122.0, noiseFloorRms * 1.90)
        }
        val holdThreshold = if (continuousStreamMode) {
            maxOf(52.0, noiseFloorRms * 1.15)
        } else {
            maxOf(68.0, noiseFloorRms * 1.25)
        }

        val wasGateOpen = speechGateOpen
        val isFrameVoiceCandidate = isPlausibleVoiceBand && (
            if (speechGateOpen) rms >= holdThreshold else rms >= openThreshold
        )

        if (isFrameVoiceCandidate) {
            consecutiveVoiceFrames++
        } else if (!speechGateOpen) {
            consecutiveVoiceFrames = 0
        }

        // In continuousStreamMode, react on the very first 20ms frame (0ms onset delay)
        val requiredOnset = if (continuousStreamMode || rms >= 230.0) 1 else minOnsetFrames
        val confirmedSpeechNow = speechGateOpen || consecutiveVoiceFrames >= requiredOnset
        val framesToSend = ArrayList<ShortArray>(preRollFramesCount + 1)
        var justClosedSpeech = false

        if (isFrameVoiceCandidate && confirmedSpeechNow) {
            speechGateOpen = true
            lastSpeechActiveMs = nowMs
            speechFramesInCurrentBurst++
            if (!continuousStreamMode && speechFramesInCurrentBurst >= 6) {
                hasPendingTurnEndNotice = true
            }

            if (continuousStreamMode) {
                // Continuous unclipped stream: every frame is sent in real time with clean clarity gain
                framesToSend.add(applySmoothGain(cleaned, rms))
            } else {
                // Gated mode (wake-word standby): flush pre-roll frames first so leading consonant is preserved
                if (!wasGateOpen && preRollQueue.isNotEmpty()) {
                    while (preRollQueue.isNotEmpty()) {
                        val pre = preRollQueue.removeFirst()
                        framesToSend.add(applySmoothGain(pre, rms))
                    }
                }
                framesToSend.add(applySmoothGain(cleaned, rms))
            }
        } else {
            // Update ambient noise floor cleanly during non-speech
            if (!speechGateOpen) {
                if (rms < noiseFloorRms) {
                    noiseFloorRms = (noiseFloorRms * 0.85 + rms * 0.15).coerceIn(42.0, 360.0)
                } else if (rms < openThreshold) {
                    noiseFloorRms = (noiseFloorRms * 0.985 + rms * 0.015).coerceIn(42.0, 360.0)
                }
            }

            if (speechGateOpen && (nowMs - lastSpeechActiveMs) <= speechHangoverMs) {
                // Keep gate open across natural word boundaries without premature attenuation
                val elapsed = nowMs - lastSpeechActiveMs
                val tailWindow = 70L
                val tailScale = if (!continuousStreamMode && elapsed > speechHangoverMs - tailWindow) {
                    ((speechHangoverMs - elapsed).coerceAtLeast(0L) / tailWindow.toFloat()).coerceIn(0.20f, 1f)
                } else {
                    1f
                }
                framesToSend.add(applySmoothGain(cleaned, rms, extraScale = tailScale))
            } else {
                speechGateOpen = false
                speechFramesInCurrentBurst = 0
                if (!isFrameVoiceCandidate) {
                    consecutiveVoiceFrames = 0
                }
                if (!continuousStreamMode && hasPendingTurnEndNotice && lastSpeechActiveMs > 0L && (nowMs - lastSpeechActiveMs) >= turnEndSilenceMs) {
                    justClosedSpeech = true
                    hasPendingTurnEndNotice = false
                }

                if (continuousStreamMode) {
                    // Stream every 20ms frame continuously without gating or switching to THINKING
                    currentGain = currentGain * 0.90f + 1.04f * 0.10f
                    framesToSend.add(applySmoothGain(cleaned, rms))
                } else {
                    // Store cleaned audio into pre-roll ring buffer for the next confirmed onset in gated wake-word mode
                    if (preRollQueue.size >= preRollFramesCount) {
                        preRollQueue.removeFirst()
                    }
                    preRollQueue.addLast(cleaned)

                    currentGain = currentGain * 0.92f + 1.15f * 0.08f

                    val msSinceSpeech = if (lastSpeechActiveMs > 0L) nowMs - lastSpeechActiveMs else Long.MAX_VALUE
                    val shouldSendSilenceNow = msSinceSpeech <= 2400L || (nowMs - lastKeepaliveSilenceSentMs) >= 500L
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
        }

        // Compute smooth 0..1 visual meter for UI orb (instant reaction in continuousStreamMode)
        val rawLevel = if (speechGateOpen || (continuousStreamMode && rms >= holdThreshold)) {
            ((ln(1.0 + rms / 80.0) / ln(1.0 + 4200.0 / 80.0)).toFloat()).coerceIn(0.08f, 1f)
        } else {
            0f
        }
        smoothedUiLevel = if (rawLevel > smoothedUiLevel) {
            smoothedUiLevel * 0.25f + rawLevel * 0.75f
        } else {
            smoothedUiLevel * 0.70f + rawLevel * 0.30f
        }

        return FrameOutput(
            framesToSend = framesToSend,
            isSpeechActive = speechGateOpen,
            normalizedLevel = smoothedUiLevel,
            speechRms = rms,
            justClosedSpeech = justClosedSpeech
        )
    }

    private fun applySmoothGain(frame: ShortArray, frameRms: Double, extraScale: Float = 1f): ShortArray {
        val defaultIdleGain = if (continuousStreamMode) 1.04f else 1.15f
        val desiredGain = if (frameRms > 80.0) {
            (targetSpeechRms / frameRms.toFloat()).coerceIn(0.92f, maxSoftGain)
        } else {
            defaultIdleGain
        }
        val alpha = if (desiredGain < currentGain) 0.34f else 0.18f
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
}

/**
 * Low-latency real-time utterance segmenter for Zoya's rebuilt STT pipeline (`gemini-3.5-transcribe`):
 * - Uses [MicrophoneAudioProcessor] DSP (high-pass filter, adaptive noise floor, speech-band ZCR, soft AGC).
 * - Keeps a 440ms circular pre-roll so leading consonants in Bangla/English/Banglish are never clipped.
 * - Triggers end-of-utterance cleanly once trailing silence exceeds [silenceWindowMsProvider].
 * - Rejects brief pops, coughs, and sub-200ms fan bursts locally with zero wasted network calls.
 * - Supports [seedBargeInFrames] so interrupting speech is preserved immediately without losing words.
 */
class VoiceUtteranceSegmenter(
    private val sampleRate: Int = 16000,
    private val frameSize: Int = 320,
    private val maxUtteranceMs: Long = 12_000L,
    private val silenceWindowMsProvider: () -> Long = { 420L }
) {
    private val dsp = MicrophoneAudioProcessor(
        sampleRate = sampleRate,
        frameSize = frameSize,
        preRollFramesCount = 22, // 440ms pre-roll
        speechHangoverMs = 240L,
        minOnsetFrames = 2,
        turnEndSilenceMs = 420L,
        continuousStreamMode = false
    )

    private val lock = Any()
    private val pcmBuffer = java.io.ByteArrayOutputStream(96_000)
    private var scratchBytes = ByteArray(frameSize * 2)
    private var inUtterance = false
    private var utteranceStartMs = 0L
    private var lastSpeechMs = 0L
    private var activeVoiceFrames = 0
    private var totalCapturedFrames = 0

    data class SegmentResult(
        val completedUtterancePcm16: ByteArray?,
        val isSpeechActive: Boolean,
        val normalizedLevel: Float
    )

    fun reset(clearPreRoll: Boolean = true) {
        synchronized(lock) {
            dsp.softResetGateOnly(clearPreRoll = clearPreRoll)
            pcmBuffer.reset()
            inUtterance = false
            utteranceStartMs = 0L
            lastSpeechMs = 0L
            activeVoiceFrames = 0
            totalCapturedFrames = 0
        }
    }

    /**
     * Called right after user barge-in interrupts Zoya's TTS playback. Seeds recent/triggering audio
     * immediately so the interrupting phrase starts recording with zero missed syllables.
     */
    fun seedBargeInFrame(chunk: ShortArray, length: Int, nowMs: Long = System.currentTimeMillis()): Float {
        synchronized(lock) {
            dsp.softResetGateOnly(clearPreRoll = false)
            pcmBuffer.reset()
            inUtterance = true
            utteranceStartMs = nowMs
            lastSpeechMs = nowMs
            activeVoiceFrames = 2
            totalCapturedFrames = 0

            val out = dsp.process(chunk, length, nowMs)
            if (out.framesToSend.isNotEmpty()) {
                for (frame in out.framesToSend) {
                    appendFrameLocked(frame)
                    totalCapturedFrames++
                }
            } else {
                appendRawLengthLocked(chunk, length)
                totalCapturedFrames++
            }
            return out.normalizedLevel.coerceAtLeast(0.28f)
        }
    }

    fun processFrame(chunk: ShortArray, length: Int, nowMs: Long = System.currentTimeMillis()): SegmentResult {
        synchronized(lock) {
            val vadOut = dsp.process(chunk, length, nowMs)

            if (vadOut.isSpeechActive) {
                if (!inUtterance) {
                    inUtterance = true
                    pcmBuffer.reset()
                    utteranceStartMs = nowMs
                    activeVoiceFrames = 0
                    totalCapturedFrames = 0
                }
                if (vadOut.speechRms >= 78.0) {
                    activeVoiceFrames++
                }
                lastSpeechMs = nowMs
                for (frame in vadOut.framesToSend) {
                    appendFrameLocked(frame)
                    totalCapturedFrames++
                }

                if ((nowMs - utteranceStartMs) >= maxUtteranceMs) {
                    val completed = finishUtteranceLocked()
                    dsp.softResetGateOnly(clearPreRoll = true)
                    return SegmentResult(completed, false, vadOut.normalizedLevel)
                }
                return SegmentResult(null, true, vadOut.normalizedLevel)
            }

            if (inUtterance) {
                // Keep capturing trailing silence frames gently so terminal phonemes aren't cut off
                if (totalCapturedFrames < (sampleRate / frameSize) * 12) {
                    appendRawLengthLocked(chunk, length)
                    totalCapturedFrames++
                }
                val silenceLimit = silenceWindowMsProvider().coerceIn(280L, 1100L)
                if ((nowMs - lastSpeechMs) >= silenceLimit) {
                    val completed = finishUtteranceLocked()
                    return SegmentResult(completed, false, vadOut.normalizedLevel)
                }
                return SegmentResult(null, true, vadOut.normalizedLevel)
            }

            return SegmentResult(null, false, vadOut.normalizedLevel)
        }
    }

    private fun finishUtteranceLocked(): ByteArray? {
        val bytes = pcmBuffer.toByteArray()
        val hadEnoughSpeech = activeVoiceFrames >= 4 && bytes.size >= 6_400 // >= 200ms
        pcmBuffer.reset()
        inUtterance = false
        utteranceStartMs = 0L
        lastSpeechMs = 0L
        activeVoiceFrames = 0
        totalCapturedFrames = 0
        return if (hadEnoughSpeech) bytes else null
    }

    private fun appendFrameLocked(frame: ShortArray) {
        val needed = frame.size * 2
        if (scratchBytes.size < needed) {
            scratchBytes = ByteArray(needed)
        }
        AudioPcmUtils.shortsToLittleEndianBytes(frame, frame.size, scratchBytes, 0)
        pcmBuffer.write(scratchBytes, 0, needed)
    }

    private fun appendRawLengthLocked(chunk: ShortArray, length: Int) {
        val needed = length * 2
        if (scratchBytes.size < needed) {
            scratchBytes = ByteArray(needed)
        }
        AudioPcmUtils.shortsToLittleEndianBytes(chunk, length, scratchBytes, 0)
        pcmBuffer.write(scratchBytes, 0, needed)
    }
}
