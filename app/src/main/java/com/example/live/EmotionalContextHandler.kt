package com.example.live

import java.util.Calendar

enum class ZoyaPersonality(
    val key: String,
    val label: String,
    val callName: String,
    val description: String
) {
    GIRLFRIEND(
        key = "Girlfriend",
        label = "Girlfriend",
        callName = "Baby",
        description = "Deeply romantic, emotional & affectionate"
    ),
    FRIENDLY(
        key = "Friendly",
        label = "Friendly",
        callName = "Dost",
        description = "Warm, expressive & emotionally caring"
    ),
    PROFESSIONAL(
        key = "Professional",
        label = "Professional",
        callName = "Boss",
        description = "Fast, crisp & clear, no extra emotion"
    ),
    ROCKET(
        key = "Rocket",
        label = "Rocket",
        callName = "Partner",
        description = "Male voice, osthir roast & savage buddy"
    );

    companion object {
        fun fromKey(key: String?): ZoyaPersonality {
            return entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: FRIENDLY
        }
    }
}

enum class ZoyaLanguage(
    val key: String,
    val label: String,
    val promptInstruction: String
) {
    BANGLA(
        key = "Bangla",
        label = "Bangla",
        promptInstruction = "Always reply in natural, fluent Bengali (Bangla)."
    ),
    HINDI(
        key = "Hindi",
        label = "Hindi",
        promptInstruction = "Always reply in natural, fluent Hindi."
    ),
    BANGLISH(
        key = "Banglish",
        label = "Banglish",
        promptInstruction = "Always reply in natural conversational Banglish (Bengali mixed with everyday English words in Roman script/pronunciation)."
    ),
    ENGLISH(
        key = "English",
        label = "English",
        promptInstruction = "Always reply in clear, natural English."
    );

    companion object {
        fun fromKey(key: String?): ZoyaLanguage {
            return entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: BANGLISH
        }
    }
}

enum class EmotionalTone(val label: String) {
    NEUTRAL("Calm & Warm"),
    HAPPY("Happy & Upbeat"),
    SAD("Gentle & Comforting"),
    STRESSED("Soothing & Supportive"),
    TIRED("Soft & Restful"),
    GRATEFUL("Warm & Appreciative")
}

object EmotionalContextHandler {

    fun detectTone(text: String): EmotionalTone {
        val lower = text.lowercase()
        return when {
            listOf(
                "sad", "lonely", "cry", "upset", "hurt", "depressed", "heartbroken",
                "mon kharap", "kosto", "kanna", "ekla", "bhalo lagche na", "valo lagche na",
                "মন খারাপ", "কষ্ট", "কান্না", "একা"
            ).any { lower.contains(it) } -> EmotionalTone.SAD

            listOf(
                "stress", "stressed", "anxious", "worried", "panic", "angry", "frustrated",
                "overwhelmed", "tension", "chap", "rag", "birokto", "hocche na",
                "চাপ", "টেনশন", "বিরক্ত", "রাগ"
            ).any { lower.contains(it) } -> EmotionalTone.STRESSED

            listOf(
                "tired", "exhausted", "sleepy", "drained", "fatigue", "ghum", "klanto",
                "ঘুম", "ক্লান্ত"
            ).any { lower.contains(it) } -> EmotionalTone.TIRED

            listOf(
                "thank", "thanks", "grateful", "appreciate", "love you", "sweet", "best",
                "dhonnobad", "bhalobashi", "valobashi", "mishti",
                "ধন্যবাদ", "ভালোবাসি"
            ).any { lower.contains(it) } -> EmotionalTone.GRATEFUL

            listOf(
                "happy", "excited", "great", "awesome", "amazing", "yay", "won", "celebrate",
                "khushi", "mojar", "darun", "oshadharon", "bhalo lagche", "valo lagche",
                "খুশি", "দারুণ", "অসাধারণ"
            ).any { lower.contains(it) } -> EmotionalTone.HAPPY

            else -> EmotionalTone.NEUTRAL
        }
    }

    fun getTimeOfDayGreetingContext(hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): String {
        return when (hourOfDay) {
            in 5..11 -> "morning (fresh, cheerful, gentle start-of-day energy)"
            in 12..16 -> "afternoon (warm, attentive, helpful midday energy)"
            in 17..20 -> "evening (relaxed, cozy, unwinding energy)"
            else -> "late night (soft-spoken, gentle, mindful of rest)"
        }
    }

    fun getEmpatheticResponseStrategy(tone: EmotionalTone): String {
        return when (tone) {
            EmotionalTone.SAD ->
                "Conditional Strategy [SAD]: Speak softly and tenderly. Validate their feelings first before offering any advice. Let them know you are right here with them."
            EmotionalTone.STRESSED ->
                "Conditional Strategy [STRESSED]: Use a calm, grounding, reassuring tone. Keep sentences uncluttered, help lower their tension, and handle requested tasks smoothly."
            EmotionalTone.TIRED ->
                "Conditional Strategy [TIRED]: Keep your voice soothing, concise, and gentle. Avoid overwhelming them with extra details and encourage them to rest."
            EmotionalTone.HAPPY ->
                "Conditional Strategy [HAPPY]: Match their upbeat, joyful warmth! Celebrate with them genuinely and keep the conversation lively and affectionate."
            EmotionalTone.GRATEFUL ->
                "Conditional Strategy [GRATEFUL]: Respond with heartfelt warmth and sweetness, acknowledging their kindness naturally."
            EmotionalTone.NEUTRAL ->
                "Conditional Strategy [NEUTRAL]: Maintain a warm, friendly, naturally conversational tone like a caring human companion."
        }
    }

