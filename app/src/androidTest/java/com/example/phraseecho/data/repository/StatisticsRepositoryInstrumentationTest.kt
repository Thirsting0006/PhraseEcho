package com.example.phraseecho.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.domain.logic.ReviewEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

@RunWith(AndroidJUnit4::class)
class StatisticsRepositoryInstrumentationTest {
    private lateinit var database: AppDatabase
    private lateinit var originalTimeZone: TimeZone

    private val zone = ZoneId.of("UTC")
    private val now = Instant.parse("2026-09-19T12:00:00Z").toEpochMilli()
    private val day = 24L * 60L * 60L * 1000L

    @Before
    fun setUp() {
        originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()

        val sql = database.openHelper.writableDatabase
        sql.execSQL(
            "INSERT INTO categories(id, name, isDefault, sortOrder, createdAt) VALUES " +
                "(1, 'General', 1, 0, 1), (2, 'Travel', 0, 1, 1)"
        )
        insertEntry(1, "en-US", 1, false, now - 10 * day, now - 1)
        insertEntry(2, "en-US", 1, false, now - 2 * day, 0)
        insertEntry(3, "en-US", 1, true, now - day, now + day)
        insertEntry(4, "en-US", 2, false, now - day, now - 1)
        insertEntry(5, "es-ES", 1, false, now - day, now - 1)
        insertEntry(6, "en-US", 1, false, null, now + day)
        insertEntry(7, "en-US", 1, false, now - 60 * 60 * 1000L, 0)
        insertEntry(8, "en-US", 1, false, now - day, 0) // exactly 24h old

        repeat(8) { index ->
            insertLog(index + 1L, 1, 2, now - (index + 2L) * day, now - (index + 2L) * day)
        }
        insertLog(9, 1, 1, now - 2_000, now - 3_000)
        insertLog(10, 1, 3, now - 1_000, now - 2_000)
        insertLog(11, 3, 2, now - day, now - day - 1_000)
        insertLog(12, 2, 3, now - 500, null) // duplicate capture: never formal
        insertLog(13, 4, 3, now - 500, now - 1_000)
        insertLog(14, 5, 3, now - 500, now - 1_000)
        insertLog(15, 6, 1, now - 10 * day, null) // legacy training before v5 evidence
        insertLog(16, 7, 3, now - 5 * day, null) // null after boundary: excluded from activity

        sql.execSQL("INSERT INTO radio_exposures(entryId, lastHeardAt) VALUES (1, ${now - day})")
        sql.execSQL("INSERT INTO radio_exposures(entryId, lastHeardAt) VALUES (2, ${now - 8 * day})")
        sql.execSQL("INSERT INTO radio_exposures(entryId, lastHeardAt) VALUES (4, ${now - day})")
    }

    @After
    fun tearDown() {
        database.close()
        TimeZone.setDefault(originalTimeZone)
    }

    @Test
    fun snapshotUsesFormalLogsCurrentCategoryAndOneCapturedNow() = runBlocking {
        val snapshot = StatisticsRepository(database, database.statisticsDao())
            .loadSnapshot("en-US", 1, now, zone)

        assertEquals(6, snapshot.library.total)
        assertEquals(5, snapshot.library.training)
        assertEquals(1, snapshot.library.completed)

        assertEquals(2, snapshot.today.completedOpportunities)
        assertEquals(4, snapshot.today.currentlyTrainable) // entries 1, 2, 7 and 8 are due
        assertEquals(1, snapshot.today.forgot)
        assertEquals(0, snapshot.today.fuzzy)
        assertEquals(1, snapshot.today.good)

        assertEquals(3, snapshot.training30Days.distinctEntries)
        assertEquals(30, snapshot.training30Days.daily.size)
        assertEquals(1, snapshot.training30Days.daily[snapshot.training30Days.daily.lastIndex - 10].count)
        assertEquals(1, snapshot.training30Days.daily.last().count)
        assertEquals(1, snapshot.training30Days.daily[snapshot.training30Days.daily.lastIndex - 1].count)

        assertEquals(5, snapshot.recentPhrases.total)
        assertEquals(3, snapshot.recentPhrases.unstarted)
        assertEquals(1, snapshot.recentPhrases.training)
        assertEquals(1, snapshot.recentPhrases.completed)
        assertEquals(2, snapshot.recentPhrases.overdueUnstarted)

        assertEquals(1, snapshot.continuousTraining.tenOrMoreEntries)
        assertEquals(10, snapshot.continuousTraining.tenOrMoreRecentLogs)
        assertEquals(11, snapshot.continuousTraining.recentFormalLogCount)
        assertEquals(10.0 / 11.0, snapshot.continuousTraining.tenOrMoreShare!!.toDouble(), 0.0001)
        assertEquals(1, snapshot.training30Days.radioDistinctLast7Days)
    }

