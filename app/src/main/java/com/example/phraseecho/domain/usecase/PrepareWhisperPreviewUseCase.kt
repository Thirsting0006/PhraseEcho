package com.example.phraseecho.domain.usecase

import com.example.phraseecho.data.repository.EntryRepository
import javax.inject.Inject

class PrepareWhisperPreviewUseCase @Inject constructor(
    private val entryRepository: EntryRepository
) {

    data class Input(
        val text: String,
        val languageCode: String
    )

    data class Output(
        val recognizedText: String,
        val duplicateId: Long?
    )

    suspend operator fun invoke(input: Input): Output {
        val duplicateId = runCatching {
            entryRepository.findDuplicateCandidate(input.text, input.languageCode)?.id
        }.getOrNull()

        return Output(
            recognizedText = input.text,
            duplicateId = duplicateId
        )
    }
}
