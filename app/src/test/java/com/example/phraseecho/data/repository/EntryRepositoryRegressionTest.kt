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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.argThat
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class EntryRepositoryRegressionTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun mockAppContext(): Context {
        val context: Context = mock()
        whenever(context.applicationContext).thenReturn(context)
        whenever(context.filesDir).thenReturn(temporaryFolder.newFolder("test-datastore"))
        return context
    }

    private fun buildRepository(
        context: Context,
        appDatabase: AppDatabase,
        entryDao: EntryDao,
        reviewLogDao: ReviewLogDao
    ): EntryRepository {
        val categoryDao: CategoryDao = mock()
        val categoryRepository = CategoryRepository(categoryDao, appDatabase)

        return EntryRepository(
            context = context,
            appDatabase = appDatabase,
            entryDao = entryDao,
            reviewLogDao = reviewLogDao,
            categoryRepository = categoryRepository,
            weightCalculator = WeightCalculator,
            textNormalizer = TextNormalizer,
            saveMutex = Mutex()
        )
    }

    @Test
    fun `CSV upsert should query by text plus language and avoid legacy text-only lookup`() {
        runBlocking {
            val context = mockAppContext()
            val appDatabase: AppDatabase = mock()
            val entryDao: EntryDao = mock()
            val reviewLogDao: ReviewLogDao = mock()
            val repository = buildRepository(context, appDatabase, entryDao, reviewLogDao)

            val incoming = Entry(
                id = 0,
                type = EntryType.WORD,
                text = "hello",
                translation = "你好",
                targetLanguageCode = "en-US",
                weight = 50
            )

            val existing = incoming.copy(id = 7, translation = "旧翻译")
            whenever(entryDao.getEntryByTextAndLanguage("hello", "en-US")).thenReturn(existing)

            val result = repository.importCsvWithUpsert(listOf(incoming))

            assertEquals(0, result.inserted)
            assertEquals(1, result.updated)
            verify(entryDao, times(1)).getEntryByTextAndLanguage("hello", "en-US")
            verify(entryDao).update(argThat {
                id == 7L &&
                    text == "hello" &&
                    translation == "你好" &&
                    targetLanguageCode == "en-US"
            })
        }
    }

    @Test
    fun `duplicate lookup should escape LIKE wildcards and return the DAO candidate`() {
        runBlocking {
            val context = mockAppContext()
            val appDatabase: AppDatabase = mock()
            val entryDao: EntryDao = mock()
            val reviewLogDao: ReviewLogDao = mock()
            val repository = buildRepository(context, appDatabase, entryDao, reviewLogDao)
            val candidate = Entry(
                id = 42,
                type = EntryType.WORD,
                text = "100%_sure\\path",
                translation = "确定",
                targetLanguageCode = "en-US",
                weight = 50
            )

            whenever(entryDao.findCandidatesByTextKeyword("100\\%\\_sure\\\\path", "en-US"))
                .thenReturn(listOf(candidate))

            val result = repository.findDuplicateCandidate("100%_sure\\path", "en-US")

            assertEquals(candidate, result)
            verify(entryDao).findCandidatesByTextKeyword("100\\%\\_sure\\\\path", "en-US")
            verify(entryDao, never()).findCandidatesByTextKeyword("100\\%\\_sure\\\\path", "en")
        }
    }

    @Test
    fun `CSV upsert should keep same text in different languages isolated`() {
        runBlocking {
            val context = mockAppContext()
            val appDatabase: AppDatabase = mock()
            val entryDao: EntryDao = mock()
            val reviewLogDao: ReviewLogDao = mock()
            val repository = buildRepository(context, appDatabase, entryDao, reviewLogDao)

            val en = Entry(
                id = 0,
                type = EntryType.WORD,
                text = "book",
                translation = "书",
                targetLanguageCode = "en-US",
                weight = 50
            )
            val es = en.copy(targetLanguageCode = "es-ES", translation = "libro")
            val existingEn = en.copy(id = 101, translation = "旧中文")

            whenever(entryDao.getEntryByTextAndLanguage("book", "en-US")).thenReturn(existingEn)
            whenever(entryDao.getEntryByTextAndLanguage("book", "es-ES")).thenReturn(null)

            val result = repository.importCsvWithUpsert(listOf(en, es))

            assertEquals(1, result.updated)
            assertEquals(1, result.inserted)
            verify(entryDao).getEntryByTextAndLanguage("book", "en-US")
            verify(entryDao).getEntryByTextAndLanguage("book", "es-ES")
            verify(entryDao).insert(argThat {
                text == "book" &&
                    translation == "libro" &&
                    targetLanguageCode == "es-ES" &&
                    weight == 50
            })
            verify(entryDao).update(argThat {
                id == 101L &&
                    text == "book" &&
                    translation == "书" &&
                    targetLanguageCode == "en-US"
            })
        }
    }

    @Test
    fun `library ID snapshots split into conservative batches`() {
        val sizes = chunkLibraryIds((1L..1_001L).toSet()).map { it.size }

        assertEquals(listOf(500, 500, 1), sizes)
    }

    @Test
    fun `retrainCompletedEntryInTransaction resets mastered entry to 24h Level 2 without cooling and rejects invalid targets`() {
        runBlocking {
            val context = mockAppContext()
            val appDatabase: AppDatabase = mock()
            val entryDao: EntryDao = mock()
            val reviewLogDao: ReviewLogDao = mock()
            val repository = buildRepository(context, appDatabase, entryDao, reviewLogDao)

            val dayMs = 24 * 60 * 60 * 1_000L
            val now = 100 * dayMs
            val mastered = Entry(
                id = 88L,
                type = EntryType.SENTENCE,
                text = "Take a rain check",
                translation = "改天再约",
                targetLanguageCode = "en-US",
                weight = 60,
                level = 3,
                maxLevelReached = 6,
                streak = 4,
                isMastered = true,
                nextReviewAt = 120 * dayMs,
                lastReviewedAt = 90 * dayMs,
                totalReviews = 15,
                correctReviews = 11,
                easinessFactor = 2.65,
                currentInterval = 30 * dayMs,
                lastGrade = 3,
                directCapturedAt = 10 * dayMs
            )

            var currentEntry: Entry? = mastered
            val insertedLogs = mutableListOf<com.example.phraseecho.data.local.entity.ReviewLog>()
            whenever(entryDao.getById(88L)).thenAnswer { currentEntry }
            whenever(reviewLogDao.insert(org.mockito.kotlin.any())).thenAnswer { invocation ->
                val log = invocation.getArgument<com.example.phraseecho.data.local.entity.ReviewLog>(0)
                insertedLogs += log
                insertedLogs.size.toLong()
            }

            val firstResult = repository.retrainCompletedEntryInTransaction(88L, "en-US", now)
            assertEquals(true, firstResult is EntryRepository.RetrainResult.Success)
            val updated = (firstResult as EntryRepository.RetrainResult.Success).entry
            currentEntry = updated
            assertEquals(false, updated.isMastered)
            assertEquals(dayMs, updated.currentInterval)
            assertEquals(now + dayMs, updated.nextReviewAt)
            assertEquals(2, updated.level)
            assertEquals(0, updated.streak)
            assertEquals(1, updated.lastGrade)
            assertEquals(now, updated.lastReviewedAt)
            assertEquals(16, updated.totalReviews)
            assertEquals(11, updated.correctReviews)
            assertEquals(2.65, updated.easinessFactor, 0.0001)
            assertEquals(6, updated.maxLevelReached)
            assertEquals(10 * dayMs, updated.directCapturedAt)
            assertEquals(1, insertedLogs.size)
            val log = insertedLogs.single()
            assertEquals(1, log.grade)
            assertEquals(120 * dayMs, log.scheduledDueAt)
            assertEquals(3, log.levelBefore)
            assertEquals(2, log.levelAfter)
            assertEquals(now, log.reviewedAt)
            assertEquals(0, log.replayCount)
            assertEquals(false, log.isRevealed)

            // Double trigger on the now-unmastered entry rejects without writing a second log
            val secondResult = repository.retrainCompletedEntryInTransaction(88L, "en-US", now + 1_000L)
            assertEquals(EntryRepository.RetrainResult.NotMastered, secondResult)
            assertEquals(1, insertedLogs.size)

            // Wrong study language rejects without writing
            currentEntry = mastered
            val wrongLangResult = repository.retrainCompletedEntryInTransaction(88L, "es-ES", now)
            assertEquals(EntryRepository.RetrainResult.LanguageMismatch, wrongLangResult)
            assertEquals(1, insertedLogs.size)

            // Missing entry rejects without writing
            whenever(entryDao.getById(999L)).thenReturn(null)
            val missingResult = repository.retrainCompletedEntryInTransaction(999L, "en-US", now)
            assertEquals(EntryRepository.RetrainResult.NotFound, missingResult)
            assertEquals(1, insertedLogs.size)
        }
    }

}
