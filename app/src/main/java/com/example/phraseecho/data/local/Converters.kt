package com.example.phraseecho.data.local

import androidx.room.TypeConverter
import com.example.phraseecho.domain.EntryType

/**
 * Room TypeConverter.
 *
 * Converts only the EntryType enum; does not auto-convert JSON fields
 * (tags is handled explicitly in the Repository layer).
 */
class Converters {
    @TypeConverter
    fun fromEntryType(value: EntryType): String {
        return value.name
    }

    @TypeConverter
    fun toEntryType(value: String): EntryType {
        return EntryType.valueOf(value)
    }
}

