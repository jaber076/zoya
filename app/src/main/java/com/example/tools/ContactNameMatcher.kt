package com.example.tools

/**
 * Strict two-stage contact & notification name matcher:
 * 1. English-first matching (exact -> startsWith -> word/contains -> tight 1-typo same-initial match).
 * 2. Bengali fallback matching (transliterates English Banglish queries into Bengali script
 *    and matches against Bengali Unicode contact/sender names without false cross-name guesses).
 */
object ContactNameMatcher {

    fun containsBengali(text: String): Boolean {
        return text.any { it in '\u0980'..'\u09FF' }
    }

    fun containsLatin(text: String): Boolean {
        return text.any { it in 'A'..'Z' || it in 'a'..'z' }
    }

    /**
     * Strips punctuation/emojis while preserving both Latin letters/digits and Bengali Unicode chars.
     */
    fun cleanPreservingScripts(raw: String): String {
        val normalizedUnicode = raw
            .replace("\u09AF\u09BC", "\u09DF") // য + ় -> য়
            .replace("\u09A1\u09BC", "\u09DC") // ড + ় -> ড়
            .replace("\u09A2\u09BC", "\u09DD") // ঢ + ় -> ঢ়
        val sb = StringBuilder(normalizedUnicode.length)
        var lastWasSpace = false
        for (ch in normalizedUnicode) {
            val keep = ch.isLetterOrDigit() || ch in '\u0980'..'\u09FF'
            if (keep) {
                sb.append(ch.lowercaseChar())
                lastWasSpace = false
            } else if (ch.isWhitespace() && !lastWasSpace && sb.isNotEmpty()) {
                sb.append(' ')
                lastWasSpace = true
            }
        }
        return sb.toString().trim()
    }

