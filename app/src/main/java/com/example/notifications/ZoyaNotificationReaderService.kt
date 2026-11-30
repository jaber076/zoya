package com.example.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.features.ZoyaSmartFeaturesManager

class ZoyaNotificationReaderService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null || sbn.isOngoing) return
        try {
            val pkg = sbn.packageName ?: return
            val extras = sbn.notification?.extras ?: return
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                ?: ""
            val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                ?: ""
            if (title.isNotBlank() || text.isNotBlank()) {
                ZoyaSmartFeaturesManager.onNotificationObserved(
                    context = applicationContext,
                    packageName = pkg,
                    title = title,
                    text = text
                )
            }
        } catch (e: Exception) {
            Log.w("ZoyaNotifReader", "Failed to read notification: ${e.message}")
        }
    }
}
