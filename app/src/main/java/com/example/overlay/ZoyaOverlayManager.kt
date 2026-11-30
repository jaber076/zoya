package com.example.overlay

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.ZoyaForegroundService
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaState
import com.example.ui.CircuitSphereGeometry
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

object ZoyaOverlayManager {

    private const val TAG = "ZoyaOverlay"
    private const val PREFS_NAME = "ZoyaPrefs"
    const val PREF_FLOATING_ORB_ENABLED = "floating_orb_enabled"
    private const val PREF_POS_X = "overlay_orb_x"
    private const val PREF_POS_Y = "overlay_orb_y"

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var appContext: Context? = null

    @Volatile
    var isAppInForeground: Boolean = true
        private set

    @Volatile
    private var isZoyaStarted: Boolean = false

    @Volatile
    private var manuallyDismissedInSession: Boolean = false

    @Volatile
    private var currentState: ZoyaState = ZoyaState.IDLE

    private var windowManager: WindowManager? = null
    private var orbView: SiriFloatingOrbView? = null
    private var orbParams: WindowManager.LayoutParams? = null
    private var dismissTargetView: SiriDismissTargetView? = null
    private var dismissParams: WindowManager.LayoutParams? = null

    private fun isServiceCurrentlyActive(): Boolean {
        return isZoyaStarted || ZoyaForegroundService.activeService != null
    }

