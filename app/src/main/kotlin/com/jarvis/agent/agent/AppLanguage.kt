package com.jarvis.agent.agent

import java.util.Locale

enum class AppLanguage(
    val id: String,
    val displayLabel: String,
    val shortLabel: String,
    val sttLocaleTag: String
) {
    AUTO_HINGLISH(
        id = "auto",
        displayLabel = "Auto (Hinglish)",
        shortLabel = "Auto (Hinglish)",
        sttLocaleTag = "en-IN"
    ),
    ENGLISH_IN(
        id = "en-IN",
        displayLabel = "English (en-IN)",
        shortLabel = "English",
        sttLocaleTag = "en-IN"
    ),
    HINDI_IN(
        id = "hi-IN",
        displayLabel = "Hindi (hi-IN)",
        shortLabel = "हिंदी",
        sttLocaleTag = "hi-IN"
    );

    companion object {
        val LOCALE_EN_IN: Locale = Locale("en", "IN")
        val LOCALE_HI_IN: Locale = Locale("hi", "IN")

        fun fromId(id: String?): AppLanguage =
            entries.firstOrNull { it.id == id } ?: AUTO_HINGLISH

        /**
         * Returns true when text contains any Devanagari character (U+0900..U+097F).
         */
        fun containsDevanagari(text: String): Boolean =
            text.any { ch -> ch in '\u0900'..'\u097F' }

        /**
         * Picks the TTS locale automatically based on reply script and selected language mode.
         */
        fun resolveTtsLocale(replyText: String, selected: AppLanguage): Locale {
            return if (containsDevanagari(replyText) || selected == HINDI_IN) {
                LOCALE_HI_IN
            } else {
                LOCALE_EN_IN
            }
        }
    }
}
