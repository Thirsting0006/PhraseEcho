package com.example.phraseecho.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.phraseecho.data.local.entity.DailyDynamics
import com.example.phraseecho.data.local.entity.ReviewLog
import kotlinx.coroutines.flow.Flow

/**
 * DAO for persisting and querying review history logs.
 */
@Dao
interface ReviewLogDao {
    /** Inserts or replaces a review log entry. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ReviewLog): Long

    /** Full-backup restore path. ABORT preserves all-or-nothing semantics. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAllForRestore(logs: List<ReviewLog>)

    @Query("SELECT * FROM review_logs ORDER BY id ASC")
    suspend fun getAllForBackup(): List<ReviewLog>

    @Query("DELETE FROM review_logs")
    suspend fun deleteAllForRestore()

    @Query("SELECT COUNT(*) FROM review_logs")
    suspend fun countForRestore(): Int

    /** Returns all review logs for an entry ordered newest first. */
    @Query("SELECT * FROM review_logs WHERE entryId = :entryId ORDER BY reviewedAt DESC")
    suspend fun getByEntryId(entryId: Long): List<ReviewLog>

    /** Returns the number of reviews recorded today (local time). */
    @Query("""
        SELECT COUNT(*) FROM review_logs 
        WHERE DATE(reviewedAt/1000, 'unixepoch', 'localtime') = DATE('now', 'localtime')
    """)
    fun getTodayReviewCount(): Flow<Int>

    /** Returns the number of GOOD (grade = 3) reviews recorded today. */
    @Query("""
        SELECT COUNT(*) FROM review_logs 
        WHERE DATE(reviewedAt/1000, 'unixepoch', 'localtime') = DATE('now', 'localtime')
          AND grade = 3
    """)
    fun getTodayCorrectCount(): Flow<Int>

    /** Returns the most recent N review logs ordered newest first. */
    @Query("SELECT * FROM review_logs ORDER BY reviewedAt DESC LIMIT :limit")
    suspend fun getRecentLogs(limit: Int = 50): List<ReviewLog>

    /**
     * Returns daily activation counts (distinct entries with grade >= 2)
     * for the given language since [sinceTimestamp].
     */
    @Query("""
        SELECT 
            DATE(reviewedAt / 1000, 'unixepoch', 'localtime') as date,
            0 as delta,
            COUNT(DISTINCT CASE 
                WHEN grade >= 2 THEN entryId
                ELSE NULL
            END) as activatingCount
        FROM review_logs
        WHERE entryId IN (
            SELECT id FROM entries WHERE targetLanguageCode = :langCode
        )
        AND reviewedAt >= :sinceTimestamp
        GROUP BY date
        ORDER BY date
    """)
    suspend fun getDailyMemoryDynamics(
        langCode: String, 
        sinceTimestamp: Long
    ): List<DailyDynamics>

    /** Returns today's count of distinct activated entries (grade >= 2). */
    @Query("""
        SELECT COUNT(DISTINCT entryId) FROM review_logs 
        WHERE DATE(reviewedAt/1000, 'unixepoch', 'localtime') = DATE('now', 'localtime')
          AND grade >= 2
          AND entryId IN (SELECT id FROM entries WHERE targetLanguageCode = :langCode)
    """)
    suspend fun getTodayActivatedCount(langCode: String): Int

    /** Returns today's count of distinct reviewed entries. */
    @Query("""
        SELECT COUNT(DISTINCT entryId) FROM review_logs 
        WHERE DATE(reviewedAt/1000, 'unixepoch', 'localtime') = DATE('now', 'localtime')
          AND entryId IN (SELECT id FROM entries WHERE targetLanguageCode = :langCode)
    """)
    suspend fun getTodayReviewedCount(langCode: String): Int

    // ==================== Category-Filtered Queries ====================

