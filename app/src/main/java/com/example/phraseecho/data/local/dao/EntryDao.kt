package com.example.phraseecho.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomWarnings
import androidx.room.Update
import androidx.paging.PagingSource
import androidx.sqlite.db.SupportSQLiteQuery
import com.example.phraseecho.data.local.entity.CategoryCount
import com.example.phraseecho.data.local.entity.LanguageCount
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.domain.EntryType
import kotlinx.coroutines.flow.Flow

/**
 * Room DAO for [Entry] persistence, review scheduling queries, Library paging,
 * and batch operations.
 */
@Dao
interface EntryDao {
    // ========== Core CRUD ==========

    /** Inserts a new entry and returns its generated ID. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: Entry): Long

    /** Batch-inserts entries, ignoring conflicts. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entries: List<Entry>): List<Long>

    /** Full-backup restore path. Do not replace this with the CSV IGNORE insert. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAllForRestore(entries: List<Entry>)

    @Query("SELECT * FROM entries ORDER BY id ASC")
    suspend fun getAllForBackup(): List<Entry>

    @Query("DELETE FROM entries")
    suspend fun deleteAllForRestore()

    @Query("SELECT COUNT(*) FROM entries")
    suspend fun countForRestore(): Int

    /** Updates an existing entry. */
    @Update
    suspend fun update(entry: Entry)

    /**
     * Updates content fields only (used by background AI late update) without
     * overwriting review progress.
     */
    @Query("""
        UPDATE entries 
        SET translation = :translation, 
            phonetic = :phonetic,
            updatedAt = :updatedAt
        WHERE id = :id
    """)
    suspend fun updateContent(
        id: Long,
        translation: String,
        phonetic: String?,
        updatedAt: Long
    )
    
    /**
     * Updates all review scheduling and statistics fields atomically after grading.
     */
    @Query("""
        UPDATE entries 
        SET easinessFactor = :easinessFactor,
            currentInterval = :currentInterval,
            nextReviewAt = :nextReviewAt,
            level = :level,
            maxLevelReached = :maxLevelReached,
            streak = :streak,
            totalReviews = :totalReviews,
            correctReviews = :correctReviews,
            lastReviewedAt = :lastReviewedAt,
            isMastered = :isMastered,
            lastGrade = :lastGrade,
            updatedAt = :updatedAt
        WHERE id = :id
    """)
    suspend fun updateAlgorithmState(
        id: Long,
        easinessFactor: Double,
        currentInterval: Long,
        nextReviewAt: Long,
        level: Int,
        maxLevelReached: Int,
        streak: Int,
        totalReviews: Int,
        correctReviews: Int,
        lastReviewedAt: Long,
        isMastered: Boolean,
        lastGrade: Int?,
        updatedAt: Long = System.currentTimeMillis()
    )

