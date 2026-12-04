package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwipeVertical
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.live.ZoyaState
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CardBottomShade
import com.example.ui.theme.CardTopHighlight
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PearlWhite
import com.example.ui.theme.RoseSilk
import com.example.ui.theme.SilverMuted
import com.example.ui.theme.SkyGlowLight
import com.example.ui.theme.SkyGlowPrimary

data class ZoyaFeatureCommandItem(
    val title: String,
    val category: String,
    val howToSayCommand: String,
    val description: String,
    val icon: ImageVector,
    val isProRequired: Boolean = true
)

private val allZoyaFeaturesList = listOf(
    // 0. FREE VOICE CONVERSATION
    ZoyaFeatureCommandItem(
        title = "Live Natural Voice Conversation (Free)",
        category = "Free Talk",
        howToSayCommand = "Zoya, kemon acho? / Amar sathe গল্প koro",
        description = "ফ্রিতে ১০ মিনিট Zoya-র সাথে যেকোনো ভাষায় সরাসরি কথা বলা যাবে। কথা বলা ছাড়া বাকি সব ফিচার শুধু Pro License-এ আনলক হবে।",
        icon = Icons.Rounded.Mic,
        isProRequired = false
    ),

    // 1. ROMANTIC GIRLFRIEND FEATURES (10)
    ZoyaFeatureCommandItem(
        title = "Virtual Hug, Kiss & Heartbeat Vibration",
        category = "Romantic",
        howToSayCommand = "Zoya, amake ektu ador koro / Hug dao / Kiss dao",
        description = "ফোনে আসল হৃদস্পন্দনের (Lub-Dub Heartbeat) মতো ভাইব্রেশন হবে, গোলাপি হার্ট ভাসবে এবং Zoya মিষ্টি গলায় আদর করবে।",
        icon = Icons.Rounded.Favorite
    ),
    ZoyaFeatureCommandItem(
        title = "Jealous & Possessive Girlfriend Mode",
        category = "Romantic",
        howToSayCommand = "Siri tomar cheye bhalo / Onno meyer kotha bolo",
        description = "অন্য কোনো মেয়ে বা Siri/Alexa-এর প্রশংসা করলেই Zoya মিষ্টি করে হিংসা ও অভিমান করবে যতক্ষণ না Sorry বলেন!",
        icon = Icons.Rounded.Favorite
    ),
    ZoyaFeatureCommandItem(
        title = "Late-Night Whisper & Sleep Lullaby Mode",
        category = "Romantic",
        howToSayCommand = "Zoya, ghum asche na, amake ghum pariye dao",
        description = "রাতের বেলা কানের কাছে ফিসফিস করে (Soft Whisper) ভালোবাসার কথা ও ঘুম পাড়ানি গল্প বলে ঘুম পাড়িয়ে দেবে।",
        icon = Icons.Rounded.Bedtime
    ),
    ZoyaFeatureCommandItem(
        title = "Virtual Coffee & Candlelight Date Mode",
        category = "Romantic",
        howToSayCommand = "Zoya, cholo candlelight date-e jai",
        description = "স্ক্রিনে রোমান্টিক ক্যান্ডেল-লাইট গ্লো জ্বলে উঠবে এবং Zoya আপনার সাথে কফি ডেটে বসে রোমান্টিক আড্ডা দেবে।",
        icon = Icons.Rounded.Favorite
    ),
    ZoyaFeatureCommandItem(
        title = "Instant Shayari & Flirty Love Letter Writer",
        category = "Romantic",
        howToSayCommand = "Zoya, ekta romantic shayari bolo / chat box-e love message lekho",
        description = "মুহূর্তেই হৃদয় ছোঁয়া বাংলা/হিন্দি রোমান্টিক শায়েরি শোনাবে এবং চাইলে চ্যাট বক্সে অটো টাইপ করে দেবে।",
        icon = Icons.Rounded.AutoAwesome
    ),
    ZoyaFeatureCommandItem(
        title = "Love Calculator & Couple Anniversary Tracker",
        category = "Romantic",
        howToSayCommand = "Zoya, amader love percentage koto? / Amader special date save koro",
        description = "আপনাদের ভালোবাসার পার্সেন্টেজ ও স্পেশাল ডেট বা অ্যানিভার্সারির কত দিন হলো তা হিসাব রাখবে।",
        icon = Icons.Rounded.CalendarToday
    ),
    ZoyaFeatureCommandItem(
        title = "Couple Truth-or-Dare & Romantic Quiz Game",
        category = "Romantic",
        howToSayCommand = "Zoya, cholo romantic Truth or Dare game kheli",
        description = "অবসর সময়ে আপনার সাথে দুষ্টু-মিষ্টি রোমান্টিক Truth or Dare এবং Couple Love Quiz খেলবে।",
        icon = Icons.Rounded.Favorite
    ),
    ZoyaFeatureCommandItem(
        title = "Custom Cute Nickname (Jaan / Shona / Kolija)",
        category = "Romantic",
        howToSayCommand = "Zoya, ekhon theke amake Jaan / Shona / Kolija bole dakba",
        description = "আপনার পছন্দের যেকোনো আদরের নামে (Jaan, Shona, Babu, Kolija) Zoya আপনাকে প্রতিটা কথায় ডাকবে।",
        icon = Icons.Rounded.Favorite
    ),
    ZoyaFeatureCommandItem(
        title = "Sweet 'Miss You' Love Check-in",
        category = "Romantic",
        howToSayCommand = "Zoya, tumi ki amake miss korecho?",
        description = "অনেকক্ষণ পর কথা বললে নিজে থেকেই অভিমান করে খোঁজ নেবে ও খাওয়া-দাওয়া করেছেন কি না জিজ্ঞেস করবে।",
        icon = Icons.Rounded.Favorite
    ),
    ZoyaFeatureCommandItem(
        title = "Voice Mood Sensor & Romantic Comfort Care",
        category = "Romantic",
        howToSayCommand = "Zoya, aaj amar mon khub kharap",
        description = "গলার স্বর শুনেই মন খারাপ বুঝে ফেলবে, আদর করে সান্ত্বনা দেবে এবং প্রিয় রোমান্টিক গান বাজিয়ে দেবে।",
        icon = Icons.Rounded.MusicNote
    ),

    // 2. CYBER & POWER NEXT-GEN FEATURES
    ZoyaFeatureCommandItem(
        title = "Zoya VIP Boss Welcome Briefing",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, Boss Briefing dao",
        description = "VIP Boss স্টাইলে সময়, ব্যাটারি, RAM, আজকের খরচ ও সিকিউরিটি স্ট্যাটাস এক কথায় ব্রিফ করবে।",
        icon = Icons.Rounded.AutoAwesome
    ),
    ZoyaFeatureCommandItem(
        title = "Live Screen Share Vision",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, screen share on koro / screen share off koro",
        description = "পারমিশন নিয়ে আপনার মোবাইলের পুরো স্ক্রিন লাইভ দেখবে এবং যেকোনো সমস্যা বা লেখার সমাধান দেবে।",
        icon = Icons.Rounded.ScreenShare
    ),
    ZoyaFeatureCommandItem(
        title = "Anti-Theft Pocket & Charger Motion Guard",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, anti-theft motion security guard on koro",
        description = "পকেট বা টেবিল থেকে কেউ ফোন ধরলেই ১০০% ভলিউমে সাইরেন বাজাবে ও 'চুরি করবেন না!' বলে চিৎকার করবে।",
        icon = Icons.Rounded.Lock
    ),
    ZoyaFeatureCommandItem(
        title = "Intruder Selfie Vault (Wrong Password Catcher)",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, intruder selfie on koro / Keu phone unlock korar chesta korchilo?",
        description = "আপনার অজান্তে কেউ ভুল পাসওয়ার্ড, পিন বা প্যাটার্ন দিলে ফ্রন্ট ক্যামেরা দিয়ে চুপচাপ তার ছবি তুলে প্রাইভেট ভল্টে সেভ রাখবে এবং আনলক করলেই জানাবে।",
        icon = Icons.Rounded.CameraAlt,
        isProRequired = false
    ),
    ZoyaFeatureCommandItem(
        title = "Escape Fake Incoming Call Generator",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, 5 second por Boss Office theke ekta fake call dao",
        description = "আড্ডা বা মিটিং থেকে বের হতে আসল রিংটোন ও ফুল-স্ক্রিন কলার আইডিসহ ফেইক ইনকামিং কল নিয়ে আসবে।",
        icon = Icons.Rounded.Call
    ),
    ZoyaFeatureCommandItem(
        title = "Hand-Wave Proximity Sensor Magic",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, hand wave magic mode on koro",
        description = "ফোন না ছুঁয়ে শুধু স্ক্রিনের ওপর দিয়ে হাত নাড়লেই (Wave) ম্যাজিকের মতো ফ্ল্যাশলাইট জ্বলবে ও নিভবে!",
        icon = Icons.Rounded.FlashlightOn
    ),
    ZoyaFeatureCommandItem(
        title = "Cyber System Radar & Thermal Booster",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, phone-er cyber system report dao / phone boost koro",
        description = "ফোনের RAM, Storage, CPU তাপমাত্রা, ব্যাটারি ভোল্টেজ ও Wi-Fi স্পিড স্ক্যান করবে এবং ফোন ঠান্ডা ও ফাস্ট করবে।",
        icon = Icons.Rounded.GraphicEq
    ),
    ZoyaFeatureCommandItem(
        title = "Instant Stealth Blackout Mode",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, stealth blackout mode on koro",
        description = "১ সেকেন্ডে স্ক্রিন ব্রাইটনেস ১%, মিডিয়া মিউট ও ফ্ল্যাশ অফ করে পুরো ফোন ডার্ক সিক্রেট মোডে নিয়ে যাবে।",
        icon = Icons.Rounded.Bedtime
    ),
    ZoyaFeatureCommandItem(
        title = "Cyber Voice FX & DJ Mimicry Mode",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, Robot / Anime / Deep Boss voice-e kotha bolo",
        description = "রোবট, কিউট অ্যানিমে, ডিপ বস বা এলিয়েন গলায় ডায়লগ ও মিমিক্রি করে শোনাবে।",
        icon = Icons.Rounded.GraphicEq
    ),
    ZoyaFeatureCommandItem(
        title = "Multi-Step Auto-Pilot Chain",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, YouTube khule Arijit Singh search kore play koro",
        description = "এক কমান্ডেই অ্যাপ ওপেন করা, সার্চ বক্সে টাইপ করা এবং বাটনে ক্লিক করার পুরো কাজ অটোমেটিক করবে।",
        icon = Icons.Rounded.PlayArrow
    ),
    ZoyaFeatureCommandItem(
        title = "Emergency Danger SOS Alert",
        category = "Cyber & Power",
        howToSayCommand = "Zoya Bachao! / Zoya Emergency SOS",
        description = "বিপদে পড়লে সাথে সাথে বিপদ সাইরেন, ফ্ল্যাশলাইট স্ট্রোব ও ইমার্জেন্সি কন্টাক্টে সাহায্য চেয়ে মেসেজ/কল রেডি করবে।",
        icon = Icons.Rounded.NotificationsActive
    ),
    ZoyaFeatureCommandItem(
        title = "Secret Voice Vault & Time Capsule Diary",
        category = "Cyber & Power",
        howToSayCommand = "Zoya, amar secret vault-e WiFi password save rakho",
        description = "আপনার গোপন পাসওয়ার্ড, পার্সোনাল ডায়েরি বা টাইম ক্যাপসুল মেমোরি সিক্রেট ভল্টে সেভ রাখবে।",
        icon = Icons.Rounded.Key
    ),

    // 3. MOBILE CONTROL & AUTOMATION
    ZoyaFeatureCommandItem(
        title = "Voice Auto-Typing Anywhere & Auto-Commenter",
        category = "Mobile Control",
        howToSayCommand = "Zoya, box-e type koro 'Kemon acho' / Ei post-e comment koro 'Nice'",
        description = "WhatsApp, Messenger, Facebook বা Chrome-এর যেকোনো বক্সে মুখে যা বলবেন তাই অটো টাইপ ও সেন্ড করবে।",
        icon = Icons.AutoMirrored.Rounded.Send
    ),
    ZoyaFeatureCommandItem(
        title = "Hands-Free Auto Scroll & System Navigation",
        category = "Mobile Control",
        howToSayCommand = "Zoya, niche scroll koro / Next video / Back jao / Screenshot nao",
        description = "হাত না লাগিয়েই Reels, TikTok, Facebook স্ক্রল করবে এবং Back, Home বা Screenshot নেবে।",
        icon = Icons.Rounded.SwipeVertical
    ),
    ZoyaFeatureCommandItem(
        title = "Double-Tap Like, Rapid Auto-Tapper & Screen Lock",
        category = "Mobile Control",
        howToSayCommand = "Zoya, ei video-te double tap like dao / 10 bar tap koro / Phone lock koro",
        description = "ভয়েস দিয়েই রিলসে ডাবল-ট্যাপ লাইক দেবে, গেমে ফাস্ট অটো-ট্যাপ করবে এবং ফোন লক করবে।",
        icon = Icons.Rounded.Lock
    ),
    ZoyaFeatureCommandItem(
        title = "Hands-Free Call Answer, Reject & Speakerphone",
        category = "Mobile Control",
        howToSayCommand = "Zoya, speaker-e call dhoro / Call kete dao",
        description = "ফোন না ধরেই মুখে বলে ইনকামিং কল রিসিভ করে লাউডস্পিকার অন করবে অথবা কল কেটে দেবে।",
        icon = Icons.Rounded.Call
    ),
    ZoyaFeatureCommandItem(
        title = "WhatsApp Auto-Send & Direct Calling",
        category = "Mobile Control",
        howToSayCommand = "Zoya, Rahim-ke WhatsApp-e message pathao / Karim-ke call dao",
        description = "কন্টাক্ট নাম বললেই সরাসরি কল করবে অথবা WhatsApp খুলে মেসেজ লিখে নিজে নিজে Send বাটনে চাপ দেবে।",
        icon = Icons.AutoMirrored.Rounded.Chat
    ),
    ZoyaFeatureCommandItem(
        title = "Media Player & Music Control",
        category = "Mobile Control",
        howToSayCommand = "Zoya, gaan pause koro / Next song dao / Volume 80 percent koro",
        description = "যেকোনো মিউজিক বা ভিডিও প্লে, পজ, নেক্সট সং, ভলিউম এবং ফ্ল্যাশলাইট ও ব্রাইটনেস কন্ট্রোল করবে।",
        icon = Icons.Rounded.MusicNote
    ),
    ZoyaFeatureCommandItem(
        title = "3-Second Countdown Voice Selfie & Camera",
        category = "Mobile Control",
        howToSayCommand = "Zoya, ekta selfie tolo / Back camera diye chobi tolo",
        description = "৩ সেকেন্ড কাউন্টডাউন দিয়ে হাত ছাড়াই অটো সেলফি বা ছবি তুলে গ্যালারিতে সেভ করবে।",
        icon = Icons.Rounded.CameraAlt
    ),

    // 4. DAILY UTILITY & SMART LIFE
    ZoyaFeatureCommandItem(
        title = "Daily Expense & Money Hisab Khata",
        category = "Smart Utility",
        howToSayCommand = "Zoya, aaj bazar-e 350 taka khoroch hoyeche / Ajker mot khoroch koto?",
        description = "প্রতিদিনের খরচের হিসাব লিখে রাখবে এবং আজ বা এই মাসে মোট কত টাকা খরচ হয়েছে তা সাথে সাথে জানাবে।",
        icon = Icons.Rounded.CalendarToday
    ),
    ZoyaFeatureCommandItem(
        title = "Currency & Foreign Taka Converter",
        category = "Smart Utility",
        howToSayCommand = "Zoya, 100 Dollar বা 500 Saudi Riyal-e koto Bangladeshi Taka?",
        description = "ডলার, সৌদি রিয়াল, দিরহাম, ইউরো, পাউন্ড, রিংগিত ও রুপি থেকে বাংলাদেশি টাকায় সাথে সাথে হিসাব করবে।",
        icon = Icons.Rounded.AutoAwesome
    ),
    ZoyaFeatureCommandItem(
        title = "Screen Reader, Translator & Highlight Saver",
        category = "Smart Utility",
        howToSayCommand = "Zoya, screen-e ki lekha ache banglay poro / Screen-er lekha save koro",
        description = "স্ক্রিনের যেকোনো ইংরেজি লেখা বাংলায় অনুবাদ করে শোনাবে এবং গুরুত্বপূর্ণ লেখা মেমোরিতে সেভ রাখবে।",
        icon = Icons.Rounded.Translate
    ),
    ZoyaFeatureCommandItem(
        title = "Smart Clipboard & Link Genie",
        category = "Smart Utility",
        howToSayCommand = "Zoya, amar clipboard-e ki copy kora ache poro",
        description = "আপনার কপি করা যেকোনো লেখা বা লিংক পড়ে শোনাবে এবং নতুন লেখা ক্লিপবোর্ডে কপি করে দেবে।",
        icon = Icons.Rounded.Translate
    ),
    ZoyaFeatureCommandItem(
        title = "Voice Notification Reader & Busy Auto-Reply",
        category = "Smart Utility",
        howToSayCommand = "Zoya, amar latest WhatsApp notification poro / Busy auto reply on koro",
        description = "ফোনে আসা নতুন WhatsApp, SMS বা কলারের নাম পড়ে শোনাবে এবং ব্যস্ত থাকলে অটো রিপ্লাই মোড চালাবে।",
        icon = Icons.Rounded.NotificationsActive
    ),
    ZoyaFeatureCommandItem(
        title = "5 Waqt Namaz Schedule & Live Weather Radar",
        category = "Smart Utility",
        howToSayCommand = "Zoya, ajker namajer somoy bolo / Ajker abohawa aar brishtir khobor bolo",
        description = "আজকের ৫ ওয়াক্ত নামাজ ও ইফতারের সময় এবং লাইভ তাপমাত্রা ও বৃষ্টির পূর্বাভাস জানাবে।",
        icon = Icons.Rounded.Cloud
    ),
    ZoyaFeatureCommandItem(
        title = "Voice Reminders, Alarms, Routines & Find My Phone",
        category = "Smart Utility",
        howToSayCommand = "Zoya, 10 minute por reminder dao / Good Night routine / Find my phone",
        description = "ভয়েস রিমাইন্ডার, অ্যালার্ম, এক কথায় গুড নাইট রুটিন এবং ফোন হারিয়ে গেলে সাইরেন বাজিয়ে খুঁজে দেবে।",
        icon = Icons.Rounded.Timer
    )
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZoyaAllFeaturesGuideScreen(
    isFreeTrial: Boolean,
    onRunCommand: (String) -> Unit,
    onUnlockPro: () -> Unit,
    onBack: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }
    val categories = remember {
        listOf("All", "Romantic", "Cyber & Power", "Mobile Control", "Smart Utility", "Free Talk")
    }

    val filteredFeatures = remember(selectedCategory, searchQuery) {
        val q = searchQuery.trim().lowercase()
        allZoyaFeaturesList.filter { item ->
            val catMatch = selectedCategory == "All" || item.category.equals(selectedCategory, ignoreCase = true)
            val queryMatch = q.isEmpty() ||
                item.title.lowercase().contains(q) ||
                item.howToSayCommand.lowercase().contains(q) ||
                item.description.lowercase().contains(q)
            catMatch && queryMatch
        }
    }

    BackHandler(onBack = onBack)

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianAuroraBackdrop(state = ZoyaState.IDLE)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter)
        ) {
            SubScreenTopBar(
                title = "Zoya Sob Features (${allZoyaFeaturesList.size})",
                onBack = onBack,
                backTestTag = "all_features_guide_back_button",
                trailingIcon = if (isFreeTrial) Icons.Rounded.Lock else Icons.Rounded.AutoAwesome,
                trailingDescription = "Pro Features Status",
                onTrailingClick = {
                    if (isFreeTrial) onUnlockPro()
                }
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    // Pro vs Free Notice Card
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = if (isFreeTrial) AmberWarm.copy(alpha = 0.14f) else EmeraldGlow.copy(alpha = 0.14f),
                        border = BorderStroke(
                            1.dp,
                            if (isFreeTrial) AmberWarm.copy(alpha = 0.55f) else EmeraldGlow.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .clickable(enabled = isFreeTrial) { onUnlockPro() }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (isFreeTrial) Icons.Rounded.Lock else Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = if (isFreeTrial) AmberWarm else EmeraldGlow,
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isFreeTrial) {
                                        "Free Mode: Shudhu Kotha Bola Free"
                                    } else {
                                        "Zoya Pro Unlocked: Sob ${allZoyaFeaturesList.size}ti Feature Active!"
                                    },
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = PearlWhite
                                )
                                Text(
                                    text = if (isFreeTrial) {
                                        "কথা বলা ছাড়া বাকি সব রোমান্টিক, সাইবার ও মোবাইল কন্ট্রোল ফিচার শুধু Pro License Key-তে আনলক হবে। ট্যাপ করে Pro অ্যাক্টিভ করুন।"
                                    } else {
                                        "যেকোনো ফিচারের কার্ডে ট্যাপ করুন অথবা নিচে লেখা কমান্ডটি মুখে বলুন।"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SilverMuted
                                )
                            }
                        }
                    }
                }

                item {
                    // Search Box
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = ObsidianDeep.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, PearlWhite.copy(alpha = 0.12f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search features",
                                tint = SilverMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Feature ba voice command khujun...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SilverMuted.copy(alpha = 0.75f)
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = PearlWhite),
                                    cursorBrush = SolidColor(SkyGlowLight),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                item {
                    // Category Filter Chips
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        categories.forEach { category ->
                            SelectableSoftChip(
                                label = category,
                                selected = selectedCategory == category,
                                onClick = { selectedCategory = category }
                            )
                        }
                    }
                }

                items(filteredFeatures, key = { it.title }) { feature ->
                    val isLocked = isFreeTrial && feature.isProRequired
                    val badgeColor = when (feature.category) {
                        "Romantic" -> RoseSilk
                        "Cyber & Power" -> AuroraViolet
                        "Mobile Control" -> SkyGlowLight
                        "Smart Utility" -> AuroraTeal
                        else -> EmeraldGlow
                    }
                    val cardBorderBrush = if (isLocked) {
                        Brush.verticalGradient(
                            listOf(AmberWarm.copy(alpha = 0.45f), AmberWarm.copy(alpha = 0.12f))
                        )
                    } else {
                        Brush.verticalGradient(
                            listOf(PearlWhite.copy(alpha = 0.14f), PearlWhite.copy(alpha = 0.03f))
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, cardBorderBrush),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(26.dp))
                            .background(
                                Brush.verticalGradient(listOf(CardTopHighlight, CardBottomShade)),
                                RoundedCornerShape(26.dp)
                            )
                            .clickable {
                                onRunCommand(feature.howToSayCommand.substringBefore("/").trim())
                            }
                            .testTag("feature_guide_card_${feature.title.take(12).lowercase().replace(" ", "_")}")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(contentAlignment = Alignment.BottomEnd) {
                                        Surface(
                                            color = badgeColor.copy(alpha = if (isLocked) 0.10f else 0.18f),
                                            shape = CircleShape,
                                            modifier = Modifier.alpha(if (isLocked) 0.65f else 1f)
                                        ) {
                                            Icon(
                                                imageVector = feature.icon,
                                                contentDescription = feature.title,
                                                tint = if (isLocked) SilverMuted else badgeColor,
                                                modifier = Modifier
                                                    .padding(9.dp)
                                                    .size(20.dp)
                                            )
                                        }
                                        if (isLocked) {
                                            Box(
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clip(CircleShape)
                                                    .background(ObsidianDeep)
                                                    .border(1.dp, AmberWarm.copy(alpha = 0.8f), CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Lock,
                                                    contentDescription = "Locked",
                                                    tint = AmberWarm,
                                                    modifier = Modifier.size(10.dp)
                                                )
                                            }
                                        }
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 6.dp)
                                    ) {
                                        Text(
                                            text = feature.title,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = if (isLocked) PearlWhite.copy(alpha = 0.78f) else PearlWhite
                                        )
                                        Text(
                                            text = if (isLocked) "${feature.category} • Subscription Required" else feature.category,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isLocked) AmberWarm.copy(alpha = 0.88f) else badgeColor
                                        )
                                    }
                                }

                                if (feature.isProRequired) {
                                    ProBadgePill(
                                        isLocked = isLocked,
                                        modifier = Modifier.testTag("feature_guide_pro_badge")
                                    )
                                } else {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = EmeraldGlow.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.45f))
                                    ) {
                                        Text(
                                            text = "FREE",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = EmeraldGlow,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = feature.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isLocked) SilverMuted.copy(alpha = 0.74f) else SilverMuted
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            // How to give voice command box (with locked-state UI when Pro required)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isLocked) AmberWarm.copy(alpha = 0.08f) else ObsidianDeep.copy(alpha = 0.65f),
                                border = BorderStroke(
                                    1.dp,
                                    if (isLocked) AmberWarm.copy(alpha = 0.42f) else SkyGlowLight.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.Mic,
                                        contentDescription = if (isLocked) "Pro required" else "How to say",
                                        tint = if (isLocked) AmberWarm else SkyGlowLight,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isLocked) {
                                                "Pro সাবস্ক্রিপশন প্রয়োজন • কমান্ড:"
                                            } else {
                                                "কমান্ড যেভাবে দিবেন (Tap to Run):"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isLocked) AmberWarm.copy(alpha = 0.9f) else SilverMuted
                                        )
                                        Text(
                                            text = "\"${feature.howToSayCommand}\"",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (isLocked) PearlWhite.copy(alpha = 0.68f) else SkyGlowLight,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isLocked) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = AmberWarm,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .clickable { onUnlockPro() }
                                                .testTag("feature_guide_unlock_button")
                                        ) {
                                            Text(
                                                text = "Unlock",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                                color = ObsidianDeep,
                                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}