    fun enrichTextTurnWithEmotionalContext(
        userText: String,
        detectedTone: EmotionalTone,
        personality: ZoyaPersonality = ZoyaPersonality.FRIENDLY,
        language: ZoyaLanguage = ZoyaLanguage.BANGLISH
    ): String {
        if (personality == ZoyaPersonality.PROFESSIONAL) {
            return "[Mode=PROFESSIONAL; Language=${language.label}; Reply naturally, crisply, and directly.]\n$userText"
        }
        if (personality == ZoyaPersonality.ROCKET) {
            val rocketMoodNote = when (detectedTone) {
                EmotionalTone.SAD, EmotionalTone.STRESSED, EmotionalTone.TIRED ->
                    "User mood=${detectedTone.name}; Drop the harsh roasting and instantly switch into fiercely loyal ride-or-die big-bro energy with a light cheeky chuckle to lift them up."
                EmotionalTone.HAPPY ->
                    "User mood=HAPPY; Hype them up with loud swagger, hilarious comebacks, and wild buddy energy!"
                EmotionalTone.GRATEFUL ->
                    "User mood=GRATEFUL; Act playfully cocky ('Of course I fixed it, I'm a genius') while staying loyal."
                EmotionalTone.NEUTRAL ->
                    "Reply as a loud, street-smart MALE Rocket buddy with osthir-level savage roasting, witty sarcasm, and spicy playful desi slang/gali banter (like 'abey gadha', 'bolod', 'mathamota', 'chagol', 'flarkin idiot'—hilarious & edgy, never hateful or slurs)."
            }
            return "[Mode=ROCKET_MALE; Language=${language.label}; $rocketMoodNote Never sound like a polite robot. Do NOT repeat the user's name in every reply.]\n$userText"
        }
        if (detectedTone == EmotionalTone.NEUTRAL) {
            return "[Mode=${personality.label}; Language=${language.label}; Talk naturally like a real human—do NOT repeat the user's name in every reply.]\n$userText"
        }
        val strategy = getEmpatheticResponseStrategy(detectedTone)
        return "[Mode=${personality.label}; Language=${language.label}; User mood=${detectedTone.name}; $strategy Do NOT repeat the user's name in every sentence.]\n$userText"
    }

    data class VoiceProsodyProfile(
        val speechRate: Float,
        val pitch: Float
    )

    fun resolveProsodyProfile(
        personality: ZoyaPersonality,
        tone: EmotionalTone
    ): VoiceProsodyProfile {
        return when (personality) {
            ZoyaPersonality.PROFESSIONAL -> VoiceProsodyProfile(speechRate = 1.08f, pitch = 1.00f)
            ZoyaPersonality.GIRLFRIEND -> when (tone) {
                EmotionalTone.SAD -> VoiceProsodyProfile(speechRate = 0.94f, pitch = 1.00f)
                EmotionalTone.TIRED -> VoiceProsodyProfile(speechRate = 0.92f, pitch = 0.99f)
                EmotionalTone.STRESSED -> VoiceProsodyProfile(speechRate = 0.96f, pitch = 1.00f)
                EmotionalTone.HAPPY -> VoiceProsodyProfile(speechRate = 1.04f, pitch = 1.04f)
                EmotionalTone.GRATEFUL -> VoiceProsodyProfile(speechRate = 1.00f, pitch = 1.03f)
                EmotionalTone.NEUTRAL -> VoiceProsodyProfile(speechRate = 1.00f, pitch = 1.02f)
            }
            ZoyaPersonality.FRIENDLY -> when (tone) {
                EmotionalTone.SAD -> VoiceProsodyProfile(speechRate = 0.95f, pitch = 1.00f)
                EmotionalTone.TIRED -> VoiceProsodyProfile(speechRate = 0.93f, pitch = 0.99f)
                EmotionalTone.STRESSED -> VoiceProsodyProfile(speechRate = 0.97f, pitch = 1.00f)
                EmotionalTone.HAPPY -> VoiceProsodyProfile(speechRate = 1.05f, pitch = 1.03f)
                EmotionalTone.GRATEFUL -> VoiceProsodyProfile(speechRate = 1.01f, pitch = 1.02f)
                EmotionalTone.NEUTRAL -> VoiceProsodyProfile(speechRate = 1.01f, pitch = 1.01f)
            }
            ZoyaPersonality.ROCKET -> when (tone) {
                EmotionalTone.SAD -> VoiceProsodyProfile(speechRate = 0.98f, pitch = 1.01f)
                EmotionalTone.TIRED -> VoiceProsodyProfile(speechRate = 0.96f, pitch = 1.00f)
                EmotionalTone.STRESSED -> VoiceProsodyProfile(speechRate = 1.01f, pitch = 1.02f)
                EmotionalTone.HAPPY -> VoiceProsodyProfile(speechRate = 1.13f, pitch = 1.09f)
                EmotionalTone.GRATEFUL -> VoiceProsodyProfile(speechRate = 1.07f, pitch = 1.05f)
                EmotionalTone.NEUTRAL -> VoiceProsodyProfile(speechRate = 1.10f, pitch = 1.06f)
            }
        }
    }
}
