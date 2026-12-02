package com.example.phraseecho.domain.usecase

import android.util.Log
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.domain.TextNormalizer
import com.example.phraseecho.domain.TranslationResult
import javax.inject.Inject

class SaveEntryUseCase @Inject constructor(
    private val entryRepository: EntryRepository
) {

    data class Input(
        val userText: String,
        val userTranslation: String,
        val aiResult: TranslationResult?,
        val categoryName: String,
        val languageCode: String
    )

    data class Output(
        val savedId: Long,
        val finalText: String,
        val finalTranslation: String,
        val finalPhonetic: String?,
        val correctionApplied: Boolean
    )

    suspend operator fun invoke(input: Input): Output {
        val userInput = input.userText.trim()
        val aiResult = input.aiResult
        val aiOriginal = aiResult?.original_text?.trim().orEmpty()

        val finalText = when {
            aiResult != null && !userInput.equals(aiOriginal, ignoreCase = true) -> userInput
            aiResult?.is_correction_needed == true -> aiResult.corrected_text
            else -> userInput
        }

        val finalTranslation = aiResult?.translation ?: input.userTranslation.trim()
        val finalPhonetic = aiResult?.phonetic?.takeIf { it.isNotEmpty() }
        val entryType = TextNormalizer.determineType(finalText)

        val savedId = entryRepository.saveOrUpdateEntry(
            text = finalText,
            translation = finalTranslation,
            phonetic = finalPhonetic,
            categoryName = input.categoryName,
            rawTags = emptyList(),
            languageCode = input.languageCode,
            entryType = entryType
        )

        Log.d(
            "SaveEntryUseCase",
            "Saved entry id=$savedId lang=${input.languageCode} correction=${aiResult?.is_correction_needed ?: false}"
        )

        return Output(
            savedId = savedId,
            finalText = finalText,
            finalTranslation = finalTranslation,
            finalPhonetic = finalPhonetic,
            correctionApplied = aiResult?.is_correction_needed ?: false
        )
    }
}
