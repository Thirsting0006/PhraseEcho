package com.example.phraseecho.domain.logic

import com.example.phraseecho.domain.model.ReviewContext
import com.example.phraseecho.domain.model.ReviewGrade
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests for EchoFlow v5.4 scoring in [ReviewEngine]:
 * - First formal grade on a new phrase -> 4h for any grade
 * - Good -> x3 (no EF, no post-10 boost, no fast-recovery floor)
 * - Fuzzy -> clamp(currentInterval, 24h, 3d)
 * - Forgot -> 24h (3d on consecutive second Forgot)
 * - No new Cooling triggers; legacy Cooling return follows v5.1 rules
 * - EF returned unchanged
 */
class ReviewEngineTest {

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private const val HOUR_MS = 60 * 60 * 1000L
    }

    private fun context(
        currentInterval: Long,
        grade: ReviewGrade,
        totalReviews: Int = 3,
        entryLevel: Int = 0,
        maxLevelReached: Int = 1,
        currentEf: Double = 2.5,
        currentStreak: Int = 0,
        lastGrade: ReviewGrade? = ReviewGrade.GOOD
    ) = ReviewContext(
        currentInterval = currentInterval,
        currentEf = currentEf,
        maxLevelReached = maxLevelReached,
        grade = grade,
        currentStreak = currentStreak,
        lastGrade = lastGrade,
        totalReviews = totalReviews,
        entryLevel = entryLevel
    )

    // ========== First Formal Grade on New Entry ==========

    @Test
    fun `新句首次评分 - 任意Grade都4小时后`() {
        for (grade in ReviewGrade.values()) {
            val result = ReviewEngine.calculate(context(0L, grade, totalReviews = 0, lastGrade = null))
            assertEquals(grade.name, 4 * HOUR_MS, result.nextInterval)
            assertEquals(1, result.newLevel)
        }
    }

    // ========== Good ==========

    @Test
    fun `Good - 间隔固定乘3并更新Level与maxLevelReached`() {
        val result = ReviewEngine.calculate(context(4 * HOUR_MS, ReviewGrade.GOOD, currentStreak = 1))
        assertEquals(12 * HOUR_MS, result.nextInterval)
        assertEquals(2, result.newLevel)
        assertEquals(2, result.newMaxLevelReached)
        assertEquals(2, result.newStreak)
    }

    @Test
    fun `Good - 复习满10次后不再额外加速`() {
        val result = ReviewEngine.calculate(context(2 * DAY_MS, ReviewGrade.GOOD, totalReviews = 15, currentEf = 3.0))
        assertEquals(6 * DAY_MS, result.nextInterval)
    }

    @Test
    fun `Good - 不再使用快速归位下限`() {
        val result = ReviewEngine.calculate(context(DAY_MS, ReviewGrade.GOOD, maxLevelReached = 5))
        assertEquals(3 * DAY_MS, result.nextInterval)
        assertEquals(3, result.newLevel)
        assertEquals(5, result.newMaxLevelReached)
    }

    @Test
    fun `Good - 长间隔继续增长到Level5`() {
        val result = ReviewEngine.calculate(context(10 * DAY_MS, ReviewGrade.GOOD, maxLevelReached = 4))
        assertEquals(30 * DAY_MS, result.nextInterval)
        assertEquals(5, result.newLevel)
        assertEquals(5, result.newMaxLevelReached)
    }

    @Test
    fun `Good - 超大间隔饱和而不溢出为负数`() {
        val result = ReviewEngine.calculate(context(Long.MAX_VALUE / 2, ReviewGrade.GOOD))
        assertEquals(Long.MAX_VALUE, result.nextInterval)
    }

    // ========== Fuzzy ==========

    @Test
    fun `Fuzzy - 短间隔抬到1天`() {
        val result = ReviewEngine.calculate(context(4 * HOUR_MS, ReviewGrade.FUZZY, currentStreak = 2))
        assertEquals(DAY_MS, result.nextInterval)
        assertEquals(2, result.newLevel)
        assertEquals(0, result.newStreak)
    }

    @Test
    fun `Fuzzy - 1到3天之间保持当前间隔`() {
        val result = ReviewEngine.calculate(context(2 * DAY_MS, ReviewGrade.FUZZY))
        assertEquals(2 * DAY_MS, result.nextInterval)
    }

    @Test
    fun `Fuzzy - 长间隔压到3天且maxLevelReached不变`() {
        val result = ReviewEngine.calculate(context(20 * DAY_MS, ReviewGrade.FUZZY, maxLevelReached = 4))
        assertEquals(3 * DAY_MS, result.nextInterval)
        assertEquals(3, result.newLevel)
        assertEquals(4, result.newMaxLevelReached)
    }

    // ========== Forgot ==========

    @Test
    fun `Forgot - 短间隔改为1天`() {
        val result = ReviewEngine.calculate(context(4 * HOUR_MS, ReviewGrade.FORGOT, currentStreak = 3))
        assertEquals(DAY_MS, result.nextInterval)
        assertEquals(2, result.newLevel)
        assertEquals(0, result.newStreak)
    }

    @Test
    fun `Forgot - 长间隔也改为1天`() {
        val result = ReviewEngine.calculate(context(20 * DAY_MS, ReviewGrade.FORGOT, maxLevelReached = 4))
        assertEquals(DAY_MS, result.nextInterval)
        assertEquals(4, result.newMaxLevelReached)
    }

    // ========== EF ==========

    @Test
    fun `EF - 任意Grade都原样返回`() {
        for (grade in ReviewGrade.values()) {
            val result = ReviewEngine.calculate(context(2 * DAY_MS, grade, currentEf = 2.37, lastGrade = ReviewGrade.FUZZY))
            assertEquals(grade.name, 2.37, result.nextEf, 0.0)
        }
    }

    // ========== No New Cooling (v5.4) ==========

    @Test
    fun `不再冷却 - 第12次Level2的Forgot和Fuzzy都按普通失败处理`() {
        val forgot = ReviewEngine.calculate(context(2 * DAY_MS, ReviewGrade.FORGOT, totalReviews = 11, entryLevel = 2, lastGrade = ReviewGrade.FUZZY))
        assertEquals(DAY_MS, forgot.nextInterval)
        assertEquals(2, forgot.newLevel)
        val fuzzy = ReviewEngine.calculate(context(2 * DAY_MS, ReviewGrade.FUZZY, totalReviews = 30, entryLevel = 2, lastGrade = ReviewGrade.FUZZY))
        assertEquals(2 * DAY_MS, fuzzy.nextInterval)
    }

    @Test
    fun `连续第二次Forgot - 3天后再听`() {
        val result = ReviewEngine.calculate(context(DAY_MS, ReviewGrade.FORGOT, totalReviews = 20, entryLevel = 2, lastGrade = ReviewGrade.FORGOT))
        assertEquals(3 * DAY_MS, result.nextInterval)
        assertEquals(3, result.newLevel)
        assertEquals(0, result.newStreak)
    }

    @Test
    fun `Forgot之前是Fuzzy或无记录 - 1天后再听`() {
        assertEquals(DAY_MS, ReviewEngine.calculate(context(2 * DAY_MS, ReviewGrade.FORGOT, lastGrade = ReviewGrade.FUZZY)).nextInterval)
        assertEquals(DAY_MS, ReviewEngine.calculate(context(2 * DAY_MS, ReviewGrade.FORGOT, lastGrade = null)).nextInterval)
    }

    // ========== Legacy Cooling Return (v5.1 Rules Retained) ==========

    @Test
    fun `遗留冷却回来 - 使用entryLevel识别 非Good给24h重练`() {
        for (grade in listOf(ReviewGrade.FORGOT, ReviewGrade.FUZZY)) {
            val result = ReviewEngine.calculate(context(30 * DAY_MS, grade, totalReviews = 20, entryLevel = 2, maxLevelReached = 2, lastGrade = ReviewGrade.FORGOT))
            assertEquals(grade.name, 24 * HOUR_MS, result.nextInterval)
            assertEquals(2, result.newLevel)
            assertEquals(2, result.newMaxLevelReached)
        }
    }

    @Test
    fun `遗留冷却回来 - Good从24h基准乘3`() {
        val result = ReviewEngine.calculate(context(30 * DAY_MS, ReviewGrade.GOOD, totalReviews = 15, entryLevel = 2, maxLevelReached = 2))
        assertEquals(3 * DAY_MS, result.nextInterval)
        assertEquals(3, result.newLevel)
        assertEquals(3, result.newMaxLevelReached)
    }

    @Test
    fun `无entryLevel时按间隔映射 - 30天为Level5不视为冷却回来`() {
        val result = ReviewEngine.calculate(context(30 * DAY_MS, ReviewGrade.GOOD, totalReviews = 15))
        assertEquals(90 * DAY_MS, result.nextInterval)
        assertEquals(5, result.newLevel)
    }

    // ========== Level Mapping ==========

    @Test
    fun `Level映射边界`() {
        assertEquals(1, ReviewEngine.mapIntervalToLevel(12 * HOUR_MS - 1))
        assertEquals(2, ReviewEngine.mapIntervalToLevel(12 * HOUR_MS))
        assertEquals(3, ReviewEngine.mapIntervalToLevel(3 * DAY_MS))
        assertEquals(4, ReviewEngine.mapIntervalToLevel(7 * DAY_MS))
        assertEquals(5, ReviewEngine.mapIntervalToLevel(21 * DAY_MS))
    }
}
