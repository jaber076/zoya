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
            "whatsapp|whats\\s*app|whtsapp|messenger|telegram|sms|msg|smg|message|pathao|send|" +
            "type|lekho|likho|comment|call|dial|ring|torch|flashlight|flash|volume|sound|" +
            "mute|unmute|brightness|alarm|remind|reminder|namaz|prayer|weather|battery|" +
            "scroll|swipe|back|home|recents|screenshot|lock|selfie|photo|camera|find\\s*my\\s*phone|" +
            "bluetooth|light|bulb|routine|hisab|expense|currency|taka|dollar|clipboard|vault|" +
            "touch\\s*guard|anti\\s*theft|intruder|auto\\s*reply|screen\\s*share|translate|" +
            "hug|kiss|shayari|lullaby|date|nickname|jealous|fake\\s*call|radar|boost|stealth|" +
            "youtube|play\\s*song|pause|resume|next\\s*song|previous\\s*song|website|license|" +
            "ghumao|gomaw|chole\\s*jao|sleep\\s*mode" +
            ")\\b",
        RegexOption.IGNORE_CASE
    )

    private val bengaliTaskHints = listOf(
        "খোলো", "খুলো", "খুল", "বন্ধ কর", "অ্যাপ", "মেসেজ", "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ",
        "পাঠাও", "পাঠান", "টাইপ কর", "লিখো", "লেখো", "কল কর", "ডায়াল", "টর্চ", "লাইট",
        "ভলিউম", "সাউন্ড", "অ্যালার্ম", "রিমাইন্ডার", "নামাজ", "আবহাওয়া", "ব্যাটারি",
        "স্ক্রিনশট", "লক কর", "সেলফি", "ছবি তোল", "ব্লুটুথ", "স্ক্রল", "স্ক্রিন শেয়ার",
        "ওয়েবসাইট", "ঘুমাও", "চলে যাও"
    )

    fun isLikelyDeviceTask(rawText: String): Boolean {
        val text = rawText.trim()
        if (text.isEmpty()) return false
        if (taskKeywordsRegex.containsMatchIn(text)) return true
        return bengaliTaskHints.any { text.contains(it) }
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
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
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
                put("description", "Send a WhatsApp, Messenger, Telegram, or SMS message to a contact or 'last' incoming chat. Automatically replies silently or opens WhatsApp and auto-clicks Send.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("contactName") {
                            put("type", "STRING")
                            put("description", "Recipient contact name (e.g. 'Ammu', 'Rahim') or 'last'")
                        }
                        putJsonObject("message") {
                            put("type", "STRING")
                            put("description", "The message text to send")
                        }
                        putJsonObject("platform") {
                            put("type", "STRING")
                            put("description", "'whatsapp' (default), 'messenger', 'telegram', 'sms', or 'auto'")
                        }
                    }
                    putJsonArray("required") { add("contactName"); add("message") }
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
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "openQuickSettings")
                put("description", "Open Quick Settings panel.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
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
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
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
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "startScreenShare")
                put("description", "Start live Screen Share.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "stopScreenShare")
                put("description", "Stop live Screen Share.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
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
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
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
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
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
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "stopFindMyPhone")
                put("description", "Stop Find My Phone siren and strobe.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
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
                put("name", "triggerFakeIncomingCall")
                put("description", "Schedule a fake incoming call screen.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("callerName") { put("type", "STRING") }
                        putJsonObject("delaySeconds") { put("type", "INTEGER") }
                    }
                }
            })
            add(buildJsonObject {
                put("name", "speakWithCyberVoiceFx")
                put("description", "Speak line with voice FX ('robot', 'anime', 'deep_boss', 'alien', 'chipmunk').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("text") { put("type", "STRING") }
                        putJsonObject("fxStyle") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("text"); add("fxStyle") }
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
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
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
                put("name", "manageSecretVaultAndCapsule")
                put("description", "Save or read private notes in Secret Voice Vault ('save' or 'read').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") { put("type", "STRING") }
                        putJsonObject("label") { put("type", "STRING") }
                        putJsonObject("content") { put("type", "STRING") }
                        putJsonObject("query") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "setHandWaveMagic")
                put("description", "Enable or disable proximity hand-wave torch toggle.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("enabled") { put("type", "BOOLEAN") } }
                    putJsonArray("required") { add("enabled") }
                }
            })
            add(buildJsonObject {
                put("name", "runZoyaBossBriefing")
                put("description", "Generate Zoya VIP Boss Welcome Briefing.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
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
                put("name", "controlSmartLight")
                put("description", "Control smart Bluetooth RGB light/bulb ('on', 'off', 'color', 'scan').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") { put("type", "STRING") }
                        putJsonObject("colorName") { put("type", "STRING") }
                        putJsonObject("brightnessPercent") { put("type", "INTEGER") }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "controlOtherPhoneRemotely")
                put("description", "Control another linked phone via WhatsApp/Messenger/Telegram/SMS command packet.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("targetPhoneOrContact") { put("type", "STRING") }
                        putJsonObject("remoteAction") { put("type", "STRING") }
                        putJsonObject("parameter") { put("type", "STRING") }
                        putJsonObject("platform") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("targetPhoneOrContact"); add("remoteAction") }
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
                put("name", "calculateLoveOrAnniversary")
                put("description", "Calculate couple love match or anniversary days.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("partnerName") { put("type", "STRING") }
                        putJsonObject("anniversaryDate") { put("type", "STRING") }
                    }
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
                put("name", "playRomanticCoupleGame")
                put("description", "Couple Truth, Dare, or Love Quiz game.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("mode") { put("type", "STRING") } }
                    putJsonArray("required") { add("mode") }
                }
            })
            add(buildJsonObject {
                put("name", "startCandlelightDateOrLullaby")
                put("description", "Launch candlelight date mode or soft sleep lullaby.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") { putJsonObject("mode") { put("type", "STRING") } }
                    putJsonArray("required") { add("mode") }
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
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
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
               - WhatsApp / Messenger / Telegram / SMS sending: use sendWhatsAppMessage or sendDirectChatMessage.
               - Typing in any open box / WhatsApp input / social comment: use typeTextOnScreen(text=..., autoSend=..., isComment=...).
               - Phone calls: check getSimCardInfo if needed, call searchAndCallContact(contactName=..., useDialer=true) first unless SIM slot already confirmed, and NEVER invent numbers or 121.
               - Music without named song: play "$favoriteSong" on $preferredMusicApp via playMedia.
               - Reminders/Alarms/Weather/Namaz/Battery/Bluetooth/Light/Screen Share/Scroll/Lock/Auto-Reply: call the matching tool directly.
            2. Multi-step tasks (e.g., "WhatsApp kholo ar Rahim-ke message pathao", or "YouTube khole gaan search koro"): chain tools up to 4 steps cleanly.
            3. NEVER invent fake successes—report the exact tool result concisely (1-2 sentences max, plain text).
        """.trimIndent()
    }

    /**
     * Executes a delegated user command through the dedicated Action Model (`gemini-2.5-flash`),
     * executing up to 4 multi-step tool calls on [ToolExecutionEngine] and returning a crisp result
     * summary for Zoya's Talk Model to voice naturally.
     */
    private fun isMultiStepCommand(taskText: String): Boolean {
        val lower = taskText.lowercase()
        val hasChainConnector = Regex("\\b(and|then|ar|ebong|tarpor|kore|khole|khule)\\b").containsMatchIn(lower) ||
            lower.contains(" এবং ") || lower.contains(" আর ") || lower.contains(" তারপর ")
        val hasSecondaryVerb = Regex("\\b(send|pathao|message|msg|smg|type|lekho|likho|search|play|call|click|tap)\\b").containsMatchIn(lower) ||
            lower.contains("মেসেজ") || lower.contains("পাঠাও") || lower.contains("সার্চ") || lower.contains("লিখো")
        return hasChainConnector && hasSecondaryVerb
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

        val isClose = Regex("\\b(close|exit|quit|bondho|bandho|clos)\\b").containsMatchIn(lower) ||
            lower.contains("বন্ধ")
        val isOpen = !isClose && (
            Regex("\\b(open|launch|start|kholo|khulo|kola)\\b").containsMatchIn(lower) ||
                lower.contains("খোলো") || lower.contains("খুলো") || lower.contains("খুল")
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

        // Fast-path: instant 0ms execution for single-step app open / close commands
        tryFastSingleStepAppOpenOrClose(cleanTask, toolEngine)?.let { fastResult ->
            return@withContext fastResult
        }

        val effectiveKey = VoicePreviewPlayer.sanitizeApiKey(apiKey).ifEmpty {
            VoicePreviewPlayer.resolveApiKey(context)
        }
        if (!VoicePreviewPlayer.isValidGeminiKey(effectiveKey)) {
            return@withContext "Gemini API key missing or invalid. Please check settings."
        }

        val actionPrompt = buildActionSystemPrompt(context)
        val userText = buildString {
            if (recentContext.isNotEmpty()) {
                appendLine("Recent conversation context (for pronoun/contact resolution only):")
                appendLine(recentContext.takeLast(4).joinToString(" | "))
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
                contents = workingContents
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
        contents: List<JsonObject>
    ): Result<List<JsonObject>> {
        val isAq = VoicePreviewPlayer.isAqApiKey(apiKey)
        val defaults = buildList {
            if (isAq) {
                add(ActionAttempt("gemini", "gemini-2.5-flash", includeThinking = true))
                add(ActionAttempt("vertex", "gemini-2.5-flash", includeThinking = true))
                add(ActionAttempt("gemini", "gemini-2.5-flash", includeThinking = false))
                add(ActionAttempt("vertex", "gemini-2.5-flash", includeThinking = false))
                add(ActionAttempt("vertex", "gemini-2.0-flash", includeThinking = false))
            } else {
                add(ActionAttempt("gemini", "gemini-2.5-flash", includeThinking = true))
                add(ActionAttempt("gemini", "gemini-2.5-flash", includeThinking = false))
                add(ActionAttempt("gemini", "gemini-2.0-flash", includeThinking = false))
            }
        }
        val cached = cachedActionAttempt
        val attempts = if (cached != null) {
            listOf(cached) + defaults.filterNot { it == cached }
        } else {
            defaults
        }

        var lastError: Throwable? = null
        for (attempt in attempts) {
            val payload = buildJsonObject {
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") { add(buildJsonObject { put("text", systemPrompt) }) }
                }
                putJsonArray("contents") { contents.forEach { add(it) } }
                putJsonArray("tools") { add(actionToolsJson) }
                putJsonObject("generationConfig") {
                    put("temperature", 0.25)
                    put("maxOutputTokens", 300)
                    if (attempt.includeThinking) {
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