    fun isFloatingOrbEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_FLOATING_ORB_ENABLED, true)
    }

    fun setFloatingOrbEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(PREF_FLOATING_ORB_ENABLED, enabled).apply()
        if (!enabled) {
            hide()
        } else if (!isAppInForeground && isServiceCurrentlyActive() && canDrawOverlays(context)) {
            manuallyDismissedInSession = false
            show(context)
        }
    }

    fun canDrawOverlays(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun openOverlayPermissionSettings(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open overlay settings", e)
        }
    }

    private fun isCurrentlySleeping(): Boolean {
        return ZoyaForegroundService.isPausedFlow.value
    }

    fun onSleepModeChanged(context: Context, isSleeping: Boolean) {
        appContext = context.applicationContext
        if (isSleeping) {
            hide()
        } else {
            manuallyDismissedInSession = false
            if (!isAppInForeground && isServiceCurrentlyActive() && isFloatingOrbEnabled(context) && canDrawOverlays(context)) {
                show(context)
            }
        }
    }

    fun setServiceActive(context: Context, active: Boolean) {
        appContext = context.applicationContext
        isZoyaStarted = active
        if (!active) {
            manuallyDismissedInSession = false
            currentState = ZoyaState.IDLE
            hide()
        } else if (!isCurrentlySleeping() && !isAppInForeground && isFloatingOrbEnabled(context) && canDrawOverlays(context) && !manuallyDismissedInSession) {
            show(context)
        }
    }

    fun onAppForegroundChanged(context: Context, inForeground: Boolean) {
        appContext = context.applicationContext
        isAppInForeground = inForeground
        if (inForeground) {
            manuallyDismissedInSession = false
            hide()
        } else {
            if (!isCurrentlySleeping() && isServiceCurrentlyActive() && isFloatingOrbEnabled(context) && canDrawOverlays(context) && !manuallyDismissedInSession) {
                show(context)
            }
        }
    }

    fun updateState(state: ZoyaState) {
        currentState = state
        mainHandler.post {
            orbView?.setZoyaState(state)
        }
    }

    fun show(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        mainHandler.post {
            if (isAppInForeground ||
                isCurrentlySleeping() ||
                !isServiceCurrentlyActive() ||
                !isFloatingOrbEnabled(ctx) ||
                !canDrawOverlays(ctx) ||
                !com.example.license.ZoyaLicenseController.isAiCurrentlyAllowed()
            ) {
                return@post
            }
            if (orbView != null) {
                orbView?.setZoyaState(currentState)
                return@post
            }

            try {
                val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                windowManager = wm

                val density = ctx.resources.displayMetrics.density
                val orbSizePx = (118f * density).toInt()
                val (screenW, screenH) = getScreenBounds(wm)

                val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val defaultX = ((screenW - orbSizePx) / 2f).toInt()
                val defaultY = (screenH - orbSizePx - (96f * density)).toInt().coerceAtLeast((40f * density).toInt())
                val savedX = prefs.getInt(PREF_POS_X, defaultX).coerceIn(0, (screenW - orbSizePx).coerceAtLeast(0))
                val savedY = prefs.getInt(PREF_POS_Y, defaultY).coerceIn(0, (screenH - orbSizePx).coerceAtLeast(0))

                val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                val params = WindowManager.LayoutParams(
                    orbSizePx,
                    orbSizePx,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = savedX
                    y = savedY
                }

                val view = SiriFloatingOrbView(
                    context = ctx,
                    initialState = currentState,
                    onDragStart = { showDismissTarget(ctx, wm, overlayType, screenW, screenH) },
                    onDragMove = { dx, dy -> moveOrbBy(ctx, wm, dx, dy, screenW, screenH, orbSizePx) },
                    onDragEnd = { finishedInDismiss ->
                        hideDismissTarget(wm)
                        if (finishedInDismiss) {
                            manuallyDismissedInSession = true
                            hide()
                        } else {
                            saveOrbPosition(ctx)
                        }
                    },
                    onTap = { handleOrbTap(ctx) }
                )

                wm.addView(view, params)
                orbView = view
                orbParams = params
            } catch (e: Exception) {
                Log.e(TAG, "Unable to attach Siri floating orb", e)
            }
        }
    }

    fun hide() {
        mainHandler.post {
            val wm = windowManager ?: return@post
            dismissTargetView?.let { target ->
                try {
                    wm.removeViewImmediate(target)
                } catch (_: Exception) {
                    try {
                        wm.removeView(target)
                    } catch (_: Exception) {}
                }
            }
            dismissTargetView = null
            dismissParams = null

            orbView?.let { orb ->
                try {
                    wm.removeViewImmediate(orb)
                } catch (_: Exception) {
                    try {
                        wm.removeView(orb)
                    } catch (_: Exception) {}
                }
            }
            orbView = null
            orbParams = null
        }
    }

    private fun showDismissTarget(
        ctx: Context,
        wm: WindowManager,
        overlayType: Int,
        screenW: Int,
        screenH: Int
    ) {
        if (dismissTargetView != null) return
        try {
            val density = ctx.resources.displayMetrics.density
            val targetSizePx = (68f * density).toInt()
            val params = WindowManager.LayoutParams(
                targetSizePx,
                targetSizePx,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = ((screenW - targetSizePx) / 2f).toInt()
                y = (screenH - targetSizePx - (42f * density)).toInt().coerceAtLeast(0)
            }
            val target = SiriDismissTargetView(ctx)
            wm.addView(target, params)
            dismissTargetView = target
            dismissParams = params
        } catch (e: Exception) {
            Log.e(TAG, "Error showing dismiss target", e)
        }
    }

    private fun hideDismissTarget(wm: WindowManager) {
        dismissTargetView?.let { target ->
            try {
                wm.removeViewImmediate(target)
            } catch (_: Exception) {
                try {
                    wm.removeView(target)
                } catch (_: Exception) {}
            }
        }
        dismissTargetView = null
        dismissParams = null
    }

    private fun moveOrbBy(
        ctx: Context,
        wm: WindowManager,
        dx: Int,
        dy: Int,
        screenW: Int,
        screenH: Int,
        orbSizePx: Int
    ): Boolean {
        val view = orbView ?: return false
        val params = orbParams ?: return false
        params.x = (params.x + dx).coerceIn(0, (screenW - orbSizePx).coerceAtLeast(0))
        params.y = (params.y + dy).coerceIn(0, (screenH - orbSizePx).coerceAtLeast(0))
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Exception) {}

        val dParams = dismissParams
        val dView = dismissTargetView
        if (dParams != null && dView != null) {
            val orbCenterX = params.x + orbSizePx * 0.5f
            val orbCenterY = params.y + orbSizePx * 0.5f
            val targetCenterX = dParams.x + dParams.width * 0.5f
            val targetCenterY = dParams.y + dParams.height * 0.5f
            val hitRadius = 62f * ctx.resources.displayMetrics.density
            val isHovering = hypot(orbCenterX - targetCenterX, orbCenterY - targetCenterY) <= hitRadius
            dView.setDismissActive(isHovering)
            return isHovering
        }
        return false
    }

    private fun saveOrbPosition(ctx: Context) {
        val params = orbParams ?: return
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(PREF_POS_X, params.x)
            .putInt(PREF_POS_Y, params.y)
            .apply()
    }

    private fun handleOrbTap(ctx: Context) {
        val activeService = ZoyaForegroundService.activeService
        if (activeService != null) {
            if (ZoyaForegroundService.currentState == ZoyaState.IDLE) {
                activeService.reconnectSession()
            } else {
                openZoyaApp(ctx)
            }
            return
        }

        val hasApiKey = VoicePreviewPlayer.resolveApiKey(ctx).isNotEmpty()
        val hasMic = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        if (hasApiKey && hasMic) {
            try {
                ContextCompat.startForegroundService(
                    ctx,
                    Intent(ctx, ZoyaForegroundService::class.java)
                )
            } catch (e: Exception) {
                Log.w(TAG, "Falling back to opening MainActivity from orb tap", e)
                openZoyaApp(ctx)
            }
        } else {
            openZoyaApp(ctx)
        }
    }

    private fun openZoyaApp(ctx: Context) {
        try {
            val intent = Intent(ctx, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            ctx.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open MainActivity from orb", e)
        }
    }

    private fun getScreenBounds(wm: WindowManager): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }
}

