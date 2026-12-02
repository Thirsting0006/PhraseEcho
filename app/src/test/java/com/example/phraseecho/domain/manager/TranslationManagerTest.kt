package com.example.phraseecho.domain.manager

import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.TranslationHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class TranslationManagerTest {
    @Test
    fun `translate uses the source and explicit target supplied by the caller`() = runBlocking {
        val helper = mock<TranslationHelper>()
        whenever(helper.switchModel("en", "es")).thenReturn(true)
        whenever(helper.translate("hello")).thenReturn(Result.success("hola"))

        val manager = TranslationManager(helper)
        assertEquals(
            Result.success("hola"),
            manager.translate(" hello ", SupportedLanguage.ENGLISH, SupportedLanguage.SPANISH)
        )
        verify(helper).switchModel("en", "es")
        verify(helper).translate("hello")
        Unit
    }

    @Test
    fun `same source and target preserves manual translation without creating a model`() = runBlocking {
        val helper = mock<TranslationHelper>()
        val manager = TranslationManager(helper)

        val result = manager.translate("hello", SupportedLanguage.ENGLISH, SupportedLanguage.ENGLISH)

        assertEquals(Result.success("hello"), result)
        verify(helper, org.mockito.kotlin.never()).switchModel(any(), any())
        Unit
    }
}
