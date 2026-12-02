package com.example.phraseecho.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.local.dao.EntryDao
import com.example.phraseecho.data.local.dao.ReviewLogDao
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.ReviewLog
import com.example.phraseecho.domain.constants.ReviewTiming
import com.example.phraseecho.domain.constants.TimeConstants
import com.example.phraseecho.domain.logic.ReviewEngine
import com.example.phraseecho.domain.model.ReviewContext
import com.example.phraseecho.domain.model.ReviewGrade
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Internal helper owning EchoFlow v5.4 queue assembly, surrounding context queries,
 * formal review grading transactions, and single-entry manual retraining.
 */
internal class ReviewQueueRepositoryHelper(
    private val appDatabase: AppDatabase,
    private val entryDao: EntryDao,
    private val reviewLogDao: ReviewLogDao
) {
    private companion object {
        private const val SWEEP_WINDOW_MS = 8 * TimeConstants.HOUR_MS
        private const val RELEARNING_THRESHOLD = ReviewTiming.RELEARNING_THRESHOLD_MS
        private const val FRESH_WINDOW_MS = 48 * TimeConstants.HOUR_MS
        private const val SHORT_INTERVAL_USAGE_GRACE = 24 * TimeConstants.HOUR_MS
        private const val ORDINARY_INTERVAL_THRESHOLD = 3 * TimeConstants.DAY_MS
        private const val COOLING_INTERVAL = ReviewTiming.COOLING_INTERVAL_MS
        private const val REVIEW_PROBE_LIMIT = 21
    }

    suspend fun getDueEntriesForReview(limit: Int = 20): List<Entry> = withContext(Dispatchers.IO) {
        if (limit <= 0) return@withContext emptyList()
        val currentTime = System.currentTimeMillis()
        entryDao.getDueEntries(currentTime, limit)
    }

    suspend fun getDueEntriesForReview(
        langCode: String,
        batchSize: Int = 20,
        habitAware: Boolean = true
    ): List<Entry> = withContext(Dispatchers.IO) {
        getFiniteReviewQueue(
            langCode = langCode,
            categoryId = null,
            batchSize = batchSize,
            habitAware = habitAware
        )
    }

    suspend fun getDueEntriesForReviewByCategory(
        langCode: String,
        categoryId: Long,
        batchSize: Int = 20,
        habitAware: Boolean = true
    ): List<Entry> = withContext(Dispatchers.IO) {
        getFiniteReviewQueue(
            langCode = langCode,
            categoryId = categoryId,
            batchSize = batchSize,
            habitAware = habitAware
        )
    }

    private suspend fun getFiniteReviewQueue(
        langCode: String,
        categoryId: Long?,
        batchSize: Int,
        habitAware: Boolean
    ): List<Entry> {
        if (batchSize <= 0) return emptyList()
        val now = System.currentTimeMillis()
        val probeLimit = REVIEW_PROBE_LIMIT
        val requestedBatchSize = batchSize.coerceAtMost(REVIEW_PROBE_LIMIT - 1)

        val coreQueue = entryDao.getV5ReviewQueueCandidates(
            langCode = langCode,
            categoryId = categoryId,
            currentTime = now,
            freshWindow = FRESH_WINDOW_MS,
            usageGrace = SHORT_INTERVAL_USAGE_GRACE,
            ordinaryInterval = ORDINARY_INTERVAL_THRESHOLD,
            coolingInterval = COOLING_INTERVAL,
            maxTime = Long.MAX_VALUE,
            limit = probeLimit
        ).distinctBy { it.id }.take(probeLimit)

        if (!habitAware || coreQueue.size >= requestedBatchSize) {
            return coreQueue.take(requestedBatchSize)
        }

        val sweepEntries = entryDao.getV5ReviewSweepEntries(
            langCode = langCode,
            categoryId = categoryId,
            windowEnd = EntryRepository.safeAddTime(now, SWEEP_WINDOW_MS),
            currentTime = now,
            relearningThreshold = RELEARNING_THRESHOLD,
            coolingInterval = COOLING_INTERVAL,
            limit = probeLimit - coreQueue.size
        )
        return (coreQueue + sweepEntries)
            .distinctBy { it.id }
            .take(requestedBatchSize)
    }

    suspend fun getDueCountForReview(langCode: String): Int = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        entryDao.getDueCountByLanguage(langCode, currentTime)
    }

    suspend fun getDueCountForReviewByCategory(
        langCode: String,
        categoryId: Long
    ): Int = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        entryDao.getDueCountByLanguageAndCategory(langCode, categoryId, currentTime)
    }

    fun getDueCategoryCounts(langCode: String): Flow<Map<Long, Int>> {
        val currentTime = System.currentTimeMillis()
        return entryDao.getDueCategoryCountsFlow(langCode, currentTime)
            .map { list -> list.associate { it.categoryId to it.count } }
    }

    suspend fun getEntriesByTimeRange(
        languageCode: String,
        startTime: Long,
        endTime: Long
    ): List<Entry> = withContext(Dispatchers.IO) {
        entryDao.getEntriesByTimeRange(languageCode, startTime, endTime)
    }

    suspend fun getContextAround(
        entry: Entry,
        beforeCount: Int = 3,
        afterCount: Int = 3
    ): Pair<List<Entry>, List<Entry>> = withContext(Dispatchers.IO) {
        val startTime = entry.createdAt - EntryRepository.CONTEXT_WINDOW_MS
        val endTime = entry.createdAt + EntryRepository.CONTEXT_WINDOW_MS

        val beforeDeferred = async {
            entryDao.getEntriesBeforeAnchor(
                languageCode = entry.targetLanguageCode,
                anchorTime = entry.createdAt,
                startTime = startTime,
                limit = beforeCount
            ).reversed()
        }

        val afterDeferred = async {
            entryDao.getEntriesAfterAnchor(
                languageCode = entry.targetLanguageCode,
                anchorTime = entry.createdAt,
                endTime = endTime,
                limit = afterCount
            )
        }

        Pair(beforeDeferred.await(), afterDeferred.await())
    }

    suspend fun fixBatchImportTimestamps(languageCode: String) = withContext(Dispatchers.IO) {
        val entries = entryDao.getAllEntriesByLanguageSync(languageCode)
        if (entries.isEmpty()) {
            Log.d("EntryRepository", "No entries found for language: $languageCode")
            return@withContext
        }

        val baseTime = System.currentTimeMillis() - (entries.size * 60000L)
        for ((index, entry) in entries.withIndex()) {
            val newTime = baseTime + (index * 60000L)
            entryDao.updateCreatedAt(entry.id, newTime)
        }

        Log.d("EntryRepository", "✅ Fixed ${entries.size} entry timestamps for language: $languageCode")
    }

    suspend fun submitFormalReview(
        entry: Entry,
        grade: ReviewGrade,
        replayCount: Int = 0,
        isRevealed: Boolean = false,
        now: Long = System.currentTimeMillis()
    ): EntryRepository.FormalReviewSubmission = withContext(Dispatchers.IO) {
        appDatabase.withTransaction {
            submitFormalReviewInTransaction(
                entry = entry,
                grade = grade,
                replayCount = replayCount,
                isRevealed = isRevealed,
                now = now
            )
        }
    }

    internal suspend fun submitFormalReviewInTransaction(
        entry: Entry,
        grade: ReviewGrade,
        replayCount: Int = 0,
        isRevealed: Boolean = false,
        now: Long = System.currentTimeMillis()
    ): EntryRepository.FormalReviewSubmission {
        val current = entryDao.getById(entry.id)
            ?: throw IllegalArgumentException("Entry ${entry.id} no longer exists")
        val context = ReviewContext(
            currentInterval = current.currentInterval,
            currentEf = current.easinessFactor,
            maxLevelReached = current.maxLevelReached,
            grade = grade,
            currentStreak = current.streak,
            lastGrade = current.lastGrade?.let(ReviewGrade::fromCode),
            totalReviews = current.totalReviews,
            entryLevel = current.level
        )
        val result = ReviewEngine.calculate(context)
        val scheduledDueAt = current.nextReviewAt
        val reviewLog = ReviewLog(
            id = 0,
            entryId = current.id,
            grade = grade.code,
            levelBefore = current.level,
            levelAfter = result.newLevel,
            reviewedAt = now,
            replayCount = replayCount,
            isRevealed = isRevealed,
            scheduledDueAt = scheduledDueAt
        )
        val insertedLogId = reviewLogDao.insert(reviewLog)
        val totalReviews = current.totalReviews + 1
        val correctReviews = current.correctReviews +
            if (grade == ReviewGrade.GOOD) 1 else 0
        val algorithmEntry = current.copy(
            easinessFactor = result.nextEf,
            currentInterval = result.nextInterval,
            nextReviewAt = EntryRepository.safeAddTime(now, result.nextInterval),
            level = result.newLevel,
            maxLevelReached = result.newMaxLevelReached,
            streak = result.newStreak,
            totalReviews = totalReviews,
            correctReviews = correctReviews,
            lastReviewedAt = now,
            lastGrade = grade.code,
            updatedAt = now
        )
        val isTrainingComplete = ReviewEngine.isTrainingComplete(
            alreadyMastered = current.isMastered,
            logs = reviewLogDao.getByEntryId(current.id),
            currentLogId = insertedLogId
        )
        val updatedEntry = algorithmEntry.copy(isMastered = isTrainingComplete)
        entryDao.updateAlgorithmState(
            id = updatedEntry.id,
            easinessFactor = updatedEntry.easinessFactor,
            currentInterval = updatedEntry.currentInterval,
            nextReviewAt = updatedEntry.nextReviewAt,
            level = updatedEntry.level,
            maxLevelReached = updatedEntry.maxLevelReached,
            streak = updatedEntry.streak,
            totalReviews = updatedEntry.totalReviews,
            correctReviews = updatedEntry.correctReviews,
            lastReviewedAt = updatedEntry.lastReviewedAt,
            isMastered = updatedEntry.isMastered,
            lastGrade = updatedEntry.lastGrade,
            updatedAt = updatedEntry.updatedAt
        )
        return EntryRepository.FormalReviewSubmission(
            entry = updatedEntry,
            reviewLog = reviewLog.copy(id = insertedLogId),
            result = result
        )
    }

    suspend fun retrainCompletedEntry(
        entryId: Long,
        expectedLanguageCode: String,
        now: Long = System.currentTimeMillis()
    ): EntryRepository.RetrainResult = withContext(Dispatchers.IO) {
        appDatabase.withTransaction {
            retrainCompletedEntryInTransaction(
                entryId = entryId,
                expectedLanguageCode = expectedLanguageCode,
                now = now
            )
        }
    }

    internal suspend fun retrainCompletedEntryInTransaction(
        entryId: Long,
        expectedLanguageCode: String,
        now: Long = System.currentTimeMillis()
    ): EntryRepository.RetrainResult {
        val current = entryDao.getById(entryId) ?: return EntryRepository.RetrainResult.NotFound
        if (current.targetLanguageCode != expectedLanguageCode) {
            return EntryRepository.RetrainResult.LanguageMismatch
        }
        if (!current.isMastered) {
            return EntryRepository.RetrainResult.NotMastered
        }

        val retrainInterval = TimeConstants.DAY_MS
        val retrainLevel = 2
        val reviewLog = ReviewLog(
            id = 0,
            entryId = current.id,
            grade = ReviewGrade.FORGOT.code,
            levelBefore = current.level,
            levelAfter = retrainLevel,
            reviewedAt = now,
            replayCount = 0,
            isRevealed = false,
            scheduledDueAt = current.nextReviewAt
        )
        val insertedLogId = reviewLogDao.insert(reviewLog)
        val updatedEntry = current.copy(
            isMastered = false,
            currentInterval = retrainInterval,
            nextReviewAt = EntryRepository.safeAddTime(now, retrainInterval),
            level = retrainLevel,
            streak = 0,
            lastGrade = ReviewGrade.FORGOT.code,
            lastReviewedAt = now,
            totalReviews = current.totalReviews + 1,
            updatedAt = now
        )
        entryDao.updateAlgorithmState(
            id = updatedEntry.id,
            easinessFactor = updatedEntry.easinessFactor,
            currentInterval = updatedEntry.currentInterval,
            nextReviewAt = updatedEntry.nextReviewAt,
            level = updatedEntry.level,
            maxLevelReached = updatedEntry.maxLevelReached,
            streak = updatedEntry.streak,
            totalReviews = updatedEntry.totalReviews,
            correctReviews = updatedEntry.correctReviews,
            lastReviewedAt = updatedEntry.lastReviewedAt,
            isMastered = updatedEntry.isMastered,
            lastGrade = updatedEntry.lastGrade,
            updatedAt = updatedEntry.updatedAt
        )
        return EntryRepository.RetrainResult.Success(
            entry = updatedEntry,
            reviewLog = reviewLog.copy(id = insertedLogId)
        )
    }
}
