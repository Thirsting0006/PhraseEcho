package com.example.phraseecho.ui.viewmodel

import android.util.Log
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.RadioExposureRepository
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.domain.model.RadioScope
import com.example.phraseecho.domain.model.ReviewUiEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import java.util.Locale
import kotlin.random.Random

/**
 * Owns Radio mode queue loading, heard-ID round tracking, continuous TTS playback loop,
 * exposure logging, and single-entry manual retraining with undo window.
 */
internal class RadioPlaybackController(
    private val scope: CoroutineScope,
    private val lockedLanguage: String,
    private val entryRepository: EntryRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val ttsManager: TtsManager,
    private val radioExposureRepository: RadioExposureRepository?,
    private val isRadioModeActive: () -> Boolean,
    private val emitUiEvent: suspend (ReviewUiEvent) -> Unit
) {
    private companion object {
        private const val TAG = "RadioPlaybackController"
        private const val RADIO_REPEAT_GAP_MS = 800L
        private const val RADIO_NEXT_ENTRY_GAP_MS = 1_200L
        private const val RADIO_ERROR_PAUSE_MS = 250L
    }

    private val _radioScope = MutableStateFlow(RadioScope.ALL)
    val radioScope: StateFlow<RadioScope> = _radioScope.asStateFlow()

    private val _radioEntry = MutableStateFlow<Entry?>(null)
    val radioEntry: StateFlow<Entry?> = _radioEntry.asStateFlow()

    private val _radioIndex = MutableStateFlow(0)
    val radioIndex: StateFlow<Int> = _radioIndex.asStateFlow()

    private val _radioTotal = MutableStateFlow(0)
    val radioTotal: StateFlow<Int> = _radioTotal.asStateFlow()

    private val _radioIsPlaying = MutableStateFlow(false)
    val radioIsPlaying: StateFlow<Boolean> = _radioIsPlaying.asStateFlow()

    private val _radioError = MutableStateFlow<String?>(null)
    val radioError: StateFlow<String?> = _radioError.asStateFlow()

    private val _pendingRetrainEntryId = MutableStateFlow<Long?>(null)
    val pendingRetrainEntryId: StateFlow<Long?> = _pendingRetrainEntryId.asStateFlow()

    private val _retrainedEntryIds = MutableStateFlow<Set<Long>>(emptySet())
    val retrainedEntryIds: StateFlow<Set<Long>> = _retrainedEntryIds.asStateFlow()

    private var radioEntries = emptyList<Entry>()
    private var radioHistory = mutableListOf<Entry>()
    private var radioHeardEntryIds = emptySet<Long>()
    private var radioCategoryId: Long? = null
    private var radioLoadJob: Job? = null
    private var radioPlaybackJob: Job? = null
    private var retrainJob: Job? = null
    private var radioGeneration = 0L

    fun restoreScope(restoredScope: RadioScope) {
        _radioScope.value = restoredScope
    }

    fun setRadioScope(newScope: RadioScope, currentCategoryId: Long?) {
        if (_radioScope.value == newScope) return
        _radioScope.value = newScope
        scope.launch {
            userPreferencesRepository.setReviewRadioScope(newScope)
        }
        if (isRadioModeActive()) {
            loadRadioQueue(currentCategoryId)
        }
    }

    fun loadRadioQueue(categoryId: Long?) {
        radioLoadJob?.cancel()
        radioLoadJob = scope.launch {
            try {
                stopRadio()
                _radioError.value = null
                // Resolve persisted category when stateIn has not yet subscribed.
                val effectiveCategory = categoryId ?: userPreferencesRepository.reviewCategoryId.first()
                val currentScope = _radioScope.value
                val entries = loadRadioEntriesForScope(effectiveCategory, currentScope)
                val validIds = entries.mapTo(mutableSetOf(), Entry::id)
                val storedHeardIds = getRadioHeardIdsForScope(effectiveCategory, currentScope)
                var currentRoundHeardIds = storedHeardIds.intersect(validIds)

                if (currentRoundHeardIds != storedHeardIds) {
                    setRadioHeardIdsForScope(effectiveCategory, currentRoundHeardIds, currentScope)
                }
                if (entries.isNotEmpty() && currentRoundHeardIds.size == entries.size) {
                    currentRoundHeardIds = emptySet()
                    setRadioHeardIdsForScope(effectiveCategory, emptySet(), currentScope)
                }

                radioEntries = entries
                radioHistory = mutableListOf()
                radioHeardEntryIds = currentRoundHeardIds
                radioCategoryId = effectiveCategory
                _radioTotal.value = entries.size
                _radioEntry.value = null
                _radioIndex.value = 0
                selectNewRadioEntry()
                if (entries.isEmpty()) {
                    _radioError.value = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error loading Radio entries", e)
                radioEntries = emptyList()
                radioHistory = mutableListOf()
                radioHeardEntryIds = emptySet()
                radioCategoryId = null
                _radioIndex.value = 0
                _radioTotal.value = 0
                _radioEntry.value = null
                _radioError.value = UiStrings.forLocale(Locale.getDefault())
                    .actionErrorFormat.format(e.message.orEmpty())
            }
        }
    }

    fun toggleRadioPlayback() {
        if (_radioIsPlaying.value) stopRadio() else startRadio()
    }

    fun startRadio() {
        if (!isRadioModeActive() || radioEntries.isEmpty() || _radioEntry.value == null) return
        radioGeneration++
        radioPlaybackJob?.cancel()
        _radioIsPlaying.value = true
        _radioError.value = null
        val generation = radioGeneration
        radioPlaybackJob = scope.launch { playRadioLoop(generation) }
    }

    fun stopRadio() {
        radioGeneration++
        radioPlaybackJob?.cancel()
        radioPlaybackJob = null
        ttsManager.stop()
        _radioIsPlaying.value = false
    }

    fun radioNext() {
        if (radioEntries.isEmpty()) return
        val resumePlayback = _radioIsPlaying.value
        if (resumePlayback) stopRadio()
        scope.launch {
            advanceRadioEntry()
            if (resumePlayback) startRadio()
        }
    }

    fun radioPrevious() {
        if (radioHistory.isEmpty() || _radioIndex.value <= 0) return
        val resumePlayback = _radioIsPlaying.value
        if (resumePlayback) stopRadio()
        _radioIndex.value -= 1
        _radioEntry.value = radioHistory[_radioIndex.value]
        if (resumePlayback) startRadio()
    }

    fun requestRadioRetrain(entry: Entry? = _radioEntry.value) {
        val target = entry ?: return
        if (!target.isMastered || target.id == _pendingRetrainEntryId.value || target.id in _retrainedEntryIds.value) {
            return
        }
        val previousPendingId = _pendingRetrainEntryId.value
        retrainJob?.cancel()
        if (previousPendingId != null && previousPendingId != target.id) {
            scope.launch {
                executeRetrainCommit(previousPendingId)
            }
        }
        _pendingRetrainEntryId.value = target.id
        val targetId = target.id
        retrainJob = scope.launch {
            delay(ReviewViewModel.RETRAIN_UNDO_WINDOW_MS)
            commitPendingRetrain(targetId)
        }
    }

    fun undoRadioRetrain() {
        retrainJob?.cancel()
        retrainJob = null
        _pendingRetrainEntryId.value = null
    }

    fun flushPendingRetrain() {
        val pendingId = _pendingRetrainEntryId.value ?: return
        retrainJob?.cancel()
        retrainJob = null
        _pendingRetrainEntryId.value = null
        scope.launch {
            executeRetrainCommit(pendingId)
        }
    }

    private suspend fun loadRadioEntriesForScope(categoryId: Long?, playScope: RadioScope): List<Entry> =
        when (playScope) {
            RadioScope.ALL -> entryRepository.getAllEntriesForRadio(lockedLanguage, categoryId)
            RadioScope.COMPLETED_ONLY -> entryRepository.getCompletedEntriesForRadio(lockedLanguage, categoryId)
        }

    private suspend fun getRadioHeardIdsForScope(categoryId: Long?, playScope: RadioScope): Set<Long> =
        when (playScope) {
            RadioScope.ALL -> userPreferencesRepository.getRadioHeardEntryIds(lockedLanguage, categoryId)
            RadioScope.COMPLETED_ONLY -> userPreferencesRepository.getRadioHeardEntryIds(
                lockedLanguage,
                categoryId,
                RadioScope.COMPLETED_ONLY
            )
        }

    private suspend fun setRadioHeardIdsForScope(
        categoryId: Long?,
        entryIds: Set<Long>,
        playScope: RadioScope
    ) {
        when (playScope) {
            RadioScope.ALL -> userPreferencesRepository.setRadioHeardEntryIds(lockedLanguage, categoryId, entryIds)
            RadioScope.COMPLETED_ONLY -> userPreferencesRepository.setRadioHeardEntryIds(
                lockedLanguage,
                categoryId,
                entryIds,
                RadioScope.COMPLETED_ONLY
            )
        }
    }

    private suspend fun markRadioHeardForScope(
        categoryId: Long?,
        entryId: Long,
        playScope: RadioScope
    ) {
        when (playScope) {
            RadioScope.ALL -> userPreferencesRepository.markRadioEntryHeard(lockedLanguage, categoryId, entryId)
            RadioScope.COMPLETED_ONLY -> userPreferencesRepository.markRadioEntryHeard(
                lockedLanguage,
                categoryId,
                entryId,
                RadioScope.COMPLETED_ONLY
            )
        }
    }

    private suspend fun advanceRadioEntry() {
        if (_radioIndex.value < radioHistory.lastIndex) {
            _radioIndex.value += 1
            _radioEntry.value = radioHistory[_radioIndex.value]
            return
        }
        selectNewRadioEntry()
    }

    private suspend fun selectNewRadioEntry() {
        if (radioEntries.isEmpty()) {
            _radioEntry.value = null
            return
        }

        var remaining = radioEntries.filter { it.id !in radioHeardEntryIds }
        if (remaining.isEmpty()) {
            setRadioHeardIdsForScope(radioCategoryId, emptySet(), _radioScope.value)
            radioHeardEntryIds = emptySet()
            remaining = radioEntries
        }

        val historyIds = radioHistory.mapTo(mutableSetOf(), Entry::id)
        val currentId = _radioEntry.value?.id
        val candidates = remaining.filter { it.id !in historyIds }.ifEmpty {
            remaining.filter { it.id != currentId }
        }.ifEmpty {
            remaining
        }
        val selected = candidates.random(Random)

        if (_radioIndex.value < radioHistory.lastIndex) {
            radioHistory = radioHistory.take(_radioIndex.value + 1).toMutableList()
        }
        radioHistory += selected
        // Bound process-local history to one scope snapshot so long sessions cannot grow memory.
        if (radioHistory.size > radioEntries.size) {
            radioHistory.removeAt(0)
        }
        _radioIndex.value = radioHistory.lastIndex
        _radioEntry.value = selected
    }

    private suspend fun playRadioLoop(generation: Long) {
        var failedInRow = 0
        while (
            currentCoroutineContext().isActive &&
            generation == radioGeneration &&
            _radioIsPlaying.value &&
            radioEntries.isNotEmpty()
        ) {
            val entry = _radioEntry.value ?: return
            var itemSucceeded = true
            repeat(2) { pass ->
                if (!itemSucceeded) return@repeat
                val result = speakRadioAndWait(entry, markHeardOnStart = pass == 0)
                if (generation != radioGeneration) return@repeat
                if (result.isFailure) {
                    itemSucceeded = false
                    failedInRow++
                    _radioError.value = UiStrings.forLocale(Locale.getDefault())
                        .actionSpeakErrorFormat.format(result.exceptionOrNull()?.message.orEmpty())
                    delay(RADIO_ERROR_PAUSE_MS)
                } else if (pass == 0) {
                    delay(RADIO_REPEAT_GAP_MS)
                } else {
                    delay(RADIO_NEXT_ENTRY_GAP_MS)
                }
            }
            if (generation != radioGeneration) return
            if (itemSucceeded) {
                failedInRow = 0
                _radioError.value = null
            }
            if (failedInRow >= radioEntries.size && generation == radioGeneration) {
                _radioError.value = UiStrings.forLocale(Locale.getDefault()).radioStopped
                _radioIsPlaying.value = false
                return
            }
            advanceRadioEntry()
        }
    }

    private suspend fun speakRadioAndWait(entry: Entry, markHeardOnStart: Boolean): Result<Unit> {
        val completed = CompletableDeferred<Result<Unit>>()
        val started = CompletableDeferred<Unit>()
        val immediate = ttsManager.speak(
            text = entry.text,
            onStart = { started.complete(Unit) },
            onComplete = { result -> completed.complete(result) }
        )
        if (immediate.isFailure) return immediate

        val actuallyStarted = select<Boolean> {
            started.onAwait { true }
            completed.onAwait { false }
        }
        if (actuallyStarted && markHeardOnStart) {
            try {
                radioExposureRepository?.recordStarted(entry.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Exposure is auxiliary statistics; it must never stop listening.
                Log.w(TAG, "Failed to record Radio exposure for entry ${entry.id}", e)
            }
        }
        if (actuallyStarted && markHeardOnStart && entry.id !in radioHeardEntryIds) {
            try {
                markRadioHeardForScope(radioCategoryId, entry.id, _radioScope.value)
                radioHeardEntryIds = radioHeardEntryIds + entry.id
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ttsManager.stop()
                return Result.failure(
                    IllegalStateException("连续听进度保存失败", e)
                )
            }
        }
        return completed.await()
    }

    private suspend fun commitPendingRetrain(entryId: Long) {
        if (_pendingRetrainEntryId.value != entryId) return
        _pendingRetrainEntryId.value = null
        retrainJob = null
        executeRetrainCommit(entryId)
    }

    private suspend fun executeRetrainCommit(entryId: Long) {
        try {
            when (val result = entryRepository.retrainCompletedEntry(entryId, lockedLanguage)) {
                is EntryRepository.RetrainResult.Success -> {
                    _retrainedEntryIds.value = _retrainedEntryIds.value + entryId
                    val updated = result.entry
                    radioEntries = radioEntries.map { if (it.id == entryId) updated else it }
                    radioHistory = radioHistory.mapTo(mutableListOf()) { if (it.id == entryId) updated else it }
                    if (_radioEntry.value?.id == entryId) {
                        _radioEntry.value = updated
                    }
                }
                EntryRepository.RetrainResult.NotFound,
                EntryRepository.RetrainResult.LanguageMismatch,
                EntryRepository.RetrainResult.NotMastered -> {
                    emitUiEvent(
                        ReviewUiEvent.RetrainError(
                            UiStrings.forLocale(Locale.getDefault()).retrainUnavailable
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error retraining entry $entryId in Radio", e)
            emitUiEvent(
                ReviewUiEvent.RetrainError(
                    UiStrings.forLocale(Locale.getDefault())
                        .retrainErrorFormat
                        .format(e.message.orEmpty())
                )
            )
        }
    }
}
