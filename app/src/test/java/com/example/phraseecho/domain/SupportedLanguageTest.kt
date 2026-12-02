package com.example.phraseecho.domain

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportedLanguageTest {
    @Test
    fun `catalog contains the frozen canonical language codes`() {
        assertEquals(
            setOf(
                "ar-SA", "zh-CN", "nl-NL", "en-US", "fr-FR", "de-DE",
                "hi-IN", "id-ID", "it-IT", "ja-JP", "ko-KR", "pl-PL",
                "pt-BR", "ru-RU", "es-ES", "tr-TR", "uk-UA", "vi-VN"
            ),
            SupportedLanguage.entries.map { it.code }.toSet()
        )
    }

    @Test
    fun `catalog derives base and ML Kit codes from canonical tags`() {
        SupportedLanguage.entries.forEach { language ->
            assertEquals(language.code.substringBefore('-'), language.baseCode)
            assertEquals(language.baseCode, language.mlKitLanguage)
            assertEquals(language.code, language.locale.toLanguageTag())
        }
    }

    @Test
    fun `unknown persisted code is not silently mapped to English`() {
        assertNull(SupportedLanguage.fromCode("xx-XX"))
        assertEquals(SupportedLanguage.ENGLISH, SupportedLanguage.fromCode("en-US"))
    }

    @Test
    fun `language names are generated for the current UI locale without flags`() {
        assertEquals("英语", SupportedLanguage.ENGLISH.displayName(Locale.SIMPLIFIED_CHINESE))
        assertEquals("anglais", SupportedLanguage.ENGLISH.displayName(Locale.FRENCH))
        assertTrue(SupportedLanguage.entries.all { it.displayName(Locale.ENGLISH).isNotBlank() })
    }
}