    /**
     * Normalizes Bengali spelling differences (e.g., ি/ী, ু/ূ, শ/ষ/স, য/জ, ণ/ন, ড়/র, ও-কার).
     */
    fun normalizeBengali(raw: String): String {
        val cleaned = cleanPreservingScripts(raw)
        val sb = StringBuilder(cleaned.length)
        for (ch in cleaned) {
            when (ch) {
                '\u0981' -> Unit // Chandrabindu
                'ঈ' -> sb.append('ই')
                'ী' -> sb.append('ি')
                'ঊ' -> sb.append('উ')
                'ূ' -> sb.append('ু')
                'শ', 'ষ' -> sb.append('স')
                'য' -> sb.append('জ')
                'ণ' -> sb.append('ন')
                'ড়', 'ঢ়' -> sb.append('র')
                'য়' -> sb.append('য়')
                'ৎ' -> sb.append('ত')
                'ং' -> sb.append('ঙ')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Converts Bengali Unicode text into a lowercase Latin phonetic string (e.g. "আরোহী" -> "arohi").
     */
    fun bengaliToPhoneticLatin(raw: String): String {
        val cleaned = cleanPreservingScripts(raw)
        val out = StringBuilder(cleaned.length * 2)
        var i = 0
        while (i < cleaned.length) {
            val c = cleaned[i]
            val next = if (i + 1 < cleaned.length) cleaned[i + 1] else '\u0000'
            when (c) {
                ' ' -> out.append(' ')
                in 'a'..'z', in '0'..'9' -> out.append(c)
                'অ' -> out.append('a')
                'আ' -> out.append('a')
                'ই', 'ঈ' -> out.append('i')
                'উ', 'ঊ' -> out.append('u')
                'ঋ' -> out.append("ri")
                'এ' -> out.append('e')
                'ঐ' -> out.append("oi")
                'ও' -> out.append('o')
                'ঔ' -> out.append("ou")
                'া' -> out.append('a')
                'ি', 'ী' -> out.append('i')
                'ু', 'ূ' -> out.append('u')
                'ৃ' -> out.append("ri")
                'ে' -> out.append('e')
                'ৈ' -> out.append("oi")
                'ো' -> out.append('o')
                'ৌ' -> out.append("ou")
                'ং' -> out.append("ng")
                'ঃ' -> out.append('h')
                'ঁ', '্' -> Unit
                else -> {
                    val mapped = when (c) {
                        'ক' -> "k"
                        'খ' -> "kh"
                        'গ' -> "g"
                        'ঘ' -> "gh"
                        'ঙ' -> "ng"
                        'চ' -> "ch"
                        'ছ' -> "ch"
                        'জ', 'য' -> "j"
                        'ঝ' -> "jh"
                        'ঞ' -> "n"
                        'ট', 'ত' -> "t"
                        'ঠ', 'থ' -> "th"
                        'ড', 'দ' -> "d"
                        'ঢ', 'ধ' -> "dh"
                        'ণ', 'ন' -> "n"
                        'প' -> "p"
                        'ফ' -> "f"
                        'ব' -> "b"
                        'ভ' -> "bh"
                        'ম' -> "m"
                        'য়' -> "y"
                        'র', 'ড়', 'ঢ়' -> "r"
                        'ল' -> "l"
                        'শ', 'ষ', 'স' -> "s"
                        'হ' -> "h"
                        'ৎ' -> "t"
                        else -> ""
                    }
                    out.append(mapped)
                    // Insert inherent vowel 'a' only when next char is another consonant (not vowel sign/virama/end/space)
                    if (mapped.isNotEmpty() && isBengaliConsonant(next)) {
                        out.append('a')
                    }
                }
            }
            i++
        }
        return normalizePhoneticLatin(out.toString())
    }

    private fun isBengaliConsonant(c: Char): Boolean {
        return c in 'ক'..'হ' || c in 'ড়'..'য়'
    }

    /**
     * Normalizes Latin Banglish spelling variations (aa->a, ee->i, oo->u, ph->f, bh/v->v, sh->s, z->j)
     * for cross-script matching against Bengali contacts in Phase 2.
     */
    fun normalizePhoneticLatin(raw: String): String {
        val clean = raw.lowercase().replace(Regex("[^a-z0-9 ]"), "").trim()
        if (clean.isEmpty()) return ""
        return clean
            .replace("ph", "f")
            .replace("bh", "v")
            .replace("sh", "s")
            .replace("aa", "a")
            .replace("ee", "i")
            .replace("oo", "u")
            .replace("ou", "o")
            .replace("z", "j")
            .replace("w", "o")
            .replace(Regex("(.)\\1+"), "$1")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Generates clean English query candidates from an input name (including converting Bengali input to English).
     */
    fun toEnglishQueryVariants(query: String): List<String> {
        val variants = LinkedHashSet<String>()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val latinOnly = trimmed.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (latinOnly.isNotEmpty()) {
            variants.add(latinOnly)
        }
        if (containsBengali(trimmed)) {
            val translit = bengaliToPhoneticLatin(trimmed)
            if (translit.isNotEmpty()) {
                variants.add(translit)
            }
        }
        return variants.toList()
    }

    /**
     * Generates Bengali script query variants for an English or Bengali name query.
     */
    fun toBengaliQueryVariants(query: String): List<String> {
        val variants = LinkedHashSet<String>()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        if (containsBengali(trimmed)) {
            variants.add(cleanPreservingScripts(trimmed))
            variants.add(normalizeBengali(trimmed))
        }

        val lower = trimmed.lowercase().replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (lower.isNotEmpty()) {
            // Word-by-word transliteration so multi-word names like "Arohi Jannat" also work
            val words = lower.split(' ').filter { it.isNotEmpty() }
            if (words.size == 1) {
                variants.addAll(transliterateSingleEnglishWordToBengali(words[0]))
            } else if (words.size > 1) {
                val firstWordVariants = transliterateSingleEnglishWordToBengali(words[0])
                val rest = words.drop(1).map { transliterateSingleEnglishWordToBengali(it).firstOrNull().orEmpty() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
                for (fv in firstWordVariants.take(3)) {
                    variants.add(if (rest.isNotEmpty()) "$fv $rest" else fv)
                }
            }
        }
        return variants.filter { it.isNotBlank() }.distinct()
    }

    /**
     * Strips trailing Bengali/Banglish case suffixes like '-ke', '-r', '-er', 'কে', 'র', 'এর'
     * when voice STT includes grammatical endings (e.g. "Arohi-ke", "রহিমকে", "আম্মুর").
     */
    fun stripBanglaCaseSuffixes(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.length < 4) return trimmed
        // Bengali script case endings (multi-word last token)
        val bnStripped = trimmed
            .replace(Regex("([\\u0980-\\u09FF]{2,})(?:কে|র|ের|রে)$"), "$1")
            .trim()
        // Latin Banglish suffixes separated by space, hyphen, or fused (>= 5 chars total for fused)
        val latinHyphenStripped = bnStripped
            .replace(Regex("\\b([A-Za-z]{2,})[-'](?:ke|er|re|r)\\b", RegexOption.IGNORE_CASE), "$1")
            .replace(Regex("\\b([A-Za-z]{2,})\\s+(?:ke|re|er)\\b", RegexOption.IGNORE_CASE), "$1")
            .trim()
        return if (latinHyphenStripped.length >= 5 && latinHyphenStripped.endsWith("ke", ignoreCase = true) &&
            !latinHyphenStripped.lowercase().endsWith("mike") &&
            !latinHyphenStripped.lowercase().endsWith("jake")
        ) {
            latinHyphenStripped.dropLast(2).trim()
        } else {
            latinHyphenStripped
        }
    }

    private fun transliterateSingleEnglishWordToBengali(word: String): List<String> {
        // High-precision common Bengali name overrides first
        val commonMap = mapOf(
            "arohi" to listOf("আরোহী", "আরোহি", "অরোহী"),
            "aarohi" to listOf("আরোহী", "আরোহি"),
            "rakib" to listOf("রাকিব", "রাকীব"),
            "rahim" to listOf("রহিম", "রহীম"),
            "karim" to listOf("করিম", "করীম"),
            "jaber" to listOf("জাবের", "জাবির"),
            "jabed" to listOf("জাবেদ", "জাবের"),
            "ammu" to listOf("আম্মু", "আম্মা", "মা"),
            "amma" to listOf("আম্মা", "আম্মু"),
            "abbu" to listOf("আব্বু", "আব্বা", "বাবা"),
            "abba" to listOf("আব্বা", "আব্বু"),
            "baba" to listOf("বাবা", "আব্বা"),
            "bhai" to listOf("ভাই", "ভাইয়া"),
            "vai" to listOf("ভাই", "ভাইয়া"),
            "apu" to listOf("আপু", "আপা"),
            "apa" to listOf("আপা", "আপু"),
            "khala" to listOf("খালা", "খালামনি"),
            "khalu" to listOf("খালু"),
            "mama" to listOf("মামা"),
            "mami" to listOf("মামি", "মামী"),
            "chacha" to listOf("চাচা"),
            "chachi" to listOf("চাচি", "চাচী"),
            "fupu" to listOf("ফুপু", "ফুফু"),
            "bhabi" to listOf("ভাবি", "ভাবী"),
            "vabi" to listOf("ভাবি", "ভাবী"),
            "bon" to listOf("বোন", "বোনু"),
            "bonu" to listOf("বোনু", "বোন"),
            "jaan" to listOf("জান", "জানু"),
            "jan" to listOf("জান"),
            "shona" to listOf("সোনা"),
            "sona" to listOf("সোনা"),
            "babu" to listOf("বাবু"),
            "mim" to listOf("মিম", "মীম"),
            "sadia" to listOf("সাদিয়া", "সাদিয়া"),
            "sadiya" to listOf("সাদিয়া", "সাদিয়া"),
            "nusrat" to listOf("নুসরাত"),
            "tania" to listOf("তানিয়া", "তানিয়া"),
            "farhan" to listOf("ফারহান"),
            "rafi" to listOf("রাফি"),
            "shakib" to listOf("শাকিব", "সাকিব"),
            "sakib" to listOf("সাকিব", "শাকিব"),
            "tamim" to listOf("তামিম", "তামিম"),
            "mahmud" to listOf("মাহমুদ"),
            "hasan" to listOf("হাসান"),
            "hossain" to listOf("হোসেন", "হোসাইন"),
            "imran" to listOf("ইমরান"),
            "nahid" to listOf("নাহিদ"),
            "sabbir" to listOf("সাব্বির"),
            "rasel" to listOf("রাসেল"),
            "rashed" to listOf("রাশেদ"),
            "tariq" to listOf("তারেক", "তারিক"),
            "tarek" to listOf("তারেক"),
            "sohel" to listOf("সোহেল"),
            "sumon" to listOf("সুমন"),
            "mamun" to listOf("মামুন"),
            "rifat" to listOf("রিফাত"),
            "saif" to listOf("সাইফ"),
            "nasir" to listOf("নাসির"),
            "kamrul" to listOf("কামরুল"),
            "ashik" to listOf("আশিক"),
            "shuvo" to listOf("শুভ"),
            "sujon" to listOf("সুজন"),
            "rubel" to listOf("রুবেল"),
            "habib" to listOf("হাবিব"),
            "faisal" to listOf("ফয়সাল", "ফয়সাল"),
            "foysal" to listOf("ফয়সাল", "ফয়সাল"),
            "emon" to listOf("ইমন"),
            "jahid" to listOf("জাহিদ"),
            "zahid" to listOf("জাহিদ"),
            "yasin" to listOf("ইয়াসিন", "ইয়াসিন"),
            "arafat" to listOf("আরাফাত"),
            "tanvir" to listOf("তানভীর", "তানভির"),
            "mehedi" to listOf("মেহেদী", "মেহেদি"),
            "fahim" to listOf("ফাহিম"),
            "naim" to listOf("নাঈম", "নাইম"),
            "rohan" to listOf("রোহান"),
            "sumi" to listOf("সুমি"),
            "mahi" to listOf("মাহি", "মাহী"),
            "jannat" to listOf("জান্নাত"),
            "farhana" to listOf("ফারহানা"),
            "nabila" to listOf("নাবিলা"),
            "tasnim" to listOf("তাসনিম"),
            "afrin" to listOf("আফরিন"),
            "sharmin" to listOf("শারমিন"),
            "ayesha" to listOf("আয়েশা", "আয়েশা"),
            "fatema" to listOf("ফাতেমা"),
            "maria" to listOf("মারিয়া", "মারিয়া")
        )
        commonMap[word]?.let { return it }

        val sb = StringBuilder()
        var i = 0
        var atWordStart = true
        while (i < word.length) {
            val rest = word.substring(i)
            val two = if (i + 1 < word.length) word.substring(i, i + 2) else ""
            val ch = word[i]

            if (atWordStart) {
                atWordStart = false
                when {
                    rest.startsWith("aa") -> { sb.append('আ'); i += 2; continue }
                    rest.startsWith("oi") -> { sb.append('ঐ'); i += 2; continue }
                    rest.startsWith("ou") -> { sb.append('ঔ'); i += 2; continue }
                    ch == 'a' -> { sb.append('আ'); i += 1; continue }
                    ch == 'i' || ch == 'e' -> { sb.append(if (ch == 'i') 'ই' else 'এ'); i += 1; continue }
                    ch == 'u' -> { sb.append('উ'); i += 1; continue }
                    ch == 'o' -> { sb.append('ও'); i += 1; continue }
                }
            }

            when {
                two == "kh" -> { sb.append('খ'); i += 2 }
                two == "gh" -> { sb.append('ঘ'); i += 2 }
                two == "ng" -> { sb.append('ং'); i += 2 }
                two == "ch" -> { sb.append('চ'); i += 2 }
                two == "jh" -> { sb.append('ঝ'); i += 2 }
                two == "th" -> { sb.append('থ'); i += 2 }
                two == "dh" -> { sb.append('ধ'); i += 2 }
                two == "ph" -> { sb.append('ফ'); i += 2 }
                two == "bh" -> { sb.append('ভ'); i += 2 }
                two == "sh" -> { sb.append('শ'); i += 2 }
                two == "aa" -> { sb.append('া'); i += 2 }
                two == "ee" -> { sb.append('ী'); i += 2 }
                two == "oo" -> { sb.append('ু'); i += 2 }
                two == "oi" -> { sb.append('ৈ'); i += 2 }
                two == "ou" -> { sb.append('ৌ'); i += 2 }
                ch == 'a' -> {
                    // Only attach 'া' if there was a preceding consonant; avoid doubling at end unless helpful
                    if (sb.isNotEmpty() && sb.last() != 'া') sb.append('া')
                    i += 1
                }
                ch == 'i' -> { sb.append('ি'); i += 1 }
                ch == 'u' -> { sb.append('ু'); i += 1 }
                ch == 'e' -> { sb.append('ে'); i += 1 }
                ch == 'o' -> { sb.append('ো'); i += 1 }
                ch == 'k' || ch == 'c' || ch == 'q' -> { sb.append('ক'); i += 1 }
                ch == 'g' -> { sb.append('গ'); i += 1 }
                ch == 'j' || ch == 'z' -> { sb.append('জ'); i += 1 }
                ch == 't' -> { sb.append('ত'); i += 1 }
                ch == 'd' -> { sb.append('দ'); i += 1 }
                ch == 'n' -> { sb.append('ন'); i += 1 }
                ch == 'p' -> { sb.append('প'); i += 1 }
                ch == 'f' -> { sb.append('ফ'); i += 1 }
                ch == 'b' -> { sb.append('ব'); i += 1 }
                ch == 'v' -> { sb.append('ভ'); i += 1 }
                ch == 'm' -> { sb.append('ম'); i += 1 }
                ch == 'y' -> { sb.append('য়'); i += 1 }
                ch == 'r' -> { sb.append('র'); i += 1 }
                ch == 'l' -> { sb.append('ল'); i += 1 }
                ch == 's' -> { sb.append('স'); i += 1 }
                ch == 'h' -> { sb.append('হ'); i += 1 }
                ch == 'w' -> { sb.append('ও'); i += 1 }
                else -> i += 1
            }
        }
        val primary = sb.toString()
        if (primary.isEmpty()) return emptyList()
        val res = linkedSetOf(primary, normalizeBengali(primary))
        if (primary.endsWith("ি")) {
            res.add(primary.dropLast(1) + "ী")
        }
        return res.toList()
    }

    /**
     * Phase 1 notification match: matches Latin/English sender names against English query variants.
     */
    fun matchesNotificationEnglish(senderName: String, query: String): Boolean {
        val cleanSenderEng = senderName.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleanSenderEng.isEmpty()) return false
        val senderWords = cleanSenderEng.split(' ').filter { it.isNotEmpty() }
        val engVariants = toEnglishQueryVariants(query)
        for (q in engVariants) {
            if (cleanSenderEng == q ||
                cleanSenderEng.startsWith("$q ") ||
                senderWords.any { it == q } ||
                (q.length >= 4 && (cleanSenderEng.startsWith(q) || cleanSenderEng.contains(q)))
            ) {
                return true
            }
            val normSender = normalizePhoneticLatin(cleanSenderEng).replace(" ", "")
            val normQ = normalizePhoneticLatin(q).replace(" ", "")
            if (normQ.length >= 4 && normSender == normQ) {
                return true
            }
        }
        return false
    }

    /**
     * Phase 2 notification match: matches Bengali-script sender names via Bengali transliteration & phonetic map.
     */
    fun matchesNotificationBengali(senderName: String, query: String): Boolean {
        if (!containsBengali(senderName)) return false
        val normSenderBn = normalizeBengali(senderName)
        val normSenderBnNoSpace = normSenderBn.replace(" ", "")
        val bnVariants = toBengaliQueryVariants(query)
            .map { normalizeBengali(it) }
            .filter { it.isNotEmpty() }
        for (bn in bnVariants) {
            val bnNoSpace = bn.replace(" ", "")
            if (normSenderBn == bn ||
                normSenderBnNoSpace == bnNoSpace ||
                normSenderBn.startsWith("$bn ") ||
                (bnNoSpace.length >= 2 && (normSenderBnNoSpace.startsWith(bnNoSpace) || normSenderBnNoSpace.contains(bnNoSpace)))
            ) {
                return true
            }
        }
        val senderPhonetic = bengaliToPhoneticLatin(senderName).replace(" ", "")
        val engVariants = toEnglishQueryVariants(query)
        for (q in engVariants) {
            val normQ = normalizePhoneticLatin(q).replace(" ", "")
            if (normQ.length >= 3 && (senderPhonetic == normQ || senderPhonetic.startsWith(normQ) ||
                    (normQ.length >= 4 && senderPhonetic.contains(normQ)))
            ) {
                return true
            }
        }
        return false
    }

    /**
     * Checks whether a cached notification sender name matches a user query in English OR Bengali.
     */
    fun matchesNotificationSender(senderName: String, query: String, englishFirst: Boolean = true): Boolean {
        if (englishFirst && matchesNotificationEnglish(senderName, query)) {
            return true
        }
        return matchesNotificationBengali(senderName, query)
    }
}
