package com.example.screenshare

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.example.ZoyaForegroundService
import com.example.accessibility.ZoyaAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream

object ZoyaScreenShareManager {
    private const val TAG = "ZoyaScreenShare"
    private const val CAPTURE_INTERVAL_MS = 1100L

    private val _isSharingFlow = MutableStateFlow(false)
    val isSharingFlow: StateFlow<Boolean> = _isSharingFlow.asStateFlow()

    private val _framesSentFlow = MutableStateFlow(0L)
    val framesSentFlow: StateFlow<Long> = _framesSentFlow.asStateFlow()

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastFrameSentAtMs = 0L

    @Volatile
    var latestScreenJpeg: ByteArray? = null
        private set

    private val fallbackRunnable = object : Runnable {
        override fun run() {
            if (!_isSharingFlow.value) return
            val now = System.currentTimeMillis()
            // If MediaProjection hasn't produced a frame recently (e.g. static screen or fallback mode),
            // capture via Accessibility screenshot on Android 11+ or re-send latest frame
            if (now - lastFrameSentAtMs >= CAPTURE_INTERVAL_MS) {
                val latest = latestScreenJpeg
                if (latest != null && mediaProjection != null) {
                    lastFrameSentAtMs = now
                    ZoyaForegroundService.activeService?.sendVisionFrame(latest)
                    _framesSentFlow.value += 1L
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ZoyaAccessibilityService.instance?.captureScreenJpeg { jpeg ->
                        if (jpeg != null) {
                            latestScreenJpeg = jpeg
                            lastFrameSentAtMs = System.currentTimeMillis()
                            ZoyaForegroundService.activeService?.sendVisionFrame(jpeg)
                            _framesSentFlow.value += 1L
                        }
                    }
                }
            }
            if (_isSharingFlow.value) {
                mainHandler.postDelayed(this, CAPTURE_INTERVAL_MS)
            }
        }
    }

