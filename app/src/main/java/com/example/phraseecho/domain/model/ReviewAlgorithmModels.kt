package com.example.phraseecho.domain.model

/**
 * Inputs required for the EchoFlow spaced-repetition calculation.
 * All time values are in milliseconds.
 */
data class ReviewContext(
    val currentInterval: Long,      // In milliseconds (0 for new entries)
    val currentEf: Double,          // Legacy Easiness Factor (default 2.5; preserved unchanged in v5.2+)
    val maxLevelReached: Int,       // Historic peak level (1-5)
    val grade: ReviewGrade,         // FORGOT(1), FUZZY(2), GOOD(3)
    val currentStreak: Int,         // Current consecutive formal Good streak
    val lastGrade: ReviewGrade? = null,  // Previous formal grade (null for new entries)
    val totalReviews: Int = 0,           // Cumulative review count before this grade
    val entryLevel: Int = 0              // Persisted entry.level used for legacy Cooling return detection
)

/**
 * Result of the EchoFlow spaced-repetition calculation.
 * All time values are in milliseconds. Active-training completion is evaluated
 * separately from formal ReviewLog history in the repository transaction.
 */
data class ReviewResult(
    val nextInterval: Long,         // New scheduled interval (ms)
    val nextEf: Double,             // New Easiness Factor
    val newLevel: Int,              // UI display level (1-5), mapped from interval
    val newStreak: Int,             // New streak count after this review
    val newMaxLevelReached: Int     // Historic peak after this review
)
