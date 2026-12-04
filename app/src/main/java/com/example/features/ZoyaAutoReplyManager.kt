package com.example.features

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.example.ZoyaForegroundService
import com.example.chat.ZoyaChatGptManager
import com.example.live.VoicePreviewPlayer
import com.example.live.ZoyaLanguage
import com.example.live.ZoyaPersonality
import com.example.live.ZoyaState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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

    const val MODE_AI_SMART = "ai_smart"
    const val MODE_FIXED = "fixed"

    private const val DEFAULT_BUSY_MESSAGE =
        "Ami ekhon ektu busy achi, kaj sesh kore apnake call ba message korchi."

    val SUPPORTED_APPS = listOf("WhatsApp", "Messenger", "Telegram", "SMS")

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

    // Anti-loop & conversation caches
    private val lastProcessedSignature = ConcurrentHashMap<String, Pair<String, Long>>()
    private val lastReplyAtBySender = ConcurrentHashMap<String, Long>()
    private val lastSentReplyTextBySender = ConcurrentHashMap<String, Pair<String, Long>>()
    private val recentReplyTimestampsBySender = ConcurrentHashMap<String, MutableList<Long>>()
    private val perSenderConversationHistory = ConcurrentHashMap<String, MutableList<Pair<String, String>>>()

    @Volatile
    private var cachedEndpointKey: String = ""

    @Volatile
    private var cachedEndpointMode: String = "" // "gemini" or "vertex"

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
                "Human Style AI Auto-Reply ON for $appsText! Message asle tomar moto kore manush-er style-e nijei chat korbe."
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
        val lowerMsg = cleanMsg.lowercase()
        if (lowerSender == "you" || lowerSender == "ami" || lowerSender == appLabel.lowercase()) return
        if (lowerMsg.startsWith("you:") ||
            lowerMsg.contains("missed voice call") ||
            lowerMsg.contains("missed video call") ||
            lowerMsg.contains("incoming voice call") ||
            lowerMsg.contains("incoming video call") ||
            lowerMsg.contains("calling...") ||
            lowerMsg.contains("ringing...") ||
            lowerMsg.contains("new messages") && lowerMsg.contains("chats")
        ) {
            return
        }

        val senderKey = "${appLabel.lowercase()}|$lowerSender"
        val now = System.currentTimeMillis()

        // Skip echo of the reply we just sent
        val lastSent = lastSentReplyTextBySender[senderKey]
        if (lastSent != null && (now - lastSent.second) < 30_000L &&
            (cleanMsg.equals(lastSent.first, ignoreCase = true) || cleanMsg.contains(lastSent.first, ignoreCase = true))
        ) {
            return
        }

        // Deduplicate rapid notification re-posts for the same message
        val prevSig = lastProcessedSignature[senderKey]
        if (prevSig != null && prevSig.first == cleanMsg && (now - prevSig.second) < 12_000L) {
            return
        }
        lastProcessedSignature[senderKey] = cleanMsg to now

        // Minimum 2.5s spacing per sender so double-texts like "Hi" -> "Kemon acho?" aren't dropped
        val lastAt = lastReplyAtBySender[senderKey] ?: 0L
        if ((now - lastAt) < 2_500L) return

        // Anti-bot-loop guard: max 10 auto-replies to the same sender in a 3-minute window
        val timestamps = recentReplyTimestampsBySender.getOrPut(senderKey) { mutableListOf() }
        synchronized(timestamps) {
            timestamps.removeAll { now - it > 180_000L }
            if (timestamps.size >= 10) {
                Log.w(TAG, "Auto-reply rate limit reached for $cleanSender to avoid bot loop")
                return
            }
            timestamps.add(now)
        }
        lastReplyAtBySender[senderKey] = now

        val currentMode = _replyModeFlow.value
        val busyNote = _busyMessageFlow.value
        val shouldAnnounce = _voiceAnnounceFlow.value

        scope.launch {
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
                    pickNaturalFallbackReply(cleanMsg) to false
                }
            } else {
                busyNote to false
            }

            val sentOk = dispatchRemoteInputReply(appCtx, replyAction, replyText)
            if (sentOk) {
                lastSentReplyTextBySender[senderKey] = replyText to System.currentTimeMillis()
                appendHistoryTurn(senderKey, cleanMsg, replyText)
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
        }
    }

    suspend fun previewAutoReply(
        context: Context,
        senderName: String,
        sampleIncoming: String
    ): Pair<String, Boolean> {
        val appCtx = context.applicationContext
        syncIfCold(appCtx)
        val busyNote = _busyMessageFlow.value
        if (_replyModeFlow.value == MODE_FIXED) {
            return busyNote to false
        }
        val ai = generateAiSmartReply(
            context = appCtx,
            appLabel = "WhatsApp",
            senderKey = "preview|${senderName.lowercase()}",
            senderName = senderName.ifBlank { "Friend" },
            incomingMsg = sampleIncoming.ifBlank { "Kothai acho? Ki koro?" },
            busyReason = busyNote
        )
        return if (!ai.isNullOrBlank()) ai to true else pickNaturalFallbackReply(sampleIncoming) to false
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

    private fun appendHistoryTurn(senderKey: String, incoming: String, reply: String) {
        val list = perSenderConversationHistory.getOrPut(senderKey) { mutableListOf() }
        synchronized(list) {
            list.add(incoming to reply)
            while (list.size > 10) {
                list.removeAt(0)
            }
        }
    }

    private fun pickNaturalFallbackReply(incomingMsg: String): String {
        val lower = incomingMsg.lowercase(Locale.ROOT).trim()
        val isBanglaScript = incomingMsg.any { it in '\u0980'..'\u09FF' }
        val usesTui = Regex("\\b(tui|tor|toke|tore|ki re|re)\\b").containsMatchIn(lower)
        val isEnglish = !isBanglaScript && Regex("\\b(how are|what's up|where|hey|hello|bro|doing)\\b").containsMatchIn(lower)

        return when {
            isBanglaScript -> when {
                lower.contains("কেমন") -> "আলহামদুলিল্লাহ ভালো আছি! তুমি কেমন আছো?"
                lower.contains("কোথায়") || lower.contains("কোথায়") -> "বাসার দিকেই আছি, তুমি কই?"
                lower.contains("কি কর") || lower.contains("কী কর") -> "তেমন কিছু না, একটু ফ্রি হয়ে বসে আছি। তোমার কী খবর?"
                else -> "হ্যাঁ বলো, সব ঠিক আছে তো?"
            }
            usesTui -> when {
                lower.contains("kmn") || lower.contains("kemon") -> "Alhamdulillah bhaloi re, tui kemon achis?"
                lower.contains("kotha") || lower.contains("koi") -> "Ei to basar dikei achi, tui koi?"
                lower.contains("ki kor") -> "Temon kichu na re, bosei achi. Tui ki koris?"
                else -> "Haan bol, ki khobor tor?"
            }
            isEnglish -> when {
                lower.contains("how are") -> "Doing good! How about you?"
                lower.contains("where") -> "Just chilling around right now, what's up?"
                else -> "Hey! What's up, all good?"
            }
            lower.contains("kemon") || lower.contains("kmn") || lower.contains("ki obostha") ->
                listOf(
                    "Alhamdulillah bhaloi achi! Tumi kemon acho?",
                    "Ei to bhaloi cholche, tomar ki khobor?"
                ).random()
            lower.contains("kothay") || lower.contains("kothai") || lower.contains("koi") ->
                "Ei to ei dikei achi, bolo ki obostha?"
            lower.contains("ki kor") ->
                "Temon kichu na, emni free chilam. Tumi ki koro?"
            lower.contains("assalam") || lower.contains("salam") ->
                "Walaikum Assalam! Kemon acho?"
            lower == "hi" || lower == "hello" || lower == "hey" || lower == "hlw" ->
                listOf("Haan bolo, ki obostha?", "Hey, kemon acho?").random()
            else ->
                listOf("Accha, bolo ki hoyeche?", "Hmm bujhlam, tarpor bolo?", "Accha, sob thik ache to?").random()
        }
    }

    private fun generateAiSmartReply(
        context: Context,
        appLabel: String,
        senderKey: String,
        senderName: String,
        incomingMsg: String,
        busyReason: String
    ): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ownerName = prefs.getString("user_name", "")?.trim().orEmpty()
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val nowFormatted = SimpleDateFormat("EEEE, hh:mm a", Locale.getDefault()).format(Date())

        val recentTurns = perSenderConversationHistory[senderKey]?.let { list ->
            synchronized(list) { list.toList() }
        }.orEmpty()

        val previousRepliesNote = if (recentTurns.isNotEmpty()) {
            "Earlier replies in this chat (NEVER repeat these phrases or sentence structures): " +
                recentTurns.takeLast(5).joinToString(" | ") { "\"${it.second}\"" }
        } else {
            "First incoming message in this conversation."
        }

        // Only pass custom style/note if the user deliberately wrote something other than the stock busy presets
        val isStockBusyPreset = busyReason.isBlank() ||
            busyReason == DEFAULT_BUSY_MESSAGE ||
            busyReason.contains("busy achi", ignoreCase = true) ||
            busyReason.contains("ghumacchi", ignoreCase = true) ||
            busyReason.contains("bike/gari", ignoreCase = true) ||
            busyReason.contains("meeting/class", ignoreCase = true)

        val customHintLine = if (!isStockBusyPreset) {
            "\n            Optional user context note (weave in only if relevant): \"$busyReason\""
        } else {
            ""
        }

        val identityLine = if (ownerName.isNotEmpty()) {
            "You ARE $ownerName chatting directly on $appLabel with \"$senderName\"."
        } else {
            "You ARE the phone owner chatting directly in first person on $appLabel with \"$senderName\"."
        }

        val systemInstruction = """
            $identityLine
            Current local day & time: $nowFormatted
            Default regional language: ${language.label}.$customHintLine

            CRITICAL: CHAT 100% LIKE A REAL HUMAN — EXACTLY MATCHING THE SENDER'S STYLE:
            1. NEVER SAY "AMI BUSY ACHI", "I AM BUSY", "AMI ZOYA", OR "I AM AN ASSISTANT": Do NOT pretend to be an assistant handling messages, and do NOT give busy excuses! Reply in first person ("ami") exactly as if the owner themselves just picked up the phone and typed back naturally.
            2. MIRROR THE SENDER'S EXACT STYLE, TONE, LANGUAGE & ENERGY:
               - Look closely at how "$senderName" wrote their message:
                 * Casual Banglish with "tui/tor/re/bhai/mama/dost" -> reply in the exact same chill casual Banglish style ("tui/tor/re/bhai" etc.)!
                 * Warm Banglish with "tumi/tomar" -> reply naturally in warm everyday Banglish ("tumi/tomar").
                 * Respectful Banglish/Bangla with "apni/apnar" -> reply politely with "apni".
                 * Bengali Unicode script (বাংলা) -> reply in natural everyday Bengali script matching their formality.
                 * English (slang, bro/chill, or polite) -> reply in the exact same English style.
                 * Hindi / Hinglish -> reply in matching natural Hinglish.
                 * Romantic, affectionate, playful, funny, or emotional -> match their exact warmth, humor, and emoji vibe!
            3. ACTUALLY ANSWER WHAT THEY ASKED OR SAID: Directly react to their question, joke, topic, plan, or greeting like a real human friend/person—never send generic filler lines!
            4. REAL WHATSAPP TEXT LENGTH & RHYTHM: Keep it crisp and natural like a real human text (usually 1-2 short punchy sentences, ~4 to 30 words). Don't write essays or robotic bullet points.
            5. SAFETY BOUNDARY: Never leak passwords, OTPs, PINs, or bank/card info, and never promise money transfers.
            6. Output ONLY the raw WhatsApp reply text itself—no quotes, no markdown, no prefixes.
            $previousRepliesNote
        """.trimIndent()

        // 1. Try Gemini REST generateContent with real multi-turn conversation history
        val geminiKey = VoicePreviewPlayer.resolveAnyGeminiKey(context)
        if (geminiKey.isNotBlank()) {
            val geminiReply = callGeminiMultiTurn(
                apiKey = geminiKey,
                systemPrompt = systemInstruction,
                recentTurns = recentTurns,
                latestIncoming = incomingMsg
            )
            if (!geminiReply.isNullOrBlank()) return geminiReply
        }

        // 2. Fallback to ChatGPT key if configured
        val openAiKey = ZoyaChatGptManager.resolveApiKey(context)
        if (openAiKey.isNotBlank()) {
            val gptReply = callOpenAiMultiTurn(
                apiKey = openAiKey,
                systemPrompt = systemInstruction,
                recentTurns = recentTurns,
                latestIncoming = incomingMsg
            )
            if (!gptReply.isNullOrBlank()) return gptReply
        }

        return null
    }

    private fun callGeminiMultiTurn(
        apiKey: String,
        systemPrompt: String,
        recentTurns: List<Pair<String, String>>,
        latestIncoming: String
    ): String? {
        val isAq = apiKey.startsWith("AQ.", ignoreCase = true)
        val attempts = listOf(
            "gemini-2.5-flash" to true,
            "gemini-2.5-flash" to false,
            "gemini-2.0-flash" to false,
            "gemini-2.5-flash-lite" to false
        )
        val endpoints = if (!isAq) {
            listOf("gemini")
        } else if (cachedEndpointKey == apiKey && cachedEndpointMode == "vertex") {
            listOf("vertex", "gemini")
        } else {
            listOf("gemini", "vertex")
        }

        for (endpoint in endpoints) {
            var authRejectedEndpoint = false
            for ((modelId, includeThinking) in attempts) {
                val payload = buildJsonObject {
                    putJsonObject("systemInstruction") {
                        putJsonArray("parts") {
                            addJsonObject { put("text", systemPrompt) }
                        }
                    }
                    putJsonArray("contents") {
                        for ((pastIn, pastOut) in recentTurns.takeLast(8)) {
                            addJsonObject {
                                put("role", "user")
                                putJsonArray("parts") {
                                    addJsonObject { put("text", pastIn) }
                                }
                            }
                            addJsonObject {
                                put("role", "model")
                                putJsonArray("parts") {
                                    addJsonObject { put("text", pastOut) }
                                }
                            }
                        }
                        addJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                addJsonObject { put("text", latestIncoming) }
                            }
                        }
                    }
                    putJsonObject("generationConfig") {
                        put("temperature", 0.95)
                        put("topP", 0.95)
                        put("maxOutputTokens", 180)
                        if (includeThinking) {
                            putJsonObject("thinkingConfig") {
                                put("thinkingBudget", 0)
                            }
                        }
                    }
                }
                val reqBuilder = when {
                    endpoint == "vertex" -> Request.Builder()
                        .url("https://aiplatform.googleapis.com/v1beta1/publishers/google/models/$modelId:generateContent")
                        .header("x-goog-api-key", apiKey)
                    isAq -> Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent")
                        .header("x-goog-api-key", apiKey)
                    else -> Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$apiKey")
                }
                val req = reqBuilder
                    .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                try {
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            Log.w(TAG, "Gemini auto-reply HTTP ${resp.code} ($endpoint/$modelId)")
                            if (resp.code == 401 || resp.code == 403) {
                                authRejectedEndpoint = true
                                break
                            }
                            return@use
                        }
                        cachedEndpointKey = apiKey
                        cachedEndpointMode = endpoint
                        val body = resp.body?.string().orEmpty()
                        val root = json.parseToJsonElement(body).jsonObject
                        val reply = root["candidates"]
                            ?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("content")
                            ?.jsonObject?.get("parts")
                            ?.jsonArray?.firstOrNull()
                            ?.jsonObject?.get("text")
                            ?.jsonPrimitive?.content
                            ?.trim()
                            ?.trim('"')
                        if (!reply.isNullOrBlank()) return reply
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Gemini auto-reply error ($endpoint/$modelId): ${e.message}")
                }
                if (authRejectedEndpoint) break
            }
        }
        return null
    }

    private fun callOpenAiMultiTurn(
        apiKey: String,
        systemPrompt: String,
        recentTurns: List<Pair<String, String>>,
        latestIncoming: String
    ): String? {
        return try {
            val payload = JSONObject().apply {
                put("model", ZoyaChatGptManager.DEFAULT_MODEL)
                put("temperature", 0.9)
                put("max_tokens", 180)
                put(
                    "messages",
                    JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                        for ((pastIn, pastOut) in recentTurns.takeLast(8)) {
                            put(JSONObject().apply {
                                put("role", "user")
                                put("content", pastIn)
                            })
                            put(JSONObject().apply {
                                put("role", "assistant")
                                put("content", pastOut)
                            })
                        }
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", latestIncoming)
                        })
                    }
                )
            }
            val req = Request.Builder()
                .url("https://api.openai.com/v1/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string().orEmpty())
                root.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    ?.trim('"')
                    ?.takeIf { it.isNotBlank() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "OpenAI auto-reply fallback error: ${e.message}")
            null
        }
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
}
