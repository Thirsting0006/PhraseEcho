package com.example.phraseecho.data.repository

import android.content.Context
import android.util.Log
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room.withTransaction
import com.example.phraseecho.data.local.dao.EntryDao
import com.example.phraseecho.data.local.dao.ProgressCountData
import com.example.phraseecho.data.local.dao.ReviewLogDao
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.LanguageCount
import com.example.phraseecho.data.local.entity.ReviewLog
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.TextNormalizer
import com.example.phraseecho.domain.WeightCalculator
import com.example.phraseecho.domain.constants.ReviewTiming
import com.example.phraseecho.domain.constants.TimeConstants
import com.example.phraseecho.domain.model.ChartPoint
import com.example.phraseecho.domain.model.LibraryFilter
import com.example.phraseecho.domain.model.LibraryQuery
import com.example.phraseecho.domain.model.ReviewGrade
import com.example.phraseecho.domain.model.ReviewResult
import com.example.phraseecho.domain.model.TodayActivationSummary
import com.example.phraseecho.domain.model.TodayProgressState
import com.example.phraseecho.domain.model.WeeklyStabilizedData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Primary repository facade coordinating [Entry] and [ReviewLog] persistence,
 * deduplication, CSV upsert, Library paging, and batch operations.
 *
 * Review queue scheduling/grading delegates to [ReviewQueueRepositoryHelper];
 * statistics queries delegate to [StatisticsRepositoryHelper]; Library SQL
 * assembly delegates to `LibraryQueryBuilder.kt`.
 */
