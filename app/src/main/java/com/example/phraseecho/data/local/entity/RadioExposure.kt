package com.example.phraseecho.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Device-local, short-lived evidence that Radio actually started an entry. */
@Entity(
    tableName = "radio_exposures",
    foreignKeys = [
        ForeignKey(
            entity = Entry::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["lastHeardAt"], name = "idx_radio_exposures_last_heard")]
)
data class RadioExposure(
    @PrimaryKey
    val entryId: Long,
    val lastHeardAt: Long
)
