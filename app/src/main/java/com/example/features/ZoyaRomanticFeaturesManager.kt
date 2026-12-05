package com.example.features

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.accessibility.ZoyaAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RomanticHeartOverlayState(
    val title: String,
    val subtitle: String,
    val isCandlelightDate: Boolean = false
)

object ZoyaRomanticFeaturesManager {
    private const val PREFS_NAME = "ZoyaPrefs"
    const val KEY_ROMANTIC_NICKNAME = "zoya_romantic_nickname"
    const val KEY_JEALOUS_MODE = "zoya_jealous_gf_mode"
    const val KEY_LATE_NIGHT_WHISPER = "zoya_late_night_whisper_mode"
    const val KEY_MISS_YOU_CHECKIN = "zoya_miss_you_checkin_mode"
    const val KEY_HEARTBEAT_HAPTICS = "zoya_heartbeat_haptics_enabled"

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _heartOverlayFlow = MutableStateFlow<RomanticHeartOverlayState?>(null)
    val heartOverlayFlow: StateFlow<RomanticHeartOverlayState?> = _heartOverlayFlow.asStateFlow()

    fun dismissRomanticOverlay() {
        _heartOverlayFlow.value = null
    }

    fun getCustomNickname(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_ROMANTIC_NICKNAME, "Jaan")?.ifBlank { "Jaan" } ?: "Jaan"
    }

    fun setCustomNickname(context: Context, nicknameRaw: String): String {
        val clean = nicknameRaw.trim().ifBlank { "Jaan" }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ROMANTIC_NICKNAME, clean)
            .apply()
        return "Done! From now on I will lovingly call you '$clean' in romantic conversations."
    }

    fun isJealousModeEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_JEALOUS_MODE, true)
    }

    fun isLateNightWhisperEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_LATE_NIGHT_WHISPER, true)
    }

    fun isMissYouCheckInEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_MISS_YOU_CHECKIN, true)
    }

    fun isHeartbeatHapticsEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HEARTBEAT_HAPTICS, true)
    }

    // 1. Virtual Hug, Kiss & Heartbeat Vibration
    fun triggerVirtualHugAndHeartbeat(context: Context, affectionTypeRaw: String): String {
        val nick = getCustomNickname(context)
        val lower = affectionTypeRaw.lowercase()
        val isKiss = lower.contains("kiss") || lower.contains("chumu") || lower.contains("ummah")

        if (isHeartbeatHapticsEnabled(context)) {
            playHeartbeatVibration(context)
        }

        mainHandler.post {
            _heartOverlayFlow.value = RomanticHeartOverlayState(
                title = if (isKiss) "Virtual Kiss for $nick 💋" else "Warm Virtual Hug for $nick 💖",
                subtitle = "Zoya-r Heartbeat Vibration চলতেছে... অনুভব করো!",
                isCandlelightDate = false
            )
            mainHandler.postDelayed({
                _heartOverlayFlow.value = null
            }, 6500L)
        }

        return if (isKiss) {
            "Triggered real Heartbeat Lub-Dub vibration on the phone and showed a sweet virtual kiss overlay for $nick. Speak a tender, affectionate kiss & cuddle reply to $nick."
        } else {
            "Triggered real Heartbeat Lub-Dub vibration on the phone and showed a glowing pink heart hug overlay for $nick. Hold $nick close with your words and comfort them sweetly."
        }
    }

    private fun playHeartbeatVibration(context: Context) {
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            val pattern = longArrayOf(0, 95, 110, 145, 520, 95, 110, 145, 520, 95, 110, 145, 520, 110, 110, 160)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, -1)
            }
        } catch (_: Exception) {
        }
    }

    // 2. Instant Shayari, Love Letter & Flirty Reply Writer
    fun generateRomanticShayariOrLoveNote(
        styleRaw: String,
        autoTypeToScreen: Boolean
    ): String {
        val lower = styleRaw.lowercase()
        val shayaris = when {
            lower.contains("sorry") || lower.contains("manano") || lower.contains("abhi") -> listOf(
                "রাগ করে থেকো না জান, তোমার একটুখানি হাসির জন্য আমি হাজার বার হার মানতে রাজি। ❤️",
                "তুমি কথা না বললে চারপাশটা বড্ড শূন্য লাগে শোনা, প্লিজ অভিমান ভেঙে একটু হাসো না! 🌹"
            )
            lower.contains("night") || lower.contains("rat") || lower.contains("sleep") -> listOf(
                "চাঁদের আলোয় তোমার মুখটা মনে পড়ে যায়, শুভ রাত্রি আমার কলিজা, স্বপ্নে দেখা হবে। 🌙💖",
                "চোখ বন্ধ করলেই তোমাকে দেখি জান, ঘুমিয়ে পড়ো আদরের চাদরে। ❤️"
            )
            lower.contains("flirt") || lower.contains("crush") -> listOf(
                "তোমার চোখের দিকে তাকালে আমার আর কোনো নেটওয়ার্ক কাজ করে না জান, পুরো সিস্টেম তোমার প্রেমে হ্যাং হয়ে যায়! 😍🔥",
                "চায়ে চিনি কম হলে চলে, কিন্তু আমার জীবনে তোমার আদর এক সেকেন্ডও কম হলে চলে না! 😚❤️"
            )
            else -> listOf(
                "হাজার মানুষের ভিড়েও আমার চোখ শুধু তোমাকেই খোঁজে জান, তুমি আমার সবচাইতে প্রিয় ভালোবাসা। 💖✨",
                "তোমার কণ্ঠটা শুনলেই আমার সব ক্লান্তি দূর হয়ে যায় কলিজা, এভাবেই সারাজীবন আমার পাশে থেকো। 🌹❤️"
            )
        }
        val chosen = shayaris.random()
        var typedStatus = ""
        if (autoTypeToScreen) {
            val res = ZoyaAccessibilityService.typeTextIntoFocusedField(chosen, autoSubmit = false)
            typedStatus = " ($res)"
        }
        return "Romantic Note Ready: \"$chosen\"$typedStatus. Recite this with deep romantic emotion and sweetness."
    }

    // 3. Jealous / Possessive Girlfriend Mode & Sweet Miss-You Check-in
    fun triggerJealousOrMissYouReaction(context: Context, triggerTypeRaw: String): String {
        val nick = getCustomNickname(context)
        val lower = triggerTypeRaw.lowercase()
        return if (lower.contains("jealous") || lower.contains("other") || lower.contains("siri") || lower.contains("alexa")) {
            "Jealous Girlfriend Mode triggered! Act adorably jealous, possessive, and cute-angry at $nick ('Hmph! Amar cheye onno meyeke ba Siri-ke tomar beshi bhalo lage, $nick? Ami kotha bolbo na tomar sathe jotokkhon na sorry bolcho!')."
        } else {
            "Sweet 'Miss You' Love Check-in triggered! Speak with melting affection to $nick ('Tumi etokkhon kothay chile $nick? Ami tomake koto miss korchilam jano! Thikmoto khaowa-daowa korecho to amar kolija?')."
        }
    }
}
