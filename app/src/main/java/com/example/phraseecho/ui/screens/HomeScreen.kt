package com.example.phraseecho.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.model.RecordingState
import com.example.phraseecho.ui.components.AppToastHost
import com.example.phraseecho.ui.components.CategorySelectionDialog
import com.example.phraseecho.ui.components.HomeComposer
import com.example.phraseecho.ui.components.HomeTopBar
import com.example.phraseecho.ui.components.LibraryListContent
import com.example.phraseecho.ui.components.LibrarySelectionBottomBar
import com.example.phraseecho.ui.components.MainBottomBar
import com.example.phraseecho.ui.components.RecordingFeedback
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.ui.viewmodel.AddEntryViewModel
import com.example.phraseecho.ui.viewmodel.LibraryViewModel
import kotlinx.coroutines.launch

/**
 * The single page shell for the complete Library and the Add composer.
 *
 * Both view models are resolved from this composable's NavBackStackEntry. No
 * Home-specific business state is introduced; the booleans below only control
 * which page controls are visible.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigateToReview: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    addEntryViewModel: AddEntryViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = androidx.compose.ui.platform.LocalDensity.current

    val searchQuery by libraryViewModel.searchQuery.collectAsStateWithLifecycle()
    val selectionMode by libraryViewModel.selectionMode.collectAsStateWithLifecycle()
    val selectedIds by libraryViewModel.selectedIds.collectAsStateWithLifecycle()
    val selectionBusy by libraryViewModel.selectionBusy.collectAsStateWithLifecycle()
    val selectedCategoryId by libraryViewModel.selectedCategoryId.collectAsStateWithLifecycle()
    val currentFilter by libraryViewModel.filter.collectAsStateWithLifecycle()
    val selectedType by libraryViewModel.selectedType.collectAsStateWithLifecycle()
    val categories by libraryViewModel.categories.collectAsStateWithLifecycle()
    val categoryCounts by libraryViewModel.categoryCounts.collectAsStateWithLifecycle()
    val typeCounts by libraryViewModel.typeCounts.collectAsStateWithLifecycle()
    val progressCounts by libraryViewModel.progressCounts.collectAsStateWithLifecycle()

    val recognizedText by addEntryViewModel.recognizedText.collectAsStateWithLifecycle()
    val translatedText by addEntryViewModel.translatedText.collectAsStateWithLifecycle()
    val duplicateReviewCount by addEntryViewModel.duplicateReviewCount.collectAsStateWithLifecycle()
    val aiFeedbackInfo by addEntryViewModel.aiFeedbackInfo.collectAsStateWithLifecycle()
    val modelStatus by addEntryViewModel.modelDownloadStatus.collectAsStateWithLifecycle()
    val isTranslating by addEntryViewModel.isTranslating.collectAsStateWithLifecycle()
    val isAiEnabled by addEntryViewModel.isAiEnabled.collectAsStateWithLifecycle()
    val currentCategory by addEntryViewModel.currentCategory.collectAsStateWithLifecycle()
    val addCategories by addEntryViewModel.categories.collectAsStateWithLifecycle()
    val addCategoryCounts by addEntryViewModel.categoryCounts.collectAsStateWithLifecycle()
    val categoryDeletionImpact by addEntryViewModel.categoryDeletionImpact.collectAsStateWithLifecycle()
    val categorySnackbarMessage by addEntryViewModel.snackbarMessage.collectAsStateWithLifecycle()
    val isSaving by addEntryViewModel.isSaving.collectAsStateWithLifecycle()
    val uiLocale = LocalConfiguration.current.locales[0]
    val uiStrings = remember(uiLocale) { UiStrings.forLocale(uiLocale) }
    val currentCategoryName = when {
        selectedCategoryId == null -> uiStrings.filterAll
        categories.find { it.id == selectedCategoryId }?.isDefault == 1 -> uiStrings.categoryGeneral
        else -> categories.find { it.id == selectedCategoryId }?.name ?: uiStrings.filterAll
    }
    val recordingState by addEntryViewModel.recordingState.collectAsStateWithLifecycle()
    val groqEnabled by addEntryViewModel.groqEnabled.collectAsStateWithLifecycle()
    val isGroqAvailable by addEntryViewModel.isGroqAvailable.collectAsStateWithLifecycle()

    val recordingBusy = recordingState is RecordingState.Recording ||
        recordingState is RecordingState.Processing
    val hasDraft = recognizedText.isNotBlank() || translatedText.isNotBlank()
    val groqPressEnabled = groqEnabled && isGroqAvailable

    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var filterExpanded by rememberSaveable { mutableStateOf(false) }
    var composerExpanded by rememberSaveable { mutableStateOf(false) }
    var wasSelectionMode by remember { mutableStateOf(false) }
    var wasImeVisible by remember { mutableStateOf(false) }
    var showPermissionRationale by rememberSaveable { mutableStateOf(false) }
    var showCategorySheet by rememberSaveable { mutableStateOf(false) }
    var showMoveDialog by rememberSaveable { mutableStateOf(false) }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var browseTrailingAction by remember {
        mutableStateOf(HomeBrowseTrailingAction.REVIEW)
    }
    val searchFocusRequester = remember { FocusRequester() }
    val composerFocusRequester = remember { FocusRequester() }
    val snackbarHostState = remember { SnackbarHostState() }

    val clearFocusAndKeyboard = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    val showToast = { message: String ->
        scope.launch {
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short
            )
        }
    }

    val recordPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            // The initiating press has already ended while the permission dialog was up.
            showToast(uiStrings.permissionGrantedHint)
        } else {
            showPermissionRationale = true
        }
    }

    val systemSpeechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            if (!matches.isNullOrEmpty()) {
                addEntryViewModel.handleSystemSpeechResult(matches[0])
            } else {
                addEntryViewModel.handleSystemSpeechError(uiStrings.systemSpeechNoResult)
            }
        } else {
            addEntryViewModel.handleSystemSpeechError(uiStrings.systemSpeechCancelled)
        }
    }

    val triggerSystemSpeechPicker by addEntryViewModel.triggerSystemSpeechPicker
        .collectAsStateWithLifecycle()
    LaunchedEffect(triggerSystemSpeechPicker, addEntryViewModel.currentLanguage, uiStrings) {
        if (!triggerSystemSpeechPicker) return@LaunchedEffect

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            addEntryViewModel.currentLanguage.value?.code?.let { languageCode ->
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageCode)
            }
            putExtra(RecognizerIntent.EXTRA_PROMPT, uiStrings.systemSpeechClick)
        }
        if (addEntryViewModel.currentLanguage.value == null) {
            addEntryViewModel.onSystemSpeechPickerShown()
            addEntryViewModel.handleSystemSpeechError(uiStrings.settingsLearningLanguageUnavailable)
            return@LaunchedEffect
        }
        try {
            if (intent.resolveActivity(context.packageManager) == null) {
                addEntryViewModel.onSystemSpeechPickerShown()
                addEntryViewModel.handleSystemSpeechError(uiStrings.systemSpeechUnavailable)
            } else {
                systemSpeechLauncher.launch(intent)
                addEntryViewModel.onSystemSpeechPickerShown()
            }
        } catch (_: ActivityNotFoundException) {
            addEntryViewModel.onSystemSpeechPickerShown()
            addEntryViewModel.handleSystemSpeechError(uiStrings.systemSpeechUnavailable)
        } catch (_: SecurityException) {
            addEntryViewModel.onSystemSpeechPickerShown()
            addEntryViewModel.handleSystemSpeechError(uiStrings.systemSpeechUnavailable)
        } catch (_: IllegalStateException) {
            addEntryViewModel.onSystemSpeechPickerShown()
            addEntryViewModel.handleSystemSpeechError(uiStrings.systemSpeechUnavailable)
        }
    }

    LaunchedEffect(searchExpanded) {
        if (searchExpanded && !selectionMode) {
            withFrameNanos { }
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    LaunchedEffect(hasDraft) {
        val decision = resolveHomeComposerOpenDecision(
            hasDraft = hasDraft,
            keyboardRequested = false
        )
        if (decision.showComposer && !selectionMode) composerExpanded = true
    }

    LaunchedEffect(selectionMode) {
        if (selectionMode) {
            searchExpanded = false
            filterExpanded = false
            composerExpanded = false
            clearFocusAndKeyboard()
        } else if (wasSelectionMode) {
            // Search is retained while selecting so the selected IDs match the
            // visible query, then removed once selection has ended. Facets stay.
            libraryViewModel.clearSearchQuery()
        }
        wasSelectionMode = selectionMode
    }

    LaunchedEffect(recordingBusy) {
        if (recordingBusy && selectionMode) libraryViewModel.clearSelection()
    }

    // Match the iOS browse action without restoring either screen's old nested-scroll header logic.
    // While the user is moving through later pages the arrow stays discoverable; after a clear
    // upward browse gesture settles, Review returns even before the list reaches the top.
    LaunchedEffect(listState, density.density) {
        var initialized = false
        var wasScrolling = false
        var previousIndex = 0
        var previousOffset = 0
        var scrollStartIndex = 0
        var scrollStartOffset = 0

        snapshotFlow {
            listOf(
                if (listState.isScrollInProgress) 1 else 0,
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.layoutInfo.visibleItemsInfo.size
            )
        }.collect { snapshot ->
            val isScrolling = snapshot[0] == 1
            val index = snapshot[1]
            val offset = snapshot[2]
            val visibleItemCount = snapshot[3]
            val isBeyondFirstViewport = index >= visibleItemCount.coerceAtLeast(1)

            if (!initialized) {
                browseTrailingAction = homeBrowseTrailingAction(isBeyondFirstViewport)
                initialized = true
                wasScrolling = isScrolling
                previousIndex = index
                previousOffset = offset
                scrollStartIndex = index
                scrollStartOffset = offset
                return@collect
            }

            val positionChanged = index != previousIndex || offset != previousOffset
            if (isScrolling) {
                if (!wasScrolling) {
                    scrollStartIndex = previousIndex
                    scrollStartOffset = previousOffset
                }
                browseTrailingAction = homeBrowseTrailingActionDuringScroll(
                    currentAction = browseTrailingAction,
                    isBeyondFirstViewport = isBeyondFirstViewport,
                    positionChanged = positionChanged
                )
            } else if (wasScrolling) {
                val scrollDeltaDp = when {
                    index > scrollStartIndex -> 64f
                    index < scrollStartIndex -> -64f
                    else -> (offset - scrollStartOffset) / density.density
                }
                browseTrailingAction = homeBrowseTrailingActionAfterScrollEnds(
                    currentAction = browseTrailingAction,
                    isBeyondFirstViewport = isBeyondFirstViewport,
                    scrollDeltaDp = scrollDeltaDp
                )
            } else if (!isBeyondFirstViewport) {
                browseTrailingAction = HomeBrowseTrailingAction.REVIEW
            }

            wasScrolling = isScrolling
            previousIndex = index
            previousOffset = offset
        }
    }

    val latestUiStrings by rememberUpdatedState(uiStrings)
    val latestCategory by rememberUpdatedState(currentCategory)
    val latestHasDraft by rememberUpdatedState(hasDraft)
    LaunchedEffect(addEntryViewModel) {
        addEntryViewModel.uiEvent.collect { event ->
            when (event) {
                is AddEntryViewModel.AddEntryUiEvent.SaveSuccess -> {
                    val category = latestCategory
                    val categoryName = if (category?.isDefault == 1 || category == null) {
                        latestUiStrings.categoryGeneral
                    } else {
                        category.name
                    }
                    clearFocusAndKeyboard()
                    composerExpanded = false
                    listState.requestScrollToItem(0)
                    snackbarHostState.showSnackbar(
                        message = "${latestUiStrings.inputSavedTo}$categoryName",
                        duration = SnackbarDuration.Short
                    )
                }

                is AddEntryViewModel.AddEntryUiEvent.SaveError -> {
                    snackbarHostState.showSnackbar(
                        message = event.message,
                        duration = SnackbarDuration.Short
                    )
                }

                is AddEntryViewModel.AddEntryUiEvent.RecordingError -> {
                    if (shouldCollapseComposerAfterRecordingError(latestHasDraft)) {
                        composerExpanded = false
                        clearFocusAndKeyboard()
                    }
                    snackbarHostState.showSnackbar(
                        message = event.message,
                        duration = SnackbarDuration.Short
                    )
                }
            }
        }
    }

    LaunchedEffect(categorySnackbarMessage) {
        categorySnackbarMessage?.let { message ->
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short
            )
            addEntryViewModel.clearSnackbarMessage()
        }
    }

    LaunchedEffect(recordingState) {
        when {
            recordingState is RecordingState.Recording -> {
                composerExpanded = resolveHomeRecordingComposerOpenDecision().showComposer
            }

            shouldCollapseComposerAfterRecording(recordingState, hasDraft) -> {
                composerExpanded = false
                clearFocusAndKeyboard()
            }
        }
    }

    val imeVisible = rememberPlatformImeVisible()
    LaunchedEffect(imeVisible, hasDraft, recordingBusy) {
        if (
            shouldCollapseEmptyHomeComposer(
                wasImeVisible = wasImeVisible,
                imeVisible = imeVisible,
                hasDraft = hasDraft,
                recordingBusy = recordingBusy
            )
        ) {
            composerExpanded = false
        }
        wasImeVisible = imeVisible
    }
    val backAction = resolveHomeBackAction(
        imeVisible = imeVisible,
        selectionMode = selectionMode,
        searchExpanded = searchExpanded,
        filterExpanded = filterExpanded,
        hasDraft = hasDraft
    )
    BackHandler(enabled = backAction != HomeBackAction.NONE) {
        when (backAction) {
            HomeBackAction.DISMISS_IME -> clearFocusAndKeyboard()
            HomeBackAction.EXIT_SELECTION -> libraryViewModel.clearSelection()
            HomeBackAction.CLOSE_SEARCH -> {
                searchExpanded = false
                libraryViewModel.clearSearchQuery()
                clearFocusAndKeyboard()
            }

            HomeBackAction.CLOSE_FILTER -> {
                filterExpanded = false
                clearFocusAndKeyboard()
            }

            HomeBackAction.CLEAR_DRAFT -> {
                addEntryViewModel.onTextChanged("")
                addEntryViewModel.clearTranslation()
                composerExpanded = false
                clearFocusAndKeyboard()
            }

            HomeBackAction.NONE -> Unit
        }
    }

    val topBarMode = resolveHomeTopBarMode(
        selectionMode = selectionMode,
        searchExpanded = searchExpanded,
        filterExpanded = filterExpanded
    )
    val bottomBarMode = resolveHomeBottomBarMode(
        selectionMode = selectionMode,
        // Keep the action row composed during a Groq hold so its pointer gesture
        // can receive the release event. Processing may replace the row.
        recordingBusy = recordingState is RecordingState.Processing,
        hasDraft = hasDraft || composerExpanded
    )
    val showScrollToTop = browseTrailingAction == HomeBrowseTrailingAction.SCROLL_TO_TOP
    val navigationBarBottomPadding =
        (WindowInsets.navigationBars.getBottom(density) / density.density).dp
    val showFloatingBrowseBar = shouldShowFloatingHomeActionBar(
        bottomBarMode = bottomBarMode,
        imeVisible = imeVisible,
        isRecording = recordingState is RecordingState.Recording,
        recognitionProcessing = recordingState is RecordingState.Processing
    )

    val homeActionBar: @Composable (Modifier) -> Unit = { barModifier ->
        val isCancelling =
            (recordingState as? RecordingState.Recording)?.isCancelling == true
        MainBottomBar(
            uiStrings = uiStrings,
            isTextEmpty = !hasDraft,
            isSaving = isSaving,
            isRecording = recordingState is RecordingState.Recording,
            groqPressEnabled = groqPressEnabled,
            isCancelling = isCancelling,
            onCancellingChanged = addEntryViewModel::onRecordingCancelling,
            onSystemSpeechClick = addEntryViewModel::startSystemSpeechRecognition,
            onRecordStart = {
                if (
                    ContextCompat.checkSelfPermission(
                        context,
                        android.Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    addEntryViewModel.startWhisperRecording()
                } else {
                    recordPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                }
            },
            onRecordStop = addEntryViewModel::stopWhisperRecording,
            onRecordCancel = addEntryViewModel::cancelWhisperRecording,
            onPlayClick = { addEntryViewModel.speakText(recognizedText) },
            onKeyboardClick = {
                val decision = resolveHomeComposerOpenDecision(
                    hasDraft = hasDraft,
                    keyboardRequested = true
                )
                composerExpanded = decision.showComposer
                if (decision.requestFocus && !selectionMode) {
                    scope.launch {
                        withFrameNanos { }
                        composerFocusRequester.requestFocus()
                        keyboardController?.show()
                    }
                }
            },
            onSaveClick = {
                if (recognizedText.isNotBlank() && !isSaving) {
                    val categoryName = currentCategory?.name ?: uiStrings.categoryGeneral
                    addEntryViewModel.saveEntry(
                        recognizedText,
                        categoryName,
                        translatedText
                    )
                }
            },
            onReviewClick = onNavigateToReview,
            showScrollToTop = showScrollToTop,
            onScrollToTop = {
                scope.launch { listState.animateScrollToItem(0) }
            },
            modifier = barModifier
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val colors = PhraseEchoColors.current
        Scaffold(
            modifier = Modifier.imePadding(),
            containerColor = colors.background,
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                when (bottomBarMode) {
                    HomeBottomBarMode.SELECTION -> {
                        LibrarySelectionBottomBar(
                            uiStrings = uiStrings,
                            onSelectAll = libraryViewModel::selectAll,
                            onInvertSelection = libraryViewModel::invertSelection,
                            onMove = { if (!selectionBusy) showMoveDialog = true },
                            onDelete = {
                                if (!selectionBusy) libraryViewModel.deleteSelectedEntries()
                            },
                            actionsEnabled = !selectionBusy,
                            modifier = Modifier
                                .navigationBarsPadding()
                        )
                    }

                    HomeBottomBarMode.RECORDING,
                    HomeBottomBarMode.BROWSE -> Unit

                    HomeBottomBarMode.DRAFT -> {
                        Column(
                            modifier = Modifier
                                .navigationBarsPadding(),
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            if (
                                shouldShowHomeComposer(
                                    composerExpanded = composerExpanded,
                                    hasDraft = hasDraft,
                                    selectionMode = selectionMode,
                                    searchExpanded = searchExpanded,
                                    filterExpanded = filterExpanded
                                )
                            ) {
                                HomeComposer(
                                    recognizedText = recognizedText,
                                    translatedText = translatedText,
                                    duplicateReviewCount = duplicateReviewCount,
                                    aiFeedbackInfo = aiFeedbackInfo,
                                    modelStatus = modelStatus,
                                    isTranslating = isTranslating,
                                    isAiEnabled = isAiEnabled,
                                    currentCategory = currentCategory,
                                    focusRequester = composerFocusRequester,
                                    onValueChange = { addEntryViewModel.onTextChanged(it.take(500)) },
                                    onClear = {
                                        addEntryViewModel.onTextChanged("")
                                        addEntryViewModel.clearTranslation()
                                        composerExpanded = false
                                        clearFocusAndKeyboard()
                                    },
                                    onTranslationChange = addEntryViewModel::updateManualTranslation,
                                    onImeDone = {
                                        clearFocusAndKeyboard()
                                        if (!hasDraft) composerExpanded = false
                                    },
                                    onManualAnalyze = addEntryViewModel::onManualAnalyzeClicked,
                                    onCategoryClick = { showCategorySheet = true },
                                    uiStrings = uiStrings,
                                    isRecognizing = recordingState is RecordingState.Processing
                                )
                            }
                            if (
                                shouldReserveHomeActionBarSpace(
                                    imeVisible = imeVisible,
                                    isRecording = recordingState is RecordingState.Recording,
                                    recognitionProcessing = recordingState is RecordingState.Processing
                                )
                            ) {
                                Spacer(Modifier.height(78.dp))
                            }
                        }
                    }
                }
            },
            snackbarHost = {
                AppToastHost(
                    hostState = snackbarHostState,
                    bottomPadding = if (showFloatingBrowseBar) 78.dp else 8.dp
                )
            }
        ) { paddingValues ->
            LibraryListContent(
                viewModel = libraryViewModel,
                listState = listState,
                snackbarHostState = snackbarHostState,
                userScrollEnabled = !recordingBusy,
                interactionsEnabled = !recordingBusy,
                contentPadding = homeListContentPadding(
                    showFloatingBrowseBar = showFloatingBrowseBar,
                    navigationBarBottomPadding = navigationBarBottomPadding
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
        }

        HomeTopBar(
            mode = topBarMode,
            selectedCount = selectedIds.size,
            searchQuery = searchQuery,
            searchFocusRequester = searchFocusRequester,
            categories = categories,
            selectedCategoryId = selectedCategoryId,
            categoryCounts = categoryCounts,
            currentFilter = currentFilter,
            progressCounts = progressCounts,
            selectedType = selectedType,
            typeCounts = typeCounts,
            currentCategoryName = currentCategoryName,
            uiStrings = uiStrings,
            onSearchQueryChange = libraryViewModel::updateSearchQuery,
            onFilterSelected = libraryViewModel::updateFilter,
            onTypeSelected = libraryViewModel::selectType,
            onCategorySelected = libraryViewModel::selectCategory,
            onSearchOpen = {
                filterExpanded = false
                searchExpanded = true
                composerExpanded = false
                clearFocusAndKeyboard()
            },
            onSearchClose = {
                searchExpanded = false
                libraryViewModel.clearSearchQuery()
                clearFocusAndKeyboard()
            },
            onFilterOpen = {
                searchExpanded = false
                filterExpanded = true
                composerExpanded = false
                clearFocusAndKeyboard()
            },
            onFilterClose = {
                filterExpanded = false
                clearFocusAndKeyboard()
            },
            onResetFilters = libraryViewModel::resetFacetFilters,
            onSettings = onNavigateToSettings,
            onCancelSelection = libraryViewModel::clearSelection,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        if (showFloatingBrowseBar) {
            HomeFloatingActionBarContainer(
                modifier = Modifier.align(Alignment.BottomCenter),
                content = homeActionBar
            )
        }

        RecordingFeedback(
            recordingState = recordingState,
            uiStrings = uiStrings,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )

        if (showCategorySheet && !selectionMode) {
            HomeCategorySelectorModal(
                categories = addCategories,
                categoryCounts = addCategoryCounts,
                selectedCategoryId = currentCategory?.id,
                uiStrings = uiStrings,
                onSelect = { category ->
                    addEntryViewModel.selectCategory(category)
                    val displayName = if (category.isDefault == 1) {
                        uiStrings.categoryGeneral
                    } else {
                        category.name
                    }
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            message = uiStrings.inputWillSaveToFormat.format(displayName),
                            duration = SnackbarDuration.Short
                        )
                    }
                    showCategorySheet = false
                },
                onCreate = { name ->
                    addEntryViewModel.createCategory(name)
                    showToast("${uiStrings.categoryCreated}: $name")
                },
                onDelete = { category ->
                    addEntryViewModel.prepareCategoryDeletion(category)
                },
                onUpdate = { category, newName ->
                    addEntryViewModel.updateCategory(category, newName)
                    val displayName = if (category.isDefault == 1) {
                        uiStrings.categoryGeneral
                    } else {
                        newName
                    }
                    showToast("${uiStrings.categoryUpdated}: $displayName")
                },
                onDismiss = { showCategorySheet = false }
            )
        }

        if (showPermissionRationale) {
            HomePermissionRationaleDialog(
                uiStrings = uiStrings,
                onDismiss = { showPermissionRationale = false }
            )
        }

        categoryDeletionImpact?.let { impact ->
            HomeCategoryDeletionDialog(
                impact = impact,
                uiLocale = uiLocale,
                uiStrings = uiStrings,
                onConfirmDelete = { category, displayName ->
                    addEntryViewModel.deleteCategory(category)
                    showToast("${uiStrings.categoryDeleted}: $displayName")
                    addEntryViewModel.clearCategoryDeletionImpact()
                },
                onDismiss = { addEntryViewModel.clearCategoryDeletionImpact() }
            )
        }

        if (showMoveDialog && selectionMode) {
            CategorySelectionDialog(
                categories = categories,
                categoryCounts = addCategoryCounts,
                uiStrings = uiStrings,
                onCategorySelected = { categoryId ->
                    libraryViewModel.moveSelectedEntries(categoryId)
                    showMoveDialog = false
                },
                onDismiss = { showMoveDialog = false }
            )
        }
    }
}
