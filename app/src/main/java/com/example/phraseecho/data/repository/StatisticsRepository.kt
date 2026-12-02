package com.example.phraseecho.data.repository

import androidx.room.withTransaction
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.local.dao.StatisticsDao
import com.example.phraseecho.data.local.dao.StatisticsEntryRow
import com.example.phraseecho.data.local.dao.StatisticsLogRow
import com.example.phraseecho.data.local.dao.StatisticsRadioRow
import com.example.phraseecho.domain.logic.ReviewEngine
import com.example.phraseecho.domain.model.AddedCompletedPoint
import com.example.phraseecho.domain.model.AddedCompletedStatistics
import com.example.phraseecho.domain.model.ContinuousTrainingStatistics
import com.example.phraseecho.domain.model.DailyTrainingPoint
import com.example.phraseecho.domain.model.LibraryStatistics
import com.example.phraseecho.domain.model.RecentPhraseStatistics
import com.example.phraseecho.domain.model.StatisticsSnapshot
import com.example.phraseecho.domain.model.TodayStatistics
import com.example.phraseecho.domain.model.Training30DaysStatistics
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

private const val DAY_MS = 24L * 60L * 60L * 1000L

private data class RawStatisticsSnapshot(
    val entries: List<StatisticsEntryRow>,
    val logs: List<StatisticsLogRow>,
    val formalEvidenceStart: Long?,
    val currentlyTrainable: Int,
    val radioRows: List<StatisticsRadioRow>
)

