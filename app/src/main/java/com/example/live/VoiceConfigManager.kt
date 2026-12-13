package com.example.live

import android.content.Context
import java.util.Locale

enum class ListeningPatienceMode(
    val key: String,
    val label: String,
    val silenceMs: Long,
    val proSilenceMs: Long
) {
    FULL_CONTEXT("full_context", "Full Context", 780L, 680L),
    BALANCED("balanced", "Balanced", 480L, 420L),
    FAST("fast", "Fast Reply", 320L, 280L);

    companion object {
        fun fromKey(key: String?): ListeningPatienceMode {
            return entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: BALANCED
        }
    }
}

enum class TtsSpeedPreset(
    val key: String,
    val label: String,
    val rateMultiplier: Float
) {
    RELAXED("relaxed", "Relaxed", 0.94f),
    NATURAL("natural", "Natural", 1.00f),
    BRISK("brisk", "Brisk", 1.07f);

    companion object {
        fun fromKey(key: String?): TtsSpeedPreset {
            return entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: NATURAL
        }
    }
}

enum class NoiseFilterProfile(
    val key: String,
    val label: String,
    val description: String,
    val hpfAlpha: Float,
    val twoStageHpf: Boolean,
    val idleNoiseScale: Float,
    val transitionNoiseScale: Float,
    val openRmsFloor: Double,
    val openNoiseMultiplier: Double,
    val maxSoftGain: Float,
    val bargeInScale: Double
) {
    QUIET_ROOM(
        key = "quiet_room",
        label = "Quiet Room",
        description = "শান্ত ঘরে মৃদু কথাও পরিষ্কার ধরবে",
        hpfAlpha = 0.979f,        // ~55 Hz DC blocker
        twoStageHpf = false,
        idleNoiseScale = 0.72f,
        transitionNoiseScale = 0.90f,
        openRmsFloor = 52.0,
        openNoiseMultiplier = 1.25,
        maxSoftGain = 2.70f,
        bargeInScale = 0.92
    ),
    FAN_INDOOR(
        key = "fan_indoor",
        label = "Fan / Indoor",
        description = "সিলিং ফ্যান ও এসি-র শোঁ শোঁ শব্দ কমিয়ে কণ্ঠ স্পষ্ট রাখে",
        hpfAlpha = 0.960f,        // ~105 Hz fan/AC hum cut
        twoStageHpf = false,
        idleNoiseScale = 0.42f,
        transitionNoiseScale = 0.76f,
        openRmsFloor = 74.0,
        openNoiseMultiplier = 1.45,
        maxSoftGain = 2.45f,
        bargeInScale = 1.00
    ),
    STREET_OUTDOOR(
        key = "street_outdoor",
        label = "Street / Traffic",
        description = "রাস্তার গাড়ি, হর্ন ও বাতাসের কোলাহল বাদ দিয়ে শুধু কণ্ঠ নেয়",
        hpfAlpha = 0.941f,        // ~160 Hz dual-stage (12 dB/oct) rumble & wind cut
        twoStageHpf = true,
        idleNoiseScale = 0.22f,
        transitionNoiseScale = 0.62f,
        openRmsFloor = 132.0,
        openNoiseMultiplier = 1.75,
        maxSoftGain = 2.05f,
        bargeInScale = 1.28
    );

    companion object {
        fun fromKey(key: String?): NoiseFilterProfile {
            return entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: FAN_INDOOR
        }
    }
}

/**
 * Centralizes user name phonetic pronunciation overrides for TTS & Gemini Live Voice Engine,
 * plus active-listening patience, speech rate, voice emotion detection, environment noise filter,
 * and anti-interruption shield settings.
 */
object VoiceConfigManager {
    private const val PREFS_NAME = "ZoyaPrefs"

    const val KEY_USER_NAME = "user_name"
    const val KEY_USER_NAME_PHONETIC = "user_name_phonetic"
    const val KEY_LISTENING_PATIENCE = "zoya_listening_patience"
    const val KEY_ANTI_INTERRUPT_SHIELD = "zoya_anti_interrupt_shield"
    const val KEY_TTS_SPEED_PRESET = "zoya_tts_speed_preset"
    const val KEY_NOISE_FILTER_PROFILE = "zoya_noise_filter_profile"
    const val KEY_VOICE_EMOTION_DETECTION = "zoya_voice_emotion_detection"

