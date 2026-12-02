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
            val notification = sbn.notification ?: return
            if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
            val extras = notification.extras ?: return
            val isGroupConversation = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)

            var title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                ?: ""
            var text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                ?: ""

            // Prefer the latest MessagingStyle message when available (accurate sender + latest text on WhatsApp)
            @Suppress("DEPRECATION")
            val messagesArray = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (!messagesArray.isNullOrEmpty()) {
                val lastBundle = messagesArray.lastOrNull() as? android.os.Bundle
                val msgText = lastBundle?.getCharSequence("text")?.toString()?.trim().orEmpty()
                val msgSender = lastBundle?.getCharSequence("sender")?.toString()?.trim().orEmpty()
                if (msgText.isNotEmpty()) {
                    text = msgText
                }
                if (!isGroupConversation && msgSender.isNotEmpty() && title.isBlank()) {
                    title = msgSender
                }
                if (msgSender.equals("You", ignoreCase = true)) {
                    return
                }
            }

            // Capture Direct Reply Action (RemoteInput) if present so Zoya can reply in the background without opening the app
            val replyAction = notification.actions?.firstOrNull { action ->
                action.actionIntent != null && !action.remoteInputs.isNullOrEmpty()
            }

            if (title.isNotBlank() || text.isNotBlank()) {
                ZoyaSmartFeaturesManager.onNotificationObserved(
                    context = applicationContext,
                    packageName = pkg,
                    title = title,
                    text = text,
                    replyAction = replyAction,
                    isGroupConversation = isGroupConversation
                )
            }
        } catch (e: Exception) {
            Log.w("ZoyaNotifReader", "Failed to read notification: ${e.message}")
        }
    }
}
