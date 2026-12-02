package com.example.phraseecho.domain

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranslationTargetTest {
    @Test
    fun `follow system resolves the first supported base language`() {
        assertEquals(
            SupportedLanguage.SPANISH,
            TranslationTarget.FollowSystem.resolve(
                listOf(Locale("xx", "XX"), Locale("es", "MX"), Locale.FRANCE)
            )
        )
    }

    @Test
    fun `follow system remains unresolved when no preferred locale is supported`() {
        assertNull(
            TranslationTarget.FollowSystem.resolve(
                listOf(Locale("xx", "XX"), Locale("yy", "YY"))
            )
        )
    }

    @Test
    fun `manual target keeps the selected canonical language`() {
        val target = TranslationTarget.Manual(SupportedLanguage.JAPANESE)
        assertEquals(SupportedLanguage.JAPANESE, target.resolve(listOf(Locale.ENGLISH)))
        assertEquals("ja-JP", target.storageValue)
    }

    @Test
    fun `stored target accepts the sentinel or a canonical code`() {
        assertEquals(TranslationTarget.FollowSystem, TranslationTarget.fromStorage("followSystem"))
        assertEquals(
            TranslationTarget.Manual(SupportedLanguage.GERMAN),
            TranslationTarget.fromStorage("de-DE")
        )
        assertEquals(TranslationTarget.FollowSystem, TranslationTarget.fromStorage("unknown"))
    }
}
