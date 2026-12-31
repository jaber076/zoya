package com.example.agents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.example.live.AudioPcmUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class KoraVideoScene(
    val imagePath: String,
    val caption: String
)

data class KoraComposeResult(
    val success: Boolean,
    val hasAudioTrack: Boolean = false,
    val durationSeconds: Float = 10f,
    val width: Int = 544,
    val height: Int = 960
)

private data class EncodedAacPacket(
    val data: ByteArray,
    val ptsUs: Long,
    val flags: Int
)

private data class EncodedAacStream(
    val format: MediaFormat,
    val packets: List<EncodedAacPacket>,
    val durationUs: Long
)

/**
 * Pure Android SDK (MediaCodec + MediaMuxer + MediaExtractor) portrait 9:16 H.264 + AAC MP4 composer.
 * Supports Full HD 1080x1920 9:16 rendering (with adaptive 720x1280 fallback if hardware encoder
 * limits require), Velox Touch Purple/Black/Cyan cinematic grading, kinetic subtitles, transitions,
 * outro CTA card, and clean mixed voiceover + background beat/transition SFX AAC audio.
 */
object KoraVideoComposer {

    private const val DEFAULT_WIDTH = 544
    private const val DEFAULT_HEIGHT = 960
    const val FULL_HD_WIDTH = 1080
    const val FULL_HD_HEIGHT = 1920
    private const val FPS = 24
    private const val TARGET_REEL_SECONDS = 10.0f

    private const val AUDIO_SAMPLE_RATE = 44100
    private const val AUDIO_BITRATE = 96_000

    suspend fun composePortraitMp4(
        context: Context,
        scenes: List<KoraVideoScene>,
        titleBadge: String,
        outputFile: File,
        voiceoverPcm24k: ByteArray? = null,
        targetSeconds: Float = TARGET_REEL_SECONDS,
        width: Int = DEFAULT_WIDTH,
        height: Int = DEFAULT_HEIGHT,
        themeStyle: String = "DEFAULT",
        brandWatermark: String = "",
        outroCtaText: String = "",
        addGamingSfxBed: Boolean = false,
        onProgress: (String) -> Unit = {}
    ): KoraComposeResult = withContext(Dispatchers.Default) {
        if (scenes.isEmpty()) return@withContext KoraComposeResult(success = false)

        val loadedBitmaps = scenes.mapNotNull { scene ->
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val bmp = runCatching { BitmapFactory.decodeFile(scene.imagePath, opts) }.getOrNull()
            if (bmp != null) bmp to scene.caption else null
        }
        if (loadedBitmaps.isEmpty()) return@withContext KoraComposeResult(success = false)

        try {
            val mixedPcm24k = if (voiceoverPcm24k != null && voiceoverPcm24k.size >= 480) {
                if (addGamingSfxBed) {
                    mixVoiceWithGamingSfxBed(
                        voicePcm24k = voiceoverPcm24k,
                        sceneCount = loadedBitmaps.size,
                        targetSeconds = targetSeconds
                    )
                } else {
                    voiceoverPcm24k
                }
            } else if (addGamingSfxBed) {
                generateGamingSfxBedPcm24k(
                    totalSeconds = targetSeconds,
                    sceneCount = loadedBitmaps.size,
                    gain = 0.25f
                )
            } else {
                null
            }

            // Pre-encode AAC voiceover track before starting MediaMuxer so both tracks are registered cleanly.
            val encodedAudio: EncodedAacStream? = if (mixedPcm24k != null && mixedPcm24k.size >= 480) {
                onProgress("Encoding voiceover & audio track...")
                encodePcm24kToAac(
                    pcm24kMono = mixedPcm24k,
                    minDurationSeconds = targetSeconds
                )
            } else {
                null
            }

            val finalDurationSec = if (encodedAudio != null) {
                max(targetSeconds, encodedAudio.durationUs / 1_000_000f).coerceIn(targetSeconds, 28.0f)
            } else {
                targetSeconds.coerceIn(5.0f, 25.0f)
            }

            val resolutionAttempts = buildList {
                add(width to height)
                if (width >= 1080) add(720 to 1280)
                if (width > 544) add(544 to 960)
            }.distinct()

            for ((tryW, tryH) in resolutionAttempts) {
                val res = renderPortraitMp4Internal(
                    loadedBitmaps = loadedBitmaps,
                    titleBadge = titleBadge,
                    outputFile = outputFile,
                    encodedAudio = encodedAudio,
                    finalDurationSec = finalDurationSec,
                    width = tryW,
                    height = tryH,
                    themeStyle = themeStyle,
                    brandWatermark = brandWatermark,
                    outroCtaText = outroCtaText,
                    onProgress = onProgress
                )
                if (res.success) return@withContext res
            }

            KoraComposeResult(success = false)
        } finally {
            loadedBitmaps.forEach { (bmp, _) -> runCatching { bmp.recycle() } }
        }
    }

