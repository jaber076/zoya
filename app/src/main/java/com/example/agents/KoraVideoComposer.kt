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
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

data class KoraVideoScene(
    val imagePath: String,
    val caption: String
)

/**
 * Pure Android SDK (MediaCodec + MediaMuxer) portrait 9:16 H.264 MP4 composer.
 * Animates real AI-generated scene images (Ken Burns pan/zoom, crossfades, vignette,
 * animated kinetic captions, and reel progress indicator) into a genuine playable MP4 file.
 */
object KoraVideoComposer {

    private const val WIDTH = 544
    private const val HEIGHT = 960
    private const val FPS = 24
    private const val BITRATE = 2_400_000
    private const val SECONDS_PER_SCENE = 2.6f

    suspend fun composePortraitMp4(
        context: Context,
        scenes: List<KoraVideoScene>,
        titleBadge: String,
        outputFile: File,
        onProgress: (String) -> Unit = {}
    ): Boolean = withContext(Dispatchers.Default) {
        if (scenes.isEmpty()) return@withContext false

        val loadedBitmaps = scenes.mapNotNull { scene ->
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val bmp = runCatching { BitmapFactory.decodeFile(scene.imagePath, opts) }.getOrNull()
            if (bmp != null) bmp to scene.caption else null
        }
        if (loadedBitmaps.isEmpty()) return@withContext false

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
            var trackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()

            val framesPerScene = (FPS * SECONDS_PER_SCENE).toInt().coerceAtLeast(36)
            val totalFrames = loadedBitmaps.size * framesPerScene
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
                            trackIndex = muxer.addTrack(codec.outputFormat)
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
                                muxer.writeSampleData(trackIndex, encoded, bufferInfo)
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
                    onProgress("Encoding MP4 Reel ($pct%)...")
                }

                val sceneIdx = (frame / framesPerScene).coerceAtMost(loadedBitmaps.lastIndex)
                val localFrame = frame - sceneIdx * framesPerScene
                val sceneProgress = localFrame.toFloat() / framesPerScene.toFloat()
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
            return@withContext outputFile.exists() && outputFile.length() > 2048
        } catch (_: Throwable) {
            runCatching { if (outputFile.exists()) outputFile.delete() }
            return@withContext false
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
