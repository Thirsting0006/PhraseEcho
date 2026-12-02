package com.example.phraseecho.domain.logic

import com.example.phraseecho.data.local.entity.ReviewLog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EchoFlowV5CompletionTest {
    private val hour = 60 * 60 * 1000L
    private val day = 24 * hour

    @Test
    fun `complete run uses every consecutive formal Good rather than only the latest three`() {
        val logs = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            formalLog(id = 2, grade = 3, reviewedAt = 6 * day),
            formalLog(id = 3, grade = 3, reviewedAt = 6 * day + hour),
            formalLog(id = 4, grade = 3, reviewedAt = 7 * day),
        )

        assertFalse(ReviewEngine.isTrainingComplete(false, logs, currentLogId = 3))
        assertTrue(ReviewEngine.isTrainingComplete(false, logs, currentLogId = 4))
    }

    @Test
    fun `v5_1 run spanning only 24h no longer completes`() {
        val logs = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            formalLog(id = 2, grade = 3, reviewedAt = 10 * hour),
            formalLog(id = 3, grade = 3, reviewedAt = 30 * hour),
            formalLog(id = 4, grade = 3, reviewedAt = 7 * day - 1),
            formalLog(id = 5, grade = 3, reviewedAt = 7 * day),
        )

        assertFalse(ReviewEngine.isTrainingComplete(false, logs, currentLogId = 3))
        assertFalse(ReviewEngine.isTrainingComplete(false, logs, currentLogId = 4))
        assertTrue(ReviewEngine.isTrainingComplete(false, logs, currentLogId = 5))
    }

    @Test
    fun `formal failure resets the Good run while duplicate capture stays transparent`() {
        val logs = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            duplicateLog(id = 2, reviewedAt = 2 * hour),
            formalLog(id = 3, grade = 1, reviewedAt = 3 * hour),
            formalLog(id = 4, grade = 3, reviewedAt = 7 * day),
            formalLog(id = 5, grade = 3, reviewedAt = 9 * day),
            formalLog(id = 6, grade = 3, reviewedAt = 14 * day),
        )

        assertFalse(ReviewEngine.isTrainingComplete(false, logs, currentLogId = 4))
        assertTrue(ReviewEngine.isTrainingComplete(false, logs, currentLogId = 6))
    }

    @Test
    fun `completion event is the final qualifying Good and requires persisted mastery`() {
        val logs = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            formalLog(id = 2, grade = 3, reviewedAt = 2 * day),
            formalLog(id = 3, grade = 3, reviewedAt = 7 * day)
        )

        assertEquals(7 * day, ReviewEngine.completionEventTime(true, logs))
        assertEquals(null, ReviewEngine.completionEventTime(false, logs))
    }

    @Test
    fun `completion event still dates entries completed under the v5_0 24h rule`() {
        val logs = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            formalLog(id = 2, grade = 3, reviewedAt = 22 * hour),
            formalLog(id = 3, grade = 3, reviewedAt = 24 * hour)
        )

        assertFalse(ReviewEngine.isTrainingComplete(false, logs, currentLogId = 3))
        assertEquals(24 * hour, ReviewEngine.completionEventTime(true, logs))
    }

    @Test
    fun `fuzzy and forgot interrupt completion evidence while null logs are transparent`() {
        val logs = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            duplicateLog(id = 2, reviewedAt = 12 * hour),
            formalLog(id = 3, grade = 2, reviewedAt = 20 * hour),
            formalLog(id = 4, grade = 3, reviewedAt = 24 * hour),
            formalLog(id = 5, grade = 3, reviewedAt = 30 * hour),
            formalLog(id = 6, grade = 3, reviewedAt = 48 * hour)
        )

        assertEquals(48 * hour, ReviewEngine.completionEventTime(true, logs))
    }

    @Test
    fun `completion event requires the last formal log to end a qualifying run`() {
        val logs = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            formalLog(id = 2, grade = 3, reviewedAt = 12 * hour),
            formalLog(id = 3, grade = 3, reviewedAt = 24 * hour),
            formalLog(id = 4, grade = 2, reviewedAt = 30 * hour)
        )

        assertEquals(null, ReviewEngine.completionEventTime(true, logs))
    }

    @Test
    fun `same timestamp formal logs use id order before the one-pass completion scan`() {
        val logs = listOf(
            formalLog(id = 3, grade = 3, reviewedAt = 24 * hour),
            formalLog(id = 2, grade = 1, reviewedAt = 0),
            formalLog(id = 1, grade = 3, reviewedAt = 0)
        )

        assertEquals(null, ReviewEngine.completionEventTime(true, logs))
    }

    @Test
    fun `current Good remains complete after an earlier proof in the same uninterrupted run`() {
        val logs = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            formalLog(id = 2, grade = 3, reviewedAt = 3 * day),
            formalLog(id = 3, grade = 3, reviewedAt = 7 * day),
            formalLog(id = 4, grade = 3, reviewedAt = 20 * day)
        )

        assertTrue(ReviewEngine.isTrainingComplete(false, logs, currentLogId = 4))
    }

    @Test
    fun `nearly complete means two current formal Goods without a valid completion event and 7d span elapsed`() {
        val twoGoods = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            formalLog(id = 2, grade = 3, reviewedAt = 2 * day)
        )
        val completed = twoGoods + formalLog(id = 3, grade = 3, reviewedAt = 7 * day)
        val interrupted = twoGoods + formalLog(id = 3, grade = 2, reviewedAt = 7 * day)

        // 24h is no longer enough under v5.1
        assertFalse(ReviewEngine.isTrainingNearlyComplete(false, twoGoods, nowMs = 24 * hour))
        assertFalse(ReviewEngine.isTrainingNearlyComplete(false, twoGoods, nowMs = 7 * day - 1))
        // At 7d+, next Good completes training
        assertTrue(ReviewEngine.isTrainingNearlyComplete(false, twoGoods, nowMs = 7 * day))
        // Already completed
        assertFalse(ReviewEngine.isTrainingNearlyComplete(false, completed, nowMs = 7 * day))
        // Interrupted run
        assertFalse(ReviewEngine.isTrainingNearlyComplete(false, interrupted, nowMs = 7 * day))
        // Already mastered
        assertFalse(ReviewEngine.isTrainingNearlyComplete(true, twoGoods, nowMs = 7 * day))
    }

    @Test
    fun `nearly complete is not blocked by earlier completion interrupted by retrain or formal failure`() {
        val logs = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            formalLog(id = 2, grade = 3, reviewedAt = 2 * day),
            formalLog(id = 3, grade = 3, reviewedAt = 8 * day),
            formalLog(id = 4, grade = 1, reviewedAt = 10 * day),
            formalLog(id = 5, grade = 3, reviewedAt = 11 * day),
            formalLog(id = 6, grade = 3, reviewedAt = 15 * day)
        )

        assertFalse(ReviewEngine.isTrainingNearlyComplete(false, logs, nowMs = 18 * day - 1))
        assertTrue(ReviewEngine.isTrainingNearlyComplete(false, logs, nowMs = 18 * day))
    }

    @Test
    fun `retrain after completion requires a new 3-Good 7-day run and updates completion event time to latest completion`() {
        val baseLogs = listOf(
            formalLog(id = 1, grade = 3, reviewedAt = 0),
            formalLog(id = 2, grade = 3, reviewedAt = 2 * day),
            formalLog(id = 3, grade = 3, reviewedAt = 8 * day),
            formalLog(id = 4, grade = 1, reviewedAt = 10 * day)
        )
        val afterFirstGood = baseLogs + formalLog(id = 5, grade = 3, reviewedAt = 11 * day)
        val afterSecondGood = afterFirstGood + formalLog(id = 6, grade = 3, reviewedAt = 15 * day)
        val afterThirdGood = afterSecondGood + formalLog(id = 7, grade = 3, reviewedAt = 28 * day)

        assertFalse(ReviewEngine.isTrainingComplete(false, afterFirstGood, currentLogId = 5))
        assertFalse(ReviewEngine.isTrainingComplete(false, afterSecondGood, currentLogId = 6))
        assertTrue(ReviewEngine.isTrainingComplete(false, afterThirdGood, currentLogId = 7))
        assertEquals(28 * day, ReviewEngine.completionEventTime(true, afterThirdGood))
    }

    private fun formalLog(id: Long, grade: Int, reviewedAt: Long) = ReviewLog(
        id = id,
        entryId = 7,
        grade = grade,
        levelBefore = 1,
        levelAfter = 1,
        reviewedAt = reviewedAt,
        scheduledDueAt = reviewedAt - hour,
    )

    private fun duplicateLog(id: Long, reviewedAt: Long) = ReviewLog(
        id = id,
        entryId = 7,
        grade = 3,
        levelBefore = 1,
        levelAfter = 1,
        reviewedAt = reviewedAt,
        scheduledDueAt = null,
    )
}
