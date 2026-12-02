package com.example.phraseecho.data.local.dao

import com.example.phraseecho.domain.EntryType

/** Projection for raw level distribution counts (Levels 1-5). */
data class LevelDistributionData(
    val lv1: Int,
    val lv2: Int,
    val lv3: Int,
    val lv4: Int,
    val lv5: Int
)

/** Projection for entry counts grouped by [EntryType]. */
data class TypeCountData(
    val type: EntryType,
    val count: Int
)

/** Projection for new/learning/mastered progress counts. */
data class ProgressCountData(
    val newCount: Int,
    val learningCount: Int,
    val masteredCount: Int
)

/** Projection for entry creation timestamps. */
data class EntryCreatedAtData(
    val id: Long,
    val createdAt: Long
)
