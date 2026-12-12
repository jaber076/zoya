package com.example.overlay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import java.util.Locale
import com.example.ZoyaForegroundService
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class ChargingAnimationState(
    val batteryPercent: Int,
    val isFull: Boolean,
    val isFastCharging: Boolean,
    val temperatureC: Double,
    val zoyaLine: String,
    val isPreview: Boolean = false
)

object ZoyaChargingAnimationManager {
    private const val TAG = "ZoyaChargingAnim"
    private const val PREFS_NAME = "ZoyaPrefs"
    private const val KEY_CHARGING_ANIM_ENABLED = "zoya_charging_anim_enabled"
    private const val AUTO_DISMISS_MS = 6800L
    private const val TRIGGER_COOLDOWN_MS = 5500L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _chargingStateFlow = MutableStateFlow<ChargingAnimationState?>(null)
    val chargingStateFlow: StateFlow<ChargingAnimationState?> = _chargingStateFlow.asStateFlow()

    private var windowManager: WindowManager? = null
    private var overlayView: ZoyaChargingOverlayView? = null
    private var foregroundReceiver: BroadcastReceiver? = null

    @Volatile
    private var lastPlugTriggerMs = 0L

    @Volatile
    private var lastFullTriggerMs = 0L

    private val autoDismissRunnable = Runnable {
        dismiss()
    }

