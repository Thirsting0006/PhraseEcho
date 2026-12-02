package com.example.phraseecho.domain.model

/** Immutable, single-now snapshot used by the statistics screen. */
data class StatisticsSnapshot(
    val library: LibraryStatistics,
    val today: TodayStatistics,
    val training30Days: Training30DaysStatistics,
    val addedCompleted: AddedCompletedStatistics,
    val recentPhrases: RecentPhraseStatistics,
    val continuousTraining: ContinuousTrainingStatistics
)

data class LibraryStatistics(val total: Int, val training: Int, val completed: Int)

data class TodayStatistics(
    val completedOpportunities: Int,
    val currentlyTrainable: Int,
    val forgot: Int,
    val fuzzy: Int,
    val good: Int,
    val radioCount: Int = 0
) {
    val totalOpportunities: Int get() = completedOpportunities + currentlyTrainable
}

data class Training30DaysStatistics(
    val distinctEntries: Int,
    val daily: List<DailyTrainingPoint>,
    val distinctEntriesLast7Days: Int,
    val trainingDaysLast7Days: Int,
    val radioDistinctLast7Days: Int,
    val trainingDaysLast30Days: Int = 0,
    val radioDistinctLast30Days: Int = 0,
    val addedLast7Days: Int = 0,
    val addedLast30Days: Int = 0,
    val completedLast7Days: Int = 0,
    val completedLast30Days: Int = 0,
    val nearlyCompleteLast7Days: Int = 0,
    val nearlyCompleteLast30Days: Int = 0
)

data class DailyTrainingPoint(val epochDay: Long, val count: Int)

data class AddedCompletedStatistics(
    val daily: List<AddedCompletedPoint>,
    val firstCompleteWindowEpochDay: Long?
)

data class AddedCompletedPoint(
    val epochDay: Long,
    val added: Int,
    val completed: Int,
    /** False means the point predates the first complete v5 rolling window. */
    val isAvailable: Boolean = true
)

data class RecentPhraseStatistics(
    val total: Int,
    val unstarted: Int,
    val training: Int,
    val nearlyComplete: Int,
    val completed: Int,
    val overdueUnstarted: Int
)

data class ContinuousTrainingStatistics(
    val oneToThreeEntries: Int,
    val fourToSixEntries: Int,
    val sevenToNineEntries: Int,
    val tenOrMoreEntries: Int,
    val tenOrMoreRecentLogs: Int,
    val recentFormalLogCount: Int
) {
    val tenOrMoreShare: Float?
        get() = recentFormalLogCount.takeIf { it > 0 }
            ?.let { tenOrMoreRecentLogs.toFloat() / it }
}
