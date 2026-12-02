package com.example.phraseecho.domain.usecase

import com.example.phraseecho.domain.TranslationResult
import com.example.phraseecho.domain.manager.AiAnalysisOrchestrator
import javax.inject.Inject

class AnalyzeEntryUseCase @Inject constructor(
    private val aiOrchestrator: AiAnalysisOrchestrator
) {

    data class Input(
        val text: String,
        val sourceLang: String,
        val targetLang: String,
        val langCode: String
    )

    sealed class Output {
        data class Success(
            val result: TranslationResult,
            val feedbackMessage: String?
        ) : Output()

        data class Failure(val userMessage: String) : Output()
    }

    suspend operator fun invoke(input: Input): Output {
        return aiOrchestrator.analyzeAndLateUpdate(
            text = input.text,
            sourceLang = input.sourceLang,
            targetLang = input.targetLang,
            langCode = input.langCode
        ).fold(
            onSuccess = { result ->
                val feedback = if (result.is_correction_needed) {
                    "✨ Grammar auto-corrected"
                } else {
                    null
                }
                Output.Success(result, feedback)
            },
            onFailure = { error ->
                Output.Failure(mapUserFriendlyError(error))
            }
        )
    }

    private fun mapUserFriendlyError(error: Throwable): String {
        return when {
            error.message?.contains("API Key") == true -> "❌ API Key missing"
            error.message?.contains("API Error") == true -> "❌ AI service error"
            error.message?.contains("timeout", ignoreCase = true) == true -> "⏱️ Request timeout"
            else -> "❌ AI analysis failed"
        }
    }
}
