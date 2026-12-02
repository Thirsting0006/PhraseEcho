package com.example.phraseecho.ui.screens

import androidx.compose.ui.unit.dp
import com.example.phraseecho.ui.viewmodel.ReviewMode
import com.example.phraseecho.ui.viewmodel.ReviewCategoryCountInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewTopBarModeTest {
    @Test
    fun `mode switcher always contains daily then radio`() {
        assertEquals(listOf(ReviewMode.DAILY, ReviewMode.RADIO), reviewModeChoices())
    }

    @Test
    fun `current mode does not trigger switcher selection while other mode does`() {
        assertEquals(null, modeSelection(ReviewMode.DAILY, ReviewMode.DAILY))
        assertEquals(ReviewMode.RADIO, modeSelection(ReviewMode.DAILY, ReviewMode.RADIO))
        assertEquals(null, modeSelection(ReviewMode.RADIO, ReviewMode.RADIO))
        assertEquals(ReviewMode.DAILY, modeSelection(ReviewMode.RADIO, ReviewMode.DAILY))
    }

    @Test
    fun `mode switcher keeps visual and total touch geometry`() {
        assertEquals(320.dp, reviewModeSwitcherMaxWidth)
        assertEquals(32.dp, reviewModeSwitcherHeight)
        assertEquals(2.dp, reviewModeSwitcherInset)
        assertEquals(48.dp, reviewModeSwitcherHitHeight)
    }

    @Test
    fun `category count follows the active review mode`() {
        val counts = ReviewCategoryCountInfo(dueCount = 3, radioCount = 100)

        assertEquals(3, counts.countFor(ReviewMode.DAILY))
        assertEquals(100, counts.countFor(ReviewMode.RADIO))
    }
}
