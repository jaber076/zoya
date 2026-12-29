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
import kotlin.math.max
import kotlin.math.roundToInt

data class KoraVideoScene(
    val imagePath: String,
    val caption: String
)

data class KoraComposeResult(
    val success: Boolean,
    val hasAudioTrack: Boolean = false,
    val durationSeconds: Float = 10f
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
 * Animates real AI-generated scene images into an exact 10-second Reels MP4 AND encodes/muxes
 * real spoken voiceover audio (24kHz PCM16 -> 44.1kHz AAC) directly inside the MP4 file.
 */
object KoraVideoComposer {

    private const val WIDTH = 544
    private const val HEIGHT = 960
    private const val FPS = 24
    private const val BITRATE = 2_400_000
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
        onProgress: (String) -> Unit = {}
    ): KoraComposeResult = withContext(Dispatchers.Default) {
        if (scenes.isEmpty()) return@withContext KoraComposeResult(success = false)

        val loadedBitmaps = scenes.mapNotNull { scene ->
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val bmp = runCatching { BitmapFactory.decodeFile(scene.imagePath, opts) }.getOrNull()
            if (bmp != null) bmp to scene.caption else null
        }
        if (loadedBitmaps.isEmpty()) return@withContext KoraComposeResult(success = false)

        // Pre-encode AAC voiceover track before starting MediaMuxer so both tracks are registered cleanly.
        val encodedAudio: EncodedAacStream? = if (voiceoverPcm24k != null && voiceoverPcm24k.size >= 480) {
            onProgress("Encoding voiceover audio track...")
            encodePcm24kToAac(
                pcm24kMono = voiceoverPcm24k,
                minDurationSeconds = targetSeconds
            )
        } else {
            null
        }

        val finalDurationSec = if (encodedAudio != null) {
            max(targetSeconds, encodedAudio.durationUs / 1_000_000f).coerceIn(targetSeconds, 16.0f)
        } else {
            targetSeconds.coerceIn(5.0f, 15.0f)
        }

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var surface: android.view.Surface? = null
        var muxerStarted = false

        try {
            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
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
                    0f, HEIGHT * 0.45f, 0f, HEIGHT.toFloat(),
                    intArrayOf(Color.TRANSPARENT, Color.argb(185, 4, 8, 18), Color.argb(235, 3, 6, 14)),
                    floatArrayOf(0f, 0.6f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            val topShadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, HEIGHT * 0.22f,
                    intArrayOf(Color.argb(170, 4, 8, 18), Color.TRANSPARENT),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(175, 6, 28, 44)
            }
            val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = Color.rgb(0, 229, 255)
            }
            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(165, 243, 252)
                textSize = 22f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 36f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(8f, 0f, 3f, Color.BLACK)
            }
            val captionPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(155, 8, 16, 34)
            }
            val progressTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(90, 255, 255, 255)
            }
            val progressFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
                    onProgress("Encoding 10s Reel MP4 ($pct%)...")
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
                    canvas.drawColor(Color.rgb(3, 8, 18))

                    // Ken Burns slow pan/zoom motion alternating direction per scene
                    val zoom = 1.04f + sceneProgress * 0.14f
                    val panDirection = if (sceneIdx % 2 == 0) 1f else -1f
                    val panShiftX = panDirection * (sceneProgress - 0.5f) * 36f
                    imagePaint.alpha = 255
                    drawBitmapCover(canvas, curBmp, zoom, panShiftX, imagePaint)

                    // Smooth crossfade from previous scene on first crossfadeFrames
                    if (sceneIdx > 0 && localFrame < crossfadeFrames) {
                        val prevAlpha = ((1f - localFrame.toFloat() / crossfadeFrames) * 255f).toInt().coerceIn(0, 255)
                        imagePaint.alpha = prevAlpha
                        drawBitmapCover(canvas, loadedBitmaps[sceneIdx - 1].first, 1.16f, 0f, imagePaint)
                        imagePaint.alpha = 255
                    }

                    // Cinematic top & bottom gradients
                    canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), topShadePaint)
                    canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), shadePaint)

                    // Subtle top studio tag
                    if (titleBadge.isNotBlank()) {
                        val tag = titleBadge.take(26)
                        val tw = badgeTextPaint.measureText(tag)
                        val badgeRect = RectF(28f, 36f, 28f + tw + 34f, 82f)
                        canvas.drawRoundRect(badgeRect, 23f, 23f, badgeBgPaint)
                        canvas.drawRoundRect(badgeRect, 23f, 23f, badgeBorderPaint)
                        canvas.drawText(tag, badgeRect.left + 17f, 67f, badgeTextPaint)
                    }

                    // Multi-line wrapped kinetic caption in lower-third safe zone
                    if (caption.isNotBlank()) {
                        val lines = wrapCaptionLines(caption, captionPaint, WIDTH - 96f).take(3)
                        if (lines.isNotEmpty()) {
                            val lineH = 44f
                            val blockTop = HEIGHT - 165f - (lines.size - 1) * lineH
                            val pillRect = RectF(
                                30f,
                                blockTop - 36f,
                                WIDTH - 30f,
                                blockTop + (lines.size - 1) * lineH + 20f
                            )
                            canvas.drawRoundRect(pillRect, 22f, 22f, captionPillPaint)
                            lines.forEachIndexed { idx, line ->
                                canvas.drawText(line, WIDTH / 2f, blockTop + idx * lineH, captionPaint)
                            }
                        }
                    }

                    // Sleek bottom reel progress bar
                    val barY = HEIGHT - 32f
                    canvas.drawRoundRect(28f, barY, WIDTH - 28f, barY + 7f, 4f, 4f, progressTrackPaint)
                    val filledEnd = 28f + (WIDTH - 56f) * ((frame + 1).toFloat() / totalFrames.toFloat())
                    canvas.drawRoundRect(28f, barY, filledEnd, barY + 7f, 4f, 4f, progressFillPaint)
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

            return@withContext KoraComposeResult(
                success = outputFile.exists() && outputFile.length() > 2048,
                hasAudioTrack = audioWritten,
                durationSeconds = finalDurationSec
            )
        } catch (_: Throwable) {
            runCatching { if (outputFile.exists()) outputFile.delete() }
            return@withContext KoraComposeResult(success = false)
        } finally {
            loadedBitmaps.forEach { (bmp, _) -> runCatching { bmp.recycle() } }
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
        paint: Paint
    ) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val baseScale = max(WIDTH / bw, HEIGHT / bh) * zoom
        val dw = bw * baseScale
        val dh = bh * baseScale
        val left = (WIDTH - dw) / 2f + panX
        val top = (HEIGHT - dh) / 2f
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