    private val asciiWordPattern = Regex("^[A-Za-z0-9_ ]+$")

    fun getUserName(context: Context): String {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_USER_NAME, "")
            ?.trim()
            .orEmpty()
    }

    fun setUserName(context: Context, name: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER_NAME, name.trim())
            .apply()
    }

    fun getUserPhoneticName(context: Context): String {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_USER_NAME_PHONETIC, "")
            ?.trim()
            .orEmpty()
    }

    fun setUserPhoneticName(context: Context, phoneticSpelling: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER_NAME_PHONETIC, phoneticSpelling.trim())
            .apply()
    }

    fun getSpokenUserName(context: Context): String {
        val phonetic = getUserPhoneticName(context)
        if (phonetic.isNotEmpty()) return phonetic
        return getUserName(context)
    }

    /**
     * Substitutes any spoken occurrence of the saved user name with the user's configured
     * phonetic spelling right before handing text to Android TextToSpeech.
     */
    fun applyPhoneticNameToTtsText(context: Context, rawText: String): String {
        if (rawText.isBlank()) return rawText
        val userName = getUserName(context)
        val phonetic = getUserPhoneticName(context)
        if (userName.isBlank() || phonetic.isBlank() || userName == phonetic) {
            return rawText
        }
        val regex = if (asciiWordPattern.matches(userName)) {
            Regex("(?i)(?<![\\p{L}\\p{N}_])${Regex.escape(userName)}(?![\\p{L}\\p{N}_])")
        } else {
            Regex(Regex.escape(userName), RegexOption.IGNORE_CASE)
        }
        return regex.replace(rawText, Regex.escapeReplacement(phonetic))
    }

    fun getListeningPatience(context: Context): ListeningPatienceMode {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LISTENING_PATIENCE, ListeningPatienceMode.BALANCED.key)
        return ListeningPatienceMode.fromKey(raw)
    }

    fun setListeningPatience(context: Context, mode: ListeningPatienceMode) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LISTENING_PATIENCE, mode.key)
            .apply()
    }

    fun getSilenceWindowMs(context: Context, personality: ZoyaPersonality): Long {
        val mode = getListeningPatience(context)
        return if (personality == ZoyaPersonality.PROFESSIONAL) mode.proSilenceMs else mode.silenceMs
    }

    fun isEndOfSpeechLowSensitivity(context: Context): Boolean {
        // END_SENSITIVITY_LOW prevents Gemini Live from chopping off the user mid-sentence on brief breaths,
        // while silenceDurationMs still triggers prompt responses right after the sentence finishes.
        return true
    }

    fun isAntiInterruptShieldEnabled(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ANTI_INTERRUPT_SHIELD, true)
    }

    fun setAntiInterruptShieldEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ANTI_INTERRUPT_SHIELD, enabled)
            .apply()
    }

    fun getTtsSpeedPreset(context: Context): TtsSpeedPreset {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TTS_SPEED_PRESET, TtsSpeedPreset.NATURAL.key)
        return TtsSpeedPreset.fromKey(raw)
    }

    fun setTtsSpeedPreset(context: Context, preset: TtsSpeedPreset) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TTS_SPEED_PRESET, preset.key)
            .apply()
    }

    fun getTtsRateMultiplier(context: Context): Float {
        return getTtsSpeedPreset(context).rateMultiplier
    }

    fun getNoiseFilterProfile(context: Context): NoiseFilterProfile {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_NOISE_FILTER_PROFILE, NoiseFilterProfile.FAN_INDOOR.key)
        return NoiseFilterProfile.fromKey(raw)
    }

    fun setNoiseFilterProfile(context: Context, profile: NoiseFilterProfile) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NOISE_FILTER_PROFILE, profile.key)
            .apply()
    }

    fun isVoiceEmotionDetectionEnabled(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_VOICE_EMOTION_DETECTION, true)
    }

    fun setVoiceEmotionDetectionEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_VOICE_EMOTION_DETECTION, enabled)
            .apply()
    }
}
