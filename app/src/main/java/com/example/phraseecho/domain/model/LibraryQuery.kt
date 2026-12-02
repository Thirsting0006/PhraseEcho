package com.example.phraseecho.domain.model

import com.example.phraseecho.domain.EntryType

/**
 * The complete, immutable set of filters used by the Library data flow.
 *
 * This model intentionally has no Android, Room, SQL or Paging dependency so
 * the same semantics can be shared by the ViewModel and repository.
 */
data class LibraryQuery(
    val languageCode: String,
    val searchQuery: String = "",
    val categoryId: Long? = null,
    val type: EntryType? = null,
    val filter: LibraryFilter = LibraryFilter.ALL
)

/** Progress filter semantics used by Library. */
enum class LibraryFilter {
    ALL,
    NEW,
    LEARNING,
    MASTERED
}
