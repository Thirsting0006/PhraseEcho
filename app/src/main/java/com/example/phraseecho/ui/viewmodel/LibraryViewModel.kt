package com.example.phraseecho.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.repository.CategoryRepository
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.domain.model.LibraryFilter
import com.example.phraseecho.domain.model.LibraryQuery
import com.example.phraseecho.domain.model.LibraryUiEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import javax.inject.Inject
import java.util.Locale

/** Category count in the current query plus the cross-language total. */
data class CategoryCountInfo(
    val currentCount: Int,
    val globalCount: Int
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val entryRepository: EntryRepository,
    @Suppress("UNUSED_PARAMETER")
    private val userPreferencesRepository: UserPreferencesRepository,
    private val categoryRepository: CategoryRepository,
    private val ttsManager: TtsManager,
    private val languageManager: LanguageManager
) : ViewModel() {

    companion object {
        private const val TAG = "LibraryViewModel"
        private const val DEFAULT_CATEGORY_ID = 1L
        internal const val RETRAIN_UNDO_WINDOW_MS = 5_000L
    }

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedCategoryId = MutableStateFlow<Long?>(null)
    val selectedCategoryId: StateFlow<Long?> = _selectedCategoryId.asStateFlow()

    private val _filter = MutableStateFlow(LibraryFilter.ALL)
    val filter: StateFlow<LibraryFilter> = _filter.asStateFlow()

    private val _selectedType = MutableStateFlow<EntryType?>(null)
    val selectedType: StateFlow<EntryType?> = _selectedType.asStateFlow()

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private val debouncedSearchQuery = _searchQuery
        .debounce(300L)
        .distinctUntilChanged()

    /** One source of truth for all Library reads and count queries. */
    val libraryQuery: StateFlow<LibraryQuery> = combine(
        languageManager.currentLanguage,
        debouncedSearchQuery,
        _selectedCategoryId,
        _selectedType,
        _filter
        ) { language, search, categoryId, type, filter ->
            LibraryQuery(
            languageCode = language?.code.orEmpty(),
            searchQuery = search,
            categoryId = categoryId,
            type = type,
            filter = filter
        )
    }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            LibraryQuery(languageCode = languageManager.currentLanguage.value?.code.orEmpty())
        )

    /** Paging data remains the only long-lived Entry collection in Library. */
    val pagingData: Flow<PagingData<Entry>> = libraryQuery
        .flatMapLatest(entryRepository::getLibraryEntries)
        .cachedIn(viewModelScope)

    /** Category counts exclude category while retaining search/type/progress. */
    val categoryCounts: StateFlow<Map<Long, CategoryCountInfo>> = libraryQuery
        .flatMapLatest { query ->
            entryRepository.getLibraryCategoryCounts(query).map { current ->
                current.mapValues { (_, count) ->
                    CategoryCountInfo(currentCount = count, globalCount = 0)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Type counts exclude type while retaining language/search/category/progress. */
    val typeCounts: StateFlow<Map<EntryType, Int>> = libraryQuery
        .flatMapLatest(entryRepository::getLibraryTypeCounts)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Progress counts exclude progress while retaining language/search/category/type. */
    val progressCounts: StateFlow<Map<LibraryFilter, Int>> = libraryQuery
        .flatMapLatest(entryRepository::getLibraryProgressCounts)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode.asStateFlow()

    private val _selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedIds: StateFlow<Set<Long>> = _selectedIds.asStateFlow()

    private val _selectionBusy = MutableStateFlow(false)
    val selectionBusy: StateFlow<Boolean> = _selectionBusy.asStateFlow()
    private var selectionQueryJob: Job? = null
    private var selectionQueryGeneration = 0L

    private val _isUpdating = MutableStateFlow(false)
    private val _isDeleting = MutableStateFlow(false)
    private val _pendingRetrainEntryId = MutableStateFlow<Long?>(null)
    val pendingRetrainEntryId: StateFlow<Long?> = _pendingRetrainEntryId.asStateFlow()
    private var retrainJob: Job? = null
    private var pendingRetrainLanguageCode: String = ""

    private val _uiEvent = MutableSharedFlow<LibraryUiEvent>()
    val uiEvent: SharedFlow<LibraryUiEvent> = _uiEvent.asSharedFlow()

    val categories: StateFlow<List<Category>> = categoryRepository.getAllCategories()
        .onEach { categories ->
            // The initial empty emission is not authoritative. Once the database
            // has exposed its default category, an absent selected ID means the
            // Library query must return to the unfiltered category view.
            if (categories.any { it.id == DEFAULT_CATEGORY_ID }) {
                val selectedId = _selectedCategoryId.value
                if (selectedId != null && categories.none { it.id == selectedId }) {
                    _selectedCategoryId.value = null
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateFilter(filter: LibraryFilter) {
        _filter.value = filter
    }

    fun selectCategory(categoryId: Long?) {
        _selectedCategoryId.value = categoryId
    }

    fun selectType(type: EntryType?) {
        _selectedType.value = type
    }

    /** Clear only the text search while keeping category/type/progress facets. */
    fun clearSearchQuery() {
        _searchQuery.value = ""
    }

    /** Reset category, type and progress facets without changing text search. */
    fun resetFacetFilters() {
        _selectedCategoryId.value = null
        _filter.value = LibraryFilter.ALL
        _selectedType.value = null
    }

    fun speakText(text: String) {
        viewModelScope.launch {
            ttsManager.speak(text).exceptionOrNull()?.let {
                _uiEvent.emit(
                    LibraryUiEvent.SpeakError(
                        UiStrings.forLocale(Locale.getDefault()).actionSpeakErrorFormat.format(it.message.orEmpty())
                    )
                )
            }
        }
    }

    /** Observe an edit target by ID, independent of Paging page eviction. */
    fun observeEntry(id: Long): Flow<Entry?> = entryRepository.observeEntry(id)

    fun deleteEntry(entry: Entry) {
        if (_isDeleting.value) {
            Log.w(TAG, "Delete in progress, ignoring")
            return
        }
        viewModelScope.launch {
            try {
                _isDeleting.value = true
                entryRepository.delete(entry.id)
                _uiEvent.emit(LibraryUiEvent.DeleteSuccess)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to delete entry", e)
                _uiEvent.emit(
                    LibraryUiEvent.DeleteError(
                        UiStrings.forLocale(Locale.getDefault()).actionDeleteErrorFormat.format(e.message.orEmpty())
                    )
                )
            } finally {
                _isDeleting.value = false
            }
        }
    }

    suspend fun updateEntry(entry: Entry) {
        if (_isUpdating.value) {
            Log.w(TAG, "Update in progress, ignoring")
            return
        }
        try {
            _isUpdating.value = true
            entryRepository.updateEditableFields(entry)
            _uiEvent.emit(LibraryUiEvent.UpdateSuccess)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update entry", e)
            _uiEvent.emit(
                LibraryUiEvent.UpdateError(
                    UiStrings.forLocale(Locale.getDefault()).actionUpdateErrorFormat.format(e.message.orEmpty())
                )
            )
        } finally {
            _isUpdating.value = false
        }
    }

    fun restoreEntry(entry: Entry) {
        viewModelScope.launch {
            try {
                entryRepository.restore(entry)
                _uiEvent.emit(LibraryUiEvent.RestoreSuccess)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to restore entry", e)
                _uiEvent.emit(
                    LibraryUiEvent.RestoreError(
                        UiStrings.forLocale(Locale.getDefault()).actionRestoreErrorFormat.format(e.message.orEmpty())
                    )
                )
            }
        }
    }

    /**
     * EchoFlow v5.3: Request retraining for a completed entry from Library with
     * a ~5-second undo window. No DB write occurs until the undo window expires,
     * another entry is retrained, or the screen is left.
     */
    fun requestRetrain(entry: Entry) {
        if (!entry.isMastered || entry.id == _pendingRetrainEntryId.value) return
        val currentLangCode = languageManager.currentLanguage.value?.code.orEmpty()
        if (currentLangCode.isBlank()) {
            viewModelScope.launch {
                _uiEvent.emit(
                    LibraryUiEvent.RetrainError(
                        UiStrings.forLocale(Locale.getDefault()).retrainUnavailable
                    )
                )
            }
            return
        }
        val previousPendingId = _pendingRetrainEntryId.value
        val previousLangCode = pendingRetrainLanguageCode
        retrainJob?.cancel()
        if (previousPendingId != null && previousPendingId != entry.id) {
            viewModelScope.launch {
                executeRetrainCommit(previousPendingId, previousLangCode)
            }
        }
        _pendingRetrainEntryId.value = entry.id
        pendingRetrainLanguageCode = currentLangCode
        val targetId = entry.id
        retrainJob = viewModelScope.launch {
            kotlinx.coroutines.delay(RETRAIN_UNDO_WINDOW_MS)
            commitPendingRetrain(targetId, currentLangCode)
        }
    }

    /** Cancel the pending Library retrain within the undo window without writing to DB. */
    fun undoRetrain() {
        retrainJob?.cancel()
        retrainJob = null
        _pendingRetrainEntryId.value = null
        pendingRetrainLanguageCode = ""
    }

    /** Commit any pending Library retrain immediately when leaving the screen. */
    fun flushPendingRetrain() {
        val pendingId = _pendingRetrainEntryId.value ?: return
        val langCode = pendingRetrainLanguageCode
        retrainJob?.cancel()
        retrainJob = null
        _pendingRetrainEntryId.value = null
        pendingRetrainLanguageCode = ""
        viewModelScope.launch {
            executeRetrainCommit(pendingId, langCode)
        }
    }

    private suspend fun commitPendingRetrain(entryId: Long, expectedLanguageCode: String) {
        if (_pendingRetrainEntryId.value != entryId) return
        _pendingRetrainEntryId.value = null
        pendingRetrainLanguageCode = ""
        retrainJob = null
        executeRetrainCommit(entryId, expectedLanguageCode)
    }

    private suspend fun executeRetrainCommit(entryId: Long, expectedLanguageCode: String) {
        try {
            when (entryRepository.retrainCompletedEntry(entryId, expectedLanguageCode)) {
                is EntryRepository.RetrainResult.Success -> Unit
                EntryRepository.RetrainResult.NotFound,
                EntryRepository.RetrainResult.LanguageMismatch,
                EntryRepository.RetrainResult.NotMastered -> {
                    _uiEvent.emit(
                        LibraryUiEvent.RetrainError(
                            UiStrings.forLocale(Locale.getDefault()).retrainUnavailable
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to retrain entry $entryId", e)
            _uiEvent.emit(
                LibraryUiEvent.RetrainError(
                    UiStrings.forLocale(Locale.getDefault())
                        .retrainErrorFormat
                        .format(e.message.orEmpty())
                )
            )
        }
    }

    // ========== Selection and batch operations ==========

    fun enterSelectionMode(id: Long) {
        cancelSelectionQuery()
        _selectionMode.value = true
        _selectedIds.value = setOf(id)
    }

    fun toggleSelection(id: Long) {
        _selectedIds.value = if (id in _selectedIds.value) {
            _selectedIds.value - id
        } else {
            _selectedIds.value + id
        }
        if (_selectedIds.value.isEmpty()) clearSelection()
    }

    /** Select every matching ID, not just IDs in the currently loaded pages. */
    fun selectAll() {
        startSelectionQuery("select all") { ids ->
            if (ids.isEmpty()) {
                _selectionMode.value = false
                _selectedIds.value = emptySet()
            } else {
                _selectedIds.value = ids
                _selectionMode.value = true
            }
        }
    }

    /** Invert selection within the complete current result. */
    fun invertSelection() {
        startSelectionQuery("invert selection") { resultIds ->
            val inverted = resultIds - _selectedIds.value
            if (inverted.isEmpty()) {
                _selectionMode.value = false
                _selectedIds.value = emptySet()
            } else {
                _selectedIds.value = inverted
                _selectionMode.value = true
            }
        }
    }

    fun clearSelection() {
        cancelSelectionQuery()
        _selectionMode.value = false
        _selectedIds.value = emptySet()
    }

    fun deleteSelectedEntries() {
        if (_selectionBusy.value) return
        viewModelScope.launch {
            val ids = _selectedIds.value
            if (ids.isEmpty()) return@launch
            try {
                entryRepository.deleteEntries(ids)
                _uiEvent.emit(LibraryUiEvent.BatchDeleteSuccess(ids.size))
                clearSelection()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to delete selected entries", e)
                _uiEvent.emit(
                    LibraryUiEvent.BatchDeleteError(
                        UiStrings.forLocale(Locale.getDefault()).actionDeleteErrorFormat.format(e.message.orEmpty())
                    )
                )
            }
        }
    }

    fun moveSelectedEntries(categoryId: Long) {
        if (_selectionBusy.value) return
        viewModelScope.launch {
            val ids = _selectedIds.value
            if (ids.isEmpty()) return@launch
            try {
                entryRepository.moveEntries(ids, categoryId)
                val categoryName = categories.value
                    .firstOrNull { it.id == categoryId }
                    ?.name
                    .orEmpty()
                _uiEvent.emit(LibraryUiEvent.MoveSuccess(ids.size, categoryName))
                clearSelection()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to move selected entries", e)
                _uiEvent.emit(
                    LibraryUiEvent.MoveError(
                        UiStrings.forLocale(Locale.getDefault()).actionErrorFormat.format(
                            "${UiStrings.forLocale(Locale.getDefault()).libraryMove}: ${e.message.orEmpty()}"
                        )
                    )
                )
            }
        }
    }

    private fun startSelectionQuery(
        operation: String,
        applyResult: (Set<Long>) -> Unit
    ) {
        val query = libraryQuery.value
        selectionQueryJob?.cancel()
        val generation = ++selectionQueryGeneration
        _selectionBusy.value = true
        selectionQueryJob = viewModelScope.launch {
            try {
                val ids = entryRepository.getLibraryEntryIds(query).toSet()
                if (generation != selectionQueryGeneration || !isActive) return@launch
                applyResult(ids)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "Failed to $operation", error)
            } finally {
                if (generation == selectionQueryGeneration) {
                    _selectionBusy.value = false
                    selectionQueryJob = null
                }
            }
        }
    }

    private fun cancelSelectionQuery() {
        selectionQueryGeneration += 1
        selectionQueryJob?.cancel()
        selectionQueryJob = null
        _selectionBusy.value = false
    }
}
