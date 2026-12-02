package com.example.phraseecho.data.repository

import android.util.Log
import com.example.phraseecho.data.local.dao.EntryDao
import com.example.phraseecho.data.local.dao.ReviewLogDao
import com.example.phraseecho.data.local.entity.ReviewLog
import com.example.phraseecho.domain.constants.TimeConstants
import com.example.phraseecho.domain.model.ChartPoint
import com.example.phraseecho.domain.model.ReviewGrade
import com.example.phraseecho.domain.model.TodayActivationSummary
import com.example.phraseecho.domain.model.TodayProgressState
import com.example.phraseecho.domain.model.WeeklyStabilizedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/**
 * Internal helper owning level/purity/distribution statistics, daily activation
 * dynamics, today progress summaries, and weekly stabilization queries.
 */
internal class StatisticsRepositoryHelper(
    private val entryDao: EntryDao,
    private val reviewLogDao: ReviewLogDao
) {
    fun getCountByLevel(langCode: String, minLevel: Int): Flow<Int> =
        entryDao.getCountByLevel(langCode, minLevel)

    fun getBlindListeningPurity(langCode: String): Flow<Float> =
        entryDao.getBlindListeningPurity(langCode)

    fun getLevelDistribution(langCode: String): Flow<List<Int>> = flow {
        val data = entryDao.getLevelDistributionRaw(langCode)
        emit(listOf(data.lv1, data.lv2, data.lv3, data.lv4, data.lv5))
    }

    suspend fun getMemoryDynamicsData(
        langCode: String,
        days: Int = 30
    ): List<ChartPoint> = withContext(Dispatchers.IO) {
        try {
            val sinceTimestamp = System.currentTimeMillis() - (days * TimeConstants.DAY_MS)
            val dailyData = reviewLogDao.getDailyMemoryDynamics(langCode, sinceTimestamp)
            val dataMap = dailyData.associateBy { it.date }

            val chartPoints = mutableListOf<ChartPoint>()
            val today = java.time.LocalDate.now()

            for (i in days downTo 0) {
                val date = today.minusDays(i.toLong())
                val dayData = dataMap[date.toString()]
                chartPoints.add(
                    ChartPoint(
                        date = date.toEpochDay(),
                        activating = dayData?.activatingCount ?: 0
                    )
                )
            }
            chartPoints
        } catch (e: Exception) {
            Log.e("EntryRepository", "Error getting memory dynamics data", e)
            emptyList()
        }
    }

    suspend fun getTodayActivationSummary(
        langCode: String
    ): TodayActivationSummary = withContext(Dispatchers.IO) {
        try {
            val activated = reviewLogDao.getTodayActivatedCount(langCode)
            val reviewed = reviewLogDao.getTodayReviewedCount(langCode)
            TodayActivationSummary(activated, reviewed)
        } catch (e: Exception) {
            Log.e("EntryRepository", "Error getting today activation summary", e)
            TodayActivationSummary(0, 0)
        }
    }

    suspend fun getTodayProgressState(
        langCode: String
    ): TodayProgressState = withContext(Dispatchers.IO) {
        try {
            val reviewedCount = reviewLogDao.getTodayReviewedCount(langCode)
            val todayEnd = java.time.LocalDate.now()
                .plusDays(1)
                .atStartOfDay(java.time.ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli() - 1
            val remainingDueCount = entryDao.getRemainingDueCount(langCode, todayEnd)
            TodayProgressState(reviewedCount, remainingDueCount)
        } catch (e: Exception) {
            Log.e("EntryRepository", "Error getting today progress state", e)
            TodayProgressState(0, 0)
        }
    }

    fun getCountByLevelAndCategory(langCode: String, categoryId: Long, minLevel: Int): Flow<Int> =
        entryDao.getCountByLevelAndCategory(langCode, categoryId, minLevel)

    fun getBlindListeningPurityByCategory(langCode: String, categoryId: Long): Flow<Float> =
        reviewLogDao.getBlindListeningPurityByCategory(langCode, categoryId)

    fun getLevelDistributionByCategory(langCode: String, categoryId: Long): Flow<List<Int>> = flow {
        val data = entryDao.getLevelDistributionByCategory(langCode, categoryId)
        emit(listOf(data.lv1, data.lv2, data.lv3, data.lv4, data.lv5))
    }

    suspend fun getMemoryDynamicsDataByCategory(
        langCode: String,
        categoryId: Long,
        days: Int = 30
    ): List<ChartPoint> = withContext(Dispatchers.IO) {
        try {
            val calendar = java.util.Calendar.getInstance()
            calendar.add(java.util.Calendar.DAY_OF_YEAR, -days)
            calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
            calendar.set(java.util.Calendar.MINUTE, 0)
            calendar.set(java.util.Calendar.SECOND, 0)
            calendar.set(java.util.Calendar.MILLISECOND, 0)
            val sinceTimestamp = calendar.timeInMillis

            val rawDynamics = reviewLogDao.getDailyMemoryDynamicsByCategory(langCode, categoryId, sinceTimestamp)
            val dateToActivating = rawDynamics.associate { it.date to it.activatingCount }

            val chartPoints = mutableListOf<ChartPoint>()
            val today = java.time.LocalDate.now()

            for (i in days downTo 0) {
                val date = today.minusDays(i.toLong())
                val activating = dateToActivating[date.toString()] ?: 0
                chartPoints.add(
                    ChartPoint(
                        date = date.toEpochDay(),
                        activating = activating
                    )
                )
            }
            chartPoints
        } catch (e: Exception) {
            Log.e("EntryRepository", "Error getting memory dynamics by category", e)
            emptyList()
        }
    }

    suspend fun getTodayActivationSummaryByCategory(
        langCode: String,
        categoryId: Long
    ): TodayActivationSummary = withContext(Dispatchers.IO) {
        try {
            val activated = reviewLogDao.getTodayActivatedCountByCategory(langCode, categoryId)
            val reviewed = reviewLogDao.getTodayReviewedCountByCategory(langCode, categoryId)
            TodayActivationSummary(activated, reviewed)
        } catch (e: Exception) {
            Log.e("EntryRepository", "Error getting today summary by category", e)
            TodayActivationSummary(0, 0)
        }
    }

    suspend fun getTodayProgressStateByCategory(
        langCode: String,
        categoryId: Long
    ): TodayProgressState = withContext(Dispatchers.IO) {
        try {
            val reviewedCount = reviewLogDao.getTodayReviewedCountByCategory(langCode, categoryId)
            val todayEnd = java.time.LocalDate.now()
                .plusDays(1)
                .atStartOfDay(java.time.ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli() - 1
            val remainingDueCount = entryDao.getRemainingDueCountByCategory(langCode, categoryId, todayEnd)
            TodayProgressState(reviewedCount, remainingDueCount)
        } catch (e: Exception) {
            Log.e("EntryRepository", "Error getting progress by category", e)
            TodayProgressState(0, 0)
        }
    }

    suspend fun getWeeklyStabilizedData(
        langCode: String,
        categoryId: Long? = null
    ): WeeklyStabilizedData = withContext(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis()
            val today = java.time.LocalDate.now()
            val zoneId = java.time.ZoneId.systemDefault()

            val thisMonday = today.with(java.time.DayOfWeek.MONDAY)
            val t3 = thisMonday.atStartOfDay(zoneId).toInstant().toEpochMilli()

            val thisSunday = thisMonday.plusDays(6)
            val thisSundayEnd = thisSunday.atTime(23, 59, 59, 999_000_000)
                .atZone(zoneId).toInstant().toEpochMilli()
            val t4 = minOf(thisSundayEnd, now)

            val lastMonday = thisMonday.minusWeeks(1)
            val t1 = lastMonday.atStartOfDay(zoneId).toInstant().toEpochMilli()

            val lastSunday = lastMonday.plusDays(6)
            val t2 = lastSunday.atTime(23, 59, 59, 999_000_000)
                .atZone(zoneId).toInstant().toEpochMilli()

            val bufferStart = t1 - TimeConstants.WEEK_MS

            val activeEntryIds = if (categoryId == null) {
                reviewLogDao.getActiveEntryIds(bufferStart, t4, langCode)
            } else {
                reviewLogDao.getActiveEntryIdsByCategory(bufferStart, t4, langCode, categoryId)
            }

            if (activeEntryIds.isEmpty()) {
                return@withContext WeeklyStabilizedData(0, 0, 0, 0)
            }

            val allLogs = reviewLogDao.getReviewLogsByEntries(activeEntryIds, bufferStart)
            val logsByEntry = allLogs.groupBy { it.entryId }

            var thisWeekTotal = 0
            var thisWeekStable = 0
            var lastWeekTotal = 0
            var lastWeekStable = 0

            for ((_, logs) in logsByEntry) {
                if (logs.any { it.reviewedAt >= t3 && it.reviewedAt <= t4 }) {
                    thisWeekTotal++
                }
                if (logs.any { it.reviewedAt >= t1 && it.reviewedAt <= t2 }) {
                    lastWeekTotal++
                }
                val stabilizingEventTime = detectStabilizingEvent(logs)
                if (stabilizingEventTime != null) {
                    if (stabilizingEventTime >= t3 && stabilizingEventTime <= t4) {
                        thisWeekStable++
                    } else if (stabilizingEventTime >= t1 && stabilizingEventTime <= t2) {
                        lastWeekStable++
                    }
                }
            }

            WeeklyStabilizedData(
                thisWeekTotal = thisWeekTotal,
                thisWeekStable = thisWeekStable,
                lastWeekTotal = lastWeekTotal,
                lastWeekStable = lastWeekStable
            )
        } catch (e: Exception) {
            Log.e("WeeklyStabilized", "Error getting weekly stabilized data", e)
            WeeklyStabilizedData(0, 0, 0, 0)
        }
    }

    private fun detectStabilizingEvent(logs: List<ReviewLog>): Long? {
        if (logs.isEmpty()) return null
        val history = mutableListOf<ReviewLog>()
        var prevFragile = true
        for (log in logs) {
            history.add(log)
            val currentFragile = isFragileAfterLog(log, history)
            if (prevFragile && !currentFragile) {
                return log.reviewedAt
            }
            prevFragile = currentFragile
        }
        return null
    }

    private fun isFragileAfterLog(
        log: ReviewLog,
        history: List<ReviewLog>
    ): Boolean {
        if (history.size < 3) return true
        if (log.levelAfter < 3) return true
        if (log.grade != ReviewGrade.GOOD.code) return true
        return false
    }
}
