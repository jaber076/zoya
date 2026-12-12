package com.example.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import com.example.license.ZoyaLicenseController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

class ToolExecutionEngine(private val context: Context) {

    companion object {
        private data class CachedLaunchableApp(
            val packageName: String,
            val label: String,
            val lowerLabel: String,
            val lowerPkg: String
        )

        @Volatile
        private var cachedApps: List<CachedLaunchableApp> = emptyList()

        @Volatile
        private var cachedAppsTimestampMs: Long = 0L
    }

    suspend fun execute(name: String, args: JsonObject): String = withContext(Dispatchers.IO) {
        val isAllowedInFreeTrial = name == "openZoyaWebsite" ||
            name == "goToSleepMode" ||
            (name == "openApp" && isZoyaWebsiteTarget(args["packageName"]?.jsonPrimitive?.content))

        if (!isAllowedInFreeTrial && !ZoyaLicenseController.isLicensedFullAccess()) {
            return@withContext "Locked: Free 10-minute trial allows natural voice conversation, going to sleep (goToSleepMode), and opening the official Zoya website (https://zoyaowner.ai.studio). All other Zoya features (Romantic features, Screen Share, Mobile Control, Calling, WhatsApp, Cyber Power tools, Reminders, Brain save) require a Zoya Pro License Key. Politely tell the user that in Free mode only talking, sleep/wake, and opening Zoya's website are free, and they can ask you to open Zoya's website to buy a Pro License Key."
        }
        try {
            when (name) {
                "openZoyaWebsite" -> {
                    openOfficialZoyaWebsite()
                }
                "triggerVirtualHugAndHeartbeat" -> {
                    val affectionType = args["affectionType"]?.jsonPrimitive?.content ?: "hug"
                    com.example.features.ZoyaRomanticFeaturesManager.triggerVirtualHugAndHeartbeat(context, affectionType)
                }
                "generateRomanticShayari" -> {
                    val style = args["style"]?.jsonPrimitive?.content ?: "romantic"
                    val autoType = args["autoType"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                    com.example.features.ZoyaRomanticFeaturesManager.generateRomanticShayariOrLoveNote(style, autoType)
                }
                "setRomanticNickname" -> {
                    val nickname = args["nickname"]?.jsonPrimitive?.content ?: "Jaan"
                    com.example.features.ZoyaRomanticFeaturesManager.setCustomNickname(context, nickname)
                }
                "triggerJealousOrMissYouMode" -> {
                    val triggerType = args["triggerType"]?.jsonPrimitive?.content ?: "miss_you"
                    com.example.features.ZoyaRomanticFeaturesManager.triggerJealousOrMissYouReaction(context, triggerType)
                }
                "startScreenShare" -> {
                    com.example.screenshare.ZoyaScreenShareManager.requestStartScreenShare(context)
                }
                "stopScreenShare" -> {
                    com.example.screenshare.ZoyaScreenShareManager.stopScreenShare(notifyAi = false)
                }
                "readAndTranslateScreen" -> {
                    val targetLang = args["targetLanguage"]?.jsonPrimitive?.content ?: "Bangla"
                    readCurrentScreenContent(targetLang)
                }
                "readLatestNotifications" -> {
                    com.example.features.ZoyaSmartFeaturesManager.getRecentNotificationsReport()
                }
                "setVoiceReminder" -> {
                    val title = (args["title"] ?: args["message"])?.jsonPrimitive?.content ?: "Reminder"
                    val minutes = (args["minutesFromNow"] ?: args["delayMinutes"])?.jsonPrimitive?.content?.toIntOrNull() ?: 5
                    com.example.features.ZoyaSmartFeaturesManager.scheduleVoiceReminder(context, title, minutes)
                }
                "setSystemAlarm" -> {
                    val hour = (args["hour24"] ?: args["hour"])?.jsonPrimitive?.content?.toIntOrNull() ?: 7
                    val minute = args["minute"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    val label = args["label"]?.jsonPrimitive?.content ?: "Zoya Alarm"
                    com.example.features.ZoyaSmartFeaturesManager.setSystemAlarm(context, hour, minute, label)
                }
                "getPrayerTimes" -> {
                    val city = args["city"]?.jsonPrimitive?.content ?: "Dhaka"
                    com.example.features.ZoyaSmartFeaturesManager.getPrayerSchedule(city)
                }
                "getBatteryStatus" -> {
                    com.example.features.ZoyaSmartFeaturesManager.getBatteryStatusReport(context)
                }
                "runSmartRoutine" -> {
                    val routineName = args["routineName"]?.jsonPrimitive?.content ?: "good_night"
                    com.example.features.ZoyaSmartFeaturesManager.executeSmartRoutine(context, routineName)
                }
                "scrollScreen" -> {
                    val direction = args["direction"]?.jsonPrimitive?.content ?: "down"
                    com.example.accessibility.ZoyaAccessibilityService.performScrollGesture(direction)
                }
                "controlReelsAutoScroll" -> {
                    val enabled = args["enabled"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true
                    val intervalSec = args["intervalSeconds"]?.jsonPrimitive?.content?.toIntOrNull()
                    if (intervalSec != null) {
                        com.example.features.ZoyaReelsAutoScrollManager.setIntervalSeconds(context, intervalSec)
                    }
                    com.example.features.ZoyaReelsAutoScrollManager.setAutoScrollEnabled(context, enabled)
                }
                "navigateSystemScreen" -> {
                    val action = args["action"]?.jsonPrimitive?.content ?: "back"
                    com.example.accessibility.ZoyaAccessibilityService.performSystemNavigation(action)
                }
                "takeVoicePhoto" -> {
                    val cameraType = args["cameraType"]?.jsonPrimitive?.content ?: "front"
                    com.example.features.ZoyaExtraPowerFeatures.triggerVoicePhotoCapture(context, cameraType)
                }
                "triggerFindMyPhone" -> {
                    com.example.features.ZoyaExtraPowerFeatures.startFindMyPhoneSiren(context)
                }
                "stopFindMyPhone" -> {
                    com.example.features.ZoyaExtraPowerFeatures.stopFindMyPhoneSiren(context)
                }
                "getLiveWeather" -> {
                    val city = args["city"]?.jsonPrimitive?.content ?: "Dhaka"
                    com.example.features.ZoyaExtraPowerFeatures.fetchLiveWeatherReport(city)
                }
                "typeTextOnScreen" -> {
                    val text = args["text"]?.jsonPrimitive?.content ?: ""
                    val autoSubmit = (args["autoSend"] ?: args["autoSubmit"])?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                    val isComment = (args["isComment"] ?: args["isSocialComment"])?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                    if (isComment) {
                        com.example.accessibility.ZoyaAccessibilityService.postSocialCommentOnScreen(text)
                    } else {
                        com.example.accessibility.ZoyaAccessibilityService.typeTextIntoFocusedField(text, autoSubmit)
                    }
                }
                "controlPhoneCall" -> {
                    val action = args["action"]?.jsonPrimitive?.content ?: "answer"
                    val speaker = (args["speakerOn"] ?: args["speakerphone"])?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true
                    com.example.features.ZoyaCyberPowerManager.controlIncomingCall(context, action, speaker)
                }
                "controlMediaPlayback" -> {
                    val action = (args["command"] ?: args["action"])?.jsonPrimitive?.content ?: "play_pause"
                    com.example.features.ZoyaCyberPowerManager.controlMediaPlayback(context, action)
                }
                "manageExpenseHisab" -> {
                    val action = args["action"]?.jsonPrimitive?.content ?: "summary"
                    val item = args["item"]?.jsonPrimitive?.content ?: "Expense"
                    val amount = (args["amount"] ?: args["amountTaka"])?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
                    if (action.lowercase().contains("add") || action.lowercase().contains("log") || amount > 0.0) {
                        com.example.features.ZoyaCyberPowerManager.logExpense(context, item, amount)
                    } else {
                        com.example.features.ZoyaCyberPowerManager.getExpenseSummary(context)
                    }
                }
                "screenGestureOrLock" -> {
                    val action = args["action"]?.jsonPrimitive?.content?.lowercase() ?: "double_tap"
                    val explicitCount = (args["tapCount"] ?: args["repeatCount"])?.jsonPrimitive?.content?.toIntOrNull()
                    val count = (explicitCount ?: 5).coerceIn(1, 25)
                    val targetText = args["targetText"]?.jsonPrimitive?.content ?: ""
                    when {
                        action.contains("lock") -> com.example.accessibility.ZoyaAccessibilityService.lockScreenNow()
                        action.contains("rapid") || (explicitCount != null && explicitCount > 2 && !action.contains("double")) ->
                            com.example.accessibility.ZoyaAccessibilityService.rapidTapScreen(count, targetText)
                        else -> com.example.accessibility.ZoyaAccessibilityService.doubleTapScreenCenter()
                    }
                }
                "triggerEmergencySos" -> {
                    val rawContact = (args["contactName"] ?: args["contact"])?.jsonPrimitive?.content?.trim().orEmpty()
                    val resolvedNumber = if (rawContact.isNotEmpty() && rawContact.count { it.isDigit() } < 7) {
                        findContactsWithAliases(rawContact).firstOrNull()?.second ?: rawContact
                    } else {
                        rawContact
                    }
                    com.example.features.ZoyaCyberPowerManager.triggerEmergencySos(context, resolvedNumber)
                }
                "cyberSystemRadarAndBooster" -> {
                    val mode = args["mode"]?.jsonPrimitive?.content?.lowercase() ?: "scan"
                    when {
                        mode.contains("boost") || mode.contains("cool") || mode.contains("clean") ->
                            com.example.features.ZoyaCyberPowerManager.cooldownAndBoostPhone(context)
                        else ->
                            com.example.features.ZoyaCyberPowerManager.getCyberSystemReport(context)
                    }
                }
                "setAntiTheftGuard" -> {
                    val enabled = args["enabled"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true
                    com.example.features.ZoyaTouchGuardManager.setTouchGuardArmed(context, enabled, fromVoice = true)
                }
                "manageIntruderSelfie" -> {
                    val action = args["action"]?.jsonPrimitive?.content?.trim()?.lowercase() ?: "status"
                    when {
                        action.contains("enable") || action.contains("on") || action.contains("start") ->
                            com.example.features.ZoyaIntruderSelfieManager.setEnabled(context, true)
                        action.contains("disable") || action.contains("off") || action.contains("stop") ->
                            com.example.features.ZoyaIntruderSelfieManager.setEnabled(context, false)
                        action.contains("test") ->
                            com.example.features.ZoyaIntruderSelfieManager.triggerManualTestCapture(context)
                        action.contains("clear") || action.contains("delete") -> {
                            com.example.features.ZoyaIntruderSelfieManager.clearAllCaptures(context)
                            "All Intruder Vault records have been cleared."
                        }
                        else ->
                            com.example.features.ZoyaIntruderSelfieManager.getVoiceSummaryReport(context)
                    }
                }
                "runAutoPilotChain" -> {
                    val appName = args["appName"]?.jsonPrimitive?.content ?: "YouTube"
                    val searchQuery = args["searchQuery"]?.jsonPrimitive?.content ?: ""
                    val clickTarget = args["clickTarget"]?.jsonPrimitive?.content ?: searchQuery
                    com.example.features.ZoyaCyberPowerManager.runAutoPilotChain(context, appName, searchQuery, clickTarget)
                }
                "setAutoReplyMode" -> {
                    val enabled = args["enabled"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true
                    val customMsg = args["customMessage"]?.jsonPrimitive?.content ?: ""
                    val mode = args["mode"]?.jsonPrimitive?.content
                    com.example.features.ZoyaAutoReplyManager.setAutoReplyEnabled(
                        context = context,
                        enabled = enabled,
                        customMessage = customMsg,
                        mode = mode
                    )
                }
                "convertCurrencyOrMath" -> {
                    val expr = args["expression"]?.jsonPrimitive?.content?.trim().orEmpty()
                    val parsedAmountFromExpr = Regex("([0-9]+(?:\\.[0-9]+)?)").find(expr)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                    val parsedCurrFromExpr = Regex("([A-Za-z]{3,})").find(expr)?.groupValues?.getOrNull(1)
                    val amount = args["amount"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: parsedAmountFromExpr ?: 100.0
                    val fromCurrency = args["fromCurrency"]?.jsonPrimitive?.content ?: parsedCurrFromExpr ?: "USD"
                    com.example.features.ZoyaCyberPowerManager.convertCurrencyOrCalculate(amount, fromCurrency)
                }
                "saveScreenHighlight" -> {
                    com.example.features.ZoyaCyberPowerManager.saveCurrentScreenHighlight(context)
                }
                "clipboardGenie" -> {
                    val action = args["action"]?.jsonPrimitive?.content ?: "read"
                    val text = (args["text"] ?: args["textToCopy"])?.jsonPrimitive?.content ?: ""
                    com.example.features.ZoyaCyberPowerManager.handleClipboardGenie(context, action, text)
                }
                "runZoyaBossBriefing" -> {
                    com.example.features.ZoyaCyberPowerManager.buildZoyaBossBriefing(context)
                }
                "openApp" -> {
                    val appName = (args["packageName"] ?: args["appName"] ?: args["app"] ?: args["name"])?.jsonPrimitive?.content
                        ?: return@withContext "Error: Missing app name"
                    if (isZoyaWebsiteTarget(appName)) {
                        openOfficialZoyaWebsite()
                    } else {
                        openAppGeneric(appName)
                    }
                }
                "closeApp" -> {
                    val appName = (args["appName"] ?: args["packageName"] ?: args["app"] ?: args["name"])?.jsonPrimitive?.content ?: "current"
                    closeAppGeneric(appName)
                }
                "searchAndCallContact" -> {
                    val contactName = args["contactName"]?.jsonPrimitive?.content ?: return@withContext "Error: Missing contactName"
                    val useDialer = args["useDialer"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                    val simSlot = args["simSlot"]?.jsonPrimitive?.content?.toIntOrNull()
                    callContact(contactName, useDialer, simSlot)
                }
                "sendWhatsAppMessage" -> {
                    val contactName = args["contactName"]?.jsonPrimitive?.content ?: return@withContext "Error: Missing contactName"
                    val message = args["message"]?.jsonPrimitive?.content ?: ""
                    val platform = args["platform"]?.jsonPrimitive?.content ?: "whatsapp"
                    sendDirectMessage(contactName, message, platform)
                }
                "sendDirectChatMessage" -> {
                    val contactName = args["contactName"]?.jsonPrimitive?.content ?: "last"
                    val message = args["message"]?.jsonPrimitive?.content ?: ""
                    val platform = args["platform"]?.jsonPrimitive?.content ?: "auto"
                    sendDirectMessage(contactName, message, platform)
                }
                "controlBluetoothDevice" -> {
                    val action = args["action"]?.jsonPrimitive?.content ?: "status"
                    val targetDevice = args["deviceName"]?.jsonPrimitive?.content ?: ""
                    com.example.features.ZoyaRemoteBluetoothLightManager.controlBluetoothConnection(
                        context = context,
                        actionRaw = action,
                        deviceNameRaw = targetDevice
                    )
                }
                "setClapWhistlePhoneFinder" -> {
                    val action = args["action"]?.jsonPrimitive?.content?.lowercase() ?: "enable"
                    if (action.contains("test") || action.contains("demo")) {
                        com.example.features.ZoyaRemoteBluetoothLightManager.triggerClapOrWhistleResponse(
                            context = context,
                            detectedBy = "Clap & Whistle Test"
                        )
                        "Clap & Whistle to Find Phone test triggered! Flashing torch and calling out: 'Boss, ami ekhane!'"
                    } else {
                        val enabled = !action.contains("disable") && !action.contains("off") && !action.contains("false")
                        com.example.features.ZoyaRemoteBluetoothLightManager.setClapWhistleFinderEnabled(context, enabled)
                    }
                }
                "sendGmail" -> {
                    val recipient = args["recipientEmail"]?.jsonPrimitive?.content ?: ""
                    val subject = args["subject"]?.jsonPrimitive?.content ?: ""
                    val body = args["body"]?.jsonPrimitive?.content ?: ""
                    sendEmail(recipient, subject, body)
                }
                "searchYouTube" -> {
                    val query = args["query"]?.jsonPrimitive?.content ?: return@withContext "Error: Missing query"
                    searchYouTube(query)
                }
                "adjustVolume" -> {
                    val direction = args["direction"]?.jsonPrimitive?.content ?: return@withContext "Error: Missing direction (up/down/mute/unmute/max)"
                    adjustSystemVolume(direction)
                }
                "toggleTorch" -> {
                    val rawState = (args["state"] ?: args["enable"])?.jsonPrimitive?.content?.trim()?.lowercase()
                        ?: return@withContext "Error: Missing state (on/off)"
                    val normState = if (rawState == "on" || rawState == "true" || rawState == "1") "on" else "off"
                    toggleTorch(normState)
                }
                "setBrightness" -> {
                    val levelStr = (args["level"] ?: args["percent"] ?: args["brightness"])?.jsonPrimitive?.content
                        ?: return@withContext "Error: Missing level"
                    val level = (levelStr.toIntOrNull() ?: 50).coerceIn(1, 100)
                    setBrightness(level)
                }
                "setVolumePercent" -> {
                    val percentStr = (args["percent"] ?: args["level"])?.jsonPrimitive?.content
                        ?: return@withContext "Error: Missing percent"
                    val percent = (percentStr.toIntOrNull() ?: 50).coerceIn(0, 100)
                    setVolumePercent(percent)
                }
                "openNotificationPanel" -> {
                    openNotificationPanel()
                }
                "openQuickSettings" -> {
                    val service = com.example.accessibility.ZoyaAccessibilityService.instance
                    if (service != null && service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) {
                        "Opened quick settings panel."
                    } else "Failed to open."
                }
                "clickTextOnScreen" -> {
                    val text = args["text"]?.jsonPrimitive?.content ?: return@withContext "Error: Missing text"
                    val success = com.example.accessibility.ZoyaAccessibilityService.clickTextOnScreen(text)
                    if (success) "Clicked on '$text'." else "Failed to click on '$text'."
                }
                "getSimCardInfo" -> {
                    getSimCardInfo()
                }
                "playMedia" -> {
                    val query = args["query"]?.jsonPrimitive?.content ?: return@withContext "Error: Missing query"
                    playMedia(query)
                }
                "saveBrainMemory" -> {
                    val categoryRaw = args["category"]?.jsonPrimitive?.content ?: "MEMORY"
                    val content = args["content"]?.jsonPrimitive?.content ?: return@withContext "Error: Missing content"
                    saveBrainMemory(categoryRaw, content)
                }
                "removeBrainMemory" -> {
                    val query = args["query"]?.jsonPrimitive?.content ?: return@withContext "Error: Missing query"
                    removeBrainMemory(query)
                }
                "goToSleepMode" -> {
                    val service = com.example.ZoyaForegroundService.activeService
                    com.example.overlay.ZoyaOverlayManager.hide()
                    if (service != null) {
                        service.scheduleSleepAfterGoodbye(hideOrbImmediately = true, maxWaitMs = 4600L)
                        "Floating orb hidden and Sleep Mode armed with wake-word ('Hey Zoya' / 'Wake up Zoya' / 'Hey Arohi'). Say one very short sweet goodbye (under 8 words) now, then you will immediately enter sleep mode."
                    } else {
                        "Zoya is already sleeping and floating orb is hidden."
                    }
                }
                "showChargingAnimation" -> {
                    com.example.overlay.ZoyaChargingAnimationManager.showPreview(context)
                    "Showing Zoya's glowing charging animation right now."
                }
                else -> "Error: Tool $name not found."
            }
        } catch (e: Exception) {
            "Error executing $name: ${e.message}"
        }
    }

    private fun readCurrentScreenContent(targetLanguage: String): String {
        val visibleText = com.example.accessibility.ZoyaAccessibilityService.extractVisibleScreenText()
        val isScreenSharing = com.example.screenshare.ZoyaScreenShareManager.isSharingFlow.value
        return when {
            visibleText.isNotBlank() -> {
                "Visible text on screen right now: \"$visibleText\". Read or translate this clearly into $targetLanguage for the user."
            }
            isScreenSharing -> {
                "Live Screen Share is active. Read and translate the visible content from the latest live screen frame into $targetLanguage for the user."
            }
            com.example.accessibility.ZoyaAccessibilityService.instance == null -> {
                "To read or translate screen text without Screen Share, either say 'Screen share on koro' or enable Zoya Automation Service in Android Settings > Accessibility."
            }
            else -> {
                "No readable text was detected on the active screen. Ask the user to turn on Screen Share ('Screen share on koro') so you can visually see the screen image."
            }
        }
    }

    private fun isZoyaWebsiteTarget(rawTarget: String?): Boolean {
        val lower = rawTarget?.trim()?.lowercase() ?: return false
        return lower.contains("zoyaowner") ||
            lower.contains("zoya website") ||
            lower.contains("official website") ||
            lower == "website" ||
            lower.contains("license")
    }

    private fun openOfficialZoyaWebsite(): String {
        return try {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse(com.example.license.ZoyaLicenseApiClient.DEFAULT_BASE_URL)
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opened Zoya official website (https://zoyaowner.ai.studio)."
        } catch (e: Exception) {
            "Failed to open Zoya website: ${e.message}"
        }
    }

    private suspend fun saveBrainMemory(categoryRaw: String, content: String): String {
        val category = com.example.brain.BrainCategory.fromWire(categoryRaw)
        val repo = com.example.brain.ZoyaBrainRepository(context)
        val result = repo.saveOrUpdateVoiceMemory(category, content)
        return result.fold(
            onSuccess = { msg -> msg },
            onFailure = { err ->
                "Failed to save to Zoya Brain: ${err.message}"
            }
        )
    }

    private suspend fun removeBrainMemory(query: String): String {
        val repo = com.example.brain.ZoyaBrainRepository(context)
        val result = repo.removeVoiceMemory(query)
        return result.fold(
            onSuccess = { removedCount ->
                if (removedCount > 0) "Removed $removedCount matching item(s) from Zoya Brain."
                else "No matching item found in Zoya Brain for '$query'."
            },
            onFailure = { err ->
                "Failed to remove from Zoya Brain: ${err.message}"
            }
        )
    }

    internal fun normalizeAppQuery(raw: String): String {
        var cleaned = raw.trim().lowercase()
        val bengaliMap = listOf(
            "হোয়াটসঅ্যাপ বিজনেস" to "whatsapp business",
            "হোয়াটসঅ্যাপ বিজনেস" to "whatsapp business",
            "হোয়াটসঅ্যাপ" to "whatsapp",
            "হোয়াটসঅ্যাপ" to "whatsapp",
            "ইউটিউব মিউজিক" to "yt music",
            "ইউটিউব" to "youtube",
            "ফেসবুক লাইট" to "facebook lite",
            "ফেসবুক" to "facebook",
            "মেসেঞ্জার লাইট" to "messenger",
            "মেসেঞ্জার" to "messenger",
            "টেলিগ্রাম" to "telegram",
            "ইনস্টাগ্রাম" to "instagram",
            "টিকটক" to "tiktok",
            "স্ন্যাপচ্যাট" to "snapchat",
            "ইমো" to "imo",
            "বিকাশ" to "bkash",
            "নগদ" to "nagad",
            "রকেট" to "rocket",
            "উপায়" to "upay",
            "উপায়" to "upay",
            "দারাজ" to "daraz",
            "পাঠাও" to "pathao",
            "ফুডপান্ডা" to "foodpanda",
            "স্পটিফাই" to "spotify",
            "নেটফ্লিক্স" to "netflix",
            "টুইটার" to "twitter",
            "চ্যাটজিপিটি" to "chatgpt",
            "গুগল ম্যাপস" to "google maps",
            "গুগল ফটোজ" to "photos",
            "গুগল" to "google",
            "সেটিংস" to "settings",
            "সেটিং" to "settings",
            "ক্যামেরা" to "camera",
            "গ্যালারি" to "gallery",
            "ফটো" to "photos",
            "ক্রোম" to "chrome",
            "ব্রাউজার" to "chrome",
            "প্লে স্টোর" to "play store",
            "ম্যাপস" to "maps",
            "ম্যাপ" to "maps",
            "জিমেইল" to "gmail",
            "ক্যালকুলেটর" to "calculator",
            "ক্যালেন্ডার" to "calendar",
            "ঘড়ি" to "clock",
            "কন্টাক্টস" to "contacts",
            "ডায়ালার" to "phone",
            "ফোন" to "phone"
        )
        for ((bn, en) in bengaliMap) {
            if (cleaned.contains(bn)) {
                cleaned = cleaned.replace(bn, " $en ")
            }
        }
        // Strip common Bengali filler tokens safely on token boundaries (plus attached -টা/-টি suffix on words)
        val bnStandaloneFillers = listOf(
            "অ্যাপটা", "অ্যাপটি", "অ্যাপ", "খোলো", "খুলো", "খুল", "খোল",
            "ওপেন", "চালু", "বন্ধ", "করো", "করুন", "কর", "দাও", "একটু", "প্লিজ",
            "জোয়া", "জোয়া", "টা", "টি"
        )
        for (filler in bnStandaloneFillers) {
            cleaned = cleaned.replace(Regex("(^|\\s)${Regex.escape(filler)}(?=\\s|$)"), "$1 ")
        }
        cleaned = cleaned
            .replace(Regex("([\\u0980-\\u09FF]{2,})(?:টা|টি)(?=\\s|$)"), "$1")
            .replace(
                Regex("\\b(open|close|launch|start|exit|quit|stop|kill|app|application|kholo|khulo|kola|chalu|bondho|bandho|clos|koro|karo|dao|please|ektu|zoya|ta|ti)\\b"),
                " "
            )
            .replace(Regex("\\s+"), " ")
            .trim()
        return when (cleaned) {
            "whats app", "whtsapp", "what's app", "whatsup", "wa" -> "whatsapp"
            "wa business", "whatsapp business app" -> "whatsapp business"
            "you tube", "yt" -> "youtube"
            "ytmusic", "youtube music app" -> "yt music"
            "fb" -> "facebook"
            "fb lite" -> "facebook lite"
            "insta", "ig" -> "instagram"
            "tik tok" -> "tiktok"
            "snap" -> "snapchat"
            "calc" -> "calculator"
            "gpt" -> "chatgpt"
            "gmaps" -> "maps"
            "setting" -> "settings"
            else -> cleaned.ifEmpty { raw.trim().lowercase() }
        }
    }

    private fun launchIntentSafely(intent: Intent): Boolean {
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        )
        val a11y = com.example.accessibility.ZoyaAccessibilityService.instance
        if (a11y != null) {
            val startedViaA11y = runCatching {
                a11y.startActivity(intent)
                true
            }.getOrDefault(false)
            if (startedViaA11y) return true
        }
        val startedViaContext = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (startedViaContext) return true

        return runCatching {
            val pi = android.app.PendingIntent.getActivity(
                context,
                (System.currentTimeMillis() and 0x7FFF).toInt(),
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            pi.send()
            true
        }.getOrDefault(false)
    }

    fun resolveLaunchableAppPackage(appName: String): Pair<String, String>? {
        val lowerName = normalizeAppQuery(appName)
        if (lowerName.isEmpty()) return null
        val pm = context.packageManager

        val knownPackages = mapOf(
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "whatsapp business" to listOf("com.whatsapp.w4b", "com.whatsapp"),
            "youtube" to listOf("com.google.android.youtube"),
            "yt music" to listOf("com.google.android.apps.youtube.music"),
            "youtube music" to listOf("com.google.android.apps.youtube.music"),
            "facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
            "facebook lite" to listOf("com.facebook.lite", "com.facebook.katana"),
            "messenger" to listOf("com.facebook.orca", "com.facebook.mlite"),
            "instagram" to listOf("com.instagram.android"),
            "telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web"),
            "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
            "imo" to listOf("com.imo.android.imoim"),
            "chrome" to listOf("com.android.chrome"),
            "gmail" to listOf("com.google.android.gm"),
            "maps" to listOf("com.google.android.apps.maps"),
            "google maps" to listOf("com.google.android.apps.maps"),
            "play store" to listOf("com.android.vending"),
            "google" to listOf("com.google.android.googlequicksearchbox"),
            "photos" to listOf("com.google.android.apps.photos"),
            "bkash" to listOf("com.bKash.customerapp"),
            "nagad" to listOf("com.konasl.nagad"),
            "rocket" to listOf("com.dbbl.mbs.apps.main"),
            "upay" to listOf("com.ucb.upay"),
            "daraz" to listOf("com.daraz.android"),
            "pathao" to listOf("com.pathao.user"),
            "foodpanda" to listOf("com.global.foodpanda.android"),
            "snapchat" to listOf("com.snapchat.android"),
            "netflix" to listOf("com.netflix.mediaclient"),
            "twitter" to listOf("com.twitter.android"),
            "x" to listOf("com.twitter.android"),
            "chatgpt" to listOf("com.openai.chatgpt"),
            "spotify" to listOf("com.spotify.music"),
            "settings" to listOf("com.android.settings")
        )
        knownPackages[lowerName]?.forEach { candidatePkg ->
            if (runCatching { pm.getLaunchIntentForPackage(candidatePkg) }.getOrNull() != null) {
                val appInfo = runCatching { pm.getApplicationInfo(candidatePkg, 0) }.getOrNull()
                val label = appInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
                    ?.takeIf { it.isNotBlank() }
                    ?: lowerName.replaceFirstChar { it.uppercase() }
                return candidatePkg to label
            }
        }

        val now = System.currentTimeMillis()
        var apps = cachedApps
        if (apps.isEmpty() || (now - cachedAppsTimestampMs) > 60_000L) {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolvedInfos = runCatching { pm.queryIntentActivities(launcherIntent, 0) }.getOrDefault(emptyList())
            val built = ArrayList<CachedLaunchableApp>(resolvedInfos.size.coerceAtLeast(32))
            val seenPkgs = HashSet<String>(resolvedInfos.size.coerceAtLeast(32))
            for (ri in resolvedInfos) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (!seenPkgs.add(pkg)) continue
                val label = runCatching { ri.loadLabel(pm).toString().trim() }.getOrDefault("")
                built.add(
                    CachedLaunchableApp(
                        packageName = pkg,
                        label = label.ifEmpty { pkg.substringAfterLast('.') },
                        lowerLabel = label.lowercase(),
                        lowerPkg = pkg.lowercase()
                    )
                )
            }
            if (built.isEmpty()) {
                val installed = runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList())
                for (app in installed) {
                    val pkg = app.packageName ?: continue
                    if (!seenPkgs.add(pkg)) continue
                    if (runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull() == null) continue
                    val label = runCatching { pm.getApplicationLabel(app).toString().trim() }.getOrDefault("")
                    built.add(
                        CachedLaunchableApp(
                            packageName = pkg,
                            label = label.ifEmpty { pkg.substringAfterLast('.') },
                            lowerLabel = label.lowercase(),
                            lowerPkg = pkg.lowercase()
                        )
                    )
                }
            }
            apps = built
            cachedApps = built
            cachedAppsTimestampMs = now
        }

        var bestPkg: String? = null
        var bestLabel = appName
        var bestScore = 0

        for (app in apps) {
            val lowerLabel = app.lowerLabel
            val lowerPkg = app.lowerPkg

            val score = when {
                lowerLabel == lowerName -> 100
                lowerLabel.startsWith(lowerName) -> 85
                lowerName.startsWith(lowerLabel) && lowerLabel.length >= 3 -> 80
                lowerPkg == lowerName -> 75
                lowerPkg.endsWith(".$lowerName") -> 65
                lowerLabel.contains(lowerName) -> 55
                lowerName.contains(lowerLabel) && lowerLabel.length >= 3 -> 50
                lowerName.length >= 4 &&
                    lowerLabel.firstOrNull() == lowerName.firstOrNull() &&
                    kotlin.math.abs(lowerLabel.length - lowerName.length) <= 1 &&
                    levenshtein(lowerLabel, lowerName) == 1 -> 45
                lowerPkg.contains(lowerName) -> 35
                else -> 0
            }
            if (score > bestScore) {
                bestScore = score
                bestPkg = app.packageName
                bestLabel = app.label.ifBlank { appName }
                if (score == 100) break
            }
        }
        return bestPkg?.let { it to bestLabel }
    }

    fun openAppGeneric(appName: String): String {
        val cleaned = normalizeAppQuery(appName)

        if (cleaned == "camera" || cleaned == "kamera") {
            val intent = Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            if (launchIntentSafely(intent)) {
                return "Camera opened."
            }
        }

        if (cleaned == "settings" || cleaned == "setting") {
            val intent = Intent(android.provider.Settings.ACTION_SETTINGS)
            if (launchIntentSafely(intent)) {
                return "Settings opened."
            }
        }

        val resolved = resolveLaunchableAppPackage(appName)
            ?: return "Could not find an installed app matching '$appName'."

        val (targetPackage, resolvedLabel) = resolved
        val launchIntent = context.packageManager.getLaunchIntentForPackage(targetPackage)
        if (launchIntent != null && launchIntentSafely(launchIntent)) {
            return "App '$resolvedLabel' opened successfully."
        }
        return "Could not launch app '$resolvedLabel'."
    }

    fun closeAppGeneric(appName: String): String {
        val trimmed = appName.trim()
        val cleaned = normalizeAppQuery(trimmed)
        val wantsCurrent = trimmed.isEmpty() ||
            cleaned.isEmpty() ||
            cleaned == "current" ||
            cleaned == "this" ||
            cleaned == "this app" ||
            cleaned == "active" ||
            cleaned == "ei" ||
            cleaned == "ei app"

        val resolved = if (wantsCurrent) null else resolveLaunchableAppPackage(trimmed)
        val targetPkg = resolved?.first
        val targetLabel = resolved?.second ?: if (wantsCurrent) "active app" else trimmed

        // 1. Terminate background processes if a target package is known
        if (targetPkg != null && targetPkg != context.packageName) {
            runCatching {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                am?.killBackgroundProcesses(targetPkg)
            }
        }

        // 2. If Accessibility Service is active, use it to close foreground window to Home
        val a11y = com.example.accessibility.ZoyaAccessibilityService.instance
        if (a11y != null) {
            return com.example.accessibility.ZoyaAccessibilityService.closeAppOnScreen(targetPkg, targetLabel)
        }

        // 3. Zero-permission fallback: navigate directly to Android Home screen launcher
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
        }
        val wentHome = launchIntentSafely(homeIntent)
        return if (wentHome) {
            "Closed $targetLabel and returned to Home screen."
        } else {
            "Closed $targetLabel background process."
        }
    }

    private fun callContact(nameOrNumber: String, useDialer: Boolean = false, simSlot: Int? = null): String {
        val cleanTarget = nameOrNumber.trim()
        if (cleanTarget == "121" || cleanTarget == "*121#") {
            return "ERROR: You tried to call 121 instead of using the contact name. DO NOT invent numbers. Use the contact name provided by the user."
        }

        val isNumber = cleanTarget.count { it.isDigit() } >= 7 || cleanTarget.matches(Regex("^[0-9+\\-*#]+$"))

        val number = if (isNumber) {
            cleanTarget.replace(Regex("[^0-9+*#]"), "")
        } else {
            val matches = findContactsWithAliases(cleanTarget)
            if (matches.isEmpty()) {
                return "Ami '$cleanTarget' name paini. English o Bangla dui bhabei khujechi, ei name kono contact pawa jayni."
            }
            matches.first().second
        }

        val action = if (useDialer) Intent.ACTION_DIAL else Intent.ACTION_CALL
        val callIntent = Intent(action)
        callIntent.data = Uri.parse("tel:$number")
        callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        if (!useDialer && simSlot != null) {
            try {
                // Common extras for sim selection
                val slotIndex = simSlot - 1
                callIntent.putExtra("com.android.phone.force.slot", true)
                callIntent.putExtra("com.android.phone.extra.slot", slotIndex)
                callIntent.putExtra("simSlot", slotIndex) // For some samsung / older models

                // For modern android versions, use TelecomManager
                if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as android.telecom.TelecomManager
                    val phoneAccounts = telecomManager.callCapablePhoneAccounts
                    if (slotIndex in 0 until phoneAccounts.size) {
                        callIntent.putExtra(android.telecom.TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, phoneAccounts[slotIndex])
                    }
                }
            } catch (e: Exception) {
                // Ignore exceptions with telecom manager
            }
        }

        try {
            context.startActivity(callIntent)
            return if (useDialer) "Opened dialer for $cleanTarget ($number)" else "Calling $cleanTarget ($number) via SIM $simSlot..."
        } catch (e: SecurityException) {
            return "Missing CALL_PHONE permission."
        }
    }

    fun sendDirectMessage(
        nameOrNumber: String,
        message: String,
        platformRaw: String = "whatsapp"
    ): String {
        val cleanRecipient = nameOrNumber.trim()
        if (cleanRecipient == "121" || cleanRecipient == "*121#") {
            return "ERROR: You tried to use 121 instead of the contact name. DO NOT invent numbers. Use the exact contact name provided by the user."
        }

        val cleanMsg = message.trim()
        val platform = platformRaw.trim().lowercase().ifEmpty { "whatsapp" }
        val isPronounOrLast = cleanRecipient.isEmpty() ||
            cleanRecipient.lowercase() in setOf("last", "reply", "him", "her", "odom", "take", "oke", "tare")
        val isNumber = cleanRecipient.count { it.isDigit() } >= 7 || cleanRecipient.matches(Regex("^[0-9+\\-*#]+$"))

        if (cleanMsg.isEmpty()) {
            if (!isPronounOrLast && !isNumber &&
                !platform.contains("messenger") && !platform.contains("facebook") &&
                !platform.contains("fb") && !platform.contains("telegram")
            ) {
                val notifMatch = com.example.features.ZoyaSmartFeaturesManager.hasBackgroundDirectReplyMatch(
                    recipientQuery = cleanRecipient,
                    preferredPlatform = platform
                )
                val contactMatches = if (notifMatch == null) findContactsWithAliases(cleanRecipient) else emptyList()
                val resolvedName = notifMatch ?: contactMatches.firstOrNull()?.first
                if (resolvedName == null) {
                    return "Ami '$cleanRecipient' name paini. English o Bangla dui bhabei khujechi, ei name kono contact ba notification pawa jayni."
                }
                return "Contact '$resolvedName' peyechi, kintu ki message pathabo ta ekhono boloni. User ke jiggesh koro ki message likhte hobe."
            }
            return "Please tell me what message you want to send."
        }

        // 1. Zero-App-Open Background Direct Reply (via Notification RemoteInput for WhatsApp, Messenger, Telegram, Instagram, SMS)
        val backgroundReplyResult = com.example.features.ZoyaSmartFeaturesManager.trySendBackgroundDirectReply(
            context = context,
            recipientQuery = cleanRecipient,
            messageText = cleanMsg,
            preferredPlatform = platform
        )
        if (backgroundReplyResult != null) {
            return backgroundReplyResult
        }

        // 2. If user asked for Messenger or Telegram specifically (and no active notification reply was cached)
        if (platform.contains("messenger") || platform.contains("facebook") || platform.contains("fb")) {
            return sendMessengerOrTelegramAutoPilot(
                contactName = cleanRecipient,
                message = cleanMsg,
                isMessenger = true
            )
        }
        if (platform.contains("telegram")) {
            return sendMessengerOrTelegramAutoPilot(
                contactName = cleanRecipient,
                message = cleanMsg,
                isMessenger = false
            )
        }

        // 3. Resolve phone number from contacts (Phase 1 English first -> Phase 2 Bengali fallback)
        val number = if (isNumber) {
            cleanRecipient
        } else {
            val matches = findContactsWithAliases(cleanRecipient)
            if (matches.isEmpty()) {
                return "Ami '$cleanRecipient' name paini. English o Bangla dui bhabei khujechi, ei name kono contact ba notification pawa jayni."
            }
            matches.first().second
        }

        // 4. SMS Direct / Composer fallback if platform == "sms"
        if (platform.contains("sms") || platform.contains("sim")) {
            return try {
                com.example.accessibility.ZoyaAccessibilityService.requestWhatsAppAutoSend(cleanMsg)
                val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${number.trim()}")).apply {
                    putExtra("sms_body", cleanMsg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(smsIntent)
                "Sending SMS to $nameOrNumber: \"$cleanMsg\"."
            } catch (e: Exception) {
                "Could not open SMS app: ${e.message}"
            }
        }

        // 5. WhatsApp & WhatsApp Business Direct Deep-Link + Accessibility Auto-Send
        val cleanNumber = formatWhatsAppPhoneNumber(number)
        val encodedText = Uri.encode(cleanMsg)
        val directUri = Uri.parse("whatsapp://send?phone=$cleanNumber&text=$encodedText")
        val webUri = Uri.parse("https://api.whatsapp.com/send?phone=$cleanNumber&text=$encodedText")
        val packagesToTry = listOf("com.whatsapp", "com.whatsapp.w4b")

        com.example.accessibility.ZoyaAccessibilityService.requestWhatsAppAutoSend(cleanMsg)

        var launched = false
        for (pkg in packagesToTry) {
            for (uri in listOf(directUri, webUri)) {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                        setPackage(pkg)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    launched = true
                    break
                } catch (_: Exception) {
                }
            }
            if (launched) break
        }

        if (!launched) {
            return try {
                val fallbackIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallbackIntent)
                "Automatically sending WhatsApp message to $nameOrNumber: \"$cleanMsg\"."
            } catch (e: Exception) {
                com.example.accessibility.ZoyaAccessibilityService.cancelWhatsAppAutoSend()
                "WhatsApp may not be installed on this phone."
            }
        }

        val accessibilityActive = com.example.accessibility.ZoyaAccessibilityService.instance != null
        return if (accessibilityActive) {
            "Automatically sending WhatsApp message to $nameOrNumber: \"$cleanMsg\"."
        } else {
            "Prepared WhatsApp message for $nameOrNumber (\"$cleanMsg\"). Enable Zoya Automation in Settings > Accessibility for 100% hands-free Send button tap, or Notification Reader for zero-app-open background reply."
        }
    }

    private fun formatWhatsAppPhoneNumber(rawNumber: String): String {
        val digitsAndPlus = rawNumber.replace(Regex("[^0-9+]"), "")
        return when {
            digitsAndPlus.startsWith("+") -> digitsAndPlus.removePrefix("+")
            digitsAndPlus.startsWith("00") -> digitsAndPlus.removePrefix("00")
            // Local 11-digit Bangladesh mobile number (e.g. 017..., 018..., 019..., 016..., 015..., 013..., 014...)
            digitsAndPlus.length == 11 && digitsAndPlus.startsWith("01") -> "88$digitsAndPlus"
            // Local 10-digit India mobile number
            digitsAndPlus.length == 10 && digitsAndPlus.first() in '6'..'9' -> "91$digitsAndPlus"
            else -> digitsAndPlus
        }
    }

    private fun findContactsWithAliases(query: String): List<Pair<String, String>> {
        val allContacts = loadAllPhoneContacts()
        if (allContacts.isEmpty()) return emptyList()

        // Step 1: Try exact spoken query (English first -> Bengali fallback)
        val primary = findContacts(query, allContacts)
        if (primary.isNotEmpty()) return primary

        // Step 1b: Strip Banglish/Bengali case suffixes (e.g., "Arohi-ke", "রহিমকে", "আম্মুর")
        val suffixStripped = ContactNameMatcher.stripBanglaCaseSuffixes(query)
        val effectiveQuery = if (suffixStripped.isNotBlank() && suffixStripped != query.trim()) {
            val strippedMatches = findContacts(suffixStripped, allContacts)
            if (strippedMatches.isNotEmpty()) return strippedMatches
            suffixStripped
        } else {
            query
        }

        val cleanLower = ContactNameMatcher.cleanPreservingScripts(effectiveQuery)
        val aliasGroup: Pair<List<String>, List<String>>? = when (cleanLower) {
            "ammu", "amma", "maa", "ma", "mom", "mother", "আম্মু", "মা", "আম্মা" ->
                listOf("Ammu", "Amma", "Maa", "Ma", "Mom", "Mother") to listOf("আম্মু", "আম্মা", "মা")
            "abbu", "abba", "baba", "dad", "father", "আব্বু", "বাবা", "আব্বা" ->
                listOf("Abbu", "Abba", "Baba", "Dad", "Father") to listOf("আব্বু", "আব্বা", "বাবা")
            "bhai", "bhaiya", "vai", "vaiya", "brother", "ভাই", "ভাইয়া", "ভাইয়া" ->
                listOf("Bhai", "Bhaiya", "Vai", "Vaiya", "Brother") to listOf("ভাই", "ভাইয়া", "ভাইয়া")
            "apu", "apa", "didi", "sister", "আপু", "আপা", "দিদি" ->
                listOf("Apu", "Apa", "Didi", "Sister") to listOf("আপু", "আপা", "দিদি")
            "jaan", "jan", "baby", "babu", "shona", "bou", "wife", "gf", "জান", "বাবু", "সোনা", "বউ" ->
                listOf("Jaan", "Baby", "Babu", "Shona", "Wife", "Love") to listOf("জান", "জানু", "বাবু", "সোনা", "বউ")
            else -> null
        }

        if (aliasGroup != null) {
            // Phase 1: English aliases first
            for (alias in aliasGroup.first) {
                val found = findContactsInEnglishPhase(alias, allContacts)
                if (found.isNotEmpty()) return found
            }
            // Phase 2: Bengali aliases fallback
            for (alias in aliasGroup.second) {
                val found = findContactsInBengaliPhase(alias, allContacts)
                if (found.isNotEmpty()) return found
            }
        }
        return emptyList()
    }

    private fun sendMessengerOrTelegramAutoPilot(
        contactName: String,
        message: String,
        isMessenger: Boolean
    ): String {
        val packages = if (isMessenger) {
            listOf("com.facebook.orca", "com.facebook.mlite")
        } else {
            listOf("org.telegram.messenger", "org.telegram.messenger.web")
        }
        val appTitle = if (isMessenger) "Messenger" else "Telegram"
        val pm = context.packageManager
        val targetPkg = packages.firstOrNull { pkg ->
            try {
                pm.getLaunchIntentForPackage(pkg) != null
            } catch (_: Exception) {
                false
            }
        }

        if (targetPkg == null) {
            return "$appTitle app is not installed on this device."
        }

        return try {
            com.example.accessibility.ZoyaAccessibilityService.requestWhatsAppAutoSend(message)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
                setPackage(targetPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(shareIntent)
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            if (contactName.isNotBlank() && !contactName.equals("last", ignoreCase = true)) {
                handler.postDelayed({
                    com.example.accessibility.ZoyaAccessibilityService.clickTextOnScreen(contactName)
                }, 1100L)
                handler.postDelayed({
                    com.example.accessibility.ZoyaAccessibilityService.clickTextOnScreen("Send")
                    com.example.accessibility.ZoyaAccessibilityService.clickTextOnScreen("পাঠান")
                }, 1900L)
            }
            "Prepared $appTitle message for $contactName: \"$message\"."
        } catch (e: Exception) {
            "Failed to send $appTitle message: ${e.message}"
        }
    }

    private fun sendEmail(recipient: String, subject: String, body: String): String {
        val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:") 
            putExtra(Intent.EXTRA_EMAIL, arrayOf(recipient))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(emailIntent)
            return "Opened email client with draft."
        } catch (e: Exception) {
            return "No email client found."
        }
    }

    private fun searchYouTube(query: String): String {
        val intent = Intent(Intent.ACTION_SEARCH)
        intent.setPackage("com.google.android.youtube")
        intent.putExtra("query", query)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
            return "Opened YouTube with search query: $query"
        } catch (e: Exception) {
            return "YouTube app not found on device."
        }
    }

    private fun levenshtein(lhs: CharSequence, rhs: CharSequence): Int {
        val lhsLength = lhs.length
        val rhsLength = rhs.length

        var cost = IntArray(lhsLength + 1) { it }
        var newCost = IntArray(lhsLength + 1)

        for (i in 1..rhsLength) {
            newCost[0] = i
            for (j in 1..lhsLength) {
                val match = if (lhs[j - 1] == rhs[i - 1]) 0 else 1
                val costReplace = cost[j - 1] + match
                val costInsert = cost[j] + 1
                val costDelete = newCost[j - 1] + 1
                newCost[j] = minOf(costInsert, costDelete, costReplace)
            }
            val swap = cost
            cost = newCost
            newCost = swap
        }
        return cost[lhsLength]
    }

    private fun loadAllPhoneContacts(): List<Pair<String, String>> {
        if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val results = ArrayList<Pair<String, String>>(64)
        try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (nameIdx < 0 || numIdx < 0) return emptyList()
                while (cursor.moveToNext()) {
                    val contactName = cursor.getString(nameIdx)?.trim().orEmpty()
                    val contactNum = cursor.getString(numIdx)?.trim().orEmpty()
                    if (contactName.isNotEmpty() && contactNum.isNotEmpty()) {
                        results.add(contactName to contactNum)
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("ZoyaTools", "Error loading contacts", e)
        }
        return results
    }

    /**
     * Phase 1: Search contacts saved in English / Latin script first.
     */
    private fun findContactsInEnglishPhase(
        namePattern: String,
        allContacts: List<Pair<String, String>>
    ): List<Pair<String, String>> {
        val englishQueries = ContactNameMatcher.toEnglishQueryVariants(namePattern)
        if (englishQueries.isEmpty()) return emptyList()

        val exactMatches = mutableListOf<Pair<String, String>>()
        val startsWithMatches = mutableListOf<Pair<String, String>>()
        val containsMatches = mutableListOf<Pair<String, String>>()
        val phoneticExactMatches = mutableListOf<Pair<String, String>>()
        val strictFuzzyMatches = mutableListOf<Pair<String, String>>()

        for ((contactName, contactNum) in allContacts) {
            if (!ContactNameMatcher.containsLatin(contactName)) continue
            val cleanContactName = contactName.lowercase()
                .replace(Regex("[^a-z0-9 ]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleanContactName.isEmpty()) continue
            val contactNameNoSpace = cleanContactName.replace(" ", "")
            val contactWords = cleanContactName.split(' ').filter { it.isNotEmpty() }
            val contactPhonetic = ContactNameMatcher.normalizePhoneticLatin(cleanContactName).replace(" ", "")

            for (q in englishQueries) {
                val qNoSpace = q.replace(" ", "")
                if (qNoSpace.isEmpty()) continue
                val searchWords = q.split(' ').filter { it.isNotEmpty() }

                if (contactNameNoSpace == qNoSpace || cleanContactName == q) {
                    exactMatches.add(contactName to contactNum)
                } else if (cleanContactName.startsWith("$q ") ||
                    (qNoSpace.length >= 3 && contactNameNoSpace.startsWith(qNoSpace))
                ) {
                    startsWithMatches.add(contactName to contactNum)
                } else if (searchWords.isNotEmpty() && searchWords.all { sw ->
                        contactWords.any { it == sw || (sw.length >= 3 && it.startsWith(sw)) }
                    }
                ) {
                    containsMatches.add(contactName to contactNum)
                } else if (qNoSpace.length >= 4 && contactNameNoSpace.contains(qNoSpace)) {
                    containsMatches.add(contactName to contactNum)
                } else {
                    val qPhonetic = ContactNameMatcher.normalizePhoneticLatin(q).replace(" ", "")
                    if (qPhonetic.length >= 4 && contactPhonetic == qPhonetic) {
                        phoneticExactMatches.add(contactName to contactNum)
                    } else if (qNoSpace.length >= 5 &&
                        contactNameNoSpace.firstOrNull() == qNoSpace.firstOrNull() &&
                        kotlin.math.abs(contactNameNoSpace.length - qNoSpace.length) <= 1 &&
                        levenshtein(contactNameNoSpace, qNoSpace) == 1
                    ) {
                        // Strict 1-typo same-initial fallback (e.g., Arohi <-> Aarohi, never Arohi -> Rakib)
                        strictFuzzyMatches.add(contactName to contactNum)
                    }
                }
            }
        }

        if (exactMatches.isNotEmpty()) return exactMatches.distinctBy { it.second }
        if (startsWithMatches.isNotEmpty()) return startsWithMatches.distinctBy { it.second }
        if (containsMatches.isNotEmpty()) return containsMatches.distinctBy { it.second }
        if (phoneticExactMatches.isNotEmpty()) return phoneticExactMatches.distinctBy { it.second }
        if (strictFuzzyMatches.isNotEmpty()) return strictFuzzyMatches.distinctBy { it.second }
        return emptyList()
    }

    /**
     * Phase 2: Search contacts saved in Bengali Unicode script if Phase 1 found nothing.
     */
    private fun findContactsInBengaliPhase(
        namePattern: String,
        allContacts: List<Pair<String, String>>
    ): List<Pair<String, String>> {
        val bnVariants = ContactNameMatcher.toBengaliQueryVariants(namePattern)
            .map { ContactNameMatcher.normalizeBengali(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        val phoneticVariants = ContactNameMatcher.toEnglishQueryVariants(namePattern)
            .map { ContactNameMatcher.normalizePhoneticLatin(it).replace(" ", "") }
            .filter { it.isNotEmpty() }
            .distinct()

        if (bnVariants.isEmpty() && phoneticVariants.isEmpty()) return emptyList()

        val exactBnMatches = mutableListOf<Pair<String, String>>()
        val startsWithBnMatches = mutableListOf<Pair<String, String>>()
        val containsBnMatches = mutableListOf<Pair<String, String>>()
        val phoneticExactBnMatches = mutableListOf<Pair<String, String>>()
        val phoneticStartsWithBnMatches = mutableListOf<Pair<String, String>>()

        for ((contactName, contactNum) in allContacts) {
            if (!ContactNameMatcher.containsBengali(contactName)) continue
            val normContactBn = ContactNameMatcher.normalizeBengali(contactName)
            val normContactBnNoSpace = normContactBn.replace(" ", "")
            if (normContactBnNoSpace.isEmpty()) continue

            var matchedDirect = false
            for (bn in bnVariants) {
                val bnNoSpace = bn.replace(" ", "")
                if (bnNoSpace.isEmpty()) continue
                if (normContactBn == bn || normContactBnNoSpace == bnNoSpace) {
                    exactBnMatches.add(contactName to contactNum)
                    matchedDirect = true
                    break
                } else if (normContactBn.startsWith("$bn ") || normContactBnNoSpace.startsWith(bnNoSpace)) {
                    startsWithBnMatches.add(contactName to contactNum)
                    matchedDirect = true
                    break
                } else if (bnNoSpace.length >= 2 && normContactBnNoSpace.contains(bnNoSpace)) {
                    containsBnMatches.add(contactName to contactNum)
                    matchedDirect = true
                    break
                }
            }
            if (matchedDirect) continue

            val contactPhonetic = ContactNameMatcher.bengaliToPhoneticLatin(contactName).replace(" ", "")
            if (contactPhonetic.isEmpty()) continue
            for (pq in phoneticVariants) {
                if (contactPhonetic == pq) {
                    phoneticExactBnMatches.add(contactName to contactNum)
                    break
                } else if (pq.length >= 3 && contactPhonetic.startsWith(pq)) {
                    phoneticStartsWithBnMatches.add(contactName to contactNum)
                    break
                }
            }
        }

        if (exactBnMatches.isNotEmpty()) return exactBnMatches.distinctBy { it.second }
        if (startsWithBnMatches.isNotEmpty()) return startsWithBnMatches.distinctBy { it.second }
        if (containsBnMatches.isNotEmpty()) return containsBnMatches.distinctBy { it.second }
        if (phoneticExactBnMatches.isNotEmpty()) return phoneticExactBnMatches.distinctBy { it.second }
        if (phoneticStartsWithBnMatches.isNotEmpty()) return phoneticStartsWithBnMatches.distinctBy { it.second }
        return emptyList()
    }

    private fun findContacts(
        namePattern: String,
        preloadedContacts: List<Pair<String, String>>? = null
    ): List<Pair<String, String>> {
        val allContacts = preloadedContacts ?: loadAllPhoneContacts()
        if (allContacts.isEmpty()) return emptyList()

        // Phase 1: Always search English-saved contacts first
        val englishMatches = findContactsInEnglishPhase(namePattern, allContacts)
        if (englishMatches.isNotEmpty()) return englishMatches

        // Phase 2: If not found in English, search Bengali-saved contacts
        return findContactsInBengaliPhase(namePattern, allContacts)
    }

    private fun adjustSystemVolume(direction: String): String {
        val ctx = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) context.createAttributionContext("zoya_audio") else context
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val streamType = android.media.AudioManager.STREAM_MUSIC
        try {
            when (direction.lowercase()) {
                "up" -> {
                    audioManager.adjustStreamVolume(streamType, android.media.AudioManager.ADJUST_RAISE, android.media.AudioManager.FLAG_SHOW_UI)
                    return "Volume increased"
                }
                "down" -> {
                    audioManager.adjustStreamVolume(streamType, android.media.AudioManager.ADJUST_LOWER, android.media.AudioManager.FLAG_SHOW_UI)
                    return "Volume decreased"
                }
                "mute" -> {
                    audioManager.adjustStreamVolume(streamType, android.media.AudioManager.ADJUST_MUTE, android.media.AudioManager.FLAG_SHOW_UI)
                    return "Volume muted"
                }
                "unmute" -> {
                    audioManager.adjustStreamVolume(streamType, android.media.AudioManager.ADJUST_UNMUTE, android.media.AudioManager.FLAG_SHOW_UI)
                    return "Volume unmuted"
                }
                "max" -> {
                    val maxVol = audioManager.getStreamMaxVolume(streamType)
                    audioManager.setStreamVolume(streamType, maxVol, android.media.AudioManager.FLAG_SHOW_UI)
                    return "Volume set to maximum"
                }
                else -> return "Unknown volume direction. Use up, down, mute, or max."
            }
        } catch (e: Exception) {
            return "Failed to adjust volume: ${e.message}"
        }
    }

    private fun toggleTorch(state: String): String {
        try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
            val cameraId = cameraManager.cameraIdList[0]
            if (state.lowercase() == "on") {
                cameraManager.setTorchMode(cameraId, true)
                return "Torch turned on"
            } else {
                cameraManager.setTorchMode(cameraId, false)
                return "Torch turned off"
            }
        } catch (e: Exception) {
            return "Failed to toggle torch: ${e.message}"
        }
    }

    private fun setBrightness(level: Int): String {
        try {
            if (!android.provider.Settings.System.canWrite(context)) {
                val intent = Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS)
                intent.data = android.net.Uri.parse("package:" + context.packageName)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return "Prompted user for write settings permission to change brightness. Please try again after permission is granted."
            }
            
            // Level is 0-100, normalize to 0-255
            val brightness = (level * 255) / 100
            android.provider.Settings.System.putInt(
                context.contentResolver,
                android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            android.provider.Settings.System.putInt(
                context.contentResolver,
                android.provider.Settings.System.SCREEN_BRIGHTNESS,
                brightness
            )
            return "Brightness set to $level%"
        } catch (e: Exception) {
            return "Failed to set brightness: ${e.message}"
        }
    }

    private fun playMedia(query: String): String {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val preferredApp = prefs.getString("preferred_music_app", "YT Music") ?: "YT Music"
        val favoriteSong = prefs.getString("favorite_song", "")?.trim().orEmpty()
        val effectiveQuery = if (query.isBlank() && favoriteSong.isNotEmpty()) favoriteSong else query

        val packageName = when (preferredApp) {
            "YT Music" -> "com.google.android.apps.youtube.music"
            "Spotify" -> "com.spotify.music"
            "YouTube" -> "com.google.android.youtube"
            else -> null
        }

        if (packageName != null) {
            try {
                val targeted = Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                    putExtra(android.app.SearchManager.QUERY, effectiveQuery)
                    setPackage(packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(targeted)
                return "Started playing '$effectiveQuery' on $preferredApp"
            } catch (_: Exception) {
                // Fallback to default media handler below
            }
        }

        return try {
            val intent = Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                putExtra(android.app.SearchManager.QUERY, effectiveQuery)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Started playing media for query: $effectiveQuery"
        } catch (e: Exception) {
            "Failed to play media (no suitable app found): ${e.message}"
        }
    }

    private fun setVolumePercent(percent: Int): String {
        try {
            val ctx = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) context.createAttributionContext("zoya_audio") else context
            val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val streamType = android.media.AudioManager.STREAM_MUSIC
            val maxVol = audioManager.getStreamMaxVolume(streamType)
            val targetVol = (maxVol * Math.max(0, Math.min(100, percent))) / 100
            audioManager.setStreamVolume(streamType, targetVol, android.media.AudioManager.FLAG_SHOW_UI)
            return "Volume set to $percent%"
        } catch (e: Exception) {
            return "Failed to set volume: ${e.message}"
        }
    }

    private fun openNotificationPanel(): String {
        try {
            val service = com.example.accessibility.ZoyaAccessibilityService.instance
            if (service != null) {
                val success = service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                if (success) {
                    return "Opened notification panel."
                } else {
                    return "Accessibility service failed to open notification panel."
                }
            } else {
                return "Accessibility service not running. Enable Zoya Automation in Settings > Accessibility."
            }
        } catch (e: Exception) {
            return "Error opening notification panel: ${e.message}"
        }
    }

    private fun getSimCardInfo(): String {
        if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return "Unable to determine SIM cards because READ_PHONE_STATE permission is lacking. Proceed assuming 1 SIM."
        }
        try {
            val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as android.telecom.TelecomManager
            val phoneAccounts = telecomManager.callCapablePhoneAccounts
            return "The device has ${phoneAccounts.size} active calling SIM cards."
        } catch (e: Exception) {
            return "Error determining SIM cards: ${e.message}. Proceed assuming 1 SIM."
        }
    }
}
