package com.example.features

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.example.ZoyaForegroundService
import com.example.accessibility.ZoyaAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

data class TouchGuardCapture(
    val filePath: String,
    val timestampLabel: String,
    val reason: String
)

object ZoyaTouchGuardManager {
    private const val TAG = "ZoyaTouchGuard"
    private const val PREFS_NAME = "ZoyaPrefs"
    const val KEY_TOUCH_GUARD_MASTER_ENABLED = "zoya_touch_guard_master_enabled"
    const val KEY_TOUCH_GUARD_ARMED = "zoya_touch_guard_armed"
    const val KEY_TOUCH_GUARD_AUTO_DISARM_UNLOCK = "zoya_touch_guard_auto_disarm_unlock"

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _isMasterEnabledFlow = MutableStateFlow(false)
    val isMasterEnabledFlow: StateFlow<Boolean> = _isMasterEnabledFlow.asStateFlow()

    private val _isArmedFlow = MutableStateFlow(false)
    val isArmedFlow: StateFlow<Boolean> = _isArmedFlow.asStateFlow()

    private val _lastAlertFlow = MutableStateFlow<String?>(null)
    val lastAlertFlow: StateFlow<String?> = _lastAlertFlow.asStateFlow()

    private val _capturesFlow = MutableStateFlow<List<TouchGuardCapture>>(emptyList())
    val capturesFlow: StateFlow<List<TouchGuardCapture>> = _capturesFlow.asStateFlow()

    private var systemReceiver: BroadcastReceiver? = null
    private var accelListener: SensorEventListener? = null
    private var baselineAccelMag = 0f
    private var armedGraceUntilMs = 0L
    private var lastTriggerAtMs = 0L
    private var warningTts: TextToSpeech? = null
    private val isCapturingPhoto = AtomicBoolean(false)

    fun syncPreferences(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _isMasterEnabledFlow.value = prefs.getBoolean(KEY_TOUCH_GUARD_MASTER_ENABLED, false)
        _isArmedFlow.value = prefs.getBoolean(KEY_TOUCH_GUARD_ARMED, false)
        refreshCapturedPhotos(context)
    }

