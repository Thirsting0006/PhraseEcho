package com.example.phraseecho.data.repository

import android.content.Context
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.local.dao.CategoryDao
import com.example.phraseecho.data.local.dao.EntryDao
import com.example.phraseecho.data.local.dao.ReviewLogDao
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.TextNormalizer
import com.example.phraseecho.domain.WeightCalculator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class EntryRepositoryFiniteReviewQueueTest {

    @Test
    fun `queue bounds invalid batch sizes and saturates time addition`() {
        runBlocking {
            assertEquals(Long.MAX_VALUE, EntryRepository.safeAddTime(Long.MAX_VALUE - 1, 10))
            assertEquals(Long.MIN_VALUE, EntryRepository.safeAddTime(Long.MIN_VALUE + 1, -10))
            assertEquals(Long.MIN_VALUE + 10, EntryRepository.safeAddTime(Long.MIN_VALUE, 10))
            assertEquals(Long.MAX_VALUE - 10, EntryRepository.safeAddTime(Long.MAX_VALUE, -10))

            val entryDao: EntryDao = mock()
            whenever(
                entryDao.getV5ReviewQueueCandidates(
                    any(), anyOrNull(), any(), any(), any(), any(), any(), any(), any()
                )
            ).thenReturn(emptyList())
            val repository = EntryRepository(
                context = mock<Context>(),
                appDatabase = mock(),
                entryDao = entryDao,
                reviewLogDao = mock(),
                categoryRepository = CategoryRepository(mock<CategoryDao>(), mock()),
                weightCalculator = WeightCalculator,
                textNormalizer = TextNormalizer,
                saveMutex = Mutex()
            )

            assertEquals(emptyList<Entry>(), repository.getDueEntriesForReview("en-US", batchSize = -1))
            verify(entryDao, never()).getV5ReviewSweepEntries(
                any(), anyOrNull(), any(), any(), any(), any(), any()
            )
        }
    }

    @Test
    fun `review queue should not load every due entry before bucketing`() {
        runBlocking {
            val context: Context = mock()
            whenever(context.applicationContext).thenReturn(context)
            val appDatabase: AppDatabase = mock()
            val entryDao: EntryDao = mock()
            val reviewLogDao: ReviewLogDao = mock()
            val categoryRepository = CategoryRepository(mock<CategoryDao>(), appDatabase)
            whenever(
                entryDao.getV5ReviewQueueCandidates(
                    any(), anyOrNull(), any(), any(), any(), any(), any(), any(), any()
                )
            ).thenReturn(emptyList())
            whenever(
                entryDao.getV5ReviewSweepEntries(any(), anyOrNull(), any(), any(), any(), any(), any())
            ).thenReturn(emptyList())

            val repository = EntryRepository(
                context = context,
                appDatabase = appDatabase,
                entryDao = entryDao,
                reviewLogDao = reviewLogDao,
                categoryRepository = categoryRepository,
                weightCalculator = WeightCalculator,
                textNormalizer = TextNormalizer,
                saveMutex = Mutex()
            )

            repository.getDueEntriesForReview(langCode = "en-US", batchSize = 20)

            verify(entryDao).getV5ReviewQueueCandidates(
                any(), anyOrNull(), any(), any(), any(), any(), any(), any(), eq(21)
            )
            verify(entryDao).getV5ReviewSweepEntries(
                any(), anyOrNull(), any(), any(), any(), any(), eq(21)
            )
        }
    }

    @Test
    fun `full requested core batch does not trigger future sweep`() {
        runBlocking {
            val context: Context = mock()
            whenever(context.applicationContext).thenReturn(context)
            val appDatabase: AppDatabase = mock()
            val entryDao: EntryDao = mock()
            val coreEntries = (1L..20L).map(::testEntry)
            whenever(
                entryDao.getV5ReviewQueueCandidates(
                    any(), anyOrNull(), any(), any(), any(), any(), any(), any(), any()
                )
            ).thenReturn(coreEntries)

            val repository = EntryRepository(
                context = context,
                appDatabase = appDatabase,
                entryDao = entryDao,
                reviewLogDao = mock(),
                categoryRepository = CategoryRepository(mock<CategoryDao>(), appDatabase),
                weightCalculator = WeightCalculator,
                textNormalizer = TextNormalizer,
                saveMutex = Mutex()
            )

            assertEquals(coreEntries, repository.getDueEntriesForReview("en-US", batchSize = 20))
            verify(entryDao, never()).getV5ReviewSweepEntries(
                any(), anyOrNull(), any(), any(), any(), any(), any()
            )
        }
    }

    @Test
    fun `sweep query only receives its remaining probe slots`() {
        runBlocking {
            val context: Context = mock()
            whenever(context.applicationContext).thenReturn(context)
            val appDatabase: AppDatabase = mock()
            val entryDao: EntryDao = mock()
            val reviewLogDao: ReviewLogDao = mock()
            val categoryRepository = CategoryRepository(mock<CategoryDao>(), appDatabase)
            val fragile = (1L..5L).map(::testEntry)
            val stable = (6L..15L).map(::testEntry)
            val sweep = (16L..21L).map(::testEntry)
            whenever(
                entryDao.getV5ReviewQueueCandidates(
                    any(), anyOrNull(), any(), any(), any(), any(), any(), any(), any()
                )
            ).thenReturn(fragile + stable)
            whenever(
                entryDao.getV5ReviewSweepEntries(any(), anyOrNull(), any(), any(), any(), any(), any())
            ).thenReturn(sweep)

            val repository = EntryRepository(
                context = context,
                appDatabase = appDatabase,
                entryDao = entryDao,
                reviewLogDao = reviewLogDao,
                categoryRepository = categoryRepository,
                weightCalculator = WeightCalculator,
                textNormalizer = TextNormalizer,
                saveMutex = Mutex()
            )

            val result = repository.getDueEntriesForReview("en-US")

            assertEquals((1L..20L).toList(), result.map { it.id })
            verify(entryDao).getV5ReviewQueueCandidates(
                any(), anyOrNull(), any(), any(), any(), any(), any(), any(), eq(21)
            )
            verify(entryDao).getV5ReviewSweepEntries(
                any(), anyOrNull(), any(), any(), any(), any(), eq(6)
            )
        }
    }

    private fun testEntry(id: Long) = Entry(
        id = id,
        type = EntryType.WORD,
        text = "entry-$id",
        translation = "translation-$id",
        weight = 50,
        targetLanguageCode = "en-US"
    )
}