    fun isEnabled(context: Context): Boolean = true

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CHARGING_ANIM_ENABLED, true)
            .apply()
    }

    /**
     * Registers a lightweight foreground power receiver in MainActivity so plugging in the charger
     * inside the app triggers the charging animation & voice reaction even if the background
     * foreground service has not started yet.
     */
    fun registerForegroundMonitor(context: Context) {
        if (foregroundReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_POWER_CONNECTED -> onPowerConnected(ctx)
                    Intent.ACTION_POWER_DISCONNECTED -> dismiss()
                }
            }
        }
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            context.registerReceiver(receiver, filter)
            foregroundReceiver = receiver
        } catch (e: Exception) {
            Log.w(TAG, "Foreground charging monitor failed: ${e.message}")
        }
    }

    fun unregisterForegroundMonitor(context: Context) {
        val receiver = foregroundReceiver ?: return
        foregroundReceiver = null
        try {
            context.unregisterReceiver(receiver)
        } catch (_: Exception) {}
    }

    fun onPowerConnected(context: Context) {
        if (!isEnabled(context)) return
        val now = System.currentTimeMillis()
        if (now - lastPlugTriggerMs < TRIGGER_COOLDOWN_MS) return
        lastPlugTriggerMs = now
        val info = readBatterySnapshot(context)
        val isFull = info.percent >= 100
        triggerChargingExperience(
            context = context,
            isFull = isFull,
            isPreview = false,
            snapshot = info
        )
    }

    fun onBatteryFull(context: Context) {
        if (!isEnabled(context)) return
        val now = System.currentTimeMillis()
        if (now - lastFullTriggerMs < 15 * 60_000L) return
        lastFullTriggerMs = now
        val info = readBatterySnapshot(context)
        triggerChargingExperience(
            context = context,
            isFull = true,
            isPreview = false,
            snapshot = info
        )
    }

    fun showPreview(context: Context) {
        val info = readBatterySnapshot(context)
        triggerChargingExperience(
            context = context,
            isFull = info.percent >= 100,
            isPreview = true,
            snapshot = info
        )
    }

    private data class BatterySnapshot(
        val percent: Int,
        val isFastCharging: Boolean,
        val tempC: Double
    )

    private fun readBatterySnapshot(context: Context): BatterySnapshot {
        return runCatching {
            val intent = context.applicationContext.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 78) ?: 78
            val scale = (intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
            val pct = ((level * 100f) / scale).toInt().coerceIn(1, 100)
            val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
                ?: BatteryManager.BATTERY_PLUGGED_AC
            val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 335) ?: 335
            BatterySnapshot(
                percent = pct,
                isFastCharging = plugged == BatteryManager.BATTERY_PLUGGED_AC ||
                    plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS,
                tempC = tempTenths / 10.0
            )
        }.getOrElse {
            BatterySnapshot(percent = 78, isFastCharging = true, tempC = 33.5)
        }
    }

    private fun triggerChargingExperience(
        context: Context,
        isFull: Boolean,
        isPreview: Boolean,
        snapshot: BatterySnapshot
    ) {
        val appCtx = context.applicationContext
        val zoyaLine = if (isFull) {
            "Battery 100% full hoye geche! Charger khule felo ✨"
        } else {
            "Thank you! Ebar ektu energy pacchi ⚡"
        }

        val state = ChargingAnimationState(
            batteryPercent = snapshot.percent,
            isFull = isFull,
            isFastCharging = snapshot.isFastCharging,
            temperatureC = snapshot.tempC,
            zoyaLine = zoyaLine,
            isPreview = isPreview
        )

        mainHandler.removeCallbacks(autoDismissRunnable)

        val showSystemOverlay = !ZoyaOverlayManager.isAppInForeground &&
            Settings.canDrawOverlays(appCtx)

        if (showSystemOverlay) {
            _chargingStateFlow.value = null
            showNativeSystemOverlay(appCtx, state)
        } else {
            hideNativeSystemOverlay()
            _chargingStateFlow.value = state
        }

        mainHandler.postDelayed(autoDismissRunnable, AUTO_DISMISS_MS)
        playVoiceReaction(appCtx, state)
    }

    private fun playVoiceReaction(appCtx: Context, state: ChargingAnimationState) {
        val service = ZoyaForegroundService.activeService
        val liveAwakeAndListening = !state.isPreview &&
            service != null &&
            !ZoyaForegroundService.isPausedFlow.value &&
            ZoyaForegroundService.currentState == ZoyaState.LISTENING

        if (liveAwakeAndListening && service != null) {
            val prompt = if (state.isFull) {
                "[System Notification]: Battery reached 100% Full Charge! Tell the user sweetly in 1 short sentence to unplug the charger."
            } else {
                "[System Notification]: Charger was just plugged in (Battery ${state.batteryPercent}%). React happily and cutely in 1 short sentence like 'Thank you, ebar ektu energy pacchi!'."
            }
            service.sendTextMessage(prompt)
            return
        }

        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val preferredVoice = prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede"

        val banglish = if (state.isFull) {
            "Battery eksho percent full hoye geche! Ebar charger-ta khule felo."
        } else {
            "Thank you! Ebar ektu energy pacchi. Phone charge hocche, ekhon battery ${state.batteryPercent} percent."
        }
        val bengali = if (state.isFull) {
            "ব্যাটারি একশো পার্সেন্ট ফুল হয়ে গেছে! এবার চার্জারটা খুলে ফেলো।"
        } else {
            "থ্যাংক ইউ! এবার একটু এনার্জি পাচ্ছি। ফোন চার্জ হচ্ছে, এখন ব্যাটারি ${state.batteryPercent} পার্সেন্ট।"
        }
        val english = if (state.isFull) {
            "Battery is 100 percent full! You can unplug the charger now."
        } else {
            "Thank you! Getting some energy now. Charging at ${state.batteryPercent} percent."
        }

        val cacheKey = if (state.isFull) {
            "${preferredVoice}_charging_full_v1"
        } else {
            "${preferredVoice}_charging_plugged_${state.batteryPercent / 10}_v1"
        }

        VoicePreviewPlayer.speakGuideText(
            context = appCtx,
            cacheKey = cacheKey,
            spokenText = banglish,
            voiceName = preferredVoice,
            bengaliText = bengali,
            englishText = english,
            onStarted = {},
            onFinished = {}
        )
    }

    fun dismiss() {
        mainHandler.removeCallbacks(autoDismissRunnable)
        _chargingStateFlow.value = null
        hideNativeSystemOverlay()
    }

    private fun showNativeSystemOverlay(ctx: Context, state: ChargingAnimationState) {
        mainHandler.post {
            hideNativeSystemOverlayImmediate()
            if (!Settings.canDrawOverlays(ctx)) return@post
            try {
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                windowManager = wm

                val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.CENTER
                }

                val view = ZoyaChargingOverlayView(
                    context = ctx,
                    state = state,
                    onDismissRequested = { dismiss() }
                )
                wm.addView(view, params)
                overlayView = view
            } catch (e: Exception) {
                Log.w(TAG, "Unable to attach native charging overlay: ${e.message}")
            }
        }
    }

    private fun hideNativeSystemOverlay() {
        mainHandler.post { hideNativeSystemOverlayImmediate() }
    }

    private fun hideNativeSystemOverlayImmediate() {
        val wm = windowManager ?: return
        overlayView?.let { view ->
            runCatching { wm.removeViewImmediate(view) }
                .onFailure { runCatching { wm.removeView(view) } }
        }
        overlayView = null
    }
}

