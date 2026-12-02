package com.example.phraseecho.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.phraseecho.domain.EntryType

/**
 * Primary learning entry entity storing words and sentences along with
 * category, audio metadata, and EchoFlow review state.
 *
 * Key invariants:
 * - tags is frozen to a valid JSON array string ("[]") for compatibility.
 * - userAudioPath and ttsAudioPath are nullable.
 * - categoryId references categories.id (defaults to 1 "General").
 * - weight is computed by WeightCalculator outside the database layer.
 */
@Entity(
    tableName = "entries",
    foreignKeys = [
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_DEFAULT
        )
    ],
    indices = [
        Index(value = ["text", "targetLanguageCode"], name = "idx_text_lang"),
        Index(value = ["categoryId"], name = "idx_category"),
        Index(value = ["nextReviewAt"], name = "idx_next_review"),
        Index(value = ["createdAt"], name = "idx_created"),
        Index(value = ["type"], name = "idx_type"),
        Index(value = ["targetLanguageCode"], name = "idx_language"),
        Index(value = ["targetLanguageCode", "createdAt"], name = "idx_entries_lang_time"),
        Index(value = ["lastGrade"], name = "idx_lastgrade"),
        Index(value = ["nextReviewAt", "isMastered"], name = "idx_nextreview_mastered"),
        Index(value = ["currentInterval"], name = "idx_current_interval"),
        Index(
            value = ["targetLanguageCode", "updatedAt", "id"],
            name = "idx_entries_library_lang_updated",
            orders = [Index.Order.ASC, Index.Order.DESC, Index.Order.DESC]
        ),
        Index(
            value = ["targetLanguageCode", "categoryId", "updatedAt", "id"],
            name = "idx_entries_library_lang_category_updated",
            orders = [Index.Order.ASC, Index.Order.ASC, Index.Order.DESC, Index.Order.DESC]
        )
    ]
)
data class Entry(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    // Content fields
    val type: EntryType,  // Converted to String by Room TypeConverter
    val text: String,  // Source phrase in the active learning language
    val translation: String,  // Saved translation text
    val notes: String? = null,  // Optional user notes

    // Audio fields (nullable)
    val userAudioPath: String? = null,  // Optional user recording path
    val ttsAudioPath: String? = null,  // Deprecated legacy TTS cache path

    // Category and weight fields
    @androidx.room.ColumnInfo(defaultValue = "1")
    val categoryId: Long = 1,  // Foreign key referencing categories.id (default 1 "General")
    /** Frozen to "[]" for schema and CSV compatibility. */
    val tags: String = "[]",
    val weight: Int,  // Phrase weight (1-100), computed by WeightCalculator

    // Review state fields
    /**
     * Persisted review level (1-5) derived from currentInterval.
     * UI, statistics, and exports must read this persisted field rather than
     * recomputing an alternate level on the fly.
     *
     * @see com.example.phraseecho.domain.logic.ReviewEngine.mapIntervalToLevel
     */
    val level: Int = 1,
    val streak: Int = 0,  // Consecutive formal Good count
    val nextReviewAt: Long = 0,  // Next eligible review timestamp (epoch ms); 0 if unscheduled
    val lastReviewedAt: Long = 0,  // Last formal review timestamp (epoch ms); 0 if never formally reviewed
    val isMastered: Boolean = false,  // Whether active training is completed for this phrase

    // Cumulative exposure counters
    val totalReviews: Int = 0,  // Total reviews and duplicate exposures
    val correctReviews: Int = 0,  // Total Good grades and duplicate exposures

    // Metadata timestamps
    val createdAt: Long = System.currentTimeMillis(),  // Creation timestamp (epoch ms)
    val updatedAt: Long = System.currentTimeMillis(),  // Last update timestamp (epoch ms)

    // Language & phonetics
    @androidx.room.ColumnInfo(defaultValue = "NULL")
    val phonetic: String? = null,  // Phonetic transcription (e.g. "/hə'ləʊ/")

    @androidx.room.ColumnInfo(defaultValue = "'en-US'")
    val targetLanguageCode: String = "en-US",  // Canonical BCP-47 learning language code

    // Scheduling state
    @androidx.room.ColumnInfo(defaultValue = "2.5")
    val easinessFactor: Double = 2.5,  // Legacy EF preserved for schema/backup compatibility

    @androidx.room.ColumnInfo(defaultValue = "0")
    val currentInterval: Long = 0,  // Current review interval in milliseconds

    @androidx.room.ColumnInfo(defaultValue = "1")
    val maxLevelReached: Int = 1,  // Highest review level reached (starts at 1)

    @androidx.room.ColumnInfo(defaultValue = "NULL")
    val lastGrade: Int? = null,  // Last formal grade (1=Forgot, 2=Fuzzy, 3=Good); null for new entries

    /** Direct user capture timestamp (epoch ms); null for imports, migrations, and legacy rows. */
    @androidx.room.ColumnInfo(defaultValue = "NULL")
    val directCapturedAt: Long? = null
)
