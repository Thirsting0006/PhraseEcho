package com.example.phraseecho.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.phraseecho.domain.UiStrings
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibrarySelectionBottomBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun showsAndInvokesAllBatchActions() {
        val strings = UiStrings.forLocale(Locale.US)
        val clicks = mutableListOf<String>()

        composeRule.setContent {
            MaterialTheme {
                LibrarySelectionBottomBar(
                    uiStrings = strings,
                    onSelectAll = { clicks += "selectAll" },
                    onInvertSelection = { clicks += "invert" },
                    onMove = { clicks += "move" },
                    onDelete = { clicks += "delete" }
                )
            }
        }

        composeRule.onNodeWithText(strings.librarySelectAll)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithText(strings.libraryInvertSelection)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithText(strings.libraryMove)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithText(strings.categoryDelete)
            .assertIsDisplayed()
            .performClick()

        assertEquals(listOf("selectAll", "invert", "move", "delete"), clicks)
    }

    @Test
    fun disablesEveryBatchActionWhileBusy() {
        val strings = UiStrings.forLocale(Locale.US)
        var clickCount = 0

        composeRule.setContent {
            MaterialTheme {
                LibrarySelectionBottomBar(
                    uiStrings = strings,
                    actionsEnabled = false,
                    onSelectAll = { clickCount++ },
                    onInvertSelection = { clickCount++ },
                    onMove = { clickCount++ },
                    onDelete = { clickCount++ }
                )
            }
        }

        listOf(
            strings.librarySelectAll,
            strings.libraryInvertSelection,
            strings.libraryMove,
            strings.categoryDelete
        ).forEach { action ->
            composeRule.onNodeWithText(action)
                .assertIsDisplayed()
                .assertIsNotEnabled()
        }

        assertEquals(0, clickCount)
    }
}
