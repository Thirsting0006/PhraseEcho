package com.example.phraseecho.domain.usecase

import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.domain.EntryType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class PrepareWhisperPreviewUseCaseTest {

    @Test
    fun `returns duplicate id when candidate exists`() {
        runBlocking {
            val entryRepository: EntryRepository = mock()
            val useCase = PrepareWhisperPreviewUseCase(entryRepository)
            val duplicateId = 123L

            whenever(entryRepository.findDuplicateCandidate("hello", "en-US"))
                .thenReturn(buildEntry(duplicateId))

            val output = useCase(
                PrepareWhisperPreviewUseCase.Input(
                    text = "hello",
                    languageCode = "en-US"
                )
            )

            assertEquals("hello", output.recognizedText)
            assertEquals(duplicateId, output.duplicateId)
        }
    }

    @Test
    fun `returns null duplicate id when repository throws`() {
        runBlocking {
            val entryRepository: EntryRepository = mock()
            val useCase = PrepareWhisperPreviewUseCase(entryRepository)

            whenever(entryRepository.findDuplicateCandidate("hello", "en-US"))
                .thenThrow(RuntimeException("db error"))

            val output = useCase(
                PrepareWhisperPreviewUseCase.Input(
                    text = "hello",
                    languageCode = "en-US"
                )
            )

            verify(entryRepository).findDuplicateCandidate("hello", "en-US")
            assertEquals("hello", output.recognizedText)
            assertNull(output.duplicateId)
        }
    }

    private fun buildEntry(id: Long): Entry {
        return Entry(
            id = id,
            type = EntryType.WORD,
            text = "hello",
            translation = "你好",
            weight = 1
        )
    }
}
