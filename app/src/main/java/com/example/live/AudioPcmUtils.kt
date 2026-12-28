package com.example.live

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Shared zero-duplication PCM16 / WAV / Gemini WebSocket / TTS fallback helpers for Zoya's voice pipeline.
 */
object AudioPcmUtils {

    fun wrapPcmAsWav(
        pcmBytes: ByteArray,
        sampleRate: Int = 16000,
        channels: Int = 1,
        bitsPerSample: Int = 16
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataSize = pcmBytes.size
        val totalDataLen = dataSize + 36
        val out = ByteArray(44 + dataSize)
        val header = ByteBuffer.wrap(out, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
        header.put('R'.code.toByte())
        header.put('I'.code.toByte())
        header.put('F'.code.toByte())
        header.put('F'.code.toByte())
        header.putInt(totalDataLen)
        header.put('W'.code.toByte())
        header.put('A'.code.toByte())
        header.put('V'.code.toByte())
        header.put('E'.code.toByte())
        header.put('f'.code.toByte())
        header.put('m'.code.toByte())
        header.put('t'.code.toByte())
        header.put(' '.code.toByte())
        header.putInt(16) // PCM fmt chunk size
        header.putShort(1.toShort()) // AudioFormat = PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort((channels * bitsPerSample / 8).toShort())
        header.putShort(bitsPerSample.toShort())
        header.put('d'.code.toByte())
        header.put('a'.code.toByte())
        header.put('t'.code.toByte())
        header.put('a'.code.toByte())
        header.putInt(dataSize)
        System.arraycopy(pcmBytes, 0, out, 44, dataSize)
        return out
    }

    fun shortsToLittleEndianBytes(
        src: ShortArray,
        length: Int,
        dst: ByteArray,
        dstOffset: Int = 0
    ) {
        var idx = dstOffset
        for (i in 0 until length) {
            val s = src[i].toInt()
            dst[idx] = (s and 0xFF).toByte()
            dst[idx + 1] = (s shr 8).toByte()
            idx += 2
        }
    }

    fun appendShortsLittleEndian(
        out: ByteArrayOutputStream,
        shorts: ShortArray,
        scratch: ByteArray
    ) {
        val needed = shorts.size * 2
        val buf = if (scratch.size >= needed) scratch else ByteArray(needed)
        shortsToLittleEndianBytes(shorts, shorts.size, buf, 0)
        out.write(buf, 0, needed)
    }

    fun stripWavHeaderAndNormalizeTo24kPcm(rawBytes: ByteArray, mimeType: String): ByteArray {
        if (rawBytes.size < 4) return ByteArray(0)
        var sourceSampleRate = parseSampleRateFromMime(mimeType) ?: 24000
        var pcmStart = 0
        var pcmLen = rawBytes.size

        if (rawBytes.size > 44 &&
            rawBytes[0] == 'R'.code.toByte() &&
            rawBytes[1] == 'I'.code.toByte() &&
            rawBytes[2] == 'F'.code.toByte() &&
            rawBytes[3] == 'F'.code.toByte()
        ) {
            runCatching {
                val headerBuf = ByteBuffer.wrap(rawBytes, 0, minOf(rawBytes.size, 64)).order(ByteOrder.LITTLE_ENDIAN)
                val sr = headerBuf.getInt(24)
                if (sr in 8000..48000) {
                    sourceSampleRate = sr
                }
                var pos = 12
                while (pos + 8 <= rawBytes.size) {
                    val id0 = rawBytes[pos].toInt().toChar()
                    val id1 = rawBytes[pos + 1].toInt().toChar()
                    val id2 = rawBytes[pos + 2].toInt().toChar()
                    val id3 = rawBytes[pos + 3].toInt().toChar()
                    val chunkSize = ByteBuffer.wrap(rawBytes, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    val safeSize = chunkSize.coerceAtLeast(0)
                    if (id0 == 'd' && id1 == 'a' && id2 == 't' && id3 == 'a') {
                        pcmStart = pos + 8
                        pcmLen = minOf(safeSize, rawBytes.size - pcmStart).coerceAtLeast(0)
                        break
                    }
                    pos += 8 + safeSize + (safeSize and 1)
                }
            }
        }

        val alignedLen = pcmLen - (pcmLen and 1)
        if (alignedLen <= 0 || pcmStart + alignedLen > rawBytes.size) return ByteArray(0)

        val pcm = if (pcmStart == 0 && alignedLen == rawBytes.size) {
            rawBytes
        } else {
            rawBytes.copyOfRange(pcmStart, pcmStart + alignedLen)
        }

        return if (sourceSampleRate == 24000) {
            pcm
        } else {
            resamplePcm16Mono(pcm, sourceSampleRate, 24000)
        }
    }

    private fun parseSampleRateFromMime(mimeType: String): Int? {
        val m = Regex("rate=(\\d{4,6})", RegexOption.IGNORE_CASE).find(mimeType)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
        return m?.takeIf { it in 8000..48000 }
    }

    fun resamplePcm16Mono(pcmBytes: ByteArray, srcRate: Int, dstRate: Int): ByteArray {
        if (srcRate <= 0 || dstRate <= 0 || srcRate == dstRate || pcmBytes.size < 4) return pcmBytes
        val srcSamples = pcmBytes.size / 2
        val dstSamples = ((srcSamples.toLong() * dstRate) / srcRate).toInt().coerceAtLeast(1)
        val out = ByteArray(dstSamples * 2)
        val ratio = (srcSamples - 1).toDouble() / (dstSamples - 1).coerceAtLeast(1)

        for (i in 0 until dstSamples) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, srcSamples - 1)
            val idx1 = (idx0 + 1).coerceIn(0, srcSamples - 1)
            val frac = srcPos - idx0

            val lo0 = pcmBytes[idx0 * 2].toInt() and 0xFF
            val hi0 = pcmBytes[idx0 * 2 + 1].toInt() shl 8
            val s0 = (hi0 or lo0).toShort().toDouble()

            val lo1 = pcmBytes[idx1 * 2].toInt() and 0xFF
            val hi1 = pcmBytes[idx1 * 2 + 1].toInt() shl 8
            val s1 = (hi1 or lo1).toShort().toDouble()

            val interpolated = (s0 + (s1 - s0) * frac).toInt().coerceIn(-32768, 32767)
            out[i * 2] = (interpolated and 0xFF).toByte()
            out[i * 2 + 1] = (interpolated shr 8).toByte()
        }
        return out
    }

