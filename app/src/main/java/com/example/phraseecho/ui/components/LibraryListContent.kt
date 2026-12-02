package com.example.phraseecho.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.model.LibraryFilter
import com.example.phraseecho.domain.model.LibraryUiEvent
import com.example.phraseecho.ui.viewmodel.LibraryViewModel
import com.example.phraseecho.ui.theme.PhraseEchoColors
import kotlinx.coroutines.flow.flowOf

internal fun shouldShowStandaloneDeleteSuccess(hasPendingUndo: Boolean): Boolean =
    !hasPendingUndo

/**
 * Page-less Library body.
 *
 * The caller supplies the page's list and snackbar hosts. Local state is
 * limited to row interaction details; query, selection, and paging state
 * remain owned by [LibraryViewModel].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryListContent(
    viewModel: LibraryViewModel,
    listState: LazyListState,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    userScrollEnabled: Boolean = true,
    interactionsEnabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val colors = PhraseEchoColors.current
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val libraryQuery by viewModel.libraryQuery.collectAsStateWithLifecycle()
    val pagingItems = viewModel.pagingData.collectAsLazyPagingItems()
    val selectionMode by viewModel.selectionMode.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedIds.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val pendingRetrainEntryId by viewModel.pendingRetrainEntryId.collectAsStateWithLifecycle()
    val uiStrings = UiStrings.forLocale(androidx.compose.ui.platform.LocalConfiguration.current.locales[0])
    val latestUiStrings by rememberUpdatedState(uiStrings)

    DisposableEffect(viewModel) {
        onDispose { viewModel.flushPendingRetrain() }
    }
    val currentLanguageName = SupportedLanguage
        .fromCode(libraryQuery.languageCode)
        ?.displayName(androidx.compose.ui.platform.LocalConfiguration.current.locales[0])
    val hasActiveFilters = libraryQuery.categoryId != null ||
        libraryQuery.type != null ||
        libraryQuery.filter != LibraryFilter.ALL
    val hasActiveLibraryQuery = searchQuery.isNotBlank() || hasActiveFilters

    // A query transition means the result set changed. Room invalidation alone
    // must leave the user's current list position intact.
    LaunchedEffect(libraryQuery) {
        listState.scrollToItem(0)
    }

    var deletedEntry by remember { mutableStateOf<Entry?>(null) }
    var revealedEntryId by remember { mutableStateOf<Long?>(null) }

    // Library events use the page's single SnackbarHostState. The host itself
    // remains outside this page-less content so Home can reuse it.
    LaunchedEffect(viewModel) {
        viewModel.uiEvent.collect { event ->
            when (event) {
                is LibraryUiEvent.DeleteSuccess -> {
                    val entryForUndo = deletedEntry
                    if (shouldShowStandaloneDeleteSuccess(hasPendingUndo = entryForUndo != null)) {
                        snackbarHostState.showSnackbar(latestUiStrings.actionDeleteSuccess)
                    } else {
                        val result = snackbarHostState.showSnackbar(
                            message = latestUiStrings.libraryDeletedHint,
                            actionLabel = latestUiStrings.libraryUndo,
                            duration = SnackbarDuration.Short
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            entryForUndo?.let(viewModel::restoreEntry)
                        }
                        deletedEntry = null
                    }
                }
                is LibraryUiEvent.DeleteError -> {
                    snackbarHostState.showSnackbar(event.message)
                    deletedEntry = null
                }
                is LibraryUiEvent.UpdateSuccess -> snackbarHostState.showSnackbar(latestUiStrings.actionUpdateSuccess)
                is LibraryUiEvent.UpdateError -> snackbarHostState.showSnackbar(event.message)
                is LibraryUiEvent.RestoreSuccess -> snackbarHostState.showSnackbar(latestUiStrings.actionRestoreSuccess)
                is LibraryUiEvent.RestoreError -> snackbarHostState.showSnackbar(event.message)
                is LibraryUiEvent.BatchDeleteSuccess -> snackbarHostState.showSnackbar(
                    latestUiStrings.libraryDeletedCountFormat.format(event.count)
                )
                is LibraryUiEvent.BatchDeleteError -> snackbarHostState.showSnackbar(
                    event.message
                )
                is LibraryUiEvent.MoveSuccess -> snackbarHostState.showSnackbar(
                    latestUiStrings.libraryMovedCountFormat.format(event.count, event.categoryName)
                )
                is LibraryUiEvent.MoveError -> snackbarHostState.showSnackbar(
                    event.message
                )
                is LibraryUiEvent.SpeakError -> snackbarHostState.showSnackbar(event.message)
                is LibraryUiEvent.RetrainError -> snackbarHostState.showSnackbar(event.message)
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
                viewModel.undoRetrain()
            }
        } else {
            snackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showBottomSheet by remember { mutableStateOf(false) }
    var selectedEntryId by remember { mutableStateOf<Long?>(null) }
    val selectedEntryFlow = remember(selectedEntryId) {
        selectedEntryId?.let(viewModel::observeEntry) ?: flowOf<Entry?>(null)
    }
    val selectedEntry by selectedEntryFlow.collectAsStateWithLifecycle(initialValue = null)

    Box(modifier = modifier.fillMaxSize()) {
        when (val refreshState = pagingItems.loadState.refresh) {
            is LoadState.Loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            is LoadState.Error -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(uiStrings.libraryLoadError)
                        TextButton(onClick = pagingItems::retry) {
                            Text(uiStrings.retry)
                        }
                    }
                }
            }

            is LoadState.NotLoading -> {
                if (pagingItems.itemCount == 0) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 24.dp)
                        ) {
                            Text(
                                text = if (hasActiveLibraryQuery) {
                                    uiStrings.libraryNoEntriesFound
                                } else {
                                    currentLanguageName?.let {
                                        uiStrings.libraryNoEntriesForLanguageFormat.format(it)
                                    } ?: uiStrings.libraryNoEntriesYet
                                },
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (!hasActiveLibraryQuery && currentLanguageName != null) {
                                Text(
                                    text = uiStrings.libraryEmptyInputHint,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = userScrollEnabled,
                        contentPadding = contentPadding,
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        items(
                            count = pagingItems.itemCount,
                            // Paging-aware keys preserve identity when old pages are dropped.
                            key = pagingItems.itemKey { it.id }
                        ) { index ->
                            val entry = pagingItems[index] ?: return@items
                            SwipeToDismissEntry(
                                entry = entry,
                                uiStrings = uiStrings,
                                isRevealed = revealedEntryId == entry.id,
                                hasRevealedEntry = revealedEntryId != null,
                                onReveal = { if (interactionsEnabled) revealedEntryId = entry.id },
                                onCloseReveal = { if (interactionsEnabled) revealedEntryId = null },
                                selectionMode = selectionMode,
                                isSelected = selectedIds.contains(entry.id),
                                onLongClick = {
                                    if (interactionsEnabled) viewModel.enterSelectionMode(entry.id)
                                },
                                onToggleSelection = {
                                    if (interactionsEnabled) viewModel.toggleSelection(entry.id)
                                },
                                onDelete = {
                                    if (interactionsEnabled) {
                                        deletedEntry = entry
                                        viewModel.deleteEntry(entry)
                                    }
                                },
                                onEdit = {
                                    if (interactionsEnabled) {
                                        selectedEntryId = entry.id
                                        showBottomSheet = true
                                    }
                                },
                                onPlay = { text ->
                                    if (interactionsEnabled) viewModel.speakText(text)
                                },
                                onRetrain = if (entry.isMastered && entry.id != pendingRetrainEntryId) {
                                    { if (interactionsEnabled) viewModel.requestRetrain(entry) }
                                } else {
                                    null
                                }
                            )
                        }

                        when (pagingItems.loadState.append) {
                            is LoadState.Loading -> item {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                }
                            }

                            is LoadState.Error -> item {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    TextButton(onClick = pagingItems::retry) {
                                        Text(uiStrings.libraryLoadError)
                                    }
                                }
                            }

                            is LoadState.NotLoading -> Unit
                        }
                    }
                }
            }
        }

        if (showBottomSheet && selectedEntry != null) {
            ModalBottomSheet(
                onDismissRequest = {
                    showBottomSheet = false
                    selectedEntryId = null
                },
                sheetState = sheetState,
                containerColor = colors.surfaceElevated,
                scrimColor = Color.Black.copy(alpha = 0.32f)
            ) {
                EditEntryBottomSheet(
                    entry = selectedEntry!!,
                    categories = categories,
                    onSave = viewModel::updateEntry,
                    onDelete = {
                        viewModel.deleteEntry(selectedEntry!!)
                        showBottomSheet = false
                        selectedEntryId = null
                    },
                    onDismiss = {
                        showBottomSheet = false
                        selectedEntryId = null
                    },
                    uiStrings = uiStrings,
                    onRetrain = if (selectedEntry!!.isMastered && selectedEntry!!.id != pendingRetrainEntryId) {
                        { viewModel.requestRetrain(selectedEntry!!) }
                    } else {
                        null
                    }
                )
            }
        }
    }
}
