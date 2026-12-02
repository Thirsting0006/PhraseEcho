package com.example.phraseecho.domain.logic

import com.example.phraseecho.domain.model.ReviewContext
import com.example.phraseecho.domain.model.ReviewGrade
import com.example.phraseecho.domain.model.ReviewResult
import com.example.phraseecho.data.local.entity.ReviewLog
import com.example.phraseecho.domain.constants.ReviewTiming
import com.example.phraseecho.domain.constants.TimeConstants
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin Spaced Repetition Engine.
 * Implements EchoFlow v5.4 scoring:
 * - First formal grade on a new phrase -> 4h
 * - Good -> x3; Fuzzy -> clamp(currentInterval, 24h, 3d)
 * - Forgot -> 24h (3d on consecutive second Forgot)
 * - No new 30d Cooling triggers; handles legacy Cooling return only; EF returned unchanged.
 * - 7-day active-training completion span.
 *
 * NO Android dependencies - can be tested independently.
 */
object ReviewEngine {

    /** Minimal formal-log shape shared by online completion and statistics reconstruction. */
    internal data class CompletionLog(
        val id: Long,
        val grade: Int,
        val reviewedAt: Long,
        val scheduledDueAt: Long?
    )

    internal data class CompletionHistorySummary(
        val trailingGoodCount: Int,
        val trailingGoodRunStartAt: Long?,
        val completionAtEnd: Long?
    )

    /**
     * Incremental completion state machine for already ordered formal logs.
     * [minimumSpanMs] defaults to the v5.1 online completion span; statistics
     * pass [COMPLETION_EVIDENCE_MIN_SPAN_MS] to date completions made under
     * the earlier 24h rule as well.
     */
    internal class CompletionHistoryAccumulator(
        private val minimumSpanMs: Long = COMPLETION_MIN_SPAN_MS
    ) {
        private var goodRunCount = 0
        private var goodRunStartAt: Long? = null
        private var completionAtEnd: Long? = null

        fun add(grade: Int, reviewedAt: Long) {
            if (grade != ReviewGrade.GOOD.code) {
                goodRunCount = 0
                goodRunStartAt = null
                completionAtEnd = null
                return
            }

            if (goodRunCount == 0) goodRunStartAt = reviewedAt
            goodRunCount++
            completionAtEnd = null
            if (goodRunCount >= 3) {
                val start = goodRunStartAt ?: reviewedAt
                if (reviewedAt >= safeBoundary(start, minimumSpanMs)) {
                    completionAtEnd = reviewedAt
                }
            }
        }

        fun summary(): CompletionHistorySummary = CompletionHistorySummary(
            trailingGoodCount = goodRunCount,
            trailingGoodRunStartAt = goodRunStartAt,
            completionAtEnd = completionAtEnd
        )
    }
    
    // ========== Constants ==========
    /** Minimum span of an unbroken formal Good run for online completion and nearly-complete checks (7d). */
    const val COMPLETION_MIN_SPAN_MS = 7 * TimeConstants.DAY_MS
    /** Minimum completion evidence span from v5.0 (24h), used only to date historical completions in Statistics. */
    const val COMPLETION_EVIDENCE_MIN_SPAN_MS = 24 * TimeConstants.HOUR_MS

    // Interval Thresholds for Level Mapping
    private const val LEVEL_1_MAX = 12 * TimeConstants.HOUR_MS           // < 12 hours
    private const val LEVEL_2_MAX = 3 * TimeConstants.DAY_MS             // 12h - 3 days
    private const val LEVEL_3_MAX = 7 * TimeConstants.DAY_MS             // 3 - 7 days
    private const val LEVEL_4_MAX = 21 * TimeConstants.DAY_MS            // 7 - 21 days
    // Level 5: >= 21 days

