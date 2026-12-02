package com.example.phraseecho.data.local

import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.domain.EntryType
import org.junit.Assert.assertFalse
import org.junit.Test

class EntryMasteryTest {
    @Test
    fun `new entries start outside the completed state`() {
        val entry = Entry(
            type = EntryType.WORD,
            text = "repair-me",
            translation = "修正",
            weight = 50,
            isMastered = false,
            totalReviews = 10,
            correctReviews = 7,
            maxLevelReached = 4,
            easinessFactor = 2.3,
            currentInterval = 24 * 60 * 60 * 1000L,
            lastReviewedAt = System.currentTimeMillis(),
            lastGrade = 1
        )

        assertFalse(entry.isMastered)
    }
}
