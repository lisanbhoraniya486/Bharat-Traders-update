package com.example.ui.components

import com.example.data.model.AppLanguage
import java.util.Locale

/**
 * Normalizes AI Accountant markdown replies into natural spoken text for Android TextToSpeech.
 */
object AiSpeechHelper {

    fun localeForLanguage(lang: AppLanguage): Locale = when (lang) {
        AppLanguage.GU -> Locale.forLanguageTag("gu-IN")
        AppLanguage.HI -> Locale.forLanguageTag("hi-IN")
        AppLanguage.EN -> Locale.forLanguageTag("en-IN")
    }

    fun cleanTextForSpeech(raw: String): String = raw
        // Replace ₹ with spoken rupees
        .replace("₹", "Rs. ")
        // Strip markdown code blocks/inline backticks
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace("`", "")
        // Strip markdown bold/italic/headings/bullet symbols
        .replace(Regex("^#{1,6}\\s*", RegexOption.MULTILINE), "")
        .replace(Regex("^[-*•]\\s+", RegexOption.MULTILINE), "")
        .replace("**", "")
        .replace("__", "")
        .replace("*", "")
        // Replace arrows with natural connector
        .replace("→", " to ")
        // Collapse extra whitespace/newlines for smooth pacing
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(3800)
}
