package com.example.phraseecho.domain

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationRequestIdentityTest {
    private val base = TranslationRequestIdentity(
        text = "hello",
        sourceLanguageCode = SupportedLanguage.ENGLISH.code,
        targetLanguageCode = SupportedLanguage.SPANISH.code
    )

    @Test
    fun `identity changes when the draft text changes`() {
        assertNotEquals(base, base.copy(text = "goodbye"))
    }

    @Test
    fun `identity changes when either language changes`() {
        assertNotEquals(base, base.copy(sourceLanguageCode = SupportedLanguage.FRENCH.code))
        assertNotEquals(base, base.copy(targetLanguageCode = SupportedLanguage.GERMAN.code))
    }

    @Test
    fun `identity remains equal for the same request`() {
        assertEquals(base, base.copy())
    }
}
