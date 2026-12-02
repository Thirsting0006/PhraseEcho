package com.example.phraseecho.domain

import java.util.Locale

/**
 * The frozen cross-platform catalog shared by learning and translation-target pickers.
 */
enum class SupportedLanguage(
    val code: String,
    val baseCode: String
) {
    ARABIC("ar-SA", "ar"),
    CHINESE("zh-CN", "zh"),
    DUTCH("nl-NL", "nl"),
    ENGLISH("en-US", "en"),
    FRENCH("fr-FR", "fr"),
    GERMAN("de-DE", "de"),
    HINDI("hi-IN", "hi"),
    INDONESIAN("id-ID", "id"),
    ITALIAN("it-IT", "it"),
    JAPANESE("ja-JP", "ja"),
    KOREAN("ko-KR", "ko"),
    POLISH("pl-PL", "pl"),
    PORTUGUESE("pt-BR", "pt"),
    RUSSIAN("ru-RU", "ru"),
    SPANISH("es-ES", "es"),
    TURKISH("tr-TR", "tr"),
    UKRAINIAN("uk-UA", "uk"),
    VIETNAMESE("vi-VN", "vi");

    /** ML Kit accepts the same ISO-639-1 base code used by the catalog. */
    val mlKitLanguage: String get() = baseCode

    val locale: Locale
        get() = Locale.forLanguageTag(code)

    /** Language name rendered in the current UI language; no country/flag is shown. */
    fun displayName(uiLocale: Locale): String =
        locale.getDisplayLanguage(uiLocale).ifBlank { code }

    companion object {
        fun fromCode(code: String): SupportedLanguage? =
            entries.find { it.code == code }
    }
}

fun SupportedLanguage.toLocale(): Locale = locale