    /** Returns blind-listening purity ratio scoped to a category. */
    @Query("""
        SELECT COALESCE(
            CAST(SUM(CASE WHEN r.grade = 3 AND r.isRevealed = 0 THEN 1 ELSE 0 END) AS REAL) / 
            NULLIF(COUNT(*), 0), 0.0
        )
        FROM review_logs r
        INNER JOIN entries e ON r.entryId = e.id
        WHERE e.targetLanguageCode = :langCode AND e.categoryId = :categoryId
    """)
    fun getBlindListeningPurityByCategory(langCode: String, categoryId: Long): Flow<Float>

    /** Returns daily activation curve scoped to a category. */
    @Query("""
        SELECT 
            DATE(r.reviewedAt / 1000, 'unixepoch', 'localtime') as date,
            0 as delta,
            COUNT(DISTINCT CASE WHEN r.grade >= 2 THEN r.entryId ELSE NULL END) as activatingCount
        FROM review_logs r
        INNER JOIN entries e ON r.entryId = e.id
        WHERE e.targetLanguageCode = :langCode 
          AND e.categoryId = :categoryId
          AND r.reviewedAt >= :sinceTimestamp
        GROUP BY date
        ORDER BY date ASC
    """)
    suspend fun getDailyMemoryDynamicsByCategory(
        langCode: String, 
        categoryId: Long, 
        sinceTimestamp: Long
    ): List<DailyDynamics>

    /** Returns today's distinct activated entry count scoped to a category. */
    @Query("""
        SELECT COUNT(DISTINCT r.entryId)
        FROM review_logs r
        INNER JOIN entries e ON r.entryId = e.id
        WHERE e.targetLanguageCode = :langCode 
          AND e.categoryId = :categoryId
          AND DATE(r.reviewedAt / 1000, 'unixepoch', 'localtime') = DATE('now', 'localtime')
          AND r.grade >= 2
    """)
    suspend fun getTodayActivatedCountByCategory(langCode: String, categoryId: Long): Int

    /** Returns today's distinct reviewed entry count scoped to a category. */
    @Query("""
        SELECT COUNT(DISTINCT r.entryId)
        FROM review_logs r  
        INNER JOIN entries e ON r.entryId = e.id
        WHERE e.targetLanguageCode = :langCode 
          AND e.categoryId = :categoryId
          AND DATE(r.reviewedAt / 1000, 'unixepoch', 'localtime') = DATE('now', 'localtime')
    """)
    suspend fun getTodayReviewedCountByCategory(langCode: String, categoryId: Long): Int

    // ========== Active Window Queries ==========
    
    /**
     * Returns distinct entry IDs with review logs in [since, until] for [langCode].
     * Pre-filters active entries in SQL to avoid full table scans.
     */
    @Query("""
        SELECT DISTINCT r.entryId 
        FROM review_logs r
        INNER JOIN entries e ON r.entryId = e.id
        WHERE r.reviewedAt >= :since
          AND r.reviewedAt <= :until
          AND e.targetLanguageCode = :langCode
    """)
    suspend fun getActiveEntryIds(since: Long, until: Long, langCode: String): List<Long>
    
    /** Returns distinct entry IDs with review logs in [since, until] scoped to a category. */
    @Query("""
        SELECT DISTINCT r.entryId 
        FROM review_logs r
        INNER JOIN entries e ON r.entryId = e.id
        WHERE r.reviewedAt >= :since
          AND r.reviewedAt <= :until
          AND e.targetLanguageCode = :langCode
          AND e.categoryId = :categoryId
    """)
    suspend fun getActiveEntryIdsByCategory(since: Long, until: Long, langCode: String, categoryId: Long): List<Long>
    
    /** Batch-fetches review logs for the given entry IDs ordered by entryId and timestamp. */
    @Query("""
        SELECT * FROM review_logs
        WHERE entryId IN (:entryIds)
          AND reviewedAt >= :since
        ORDER BY entryId, reviewedAt
    """)
    suspend fun getReviewLogsByEntries(entryIds: List<Long>, since: Long): List<ReviewLog>
}