    fun isMasterEnabled(context: Context): Boolean {
        val enabled = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_TOUCH_GUARD_MASTER_ENABLED, false)
        _isMasterEnabledFlow.value = enabled
        return enabled
    }

    fun setMasterEnabled(context: Context, enabled: Boolean): String {
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_TOUCH_GUARD_MASTER_ENABLED, enabled)
            .apply()
        _isMasterEnabledFlow.value = enabled
        return setTouchGuardArmed(appCtx, enabled, fromVoice = false)
    }

    fun isAutoDisarmOnUnlock(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_TOUCH_GUARD_AUTO_DISARM_UNLOCK, true)
    }

    fun setAutoDisarmOnUnlock(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_TOUCH_GUARD_AUTO_DISARM_UNLOCK, enabled)
            .apply()
    }

    fun setTouchGuardArmed(context: Context, armed: Boolean, fromVoice: Boolean = true): String {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        if (!armed) {
            prefs.edit().putBoolean(KEY_TOUCH_GUARD_ARMED, false).apply()
            _isArmedFlow.value = false
            unregisterMotionSensor(appCtx)
            ZoyaExtraPowerFeatures.stopFindMyPhoneSiren(appCtx)
            if (ZoyaCyberPowerManager.isAntiTheftArmedFlow.value) {
                ZoyaCyberPowerManager.setAntiTheftGuard(appCtx, false)
            }
            return "Touch Guard DISARMED! Siren aur monitoring band kar diya gaya hai."
        }

        if (fromVoice && !prefs.getBoolean(KEY_TOUCH_GUARD_MASTER_ENABLED, false)) {
            return "Touch Guard abhi Settings me off hai. Pehle Touch Guard screen par ek baar 'Touch Guard chalu karo' on koro, uske baad voice se on/band kar sakoge."
        }

        registerSystemReceiver(appCtx)
        prefs.edit()
            .putBoolean(KEY_TOUCH_GUARD_MASTER_ENABLED, true)
            .putBoolean(KEY_TOUCH_GUARD_ARMED, true)
            .apply()
        _isMasterEnabledFlow.value = true
        _isArmedFlow.value = true
        armedGraceUntilMs = System.currentTimeMillis() + 3000L
        registerMotionSensor(appCtx)

        return "Touch Guard ARMED! (3-second grace period). Ab jo bhi screen jagaye, phone uthaye ya charger nikale — front camera photo, voice warning aur siren chalega."
    }

    fun registerSystemReceiver(context: Context) {
        if (systemReceiver != null) return
        val appCtx = context.applicationContext
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val safeCtx = ctx?.applicationContext ?: appCtx
                when (intent?.action) {
                    Intent.ACTION_SCREEN_ON -> {
                        if (_isArmedFlow.value && System.currentTimeMillis() >= armedGraceUntilMs) {
                            triggerTouchGuardAlert(safeCtx, "Screen wake detected")
                        }
                    }
                    Intent.ACTION_POWER_DISCONNECTED -> {
                        if (_isArmedFlow.value && System.currentTimeMillis() >= armedGraceUntilMs) {
                            triggerTouchGuardAlert(safeCtx, "Charger unplugged")
                        }
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        if (_isArmedFlow.value && isAutoDisarmOnUnlock(safeCtx)) {
                            setTouchGuardArmed(safeCtx, false, fromVoice = false)
                            mainHandler.post {
                                Toast.makeText(
                                    safeCtx,
                                    "Phone unlocked — Touch Guard disarmed ✓",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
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
            syncPreferences(appCtx)
            if (_isArmedFlow.value) {
                registerMotionSensor(appCtx)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register TouchGuard receiver: ${e.message}")
        }
    }

    fun unregisterSystemReceiver(context: Context) {
        val appCtx = context.applicationContext
        systemReceiver?.let {
            runCatching { appCtx.unregisterReceiver(it) }
            systemReceiver = null
        }
        unregisterMotionSensor(appCtx)
        runCatching { warningTts?.shutdown() }
        warningTts = null
    }

    private fun registerMotionSensor(context: Context) {
        if (accelListener != null) return
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        baselineAccelMag = 0f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null || !_isArmedFlow.value) return
                val now = System.currentTimeMillis()
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val mag = sqrt(x * x + y * y + z * z)
                if (now < armedGraceUntilMs) {
                    baselineAccelMag = mag
                    return
                }
                if (baselineAccelMag == 0f) baselineAccelMag = mag
                val delta = abs(mag - baselineAccelMag)
                if (delta > 3.6f) {
                    triggerTouchGuardAlert(context, "Phone picked up / moved")
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        accelListener = listener
        sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
    }

    private fun unregisterMotionSensor(context: Context) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        accelListener?.let { sm.unregisterListener(it) }
        accelListener = null
    }

    fun triggerTouchGuardAlert(context: Context, reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastTriggerAtMs < 6000L) return
        lastTriggerAtMs = now

        val appCtx = context.applicationContext
        val assistantName = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("assistant_name", "Zoya")
            ?.trim()
            ?.ifEmpty { "Zoya" } ?: "Zoya"

        val stamp = SimpleDateFormat("dd MMM, hh:mm:ss a", Locale.US).format(Date(now))
        _lastAlertFlow.value = "$reason • $stamp"
        Log.w(TAG, "Touch Guard TRIGGERED: $reason")

        // 1. Capture front camera photo silently
        captureSilentFrontCameraPhoto(appCtx, reason)

        // 2. Start loud siren + flashlight strobe
        ZoyaExtraPowerFeatures.startFindMyPhoneSiren(appCtx)

        // 3. Spoken warning aloud to owner & intruder
        val activeService = ZoyaForegroundService.activeService
        if (activeService != null && !ZoyaForegroundService.isPausedFlow.value) {
            activeService.sendTextMessage(
                "[System Notification]: TOUCH GUARD ALERT ($reason)! Speak loudly right now: 'Warning! Kisi ne tumhara phone chhua! Phone pakadne wale, turant phone neeche rakh do!'"
            )
        } else {
            speakTouchGuardWarningViaTts(appCtx, assistantName)
        }
    }

    private fun speakTouchGuardWarningViaTts(context: Context, assistantName: String) {
        mainHandler.post {
            try {
                warningTts?.shutdown()
            } catch (_: Exception) {}
            var engine: TextToSpeech? = null
            engine = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    engine?.language = Locale("hi", "IN")
                    engine?.setPitch(1.04f)
                    engine?.setSpeechRate(1.08f)
                    engine?.speak(
                        "Warning! $assistantName Touch Guard alert! Kisi ne tumhara phone chhua hai. Phone pakadne wale, turant phone rakh do!",
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "touch_guard_${System.currentTimeMillis()}"
                    )
                }
            }
            warningTts = engine
        }
    }

    @SuppressLint("MissingPermission")
    private fun captureSilentFrontCameraPhoto(context: Context, reason: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Cannot capture Touch Guard photo: CAMERA permission missing.")
            return
        }
        if (!isCapturingPhoto.compareAndSet(false, true)) return

        val cameraThread = HandlerThread("ZoyaTouchGuardCam").apply { start() }
        val camHandler = Handler(cameraThread.looper)

        try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            val frontCameraId = manager?.cameraIdList?.firstOrNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
            } ?: manager?.cameraIdList?.firstOrNull()

            if (manager == null || frontCameraId == null) {
                isCapturingPhoto.set(false)
                cameraThread.quitSafely()
                return
            }

            val sensorOrientation = manager.getCameraCharacteristics(frontCameraId)
                .get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270

            val reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2)
            var openedDevice: CameraDevice? = null

            fun cleanup() {
                runCatching { openedDevice?.close() }
                runCatching { reader.close() }
                runCatching { cameraThread.quitSafely() }
                isCapturingPhoto.set(false)
            }

            reader.setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull()
                if (image != null) {
                    try {
                        val buffer = image.planes[0].buffer
                        val rawBytes = ByteArray(buffer.remaining())
                        buffer.get(rawBytes)
                        saveTouchGuardJpeg(context, rawBytes, sensorOrientation, reason)
                    } catch (e: Exception) {
                        Log.w(TAG, "Error saving Touch Guard image: ${e.message}")
                    } finally {
                        image.close()
                        cleanup()
                    }
                }
            }, camHandler)

            // Safety timeout in case camera stalls on an OEM device
            camHandler.postDelayed({ cleanup() }, 5000L)

            manager.openCamera(frontCameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    openedDevice = camera
                    try {
                        @Suppress("DEPRECATION")
                        camera.createCaptureSession(
                            listOf(reader.surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    try {
                                        val captureReq = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                            addTarget(reader.surface)
                                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                            set(CaptureRequest.JPEG_ORIENTATION, sensorOrientation)
                                        }
                                        session.capture(captureReq.build(), null, camHandler)
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Touch Guard capture error: ${e.message}")
                                        cleanup()
                                    }
                                }

                                override fun onConfigureFailed(session: CameraCaptureSession) {
                                    cleanup()
                                }
                            },
                            camHandler
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "Touch Guard session error: ${e.message}")
                        cleanup()
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    cleanup()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    Log.w(TAG, "Touch Guard camera open error=$error")
                    cleanup()
                }
            }, camHandler)
        } catch (e: Exception) {
            Log.w(TAG, "Touch Guard camera capture exception: ${e.message}")
            isCapturingPhoto.set(false)
            cameraThread.quitSafely()
        }
    }

    private fun saveTouchGuardJpeg(
        context: Context,
        rawBytes: ByteArray,
        rotationDeg: Int,
        reason: String
    ) {
        val dir = File(context.filesDir, "touch_guard_captures").apply { mkdirs() }
        val fileName = "touch_${System.currentTimeMillis()}.jpg"
        val outFile = File(dir, fileName)

        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
        if (decoded != null) {
            val rotated = if (rotationDeg != 0) {
                val matrix = Matrix().apply { postRotate(rotationDeg.toFloat()) }
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            } else {
                decoded
            }
            FileOutputStream(outFile).use { fos ->
                rotated.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()
        } else {
            outFile.writeBytes(rawBytes)
        }

        // Store reason metadata sidecar
        File(dir, "$fileName.meta").writeText(reason)

        // Retain latest 15 photos
        val jpgs = dir.listFiles { f -> f.extension.equals("jpg", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        if (jpgs.size > 15) {
            jpgs.drop(15).forEach { old ->
                runCatching {
                    File(dir, "${old.name}.meta").delete()
                    old.delete()
                }
            }
        }
        refreshCapturedPhotos(context)
    }

    fun refreshCapturedPhotos(context: Context) {
        val dir = File(context.filesDir, "touch_guard_captures")
        if (!dir.exists()) {
            _capturesFlow.value = emptyList()
            return
        }
        val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
        val items = dir.listFiles { f -> f.extension.equals("jpg", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { f ->
                val reasonFile = File(dir, "${f.name}.meta")
                val reason = if (reasonFile.exists()) reasonFile.readText().trim() else "Touch detected"
                TouchGuardCapture(
                    filePath = f.absolutePath,
                    timestampLabel = fmt.format(Date(f.lastModified())),
                    reason = reason
                )
            }
            .orEmpty()
        _capturesFlow.value = items
    }

    fun clearCapturedPhotos(context: Context) {
        val dir = File(context.filesDir, "touch_guard_captures")
        if (dir.exists()) {
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }
        _capturesFlow.value = emptyList()
        _lastAlertFlow.value = null
    }
}

object ZoyaReelsAutoScrollManager {
    private const val PREFS_NAME = "ZoyaPrefs"
    const val KEY_REELS_AUTO_SCROLL_ENABLED = "zoya_reels_auto_scroll_enabled"
    const val KEY_REELS_SCROLL_INTERVAL_SEC = "zoya_reels_scroll_interval_sec"

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _isRunningFlow = MutableStateFlow(false)
    val isRunningFlow: StateFlow<Boolean> = _isRunningFlow.asStateFlow()

    private val _intervalSecFlow = MutableStateFlow(12)
    val intervalSecFlow: StateFlow<Int> = _intervalSecFlow.asStateFlow()

    private val scrollRunnable = object : Runnable {
        override fun run() {
            if (!_isRunningFlow.value) return
            if (ZoyaAccessibilityService.instance != null) {
                ZoyaAccessibilityService.performScrollGesture("down")
            }
            val delayMs = (_intervalSecFlow.value.coerceIn(4, 45)) * 1000L
            if (_isRunningFlow.value) {
                mainHandler.postDelayed(this, delayMs)
            }
        }
    }

    fun syncPreferences(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _intervalSecFlow.value = prefs.getInt(KEY_REELS_SCROLL_INTERVAL_SEC, 12).coerceIn(4, 45)
        _isRunningFlow.value = prefs.getBoolean(KEY_REELS_AUTO_SCROLL_ENABLED, false) &&
            ZoyaAccessibilityService.instance != null
    }

    fun getIntervalSeconds(context: Context): Int {
        val sec = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_REELS_SCROLL_INTERVAL_SEC, 12)
            .coerceIn(4, 45)
        _intervalSecFlow.value = sec
        return sec
    }

    fun setIntervalSeconds(context: Context, seconds: Int) {
        val clamped = seconds.coerceIn(4, 45)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_REELS_SCROLL_INTERVAL_SEC, clamped)
            .apply()
        _intervalSecFlow.value = clamped
        if (_isRunningFlow.value) {
            mainHandler.removeCallbacks(scrollRunnable)
            mainHandler.postDelayed(scrollRunnable, clamped * 1000L)
        }
    }

    fun setAutoScrollEnabled(context: Context, enabled: Boolean): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_REELS_AUTO_SCROLL_ENABLED, enabled).apply()
        val interval = getIntervalSeconds(context)

        if (!enabled) {
            stopAutoScrollLoop()
            return "Reels Auto-Scroll turned OFF."
        }

        if (ZoyaAccessibilityService.instance == null) {
            _isRunningFlow.value = false
            return "Zoya Automation Accessibility Service is off. Please enable it in Settings > Accessibility to use Reels Auto-Scroll."
        }

        _isRunningFlow.value = true
        mainHandler.removeCallbacks(scrollRunnable)
        mainHandler.postDelayed(scrollRunnable, interval * 1000L)
        return "Reels Auto-Scroll ON! Automatically swiping to the next reel every $interval seconds."
    }

    fun stopAutoScrollLoop() {
        _isRunningFlow.value = false
        mainHandler.removeCallbacks(scrollRunnable)
    }
}