    /**
     * Updates user-editable fields only without touching review algorithm state.
     */
    @Query("""
        UPDATE entries 
        SET text = :text,
            translation = :translation,
            phonetic = :phonetic,
            categoryId = :categoryId,
            notes = :notes,
            tags = :tags,
            updatedAt = :updatedAt
        WHERE id = :id
    """)
    suspend fun updateEditableFields(
        id: Long,
        text: String,
        translation: String,
        phonetic: String?,
        categoryId: Long,
        notes: String?,
        tags: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    /** Deletes an entry by ID. */
    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun delete(id: Long)

    // ========== Batch Operations ==========

    /** Batch-deletes entries by IDs. */
    @Query("DELETE FROM entries WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    /** Batch-updates categoryId for the specified entry IDs. */
    @Query("UPDATE entries SET categoryId = :categoryId, updatedAt = :updatedAt WHERE id IN (:ids)")
    suspend fun updateCategoryForIds(ids: List<Long>, categoryId: Long, updatedAt: Long)

    /** Fetches a single entry by ID. */
    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun getById(id: Long): Entry?

    /** Observe a single entry for Library editing without depending on a page snapshot. */
    @Query("SELECT * FROM entries WHERE id = :id")
    fun observeById(id: Long): Flow<Entry?>

    /** Fetches an entry by exact text and learning language (used for language-isolated CSV upsert). */
    @Query("SELECT * FROM entries WHERE text = :text AND targetLanguageCode = :langCode LIMIT 1")
    suspend fun getEntryByTextAndLanguage(text: String, langCode: String): Entry?

    /**
     * Finds candidate entries matching [textKeyword] within [langCode] for in-memory
     * normalized deduplication.
     */
    @Query("SELECT * FROM entries WHERE text LIKE '%' || :textKeyword || '%' ESCAPE '\\' AND targetLanguageCode = :langCode")
    suspend fun findCandidatesByTextKeyword(textKeyword: String, langCode: String): List<Entry>

    /** Returns all entries for [langCode] ordered by updatedAt descending. */
    @Query("SELECT * FROM entries WHERE targetLanguageCode = :langCode ORDER BY updatedAt DESC")
    fun getAllEntriesByLanguage(langCode: String): Flow<List<Entry>>

    // ========== Library Paging (Room-generated PagingSource) ==========

    /**
     * The query is assembled by EntryRepository from one LibraryQuery source
     * of truth. Room observes Entry writes and invalidates this source.
     */
    @RawQuery(observedEntities = [Entry::class])
    fun getLibraryPagingSource(query: SupportSQLiteQuery): PagingSource<Int, Entry>

    @RawQuery(observedEntities = [Entry::class])
    fun getLibraryCategoryCounts(query: SupportSQLiteQuery): Flow<List<CategoryCount>>

    @RawQuery(observedEntities = [Entry::class])
    fun getLibraryTypeCounts(query: SupportSQLiteQuery): Flow<List<TypeCountData>>

    @RawQuery(observedEntities = [Entry::class])
    fun getLibraryProgressCounts(query: SupportSQLiteQuery): Flow<ProgressCountData>

    @RawQuery(observedEntities = [Entry::class])
    suspend fun getLibraryEntryIds(query: SupportSQLiteQuery): List<Long>

    /** Returns a one-shot snapshot of all entries for [langCode] ordered by updatedAt descending (CSV export). */
    @Query("SELECT * FROM entries WHERE targetLanguageCode = :langCode ORDER BY updatedAt DESC")
    suspend fun getAllEntriesByLanguageSync(langCode: String): List<Entry>

    /**
     * Read-only snapshot for the Radio player.  Unlike the review queue this
     * deliberately includes due, future and mastered entries.
     */
    @Query("""
        SELECT * FROM entries
        WHERE targetLanguageCode = :langCode
          AND (:categoryId IS NULL OR categoryId = :categoryId)
        ORDER BY id ASC
    """)
    suspend fun getAllEntriesForRadio(
        langCode: String,
        categoryId: Long?
    ): List<Entry>

    /**
     * EchoFlow v5.3: Read-only snapshot for Radio when play scope is COMPLETED_ONLY.
     */
    @Query("""
        SELECT * FROM entries
        WHERE targetLanguageCode = :langCode
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND isMastered = 1
        ORDER BY id ASC
    """)
    suspend fun getCompletedEntriesForRadio(
        langCode: String,
        categoryId: Long?
    ): List<Entry>

    /** Returns all source texts for [langCode]. */
    @Query("SELECT text FROM entries WHERE targetLanguageCode = :langCode")
    suspend fun getAllTextsByLanguage(langCode: String): List<String>

    /** Returns entries for [categoryId] ordered by updatedAt descending. */
    @Query("SELECT * FROM entries WHERE categoryId = :categoryId ORDER BY updatedAt DESC")
    fun getByCategory(categoryId: Long): Flow<List<Entry>>

    // ========== Review Queries ==========

    /** Returns due unmastered entries ordered by earliest nextReviewAt. */
    @Query("""
        SELECT * FROM entries 
        WHERE nextReviewAt <= :currentTime 
          AND isMastered = 0
        ORDER BY nextReviewAt ASC
        LIMIT :limit
    """)
    suspend fun getDueEntries(currentTime: Long, limit: Int = 20): List<Entry>

    /** Returns total due unmastered entry count for [langCode]. */
    @Query("""
        SELECT COUNT(*) FROM entries 
        WHERE targetLanguageCode = :langCode 
        AND nextReviewAt <= :currentTime 
        AND isMastered = 0
    """)
    suspend fun getDueCountByLanguage(langCode: String, currentTime: Long): Int

    /** Returns total due unmastered entry count for [langCode] and [categoryId]. */
    @Query("""
        SELECT COUNT(*) FROM entries 
        WHERE targetLanguageCode = :langCode 
        AND categoryId = :categoryId 
        AND nextReviewAt <= :currentTime 
        AND isMastered = 0
    """)
    suspend fun getDueCountByLanguageAndCategory(
        langCode: String, 
        categoryId: Long, 
        currentTime: Long
    ): Int

    /** Emits due unmastered counts grouped by category for [langCode]. */
    @Query("""
        SELECT categoryId, COUNT(*) as count 
        FROM entries 
        WHERE targetLanguageCode = :langCode 
        AND nextReviewAt <= :currentTime 
        AND isMastered = 0
        GROUP BY categoryId
    """)
    fun getDueCategoryCountsFlow(langCode: String, currentTime: Long): Flow<List<CategoryCount>>

    // ========== EchoFlow v5: Bounded Four-Layer Opportunity Queue ==========

    /**
     * Return at most one probe of the production queue. Classification is
     * derived from the persisted v5 facts; no whole-language load is needed.
     *
     * Priority 1/2/3 are ordered by nextReviewAt ASC, while recovery (4) is
     * ordered by nextReviewAt DESC. The formal-log subqueries deliberately do
     * not treat duplicate/unknown logs as evidence because their
     * scheduledDueAt is null.
     */
    @SuppressWarnings(RoomWarnings.CURSOR_MISMATCH)
    @Query("""
        WITH scoped AS (
            SELECT e.*,
                CASE WHEN e.directCapturedAt IS NOT NULL
                    AND :currentTime < CASE
                        WHEN e.directCapturedAt > :maxTime - :freshWindow THEN :maxTime
                        ELSE e.directCapturedAt + :freshWindow
                    END
                    THEN 1 ELSE 0 END AS freshIdentity,
                (
                    SELECT COUNT(*) FROM review_logs r
                    WHERE r.entryId = e.id AND r.scheduledDueAt IS NOT NULL
                ) AS formalReviewCount
            FROM entries e
            WHERE e.targetLanguageCode = :langCode
              AND (:categoryId IS NULL OR e.categoryId = :categoryId)
              AND e.nextReviewAt <= :currentTime
              AND e.isMastered = 0
        ), classified AS (
            SELECT scoped.*,
                CASE
                    WHEN NOT (currentInterval >= :coolingInterval AND level <= 3)
                         AND freshIdentity = 1 AND formalReviewCount < 3 THEN 1
                    WHEN NOT (currentInterval >= :coolingInterval AND level <= 3)
                         AND lastGrade = 2
                         AND lastReviewedAt > 0
                         AND currentInterval > 0
                         AND CASE
                             WHEN nextReviewAt > :maxTime -
                                 CASE WHEN currentInterval > :usageGrace
                                      THEN currentInterval ELSE :usageGrace END
                                 THEN :maxTime
                             ELSE nextReviewAt +
                                 CASE WHEN currentInterval > :usageGrace
                                      THEN currentInterval ELSE :usageGrace END
                         END >= :currentTime
                        THEN 2
                    WHEN NOT (currentInterval >= :coolingInterval AND level <= 3)
                         AND (
                             freshIdentity = 1
                             OR (
                                 (
                                     lastGrade IS NULL
                                     OR NOT (
                                         lastGrade IN (1, 2)
                                         AND lastReviewedAt > 0
                                         AND currentInterval > 0
                                         AND :currentTime > CASE
                                             WHEN nextReviewAt > :maxTime -
                                                 CASE WHEN currentInterval > :usageGrace
                                                      THEN currentInterval ELSE :usageGrace END
                                                 THEN :maxTime
                                             ELSE nextReviewAt +
                                                 CASE WHEN currentInterval > :usageGrace
                                                      THEN currentInterval ELSE :usageGrace END
                                         END
                                     )
                                 )
                                 AND NOT (directCapturedAt IS NULL AND lastReviewedAt = 0)
                                 AND (currentInterval < :ordinaryInterval OR lastGrade = 1)
                             )
                         )
                        THEN 3
                    ELSE 4
                END AS queuePriority
            FROM scoped
        )
        SELECT * FROM classified
        ORDER BY queuePriority ASC,
            CASE WHEN queuePriority < 4 THEN nextReviewAt ELSE 0 END ASC,
            CASE WHEN queuePriority = 4 THEN nextReviewAt ELSE 0 END DESC,
            id ASC
        LIMIT :limit
    """)
    suspend fun getV5ReviewQueueCandidates(
        langCode: String,
        categoryId: Long?,
        currentTime: Long,
        freshWindow: Long,
        usageGrace: Long,
        ordinaryInterval: Long,
        coolingInterval: Long,
        maxTime: Long,
        limit: Int
    ): List<Entry>

    /** Return only future normal-period entries for the v5 8-hour Sweep. */
    @Query("""
        SELECT * FROM entries
        WHERE targetLanguageCode = :langCode
          AND (:categoryId IS NULL OR categoryId = :categoryId)
          AND nextReviewAt > :currentTime
          AND nextReviewAt <= :windowEnd
          AND isMastered = 0
          AND currentInterval >= :relearningThreshold
          AND NOT (currentInterval >= :coolingInterval AND level <= 3)
        ORDER BY nextReviewAt ASC, id ASC
        LIMIT :limit
    """)
    suspend fun getV5ReviewSweepEntries(
        langCode: String,
        categoryId: Long?,
        windowEnd: Long,
        currentTime: Long,
        relearningThreshold: Long,
        coolingInterval: Long,
        limit: Int
    ): List<Entry>

    /** Queries entries within [startTime, endTime] for surrounding context expansion. */
    @Query("""
        SELECT * FROM entries 
        WHERE targetLanguageCode = :languageCode
          AND createdAt BETWEEN :startTime AND :endTime
        ORDER BY createdAt ASC
    """)
    suspend fun getEntriesByTimeRange(
        languageCode: String,
        startTime: Long,
        endTime: Long
    ): List<Entry>

    /** Fetches up to [limit] entries created immediately before [anchorTime] within [startTime]. */
    @Query("""
        SELECT * FROM entries 
        WHERE targetLanguageCode = :languageCode 
          AND createdAt < :anchorTime 
          AND createdAt >= :startTime
        ORDER BY createdAt DESC
        LIMIT :limit
    """)
    suspend fun getEntriesBeforeAnchor(
        languageCode: String,
        anchorTime: Long,
        startTime: Long,
        limit: Int = 3
    ): List<Entry>

    /** Fetches up to [limit] entries created immediately after [anchorTime] within [endTime]. */
    @Query("""
        SELECT * FROM entries 
        WHERE targetLanguageCode = :languageCode 
          AND createdAt > :anchorTime 
          AND createdAt <= :endTime
        ORDER BY createdAt ASC
        LIMIT :limit
    """)
    suspend fun getEntriesAfterAnchor(
        languageCode: String,
        anchorTime: Long,
        endTime: Long,
        limit: Int = 3
    ): List<Entry>

    /** Updates createdAt for a single entry. */
    @Query("UPDATE entries SET createdAt = :newTime WHERE id = :entryId")
    suspend fun updateCreatedAt(entryId: Long, newTime: Long)

    // ========== Category & Search Queries ==========

    /** Emits entry counts grouped by category for [langCode]. */
    @Query("""
        SELECT categoryId, COUNT(*) as count 
        FROM entries 
        WHERE targetLanguageCode = :langCode 
        GROUP BY categoryId
    """)
    fun getCategoryCounts(langCode: String): Flow<List<CategoryCount>>

    /** Emits completed (isMastered = 1) entry counts grouped by category for [langCode]. */
    @Query("""
        SELECT categoryId, COUNT(*) as count
        FROM entries
        WHERE targetLanguageCode = :langCode
          AND isMastered = 1
        GROUP BY categoryId
    """)
    fun getMasteredCategoryCounts(langCode: String): Flow<List<CategoryCount>>

    /** Emits cross-language total entry counts grouped by category (for deletion warnings). */
    @Query("""
        SELECT categoryId, COUNT(*) as count 
        FROM entries 
        GROUP BY categoryId
    """)
    fun getGlobalCategoryCounts(): Flow<List<CategoryCount>>

    /** Emits cross-language total entry count for [categoryId]. */
    @Query("SELECT COUNT(*) FROM entries WHERE categoryId = :categoryId")
    fun getTotalCountByCategory(categoryId: Long): Flow<Int>

    /** Counts every language affected by deleting a shared category. */
    @Query("""
        SELECT targetLanguageCode AS languageCode, COUNT(*) AS count
        FROM entries
        WHERE categoryId = :categoryId
        GROUP BY targetLanguageCode
        ORDER BY count DESC, targetLanguageCode ASC
    """)
    suspend fun getLanguageCountsByCategory(categoryId: Long): List<LanguageCount>

    // ========== Statistics Queries ==========

    /** Emits entry count with level >= [minLevel] for [langCode]. */
    @Query("""
        SELECT COUNT(*) FROM entries 
        WHERE targetLanguageCode = :langCode AND level >= :minLevel
    """)
    fun getCountByLevel(langCode: String, minLevel: Int): Flow<Int>

    /** Emits blind-listening purity ratio (grade=3 and isRevealed=0) for [langCode]. */
    @Query("""
        SELECT COALESCE(
            CAST(SUM(CASE WHEN grade = 3 AND isRevealed = 0 THEN 1 ELSE 0 END) AS REAL) / 
            NULLIF(COUNT(*), 0),
            0.0
        )
        FROM review_logs 
        WHERE entryId IN (SELECT id FROM entries WHERE targetLanguageCode = :langCode)
    """)
    fun getBlindListeningPurity(langCode: String): Flow<Float>

    /** Returns entry level distribution (Levels 1-5) for [langCode]. */
    @Query("""
        SELECT 
            COALESCE(SUM(CASE WHEN level = 1 THEN 1 ELSE 0 END), 0) as lv1,
            COALESCE(SUM(CASE WHEN level = 2 THEN 1 ELSE 0 END), 0) as lv2,
            COALESCE(SUM(CASE WHEN level = 3 THEN 1 ELSE 0 END), 0) as lv3,
            COALESCE(SUM(CASE WHEN level = 4 THEN 1 ELSE 0 END), 0) as lv4,
            COALESCE(SUM(CASE WHEN level >= 5 THEN 1 ELSE 0 END), 0) as lv5
        FROM entries 
        WHERE targetLanguageCode = :langCode
    """)
    suspend fun getLevelDistributionRaw(langCode: String): LevelDistributionData

    /** Emits entry counts grouped by type for [langCode]. */
    @Query("""
        SELECT type, COUNT(*) as count 
        FROM entries 
        WHERE targetLanguageCode = :langCode 
        GROUP BY type
    """)
    fun getTypeCounts(langCode: String): Flow<List<TypeCountData>>

    /** Emits new/learning/mastered counts for [langCode]. */
    @Query("""
        SELECT 
            COALESCE(SUM(CASE WHEN totalReviews = 0 THEN 1 ELSE 0 END), 0) as newCount,
            COALESCE(SUM(CASE WHEN totalReviews > 0 AND isMastered = 0 THEN 1 ELSE 0 END), 0) as learningCount,
            COALESCE(SUM(CASE WHEN isMastered = 1 THEN 1 ELSE 0 END), 0) as masteredCount
        FROM entries 
        WHERE targetLanguageCode = :langCode
    """)
    fun getProgressCounts(langCode: String): Flow<ProgressCountData>

    /** Returns count of entries due on or before [todayEndTimestamp] for [langCode]. */
    @Query("""
        SELECT COUNT(*) FROM entries 
        WHERE targetLanguageCode = :langCode 
          AND nextReviewAt <= :todayEndTimestamp
          AND nextReviewAt > 0
    """)
    suspend fun getRemainingDueCount(langCode: String, todayEndTimestamp: Long): Int

    // ==================== Category-Filtered Statistics Queries ====================

    /** Emits entry count with level >= [minLevel] scoped to a category. */
    @Query("""
        SELECT COUNT(*) FROM entries 
        WHERE targetLanguageCode = :langCode 
          AND categoryId = :categoryId 
          AND level >= :minLevel
    """)
    fun getCountByLevelAndCategory(langCode: String, categoryId: Long, minLevel: Int): Flow<Int>

    /** Returns level distribution (Levels 1-5) scoped to a category. */
    @Query("""
        SELECT 
            COALESCE(SUM(CASE WHEN level = 1 THEN 1 ELSE 0 END), 0) as lv1,
            COALESCE(SUM(CASE WHEN level = 2 THEN 1 ELSE 0 END), 0) as lv2,
            COALESCE(SUM(CASE WHEN level = 3 THEN 1 ELSE 0 END), 0) as lv3,
            COALESCE(SUM(CASE WHEN level = 4 THEN 1 ELSE 0 END), 0) as lv4,
            COALESCE(SUM(CASE WHEN level >= 5 THEN 1 ELSE 0 END), 0) as lv5
        FROM entries
        WHERE targetLanguageCode = :langCode AND categoryId = :categoryId
    """)
    suspend fun getLevelDistributionByCategory(langCode: String, categoryId: Long): LevelDistributionData

    /** Returns remaining due entry count on or before [todayEndTimestamp] scoped to a category. */
    @Query("""
        SELECT COUNT(*) FROM entries 
        WHERE targetLanguageCode = :langCode 
          AND categoryId = :categoryId
          AND nextReviewAt <= :todayEndTimestamp
          AND nextReviewAt > 0
    """)
    suspend fun getRemainingDueCountByCategory(langCode: String, categoryId: Long, todayEndTimestamp: Long): Int

    /** Batch-fetches createdAt timestamps for [entryIds]. */
    @Query("""
        SELECT id, createdAt FROM entries WHERE id IN (:entryIds)
    """)
    suspend fun getEntriesCreatedAt(entryIds: List<Long>): List<EntryCreatedAtData>
}
