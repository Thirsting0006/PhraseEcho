package com.example.phraseecho.domain.usecase

import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.manager.TranslationManager
import javax.inject.Inject

class TranslateTextUseCase @Inject constructor(
    private val translationManager: TranslationManager
) {

    sealed class Output {
        data class Success(val translation: String) : Output()
        data object ModelDownloading : Output()
        data class Failure(val message: String?) : Output()
    }

    suspend operator fun invoke(
        text: String,
        sourceLanguage: SupportedLanguage,
        targetLanguage: SupportedLanguage
    ): Output {
        return translationManager.translate(text, sourceLanguage, targetLanguage).fold(
            onSuccess = { Output.Success(it) },
            onFailure = { error ->
                if (error.message == "Model downloading") {
                    Output.ModelDownloading
                } else {
                    Output.Failure(error.message)
                }
            }
        )
    }
}
