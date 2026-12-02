package com.example.phraseecho.ui.screens

import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.phraseecho.domain.model.RecordingState

/** The mutually exclusive top-level presentation modes for Home. */
enum class HomeTopBarMode {
    BROWSE,
    SEARCH,
    FILTER,
    SELECTION
}

/** The mutually exclusive bottom-level presentation modes for Home. */
enum class HomeBottomBarMode {
    BROWSE,
    DRAFT,
    RECORDING,
    SELECTION
}

/** The trailing browse action shown in Home's floating action row. */
enum class HomeBrowseTrailingAction {
    REVIEW,
    SCROLL_TO_TOP
}

/** Actions the single Home back handler may consume, in priority order. */
enum class HomeBackAction {
    NONE,
    DISMISS_IME,
    EXIT_SELECTION,
    CLOSE_SEARCH,
    CLOSE_FILTER,
    CLEAR_DRAFT
}

data class HomeComposerOpenDecision(
    val showComposer: Boolean,
    val requestFocus: Boolean
)

fun resolveHomeComposerOpenDecision(
    hasDraft: Boolean,
    keyboardRequested: Boolean
): HomeComposerOpenDecision = HomeComposerOpenDecision(
    showComposer = hasDraft || keyboardRequested,
    requestFocus = keyboardRequested
)

fun resolveHomeRecordingComposerOpenDecision(): HomeComposerOpenDecision =
    HomeComposerOpenDecision(showComposer = true, requestFocus = false)

fun resolveHomeTopBarMode(
    selectionMode: Boolean,
    searchExpanded: Boolean,
    filterExpanded: Boolean
): HomeTopBarMode = when {
    selectionMode -> HomeTopBarMode.SELECTION
    searchExpanded -> HomeTopBarMode.SEARCH
    filterExpanded -> HomeTopBarMode.FILTER
    else -> HomeTopBarMode.BROWSE
}

fun resolveHomeBottomBarMode(
    selectionMode: Boolean,
    recordingBusy: Boolean,
    hasDraft: Boolean
): HomeBottomBarMode = when {
    selectionMode -> HomeBottomBarMode.SELECTION
    hasDraft -> HomeBottomBarMode.DRAFT
    recordingBusy -> HomeBottomBarMode.RECORDING
    else -> HomeBottomBarMode.BROWSE
}

fun shouldShowFloatingHomeActionBar(
    bottomBarMode: HomeBottomBarMode,
    imeVisible: Boolean,
    isRecording: Boolean,
    recognitionProcessing: Boolean
): Boolean = !imeVisible && !recognitionProcessing && (
    bottomBarMode == HomeBottomBarMode.BROWSE ||
        bottomBarMode == HomeBottomBarMode.DRAFT ||
        isRecording
    )

fun homeListContentPadding(
    showFloatingBrowseBar: Boolean,
    navigationBarBottomPadding: Dp
): PaddingValues = PaddingValues(
    top = 60.dp,
    bottom = if (showFloatingBrowseBar) {
        78.dp + navigationBarBottomPadding
    } else {
        0.dp
    }
)

fun homeBrowseTrailingAction(
    isBeyondFirstViewport: Boolean
): HomeBrowseTrailingAction = if (isBeyondFirstViewport) {
    HomeBrowseTrailingAction.SCROLL_TO_TOP
} else {
    HomeBrowseTrailingAction.REVIEW
}

fun homeBrowseTrailingActionDuringScroll(
    currentAction: HomeBrowseTrailingAction,
    isBeyondFirstViewport: Boolean,
    positionChanged: Boolean
): HomeBrowseTrailingAction = when {
    !isBeyondFirstViewport -> HomeBrowseTrailingAction.REVIEW
    positionChanged -> HomeBrowseTrailingAction.SCROLL_TO_TOP
    else -> currentAction
}

fun homeBrowseTrailingActionAfterScrollEnds(
    currentAction: HomeBrowseTrailingAction,
    isBeyondFirstViewport: Boolean,
    scrollDeltaDp: Float
): HomeBrowseTrailingAction = when {
    !isBeyondFirstViewport -> HomeBrowseTrailingAction.REVIEW
    scrollDeltaDp <= -64f -> HomeBrowseTrailingAction.REVIEW
    scrollDeltaDp >= 64f -> HomeBrowseTrailingAction.SCROLL_TO_TOP
    else -> currentAction
}

fun shouldShowHomeComposer(
    composerExpanded: Boolean,
    hasDraft: Boolean,
    selectionMode: Boolean,
    searchExpanded: Boolean,
    filterExpanded: Boolean
): Boolean = (composerExpanded || hasDraft) &&
    !selectionMode &&
    !searchExpanded &&
    !filterExpanded

fun shouldCollapseEmptyHomeComposer(
    wasImeVisible: Boolean,
    imeVisible: Boolean,
    hasDraft: Boolean,
    recordingBusy: Boolean
): Boolean = wasImeVisible && !imeVisible && !hasDraft && !recordingBusy

fun shouldCollapseComposerAfterRecordingError(hasDraft: Boolean): Boolean = !hasDraft

fun shouldCollapseComposerAfterRecording(
    recordingState: RecordingState,
    hasDraft: Boolean
): Boolean = recordingState is RecordingState.Idle && !hasDraft

fun shouldReserveHomeActionBarSpace(
    imeVisible: Boolean,
    isRecording: Boolean,
    recognitionProcessing: Boolean
): Boolean = !imeVisible || isRecording || recognitionProcessing

fun resolveHomeBackAction(
    imeVisible: Boolean,
    selectionMode: Boolean,
    searchExpanded: Boolean,
    filterExpanded: Boolean,
    hasDraft: Boolean
): HomeBackAction = when {
    imeVisible -> HomeBackAction.DISMISS_IME
    selectionMode -> HomeBackAction.EXIT_SELECTION
    searchExpanded -> HomeBackAction.CLOSE_SEARCH
    filterExpanded -> HomeBackAction.CLOSE_FILTER
    hasDraft -> HomeBackAction.CLEAR_DRAFT
    else -> HomeBackAction.NONE
}

@Composable
internal fun rememberPlatformImeVisible(): Boolean {
    val view = LocalView.current
    var imeVisible by remember(view) {
        mutableStateOf(
            ViewCompat.getRootWindowInsets(view)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        )
    }

    DisposableEffect(view) {
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            imeVisible = ViewCompat.getRootWindowInsets(view)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        view.viewTreeObserver.addOnGlobalLayoutListener(listener)
        onDispose {
            if (view.viewTreeObserver.isAlive) {
                view.viewTreeObserver.removeOnGlobalLayoutListener(listener)
            }
        }
    }

    return imeVisible
}
