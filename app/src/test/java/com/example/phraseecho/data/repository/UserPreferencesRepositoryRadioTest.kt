package com.example.phraseecho.data.repository

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class UserPreferencesRepositoryRadioTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `radio heard ids persist independently by language and category`() = runBlocking {
        val context = mockContext("radio-scopes")
        val repository = UserPreferencesRepository(context, mock())

        repository.setRadioHeardEntryIds("en-US", null, emptySet())
        repository.setRadioHeardEntryIds("en-US", 7L, emptySet())
        repository.setRadioHeardEntryIds("es-ES", null, emptySet())
        repository.setRadioHeardEntryIds("en-US", 8L, emptySet())
        repository.markRadioEntryHeard("en-US", null, 1L)
        repository.markRadioEntryHeard("en-US", null, 2L)
        repository.markRadioEntryHeard("en-US", 7L, 3L)
        repository.markRadioEntryHeard("es-ES", null, 4L)

        assertEquals(setOf(1L, 2L), repository.getRadioHeardEntryIds("en-US", null))
        assertEquals(setOf(3L), repository.getRadioHeardEntryIds("en-US", 7L))
        assertEquals(setOf(4L), repository.getRadioHeardEntryIds("es-ES", null))
        assertEquals(emptySet<Long>(), repository.getRadioHeardEntryIds("en-US", 8L))
    }

    @Test
    fun `radio round can be replaced or cleared without changing another scope`() = runBlocking {
        val context = mockContext("radio-round-reset")
        val repository = UserPreferencesRepository(context, mock())

        repository.setRadioHeardEntryIds("en-US", null, emptySet())
        repository.setRadioHeardEntryIds("en-US", 7L, emptySet())
        repository.setRadioHeardEntryIds("en-US", null, setOf(5L, 6L))
        repository.setRadioHeardEntryIds("en-US", 7L, setOf(8L))
        repository.setRadioHeardEntryIds("en-US", null, setOf(6L))

        assertEquals(setOf(6L), repository.getRadioHeardEntryIds("en-US", null))
        assertEquals(setOf(8L), repository.getRadioHeardEntryIds("en-US", 7L))

        repository.setRadioHeardEntryIds("en-US", null, emptySet())

        assertEquals(emptySet<Long>(), repository.getRadioHeardEntryIds("en-US", null))
        assertEquals(setOf(8L), repository.getRadioHeardEntryIds("en-US", 7L))
    }

    @Test
    fun `radio play scope and heard ids stay isolated between all and completed only`() = runBlocking {
        val context = mockContext("radio-play-scope")
        val repository = UserPreferencesRepository(context, mock())

        assertEquals(
            null,
            repository.getReviewRadioScope()
        )
        repository.setReviewRadioScope(com.example.phraseecho.domain.model.RadioScope.COMPLETED_ONLY)
        assertEquals(
            com.example.phraseecho.domain.model.RadioScope.COMPLETED_ONLY,
            repository.getReviewRadioScope()
        )

        repository.setRadioHeardEntryIds(
            "en-US",
            null,
            setOf(1L, 2L),
            com.example.phraseecho.domain.model.RadioScope.ALL
        )
        repository.markRadioEntryHeard(
            "en-US",
            null,
            9L,
            com.example.phraseecho.domain.model.RadioScope.COMPLETED_ONLY
        )

        assertEquals(
            setOf(1L, 2L),
            repository.getRadioHeardEntryIds("en-US", null, com.example.phraseecho.domain.model.RadioScope.ALL)
        )
        assertEquals(
            setOf(9L),
            repository.getRadioHeardEntryIds("en-US", null, com.example.phraseecho.domain.model.RadioScope.COMPLETED_ONLY)
        )
    }

    private fun mockContext(name: String): Context {
        val context = mock<Context>()
        whenever(context.applicationContext).thenReturn(context)
        whenever(context.filesDir).thenReturn(temporaryFolder.newFolder(name))
        return context
    }
}
