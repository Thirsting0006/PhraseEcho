package com.example.phraseecho.domain.model

import com.example.phraseecho.domain.EntryType
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryQueryTest {
    @Test
    fun queryCarriesAllLibraryDimensionsWithoutAndroidTypes() {
        val query = LibraryQuery(
            languageCode = "en-US",
            searchQuery = "  word%_  ",
            categoryId = 7L,
            type = EntryType.SENTENCE,
            filter = LibraryFilter.LEARNING
        )

        assertEquals("en-US", query.languageCode)
        assertEquals("  word%_  ", query.searchQuery)
        assertEquals(7L, query.categoryId)
        assertEquals(EntryType.SENTENCE, query.type)
        assertEquals(LibraryFilter.LEARNING, query.filter)
    }
}
