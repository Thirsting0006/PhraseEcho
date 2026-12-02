package com.example.phraseecho.ui.screens

import android.util.Log
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.Icons.Default
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.phraseecho.domain.constants.ReviewTiming
import com.example.phraseecho.domain.constants.TimeConstants
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.phraseecho.ui.components.*
import com.example.phraseecho.ui.viewmodel.ReviewViewModel
import com.example.phraseecho.ui.viewmodel.ReviewMode
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Bedtime
import com.example.phraseecho.domain.model.*
import com.example.phraseecho.domain.logic.*
import androidx.compose.runtime.DisposableEffect
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.Category
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.model.ContextState
import kotlinx.coroutines.delay
import com.example.phraseecho.ui.theme.MutedRed
import com.example.phraseecho.ui.theme.SageGreen
import com.example.phraseecho.ui.theme.CharcoalBlack
import com.example.phraseecho.ui.theme.FlashRed
import com.example.phraseecho.ui.theme.FlashGray
import com.example.phraseecho.ui.theme.FlashGreen
import com.example.phraseecho.ui.theme.SteelGray
import com.example.phraseecho.ui.theme.StructureOnTrack
import com.example.phraseecho.ui.theme.StructureNeedsReview
import com.example.phraseecho.ui.theme.StructureRelearning
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.domain.UiStrings
import androidx.compose.ui.platform.LocalConfiguration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    onNavigateBack: () -> Unit,
    onNavigateToStatistics: () -> Unit,
    viewModel: ReviewViewModel = hiltViewModel()
) {
    val currentEntry by viewModel.currentEntry.collectAsStateWithLifecycle()
    val isRevealed by viewModel.isRevealed.collectAsStateWithLifecycle()
    val isFinished by viewModel.isFinished.collectAsStateWithLifecycle()
    val total by viewModel.totalCount.collectAsStateWithLifecycle()
    val index by viewModel.currentIndex.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val selectedCategoryId by viewModel.selectedCategoryId.collectAsStateWithLifecycle()
    val uiLocale = LocalConfiguration.current.locales[0]
    val uiStrings = UiStrings.forLocale(uiLocale)
    val latestUiStrings by rememberUpdatedState(uiStrings)
    val colors = PhraseEchoColors.current

    // Phase 145: Breakpoint system state
    val hasMoreInDb by viewModel.hasMoreInDb.collectAsStateWithLifecycle()

    // Surrounding context expansion state
    val contextState by viewModel.contextState.collectAsStateWithLifecycle()
    
    // Phase 148.6: Loading state for alpha feedback
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val radioScope by viewModel.radioScope.collectAsStateWithLifecycle()
    val radioEntry by viewModel.radioEntry.collectAsStateWithLifecycle()
    val radioIsPlaying by viewModel.radioIsPlaying.collectAsStateWithLifecycle()
    val radioError by viewModel.radioError.collectAsStateWithLifecycle()
    val pendingRetrainEntryId by viewModel.pendingRetrainEntryId.collectAsStateWithLifecycle()
    val retrainedEntryIds by viewModel.retrainedEntryIds.collectAsStateWithLifecycle()

    // Radio is deliberately foreground-only in this first version. Leaving
    // the review destination always flushes any pending retrain and stops speech.
    DisposableEffect(Unit) {
        onDispose {
            viewModel.flushPendingRetrain()
            viewModel.stopRadio()
        }
    }

    // Edit Sheet state
    var showEditSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    
    // Phase 144.5: Snackbar host state
    val snackbarHostState = remember { SnackbarHostState() }
    
    // Formats a review interval into a human-readable label
    fun formatIntervalForDisplay(intervalMs: Long, uiStrings: UiStrings): String {
        val hours = intervalMs / TimeConstants.HOUR_MS
        val days = hours / 24
        
        return when {
            hours < 4 -> uiStrings.timeLaterToday
            hours < 12 -> uiStrings.timeInHours.format(hours.toInt())
            hours < 24 -> uiStrings.timeTomorrow
            days < 7 -> uiStrings.timeInDays.format(days.toInt())
            days < 14 -> uiStrings.timeInWeeks.format(1)
            days < 21 -> uiStrings.timeInWeeks.format(2)
            days < 28 -> uiStrings.timeInWeeks.format(3)
            else -> uiStrings.timeInDays.format(days.toInt())
        }
    }
    
    // Phase 144.5: Collect UI events
    LaunchedEffect(Unit) {
        viewModel.uiEvent.collect { event ->
            when (event) {
                is com.example.phraseecho.domain.model.ReviewUiEvent.SubmitError -> {
                    snackbarHostState.showSnackbar(event.message)
                }
                is com.example.phraseecho.domain.model.ReviewUiEvent.UpdateSuccess -> {
                    snackbarHostState.showSnackbar(latestUiStrings.actionUpdateSuccess)
                }
                is com.example.phraseecho.domain.model.ReviewUiEvent.UpdateError -> {
                    snackbarHostState.showSnackbar(event.message)
                }
                is com.example.phraseecho.domain.model.ReviewUiEvent.DeleteSuccess -> {
                    snackbarHostState.showSnackbar(latestUiStrings.actionDeleteSuccess)
                }
                is com.example.phraseecho.domain.model.ReviewUiEvent.DeleteError -> {
                    snackbarHostState.showSnackbar(event.message)
                }
                is com.example.phraseecho.domain.model.ReviewUiEvent.SpeakError -> {
                    snackbarHostState.showSnackbar(event.message)
                }
                com.example.phraseecho.domain.model.ReviewUiEvent.SubmitSuccess -> {
                    // Optional feedback on submit success
                }
                // Phase 151: New Toast events
                is com.example.phraseecho.domain.model.ReviewUiEvent.GoodToast -> {
                    val intervalText = formatIntervalForDisplay(event.intervalMs, latestUiStrings)
                    snackbarHostState.showSnackbar(latestUiStrings.toastGoodFormat.format(intervalText))
                }
                is com.example.phraseecho.domain.model.ReviewUiEvent.RetrainError -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    LaunchedEffect(pendingRetrainEntryId) {
        if (pendingRetrainEntryId != null) {
            val result = snackbarHostState.showSnackbar(
                message = latestUiStrings.retrainScheduledHint,
                actionLabel = latestUiStrings.libraryUndo,
                duration = SnackbarDuration.Indefinite
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoRadioRetrain()
            }
        } else {
            snackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    // Phase 129: initTTS removed - TTS now globally managed by TtsManager in MainActivity


    // Phase 130: Removed audio cleanup - TTS now managed globally
    // Phase 130: Removed auto-play on reveal - user controls playback via tap

    // Task 1: Setup Animation State (Moved to ReviewScreen)
    val flashAlpha = remember { Animatable(0f) }
    val flashRadius = remember { Animatable(0f) }
    val defaultFlashColor = MaterialTheme.colorScheme.surfaceVariant
    var flashColor by remember { mutableStateOf(defaultFlashColor) }
    val scope = rememberCoroutineScope()
    
    // Phase 130.6: One-time navigation lock (trust lifecycle to clean up)
    var isNavigating by remember { mutableStateOf(false) }
    
    // Phase 130.11: Ultimate navigation with 16ms frame delay (Grok verified)
    val navigateBack: () -> Unit = {
        if (!isNavigating) {
            isNavigating = true
            Log.d("ReviewScreen", "🚀 Navigation triggered")
            
            // Immediately stop all flash animations (synchronous)
            scope.launch {
                flashAlpha.snapTo(0f)
                flashRadius.snapTo(0f)
            }
            
            // Wait 16ms (one frame @ 60fps) for final frame to complete
            scope.launch {
                delay(16)  // 60fps = 16.67ms/frame, rounded to 16
                onNavigateBack()
                Log.d("ReviewScreen", "🧭 Executed after 16ms frame delay")
            }
        } else {
            Log.w("ReviewScreen", "Navigation blocked - already in progress")
        }
    }

    // Task 2: BackHandler for hardware back button
    BackHandler(enabled = !isNavigating) {
        Log.d("ReviewScreen", "=== BACK BUTTON CLICKED (BackHandler) ===")
        navigateBack()
    }

    fun triggerFlash(color: Color? = null) {
        flashColor = color ?: defaultFlashColor
        scope.launch {
            // Launch concurrent animations
            launch {
                flashAlpha.animateTo(0.5f, tween(80)) // Sharper rise (80ms), boosted intensity (0.5f)
                flashAlpha.animateTo(0f, spring(stiffness = 15f)) // Slow decay
            }
            launch {
                flashRadius.snapTo(0.1f) // Start small (10%)
                flashRadius.animateTo(1.5f, tween(800, easing = LinearOutSlowInEasing)) // Expand to 1.5x
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Task 2: Full-Screen Flash Overlay (Background Layer)
        if (flashAlpha.value > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    flashColor.copy(alpha = flashAlpha.value), // Center
                                    flashColor.copy(alpha = flashAlpha.value * 0.5f), // Middle layer for thickness
                                    Color.Transparent // Edge
                                ),
                                center = Offset(x = size.width / 2f, y = size.height * 0.62f),
                                radius = size.height * flashRadius.value // Dynamic expansion
                            )
                        )
                    }
            )
        }

        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = {
                AppToastHost(
                    hostState = snackbarHostState,
                    // Review actions live inside ReviewCard rather than Scaffold's
                    // bottomBar; keep the toast above them with an extra 10.dp gap.
                    bottomPadding = 200.dp
                )
            },  // Phase 144.5: Snackbar support
            topBar = {
                ReviewTopBar(
                    isNavigating = isNavigating,
                    onNavigateBack = {
                        Log.d("ReviewScreen", "=== BACK BUTTON CLICKED (IconButton) ===")
                        navigateBack()
                    },
                    viewModel = viewModel,
                    selectedCategoryId = selectedCategoryId,
                    categories = categories,
                    uiStrings = uiStrings
                )
            }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .alpha(if (isLoading) 0.6f else 1f)  // Phase 148.6: Loading feedback
        ) {
            ReviewModeSwitcher(
                mode = mode,
                title = uiStrings.reviewTitle,
                radioTitle = uiStrings.radioTitle,
                onModeSelected = viewModel::setMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    mode == ReviewMode.RADIO -> {
                        val currentRadioEntry = radioEntry
                        val canRetrainCurrent = currentRadioEntry != null &&
                            currentRadioEntry.isMastered &&
                            currentRadioEntry.id != pendingRetrainEntryId &&
                            currentRadioEntry.id !in retrainedEntryIds
                        RadioScreenContent(
                            entry = currentRadioEntry,
                            isPlaying = radioIsPlaying,
                            error = radioError,
                            uiStrings = uiStrings,
                            onPrevious = viewModel::radioPrevious,
                            onToggle = viewModel::toggleRadioPlayback,
                            onNext = viewModel::radioNext,
                            scope = radioScope,
                            canRetrainCurrent = canRetrainCurrent,
                            onScopeSelected = viewModel::setRadioScope,
                            onRetrain = { viewModel.requestRadioRetrain(currentRadioEntry) }
                        )
                    }
                    isFinished && !isLoading -> {
                        // State 1: Empty/Finished (only show after loading completes)
                        FinishedState(
                            uiStrings = uiStrings,
                            viewModel = viewModel,
                            onNavigateToStatistics = onNavigateToStatistics,
                            onNavigateBack = navigateBack
                        )
                    }
                    currentEntry != null -> {
                        // State 2: Review Card
                        ReviewCard(
                            entry = currentEntry!!,
                            isRevealed = isRevealed,
                            contextState = contextState,
                            index = index,
                            total = total,
                            onReveal = {
                                // Phase 130.1: Play audio when revealing answer
                                currentEntry?.let { entry ->
                                    viewModel.speakText(entry.text)
                                    Log.d("ReviewScreen", "Playing audio on Show: ${entry.text}")
                                }
                                viewModel.reveal()
                            },
            onForgot = {
                                // Forgot -> submit grade (1), reveal card, and replay current phrase
                                // Use submitReviewAndStay so the user remains on the current card
                                viewModel.submitReviewAndStay(1)
                                triggerFlash(colors.flashRed)
                                viewModel.reveal()
                                currentEntry?.let { entry ->
                                    viewModel.speakText(entry.text)
                                    Log.d("ReviewScreen", "Forgot: flipped to back, playing: ${entry.text}")
                                }
                            },
                            onFuzzy = {
                                // Fuzzy -> submit grade (2), reveal card, and replay current phrase
                                // Use submitReviewAndStay so the user remains on the current card
                                viewModel.submitReviewAndStay(2)
                                triggerFlash(colors.flashGray)
                                viewModel.reveal()
                                currentEntry?.let { entry ->
                                    viewModel.speakText(entry.text)
                                    Log.d("ReviewScreen", "Fuzzy: flipped to back, playing: ${entry.text}")
                                }
                            },
                            onGood = {
                                // Good -> submit grade (3), advance to next card, and auto-play
                                viewModel.submitReview(3, autoPlayNext = true)
                                triggerFlash(colors.flashGreen)
                                Log.d("ReviewScreen", "Got it: submitted, auto-playing next")
                            },
                            onNext = {
                                // Next button on back side -> advance to next card and auto-play
                                viewModel.submitAndNext()
                                Log.d("ReviewScreen", "Next: navigating to next entry with auto-play")
                            },
                            onEdit = { showEditSheet = true },
                            onDelete = {
                                currentEntry?.let { entry ->
                                    viewModel.deleteEntry(entry)
                                    Log.d("ReviewScreen", "Deleted entry: ${entry.id}")
                                }
                            },
                            uiStrings = uiStrings,
                            onStatistics = {
                                Log.d("ReviewScreen", "Navigating to Statistics")
                                onNavigateToStatistics()
                            },
                            onExpandContext = { viewModel.expandContext() },
                            onTriggerFlash = { color ->
                                triggerFlash(color)
                                currentEntry?.let { viewModel.speakText(it.text) }
                            },
                            flashAlphaValue = flashAlpha.value
                        )
                    }
                }
            }
            // The mode switcher is kept in content so the top bar only owns navigation and category actions.
        }



        // Edit Entry Bottom Sheet
        if (showEditSheet && currentEntry != null) {
            ModalBottomSheet(
                onDismissRequest = { showEditSheet = false },
                sheetState = sheetState,
                containerColor = colors.surfaceElevated,
                scrimColor = Color.Black.copy(alpha = 0.32f)
            ) {
                EditEntryBottomSheet(
                    entry = currentEntry!!,
                    categories = categories,
                    onSave = { updatedEntry ->
                        viewModel.updateEntry(updatedEntry)
                        // BottomSheet dismisses automatically after save
                    },
                    onDelete = {
                        viewModel.deleteEntry(currentEntry!!)
                        showEditSheet = false
                    },
                    onDismiss = { showEditSheet = false },
                    uiStrings = uiStrings
                )
            }
        }
    }


    }
}
