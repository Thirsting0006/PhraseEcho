package com.example.phraseecho.data.backup

import kotlinx.serialization.Serializable

/** The versioned, user-visible full backup format. Keep this independent of Room entities. */
@Serializable
data class BackupManifest(
    val formatVersion: Int,
    val appVersion: String,
    val createdAt: Long,
    val categoryCount: Int,
    val entryCount: Int,
    val reviewLogCount: Int
)

@Serializable
data class BackupCategoryDto(
    val id: Long,
    val name: String,
    val isDefault: Int,
    val sortOrder: Int,
    val createdAt: Long
)

/** Audio paths are intentionally not part of a backup and are null on restore. */
@Serializable
data class BackupEntryDto(
    val id: Long,
    /** Stable wire enum; keep this independent of runtime domain enum names. */
    val type: String,
    val text: String,
    val translation: String,
    val notes: String?,
    val categoryId: Long,
    val tags: String,
    val weight: Int,
    val level: Int,
    val streak: Int,
    val nextReviewAt: Long,
    val lastReviewedAt: Long,
    val isMastered: Boolean,
    val totalReviews: Int,
    val correctReviews: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val phonetic: String?,
    val targetLanguageCode: String,
    val easinessFactor: Double,
    val currentInterval: Long,
    val maxLevelReached: Int,
    val lastGrade: Int?,
    val directCapturedAt: Long?
)

@Serializable
data class BackupReviewLogDto(
    val id: Long,
    val entryId: Long,
    val grade: Int,
    val levelBefore: Int,
    val levelAfter: Int,
    val reviewedAt: Long,
    val replayCount: Int,
    val isRevealed: Boolean,
    val scheduledDueAt: Long?
)

@Serializable
data class BackupPayload(
    val manifest: BackupManifest,
    val categories: List<BackupCategoryDto>,
    val entries: List<BackupEntryDto>,
    val reviewLogs: List<BackupReviewLogDto>
)