    fun applyTurnStartSoftFadeIn(pcmBytes: ByteArray, sampleRate: Int = 24000) {
        // 5ms fade-in to eliminate initial speaker pop/click without cutting speech attack
        val fadeSamples = minOf((sampleRate * 5) / 1000, pcmBytes.size / 2)
        if (fadeSamples <= 1) return
        val denom = fadeSamples.toFloat()
        for (i in 0 until fadeSamples) {
            val gain = i.toFloat() / denom
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt() shl 8
            val sample = ((hi or lo).toShort() * gain).toInt().coerceIn(-32768, 32767)
            pcmBytes[i * 2] = (sample and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = (sample shr 8).toByte()
        }
    }

    /**
     * Applies clean software gain with soft peak limiting for loudspeaker clarity without
     * attaching hardware LoudnessEnhancer effects that can glitch or stutter on some OEM HALs.
     */
    fun applySoftSpeakerBoost(pcmBytes: ByteArray, gain: Float = 1.18f) {
        if (gain <= 1.01f || pcmBytes.size < 2) return
        var i = 0
        while (i + 1 < pcmBytes.size) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt() shl 8
            val amplified = (hi or lo).toShort().toFloat() * gain
            val limited = when {
                amplified > 27000f -> 27000f + ((amplified - 27000f) * 0.30f).coerceAtMost(5600f)
                amplified < -27000f -> -27000f - ((-amplified - 27000f) * 0.30f).coerceAtMost(5600f)
                else -> amplified
            }
            val sample = limited.toInt().coerceIn(-32768, 32767)
            pcmBytes[i] = (sample and 0xFF).toByte()
            pcmBytes[i + 1] = (sample shr 8).toByte()
            i += 2
        }
    }

