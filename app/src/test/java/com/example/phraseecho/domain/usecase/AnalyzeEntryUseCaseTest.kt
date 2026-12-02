package com.example.phraseecho.domain.usecase

import com.example.phraseecho.domain.TranslationResult
import com.example.phraseecho.domain.manager.AiAnalysisOrchestrator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class AnalyzeEntryUseCaseTest {

    @Test
    fun `returns success with feedback when correction is needed`() = runBlocking {
        val orchestrator: AiAnalysisOrchestrator = mock()
        val useCase = AnalyzeEntryUseCase(orchestrator)
        val aiResult = TranslationResult(
            original_text = "he go",
            corrected_text = "he goes",
            translation = "他去",
            is_correction_needed = true
        )

        whenever(
            orchestrator.analyzeAndLateUpdate("he go", "English", "Chinese", "en-US")
        ).thenReturn(Result.success(aiResult))

        val output = useCase(
            AnalyzeEntryUseCase.Input(
                text = "he go",
                sourceLang = "English",
                targetLang = "Chinese",
                langCode = "en-US"
            )
        )

        val success = output as AnalyzeEntryUseCase.Output.Success
        verify(orchestrator).analyzeAndLateUpdate("he go", "English", "Chinese", "en-US")
        assertEquals("he goes", success.result.corrected_text)
        assertEquals("✨ Grammar auto-corrected", success.feedbackMessage)
    }

    @Test
    fun `maps api error to user friendly message`() = runBlocking {
        val orchestrator: AiAnalysisOrchestrator = mock()
        val useCase = AnalyzeEntryUseCase(orchestrator)

        whenever(
            orchestrator.analyzeAndLateUpdate("hello", "English", "Chinese", "en-US")
        ).thenReturn(Result.failure(Exception("API Error: 503")))

        val output = useCase(
            AnalyzeEntryUseCase.Input(
                text = "hello",
                sourceLang = "English",
                targetLang = "Chinese",
                langCode = "en-US"
            )
        )

        val failure = output as AnalyzeEntryUseCase.Output.Failure
        verify(orchestrator).analyzeAndLateUpdate("hello", "English", "Chinese", "en-US")
        assertEquals("❌ AI service error", failure.userMessage)
    }

    @Test
    fun `returns null feedback when no correction is needed`() = runBlocking {
        val orchestrator: AiAnalysisOrchestrator = mock()
        val useCase = AnalyzeEntryUseCase(orchestrator)
        val aiResult = TranslationResult(
            original_text = "hello",
            corrected_text = "hello",
            translation = "你好",
            is_correction_needed = false
        )

        whenever(
            orchestrator.analyzeAndLateUpdate("hello", "English", "Chinese", "en-US")
        ).thenReturn(Result.success(aiResult))

        val output = useCase(
            AnalyzeEntryUseCase.Input(
                text = "hello",
                sourceLang = "English",
                targetLang = "Chinese",
                langCode = "en-US"
            )
        )

        val success = output as AnalyzeEntryUseCase.Output.Success
        verify(orchestrator).analyzeAndLateUpdate("hello", "English", "Chinese", "en-US")
        assertNull(success.feedbackMessage)
    }
}