    private fun renderPortraitMp4Internal(
        loadedBitmaps: List<Pair<Bitmap, String>>,
        titleBadge: String,
        outputFile: File,
        encodedAudio: EncodedAacStream?,
        finalDurationSec: Float,
        width: Int,
        height: Int,
        themeStyle: String,
        brandWatermark: String,
        outroCtaText: String,
        onProgress: (String) -> Unit
    ): KoraComposeResult {
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var surface: android.view.Surface? = null
        var muxerStarted = false

        val isVelox = themeStyle.equals("VELOX_GAMING", ignoreCase = true)
        val scale = width / 544f
        val bitrate = if (width >= 1080) 4_800_000 else if (width >= 720) 3_200_000 else 2_400_000

        try {
            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoTrackIndex = -1
            var audioTrackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()

            val totalFrames = (FPS * finalDurationSec).roundToInt().coerceAtLeast(FPS * 5)
            val framesPerScene = (totalFrames / loadedBitmaps.size).coerceAtLeast(24)
            val crossfadeFrames = 10

            val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, height * 0.42f, 0f, height.toFloat(),
                    if (isVelox) {
                        intArrayOf(Color.TRANSPARENT, Color.argb(190, 14, 6, 30), Color.argb(242, 7, 7, 15))
                    } else {
                        intArrayOf(Color.TRANSPARENT, Color.argb(185, 4, 8, 18), Color.argb(235, 3, 6, 14))
                    },
                    floatArrayOf(0f, 0.58f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            val topShadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, height * 0.24f,
                    if (isVelox) {
                        intArrayOf(Color.argb(195, 16, 8, 34), Color.TRANSPARENT)
                    } else {
                        intArrayOf(Color.argb(170, 4, 8, 18), Color.TRANSPARENT)
                    },
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isVelox) Color.argb(198, 22, 12, 46) else Color.argb(175, 6, 28, 44)
            }
            val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.4f * scale
                color = if (isVelox) Color.rgb(34, 211, 238) else Color.rgb(0, 229, 255)
            }
            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isVelox) Color.rgb(165, 243, 252) else Color.rgb(165, 243, 252)
                textSize = 21f * scale
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val watermarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isVelox) Color.argb(220, 192, 132, 252) else Color.argb(190, 255, 255, 255)
                textSize = 18f * scale
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 34f * scale
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(8f * scale, 0f, 3f * scale, Color.BLACK)
            }
            val captionPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isVelox) Color.argb(185, 16, 10, 34) else Color.argb(155, 8, 16, 34)
            }
            val captionBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.6f * scale
                color = if (isVelox) Color.argb(140, 168, 85, 247) else Color.TRANSPARENT
            }
            val ctaTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(34, 211, 238)
                textSize = 23f * scale
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(6f * scale, 0f, 2f * scale, Color.BLACK)
            }
            val progressTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(90, 255, 255, 255)
            }
            val progressFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = if (isVelox) {
                    LinearGradient(
                        0f, 0f, width.toFloat(), 0f,
                        intArrayOf(Color.rgb(168, 85, 247), Color.rgb(34, 211, 238)),
                        null,
                        Shader.TileMode.CLAMP
                    )
                } else {
                    null
                }
                color = Color.rgb(0, 240, 255)
            }

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) codec.signalEndOfInputStream()
                while (true) {
                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (muxerStarted) error("Format changed twice")
                            videoTrackIndex = muxer.addTrack(codec.outputFormat)
                            if (encodedAudio != null) {
                                audioTrackIndex = muxer.addTrack(encodedAudio.format)
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val encoded = codec.getOutputBuffer(outIdx)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                bufferInfo.size = 0
                            }
                            if (bufferInfo.size > 0 && muxerStarted && encoded != null) {
                                encoded.position(bufferInfo.offset)
                                encoded.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(videoTrackIndex, encoded, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            for (frame in 0 until totalFrames) {
                if (frame % 24 == 0) {
                    val pct = ((frame * 100) / totalFrames).coerceIn(5, 95)
                    onProgress("Rendering ${width}x${height} MP4 ($pct%)...")
                }

                val sceneIdx = (frame / framesPerScene).coerceAtMost(loadedBitmaps.lastIndex)
                val localFrame = frame - sceneIdx * framesPerScene
                val sceneSpan = if (sceneIdx == loadedBitmaps.lastIndex) {
                    (totalFrames - sceneIdx * framesPerScene).coerceAtLeast(1)
                } else {
                    framesPerScene
                }
                val sceneProgress = (localFrame.toFloat() / sceneSpan.toFloat()).coerceIn(0f, 1f)
                val (curBmp, caption) = loadedBitmaps[sceneIdx]

                val canvas: Canvas = runCatching { surface.lockHardwareCanvas() }
                    .getOrElse { surface.lockCanvas(null) }
                try {
                    canvas.drawColor(if (isVelox) Color.rgb(7, 7, 15) else Color.rgb(3, 8, 18))

                    // Ken Burns slow pan/zoom motion alternating direction per scene
                    val zoom = 1.04f + sceneProgress * 0.14f
                    val panDirection = if (sceneIdx % 2 == 0) 1f else -1f
                    val panShiftX = panDirection * (sceneProgress - 0.5f) * 36f * scale
                    imagePaint.alpha = 255
                    drawBitmapCover(canvas, curBmp, zoom, panShiftX, imagePaint, width, height)

                    // Smooth crossfade from previous scene on first crossfadeFrames
                    if (sceneIdx > 0 && localFrame < crossfadeFrames) {
                        val prevAlpha = ((1f - localFrame.toFloat() / crossfadeFrames) * 255f).toInt().coerceIn(0, 255)
                        imagePaint.alpha = prevAlpha
                        drawBitmapCover(canvas, loadedBitmaps[sceneIdx - 1].first, 1.16f, 0f, imagePaint, width, height)
                        imagePaint.alpha = 255
                    }

                    // Cinematic top & bottom gradients
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), topShadePaint)
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shadePaint)

                    // Top studio badge
                    if (titleBadge.isNotBlank()) {
                        val tag = titleBadge.take(26)
                        val tw = badgeTextPaint.measureText(tag)
                        val padX = 17f * scale
                        val badgeRect = RectF(28f * scale, 36f * scale, 28f * scale + tw + padX * 2f, 82f * scale)
                        canvas.drawRoundRect(badgeRect, 23f * scale, 23f * scale, badgeBgPaint)
                        canvas.drawRoundRect(badgeRect, 23f * scale, 23f * scale, badgeBorderPaint)
                        canvas.drawText(tag, badgeRect.left + padX, 66f * scale, badgeTextPaint)
                    }

                    // Top-right persistent Brand Watermark (e.g., VELOX TOUCH)
                    if (brandWatermark.isNotBlank()) {
                        canvas.drawText(brandWatermark.take(20), width - 28f * scale, 64f * scale, watermarkPaint)
                    }

                    // Multi-line wrapped kinetic caption in lower-third safe zone
                    if (caption.isNotBlank()) {
                        val lines = wrapCaptionLines(caption, captionPaint, width - 96f * scale).take(3)
                        if (lines.isNotEmpty()) {
                            val lineH = 42f * scale
                            val ctaOffset = if (outroCtaText.isNotBlank() && sceneIdx == loadedBitmaps.lastIndex) 56f * scale else 0f
                            val blockTop = height - 165f * scale - ctaOffset - (lines.size - 1) * lineH
                            val pillRect = RectF(
                                30f * scale,
                                blockTop - 36f * scale,
                                width - 30f * scale,
                                blockTop + (lines.size - 1) * lineH + 20f * scale
                            )
                            canvas.drawRoundRect(pillRect, 22f * scale, 22f * scale, captionPillPaint)
                            if (isVelox) {
                                canvas.drawRoundRect(pillRect, 22f * scale, 22f * scale, captionBorderPaint)
                            }
                            lines.forEachIndexed { idx, line ->
                                canvas.drawText(line, width / 2f, blockTop + idx * lineH, captionPaint)
                            }
                        }
                    }

                    // Official Outro CTA banner on final scene (never uses fake link)
                    if (outroCtaText.isNotBlank() && sceneIdx == loadedBitmaps.lastIndex) {
                        canvas.drawText(outroCtaText.take(46), width / 2f, height - 76f * scale, ctaTextPaint)
                    }

                    // Sleek bottom reel progress bar
                    val barY = height - 32f * scale
                    val barH = 7f * scale
                    canvas.drawRoundRect(28f * scale, barY, width - 28f * scale, barY + barH, 4f * scale, 4f * scale, progressTrackPaint)
                    val filledEnd = 28f * scale + (width - 56f * scale) * ((frame + 1).toFloat() / totalFrames.toFloat())
                    canvas.drawRoundRect(28f * scale, barY, filledEnd, barY + barH, 4f * scale, 4f * scale, progressFillPaint)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(endOfStream = false)
            }

            drainEncoder(endOfStream = true)

            var audioWritten = false
            if (muxerStarted && encodedAudio != null && audioTrackIndex >= 0) {
                onProgress("Muxing voiceover AAC track...")
                val audioInfo = MediaCodec.BufferInfo()
                encodedAudio.packets.forEach { pkt ->
                    audioInfo.set(0, pkt.data.size, pkt.ptsUs, pkt.flags)
                    muxer.writeSampleData(audioTrackIndex, ByteBuffer.wrap(pkt.data), audioInfo)
                }
                audioWritten = encodedAudio.packets.isNotEmpty()
            }

            return KoraComposeResult(
                success = outputFile.exists() && outputFile.length() > 2048,
                hasAudioTrack = audioWritten,
                durationSeconds = finalDurationSec,
                width = width,
                height = height
            )
        } catch (_: Throwable) {
            runCatching { if (outputFile.exists()) outputFile.delete() }
            return KoraComposeResult(success = false)
        } finally {
            runCatching { surface?.release() }
            runCatching {
                codec?.stop()
                codec?.release()
            }
            runCatching {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            }
        }
    }

    /**
     * Generates a clean, low-volume synthetic gaming ambient beat + transition swooshes at 24kHz PCM16
     * and mixes it softly (-20 dB) beneath the spoken voiceover without distorting speech clarity.
     */
    private fun mixVoiceWithGamingSfxBed(
        voicePcm24k: ByteArray,
        sceneCount: Int,
        targetSeconds: Float
    ): ByteArray {
        val sampleRate = 24000
        val minSamples = (sampleRate * targetSeconds).roundToInt()
        val voiceSamples = voicePcm24k.size / 2
        val totalSamples = max(voiceSamples, minSamples)
        val bed = generateGamingSfxBedPcm24k(
            totalSeconds = totalSamples.toFloat() / sampleRate,
            sceneCount = sceneCount,
            gain = 0.12f
        )
        val out = ByteArray(totalSamples * 2)
        for (i in 0 until totalSamples) {
            val vSample = if (i < voiceSamples) {
                val lo = voicePcm24k[i * 2].toInt() and 0xFF
                val hi = voicePcm24k[i * 2 + 1].toInt()
                ((hi shl 8) or lo).toShort().toInt()
            } else 0
            val bSample = if (i * 2 + 1 < bed.size) {
                val lo = bed[i * 2].toInt() and 0xFF
                val hi = bed[i * 2 + 1].toInt()
                ((hi shl 8) or lo).toShort().toInt()
            } else 0
            val mixed = (vSample + bSample).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (mixed and 0xFF).toByte()
            out[i * 2 + 1] = ((mixed shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun generateGamingSfxBedPcm24k(
        totalSeconds: Float,
        sceneCount: Int,
        gain: Float
    ): ByteArray {
        val sampleRate = 24000
        val totalSamples = (sampleRate * totalSeconds).roundToInt().coerceAtLeast(sampleRate)
        val safeScenes = sceneCount.coerceAtLeast(1)
        val samplesPerScene = totalSamples / safeScenes
        val out = ByteArray(totalSamples * 2)

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            // Deep esports sub-bass pulse (72Hz + fifth 108Hz) with 120 BPM quarter-note groove
            val beatPhase = (t * 2.0) % 1.0
            val beatEnv = (1.0 - beatPhase).coerceIn(0.0, 1.0)
            val subWave = sin(2.0 * PI * 72.0 * t) * 0.65 + sin(2.0 * PI * 108.0 * t) * 0.35

            // Crisp soft transition pulse at every scene boundary
            val sceneLocal = i % max(1, samplesPerScene)
            val sfxEnv = if (sceneLocal < 3600) {
                1.0 - (sceneLocal.toDouble() / 3600.0)
            } else 0.0
            val sfxFreq = 260.0 + (sceneLocal.toDouble() / 3600.0) * 380.0
            val sfxWave = sin(2.0 * PI * sfxFreq * t) * sfxEnv * 0.55

            val raw = ((subWave * beatEnv * 0.65 + sfxWave) * 32767.0 * gain)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (raw and 0xFF).toByte()
            out[i * 2 + 1] = ((raw shr 8) and 0xFF).toByte()
        }
        return out
    }

    /**
     * Muxes real 24kHz PCM16 voiceover audio as an AAC track onto an already-rendered MP4
     * (e.g., downloaded from Agnes AI / Veo), replacing any silent/old audio stream.
     */
    suspend fun muxVoiceoverOntoMp4(
        rawVideoFile: File,
        voiceoverPcm24k: ByteArray,
        outputFile: File,
        minDurationSeconds: Float = TARGET_REEL_SECONDS
    ): Boolean = withContext(Dispatchers.Default) {
        if (!rawVideoFile.exists() || rawVideoFile.length() < 2048 || voiceoverPcm24k.size < 480) {
            return@withContext false
        }

        val encodedAudio = encodePcm24kToAac(
            pcm24kMono = voiceoverPcm24k,
            minDurationSeconds = minDurationSeconds
        ) ?: return@withContext false

        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            if (outputFile.exists()) outputFile.delete()
            extractor = MediaExtractor().apply { setDataSource(rawVideoFile.absolutePath) }
            var srcVideoTrack = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/", ignoreCase = true)) {
                    srcVideoTrack = i
                    videoFormat = fmt
                    break
                }
            }
            if (srcVideoTrack < 0 || videoFormat == null) return@withContext false

            extractor.selectTrack(srcVideoTrack)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            runCatching {
                if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                    muxer.setOrientationHint(videoFormat.getInteger(MediaFormat.KEY_ROTATION))
                }
            }
            val dstVideoTrack = muxer.addTrack(videoFormat)
            val dstAudioTrack = muxer.addTrack(encodedAudio.format)
            muxer.start()
            muxerStarted = true

            val maxInputSize = runCatching {
                videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            }.getOrDefault(512 * 1024).coerceIn(128 * 1024, 2 * 1024 * 1024)
            val videoBuf = ByteBuffer.allocate(maxInputSize)
            val bufferInfo = MediaCodec.BufferInfo()

            while (true) {
                videoBuf.clear()
                val sampleSize = extractor.readSampleData(videoBuf, 0)
                if (sampleSize < 0) break
                val sampleTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                val extractorFlags = extractor.sampleFlags
                var codecFlags = 0
                if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                bufferInfo.set(0, sampleSize, sampleTimeUs, codecFlags)
                videoBuf.position(0)
                videoBuf.limit(sampleSize)
                muxer.writeSampleData(dstVideoTrack, videoBuf, bufferInfo)
                extractor.advance()
            }

            encodedAudio.packets.forEach { pkt ->
                bufferInfo.set(0, pkt.data.size, pkt.ptsUs, pkt.flags)
                muxer.writeSampleData(dstAudioTrack, ByteBuffer.wrap(pkt.data), bufferInfo)
            }

            outputFile.exists() && outputFile.length() > 2048
        } catch (_: Throwable) {
            runCatching { if (outputFile.exists()) outputFile.delete() }
            false
        } finally {
            runCatching { extractor?.release() }
            runCatching {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            }
        }
    }

    /**
     * Reads genuine video & audio container metadata from an MP4 file using MediaExtractor
     * for real Quality Control inspection (never guesses or fakes track metrics).
     */
    data class Mp4Inspection(
        val valid: Boolean,
        val hasVideoTrack: Boolean,
        val hasAudioTrack: Boolean,
        val width: Int,
        val height: Int,
        val durationSec: Float
    )

    fun inspectMp4File(file: File): Mp4Inspection {
        if (!file.exists() || file.length() < 2048L) {
            return Mp4Inspection(false, false, false, 0, 0, 0f)
        }
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var hasVideo = false
            var hasAudio = false
            var width = 0
            var height = 0
            var maxDurationUs = 0L
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val durUs = runCatching { fmt.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
                if (durUs > maxDurationUs) maxDurationUs = durUs
                when {
                    mime.startsWith("video/", ignoreCase = true) -> {
                        hasVideo = true
                        width = runCatching { fmt.getInteger(MediaFormat.KEY_WIDTH) }.getOrDefault(0)
                        height = runCatching { fmt.getInteger(MediaFormat.KEY_HEIGHT) }.getOrDefault(0)
                    }
                    mime.startsWith("audio/", ignoreCase = true) -> {
                        hasAudio = true
                    }
                }
            }
            Mp4Inspection(
                valid = hasVideo && width > 0 && height > 0,
                hasVideoTrack = hasVideo,
                hasAudioTrack = hasAudio,
                width = width,
                height = height,
                durationSec = maxDurationUs / 1_000_000f
            )
        } catch (_: Throwable) {
            Mp4Inspection(false, false, false, 0, 0, 0f)
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun encodePcm24kToAac(
        pcm24kMono: ByteArray,
        minDurationSeconds: Float
    ): EncodedAacStream? {
        val raw44k = AudioPcmUtils.resamplePcm16Mono(pcm24kMono, 24000, AUDIO_SAMPLE_RATE)
        if (raw44k.size < 882) return null

        val minBytes = ((AUDIO_SAMPLE_RATE * minDurationSeconds).roundToInt() * 2)
        val pcm44k = if (raw44k.size < minBytes) {
            ByteArray(minBytes).also { System.arraycopy(raw44k, 0, it, 0, raw44k.size) }
        } else {
            raw44k
        }

        var audioCodec: MediaCodec? = null
        try {
            val aacFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                AUDIO_SAMPLE_RATE,
                1
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }

            audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            audioCodec.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            audioCodec.start()

            val packets = mutableListOf<EncodedAacPacket>()
            var outFormat: MediaFormat? = null
            val info = MediaCodec.BufferInfo()
            var offset = 0
            var totalSamplesFed = 0L
            var inputDone = false
            var outputDone = false
            var lastPtsUs = -1L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = audioCodec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = audioCodec.getInputBuffer(inIdx)
                        if (inBuf == null || offset >= pcm44k.size) {
                            val eosPtsUs = (totalSamplesFed * 1_000_000L) / AUDIO_SAMPLE_RATE
                            audioCodec.queueInputBuffer(
                                inIdx,
                                0,
                                0,
                                eosPtsUs,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            inBuf.clear()
                            val chunkSize = minOf(inBuf.remaining(), pcm44k.size - offset)
                            val alignedChunk = chunkSize - (chunkSize and 1)
                            if (alignedChunk <= 0) {
                                val eosPtsUs = (totalSamplesFed * 1_000_000L) / AUDIO_SAMPLE_RATE
                                audioCodec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    eosPtsUs,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                inBuf.put(pcm44k, offset, alignedChunk)
                                val ptsUs = (totalSamplesFed * 1_000_000L) / AUDIO_SAMPLE_RATE
                                audioCodec.queueInputBuffer(inIdx, 0, alignedChunk, ptsUs, 0)
                                offset += alignedChunk
                                totalSamplesFed += alignedChunk / 2L
                            }
                        }
                    }
                }

                val outIdx = audioCodec.dequeueOutputBuffer(info, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        outFormat = audioCodec.outputFormat
                    }
                    outIdx >= 0 -> {
                        val outBuf = audioCodec.getOutputBuffer(outIdx)
                        val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isConfig && info.size > 0 && outBuf != null) {
                            val bytes = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.get(bytes)
                            val monotonicPts = max(info.presentationTimeUs, lastPtsUs + 1L)
                            lastPtsUs = monotonicPts
                            packets.add(
                                EncodedAacPacket(
                                    data = bytes,
                                    ptsUs = monotonicPts,
                                    flags = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                                )
                            )
                        }
                        audioCodec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            val resolvedFormat = outFormat ?: return null
            if (packets.isEmpty()) return null
            val durationUs = (totalSamplesFed * 1_000_000L) / AUDIO_SAMPLE_RATE
            return EncodedAacStream(resolvedFormat, packets, durationUs)
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching {
                audioCodec?.stop()
                audioCodec?.release()
            }
        }
    }

    private fun drawBitmapCover(
        canvas: Canvas,
        bmp: Bitmap,
        zoom: Float,
        panX: Float,
        paint: Paint,
        width: Int,
        height: Int
    ) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val baseScale = max(width / bw, height / bh) * zoom
        val dw = bw * baseScale
        val dh = bh * baseScale
        val left = (width - dw) / 2f + panX
        val top = (height - dh) / 2f
        val dst = RectF(left, top, left + dw, top + dh)
        val src = Rect(0, 0, bmp.width, bmp.height)
        canvas.drawBitmap(bmp, src, dst, paint)
    }

    private fun wrapCaptionLines(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) lines.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }
}
