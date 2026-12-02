package com.example.phraseecho.ui.screens

import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.model.RecordingState
import com.example.phraseecho.domain.model.LibraryFilter
import com.example.phraseecho.ui.components.hasActiveLibraryFilters
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeScreenBehaviorTest {

    @Test
    fun voiceResultShowsComposerWithoutRequestingKeyboardFocus() {
        assertEquals(
            HomeComposerOpenDecision(showComposer = true, requestFocus = false),
            resolveHomeComposerOpenDecision(
                hasDraft = true,
                keyboardRequested = false
            )
        )
        assertEquals(
            HomeComposerOpenDecision(showComposer = true, requestFocus = true),
            resolveHomeComposerOpenDecision(
                hasDraft = false,
                keyboardRequested = true
            )
        )
    }

    @Test
    fun homeListUsesScrollableTopInsetForFloatingControls() {
        val regularPadding = homeListContentPadding(
            showFloatingBrowseBar = false,
            navigationBarBottomPadding = 24.dp
        )
        assertEquals(60.dp, regularPadding.calculateTopPadding())
        assertEquals(0.dp, regularPadding.calculateBottomPadding())

        val floatingBarPadding = homeListContentPadding(
            showFloatingBrowseBar = true,
            navigationBarBottomPadding = 24.dp
        )
        assertEquals(60.dp, floatingBarPadding.calculateTopPadding())
        assertEquals(102.dp, floatingBarPadding.calculateBottomPadding())
    }

    @Test
    fun filterResetIsShownOnlyForAnActiveFilter() {
        assertFalse(hasActiveLibraryFilters(null, null, LibraryFilter.ALL))
        assertTrue(hasActiveLibraryFilters(7L, null, LibraryFilter.ALL))
        assertTrue(hasActiveLibraryFilters(null, EntryType.WORD, LibraryFilter.ALL))
        assertTrue(hasActiveLibraryFilters(null, null, LibraryFilter.LEARNING))
    }

    @Test
    fun browseTrailingActionMatchesIosScrollPhases() {
        assertEquals(HomeBrowseTrailingAction.REVIEW, homeBrowseTrailingAction(false))
        assertEquals(HomeBrowseTrailingAction.SCROLL_TO_TOP, homeBrowseTrailingAction(true))

        assertEquals(
            HomeBrowseTrailingAction.SCROLL_TO_TOP,
            homeBrowseTrailingActionDuringScroll(
                currentAction = HomeBrowseTrailingAction.REVIEW,
                isBeyondFirstViewport = true,
                positionChanged = true
            )
        )
        assertEquals(
            HomeBrowseTrailingAction.REVIEW,
            homeBrowseTrailingActionDuringScroll(
                currentAction = HomeBrowseTrailingAction.SCROLL_TO_TOP,
                isBeyondFirstViewport = false,
                positionChanged = true
            )
        )

        assertEquals(
            HomeBrowseTrailingAction.REVIEW,
            homeBrowseTrailingActionAfterScrollEnds(
                currentAction = HomeBrowseTrailingAction.SCROLL_TO_TOP,
                isBeyondFirstViewport = true,
                scrollDeltaDp = -64f
            )
        )
        assertEquals(
            HomeBrowseTrailingAction.SCROLL_TO_TOP,
            homeBrowseTrailingActionAfterScrollEnds(
                currentAction = HomeBrowseTrailingAction.REVIEW,
                isBeyondFirstViewport = true,
                scrollDeltaDp = 64f
            )
        )
        assertEquals(
            HomeBrowseTrailingAction.SCROLL_TO_TOP,
            homeBrowseTrailingActionAfterScrollEnds(
                currentAction = HomeBrowseTrailingAction.SCROLL_TO_TOP,
                isBeyondFirstViewport = true,
                scrollDeltaDp = -63f
            )
        )

        assertEquals(HomeBottomBarMode.BROWSE, resolveHomeBottomBarMode(false, false, false))
    }

    @Test
    fun draftComposerReturnsAfterTemporaryHomeModeCloses() {
        assertFalse(
            shouldShowHomeComposer(
                composerExpanded = false,
                hasDraft = true,
                selectionMode = true,
                searchExpanded = false,
                filterExpanded = false
            )
        )
        assertTrue(
            shouldShowHomeComposer(
                composerExpanded = false,
                hasDraft = true,
                selectionMode = false,
                searchExpanded = false,
                filterExpanded = false
            )
        )
    }

    @Test
    fun recordingAndRecognitionKeepAnExpandedComposerVisible() {
        assertEquals(
            HomeBottomBarMode.DRAFT,
            resolveHomeBottomBarMode(
                selectionMode = false,
                recordingBusy = true,
                hasDraft = true
            )
        )
    }

    @Test
    fun pressingGroqOpensComposerWithoutOpeningKeyboard() {
        assertEquals(
            HomeComposerOpenDecision(showComposer = true, requestFocus = false),
            resolveHomeRecordingComposerOpenDecision()
        )
    }

    @Test
    fun draftAndRecordingUseTheSameFloatingMicrophoneGestureNode() {
        assertTrue(
            shouldShowFloatingHomeActionBar(
                bottomBarMode = HomeBottomBarMode.DRAFT,
                imeVisible = false,
                isRecording = false,
                recognitionProcessing = false
            )
        )
        assertTrue(
            shouldShowFloatingHomeActionBar(
                bottomBarMode = HomeBottomBarMode.DRAFT,
                imeVisible = false,
                isRecording = true,
                recognitionProcessing = false
            )
        )
        assertFalse(
            shouldShowFloatingHomeActionBar(
                bottomBarMode = HomeBottomBarMode.DRAFT,
                imeVisible = false,
                isRecording = false,
                recognitionProcessing = true
            )
        )
    }

    @Test
    fun recordingAndRecognitionReserveStableActionBarSpace() {
        assertTrue(
            shouldReserveHomeActionBarSpace(
                imeVisible = false,
                isRecording = true,
                recognitionProcessing = false
            )
        )
        assertTrue(
            shouldReserveHomeActionBarSpace(
                imeVisible = false,
                isRecording = false,
                recognitionProcessing = true
            )
        )
        assertTrue(
            shouldReserveHomeActionBarSpace(
                imeVisible = false,
                isRecording = false,
                recognitionProcessing = false
            )
        )
        assertFalse(
            shouldReserveHomeActionBarSpace(
                imeVisible = true,
                isRecording = false,
                recognitionProcessing = false
            )
        )
    }

    @Test
    fun emptyComposerCollapsesOnlyAfterImeWasDismissed() {
        assertTrue(
            shouldCollapseEmptyHomeComposer(
                wasImeVisible = true,
                imeVisible = false,
                hasDraft = false,
                recordingBusy = false
            )
        )
        assertFalse(
            shouldCollapseEmptyHomeComposer(
                wasImeVisible = false,
                imeVisible = false,
                hasDraft = false,
                recordingBusy = false
            )
        )
        assertFalse(
            shouldCollapseEmptyHomeComposer(
                wasImeVisible = true,
                imeVisible = false,
                hasDraft = true,
                recordingBusy = false
            )
        )
        assertFalse(
            shouldCollapseEmptyHomeComposer(
                wasImeVisible = true,
                imeVisible = false,
                hasDraft = false,
                recordingBusy = true
            )
        )
    }

    @Test
    fun recordingErrorCollapsesOnlyAnEmptyComposer() {
        assertTrue(shouldCollapseComposerAfterRecordingError(hasDraft = false))
        assertFalse(shouldCollapseComposerAfterRecordingError(hasDraft = true))
    }

    @Test
    fun completedRecordingCollapsesAnEmptyComposer() {
        assertTrue(
            shouldCollapseComposerAfterRecording(
                recordingState = RecordingState.Idle,
                hasDraft = false
            )
        )
        assertFalse(
            shouldCollapseComposerAfterRecording(
                recordingState = RecordingState.Idle,
                hasDraft = true
            )
        )
        assertFalse(
            shouldCollapseComposerAfterRecording(
                recordingState = RecordingState.Processing,
                hasDraft = false
            )
        )
    }
}