    @Test
    fun snapshotUsesProvidedZoneAndRebuildsRollingAddedAndCompletionFacts() = runBlocking {
        val nearMidnight = Instant.parse("2026-09-19T00:30:00Z").toEpochMilli()
        insertLog(20, 1, 3, nearMidnight, nearMidnight - 1_000)
        insertEntry(9, "en-US", 1, true, now - 40 * day, now + day)
        insertEntry(10, "en-US", 1, false, now - 61 * day, now + day)
        insertEntry(11, "en-US", 1, false, now - 40 * day, now + day)
        insertEntry(12, "en-US", 1, true, now - 40 * day, now + day)
        insertEntry(13, "en-US", 1, false, now - day, now + day) // exactly 24h old, no formal log
        insertLog(21, 9, 3, now - 40 * day, now - 40 * day - 1)
        insertLog(22, 9, 3, now - 39 * day, now - 39 * day - 1)
        insertLog(23, 9, 3, now - 38 * day, now - 38 * day - 1)
        insertLog(24, 11, 3, now - 40 * day, now - 40 * day - 1)
        insertLog(25, 11, 3, now - 39 * day, now - 39 * day - 1)
        insertLog(26, 11, 3, now - 38 * day, now - 38 * day - 1)
        insertLog(27, 12, 3, now - 40 * day, now - 40 * day - 1)

        val repository = StatisticsRepository(database, database.statisticsDao())
        val utc = repository.loadSnapshot("en-US", 1, now, ZoneId.of("UTC"))
        val losAngeles = repository.loadSnapshot("en-US", 1, now, ZoneId.of("America/Los_Angeles"))

        assertEquals(56, utc.addedCompleted.daily.size)
        assertEquals(1, utc.addedCompleted.daily.first().added) // direct capture at today-61 is in first 7-day window
        val eventDay = Instant.ofEpochMilli(now - 38 * day).atZone(zone).toLocalDate().toEpochDay()
        val firstReliableDay = utc.addedCompleted.firstCompleteWindowEpochDay!!
        val expectedCompletionEnds = (0L..6L).map { eventDay + it }
            .filter { it >= firstReliableDay && it <= Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay() }.toSet()
        val visiblePoints = utc.addedCompleted.daily.filter { it.isAvailable }
        assertEquals(firstReliableDay, visiblePoints.first().epochDay)
        assertEquals(35, visiblePoints.size)
        visiblePoints.forEach { point ->
            assertEquals(if (point.epochDay in expectedCompletionEnds) 1 else 0, point.completed)
        }
        assertEquals(1, losAngeles.training30Days.daily.count { it.epochDay == Instant.ofEpochMilli(nearMidnight).atZone(ZoneId.of("America/Los_Angeles")).toLocalDate().toEpochDay() && it.count > 0 })
        assertEquals(1, utc.training30Days.daily.count { it.epochDay == Instant.ofEpochMilli(nearMidnight).atZone(ZoneId.of("UTC")).toLocalDate().toEpochDay() && it.count > 0 })
        assertEquals(3, utc.recentPhrases.overdueUnstarted) // baseline two plus exact-24h entry 13
        assertEquals(1, utc.continuousTraining.tenOrMoreEntries) // entry 1; mastered entry 9 is excluded
        assertEquals(null, ReviewEngine.completionEventTime(false, listOf(
            reviewLog(30, 11, 3, now - 40 * day), reviewLog(31, 11, 3, now - 39 * day), reviewLog(32, 11, 3, now - 38 * day)
        )))
        assertEquals(null, ReviewEngine.completionEventTime(true, listOf(reviewLog(33, 12, 3, now - 40 * day))))
    }