/**
 * Hardware-accelerated 90fps Cyber-Reactor Gaming HyperCharge HUD displayed system-wide
 * when a charger is connected while the user is outside Zoya.
 */
private class ZoyaChargingOverlayView(
    context: Context,
    private val state: ChargingAnimationState,
    private val onDismissRequested: () -> Unit
) : View(context), Choreographer.FrameCallback {

    private val choreographer = Choreographer.getInstance()
    private val density = resources.displayMetrics.density

    private var isRunning = false
    private var lastFrameNanos = 0L
    private var elapsedSec = 0f

    private val accentPrimary = if (state.isFull) Color.rgb(52, 211, 153) else Color.rgb(59, 158, 255)
    private val accentSecondary = if (state.isFull) Color.rgb(45, 212, 191) else Color.rgb(52, 211, 153)
    private val accentHighlight = if (state.isFull) Color.rgb(246, 210, 139) else Color.rgb(124, 212, 255)

    private val backdropPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.argb(12, Color.red(accentHighlight), Color.green(accentHighlight), Color.blue(accentHighlight))
    }
    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.SQUARE
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scannerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ringBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f * density
        color = Color.argb(28, 255, 255, 255)
    }
    private val sweepGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 20f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(60, Color.red(accentSecondary), Color.green(accentSecondary), Color.blue(accentSecondary))
    }
    private val progressArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 9.5f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val boltHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(46, Color.red(accentSecondary), Color.green(accentSecondary), Color.blue(accentSecondary))
    }
    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = accentHighlight
    }
    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentHighlight
        textSize = 10.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.16f
    }
    private val percentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(246, 249, 255)
        textSize = 46f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentSecondary
        textSize = 11.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.15f
    }
    private val chipBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(215, 19, 27, 54)
    }
    private val chipBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val chipLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(150, 164, 200)
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.12f
    }
    private val chipValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val hudPlateBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(225, 27, 38, 74)
    }
    private val hudPlateBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.3f * density
    }
    private val hudStatusLeftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(150, 164, 200)
        textSize = 10f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
        letterSpacing = 0.12f
    }
    private val hudStatusRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentHighlight
        textSize = 10f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
        letterSpacing = 0.12f
    }
    private val quoteTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(246, 249, 255)
        textSize = 14f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(175, 150, 164, 200)
        textSize = 10.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.14f
    }

    private val arcRect = RectF()
    private val orbitRect = RectF()
    private val boltPath = Path()
    private val chamferPath = Path()
    private val chipPath = Path()

    private var cachedCx = 0f
    private var cachedCy = 0f
    private var cachedRingR = 0f
    private var quoteLayout: StaticLayout? = null
    private var lastPlateWidthPx = 0

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        elapsedSec = 0f
        lastFrameNanos = 0L
        if (!isRunning) {
            isRunning = true
            choreographer.postFrameCallback(this)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        isRunning = false
        choreographer.removeFrameCallback(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedCx = w * 0.5f
        cachedCy = h * 0.41f
        cachedRingR = min(w, h) * 0.255f

        glowPaint.shader = RadialGradient(
            cachedCx,
            cachedCy,
            cachedRingR * 1.9f,
            intArrayOf(
                Color.argb(110, Color.red(accentSecondary), Color.green(accentSecondary), Color.blue(accentSecondary)),
                Color.argb(46, Color.red(accentPrimary), Color.green(accentPrimary), Color.blue(accentPrimary)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.54f, 1f),
            Shader.TileMode.CLAMP
        )
        scannerPaint.shader = SweepGradient(
            cachedCx,
            cachedCy,
            intArrayOf(
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                Color.argb(38, Color.red(accentSecondary), Color.green(accentSecondary), Color.blue(accentSecondary)),
                Color.argb(74, Color.red(accentHighlight), Color.green(accentHighlight), Color.blue(accentHighlight))
            ),
            floatArrayOf(0f, 0.72f, 0.94f, 1f)
        )
        progressArcPaint.shader = SweepGradient(
            cachedCx,
            cachedCy,
            intArrayOf(accentPrimary, accentSecondary, accentHighlight, accentPrimary),
            floatArrayOf(0f, 0.38f, 0.78f, 1f)
        )

        val maxW = min((w * 0.88f).toInt(), (368f * density).toInt())
        val textW = (maxW - (36f * density).toInt()).coerceAtLeast(120)
        if (textW != lastPlateWidthPx || quoteLayout == null) {
            lastPlateWidthPx = textW
            quoteLayout = StaticLayout.Builder
                .obtain(state.zoyaLine, 0, state.zoyaLine.length, quoteTextPaint, textW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(2f * density, 1.0f)
                .setMaxLines(3)
                .build()
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!isRunning) return
        if (lastFrameNanos != 0L) {
            val dt = ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            elapsedSec += dt
            invalidate()
        }
        lastFrameNanos = frameTimeNanos
        choreographer.postFrameCallback(this)
    }

    private fun buildChamferRect(path: Path, left: Float, top: Float, right: Float, bottom: Float, cut: Float) {
        path.reset()
        path.moveTo(left + cut, top)
        path.lineTo(right, top)
        path.lineTo(right, bottom - cut)
        path.lineTo(right - cut, bottom)
        path.lineTo(left, bottom)
        path.lineTo(left, top + cut)
        path.close()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = cachedCx
        val cy = cachedCy
        val ringR = cachedRingR
        if (ringR <= 0f) return

        val enterT = (elapsedSec / 0.32f).coerceIn(0f, 1f)
        val exitT = if (elapsedSec > 6.1f) ((6.8f - elapsedSec) / 0.7f).coerceIn(0f, 1f) else 1f
        val masterAlpha = enterT * exitT
        val easeOut = 1f - (1f - enterT) * (1f - enterT)
        val scale = 0.92f + 0.08f * easeOut

        // 1. Deep cyber obsidian scrim + subtle tactical grid
        backdropPaint.color = Color.argb((240 * masterAlpha).toInt(), 5, 8, 20)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backdropPaint)

        val step = 34f * density
        gridPaint.alpha = (14 * masterAlpha).toInt()
        var gx = step
        while (gx < width) {
            canvas.drawLine(gx, 0f, gx, height.toFloat(), gridPaint)
            gx += step
        }
        var gy = step
        while (gy < height) {
            canvas.drawLine(0f, gy, width.toFloat(), gy, gridPaint)
            gy += step
        }

        // Corner HUD reticles
        val m = 20f * density
        val bLen = 24f * density
        bracketPaint.color = Color.argb((130 * masterAlpha).toInt(), Color.red(accentSecondary), Color.green(accentSecondary), Color.blue(accentSecondary))
        canvas.drawLine(m, m, m + bLen, m, bracketPaint)
        canvas.drawLine(m, m, m, m + bLen, bracketPaint)
        canvas.drawLine(width - m, m, width - m - bLen, m, bracketPaint)
        canvas.drawLine(width - m, m, width - m, m + bLen, bracketPaint)
        canvas.drawLine(m, height - m, m + bLen, height - m, bracketPaint)
        canvas.drawLine(m, height - m, m, height - m - bLen, bracketPaint)
        canvas.drawLine(width - m, height - m, width - m - bLen, height - m, bracketPaint)
        canvas.drawLine(width - m, height - m, width - m, height - m - bLen, bracketPaint)

        canvas.save()
        canvas.scale(scale, scale, cx, cy)

        // Top Gaming Header
        headerPaint.alpha = (230 * masterAlpha).toInt()
        val headerStr = if (state.isFull) "ZOYA HYPERCORE // MAX OUTPUT" else "ZOYA HYPERCORE // TURBO LINK"
        canvas.drawText(headerStr, cx, cy - ringR * 1.48f, headerPaint)

        // 2. Pulsing reactor bloom halo
        val pulse = 1f + 0.06f * sin(elapsedSec * 4.4f)
        glowPaint.alpha = (255 * masterAlpha).toInt()
        canvas.drawCircle(cx, cy, ringR * 1.65f * pulse, glowPaint)

        // 3. Rotating radar sweep wedge inside core
        canvas.save()
        canvas.rotate((elapsedSec * 128f) % 360f, cx, cy)
        scannerPaint.alpha = (255 * masterAlpha).toInt()
        canvas.drawCircle(cx, cy, ringR * 0.88f, scannerPaint)
        canvas.restore()

        val progressT = (elapsedSec / 0.90f).coerceIn(0f, 1f)
        val easedProgress = 1f - (1f - progressT) * (1f - progressT) * (1f - progressT)
        val animPct = state.batteryPercent * easedProgress
        val sweepDeg = (animPct / 100f) * 360f

        // 4. 40 Precision laser tachometer ticks
        val totalTicks = 40
        val litTicks = ((animPct / 100f) * totalTicks).toInt()
        val tickInnerR = ringR * 1.15f
        for (t in 0 until totalTicks) {
            val deg = -90f + (t * (360f / totalTicks))
            val rad = deg * (PI / 180.0).toFloat()
            val isMajor = t % 5 == 0
            val tickLen = (if (isMajor) 9f else 5f) * density
            val rOut = tickInnerR + tickLen
            val x1 = cx + cos(rad) * tickInnerR
            val y1 = cy + sin(rad) * tickInnerR
            val x2 = cx + cos(rad) * rOut
            val y2 = cy + sin(rad) * rOut
            if (t <= litTicks) {
                val c = if (state.isFull && isMajor) accentHighlight else accentSecondary
                tickPaint.color = Color.argb((235 * masterAlpha).toInt(), Color.red(c), Color.green(c), Color.blue(c))
            } else {
                tickPaint.color = Color.argb((36 * masterAlpha).toInt(), 246, 249, 255)
            }
            tickPaint.strokeWidth = (if (isMajor) 2.2f else 1.4f) * density
            canvas.drawLine(x1, y1, x2, y2, tickPaint)
        }

        // 5. Outer 4-segment rotating armor shroud arcs
        val spinAngle = (elapsedSec * 85f) % 360f
        val armorR = ringR * 1.32f
        orbitRect.set(cx - armorR, cy - armorR, cx + armorR, cy + armorR)
        orbitPaint.strokeCap = Paint.Cap.BUTT
        orbitPaint.strokeWidth = 2.4f * density
        for (seg in 0 until 4) {
            val a = if (seg % 2 == 0) 158 else 78
            orbitPaint.color = Color.argb((a * masterAlpha).toInt(), Color.red(accentHighlight), Color.green(accentHighlight), Color.blue(accentHighlight))
            canvas.drawArc(orbitRect, spinAngle + seg * 90f, 46f, false, orbitPaint)
        }

        // 6. Inner 3-segment counter-rotating gyro ring
        val innerR = ringR * 0.80f
        orbitRect.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)
        orbitPaint.strokeCap = Paint.Cap.ROUND
        orbitPaint.strokeWidth = 1.8f * density
        orbitPaint.color = Color.argb((118 * masterAlpha).toInt(), Color.red(accentPrimary), Color.green(accentPrimary), Color.blue(accentPrimary))
        for (seg in 0 until 3) {
            canvas.drawArc(orbitRect, -spinAngle * 1.45f + seg * 120f, 68f, false, orbitPaint)
        }

        // 7. Spiraling warp particles + streak trails
        for (i in 0 until 20) {
            val p = (elapsedSec * 0.72f + i / 20f) % 1f
            val spiralAngle = (i * 0.92f) + (spinAngle * 0.02f) + (p * 0.45f)
            val distHead = ringR * (1.52f - p * 0.56f)
            val distTail = distHead + (10f * density * (1f - p * 0.4f))
            val pAlpha = (sin(p * PI.toFloat()) * 220f * masterAlpha).toInt().coerceIn(0, 255)
            val col = when {
                i % 5 == 0 -> accentHighlight
                i % 2 == 0 -> accentSecondary
                else -> accentPrimary
            }
            particlePaint.color = Color.argb(pAlpha, Color.red(col), Color.green(col), Color.blue(col))
            val hx = cx + cos(spiralAngle) * distHead
            val hy = cy + sin(spiralAngle) * distHead
            val tx = cx + cos(spiralAngle - 0.05f) * distTail
            val ty = cy + sin(spiralAngle - 0.05f) * distTail
            canvas.drawLine(tx, ty, hx, hy, particlePaint)
            canvas.drawCircle(hx, hy, (2.0f + (1f - p) * 1.5f) * density, particlePaint)
        }

        // 8. Main progress track + soft glow + sweep arc + tip plasma orb
        arcRect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)
        ringBgPaint.alpha = (28 * masterAlpha).toInt()
        canvas.drawCircle(cx, cy, ringR, ringBgPaint)

        sweepGlowPaint.alpha = (64 * masterAlpha).toInt()
        canvas.drawArc(arcRect, -90f, sweepDeg, false, sweepGlowPaint)

        progressArcPaint.alpha = (255 * masterAlpha).toInt()
        canvas.drawArc(arcRect, -90f, sweepDeg, false, progressArcPaint)

        val tipRad = ((-90f + sweepDeg) * (PI / 180.0)).toFloat()
        val tipX = cx + cos(tipRad) * ringR
        val tipY = cy + sin(tipRad) * ringR
        tipPaint.color = Color.argb((115 * masterAlpha).toInt(), Color.red(accentHighlight), Color.green(accentHighlight), Color.blue(accentHighlight))
        canvas.drawCircle(tipX, tipY, 9.5f * density, tipPaint)
        tipPaint.color = Color.argb((255 * masterAlpha).toInt(), 246, 249, 255)
        canvas.drawCircle(tipX, tipY, 4.2f * density, tipPaint)

        // 9. Central Bolt + Halo + Percentage + Mode Badge
        val by = cy - 42f * density
        boltHaloPaint.alpha = (46 * masterAlpha).toInt()
        canvas.drawCircle(cx, by, 17f * density * pulse, boltHaloPaint)

        val boltSize = 14f * density * pulse
        boltPath.reset()
        boltPath.moveTo(cx + 2f * density, by - boltSize)
        boltPath.lineTo(cx - boltSize * 0.58f, by + 2f * density)
        boltPath.lineTo(cx - 1f * density, by + 2f * density)
        boltPath.lineTo(cx - 3.5f * density, by + boltSize)
        boltPath.lineTo(cx + boltSize * 0.62f, by - 3f * density)
        boltPath.lineTo(cx + 1f * density, by - 3f * density)
        boltPath.close()
        boltPaint.alpha = (255 * masterAlpha).toInt()
        canvas.drawPath(boltPath, boltPaint)

        percentPaint.alpha = (255 * masterAlpha).toInt()
        canvas.drawText("${state.batteryPercent}%", cx, cy + 19f * density, percentPaint)

        val badgeLabel = when {
            state.isFull -> "OVERDRIVE 100%"
            state.isFastCharging -> "HYPER CHARGE"
            else -> "ACTIVE CHARGE"
        }
        badgePaint.alpha = (240 * masterAlpha).toInt()
        canvas.drawText(badgeLabel, cx, cy + 44f * density, badgePaint)

        // 10. Gaming Telemetry Micro-Strip (TEMP | POWER | CORE)
        val panelWidth = min(width * 0.88f, 368f * density)
        val panelLeft = cx - panelWidth * 0.5f
        val chipGap = 8f * density
        val chipW = (panelWidth - chipGap * 2f) / 3f
        val chipH = 44f * density
        val chipTop = cy + ringR + 36f * density
        val chipCut = 8f * density

        val labels = arrayOf("TEMP", "POWER", "CORE")
        val values = arrayOf(
            String.format(Locale.US, "%.1f°C", state.temperatureC),
            when {
                state.isFull -> "MAXED"
                state.isFastCharging -> "TURBO"
                else -> "STEADY"
            },
            if (state.isFull) "READY" else "BOOST"
        )
        val accents = intArrayOf(accentHighlight, accentSecondary, accentPrimary)

        chipBgPaint.alpha = (218 * masterAlpha).toInt()
        chipLabelPaint.alpha = (230 * masterAlpha).toInt()
        for (idx in 0 until 3) {
            val cLeft = panelLeft + idx * (chipW + chipGap)
            buildChamferRect(chipPath, cLeft, chipTop, cLeft + chipW, chipTop + chipH, chipCut)
            canvas.drawPath(chipPath, chipBgPaint)
            val cAccent = accents[idx]
            chipBorderPaint.color = Color.argb((95 * masterAlpha).toInt(), Color.red(cAccent), Color.green(cAccent), Color.blue(cAccent))
            canvas.drawPath(chipPath, chipBorderPaint)

            val cCenterX = cLeft + chipW * 0.5f
            canvas.drawText(labels[idx], cCenterX, chipTop + 17f * density, chipLabelPaint)
            chipValuePaint.color = Color.argb((255 * masterAlpha).toInt(), Color.red(cAccent), Color.green(cAccent), Color.blue(cAccent))
            canvas.drawText(values[idx], cCenterX, chipTop + 34f * density, chipValuePaint)
        }

        // 11. Chamfered Cyber-Gaming Zoya Dialogue Plate
        val layout = quoteLayout
        val quoteH = (layout?.height ?: (22f * density).toInt()).toFloat()
        val plateTop = chipTop + chipH + 14f * density
        val plateH = 38f * density + quoteH + 16f * density
        buildChamferRect(chipPath, panelLeft, plateTop, panelLeft + panelWidth, plateTop + plateH, 14f * density)

        hudPlateBgPaint.alpha = (228 * masterAlpha).toInt()
        canvas.drawPath(chipPath, hudPlateBgPaint)
        hudPlateBorderPaint.shader = LinearGradient(
            panelLeft,
            plateTop,
            panelLeft + panelWidth,
            plateTop,
            intArrayOf(accentPrimary, accentSecondary, accentHighlight),
            null,
            Shader.TileMode.CLAMP
        )
        hudPlateBorderPaint.alpha = (215 * masterAlpha).toInt()
        canvas.drawPath(chipPath, hudPlateBorderPaint)

        hudStatusLeftPaint.alpha = (230 * masterAlpha).toInt()
        hudStatusRightPaint.alpha = (240 * masterAlpha).toInt()
        canvas.drawText("ZOYA // LIVE STATUS", panelLeft + 18f * density, plateTop + 22f * density, hudStatusLeftPaint)
        canvas.drawText(if (state.isFull) "FULL" else "CHARGING", panelLeft + panelWidth - 18f * density, plateTop + 22f * density, hudStatusRightPaint)

        if (layout != null) {
            canvas.save()
            quoteTextPaint.alpha = (250 * masterAlpha).toInt()
            canvas.translate(panelLeft + 18f * density, plateTop + 34f * density)
            layout.draw(canvas)
            canvas.restore()
        }

        hintPaint.alpha = (180 * masterAlpha).toInt()
        val hintLabel = if (state.isPreview) "PREVIEW MODE • TAP ANYWHERE TO CLOSE" else "TAP ANYWHERE TO DISMISS"
        canvas.drawText(hintLabel, cx, plateTop + plateH + 26f * density, hintPaint)

        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            onDismissRequested()
            return true
        }
        return true
    }
}