    fun requestStartScreenShare(context: Context): String {
        if (_isSharingFlow.value) {
            return "Screen share is already active. I can see your mobile screen right now."
        }
        return try {
            val intent = Intent(context, ScreenSharePermissionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.startActivity(intent)
            "Requested screen share permission. Tell the user to tap 'Start now' or 'Start' on the screen share permission popup so you can see their entire screen."
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch ScreenSharePermissionActivity", e)
            "Could not open screen share permission popup: ${e.message}"
        }
    }

    internal fun onPermissionResult(context: Context, resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            Toast.makeText(context, "Screen Share permission cancel kora hoyeche", Toast.LENGTH_SHORT).show()
            ZoyaForegroundService.activeService?.sendTextMessage(
                "[System Notification]: User cancelled the screen share permission dialog."
            )
            return
        }

        try {
            // Ensure foreground service is running and promoted to include MEDIA_PROJECTION type
            val service = ZoyaForegroundService.activeService
            service?.promoteToMediaProjectionForeground()

            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            stopScreenShare(notifyAi = false)

            val projection = mpm.getMediaProjection(resultCode, data)
            if (projection == null) {
                startAccessibilityScreenShareFallback(context)
                return
            }

            mediaProjection = projection
            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    mainHandler.post {
                        if (_isSharingFlow.value) {
                            stopScreenShare(notifyAi = false)
                        }
                    }
                }
            }, mainHandler)

            val metrics = context.resources.displayMetrics
            val maxDim = 640
            val scale = minOf(
                1f,
                maxDim.toFloat() / maxOf(metrics.widthPixels, metrics.heightPixels).toFloat()
            )
            val width = ((metrics.widthPixels * scale).toInt() / 2 * 2).coerceAtLeast(320)
            val height = ((metrics.heightPixels * scale).toInt() / 2 * 2).coerceAtLeast(320)
            val density = metrics.densityDpi

            val thread = HandlerThread("ZoyaScreenCaptureThread").also { it.start() }
            val handler = Handler(thread.looper)
            captureThread = thread
            captureHandler = handler

            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader = reader

            reader.setOnImageAvailableListener({ imgReader ->
                val image = try {
                    imgReader.acquireLatestImage()
                } catch (_: Exception) {
                    null
                } ?: return@setOnImageAvailableListener

                try {
                    val now = System.currentTimeMillis()
                    if (now - lastFrameSentAtMs >= CAPTURE_INTERVAL_MS) {
                        val planes = image.planes
                        val buffer = planes[0].buffer
                        val pixelStride = planes[0].pixelStride
                        val rowStride = planes[0].rowStride
                        val rowPadding = rowStride - pixelStride * width

                        val paddedWidth = width + rowPadding / pixelStride
                        val rawBitmap = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
                        rawBitmap.copyPixelsFromBuffer(buffer)

                        val cleanBitmap = if (paddedWidth != width) {
                            Bitmap.createBitmap(rawBitmap, 0, 0, width, height).also {
                                rawBitmap.recycle()
                            }
                        } else {
                            rawBitmap
                        }

                        val baos = ByteArrayOutputStream()
                        cleanBitmap.compress(Bitmap.CompressFormat.JPEG, 68, baos)
                        cleanBitmap.recycle()
                        val jpegBytes = baos.toByteArray()

                        latestScreenJpeg = jpegBytes
                        lastFrameSentAtMs = now
                        ZoyaForegroundService.activeService?.sendVisionFrame(jpegBytes)
                        _framesSentFlow.value += 1L
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error encoding screen frame: ${e.message}")
                } finally {
                    try {
                        image.close()
                    } catch (_: Exception) {}
                }
            }, handler)

            virtualDisplay = projection.createVirtualDisplay(
                "ZoyaLiveScreenShare",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )

            _isSharingFlow.value = true
            _framesSentFlow.value = 0L
            mainHandler.removeCallbacks(fallbackRunnable)
            mainHandler.postDelayed(fallbackRunnable, CAPTURE_INTERVAL_MS)

            Toast.makeText(context, "Zoya Live Screen Share ON", Toast.LENGTH_SHORT).show()

            val screenText = ZoyaAccessibilityService.extractVisibleScreenText()
            val extraContext = if (screenText.isNotBlank()) " Current visible screen text: $screenText" else ""
            ZoyaForegroundService.activeService?.sendTextMessage(
                "[System Notification]: Live Screen Share is now ACTIVE! You can now see the user's entire mobile screen in real time.$extraContext Briefly confirm to the user that you can now see their screen."
            )
        } catch (e: Exception) {
            Log.w(TAG, "MediaProjection setup failed, falling back to Accessibility screen share: ${e.message}")
            startAccessibilityScreenShareFallback(context)
        }
    }

    private fun startAccessibilityScreenShareFallback(context: Context) {
        _isSharingFlow.value = true
        _framesSentFlow.value = 0L
        mainHandler.removeCallbacks(fallbackRunnable)
        mainHandler.post(fallbackRunnable)
        Toast.makeText(context, "Zoya Live Screen Share ON", Toast.LENGTH_SHORT).show()
        val screenText = ZoyaAccessibilityService.extractVisibleScreenText()
        val extraContext = if (screenText.isNotBlank()) " Current visible screen text: $screenText" else ""
        ZoyaForegroundService.activeService?.sendTextMessage(
            "[System Notification]: Live Screen Share is now ACTIVE! You can now see the user's mobile screen.$extraContext Briefly confirm to the user that you can now see their screen."
        )
    }

    fun stopScreenShare(notifyAi: Boolean = true): String {
        val wasSharing = _isSharingFlow.value
        _isSharingFlow.value = false
        mainHandler.removeCallbacks(fallbackRunnable)

        try {
            virtualDisplay?.release()
        } catch (_: Exception) {}
        virtualDisplay = null

        try {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        } catch (_: Exception) {}
        imageReader = null

        try {
            mediaProjection?.stop()
        } catch (_: Exception) {}
        mediaProjection = null

        try {
            captureThread?.quitSafely()
        } catch (_: Exception) {}
        captureThread = null
        captureHandler = null
        latestScreenJpeg = null

        if (wasSharing && notifyAi) {
            ZoyaForegroundService.activeService?.sendTextMessage(
                "[System Notification]: Live Screen Share has been turned OFF."
            )
        }
        return if (wasSharing) {
            "Live Screen Share turned off."
        } else {
            "Live Screen Share was already off."
        }
    }
}

class ScreenSharePermissionActivity : Activity() {

    companion object {
        private const val REQ_CODE_SCREEN_CAPTURE = 7401
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CODE_SCREEN_CAPTURE)
        } catch (e: Exception) {
            Toast.makeText(this, "Screen Share start kora jayni: ${e.message}", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CODE_SCREEN_CAPTURE) {
            ZoyaScreenShareManager.onPermissionResult(applicationContext, resultCode, data)
        }
        finish()
    }
}
