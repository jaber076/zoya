package com.example.live

import android.content.Context
import android.util.Log
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Zero-button Dual-Model Auto-Router:
 * - Talk Model: lightweight conversational voice/chat model with minimal tool overhead (only
 *   `delegatePhoneTask`, `goToSleepMode`, `openZoyaWebsite`) so everyday speech stays fast,
 *   emotional, and interruption-free.
 * - Action Model: dedicated `gemini-2.5-flash` tool-execution brain with all device/app/WhatsApp
 *   automation tools (including openApp, closeApp, sendWhatsAppMessage, typeTextOnScreen, etc.).
 *   Uses the exact same Gemini API key seamlessly in the background.
 */
object DualModelRouter {
    private const val TAG = "ZoyaDualModelRouter"

    private data class ActionAttempt(
        val endpointMode: String,
        val modelId: String,
        val includeThinking: Boolean
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedActionAttempt: ActionAttempt? = null

    private val taskKeywordsRegex = Regex(
        "\\b(" +
            "open|launch|start|kholo|khulo|kola|chalu|close|exit|quit|bondho|bandho|clos|" +
            "whatsapp|whats\\s*app|whtsapp|messenger|telegram|sms|msg|smg|message|pathao|send|nok|" +
            "facebook|fb|insta|instagram|youtube|yt|tiktok|tik\\s*tok|imo|bkash|nagad|rocket|daraz|pathao|foodpanda|chrome|gallery|settings|calculator|gmail|maps|spotify|" +
            "type|lekho|likho|comment|call|dial|ring|phone|torch|flashlight|flash|light|bulb|volume|sound|awaaz|awaj|" +
            "mute|unmute|brightness|alarm|remind|reminder|mone|remember|forget|bhule|vule|save|memory|muche|" +
            "namaz|prayer|sehri|iftar|fajr|dhuhr|asr|maghrib|isha|weather|abohawa|brishti|battery|charge|" +
            "scroll|swipe|back|home|recents|screenshot|lock|selfie|photo|chobi|camera|find\\s*my\\s*phone|siren|" +
            "bluetooth|routine|hisab|expense|khoroch|currency|taka|dollar|riyal|dirham|euro|pound|clipboard|copy|" +
            "touch\\s*guard|anti\\s*theft|intruder|auto\\s*reply|screen\\s*share|screen|translate|" +
            "hug|kiss|shayari|nickname|jealous|radar|boost|sim|" +
            "play\\s*song|gaan|song|music|pause|resume|next\\s*song|previous\\s*song|website|license|" +
            "ghumao|gomaw|gumao|chole\\s*jao|sole\\s*jao|sleep\\s*mode|bye\\s*zoya|tata\\s*zoya" +
            ")\\b",
        RegexOption.IGNORE_CASE
    )

    private val bengaliTaskHints = listOf(
        "খোলো", "খুলো", "খুল", "ওপেন", "চালু", "বন্ধ", "অ্যাপ",
        "মেসেজ", "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ", "মেসেঞ্জার", "টেলিগ্রাম", "পাঠাও", "পাঠান", "নক", "জানাও",
        "টাইপ", "লিখো", "লেখো", "কমেন্ট",
        "কল", "ফোন কর", "ফোন দাও", "ডায়াল", "ডায়াল", "সিম",
        "টর্চ", "লাইট", "ফ্ল্যাশ", "আলো", "জ্বালাও", "নিভাও", "নেভাও", "উজ্জ্বলতা", "ব্রাইটনেস",
        "ভলিউম", "সাউন্ড", "আওয়াজ", "আওয়াজ", "মিউট",
        "অ্যালার্ম", "রিমাইন্ডার", "মনে কর", "মনে রাখ", "ভুলে যা", "মুছে", "সেভ কর",
        "নামাজ", "আজান", "সেহরি", "ইফতার", "আবহাওয়া", "আবহাওয়া", "ওয়েদার", "বৃষ্টি", "ব্যাটারি", "চার্জ",
        "স্ক্রিনশট", "স্ক্রিন", "অনুবাদ", "নোটিফিকেশন", "লক কর", "হোমে যাও", "ব্যাকে যাও", "রিসেন্ট",
        "সেলফি", "ছবি তোল", "ছবি তুল", "পিক তোল", "ব্লুটুথ", "স্ক্রল", "স্ক্রিন শেয়ার", "স্ক্রিন শেয়ার",
        "হিসাব", "খরচ", "টাকা", "ডলার", "রিয়াল", "দিরহাম", "ক্লিপবোর্ড", "কপি",
        "গান", "মিউজিক", "থামাও",
        "বিকাশ", "নগদ", "রকেট", "দারাজ", "ফেসবুক", "ইউটিউব", "ইনস্টাগ্রাম", "ইমো", "টিকটক", "ক্রোম", "ক্যামেরা", "সেটিংস",
        "ওয়েবসাইট", "ওয়েবসাইট", "ঘুমাও", "চলে যাও", "স্লিপ", "বাই", "টাটা"
    )

    fun isLikelyDeviceTask(rawText: String): Boolean {
        val text = rawText.trim()
        if (text.isEmpty()) return false
        if (taskKeywordsRegex.containsMatchIn(text)) return true
        return bengaliTaskHints.any { text.contains(it) }
    }

    /**
     * Determines whether the Voice LLM should receive the full toolset for this turn.
     * Covers explicit device tasks, memory write/delete commands, AND short follow-up replies after
     * a recent clarifying prompt/tool question (e.g. replying "Ha pathao" or "Ami aschi").
     * Pure conversational memory recall questions (e.g. "Amar ki pochondo?") stay on fast SSE streaming.
     */
    fun shouldAttachToolsForTurn(rawText: String, recentMessages: List<String> = emptyList()): Boolean {
        val text = rawText.trim()
        if (text.isEmpty()) return false
        if (isLikelyDeviceTask(text)) return true
        val lower = text.lowercase(Locale.ROOT)
        // Explicit preference / memory write intents (exclude read-only "what do I like / ki pochondo" questions)
        val isMemoryReadQuestion = Regex("\\b(what\\s+do\\s+i\\s+like|ki\\s+pochondo)\\b").containsMatchIn(lower) ||
            text.contains("কি পছন্দ") || text.contains("কী পছন্দ")
        if (!isMemoryReadQuestion && (
                Regex("\\b(i\\s+like|i\\s+love|i\\s+dislike|i\\s+hate|my\\s+favorite|remember\\s+that|pochondo\\s+kori|opochondo\\s+kori)\\b")
                    .containsMatchIn(lower) ||
                text.contains("পছন্দ করি") || text.contains("অপছন্দ করি") || text.contains("ভালোবাসি") ||
                text.contains("মনে রেখ") || text.contains("মনে রাখ")
            )
        ) {
            return true
        }
        // Follow-up reply right after Zoya asked for confirmation, message body, contact, or SIM slot
        val lastAssistant = recentMessages.lastOrNull { it.startsWith("Zoya:") }?.lowercase(Locale.ROOT).orEmpty()
        val assistantAskedClarification = lastAssistant.contains("ki message") ||
            lastAssistant.contains("কী মেসেজ") ||
            lastAssistant.contains("কোন সিম") ||
            lastAssistant.contains("sim") ||
            lastAssistant.contains("contact") ||
            lastAssistant.contains("পাঠাব")
        return assistantAskedClarification && text.length <= 120
    }

    /**
     * Ultra-lean 3-tool schema for the Talk Model so normal conversation has near-zero token/tool
     * latency while any mobile task automatically routes to the dedicated Action Model.
     */
    val talkRouterToolsJson: JsonObject = buildJsonObject {
        putJsonArray("functionDeclarations") {
            add(buildJsonObject {
                put("name", "delegatePhoneTask")
                put(
                    "description",
                    "Auto-router to Zoya's dedicated Action Model for ANY device action: opening or closing mobile apps (open/close WhatsApp, YouTube, etc.), sending/replying to WhatsApp/Messenger/Telegram/SMS messages, typing text into screen boxes, making/answering phone calls, torch/volume/brightness, alarms/reminders, weather/namaz/battery, screen share/read/translate, scrolling/clicking/locking screen, camera selfie, Bluetooth/smart lights, auto-reply, Brain memory save/remove, or romantic/cyber actions. Call ONLY when the user explicitly requests a task—never for ordinary conversation."
                )
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("taskCommand") {
                            put("type", "STRING")
                            put(
                                "description",
                                "Exact clear task instruction in natural language including app name, contact name, message text, or numbers spoken by the user."
                            )
                        }
                        putJsonObject("actionHint") {
                            put("type", "STRING")
                            put(
                                "description",
                                "Optional short category hint: 'app_open_close', 'whatsapp_message', 'type_text', 'call', 'device_control', 'screen_action', 'info', or 'general'."
                            )
                        }
                    }
                    putJsonArray("required") { add("taskCommand") }
                }
            })
            add(buildJsonObject {
                put("name", "openApp")
                put("description", "Open an installed mobile application by name, such as WhatsApp, YouTube, Facebook, Messenger, Chrome, Settings, Camera, or Calculator.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("packageName") {
                            put("type", "STRING")
                            put("description", "App name to open (e.g. 'WhatsApp', 'YouTube', 'Facebook', 'Settings', 'Camera')")
                        }
                    }
                    putJsonArray("required") { add("packageName") }
                }
            })
            add(buildJsonObject {
                put("name", "closeApp")
                put("description", "Close or exit the active mobile app or a named app back to Home screen (e.g. 'YouTube bondho koro', 'WhatsApp close koro', 'App close koro').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("appName") {
                            put("type", "STRING")
                            put("description", "Name of the app to close (e.g. 'YouTube', 'WhatsApp'), or 'current' to close the active app.")
                        }
                    }
                }
            })
            add(buildJsonObject {
                put("name", "openZoyaWebsite")
                put(
                    "description",
                    "Open the official Zoya website (https://zoyaowner.ai.studio) in the browser when user asks for Zoya's website, Jaber Sir's website, or buying a license key."
                )
            })
            add(buildJsonObject {
                put("name", "goToSleepMode")
                put(
                    "description",
                    "Put Zoya into Sleep Mode and hide the Floating Orb whenever user says 'Gomaw Zoya', 'Ghumao', 'Chole jao', 'Sole jao', 'Go to sleep', or 'Bye Zoya'."
                )
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("reason") {
                            put("type", "STRING")
                            put("description", "Optional short reason such as 'sleep' or 'dismiss'")
                        }
                    }
                }
            })
        }
    }

    /**
     * Full device/WhatsApp/app automation schema used exclusively by the Action Model.
     */
    val actionToolsJson: JsonObject = buildJsonObject {
        putJsonArray("functionDeclarations") {
            add(buildJsonObject {
                put("name", "openApp")
                put("description", "Open an installed mobile application by name, like WhatsApp, YouTube, Facebook, Chrome, Settings, Camera, or Calculator.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("packageName") {
                            put("type", "STRING")
                            put("description", "App name to launch (e.g. 'WhatsApp', 'YouTube', 'Facebook', 'Settings', 'Camera')")
                        }
                    }
                    putJsonArray("required") { add("packageName") }
                }
            })
            add(buildJsonObject {
                put("name", "closeApp")
                put("description", "Close or exit the currently active mobile app or a specified app back to Home screen (e.g. 'YouTube bondho koro', 'WhatsApp close koro', 'Ei app ta close koro').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("appName") {
                            put("type", "STRING")
                            put("description", "Name of the app to close (e.g. 'YouTube', 'WhatsApp', 'Facebook'), or 'current' to close whichever app is currently open on screen.")
                        }
                    }
                }
            })
            add(buildJsonObject {
                put("name", "searchAndCallContact")
                put("description", "Search for a contact name on the device and call them. Can optionally open dialer first or choose SIM slot.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("contactName") {
                            put("type", "STRING")
                            put("description", "Exact contact name or phone number spoken by the user. Never invent 121.")
                        }
                        putJsonObject("useDialer") {
                            put("type", "BOOLEAN")
                            put("description", "Set true to open dialer before placing call")
                        }
                        putJsonObject("simSlot") {
                            put("type", "INTEGER")
                            put("description", "1 for SIM 1, 2 for SIM 2 if specified")
                        }
                    }
                    putJsonArray("required") { add("contactName") }
                }
            })
            add(buildJsonObject {
                put("name", "sendWhatsAppMessage")
                put("description", "Send a WhatsApp, Messenger, Telegram, or SMS message to a contact or 'last' incoming chat. If the user named a contact (e.g. 'Arohi') without giving the message text yet, call this with message='' so the tool checks English then Bengali contacts first.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("contactName") {
                            put("type", "STRING")
                            put("description", "Exact recipient contact name spoken by the user (e.g. 'Arohi', 'Ammu', 'Rahim') or 'last'")
                        }
                        putJsonObject("message") {
                            put("type", "STRING")
                            put("description", "The message text to send, or empty string '' if not spoken yet so contact lookup runs first")
                        }
                        putJsonObject("platform") {
                            put("type", "STRING")
                            put("description", "'whatsapp' (default), 'messenger', 'telegram', 'sms', or 'auto'")
                        }
                    }
                    putJsonArray("required") { add("contactName") }
                }
            })
            add(buildJsonObject {
                put("name", "sendDirectChatMessage")
                put("description", "Send a direct chat reply via notification or deep-link for WhatsApp, Messenger, Telegram, or SMS.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("contactName") { put("type", "STRING") }
                        putJsonObject("message") { put("type", "STRING") }
                        putJsonObject("platform") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("contactName"); add("message") }
                }
            })
            add(buildJsonObject {
                put("name", "typeTextOnScreen")
                put("description", "Type any spoken text into the active input box on screen (WhatsApp chat box, Messenger, search bar, or social comment) and optionally auto-send.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("text") { put("type", "STRING") }
                        putJsonObject("autoSend") {
                            put("type", "BOOLEAN")
                            put("description", "True to click Send/Post/Search right after typing")
                        }
                        putJsonObject("isComment") {
                            put("type", "BOOLEAN")
                            put("description", "True if posting a social comment")
                        }
                    }
                    putJsonArray("required") { add("text") }
                }
            })
            add(buildJsonObject {
                put("name", "sendGmail")
                put("description", "Draft or send an email.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("recipientEmail") { put("type", "STRING") }
                        putJsonObject("subject") { put("type", "STRING") }
                        putJsonObject("body") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("recipientEmail"); add("subject"); add("body") }
                }
            })
            add(buildJsonObject {
                put("name", "searchYouTube")
                put("description", "Search for a query on YouTube app.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("query") { put("type", "STRING") } }
                    putJsonArray("required") { add("query") }
                }
            })
            add(buildJsonObject {
                put("name", "adjustVolume")
                put("description", "Adjust device volume: 'up', 'down', 'mute', 'unmute', or 'max'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("direction") { put("type", "STRING") } }
                    putJsonArray("required") { add("direction") }
                }
            })
            add(buildJsonObject {
                put("name", "setVolumePercent")
                put("description", "Set device volume percentage (0-100).")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("percent") { put("type", "INTEGER") } }
                    putJsonArray("required") { add("percent") }
                }
            })
            add(buildJsonObject {
                put("name", "getSimCardInfo")
                put("description", "Check active SIM cards on device.")
            })
            add(buildJsonObject {
                put("name", "openQuickSettings")
                put("description", "Open Quick Settings panel.")
            })
            add(buildJsonObject {
                put("name", "clickTextOnScreen")
                put("description", "Tap visible text on screen.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("text") { put("type", "STRING") } }
                    putJsonArray("required") { add("text") }
                }
            })
            add(buildJsonObject {
                put("name", "openNotificationPanel")
                put("description", "Pull down notification shade.")
            })
            add(buildJsonObject {
                put("name", "toggleTorch")
                put("description", "Turn flashlight on or off.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("state") { put("type", "STRING") } }
                    putJsonArray("required") { add("state") }
                }
            })
            add(buildJsonObject {
                put("name", "setBrightness")
                put("description", "Set screen brightness (0-100).")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("level") { put("type", "INTEGER") } }
                    putJsonArray("required") { add("level") }
                }
            })
            add(buildJsonObject {
                put("name", "playMedia")
                put("description", "Play a song or video on preferred media app.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("query") { put("type", "STRING") } }
                    putJsonArray("required") { add("query") }
                }
            })
            add(buildJsonObject {
                put("name", "saveBrainMemory")
                put("description", "Save user's like ('LIKE'), dislike ('DISLIKE'), or fact ('MEMORY') into Zoya Brain.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("category") { put("type", "STRING") }
                        putJsonObject("content") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("category"); add("content") }
                }
            })
            add(buildJsonObject {
                put("name", "removeBrainMemory")
                put("description", "Remove a saved memory matching query from Zoya Brain.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("query") { put("type", "STRING") } }
                    putJsonArray("required") { add("query") }
                }
            })
            add(buildJsonObject {
                put("name", "openZoyaWebsite")
                put("description", "Open official Zoya website (https://zoyaowner.ai.studio).")
            })
            add(buildJsonObject {
                put("name", "startScreenShare")
                put("description", "Start live Screen Share.")
            })
            add(buildJsonObject {
                put("name", "stopScreenShare")
                put("description", "Stop live Screen Share.")
            })
            add(buildJsonObject {
                put("name", "readAndTranslateScreen")
                put("description", "Read and optionally translate text currently visible on screen.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("targetLanguage") { put("type", "STRING") } }
                }
            })
            add(buildJsonObject {
                put("name", "readLatestNotifications")
                put("description", "Read recent WhatsApp, SMS, Messenger, or caller notifications.")
            })
            add(buildJsonObject {
                put("name", "setVoiceReminder")
                put("description", "Set a voice reminder after X minutes.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("title") { put("type", "STRING") }
                        putJsonObject("minutesFromNow") { put("type", "INTEGER") }
                    }
                    putJsonArray("required") { add("title"); add("minutesFromNow") }
                }
            })
            add(buildJsonObject {
                put("name", "setSystemAlarm")
                put("description", "Set an alarm for hour24 (0-23) and minute (0-59).")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("hour24") { put("type", "INTEGER") }
                        putJsonObject("minute") { put("type", "INTEGER") }
                        putJsonObject("label") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("hour24"); add("minute") }
                }
            })
            add(buildJsonObject {
                put("name", "getPrayerTimes")
                put("description", "Get today's 5 Waqt Namaz prayer times for a city.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("city") { put("type", "STRING") } }
                }
            })
            add(buildJsonObject {
                put("name", "getBatteryStatus")
                put("description", "Check battery percentage, charging state, and temperature.")
            })
            add(buildJsonObject {
                put("name", "runSmartRoutine")
                put("description", "Run smart routine ('good_night', 'good_morning', 'namaz_mode', 'study_mode', 'outdoor_mode').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("routineName") { put("type", "STRING") } }
                    putJsonArray("required") { add("routineName") }
                }
            })
            add(buildJsonObject {
                put("name", "scrollScreen")
                put("description", "Scroll screen ('down', 'up', 'left', 'right').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("direction") { put("type", "STRING") } }
                    putJsonArray("required") { add("direction") }
                }
            })
            add(buildJsonObject {
                put("name", "controlReelsAutoScroll")
                put("description", "Enable/disable Reels/Shorts auto-scrolling.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("enabled") { put("type", "BOOLEAN") }
                        putJsonObject("intervalSeconds") { put("type", "INTEGER") }
                    }
                    putJsonArray("required") { add("enabled") }
                }
            })
            add(buildJsonObject {
                put("name", "navigateSystemScreen")
                put("description", "System navigation: 'back', 'home', 'recents', or 'screenshot'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("action") { put("type", "STRING") } }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "takeVoicePhoto")
                put("description", "Take a selfie ('front') or rear camera photo ('back').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("cameraType") { put("type", "STRING") } }
                }
            })
            add(buildJsonObject {
                put("name", "triggerFindMyPhone")
                put("description", "Ring Find My Phone siren and strobe flashlight.")
            })
            add(buildJsonObject {
                put("name", "stopFindMyPhone")
                put("description", "Stop Find My Phone siren and strobe.")
            })
            add(buildJsonObject {
                put("name", "getLiveWeather")
                put("description", "Get live weather and rain forecast for a city.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("city") { put("type", "STRING") } }
                }
            })
            add(buildJsonObject {
                put("name", "controlPhoneCall")
                put("description", "Answer, reject, or toggle speaker on incoming/ongoing call.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") { put("type", "STRING") }
                        putJsonObject("speakerOn") { put("type", "BOOLEAN") }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "controlMediaPlayback")
                put("description", "Control playing media: 'pause', 'play', 'next', or 'previous'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("command") { put("type", "STRING") } }
                    putJsonArray("required") { add("command") }
                }
            })
            add(buildJsonObject {
                put("name", "manageExpenseHisab")
                put("description", "Log daily expense ('add') or check total ('summary').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") { put("type", "STRING") }
                        putJsonObject("item") { put("type", "STRING") }
                        putJsonObject("amount") { put("type", "INTEGER") }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "screenGestureOrLock")
                put("description", "Screen gesture: 'lock', 'double_tap', or 'rapid_tap'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") { put("type", "STRING") }
                        putJsonObject("tapCount") { put("type", "INTEGER") }
                        putJsonObject("targetText") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "triggerEmergencySos")
                put("description", "Emergency SOS siren and contact alert.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("contactName") { put("type", "STRING") } }
                }
            })
            add(buildJsonObject {
                put("name", "cyberSystemRadarAndBooster")
                put("description", "Device diagnostics ('report'), thermal/RAM boost ('boost'), or stealth mode ('stealth').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("mode") { put("type", "STRING") } }
                    putJsonArray("required") { add("mode") }
                }
            })
            add(buildJsonObject {
                put("name", "setAntiTheftGuard")
                put("description", "Arm or disarm Touch Guard & Anti-Theft Guard.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("enabled") { put("type", "BOOLEAN") } }
                    putJsonArray("required") { add("enabled") }
                }
            })
            add(buildJsonObject {
                put("name", "manageIntruderSelfie")
                put("description", "Intruder Selfie Guard: 'enable', 'disable', 'status', 'test', or 'clear'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("action") { put("type", "STRING") } }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "runAutoPilotChain")
                put("description", "Multi-step Auto-Pilot: open app, search/type query, and tap button.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("appName") { put("type", "STRING") }
                        putJsonObject("searchQuery") { put("type", "STRING") }
                        putJsonObject("clickTarget") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("appName") }
                }
            })
            add(buildJsonObject {
                put("name", "setAutoReplyMode")
                put("description", "Enable/disable background WhatsApp/chat auto-reply ('ai_smart' or 'fixed').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("enabled") { put("type", "BOOLEAN") }
                        putJsonObject("mode") { put("type", "STRING") }
                        putJsonObject("customMessage") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("enabled") }
                }
            })
            add(buildJsonObject {
                put("name", "convertCurrencyOrMath")
                put("description", "Convert USD, SAR, AED, EUR, GBP, MYR, INR, KWD to BDT Taka.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("amount") { put("type", "NUMBER") }
                        putJsonObject("fromCurrency") { put("type", "STRING") }
                        putJsonObject("toCurrency") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("amount"); add("fromCurrency") }
                }
            })
            add(buildJsonObject {
                put("name", "saveScreenHighlight")
                put("description", "Extract and save visible text from current screen into Zoya Brain.")
            })
            add(buildJsonObject {
                put("name", "clipboardGenie")
                put("description", "Read or copy text with the phone clipboard ('read' or 'copy').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") { put("type", "STRING") }
                        putJsonObject("text") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "runZoyaBossBriefing")
                put("description", "Generate Zoya VIP Boss Welcome Briefing.")
            })
            add(buildJsonObject {
                put("name", "controlBluetoothDevice")
                put("description", "Control Bluetooth: 'on', 'off', 'scan', 'connect', or 'status'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") { put("type", "STRING") }
                        putJsonObject("deviceName") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "setClapWhistlePhoneFinder")
                put("description", "Enable, disable, or test acoustic clap/whistle phone finder.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("action") { put("type", "STRING") } }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "triggerVirtualHugAndHeartbeat")
                put("description", "Trigger heartbeat vibration and virtual hug/kiss overlay.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("affectionType") { put("type", "STRING") } }
                    putJsonArray("required") { add("affectionType") }
                }
            })
            add(buildJsonObject {
                put("name", "generateRomanticShayari")
                put("description", "Generate romantic Bangla/Hindi shayari or love note.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("style") { put("type", "STRING") }
                        putJsonObject("autoType") { put("type", "BOOLEAN") }
                    }
                    putJsonArray("required") { add("style") }
                }
            })
            add(buildJsonObject {
                put("name", "setRomanticNickname")
                put("description", "Save custom romantic nickname.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("nickname") { put("type", "STRING") } }
                    putJsonArray("required") { add("nickname") }
                }
            })
            add(buildJsonObject {
                put("name", "triggerJealousOrMissYouMode")
                put("description", "Trigger jealous or miss-you romantic reaction.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("triggerType") { put("type", "STRING") } }
                    putJsonArray("required") { add("triggerType") }
                }
            })
            add(buildJsonObject {
                put("name", "goToSleepMode")
                put("description", "Put Zoya into Sleep Mode and hide Floating Orb.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("reason") { put("type", "STRING") } }
                }
            })
            add(buildJsonObject {
                put("name", "showChargingAnimation")
                put("description", "Display glowing charging animation.")
            })
        }
    }

    /**
     * Full unified toolset for Gemini Live WebSocket so the Live model can invoke ANY feature tool
     * directly in 0ms without requiring a second model round-trip, while keeping delegatePhoneTask available.
     */
    val allLiveToolsJson: JsonObject by lazy {
        val actionDecls = actionToolsJson["functionDeclarations"]?.jsonArray.orEmpty()
        val delegateDecl = talkRouterToolsJson["functionDeclarations"]?.jsonArray?.firstOrNull()
        buildJsonObject {
            putJsonArray("functionDeclarations") {
                actionDecls.forEach { add(it) }
                if (delegateDecl != null) {
                    add(delegateDecl)
                }
            }
        }
    }

    private fun buildActionSystemPrompt(context: Context): String {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val preferredMusicApp = prefs.getString("preferred_music_app", "YT Music")?.ifBlank { "YT Music" } ?: "YT Music"
        val favoriteSong = prefs.getString("favorite_song", "")?.trim().orEmpty()
        return """
            You are Zoya's dedicated Android Action & Automation Engine.
            Your ONLY job is to accurately execute the user's explicit device task using the provided function tools, then return a concise, factual summary of what actually happened.

            RULES (STRICT):
            1. Execute the requested action immediately via the right tool(s):
               - Opening apps: use openApp(packageName=...).
               - Closing apps: use closeApp(appName=...) for named apps or 'current' for the active app on screen.
               - WhatsApp / Messenger / Telegram / SMS sending: use sendWhatsAppMessage or sendDirectChatMessage. Even if the user said e.g. "WhatsApp khole Arohi ke message pathao" without saying the message body, ALWAYS call sendWhatsAppMessage(contactName="Arohi", message="") so the engine searches English then Bengali contacts first!
               - Typing in any open box / WhatsApp input / social comment: use typeTextOnScreen(text=..., autoSend=..., isComment=...).
               - Phone calls: check getSimCardInfo if needed, call searchAndCallContact(contactName=..., useDialer=true) first unless SIM slot already confirmed, and NEVER invent numbers or 121.
               - Music without named song: play "$favoriteSong" on $preferredMusicApp via playMedia.
               - Reminders/Alarms/Weather/Namaz/Battery/Bluetooth/Light/Screen Share/Scroll/Lock/Auto-Reply: call the matching tool directly.
            2. Multi-step tasks (e.g., "WhatsApp kholo ar Arohi-ke message pathao", or "YouTube khole gaan search koro"): chain tools up to 4 steps cleanly.
            3. STRICT ANTI-SUBSTITUTION RULE: NEVER replace a contact name spoken in the current task with a different name from recentContext or recent notifications! ONLY use recentContext if the task uses a pronoun (like 'him', 'her', 'oke', 'tare', 'take', 'last') with NO contact name. If the tool returns "Ami '...' name paini...", NEVER retry with another person's name — immediately report "Ami '<name>' name paini".
            4. NEVER invent fake successes—report the exact tool result concisely (1-2 sentences max, plain text).
        """.trimIndent()
    }

    private fun isMultiStepCommand(taskText: String): Boolean {
        val lower = taskText.lowercase()
        val hasChainConnector = Regex("\\b(and|then|ar|ebong|tarpor|kore|khole|khule)\\b").containsMatchIn(lower) ||
            lower.contains(" এবং ") || lower.contains(" আর ") || lower.contains(" তারপর ")
        val hasSecondaryVerb = Regex("\\b(send|pathao|message|msg|smg|type|lekho|likho|search|play|call|click|tap)\\b").containsMatchIn(lower) ||
            lower.contains("মেসেজ") || lower.contains("পাঠাও") || lower.contains("সার্চ") || lower.contains("লিখো")
        return hasChainConnector && hasSecondaryVerb
    }

    private fun isTurnOffIntent(lower: String): Boolean {
        return Regex("\\b(off|bondho|bandho|band|disable|stop|neva|nebhao|disarm)\\b").containsMatchIn(lower) ||
            lower.contains("বন্ধ") || lower.contains("অফ") || lower.contains("নিভাও")
    }

    private fun isTurnOnIntent(lower: String): Boolean {
        return Regex("\\b(on|chalu|start|enable|jalao|jalo|arm|active|kholo|khulo)\\b").containsMatchIn(lower) ||
            lower.contains("চালু") || lower.contains("অন") || lower.contains("জ্বালাও")
    }

    /**
     * Universal 0ms local voice command matcher & executor covering all Zoya features in
     * Bangla, Banglish, English, and Hindi so commands execute reliably even without a second HTTP call.
     */
    suspend fun tryFastExecuteDeviceCommand(
        rawCommand: String,
        toolEngine: ToolExecutionEngine
    ): String? {
        val cleanTask = rawCommand.trim()
        if (cleanTask.length < 2) return null
        val lower = cleanTask.lowercase(Locale.ROOT).trim()

        // 1. Sleep Mode ("Ghumao Zoya", "Chole jao", "Go to sleep", "Bye Zoya")
        if (Regex("\\b(ghumao|gomaw|gumao|go\\s+to\\s+sleep|sleep\\s+mode|chole\\s+jao|sole\\s+jao|bye\\s+zoya|tata\\s+zoya)\\b").containsMatchIn(lower) ||
            lower.contains("ঘুমাও") || lower.contains("চলে যাও") || lower.contains("বাই জোয়া") || lower.contains("বাই জোয়া")
        ) {
            return toolEngine.execute("goToSleepMode", buildJsonObject { put("reason", "sleep") })
        }

        // 2. Official Zoya Website
        if (Regex("\\b(zoya\\s+website|official\\s+website|zoyaowner|license\\s+website)\\b").containsMatchIn(lower) ||
            (lower.contains("ওয়েবসাইট") && (lower.contains("জোয়া") || lower.contains("জোয়া") || lower.contains("zoya") || lower.contains("লাইসেন্স")))
        ) {
            return toolEngine.execute("openZoyaWebsite", buildJsonObject {})
        }

        // 3. Flashlight / Torch (avoid hijacking screen brightness commands)
        val isBrightnessCue = Regex("\\b(brightness|screen\\s*light)\\b").containsMatchIn(lower) ||
            lower.contains("ব্রাইটনেস") || lower.contains("আলো বাড়াও") || lower.contains("আলো কমাও") ||
            lower.contains("আলো বাড়াও") || lower.contains("উজ্জ্বলতা")
        if (!isBrightnessCue && (
                Regex("\\b(torch|flashlight|flash\\s*light|back\\s*light)\\b").containsMatchIn(lower) ||
                Regex("\\b(flash|light)\\s*(on|off|jalao|jalo|bondho|bandho|nebhao|neva)\\b").containsMatchIn(lower) ||
                Regex("\\b(jalao|jalo|nebhao|neva)\\s*(flash|light|torch)\\b").containsMatchIn(lower) ||
                lower.contains("টর্চ") || lower.contains("ফ্ল্যাশলাইট") || lower.contains("ফ্ল্যাশ লাইট") ||
                lower.contains("লাইট জ্বালাও") || lower.contains("লাইট বন্ধ") || lower.contains("লাইট নেভাও") || lower.contains("লাইট নিভাও") ||
                lower.contains("আলো জ্বালাও") || lower.contains("আলো নিভাও") || lower.contains("আলো নেভাও")
            )
        ) {
            val state = if (isTurnOffIntent(lower)) "off" else "on"
            return toolEngine.execute("toggleTorch", buildJsonObject { put("state", state) })
        }

        // 4. Touch Guard / Anti-Theft Guard
        if (Regex("\\b(touch\\s*guard|anti\\s*theft)\\b").containsMatchIn(lower) ||
            lower.contains("টাচ গার্ড") || lower.contains("অ্যান্টি থেফট")
        ) {
            val enabled = !isTurnOffIntent(lower)
            return toolEngine.execute("setAntiTheftGuard", buildJsonObject { put("enabled", enabled.toString()) })
        }

        // 5. Intruder Selfie Vault
        if (Regex("\\b(intruder\\s*selfie|intruder\\s*vault|intruder\\s*guard)\\b").containsMatchIn(lower) ||
            lower.contains("ইনট্রুডার") || lower.contains("গোপন সেলফি")
        ) {
            val action = when {
                lower.contains("test") || lower.contains("টেস্ট") -> "test"
                lower.contains("clear") || lower.contains("delete") || lower.contains("মুছে") -> "clear"
                isTurnOffIntent(lower) -> "disable"
                isTurnOnIntent(lower) -> "enable"
                else -> "status"
            }
            return toolEngine.execute("manageIntruderSelfie", buildJsonObject { put("action", action) })
        }

        // 6. WhatsApp / Background Auto-Reply
        if (Regex("\\b(auto\\s*reply|busy\\s*reply)\\b").containsMatchIn(lower) ||
            lower.contains("অটো রিপ্লাই") || lower.contains("অটো-রিপ্লাই")
        ) {
            val enabled = !isTurnOffIntent(lower)
            val mode = if (lower.contains("fixed") || lower.contains("busy")) "fixed" else "ai_smart"
            return toolEngine.execute(
                "setAutoReplyMode",
                buildJsonObject {
                    put("enabled", enabled.toString())
                    put("mode", mode)
                }
            )
        }

        // 7. Reels / Shorts Auto-Scroll
        if (Regex("\\b(reels?\\s*auto\\s*scroll|auto\\s*scroll|shorts?\\s*auto\\s*scroll)\\b").containsMatchIn(lower) ||
            lower.contains("অটো স্ক্রল") || lower.contains("রিলস স্ক্রল")
        ) {
            val enabled = !isTurnOffIntent(lower)
            val secMatch = Regex("(\\d{1,2})\\s*(?:sec|second|s|সেকেন্ড)").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            return toolEngine.execute(
                "controlReelsAutoScroll",
                buildJsonObject {
                    put("enabled", enabled.toString())
                    if (secMatch != null) put("intervalSeconds", secMatch.toString())
                }
            )
        }

        // 8. Clap & Whistle Phone Finder
        if (Regex("\\b(clap\\s*whistle|clap\\s*finder|whistle\\s*finder|tali\\s*dile)\\b").containsMatchIn(lower) ||
            lower.contains("তালি দিলে") || lower.contains("ক্ল্যাপ")
        ) {
            val action = when {
                lower.contains("test") || lower.contains("টেস্ট") -> "test"
                isTurnOffIntent(lower) -> "disable"
                else -> "enable"
            }
            return toolEngine.execute("setClapWhistlePhoneFinder", buildJsonObject { put("action", action) })
        }

        // 9. Find My Phone Siren
        if (Regex("\\b(find\\s*my\\s*phone|siren\\s*bajao|siren\\s*bondho|siren\\s*stop|siren\\s*off)\\b").containsMatchIn(lower) ||
            lower.contains("সাইরেন") || lower.contains("ফোন খুঁজে দাও")
        ) {
            return if (isTurnOffIntent(lower)) {
                toolEngine.execute("stopFindMyPhone", buildJsonObject {})
            } else {
                toolEngine.execute("triggerFindMyPhone", buildJsonObject {})
            }
        }

        // 10. Volume & Sound Control
        if (Regex("\\b(volume|sound|awaaz|awaj)\\b").containsMatchIn(lower) ||
            lower.contains("ভলিউম") || lower.contains("সাউন্ড")
        ) {
            val percent = Regex("(\\d{1,3})\\s*(?:%|percent|পার্সেন্ট)?").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (percent != null && percent in 0..100) {
                return toolEngine.execute("setVolumePercent", buildJsonObject { put("percent", percent.toString()) })
            }
            val dir = when {
                Regex("\\b(mute|silent|chup)\\b").containsMatchIn(lower) || lower.contains("মিউট") -> "mute"
                Regex("\\b(unmute)\\b").containsMatchIn(lower) || lower.contains("আনমিউট") -> "unmute"
                Regex("\\b(full|max|100)\\b").containsMatchIn(lower) || lower.contains("ফুল") -> "max"
                Regex("\\b(down|kom|komao|low|decrease)\\b").containsMatchIn(lower) || lower.contains("কমাও") || lower.contains("কম") -> "down"
                else -> "up"
            }
            return toolEngine.execute("adjustVolume", buildJsonObject { put("direction", dir) })
        }

        // 11. Screen Brightness Control
        if (Regex("\\b(brightness|screen\\s*light)\\b").containsMatchIn(lower) ||
            lower.contains("ব্রাইটনেস") || lower.contains("আলো বাড়াও") || lower.contains("আলো বাড়াও") ||
            lower.contains("আলো কমাও") || lower.contains("উজ্জ্বলতা")
        ) {
            val percent = Regex("(\\d{1,3})").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val level = when {
                percent != null && percent in 1..100 -> percent
                Regex("\\b(full|max|high)\\b").containsMatchIn(lower) || lower.contains("ফুল") -> 100
                Regex("\\b(down|kom|komao|low|dim)\\b").containsMatchIn(lower) || lower.contains("কমাও") || lower.contains("কম") -> 25
                else -> 80
            }
            return toolEngine.execute("setBrightness", buildJsonObject { put("level", level.toString()) })
        }

        // 12. Screen Share & Screen Read / Translate
        if (Regex("\\b(screen\\s*share)\\b").containsMatchIn(lower) ||
            lower.contains("স্ক্রিন শেয়ার") || lower.contains("স্ক্রিন শেয়ার")
        ) {
            return if (isTurnOffIntent(lower)) {
                toolEngine.execute("stopScreenShare", buildJsonObject {})
            } else {
                toolEngine.execute("startScreenShare", buildJsonObject {})
            }
        }
        if (Regex("\\b(read\\s*screen|translate\\s*screen|screen\\s*poro|screen\\s*translate)\\b").containsMatchIn(lower) ||
            lower.contains("স্ক্রিন পড়ো") || lower.contains("স্ক্রিন অনুবাদ")
        ) {
            val lang = if (lower.contains("english") || lower.contains("ইংরেজি")) "English" else "Bangla"
            return toolEngine.execute("readAndTranslateScreen", buildJsonObject { put("targetLanguage", lang) })
        }

        // 13. Screen Lock, Screenshot, Scroll, Back/Home/Recents, Notification/Quick Settings
        if (Regex("\\b(lock\\s*screen|screen\\s*lock|phone\\s*lock)\\b").containsMatchIn(lower) ||
            lower.contains("স্ক্রিন লক") || lower.contains("ফোন লক")
        ) {
            return toolEngine.execute("screenGestureOrLock", buildJsonObject { put("action", "lock") })
        }
        if (Regex("\\b(screenshot|screen\\s*shot)\\b").containsMatchIn(lower) ||
            lower.contains("স্ক্রিনশট")
        ) {
            return toolEngine.execute("navigateSystemScreen", buildJsonObject { put("action", "screenshot") })
        }
        if (Regex("\\b(notification\\s*panel|notification\\s*bar)\\b").containsMatchIn(lower) ||
            lower.contains("নোটিফিকেশন প্যানেল")
        ) {
            return toolEngine.execute("openNotificationPanel", buildJsonObject {})
        }
        if (Regex("\\b(quick\\s*settings)\\b").containsMatchIn(lower) ||
            lower.contains("কুইক সেটিংস")
        ) {
            return toolEngine.execute("openQuickSettings", buildJsonObject {})
        }
        if (Regex("\\b(scroll|swipe\\s*up|swipe\\s*down|niche\\s*namo|opore\\s*tolo)\\b").containsMatchIn(lower) ||
            lower.contains("স্ক্রল") || lower.contains("নিচে নামো") || lower.contains("উপরে তোলো")
        ) {
            val dir = when {
                Regex("\\b(up|opore|top)\\b").containsMatchIn(lower) || lower.contains("উপরে") -> "up"
                Regex("\\b(left|bame)\\b").containsMatchIn(lower) || lower.contains("বামে") -> "left"
                Regex("\\b(right|dane)\\b").containsMatchIn(lower) || lower.contains("ডানে") -> "right"
                else -> "down"
            }
            return toolEngine.execute("scrollScreen", buildJsonObject { put("direction", dir) })
        }
        if (Regex("^(?:zoya\\s+)?(?:go\\s+back|back\\s+jao|back\\s+koro|pichone\\s+jao|ব্যাকে যাও|পিছনে যাও)$").containsMatchIn(lower)) {
            return toolEngine.execute("navigateSystemScreen", buildJsonObject { put("action", "back") })
        }
        if (Regex("^(?:zoya\\s+)?(?:go\\s+home|home\\s+screen|home\\s+e\\s+jao|হোমে যাও|হোম স্ক্রিন)$").containsMatchIn(lower)) {
            return toolEngine.execute("navigateSystemScreen", buildJsonObject { put("action", "home") })
        }
        if (Regex("\\b(recent\\s+apps|recents\\s+kholo)\\b").containsMatchIn(lower) || lower.contains("রিসেন্ট অ্যাপ")) {
            return toolEngine.execute("navigateSystemScreen", buildJsonObject { put("action", "recents") })
        }

        // 14. Camera Selfie / Voice Photo
        if (Regex("\\b(take\\s+a?\\s*selfie|selfie\\s+tolo|selfie\\s+nao|chobi\\s+tolo|take\\s+photo)\\b").containsMatchIn(lower) ||
            lower.contains("সেলফি তোলো") || lower.contains("সেলফি নাও") || lower.contains("ছবি তোলো")
        ) {
            val cam = if (lower.contains("back") || lower.contains("rear") || lower.contains("পিছনের")) "back" else "front"
            return toolEngine.execute("takeVoicePhoto", buildJsonObject { put("cameraType", cam) })
        }

        // 15. Bluetooth Control
        if (Regex("\\b(bluetooth)\\b").containsMatchIn(lower) || lower.contains("ব্লুটুথ")) {
            val action = when {
                isTurnOffIntent(lower) -> "off"
                lower.contains("scan") || lower.contains("search") -> "scan"
                lower.contains("connect") || lower.contains("কানেক্ট") -> "connect"
                isTurnOnIntent(lower) -> "on"
                else -> "status"
            }
            return toolEngine.execute("controlBluetoothDevice", buildJsonObject { put("action", action) })
        }

        // 16. Battery, Weather, Namaz Prayer Times, Latest Notifications
        if (Regex("\\b(battery\\s*koto|battery\\s*kemon|battery\\s*status|charge\\s*koto|charge\\s*kemon|battery\\s*level|battery\\s*percent)\\b").containsMatchIn(lower) ||
            lower.contains("ব্যাটারি কত") || lower.contains("ব্যাটারি কেমন") ||
            lower.contains("চার্জ কত") || lower.contains("চার্জ কেমন")
        ) {
            return toolEngine.execute("getBatteryStatus", buildJsonObject {})
        }
        if (Regex("\\b(weather|abohawa|brishti\\s*hobe|temperature\\s*koto)\\b").containsMatchIn(lower) ||
            lower.contains("আবহাওয়া") || lower.contains("ওয়েদার")
        ) {
            return toolEngine.execute("getLiveWeather", buildJsonObject { put("city", "Dhaka") })
        }
        if (Regex("\\b(namaz|prayer\\s*time|azan|waqt|sehri|iftar)\\b").containsMatchIn(lower) ||
            lower.contains("নামাজ") || lower.contains("আজান")
        ) {
            if (lower.contains("mode") || lower.contains("মোড")) {
                return toolEngine.execute("runSmartRoutine", buildJsonObject { put("routineName", "namaz_mode") })
            }
            return toolEngine.execute("getPrayerTimes", buildJsonObject { put("city", "Dhaka") })
        }
        if (Regex("\\b(read\\s*notifications?|latest\\s*notifications?|notification\\s*poro|ki\\s*notification)\\b").containsMatchIn(lower) ||
            lower.contains("নোটিফিকেশন পড়ো") || lower.contains("কি নোটিফিকেশন")
        ) {
            return toolEngine.execute("readLatestNotifications", buildJsonObject {})
        }

        // 17. Cyber Booster / Radar, Boss Briefing, Charging Animation
        if (Regex("\\b(phone\\s*boost|ram\\s*boost|ram\\s*clean|system\\s*radar|system\\s*report|phone\\s*thanda)\\b").containsMatchIn(lower) ||
            lower.contains("ফোন বুস্ট") || lower.contains("র‍্যাম ক্লিন")
        ) {
            val mode = if (lower.contains("report") || lower.contains("radar")) "report" else "boost"
            return toolEngine.execute("cyberSystemRadarAndBooster", buildJsonObject { put("mode", mode) })
        }
        if (Regex("\\b(boss\\s*briefing|vip\\s*briefing)\\b").containsMatchIn(lower) || lower.contains("বস ব্রিফিং")) {
            return toolEngine.execute("runZoyaBossBriefing", buildJsonObject {})
        }
        if (Regex("\\b(charging\\s*animation)\\b").containsMatchIn(lower) || lower.contains("চার্জিং অ্যানিমেশন")) {
            return toolEngine.execute("showChargingAnimation", buildJsonObject {})
        }

        // 18. Romantic Features (Hug, Kiss, Shayari)
        if (Regex("\\b(virtual\\s*hug|hug\\s*dao|amake\\s*hug|kiss\\s*dao|virtual\\s*kiss)\\b").containsMatchIn(lower) ||
            lower.contains("হাগ দাও") || lower.contains("কিস দাও")
        ) {
            val type = if (lower.contains("kiss") || lower.contains("কিস")) "kiss" else "hug"
            return toolEngine.execute("triggerVirtualHugAndHeartbeat", buildJsonObject { put("affectionType", type) })
        }
        if (Regex("\\b(shayari|love\\s*note|romantic\\s*kobita)\\b").containsMatchIn(lower) ||
            lower.contains("শায়েরি") || lower.contains("রোমান্টিক কবিতা")
        ) {
            return toolEngine.execute("generateRomanticShayari", buildJsonObject { put("style", "romantic") })
        }

        // 19. Media Playback Controls (Next/Previous/Pause/Resume song)
        if (Regex("\\b(next\\s*song|porer\\s*gaan|pause\\s*song|gaan\\s*thamao|resume\\s*song|previous\\s*song)\\b").containsMatchIn(lower) ||
            lower.contains("পরের গান") || lower.contains("গান থামাও")
        ) {
            val cmd = when {
                lower.contains("next") || lower.contains("porer") || lower.contains("পরের") -> "next"
                lower.contains("prev") || lower.contains("ager") || lower.contains("আগের") -> "previous"
                lower.contains("pause") || lower.contains("thamao") || lower.contains("থামাও") -> "pause"
                else -> "play"
            }
            return toolEngine.execute("controlMediaPlayback", buildJsonObject { put("command", cmd) })
        }

        // 20. Incoming Call Answer / Reject
        if (Regex("\\b(answer\\s*call|receive\\s*call|call\\s*dhoro|call\\s*receive|reject\\s*call|call\\s*kete\\s*dao)\\b").containsMatchIn(lower) ||
            lower.contains("কল ধরো") || lower.contains("কল রিসিভ") || lower.contains("কল কেটে দাও")
        ) {
            val action = if (lower.contains("reject") || lower.contains("kete") || lower.contains("কেটে")) "reject" else "answer"
            return toolEngine.execute("controlPhoneCall", buildJsonObject { put("action", action) })
        }

        // 21. Single-Step App Open / Close (e.g., "WhatsApp kholo", "YouTube bondho koro")
        tryFastSingleStepAppOpenOrClose(cleanTask, toolEngine)?.let { return it }

        return null
    }

    internal suspend fun tryFastSingleStepAppOpenOrClose(
        cleanTask: String,
        toolEngine: ToolExecutionEngine
    ): String? {
        if (isMultiStepCommand(cleanTask)) return null
        val lower = cleanTask.lowercase().trim()
        // Do not intercept message/call/search/torch/settings toggles
        val nonAppWords = Regex("\\b(message|msg|smg|pathao|send|type|lekho|likho|call|dial|torch|flashlight|light|bulb|volume|sound|brightness|alarm|reminder|weather|namaz|prayer|battery|screen\\s*share|auto\\s*reply|touch\\s*guard|anti\\s*theft|siren|selfie|photo|bluetooth|wifi|hisab|vault|clipboard)\\b")
        if (nonAppWords.containsMatchIn(lower) ||
            lower.contains("মেসেজ") || lower.contains("পাঠাও") || lower.contains("কল") || lower.contains("টর্চ") || lower.contains("লাইট")
        ) {
            return null
        }

        val isQuestionOrExplanation = lower.contains("?") ||
            Regex("\\b(how|why|what|when|kivabe|keno|kobe|ki\\s*kore|parbo|ki\\s*khola|meaning)\\b").containsMatchIn(lower) ||
            lower.contains("কীভাবে") || lower.contains("কিভাবে") || lower.contains("কেন") || lower.contains("কবে") || lower.contains("পারবো")
        if (isQuestionOrExplanation) return null

        val isClose = Regex("\\b(close|exit|quit|bondho|bandho|clos)\\b").containsMatchIn(lower) ||
            lower.contains("বন্ধ")
        val isOpen = !isClose && (
            Regex("\\b(open|launch|start|kholo|khulo|kola)\\b").containsMatchIn(lower) ||
                lower.contains("খোলো") || lower.contains("খুলো") || lower.contains("খুল") || lower.contains("ওপেন") || lower.contains("চালু")
            )

        if (!isOpen && !isClose) return null

        return if (isClose) {
            val args = buildJsonObject { put("appName", cleanTask) }
            toolEngine.execute("closeApp", args)
        } else {
            val args = buildJsonObject { put("packageName", cleanTask) }
            toolEngine.execute("openApp", args)
        }
    }

    suspend fun executeActionTask(
        context: Context,
        apiKey: String,
        taskCommand: String,
        toolEngine: ToolExecutionEngine,
        recentContext: List<String> = emptyList()
    ): String = withContext(Dispatchers.IO) {
        val cleanTask = taskCommand.trim()
        if (cleanTask.isEmpty()) {
            return@withContext "No specific phone task was provided."
        }

        // Fast-path: instant 0ms execution for all recognized single-step Zoya feature commands & app open/close
        tryFastExecuteDeviceCommand(cleanTask, toolEngine)?.let { fastResult ->
            return@withContext fastResult
        }

        val effectiveKey = VoicePreviewPlayer.sanitizeApiKey(apiKey).ifEmpty {
            VoicePreviewPlayer.resolveApiKey(context)
        }
        if (!VoicePreviewPlayer.isValidGeminiKey(effectiveKey)) {
            return@withContext "Gemini API key missing or invalid. Please check settings."
        }

        val actionPrompt = buildActionSystemPrompt(context)
        val hasPronounRef = Regex("\\b(him|her|his|that|them|oke|take|tare|tar|odom|last|again|abar)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(cleanTask) ||
            cleanTask.contains("ওকে") || cleanTask.contains("তাকে") || cleanTask.contains("তার") || cleanTask.contains("আগের")
        val userText = buildString {
            if (recentContext.isNotEmpty() && hasPronounRef) {
                appendLine("Recent conversation context (use ONLY if the task lacks a proper name and refers to a pronoun/last chat; NEVER swap a named contact):")
                appendLine(recentContext.takeLast(3).joinToString(" | "))
                appendLine()
            }
            append("Execute this user task now: ")
            append(cleanTask)
        }

        val workingContents = mutableListOf<JsonObject>(
            buildJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", userText) })
                }
            }
        )

        val toolResultsLog = mutableListOf<String>()
        var finalSummary = ""
        var step = 0
        val allowMultiStep = isMultiStepCommand(cleanTask)

        while (step < 4) {
            val responseResult = callActionModelOnce(
                apiKey = effectiveKey,
                systemPrompt = actionPrompt,
                contents = workingContents,
                preferPro = allowMultiStep
            )
            val candidateParts = responseResult.getOrElse { err ->
                Log.w(TAG, "Action model call failed: ${err.message}")
                return@withContext if (toolResultsLog.isNotEmpty()) {
                    toolResultsLog.joinToString(" ")
                } else {
                    "Action execution error: ${err.message ?: "Network error"}"
                }
            }

            if (candidateParts.isEmpty()) break

            workingContents.add(
                buildJsonObject {
                    put("role", "model")
                    putJsonArray("parts") { candidateParts.forEach { add(it) } }
                }
            )

            val functionCalls = candidateParts.mapNotNull { it["functionCall"]?.jsonObject }
            val textResponse = candidateParts.mapNotNull { it["text"]?.jsonPrimitive?.content }
                .joinToString(" ")
                .trim()

            if (functionCalls.isEmpty()) {
                if (textResponse.isNotEmpty()) {
                    finalSummary = textResponse
                }
                break
            }

            val responseParts = mutableListOf<JsonObject>()
            for (fc in functionCalls) {
                val fnName = fc["name"]?.jsonPrimitive?.content ?: continue
                val fnArgs = fc["args"]?.jsonObject ?: buildJsonObject { }
                val executionResult = try {
                    toolEngine.execute(fnName, fnArgs)
                } catch (e: Exception) {
                    "Error executing $fnName: ${e.message}"
                }
                toolResultsLog.add(executionResult)
                responseParts.add(
                    buildJsonObject {
                        putJsonObject("functionResponse") {
                            put("name", fnName)
                            putJsonObject("response") {
                                put("result", executionResult)
                            }
                        }
                    }
                )
            }

            // If this is a single-step command, return the executed tool result immediately without a 2nd HTTP call
            if (!allowMultiStep && toolResultsLog.isNotEmpty()) {
                break
            }

            workingContents.add(
                buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { responseParts.forEach { add(it) } }
                }
            )
            step += 1
        }

        return@withContext when {
            finalSummary.isNotBlank() -> finalSummary
            toolResultsLog.isNotEmpty() -> toolResultsLog.joinToString(" ")
            else -> "Task check completed."
        }
    }

    private fun callActionModelOnce(
        apiKey: String,
        systemPrompt: String,
        contents: List<JsonObject>,
        preferPro: Boolean = false
    ): Result<List<JsonObject>> {
        val isAq = VoicePreviewPlayer.isAqApiKey(apiKey)
        val defaults = buildList {
            if (preferPro) {
                add(ActionAttempt("gemini", "gemini-2.5-pro", includeThinking = false))
                if (isAq) {
                    add(ActionAttempt("vertex", "gemini-2.5-pro", includeThinking = false))
                }
            }
            if (isAq) {
                add(ActionAttempt("gemini", "gemini-3.8-flash", includeThinking = false))
                add(ActionAttempt("vertex", "gemini-3.8-flash", includeThinking = false))
                add(ActionAttempt("gemini", "gemini-3.5-flash-lite", includeThinking = false))
                add(ActionAttempt("vertex", "gemini-3.5-flash-lite", includeThinking = false))
                add(ActionAttempt("gemini", "gemini-3-flash-preview", includeThinking = false))
                add(ActionAttempt("gemini", "gemini-2.5-flash", includeThinking = true))
                add(ActionAttempt("vertex", "gemini-2.5-flash", includeThinking = true))
                add(ActionAttempt("gemini", "gemini-2.5-flash", includeThinking = false))
                add(ActionAttempt("vertex", "gemini-2.5-flash", includeThinking = false))
                if (!preferPro) {
                    add(ActionAttempt("gemini", "gemini-2.5-pro", includeThinking = false))
                    add(ActionAttempt("vertex", "gemini-2.5-pro", includeThinking = false))
                }
            } else {
                add(ActionAttempt("gemini", "gemini-3.8-flash", includeThinking = false))
                add(ActionAttempt("gemini", "gemini-3.5-flash-lite", includeThinking = false))
                add(ActionAttempt("gemini", "gemini-3-flash-preview", includeThinking = false))
                add(ActionAttempt("gemini", "gemini-2.5-flash", includeThinking = true))
                add(ActionAttempt("gemini", "gemini-2.5-flash", includeThinking = false))
                if (!preferPro) {
                    add(ActionAttempt("gemini", "gemini-2.5-pro", includeThinking = false))
                }
            }
        }
        val cached = if (preferPro) null else cachedActionAttempt
        val attempts = if (cached != null) {
            listOf(cached) + defaults.filterNot { it == cached }
        } else {
            defaults
        }

        var lastError: Throwable? = null
        for (attempt in attempts) {
            val isProModel = attempt.modelId.contains("pro")
            val payload = buildJsonObject {
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") { add(buildJsonObject { put("text", systemPrompt) }) }
                }
                putJsonArray("contents") { contents.forEach { add(it) } }
                putJsonArray("tools") { add(actionToolsJson) }
                putJsonObject("generationConfig") {
                    put("temperature", 0.25)
                    put("maxOutputTokens", if (isProModel) 600 else 300)
                    if (attempt.includeThinking && !isProModel) {
                        putJsonObject("thinkingConfig") {
                            put("thinkingBudget", 0)
                        }
                    }
                }
            }

            val req = AudioPcmUtils.buildGeminiRestGenerateRequest(
                endpointMode = attempt.endpointMode,
                modelId = attempt.modelId,
                apiKey = apiKey,
                jsonBody = payload.toString()
            )
            try {
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val msg = runCatching {
                            json.parseToJsonElement(body).jsonObject["error"]
                                ?.jsonObject?.get("message")?.jsonPrimitive?.content
                        }.getOrNull() ?: "HTTP ${resp.code}"
                        lastError = IllegalStateException("(${attempt.endpointMode}/${attempt.modelId}) $msg")
                        if (!isAq && (resp.code == 401 || resp.code == 403)) {
                            return Result.failure(lastError!!)
                        }
                        return@use
                    }
                    cachedActionAttempt = attempt
                    val root = json.parseToJsonElement(body).jsonObject
                    val parts = root["candidates"]
                        ?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("content")
                        ?.jsonObject?.get("parts")
                        ?.jsonArray
                        ?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                        .orEmpty()
                    return Result.success(parts)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        return Result.failure(lastError ?: IllegalStateException("Action model request failed"))
    }
}
