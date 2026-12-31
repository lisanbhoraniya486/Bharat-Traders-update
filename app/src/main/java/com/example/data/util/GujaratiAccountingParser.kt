package com.example.data.util

import com.example.data.model.AppLanguage

/**
 * Multilingual Gujarati / Roman Gujarati / Hindi / Hinglish / English accounting parser
 * and direct typed confirmation/cancel bypass matcher, ported from SOURCE
 * server/gujaratiAccounting.ts and src/components/AiAssistantView.tsx.
 */
object GujaratiAccountingParser {

    enum class AccountingIntent {
        CREDIT,
        DEBIT,
        PAYMENT_RECEIVED,
        PAYMENT_MADE_NEEDS_CLARIFICATION,
        BALANCE,
        HISTORY,
        SUMMARY,
        AMBIGUOUS_ADD,
        UNKNOWN
    }

    data class ParsedAccountingPhrase(
        val detectedLang: AppLanguage,
        val normalizedText: String,
        val intent: AccountingIntent,
        val amountPaise: Long?,
        val paymentMethod: String?
    )

    // Matches exact typed confirmations in EN, GU, HI without sending to Gemini.
    private val TYPED_CONFIRM_REGEX = Regex(
        "^(?:confirm(?:\\s*&\\s*save|\\s+and\\s+save|\\s+it|\\s+now|\\s+please)?|" +
            "yes(?:\\s+confirm|\\s+save|\\s+please)?|" +
            "ok(?:ay)?\\s+confirm|approve(?:\\s+it)?|save\\s+it|" +
            "ha|haan|" +
            "હા(?:\\s+સેવ\\s+કરો|\\s+કન્ફર્મ)?|મંજૂર(?:\\s+છે)?|સેવ\\s+કરો|કન્ફર્મ(?:\\s+કરો|\\s+અને\\s+સેવ)?|" +
            "हां(?:\\s+सेव\\s+करो)?|हाँ(?:\\s+सेव\\s+करो)?|मंजूर(?:\\s+है)?|सेव\\s+करो|कन्फर्म(?:\\s+करो)?)" +
            "[.!।]*$",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val TYPED_CANCEL_REGEX = Regex(
        "^(?:no|nope|cancel|stop|abort|don'?t|na|nahi|nahin|" +
            "ના|રદ|રદ\\s+કરો|નહીં|નહિ|रद्द|नहीं|बंद\\s+करो)[.!।]*$",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val CREDIT_TERMS = listOf(
        "ક્રેડિટ કરો", "ક્રેડિટમાં નાખો", "ક્રેડિટ નાખો", "ક્રેડિટ", "જમા કરો", "જમા",
        "credit karo", "credit kar", "credit ma nakh", "credit ma nakho", "credit nakh",
        "jama karo", "jama kar", "jama ma nakh", "jama ma nakho", "jama nakh", "jama",
        "credit", "kredit",
        "क्रेडिट करो", "क्रेडिट कर दो", "क्रेडिट", "जमा करो", "जमा",
        "credit daalo", "credit dalo", "credit jodo", "jama kardo", "add credit"
    )

    private val DEBIT_TERMS = listOf(
        "ડેબિટ કરો", "ડેબિટમાં નાખો", "ડેબિટ નાખો", "ડેબિટ", "કાપો", "બાદ કરો", "ઘટાડો",
        "debit ma nakh", "debit ma nakho", "debit kar", "debit karo", "debit",
        "kaapo", "kapo", "baad kar", "bad kar", "ghatado", "minus kar", "minus karo",
        "डेबिट करो", "डेबिट", "घटाओ", "काटो", "माइनस करो",
        "debit kardo", "debit dalo", "add debit", "subtract", "minus", "deduct"
    )

    private val PAYMENT_RECEIVED_TERMS = listOf(
        "રૂપિયા મળ્યા", "રકમ મળી", "પૈસા મળ્યા", "પૈસા આવ્યા", "મળ્યા છે", "મળ્યા", "મળી", "મળ્યું",
        "ચુકવણી મળી", "પેમેન્ટ મળ્યું", "પેમેન્ટ મળી", "વસૂલ",
        "pase thi", "pasethi", "rupiya malya", "paisa malya", "paisa aavya", "rupiya aavya",
        "malya chhe", "malya", "mali gayu", "malyu", "payment malyu", "payment mali", "payment malya",
        "vasul thaya", "vasul", "rokad malya",
        "रुपये मिले", "पैसे मिले", "रकम मिली", "मिले हैं", "मिला", "मिली", "मिले",
        "वसूल हुआ", "पेमेंट मिला", "पेमेंट मिली", "se mile", "paise mile", "rupaye mile",
        "payment received", "received payment", "i received", "got payment", "collected from"
    )

    private val PAYMENT_MADE_TERMS = listOf(
        "ચૂકવી દીધા", "ચુકવી દીધા", "ચૂકવ્યા", "ચુકવ્યા", "રૂપિયા આપ્યા", "પૈસા આપ્યા",
        "આપી દીધા", "આપ્યા છે", "આપ્યા", "આપ્યું", "પેમેન્ટ આપ્યું", "પેમેન્ટ કર્યું", "ચુકવણી કરી",
        "chukvi didha", "chukvya", "chukavi didha", "aapi didha", "api didha",
        "rupiya aapya", "paisa aapya", "aapya chhe", "aapya", "aapyu", "apyu",
        "payment aapyu", "payment apyu", "payment karyu", "payment didhu", "cash aapya",
        "रुपये दिए", "पैसे दिए", "दे दिए", "चुका दिए", "भुगतान किया", "पेमेंट दिया", "पेमेंट किया",
        "ko diye", "ko diya", "de diye", "de diya", "chuka diye", "payment diya", "payment kiya",
        "i paid", "paid to", "payment made", "made payment", "gave cash to", "gave money to"
    )

    private val BALANCE_TERMS = listOf(
        "બેલેન્સ બતાવો", "બેલેન્સ બતાવ", "બેલેન્સ", "બાકી બતાવો", "બાકી કેટલી", "બાકી છે", "હિસાબ બતાવો", "હિસાબ",
        "balance batav", "balance batavo", "balance batao", "balance ketlu", "ni baki", "nu hisab", "hisab batavo",
        "baki ketli", "baaki ketli", "ketla baki", "baki batav", "balance", "baaki", "baki", "hisab",
        "बैलेंस दिखाओ", "बैलेंस बताओ", "बैलेंस", "बकाया", "हिसाब बताओ", "kitna baki", "bakaya",
        "show balance", "check balance", "current balance", "pending balance", "owes"
    )

    private val HISTORY_TERMS = listOf(
        "ખાતાવહી", "વ્યવહારો", "વ્યવહાર", "ઈતિહાસ", "ઇતિહાસ", "khatavahi", "vyavaharo",
        "लेनदेन", "इतिहास", "खाताबही", "lenden", "ledger", "transactions", "history", "statement"
    )

    private val SUMMARY_TERMS = listOf(
        "કુલ બાકી", "total pending", "total outstanding", "business summary",
        "कुल बकाया", "kul baki", "all pending", "બધાની બાકી", "summary", "સારાંશ", "सार"
    )

    private val AMBIGUOUS_ADD_TERMS = listOf(
        "નાખો", "નાખ", "ઉમેરો", "ઉમેર", "લખો", "લખ", "add", "daalo", "dalo", "jodo",
        "add karo", "entry karo", "एड करो", "डालो", "जोड़ो", "advance", "એડવાન્સ", "ઉધાર", "udhar", "उधार"
    )

    fun isDirectTypedConfirmation(input: String): Boolean =
        TYPED_CONFIRM_REGEX.matches(input.trim())

    fun isDirectTypedCancellation(input: String): Boolean =
        TYPED_CANCEL_REGEX.matches(input.trim())

    fun normalizeIndicDigits(raw: String): String {
        val gu = "૦૧૨૩૪૫૬૭૮૯"
        val hi = "०१२३४५६७८९"
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val gi = gu.indexOf(ch)
            if (gi >= 0) {
                sb.append(('0' + gi))
                continue
            }
            val hiIdx = hi.indexOf(ch)
            if (hiIdx >= 0) {
                sb.append(('0' + hiIdx))
                continue
            }
            sb.append(ch)
        }
        return sb.toString()
    }

    fun detectLanguage(text: String, fallback: AppLanguage = AppLanguage.EN): AppLanguage {
        if (text.any { it in '\u0A80'..'\u0AFF' }) return AppLanguage.GU
        if (text.any { it in '\u0900'..'\u097F' }) return AppLanguage.HI
        val low = text.lowercase()
        if (Regex("\\b(ne|na|nu|ni|nakh|nakho|batav|batavo|pase|thi|malya|aapya|chukvi|didha|karo|ketlu|ketli|baki|rupiya|khata|khate|aaje|rokad|jama)\\b").containsMatchIn(low)) {
            return AppLanguage.GU
        }
        if (Regex("\\b(ko|ka|ki|ke|dalo|daalo|batao|dikhao|mile|diye|kitna|bakaya|hisaab|hisab)\\b").containsMatchIn(low)) {
            return AppLanguage.HI
        }
        return fallback
    }

    fun extractAmountPaise(normalizedText: String): Long? {
        val m = Regex("(?<!\\d)(\\d{1,3}(?:,\\d{2,3})+|\\d+)(?:\\.(\\d{1,2}))?(?!\\d)").find(normalizedText)
            ?: return null
        val intPart = m.groupValues[1].replace(",", "")
        val fracPart = m.groupValues[2].padEnd(2, '0')
        return MoneyUtil.parseRupeesToPaise("$intPart.$fracPart")
    }

    fun extractPaymentMethod(normalizedText: String): String? {
        val low = normalizedText.lowercase()
        return when {
            listOf("upi", "gpay", "google pay", "phonepe", "paytm", "bhim", "યુપીઆઈ", "यूपीआई").any { it in low } -> "UPI"
            listOf("bank", "neft", "rtgs", "imps", "transfer", "બેંક", "बैंक").any { it in low } -> "Bank Transfer"
            listOf("cheque", "check", "ચેક", "चेक").any { it in low } -> "Cheque"
            listOf("cash", "rokad", "rokda", "રોકડ", "नकद", "નગદ").any { it in low } -> "Cash"
            else -> null
        }
    }

    fun parse(rawText: String, fallbackLang: AppLanguage = AppLanguage.EN): ParsedAccountingPhrase {
        val normalized = normalizeIndicDigits(rawText.trim())
        val low = normalized.lowercase()
        val lang = detectLanguage(normalized, fallbackLang)
        val intent = when {
            SUMMARY_TERMS.any { it in low } -> AccountingIntent.SUMMARY
            HISTORY_TERMS.any { it in low } -> AccountingIntent.HISTORY
            PAYMENT_MADE_NEEDS_MATCH(low) -> AccountingIntent.PAYMENT_MADE_NEEDS_CLARIFICATION
            PAYMENT_RECEIVED_TERMS.any { it in low } -> AccountingIntent.PAYMENT_RECEIVED
            DEBIT_TERMS.any { it in low } -> AccountingIntent.DEBIT
            CREDIT_TERMS.any { it in low } -> AccountingIntent.CREDIT
            BALANCE_TERMS.any { it in low } -> AccountingIntent.BALANCE
            AMBIGUOUS_ADD_TERMS.any { it in low } -> AccountingIntent.AMBIGUOUS_ADD
            else -> AccountingIntent.UNKNOWN
        }
        return ParsedAccountingPhrase(
            detectedLang = lang,
            normalizedText = normalized,
            intent = intent,
            amountPaise = extractAmountPaise(normalized),
            paymentMethod = extractPaymentMethod(normalized)
        )
    }

    private fun PAYMENT_MADE_NEEDS_MATCH(low: String): Boolean =
        PAYMENT_MADE_TERMS.any { it in low }

    /** Consonant skeleton for fuzzy transliterated Indian name matching (e.g. "lisan" vs "lishan"). */
    fun consonantSkeleton(input: String): String {
        val lowered = input.lowercase().trim()
            .replace("sh", "s")
            .replace("ph", "f")
            .replace("bh", "b")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("dh", "d")
            .replace("th", "t")
            .replace("ch", "c")
            .replace("ee", "i")
            .replace("oo", "u")
        val sb = StringBuilder()
        var prev = '\u0000'
        for (ch in lowered) {
            if (ch !in "aeiou _-." && ch != prev) {
                sb.append(ch)
                prev = ch
            }
        }
        return sb.toString()
    }
}
