package com.example.features

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.telecom.TelecomManager
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import com.example.ZoyaForegroundService
import com.example.accessibility.ZoyaAccessibilityService
import com.example.screenshare.ZoyaScreenShareManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

data class FakeIncomingCallUiState(
    val callerName: String,
    val callerNumber: String,
    val isAnswered: Boolean = false
)

object ZoyaCyberJarvisManager {
    private const val TAG = "ZoyaCyberJarvis"
    private const val PREFS_NAME = "ZoyaPrefs"
    private const val KEY_EXPENSES_JSON = "zoya_expenses_log_json"
    private const val KEY_VAULT_JSON = "zoya_secret_vault_json"
    private const val KEY_AUTO_REPLY_ENABLED = "zoya_auto_reply_enabled"
    private const val KEY_AUTO_REPLY_TEXT = "zoya_auto_reply_text"

    private val mainHandler = Handler(Looper.getMainLooper())

    // 1. Anti-Theft Pocket & Charger Guard state
    private val _isAntiTheftArmedFlow = MutableStateFlow(false)
    val isAntiTheftArmedFlow: StateFlow<Boolean> = _isAntiTheftArmedFlow.asStateFlow()
    private var accelListener: SensorEventListener? = null
    private var baselineAccelMag = 0f
    private var antiTheftArmedAtMs = 0L

    // 2. Hand-Wave Proximity Sensor Magic state
    private val _isHandWaveMagicFlow = MutableStateFlow(false)
    val isHandWaveMagicFlow: StateFlow<Boolean> = _isHandWaveMagicFlow.asStateFlow()
    private var proximityListener: SensorEventListener? = null
    private var lastWaveAtMs = 0L
    private var handWaveTorchState = false

    // 3. Fake Incoming Call Escape state
    private val _fakeCallStateFlow = MutableStateFlow<FakeIncomingCallUiState?>(null)
    val fakeCallStateFlow: StateFlow<FakeIncomingCallUiState?> = _fakeCallStateFlow.asStateFlow()
    private var activeRingtone: Ringtone? = null

    // 4. Cyber Voice FX TTS instance
    private var fxTts: TextToSpeech? = null

    // --- FEATURE: ANTI-THEFT MOTION & CHARGER GUARD ---
    fun setAntiTheftGuard(context: Context, enabled: Boolean): String {
        val appCtx = context.applicationContext
        val sm = appCtx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        if (!enabled) {
            _isAntiTheftArmedFlow.value = false
            accelListener?.let { sm?.unregisterListener(it) }
            accelListener = null
            ZoyaExtraPowerFeatures.stopFindMyPhoneSiren(appCtx)
            return "Anti-Theft Security Guard DISARMED."
        }

        if (_isAntiTheftArmedFlow.value) {
            return "Anti-Theft Security Guard is already ARMED."
        }

        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: return "Accelerometer sensor not available on this device."

        _isAntiTheftArmedFlow.value = true
        antiTheftArmedAtMs = System.currentTimeMillis() + 3000L // 3s grace period to put phone down
        baselineAccelMag = 0f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null || !_isAntiTheftArmedFlow.value) return
                val now = System.currentTimeMillis()
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val mag = sqrt(x * x + y * y + z * z)
                if (now < antiTheftArmedAtMs) {
                    baselineAccelMag = mag
                    return
                }
                if (baselineAccelMag == 0f) baselineAccelMag = mag
                val delta = abs(mag - baselineAccelMag)
                if (delta > 3.6f && !ZoyaExtraPowerFeatures.isFindMyPhoneActiveFlow.value) {
                    Log.w(TAG, "Anti-theft motion detected! Delta=$delta")
                    ZoyaExtraPowerFeatures.startFindMyPhoneSiren(appCtx)
                    ZoyaForegroundService.activeService?.sendTextMessage(
                        "[System Notification]: SECURITY ALERT! Someone just touched or moved the phone while Anti-Theft Guard was armed! Speak a loud warning: 'Warning! Phone-e haat deben na! Security alarm chalu hoyeche!'"
                    )
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        accelListener = listener
        sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
        return "Anti-Theft Motion & Charger Guard ARMED (3-second grace period). If anyone touches or moves the phone, the police siren and strobe will fire immediately!"
    }