/** Builds all statistics from one Room transaction and one captured clock value. */
class StatisticsRepository @Inject constructor(
    private val database: AppDatabase,
    private val dao: StatisticsDao
) {

    suspend fun loadSnapshot(
        langCode: String,
        categoryId: Long?,
        now: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): StatisticsSnapshot {
        val raw = database.withTransaction {
            val today = Instant.ofEpochMilli(now).atZone(zoneId).toLocalDate()
            val thirtyStart = today.minusDays(29).atStartOfDay(zoneId).toInstant().toEpochMilli()
            RawStatisticsSnapshot(
                entries = dao.getEntriesForStatistics(langCode, categoryId),
                logs = dao.getReviewLogsForStatistics(langCode, categoryId, now),
                formalEvidenceStart = dao.getFormalEvidenceStart(now),
                currentlyTrainable = dao.getCurrentlyTrainableCount(langCode, categoryId, now),
                radioRows = dao.getRadioRowsForStatistics(langCode, categoryId, thirtyStart, now)
            )
        }
        return buildSnapshot(raw, now, zoneId)
    }

    private fun buildSnapshot(
        raw: RawStatisticsSnapshot,
        now: Long,
        zoneId: ZoneId
    ): StatisticsSnapshot {
        val today = Instant.ofEpochMilli(now).atZone(zoneId).toLocalDate()
        val todayStart = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val thirtyStart = today.minusDays(29).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val sevenStart = today.minusDays(6).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val firstFormalAt = raw.formalEvidenceStart

        var logIndex = 0
        var total = 0
        var training = 0
        var completed = 0
        var recentTotal = 0
        var recentUnstarted = 0
        var recentTraining = 0
        var recentNearlyComplete = 0
        var recentCompleted = 0
        var overdueUnstarted = 0
        var completedOpportunities = 0
        var forgot = 0
        var fuzzy = 0
        var good = 0
        var recentFormalLogCount = 0
        var tenOrMoreRecentLogs = 0
        var oneToThreeEntries = 0
        var fourToSixEntries = 0
        var sevenToNineEntries = 0
        var tenOrMoreEntries = 0
        var activityEntries7Count = 0
        var activityEntries30Count = 0
        var nearlyComplete7Count = 0
        var nearlyComplete30Count = 0
        var addedLast7Days = 0
        var addedLast30Days = 0
        val activityDays7 = HashSet<Long>()
        val activityDays30 = HashSet<Long>()
        val dailyActivityCounts = HashMap<Long, Int>()
        val completionByDay = HashMap<Long, Int>()
        val addedByDay = HashMap<Long, Int>()

        for (entry in raw.entries) {
            total++
            if (entry.isMastered) completed++ else training++

            val completionAccumulator = ReviewEngine.CompletionHistoryAccumulator()
            // Dates completions made under both the v5.0 24h rule and the v5.1 rule.
            val completionEvidence = ReviewEngine.CompletionHistoryAccumulator(
                ReviewEngine.COMPLETION_EVIDENCE_MIN_SPAN_MS
            )
            var formalCount = 0
            var entryRecentFormalCount = 0
            var hasActivity7 = false
            var hasActivity30 = false
            var lastActivityDay: Long? = null

            while (logIndex < raw.logs.size && raw.logs[logIndex].entryId == entry.id) {
                val log = raw.logs[logIndex++]
                val isFormal = log.scheduledDueAt != null
                if (isFormal) {
                    formalCount++
                    completionAccumulator.add(log.grade, log.reviewedAt)
                    completionEvidence.add(log.grade, log.reviewedAt)
                    if (log.reviewedAt >= todayStart) {
                        completedOpportunities++
                        when (log.grade) {
                            1 -> forgot++
                            2 -> fuzzy++
                            3 -> good++
                        }
                    }
                    if (log.reviewedAt >= thirtyStart) {
                        entryRecentFormalCount++
                        recentFormalLogCount++
                    }
                }

                val activity = isActivity(log, firstFormalAt)
                if (activity && log.reviewedAt >= thirtyStart) {
                    hasActivity30 = true
                    val day = epochDay(log.reviewedAt, zoneId)
                    if (day != lastActivityDay) {
                        dailyActivityCounts[day] = (dailyActivityCounts[day] ?: 0) + 1
                        lastActivityDay = day
                    }
                }
                if (activity && log.reviewedAt >= sevenStart) {
                    hasActivity7 = true
                    activityDays7 += epochDay(log.reviewedAt, zoneId)
                }
                if (activity && log.reviewedAt >= thirtyStart) {
                    activityDays30 += epochDay(log.reviewedAt, zoneId)
                }
            }

            val completion = completionAccumulator.summary()
            val nearlyComplete = ReviewEngine.isTrainingNearlyComplete(
                alreadyMastered = entry.isMastered,
                summary = completion,
                nowMs = now
            )
            if (hasActivity7) activityEntries7Count++
            if (hasActivity30) activityEntries30Count++
            if (hasActivity7 && nearlyComplete) nearlyComplete7Count++
            if (hasActivity30 && nearlyComplete) nearlyComplete30Count++

            if (!entry.isMastered) {
                when {
                    formalCount in 1..3 -> oneToThreeEntries++
                    formalCount in 4..6 -> fourToSixEntries++
                    formalCount in 7..9 -> sevenToNineEntries++
                    formalCount >= 10 -> {
                        tenOrMoreEntries++
                        tenOrMoreRecentLogs += entryRecentFormalCount
                    }
                }
            }

            entry.directCapturedAt?.takeIf { it <= now }?.let {
                val day = epochDay(it, zoneId)
                addedByDay[day] = (addedByDay[day] ?: 0) + 1
                if (capturedInWindow(it, sevenStart, now)) addedLast7Days++
                if (capturedInWindow(it, thirtyStart, now)) {
                    addedLast30Days++
                    recentTotal++
                    when {
                        entry.isMastered -> recentCompleted++
                        nearlyComplete -> recentNearlyComplete++
                        formalCount == 0 -> recentUnstarted++
                        else -> recentTraining++
                    }
                    if (!entry.isMastered && it <= now - DAY_MS && formalCount == 0) {
                        overdueUnstarted++
                    }
                }
            }

            if (entry.isMastered) {
                completionEvidence.summary().completionAtEnd?.let { proofAt ->
                    val day = epochDay(proofAt, zoneId)
                    completionByDay[day] = (completionByDay[day] ?: 0) + 1
                }
            }
        }

        val todayEpochDay = epochDay(now, zoneId)
        val sevenEpochDay = epochDay(sevenStart, zoneId)
        val thirtyEpochDay = epochDay(thirtyStart, zoneId)
        val completedLast7Days = sumInRange(completionByDay, sevenEpochDay, todayEpochDay)
        val completedLast30Days = sumInRange(completionByDay, thirtyEpochDay, todayEpochDay)

        val daily = (29L downTo 0L).map { daysAgo ->
            val day = today.minusDays(daysAgo).toEpochDay()
            DailyTrainingPoint(day, dailyActivityCounts[day] ?: 0)
        }
        val evidenceDay = firstFormalAt?.let { epochDay(it, zoneId) }
        val firstCompleteWindow = evidenceDay?.plus(6)
        val addedCompletedPoints = (55L downTo 0L).map { daysAgo ->
            val day = today.minusDays(daysAgo).toEpochDay()
            AddedCompletedPoint(
                epochDay = day,
                added = rolling7(addedByDay, day),
                completed = rolling7(completionByDay, day),
                isAvailable = firstCompleteWindow != null && day >= firstCompleteWindow
            )
        }

        val radioEntries = raw.radioRows.count { it.lastHeardAt >= sevenStart }
        val radioEntries30 = raw.radioRows.count { it.lastHeardAt >= thirtyStart }
        val radioTodayEntries = raw.radioRows.count { it.lastHeardAt >= todayStart }

        return StatisticsSnapshot(
            library = LibraryStatistics(total = total, training = training, completed = completed),
            today = TodayStatistics(
                completedOpportunities = completedOpportunities,
                currentlyTrainable = raw.currentlyTrainable,
                forgot = forgot,
                fuzzy = fuzzy,
                good = good,
                radioCount = radioTodayEntries
            ),
            training30Days = Training30DaysStatistics(
                distinctEntries = activityEntries30Count,
                daily = daily,
                distinctEntriesLast7Days = activityEntries7Count,
                trainingDaysLast7Days = activityDays7.size,
                radioDistinctLast7Days = radioEntries,
                trainingDaysLast30Days = activityDays30.size,
                radioDistinctLast30Days = radioEntries30,
                addedLast7Days = addedLast7Days,
                addedLast30Days = addedLast30Days,
                completedLast7Days = completedLast7Days,
                completedLast30Days = completedLast30Days,
                nearlyCompleteLast7Days = nearlyComplete7Count,
                nearlyCompleteLast30Days = nearlyComplete30Count
            ),
            addedCompleted = AddedCompletedStatistics(
                daily = addedCompletedPoints,
                firstCompleteWindowEpochDay = firstCompleteWindow
            ),
            recentPhrases = RecentPhraseStatistics(
                total = recentTotal,
                unstarted = recentUnstarted,
                training = recentTraining,
                nearlyComplete = recentNearlyComplete,
                completed = recentCompleted,
                overdueUnstarted = overdueUnstarted
            ),
            continuousTraining = ContinuousTrainingStatistics(
                oneToThreeEntries = oneToThreeEntries,
                fourToSixEntries = fourToSixEntries,
                sevenToNineEntries = sevenToNineEntries,
                tenOrMoreEntries = tenOrMoreEntries,
                tenOrMoreRecentLogs = tenOrMoreRecentLogs,
                recentFormalLogCount = recentFormalLogCount
            )
        )
    }

    private fun isActivity(log: StatisticsLogRow, firstFormalAt: Long?): Boolean =
        log.scheduledDueAt != null || firstFormalAt == null || log.reviewedAt < firstFormalAt

    private fun capturedInWindow(timestamp: Long?, start: Long, end: Long): Boolean =
        timestamp != null && timestamp >= start && timestamp <= end

    private fun epochDay(timestamp: Long, zoneId: ZoneId): Long =
        Instant.ofEpochMilli(timestamp).atZone(zoneId).toLocalDate().toEpochDay()

    private fun rolling7(values: Map<Long, Int>, endDay: Long): Int =
        (0L..6L).sumOf { values[endDay - it] ?: 0 }

    private fun sumInRange(values: Map<Long, Int>, startDay: Long, endDay: Long): Int =
        values.asSequence().filter { it.key in startDay..endDay }.sumOf { it.value }
}
