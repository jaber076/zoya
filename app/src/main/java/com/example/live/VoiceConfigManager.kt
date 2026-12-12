package com.example.live

import android.content.Context
import java.util.Locale

enum class ListeningPatienceMode(
    val key: String,
    val label: String,
    val silenceMs: Long,
    val proSilenceMs: Long
) {
    FULL_CONTEXT("full_context", "Full Context", 650L, 560L),
    BALANCED("balanced", "Balanced", 420L, 380L),
    FAST("fast", "Fast Reply", 320L, 300L);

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

enum class TtsQualityMode(
    val key: String,
    val label: String,
    val modelId: String
) {
    FAST("fast", "Fast (Flash TTS)", "gemini-2.5-flash-preview-tts"),
    PREMIUM("premium", "Premium (Pro TTS)", "gemini-2.5-pro-preview-tts");

    companion object {
        const val FAST_MODEL_ID = "gemini-2.5-flash-preview-tts"
        const val PREMIUM_MODEL_ID = "gemini-2.5-pro-preview-tts"

        fun fromKey(key: String?): TtsQualityMode {
            return entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: FAST
        }
    }
}

enum class VoiceSourceMode(
    val key: String,
    val label: String,
    val description: String
) {
    NATURAL_HD(
        key = "natural_hd",
        label = "Natural HD (Zoya AI)",
        description = "Real human-like Bangla & Banglish female voice"
    ),
    DEVICE_OFFLINE(
        key = "device_offline",
        label = "Offline Device TTS",
        description = "Phone built-in TTS (works offline, sounds robotic)"
    );

    companion object {
        fun fromKey(key: String?): VoiceSourceMode {
            return entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: NATURAL_HD
        }
    }
}

/**
 * Centralizes user name phonetic pronunciation overrides for TTS & Zoya Voice Engine,
 * plus active-listening patience, speech rate, voice source mode, TTS quality engine, and
 * anti-interruption shield settings.
 */
object VoiceConfigManager {
    private const val PREFS_NAME = "ZoyaPrefs"

    const val KEY_USER_NAME = "user_name"
    const val KEY_USER_NAME_PHONETIC = "user_name_phonetic"
    const val KEY_LISTENING_PATIENCE = "zoya_listening_patience"
    const val KEY_ANTI_INTERRUPT_SHIELD = "zoya_anti_interrupt_shield"
    const val KEY_TTS_SPEED_PRESET = "zoya_tts_speed_preset"
    const val KEY_TTS_QUALITY_MODE = "zoya_tts_quality_mode"
    const val KEY_VOICE_SOURCE_MODE = "zoya_voice_source_mode"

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

    fun getTtsQualityMode(context: Context): TtsQualityMode {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TTS_QUALITY_MODE, TtsQualityMode.FAST.key)
        return TtsQualityMode.fromKey(raw)
    }

    fun setTtsQualityMode(context: Context, mode: TtsQualityMode) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TTS_QUALITY_MODE, mode.key)
            .apply()
    }

    fun getVoiceSourceMode(context: Context): VoiceSourceMode {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_VOICE_SOURCE_MODE, VoiceSourceMode.NATURAL_HD.key)
        return VoiceSourceMode.fromKey(raw)
    }

    fun setVoiceSourceMode(context: Context, mode: VoiceSourceMode) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VOICE_SOURCE_MODE, mode.key)
            .apply()
    }
}
