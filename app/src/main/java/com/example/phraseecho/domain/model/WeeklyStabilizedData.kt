package com.example.phraseecho.domain.model

/**
 * Weekly stabilization summary comparing this week vs. last week.
 */
data class WeeklyStabilizedData(
    val thisWeekTotal: Int,      // Total entries reviewed this week
    val thisWeekStable: Int,     // Stabilized entries this week
    val lastWeekTotal: Int,      // Total entries reviewed last week
    val lastWeekStable: Int      // Stabilized entries last week
)
