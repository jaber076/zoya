package com.example.agents

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

object AgentThumbnailGenerator {
    private const val WIDTH = 1280
    private const val HEIGHT = 720
    private const val FOLDER_NAME = "agent_thumbnails"

    fun generateThumbnailPng(
        context: Context,
        postId: String,
        headline: String,
        badgeText: String,
        slotLabel: String,
        paletteSeed: Int
    ): String? = runCatching {
        val dir = File(context.applicationContext.filesDir, FOLDER_NAME)
        if (!dir.exists()) dir.mkdirs()

        // Keep storage tidy (max 24 saved thumbnails)
        dir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(24)
            ?.forEach { it.delete() }

        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val palettes = listOf(
            Triple(Color.parseColor("#0D0B1F"), Color.parseColor("#1D1047"), Color.parseColor("#A78BFA")),
            Triple(Color.parseColor("#081726"), Color.parseColor("#0F2D4E"), Color.parseColor("#38BDF8")),
            Triple(Color.parseColor("#210A1A"), Color.parseColor("#4A1230"), Color.parseColor("#FB7185")),
            Triple(Color.parseColor("#1E1506"), Color.parseColor("#3F2A08"), Color.parseColor("#FBBF24"))
        )
        val (bgStart, bgEnd, accent) = palettes[abs(paletteSeed) % palettes.size]

        // Background gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
                intArrayOf(bgStart, bgEnd, Color.parseColor("#070710")),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        // Glowing radial accent aura
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH * 0.80f, HEIGHT * 0.28f, 440f,
                intArrayOf(
                    Color.argb(115, Color.red(accent), Color.green(accent), Color.blue(accent)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(WIDTH * 0.80f, HEIGHT * 0.28f, 440f, glowPaint)

        val secondaryGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH * 0.14f, HEIGHT * 0.85f, 380f,
                intArrayOf(
                    Color.argb(72, Color.red(accent), Color.green(accent), Color.blue(accent)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(WIDTH * 0.14f, HEIGHT * 0.85f, 380f, secondaryGlow)

        // Subtle studio grid lines
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(16, 255, 255, 255)
            strokeWidth = 1.5f
        }
        var gx = 80f
        while (gx < WIDTH) {
            canvas.drawLine(gx, 0f, gx, HEIGHT.toFloat(), gridPaint)
            gx += 80f
        }
        var gy = 80f
        while (gy < HEIGHT) {
            canvas.drawLine(0f, gy, WIDTH.toFloat(), gy, gridPaint)
            gy += 80f
        }

        // Outer cinematic frame border
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = Color.argb(140, Color.red(accent), Color.green(accent), Color.blue(accent))
        }
        canvas.drawRoundRect(RectF(28f, 28f, WIDTH - 28f, HEIGHT - 28f), 34f, 34f, framePaint)

        // Top badge pill
        val safeBadge = badgeText.trim().ifBlank { "VIRAL PICK" }.uppercase().take(22)
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B0A14")
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val badgeW = badgeTextPaint.measureText(safeBadge) + 64f
        val badgeRect = RectF(82f, 82f, 82f + badgeW, 148f)
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        canvas.drawRoundRect(badgeRect, 33f, 33f, badgeBgPaint)
        canvas.drawText(safeBadge, badgeRect.left + 32f, badgeRect.centerY() + 11f, badgeTextPaint)

        // Slot tag (top right)
        val slotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 255, 255)
            textSize = 28f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(slotLabel.uppercase().take(20), WIDTH - 84f, 126f, slotPaint)

        // Bold main headline
        val cleanHeadline = headline.trim().ifBlank { "WATCH THIS NOW!" }.take(70)
        val headlineSize = when {
            cleanHeadline.length > 42 -> 78f
            cleanHeadline.length > 26 -> 92f
            else -> 110f
        }
        val headlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = headlineSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(18f, 0f, 8f, Color.argb(200, 0, 0, 0))
        }
        val layout = StaticLayout.Builder
            .obtain(cleanHeadline, 0, cleanHeadline.length, headlinePaint, WIDTH - 180)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(8f, 1.04f)
            .setMaxLines(3)
            .build()

        val textTop = (HEIGHT - layout.height) / 2f + 16f
        canvas.save()
        canvas.translate(82f, textTop)
        layout.draw(canvas)
        canvas.restore()

        // Bottom accent bar & handoff signature
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        canvas.drawRoundRect(RectF(82f, HEIGHT - 108f, 224f, HEIGHT - 96f), 6f, 6f, barPaint)

        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 240, 240, 255)
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("Mimi Thumbnail  •  Ready for Kora Edit", 248f, HEIGHT - 92f, metaPaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 255, 255, 255)
            textSize = 24f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("IG • FB • YT", WIDTH - 84f, HEIGHT - 92f, brandPaint)

        val safeFileId = postId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(36)
        val outFile = File(dir, "thumb_${safeFileId}.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 94, fos)
        }
        bitmap.recycle()
        outFile.absolutePath
    }.getOrNull()

    fun sharePostPackage(
        context: Context,
        title: String,
        captionAndTags: String,
        thumbnailPath: String?
    ) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(title, captionAndTags))

        val file = thumbnailPath?.let { File(it) }?.takeIf { it.exists() }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            if (file != null) {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                type = "text/plain"
            }
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, captionAndTags)
        }

        runCatching {
            val chooser = Intent.createChooser(shareIntent, "Share to Instagram, Facebook or YouTube")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            Toast.makeText(context, "Caption copied! Pick Instagram, Facebook, or YouTube.", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, "Caption copied! Open your social app to post.", Toast.LENGTH_SHORT).show()
        }
    }
}