    // ========== EchoFlow Interval Constants ==========
    private const val FIRST_REVIEW_INTERVAL = ReviewTiming.INITIAL_REVIEW_INTERVAL_MS  // 4h after first formal grade
    private const val GOOD_MULTIPLIER = 3.0                                          // Fixed Good multiplier
    private const val FAILURE_MIN_INTERVAL = 24 * TimeConstants.HOUR_MS              // Forgot interval; Fuzzy lower bound
    private const val FAILURE_MAX_INTERVAL = 3 * TimeConstants.DAY_MS                // Fuzzy upper bound; consecutive Forgot

    // Legacy Cooling detection only (no new Cooling entries created as of v5.4)
    private const val COOLING_INTERVAL = ReviewTiming.COOLING_INTERVAL_MS
    private const val COOLING_RETURN_INTERVAL = 24 * TimeConstants.HOUR_MS

    /** Returns whether this grade is the return of a legacy Cooling entry (interval >= 30d and level <= 3). */
    private fun isCoolingReturn(currentInterval: Long, level: Int): Boolean {
        return currentInterval >= COOLING_INTERVAL && level <= 3
    }

    /**
     * Unified EchoFlow v5.4 scoring entry point.
     * EF is returned unchanged; no new Cooling is triggered.
     */
    fun calculate(context: ReviewContext): ReviewResult {
        // Prefer persisted entryLevel for legacy Cooling detection, falling back to interval mapping
        val entryLevel = if (context.entryLevel > 0) context.entryLevel else mapIntervalToLevel(context.currentInterval)

        val newInterval = calculateNewInterval(
            currentInterval = context.currentInterval,
            level = entryLevel,
            grade = context.grade,
            lastGrade = context.lastGrade
        )

        val newStreak = when (context.grade) {
            ReviewGrade.GOOD -> context.currentStreak + 1
            else -> 0
        }

        val newLevel = mapIntervalToLevel(newInterval)

        val newMaxLevelReached = if (context.grade == ReviewGrade.GOOD) {
            maxOf(context.maxLevelReached, newLevel)
        } else {
            context.maxLevelReached
        }

        return ReviewResult(
            nextInterval = newInterval,
            nextEf = context.currentEf,
            newLevel = newLevel,
            newStreak = newStreak,
            newMaxLevelReached = newMaxLevelReached
        )
    }

    /**
     * Determines whether the current formal grade completes active training.
     *
     * Only logs with non-null scheduledDueAt count as formal reviews; duplicate captures
     * and legacy logs are transparent to Good runs. [currentLogId] disambiguates position
     * even under device clock rollback.
     */
    fun isTrainingComplete(
        alreadyMastered: Boolean,
        logs: List<ReviewLog>,
        currentLogId: Long
    ): Boolean {
        if (alreadyMastered) return true

        val formalLogs = orderedFormalEvidence(logs)
        val currentIndex = formalLogs.indexOfFirst { it.id == currentLogId }
        if (currentIndex < 0 || formalLogs[currentIndex].grade != ReviewGrade.GOOD.code) {
            return false
        }
        return analyzeOrderedCompletionHistory(formalLogs.subList(0, currentIndex + 1)).completionAtEnd != null
    }

    /**
     * Returns the completion event time of a currently mastered entry: the last
     * formal log, when it ends a Good run meeting the minimum completion
     * evidence (3 Goods spanning 24h, valid for both v5.0 and v5.1 completions).
     * Mastered entries receive no later formal logs, so this is the log that
     * completed training. Null means there is no verifiable proof.
     * This deliberately accepts the complete log history; callers must not use
     * a short reporting window to rebuild completion.
     */
    fun completionEventTime(
        isMastered: Boolean,
        logs: List<ReviewLog>
    ): Long? {
        if (!isMastered) return null
        val accumulator = CompletionHistoryAccumulator(COMPLETION_EVIDENCE_MIN_SPAN_MS)
        for (log in orderedFormalEvidence(logs)) accumulator.add(log.grade, log.reviewedAt)
        return accumulator.summary().completionAtEnd
    }

    /**
     * Returns whether an uncompleted entry is one formal Good away from the
     * minimum consecutive-Good completion run, while still lacking a valid
     * completion event under the v5 timing rule.
     */
    fun isTrainingNearlyComplete(
        alreadyMastered: Boolean,
        logs: List<ReviewLog>,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (alreadyMastered) return false
        val summary = analyzeCompletionHistory(logs)
        return isTrainingNearlyComplete(alreadyMastered, summary, nowMs)
    }