class EntryRepository(
    private val context: Context,
    private val appDatabase: com.example.phraseecho.data.local.AppDatabase,
    private val entryDao: EntryDao,
    private val reviewLogDao: ReviewLogDao,
    private val categoryRepository: CategoryRepository,
    private val weightCalculator: WeightCalculator,
    private val textNormalizer: TextNormalizer,
    private val saveMutex: kotlinx.coroutines.sync.Mutex
) {
    private val reviewHelper = ReviewQueueRepositoryHelper(appDatabase, entryDao, reviewLogDao)
    private val statsHelper = StatisticsRepositoryHelper(entryDao, reviewLogDao)

    companion object {
        private const val MAX_TEXT_LENGTH = 500
        private const val MAX_TRANSLATION_LENGTH = 1000
        private const val MAX_NOTES_LENGTH = 500
        internal const val LIBRARY_BATCH_SIZE = 500

        private const val LIBRARY_PAGE_SIZE = 50
        private const val LIBRARY_INITIAL_LOAD_SIZE = 100
        private const val LIBRARY_PREFETCH_DISTANCE = 30
        private const val LIBRARY_MAX_SIZE = 300

        /** Surrounding context time window (1 hour). */
        const val CONTEXT_WINDOW_MS = TimeConstants.HOUR_MS

        internal fun safeAddTime(base: Long, delta: Long): Long {
            if (delta > 0L && base > Long.MAX_VALUE - delta) return Long.MAX_VALUE
            if (delta < 0L && base < Long.MIN_VALUE - delta) return Long.MIN_VALUE
            return base + delta
        }
    }

    data class FormalReviewSubmission(
        val entry: Entry,
        val reviewLog: ReviewLog,
        val result: ReviewResult
    )

    sealed interface RetrainResult {
        data class Success(val entry: Entry, val reviewLog: ReviewLog) : RetrainResult
        data object NotFound : RetrainResult
        data object LanguageMismatch : RetrainResult
        data object NotMastered : RetrainResult
    }

    data class ImportResult(
        val inserted: Int,
        val updated: Int
    )

    // ========== Core CRUD ==========

    /**
     * Inserts a new entry (used by CSV import). Computes initial weight if 0
     * and schedules initial review 4h out when nextReviewAt == 0.
     */
    suspend fun insert(entry: Entry): Long = withContext(Dispatchers.IO) {
        val calculatedWeight = if (entry.weight == 0) {
            weightCalculator.calculate(entry.text, entry.type)
        } else {
            entry.weight
        }
        val currentTime = System.currentTimeMillis()
        val initialReviewTime = if (entry.nextReviewAt == 0L) {
            safeAddTime(currentTime, ReviewTiming.INITIAL_REVIEW_INTERVAL_MS)
        } else {
            entry.nextReviewAt
        }
        val finalEntry = entry.copy(
            weight = calculatedWeight,
            nextReviewAt = initialReviewTime,
            createdAt = currentTime,
            updatedAt = currentTime,
            // Imported content must not acquire a direct-capture Fresh identity.
            directCapturedAt = null
        )
        entryDao.insert(finalEntry)
    }

    /** Updates an entry under [saveMutex] protection. */
    suspend fun update(entry: Entry) = withContext(Dispatchers.IO) {
        saveMutex.withLock {
            val calculatedWeight = if (entry.weight == 0) {
                weightCalculator.calculate(entry.text, entry.type)
            } else {
                entry.weight
            }
            val finalEntry = entry.copy(
                weight = calculatedWeight,
                updatedAt = System.currentTimeMillis()
            )
            entryDao.update(finalEntry)
        }
    }

    /** Updates translation and phonetic only (used by AI late update) without touching review progress. */
    suspend fun updateContentOnly(
        id: Long,
        translation: String,
        phonetic: String?
    ) = saveMutex.withLock {
        withContext(Dispatchers.IO) {
            entryDao.updateContent(
                id = id,
                translation = translation,
                phonetic = phonetic,
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    /** Updates user-editable fields only under [saveMutex] without touching review progress. */
    suspend fun updateEditableFields(entry: Entry) = withContext(Dispatchers.IO) {
        saveMutex.withLock {
            entryDao.updateEditableFields(
                id = entry.id,
                text = entry.text,
                translation = entry.translation,
                phonetic = entry.phonetic,
                categoryId = entry.categoryId,
                notes = entry.notes,
                tags = entry.tags,
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    /** Deletes an entry by ID. */
    suspend fun delete(entryId: Long) = withContext(Dispatchers.IO) {
        entryDao.delete(entryId)
    }

    /** Restores a previously deleted entry preserving its original ID. */
    suspend fun restore(entry: Entry) = withContext(Dispatchers.IO) {
        entryDao.insert(entry)
    }

    /** Fetches an entry by ID, or null if not found. */
    suspend fun getById(id: Long): Entry? = withContext(Dispatchers.IO) {
        entryDao.getById(id)
    }

    /** Batch-inserts entries, ignoring conflicts. */
    suspend fun insertAll(entries: List<Entry>): List<Long> = withContext(Dispatchers.IO) {
        entryDao.insertAll(entries)
    }

    /** Returns all source texts for [langCode]. */
    suspend fun getAllTextsByLanguage(langCode: String): List<String> = withContext(Dispatchers.IO) {
        entryDao.getAllTextsByLanguage(langCode)
    }

    // ========== CSV Upsert & Direct Capture ==========

    /**
     * Imports CSV entries using language-scoped upsert: updates translation, phonetic,
     * and notes on existing matches while preserving ID and review progress.
     */
    suspend fun importCsvWithUpsert(newEntries: List<Entry>): ImportResult = withContext(Dispatchers.IO) {
        var inserted = 0
        var updated = 0
        val baseTime = System.currentTimeMillis() - (newEntries.size * 60000L)

        newEntries.forEachIndexed { index, newEntry ->
            var wasTruncated = false
            val truncatedText = if (newEntry.text.length > MAX_TEXT_LENGTH) {
                wasTruncated = true
                newEntry.text.take(MAX_TEXT_LENGTH)
            } else {
                newEntry.text
            }
            val truncatedTranslation = if (newEntry.translation.length > MAX_TRANSLATION_LENGTH) {
                wasTruncated = true
                newEntry.translation.take(MAX_TRANSLATION_LENGTH)
            } else {
                newEntry.translation
            }
            val truncatedNotes = newEntry.notes?.let { notes ->
                if (notes.length > MAX_NOTES_LENGTH) {
                    wasTruncated = true
                    notes.take(MAX_NOTES_LENGTH)
                } else {
                    notes
                }
            }
            if (wasTruncated) {
                Log.w("CSV Import", "Entry '${newEntry.text.take(50)}...' had fields truncated")
            }

            val processedEntry = newEntry.copy(
                text = truncatedText,
                translation = truncatedTranslation,
                notes = truncatedNotes,
                tags = "[]",
                createdAt = baseTime + (index * 60000L)
            )
            val existing = entryDao.getEntryByTextAndLanguage(
                processedEntry.text,
                processedEntry.targetLanguageCode
            )
            if (existing != null) {
                entryDao.update(
                    existing.copy(
                        translation = processedEntry.translation,
                        phonetic = processedEntry.phonetic,
                        notes = processedEntry.notes,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                updated++
            } else {
                val finalEntry = if (processedEntry.weight == 0) {
                    processedEntry.copy(weight = weightCalculator.calculate(processedEntry.text, processedEntry.type))
                } else {
                    processedEntry
                }
                entryDao.insert(finalEntry.copy(directCapturedAt = null))
                inserted++
            }
        }
        ImportResult(inserted, updated)
    }

    /**
     * Creates a new direct-capture entry or merges into an existing same-language duplicate
     * (merging translations and logging a transparent Good exposure).
     */
    suspend fun saveOrUpdateEntry(
        text: String,
        translation: String,
        categoryName: String,
        rawTags: List<String> = emptyList(),
        languageCode: String,
        entryType: EntryType,
        phonetic: String? = null
    ): Long = withContext(Dispatchers.IO) {
        saveMutex.withLock {
            validateEntryInput(text = text.trim(), translation = translation.trim(), notes = null)

            val normText = textNormalizer.normalize(text.trim())
            val keyword = extractSearchKeyword(text)
            val escapedKeyword = escapeForLike(keyword)
            var candidates = entryDao.findCandidatesByTextKeyword(escapedKeyword, languageCode)
            if (candidates.isEmpty() && languageCode.contains("-")) {
                candidates = entryDao.findCandidatesByTextKeyword(escapedKeyword, languageCode.substringBefore("-"))
            }

            val existing = candidates.firstOrNull { candidate ->
                textNormalizer.normalize(candidate.text.trim()) == normText
            }

            if (existing != null) {
                val mergedTranslation = mergeDuplicateTranslation(existing.translation, translation.trim())
                val now = System.currentTimeMillis()
                val updated = existing.copy(
                    type = TextNormalizer.determineType(existing.text),
                    translation = mergedTranslation,
                    phonetic = phonetic ?: existing.phonetic,
                    updatedAt = now,
                    // Duplicate capture is exposure, not an early formal review.
                    nextReviewAt = existing.nextReviewAt,
                    totalReviews = existing.totalReviews + 1,
                    correctReviews = existing.correctReviews + 1
                )
                appDatabase.withTransaction {
                    entryDao.update(updated)
                    reviewLogDao.insert(
                        ReviewLog(
                            id = 0,
                            entryId = existing.id,
                            grade = 3,
                            levelBefore = existing.level,
                            levelAfter = existing.level,
                            reviewedAt = now,
                            scheduledDueAt = null
                        )
                    )
                }
                existing.id
            } else {
                val weight = weightCalculator.calculate(text, entryType)
                val categoryId = categoryRepository.ensureCategoryExists(categoryName)
                val currentTime = System.currentTimeMillis()
                val initialReviewTime = safeAddTime(currentTime, ReviewTiming.INITIAL_REVIEW_INTERVAL_MS)
                entryDao.insert(
                    Entry(
                        id = 0,
                        type = entryType,
                        text = text.trim(),
                        translation = translation.trim(),
                        categoryId = categoryId,
                        tags = "[]",
                        weight = weight,
                        level = 1,
                        streak = 0,
                        nextReviewAt = initialReviewTime,
                        lastReviewedAt = 0,
                        isMastered = false,
                        totalReviews = 0,
                        correctReviews = 0,
                        userAudioPath = null,
                        ttsAudioPath = null,
                        notes = null,
                        phonetic = phonetic,
                        targetLanguageCode = languageCode,
                        createdAt = currentTime,
                        updatedAt = currentTime,
                        easinessFactor = 2.5,
                        currentInterval = 0L,
                        maxLevelReached = 1,
                        directCapturedAt = currentTime
                    )
                )
            }
        }
    }

    /** Looks up a same-language duplicate candidate via SQL pre-filter and normalized match. */
    suspend fun findDuplicateCandidate(text: String, languageCode: String): Entry? = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext null
        val normText = textNormalizer.normalize(text.trim())
        val escapedKeyword = escapeForLike(extractSearchKeyword(text))
        var candidates = entryDao.findCandidatesByTextKeyword(escapedKeyword, languageCode)
        if (candidates.isEmpty() && languageCode.contains("-")) {
            candidates = entryDao.findCandidatesByTextKeyword(escapedKeyword, languageCode.substringBefore("-"))
        }
        candidates.firstOrNull { candidate ->
            textNormalizer.normalize(candidate.text.trim()) == normText
        }
    }

    private fun extractSearchKeyword(text: String): String = text.trim()
        .lowercase()
        .split(Regex("[\\s'\",.!?;:]+"))
        .filter { it.length > 2 }
        .maxByOrNull { it.length } ?: text.lowercase().trim()

    private fun mergeDuplicateTranslation(existingTranslation: String, newTranslation: String): String {
        if (existingTranslation.isBlank()) return newTranslation
        val normalizedNew = TextNormalizer.normalizeTranslation(newTranslation)
        val existingTranslations = existingTranslation.split("//").map { it.trim() }
        val alreadyContains = existingTranslations.any { existingTrans ->
            val normalizedExisting = TextNormalizer.normalizeTranslation(existingTrans)
            if (normalizedExisting == normalizedNew) {
                true
            } else {
                val isCJK = normalizedExisting.any { it in '\u4E00'..'\u9FFF' }
                isCJK && calculateSimilarity(normalizedExisting, normalizedNew) >= 0.6f
            }
        }
        return if (alreadyContains) existingTranslation else "$existingTranslation // $newTranslation"
    }

    private fun validateEntryInput(text: String, translation: String, notes: String? = null) {
        require(text.length <= MAX_TEXT_LENGTH) {
            "Text exceeds $MAX_TEXT_LENGTH characters (current: ${text.length})"
        }
        require(translation.length <= MAX_TRANSLATION_LENGTH) {
            "Translation exceeds $MAX_TRANSLATION_LENGTH characters (current: ${translation.length})"
        }
        val notesLength = notes?.length ?: 0
        require(notesLength <= MAX_NOTES_LENGTH) {
            "Notes exceed $MAX_NOTES_LENGTH characters (current: $notesLength)"
        }
    }

    private fun calculateSimilarity(text1: String, text2: String): Float {
        val chars1 = text1.toSet()
        val chars2 = text2.toSet()
        val union = chars1.union(chars2).size
        return if (union > 0) chars1.intersect(chars2).size.toFloat() / union else 0f
    }

    // ========== Library Paging, Radio & Category Queries ==========

    fun getAllEntries(langCode: String): Flow<List<Entry>> =
        entryDao.getAllEntriesByLanguage(langCode)

    fun getLibraryEntries(query: LibraryQuery): Flow<PagingData<Entry>> = Pager(
        config = PagingConfig(
            pageSize = LIBRARY_PAGE_SIZE,
            initialLoadSize = LIBRARY_INITIAL_LOAD_SIZE,
            prefetchDistance = LIBRARY_PREFETCH_DISTANCE,
            maxSize = LIBRARY_MAX_SIZE,
            enablePlaceholders = false
        ),
        pagingSourceFactory = {
            entryDao.getLibraryPagingSource(buildLibrarySqlQuery(query, LibrarySqlTarget.ENTRIES))
        }
    ).flow

    fun getLibraryCategoryCounts(query: LibraryQuery): Flow<Map<Long, Int>> =
        entryDao.getLibraryCategoryCounts(buildLibrarySqlQuery(query, LibrarySqlTarget.CATEGORY_COUNTS))
            .map { rows -> rows.associate { it.categoryId to it.count } }

    fun getLibraryTypeCounts(query: LibraryQuery): Flow<Map<EntryType, Int>> =
        entryDao.getLibraryTypeCounts(buildLibrarySqlQuery(query, LibrarySqlTarget.TYPE_COUNTS))
            .map { rows -> rows.associate { it.type to it.count } }

    fun getLibraryProgressCounts(query: LibraryQuery): Flow<Map<LibraryFilter, Int>> =
        entryDao.getLibraryProgressCounts(buildLibrarySqlQuery(query, LibrarySqlTarget.PROGRESS_COUNTS))
            .map { row ->
                mapOf(
                    LibraryFilter.NEW to row.newCount,
                    LibraryFilter.LEARNING to row.learningCount,
                    LibraryFilter.MASTERED to row.masteredCount
                )
            }

    suspend fun getLibraryEntryIds(query: LibraryQuery): List<Long> = withContext(Dispatchers.IO) {
        entryDao.getLibraryEntryIds(buildLibrarySqlQuery(query, LibrarySqlTarget.IDS))
    }

    fun observeEntry(id: Long): Flow<Entry?> = entryDao.observeById(id)

    suspend fun getAllEntriesSync(langCode: String): List<Entry> = withContext(Dispatchers.IO) {
        entryDao.getAllEntriesByLanguageSync(langCode)
    }

    suspend fun getAllEntriesForRadio(langCode: String, categoryId: Long?): List<Entry> =
        withContext(Dispatchers.IO) { entryDao.getAllEntriesForRadio(langCode, categoryId) }

    suspend fun getCompletedEntriesForRadio(langCode: String, categoryId: Long?): List<Entry> =
        withContext(Dispatchers.IO) { entryDao.getCompletedEntriesForRadio(langCode, categoryId) }

    fun getByCategory(categoryId: Long): Flow<List<Entry>> = entryDao.getByCategory(categoryId)

    fun getCategoryCounts(langCode: String): Flow<Map<Long, Int>> =
        entryDao.getCategoryCounts(langCode).map { list -> list.associate { it.categoryId to it.count } }

    fun getMasteredCategoryCounts(langCode: String): Flow<Map<Long, Int>> =
        entryDao.getMasteredCategoryCounts(langCode).map { list -> list.associate { it.categoryId to it.count } }

    fun getTypeCounts(langCode: String): Flow<Map<EntryType, Int>> =
        entryDao.getTypeCounts(langCode).map { list -> list.associate { it.type to it.count } }

    fun getProgressCounts(langCode: String): Flow<ProgressCountData> =
        entryDao.getProgressCounts(langCode)

    fun getGlobalCategoryCounts(): Flow<Map<Long, Int>> =
        entryDao.getGlobalCategoryCounts().map { list -> list.associate { it.categoryId to it.count } }

    fun getTotalCountByCategory(categoryId: Long): Flow<Int> =
        entryDao.getTotalCountByCategory(categoryId)

    suspend fun getLanguageCountsByCategory(categoryId: Long): List<LanguageCount> =
        entryDao.getLanguageCountsByCategory(categoryId)

    // ========== Batch Operations ==========

    suspend fun deleteEntries(ids: Set<Long>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        appDatabase.withTransaction {
            chunkLibraryIds(ids).forEach { batch -> entryDao.deleteByIds(batch) }
        }
    }

    suspend fun moveEntries(ids: Set<Long>, targetCategoryId: Long) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        val updatedAt = System.currentTimeMillis()
        appDatabase.withTransaction {
            chunkLibraryIds(ids).forEach { batch ->
                entryDao.updateCategoryForIds(ids = batch, categoryId = targetCategoryId, updatedAt = updatedAt)
            }
        }
    }

    // ========== Review Queue & Grading Delegation ==========

    suspend fun getDueEntriesForReview(limit: Int = 20): List<Entry> =
        reviewHelper.getDueEntriesForReview(limit)

    suspend fun getDueEntriesForReview(
        langCode: String,
        batchSize: Int = 20,
        habitAware: Boolean = true
    ): List<Entry> = reviewHelper.getDueEntriesForReview(langCode, batchSize, habitAware)

    suspend fun getDueEntriesForReviewByCategory(
        langCode: String,
        categoryId: Long,
        batchSize: Int = 20,
        habitAware: Boolean = true
    ): List<Entry> = reviewHelper.getDueEntriesForReviewByCategory(langCode, categoryId, batchSize, habitAware)

    suspend fun getDueCountForReview(langCode: String): Int =
        reviewHelper.getDueCountForReview(langCode)

    suspend fun getDueCountForReviewByCategory(langCode: String, categoryId: Long): Int =
        reviewHelper.getDueCountForReviewByCategory(langCode, categoryId)

    fun getDueCategoryCounts(langCode: String): Flow<Map<Long, Int>> =
        reviewHelper.getDueCategoryCounts(langCode)

    suspend fun getEntriesByTimeRange(languageCode: String, startTime: Long, endTime: Long): List<Entry> =
        reviewHelper.getEntriesByTimeRange(languageCode, startTime, endTime)

    suspend fun getContextAround(
        entry: Entry,
        beforeCount: Int = 3,
        afterCount: Int = 3
    ): Pair<List<Entry>, List<Entry>> = reviewHelper.getContextAround(entry, beforeCount, afterCount)

    suspend fun fixBatchImportTimestamps(languageCode: String) =
        reviewHelper.fixBatchImportTimestamps(languageCode)

    suspend fun submitFormalReview(
        entry: Entry,
        grade: ReviewGrade,
        replayCount: Int = 0,
        isRevealed: Boolean = false,
        now: Long = System.currentTimeMillis()
    ): FormalReviewSubmission = reviewHelper.submitFormalReview(entry, grade, replayCount, isRevealed, now)

    internal suspend fun submitFormalReviewInTransaction(
        entry: Entry,
        grade: ReviewGrade,
        replayCount: Int = 0,
        isRevealed: Boolean = false,
        now: Long = System.currentTimeMillis()
    ): FormalReviewSubmission =
        reviewHelper.submitFormalReviewInTransaction(entry, grade, replayCount, isRevealed, now)

    suspend fun retrainCompletedEntry(
        entryId: Long,
        expectedLanguageCode: String,
        now: Long = System.currentTimeMillis()
    ): RetrainResult = reviewHelper.retrainCompletedEntry(entryId, expectedLanguageCode, now)

    internal suspend fun retrainCompletedEntryInTransaction(
        entryId: Long,
        expectedLanguageCode: String,
        now: Long = System.currentTimeMillis()
    ): RetrainResult = reviewHelper.retrainCompletedEntryInTransaction(entryId, expectedLanguageCode, now)

    // ========== Statistics Delegation ==========

    fun getCountByLevel(langCode: String, minLevel: Int): Flow<Int> =
        statsHelper.getCountByLevel(langCode, minLevel)

    fun getBlindListeningPurity(langCode: String): Flow<Float> =
        statsHelper.getBlindListeningPurity(langCode)

    fun getLevelDistribution(langCode: String): Flow<List<Int>> =
        statsHelper.getLevelDistribution(langCode)

    suspend fun getMemoryDynamicsData(langCode: String, days: Int = 30): List<ChartPoint> =
        statsHelper.getMemoryDynamicsData(langCode, days)

    suspend fun getTodayActivationSummary(langCode: String): TodayActivationSummary =
        statsHelper.getTodayActivationSummary(langCode)

    suspend fun getTodayProgressState(langCode: String): TodayProgressState =
        statsHelper.getTodayProgressState(langCode)

    fun getCountByLevelAndCategory(langCode: String, categoryId: Long, minLevel: Int): Flow<Int> =
        statsHelper.getCountByLevelAndCategory(langCode, categoryId, minLevel)

    fun getBlindListeningPurityByCategory(langCode: String, categoryId: Long): Flow<Float> =
        statsHelper.getBlindListeningPurityByCategory(langCode, categoryId)

    fun getLevelDistributionByCategory(langCode: String, categoryId: Long): Flow<List<Int>> =
        statsHelper.getLevelDistributionByCategory(langCode, categoryId)

    suspend fun getMemoryDynamicsDataByCategory(
        langCode: String,
        categoryId: Long,
        days: Int = 30
    ): List<ChartPoint> = statsHelper.getMemoryDynamicsDataByCategory(langCode, categoryId, days)

    suspend fun getTodayActivationSummaryByCategory(
        langCode: String,
        categoryId: Long
    ): TodayActivationSummary = statsHelper.getTodayActivationSummaryByCategory(langCode, categoryId)

    suspend fun getTodayProgressStateByCategory(
        langCode: String,
        categoryId: Long
    ): TodayProgressState = statsHelper.getTodayProgressStateByCategory(langCode, categoryId)

    suspend fun getWeeklyStabilizedData(
        langCode: String,
        categoryId: Long? = null
    ): WeeklyStabilizedData = statsHelper.getWeeklyStabilizedData(langCode, categoryId)
}