/**
 * Hardware-accelerated 120 FPS borderless Dynamic Holographic Zoya Orb for the phone Home Screen.
 * Mirrors the in-app ZoyaAuraCore 1:1: volumetric swirling plasma core, real-time voice-reactive
 * acoustic ripple waves, 3D rotating circuit-maze sphere with active bloom, 3 tilted precision
 * astro-gyroscope orbital rings, and 3 orbiting luminous energy comets.
 */
private class SiriFloatingOrbView(
    context: Context,
    initialState: ZoyaState,
    private val onDragStart: () -> Unit,
    private val onDragMove: (dx: Int, dy: Int) -> Boolean,
    private val onDragEnd: (finishedInDismiss: Boolean) -> Unit,
    private val onTap: () -> Unit
) : View(context), Choreographer.FrameCallback {

    private val geometry = CircuitSphereGeometry()
    private val choreographer = Choreographer.getInstance()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var state: ZoyaState = initialState
    private var isPaused: Boolean = ZoyaForegroundService.isPausedFlow.value
    private var isRunning = false
    private var lastFrameNanos = 0L

    private var yaw = 0f
    private var pulse = 0f
    private var ripplePhase = 0f
    private var entryProgress = 0f
    private var smoothAudioLevel = 0f
    private var currentSpeed = speedFor(initialState, false, 0f)
    private var currentScale = scaleFor(initialState, false)

    private var currentLineColor = lineColorFor(initialState, false)
    private var currentHaloColor = haloColorFor(initialState, false)
    private var currentSecondaryColor = secondaryColorFor(initialState, false)

    private val ambientPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val coreDepthPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plasmaWispPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val lineGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val nodeHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val nodeCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.95f * resources.displayMetrics.density
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.8f * resources.displayMetrics.density
    }
    private val cometPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var cachedCenterX = 0f
    private var cachedCenterY = 0f
    private var cachedRadius = 0f
    private var lastShaderState: ZoyaState? = null
    private var lastShaderPaused: Boolean? = null
    private var ambientShader: RadialGradient? = null
    private var coreDepthShader: RadialGradient? = null

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var downTimeMs = 0L
    private var isDragging = false
    private var hoveringDismiss = false

    fun setZoyaState(newState: ZoyaState) {
        state = newState
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        entryProgress = 0f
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
        cachedCenterX = w * 0.5f
        cachedCenterY = h * 0.5f
        cachedRadius = min(w, h) * 0.5f
        rebuildShaders()
    }

    private fun rebuildShaders() {
        if (cachedRadius <= 0f) return
        lastShaderState = state
        lastShaderPaused = isPaused
        val halo = haloColorFor(state, isPaused)
        val secondary = secondaryColorFor(state, isPaused)

        // Soft borderless dark depth nebula behind the holographic wireframe so traces stay legible over light wallpapers
        coreDepthShader = RadialGradient(
            cachedCenterX,
            cachedCenterY,
            cachedRadius * 0.82f,
            intArrayOf(
                Color.argb(175, 6, 10, 22),
                Color.argb(128, 10, 14, 30),
                Color.argb(42, 12, 16, 34),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.0f, 0.48f, 0.76f, 1.0f),
            Shader.TileMode.CLAMP
        )
        coreDepthPaint.shader = coreDepthShader

        // Volumetric holographic aurora halo matching ZoyaAuraCore
        ambientShader = RadialGradient(
            cachedCenterX,
            cachedCenterY,
            cachedRadius,
            intArrayOf(
                withAlpha(halo, if (isPaused) 68 else 128),
                withAlpha(secondary, if (isPaused) 32 else 74),
                withAlpha(halo, 18),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.28f, 0.62f, 0.84f, 1.0f),
            Shader.TileMode.CLAMP
        )
        ambientPaint.shader = ambientShader
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!isRunning) return
        if (lastFrameNanos != 0L) {
            val dt = ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)

            // Zero-allocation real-time read of live audio amplitude and sleep mode
            isPaused = ZoyaForegroundService.isPausedFlow.value
            val rawAudio = if (isPaused) 0f else ZoyaForegroundService.audioLevelFlow.value.coerceIn(0f, 1f)
            val audioBlend = (dt * 14f).coerceIn(0f, 1f)
            smoothAudioLevel += (rawAudio - smoothAudioLevel) * audioBlend

            if (entryProgress < 1f) {
                entryProgress = (entryProgress + dt * 3.8f).coerceAtMost(1f)
            }

            val blend = (dt * 6f).coerceIn(0f, 1f)
            currentSpeed += (speedFor(state, isPaused, smoothAudioLevel) - currentSpeed) * blend
            currentScale += (scaleFor(state, isPaused) - currentScale) * blend

            currentLineColor = lerpColor(currentLineColor, lineColorFor(state, isPaused), blend)
            currentHaloColor = lerpColor(currentHaloColor, haloColorFor(state, isPaused), blend)
            currentSecondaryColor = lerpColor(currentSecondaryColor, secondaryColorFor(state, isPaused), blend)

            yaw = (yaw + dt * currentSpeed) % (200f * PI.toFloat())
            pulse = (pulse + dt * 2.5f) % (2f * PI.toFloat())
            val rippleRate = if (isPaused) 0.25f else (0.65f + smoothAudioLevel * 0.85f)
            ripplePhase = (ripplePhase + dt * rippleRate) % 1f

            if (lastShaderState != state || lastShaderPaused != isPaused) {
                rebuildShaders()
            }
            invalidate()
        }
        lastFrameNanos = frameTimeNanos
        choreographer.postFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = cachedCenterX
        val cy = cachedCenterY
        val minDim = min(width, height).toFloat()
        if (minDim <= 0f) return

        // Smooth overshoot spring curve for entry
        val t = entryProgress
        val springEntry = if (t >= 1f) 1f else {
            val inv = t - 1f
            1f + 2.4f * inv * inv * inv + 1.4f * inv * inv
        }

        val density = resources.displayMetrics.density
        val isActiveVoice = !isPaused && (state == ZoyaState.LISTENING || state == ZoyaState.SPEAKING)
        val voiceBoost = if (isActiveVoice) smoothAudioLevel * 0.13f else 0f

        val breathing = 1f + voiceBoost + when {
            isPaused -> 0.012f * sin(pulse * 0.6f)
            state == ZoyaState.SPEAKING -> 0.028f * sin(pulse * 2.2f)
            state == ZoyaState.LISTENING -> 0.018f * sin(pulse * 1.5f)
            else -> 0.011f * sin(pulse)
        }

        val sphereRadius = minDim * 0.30f * currentScale * springEntry * breathing

        // 1. Borderless soft depth backdrop (keeps floating holographic orb vivid over any Home wallpaper)
        canvas.drawCircle(cx, cy, cachedRadius * 0.82f * springEntry, coreDepthPaint)

        // 2. Volumetric outer aurora halo expanding dynamically with voice amplitude
        val haloAlpha = (if (isPaused) 130f else (185f + smoothAudioLevel * 70f + 24f * sin(pulse))).toInt().coerceIn(110, 255)
        ambientPaint.alpha = haloAlpha
        canvas.drawCircle(cx, cy, cachedRadius * springEntry * (0.94f + smoothAudioLevel * 0.06f), ambientPaint)

        // 3. Swirling dual-polar volumetric plasma wisps inside the core (matches ZoyaAuraCore)
        val wispOrbit = sphereRadius * (0.28f + smoothAudioLevel * 0.10f)
        val w1x = cx + cos(yaw * 1.4f) * wispOrbit
        val w1y = cy + sin(yaw * 1.4f) * wispOrbit * 0.85f
        val w2x = cx - cos(yaw * 1.15f + 1.2f) * wispOrbit
        val w2y = cy + sin(yaw * 1.15f + 1.2f) * wispOrbit * 0.9f
        val wispRadius = sphereRadius * (0.82f + smoothAudioLevel * 0.14f)

        plasmaWispPaint.color = withAlpha(
            currentHaloColor,
            (if (isPaused) 24f else (48f + smoothAudioLevel * 42f)).toInt().coerceIn(20, 105)
        )
        canvas.drawCircle(w1x, w1y, wispRadius * 0.62f, plasmaWispPaint)

        plasmaWispPaint.color = withAlpha(
            currentSecondaryColor,
            (if (isPaused) 20f else (42f + smoothAudioLevel * 38f)).toInt().coerceIn(18, 96)
        )
        canvas.drawCircle(w2x, w2y, wispRadius * 0.54f, plasmaWispPaint)

        // 4. Dynamic voice-reactive acoustic ripple waves expanding outward
        if (isActiveVoice || (!isPaused && state == ZoyaState.THINKING)) {
            val rippleCount = if (isActiveVoice) 2 else 1
            val waveEnergy = if (state == ZoyaState.THINKING) 0.55f else (0.38f + smoothAudioLevel * 0.62f)
            for (w in 0 until rippleCount) {
                val progress = (ripplePhase + w * 0.5f) % 1f
                val r = sphereRadius * (1.06f + progress * (0.44f + smoothAudioLevel * 0.14f))
                val alphaF = ((1f - progress) * (1f - progress) * 0.50f * waveEnergy).coerceIn(0f, 0.52f)
                if (alphaF > 0.01f && r < cachedRadius) {
                    ripplePaint.color = withAlpha(
                        if (w == 0) currentHaloColor else currentSecondaryColor,
                        (alphaF * 255f).toInt()
                    )
                    ripplePaint.strokeWidth = (1.5f * density * (1f - progress * 0.45f))
                    canvas.drawCircle(cx, cy, r, ripplePaint)
                }
            }
        }

        // 5. 3D Rotating Holographic Circuit-Maze Sphere (Zero allocation, matches ZoyaAuraCore)
        val tiltX = 0.28f + 0.05f * sin(pulse * 0.5f)
        val cosTilt = cos(tiltX)
        val sinTilt = sin(tiltX)
        val cosYaw = cos(yaw)
        val sinYaw = sin(yaw)

        val segs = geometry.segments
        val frontStroke = (1.28f + smoothAudioLevel * 0.35f) * density
        val glowStroke = frontStroke * 2.4f
        val backStroke = 0.78f * density
        val dimFactor = if (isPaused) 0.65f else 1f

        // Back-hemisphere traces
        linePaint.strokeWidth = backStroke
        var idx = 0
        while (idx < geometry.segmentCount * 6) {
            val x1 = segs[idx]
            val y1 = segs[idx + 1]
            val z1 = segs[idx + 2]
            val x2 = segs[idx + 3]
            val y2 = segs[idx + 4]
            val z2 = segs[idx + 5]
            idx += 6

            val rx1 = x1 * cosYaw + z1 * sinYaw
            val rz1 = -x1 * sinYaw + z1 * cosYaw
            val rx2 = x2 * cosYaw + z2 * sinYaw
            val rz2 = -x2 * sinYaw + z2 * cosYaw

            val ty1 = y1 * cosTilt - rz1 * sinTilt
            val tz1 = y1 * sinTilt + rz1 * cosTilt
            val ty2 = y2 * cosTilt - rz2 * sinTilt
            val tz2 = y2 * sinTilt + rz2 * cosTilt

            val avgZ = (tz1 + tz2) * 0.5f
            if (avgZ < 0f) {
                val alphaF = (0.11f + (avgZ + 1f) * 0.14f).coerceIn(0.09f, 0.25f) * dimFactor
                linePaint.color = withAlpha(currentLineColor, (alphaF * 255f).toInt())
                canvas.drawLine(
                    cx + rx1 * sphereRadius,
                    cy - ty1 * sphereRadius,
                    cx + rx2 * sphereRadius,
                    cy - ty2 * sphereRadius,
                    linePaint
                )
            }
        }

        // Front-hemisphere luminous traces with voice-reactive bloom
        linePaint.strokeWidth = frontStroke
        lineGlowPaint.strokeWidth = glowStroke
        idx = 0
        while (idx < geometry.segmentCount * 6) {
            val x1 = segs[idx]
            val y1 = segs[idx + 1]
            val z1 = segs[idx + 2]
            val x2 = segs[idx + 3]
            val y2 = segs[idx + 4]
            val z2 = segs[idx + 5]
            idx += 6

            val rx1 = x1 * cosYaw + z1 * sinYaw
            val rz1 = -x1 * sinYaw + z1 * cosYaw
            val rx2 = x2 * cosYaw + z2 * sinYaw
            val rz2 = -x2 * sinYaw + z2 * cosYaw

            val ty1 = y1 * cosTilt - rz1 * sinTilt
            val tz1 = y1 * sinTilt + rz1 * cosTilt
            val ty2 = y2 * cosTilt - rz2 * sinTilt
            val tz2 = y2 * sinTilt + rz2 * cosTilt

            val avgZ = (tz1 + tz2) * 0.5f
            if (avgZ >= 0f) {
                val sx1 = cx + rx1 * sphereRadius
                val sy1 = cy - ty1 * sphereRadius
                val sx2 = cx + rx2 * sphereRadius
                val sy2 = cy - ty2 * sphereRadius

                if (!isPaused && avgZ > 0.35f && (smoothAudioLevel > 0.08f || state == ZoyaState.SPEAKING)) {
                    val glowAlpha = ((0.16f + smoothAudioLevel * 0.24f) * avgZ * 255f).toInt()
                    lineGlowPaint.color = withAlpha(currentHaloColor, glowAlpha)
                    canvas.drawLine(sx1, sy1, sx2, sy2, lineGlowPaint)
                }

                val alphaF = (0.42f + avgZ * 0.56f).coerceIn(0.40f, 0.98f) * dimFactor
                linePaint.color = withAlpha(currentLineColor, (alphaF * 255f).toInt())
                canvas.drawLine(sx1, sy1, sx2, sy2, linePaint)
            }
        }

        // 6. Glowing quantum junction nodes
        val nodes = geometry.nodes
        var nIdx = 0
        while (nIdx < geometry.nodeCount * 4) {
            val nx = nodes[nIdx]
            val ny = nodes[nIdx + 1]
            val nz = nodes[nIdx + 2]
            val weight = nodes[nIdx + 3]
            nIdx += 4

            val rx = nx * cosYaw + nz * sinYaw
            val rz = -nx * sinYaw + nz * cosYaw
            val ty = ny * cosTilt - rz * sinTilt
            val tz = ny * sinTilt + rz * cosTilt

            if (tz > -0.15f) {
                val sx = cx + rx * sphereRadius
                val sy = cy - ty * sphereRadius
                val depthAlpha = ((tz + 0.15f) / 1.15f).coerceIn(0.15f, 1f) * dimFactor
                val twinkle = 0.78f + 0.22f * sin(pulse + nIdx)

                if (weight > 1.5f) {
                    nodeHaloPaint.color = withAlpha(
                        currentHaloColor,
                        ((0.30f + smoothAudioLevel * 0.18f) * depthAlpha * twinkle * 255f).toInt()
                    )
                    canvas.drawCircle(sx, sy, (5.2f + smoothAudioLevel * 1.8f) * density, nodeHaloPaint)
                    nodeCorePaint.color = withAlpha(Color.WHITE, (0.97f * depthAlpha * 255f).toInt())
                    canvas.drawCircle(sx, sy, 2.1f * density, nodeCorePaint)
                } else {
                    nodeCorePaint.color = withAlpha(Color.WHITE, (0.86f * depthAlpha * twinkle * 255f).toInt())
                    canvas.drawCircle(sx, sy, 1.35f * density, nodeCorePaint)
                }
            }
        }

        // 7. 3 Tilted precision astro-gyroscope orbital rings + radial ticks + orbiting energy comets
        for (rIndex in 0 until 3) {
            val ringRadius = sphereRadius * when (rIndex) {
                0 -> 1.17f
                1 -> 1.25f
                else -> 1.33f
            }
            val tiltA = when (rIndex) {
                0 -> 0.98f
                1 -> -0.82f
                else -> 1.18f
            }
            val tiltB = when (rIndex) {
                0 -> 0.42f
                1 -> -0.58f
                else -> 0.14f
            }
            val ringSpin = yaw * when (rIndex) {
                0 -> 0.58f
                1 -> -0.48f
                else -> 0.36f
            }

            val cSpin = cos(ringSpin)
            val sSpin = sin(ringSpin)
            val cA = cos(tiltA)
            val sA = sin(tiltA)
            val cB = cos(tiltB)
            val sB = sin(tiltB)

            val rCos = geometry.ringCos
            val rSin = geometry.ringSin
            val steps = rCos.size - 1
            val baseRingColor = when (rIndex) {
                0 -> currentLineColor
                1 -> currentHaloColor
                else -> currentSecondaryColor
            }

            var prevX = 0f
            var prevY = 0f
            for (k in 0..steps) {
                val lx = rCos[k] * cSpin - rSin[k] * sSpin
                val ly = rCos[k] * sSpin + rSin[k] * cSpin
                val yA = ly * cA
                val zA = ly * sA
                val fx = lx * cB - yA * sB
                val fy = lx * sB + yA * cB

                val sx = cx + fx * ringRadius
                val sy = cy - fy * ringRadius
                if (k > 0) {
                    val depthAlpha = (0.28f + ((zA + 1f) * 0.5f) * 0.36f).coerceIn(0.20f, 0.64f) * dimFactor
                    ringPaint.color = withAlpha(baseRingColor, (depthAlpha * 255f).toInt())
                    canvas.drawLine(prevX, prevY, sx, sy, ringPaint)
                }
                prevX = sx
                prevY = sy
            }

            val tCos = geometry.tickCos
            val tSin = geometry.tickSin
            val tLen = geometry.tickLength
            for (tIdx in tCos.indices step 2) {
                val lx = tCos[tIdx] * cSpin - tSin[tIdx] * sSpin
                val ly = tCos[tIdx] * sSpin + tSin[tIdx] * cSpin
                val yA = ly * cA
                val zA = ly * sA
                val fx = lx * cB - yA * sB
                val fy = lx * sB + yA * cB

                val innerScale = 1f - tLen[tIdx]
                val tickAlpha = (0.24f + ((zA + 1f) * 0.5f) * 0.42f).coerceIn(0.20f, 0.66f) * dimFactor
                tickPaint.color = withAlpha(Color.WHITE, (tickAlpha * 255f).toInt())
                canvas.drawLine(
                    cx + fx * ringRadius,
                    cy - fy * ringRadius,
                    cx + fx * (ringRadius * innerScale),
                    cy - fy * (ringRadius * innerScale),
                    tickPaint
                )
            }

            // Orbiting luminous energy comet riding each tilted ring (matches ZoyaAuraCore)
            if (!isPaused) {
                val dir = if (rIndex == 1) -1f else 1f
                val cometAngle = yaw * (1.35f + rIndex * 0.35f) * dir + rIndex * 2.1f
                for (tail in 0..3) {
                    val a = cometAngle - tail * 0.09f * dir
                    val lx = cos(a)
                    val ly = sin(a)
                    val yA = ly * cA
                    val zA = ly * sA
                    val fx = lx * cB - yA * sB
                    val fy = lx * sB + yA * cB
                    val sx = cx + fx * ringRadius
                    val sy = cy - fy * ringRadius
                    val tailFade = (1f - tail * 0.24f).coerceAtLeast(0.15f)
                    val depthFactor = (0.45f + ((zA + 1f) * 0.5f) * 0.55f)
                    if (tail == 0) {
                        cometPaint.color = withAlpha(baseRingColor, (0.44f * depthFactor * 255f).toInt())
                        canvas.drawCircle(sx, sy, (3.6f + smoothAudioLevel * 1.4f) * density, cometPaint)
                        cometPaint.color = withAlpha(Color.WHITE, (0.96f * depthFactor * 255f).toInt())
                        canvas.drawCircle(sx, sy, 1.55f * density, cometPaint)
                    } else {
                        cometPaint.color = withAlpha(baseRingColor, (0.55f * tailFade * depthFactor * 255f).toInt())
                        canvas.drawCircle(sx, sy, 1.2f * tailFade * density, cometPaint)
                    }
                }
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                downTimeMs = event.eventTime
                isDragging = false
                hoveringDismiss = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val totalDist = hypot(event.rawX - downRawX, event.rawY - downRawY)
                if (!isDragging && totalDist > touchSlop) {
                    isDragging = true
                    onDragStart()
                }
                if (isDragging) {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    val nowHovering = onDragMove(dx, dy)
                    if (nowHovering != hoveringDismiss) {
                        hoveringDismiss = nowHovering
                        if (nowHovering) {
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (isDragging) {
                    onDragEnd(hoveringDismiss)
                } else if (event.eventTime - downTimeMs < 400L) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onTap()
                }
                isDragging = false
                hoveringDismiss = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    onDragEnd(false)
                }
                isDragging = false
                hoveringDismiss = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    companion object {
        private fun speedFor(state: ZoyaState, isPaused: Boolean, audioLevel: Float): Float = when {
            isPaused -> 0.16f
            state == ZoyaState.IDLE -> 0.45f
            state == ZoyaState.LISTENING -> 0.90f + audioLevel * 1.15f
            state == ZoyaState.THINKING -> 1.75f
            else -> 1.32f + audioLevel * 0.95f
        }

        private fun scaleFor(state: ZoyaState, isPaused: Boolean): Float = when {
            isPaused -> 0.91f
            state == ZoyaState.IDLE -> 0.98f
            state == ZoyaState.LISTENING -> 1.03f
            state == ZoyaState.THINKING -> 1.02f
            else -> 1.07f
        }

        private fun lineColorFor(state: ZoyaState, isPaused: Boolean): Int = when {
            isPaused -> Color.rgb(148, 163, 184)
            state == ZoyaState.IDLE -> Color.rgb(183, 148, 244)
            state == ZoyaState.LISTENING -> Color.rgb(214, 188, 250)
            state == ZoyaState.THINKING -> Color.rgb(253, 230, 138)
            else -> Color.rgb(165, 243, 252)
        }

        private fun haloColorFor(state: ZoyaState, isPaused: Boolean): Int = when {
            isPaused -> Color.rgb(99, 102, 241)
            state == ZoyaState.IDLE -> Color.rgb(159, 122, 234)
            state == ZoyaState.LISTENING -> Color.rgb(56, 189, 248)
            state == ZoyaState.THINKING -> Color.rgb(245, 158, 11)
            else -> Color.rgb(52, 211, 153)
        }

        private fun secondaryColorFor(state: ZoyaState, isPaused: Boolean): Int = when {
            isPaused -> Color.rgb(79, 70, 229)
            state == ZoyaState.IDLE -> Color.rgb(56, 189, 248)
            state == ZoyaState.LISTENING -> Color.rgb(34, 211, 238)
            state == ZoyaState.THINKING -> Color.rgb(244, 114, 182)
            else -> Color.rgb(45, 212, 191)
        }

        private fun withAlpha(color: Int, alpha: Int): Int {
            return Color.argb(
                alpha.coerceIn(0, 255),
                Color.red(color),
                Color.green(color),
                Color.blue(color)
            )
        }

        private fun lerpColor(from: Int, to: Int, t: Float): Int {
            val f = t.coerceIn(0f, 1f)
            val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * f).toInt()
            val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * f).toInt()
            val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f).toInt()
            return Color.rgb(r, g, b)
        }
    }
}

/**
 * Floating circular dismiss target ("×") shown at bottom-center only while dragging the Siri Orb.
 */
private class SiriDismissTargetView(context: Context) : View(context) {
    private var dismissActive = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * resources.displayMetrics.density
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.4f * resources.displayMetrics.density
        color = Color.WHITE
    }

    fun setDismissActive(isHovering: Boolean) {
        if (dismissActive != isHovering) {
            dismissActive = isHovering
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val radius = min(width, height) * (if (dismissActive) 0.44f else 0.37f)

        bgPaint.color = if (dismissActive) Color.argb(230, 220, 38, 38) else Color.argb(215, 16, 20, 34)
        borderPaint.color = if (dismissActive) Color.argb(255, 254, 202, 202) else Color.argb(140, 255, 255, 255)

        canvas.drawCircle(cx, cy, radius, bgPaint)
        canvas.drawCircle(cx, cy, radius, borderPaint)

        val d = radius * 0.34f
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, crossPaint)
        canvas.drawLine(cx - d, cy + d, cx + d, cy - d, crossPaint)
    }
}
