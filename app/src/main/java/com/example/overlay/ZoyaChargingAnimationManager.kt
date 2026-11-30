package com.example.overlay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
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
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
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

    fun isEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CHARGING_ANIM_ENABLED, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CHARGING_ANIM_ENABLED, enabled)
            .apply()
        if (!enabled) {
            dismiss()
        }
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
 * Hardware-accelerated 90fps Quantum Energy Reactor Charging Overlay displayed system-wide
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

    private val accentPrimary = if (state.isFull) Color.rgb(52, 211, 153) else Color.rgb(56, 189, 248)
    private val accentSecondary = if (state.isFull) Color.rgb(16, 185, 129) else Color.rgb(52, 211, 153)
    private val accentGlow = Color.rgb(34, 211, 238)

    private val backdropPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f * density
        color = Color.argb(38, 255, 255, 255)
    }
    private val progressArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = accentSecondary
    }
    private val percentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 48f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentSecondary
        textSize = 13f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.14f
    }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(195, 16, 22, 38)
    }
    private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = Color.argb(110, 52, 211, 153)
    }
    private val quotePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(241, 245, 249)
        textSize = 15f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(135, 203, 213, 225)
        textSize = 12f * density
        textAlign = Paint.Align.CENTER
    }

    private val arcRect = RectF()
    private val orbitRect = RectF()
    private val pillRect = RectF()
    private val boltPath = Path()

    private var cachedCx = 0f
    private var cachedCy = 0f
    private var cachedRingR = 0f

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
        cachedCy = h * 0.45f
        cachedRingR = min(w, h) * 0.27f

        glowPaint.shader = RadialGradient(
            cachedCx,
            cachedCy,
            cachedRingR * 1.9f,
            intArrayOf(
                Color.argb(115, Color.red(accentSecondary), Color.green(accentSecondary), Color.blue(accentSecondary)),
                Color.argb(45, Color.red(accentPrimary), Color.green(accentPrimary), Color.blue(accentPrimary)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        progressArcPaint.shader = SweepGradient(
            cachedCx,
            cachedCy,
            intArrayOf(accentPrimary, accentSecondary, accentGlow, accentPrimary),
            floatArrayOf(0f, 0.4f, 0.78f, 1f)
        )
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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = cachedCx
        val cy = cachedCy
        val ringR = cachedRingR
        if (ringR <= 0f) return

        // Smooth fade-in (0.35s) and gentle fade-out at end (after 6.1s)
        val enterAlpha = (elapsedSec / 0.35f).coerceIn(0f, 1f)
        val exitAlpha = if (elapsedSec > 6.1f) ((6.8f - elapsedSec) / 0.7f).coerceIn(0f, 1f) else 1f
        val masterAlpha = enterAlpha * exitAlpha
        val scale = 0.90f + 0.10f * enterAlpha

        // 1. Deep obsidian translucent scrim
        backdropPaint.color = Color.argb((226 * masterAlpha).toInt(), 5, 9, 20)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backdropPaint)

        canvas.save()
        canvas.scale(scale, scale, cx, cy)

        // 2. Pulsing volumetric energy aura
        val pulse = 1f + 0.06f * sin(elapsedSec * 4.2f)
        glowPaint.alpha = (255 * masterAlpha).toInt()
        canvas.drawCircle(cx, cy, ringR * 1.75f * pulse, glowPaint)

        // 3. Inward-flowing luminous charging particles
        for (i in 0 until 18) {
            val phase = (elapsedSec * 0.75f + i / 18f) % 1f
            val angle = (i * 0.85f) + elapsedSec * 0.55f
            val dist = ringR * (1.72f - phase * 0.70f)
            val px = cx + cos(angle) * dist
            val py = cy + sin(angle) * dist
            val pAlpha = (sin(phase * PI.toFloat()) * 210f * masterAlpha).toInt().coerceIn(0, 255)
            particlePaint.color = if (i % 2 == 0) {
                Color.argb(pAlpha, 52, 211, 153)
            } else {
                Color.argb(pAlpha, 56, 189, 248)
            }
            canvas.drawCircle(px, py, (2.2f + (1f - phase) * 2.2f) * density, particlePaint)
        }

        // 4. Outer counter-rotating holographic orbit rings
        val outerR = ringR * 1.18f
        orbitRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        orbitPaint.color = Color.argb((140 * masterAlpha).toInt(), 56, 189, 248)
        canvas.drawArc(orbitRect, elapsedSec * 72f, 110f, false, orbitPaint)
        canvas.drawArc(orbitRect, elapsedSec * 72f + 180f, 95f, false, orbitPaint)

        val innerOrbitR = ringR * 0.86f
        orbitRect.set(cx - innerOrbitR, cy - innerOrbitR, cx + innerOrbitR, cy + innerOrbitR)
        orbitPaint.color = Color.argb((125 * masterAlpha).toInt(), 52, 211, 153)
        canvas.drawArc(orbitRect, -elapsedSec * 96f, 130f, false, orbitPaint)

        // 5. Main Battery Percentage Progress Ring
        arcRect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)
        ringBgPaint.alpha = (42 * masterAlpha).toInt()
        canvas.drawCircle(cx, cy, ringR, ringBgPaint)

        val animPct = (state.batteryPercent * (elapsedSec / 0.85f).coerceIn(0f, 1f))
        val sweep = (animPct / 100f) * 360f
        progressArcPaint.alpha = (255 * masterAlpha).toInt()
        canvas.drawArc(arcRect, -90f, sweep, false, progressArcPaint)

        // 6. Central Lightning Bolt
        val boltSize = 18f * density * (1f + 0.08f * sin(elapsedSec * 5.2f))
        val by = cy - 42f * density
        boltPath.reset()
        boltPath.moveTo(cx + 2f * density, by - boltSize)
        boltPath.lineTo(cx - boltSize * 0.58f, by + 2f * density)
        boltPath.lineTo(cx - 1f * density, by + 2f * density)
        boltPath.lineTo(cx - 4f * density, by + boltSize)
        boltPath.lineTo(cx + boltSize * 0.62f, by - 3f * density)
        boltPath.lineTo(cx + 1f * density, by - 3f * density)
        boltPath.close()
        boltPaint.alpha = (255 * masterAlpha).toInt()
        canvas.drawPath(boltPath, boltPaint)

        // 7. Battery Percent & Status Text
        percentPaint.alpha = (255 * masterAlpha).toInt()
        canvas.drawText("${state.batteryPercent}%", cx, cy + 20f * density, percentPaint)

        val badgeLabel = when {
            state.isFull -> "FULL CHARGED"
            state.isFastCharging -> "FAST CHARGING • ${String.format("%.1f", state.temperatureC)}°C"
            else -> "CHARGING • ${String.format("%.1f", state.temperatureC)}°C"
        }
        badgePaint.alpha = (235 * masterAlpha).toInt()
        canvas.drawText(badgeLabel, cx, cy + 48f * density, badgePaint)

        // 8. Zoya Voice Reaction Glass Pill
        val pillWidth = min(width * 0.86f, 340f * density)
        val pillHeight = 56f * density
        val pillTop = cy + ringR + 46f * density
        pillRect.set(cx - pillWidth * 0.5f, pillTop, cx + pillWidth * 0.5f, pillTop + pillHeight)
        pillBgPaint.alpha = (205 * masterAlpha).toInt()
        pillBorderPaint.alpha = (120 * masterAlpha).toInt()
        canvas.drawRoundRect(pillRect, 28f * density, 28f * density, pillBgPaint)
        canvas.drawRoundRect(pillRect, 28f * density, 28f * density, pillBorderPaint)

        quotePaint.alpha = (245 * masterAlpha).toInt()
        canvas.drawText(state.zoyaLine, cx, pillTop + 33f * density, quotePaint)

        hintPaint.alpha = (145 * masterAlpha).toInt()
        canvas.drawText("Tap anywhere to dismiss", cx, pillTop + pillHeight + 28f * density, hintPaint)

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
