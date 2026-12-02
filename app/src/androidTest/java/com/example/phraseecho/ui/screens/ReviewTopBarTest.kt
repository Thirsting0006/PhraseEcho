package com.example.phraseecho.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.ui.viewmodel.ReviewMode
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReviewTopBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun placesCategoryOnTrailingSideWithEmptyTitle() {
        val uiStrings = UiStrings.forLocale(Locale.SIMPLIFIED_CHINESE)

        composeRule.setContent {
            MaterialTheme {
                ReviewTopBarContent(
                    isNavigating = false,
                    onNavigateBack = {},
                    categoryName = uiStrings.filterAll,
                    selectedCategoryId = null,
                    categories = emptyList(),
                    categoryCounts = emptyMap(),
                    mode = ReviewMode.DAILY,
                    uiStrings = uiStrings,
                    onCategorySelected = {}
                )
            }
        }

        val category = composeRule.onNodeWithText(uiStrings.filterAll)
        category.assertIsDisplayed()

        val rootBounds = composeRule.onRoot().getUnclippedBoundsInRoot()
        val categoryBounds = category.getUnclippedBoundsInRoot()
        val rootCenterX = ((rootBounds.left + rootBounds.right) / 2f).value
        val categoryCenterX = ((categoryBounds.left + categoryBounds.right) / 2f).value
        assertTrue(categoryCenterX > rootCenterX)
        assertEquals(
            72.dp.value.toDouble(),
            (categoryBounds.right - categoryBounds.left).value.toDouble(),
            1.0
        )
    }
}