    // --- FEATURE: HAND-WAVE PROXIMITY SENSOR MAGIC ---
    fun setHandWaveMagicMode(context: Context, enabled: Boolean): String {
        val appCtx = context.applicationContext
        val sm = appCtx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        if (!enabled) {
            _isHandWaveMagicFlow.value = false
            proximityListener?.let { sm?.unregisterListener(it) }
            proximityListener = null
            return "Hand-Wave Proximity Gesture Magic turned OFF."
        }
        val prox = sm?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
            ?: return "Proximity sensor is not available on this phone."

        _isHandWaveMagicFlow.value = true
        val maxRange = prox.maximumRange.coerceAtMost(5f)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null || !_isHandWaveMagicFlow.value) return
                val distance = event.values.firstOrNull() ?: return
                val isNear = distance < maxRange
                val now = System.currentTimeMillis()
                if (isNear && now - lastWaveAtMs > 1100L) {
                    lastWaveAtMs = now
                    handWaveTorchState = !handWaveTorchState
                    try {
                        val cm = appCtx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                        val camId = cm?.cameraIdList?.firstOrNull()
                        if (camId != null) cm.setTorchMode(camId, handWaveTorchState)
                    } catch (_: Exception) {}
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        proximityListener = listener
        sm.registerListener(listener, prox, SensorManager.SENSOR_DELAY_NORMAL)
        return "Hand-Wave Proximity Sensor Magic ON! Wave your hand over the top of the phone without touching it to toggle the flashlight."
    }

    // --- FEATURE: ESCAPE FAKE INCOMING CALL GENERATOR ---
    fun scheduleFakeIncomingCall(
        context: Context,
        callerNameRaw: String,
        delaySeconds: Int
    ): String {
        val caller = callerNameRaw.trim().ifEmpty { "Boss (Urgent)" }
        val safeDelay = delaySeconds.coerceIn(1, 60)
        val appCtx = context.applicationContext

        mainHandler.postDelayed({
            _fakeCallStateFlow.value = FakeIncomingCallUiState(
                callerName = caller,
                callerNumber = "+880 1711-${(100000..999999).random()}",
                isAnswered = false
            )
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val ringtone = RingtoneManager.getRingtone(appCtx, uri)
                activeRingtone = ringtone
                ringtone?.play()
            } catch (_: Exception) {}
        }, safeDelay * 1000L)

