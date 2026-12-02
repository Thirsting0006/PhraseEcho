package com.example.phraseecho.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Review history log entity.
 *
 * Records every review and duplicate exposure for completion checks and statistics.
 * Foreign key cascades on Entry deletion.
 */
@Entity(
    tableName = "review_logs",
    foreignKeys = [
        ForeignKey(
            entity = Entry::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["entryId"], name = "idx_entry"),
        Index(value = ["reviewedAt"], name = "idx_reviewed"),
        Index(value = ["entryId", "reviewedAt"], name = "idx_reviewlogs_entry_time")
    ]
)
data class ReviewLog(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val entryId: Long,  // Foreign key referencing entries.id
    val grade: Int,  // Review grade (1=Forgot, 2=Fuzzy, 3=Good)
    val levelBefore: Int,  // Level snapshot before grading (1-5)
    val levelAfter: Int,  // Level snapshot after grading (1-5)
    val reviewedAt: Long = System.currentTimeMillis(),  // Review timestamp (epoch ms)
    
    @androidx.room.ColumnInfo(defaultValue = "0")
    val replayCount: Int = 0,  // Number of times audio was replayed during review
    
    @androidx.room.ColumnInfo(defaultValue = "0")
    val isRevealed: Boolean = false,  // Whether the user revealed the answer before grading

    /** Scheduled due time before formal grading; null for duplicate captures and legacy logs. */
    @androidx.room.ColumnInfo(defaultValue = "NULL")
    val scheduledDueAt: Long? = null
)
