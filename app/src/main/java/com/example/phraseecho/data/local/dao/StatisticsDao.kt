package com.example.phraseecho.data.local.dao

import androidx.room.Dao
import androidx.room.Query

data class StatisticsEntryRow(
    val id: Long,
    val isMastered: Boolean,
    val nextReviewAt: Long,
    val directCapturedAt: Long?
)

data class StatisticsLogRow(
    val id: Long,
    val entryId: Long,
    val grade: Int,
    val reviewedAt: Long,
    val scheduledDueAt: Long?
)

data class StatisticsRadioRow(
    val entryId: Long,
    val lastHeardAt: Long
)

@Dao
interface StatisticsDao {
    /** Raw scoped rows; date bucketing is deliberately done in Kotlin with one ZoneId. */
    @Query(
        """
        SELECT id, isMastered, nextReviewAt, directCapturedAt FROM entries
        WHERE targetLanguageCode = :langCode
          AND (:categoryId IS NULL OR categoryId = :categoryId)
        ORDER BY id ASC
        """
    )
    suspend fun getEntriesForStatistics(langCode: String, categoryId: Long?): List<StatisticsEntryRow>

    @Query(
        """
        SELECT r.id, r.entryId, r.grade, r.reviewedAt, r.scheduledDueAt FROM review_logs r
        INNER JOIN entries e ON e.id = r.entryId
        WHERE e.targetLanguageCode = :langCode
          AND (:categoryId IS NULL OR e.categoryId = :categoryId)
          AND r.reviewedAt <= :now
        ORDER BY r.entryId ASC, r.reviewedAt ASC, r.id ASC
        """
    )
    suspend fun getReviewLogsForStatistics(
        langCode: String,
        categoryId: Long?,
        now: Long
    ): List<StatisticsLogRow>

    /** The migration boundary is global: old null logs before it may feed activity only. */
    @Query(
        """
        SELECT MIN(reviewedAt) FROM review_logs
        WHERE scheduledDueAt IS NOT NULL
          AND reviewedAt <= :now
        """
    )
    suspend fun getFormalEvidenceStart(now: Long): Long?

    @Query(
        """
        SELECT COUNT(*) FROM entries
        WHERE targetLanguageCode = :langCode
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND isMastered = 0
          AND nextReviewAt <= :now
        """
    )
    suspend fun getCurrentlyTrainableCount(langCode: String, categoryId: Long?, now: Long): Int

    @Query(
        """
        SELECT x.entryId, x.lastHeardAt FROM radio_exposures x
        INNER JOIN entries e ON e.id = x.entryId
        WHERE e.targetLanguageCode = :langCode
          AND (:categoryId IS NULL OR e.categoryId = :categoryId)
          AND x.lastHeardAt >= :periodStart AND x.lastHeardAt <= :periodEnd
        ORDER BY x.entryId ASC, x.lastHeardAt ASC
        """
    )
    suspend fun getRadioRowsForStatistics(
        langCode: String,
        categoryId: Long?,
        periodStart: Long,
        periodEnd: Long
    ): List<StatisticsRadioRow>
}
