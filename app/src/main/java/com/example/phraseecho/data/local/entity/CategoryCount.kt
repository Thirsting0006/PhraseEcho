package com.example.phraseecho.data.local.entity

import androidx.room.ColumnInfo

/**
 * Category count projection for GROUP BY queries (non-entity Room result).
 *
 * @property categoryId Category ID
 * @property count Number of entries in this category
 */
data class CategoryCount(
    @ColumnInfo(name = "categoryId") val categoryId: Long,
    @ColumnInfo(name = "count") val count: Int
)


