package com.example.phraseecho.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.EntryRepository.Companion.CONTEXT_WINDOW_MS
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.data.repository.RadioExposureRepository
import com.example.phraseecho.data.repository.CategoryRepository
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.model.ContextState
import com.example.phraseecho.domain.model.ReviewGrade
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.model.RadioScope
import com.example.phraseecho.domain.model.ReviewUiEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged  // Phase 139 Bug Fix
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.drop
import java.util.Locale
import kotlin.random.Random
import javax.inject.Inject

enum class ReviewMode {
    DAILY,
    RADIO
}

data class ReviewCategoryCountInfo(
    val dueCount: Int,
    val radioCount: Int
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReviewViewModel @Inject constructor(
    private val entryRepository: EntryRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val categoryRepository: CategoryRepository,
    private val ttsManager: TtsManager,
    private val languageManager: LanguageManager,  // Phase 140: Inject global language manager
    private val radioExposureRepository: RadioExposureRepository? = null
) : ViewModel() {
    
    companion object {
        private const val TAG = "ReviewViewModel"
        internal const val RETRAIN_UNDO_WINDOW_MS = 5_000L
    }

    private val _currentEntry = MutableStateFlow<Entry?>(null)
    val currentEntry: StateFlow<Entry?> = _currentEntry.asStateFlow()

    private val _isRevealed = MutableStateFlow(false)
    val isRevealed: StateFlow<Boolean> = _isRevealed.asStateFlow()

    private val _totalCount = MutableStateFlow(0)
    val totalCount: StateFlow<Int> = _totalCount.asStateFlow()

    private val _currentIndex = MutableStateFlow(0)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    private val _isFinished = MutableStateFlow(false)
    val isFinished: StateFlow<Boolean> = _isFinished.asStateFlow()

    private val _hasMoreInDb = MutableStateFlow(false)
    val hasMoreInDb: StateFlow<Boolean> = _hasMoreInDb.asStateFlow()

    private val _totalDueCount = MutableStateFlow(0)  // Total due count in database

    // Surrounding context expansion state
    private val _contextState = MutableStateFlow<ContextState>(ContextState.Collapsed)
    val contextState: StateFlow<ContextState> = _contextState.asStateFlow()

    // Review interaction tracking
    private var replayCount = 0
    private var answerRevealed = false  // Renamed to avoid conflict with _isRevealed StateFlow
    
    // Debounce lock to prevent duplicate grade submissions
    private var isSubmittingReview = false
    
    // Latest-wins load job to prevent races
    private var loadJob: Job? = null
    
    // Loading state for UI alpha feedback (true initially to avoid flashing FinishedState)
    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    // UI event flow
    private val _uiEvent = MutableSharedFlow<ReviewUiEvent>()
    val uiEvent: SharedFlow<ReviewUiEvent> = _uiEvent.asSharedFlow()

    // Lock language when entering review screen so mid-session switches do not leak.
    private val lockedLanguage: String = languageManager.currentLanguage.value?.code.orEmpty()

    private val _mode = MutableStateFlow(ReviewMode.DAILY)
    val mode: StateFlow<ReviewMode> = _mode.asStateFlow()

    private val radioController = RadioPlaybackController(
        scope = viewModelScope,
        lockedLanguage = lockedLanguage,
        entryRepository = entryRepository,
        userPreferencesRepository = userPreferencesRepository,
        ttsManager = ttsManager,
        radioExposureRepository = radioExposureRepository,
        isRadioModeActive = { _mode.value == ReviewMode.RADIO },
        emitUiEvent = { _uiEvent.emit(it) }
    )

    val radioScope: StateFlow<RadioScope> = radioController.radioScope
    val radioEntry: StateFlow<Entry?> = radioController.radioEntry
    val radioIndex: StateFlow<Int> = radioController.radioIndex
    val radioTotal: StateFlow<Int> = radioController.radioTotal
    val radioIsPlaying: StateFlow<Boolean> = radioController.radioIsPlaying
    val radioError: StateFlow<String?> = radioController.radioError
    val pendingRetrainEntryId: StateFlow<Long?> = radioController.pendingRetrainEntryId
    val retrainedEntryIds: StateFlow<Set<Long>> = radioController.retrainedEntryIds
    
    // Persisted review category filter ID from DataStore
    val selectedCategoryId: StateFlow<Long?> = userPreferencesRepository.reviewCategoryId
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = null
        )

    /** All categories for UI display. */
    val categories: StateFlow<List<Category>> =
        categoryRepository.getAllCategories()
            .stateIn(
                scope = viewModelScope,
                started = ViewModelDefaults.WhileSubscribed,
                initialValue = emptyList()
            )

    /** Category counts for Daily due work and current-language Radio content. */
    private val currentLanguage: StateFlow<com.example.phraseecho.domain.SupportedLanguage?> =
        languageManager.currentLanguage

    val categoryCounts: StateFlow<Map<Long, ReviewCategoryCountInfo>> = combine(
        currentLanguage,
        radioScope
    ) { lang, scope -> lang to scope }
        .flatMapLatest { (lang, scope) ->
            if (lang == null) {
                kotlinx.coroutines.flow.flowOf(emptyMap())
            } else {
                val radioCountsFlow = when (scope) {
                    RadioScope.ALL -> entryRepository.getCategoryCounts(lang.code)
                    RadioScope.COMPLETED_ONLY -> entryRepository.getMasteredCategoryCounts(lang.code)
                }
                combine(
                    entryRepository.getDueCategoryCounts(lang.code),
                    radioCountsFlow
                ) { dueCounts, radioCounts ->
                    radioCounts.keys.union(dueCounts.keys).associateWith { id ->
                        ReviewCategoryCountInfo(
                            dueCount = dueCounts[id] ?: 0,
                            radioCount = radioCounts[id] ?: 0
                        )
                    }
                }
            }
        }
        .stateIn(viewModelScope, ViewModelDefaults.WhileSubscribed, emptyMap())

    private val reviewList = mutableListOf<Entry>()

    init {
        // Two-track load to avoid category-filter race conditions:
        // Track 1: Wait for DataStore initial values before the first load.
        viewModelScope.launch {
            val initialCategory = userPreferencesRepository.reviewCategoryId.first()
            val restoreRadio = userPreferencesRepository.getReviewRadioModeEnabled() == true
            val restoreScope = userPreferencesRepository.getReviewRadioScope() ?: RadioScope.ALL
            radioController.restoreScope(restoreScope)
            _mode.value = if (restoreRadio) ReviewMode.RADIO else ReviewMode.DAILY
            Log.d(TAG, "Initial category loaded from DataStore: $initialCategory")
            loadDueEntries(initialCategory)
            if (restoreRadio) {
                radioController.loadRadioQueue(initialCategory)
            }
        }
        
        // Track 2: React to subsequent user category changes (skipping initial value handled above).
        viewModelScope.launch {
            userPreferencesRepository.reviewCategoryId
                .distinctUntilChanged()  // Ignore unrelated DataStore writes emitting the same value
                .drop(1)  // Skip initial DataStore emission handled by Track 1
                .collect { categoryId ->
                    Log.d(TAG, "Category changed by user to: $categoryId")
                    loadDueEntries(categoryId)
                    if (_mode.value == ReviewMode.RADIO) {
                        radioController.loadRadioQueue(categoryId)
                    }
                }
        }
    }

    /** Switches the title mode while keeping the same review screen/category. */
    fun setMode(newMode: ReviewMode) {
        if (_mode.value == newMode) return
        viewModelScope.launch {
            userPreferencesRepository.setReviewRadioModeEnabled(newMode == ReviewMode.RADIO)
        }
        if (newMode == ReviewMode.DAILY) {
            flushPendingRetrain()
            stopRadio()
            _mode.value = ReviewMode.DAILY
        } else {
            _mode.value = ReviewMode.RADIO
            radioController.loadRadioQueue(selectedCategoryId.value)
        }
    }

    /** Switches Radio play scope between ALL and COMPLETED_ONLY. */
    fun setRadioScope(newScope: RadioScope) =
        radioController.setRadioScope(newScope, selectedCategoryId.value)

    fun toggleRadioPlayback() = radioController.toggleRadioPlayback()

    fun startRadio() = radioController.startRadio()

    fun stopRadio() = radioController.stopRadio()

    fun radioNext() = radioController.radioNext()

    fun radioPrevious() = radioController.radioPrevious()

    fun requestRadioRetrain(entry: Entry? = radioEntry.value) =
        radioController.requestRadioRetrain(entry)

    fun undoRadioRetrain() = radioController.undoRadioRetrain()

    fun flushPendingRetrain() = radioController.flushPendingRetrain()
    


    /**
     * Loads the due review queue for [languageCode] and optional [categoryId].
     */
    private suspend fun loadReviewQueueInternal(
        languageCode: String,
        categoryId: Long?,
        batchSize: Int = 20
    ): List<Entry> {
        return if (categoryId == null) {
            // EchoFlow v5: use the finite four-layer queue
            entryRepository.getDueEntriesForReview(languageCode, batchSize)
        } else {
            // Category-filtered finite four-layer queue
            entryRepository.getDueEntriesForReviewByCategory(
                langCode = languageCode,
                categoryId = categoryId,
                batchSize = batchSize
            )
        }
    }

    /** Loads due entries for the active session. */
    fun loadDueEntries(categoryId: Long? = selectedCategoryId.value) {
        // Cancel any in-flight load to avoid stale overwrites
        loadJob?.cancel()
        
        loadJob = viewModelScope.launch {
            try {
                _isLoading.value = true
                
                Log.d(TAG, "Loading entries: language=$lockedLanguage, category=$categoryId")
                
                val entries = loadReviewQueueInternal(lockedLanguage, categoryId, batchSize = 20)
                
                // Atomic state update after DB returns
                reviewList.clear()
                reviewList.addAll(entries)
                _totalCount.value = entries.size
                _currentIndex.value = 0

                // Query total due count from database
                val totalDue = if (categoryId == null) {
                    entryRepository.getDueCountForReview(lockedLanguage)
                } else {
                    entryRepository.getDueCountForReviewByCategory(lockedLanguage, categoryId)
                }
                _totalDueCount.value = totalDue
                _hasMoreInDb.value = (totalDue > entries.size)
                
                Log.d(TAG, "Loaded ${entries.size} entries, total due=$totalDue")

                if (entries.isEmpty()) {
                    _isFinished.value = true
                    _currentEntry.value = null
                } else {
                    _isFinished.value = false
                    updateCurrentEntry()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error loading due entries", e)
                _isFinished.value = true
            } finally {
                _isLoading.value = false
            }
        }
    }

    /** Updates the current entry from [_currentIndex]. */
    private fun updateCurrentEntry() {
        if (_currentIndex.value < reviewList.size) {
            val entry = reviewList[_currentIndex.value]
            _currentEntry.value = entry
            _isRevealed.value = false
            
            // Reset surrounding context state
            _contextState.value = ContextState.Collapsed
            
            // Reset per-card tracking counters
            replayCount = 0
            answerRevealed = false
        } else {
            _isFinished.value = true
            _currentEntry.value = null
        }
    }

    /** Reveals the current card's answer. */
    fun reveal() {
        answerRevealed = true
        _isRevealed.value = true
    }

    /** Increments the replay counter for the current card. */
    fun onReplayAudio() {
        replayCount++
    }

    /**
     * Submits a formal review grade and advances to the next entry.
     *
     * @param gradeCode Grade code (1=Forgot, 2=Fuzzy, 3=Good)
     * @param autoPlayNext Whether to auto-play audio for the next entry
     */
    fun submitReview(gradeCode: Int, autoPlayNext: Boolean = false) {
        // Guard against duplicate rapid taps
        if (isSubmittingReview) {
            Log.w("ReviewViewModel", "submitReview: already in progress, ignoring duplicate click")
            return
        }
        
        val entry = _currentEntry.value ?: return
        
        val grade = ReviewGrade.entries.find { it.code == gradeCode } ?: return

        viewModelScope.launch {
            try {
                isSubmittingReview = true
                val submission = entryRepository.submitFormalReview(
                    entry = entry,
                    grade = grade,
                    replayCount = this@ReviewViewModel.replayCount,
                    isRevealed = this@ReviewViewModel.answerRevealed
                )
                val result = submission.result
                
                Log.d("ReviewViewModel", "Review submitted: grade=${grade.name}, level=${result.newLevel}, EF=${result.nextEf}, interval=${result.nextInterval}ms")

                // Advance index and load next entry
                _currentIndex.value += 1
                updateCurrentEntry()
                
                if (autoPlayNext) {
                    _currentEntry.value?.let { newEntry ->
                        speakText(newEntry.text)
                        Log.d("ReviewViewModel", "Auto-playing next entry: ${newEntry.text}")
                    }
                }

                // Emit Good toast feedback
                if (grade == ReviewGrade.GOOD) {
                    _uiEvent.emit(ReviewUiEvent.GoodToast(result.nextInterval))
                    Log.d(TAG, "Phase 151: Good toast emitted, interval=${result.nextInterval}ms")
                }

            } catch (e: Exception) {
                Log.e(TAG, "Error submitting review", e)
                _uiEvent.emit(ReviewUiEvent.SubmitError(
                    UiStrings.forLocale(Locale.getDefault()).actionSubmitErrorFormat.format(e.message.orEmpty())
                ))
            } finally {
                isSubmittingReview = false
            }
        }
    }

    /**
     * Persists the review category filter to DataStore (null for all categories),
     * triggering an automatic queue reload.
     */
    fun setCategory(categoryId: Long?) {
        viewModelScope.launch {
            try {
                userPreferencesRepository.setReviewCategoryId(categoryId)
                
                Log.d("ReviewViewModel", "Category filter saved to DataStore: $categoryId")
                
            } catch (e: Exception) {
                Log.e("ReviewViewModel", "Failed to set category filter: $categoryId", e)
            }
        }
    }

    /** Loads the next batch of 20 due entries to continue reviewing. */
    fun continueReview() {
        viewModelScope.launch {
            loadDueEntries()
            
            Log.d(TAG, "Phase 145: Continued review with new batch")
        }
    }
    
    /**
     * Advances to the next entry and auto-plays it (used by the back-side Next button
     * after grading already occurred on the front side).
     */
    fun submitAndNext() {
        viewModelScope.launch {
            try {
                Log.d("ReviewViewModel", "Next button pressed, navigating to next entry")
                
                _currentIndex.value += 1
                updateCurrentEntry()
                
                _currentEntry.value?.let { newEntry ->
                    speakText(newEntry.text)
                    Log.d("ReviewViewModel", "Auto-playing next entry: ${newEntry.text}")
                }
                
            } catch (e: Exception) {
                Log.e("ReviewViewModel", "Error navigating to next", e)
            }
        }
    }
    
    /**
     * Submits a Forgot/Fuzzy grade while keeping the user on the current card.
     *
     * @param gradeCode Grade code (1=Forgot, 2=Fuzzy)
     */
    fun submitReviewAndStay(gradeCode: Int) {
        if (isSubmittingReview) {
            Log.w("ReviewViewModel", "submitReviewAndStay: already in progress, ignoring duplicate click (grade=$gradeCode)")
            return
        }
        
        val entry = _currentEntry.value ?: return
        
        val grade = ReviewGrade.entries.find { it.code == gradeCode } ?: return

        viewModelScope.launch {
            try {
                isSubmittingReview = true
                val submission = entryRepository.submitFormalReview(
                    entry = entry,
                    grade = grade,
                    replayCount = this@ReviewViewModel.replayCount,
                    isRevealed = this@ReviewViewModel.answerRevealed
                )
                val updatedEntry = submission.entry
                val result = submission.result
                
                // Update in-memory list to stay consistent
                val index = reviewList.indexOfFirst { it.id == entry.id }
                if (index >= 0) {
                    reviewList[index] = updatedEntry
                }
                
                // Update _currentEntry directly without resetting isRevealed
                _currentEntry.value = updatedEntry
                
                Log.d("ReviewViewModel", "Review submitted (stay): grade=${grade.name}, level=${result.newLevel}, EF=${result.nextEf}")

            } catch (e: Exception) {
                Log.e("ReviewViewModel", "Error submitting review and stay", e)
            } finally {
                isSubmittingReview = false
            }
        }
    }

    /** Speaks [text] via TtsManager and emits a SpeakError event on failure. */
    fun speakText(text: String) {
        viewModelScope.launch {
            ttsManager.speak(text).exceptionOrNull()?.let {
                _uiEvent.emit(
                    ReviewUiEvent.SpeakError(
                        UiStrings.forLocale(Locale.getDefault()).actionSpeakErrorFormat.format(it.message.orEmpty())
                    )
                )
            }
        }
    }

    /**
     * Updates user-editable fields only without overwriting review progress.
     */
    suspend fun updateEntry(entry: Entry) {
        try {
            entryRepository.updateEditableFields(entry)
            
            val index = reviewList.indexOfFirst { it.id == entry.id }
            if (index >= 0) {
                reviewList[index] = entry
            }
            
            // Update _currentEntry immediately so UI refreshes
            if (_currentEntry.value?.id == entry.id) {
                _currentEntry.value = entry
            }
            
            _uiEvent.emit(ReviewUiEvent.UpdateSuccess)
            Log.d(TAG, "Entry updated: ${entry.id}")
        } catch (e: Exception) {
            Log.e(TAG, "Error updating entry", e)
            _uiEvent.emit(ReviewUiEvent.UpdateError(
                UiStrings.forLocale(Locale.getDefault()).actionUpdateErrorFormat.format(e.message.orEmpty())
            ))
        }
    }

    /** Deletes an entry and emits user feedback. */
    fun deleteEntry(entry: Entry) {
        val entryId = entry.id
        viewModelScope.launch {
            try {
                entryRepository.delete(entryId)
                reviewList.removeAll { it.id == entryId }
                
                // Advance to next entry if the deleted entry was active
                if (_currentEntry.value?.id == entryId) {
                    if (reviewList.isEmpty()) {
                        _isFinished.value = true
                        _currentEntry.value = null
                    } else {
                        updateCurrentEntry()
                    }
                }
                
                _totalCount.value = reviewList.size
                
                _uiEvent.emit(ReviewUiEvent.DeleteSuccess)
                Log.d(TAG, "Entry deleted: $entryId")
            } catch (e: Exception) {
                Log.e(TAG, "Error deleting entry", e)
                _uiEvent.emit(ReviewUiEvent.DeleteError(
                    UiStrings.forLocale(Locale.getDefault()).actionDeleteErrorFormat.format(e.message.orEmpty())
                ))
            }
        }
    }

    /**
     * Loads surrounding temporal context entries on demand using SQL LIMIT queries.
     */
    fun expandContext() {
        val entry = _currentEntry.value ?: return
        
        if (_contextState.value is ContextState.Expanded) return
        
        viewModelScope.launch {
            try {
                _contextState.value = ContextState.Loading
                
                Log.d("ReviewViewModel", "🔍 Expanding context for entry ${entry.id} (SQL LIMIT optimized)")
                
                val (beforeEntries, afterEntries) = entryRepository.getContextAround(
                    entry = entry,
                    beforeCount = 1,
                    afterCount = 1
                )
                
                // Guard against race if the active entry changed while loading
                if (_currentEntry.value?.id != entry.id) {
                    Log.d("ReviewViewModel", "Entry changed during context loading, discarding results")
                    _contextState.value = ContextState.Collapsed
                    return@launch
                }
                
                _contextState.value = ContextState.Expanded(
                    satellitesBefore = beforeEntries,
                    satellitesAfter = afterEntries,
                    timeRange = Pair(
                        entry.createdAt - CONTEXT_WINDOW_MS,
                        entry.createdAt + CONTEXT_WINDOW_MS
                    )
                )
                
                Log.d("ReviewViewModel", "✅ Context expanded: ${beforeEntries.size} before, ${afterEntries.size} after (SQL optimized)")
                
            } catch (e: Exception) {
                Log.e("ReviewViewModel", "Error expanding context", e)
                _contextState.value = ContextState.Collapsed
            }
        }
    }

    override fun onCleared() {
        stopRadio()
        super.onCleared()
        // Phase 129: TTS lifecycle now managed by TtsManager in MainActivity
    }
}
