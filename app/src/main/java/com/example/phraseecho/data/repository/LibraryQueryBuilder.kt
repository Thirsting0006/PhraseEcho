package com.example.phraseecho.data.repository

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.example.phraseecho.domain.model.LibraryFilter
import com.example.phraseecho.domain.model.LibraryQuery

/** Targets supported by the Library SQL builder. */
internal enum class LibrarySqlTarget {
    ENTRIES,
    CATEGORY_COUNTS,
    TYPE_COUNTS,
    PROGRESS_COUNTS,
    IDS
}

/**
 * Builds parameterized SQL for all Library reads. User text is always a bound
 * value; only fixed SELECT/GROUP BY fragments are selected in code.
 */
internal fun buildLibrarySqlQuery(
    query: LibraryQuery,
    target: LibrarySqlTarget
): SupportSQLiteQuery {
    val predicates = mutableListOf("targetLanguageCode = ?")
    val args = mutableListOf<Any?>(query.languageCode)

    if (query.searchQuery.isNotBlank()) {
        val escaped = escapeForLike(query.searchQuery)
        val pattern = "%$escaped%"
        predicates += "(text LIKE ? ESCAPE '\\' OR translation LIKE ? ESCAPE '\\')"
        args += pattern
        args += pattern
    }

    if (target != LibrarySqlTarget.CATEGORY_COUNTS) {
        query.categoryId?.let {
            predicates += "categoryId = ?"
            args += it
        }
    }

    if (target != LibrarySqlTarget.TYPE_COUNTS) {
        query.type?.let {
            predicates += "type = ?"
            args += it.name
        }
    }

    if (target != LibrarySqlTarget.PROGRESS_COUNTS) {
        when (query.filter) {
            LibraryFilter.ALL -> Unit
            LibraryFilter.NEW -> predicates += "totalReviews = 0"
            LibraryFilter.LEARNING -> predicates += "totalReviews > 0 AND isMastered = 0"
            LibraryFilter.MASTERED -> predicates += "isMastered = 1"
        }
    }

    val where = predicates.joinToString(" AND ")
    val sql = when (target) {
        LibrarySqlTarget.ENTRIES ->
            "SELECT * FROM entries WHERE $where ORDER BY updatedAt DESC, id DESC"
        LibrarySqlTarget.CATEGORY_COUNTS ->
            "SELECT categoryId, COUNT(*) AS count FROM entries WHERE $where GROUP BY categoryId"
        LibrarySqlTarget.TYPE_COUNTS ->
            "SELECT type, COUNT(*) AS count FROM entries WHERE $where GROUP BY type"
        LibrarySqlTarget.PROGRESS_COUNTS ->
            """
            SELECT
                COALESCE(SUM(CASE WHEN totalReviews = 0 THEN 1 ELSE 0 END), 0) AS newCount,
                COALESCE(SUM(CASE WHEN totalReviews > 0 AND isMastered = 0 THEN 1 ELSE 0 END), 0) AS learningCount,
                COALESCE(SUM(CASE WHEN isMastered = 1 THEN 1 ELSE 0 END), 0) AS masteredCount
            FROM entries WHERE $where
            """.trimIndent()
        LibrarySqlTarget.IDS ->
            "SELECT id FROM entries WHERE $where ORDER BY updatedAt DESC, id DESC"
    }
    return SimpleSQLiteQuery(sql, args.toTypedArray())
}

/** Shared SQLite LIKE escaping for search and Library queries. */
internal fun escapeForLike(keyword: String): String = keyword
    .replace("\\", "\\\\")
    .replace("%", "\\%")
    .replace("_", "\\_")

/** Splits explicit Library ID snapshots below SQLite's bind parameter limit. */
internal fun chunkLibraryIds(ids: Set<Long>): List<List<Long>> =
    ids.toList().chunked(EntryRepository.LIBRARY_BATCH_SIZE)
