package com.example.features

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.ZoyaForegroundService
import com.example.live.ZoyaState
import com.example.notifications.ZoyaNotificationHelper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

data class CapturedAppNotification(
    val appLabel: String,
    val packageName: String,
    val senderOrTitle: String,
    val messageText: String,
    val timestampMs: Long
)

data class ObservedChatMessage(
    val isFromOwner: Boolean,
    val text: String,
    val senderLabel: String = "",
    val timestampMs: Long = 0L
)

data class CachedDirectReplyAction(
    val appLabel: String,
    val packageName: String,
    val senderName: String,
    val action: android.app.Notification.Action,
    val timestampMs: Long
)

data class ScheduledVoiceReminder(
    val id: Long,
    val title: String,
    val triggerAtMs: Long
)

object ZoyaSmartFeaturesManager {
    private const val TAG = "ZoyaSmartFeatures"
    private const val PREFS_NAME = "ZoyaPrefs"
    private const val KEY_VOICE_NOTIF_READER = "voice_notif_reader_enabled"
    private const val KEY_BATTERY_VOICE_ALERT = "battery_voice_alert_enabled"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val recentNotifications = CopyOnWriteArrayList<CapturedAppNotification>()
    private val directReplyActions = CopyOnWriteArrayList<CachedDirectReplyAction>()
    private val activeReminders = CopyOnWriteArrayList<ScheduledVoiceReminder>()

    @Volatile
    private var lastAnnouncedNotifSignature = ""

    @Volatile
    private var lastAnnouncedNotifAtMs = 0L

    @Volatile
    private var lastFullBatteryAlertMs = 0L

    @Volatile
    private var lastLowBatteryAlertMs = 0L

    @Volatile
    private var lastPowerConnectToggleMs = 0L

    private var batteryReceiver: BroadcastReceiver? = null

    fun isVoiceNotificationReaderEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_VOICE_NOTIF_READER, true)
    }

    fun setVoiceNotificationReaderEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_VOICE_NOTIF_READER, enabled)
            .apply()
    }

    fun isBatteryVoiceAlertEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_BATTERY_VOICE_ALERT, true)
    }

    fun setBatteryVoiceAlertEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BATTERY_VOICE_ALERT, enabled)
            .apply()
    }

    fun onNotificationObserved(
        context: Context,
        packageName: String,
        title: String,
        text: String,
        replyAction: android.app.Notification.Action? = null,
        isGroupConversation: Boolean = false,
        conversationMessages: List<ObservedChatMessage> = emptyList(),
        isLatestFromOwner: Boolean = false
    ) {
        val pkgLower = packageName.lowercase()
        if (pkgLower == context.packageName.lowercase() || pkgLower == "android" || pkgLower == "com.android.systemui") {
            return
        }

        val cleanTitle = title.trim()
        val cleanText = text.trim()
        if (cleanTitle.isEmpty() && cleanText.isEmpty()) return

        // Intercept Phone ⇄ Phone Remote Control commands (#ZOYA-CMD:<PIN>:<ACTION>:<PARAM>)
        if (!isLatestFromOwner && ZoyaRemoteBluetoothLightManager.onIncomingMessageInspectForRemoteControl(context, cleanTitle, cleanText)) {
            return
        }

        // Ignore generic ongoing summaries like "Checking for new messages" or "2 messages from 2 chats"
        val lowerCombined = "$cleanTitle $cleanText".lowercase()
        if (lowerCombined.contains("checking for new messages") ||
            lowerCombined.contains("whatsapp web is currently active") ||
            lowerCombined.contains("backup in progress")
        ) {
            return
        }

        val appLabel = when {
            pkgLower.contains("whatsapp") -> "WhatsApp"
            pkgLower.contains("mms") || pkgLower.contains("messaging") || pkgLower.contains("sms") -> "SMS"
            pkgLower.contains("orca") || pkgLower.contains("facebook") || pkgLower.contains("mlite") -> "Messenger"
            pkgLower.contains("telegram") -> "Telegram"
            pkgLower.contains("dialer") || pkgLower.contains("incallui") || pkgLower.contains("telecom") || pkgLower.contains("phone") -> "Phone Call"
            pkgLower.contains("instagram") -> "Instagram"
            else -> packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }

        val now = System.currentTimeMillis()
        if (replyAction != null && cleanTitle.isNotEmpty()) {
            directReplyActions.removeAll {
                it.senderName.equals(cleanTitle, ignoreCase = true) && it.appLabel.equals(appLabel, ignoreCase = true)
            }
            directReplyActions.add(
                0,
                CachedDirectReplyAction(
                    appLabel = appLabel,
                    packageName = packageName,
                    senderName = cleanTitle,
                    action = replyAction,
                    timestampMs = now
                )
            )
            while (directReplyActions.size > 25) {
                directReplyActions.removeAt(directReplyActions.size - 1)
            }
        }

        // Always record observed chat turns (including owner replies & pre-auto-reply history) for 5-10 msg Gemini context
        if (cleanTitle.isNotEmpty() && appLabel in ZoyaAutoReplyManager.SUPPORTED_APPS) {
            ZoyaAutoReplyManager.recordObservedConversationContext(
                context = context,
                appLabel = appLabel,
                senderOrTitle = cleanTitle,
                conversationMessages = conversationMessages,
                fallbackLatestText = cleanText,
                isLatestFromOwner = isLatestFromOwner,
                isGroupConversation = isGroupConversation
            )
        }

        if (isLatestFromOwner) {
            return
        }

        val signature = "$appLabel|$cleanTitle|$cleanText"
        if (signature == lastAnnouncedNotifSignature && (now - lastAnnouncedNotifAtMs) < 7_000L) {
            return
        }
        lastAnnouncedNotifSignature = signature
        lastAnnouncedNotifAtMs = now

        val entry = CapturedAppNotification(
            appLabel = appLabel,
            packageName = packageName,
            senderOrTitle = cleanTitle.ifEmpty { appLabel },
            messageText = cleanText,
            timestampMs = now
        )
        recentNotifications.add(0, entry)
        while (recentNotifications.size > 15) {
            recentNotifications.removeAt(recentNotifications.size - 1)
        }

        // Background WhatsApp / Chat Auto-Reply (works even when screen is off or Zoya voice is sleeping)
        ZoyaAutoReplyManager.handleIncomingNotification(
            context = context,
            appLabel = appLabel,
            packageName = packageName,
            senderOrTitle = entry.senderOrTitle,
            messageText = entry.messageText,
            replyAction = replyAction,
            isGroupConversation = isGroupConversation
        )

        // Auto voice announcement for important communication apps when Zoya is live and listening
        val isPriorityCommApp = appLabel in setOf("WhatsApp", "SMS", "Messenger", "Telegram", "Phone Call")
        if (isPriorityCommApp && isVoiceNotificationReaderEnabled(context)) {
            val activeService = ZoyaForegroundService.activeService
            if (activeService != null && ZoyaForegroundService.currentState == ZoyaState.LISTENING) {
                val prompt = if (appLabel == "Phone Call") {
                    "[System Notification]: Incoming Phone Call from '${entry.senderOrTitle}' (${entry.messageText}). Announce the caller's name out loud to the user immediately in 1 short sentence."
                } else {
                    "[System Notification]: New $appLabel message arrived from '${entry.senderOrTitle}': \"${entry.messageText}\". Tell the user out loud who sent the message and read what it says in 1-2 short sentences."
                }
                activeService.sendTextMessage(prompt)
            }
        }
    }

    /**
     * Attempts to send a 100% background reply via Notification RemoteInput (without opening WhatsApp/Messenger/Telegram).
     * Returns a non-null confirmation message if sent in the background, or null if no active reply action is cached.
     */
    fun trySendBackgroundDirectReply(
        context: Context,
        recipientQuery: String,
        messageText: String,
        preferredPlatform: String = ""
    ): String? {
        if (messageText.isBlank() || directReplyActions.isEmpty()) return null
        val cleanRecipient = recipientQuery.trim().lowercase()
        val platformLower = preferredPlatform.trim().lowercase()

        val platformFiltered = if (platformLower.isEmpty() || platformLower == "auto") {
            directReplyActions.toList()
        } else {
            directReplyActions.filter { cached ->
                when {
                    platformLower.contains("whatsapp") -> cached.appLabel.equals("WhatsApp", ignoreCase = true)
                    platformLower.contains("messenger") || platformLower.contains("fb") -> cached.appLabel.equals("Messenger", ignoreCase = true)
                    platformLower.contains("telegram") -> cached.appLabel.equals("Telegram", ignoreCase = true)
                    platformLower.contains("instagram") -> cached.appLabel.equals("Instagram", ignoreCase = true)
                    platformLower.contains("sms") -> cached.appLabel.equals("SMS", ignoreCase = true)
                    else -> true
                }
            }.ifEmpty { directReplyActions.toList() }
        }

        val target = if (cleanRecipient.isEmpty() ||
            cleanRecipient in setOf("last", "reply", "him", "her", "odom", "take", "oke", "tare")
        ) {
            platformFiltered.firstOrNull()
        } else {
            platformFiltered.firstOrNull { it.senderName.lowercase() == cleanRecipient }
                ?: platformFiltered.firstOrNull {
                    it.senderName.lowercase().contains(cleanRecipient) ||
                        cleanRecipient.contains(it.senderName.lowercase())
                }
        } ?: return null

        val remoteInputs = target.action.remoteInputs ?: return null
        val pendingIntent = target.action.actionIntent ?: return null
        return try {
            val fillInIntent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            val bundle = android.os.Bundle()
            for (remoteInput in remoteInputs) {
                bundle.putCharSequence(remoteInput.resultKey, messageText)
            }
            android.app.RemoteInput.addResultsToIntent(remoteInputs, fillInIntent, bundle)
            pendingIntent.send(context, 0, fillInIntent)
            ZoyaAutoReplyManager.recordOutgoingDirectReply(
                context = context,
                appLabel = target.appLabel,
                senderName = target.senderName,
                replyText = messageText
            )
            "Sent ${target.appLabel} message to '${target.senderName}' directly in the background without opening the app: \"$messageText\"."
        } catch (e: Exception) {
            Log.w(TAG, "Background RemoteInput reply failed: ${e.message}")
            null
        }
    }

    fun getAvailableDirectReplyContacts(): List<Pair<String, String>> {
        return directReplyActions.map { it.senderName to it.appLabel }.distinct()
    }

    fun getRecentNotificationsReport(): String {
        if (recentNotifications.isEmpty()) {
            return "No recent WhatsApp, SMS, or call notifications received since Zoya started."
        }
        val fmt = SimpleDateFormat("hh:mm a", Locale.getDefault())
        return buildString {
            appendLine("Latest Notifications (${recentNotifications.size.coerceAtMost(6)}):")
            recentNotifications.take(6).forEachIndexed { idx, item ->
                val timeStr = fmt.format(Date(item.timestampMs))
                appendLine("${idx + 1}. [${item.appLabel} at $timeStr] From ${item.senderOrTitle}: ${item.messageText}")
            }
        }.trim()
    }

    fun scheduleVoiceReminder(context: Context, title: String, minutesFromNow: Int): String {
        val safeMinutes = minutesFromNow.coerceIn(1, 24 * 60)
        val triggerAtMs = System.currentTimeMillis() + safeMinutes * 60_000L
        val reminderId = System.currentTimeMillis()
        val reminder = ScheduledVoiceReminder(
            id = reminderId,
            title = title.ifBlank { "Reminder" },
            triggerAtMs = triggerAtMs
        )
        activeReminders.add(reminder)

        val appCtx = context.applicationContext
        mainHandler.postDelayed({
            activeReminders.removeAll { it.id == reminderId }
            postReminderSystemNotification(
                context = appCtx,
                notificationId = (reminderId % 100000).toInt() + 5000,
                title = "Zoya Reminder: ${reminder.title}",
                message = "Apnar reminder er somoy hoye geche: ${reminder.title}"
            )
            val service = ZoyaForegroundService.activeService
            if (service != null && ZoyaForegroundService.currentState != ZoyaState.IDLE) {
                service.sendTextMessage(
                    "[System Notification]: A scheduled voice reminder is due right now! Task: '${reminder.title}'. Speak out loud warmly to remind the user about '${reminder.title}'."
                )
            }
        }, safeMinutes * 60_000L)

        val fmt = SimpleDateFormat("hh:mm a", Locale.getDefault())
        val triggerTimeText = fmt.format(Date(triggerAtMs))
        return "Voice reminder set for '$title' in $safeMinutes minute(s) (at $triggerTimeText). I will announce it out loud when due."
    }

    private fun postReminderSystemNotification(
        context: Context,
        notificationId: Int,
        title: String,
        message: String
    ) {
        if (!ZoyaNotificationHelper.canPostSystemNotifications(context)) return
        try {
            ZoyaNotificationHelper.ensureUpdatesChannel(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
            val notification = androidx.core.app.NotificationCompat.Builder(
                context,
                ZoyaNotificationHelper.UPDATES_CHANNEL_ID
            )
                .setSmallIcon(com.example.R.mipmap.ic_launcher_round)
                .setContentTitle(title)
                .setContentText(message)
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            nm.notify(notificationId, notification)
        } catch (_: Exception) {}
    }

    fun setSystemAlarm(context: Context, hour24: Int, minute: Int, label: String): String {
        val safeHour = hour24.coerceIn(0, 23)
        val safeMin = minute.coerceIn(0, 59)
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, safeHour)
                putExtra(AlarmClock.EXTRA_MINUTES, safeMin)
                putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "Zoya Alarm" })
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            val amPm = if (safeHour >= 12) "PM" else "AM"
            val hour12 = when {
                safeHour == 0 -> 12
                safeHour > 12 -> safeHour - 12
                else -> safeHour
            }
            val minPadded = safeMin.toString().padStart(2, '0')
            "Alarm set for $hour12:$minPadded $amPm (${label.ifBlank { "Zoya Alarm" }})."
        } catch (e: Exception) {
            "Failed to set system alarm: ${e.message}"
        }
    }

    private data class PrayerBaseline(
        val fajr: Int,
        val sunrise: Int,
        val dhuhr: Int,
        val asr: Int,
        val maghrib: Int,
        val isha: Int
    )

    fun getPrayerSchedule(cityRaw: String): String {
        val city = cityRaw.trim().ifEmpty { "Dhaka" }
        val lower = city.lowercase()
        // Minute offset relative to Dhaka standard prayer schedule
        val offsetMin = when {
            lower.contains("chittagong") || lower.contains("chattogram") -> -6
            lower.contains("sylhet") -> -6
            lower.contains("rajshahi") -> +6
            lower.contains("khulna") -> +3
            lower.contains("barisal") || lower.contains("barishal") -> 0
            lower.contains("rangpur") -> +4
            lower.contains("kolkata") || lower.contains("west bengal") -> -18
            lower.contains("delhi") -> +32
            lower.contains("mumbai") -> +48
            else -> 0
        }

        val cal = Calendar.getInstance()
        val month = cal.get(Calendar.MONTH) + 1 // 1..12

        // Seasonal baseline in minutes from midnight (Dhaka standard Hanafi/Islamic Foundation approx)
        val base = when (month) {
            1 -> PrayerBaseline(322, 402, 728, 975, 1052, 1130)
            2 -> PrayerBaseline(310, 388, 731, 995, 1074, 1150)
            3 -> PrayerBaseline(282, 360, 726, 1005, 1090, 1166)
            4 -> PrayerBaseline(250, 332, 718, 1005, 1102, 1182)
            5 -> PrayerBaseline(225, 314, 716, 1008, 1116, 1200)
            6 -> PrayerBaseline(218, 311, 720, 1015, 1127, 1212)
            7 -> PrayerBaseline(228, 320, 725, 1018, 1126, 1210)
            8 -> PrayerBaseline(246, 334, 722, 1006, 1105, 1185)
            9 -> PrayerBaseline(262, 345, 713, 982, 1076, 1152)
            10 -> PrayerBaseline(278, 356, 704, 955, 1046, 1122)
            11 -> PrayerBaseline(296, 375, 706, 945, 1032, 1110)
            else -> PrayerBaseline(314, 394, 716, 955, 1036, 1116)
        }

        fun formatMinutes(totalMin: Int): String {
            val adj = (totalMin + offsetMin).coerceIn(0, 24 * 60 - 1)
            val h24 = adj / 60
            val m = adj % 60
            val amPm = if (h24 >= 12) "PM" else "AM"
            val h12 = when {
                h24 == 0 -> 12
                h24 > 12 -> h24 - 12
                else -> h24
            }
            return "$h12:${m.toString().padStart(2, '0')} $amPm"
        }

        val dateStr = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())
        return """
            Today's Prayer / Namaz Schedule for $city ($dateStr):
            - Fajr (ফজর): ${formatMinutes(base.fajr)} (Sunrise: ${formatMinutes(base.sunrise)})
            - Dhuhr (যোহর): ${formatMinutes(base.dhuhr)}
            - Asr (আসর): ${formatMinutes(base.asr)}
            - Maghrib / Iftar (মাগরিব): ${formatMinutes(base.maghrib)}
            - Isha (এশা): ${formatMinutes(base.isha)}
        """.trimIndent()
    }

    fun getBatteryStatusReport(context: Context): String {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return "Unable to read battery status."
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = ((level * 100f) / scale).toInt()
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val tempC = tempTenths / 10.0
        val stateLabel = when {
            status == BatteryManager.BATTERY_STATUS_FULL || pct >= 100 -> "Full (100%)"
            isCharging -> "Charging"
            else -> "On Battery"
        }
        return "Battery is at $pct% ($stateLabel, Temperature: ${tempC}°C)."
    }

    fun registerBatteryMonitor(context: Context) {
        if (batteryReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val now = System.currentTimeMillis()
                when (intent.action) {
                    Intent.ACTION_POWER_CONNECTED -> {
                        if (now - lastPowerConnectToggleMs > 5_000L) {
                            lastPowerConnectToggleMs = now
                            val animEnabled = com.example.overlay.ZoyaChargingAnimationManager.isEnabled(ctx)
                            if (animEnabled) {
                                com.example.overlay.ZoyaChargingAnimationManager.onPowerConnected(ctx)
                            } else if (isBatteryVoiceAlertEnabled(ctx)) {
                                val service = ZoyaForegroundService.activeService
                                if (service != null && ZoyaForegroundService.currentState == ZoyaState.LISTENING) {
                                    val report = getBatteryStatusReport(ctx)
                                    service.sendTextMessage(
                                        "[System Notification]: Charger was just plugged in! ($report). Give a cute, short 1-sentence voice alert to the user confirming the phone is now charging."
                                    )
                                }
                            }
                        }
                    }
                    Intent.ACTION_POWER_DISCONNECTED -> {
                        com.example.overlay.ZoyaChargingAnimationManager.dismiss()
                        if (isBatteryVoiceAlertEnabled(ctx) && now - lastPowerConnectToggleMs > 8_000L) {
                            lastPowerConnectToggleMs = now
                            val service = ZoyaForegroundService.activeService
                            if (service != null && ZoyaForegroundService.currentState == ZoyaState.LISTENING) {
                                val report = getBatteryStatusReport(ctx)
                                service.sendTextMessage(
                                    "[System Notification]: Charger was unplugged ($report). Briefly mention it in 1 short sentence."
                                )
                            }
                        }
                    }
                    Intent.ACTION_BATTERY_CHANGED -> {
                        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                        val pct = ((level * 100f) / scale).toInt()
                        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                            status == BatteryManager.BATTERY_STATUS_FULL

                        if (pct >= 100 && isCharging && (now - lastFullBatteryAlertMs) > 15 * 60_000L) {
                            lastFullBatteryAlertMs = now
                            if (com.example.overlay.ZoyaChargingAnimationManager.isEnabled(ctx)) {
                                com.example.overlay.ZoyaChargingAnimationManager.onBatteryFull(ctx)
                            } else if (isBatteryVoiceAlertEnabled(ctx)) {
                                val service = ZoyaForegroundService.activeService
                                if (service != null && ZoyaForegroundService.currentState == ZoyaState.LISTENING) {
                                    service.sendTextMessage(
                                        "[System Notification]: Phone battery has reached 100% Full Charge! Tell the user warmly to unplug the charger."
                                    )
                                }
                            }
                        } else if (pct in 1..20 && !isCharging && isBatteryVoiceAlertEnabled(ctx) && (now - lastLowBatteryAlertMs) > 15 * 60_000L) {
                            lastLowBatteryAlertMs = now
                            val service = ZoyaForegroundService.activeService
                            if (service != null && ZoyaForegroundService.currentState == ZoyaState.LISTENING) {
                                service.sendTextMessage(
                                    "[System Notification]: Phone battery is low ($pct%)! Remind the user kindly to plug in their charger."
                                )
                            }
                        }
                    }
                }
            }
        }
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            context.registerReceiver(receiver, filter)
            batteryReceiver = receiver
        } catch (e: Exception) {
            Log.w(TAG, "Could not register battery receiver: ${e.message}")
        }
    }

    fun unregisterBatteryMonitor(context: Context) {
        val receiver = batteryReceiver ?: return
        batteryReceiver = null
        try {
            context.unregisterReceiver(receiver)
        } catch (_: Exception) {}
    }

    fun executeSmartRoutine(context: Context, routineNameRaw: String): String {
        val lower = routineNameRaw.trim().lowercase()
        val actionsDone = mutableListOf<String>()

        fun applyVolumePercent(percent: Int) {
            try {
                val ctx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.createAttributionContext("zoya_audio")
                } else {
                    context
                }
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val target = (maxVol * percent.coerceIn(0, 100)) / 100
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                actionsDone.add("Media volume set to $percent%")
            } catch (_: Exception) {}
        }

        fun applyBrightnessPercent(percent: Int) {
            try {
                if (Settings.System.canWrite(context)) {
                    val value = (percent.coerceIn(5, 100) * 255) / 100
                    Settings.System.putInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                    Settings.System.putInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS,
                        value
                    )
                    actionsDone.add("Screen brightness set to $percent%")
                }
            } catch (_: Exception) {}
        }

        fun turnOffTorchIfOn() {
            try {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val camId = cm.cameraIdList.firstOrNull() ?: return
                cm.setTorchMode(camId, false)
                actionsDone.add("Flashlight turned off")
            } catch (_: Exception) {}
        }

        return when {
            lower.contains("night") || lower.contains("sleep") || lower.contains("ghum") -> {
                applyBrightnessPercent(12)
                applyVolumePercent(15)
                turnOffTorchIfOn()
                setSystemAlarm(context, 7, 0, "Good Morning from Zoya")
                actionsDone.add("Morning alarm set for 7:00 AM")
                "Good Night Routine activated: ${actionsDone.joinToString(", ")}."
            }
            lower.contains("morning") || lower.contains("sokal") -> {
                applyBrightnessPercent(75)
                applyVolumePercent(70)
                val battery = getBatteryStatusReport(context)
                val prayers = getPrayerSchedule("Dhaka")
                "Good Morning Routine activated: ${actionsDone.joinToString(", ")}. $battery. $prayers"
            }
            lower.contains("namaz") || lower.contains("prayer") || lower.contains("mosque") -> {
                applyVolumePercent(0)
                applyBrightnessPercent(30)
                turnOffTorchIfOn()
                "Namaz / Prayer Silence Routine activated: ${actionsDone.joinToString(", ")}. Phone is now silent for prayer."
            }
            lower.contains("study") || lower.contains("focus") || lower.contains("porashona") -> {
                applyVolumePercent(10)
                applyBrightnessPercent(60)
                "Study & Focus Routine activated: ${actionsDone.joinToString(", ")}."
            }
            lower.contains("outdoor") || lower.contains("bahire") -> {
                applyBrightnessPercent(100)
                applyVolumePercent(95)
                "Outdoor Mode Routine activated: ${actionsDone.joinToString(", ")}."
            }
            else -> {
                applyBrightnessPercent(50)
                applyVolumePercent(50)
                "Balanced Routine activated: ${actionsDone.joinToString(", ")}."
            }
        }
    }
}
