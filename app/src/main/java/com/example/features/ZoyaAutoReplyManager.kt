package com.example.features

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.example.ZoyaForegroundService
import com.example.brain.BrainCategory
import com.example.brain.ZoyaBrainRepository
import com.example.live.AudioPcmUtils
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class AutoReplyLogEntry(
    val id: Long,
    val appLabel: String,
    val senderName: String,
    val incomingMessage: String,
    val sentReply: String,
    val usedAi: Boolean,
    val timestampLabel: String
)

data class ChatContextMessage(
    val isFromOwner: Boolean,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

object ZoyaAutoReplyManager {
    private const val TAG = "ZoyaAutoReply"
    private const val PREFS_NAME = "ZoyaPrefs"

    const val KEY_AUTO_REPLY_ENABLED = "zoya_auto_reply_enabled"
    const val KEY_AUTO_REPLY_TEXT = "zoya_auto_reply_text"
    const val KEY_AUTO_REPLY_MODE = "zoya_auto_reply_mode" // "ai_smart" or "fixed"
    const val KEY_AUTO_REPLY_APPS = "zoya_auto_reply_apps"
    const val KEY_AUTO_REPLY_GROUPS = "zoya_auto_reply_groups"
    const val KEY_AUTO_REPLY_VOICE_ANNOUNCE = "zoya_auto_reply_voice_announce"
    private const val KEY_AUTO_REPLY_LOGS_JSON = "zoya_auto_reply_logs_json"
    private const val KEY_AUTO_REPLY_CONTEXT_JSON = "zoya_auto_reply_context_json"

    private const val MAX_CONTEXT_MESSAGES_PER_SENDER = 10
    private const val MAX_PERSISTED_SENDERS = 30

    const val MODE_AI_SMART = "ai_smart"
    const val MODE_FIXED = "fixed"

    private const val DEFAULT_BUSY_MESSAGE =
        "Ami ekhon ektu busy achi, kaj sesh kore apnake call ba message korchi."

    val SUPPORTED_APPS = listOf("WhatsApp", "Instagram", "Messenger", "Gmail", "Telegram", "SMS")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val _isEnabledFlow = MutableStateFlow(false)
    val isEnabledFlow: StateFlow<Boolean> = _isEnabledFlow.asStateFlow()

    private val _replyModeFlow = MutableStateFlow(MODE_AI_SMART)
    val replyModeFlow: StateFlow<String> = _replyModeFlow.asStateFlow()

    private val _busyMessageFlow = MutableStateFlow(DEFAULT_BUSY_MESSAGE)
    val busyMessageFlow: StateFlow<String> = _busyMessageFlow.asStateFlow()

    private val _allowedAppsFlow = MutableStateFlow(setOf("WhatsApp"))
    val allowedAppsFlow: StateFlow<Set<String>> = _allowedAppsFlow.asStateFlow()

    private val _replyInGroupsFlow = MutableStateFlow(false)
    val replyInGroupsFlow: StateFlow<Boolean> = _replyInGroupsFlow.asStateFlow()

    private val _voiceAnnounceFlow = MutableStateFlow(false)
    val voiceAnnounceFlow: StateFlow<Boolean> = _voiceAnnounceFlow.asStateFlow()

    private val _replyLogFlow = MutableStateFlow<List<AutoReplyLogEntry>>(emptyList())
    val replyLogFlow: StateFlow<List<AutoReplyLogEntry>> = _replyLogFlow.asStateFlow()

    // Anti-loop, debounce & persistent conversation caches (up to last 10 messages per sender)
    private val lastProcessedSignature = ConcurrentHashMap<String, Pair<String, Long>>()
    private val lastSentReplyTextBySender = ConcurrentHashMap<String, Pair<String, Long>>()
    private val recentReplyTimestampsBySender = ConcurrentHashMap<String, MutableList<Long>>()
    private val perSenderConversationHistory = ConcurrentHashMap<String, MutableList<ChatContextMessage>>()
    private val pendingReplyJobs = ConcurrentHashMap<String, Job>()
    private val contextLock = Any()

    @Volatile
    private var isContextLoaded = false

    @Volatile
    private var cachedEndpointKey: String = ""

    @Volatile
    private var cachedEndpointMode: String = "" // "gemini", "vertex", or "live_ws"

    fun syncPreferences(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _isEnabledFlow.value = prefs.getBoolean(KEY_AUTO_REPLY_ENABLED, false)
        _replyModeFlow.value = prefs.getString(KEY_AUTO_REPLY_MODE, MODE_AI_SMART) ?: MODE_AI_SMART
        _busyMessageFlow.value = prefs.getString(KEY_AUTO_REPLY_TEXT, DEFAULT_BUSY_MESSAGE)
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_BUSY_MESSAGE
        val savedApps = prefs.getStringSet(KEY_AUTO_REPLY_APPS, null)
        _allowedAppsFlow.value = if (savedApps.isNullOrEmpty()) setOf("WhatsApp") else savedApps.toSet()
        _replyInGroupsFlow.value = prefs.getBoolean(KEY_AUTO_REPLY_GROUPS, false)
        _voiceAnnounceFlow.value = prefs.getBoolean(KEY_AUTO_REPLY_VOICE_ANNOUNCE, false)
        _replyLogFlow.value = loadLogs(prefs.getString(KEY_AUTO_REPLY_LOGS_JSON, null))
        loadConversationHistoryIfNeeded(context)
    }

    fun isEnabled(context: Context): Boolean {
        val enabled = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_REPLY_ENABLED, false)
        _isEnabledFlow.value = enabled
        return enabled
    }

    fun setAutoReplyEnabled(
        context: Context,
        enabled: Boolean,
        customMessage: String = "",
        mode: String? = null
    ): String {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val resolvedMode = when (mode?.trim()?.lowercase()) {
            "fixed", "static", "busy_fixed" -> MODE_FIXED
            "ai", "ai_smart", "smart", "talk", "auto" -> MODE_AI_SMART
            else -> prefs.getString(KEY_AUTO_REPLY_MODE, MODE_AI_SMART) ?: MODE_AI_SMART
        }
        val cleanCustom = customMessage.trim()
        val resolvedMessage = if (cleanCustom.isNotEmpty()) {
            cleanCustom
        } else {
            prefs.getString(KEY_AUTO_REPLY_TEXT, DEFAULT_BUSY_MESSAGE)
                ?.takeIf { it.isNotBlank() } ?: DEFAULT_BUSY_MESSAGE
        }

        prefs.edit()
            .putBoolean(KEY_AUTO_REPLY_ENABLED, enabled)
            .putString(KEY_AUTO_REPLY_MODE, resolvedMode)
            .putString(KEY_AUTO_REPLY_TEXT, resolvedMessage)
            .apply()

        _isEnabledFlow.value = enabled
        _replyModeFlow.value = resolvedMode
        _busyMessageFlow.value = resolvedMessage

        val appsText = _allowedAppsFlow.value.joinToString(", ").ifEmpty { "WhatsApp" }
        return if (enabled) {
            if (resolvedMode == MODE_AI_SMART) {
                "Zoya AI Auto-Reply ON for $appsText! Kew 'Tumi ke?' bolle porichoy dibe ar baki sob kothar manush-er moto ans dibe."
            } else {
                "Fixed Busy Auto-Reply ON for $appsText! Fixed message pathabo: \"$resolvedMessage\"."
            }
        } else {
            "Background Auto-Reply OFF kore diyechi."
        }
    }

    fun setReplyMode(context: Context, mode: String) {
        val normalized = if (mode == MODE_FIXED) MODE_FIXED else MODE_AI_SMART
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_AUTO_REPLY_MODE, normalized)
            .apply()
        _replyModeFlow.value = normalized
    }

    fun setBusyMessage(context: Context, message: String) {
        val cleaned = message.trim().ifEmpty { DEFAULT_BUSY_MESSAGE }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_AUTO_REPLY_TEXT, cleaned)
            .apply()
        _busyMessageFlow.value = cleaned
    }

    fun toggleAllowedApp(context: Context, appLabel: String): Set<String> {
        val current = _allowedAppsFlow.value.toMutableSet()
        if (current.contains(appLabel)) {
            if (current.size > 1) {
                current.remove(appLabel)
            }
        } else {
            current.add(appLabel)
        }
        val finalSet = current.toSet()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_AUTO_REPLY_APPS, finalSet)
            .apply()
        _allowedAppsFlow.value = finalSet
        return finalSet
    }

    fun setReplyInGroups(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_REPLY_GROUPS, enabled)
            .apply()
        _replyInGroupsFlow.value = enabled
    }

    fun setVoiceAnnounce(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_REPLY_VOICE_ANNOUNCE, enabled)
            .apply()
        _voiceAnnounceFlow.value = enabled
    }

    fun clearLogs(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_AUTO_REPLY_LOGS_JSON)
            .apply()
        _replyLogFlow.value = emptyList()
        synchronized(contextLock) {
            perSenderConversationHistory.keys.filter { it.startsWith("preview|") }.forEach {
                perSenderConversationHistory.remove(it)
            }
        }
    }

    fun clearConversationContext(context: Context) {
        synchronized(contextLock) {
            perSenderConversationHistory.clear()
            isContextLoaded = true
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_AUTO_REPLY_CONTEXT_JSON)
            .apply()
    }

    /**
     * Records observed messages from WhatsApp/chat notifications (even when auto-reply is OFF or
     * when the notification includes prior MessagingStyle messages or owner's manual replies).
     */
    fun recordObservedConversationContext(
        context: Context,
        appLabel: String,
        senderOrTitle: String,
        conversationMessages: List<ObservedChatMessage>,
        fallbackLatestText: String,
        isLatestFromOwner: Boolean = false,
        isGroupConversation: Boolean = false
    ) {
        val appCtx = context.applicationContext
        syncIfCold(appCtx)

        val cleanSender = senderOrTitle.trim()
        if (cleanSender.isEmpty()) return
        val lowerSender = cleanSender.lowercase()
        if (lowerSender == "you" || lowerSender == "ami" || lowerSender == appLabel.lowercase()) return

        val senderKey = "${appLabel.lowercase()}|$lowerSender"
        val now = System.currentTimeMillis()

        val batch: List<ChatContextMessage> = if (conversationMessages.isNotEmpty()) {
            conversationMessages.takeLast(MAX_CONTEXT_MESSAGES_PER_SENDER).mapNotNull { msg ->
                val trimmed = msg.text.trim()
                if (trimmed.isEmpty() || isNonChatSystemText(trimmed)) return@mapNotNull null
                val formattedText = if (
                    isGroupConversation &&
                    !msg.isFromOwner &&
                    msg.senderLabel.isNotBlank() &&
                    !trimmed.startsWith("${msg.senderLabel}:", ignoreCase = true)
                ) {
                    "${msg.senderLabel}: $trimmed"
                } else {
                    trimmed
                }
                ChatContextMessage(
                    isFromOwner = msg.isFromOwner,
                    text = formattedText,
                    timestampMs = if (msg.timestampMs > 0L) msg.timestampMs else now
                )
            }
        } else {
            val trimmed = fallbackLatestText.trim()
            if (trimmed.isEmpty() || isNonChatSystemText(trimmed)) {
                emptyList()
            } else {
                listOf(
                    ChatContextMessage(
                        isFromOwner = isLatestFromOwner,
                        text = trimmed,
                        timestampMs = now
                    )
                )
            }
        }

        if (batch.isEmpty()) return

        var changed = false
        synchronized(contextLock) {
            val list = perSenderConversationHistory.getOrPut(senderKey) { mutableListOf() }
            // Align longest suffix of stored history with prefix of notification's MessagingStyle batch
            var overlap = 0
            val maxCheck = minOf(list.size, batch.size)
            for (k in maxCheck downTo 1) {
                val tail = list.subList(list.size - k, list.size)
                val head = batch.subList(0, k)
                val allMatch = tail.indices.all { idx ->
                    tail[idx].isFromOwner == head[idx].isFromOwner &&
                        tail[idx].text == head[idx].text
                }
                if (allMatch) {
                    overlap = k
                    break
                }
            }
            val toAppend = batch.drop(overlap)
            if (toAppend.isNotEmpty()) {
                list.addAll(toAppend)
                while (list.size > MAX_CONTEXT_MESSAGES_PER_SENDER) {
                    list.removeAt(0)
                }
                changed = true
            }
        }
        if (changed) {
            saveConversationHistory(appCtx)
        }
    }

    fun recordOutgoingDirectReply(
        context: Context,
        appLabel: String,
        senderName: String,
        replyText: String
    ) {
        val cleanSender = senderName.trim()
        val cleanReply = replyText.trim()
        if (cleanSender.isEmpty() || cleanReply.isEmpty()) return
        val appCtx = context.applicationContext
        syncIfCold(appCtx)
        val senderKey = "${appLabel.lowercase()}|${cleanSender.lowercase()}"
        appendOutgoingTurn(appCtx, senderKey, cleanReply, incomingMsgForSafety = null)
    }

    fun cancelPendingAutoReply(appLabel: String, senderOrTitle: String) {
        val cleanSender = senderOrTitle.trim().lowercase()
        if (cleanSender.isEmpty()) return
        val senderKey = "${appLabel.lowercase()}|$cleanSender"
        pendingReplyJobs.remove(senderKey)?.cancel()
    }

    private fun isNonChatSystemText(text: String): Boolean {
        val lowerMsg = text.lowercase().trim()
        return lowerMsg.startsWith("you:") ||
            lowerMsg.contains("missed voice call") ||
            lowerMsg.contains("missed video call") ||
            lowerMsg.contains("incoming voice call") ||
            lowerMsg.contains("incoming video call") ||
            lowerMsg.contains("this message was deleted") ||
            lowerMsg.contains("you deleted this message") ||
            lowerMsg.contains("waiting for this message") ||
            lowerMsg.contains("calling...") ||
            lowerMsg.contains("ringing...") ||
            (lowerMsg.contains("new messages") && lowerMsg.contains("chats"))
    }

    fun handleIncomingNotification(
        context: Context,
        appLabel: String,
        packageName: String,
        senderOrTitle: String,
        messageText: String,
        replyAction: Notification.Action?,
        isGroupConversation: Boolean = false
    ) {
        val appCtx = context.applicationContext
        syncIfCold(appCtx)

        if (!_isEnabledFlow.value) return
        if (replyAction == null || replyAction.actionIntent == null || replyAction.remoteInputs.isNullOrEmpty()) {
            return
        }
        if (appLabel !in _allowedAppsFlow.value) return
        if (isGroupConversation && !_replyInGroupsFlow.value) return

        val cleanSender = senderOrTitle.trim()
        val cleanMsg = messageText.trim()
        if (cleanSender.isEmpty() || cleanMsg.isEmpty()) return

        // Skip self/call/system notification statuses
        val lowerSender = cleanSender.lowercase()
        if (lowerSender == "you" || lowerSender == "ami" || lowerSender == appLabel.lowercase()) return
        if (isNonChatSystemText(cleanMsg)) return

        val senderKey = "${appLabel.lowercase()}|$lowerSender"
        val now = System.currentTimeMillis()

        // Skip echo of the reply we just sent
        val lastSent = lastSentReplyTextBySender[senderKey]
        if (lastSent != null && (now - lastSent.second) < 30_000L &&
            (cleanMsg.equals(lastSent.first, ignoreCase = true) || cleanMsg.contains(lastSent.first, ignoreCase = true))
        ) {
            return
        }

        // Deduplicate rapid notification re-posts for the exact same message text
        val prevSig = lastProcessedSignature[senderKey]
        if (prevSig != null && prevSig.first == cleanMsg && (now - prevSig.second) < 12_000L) {
            return
        }
        lastProcessedSignature[senderKey] = cleanMsg to now

        val currentMode = _replyModeFlow.value
        val busyNote = _busyMessageFlow.value
        val shouldAnnounce = _voiceAnnounceFlow.value

        // Schedule a fresh debounced job so rapid burst messages batch naturally without races
        val newJob = scope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            try {
                // Short 850ms natural batching window so consecutive messages ("Hi" + "Tumi ke?") are answered together
                delay(850L)

                val dispatchNow = System.currentTimeMillis()
                // Anti-bot-loop guard: max 10 auto-replies to the same sender in a 3-minute window
                val timestamps = recentReplyTimestampsBySender.getOrPut(senderKey) { mutableListOf() }
                val limitReached = synchronized(timestamps) {
                    timestamps.removeAll { dispatchNow - it > 180_000L }
                    if (timestamps.size >= 10) {
                        true
                    } else {
                        timestamps.add(dispatchNow)
                        false
                    }
                }
                if (limitReached) {
                    Log.w(TAG, "Auto-reply rate limit reached for $cleanSender to avoid bot loop")
                    return@launch
                }

                val (replyText, usedAi) = if (currentMode == MODE_AI_SMART) {
                    val aiReply = generateAiSmartReply(
                        context = appCtx,
                        appLabel = appLabel,
                        senderKey = senderKey,
                        senderName = cleanSender,
                        incomingMsg = cleanMsg,
                        busyReason = busyNote
                    )
                    if (!aiReply.isNullOrBlank()) {
                        aiReply to true
                    } else {
                        buildContextAwareOfflineReply(appCtx, cleanMsg) to false
                    }
                } else {
                    busyNote to false
                }

                val sentOk = dispatchRemoteInputReply(appCtx, replyAction, replyText)
                if (sentOk) {
                    lastSentReplyTextBySender[senderKey] = replyText to System.currentTimeMillis()
                    appendOutgoingTurn(appCtx, senderKey, replyText, incomingMsgForSafety = cleanMsg)
                    recordLog(
                        context = appCtx,
                        appLabel = appLabel,
                        senderName = cleanSender,
                        incomingMessage = cleanMsg,
                        sentReply = replyText,
                        usedAi = usedAi
                    )
                    Log.i(TAG, "Auto-replied on $appLabel to $cleanSender: $replyText")

                    if (shouldAnnounce) {
                        val activeService = ZoyaForegroundService.activeService
                        if (activeService != null && ZoyaForegroundService.currentState == ZoyaState.LISTENING) {
                            activeService.sendTextMessage(
                                "[Background Auto-Reply Report]: You just replied to '$cleanSender' on $appLabel: \"$replyText\". Briefly whisper/confirm to the user in 1 short sentence."
                            )
                        }
                    }
                }
            } finally {
                if (currentJob != null) {
                    pendingReplyJobs.remove(senderKey, currentJob)
                }
            }
        }
        pendingReplyJobs.put(senderKey, newJob)?.cancel()
        newJob.start()
    }

    suspend fun previewAutoReply(
        context: Context,
        senderName: String,
        sampleIncoming: String
    ): Pair<String, Boolean> {
        val appCtx = context.applicationContext
        syncIfCold(appCtx)
        val cleanSender = senderName.ifBlank { "Friend" }
        val cleanIncoming = sampleIncoming.ifBlank { "Tumi ke?" }.trim()
        val previewKey = "preview|${cleanSender.lowercase()}"
        val busyNote = _busyMessageFlow.value
        if (_replyModeFlow.value == MODE_FIXED) {
            return busyNote to false
        }
        val ai = generateAiSmartReply(
            context = appCtx,
            appLabel = "WhatsApp",
            senderKey = previewKey,
            senderName = cleanSender,
            incomingMsg = cleanIncoming,
            busyReason = busyNote
        )
        val (reply, usedAi) = if (!ai.isNullOrBlank()) {
            ai to true
        } else {
            buildContextAwareOfflineReply(appCtx, cleanIncoming) to false
        }
        appendOutgoingTurn(appCtx, previewKey, reply, incomingMsgForSafety = cleanIncoming)
        return reply to usedAi
    }

    private fun syncIfCold(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _isEnabledFlow.value = prefs.getBoolean(KEY_AUTO_REPLY_ENABLED, false)
        _replyModeFlow.value = prefs.getString(KEY_AUTO_REPLY_MODE, MODE_AI_SMART) ?: MODE_AI_SMART
        _busyMessageFlow.value = prefs.getString(KEY_AUTO_REPLY_TEXT, DEFAULT_BUSY_MESSAGE)
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_BUSY_MESSAGE
        val savedApps = prefs.getStringSet(KEY_AUTO_REPLY_APPS, null)
        if (!savedApps.isNullOrEmpty()) {
            _allowedAppsFlow.value = savedApps.toSet()
        }
        _replyInGroupsFlow.value = prefs.getBoolean(KEY_AUTO_REPLY_GROUPS, false)
        _voiceAnnounceFlow.value = prefs.getBoolean(KEY_AUTO_REPLY_VOICE_ANNOUNCE, false)
        loadConversationHistoryIfNeeded(context)
    }

    private fun dispatchRemoteInputReply(
        context: Context,
        action: Notification.Action,
        replyText: String
    ): Boolean {
        val remoteInputs = action.remoteInputs ?: return false
        val pendingIntent = action.actionIntent ?: return false
        return try {
            val fillInIntent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            val bundle = Bundle()
            for (remoteInput in remoteInputs) {
                bundle.putCharSequence(remoteInput.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(remoteInputs, fillInIntent, bundle)
            pendingIntent.send(context, 0, fillInIntent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "RemoteInput send failed: ${e.message}")
            false
        }
    }

    private fun appendOutgoingTurn(
        context: Context,
        senderKey: String,
        replyText: String,
        incomingMsgForSafety: String?
    ) {
        val cleanReply = replyText.trim()
        if (cleanReply.isEmpty()) return
        val now = System.currentTimeMillis()
        var changed = false
        synchronized(contextLock) {
            val list = perSenderConversationHistory.getOrPut(senderKey) { mutableListOf() }
            if (!incomingMsgForSafety.isNullOrBlank()) {
                val cleanIncoming = incomingMsgForSafety.trim()
                val alreadyHasIncomingAtEnd = list.lastOrNull()?.let {
                    !it.isFromOwner && it.text == cleanIncoming
                } == true
                if (!alreadyHasIncomingAtEnd) {
                    list.add(ChatContextMessage(isFromOwner = false, text = cleanIncoming, timestampMs = now - 1L))
                    changed = true
                }
            }
            val alreadyHasReplyAtEnd = list.lastOrNull()?.let {
                it.isFromOwner && it.text == cleanReply
            } == true
            if (!alreadyHasReplyAtEnd) {
                list.add(ChatContextMessage(isFromOwner = true, text = cleanReply, timestampMs = now))
                changed = true
            }
            while (list.size > MAX_CONTEXT_MESSAGES_PER_SENDER) {
                list.removeAt(0)
            }
        }
        if (changed && !senderKey.startsWith("preview|")) {
            saveConversationHistory(context)
        }
    }

    private fun buildContextMessagesForPrompt(
        senderKey: String,
        latestIncoming: String
    ): List<ChatContextMessage> {
        val cleanIncoming = latestIncoming.trim()
        val snapshot = synchronized(contextLock) {
            perSenderConversationHistory[senderKey]?.toList().orEmpty()
        }
        if (cleanIncoming.isEmpty()) {
            return snapshot.takeLast(MAX_CONTEXT_MESSAGES_PER_SENDER)
        }
        val alreadyLatest = snapshot.lastOrNull()?.let {
            !it.isFromOwner && it.text == cleanIncoming
        } == true
        return if (alreadyLatest) {
            snapshot.takeLast(MAX_CONTEXT_MESSAGES_PER_SENDER)
        } else {
            (snapshot + ChatContextMessage(isFromOwner = false, text = cleanIncoming))
                .takeLast(MAX_CONTEXT_MESSAGES_PER_SENDER)
        }
    }

    private fun groupMessagesIntoTurns(messages: List<ChatContextMessage>): List<Pair<String, String>> {
        if (messages.isEmpty()) return emptyList()
        val turns = mutableListOf<Pair<String, String>>()
        for (msg in messages) {
            val cleanText = msg.text.trim()
            if (cleanText.isEmpty()) continue
            val role = if (msg.isFromOwner) "model" else "user"
            val last = turns.lastOrNull()
            if (last != null && last.first == role) {
                turns[turns.lastIndex] = role to "${last.second}\n$cleanText"
            } else {
                turns.add(role to cleanText)
            }
        }
        if (turns.isNotEmpty() && turns.first().first == "model") {
            turns.add(0, "user" to "(Earlier conversation context)")
        }
        return turns
    }

    private fun isIdentityQuestion(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT).trim()
        val exactShort = lower.replace("?", "").trim()
        if (exactShort == "ke" || exactShort == "কে" || exactShort == "who") return true
        return lower.contains("tumi ke") ||
            lower.contains("ke tumi") ||
            lower.contains("tui ke") ||
            lower.contains("ke tui") ||
            lower.contains("apni ke") ||
            lower.contains("ke apni") ||
            lower.contains("ke kotha") ||
            lower.contains("ke msg") ||
            lower.contains("ke reply") ||
            lower.contains("who are you") ||
            lower.contains("who r u") ||
            lower.contains("who ru") ||
            lower.contains("who am i talking") ||
            lower.contains("who is this") ||
            lower.contains("who's this") ||
            lower.contains("whos this") ||
            lower.contains("tum kaun") ||
            lower.contains("kaun ho") ||
            lower.contains("kon bolch") ||
            lower.contains("porichoy") ||
            lower.contains("tomar nam") ||
            lower.contains("your name") ||
            lower.contains("তুমি কে") ||
            lower.contains("আপনি কে") ||
            lower.contains("কে বলছেন") ||
            lower.contains("তোমার নাম")
    }

    private fun isRoboticBoilerplate(reply: String): Boolean {
        val normalized = reply.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\u0980-\\u09FF\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return normalized == "accha bolo ki hoyeche" ||
            normalized == "achha bolo ki hoyeche" ||
            normalized == "hmm bujhlam tarpor bolo" ||
            normalized == "hm bujhlam tarpor bolo" ||
            normalized == "accha sob thik ache to" ||
            normalized == "achha sob thik ache to" ||
            normalized == "haan bolo ki obostha" ||
            normalized == "ha bolo ki obostha"
    }

    private fun buildContextAwareOfflineReply(context: Context, incomingMsg: String): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ownerName = prefs.getString("user_name", "")?.trim().orEmpty()
        val assistantName = prefs.getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
        val ownerDisplay = ownerName.ifEmpty { "Boss" }

        val lower = incomingMsg.lowercase(Locale.ROOT).trim()
        val isBanglaScript = incomingMsg.any { it in '\u0980'..'\u09FF' }
        val usesTui = Regex("\\b(tui|tor|toke|tore|ki re|re)\\b").containsMatchIn(lower)
        val isEnglish = !isBanglaScript && Regex("\\b(who are|who is|how are|what's up|where|hey|hello|bro|doing|hi)\\b").containsMatchIn(lower)

        if (isIdentityQuestion(incomingMsg)) {
            return when {
                isBanglaScript -> "আমি $assistantName, $ownerDisplay-এর পার্সোনাল AI অ্যাসিস্ট্যান্ট! বলো, কীভাবে সাহায্য করতে পারি?"
                isEnglish -> "Hi! I'm $assistantName, $ownerDisplay's personal AI assistant. How can I help you?"
                usesTui -> "Ami $assistantName, $ownerDisplay-er personal AI assistant! Bol ki help korte pari?"
                else -> "Ami $assistantName, $ownerDisplay-er personal AI assistant! Bolo, tomar ki help lagbe?"
            }
        }

        return when {
            isBanglaScript -> when {
                lower.contains("কেমন") -> "আমি একদম ভালো আছি! তুমি কেমন আছো?"
                lower.contains("সালাম") || lower.contains("আসসালামু") -> "ওয়ালাইকুম আসসালাম! কেমন আছো?"
                else -> "$ownerDisplay এখন একটু বাইরে ব্যস্ত আছে, আমি $assistantName (ওর পার্সোনাল AI অ্যাসিস্ট্যান্ট) — তোমার মেসেজটা রেখে দিলাম, ফ্রি হলেই রিপ্লাই দেবে!"
            }
            usesTui -> when {
                lower.contains("kmn") || lower.contains("kemon") -> "Alhamdulillah bhaloi re! Tui kemon achis?"
                lower.contains("assalam") || lower.contains("salam") -> "Walaikum Assalam re! Kemon achis?"
                else -> "$ownerDisplay ekhon ektu kaje ache, ami $assistantName (tar personal AI assistant) — tor kothata rekhe dilam, free holei ans dibe!"
            }
            isEnglish -> when {
                lower.contains("how are") -> "Doing great, thanks for asking! How are you doing?"
                else -> "Hey! I'm $assistantName, $ownerDisplay's personal AI assistant. $ownerDisplay is away from the phone right now, I'll make sure they see your message!"
            }
            lower.contains("kemon") || lower.contains("kmn") || lower.contains("ki obostha") ->
                "Alhamdulillah bhaloi achi! Tumi kemon acho?"
            lower.contains("assalam") || lower.contains("salam") ->
                "Walaikum Assalam! Kemon acho?"
            else ->
                "$ownerDisplay ekhon ektu kaje ache — ami $assistantName, $ownerDisplay-er personal AI assistant. Tomar message-ta rekhe dilam, free holei reply dibe!"
        }
    }

    private suspend fun generateAiSmartReply(
        context: Context,
        appLabel: String,
        senderKey: String,
        senderName: String,
        incomingMsg: String,
        busyReason: String
    ): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ownerName = prefs.getString("user_name", "")?.trim().orEmpty()
        val assistantName = prefs.getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
        val ownerDisplay = ownerName.ifEmpty { "Boss" }
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val nowFormatted = SimpleDateFormat("EEEE, hh:mm a", Locale.getDefault()).format(Date())

        val contextMessages = buildContextMessagesForPrompt(senderKey, incomingMsg)
        val recentOwnerReplies = contextMessages.filter { it.isFromOwner }.takeLast(5)

        val previousRepliesNote = if (recentOwnerReplies.isNotEmpty()) {
            "Earlier replies already sent in this chat (NEVER repeat these exact phrases): " +
                recentOwnerReplies.joinToString(" | ") { "\"${it.text}\"" }
        } else {
            "This is the start of the active thread (last ${contextMessages.size} message(s) provided)."
        }

        val memories = runCatching {
            ZoyaBrainRepository(context).getMemoriesOnce()
        }.getOrDefault(emptyList())
        val likes = memories.filter { BrainCategory.fromWire(it.category) == BrainCategory.LIKE }.map { it.content }
        val dislikes = memories.filter { BrainCategory.fromWire(it.category) == BrainCategory.DISLIKE }.map { it.content }
        val notes = memories.filter { BrainCategory.fromWire(it.category) == BrainCategory.MEMORY }.map { it.content }

        val memoryBlock = buildString {
            if (likes.isNotEmpty()) appendLine("$ownerDisplay's likes: ${likes.joinToString("; ")}")
            if (dislikes.isNotEmpty()) appendLine("$ownerDisplay's dislikes: ${dislikes.joinToString("; ")}")
            if (notes.isNotEmpty()) appendLine("Known notes about $ownerDisplay: ${notes.joinToString("; ")}")
        }.trim()

        val isStockBusyPreset = busyReason.isBlank() ||
            busyReason == DEFAULT_BUSY_MESSAGE ||
            busyReason.contains("busy achi", ignoreCase = true) ||
            busyReason.contains("ghumacchi", ignoreCase = true) ||
            busyReason.contains("bike/gari", ignoreCase = true) ||
            busyReason.contains("meeting/class", ignoreCase = true)

        val customHintLine = if (!isStockBusyPreset) {
            "\n            Optional owner status hint (mention only if directly relevant): \"$busyReason\""
        } else {
            ""
        }

        val systemInstruction = """
            You are $assistantName, the warm, intelligent personal AI assistant of $ownerDisplay, chatting with "$senderName" on $appLabel.
            Current local day & time: $nowFormatted
            Default regional language: ${language.label}.$customHintLine
            ${if (memoryBlock.isNotEmpty()) "\n            Owner context:\n            $memoryBlock" else ""}

            CORE PERSONALITY & REPLY RULES (READ CAREFULLY):
            1. IDENTITY & INTRODUCTION:
               - Whenever "$senderName" asks who you are (e.g., "tumi ke?", "ke tumi?", "apni ke?", "who are you?", "ke kotha bolche?", "bot naki?", "porichoy dao", "are you $ownerDisplay?") OR seems confused about who is replying:
                 Introduce yourself warmly and naturally like a real human: e.g. "Ami $assistantName, $ownerDisplay-er personal AI assistant! Bolo ki help korte pari?" (adapt the exact wording & script naturally to match their language: Bangla script, Banglish, English, or Hindi).
               - Do NOT repeat "Ami $assistantName..." in every single message once you have already introduced yourself or when they are just casually chatting about something else!
            2. ANSWER EVERYTHING ELSE 100% LIKE A REAL HUMAN:
               - For EVERY other message (questions, normal chitchat, greetings, jokes, work/study/daily questions, plans, emotional support, follow-ups), give a REAL, thoughtful, specific, human-sounding answer directly addressing what "$senderName" just said!
               - Talk like a genuine, smart, expressive person — warm, witty, helpful, and natural.
               - STRICTLY FORBIDDEN ROBOTIC FILLERS: NEVER say empty generic lines like "Accha, bolo ki hoyeche?", "Hmm bujhlam, tarpor bolo?", "Accha, sob thik ache to?", "How can I help you today?", or repetitive "I am an AI" disclaimers. Always reply with real substance!
            3. MIRROR THE SENDER'S EXACT STYLE, LANGUAGE & ENERGY:
               - Casual Banglish with "tui/tor/re/bhai/mama/dost" -> reply in the exact same chill casual Banglish ("tui/tor/re").
               - Warm Banglish with "tumi/tomar" -> reply naturally in everyday Banglish ("tumi/tomar").
               - Respectful Bangla/Banglish with "apni/apnar" -> reply politely with "apni".
               - Bengali Unicode script (বাংলা) -> reply in natural everyday Bengali script.
               - English -> reply in natural conversational English matching their vibe.
               - Hindi / Hinglish -> reply in matching natural Hinglish.
            4. FULL CONVERSATION CONTINUITY:
               - Read all ${contextMessages.size} recent message(s) in context (including if they sent multiple rapid messages in a row) so your reply connects smoothly with everything already discussed.
            5. CRISP WHATSAPP LENGTH:
               - Keep it natural and punchy like real chat (usually 1-2 sentences, ~5 to 35 words, or a bit longer only if they asked a real question that needs an explanation). Never use markdown formatting or bullet points.
            6. CREATOR & SAFETY:
               - If asked who created/built you, say Jaber Sir.
               - Never share passwords, OTPs, PINs, or bank/card info, and never promise money transfers.
            7. Output ONLY the final reply message itself — no quotes, no speaker prefix.
            $previousRepliesNote
        """.trimIndent()

        val geminiKey = VoicePreviewPlayer.resolveAnyGeminiKey(context)
        if (geminiKey.isNotBlank()) {
            val geminiReply = callGeminiMultiTurn(
                apiKey = geminiKey,
                systemPrompt = systemInstruction,
                contextMessages = contextMessages
            )
            if (!geminiReply.isNullOrBlank() && !isRoboticBoilerplate(geminiReply)) {
                return geminiReply
            }
        }

        return null
    }

    private suspend fun callGeminiMultiTurn(
        apiKey: String,
        systemPrompt: String,
        contextMessages: List<ChatContextMessage>
    ): String? {
        val isAq = VoicePreviewPlayer.isAqApiKey(apiKey)
        val turns = groupMessagesIntoTurns(contextMessages)
        if (turns.isEmpty()) return null

        val endpoints = if (!isAq) {
            listOf("gemini")
        } else if (cachedEndpointKey == apiKey && cachedEndpointMode.isNotEmpty()) {
            when (cachedEndpointMode) {
                "live_ws" -> listOf("live_ws", "gemini", "vertex")
                "vertex" -> listOf("vertex", "gemini")
                else -> listOf("gemini", "vertex")
            }
        } else {
            listOf("gemini", "vertex")
        }

        if (endpoints.firstOrNull() == "live_ws") {
            val quickLive = requestGeminiLiveReplyFallback(
                apiKey = apiKey,
                systemPrompt = systemPrompt,
                turns = turns
            )
            if (!quickLive.isNullOrBlank()) return quickLive
        }

        val attempts = listOf(
            "gemini-3.8-flash" to false,
            "gemini-3.5-flash-lite" to false,
            "gemini-3-flash-preview" to false,
            "gemini-2.5-flash" to true,
            "gemini-2.5-flash" to false,
            "gemini-2.5-flash-lite" to false
        )

        for (endpoint in endpoints.filter { it != "live_ws" }) {
            var authRejectedEndpoint = false
            for ((modelId, includeThinking) in attempts) {
                val payload = buildJsonObject {
                    putJsonObject("systemInstruction") {
                        putJsonArray("parts") {
                            addJsonObject { put("text", systemPrompt) }
                        }
                    }
                    putJsonArray("contents") {
                        for ((role, text) in turns) {
                            addJsonObject {
                                put("role", role)
                                putJsonArray("parts") {
                                    addJsonObject { put("text", text) }
                                }
                            }
                        }
                    }
                    putJsonObject("generationConfig") {
                        put("temperature", 0.90)
                        put("topP", 0.95)
                        put("maxOutputTokens", 300)
                        if (includeThinking) {
                            putJsonObject("thinkingConfig") {
                                put("thinkingBudget", 0)
                            }
                        }
                    }
                }
                val req = AudioPcmUtils.buildGeminiRestGenerateRequest(
                    endpointMode = endpoint,
                    modelId = modelId,
                    apiKey = apiKey,
                    jsonBody = payload.toString()
                )
                try {
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            Log.w(TAG, "Gemini auto-reply HTTP ${resp.code} ($endpoint/$modelId)")
                            if (resp.code == 401 || resp.code == 403) {
                                authRejectedEndpoint = true
                            }
                            return@use
                        }
                        val body = resp.body?.string().orEmpty()
                        val root = json.parseToJsonElement(body).jsonObject
                        val parts = root["candidates"]
                            ?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("content")
                            ?.jsonObject?.get("parts")
                            ?.jsonArray
                            .orEmpty()

                        val reply = parts.mapNotNull { el ->
                            val partObj = el.jsonObject
                            val isThought = partObj["thought"]?.jsonPrimitive?.contentOrNull == "true"
                            if (isThought) null else partObj["text"]?.jsonPrimitive?.contentOrNull
                        }
                            .joinToString(" ")
                            .trim()
                            .trim('"')

                        if (reply.isNotBlank() && !isRoboticBoilerplate(reply)) {
                            cachedEndpointKey = apiKey
                            cachedEndpointMode = endpoint
                            return reply
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Gemini auto-reply error ($endpoint/$modelId): ${e.message}")
                }
                if (authRejectedEndpoint) break
            }
        }

        // Fallback to Gemini Live WebSocket (BidiGenerateContent) if REST endpoints are restricted
        val liveFallback = requestGeminiLiveReplyFallback(
            apiKey = apiKey,
            systemPrompt = systemPrompt,
            turns = turns
        )
        if (!liveFallback.isNullOrBlank()) {
            cachedEndpointKey = apiKey
            cachedEndpointMode = "live_ws"
            return liveFallback
        }

        return null
    }

    private suspend fun requestGeminiLiveReplyFallback(
        apiKey: String,
        systemPrompt: String,
        turns: List<Pair<String, String>>
    ): String? {
        val candidates = listOf(
            Triple("v1beta", "models/gemini-3.8-live", true),
            Triple("v1alpha", "models/gemini-3.8-live", true),
            Triple("v1beta", "models/gemini-2.5-flash-native-audio-preview-09-2025", true),
            Triple("v1alpha", "models/gemini-2.5-flash-native-audio-preview-09-2025", true),
            Triple("v1beta", "models/gemini-3.1-flash-live-preview", true),
            Triple("v1beta", "models/gemini-2.0-flash-live-001", false)
        )

        for ((versionPath, modelName, audioTranscriptionMode) in candidates) {
            val reply = runCatching {
                withTimeoutOrNull(13_000L) {
                    suspendCancellableCoroutine<String?> { cont ->
                        val textBuffer = StringBuilder()
                        val transcriptBuffer = StringBuilder()
                        val req = AudioPcmUtils.buildGeminiBidiWebSocketRequest(versionPath, apiKey)
                        val ws = httpClient.newWebSocket(req, object : WebSocketListener() {
                            override fun onOpen(webSocket: WebSocket, response: Response) {
                                val setupMsg = buildJsonObject {
                                    putJsonObject("setup") {
                                        put("model", modelName)
                                        putJsonObject("generationConfig") {
                                            putJsonArray("responseModalities") {
                                                add(if (audioTranscriptionMode) "AUDIO" else "TEXT")
                                            }
                                            put("temperature", 0.85)
                                            if (audioTranscriptionMode && !modelName.contains("3.8-live")) {
                                                putJsonObject("thinkingConfig") {
                                                    put("thinkingBudget", 0)
                                                }
                                            }
                                        }
                                        if (audioTranscriptionMode) {
                                            putJsonObject("outputAudioTranscription") {}
                                        }
                                        putJsonObject("systemInstruction") {
                                            putJsonArray("parts") {
                                                add(buildJsonObject { put("text", systemPrompt) })
                                            }
                                        }
                                    }
                                }
                                webSocket.send(setupMsg.toString())
                            }

                            override fun onMessage(webSocket: WebSocket, text: String) {
                                handlePayload(webSocket, text)
                            }

                            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                                handlePayload(webSocket, bytes.utf8())
                            }

                            private fun handlePayload(webSocket: WebSocket, raw: String) {
                                runCatching {
                                    val obj = json.parseToJsonElement(raw).jsonObject
                                    if (obj.containsKey("setupComplete")) {
                                        val turnsPayload = buildJsonObject {
                                            putJsonObject("clientContent") {
                                                putJsonArray("turns") {
                                                    for ((role, msgText) in turns.takeLast(8)) {
                                                        add(buildJsonObject {
                                                            put("role", role)
                                                            putJsonArray("parts") {
                                                                add(buildJsonObject { put("text", msgText) })
                                                            }
                                                        })
                                                    }
                                                }
                                                put("turnComplete", true)
                                            }
                                        }
                                        webSocket.send(turnsPayload.toString())
                                        return
                                    }

                                    val serverContent = obj["serverContent"]?.jsonObject
                                    serverContent?.get("outputTranscription")?.jsonObject
                                        ?.get("text")?.jsonPrimitive?.contentOrNull
                                        ?.let { transcriptBuffer.append(it) }

                                    serverContent?.get("modelTurn")?.jsonObject
                                        ?.get("parts")?.jsonArray
                                        ?.forEach { partEl ->
                                            val part = partEl.jsonObject
                                            val isThought = part["thought"]?.jsonPrimitive?.contentOrNull == "true"
                                            if (!isThought) {
                                                part["text"]?.jsonPrimitive?.contentOrNull?.let { textBuffer.append(it) }
                                            }
                                        }

                                    if (serverContent?.get("turnComplete")?.jsonPrimitive?.contentOrNull == "true") {
                                        val finalReply = textBuffer.toString().trim()
                                            .ifEmpty { transcriptBuffer.toString().trim() }
                                            .trim('"')
                                        runCatching { webSocket.close(1000, "Done") }
                                        if (cont.isActive) {
                                            cont.resumeWith(Result.success(finalReply.takeIf { it.isNotEmpty() }))
                                        }
                                    }
                                }
                            }

                            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                                if (cont.isActive) {
                                    cont.resumeWith(Result.success(null))
                                }
                            }

                            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                                val finalReply = textBuffer.toString().trim()
                                    .ifEmpty { transcriptBuffer.toString().trim() }
                                    .trim('"')
                                if (cont.isActive) {
                                    cont.resumeWith(Result.success(finalReply.takeIf { it.isNotEmpty() }))
                                }
                            }
                        })
                        cont.invokeOnCancellation {
                            runCatching { ws.cancel() }
                        }
                    }
                }
            }.getOrNull()

            if (!reply.isNullOrBlank() && !isRoboticBoilerplate(reply)) {
                return reply
            }
        }
        return null
    }

    private fun recordLog(
        context: Context,
        appLabel: String,
        senderName: String,
        incomingMessage: String,
        sentReply: String,
        usedAi: Boolean
    ) {
        val now = System.currentTimeMillis()
        val timeLabel = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(now))
        val entry = AutoReplyLogEntry(
            id = now,
            appLabel = appLabel,
            senderName = senderName,
            incomingMessage = incomingMessage,
            sentReply = sentReply,
            usedAi = usedAi,
            timestampLabel = timeLabel
        )
        val updated = (listOf(entry) + _replyLogFlow.value).take(15)
        _replyLogFlow.value = updated
        saveLogs(context, updated)
    }

    private fun saveLogs(context: Context, logs: List<AutoReplyLogEntry>) {
        val arr = JSONArray()
        logs.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("appLabel", item.appLabel)
                    put("senderName", item.senderName)
                    put("incomingMessage", item.incomingMessage)
                    put("sentReply", item.sentReply)
                    put("usedAi", item.usedAi)
                    put("timestampLabel", item.timestampLabel)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_AUTO_REPLY_LOGS_JSON, arr.toString())
            .apply()
    }

    private fun loadLogs(raw: String?): List<AutoReplyLogEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        AutoReplyLogEntry(
                            id = obj.optLong("id", System.currentTimeMillis()),
                            appLabel = obj.optString("appLabel", "WhatsApp"),
                            senderName = obj.optString("senderName", "Contact"),
                            incomingMessage = obj.optString("incomingMessage", ""),
                            sentReply = obj.optString("sentReply", ""),
                            usedAi = obj.optBoolean("usedAi", true),
                            timestampLabel = obj.optString("timestampLabel", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadConversationHistoryIfNeeded(context: Context) {
        if (isContextLoaded) return
        val raw = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_AUTO_REPLY_CONTEXT_JSON, null)
        synchronized(contextLock) {
            if (isContextLoaded) return
            if (!raw.isNullOrBlank()) {
                try {
                    val root = JSONObject(raw)
                    val keys = root.keys()
                    while (keys.hasNext()) {
                        val senderKey = keys.next()
                        if (senderKey.startsWith("preview|")) continue
                        val arr = root.optJSONArray(senderKey) ?: continue
                        val loaded = mutableListOf<ChatContextMessage>()
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val text = obj.optString("t", "").trim()
                            if (text.isEmpty()) continue
                            loaded.add(
                                ChatContextMessage(
                                    isFromOwner = obj.optBoolean("o", false),
                                    text = text,
                                    timestampMs = obj.optLong("ts", System.currentTimeMillis())
                                )
                            )
                        }
                        if (loaded.isNotEmpty()) {
                            val trimmed = loaded.takeLast(MAX_CONTEXT_MESSAGES_PER_SENDER).toMutableList()
                            val existing = perSenderConversationHistory[senderKey]
                            if (existing.isNullOrEmpty()) {
                                perSenderConversationHistory[senderKey] = trimmed
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to load saved WhatsApp context: ${e.message}")
                }
            }
            isContextLoaded = true
        }
    }

    private fun saveConversationHistory(context: Context) {
        val snapshotJson = synchronized(contextLock) {
            val sortedEntries = perSenderConversationHistory.entries
                .filter { !it.key.startsWith("preview|") && it.value.isNotEmpty() }
                .sortedByDescending { entry -> entry.value.maxOfOrNull { it.timestampMs } ?: 0L }
                .take(MAX_PERSISTED_SENDERS)
            JSONObject().apply {
                for ((senderKey, list) in sortedEntries) {
                    val arr = JSONArray()
                    list.takeLast(MAX_CONTEXT_MESSAGES_PER_SENDER).forEach { msg ->
                        arr.put(
                            JSONObject().apply {
                                put("o", msg.isFromOwner)
                                put("t", msg.text)
                                put("ts", msg.timestampMs)
                            }
                        )
                    }
                    put(senderKey, arr)
                }
            }.toString()
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_AUTO_REPLY_CONTEXT_JSON, snapshotJson)
            .apply()
    }
}
