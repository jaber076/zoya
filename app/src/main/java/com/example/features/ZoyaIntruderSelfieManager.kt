package com.example.features

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ZoyaForegroundService
import com.example.notifications.ZoyaNotificationHelper
import com.example.security.ZoyaDeviceAdminReceiver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class IntruderSelfieCapture(
    val id: String,
    val filePath: String,
    val timestampMs: Long,
    val timestampLabel: String,
    val reason: String,
    val attemptNumber: Int,
    val hasPhoto: Boolean
)

object ZoyaIntruderSelfieManager {
    private const val TAG = "ZoyaIntruderSelfie"
    private const val PREFS_NAME = "ZoyaPrefs"
    private const val VAULT_DIR_NAME = "intruder_vault"
    private const val MAX_VAULT_CAPTURES = 40
    private const val INTRUDER_NOTIF_ID = 4107

    const val KEY_INTRUDER_SELFIE_ENABLED = "zoya_intruder_selfie_enabled"
    const val KEY_INTRUDER_ATTEMPT_THRESHOLD = "zoya_intruder_attempt_threshold"
    const val KEY_INTRUDER_CAPTURE_SCREEN_WAKE = "zoya_intruder_capture_screen_wake"
    const val KEY_INTRUDER_UNLOCK_NOTIFY = "zoya_intruder_unlock_notify"
    const val KEY_INTRUDER_UNLOCK_VOICE_WARN = "zoya_intruder_unlock_voice_warn"
    const val KEY_INTRUDER_UNSEEN_COUNT = "zoya_intruder_unseen_count"
    const val KEY_INTRUDER_PENDING_ALERT_COUNT = "zoya_intruder_pending_alert_count"

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _isEnabledFlow = MutableStateFlow(false)
    val isEnabledFlow: StateFlow<Boolean> = _isEnabledFlow.asStateFlow()

    private val _attemptThresholdFlow = MutableStateFlow(1)
    val attemptThresholdFlow: StateFlow<Int> = _attemptThresholdFlow.asStateFlow()

    private val _captureOnScreenWakeFlow = MutableStateFlow(false)
    val captureOnScreenWakeFlow: StateFlow<Boolean> = _captureOnScreenWakeFlow.asStateFlow()

    private val _unlockNotifyEnabledFlow = MutableStateFlow(true)
    val unlockNotifyEnabledFlow: StateFlow<Boolean> = _unlockNotifyEnabledFlow.asStateFlow()

    private val _unlockVoiceWarnEnabledFlow = MutableStateFlow(true)
    val unlockVoiceWarnEnabledFlow: StateFlow<Boolean> = _unlockVoiceWarnEnabledFlow.asStateFlow()

    private val _capturesFlow = MutableStateFlow<List<IntruderSelfieCapture>>(emptyList())
    val capturesFlow: StateFlow<List<IntruderSelfieCapture>> = _capturesFlow.asStateFlow()

    private val _unseenAlertCountFlow = MutableStateFlow(0)
    val unseenAlertCountFlow: StateFlow<Int> = _unseenAlertCountFlow.asStateFlow()

    private val _lastEventStatusFlow = MutableStateFlow<String?>(null)
    val lastEventStatusFlow: StateFlow<String?> = _lastEventStatusFlow.asStateFlow()

    private var systemReceiver: BroadcastReceiver? = null
    private var alertTts: TextToSpeech? = null
    private val isCapturingPhoto = AtomicBoolean(false)

    @Volatile
    private var failedAttemptsInSession: Int = 0

    @Volatile
    private var lastFailedSignalAtMs: Long = 0L

    @Volatile
    private var lastCaptureAttemptAtMs: Long = 0L

    @Volatile
    private var lastScreenWakeCaptureAtMs: Long = 0L

    @Volatile
    private var lastUnlockHandledAtMs: Long = 0L