    /**
     * Computes normalized 0..1 visual meter amplitude from 16-bit little-endian PCM bytes.
     */
    fun computePcm16BytesLevel(
        pcmBytes: ByteArray,
        offset: Int = 0,
        length: Int = pcmBytes.size - offset
    ): Float {
        if (length < 2 || offset < 0 || offset + length > pcmBytes.size) return 0f
        var sumSq = 0.0
        var samples = 0
        var i = offset
        val end = offset + length - 1
        val step = if (length > 1024) 4 else 2 // Fast stride=2 samples on larger playback chunks
        while (i < end) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt() shl 8
            val sample = (hi or lo).toShort().toDouble()
            sumSq += sample * sample
            samples++
            i += step
        }
        if (samples == 0) return 0f
        val rms = sqrt(sumSq / samples)
        return ((ln(1.0 + rms / 100.0) / ln(1.0 + 5500.0 / 100.0)).toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Cleans Markdown, bracketed stage directions, links, and emojis so speech sounds natural
     * in Bangla, Banglish, and English without robotic artifact pronunciation.
     */
    fun sanitizeTextForSpeech(rawText: String): String {
        var s = rawText
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("`([^`]*)`"), "$1")
            .replace(Regex("\\[[^\\]]{1,48}]"), " ")
            .replace(Regex("\\*\\*([^*]*)\\*\\*"), "$1")
            .replace(Regex("\\*([^*]*)\\*"), "$1")
            .replace(Regex("(^|\\s)#{1,6}\\s*"), "$1")
            .replace(Regex("https?://([^/\\s]+)\\S*"), "$1")
            .replace(Regex("[•▪◦]"), ", ")
            .replace(Regex("[*_~<>|]"), " ")
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val charCount = Character.charCount(cp)
            val isEmojiBlock = cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF
            if (!isEmojiBlock) {
                sb.appendCodePoint(cp)
            } else {
                sb.append(' ')
            }
            i += charCount
        }
        s = sb.toString()
            .replace(Regex("\\s+"), " ")
            .trim()
        return s
    }

    fun containsBengaliScript(text: String): Boolean = text.any { it in '\u0980'..'\u09FF' }

    fun containsDevanagariScript(text: String): Boolean = text.any { it in '\u0900'..'\u097F' }

    /**
     * Converts Bengali Unicode text into speakable Banglish Latin text when the device
     * lacks an installed offline Bengali TTS voice pack, preventing silent English-TTS skips.
     */
    fun transliterateBengaliForSpeech(input: String): String {
        if (!containsBengaliScript(input)) return input
        val independentVowels = mapOf(
            'অ' to "o", 'আ' to "aa", 'ই' to "i", 'ঈ' to "ee",
            'উ' to "u", 'ঊ' to "oo", 'ঋ' to "ri",
            'এ' to "e", 'ঐ' to "oi", 'ও' to "o", 'ঔ' to "ou"
        )
        val vowelSigns = mapOf(
            'া' to "a", 'ি' to "i", 'ী' to "ee",
            'ু' to "u", 'ূ' to "oo", 'ৃ' to "ri",
            'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou"
        )
        val consonants = mapOf(
            'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gh", 'ঙ' to "ng",
            'চ' to "ch", 'ছ' to "chh", 'জ' to "j", 'ঝ' to "jh", 'ঞ' to "n",
            'ট' to "t", 'ঠ' to "th", 'ড' to "d", 'ঢ' to "dh", 'ণ' to "n",
            'ত' to "t", 'থ' to "th", 'দ' to "d", 'ধ' to "dh", 'ন' to "n",
            'প' to "p", 'ফ' to "f", 'ব' to "b", 'ভ' to "bh", 'ম' to "m",
            'য' to "j", 'য়' to "y", 'র' to "r", 'ড়' to "r", 'ঢ়' to "rh",
            'ল' to "l", 'শ' to "sh", 'ষ' to "sh", 'স' to "s", 'হ' to "h",
            'ৎ' to "t"
        )
        val digits = mapOf(
            '০' to '0', '১' to '1', '২' to '2', '৩' to '3', '৪' to '4',
            '৫' to '5', '৬' to '6', '৭' to '7', '৮' to '8', '৯' to '9'
        )

        val out = StringBuilder(input.length * 2)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            val next = if (i + 1 < input.length) input[i + 1] else '\u0000'
            when {
                ch in digits -> out.append(digits[ch])
                ch == '।' -> out.append('.')
                ch == 'ং' -> out.append("ng")
                ch == 'ঃ' -> out.append("h")
                ch == 'ঁ' -> {} // nasalization silent in Latin TTS
                ch == '্' -> {
                    if (next == 'য') {
                        out.append('y')
                        i++
                    }
                }
                ch in independentVowels -> out.append(independentVowels[ch])
                ch in vowelSigns -> out.append(vowelSigns[ch])
                ch in consonants -> {
                    val mapped = consonants[ch].orEmpty()
                    out.append(mapped)
                    val nextIsSignOrVirama = next in vowelSigns || next == '্' || next == 'ং' || next == 'ঁ'
                    if (!nextIsSignOrVirama && (next in consonants || next in independentVowels)) {
                        out.append('o')
                    }
                }
                else -> out.append(ch)
            }
            i++
        }
        return out.toString()
            .replace("জোয়া", "Zoya")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun isVoiceActuallyPlayableOffline(v: android.speech.tts.Voice): Boolean {
        if (v.isNetworkConnectionRequired) return false
        val features = runCatching { v.features }.getOrNull().orEmpty()
        return android.speech.tts.TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features
    }

    fun resolveDeviceTtsLocaleAndText(
        tts: TextToSpeech,
        langKey: ZoyaLanguage,
        cleanDefault: String,
        cleanBengali: String? = null,
        cleanEnglish: String? = null
    ): Pair<Locale, String> {
        val availableVoices = runCatching { tts.voices }.getOrNull().orEmpty()

        fun isLocalePlayable(loc: Locale): Boolean {
            val avail = runCatching { tts.isLanguageAvailable(loc) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (avail < TextToSpeech.LANG_AVAILABLE) return false
            if (availableVoices.isEmpty()) return true
            val matching = availableVoices.filter { v ->
                v.locale.language.equals(loc.language, ignoreCase = true) &&
                    (loc.country.isEmpty() || v.locale.country.isEmpty() || v.locale.country.equals(loc.country, ignoreCase = true))
            }
            if (matching.isEmpty()) return true
            return matching.any { isVoiceActuallyPlayableOffline(it) }
        }

        fun firstPlayable(vararg candidates: Locale): Locale? {
            for (loc in candidates) {
                if (isLocalePlayable(loc)) return loc
            }
            return null
        }

        val bnCandidateText = when {
            !cleanBengali.isNullOrEmpty() -> cleanBengali
            containsBengaliScript(cleanDefault) -> cleanDefault
            else -> null
        }
        val rawEnCandidate = cleanEnglish ?: cleanDefault
        val bnLocale = firstPlayable(Locale("bn", "BD"), Locale("bn", "IN"), Locale("bn"))
        val hiLocale = firstPlayable(Locale("hi", "IN"), Locale("hi"))
        val banglishLocale = firstPlayable(Locale("en", "IN"), Locale.US, Locale.getDefault()) ?: Locale.US
        val englishLocale = firstPlayable(Locale.US, Locale("en", "IN"), Locale.getDefault()) ?: Locale.US

        fun speakableLatin(text: String): String {
            return if (containsBengaliScript(text)) transliterateBengaliForSpeech(text) else text
        }

        val defaultHasBengali = containsBengaliScript(cleanDefault)
        val defaultHasHindi = containsDevanagariScript(cleanDefault)

        return when {
            langKey == ZoyaLanguage.BANGLA -> {
                if (bnCandidateText != null && bnLocale != null) {
                    bnLocale to bnCandidateText
                } else {
                    banglishLocale to speakableLatin(rawEnCandidate)
                }
            }
            langKey == ZoyaLanguage.HINDI || defaultHasHindi -> {
                if (defaultHasBengali && bnCandidateText != null && bnLocale != null) {
                    bnLocale to bnCandidateText
                } else if (hiLocale != null && !containsBengaliScript(cleanDefault)) {
                    hiLocale to cleanDefault
                } else {
                    banglishLocale to speakableLatin(rawEnCandidate)
                }
            }
            langKey == ZoyaLanguage.ENGLISH -> {
                if (defaultHasBengali && bnCandidateText != null && bnLocale != null) {
                    bnLocale to bnCandidateText
                } else {
                    englishLocale to speakableLatin(rawEnCandidate)
                }
            }
            else -> {
                if (bnCandidateText != null && bnLocale != null) {
                    bnLocale to bnCandidateText
                } else {
                    banglishLocale to speakableLatin(rawEnCandidate)
                }
            }
        }
    }

    private val femaleVoiceTokens = listOf(
        "female", "-f-", "_f_", "sfg", "tpf", "tpc", "iob", "ena", "enc", "ban", "bnb", "woman", "girl"
    )
    private val maleVoiceTokens = listOf(
        "male", "-m-", "_m_", "iom", "iol", "tpd", "sfb", "enb", "end", "man", "boy"
    )

    fun isGoogleTtsInstalled(context: Context): Boolean {
        return runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo("com.google.android.tts", 0)
            true
        }.getOrDefault(false)
    }

    /**
     * Initializes TextToSpeech preferring Google Speech Services (`com.google.android.tts`) when
     * installed (to avoid robotic AOSP Pico/eSpeak voices on phones & emulators), automatically
     * falling back to the system default TTS engine if unavailable.
     */
    fun createPreferredTextToSpeech(
        context: Context,
        onReady: (tts: TextToSpeech?, success: Boolean) -> Unit
    ): TextToSpeech {
        val appCtx = context.applicationContext
        val preferGoogle = isGoogleTtsInstalled(appCtx)
        var primaryRef: TextToSpeech? = null
        val fallbackHolder = java.util.concurrent.atomic.AtomicReference<TextToSpeech?>(null)

        val listener = TextToSpeech.OnInitListener { status ->
            val current = primaryRef
            if (status == TextToSpeech.SUCCESS && current != null) {
                onReady(current, true)
                return@OnInitListener
            }
            runCatching { current?.shutdown() }
            if (preferGoogle) {
                var defaultRef: TextToSpeech? = null
                defaultRef = TextToSpeech(appCtx) { fbStatus ->
                    val fbTts = defaultRef
                    if (fbStatus == TextToSpeech.SUCCESS && fbTts != null) {
                        onReady(fbTts, true)
                    } else {
                        runCatching { fbTts?.shutdown() }
                        onReady(null, false)
                    }
                }
                fallbackHolder.set(defaultRef)
            } else {
                onReady(null, false)
            }
        }

        primaryRef = if (preferGoogle) {
            TextToSpeech(appCtx, listener, "com.google.android.tts")
        } else {
            TextToSpeech(appCtx, listener)
        }
        return primaryRef
    }

    private fun scoreFemaleOfflineVoice(v: android.speech.tts.Voice, targetLocale: Locale): Int {
        if (!isVoiceActuallyPlayableOffline(v)) return Int.MIN_VALUE
        if (!v.locale.language.equals(targetLocale.language, ignoreCase = true)) return Int.MIN_VALUE

        val lowerName = v.name.lowercase(Locale.ROOT)
        val isExplicitMale = maleVoiceTokens.any { token ->
            if (token == "male") {
                lowerName.contains("male") && !lowerName.contains("female")
            } else {
                lowerName.contains(token)
            }
        }
        val isFemale = femaleVoiceTokens.any { lowerName.contains(it) }

        var score = 0
        if (targetLocale.country.isEmpty() || v.locale.country.equals(targetLocale.country, ignoreCase = true)) {
            score += 400
        }
        if (isFemale) score += 1000
        if (isExplicitMale) score -= 900
        if (lowerName.contains("espeak") || lowerName.contains("pico")) score -= 2000
        if (lowerName.contains("network") && !v.isNetworkConnectionRequired) score += 120
        score += when {
            v.quality >= android.speech.tts.Voice.QUALITY_VERY_HIGH -> 400
            v.quality >= android.speech.tts.Voice.QUALITY_HIGH -> 250
            v.quality >= android.speech.tts.Voice.QUALITY_NORMAL -> 100
            else -> 0
        }
        if (v.latency <= android.speech.tts.Voice.LATENCY_NORMAL) {
            score += 40
        }
        return score
    }

    private fun scoreMaleOfflineVoice(v: android.speech.tts.Voice, targetLocale: Locale): Int {
        if (!isVoiceActuallyPlayableOffline(v)) return Int.MIN_VALUE
        if (!v.locale.language.equals(targetLocale.language, ignoreCase = true)) return Int.MIN_VALUE

        val lowerName = v.name.lowercase(Locale.ROOT)
        val isExplicitMale = maleVoiceTokens.any { token ->
            if (token == "male") {
                lowerName.contains("male") && !lowerName.contains("female")
            } else {
                lowerName.contains(token)
            }
        }
        val isFemale = femaleVoiceTokens.any { lowerName.contains(it) }

        var score = 0
        if (targetLocale.country.isEmpty() || v.locale.country.equals(targetLocale.country, ignoreCase = true)) {
            score += 400
        }
        if (isExplicitMale) score += 1000
        if (isFemale) score -= 900
        if (lowerName.contains("espeak") || lowerName.contains("pico")) score -= 2000
        if (lowerName.contains("network") && !v.isNetworkConnectionRequired) score += 120
        score += when {
            v.quality >= android.speech.tts.Voice.QUALITY_VERY_HIGH -> 400
            v.quality >= android.speech.tts.Voice.QUALITY_HIGH -> 250
            v.quality >= android.speech.tts.Voice.QUALITY_NORMAL -> 100
            else -> 0
        }
        if (v.latency <= android.speech.tts.Voice.LATENCY_NORMAL) {
            score += 40
        }
        return score
    }

    fun configureDeviceTtsVoiceAndTone(
        context: Context,
        tts: TextToSpeech,
        locale: Locale,
        voiceOption: ZoyaVoiceOption? = null
    ) {
        val langResult = runCatching { tts.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (langResult < TextToSpeech.LANG_AVAILABLE) {
            val usRes = runCatching { tts.setLanguage(Locale.US) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (usRes < TextToSpeech.LANG_AVAILABLE) {
                runCatching { tts.setLanguage(Locale.getDefault()) }
            }
        }

        val selectedVoice = voiceOption ?: run {
            val prefs = context.applicationContext.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
            val rawName = prefs.getString("voice_name", null)?.trim()?.ifEmpty { null }
                ?: prefs.getString("selected_voice", "Aoede")?.trim()?.ifEmpty { "Aoede" }
                ?: "Aoede"
            ZoyaVoices.findByVoiceName(rawName)
        }
        // Keep fallback device TTS pitch close to 1.0 to avoid synthetic formant robot distortion
        val pitch = selectedVoice.devicePitch.coerceIn(0.92f, 1.06f)
        val speed = (VoiceConfigManager.getTtsRateMultiplier(context) * selectedVoice.deviceRateFactor)
            .coerceIn(0.88f, 1.15f)
        tts.setPitch(pitch)
        tts.setSpeechRate(speed)

        // Pick highest-quality installed offline voice matching male/female persona for the active locale
        runCatching {
            val activeLocale = tts.voice?.locale ?: locale
            val bestVoice = tts.voices
                ?.mapNotNull { v ->
                    val s = if (selectedVoice.isMaleVoice) {
                        scoreMaleOfflineVoice(v, activeLocale)
                    } else {
                        scoreFemaleOfflineVoice(v, activeLocale)
                    }
                    if (s > Int.MIN_VALUE) v to s else null
                }
                ?.maxByOrNull { it.second }
                ?.first
            if (bestVoice != null) {
                tts.voice = bestVoice
            }
        }
    }

    /**
     * One-shot on-device TextToSpeech helper for voice previews, onboarding guides,
     * and standalone spoken alerts.
     */
    fun speakOneShotTts(
        context: Context,
        text: String,
        bengaliText: String? = null,
        englishText: String? = null,
        voiceName: String? = null,
        customPitch: Float? = null,
        customRate: Float? = null,
        isMaleOverride: Boolean? = null,
        onTtsCreated: (TextToSpeech) -> Unit = {},
        onStarted: () -> Unit = {},
        onFinished: () -> Unit = {}
    ): TextToSpeech? {
        val appCtx = context.applicationContext
        val cleanDefault = VoiceConfigManager.applyPhoneticNameToTtsText(
            appCtx,
            sanitizeTextForSpeech(text)
        )
        val cleanBengali = bengaliText?.trim()?.takeIf { it.isNotEmpty() }?.let {
            VoiceConfigManager.applyPhoneticNameToTtsText(appCtx, sanitizeTextForSpeech(it))
        }
        val cleanEnglish = englishText?.trim()?.takeIf { it.isNotEmpty() }?.let {
            VoiceConfigManager.applyPhoneticNameToTtsText(appCtx, sanitizeTextForSpeech(it))
        }
        if (cleanDefault.isEmpty() && cleanBengali.isNullOrEmpty() && cleanEnglish.isNullOrEmpty()) {
            onFinished()
            return null
        }

        val utteranceId = "zoya_tts_${UUID.randomUUID()}"
        val finishedOnce = java.util.concurrent.atomic.AtomicBoolean(false)
        fun notifyFinishedOnce(ttsToShutdown: TextToSpeech?) {
            if (finishedOnce.compareAndSet(false, true)) {
                runCatching { ttsToShutdown?.shutdown() }
                onFinished()
            }
        }

        val directRef = java.util.concurrent.atomic.AtomicReference<TextToSpeech?>(null)
        val initBlock = {
            val created = createPreferredTextToSpeech(appCtx) { tts, ok ->
                if (!ok || tts == null) {
                    android.util.Log.e("ZoyaDeviceTts", "One-shot TextToSpeech init failed across available engines")
                    notifyFinishedOnce(tts)
                    return@createPreferredTextToSpeech
                }
                directRef.set(tts)
                onTtsCreated(tts)
                runCatching {
                    tts.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    val prefs = appCtx.getSharedPreferences("ZoyaPrefs", Context.MODE_PRIVATE)
                    val langKey = ZoyaLanguage.fromKey(prefs.getString("preferred_language", null))
                    val (chosenLocale, chosenText) = resolveDeviceTtsLocaleAndText(
                        tts = tts,
                        langKey = langKey,
                        cleanDefault = cleanDefault,
                        cleanBengali = cleanBengali,
                        cleanEnglish = cleanEnglish
                    )
                    val baseOpt = voiceName?.let { ZoyaVoices.findByVoiceName(it) }
                    val voiceOpt = if (customPitch != null || customRate != null || isMaleOverride != null) {
                        val base = baseOpt ?: ZoyaVoices.all.first()
                        base.copy(
                            devicePitch = customPitch ?: base.devicePitch,
                            deviceRateFactor = customRate ?: base.deviceRateFactor,
                            isMaleVoice = isMaleOverride ?: base.isMaleVoice
                        )
                    } else {
                        baseOpt
                    }
                    configureDeviceTtsVoiceAndTone(appCtx, tts, chosenLocale, voiceOpt)

                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {
                            onStarted()
                        }

                        override fun onDone(id: String?) {
                            notifyFinishedOnce(tts)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) {
                            android.util.Log.w("ZoyaDeviceTts", "One-shot TTS playback error")
                            notifyFinishedOnce(tts)
                        }

                        override fun onError(id: String?, errorCode: Int) {
                            android.util.Log.w("ZoyaDeviceTts", "One-shot TTS playback errorCode=$errorCode")
                            notifyFinishedOnce(tts)
                        }
                    })

                    val params = Bundle().apply {
                        putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                    }
                    val res = tts.speak(chosenText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                    if (res != TextToSpeech.SUCCESS) {
                        android.util.Log.w("ZoyaDeviceTts", "One-shot tts.speak returned $res")
                        notifyFinishedOnce(tts)
                    }
                }.onFailure { err ->
                    android.util.Log.e("ZoyaDeviceTts", "One-shot TTS failure: ${err.message}", err)
                    notifyFinishedOnce(tts)
                }
            }
            directRef.set(created)
            onTtsCreated(created)
        }

        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            initBlock()
        } else {
            android.os.Handler(android.os.Looper.getMainLooper()).post(initBlock)
        }
        return directRef.get()
    }

    fun buildGeminiBidiWebSocketRequest(versionPath: String, apiKey: String): Request {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        val baseUrl =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.$versionPath.GenerativeService.BidiGenerateContent"
        val url = if (VoicePreviewPlayer.isAqApiKey(cleanedKey)) {
            baseUrl
        } else {
            "$baseUrl?key=$cleanedKey"
        }
        return Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanedKey)
            .build()
    }

    fun buildGeminiRestStreamRequest(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String
    ): Request {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        val url = when {
            endpointMode == "vertex" ->
                "https://aiplatform.googleapis.com/v1beta1/publishers/google/models/$modelId:streamGenerateContent?alt=sse"
            VoicePreviewPlayer.isAqApiKey(cleanedKey) ->
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:streamGenerateContent?alt=sse"
            else ->
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:streamGenerateContent?alt=sse&key=$cleanedKey"
        }
        return Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanedKey)
            .header("Accept", "text/event-stream")
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    fun buildGeminiRestGenerateRequest(
        endpointMode: String,
        modelId: String,
        apiKey: String,
        jsonBody: String
    ): Request {
        val cleanedKey = VoicePreviewPlayer.sanitizeApiKey(apiKey)
        val url = when {
            endpointMode == "vertex" ->
                "https://aiplatform.googleapis.com/v1beta1/publishers/google/models/$modelId:generateContent"
            VoicePreviewPlayer.isAqApiKey(cleanedKey) ->
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"
            else ->
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$cleanedKey"
        }
        return Request.Builder()
            .url(url)
            .header("x-goog-api-key", cleanedKey)
            .header("Accept", "application/json")
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }
}