    /** Applies the persisted completion/nearly-complete rule to a one-pass summary. */
    internal fun isTrainingNearlyComplete(
        alreadyMastered: Boolean,
        summary: CompletionHistorySummary,
        nowMs: Long
    ): Boolean {
        if (alreadyMastered || summary.trailingGoodCount < 2 || summary.completionAtEnd != null) return false
        val runStartTime = summary.trailingGoodRunStartAt ?: return false
        return nowMs >= safeBoundary(runStartTime, COMPLETION_MIN_SPAN_MS)
    }

    /**
     * Runs the completion state machine once over an already ordered formal history.
     * The DAO supplies this order for statistics; online callers use the sorting wrapper.
     */
    internal fun analyzeOrderedCompletionHistory(
        logs: List<CompletionLog>
    ): CompletionHistorySummary {
        val accumulator = CompletionHistoryAccumulator()
        for (log in logs) {
            accumulator.add(log.grade, log.reviewedAt)
        }
        return accumulator.summary()
    }

    private fun analyzeCompletionHistory(logs: List<ReviewLog>): CompletionHistorySummary =
        analyzeOrderedCompletionHistory(orderedFormalEvidence(logs))

    private fun orderedFormalEvidence(logs: List<ReviewLog>): List<CompletionLog> = logs.asSequence()
        .filter { it.scheduledDueAt != null }
        .map { CompletionLog(it.id, it.grade, it.reviewedAt, it.scheduledDueAt) }
        .sortedWith(compareBy<CompletionLog>({ it.reviewedAt }, { it.id }))
        .toList()
    
    /**
     * Unified EchoFlow v5.4 interval calculation:
     * new phrase first grade -> legacy Cooling return -> Forgot/Fuzzy -> Good.
     */
    private fun calculateNewInterval(
        currentInterval: Long,
        level: Int,
        grade: ReviewGrade,
        lastGrade: ReviewGrade?
    ): Long {
        // 1. First formal grade on a new phrase: 4h for any grade
        if (currentInterval == 0L) return FIRST_REVIEW_INTERVAL

        // 2. Legacy Cooling return: 24h for non-Good, 24h * 3 for Good
        if (isCoolingReturn(currentInterval, level)) {
            return if (grade == ReviewGrade.GOOD) {
                goodInterval(COOLING_RETURN_INTERVAL)
            } else {
                COOLING_RETURN_INTERVAL
            }
        }

        return when (grade) {
            ReviewGrade.GOOD -> goodInterval(currentInterval)
            // 3. Consecutive second Forgot -> 3d, otherwise 24h
            ReviewGrade.FORGOT -> if (lastGrade == ReviewGrade.FORGOT) FAILURE_MAX_INTERVAL else FAILURE_MIN_INTERVAL
            ReviewGrade.FUZZY -> currentInterval.coerceIn(FAILURE_MIN_INTERVAL, FAILURE_MAX_INTERVAL)
        }
    }

    private fun goodInterval(currentInterval: Long): Long = (currentInterval * GOOD_MULTIPLIER).toLong()

    private fun safeBoundary(start: Long, span: Long): Long =
        if (start > Long.MAX_VALUE - span) Long.MAX_VALUE else start + span

    /**
     * Map interval (in milliseconds) to display level (1-5).
     * 
     * Level 1: < 12 hours
     * Level 2: 12 hours - 3 days
     * Level 3: 3 - 7 days
     * Level 4: 7 - 21 days
     * Level 5: > 21 days
     */
    fun mapIntervalToLevel(intervalMs: Long): Int {
        return when {
            intervalMs < LEVEL_1_MAX -> 1
            intervalMs < LEVEL_2_MAX -> 2
            intervalMs < LEVEL_3_MAX -> 3
            intervalMs < LEVEL_4_MAX -> 4
            else -> 5
        }
    }
}
