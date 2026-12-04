package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import com.example.features.ZoyaIntruderSelfieManager
import com.example.features.ZoyaSmartFeaturesManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.abs

class ZoyaAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "ZoyaAccessibility"
        private const val AUTO_SEND_TIMEOUT_MS = 12_000L
        private const val POLL_INTERVAL_MS = 220L
        private const val INITIAL_SETTLE_DELAY_MS = 260L
        private const val MIN_CLICK_GAP_MS = 380L

        private val mainHandler = Handler(Looper.getMainLooper())
        private val screenshotExecutor = Executors.newSingleThreadExecutor()
        private var autoSendExpiresAtMs = 0L
        private var autoSendRequestedAtMs = 0L
        private var lastClickAttemptAtMs = 0L
        private var clickAttemptsCount = 0
        private var pendingMessageText: String = ""
        private var lastLockscreenScanAtMs = 0L

        private val pollRunnable = object : Runnable {
            override fun run() {
                if (!shouldAutoClick) return
                val now = SystemClock.elapsedRealtime()
                if (now >= autoSendExpiresAtMs) {
                    Log.d(TAG, "Auto-send window expired.")
                    cancelWhatsAppAutoSend()
                    return
                }
                val svc = instance
                if (svc != null && now - autoSendRequestedAtMs >= INITIAL_SETTLE_DELAY_MS) {
                    svc.tryAutoSendInWhatsApp()
                }
                if (shouldAutoClick) {
                    mainHandler.postDelayed(this, POLL_INTERVAL_MS)
                }
            }
        }

        var shouldAutoClick: Boolean = false
            set(value) {
                field = value
                if (value) {
                    val now = SystemClock.elapsedRealtime()
                    autoSendRequestedAtMs = now
                    autoSendExpiresAtMs = now + AUTO_SEND_TIMEOUT_MS
                    lastClickAttemptAtMs = 0L
                    clickAttemptsCount = 0
                    mainHandler.removeCallbacks(pollRunnable)
                    mainHandler.postDelayed(pollRunnable, INITIAL_SETTLE_DELAY_MS)
                } else {
                    mainHandler.removeCallbacks(pollRunnable)
                    pendingMessageText = ""
                }
            }

        var targetAppName = "whatsapp"
        var instance: ZoyaAccessibilityService? = null

        fun requestWhatsAppAutoSend(expectedMessage: String = "") {
            pendingMessageText = expectedMessage.trim()
            shouldAutoClick = true
        }

        fun cancelWhatsAppAutoSend() {
            shouldAutoClick = false
        }

        fun dispatchGestureClick(x: Float, y: Float): Boolean {
            val inst = instance ?: return false
            if (x <= 0f || y <= 0f) return false
            return try {
                val path = Path().apply {
                    moveTo(x, y)
                    lineTo(x, y)
                }
                val builder = GestureDescription.Builder()
                builder.addStroke(GestureDescription.StrokeDescription(path, 0, 55))
                inst.dispatchGesture(builder.build(), null, null)
            } catch (e: Exception) {
                Log.w(TAG, "Gesture click failed: ${e.message}")
                false
            }
        }

        fun clickTextOnScreen(text: String): Boolean {
            val inst = instance ?: return false
            val roots = inst.collectCandidateRoots(includeAllPackages = true)
            for (root in roots) {
                val nodes = root.findAccessibilityNodeInfosByText(text)
                for (node in nodes) {
                    if (inst.performClick(node)) return true
                }
            }
            return false
        }

        fun extractVisibleScreenText(): String {
            val inst = instance ?: return ""
            val roots = inst.collectCandidateRoots(includeAllPackages = true)
            if (roots.isEmpty()) return ""
            val collected = LinkedHashSet<String>()
            var activePackage = ""
            for (root in roots) {
                val pkg = root.packageName?.toString().orEmpty()
                if (activePackage.isEmpty() && pkg.isNotBlank() && !pkg.contains("systemui")) {
                    activePackage = pkg
                }
                inst.collectReadableTextNodes(root, collected)
                if (collected.size >= 45) break
            }
            if (collected.isEmpty()) return ""
            val header = if (activePackage.isNotBlank()) "[App: $activePackage] " else ""
            return header + collected.joinToString(" | ").take(1600)
        }

        fun performScrollGesture(directionRaw: String): String {
            val inst = instance
                ?: return "Zoya Automation Accessibility Service is turned off. Please enable Zoya Automation Service in Android Settings > Accessibility to use hands-free scrolling."
            val metrics = inst.resources.displayMetrics
            val w = metrics.widthPixels.toFloat().coerceAtLeast(360f)
            val h = metrics.heightPixels.toFloat().coerceAtLeast(640f)
            val dir = directionRaw.trim().lowercase()

            val (startX, startY, endX, endY, scrollForward) = when {
                dir.contains("up") || dir.contains("prev") || dir.contains("opore") -> {
                    // Scroll up / previous reel: finger drags from upper-middle down to lower-middle
                    listOf(w * 0.5f, h * 0.25f, w * 0.5f, h * 0.78f, 0f)
                }
                dir.contains("left") || dir.contains("bame") -> {
                    listOf(w * 0.84f, h * 0.5f, w * 0.16f, h * 0.5f, 1f)
                }
                dir.contains("right") || dir.contains("dane") -> {
                    listOf(w * 0.16f, h * 0.5f, w * 0.84f, h * 0.5f, 0f)
                }
                else -> {
                    // Default "down" / "next" / "niche": finger drags from bottom 78% up to top 22%
                    listOf(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.22f, 1f)
                }
            }

            val gestureDispatched = try {
                val path = Path().apply {
                    moveTo(startX, startY)
                    lineTo(endX, endY)
                }
                val builder = GestureDescription.Builder()
                builder.addStroke(GestureDescription.StrokeDescription(path, 0, 260))
                inst.dispatchGesture(builder.build(), null, null)
            } catch (e: Exception) {
                Log.w(TAG, "Swipe gesture failed: ${e.message}")
                false
            }

            if (gestureDispatched) {
                return "Scrolled screen ($directionRaw)."
            }

            // Fallback: find scrollable node in active window
            val root = inst.rootInActiveWindow
            if (root != null) {
                val action = if (scrollForward > 0.5f) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
                if (inst.scrollFirstScrollableNode(root, action)) {
                    return "Scrolled screen ($directionRaw)."
                }
            }
            return "Could not scroll the current screen."
        }

        fun closeAppOnScreen(targetPackage: String?, appLabel: String): String {
            val inst = instance
                ?: return "Zoya Automation Service is off. Enable Zoya Automation Service in Settings > Accessibility to close apps."
            val selfPkg = inst.packageName
            val roots = inst.collectCandidateRoots(includeAllPackages = true)
            val foregroundPackages = roots.mapNotNull { it.packageName?.toString() }
                .filter { pkg ->
                    pkg.isNotBlank() &&
                        pkg != selfPkg &&
                        !pkg.contains("systemui") &&
                        !pkg.contains("inputmethod")
                }
                .distinct()

            val activePkg = inst.rootInActiveWindow?.packageName?.toString().orEmpty()
            val normalizedLabel = appLabel.trim().ifEmpty { "current" }
            val wantsCurrent = targetPackage == null ||
                normalizedLabel.equals("current", ignoreCase = true) ||
                normalizedLabel.equals("this", ignoreCase = true) ||
                normalizedLabel.equals("this app", ignoreCase = true)

            if (wantsCurrent) {
                if (foregroundPackages.isEmpty() && (activePkg.isBlank() || activePkg == selfPkg || activePkg.contains("launcher"))) {
                    return "You are already on the Home screen."
                }
                val closed = inst.performGlobalAction(GLOBAL_ACTION_HOME)
                return if (closed) {
                    "Closed the active app and returned to Home screen."
                } else {
                    "Could not close the active app."
                }
            }

            val isTargetVisible = foregroundPackages.any { it.equals(targetPackage, ignoreCase = true) } ||
                activePkg.equals(targetPackage, ignoreCase = true)
            return if (isTargetVisible) {
                if (inst.performGlobalAction(GLOBAL_ACTION_HOME)) {
                    "Closed $normalizedLabel and returned to Home screen."
                } else {
                    "Could not close $normalizedLabel."
                }
            } else {
                // Still return Home if user wants the foreground exited cleanly, or report clearly
                "$normalizedLabel is not currently open on screen."
            }
        }

        fun performSystemNavigation(actionRaw: String): String {
            val inst = instance
                ?: return "Zoya Automation Accessibility Service is turned off. Enable Zoya Automation Service in Settings > Accessibility."
            val lower = actionRaw.trim().lowercase()
            return when {
                lower.contains("back") || lower.contains("pechone") -> {
                    if (inst.performGlobalAction(GLOBAL_ACTION_BACK)) "Navigated Back." else "Failed to navigate Back."
                }
                lower.contains("home") -> {
                    if (inst.performGlobalAction(GLOBAL_ACTION_HOME)) "Went to Home screen." else "Failed to go Home."
                }
                lower.contains("recent") || lower.contains("apps") -> {
                    if (inst.performGlobalAction(GLOBAL_ACTION_RECENTS)) "Opened Recent Apps." else "Failed to open Recent Apps."
                }
                lower.contains("screenshot") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    if (inst.performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)) "Took a screenshot." else "Failed to take screenshot."
                }
                else -> {
                    if (inst.performGlobalAction(GLOBAL_ACTION_BACK)) "Navigated Back." else "Unknown navigation action."
                }
            }
        }

        fun clickCameraShutterAfterDelay(delayMs: Long = 2600L) {
            mainHandler.postDelayed({
                val inst = instance ?: return@postDelayed
                val roots = inst.collectCandidateRoots(includeAllPackages = true)
                for (root in roots) {
                    if (inst.findAndClickShutterNode(root)) return@postDelayed
                }
                val metrics = inst.resources.displayMetrics
                val x = metrics.widthPixels * 0.5f
                val y = metrics.heightPixels * 0.86f
                dispatchGestureClick(x, y)
            }, delayMs)
        }

        fun lockScreenNow(): String {
            val inst = instance
                ?: return "Zoya Automation Service is off. Enable it in Settings > Accessibility to lock the screen by voice."
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                if (inst.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)) {
                    "Phone screen locked."
                } else {
                    "Could not lock phone screen."
                }
            } else {
                "Screen lock requires Android 9 or higher."
            }
        }

        fun doubleTapScreenCenter(): String {
            val inst = instance
                ?: return "Zoya Automation Service is off. Enable it in Settings > Accessibility for double-tap like."
            val metrics = inst.resources.displayMetrics
            val x = metrics.widthPixels * 0.5f
            val y = metrics.heightPixels * 0.48f
            return try {
                val p1 = Path().apply { moveTo(x, y); lineTo(x, y) }
                val p2 = Path().apply { moveTo(x, y); lineTo(x, y) }
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(p1, 0, 45))
                    .addStroke(GestureDescription.StrokeDescription(p2, 110, 45))
                    .build()
                if (inst.dispatchGesture(gesture, null, null)) {
                    "Double-tapped screen (Liked!)."
                } else {
                    "Failed to double-tap screen."
                }
            } catch (e: Exception) {
                "Double-tap error: ${e.message}"
            }
        }

        fun rapidTapScreen(count: Int, targetText: String = ""): String {
            val inst = instance
                ?: return "Zoya Automation Service is off. Enable it in Settings > Accessibility for rapid auto-tapper."
            val safeCount = count.coerceIn(1, 20)
            var tapX = inst.resources.displayMetrics.widthPixels * 0.5f
            var tapY = inst.resources.displayMetrics.heightPixels * 0.5f

            if (targetText.isNotBlank()) {
                val roots = inst.collectCandidateRoots(includeAllPackages = true)
                outer@ for (root in roots) {
                    val nodes = root.findAccessibilityNodeInfosByText(targetText)
                    for (node in nodes) {
                        val b = Rect()
                        node.getBoundsInScreen(b)
                        if (!b.isEmpty) {
                            tapX = b.centerX().toFloat()
                            tapY = b.centerY().toFloat()
                            break@outer
                        }
                    }
                }
            }

            for (i in 0 until safeCount) {
                mainHandler.postDelayed({
                    dispatchGestureClick(tapX, tapY)
                }, i * 95L)
            }
            return "Rapid auto-tapped $safeCount times${if (targetText.isNotBlank()) " on '$targetText'" else ""}."
        }

        fun typeTextIntoFocusedField(textToType: String, autoSubmit: Boolean = false): String {
            val inst = instance
                ?: return "Zoya Automation Service is off. Enable it in Settings > Accessibility for voice auto-typing."
            val roots = inst.collectCandidateRoots(includeAllPackages = true)
            var targetNode: AccessibilityNodeInfo? = null

            for (root in roots) {
                val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (focused != null && focused.isEditable) {
                    targetNode = focused
                    break
                }
            }
            if (targetNode == null) {
                for (root in roots) {
                    targetNode = inst.findFirstEditableNode(root)
                    if (targetNode != null) break
                }
            }

            if (targetNode == null) {
                return "No active text box found on screen. Tap an input box first and ask me to type."
            }

            val args = android.os.Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    textToType
                )
            }
            targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            var success = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

            if (!success) {
                // Fallback via clipboard paste for custom rich editors / WebViews
                success = runCatching {
                    val cm = inst.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    if (cm != null) {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("zoya_voice_text", textToType))
                        targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        targetNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                    } else {
                        false
                    }
                }.getOrDefault(false)
            }

            if (autoSubmit && success) {
                mainHandler.postDelayed({
                    for (root in inst.collectCandidateRoots(includeAllPackages = true)) {
                        if (inst.searchAndClickSendButton(root)) break
                        if (inst.clickPostOrCommentSubmit(root)) break
                    }
                }, 320L)
            }

            return if (success) {
                "Typed \"$textToType\" into the screen text box${if (autoSubmit) " and clicked Send/Post" else ""}."
            } else {
                "Could not type directly into the text field."
            }
        }

        fun postSocialCommentOnScreen(commentText: String): String {
            val inst = instance
                ?: return "Zoya Automation Service is off. Enable it in Settings > Accessibility for social auto-commenting."
            // First try clicking a "Comment" / "Add a comment" trigger if no editable field is open yet
            val roots = inst.collectCandidateRoots(includeAllPackages = true)
            var editable = roots.firstNotNullOfOrNull { inst.findFirstEditableNode(it) }
            if (editable == null) {
                val commentPrompts = listOf("Write a comment", "Add a comment", "Comment", "কমেন্ট লিখুন", "কমেন্ট")
                for (prompt in commentPrompts) {
                    if (clickTextOnScreen(prompt)) break
                }
            }
            mainHandler.postDelayed({
                typeTextIntoFocusedField(commentText, autoSubmit = true)
            }, 450L)
            return "Writing and posting comment: \"$commentText\"."
        }

        fun handleIncomingCallOnScreen(answerCall: Boolean): Boolean {
            val inst = instance ?: return false
            val keywords = if (answerCall) {
                listOf("answer", "accept", "receive", "উত্তর দিন", "রিসিভ")
            } else {
                listOf("decline", "reject", "end call", "hang up", "কেটে দিন")
            }
            val roots = inst.collectCandidateRoots(includeAllPackages = true)
            for (root in roots) {
                for (kw in keywords) {
                    val nodes = root.findAccessibilityNodeInfosByText(kw)
                    for (node in nodes) {
                        if (inst.performClick(node)) return true
                    }
                }
                if (inst.findAndClickByDescriptionKeywords(root, keywords)) return true
            }
            return false
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.d(TAG, "Accessibility Service Connected")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cancelWhatsAppAutoSend()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        // Capture incoming notifications for Voice Notification Reader even without separate listener
        if (event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            try {
                val pkg = event.packageName?.toString().orEmpty()
                val parcelable = event.parcelableData
                if (parcelable is Notification) {
                    val extras = parcelable.extras
                    val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                        ?: extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                        ?: ""
                    val body = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                        ?: extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                        ?: event.text.joinToString(" ")
                    val replyAction = parcelable.actions?.firstOrNull { action ->
                        action.actionIntent != null && !action.remoteInputs.isNullOrEmpty()
                    }
                    if (title.isNotBlank() || body.isNotBlank()) {
                        ZoyaSmartFeaturesManager.onNotificationObserved(
                            context = applicationContext,
                            packageName = pkg,
                            title = title,
                            text = body,
                            replyAction = replyAction
                        )
                    }
                }
            } catch (_: Exception) {}
        }

        // Backup failed-unlock hint detection on Lockscreen (catches biometric/OEM failures even without Device Admin)
        if (ZoyaIntruderSelfieManager.isEnabledFlow.value) {
            val eventPkg = event.packageName?.toString()?.lowercase().orEmpty()
            if (eventPkg.contains("systemui") &&
                (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                    event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    event.eventType == AccessibilityEvent.TYPE_ANNOUNCEMENT)
            ) {
                val nowElapsed = SystemClock.elapsedRealtime()
                if (nowElapsed - lastLockscreenScanAtMs >= 700L) {
                    lastLockscreenScanAtMs = nowElapsed
                    val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    if (km?.isKeyguardLocked == true) {
                        val eventText = event.text.joinToString(" ").trim()
                        val combined = buildString {
                            if (eventText.isNotEmpty()) append(eventText)
                            val desc = event.contentDescription?.toString()?.trim().orEmpty()
                            if (desc.isNotEmpty()) {
                                if (isNotEmpty()) append(" ")
                                append(desc)
                            }
                        }.lowercase()
                        val matchedFailHint = LOCKSCREEN_FAIL_KEYWORDS.firstOrNull { kw ->
                            combined.contains(kw)
                        }
                        if (matchedFailHint != null) {
                            ZoyaIntruderSelfieManager.onLockscreenFailedHintDetected(
                                context = applicationContext,
                                matchedText = matchedFailHint
                            )
                        }
                    }
                }
            }
        }

        if (!shouldAutoClick) return
        val now = SystemClock.elapsedRealtime()
        if (now >= autoSendExpiresAtMs) {
            cancelWhatsAppAutoSend()
            return
        }
        if (now - autoSendRequestedAtMs < INITIAL_SETTLE_DELAY_MS) return

        val pkg = event.packageName?.toString()?.lowercase().orEmpty()
        if (pkg.contains("whatsapp") ||
            pkg.contains("orca") ||
            pkg.contains("facebook") ||
            pkg.contains("telegram") ||
            pkg.contains("mms") ||
            pkg.contains("messaging") ||
            pkg.contains("inputmethod") ||
            pkg.contains("keyboard") ||
            pkg.isEmpty()
        ) {
            tryAutoSendInWhatsApp()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun captureScreenJpeg(onResult: (ByteArray?) -> Unit) {
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                screenshotExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val hwBuffer = screenshot.hardwareBuffer
                            val colorSpace = screenshot.colorSpace
                            val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                            hwBuffer.close()
                            if (hwBitmap == null) {
                                onResult(null)
                                return
                            }
                            val swBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap.recycle()
                            if (swBitmap == null) {
                                onResult(null)
                                return
                            }
                            val maxDim = 640
                            val scale = minOf(
                                1f,
                                maxDim.toFloat() / maxOf(swBitmap.width, swBitmap.height).toFloat()
                            )
                            val scaled = if (scale < 1f) {
                                val w = (swBitmap.width * scale).toInt().coerceAtLeast(1)
                                val h = (swBitmap.height * scale).toInt().coerceAtLeast(1)
                                Bitmap.createScaledBitmap(swBitmap, w, h, true).also {
                                    if (it !== swBitmap) swBitmap.recycle()
                                }
                            } else {
                                swBitmap
                            }
                            val baos = ByteArrayOutputStream()
                            scaled.compress(Bitmap.CompressFormat.JPEG, 68, baos)
                            scaled.recycle()
                            onResult(baos.toByteArray())
                        } catch (_: Exception) {
                            onResult(null)
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        onResult(null)
                    }
                }
            )
        } catch (_: Exception) {
            onResult(null)
        }
    }

    private fun collectReadableTextNodes(
        node: AccessibilityNodeInfo,
        output: LinkedHashSet<String>
    ) {
        if (output.size >= 45) return
        if (node.isVisibleToUser) {
            val txt = node.text?.toString()?.trim().orEmpty()
            if (txt.length in 2..280) {
                output.add(txt)
            } else {
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                if (desc.length in 3..160) {
                    output.add(desc)
                }
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectReadableTextNodes(child, output)
            if (output.size >= 45) return
        }
    }

    internal fun tryAutoSendInWhatsApp() {
        if (!shouldAutoClick) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastClickAttemptAtMs < MIN_CLICK_GAP_MS) return

        val whatsappRoots = collectCandidateRoots(includeAllPackages = false)
        if (whatsappRoots.isEmpty()) return

        val sendButtonExists = whatsappRoots.any { hasSendButton(it) }
        if (clickAttemptsCount > 0 && !sendButtonExists) {
            Log.d(TAG, "Send button disappeared after click; message sent!")
            cancelWhatsAppAutoSend()
            return
        }

        for (root in whatsappRoots) {
            if (searchAndClickSendButton(root)) {
                lastClickAttemptAtMs = now
                clickAttemptsCount++
                Log.d(TAG, "Clicked Send button (attempt #$clickAttemptsCount)")
                if (clickAttemptsCount >= 3) {
                    cancelWhatsAppAutoSend()
                }
                return
            }
        }
    }

    private fun collectCandidateRoots(includeAllPackages: Boolean): List<AccessibilityNodeInfo> {
        val results = mutableListOf<AccessibilityNodeInfo>()
        fun isMessagingPkg(pkg: String): Boolean {
            return pkg.contains("whatsapp") ||
                pkg.contains("orca") ||
                pkg.contains("facebook") ||
                pkg.contains("mlite") ||
                pkg.contains("telegram") ||
                pkg.contains("mms") ||
                pkg.contains("messaging")
        }
        try {
            rootInActiveWindow?.let { activeRoot ->
                val pkg = activeRoot.packageName?.toString()?.lowercase().orEmpty()
                if (includeAllPackages || isMessagingPkg(pkg)) {
                    results.add(activeRoot)
                }
            }
        } catch (_: Exception) {
        }

        try {
            val allWindows = windows
            if (allWindows != null) {
                for (window in allWindows) {
                    val root = window.root ?: continue
                    val pkg = root.packageName?.toString()?.lowercase().orEmpty()
                    if (includeAllPackages || isMessagingPkg(pkg)) {
                        if (results.none { it == root }) {
                            results.add(root)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return results
    }

    private fun hasSendButton(root: AccessibilityNodeInfo): Boolean {
        return findSendButtonNode(root) != null
    }

    private fun searchAndClickSendButton(root: AccessibilityNodeInfo): Boolean {
        val targetNode = findSendButtonNode(root) ?: return false
        return performClick(targetNode)
    }

    private fun findSendButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val idsToTry = listOf(
            "com.whatsapp:id/send",
            "com.whatsapp:id/send_container",
            "com.whatsapp.w4b:id/send",
            "com.whatsapp.w4b:id/send_container",
            "com.facebook.orca:id/send_button",
            "com.facebook.mlite:id/send_button",
            "org.telegram.messenger:id/chat_send_button"
        )
        for (id in idsToTry) {
            try {
                val matches = root.findAccessibilityNodeInfosByViewId(id)
                if (!matches.isNullOrEmpty()) {
                    val visibleMatch = matches.firstOrNull { it.isVisibleToUser } ?: matches.first()
                    return visibleMatch
                }
            } catch (_: Exception) {
            }
        }

        val byTreeSearch = recursiveFindSendNode(root)
        if (byTreeSearch != null) return byTreeSearch

        return findSendButtonNextToInput(root)
    }

    private fun recursiveFindSendNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val className = node.className?.toString().orEmpty()
        val isEditText = className.contains("EditText", ignoreCase = true)

        if (!isEditText && node.isVisibleToUser) {
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            if (viewId.endsWith(":id/send") || viewId.endsWith(":id/send_container")) {
                return node
            }

            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            if (isSendDescription(desc)) {
                return node
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = recursiveFindSendNode(child)
            if (found != null) return found
        }
        return null
    }

    private fun isSendDescription(desc: String): Boolean {
        if (desc.isEmpty()) return false
        val exactMatches = setOf(
            "send",
            "send message",
            "পাঠান",
            "সেন্ড",
            "bheje",
            "bhejen",
            "भेजें",
            "بھیجیں",
            "enviar",
            "envio",
            "envoyer",
            "senden",
            "invia",
            "kirim",
            "gönder",
            "إرسال"
        )
        return desc in exactMatches || desc.startsWith("send ")
    }

    private fun findSendButtonNextToInput(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val editBoxes = mutableListOf<AccessibilityNodeInfo>()
        val clickableButtons = mutableListOf<AccessibilityNodeInfo>()
        collectInputAndButtons(root, editBoxes, clickableButtons)

        val activeEdit = editBoxes.firstOrNull { edit ->
            val viewId = edit.viewIdResourceName?.lowercase().orEmpty()
            val text = edit.text?.toString()?.trim().orEmpty()
            viewId.endsWith(":id/entry") || text.isNotEmpty()
        } ?: return null

        val editBounds = Rect()
        activeEdit.getBoundsInScreen(editBounds)
        if (editBounds.isEmpty) return null

        return clickableButtons
            .filter { btn ->
                val desc = btn.contentDescription?.toString()?.lowercase().orEmpty()
                val viewId = btn.viewIdResourceName?.lowercase().orEmpty()
                val isExcluded = desc.contains("voice") ||
                    desc.contains("audio") ||
                    desc.contains("camera") ||
                    desc.contains("attach") ||
                    desc.contains("emoji") ||
                    desc.contains("sticker") ||
                    viewId.contains("camera") ||
                    viewId.contains("attach") ||
                    viewId.contains("emoji") ||
                    viewId.contains("voice_note")

                if (isExcluded) {
                    false
                } else {
                    val b = Rect()
                    btn.getBoundsInScreen(b)
                    !b.isEmpty &&
                        b.centerX() >= editBounds.right - 20 &&
                        abs(b.centerY() - editBounds.centerY()) <= editBounds.height() + 90
                }
            }
            .maxByOrNull { btn ->
                val b = Rect()
                btn.getBoundsInScreen(b)
                b.centerX()
            }
    }

    private fun collectInputAndButtons(
        node: AccessibilityNodeInfo,
        editBoxes: MutableList<AccessibilityNodeInfo>,
        clickableButtons: MutableList<AccessibilityNodeInfo>
    ) {
        if (node.isVisibleToUser) {
            val className = node.className?.toString().orEmpty()
            if (className.contains("EditText", ignoreCase = true)) {
                editBoxes.add(node)
            } else if (
                node.isClickable &&
                (className.contains("ImageButton", ignoreCase = true) ||
                    className.contains("ImageView", ignoreCase = true) ||
                    className.contains("Button", ignoreCase = true) ||
                    className.contains("FrameLayout", ignoreCase = true))
            ) {
                clickableButtons.add(node)
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectInputAndButtons(child, editBoxes, clickableButtons)
        }
    }

    private fun performClick(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            Log.d(TAG, "ACTION_CLICK succeeded on node directly")
            return true
        }

        var parent = node.parent
        var depth = 0
        while (parent != null && depth < 5) {
            if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                Log.d(TAG, "ACTION_CLICK succeeded on parent at depth $depth")
                return true
            }
            parent = parent.parent
            depth++
        }

        if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            Log.d(TAG, "Forced ACTION_CLICK succeeded on node")
            return true
        }

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (!bounds.isEmpty) {
            val x = bounds.centerX().toFloat()
            val y = bounds.centerY().toFloat()
            if (dispatchGestureClick(x, y)) {
                Log.d(TAG, "Dispatched gesture click at ($x, $y)")
                return true
            }
        }

        return false
    }

    private fun scrollFirstScrollableNode(node: AccessibilityNodeInfo, action: Int): Boolean {
        if (node.isScrollable && node.performAction(action)) {
            return true
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (scrollFirstScrollableNode(child, action)) return true
        }
        return false
    }

    private fun findAndClickShutterNode(node: AccessibilityNodeInfo): Boolean {
        if (node.isVisibleToUser) {
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            val isShutter = viewId.contains("shutter") ||
                viewId.contains("capture") ||
                desc == "shutter" ||
                desc.contains("take photo") ||
                desc.contains("take picture") ||
                desc.contains("capture photo") ||
                desc.contains("ছবি তুলুন")
            if (isShutter && performClick(node)) {
                return true
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findAndClickShutterNode(child)) return true
        }
        return false
    }

    private fun findFirstEditableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isVisibleToUser) {
            val className = node.className?.toString().orEmpty()
            if (node.isEditable || className.contains("EditText", ignoreCase = true)) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstEditableNode(child)
            if (found != null) return found
        }
        return null
    }

    private fun clickPostOrCommentSubmit(node: AccessibilityNodeInfo): Boolean {
        val keywords = listOf("post", "send", "comment", "reply", "submit", "পাঠান", "পোস্ট")
        return findAndClickByDescriptionKeywords(node, keywords)
    }

    private fun findAndClickByDescriptionKeywords(
        node: AccessibilityNodeInfo,
        keywords: List<String>
    ): Boolean {
        if (node.isVisibleToUser) {
            val className = node.className?.toString().orEmpty()
            if (!className.contains("EditText", ignoreCase = true)) {
                val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
                if (keywords.any { kw -> desc == kw || text == kw || desc.startsWith("$kw ") }) {
                    if (performClick(node)) return true
                }
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findAndClickByDescriptionKeywords(child, keywords)) return true
        }
        return false
    }

    private val LOCKSCREEN_FAIL_KEYWORDS = listOf(
        "wrong pin",
        "incorrect pin",
        "wrong password",
        "incorrect password",
        "wrong pattern",
        "incorrect pattern",
        "not recognized",
        "didn't recognize",
        "couldn't verify",
        "too many attempts",
        "try again in",
        "ভুল পিন",
        "ভুল পাসওয়ার্ড"
    )

    override fun onInterrupt() {
        Log.d(TAG, "Accessibility Service Interrupted")
    }
}
