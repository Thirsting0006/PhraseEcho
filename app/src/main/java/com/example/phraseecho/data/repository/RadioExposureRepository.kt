package com.example.phraseecho.data.repository

import com.example.phraseecho.data.local.dao.RadioExposureDao
import com.example.phraseecho.data.local.entity.RadioExposure
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RadioExposureRepository @Inject constructor(
    private val dao: RadioExposureDao
) {
    suspend fun recordStarted(entryId: Long, startedAt: Long = System.currentTimeMillis()) {
        dao.record(RadioExposure(entryId = entryId, lastHeardAt = startedAt))
    }
}
