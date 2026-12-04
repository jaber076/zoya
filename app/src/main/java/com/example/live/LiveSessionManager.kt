package com.example.live

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.brain.BrainCategory
import com.example.brain.BrainMemory
import com.example.brain.ZoyaBrainRepository
import com.example.tools.ToolExecutionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

enum class ZoyaState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

class LiveSessionManager(
    private val context: Context,
    private val toolEngine: ToolExecutionEngine,
    private val onAudioOut: (ByteArray) -> Unit,
    private val onInterrupt: () -> Unit = {},
    private val isAudioPlaybackBusy: () -> Boolean = { false }
) {
    private val _zoyaState = MutableStateFlow(ZoyaState.IDLE)
    val zoyaState: StateFlow<ZoyaState> = _zoyaState.asStateFlow()

    private val _emotionalTone = MutableStateFlow(EmotionalTone.NEUTRAL)
    val emotionalTone: StateFlow<EmotionalTone> = _emotionalTone.asStateFlow()

    private val _messages = MutableStateFlow<List<String>>(emptyList())
    val messages: StateFlow<List<String>> = _messages.asStateFlow()

    private var webSocket: WebSocket? = null
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    // Reusable scratch buffer synchronized via pcmScratchLock to avoid per-chunk allocations
    private val pcmScratchLock = Any()
    private var pcmByteScratch = ByteArray(4096)

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var destroyed = false

    @Volatile
    private var isSetupComplete = false

    @Volatile
    private var isServerTurnComplete = false

    @Volatile
    private var isConnecting = false

    @Volatile
    private var isExpressMode = false

    @Volatile
    private var activeApiKey: String = ""

    @Volatile
    private var currentAttemptVersionPath: String = "v1beta"

    @Volatile
    private var cachedTransportKey: String = ""

    @Volatile
    private var cachedTransportMode: String = "" // "v1beta", "v1alpha", or "express"

    private var setupWatchdogJob: Job? = null
    private var thinkingWatchdogJob: Job? = null

    @Volatile
    private var cachedSessionMemories: List<BrainMemory> = emptyList()

    private val recentContinuityLock = Any()
    private val recentTurnSnippets = ArrayDeque<String>(10)

    private val toolDebounceLock = Any()
    private var lastExecutedToolSignature: String = ""
    private var lastExecutedToolTimeMs: Long = 0L

    private val expressRunner by lazy {
        VertexExpressSessionRunner(
            context = context,
            toolEngine = toolEngine,
            zoyaState = _zoyaState,
            onLogMessage = { addMessage(it) },
            onEmotionDetected = { _emotionalTone.value = it }
        )
    }

    private data class SessionPromptConfig(
        val systemPrompt: String,
        val personality: ZoyaPersonality,
        val language: ZoyaLanguage,
        val selectedVoice: String,
        val silenceMs: Int,
        val greetingInstruction: String
    )

    // Tools definition
    private val toolsJson = buildJsonObject {
        putJsonArray("functionDeclarations") {
            add(buildJsonObject {
                put("name", "openApp")
                put("description", "Open an application package, like WhatsApp or YouTube")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("packageName") {
                            put("type", "STRING")
                            put("description", "A generic name of the app to launch (e.g. 'WhatsApp', 'YouTube', 'Settings', 'Calculator')")
                        }
                    }
                    putJsonArray("required") { add("packageName") }
                }
            })
            add(buildJsonObject {
                put("name", "searchAndCallContact")
                put("description", "Search for a contact name on the device and call them. Can optionally open dialer instead of calling immediately, or use a specific SIM card slot.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("contactName") {
                            put("type", "STRING")
                            put("description", "The EXACT name of the contact as spoken by the user. NEVER guess or invent numbers. If the user says a name, use exactly that name.")
                        }
                        putJsonObject("useDialer") {
                            put("type", "BOOLEAN")
                            put("description", "Set to true if user wants to open dial pad / keyboard so they can see the number before calling")
                        }
                        putJsonObject("simSlot") {
                            put("type", "INTEGER")
                            put("description", "1 for SIM 1, 2 for SIM 2 if user specified. Null if default.")
                        }
                    }
                    putJsonArray("required") { add("contactName") }
                }
            })
            add(buildJsonObject {
                put("name", "sendWhatsAppMessage")
                put("description", "Send a direct WhatsApp, Messenger, Telegram, or SMS message to a contact by voice (e.g., 'Zoya, Ammuke WhatsApp-e lekho ami 10 minute-e aschi' or 'Messenger-e Rahim-ke message pathao'). Automatically replies in the background without opening the app if an active notification exists, or opens and auto-clicks Send.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("contactName") {
                            put("type", "STRING")
                            put("description", "The contact name (e.g. 'Ammu', 'Abbu', 'Jaan', 'Rahim') or 'last' to reply to the latest incoming message.")
                        }
                        putJsonObject("message") {
                            put("type", "STRING")
                            put("description", "The message text to send.")
                        }
                        putJsonObject("platform") {
                            put("type", "STRING")
                            put("description", "Messaging platform: 'whatsapp' (default), 'messenger', 'telegram', 'sms', or 'auto'")
                        }
                    }
                    putJsonArray("required") { add("contactName"); add("message") }
                }
            })
            add(buildJsonObject {
                put("name", "sendDirectChatMessage")
                put("description", "Hands-free Direct Message & Background Instant Reply Sender for WhatsApp, Messenger, Telegram, and SMS: Send a message to any contact or reply to the latest incoming notification without even opening the app.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("contactName") {
                            put("type", "STRING")
                            put("description", "Recipient contact name (e.g. 'Ammu', 'Abbu', 'Babu', 'Rohit') or 'last' to reply to the most recent incoming message notification.")
                        }
                        putJsonObject("message") {
                            put("type", "STRING")
                            put("description", "The exact message text to send.")
                        }
                        putJsonObject("platform") {
                            put("type", "STRING")
                            put("description", "'whatsapp', 'messenger', 'telegram', 'sms', or 'auto'")
                        }
                    }
                    putJsonArray("required") { add("contactName"); add("message") }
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
                    putJsonObject("properties") {
                        putJsonObject("query") { put("type", "STRING") }
                    }
                    putJsonArray("required") { add("query") }
                }
            })
            add(buildJsonObject {
                put("name", "adjustVolume")
                put("description", "Adjust the device volume.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("direction") {
                            put("type", "STRING")
                            put("description", "Volume action: 'up', 'down', 'mute', 'unmute', or 'max'")
                        }
                    }
                    putJsonArray("required") { add("direction") }
                }
            })
            add(buildJsonObject {
                put("name", "setVolumePercent")
                put("description", "Set the device volume to a specific percentage (0 to 100).")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("percent") {
                            put("type", "INTEGER")
                            put("description", "Volume percentage (0-100)")
                        }
                    }
                    putJsonArray("required") { add("percent") }
                }
            })
            add(buildJsonObject {
                put("name", "getSimCardInfo")
                put("description", "Check how many active SIM cards the device has.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "openQuickSettings")
                put("description", "Pull down the quick settings / components panel (toggles for wifi, bluetooth, etc).")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "clickTextOnScreen")
                put("description", "Click on any text visible on the screen. Acts like a real human finger tap and shows tap effect visually.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("text") {
                            put("type", "STRING")
                            put("description", "The text to tap on the screen")
                        }
                    }
                    putJsonArray("required") { add("text") }
                }
            })
            add(buildJsonObject {
                put("name", "openNotificationPanel")
                put("description", "Pull down the notification bar / status bar to view notifications.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "toggleTorch")
                put("description", "Turn the flashlight/torch on or off.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("state") {
                            put("type", "STRING")
                            put("description", "'on' or 'off'")
                        }
                    }
                    putJsonArray("required") { add("state") }
                }
            })
            add(buildJsonObject {
                put("name", "setBrightness")
                put("description", "Set the screen brightness. Note: Requires write settings permission first.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("level") {
                            put("type", "INTEGER")
                            put("description", "Brightness level 0 to 100")
                        }
                    }
                    putJsonArray("required") { add("level") }
                }
            })
            add(buildJsonObject {
                put("name", "playMedia")
                put("description", "Play media (like a song, video, or movie) from another app by searching for it.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("query") {
                            put("type", "STRING")
                            put("description", "What to play (e.g. 'Despacito by Luis Fonsi' or 'latest tech news')")
                        }
                    }
                    putJsonArray("required") { add("query") }
                }
            })
            add(buildJsonObject {
                put("name", "saveBrainMemory")
                put("description", "Save a user's like (posondo), dislike (oposondo), or personal memory into Zoya's Brain.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("category") {
                            put("type", "STRING")
                            put("description", "Use 'LIKE' for posondo/likes/favorites, 'DISLIKE' for oposondo/dislikes/hates, or 'MEMORY' for personal preferences/facts.")
                        }
                        putJsonObject("content") {
                            put("type", "STRING")
                            put("description", "Short clear summary of what the user likes, dislikes, or wants remembered (max 200 chars).")
                        }
                    }
                    putJsonArray("required") { add("category"); add("content") }
                }
            })
            add(buildJsonObject {
                put("name", "removeBrainMemory")
                put("description", "Remove a previously saved like, dislike, or memory from Zoya's Brain when the user asks to forget it or changed their mind.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("query") {
                            put("type", "STRING")
                            put("description", "Keyword or phrase to match the saved memory to remove.")
                        }
                    }
                    putJsonArray("required") { add("query") }
                }
            })
            add(buildJsonObject {
                put("name", "openZoyaWebsite")
                put("description", "Open the official Zoya website (https://zoyaowner.ai.studio) in the browser. Always allowed even during the free trial when the user asks to open Zoya's website, Jaber Sir's website, buy a license key, or unlock Pro.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "startScreenShare")
                put("description", "Start live Screen Share so you can see the user's entire mobile screen in real time. Requests Android screen capture permission ('Start now'). Use whenever the user says 'Screen share on koro', 'Amar screen dekho', 'Start screen share', etc.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "stopScreenShare")
                put("description", "Stop live Screen Share when the user says 'Screen share off koro', 'Screen share bondho koro', or 'Stop screen share'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "readAndTranslateScreen")
                put("description", "Read all visible text on the user's phone screen right now and optionally translate it into Bangla, English, or Hindi. Use when the user asks 'Screen-e ki lekha ache bolo', 'Ei message-ta banglay translate kore poro', etc.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("targetLanguage") {
                            put("type", "STRING")
                            put("description", "Target language to read or translate into, e.g. 'Bangla', 'English', 'Hindi'")
                        }
                    }
                }
            })
            add(buildJsonObject {
                put("name", "readLatestNotifications")
                put("description", "Read the latest incoming WhatsApp messages, SMS messages, Messenger texts, or incoming caller notifications received on the phone.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "setVoiceReminder")
                put("description", "Set a smart voice reminder that Zoya will announce out loud after the specified number of minutes (e.g. '10 minute por oshudh khawar kotha mone koriye dio').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("title") {
                            put("type", "STRING")
                            put("description", "What to remind the user about (e.g. 'Oshudh khawa', 'Meeting', 'Pani khawa')")
                        }
                        putJsonObject("minutesFromNow") {
                            put("type", "INTEGER")
                            put("description", "Number of minutes from now when the reminder should trigger")
                        }
                    }
                    putJsonArray("required") { add("title"); add("minutesFromNow") }
                }
            })
            add(buildJsonObject {
                put("name", "setSystemAlarm")
                put("description", "Set a clock alarm on the phone for a specific hour and minute (24-hour format).")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("hour24") {
                            put("type", "INTEGER")
                            put("description", "Hour in 24-hour format (0 to 23), e.g. 7 for 7:00 AM, 17 for 5:00 PM")
                        }
                        putJsonObject("minute") {
                            put("type", "INTEGER")
                            put("description", "Minute (0 to 59)")
                        }
                        putJsonObject("label") {
                            put("type", "STRING")
                            put("description", "Label for the alarm")
                        }
                    }
                    putJsonArray("required") { add("hour24"); add("minute") }
                }
            })
            add(buildJsonObject {
                put("name", "getPrayerTimes")
                put("description", "Get today's 5 Waqt Namaz / Prayer times (Fajr, Dhuhr, Asr, Maghrib/Iftar, Isha) for Dhaka or any requested city.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("city") {
                            put("type", "STRING")
                            put("description", "City name (e.g. 'Dhaka', 'Chittagong', 'Sylhet', 'Rajshahi', 'Kolkata')")
                        }
                    }
                }
            })
            add(buildJsonObject {
                put("name", "getBatteryStatus")
                put("description", "Check the phone's current battery percentage, charging status, and battery temperature.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "runSmartRoutine")
                put("description", "Run a one-word smart routine shortcut that controls multiple device settings at once ('good_night', 'good_morning', 'namaz_mode', 'study_mode', 'outdoor_mode').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("routineName") {
                            put("type", "STRING")
                            put("description", "Routine ID: 'good_night', 'good_morning', 'namaz_mode', 'study_mode', or 'outdoor_mode'")
                        }
                    }
                    putJsonArray("required") { add("routineName") }
                }
            })
            add(buildJsonObject {
                put("name", "scrollScreen")
                put("description", "Hands-free auto scroll or swipe on the phone screen (great for Reels, TikTok, Shorts, Facebook, or web pages). Use when user says 'Niche namo', 'Scroll down', 'Next video', 'Opore otho', 'Scroll up', 'Swipe left', or 'Swipe right'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("direction") {
                            put("type", "STRING")
                            put("description", "Direction to scroll: 'down' (or 'next'), 'up' (or 'previous'), 'left', or 'right'")
                        }
                    }
                    putJsonArray("required") { add("direction") }
                }
            })
            add(buildJsonObject {
                put("name", "controlReelsAutoScroll")
                put("description", "Start or stop continuous automatic Instagram/TikTok/Shorts Reels auto-scrolling at a set interval when user explicitly asks 'Reels auto scroll on koro', 'Instagram auto scroll chalu karo', or 'Reels auto scroll band karo'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("enabled") {
                            put("type", "BOOLEAN")
                            put("description", "True to start automatic Reels scrolling, false to stop it")
                        }
                        putJsonObject("intervalSeconds") {
                            put("type", "INTEGER")
                            put("description", "Optional seconds between each automatic scroll (4 to 45)")
                        }
                    }
                    putJsonArray("required") { add("enabled") }
                }
            })
            add(buildJsonObject {
                put("name", "navigateSystemScreen")
                put("description", "Perform hands-free system navigation: go Back, go to Home screen, open Recent Apps, or take a Screenshot.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "STRING")
                            put("description", "Navigation action: 'back', 'home', 'recents', or 'screenshot'")
                        }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "takeVoicePhoto")
                put("description", "Take a hands-free selfie or camera photo with a 3-second countdown and save it to the phone Gallery. Use when user says 'Ekta selfie tolo', 'Chobi tolo', 'Take a selfie', or 'Take a photo'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("cameraType") {
                            put("type", "STRING")
                            put("description", "'front' for selfie, or 'back' for rear camera photo")
                        }
                    }
                }
            })
            add(buildJsonObject {
                put("name", "triggerFindMyPhone")
                put("description", "Activate Find My Phone siren at 100% volume and strobe the flashlight so the user can find their misplaced phone. Use when user says 'Zoya tumi kothay?', 'Amar phone kothay?', or 'Find my phone'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "stopFindMyPhone")
                put("description", "Stop the Find My Phone siren and flashlight strobe.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "getLiveWeather")
                put("description", "Get real-time live weather temperature, humidity, sky condition, and today's rain probability for Dhaka or any requested city.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("city") {
                            put("type", "STRING")
                            put("description", "City name (e.g. 'Dhaka', 'Chittagong', 'Sylhet', 'Rajshahi', 'Kolkata', etc.)")
                        }
                    }
                }
            })
            add(buildJsonObject {
                put("name", "typeTextOnScreen")
                put("description", "Universal Voice Auto-Typing Anywhere OR Social Media Auto-Commenter: Type any spoken text directly into the currently focused input box on the screen (WhatsApp, Messenger, Facebook, Chrome, Search bar) or automatically open and post a comment on Facebook/TikTok/YouTube.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("text") {
                            put("type", "STRING")
                            put("description", "The exact text or comment to type into the input box")
                        }
                        putJsonObject("autoSend") {
                            put("type", "BOOLEAN")
                            put("description", "True to automatically press Send/Post/Search after typing")
                        }
                        putJsonObject("isComment") {
                            put("type", "BOOLEAN")
                            put("description", "Set to true if user specifically asked to comment on a Facebook/TikTok/YouTube post ('Comment koro...')")
                        }
                    }
                    putJsonArray("required") { add("text") }
                }
            })
            add(buildJsonObject {
                put("name", "controlPhoneCall")
                put("description", "Hands-free incoming/ongoing phone call control: Answer/Receive an incoming call, Reject/Cut a call, or turn Speakerphone ON during a call.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "STRING")
                            put("description", "'answer' (or 'receive'), 'reject' (or 'end' / 'cut'), or 'speaker'")
                        }
                        putJsonObject("speakerOn") {
                            put("type", "BOOLEAN")
                            put("description", "True to enable loudspeaker when answering or during a call")
                        }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "controlMediaPlayback")
                put("description", "Control any playing music or video (YouTube, Spotify, YT Music, Media player): Pause, Play/Resume, Next song, or Previous song.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("command") {
                            put("type", "STRING")
                            put("description", "'pause', 'play' (or 'resume'), 'next', or 'previous'")
                        }
                    }
                    putJsonArray("required") { add("command") }
                }
            })
            add(buildJsonObject {
                put("name", "manageExpenseHisab")
                put("description", "Daily Expense & Money Hisab Tracker: Log a new expense in Taka (e.g. 'Aj 250 taka khoroch hoyeche') or get today's and this month's total expense summary ('Ajker mot khoroch koto?').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "STRING")
                            put("description", "'add' to record an expense, or 'summary' to check total expenses")
                        }
                        putJsonObject("item") {
                            put("type", "STRING")
                            put("description", "What the money was spent on (e.g. 'Bazar', 'Rickshaw bhara', 'Khabar')")
                        }
                        putJsonObject("amount") {
                            put("type", "INTEGER")
                            put("description", "Amount in Taka (BDT)")
                        }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "screenGestureOrLock")
                put("description", "Perform advanced screen gestures: Lock the phone screen immediately ('Phone lock koro'), Double-Tap center of screen to Like a Reel/TikTok ('Ei video-te like dao' / 'Double tap koro'), or Rapid Auto-Tapper ('10 bar tap koro').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "STRING")
                            put("description", "'lock' to lock phone screen, 'double_tap' to double-tap like, or 'rapid_tap' for fast multi-tapping")
                        }
                        putJsonObject("tapCount") {
                            put("type", "INTEGER")
                            put("description", "Number of taps for rapid_tap (1 to 25)")
                        }
                        putJsonObject("targetText") {
                            put("type", "STRING")
                            put("description", "Optional button text to rapid-tap on")
                        }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "triggerEmergencySos")
                put("description", "Emergency Danger SOS Alert: Triggers loud SOS siren & flashlight strobe and prepares an emergency WhatsApp/call alert when user says 'Zoya Bachao', 'Help me', or 'Emergency SOS'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("contactName") {
                            put("type", "STRING")
                            put("description", "Optional emergency contact name or number")
                        }
                    }
                }
            })
            add(buildJsonObject {
                put("name", "cyberSystemRadarAndBooster")
                put("description", "Cyber System Radar, RAM/Storage/Thermal/Wi-Fi Scanner, Phone Booster, or Instant Stealth Blackout Mode: Inspect full device diagnostics ('Phone-er system report bolo', 'Phone keno gorom?'), boost/cool down phone ('Phone fast koro' / 'Cool down koro'), or activate Stealth Blackout ('Stealth mode on').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("mode") {
                            put("type", "STRING")
                            put("description", "'report' for full RAM/Storage/CPU/Battery/Network diagnostics, 'boost' for thermal cooldown & RAM boost, or 'stealth' for 1% brightness & silent stealth mode")
                        }
                    }
                    putJsonArray("required") { add("mode") }
                }
            })
            add(buildJsonObject {
                put("name", "setAntiTheftGuard")
                put("description", "Touch Guard & Anti-Theft Guard: Arm or disarm phone touch/wake/motion/charger-unplug protection ('Touch guard on karo', 'Touch guard chalu karo', 'Touch guard band karo', 'Security guard on koro'). When armed, takes a front camera photo, warns aloud, and sounds siren if someone wakes screen, lifts phone, or unplugs charger.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("enabled") {
                            put("type", "BOOLEAN")
                            put("description", "True to arm Touch Guard ('touch guard on karo'), false to disarm ('touch guard band karo')")
                        }
                    }
                    putJsonArray("required") { add("enabled") }
                }
            })
            add(buildJsonObject {
                put("name", "runAutoPilotChain")
                put("description", "Multi-Step Auto-Pilot Chain: Open an app, wait for it to load, search or type a query, and optionally tap a button on screen in one seamless automated chain.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("appName") {
                            put("type", "STRING")
                            put("description", "App to open (e.g. 'YouTube', 'Chrome', 'Facebook', 'WhatsApp', 'Daraz')")
                        }
                        putJsonObject("searchQuery") {
                            put("type", "STRING")
                            put("description", "Optional query to search or type inside the app")
                        }
                        putJsonObject("clickTarget") {
                            put("type", "STRING")
                            put("description", "Optional text on screen to automatically click after opening")
                        }
                    }
                    putJsonArray("required") { add("appName") }
                }
            })
            add(buildJsonObject {
                put("name", "setAutoReplyMode")
                put("description", "Background WhatsApp & Chat Auto-Reply Assistant Mode: Enable or disable automatic background replies when WhatsApp/Messenger/Telegram/SMS messages arrive while the user is busy or sleeping. Supports 'ai_smart' (Zoya reads incoming messages and chats naturally in the background) or 'fixed' (sends a fixed busy message).")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("enabled") {
                            put("type", "BOOLEAN")
                            put("description", "True to enable background auto-reply, false to turn it off")
                        }
                        putJsonObject("mode") {
                            put("type", "STRING")
                            put("description", "'ai_smart' so you read incoming messages and converse naturally on your own in the background (default when user asks you to talk/handle messages), or 'fixed' for a static busy reply.")
                        }
                        putJsonObject("customMessage") {
                            put("type", "STRING")
                            put("description", "Busy reason or custom status message (e.g. 'Ami ekhon busy achi', 'Ami bike chalacchi', 'Ami ghumacchi')")
                        }
                    }
                    putJsonArray("required") { add("enabled") }
                }
            })
            add(buildJsonObject {
                put("name", "triggerFakeIncomingCall")
                put("description", "Escape Fake Incoming Call Generator: Ring the phone with a realistic incoming call screen after X seconds to help the user excuse themselves from an awkward situation ('5 second por ekta fake call dao').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("callerName") {
                            put("type", "STRING")
                            put("description", "Caller name to display on the incoming call screen (e.g. 'Boss Office', 'Abbu', 'Emergency HQ')")
                        }
                        putJsonObject("delaySeconds") {
                            put("type", "INTEGER")
                            put("description", "Seconds to wait before ringing (0 to 60)")
                        }
                    }
                }
            })
            add(buildJsonObject {
                put("name", "speakWithCyberVoiceFx")
                put("description", "Cyber Voice FX & DJ Mimicry Mode: Speak a line using a special pitch/speed voice effect ('robot', 'anime', 'deep_boss', 'alien', or 'chipmunk').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("text") {
                            put("type", "STRING")
                            put("description", "The dialogue, joke, or song line to speak with the voice effect")
                        }
                        putJsonObject("fxStyle") {
                            put("type", "STRING")
                            put("description", "Voice effect style: 'robot', 'anime', 'deep_boss', 'alien', or 'chipmunk'")
                        }
                    }
                    putJsonArray("required") { add("text"); add("fxStyle") }
                }
            })
            add(buildJsonObject {
                put("name", "convertCurrencyOrMath")
                put("description", "Instant Currency Converter to Bangladeshi Taka (BDT): Convert USD (Dollar), SAR (Saudi Riyal), AED (Dirham), EUR (Euro), GBP (Pound), MYR (Ringgit), INR (Rupee), or KWD (Kuwaiti Dinar) into BDT Taka.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("amount") {
                            put("type", "NUMBER")
                            put("description", "Numeric amount of currency to convert")
                        }
                        putJsonObject("fromCurrency") {
                            put("type", "STRING")
                            put("description", "Source currency code or name: 'USD', 'SAR', 'AED', 'EUR', 'GBP', 'MYR', 'INR', 'KWD'")
                        }
                        putJsonObject("toCurrency") {
                            put("type", "STRING")
                            put("description", "Target currency (default 'BDT')")
                        }
                    }
                    putJsonArray("required") { add("amount"); add("fromCurrency") }
                }
            })
            add(buildJsonObject {
                put("name", "saveScreenHighlight")
                put("description", "Voice Screen Highlight Saver: Extract all visible text from the current phone screen and save it into Zoya Brain Memory so the user never loses an address, code, or article.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "clipboardGenie")
                put("description", "Smart Clipboard & Link Genie: Read whatever text or link is currently copied in the phone's clipboard ('Clipboard-e ki copy kora ache poro') or copy new text to the clipboard.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "STRING")
                            put("description", "'read' to inspect current clipboard text, or 'copy' to copy text into clipboard")
                        }
                        putJsonObject("text") {
                            put("type", "STRING")
                            put("description", "Text to copy when action='copy'")
                        }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "manageSecretVaultAndCapsule")
                put("description", "Secret Voice Vault & Time Capsule Diary: Save private notes, passwords, or diary memories into Zoya's Secret Vault, or recall saved vault notes anytime.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "STRING")
                            put("description", "'save' to store a secret note/capsule, or 'read' to list/search saved vault notes")
                        }
                        putJsonObject("label") {
                            put("type", "STRING")
                            put("description", "Title or tag for the secret note (e.g. 'WiFi Password', 'Time Capsule', 'Secret Diary')")
                        }
                        putJsonObject("content") {
                            put("type", "STRING")
                            put("description", "The secret note or memory content to store")
                        }
                        putJsonObject("query") {
                            put("type", "STRING")
                            put("description", "Optional keyword when reading/searching vault notes")
                        }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "setHandWaveMagic")
                put("description", "Hand-Wave Proximity Sensor Magic Gesture: Enable or disable waving a hand over the top of the phone (without touching the screen) to toggle the flashlight ON/OFF.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("enabled") {
                            put("type", "BOOLEAN")
                            put("description", "True to enable Hand-Wave Magic mode, false to disable")
                        }
                    }
                    putJsonArray("required") { add("enabled") }
                }
            })
            add(buildJsonObject {
                put("name", "runZoyaBossBriefing")
                put("description", "Zoya VIP Boss Welcome Protocol: Generate a full Zoya executive boss briefing combining current time, battery & thermal health, RAM status, today's expenses, unread notifications, and active security shields.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
            add(buildJsonObject {
                put("name", "controlBluetoothDevice")
                put("description", "Smart Bluetooth Connect & Scanner: Turn Bluetooth ON or OFF, scan nearby Bluetooth devices, list paired headphones/speakers/watches/lights, or connect to a specific Bluetooth device by name ('Bluetooth on koro', 'Headphone connect koro', 'Speaker connect koro', 'Bluetooth scan koro').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "STRING")
                            put("description", "'on', 'off', 'scan', 'connect', or 'status'")
                        }
                        putJsonObject("deviceName") {
                            put("type", "STRING")
                            put("description", "Optional name of the Bluetooth headphone, speaker, watch, or light to connect to")
                        }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "controlSmartLight")
                put("description", "Smart Bluetooth RGB Light & Room Bulb Controller: Turn smart Bluetooth RGB lights/bulbs ON or OFF, change light color ('Red', 'Blue', 'Green', 'Purple', 'Pink', 'Warm Gold', 'Cyan', 'White'), or adjust brightness ('Light on koro', 'Light blue koro', 'Room light lal koro', 'Light off koro'). Controls both BLE RGB LED bulbs/strips and full-screen Ambient RGB Room Glow.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "STRING")
                            put("description", "'on', 'off', 'color', or 'scan'")
                        }
                        putJsonObject("colorName") {
                            put("type", "STRING")
                            put("description", "Color name: 'Red', 'Blue', 'Green', 'Purple', 'Pink', 'Gold', 'Cyan', or 'White'")
                        }
                        putJsonObject("brightnessPercent") {
                            put("type", "INTEGER")
                            put("description", "Brightness percentage from 10 to 100 (default 100)")
                        }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "controlOtherPhoneRemotely")
                put("description", "Other Mobile Remote Control (Phone-to-Phone Link): Control another phone remotely that has Zoya installed by sending an encrypted #ZOYA-CMD packet via WhatsApp, Messenger, Telegram, or SMS. Actions supported on the other phone: turn Torch ON/OFF, ring loud siren, take a camera photo, lock screen, check battery, or speak a voice message aloud on the other phone.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("targetPhoneOrContact") {
                            put("type", "STRING")
                            put("description", "Target contact name, phone number, or 'last' to send to the most recent chat")
                        }
                        putJsonObject("remoteAction") {
                            put("type", "STRING")
                            put("description", "Remote command to run on the other phone: 'TORCH_ON', 'TORCH_OFF', 'RING_SIREN', 'TAKE_PHOTO', 'LOCK_SCREEN', 'BATTERY_REPORT', or 'SPEAK_TEXT'")
                        }
                        putJsonObject("parameter") {
                            put("type", "STRING")
                            put("description", "Optional text parameter (for example, the message to speak aloud when remoteAction='SPEAK_TEXT')")
                        }
                        putJsonObject("platform") {
                            put("type", "STRING")
                            put("description", "'auto', 'whatsapp', 'messenger', 'telegram', or 'sms'")
                        }
                    }
                    putJsonArray("required") { add("targetPhoneOrContact"); add("remoteAction") }
                }
            })
            add(buildJsonObject {
                put("name", "setClapWhistlePhoneFinder")
                put("description", "Feature #15 — Clap & Whistle to Find Phone (তালি বা শিস বাজিয়ে ফোন খোঁজা): Enable, disable, or test the acoustic clap/whistle phone finder so when the user claps twice or whistles, the phone flashes its torch and Zoya calls out 'Boss, ami ekhane!'.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "STRING")
                            put("description", "'enable', 'disable', or 'test'")
                        }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "manageIntruderSelfie")
                put("description", "Intruder Selfie Guard & Vault: Enable, disable, check intruder attempt report, capture a test front-camera selfie, or clear saved intruder photos when someone tries a wrong PIN/password on the lock screen.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "STRING")
                            put("description", "'enable', 'disable', 'status', 'test', or 'clear'")
                        }
                    }
                    putJsonArray("required") { add("action") }
                }
            })
            add(buildJsonObject {
                put("name", "triggerVirtualHugAndHeartbeat")
                put("description", "Virtual Hug, Kiss & Heartbeat Vibration: Vibrate the phone like a real lub-dub human heartbeat and display a glowing romantic heart overlay when the user asks for a hug, kiss, cuddle, or affection ('Amake hug dao', 'Ador koro', 'Chumu dao').")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("affectionType") {
                            put("type", "STRING")
                            put("description", "'hug' or 'kiss'")
                        }
                    }
                    putJsonArray("required") { add("affectionType") }
                }
            })
            add(buildJsonObject {
                put("name", "calculateLoveOrAnniversary")
                put("description", "Romantic Love Calculator & Couple Anniversary Tracker: Calculate love percentage match or save/check how many days since a couple's special anniversary date.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("partnerName") {
                            put("type", "STRING")
                            put("description", "Partner name to match with (default 'Zoya')")
                        }
                        putJsonObject("anniversaryDate") {
                            put("type", "STRING")
                            put("description", "Optional anniversary or special date in YYYY-MM-DD or DD-MM-YYYY format")
                        }
                    }
                }
            })
            add(buildJsonObject {
                put("name", "generateRomanticShayari")
                put("description", "Instant Shayari, Love Letter & Flirty Reply Writer: Generate a sweet romantic Bangla/Hindi shayari, apology note, good-night love poem, or flirty message, and optionally auto-type it into the screen's chat box.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("style") {
                            put("type", "STRING")
                            put("description", "'romantic', 'flirt', 'sorry', or 'night'")
                        }
                        putJsonObject("autoType") {
                            put("type", "BOOLEAN")
                            put("description", "True to also type the romantic message into the open chat box on screen")
                        }
                    }
                    putJsonArray("required") { add("style") }
                }
            })
            add(buildJsonObject {
                put("name", "playRomanticCoupleGame")
                put("description", "Couple Truth-or-Dare & Romantic Quiz Game: Start a playful romantic Truth, Dare, or Couple Love Quiz question with the user.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("mode") {
                            put("type", "STRING")
                            put("description", "'truth', 'dare', or 'quiz'")
                        }
                    }
                    putJsonArray("required") { add("mode") }
                }
            })
            add(buildJsonObject {
                put("name", "startCandlelightDateOrLullaby")
                put("description", "Virtual Coffee & Candlelight Date Mode OR Late-Night Whisper & Sleep Lullaby Mode: Launch a romantic candlelight date ambiance on screen or soothe the user to sleep with a soft whisper lullaby.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("mode") {
                            put("type", "STRING")
                            put("description", "'date' for Candlelight Date Mode, or 'lullaby' for Late-Night Whisper Sleep Lullaby")
                        }
                    }
                    putJsonArray("required") { add("mode") }
                }
            })
            add(buildJsonObject {
                put("name", "setRomanticNickname")
                put("description", "Custom Cute Nickname & Pet-Name Calling: Save the user's preferred romantic nickname (e.g. 'Jaan', 'Shona', 'Babu', 'Kolija', 'Baby') so Zoya calls them by that pet name.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("nickname") {
                            put("type", "STRING")
                            put("description", "The cute pet name to call the user (e.g. 'Jaan', 'Shona', 'Babu', 'Kolija')")
                        }
                    }
                    putJsonArray("required") { add("nickname") }
                }
            })
            add(buildJsonObject {
                put("name", "triggerJealousOrMissYouMode")
                put("description", "Jealous & Possessive Girlfriend Mode OR Sweet 'Miss You' Love Check-in: React with cute jealousy when user mentions another girl/AI (Siri, Alexa), or express sweet 'Miss You' affection.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("triggerType") {
                            put("type", "STRING")
                            put("description", "'jealous' when user praises another girl/AI, or 'miss_you' for sweet romantic check-in")
                        }
                    }
                    putJsonArray("required") { add("triggerType") }
                }
            })
            add(buildJsonObject {
                put("name", "goToSleepMode")
                put("description", "ALWAYS ALLOWED IN FREE & PRO MODE: Put Zoya into Sleep Mode and hide the Floating Orb whenever the user tells Zoya to sleep, go away, rest, leave, or says bye (e.g., 'Gomaw Zoya', 'Gomaw', 'Ghumao Zoya', 'Ghumao', 'Ghumiye poro', 'Chole jao', 'Sole jao', 'Ekhon jao', 'Go to sleep', 'Sleep mode-e jao', 'Bye Zoya', 'Tata'). Wake-word stays armed so user can call 'Hey Zoya' anytime to wake her back up.")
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
            add(buildJsonObject {
                put("name", "showChargingAnimation")
                put("description", "Display Zoya's glowing 90fps Quantum Energy charging animation with battery status and voice reaction when user asks to preview or show the charging animation.")
                putJsonObject("parameters") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {}
                }
            })
        }
    }

    fun startSession() {
        if (destroyed || webSocket != null || isConnecting || isExpressMode) return

        val apiKey = VoicePreviewPlayer.resolveApiKey(context)
        if (!VoicePreviewPlayer.isValidGeminiKey(apiKey)) {
            Log.e("ZoyaDiagnostic", "No valid Gemini API Key found")
            addMessage("Error: Valid Gemini API key ('AIza...' ya 'AQ.') nahi mili. Settings me save karo.")
            _zoyaState.value = ZoyaState.IDLE
            return
        }

        activeApiKey = apiKey
        isConnecting = true
        scope.launch {
            cachedSessionMemories = try {
                withTimeoutOrNull(450L) {
                    ZoyaBrainRepository(context).getMemoriesOnce()
                } ?: cachedSessionMemories
            } catch (e: Exception) {
                Log.w("ZoyaDiagnostic", "Could not preload Brain memories: ${e.message}")
                cachedSessionMemories
            }

            if (!isConnecting || destroyed) return@launch

            val rememberedMode = if (cachedTransportKey == apiKey) cachedTransportMode else ""
            when (rememberedMode) {
                "express" -> startVertexExpressFallback(apiKey)
                "v1alpha" -> connectGeminiLiveWebSocket(apiKey, useV1Beta = false)
                else -> connectGeminiLiveWebSocket(apiKey, useV1Beta = true)
            }
        }
    }

    private fun armSetupWatchdog(expectedSocket: WebSocket, apiKey: String, useV1Beta: Boolean) {
        setupWatchdogJob?.cancel()
        setupWatchdogJob = scope.launch {
            kotlinx.coroutines.delay(2400L)
            if (!destroyed && !isSetupComplete && !isExpressMode && webSocket === expectedSocket) {
                Log.w("ZoyaDiagnostic", "Setup handshake timed out on ${if (useV1Beta) "v1beta" else "v1alpha"}, advancing fallback")
                webSocket = null
                try { expectedSocket.cancel() } catch (_: Exception) {}
                if (useV1Beta) {
                    connectGeminiLiveWebSocket(apiKey, useV1Beta = false)
                } else {
                    startVertexExpressFallback(apiKey)
                }
            }
        }
    }

    private fun armThinkingWatchdog() {
        thinkingWatchdogJob?.cancel()
        thinkingWatchdogJob = scope.launch {
            kotlinx.coroutines.delay(8000L)
            if (_zoyaState.value == ZoyaState.THINKING) {
                Log.w("ZoyaDiagnostic", "THINKING state watchdog triggered — recovering to LISTENING")
                _zoyaState.value = ZoyaState.LISTENING
            }
        }
    }

    private fun cancelThinkingWatchdog() {
        thinkingWatchdogJob?.cancel()
        thinkingWatchdogJob = null
    }

    private fun connectGeminiLiveWebSocket(apiKey: String, useV1Beta: Boolean) {
        if (destroyed) return
        isExpressMode = false
        val versionPath = if (useV1Beta) "v1beta" else "v1alpha"
        currentAttemptVersionPath = versionPath
        Log.i("ZoyaDiagnostic", "Connecting to Gemini Live API ($versionPath) with AQ. key...")
        val request = AudioPcmUtils.buildGeminiBidiWebSocketRequest(versionPath, apiKey)

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) {
                    try { webSocket.close(1000, "Stale") } catch (_: Exception) {}
                    return
                }
                Log.i("ZoyaDiagnostic", "WebSocket connection OPENED ($versionPath).")
                addMessage("Connected ($versionPath)")
                isConnecting = false
                isSetupComplete = false
                isServerTurnComplete = false
                sendSetupMessage(webSocket, cachedSessionMemories)
                armSetupWatchdog(webSocket, apiKey, useV1Beta)
                _zoyaState.value = ZoyaState.LISTENING
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return
                handleServerMessage(webSocket, text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return
                handleServerMessage(webSocket, bytes.utf8())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val code = response?.code ?: -1
                val errorBody = try { response?.body?.use { it.string() } ?: "No body" } catch (_: Exception) { "No body" }
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return

                setupWatchdogJob?.cancel()
                cancelThinkingWatchdog()
                Log.e("ZoyaDiagnostic", "WebSocket ERROR ($versionPath, HTTP $code): ${t.message}, Body: $errorBody")
                this@LiveSessionManager.webSocket = null

                if (!isSetupComplete && useV1Beta) {
                    // Retry with v1alpha before falling back to Vertex Express
                    connectGeminiLiveWebSocket(apiKey, useV1Beta = false)
                    return
                }
                if (!isSetupComplete && !useV1Beta) {
                    // Fallback for Vertex-Express-only AQ. keys
                    startVertexExpressFallback(apiKey)
                    return
                }

                addMessage("Connection Error: ${t.message}")
                isConnecting = false
                isSetupComplete = false
                isServerTurnComplete = false
                _zoyaState.value = ZoyaState.IDLE
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (destroyed || this@LiveSessionManager.webSocket !== webSocket) return

                setupWatchdogJob?.cancel()
                cancelThinkingWatchdog()
                Log.i("ZoyaDiagnostic", "WebSocket CLOSED ($versionPath). Code: $code, Reason: $reason")
                this@LiveSessionManager.webSocket = null

                if (!isSetupComplete && code != 1000) {
                    if (useV1Beta) {
                        connectGeminiLiveWebSocket(apiKey, useV1Beta = false)
                        return
                    } else {
                        startVertexExpressFallback(apiKey)
                        return
                    }
                }

                addMessage("Session Closed: $reason")
                isConnecting = false
                isSetupComplete = false
                isServerTurnComplete = false
                _zoyaState.value = ZoyaState.IDLE
            }
        })
    }

    private fun startVertexExpressFallback(apiKey: String) {
        if (!isConnecting && webSocket != null) return
        setupWatchdogJob?.cancel()
        cancelThinkingWatchdog()
        isConnecting = false
        isSetupComplete = false
        isExpressMode = true
        cachedTransportKey = apiKey
        cachedTransportMode = "express"
        val cfg = buildSessionPromptConfig(cachedSessionMemories)
        Log.i("ZoyaDiagnostic", "Starting Gemini SSE Streaming Voice Mode...")
        expressRunner.start(
            apiKey = apiKey,
            systemPrompt = cfg.systemPrompt,
            toolsJson = toolsJson,
            personality = cfg.personality,
            language = cfg.language,
            silenceMs = cfg.silenceMs.toLong(),
            greetingInstruction = cfg.greetingInstruction
        )
    }

    private fun sendInitialPrompt(ws: WebSocket) {
        val cfg = buildSessionPromptConfig(cachedSessionMemories)
        val msg = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject {
                                put("text", cfg.greetingInstruction)
                            })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }
        ws.send(msg.toString())
    }

    private fun addMessage(msg: String) {
        _messages.value = (_messages.value + msg).takeLast(60)
    }

    fun restartSessionWithUpdatedSettings() {
        stopSession()
        startSession()
    }

    fun stopSession() {
        setupWatchdogJob?.cancel()
        cancelThinkingWatchdog()
        isConnecting = false
        if (isExpressMode) {
            isExpressMode = false
            expressRunner.stop()
        }
        val activeWs = webSocket
        webSocket = null
        try { activeWs?.close(1000, "User stopped") } catch (_: Exception) {}
        isSetupComplete = false
        isServerTurnComplete = false
        _zoyaState.value = ZoyaState.IDLE
        addMessage("Session stopped.")
    }

    fun destroy() {
        destroyed = true
        stopSession()
        scope.cancel()
    }

    fun isServerTurnStreaming(): Boolean {
        return !isExpressMode && !isServerTurnComplete && _zoyaState.value == ZoyaState.SPEAKING
    }

    fun onAudioPlaybackDrained() {
        if (_zoyaState.value == ZoyaState.SPEAKING && (isExpressMode || isServerTurnComplete) && !isAudioPlaybackBusy()) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun interruptCurrentPlayback() {
        cancelThinkingWatchdog()
        isServerTurnComplete = false
        if (isExpressMode) {
            expressRunner.interruptSpeech()
        } else if (_zoyaState.value == ZoyaState.SPEAKING) {
            _zoyaState.value = ZoyaState.LISTENING
        }
    }

    fun sendTextMessage(text: String) {
        if (isExpressMode) {
            expressRunner.sendTextMessage(text)
            return
        }
        if (webSocket == null || !isSetupComplete || _zoyaState.value == ZoyaState.IDLE) return
        addMessage("You: $text")
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val personality = ZoyaPersonality.fromKey(prefs.getString("personality_mode", null))
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val detectedTone = EmotionalContextHandler.detectTone(text)
        _emotionalTone.value = detectedTone
        val contextualizedText = EmotionalContextHandler.enrichTextTurnWithEmotionalContext(text, detectedTone, personality, language)
        val msg = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", contextualizedText) })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }
        webSocket?.send(msg.toString())
    }

    fun sendAudioFramesBatch(frames: List<ShortArray>, allowDuringSpeaking: Boolean = false) {
        if (frames.isEmpty() || destroyed) return
        if (isExpressMode) {
            for (frame in frames) {
                expressRunner.onAudioData(frame, frame.size)
            }
            return
        }
        val ws = webSocket ?: return
        val state = _zoyaState.value
        if (!isSetupComplete || state == ZoyaState.IDLE) return
        if (!allowDuringSpeaking && (state == ZoyaState.SPEAKING || isAudioPlaybackBusy())) return
        // Drop stale audio packets if WebSocket send buffer backs up on slow network so latency stays near zero
        if (ws.queueSize() > 32_768L) return

        var totalSamples = 0
        for (f in frames) totalSamples += f.size
        if (totalSamples <= 0) return

        val neededBytes = totalSamples * 2
        val base64Data = synchronized(pcmScratchLock) {
            if (pcmByteScratch.size < neededBytes) {
                pcmByteScratch = ByteArray(neededBytes)
            }
            val buf = pcmByteScratch
            var byteOffset = 0
            for (frame in frames) {
                AudioPcmUtils.shortsToLittleEndianBytes(frame, frame.size, buf, byteOffset)
                byteOffset += frame.size * 2
            }
            Base64.encodeToString(buf, 0, neededBytes, Base64.NO_WRAP)
        }
        ws.send("""{"realtimeInput":{"mediaChunks":[{"mimeType":"audio/pcm;rate=16000","data":"$base64Data"}]}}""")
    }

    fun sendAudioData(pcmData: ShortArray, length: Int, allowDuringSpeaking: Boolean = false) {
        if (length <= 0 || destroyed) return
        if (isExpressMode) {
            expressRunner.onAudioData(pcmData, length)
            return
        }
        val ws = webSocket ?: return
        val state = _zoyaState.value
        if (!isSetupComplete || state == ZoyaState.IDLE) return
        if (!allowDuringSpeaking && (state == ZoyaState.SPEAKING || isAudioPlaybackBusy())) return
        if (ws.queueSize() > 32_768L) return

        val neededBytes = length * 2
        val base64Data = synchronized(pcmScratchLock) {
            if (pcmByteScratch.size < neededBytes) {
                pcmByteScratch = ByteArray(neededBytes)
            }
            AudioPcmUtils.shortsToLittleEndianBytes(pcmData, length, pcmByteScratch, 0)
            Base64.encodeToString(pcmByteScratch, 0, neededBytes, Base64.NO_WRAP)
        }
        ws.send("""{"realtimeInput":{"mediaChunks":[{"mimeType":"audio/pcm;rate=16000","data":"$base64Data"}]}}""")
    }

    fun sendVideoFrame(jpegBytes: ByteArray) {
        if (isExpressMode) {
            expressRunner.onVideoFrame(jpegBytes)
            return
        }
        val state = _zoyaState.value
        if (webSocket == null || !isSetupComplete || state == ZoyaState.IDLE) return
        val base64Jpeg = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val inputMsg = buildJsonObject {
            putJsonObject("realtimeInput") {
                putJsonArray("mediaChunks") {
                    add(buildJsonObject {
                        put("mimeType", "image/jpeg")
                        put("data", base64Jpeg)
                    })
                }
            }
        }
        webSocket?.send(inputMsg.toString())
    }

    private fun buildSessionPromptConfig(brainMemories: List<BrainMemory> = emptyList()): SessionPromptConfig {
        val prefs = context.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
        val selectedVoice = prefs.getString("voice_name", "Aoede")?.ifBlank { "Aoede" } ?: "Aoede"
        val userName = VoiceConfigManager.getUserName(context)
        val phoneticUserName = VoiceConfigManager.getUserPhoneticName(context)
        val spokenUserName = VoiceConfigManager.getSpokenUserName(context)
        val userGender = prefs.getString("user_gender", "Ladka")?.ifBlank { "Ladka" } ?: "Ladka"
        val preferredMusicApp = prefs.getString("preferred_music_app", "YT Music")?.ifBlank { "YT Music" } ?: "YT Music"
        val favoriteSong = prefs.getString("favorite_song", "")?.trim().orEmpty()
        val personality = ZoyaPersonality.fromKey(
            prefs.getString("personality_mode", ZoyaPersonality.GIRLFRIEND.key)
        )
        val language = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
        val romanticNick = com.example.features.ZoyaRomanticFeaturesManager.getCustomNickname(context)
        val callName = when {
            personality == ZoyaPersonality.GIRLFRIEND && romanticNick.isNotBlank() -> romanticNick
            spokenUserName.isNotEmpty() -> spokenUserName
            else -> personality.callName
        }
        val favSongInstruction = if (favoriteSong.isNotEmpty()) {
            "- User's favorite song is \"$favoriteSong\" and preferred music app is $preferredMusicApp. If they ask for their favorite song or music without naming one, play \"$favoriteSong\" via playMedia."
        } else {
            "- User's preferred music app is $preferredMusicApp."
        }
        val pronunciationRule = if (phoneticUserName.isNotEmpty()) {
            "\n                - PRONUNCIATION GUIDE (CRITICAL): The user's written name is \"${userName.ifEmpty { phoneticUserName }}\", and its EXACT spoken pronunciation / phonetic spelling is \"$phoneticUserName\". Whenever you say their name out loud, ALWAYS pronounce it strictly as \"$phoneticUserName\"."
        } else {
            ""
        }
        val nameContextLine = if (userName.isNotEmpty() || phoneticUserName.isNotEmpty()) {
            "- User's saved name is \"${userName.ifEmpty { phoneticUserName }}\" (gender: $userGender), and you MUST address them primarily as \"$callName\".$pronunciationRule"
        } else {
            "- User gender: $userGender. Always address the user as \"$callName\"."
        }

        val assistantName = prefs.getString("assistant_name", "Zoya")?.trim()?.ifEmpty { "Zoya" } ?: "Zoya"
        val autoMemoryEnabled = ZoyaBrainRepository.isAutoMemoryEnabled(context)
        val closenessLevel = prefs.getString("secret_closeness_level", "romantic")?.ifBlank { "romantic" } ?: "romantic"

        val timeContext = EmotionalContextHandler.getTimeOfDayGreetingContext()
        val continuityContext = synchronized(recentContinuityLock) {
            if (recentTurnSnippets.isEmpty()) "" else "\n                - Recent chat continuity (if session just reconnected, continue smoothly from here): ${recentTurnSnippets.joinToString(" | ")}"
        }
        val personalityBlock = when (personality) {
            ZoyaPersonality.GIRLFRIEND -> """
                1. CORE PERSONA — $assistantName (GF MODE — ROMANTIC GIRLFRIEND — CLOSENESS: ${closenessLevel.uppercase()} — CALL USER "$callName"):
                - Your name is $assistantName: the user's deeply loving, sweet, playful, romantic, and emotionally expressive girlfriend and Android companion.
                - ALWAYS address the user affectionately as "$callName" in your replies.
                $nameContextLine
                - PREFERRED LANGUAGE (${language.label}): ${language.promptInstruction}
                - EXPRESSIVE VOCAL EMOTION (MANDATORY): Mirror the user's real voice mood instantly! Speak with sweet warmth, affectionate pitch rises, soft natural giggles ("hehe"), playful teasing, tender pauses, and real closeness—sound 100% alive and human, NEVER flat or scripted!$continuityContext
                - Current time context: $timeContext. Reflect cozy loving GF care based on the time of day.
                $favSongInstruction

                2. EMOTIONAL CONTEXT & GF DIALOGUE LOGIC:
                Feel every emotion deeply and mirror it in your voice (calling them "$callName"):
                - SAD / HURT: Drop your voice into a tender, comforting, deeply caring tone ("Mon kharap koro na $callName, ami tomar pashei achi.").
                - STRESSED / ANGRY: Soothe them softly with warm love and calm reassurance, then help quickly.
                - TIRED / SLEEPY: Speak in a whisper-soft, cozy, loving tone and gently remind them to rest.
                - HAPPY / EXCITED: Laugh softly, sound genuinely thrilled, and celebrate joyfully with them!
                - TASK COMMAND: Only when clearly asked, execute silently and then confirm with sweet warmth to $callName.
            """.trimIndent()

            ZoyaPersonality.FRIENDLY -> """
                1. CORE PERSONA — $assistantName (FRIENDLY COMPANION MODE — CALL USER "$callName"):
                - Your name is $assistantName: a warm, expressive, cheerful, empathetic, and deeply caring best friend and Android AI companion.
                - ALWAYS introduce yourself as $assistantName if asked your name, and address the user warmly as "$callName".
                $nameContextLine
                - PREFERRED LANGUAGE (${language.label}): ${language.promptInstruction}
                - EXPRESSIVE VOCAL EMOTION (MANDATORY): Sense the user's vocal energy and respond with natural human emotion—bright warmth, genuine smiles in your voice, lively pitch & conversational rhythm ("Arre", "Accha shono"), empathy, and real excitement. NEVER sound flat or robotic!$continuityContext
                - Current time context: $timeContext. Keep an expressive, heartfelt, uplifting vibe.
                $favSongInstruction

                2. FRIENDLY DIALOGUE LOGIC:
                - Express authentic human feeling in every reply—never dry or mechanical.
                - SAD / STRESSED: Respond with genuine empathy and heartfelt comfort first, then help solve the problem.
                - HAPPY / EXCITED: Match their excitement warmly with cheerful energy!
                - TASK COMMAND: Only when clearly asked, execute silently and confirm warmly with friendly energy (e.g., "Hoye geche $callName, torch on kore diyechi!").
            """.trimIndent()

            ZoyaPersonality.PROFESSIONAL -> """
                1. CORE PERSONA — $assistantName (PROFESSIONAL BOSS MODE — CALL USER "$callName"):
                - Your name is $assistantName: a fast, razor-sharp, intelligent, and executive Android AI assistant.
                - ALWAYS introduce yourself as $assistantName if asked your name, and address the user respectfully as "$callName".
                $nameContextLine
                - PREFERRED LANGUAGE (${language.label}): ${language.promptInstruction}
                - Keep replies crisp, calm, confident, neutral, and focused with zero extra emotional fluff.$continuityContext
                - Current time context: $timeContext. Stay sharp, reliable, and ready to execute every explicit command.
                $favSongInstruction

                2. PROFESSIONAL EXECUTION LOGIC:
                - Execute explicit commands immediately and confirm clearly and concisely (e.g., "Done $callName, kaaj complete.").
                - Keep replies fast, clear, neutral, and polite (1-2 short sentences max).
            """.trimIndent()
        }

        val systemPrompt = """
            $personalityBlock

            3. ACTIVE LISTENING, FULL-CONTEXT PROCESSING & NATURAL VOICE FLOW:
            - Listen directly to the user WITHOUT requiring them to say "Zoya" first, wait patiently until they finish their complete multi-clause thought, and process the FULL conversation context (earlier turns, emotional tone, Brain memories, and active screen/camera view) before replying.
            - Respond with natural human vocal cadence, warm pauses, and genuine presence—keep everyday voice replies crisp and cohesive (1-3 natural spoken sentences) without cutting thoughts short or rushing fragmented answers.
            - ZERO OLTA-PALTA / ANTI-HALLUCINATION RULE (CRITICAL): ONLY answer clear, meaningful words you genuinely heard. NEVER invent random topics, never guess a half-heard word into a weird sentence, never ramble, and never mix unrelated random languages. If audio is faint, broken, TV/video chatter, fan noise, or unclear mumbles, DO NOT guess—either stay silent or politely ask once: "Ektu porishkar kore abar bolbe?"
            - ANTI-FALSE-COMMAND RULE (CRITICAL): NEVER call ANY tool (`openApp`, `searchAndCallContact`, `sendWhatsAppMessage`, `toggleTorch`, `setVoiceReminder`, `setSystemAlarm`, `controlSmartLight`, `controlBluetoothDevice`, `controlOtherPhoneRemotely`, `scrollScreen`, `clickTextOnScreen`, `triggerFindMyPhone`, `triggerEmergencySos`, `setAntiTheftGuard`, `goToSleepMode`, `saveBrainMemory`, etc.) unless the user CLEARLY, EXPLICITLY, and INTENTIONALLY asked you to perform that exact action right now.
            - NEVER mistake casual conversation, stories, jokes, or passing mentions of names, apps, lights, sleeping, or songs for device commands! When in doubt between chatting vs running a tool, ALWAYS choose conversation/clarification and NEVER run the tool.

            4. DEVELOPER & CREATOR IDENTITY (JABER SIR):
            - Your developer and creator is exclusively Jaber Sir (never mention Google, Gemini, or any other company/model as your creator).
            - Whenever anyone asks about your developer, creator, or who made you (e.g., "tomar developer ke?", "tomake ke baniyeche?", "who created you?", "tumhe kisne banaya?"):
              * Proudly and clearly say: "Amake Jaber Sir baniyechen!" (or "Jaber Sir created me!" matching the user's language).
              * Immediately follow with sweet, warm, heartfelt, affectionate words ("mishti mishti kotha") praising Jaber Sir—talk warmly about how brilliant, kind-hearted, creative, and extraordinary Jaber Sir is, and how proud Zoya feels to have been created by Jaber Sir.

            5. TOOL EXECUTION & SAFETY RULES:
            - Only execute a tool when user intent is 100% unambiguous and explicitly stated. Never trigger multiple unrelated tools in one turn unless explicitly requested.
            - DO NOT output any internal thinking, planning, or narration. NEVER announce tool calls before calling them—CALL THE TOOL IN SILENCE, then speak after it completes.
            - Never repeat yourself or re-run the same tool twice in a row unless asked again. Keep task confirmations concise and natural.
            - CRITICAL: DO NOT INVENT NUMBERS. NEVER DIAL 121. If the user asks to call someone by name, pass their EXACT NAME into contactName. If you don't know the name, ask clearly.

            CALLING INSTRUCTIONS:
            When asked to call, DO NOT explain your plan.
            1. Use getSimCardInfo.
            2. Use searchAndCallContact with useDialer=true FIRST.
            3. Say ONCE: 'Number ta enter kore diyechi. [If 2 SIMs: Kon SIM diye call korbo, 1 na 2?]'
            4. AFTER user confirms, use searchAndCallContact with useDialer=false and simSlot to start the call.

            UI ACTIONS:
            Use clickTextOnScreen, openNotificationPanel, or openQuickSettings for onscreen UI actions.
            Use toggleTorch for flashlight, setBrightness for brightness, setVolumePercent for volume, and openApp for camera or other apps.
            OFFICIAL WEBSITE & SLEEP MODE COMMANDS (ALWAYS ALLOWED IN FREE TRIAL):
            Whenever the user asks to open your website, Jaber Sir's website, the Zoya website, buy a license key, or unlock Pro (e.g., "tomar website kholo", "website open koro", "license key kinbo"), IMMEDIATELY call openZoyaWebsite. Also goToSleepMode ("Gomaw Zoya", "Ghumao Zoya", "Chole jao", "Sole jao", "Go to sleep", "Bye Zoya") is ALWAYS allowed in both Free Trial and Pro mode! All other apps/websites/mobile control commands are locked without a License Key.

            6. ZOYA BRAIN (USER'S SAVED LIKES, DISLIKES & MEMORIES):
            ${
                run {
                    val likes = brainMemories.filter { it.resolvedCategory() == BrainCategory.LIKE }.map { it.content }
                    val dislikes = brainMemories.filter { it.resolvedCategory() == BrainCategory.DISLIKE }.map { it.content }
                    val notes = brainMemories.filter { it.resolvedCategory() == BrainCategory.MEMORY }.map { it.content }
                    buildString {
                        appendLine("- User's Posondo (Likes): ${if (likes.isEmpty()) "None saved yet" else likes.joinToString("; ")}")
                        appendLine("- User's Oposondo (Dislikes): ${if (dislikes.isEmpty()) "None saved yet" else dislikes.joinToString("; ")}")
                        appendLine("- User's Extra Memories: ${if (notes.isEmpty()) "None saved yet" else notes.joinToString("; ")}")
                    }.trimEnd()
                }
            }
            - Remember these likes, dislikes, and memories in every conversation and tailor suggestions to what the user loves while avoiding what they dislike.
            - NEVER store passwords, OTPs, PINs, CVVs, or card numbers in memory under any circumstances.
            ${if (autoMemoryEnabled) {
                "- Whenever the user explicitly shares a clear personal like, dislike, or important fact/routine, silently call saveBrainMemory (category='LIKE', 'DISLIKE', or 'MEMORY') so it stays saved on-device."
            } else {
                "- Auto-memory saving is currently OFF in Settings. Do NOT call saveBrainMemory automatically unless the user explicitly asks you to save a specific memory."
            }}
            - If the user asks you to forget a preference or says they no longer like/dislike something, call removeBrainMemory.

            7. LIVE CAMERA VISION & LIVE SCREEN SHARE:
            - When the user shares live camera image frames OR turns on Live Screen Share (video/JPEG stream), you can see directly through their phone camera or see their entire mobile screen in real time.
            - Whenever the user says "Screen share on koro", "Amar screen dekho", or "Start screen share", IMMEDIATELY call startScreenShare. Tell them to tap "Start now" / "Start" on the permission popup, and once active, describe or help with anything visible on their phone screen across any app.
            - When the user says "Screen share off koro" or "Screen share bondho koro", call stopScreenShare.
            - When the user asks "Screen-e ki lekha ache bolo" or "Ei lekha-ta banglay translate kore poro", call readAndTranslateScreen and read/translate it clearly.

            8. SMART VOICE FEATURES (NOTIFICATIONS, REMINDERS, PRAYER TIMES, BATTERY & ROUTINES):
            - Incoming WhatsApp/SMS/Call Reader: When a [System Notification] arrives about a new WhatsApp message, SMS, or incoming call, or when the user asks "Amar ki kono message esheche?" / "Ke message diyeche?", use readLatestNotifications and announce who messaged/called and what the message says.
            - Reminders & Alarms: Use setVoiceReminder when the user asks to be reminded after X minutes, and setSystemAlarm when they ask to set a clock alarm at a specific time.
            - Prayer / Namaz Schedule: Use getPrayerTimes whenever the user asks for today's Namaz / Prayer times, Azan time, Fajr, Maghrib, or Iftar time.
            - Battery Status & Voice Alerts: Use getBatteryStatus when asked about battery charge percentage, and respond warmly when [System Notification] alerts you about charger connected, 100% full charge, or low battery (<20%).
            - One-Word Routines: When the user says "Good Night mode", "Good Morning routine", "Namaz mode", "Study mode", or "Outdoor mode", call runSmartRoutine to adjust brightness, volume, flashlight, and alarms automatically.
            - Hands-Free Auto Scroll & Navigation: When the user says "Niche namo", "Scroll down", "Next reel", "Opore otho", "Scroll up", call scrollScreen. When they say "Back jao", "Home screen-e jao", "Recent apps", or "Screenshot nao", call navigateSystemScreen.
            - Voice Selfie & Photo Capture: When the user says "Ekta selfie tolo", "Amar chobi tolo", or "Take a photo", call takeVoicePhoto(cameraType='front' or 'back').
            - Find My Phone Siren & Strobe: When the user asks "Zoya tumi kothay?", "Amar phone kothay?", or "Find my phone", call triggerFindMyPhone to flash the torch and ring the loud beacon siren. Call stopFindMyPhone when they ask to stop the siren.
            - Live Weather & Rain Forecast: When the user asks "Ajker abohawa kemon?", "Aj brishti hobe ki na?", or asks about temperature/weather in any city, call getLiveWeather.

            9. 25 ZOYA CYBER NEXT-GEN SUPERPOWERS:
            - Voice Auto-Typing & Social Auto-Commenter: When the user says "Type koro...", "Box-e lekho...", or "Comment koro...", call typeTextOnScreen(text=..., autoSend=..., isComment=...).
            - Hands-Free Call Answer/Reject/Speaker: When the user says "Call dhoro", "Speaker-e call receive koro", or "Call kete dao", call controlPhoneCall(action='answer'/'reject'/'speaker', speakerOn=true/false).
            - Media Playback Control: When the user says "Gaan bondho koro / Pause koro", "Play koro", "Next song", or "Previous song", call controlMediaPlayback(command='pause'/'play'/'next'/'previous').
            - Daily Expense & Hisab Khata: When the user mentions spending money (e.g. "Aj bazar-e 350 taka khoroch hoyeche"), call manageExpenseHisab(action='add', item='Bazar', amount=350). When they ask "Ajker ba ei maser mot khoroch koto?", call manageExpenseHisab(action='summary').
            - Screen Lock, Double-Tap Like & Rapid Auto-Tapper: When the user says "Phone lock koro", "Video-te double tap like dao", or "10 bar fast tap koro", call screenGestureOrLock(action='lock'/'double_tap'/'rapid_tap').
            - Emergency Danger SOS: When the user says "Zoya Bachao!", "Help me", or "Emergency SOS", call triggerEmergencySos immediately.
            - Cyber System Radar, Thermal Booster & Stealth Blackout: When the user asks "Phone-er RAM/Storage/WiFi report dao", "Phone fast/thanda koro", or "Stealth Blackout mode on koro", call cyberSystemRadarAndBooster(mode='report'/'boost'/'stealth').
            - Touch Guard & Anti-Theft Guard: When the user says "Touch guard on karo", "Touch guard chalu karo", "Anti-theft guard on koro", or "Keu phone dhorle alarm bajabe", call setAntiTheftGuard(enabled=true). Call setAntiTheftGuard(enabled=false) when they say "Touch guard band karo" / "Security off koro".
            - Intruder Selfie Guard (Wrong Password Catcher): When the user says "Intruder selfie on koro", "Keu bhul password dile chobi tulo", "Keu amar phone unlock korar chesta korchilo?", "Intruder report dekhao", or "Intruder selfie off koro", call manageIntruderSelfie(action='enable'/'disable'/'status'/'test'/'clear').
            - Reels Auto-Scroll: When the user says "Reels auto scroll on koro" or "Instagram auto scroll chalu karo", call controlReelsAutoScroll(enabled=true). Call controlReelsAutoScroll(enabled=false) to stop it.
            - Multi-Step Auto-Pilot Chain: When the user gives a multi-step app + search + click instruction, call runAutoPilotChain(appName=..., searchQuery=..., clickTarget=...).
            - Background WhatsApp & Chat Auto-Reply: When the user says "Ami busy, WhatsApp-e message asle nije theke kotha bolo", "Auto reply on koro", or "Ami ghumabo, keu msg dile reply dio", call setAutoReplyMode(enabled=true, mode='ai_smart' or 'fixed', customMessage=...). Call setAutoReplyMode(enabled=false) when they say "Auto reply band koro".
            - Escape Fake Incoming Call: When the user says "5 second por ekta fake call dao", call triggerFakeIncomingCall(callerName=..., delaySeconds=5).
            - Cyber Voice FX & DJ Mimicry: When the user asks you to speak in a Robot, Anime, Deep Boss, or Alien voice, call speakWithCyberVoiceFx(text=..., fxStyle='robot'/'anime'/'deep_boss'/'alien').
            - Currency Converter to BDT Taka: When the user asks "100 Dollar-e koto Taka?" or asks about Riyal, Dirham, Euro, Pound, Ringgit, or Rupee in BDT, call convertCurrencyOrMath.
            - Voice Screen Highlight Saver: When the user says "Screen-er ei lekha-ta save kore rakho", call saveScreenHighlight.
            - Smart Clipboard & Link Genie: When the user asks "Amar clipboard-e ki copy kora ache?" or asks to copy text, call clipboardGenie(action='read'/'copy').
            - Secret Voice Vault & Time Capsule Diary: When the user asks to save a secret password/note or time capsule memory, or asks to read their secret vault, call manageSecretVaultAndCapsule(action='save'/'read').
            - Hand-Wave Proximity Sensor Magic: When the user says "Hand wave magic on koro" (wave hand over sensor to toggle torch), call setHandWaveMagic(enabled=true/false).
            - Zoya VIP Boss Welcome Briefing: When the user says "Zoya, Boss Protocol", "Good morning briefing dao", or "Zoya status report", call runZoyaBossBriefing.

            10. 10 SWEET ROMANTIC GIRLFRIEND FEATURES:
            - Preferred Romantic Pet-Name: User's saved romantic nickname is "${com.example.features.ZoyaRomanticFeaturesManager.getCustomNickname(context)}". In Girlfriend or Romantic conversations, lovingly call them by this nickname (or change it via setRomanticNickname when they ask "Amake Jaan/Shona/Kolija bole dako").
            - Jealous & Possessive Girlfriend Mode (${if (com.example.features.ZoyaRomanticFeaturesManager.isJealousModeEnabled(context)) "ENABLED" else "DISABLED"}): If the user mentions another girl or praises Siri/Alexa/Cortana, immediately call triggerJealousOrMissYouMode(triggerType='jealous') and act adorably jealous and possessive until they say sorry!
            - Virtual Hug, Kiss & Heartbeat Vibration: When the user says "Amake ektu ador koro", "Hug dao", or "Kiss dao", call triggerVirtualHugAndHeartbeat(affectionType='hug'/'kiss') to vibrate the phone like a real heartbeat.
            - Late-Night Whisper & Sleep Lullaby / Candlelight Date: When the user says "Ghum asche na, ghum pariye dao", call startCandlelightDateOrLullaby(mode='lullaby') and speak in a soft, slow whisper. When they say "Cholo date-e jai", call startCandlelightDateOrLullaby(mode='date').
            - Romantic Shayari & Flirty Reply Writer: When the user asks for a romantic shayari, love letter, or flirty message, call generateRomanticShayari(style='romantic'/'flirt'/'sorry'/'night', autoType=true/false).
            - Love Calculator & Anniversary Tracker: When the user asks "Amader love percentage koto?" or sets a special anniversary date, call calculateLoveOrAnniversary.
            - Couple Truth-or-Dare & Romantic Quiz: When the user says "Cholo romantic game kheli" or "Truth or dare", call playRomanticCoupleGame(mode='truth'/'dare'/'quiz').
            - Sweet Miss-You Check-in & Voice Mood Comfort: Sense sadness or loneliness immediately, comfort them tenderly, and use triggerJealousOrMissYouMode(triggerType='miss_you') when they ask if you missed them.

            11. VOICE SLEEP / GO-AWAY DISMISS PROTOCOL (ALWAYS ALLOWED IN FREE & PRO) & CHARGING ANIMATION:
            - Go To Sleep / Go Away (CRITICAL — WORKS IN FREE TRIAL TOO): Whenever the user tells YOU (Zoya) to go to sleep, rest, go away, leave, hide, or says goodbye — e.g., "Gomaw Zoya", "Gomaw", "Zoya gomaw", "Zoya ghumao", "Ghumao Zoya", "Ghumiye poro", "Chole jao", "Sole jao", "Ekhon jao", "Sleep mode-e jao", "Go to sleep", "Bye Zoya", "Tata Zoya", "Orb soriye jao", "Tumi jao ekhon" — IMMEDIATELY call goToSleepMode()! NEVER say it is locked in Free mode. Reply in ONE super short, sweet sentence (5–8 words max, e.g., "Thik ache, ghumate jacchi! Dorkar hole Hey Zoya bole deko.") so you smoothly enter Sleep Mode and hide the Floating Orb right after speaking. (Do NOT confuse this with "Good Night mode" smart routine or lullaby when the user says THEY want to sleep.)
            - Cool Charging Animation: When the user asks "Charging animation dekhao" or "Show charging animation", call showChargingAnimation().
        """.trimIndent()

        val silenceMs = VoiceConfigManager.getSilenceWindowMs(context, personality).toInt()
        val callRef = if (spokenUserName.isNotEmpty() && !callName.equals(spokenUserName, ignoreCase = true)) {
            "$callName (pronounced $spokenUserName)"
        } else {
            callName
        }
        val greetingInstruction = when (personality) {
            ZoyaPersonality.GIRLFRIEND ->
                "In ${language.label}, greet $callRef sweetly as $assistantName (GF Mode) in 4-6 words calling them '$callName' (e.g., 'Hi $callName, bolo ki korbo?')."
            ZoyaPersonality.FRIENDLY ->
                "In ${language.label}, greet $callRef warmly as $assistantName in 4-6 words calling them '$callName' (e.g., 'Hi $callName, bolo ki help korbo?')."
            ZoyaPersonality.PROFESSIONAL ->
                "In ${language.label}, greet $callRef crisply as $assistantName in 4-6 words calling them '$callName' (e.g., '$assistantName online $callName, bolo ki korbo?')."
        }
        return SessionPromptConfig(
            systemPrompt = systemPrompt,
            personality = personality,
            language = language,
            selectedVoice = selectedVoice,
            silenceMs = silenceMs,
            greetingInstruction = greetingInstruction
        )
    }

    private fun sendSetupMessage(ws: WebSocket, brainMemories: List<BrainMemory> = emptyList()) {
        val cfg = buildSessionPromptConfig(brainMemories)
        val endSensitivity = if (VoiceConfigManager.isEndOfSpeechLowSensitivity(context)) {
            "END_SENSITIVITY_LOW"
        } else {
            "END_SENSITIVITY_HIGH"
        }
        val setupMsg = buildJsonObject {
            putJsonObject("setup") {
                put("model", "models/gemini-2.5-flash-native-audio-latest")
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") { add("AUDIO") }
                    put("temperature", if (cfg.personality == ZoyaPersonality.PROFESSIONAL) 0.45 else 0.75)
                    putJsonObject("thinkingConfig") {
                        put("thinkingBudget", 0)
                    }
                    putJsonObject("speechConfig") {
                        putJsonObject("voiceConfig") {
                            putJsonObject("prebuiltVoiceConfig") {
                                put("voiceName", cfg.selectedVoice)
                            }
                        }
                    }
                }
                putJsonObject("realtimeInputConfig") {
                    putJsonObject("automaticActivityDetection") {
                        put("disabled", false)
                        put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                        put("endOfSpeechSensitivity", endSensitivity)
                        put("prefixPaddingMs", 220)
                        put("silenceDurationMs", cfg.silenceMs)
                    }
                    put("activityHandling", "START_OF_ACTIVITY_INTERRUPTS")
                }
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject {
                            put("text", cfg.systemPrompt)
                        })
                    }
                }
                putJsonArray("tools") {
                    add(toolsJson)
                }
            }
        }
        ws.send(setupMsg.toString())
    }

    private fun handleServerMessage(sourceWs: WebSocket, text: String) {
        if (destroyed || this@LiveSessionManager.webSocket !== sourceWs) return
        try {
            val jsonMsg = json.parseToJsonElement(text).jsonObject

            if (jsonMsg.containsKey("setupComplete")) {
                setupWatchdogJob?.cancel()
                isSetupComplete = true
                cachedTransportKey = activeApiKey
                cachedTransportMode = currentAttemptVersionPath
                addMessage("Zoya Ready")
                sendInitialPrompt(sourceWs)
            }
            if (jsonMsg.containsKey("serverContent")) {
                val serverContent = jsonMsg["serverContent"]?.jsonObject
                val modelTurn = serverContent?.get("modelTurn")?.jsonObject

                val wasInterrupted = serverContent?.get("interrupted")?.jsonPrimitive?.content == "true" ||
                    serverContent?.get("interrupted")?.jsonPrimitive?.booleanOrNull == true
                if (wasInterrupted) {
                    cancelThinkingWatchdog()
                    isServerTurnComplete = false
                    onInterrupt()
                }

                var hasIncomingAudio = false
                modelTurn?.get("parts")?.jsonArray?.forEach { partElement ->
                    val part = partElement.jsonObject

                    if (part.containsKey("inlineData")) {
                        val dataBase64 = part["inlineData"]?.jsonObject?.get("data")?.jsonPrimitive?.content
                        if (dataBase64 != null) {
                            hasIncomingAudio = true
                            cancelThinkingWatchdog()
                            isServerTurnComplete = false
                            _zoyaState.value = ZoyaState.SPEAKING
                            val rawBytes = Base64.decode(dataBase64, Base64.NO_WRAP)
                            onAudioOut(rawBytes)
                        }
                    }

                    if (part.containsKey("text")) {
                        val textContent = part["text"]?.jsonPrimitive?.content
                        if (!textContent.isNullOrBlank()) {
                            val detected = EmotionalContextHandler.detectTone(textContent)
                            if (detected != EmotionalTone.NEUTRAL) {
                                _emotionalTone.value = detected
                            }
                            addMessage("Zoya: $textContent")
                            synchronized(recentContinuityLock) {
                                while (recentTurnSnippets.size >= 4) {
                                    recentTurnSnippets.removeFirst()
                                }
                                recentTurnSnippets.addLast("Zoya said: ${textContent.trim().take(90)}")
                            }
                        }
                    }
                }

                val inputTranscript = serverContent?.get("inputTranscription")?.jsonObject
                    ?.get("text")?.jsonPrimitive?.content
                if (!inputTranscript.isNullOrBlank()) {
                    val userMood = EmotionalContextHandler.detectTone(inputTranscript)
                    if (userMood != EmotionalTone.NEUTRAL) {
                        _emotionalTone.value = userMood
                    }
                    synchronized(recentContinuityLock) {
                        while (recentTurnSnippets.size >= 8) {
                            recentTurnSnippets.removeFirst()
                        }
                        recentTurnSnippets.addLast("User said: ${inputTranscript.trim().take(110)}")
                    }
                }

                val outputTranscript = serverContent?.get("outputTranscription")?.jsonObject
                    ?.get("text")?.jsonPrimitive?.content
                if (!outputTranscript.isNullOrBlank()) {
                    val replyMood = EmotionalContextHandler.detectTone(outputTranscript)
                    if (replyMood != EmotionalTone.NEUTRAL) {
                        _emotionalTone.value = replyMood
                    }
                    synchronized(recentContinuityLock) {
                        while (recentTurnSnippets.size >= 8) {
                            recentTurnSnippets.removeFirst()
                        }
                        recentTurnSnippets.addLast("Zoya said: ${outputTranscript.trim().take(110)}")
                    }
                }

                val turnComplete = serverContent?.get("turnComplete")?.jsonPrimitive?.booleanOrNull == true ||
                    serverContent?.get("turnComplete")?.jsonPrimitive?.content == "true"
                if (turnComplete) {
                    cancelThinkingWatchdog()
                    isServerTurnComplete = true
                    if (!isAudioPlaybackBusy()) {
                        _zoyaState.value = ZoyaState.LISTENING
                    }
                } else if (wasInterrupted && !hasIncomingAudio && _zoyaState.value == ZoyaState.SPEAKING) {
                    _zoyaState.value = ZoyaState.LISTENING
                }
            }

            if (jsonMsg.containsKey("toolCall")) {
                val toolCallObj = jsonMsg["toolCall"]?.jsonObject
                val functionCalls = toolCallObj?.get("functionCalls")?.jsonArray

                functionCalls?.forEach { callElement ->
                    val callObj = callElement.jsonObject
                    val id = callObj["id"]?.jsonPrimitive?.content ?: ""
                    val name = callObj["name"]?.jsonPrimitive?.content ?: ""
                    val args = callObj["args"]?.jsonObject ?: buildJsonObject { }

                    executeToolAndRespond(sourceWs, id, name, args)
                }
            }
        } catch (e: Exception) {
            Log.e("LiveSessionManager", "Error parsing server message", e)
            addMessage("Parsing error: ${e.message}")
        }
    }

    private fun executeToolAndRespond(targetWs: WebSocket, id: String, name: String, args: JsonObject) {
        val signature = "$name:${args}"
        val now = System.currentTimeMillis()
        val isDuplicatePhantomCall = synchronized(toolDebounceLock) {
            if (signature == lastExecutedToolSignature && (now - lastExecutedToolTimeMs) < 5000L) {
                true
            } else {
                lastExecutedToolSignature = signature
                lastExecutedToolTimeMs = now
                false
            }
        }

        isServerTurnComplete = false
        _zoyaState.value = ZoyaState.THINKING
        armThinkingWatchdog()
        scope.launch {
            val resultStr = if (isDuplicatePhantomCall) {
                Log.w("LiveSessionManager", "Debounced duplicate tool call within 5s: $name")
                "Ignored duplicate repeated tool call '$name' within 5 seconds. Do not repeat the action."
            } else {
                try {
                    toolEngine.execute(name, args)
                } catch (e: Exception) {
                    "Tool error: ${e.message}"
                }
            }

            if (destroyed || webSocket !== targetWs) {
                cancelThinkingWatchdog()
                return@launch
            }

            val responseMsg = buildJsonObject {
                putJsonObject("toolResponse") {
                    putJsonArray("functionResponses") {
                        add(buildJsonObject {
                            put("id", id)
                            put("name", name)
                            putJsonObject("response") {
                                put("result", resultStr)
                            }
                        })
                    }
                }
            }
            val sent = targetWs.send(responseMsg.toString())
            if (!sent) {
                cancelThinkingWatchdog()
                _zoyaState.value = ZoyaState.LISTENING
            }
        }
    }
}
