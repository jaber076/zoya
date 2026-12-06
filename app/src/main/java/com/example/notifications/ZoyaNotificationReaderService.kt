package com.example.notifications

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.features.ObservedChatMessage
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
            val selfDisplayName = extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)
                ?.toString()?.trim().orEmpty()

            var title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
                ?.toString()?.trim()?.takeIf { it.isNotEmpty() && !isGroupConversation }
                ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                ?: ""
            title = title
                .replace(Regex("\\s*\\(\\d+\\s+(?:new\\s+)?messages?\\)$", RegexOption.IGNORE_CASE), "")
                .trim()
            var text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                ?: ""

            val observedMessages = mutableListOf<ObservedChatMessage>()
            var isLatestFromOwner = false

            // Extract up to the last 10 MessagingStyle messages (preserving owner vs contact turns)
            @Suppress("DEPRECATION")
            val messagesArray = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (!messagesArray.isNullOrEmpty()) {
                val parsedRaw = messagesArray.mapNotNull { item ->
                    val bundle = item as? Bundle ?: return@mapNotNull null
                    val msgText = bundle.getCharSequence("text")?.toString()?.trim().orEmpty()
                    if (msgText.isEmpty()) return@mapNotNull null
                    var msgSender = bundle.getCharSequence("sender")?.toString()?.trim().orEmpty()
                    if (msgSender.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        @Suppress("DEPRECATION")
                        val person = bundle.getParcelable<android.app.Person>("sender_person")
                        msgSender = person?.name?.toString()?.trim().orEmpty()
                    }
                    val msgTime = bundle.getLong("time", 0L)
                    Triple(msgSender, msgText, msgTime)
                }

                val hasExplicitNamedSender = parsedRaw.any { it.first.isNotEmpty() }
                var latestNonOwnerSender = ""
                for ((msgSender, msgText, msgTime) in parsedRaw.takeLast(10)) {
                    val isOwner = msgSender.equals("You", ignoreCase = true) ||
                        msgSender.equals("Me", ignoreCase = true) ||
                        msgSender.equals("Ami", ignoreCase = true) ||
                        msgSender == "আমি" ||
                        (selfDisplayName.isNotEmpty() && msgSender.equals(selfDisplayName, ignoreCase = true)) ||
                        (msgSender.isEmpty() && hasExplicitNamedSender)
                    if (!isOwner && msgSender.isNotEmpty()) {
                        latestNonOwnerSender = msgSender
                    }
                    observedMessages.add(
                        ObservedChatMessage(
                            isFromOwner = isOwner,
                            text = msgText,
                            senderLabel = msgSender,
                            timestampMs = msgTime
                        )
                    )
                }

                val lastParsed = observedMessages.lastOrNull()
                if (lastParsed != null) {
                    text = lastParsed.text
                    isLatestFromOwner = lastParsed.isFromOwner
                    if (!isGroupConversation && latestNonOwnerSender.isNotEmpty() && title.isBlank()) {
                        title = latestNonOwnerSender
                    }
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
                    isGroupConversation = isGroupConversation,
                    conversationMessages = observedMessages,
                    isLatestFromOwner = isLatestFromOwner
                )
            }
        } catch (e: Exception) {
            Log.w("ZoyaNotifReader", "Failed to read notification: ${e.message}")
        }
    }
}
