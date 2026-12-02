package com.example.phraseecho.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import com.example.phraseecho.data.local.entity.RadioExposure

@Dao
interface RadioExposureDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun record(exposure: RadioExposure)
}