    @Test
    fun continuousTrainingUsesAllFourBoundariesAndLanguageCategoryIsolation() = runBlocking {
        insertEntry(20, "en-US", 1, false, now - day, now + day)
        insertEntry(21, "en-US", 1, false, now - day, now + day)
        insertEntry(22, "en-US", 1, false, now - day, now + day)
        insertEntry(23, "en-US", 2, false, now - day, now + day)
        repeat(1) { insertLog((40 + it).toLong(), 20, 3, now - (it + 1) * 60_000L, now - (it + 1) * 60_001L) }
        repeat(4) { insertLog((50 + it).toLong(), 21, 3, now - (it + 1) * 60_000L, now - (it + 1) * 60_001L) }
        repeat(7) { insertLog((60 + it).toLong(), 22, 3, now - (it + 1) * 60_000L, now - (it + 1) * 60_001L) }
        repeat(10) { insertLog((70 + it).toLong(), 23, 3, now - (it + 1) * 60_000L, now - (it + 1) * 60_001L) }
        val repository = StatisticsRepository(database, database.statisticsDao())
        val categoryOne = repository.loadSnapshot("en-US", 1, now, zone)
        val categoryTwo = repository.loadSnapshot("en-US", 2, now, zone)
        val spanish = repository.loadSnapshot("es-ES", null, now, zone)
        assertEquals(1, categoryOne.continuousTraining.oneToThreeEntries)
        assertEquals(1, categoryOne.continuousTraining.fourToSixEntries)
        assertEquals(1, categoryOne.continuousTraining.sevenToNineEntries)
        assertEquals(1, categoryOne.continuousTraining.tenOrMoreEntries)
        assertEquals(1, categoryTwo.continuousTraining.tenOrMoreEntries)
        assertEquals(1, spanish.library.total)
        assertEquals(1, spanish.continuousTraining.oneToThreeEntries) // entry 5 has one formal log
        assertEquals(0, spanish.continuousTraining.fourToSixEntries)
        assertEquals(0, spanish.continuousTraining.sevenToNineEntries)
        assertEquals(0, spanish.continuousTraining.tenOrMoreEntries)
    }

    @Test
    fun emptyOpportunityWindowHasNoPercentage() = runBlocking {
        val snapshot = StatisticsRepository(database, database.statisticsDao())
            .loadSnapshot("de-DE", null, now, zone)

        assertEquals(0, snapshot.training30Days.distinctEntries)
        assertEquals(30, snapshot.training30Days.daily.size)
        assertEquals(0, snapshot.training30Days.daily.sumOf { it.count })
        assertNull(snapshot.continuousTraining.tenOrMoreShare)
    }

    @Test
    fun futureFormalLogDoesNotCreateEvidenceBoundary() = runBlocking {
        database.openHelper.writableDatabase.execSQL("DELETE FROM review_logs")
        insertLog(100, 1, 3, now - 40 * day, null) // legacy activity, not formal evidence
        insertLog(101, 1, 3, now + day, now + day - 1) // future formal fact

        assertNull(database.statisticsDao().getFormalEvidenceStart(now))

        val snapshot = StatisticsRepository(database, database.statisticsDao())
            .loadSnapshot("en-US", 1, now, zone)

        assertEquals(0, snapshot.training30Days.distinctEntries)
        assertNull(snapshot.addedCompleted.firstCompleteWindowEpochDay)
    }

    private fun insertEntry(
        id: Long,
        language: String,
        categoryId: Long,
        mastered: Boolean,
        directCapturedAt: Long?,
        nextReviewAt: Long
    ) {
        database.openHelper.writableDatabase.execSQL(
            """
            INSERT INTO entries (
                id, type, text, translation, notes, userAudioPath, ttsAudioPath,
                categoryId, tags, weight, level, streak, nextReviewAt, lastReviewedAt,
                isMastered, totalReviews, correctReviews, createdAt, updatedAt,
                phonetic, targetLanguageCode, easinessFactor, currentInterval,
                maxLevelReached, lastGrade, directCapturedAt
            ) VALUES (
                $id, 'PHRASE', 'entry-$id', 'translation-$id', NULL, NULL, NULL,
                $categoryId, '[]', 50, 1, 0, $nextReviewAt, 0,
                ${if (mastered) 1 else 0}, 0, 0, ${now - 40 * day}, ${now - day},
                NULL, '$language', 2.5, 0,
                1, NULL, ${directCapturedAt?.toString() ?: "NULL"}
            )
            """.trimIndent()
        )
    }

    private fun insertLog(id: Long, entryId: Long, grade: Int, reviewedAt: Long, dueAt: Long?) {
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO review_logs " +
                "(id, entryId, grade, levelBefore, levelAfter, reviewedAt, replayCount, isRevealed, scheduledDueAt) " +
                "VALUES ($id, $entryId, $grade, 1, 1, $reviewedAt, 0, 0, ${dueAt ?: "NULL"})"
        )
    }

    private fun reviewLog(id: Long, entryId: Long, grade: Int, reviewedAt: Long) =
        com.example.phraseecho.data.local.entity.ReviewLog(
            id = id, entryId = entryId, grade = grade, levelBefore = 1, levelAfter = 1,
            reviewedAt = reviewedAt, scheduledDueAt = reviewedAt - 1
        )
}
