package com.example.phraseecho.domain.model

/**
 * Daily activation chart data point.
 */
data class ChartPoint(
    /** Date as LocalDate.toEpochDay() (days since 1970-01-01) for X-axis positioning. */
    val date: Long,
    
    /** Number of distinct entries activated (grade >= 2) on this day. */
    val activating: Int
)

/**
 * Today's activation summary.
 */
data class TodayActivationSummary(
    /** Distinct entries activated today (grade >= 2). */
    val activatedToday: Int,
    
    /** Distinct entries reviewed today. */
    val totalReviewedToday: Int
) {
    /** Activation rate percentage (0-100). */
    val activationRate: Int
        get() = if (totalReviewedToday > 0) {
            (activatedToday * 100 / totalReviewedToday)
        } else {
            0
        }
}

/**
 * Today's review progress state.
 */
data class TodayProgressState(
    /** Distinct entries reviewed today. */
    val reviewedCount: Int,
    
    /** Remaining entries due before the end of today. */
    val remainingDueCount: Int
) {
    /** Total target = reviewed + remaining due. */
    val totalTarget: Int
        get() = reviewedCount + remainingDueCount
    
    /** Progress ratio in [0.0, 1.0]. */
    val progress: Float
        get() = if (totalTarget > 0) {
            (reviewedCount.toFloat() / totalTarget).coerceAtMost(1f)
        } else {
            0f
        }
}