    fun syncPreferences(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _isEnabledFlow.value = prefs.getBoolean(KEY_INTRUDER_SELFIE_ENABLED, false)
        _attemptThresholdFlow.value = prefs.getInt(KEY_INTRUDER_ATTEMPT_THRESHOLD, 1).coerceIn(1, 3)
        _captureOnScreenWakeFlow.value = prefs.getBoolean(KEY_INTRUDER_CAPTURE_SCREEN_WAKE, false)
        _unlockNotifyEnabledFlow.value = prefs.getBoolean(KEY_INTRUDER_UNLOCK_NOTIFY, true)
        _unlockVoiceWarnEnabledFlow.value = prefs.getBoolean(KEY_INTRUDER_UNLOCK_VOICE_WARN, true)
        _unseenAlertCountFlow.value = prefs.getInt(KEY_INTRUDER_UNSEEN_COUNT, 0).coerceAtLeast(0)
        refreshCaptures(context)
    }

    fun isEnabled(context: Context): Boolean {
        val enabled = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_INTRUDER_SELFIE_ENABLED, false)
        _isEnabledFlow.value = enabled
        return enabled
    }

    fun setEnabled(context: Context, enabled: Boolean): String {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_INTRUDER_SELFIE_ENABLED, enabled)
            .apply()
        _isEnabledFlow.value = enabled
        if (enabled) {
            registerSystemReceiver(appCtx)
        }
        val adminActive = ZoyaDeviceAdminReceiver.isDeviceAdminActive(appCtx)
        val hasCamera = ContextCompat.checkSelfPermission(
            appCtx,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        return when {
            !enabled -> "Intruder Selfie Guard OFF."
            !hasCamera -> "Intruder Selfie ON, kintu silent selfie nite Camera permission allow koro."
            !adminActive -> "Intruder Selfie ON! Wrong PIN/Password dhorar jonno Device Admin activate koro."
            else -> "Intruder Selfie Guard ACTIVE! Keu bhul password dile chupchap front camera chobi vault-e save hobe."
        }
    }

    fun setAttemptThreshold(context: Context, threshold: Int) {
        val clamped = threshold.coerceIn(1, 3)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_INTRUDER_ATTEMPT_THRESHOLD, clamped)
            .apply()
        _attemptThresholdFlow.value = clamped
    }

    fun setCaptureOnScreenWake(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_INTRUDER_CAPTURE_SCREEN_WAKE, enabled)
            .apply()
        _captureOnScreenWakeFlow.value = enabled
    }

    fun setUnlockNotifyEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_INTRUDER_UNLOCK_NOTIFY, enabled)
            .apply()
        _unlockNotifyEnabledFlow.value = enabled
    }

    fun setUnlockVoiceWarnEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_INTRUDER_UNLOCK_VOICE_WARN, enabled)
            .apply()
        _unlockVoiceWarnEnabledFlow.value = enabled
    }

    fun registerSystemReceiver(context: Context) {
        val appCtx = context.applicationContext
        syncPreferences(appCtx)
        if (systemReceiver != null) return

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val safeCtx = ctx?.applicationContext ?: appCtx
                when (intent?.action) {
                    Intent.ACTION_USER_PRESENT -> onDeviceUnlocked(safeCtx)
                    Intent.ACTION_SCREEN_ON -> onScreenWakeDetected(safeCtx)
                }
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appCtx.registerReceiver(receiver, filter)
            }
            systemReceiver = receiver
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register IntruderSelfie receiver: ${e.message}")
        }
    }

    fun unregisterSystemReceiver(context: Context) {
        val appCtx = context.applicationContext
        systemReceiver?.let {
            runCatching { appCtx.unregisterReceiver(it) }
            systemReceiver = null
        }
        runCatching { alertTts?.shutdown() }
        alertTts = null
    }

    fun onPasswordFailedAttempt(context: Context, sourceLabel: String = "Wrong PIN / Password") {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) return

        val now = System.currentTimeMillis()
        // Deduplicate dual callbacks (UserHandle + legacy overload) or Accessibility backup within 350ms
        if (now - lastFailedSignalAtMs < 350L) return
        lastFailedSignalAtMs = now

        failedAttemptsInSession++
        val attempt = failedAttemptsInSession
        val threshold = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_INTRUDER_ATTEMPT_THRESHOLD, 1)
            .coerceIn(1, 3)

        val reason = "$sourceLabel (Attempt #$attempt)"
        val stamp = SimpleDateFormat("dd MMM, hh:mm:ss a", Locale.US).format(Date(now))
        _lastEventStatusFlow.value = "$reason • $stamp"
        Log.w(TAG, "Intruder signal detected: $reason (threshold=$threshold)")

        if (attempt < threshold) {
            return
        }
        if (now - lastCaptureAttemptAtMs < 2500L) {
            return
        }
        lastCaptureAttemptAtMs = now

        incrementPendingAndUnseen(appCtx)
        captureSilentFrontIntruderSelfie(
            context = appCtx,
            reason = reason,
            attemptNumber = attempt,
            showToast = false
        )
    }

    fun onLockscreenFailedHintDetected(context: Context, matchedText: String) {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) return

        val now = System.currentTimeMillis()
        // If Device Admin just handled this attempt within 4 seconds, skip duplicate Accessibility trigger
        if (now - lastFailedSignalAtMs < 4000L) return

        val label = when {
            matchedText.contains("fingerprint", ignoreCase = true) -> "Failed Fingerprint"
            matchedText.contains("face", ignoreCase = true) -> "Failed Face Unlock"
            matchedText.contains("pattern", ignoreCase = true) -> "Wrong Lock Pattern"
            else -> "Wrong Lockscreen Attempt"
        }
        onPasswordFailedAttempt(appCtx, label)
    }

    private fun onScreenWakeDetected(context: Context) {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) return
        val captureWake = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_INTRUDER_CAPTURE_SCREEN_WAKE, false)
        if (!captureWake) return

        val km = appCtx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return
        if (!km.isKeyguardLocked) return

        val now = System.currentTimeMillis()
        if (now - lastScreenWakeCaptureAtMs < 12_000L) return
        lastScreenWakeCaptureAtMs = now

        incrementPendingAndUnseen(appCtx)
        val stamp = SimpleDateFormat("dd MMM, hh:mm:ss a", Locale.US).format(Date(now))
        _lastEventStatusFlow.value = "Locked Screen Wake Peek • $stamp"
        captureSilentFrontIntruderSelfie(
            context = appCtx,
            reason = "Locked Screen Wake Peek",
            attemptNumber = maxOf(1, failedAttemptsInSession),
            showToast = false
        )
    }

    fun onDeviceUnlocked(context: Context) {
        val appCtx = context.applicationContext
        failedAttemptsInSession = 0

        val now = System.currentTimeMillis()
        if (now - lastUnlockHandledAtMs < 2500L) return
        lastUnlockHandledAtMs = now

        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pendingCount = prefs.getInt(KEY_INTRUDER_PENDING_ALERT_COUNT, 0)
        if (pendingCount <= 0) return

        prefs.edit().putInt(KEY_INTRUDER_PENDING_ALERT_COUNT, 0).apply()

        val notifyEnabled = prefs.getBoolean(KEY_INTRUDER_UNLOCK_NOTIFY, true)
        val voiceWarnEnabled = prefs.getBoolean(KEY_INTRUDER_UNLOCK_VOICE_WARN, true)

        if (notifyEnabled) {
            postUnlockIntruderNotification(appCtx, pendingCount)
        }
        if (voiceWarnEnabled) {
            speakUnlockIntruderAlert(appCtx, pendingCount)
        }
    }

    fun triggerManualTestCapture(context: Context): String {
        val appCtx = context.applicationContext
        if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return "Camera permission missing! Age Camera permission allow koro."
        }
        val stamp = SimpleDateFormat("dd MMM, hh:mm:ss a", Locale.US).format(Date())
        _lastEventStatusFlow.value = "Manual Intruder Camera Test • $stamp"
        captureSilentFrontIntruderSelfie(
            context = appCtx,
            reason = "Manual Vault Test Capture",
            attemptNumber = 1,
            showToast = true
        )
        return "Front camera theke test intruder selfie tola hocche..."
    }

    fun markVaultSeen(context: Context) {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_INTRUDER_UNSEEN_COUNT, 0)
            .putInt(KEY_INTRUDER_PENDING_ALERT_COUNT, 0)
            .apply()
        _unseenAlertCountFlow.value = 0
        runCatching {
            val nm = appCtx.getSystemService(NotificationManager::class.java)
            nm?.cancel(INTRUDER_NOTIF_ID)
        }
    }

    fun deleteCapture(context: Context, capture: IntruderSelfieCapture) {
        val appCtx = context.applicationContext
        val dir = File(appCtx.filesDir, VAULT_DIR_NAME)
        runCatching {
            if (capture.filePath.isNotBlank()) {
                File(capture.filePath).delete()
            }
            File(dir, "${capture.id}.meta").delete()
            File(dir, "${capture.id}.log").delete()
        }
        refreshCaptures(appCtx)
    }

    fun clearAllCaptures(context: Context) {
        val appCtx = context.applicationContext
        val dir = File(appCtx.filesDir, VAULT_DIR_NAME)
        if (dir.exists()) {
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }
        _capturesFlow.value = emptyList()
        _lastEventStatusFlow.value = null
        markVaultSeen(appCtx)
    }

    fun saveCaptureToGallery(context: Context, capture: IntruderSelfieCapture): Uri? {
        if (!capture.hasPhoto || capture.filePath.isBlank()) return null
        val file = File(capture.filePath)
        if (!file.exists()) return null

        return try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(capture.timestampMs))
            val fileName = "Zoya_Intruder_$stamp.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Zoya/Intruder")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input ->
                    input.copyTo(out)
                }
                out.flush()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
            }
            uri
        } catch (e: Exception) {
            Log.e(TAG, "Failed exporting intruder selfie to gallery", e)
            null
        }
    }

    fun getVoiceSummaryReport(context: Context): String {
        refreshCaptures(context)
        val enabled = isEnabled(context)
        val adminActive = ZoyaDeviceAdminReceiver.isDeviceAdminActive(context)
        val captures = _capturesFlow.value
        val unseen = _unseenAlertCountFlow.value
        return buildString {
            append("Intruder Selfie Guard is currently ${if (enabled) "ACTIVE" else "OFF"}. ")
            append("Device Admin Login Monitor is ${if (adminActive) "ENABLED" else "NOT ENABLED"}. ")
            if (captures.isEmpty()) {
                append("Intruder Vault is empty—no unauthorized unlock attempts recorded.")
            } else {
                val latest = captures.first()
                append("Total saved intruder records: ${captures.size} ($unseen unseen). ")
                append("Latest event: ${latest.reason} on ${latest.timestampLabel}.")
            }
        }
    }

    fun refreshCaptures(context: Context) {
        val dir = File(context.filesDir, VAULT_DIR_NAME)
        if (!dir.exists()) {
            _capturesFlow.value = emptyList()
            return
        }
        val fmt = SimpleDateFormat("dd MMM, hh:mm:ss a", Locale.US)
        val metaFiles = dir.listFiles { f -> f.extension.equals("meta", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

        val items = metaFiles.mapNotNull { meta ->
            val id = meta.nameWithoutExtension
            val jpgFile = File(dir, "$id.jpg")
            val rawMeta = runCatching { meta.readText() }.getOrDefault("")
            val parts = rawMeta.split("|")
            val reason = parts.getOrNull(0)?.trim().orEmpty().ifEmpty { "Unauthorized Attempt" }
            val attempt = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 1
            val ts = parts.getOrNull(2)?.trim()?.toLongOrNull() ?: meta.lastModified()
            val hasPhoto = jpgFile.exists() && jpgFile.length() > 0L

            IntruderSelfieCapture(
                id = id,
                filePath = if (hasPhoto) jpgFile.absolutePath else "",
                timestampMs = ts,
                timestampLabel = fmt.format(Date(ts)),
                reason = reason,
                attemptNumber = attempt,
                hasPhoto = hasPhoto
            )
        }
        _capturesFlow.value = items
    }

    private fun incrementPendingAndUnseen(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val unseen = prefs.getInt(KEY_INTRUDER_UNSEEN_COUNT, 0) + 1
        val pending = prefs.getInt(KEY_INTRUDER_PENDING_ALERT_COUNT, 0) + 1
        prefs.edit()
            .putInt(KEY_INTRUDER_UNSEEN_COUNT, unseen)
            .putInt(KEY_INTRUDER_PENDING_ALERT_COUNT, pending)
            .apply()
        _unseenAlertCountFlow.value = unseen
    }

    @SuppressLint("MissingPermission")
    private fun captureSilentFrontIntruderSelfie(
        context: Context,
        reason: String,
        attemptNumber: Int,
        showToast: Boolean
    ) {
        val appCtx = context.applicationContext
        if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            recordIncidentWithoutPhoto(appCtx, "$reason (Camera permission missing)", attemptNumber)
            return
        }
        if (!isCapturingPhoto.compareAndSet(false, true)) return

        val cameraThread = HandlerThread("ZoyaIntruderCam").apply { start() }
        val camHandler = Handler(cameraThread.looper)

        try {
            val manager = appCtx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            val frontCameraId = manager?.cameraIdList?.firstOrNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
            } ?: manager?.cameraIdList?.firstOrNull()

            if (manager == null || frontCameraId == null) {
                isCapturingPhoto.set(false)
                cameraThread.quitSafely()
                recordIncidentWithoutPhoto(appCtx, "$reason (Front camera unavailable)", attemptNumber)
                return
            }

            val sensorOrientation = manager.getCameraCharacteristics(frontCameraId)
                .get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270

            val reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 3)
            var openedDevice: CameraDevice? = null
            val savedDone = AtomicBoolean(false)

            fun cleanup() {
                runCatching { openedDevice?.close() }
                runCatching { reader.close() }
                runCatching { cameraThread.quitSafely() }
                isCapturingPhoto.set(false)
            }

            reader.setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    if (savedDone.compareAndSet(false, true)) {
                        val buffer = image.planes[0].buffer
                        val rawBytes = ByteArray(buffer.remaining())
                        buffer.get(rawBytes)
                        saveIntruderJpeg(appCtx, rawBytes, sensorOrientation, reason, attemptNumber)
                        if (showToast) {
                            mainHandler.post {
                                Toast.makeText(
                                    appCtx,
                                    "Intruder Selfie captured & saved to Vault 📸",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error saving intruder selfie: ${e.message}")
                } finally {
                    image.close()
                    cleanup()
                }
            }, camHandler)

            camHandler.postDelayed({
                if (!savedDone.get()) {
                    Log.w(TAG, "Intruder camera timeout — saving incident record")
                    recordIncidentWithoutPhoto(appCtx, "$reason (Camera busy / timeout)", attemptNumber)
                }
                cleanup()
            }, 4500L)

            manager.openCamera(frontCameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    openedDevice = camera
                    try {
                        @Suppress("DEPRECATION")
                        camera.createCaptureSession(
                            listOf(reader.surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    // Brief AE warmup delay so lockscreen photo is properly exposed instead of dark
                                    camHandler.postDelayed({
                                        if (savedDone.get()) return@postDelayed
                                        try {
                                            val captureReq = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                                addTarget(reader.surface)
                                                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                                                set(CaptureRequest.JPEG_ORIENTATION, sensorOrientation)
                                            }
                                            session.capture(captureReq.build(), null, camHandler)
                                        } catch (e: Exception) {
                                            Log.w(TAG, "Intruder capture error: ${e.message}")
                                            if (savedDone.compareAndSet(false, true)) {
                                                recordIncidentWithoutPhoto(appCtx, "$reason (Capture blocked by OS)", attemptNumber)
                                            }
                                            cleanup()
                                        }
                                    }, 220L)
                                }

                                override fun onConfigureFailed(session: CameraCaptureSession) {
                                    if (savedDone.compareAndSet(false, true)) {
                                        recordIncidentWithoutPhoto(appCtx, "$reason (Camera configure failed)", attemptNumber)
                                    }
                                    cleanup()
                                }
                            },
                            camHandler
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "Intruder camera session error: ${e.message}")
                        if (savedDone.compareAndSet(false, true)) {
                            recordIncidentWithoutPhoto(appCtx, "$reason (Camera session error)", attemptNumber)
                        }
                        cleanup()
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    cleanup()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    Log.w(TAG, "Intruder camera open error=$error")
                    if (savedDone.compareAndSet(false, true)) {
                        recordIncidentWithoutPhoto(appCtx, "$reason (Camera blocked: code $error)", attemptNumber)
                    }
                    cleanup()
                }
            }, camHandler)
        } catch (e: Exception) {
            Log.w(TAG, "Intruder camera exception: ${e.message}")
            isCapturingPhoto.set(false)
            cameraThread.quitSafely()
            recordIncidentWithoutPhoto(appCtx, "$reason (Background camera restricted)", attemptNumber)
        }
    }

    private fun saveIntruderJpeg(
        context: Context,
        rawBytes: ByteArray,
        rotationDeg: Int,
        reason: String,
        attemptNumber: Int
    ) {
        val now = System.currentTimeMillis()
        val id = "intruder_$now"
        val dir = File(context.filesDir, VAULT_DIR_NAME).apply { mkdirs() }
        val outFile = File(dir, "$id.jpg")

        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
        if (decoded != null) {
            val rotated = if (rotationDeg != 0) {
                val matrix = Matrix().apply { postRotate(rotationDeg.toFloat()) }
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            } else {
                decoded
            }
            FileOutputStream(outFile).use { fos ->
                rotated.compress(Bitmap.CompressFormat.JPEG, 86, fos)
            }
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()
        } else {
            outFile.writeBytes(rawBytes)
        }

        File(dir, "$id.meta").writeText("$reason|$attemptNumber|$now")
        pruneOldCaptures(dir)
        refreshCaptures(context)
    }

    private fun recordIncidentWithoutPhoto(
        context: Context,
        reason: String,
        attemptNumber: Int
    ) {
        val now = System.currentTimeMillis()
        val id = "intruder_$now"
        val dir = File(context.filesDir, VAULT_DIR_NAME).apply { mkdirs() }
        File(dir, "$id.meta").writeText("$reason|$attemptNumber|$now")
        pruneOldCaptures(dir)
        refreshCaptures(context)
    }

    private fun pruneOldCaptures(dir: File) {
        val metas = dir.listFiles { f -> f.extension.equals("meta", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        if (metas.size > MAX_VAULT_CAPTURES) {
            metas.drop(MAX_VAULT_CAPTURES).forEach { oldMeta ->
                runCatching {
                    val id = oldMeta.nameWithoutExtension
                    File(dir, "$id.jpg").delete()
                    oldMeta.delete()
                }
            }
        }
    }

    private fun postUnlockIntruderNotification(context: Context, attemptCount: Int) {
        if (!ZoyaNotificationHelper.canPostSystemNotifications(context)) return
        ZoyaNotificationHelper.ensureSecurityChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(ZoyaNotificationHelper.EXTRA_OPEN_INTRUDER_VAULT, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            4108,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyText = if (attemptCount == 1) {
            "Keu tomar phone-e bhul password diyechilo! Intruder Vault-e tar selfie save ache."
        } else {
            "Keu $attemptCount bar bhul password diye unlock korar chesta korechilo! Vault-e chobi dekho."
        }

        val notification = NotificationCompat.Builder(context, ZoyaNotificationHelper.SECURITY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_mic)
            .setContentTitle("Intruder Alert! Selfie Saved")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.notify(INTRUDER_NOTIF_ID, notification)
        }
    }

    private fun speakUnlockIntruderAlert(context: Context, attemptCount: Int) {
        val activeService = ZoyaForegroundService.activeService
        if (activeService != null && !ZoyaForegroundService.isPausedFlow.value) {
            activeService.sendTextMessage(
                "[System Notification]: INTRUDER SELFIE ALERT! Tell the user right now in natural Bangla/Banglish: 'Boss! Tumi na thakay keu $attemptCount bar bhul password diye phone kholar chesta korechilo. Ami Intruder Vault-e tar selfie tule rekhechi, dekhe nao!'"
            )
            return
        }

        mainHandler.post {
            runCatching { alertTts?.shutdown() }
            var engine: TextToSpeech? = null
            engine = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    engine?.language = Locale("bn", "BD")
                    engine?.setPitch(1.03f)
                    engine?.setSpeechRate(1.04f)
                    val msg = if (attemptCount == 1) {
                        "Boss! Keu tomar phone-e bhul password diyechilo. Intruder Vault-e chobi save ache."
                    } else {
                        "Boss! Keu $attemptCount bar bhul password diyechilo. Intruder Vault-e chobi save ache."
                    }
                    engine?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "intruder_unlock_${System.currentTimeMillis()}")
                }
            }
            alertTts = engine
        }
    }
}
