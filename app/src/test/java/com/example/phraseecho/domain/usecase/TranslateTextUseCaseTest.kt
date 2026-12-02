package com.example.phraseecho.domain.usecase

import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.manager.TranslationManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class TranslateTextUseCaseTest {

    @Test
    fun `returns success when translation manager succeeds`() {
        runBlocking {
            val translationManager: TranslationManager = mock()
            val useCase = TranslateTextUseCase(translationManager)
            whenever(translationManager.translate("hello", SupportedLanguage.ENGLISH, SupportedLanguage.CHINESE))
                .thenReturn(Result.success("你好"))

            val output = useCase("hello", SupportedLanguage.ENGLISH, SupportedLanguage.CHINESE)
            val success = output as TranslateTextUseCase.Output.Success
            verify(translationManager).translate("hello", SupportedLanguage.ENGLISH, SupportedLanguage.CHINESE)
            assertEquals("你好", success.translation)
        }
    }

    @Test
    fun `returns model downloading when manager reports downloading`() {
        runBlocking {
            val translationManager: TranslationManager = mock()
            val useCase = TranslateTextUseCase(translationManager)
            whenever(translationManager.translate("hello", SupportedLanguage.ENGLISH, SupportedLanguage.CHINESE))
                .thenReturn(Result.failure(Exception("Model downloading")))

            val output = useCase("hello", SupportedLanguage.ENGLISH, SupportedLanguage.CHINESE)
            verify(translationManager).translate("hello", SupportedLanguage.ENGLISH, SupportedLanguage.CHINESE)
            assertEquals(TranslateTextUseCase.Output.ModelDownloading, output)
        }
    }

    @Test
    fun `returns failure with original message for generic errors`() {
        runBlocking {
            val translationManager: TranslationManager = mock()
            val useCase = TranslateTextUseCase(translationManager)
            whenever(translationManager.translate("hello", SupportedLanguage.ENGLISH, SupportedLanguage.CHINESE))
                .thenReturn(Result.failure(Exception("network down")))

            val output = useCase("hello", SupportedLanguage.ENGLISH, SupportedLanguage.CHINESE)
            val failure = output as TranslateTextUseCase.Output.Failure
            verify(translationManager).translate("hello", SupportedLanguage.ENGLISH, SupportedLanguage.CHINESE)
            assertEquals("network down", failure.message)
        }
    }
}
