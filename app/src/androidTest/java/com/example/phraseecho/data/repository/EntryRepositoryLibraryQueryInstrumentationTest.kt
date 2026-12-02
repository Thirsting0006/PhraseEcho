package com.example.phraseecho.data.repository

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.model.LibraryFilter
import com.example.phraseecho.domain.model.LibraryQuery
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EntryRepositoryLibraryQueryInstrumentationTest {
    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        runBlocking {
            database.categoryDao().insert(Category(id = 1, name = "General", isDefault = 1))
            database.categoryDao().insert(Category(id = 2, name = "Travel"))
            database.entryDao().insert(entry(1, EntryType.WORD, "100%_literal", "alpha", 1, 10))
            database.entryDao().insert(entry(2, EntryType.SENTENCE, "learn", "beta", 1, 20, totalReviews = 2))
            database.entryDao().insert(entry(3, EntryType.WORD, "mastered", "gamma", 2, 30, totalReviews = 4, mastered = true))
            database.entryDao().insert(entry(4, EntryType.WORD, "other language", "delta", 1, 40, language = "es-ES"))
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun libraryFiltersSearchSortAndLinkedCountsShareOneQuery() = runBlocking {
        val dao = database.entryDao()
        val all = LibraryQuery(languageCode = "en-US")
        assertEquals(listOf(3L, 2L, 1L), ids(all))
        assertEquals(listOf(1L), ids(all.copy(filter = LibraryFilter.NEW)))
        assertEquals(listOf(2L), ids(all.copy(filter = LibraryFilter.LEARNING)))
        assertEquals(listOf(3L), ids(all.copy(filter = LibraryFilter.MASTERED)))
        assertEquals(listOf(2L, 1L), ids(all.copy(categoryId = 1L)))
        assertEquals(listOf(3L, 1L), ids(all.copy(type = EntryType.WORD)))
        assertEquals(listOf(1L), ids(all.copy(searchQuery = "100%_")))

        val categoryRows = dao.getLibraryCategoryCounts(
            buildLibrarySqlQuery(all.copy(type = EntryType.WORD), LibrarySqlTarget.CATEGORY_COUNTS)
        ).first()
        assertEquals(mapOf(1L to 1, 2L to 1), categoryRows.associate { it.categoryId to it.count })

        val typeRows = dao.getLibraryTypeCounts(
            buildLibrarySqlQuery(all.copy(categoryId = 1L), LibrarySqlTarget.TYPE_COUNTS)
        ).first()
        assertEquals(mapOf(EntryType.WORD to 1, EntryType.SENTENCE to 1), typeRows.associate { it.type to it.count })

        val progress = dao.getLibraryProgressCounts(
            buildLibrarySqlQuery(all, LibrarySqlTarget.PROGRESS_COUNTS)
        ).first()
        assertEquals(1, progress.newCount)
        assertEquals(1, progress.learningCount)
        assertEquals(1, progress.masteredCount)

        val deletionCounts = dao.getLanguageCountsByCategory(1)
        assertEquals(
            mapOf("en-US" to 2, "es-ES" to 1),
            deletionCounts.associate { it.languageCode to it.count }
        )
    }

    @Test
    fun roomPagingSourceLoadsInPagesAndInvalidatesOnEntryWrite() = runBlocking {
        val source = database.entryDao().getLibraryPagingSource(
            buildLibrarySqlQuery(LibraryQuery("en-US"), LibrarySqlTarget.ENTRIES)
        )
        val first = source.load(
            PagingSource.LoadParams.Refresh<Int>(null, loadSize = 2, placeholdersEnabled = false)
        )
        assertTrue(first is PagingSource.LoadResult.Page)
        assertEquals(2, (first as PagingSource.LoadResult.Page).data.size)

        val invalidated = CompletableDeferred<Unit>()
        source.registerInvalidatedCallback { invalidated.complete(Unit) }
        database.entryDao().insert(entry(5, EntryType.WORD, "new", "epsilon", 1, 50))
        withTimeout(2_000) { invalidated.await() }
        assertTrue(source.invalid)
    }

    private suspend fun ids(query: LibraryQuery): List<Long> = database.entryDao()
        .getLibraryEntryIds(buildLibrarySqlQuery(query, LibrarySqlTarget.IDS))

    private fun entry(
        id: Long,
        type: EntryType,
        text: String,
        translation: String,
        categoryId: Long,
        updatedAt: Long,
        totalReviews: Int = 0,
        mastered: Boolean = false,
        language: String = "en-US"
    ) = Entry(
        id = id,
        type = type,
        text = text,
        translation = translation,
        categoryId = categoryId,
        weight = 1,
        totalReviews = totalReviews,
        isMastered = mastered,
        targetLanguageCode = language,
        createdAt = updatedAt,
        updatedAt = updatedAt
    )
}
