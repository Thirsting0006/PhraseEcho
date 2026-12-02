package com.example.phraseecho.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.ReviewLog
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.TextNormalizer
import com.example.phraseecho.domain.WeightCalculator
import com.example.phraseecho.domain.constants.ReviewTiming
import com.example.phraseecho.domain.constants.TimeConstants
import com.example.phraseecho.domain.model.ReviewGrade
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EntryRepositoryFiniteReviewQueueInstrumentationTest {
    private lateinit var database: AppDatabase
    private lateinit var repository: EntryRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = EntryRepository(
            context = ApplicationProvider.getApplicationContext(),
            appDatabase = database,
            entryDao = database.entryDao(),
            reviewLogDao = database.reviewLogDao(),
            categoryRepository = CategoryRepository(database.categoryDao(), database),
            weightCalculator = WeightCalculator,
            textNormalizer = TextNormalizer,
            saveMutex = Mutex()
        )
        runBlocking {
            database.categoryDao().insert(Category(id = 1, name = "General", isDefault = 1))
            database.categoryDao().insert(Category(id = 2, name = "Travel"))
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun productionQueueUsesFourLayersAndRecoveryNewestFirst() = runBlocking {
        val now = System.currentTimeMillis()
        database.entryDao().insertAll(
            listOf(
                entry(1, now - 60_000, directCapturedAt = now - TimeConstants.HOUR_MS),
                entry(
                    2,
                    now - 50_000,
                    currentInterval = TimeConstants.DAY_MS,
                    lastReviewedAt = now - TimeConstants.DAY_MS,
                    lastGrade = ReviewGrade.FUZZY.code,
                    totalReviews = 4
                ),
                entry(
                    3,
                    now - 40_000,
                    currentInterval = 3 * TimeConstants.DAY_MS,
                    lastReviewedAt = now - 2 * TimeConstants.DAY_MS,
                    lastGrade = ReviewGrade.FORGOT.code,
                    totalReviews = 4
                ),
                entry(
                    4,
                    now - 20_000,
                    currentInterval = 5 * TimeConstants.DAY_MS,
                    lastReviewedAt = now - 10 * TimeConstants.DAY_MS,
                    lastGrade = ReviewGrade.GOOD.code,
                    totalReviews = 5,
                    correctReviews = 5
                ),
                entry(
                    5,
                    now - 100 * TimeConstants.DAY_MS,
                    currentInterval = 5 * TimeConstants.DAY_MS,
                    lastReviewedAt = now - 100 * TimeConstants.DAY_MS,
                    lastGrade = ReviewGrade.FORGOT.code,
                    totalReviews = 5
                ),
                entry(
                    6,
                    now - 10_000,
                    level = 2,
                    currentInterval = ReviewTiming.COOLING_INTERVAL_MS,
                    lastReviewedAt = now - 40 * TimeConstants.DAY_MS,
                    lastGrade = ReviewGrade.FUZZY.code,
                    totalReviews = 12
                ),
                entry(7, now - 1_000, language = "es-ES"),
                entry(8, now - 900, categoryId = 2),
                entry(9, now - 800, isMastered = true),
                entry(
                    10,
                    now - 700,
                    currentInterval = 5 * TimeConstants.DAY_MS,
                    lastReviewedAt = 0,
                    lastGrade = ReviewGrade.GOOD.code,
                    totalReviews = 8
                )
            )
        )

        assertEquals(
            listOf(1L, 2L, 3L, 10L, 6L, 4L, 5L),
            repository.getDueEntriesForReview("en-US").map { it.id }
        )
        assertEquals(
            listOf(1L, 2L, 3L, 10L, 6L, 4L, 5L),
            repository.getDueEntriesForReviewByCategory("en-US", 1).map { it.id }
        )
    }

    @Test
    fun recentDirectCaptureRemainsProtectedAfterFirstFormalGood() = runBlocking {
        val now = System.currentTimeMillis()
        database.entryDao().insertAll(
            listOf(
                entry(
                    id = 1,
                    nextReviewAt = now - 1,
                    totalReviews = 1,
                    correctReviews = 1,
                    currentInterval = 4 * TimeConstants.HOUR_MS,
                    lastReviewedAt = now - 4 * TimeConstants.HOUR_MS,
                    lastGrade = ReviewGrade.GOOD.code,
                    directCapturedAt = now - TimeConstants.DAY_MS
                ),
                entry(
                    id = 2,
                    nextReviewAt = now - 2,
                    totalReviews = 4,
                    currentInterval = TimeConstants.DAY_MS,
                    lastReviewedAt = now - TimeConstants.DAY_MS,
                    lastGrade = ReviewGrade.FUZZY.code
                )
            )
        )
        database.reviewLogDao().insert(
            ReviewLog(
                entryId = 1,
                grade = ReviewGrade.GOOD.code,
                levelBefore = 1,
                levelAfter = 1,
                reviewedAt = now - 4 * TimeConstants.HOUR_MS,
                scheduledDueAt = now - 8 * TimeConstants.HOUR_MS
            )
        )

        assertEquals(
            listOf(1L, 2L),
            repository.getDueEntriesForReview("en-US", batchSize = 2).map { it.id }
        )
    }

    @Test
    fun sweepExcludesCoolingEntries() = runBlocking {
        val now = System.currentTimeMillis()
        database.entryDao().insertAll(
            listOf(
                entry(
                    1,
                    now + TimeConstants.HOUR_MS,
                    level = 2,
                    currentInterval = ReviewTiming.COOLING_INTERVAL_MS,
                    totalReviews = 12
                ),
                entry(
                    2,
                    now + 2 * TimeConstants.HOUR_MS,
                    currentInterval = RELEARNING_THRESHOLD,
                    totalReviews = 4,
                    lastGrade = ReviewGrade.GOOD.code
                )
            )
        )

        assertEquals(
            listOf(2L),
            repository.getDueEntriesForReview("en-US").map { it.id }
        )
    }

    @Test
    fun formalReviewStoresScheduleAndCompletesAfterThreeGoodAcross24Hours() = runBlocking {
        val base = 1_700_000_000_000L
        val original = entry(1, base - 1_000, currentInterval = 0)
        database.entryDao().insert(original)

        val first = repository.submitFormalReview(original, ReviewGrade.GOOD, now = base)
        repository.submitFormalReview(
            original.copy(currentInterval = 4 * TimeConstants.HOUR_MS),
            ReviewGrade.GOOD,
            now = base + 10 * TimeConstants.HOUR_MS
        )
        val submission = repository.submitFormalReview(
            original.copy(currentInterval = 4 * TimeConstants.HOUR_MS),
            ReviewGrade.GOOD,
            now = base + 30 * TimeConstants.HOUR_MS
        )

        assertTrue(submission.entry.isMastered)
        assertEquals(base - 1_000, first.reviewLog.scheduledDueAt)
        assertNotNull(submission.reviewLog.scheduledDueAt)
        assertEquals(3, database.reviewLogDao().getByEntryId(1).size)
        assertNotNull(database.entryDao().getById(1))
    }

    @Test
    fun duplicateCaptureKeepsScheduleAndWritesUnknownScheduleLog() = runBlocking {
        val base = 1_700_000_000_000L
        val original = entry(
            id = 1,
            nextReviewAt = base + 2 * TimeConstants.DAY_MS,
            directCapturedAt = base,
            lastReviewedAt = base - TimeConstants.DAY_MS,
            lastGrade = ReviewGrade.FUZZY.code,
            currentInterval = TimeConstants.DAY_MS,
            totalReviews = 4,
            isMastered = false
        )
        database.entryDao().insert(original)

        repository.saveOrUpdateEntry(
            text = original.text,
            translation = "更新翻译",
            categoryName = "General",
            languageCode = "en-US",
            entryType = EntryType.WORD
        )

        val updated = database.entryDao().getById(1)
        assertNotNull(updated)
        assertEquals(original.nextReviewAt, updated?.nextReviewAt)
        assertEquals(original.directCapturedAt, updated?.directCapturedAt)
        assertEquals(original.lastReviewedAt, updated?.lastReviewedAt)
        assertEquals(original.lastGrade, updated?.lastGrade)
        assertEquals(5, updated?.totalReviews)
        assertEquals(5, updated?.correctReviews)
        val log = database.reviewLogDao().getByEntryId(1).single()
        assertNull(log.scheduledDueAt)
    }

    private fun entry(
        id: Long,
        nextReviewAt: Long,
        categoryId: Long = 1,
        language: String = "en-US",
        level: Int = 1,
        totalReviews: Int = 0,
        correctReviews: Int = 0,
        currentInterval: Long = 0,
        lastReviewedAt: Long = 0,
        lastGrade: Int? = null,
        isMastered: Boolean = false,
        directCapturedAt: Long? = null
    ) = Entry(
        id = id,
        type = EntryType.WORD,
        text = "entry-$id",
        translation = "translation-$id",
        categoryId = categoryId,
        weight = 50,
        level = level,
        nextReviewAt = nextReviewAt,
        lastReviewedAt = lastReviewedAt,
        targetLanguageCode = language,
        totalReviews = totalReviews,
        correctReviews = correctReviews,
        currentInterval = currentInterval,
        lastGrade = lastGrade,
        isMastered = isMastered,
        directCapturedAt = directCapturedAt
    )

    private companion object {
        const val RELEARNING_THRESHOLD = 12 * TimeConstants.HOUR_MS
    }
}