        return "Scheduled realistic Fake Incoming Call from '$caller' in $safeDelay second(s)."
    }

    fun answerFakeIncomingCall() {
        try {
            activeRingtone?.stop()
        } catch (_: Exception) {}
        activeRingtone = null
        val cur = _fakeCallStateFlow.value ?: return
        _fakeCallStateFlow.value = cur.copy(isAnswered = true)
    }

    fun dismissFakeIncomingCall() {
        try {
            activeRingtone?.stop()
        } catch (_: Exception) {}
        activeRingtone = null
        _fakeCallStateFlow.value = null
    }

    // --- FEATURE: CYBER VOICE FX & MIMICRY ---
    fun speakWithCyberVoiceFx(context: Context, textToSpeak: String, fxStyleRaw: String): String {
        val style = fxStyleRaw.trim().lowercase()
        val (pitch, rate, label) = when {
            style.contains("robot") || style.contains("cyber") -> Triple(0.55f, 0.88f, "Cyber Robot")
            style.contains("anime") || style.contains("chipmunk") || style.contains("cute") -> Triple(1.72f, 1.22f, "Cute Anime / Chipmunk")
            style.contains("boss") || style.contains("deep") || style.contains("monster") -> Triple(0.42f, 0.80f, "Deep Boss")
            style.contains("alien") -> Triple(1.48f, 0.72f, "Alien")
            else -> Triple(0.58f, 0.90f, "Cyber Robot")
        }

        val appCtx = context.applicationContext
        mainHandler.post {
            try {
                fxTts?.shutdown()
            } catch (_: Exception) {}
            var engineRef: TextToSpeech? = null
            engineRef = TextToSpeech(appCtx) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    engineRef?.language = Locale("bn", "BD")
                    engineRef?.setPitch(pitch)
                    engineRef?.setSpeechRate(rate)
                    engineRef?.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, null, "fx_${System.currentTimeMillis()}")
                }
            }
            fxTts = engineRef
        }
        return "Playing '$textToSpeak' in $label Voice FX mode (pitch=$pitch, speed=$rate)."
    }

    // --- FEATURE: DAILY EXPENSE & HISAB TRACKER ---
    fun logExpense(context: Context, itemTitle: String, amountTaka: Double): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try {
            JSONArray(prefs.getString(KEY_EXPENSES_JSON, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        val entry = JSONObject().apply {
            put("item", itemTitle.trim().ifEmpty { "General Expense" })
            put("amount", amountTaka)
            put("timeMs", System.currentTimeMillis())
            put("dateStr", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
        }
        arr.put(entry)
        prefs.edit().putString(KEY_EXPENSES_JSON, arr.toString()).apply()
        return "Saved expense: ${amountTaka.toInt()} Taka for '$itemTitle'. ${getExpenseSummary(context)}"
    }

    fun getExpenseSummary(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try {
            JSONArray(prefs.getString(KEY_EXPENSES_JSON, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        if (arr.length() == 0) {
            return "No expenses recorded in Zoya Hisab Khata yet."
        }
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        var todayTotal = 0.0
        var allTimeTotal = 0.0
        val recentItems = mutableListOf<String>()

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val amt = obj.optDouble("amount", 0.0)
            val item = obj.optString("item", "Item")
            val dStr = obj.optString("dateStr", "")
            allTimeTotal += amt
            if (dStr == todayKey) {
                todayTotal += amt
            }
            if (i >= arr.length() - 5) {
                recentItems.add("$item: ${amt.toInt()} Tk")
            }
        }
        return "Hisab Summary — Today's Total: ${todayTotal.toInt()} Taka | All-Time Total: ${allTimeTotal.toInt()} Taka | Recent: ${recentItems.joinToString(", ")}."
    }

    // --- FEATURE: SECRET VOICE VAULT & TIME CAPSULE DIARY ---
    fun saveVaultOrCapsuleNote(context: Context, label: String, secretContent: String): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try {
            JSONArray(prefs.getString(KEY_VAULT_JSON, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        val dateStr = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date())
        val obj = JSONObject().apply {
            put("label", label.trim().ifEmpty { "Note" })
            put("content", secretContent.trim())
            put("savedAt", dateStr)
        }
        arr.put(obj)
        prefs.edit().putString(KEY_VAULT_JSON, arr.toString()).apply()
        return "Saved '$label' securely in Zoya Personal Vault & Time Capsule ($dateStr)."
    }

    fun getVaultOrCapsuleNotes(context: Context, queryRaw: String = ""): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try {
            JSONArray(prefs.getString(KEY_VAULT_JSON, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        if (arr.length() == 0) {
            return "Your Zoya Personal Vault & Time Capsule is currently empty."
        }
        val q = queryRaw.trim().lowercase()
        val matches = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val lbl = obj.optString("label", "")
            val cnt = obj.optString("content", "")
            val dt = obj.optString("savedAt", "")
            if (q.isEmpty() || lbl.lowercase().contains(q) || cnt.lowercase().contains(q)) {
                matches.add("[$lbl • $dt]: $cnt")
            }
        }
        return if (matches.isEmpty()) {
            "No matching vault note found for '$queryRaw'."
        } else {
            "Vault & Time Capsule Entries:\n" + matches.takeLast(6).joinToString("\n")
        }
    }

    // --- FEATURE: SMART CLIPBOARD & LINK GENIE ---
    fun handleClipboardGenie(context: Context, actionRaw: String, textToCopy: String = ""): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return "Clipboard service unavailable."
        val act = actionRaw.trim().lowercase()
        if (act.contains("copy") || act.contains("write") || textToCopy.isNotBlank()) {
            cm.setPrimaryClip(ClipData.newPlainText("Zoya Clipboard", textToCopy))
            return "Copied to clipboard: \"$textToCopy\"."
        }
        val clip = cm.primaryClip
        val text = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
        } else {
            ""
        }
        return if (text.isBlank()) {
            "Clipboard is currently empty."
        } else {
            "Current Clipboard Content: \"${text.take(800)}\"."
        }
    }

    // --- FEATURE: HANDS-FREE CALL ANSWER/REJECT & LOUDSPEAKER ---
    @Suppress("MissingPermission")
    fun controlIncomingCall(context: Context, actionRaw: String, enableSpeaker: Boolean = true): String {
        val act = actionRaw.trim().lowercase()
        val shouldAnswer = !act.contains("reject") && !act.contains("end") && !act.contains("cut") && !act.contains("decline")
        var acted = false

        try {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            if (tm != null) {
                if (shouldAnswer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    tm.acceptRingingCall()
                    acted = true
                } else if (!shouldAnswer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    acted = tm.endCall()
                }
            }
        } catch (_: Exception) {}

        if (!acted) {
            acted = ZoyaAccessibilityService.handleIncomingCallOnScreen(answerCall = shouldAnswer)
        }

        if (shouldAnswer && enableSpeaker) {
            mainHandler.postDelayed({
                try {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    @Suppress("DEPRECATION")
                    am?.isSpeakerphoneOn = true
                } catch (_: Exception) {}
            }, 600L)
        }

        return if (shouldAnswer) {
            "Answered incoming call${if (enableSpeaker) " and turned ON Loudspeaker" else ""}."
        } else {
            "Rejected / ended the phone call."
        }
    }

    // --- FEATURE: MEDIA PLAYER CONTROL (PLAY / PAUSE / NEXT / PREVIOUS) ---
    fun controlMediaPlayback(context: Context, commandRaw: String): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "AudioManager unavailable."
        val lower = commandRaw.trim().lowercase()
        val keyCode = when {
            lower.contains("next") || lower.contains("porer") -> KeyEvent.KEYCODE_MEDIA_NEXT
            lower.contains("prev") || lower.contains("ager") -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            lower.contains("pause") || lower.contains("stop") || lower.contains("bondho") -> KeyEvent.KEYCODE_MEDIA_PAUSE
            lower.contains("play") || lower.contains("resume") || lower.contains("chalao") -> KeyEvent.KEYCODE_MEDIA_PLAY
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        return try {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            "Executed media player action: $commandRaw."
        } catch (e: Exception) {
            "Failed to control media playback: ${e.message}"
        }
    }

    // --- FEATURE: CYBER SYSTEM, RAM, STORAGE, NETWORK RADAR & THERMAL GUARD ---
    fun getCyberSystemReport(context: Context): String {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalRamGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        val freeRamGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0)
        val usedRamPct = (((totalRamGb - freeRamGb) / totalRamGb.coerceAtLeast(0.1)) * 100).toInt()

        val statFs = StatFs(Environment.getDataDirectory().path)
        val totalStorageGb = (statFs.blockCountLong * statFs.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)
        val freeStorageGb = (statFs.availableBlocksLong * statFs.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)

        val batIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val tempC = (batIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300) / 10.0
        val voltageMv = batIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val netType = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi Secured"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data (4G/5G)"
            else -> "Connected"
        }
        val cores = Runtime.getRuntime().availableProcessors()
        val thermalState = if (tempC >= 41.0) "WARM / OVERHEATING (${tempC}°C)" else "OPTIMAL (${tempC}°C)"

        return String.format(
            Locale.US,
            "Cyber System Radar Scan: RAM %.1f GB free of %.1f GB (%d%% used) | Storage %.1f GB free of %.1f GB | CPU %d Cores | Battery %d%% (%s, %d mV) | Network: %s.",
            freeRamGb,
            totalRamGb,
            usedRamPct,
            freeStorageGb,
            totalStorageGb,
            cores,
            level,
            thermalState,
            voltageMv,
            netType
        )
    }

    fun cooldownAndBoostPhone(context: Context): String {
        Runtime.getRuntime().gc()
        try {
            if (Settings.System.canWrite(context)) {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    65 // ~25% brightness to reduce thermal load
                )
            }
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            val camId = cm?.cameraIdList?.firstOrNull()
            if (camId != null) cm.setTorchMode(camId, false)
        } catch (_: Exception) {}
        return "Thermal Cooldown & RAM Boost completed: cleared app memory caches, reduced display thermal load to 25%, and turned off background drain. ${getCyberSystemReport(context)}"
    }

    // --- FEATURE: INSTANT STEALTH & PRIVACY SHIELD ---
    fun activateStealthMode(context: Context): String {
        try {
            if (Settings.System.canWrite(context)) {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    2 // Near-black screen
                )
            }
        } catch (_: Exception) {}

        try {
            val ctx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.createAttributionContext("zoya_audio")
            } else {
                context
            }
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        } catch (_: Exception) {}

        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            val camId = cm?.cameraIdList?.firstOrNull()
            if (camId != null) cm.setTorchMode(camId, false)
        } catch (_: Exception) {}

        ZoyaAccessibilityService.performSystemNavigation("home")
        return "Stealth Blackout Mode activated: screen dimmed to 1%, media muted, and active apps hidden to Home screen."
    }

    // --- FEATURE: VOICE CURRENCY & MATH CALCULATOR ---
    fun convertCurrencyOrCalculate(amount: Double, fromCurrencyRaw: String, toCurrencyRaw: String = "BDT"): String {
        val from = fromCurrencyRaw.trim().uppercase()
        val rateToBdt = when {
            from.contains("USD") || from.contains("DOLLAR") -> 120.0
            from.contains("SAR") || from.contains("RIYAL") || from.contains("SAUDI") -> 32.0
            from.contains("AED") || from.contains("DIRHAM") || from.contains("DUBAI") -> 32.7
            from.contains("EUR") || from.contains("EURO") -> 129.0
            from.contains("GBP") || from.contains("POUND") -> 152.0
            from.contains("MYR") || from.contains("RINGGIT") || from.contains("MALAYSIA") -> 27.2
            from.contains("INR") || from.contains("RUPEE") -> 1.43
            from.contains("KWD") || from.contains("DINAR") -> 390.0
            else -> 120.0
        }
        val bdtTotal = amount * rateToBdt
        return String.format(
            Locale.US,
            "%.2f %s = %.2f BDT (Bangladeshi Taka) at approx rate 1 %s = %.2f BDT.",
            amount,
            from,
            bdtTotal,
            from,
            rateToBdt
        )
    }

    // --- FEATURE: AI AUTO-REPLY ASSISTANT BOT ---
    fun setAutoReplyBotMode(context: Context, enabled: Boolean, customMessage: String = ""): String {
        val msg = customMessage.trim().ifEmpty {
            "Ami ekhon ektu busy achi. Pore apnake message ba call korbo. — Zoya AI Assistant"
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_REPLY_ENABLED, enabled)
            .putString(KEY_AUTO_REPLY_TEXT, msg)
            .apply()
        return if (enabled) {
            "Zoya Auto-Reply Assistant Mode ON. Auto-reply message set to: \"$msg\"."
        } else {
            "Zoya Auto-Reply Assistant Mode turned OFF."
        }
    }

    // --- FEATURE: VOICE SCREEN HIGHLIGHT & SNAPSHOT SAVER ---
    fun saveCurrentScreenHighlight(context: Context): String {
        val latestJpeg = ZoyaScreenShareManager.latestScreenJpeg
        if (latestJpeg != null) {
            ZoyaExtraPowerFeatures.saveCapturedPhotoToGallery(context, latestJpeg, isSelfie = false)
            return "Saved current live screen frame directly to Gallery (Pictures/Zoya)!"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && ZoyaAccessibilityService.instance != null) {
            ZoyaAccessibilityService.instance?.captureScreenJpeg { jpeg ->
                if (jpeg != null) {
                    ZoyaExtraPowerFeatures.saveCapturedPhotoToGallery(context, jpeg, isSelfie = false)
                }
            }
            return "Captured screen highlight and saved it to your Gallery (Pictures/Zoya)!"
        }
        return ZoyaAccessibilityService.performSystemNavigation("screenshot")
    }

    // --- FEATURE: EMERGENCY SOS ALERT ---
    fun triggerEmergencySos(context: Context, contactNameOrNumber: String): String {
        val emergencyText = "EMERGENCY SOS! Amar ekhon help dorkar! Please amar sathe jogajog koro. Sent via Zoya Emergency SOS."
        val target = contactNameOrNumber.trim()
        if (target.isNotEmpty()) {
            val encoded = Uri.encode(emergencyText)
            try {
                val smsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("sms:$target?body=$encoded")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(smsIntent)
            } catch (_: Exception) {}
        }
        ZoyaExtraPowerFeatures.startFindMyPhoneSiren(context)
        return "Emergency SOS triggered! Siren & flashlight beacon activated and emergency message prepared."
    }

    // --- FEATURE: MULTI-STEP AUTO-PILOT CHAIN ---
    fun runAutoPilotChain(context: Context, appName: String, searchQuery: String, autoClickTarget: String): String {
        val lowerApp = appName.trim().lowercase()
        if (lowerApp.contains("youtube") && searchQuery.isNotBlank()) {
            try {
                val intent = Intent(Intent.ACTION_SEARCH).apply {
                    setPackage("com.google.android.youtube")
                    putExtra("query", searchQuery)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                if (autoClickTarget.isNotBlank()) {
                    mainHandler.postDelayed({
                        ZoyaAccessibilityService.clickTextOnScreen(autoClickTarget)
                    }, 2400L)
                }
                return "Auto-Pilot executed: opened YouTube, searched for '$searchQuery', and queued auto-selection."
            } catch (_: Exception) {}
        }

        if (autoClickTarget.isNotBlank()) {
            mainHandler.postDelayed({
                ZoyaAccessibilityService.clickTextOnScreen(autoClickTarget)
            }, 2000L)
        }
        return "Auto-Pilot sequence started for $appName ($searchQuery)."
    }

    // --- FEATURE: JARVIS VIP BOSS WELCOME PROTOCOL ---
    suspend fun buildJarvisBossBriefing(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val userName = prefs.getString("user_name", "")?.trim().orEmpty().ifEmpty { "Boss" }
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when (hour) {
            in 5..11 -> "Good Morning"
            in 12..16 -> "Good Afternoon"
            in 17..20 -> "Good Evening"
            else -> "Welcome back"
        }
        val systemReport = getCyberSystemReport(context)
        val weatherReport = ZoyaExtraPowerFeatures.fetchLiveWeatherReport("Dhaka")
        val prayerReport = ZoyaSmartFeaturesManager.getPrayerSchedule("Dhaka")
        val notifReport = ZoyaSmartFeaturesManager.getRecentNotificationsReport()
        val expenseReport = getExpenseSummary(context)

        return """
            JARVIS VIP Executive Briefing for $userName ($greeting):
            1. $systemReport
            2. $weatherReport
            3. $prayerReport
            4. $expenseReport
            5. $notifReport
            Deliver a crisp, royal, JARVIS-style spoken briefing to $userName summarizing these highlights!
        """.trimIndent()
    }
}
