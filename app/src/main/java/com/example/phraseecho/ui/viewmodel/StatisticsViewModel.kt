package com.example.phraseecho.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.repository.CategoryRepository
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.StatisticsRepository
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.model.PeriodFilter
import com.example.phraseecho.domain.model.StatisticsSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface StatisticsUiState {
    data object Loading : StatisticsUiState
    data class Content(val snapshot: StatisticsSnapshot) : StatisticsUiState
    data object Empty : StatisticsUiState
    data class Error(val message: String) : StatisticsUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StatisticsViewModel @Inject constructor(
    private val statisticsRepository: StatisticsRepository,
    private val entryRepository: EntryRepository,
    private val categoryRepository: CategoryRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    languageManager: LanguageManager
) : ViewModel() {
    private val currentLanguage: StateFlow<SupportedLanguage?> = languageManager.currentLanguage

    val selectedCategoryId: StateFlow<Long?> = userPreferencesRepository.statisticsCategoryId
        .stateIn(viewModelScope, ViewModelDefaults.WhileSubscribed, null)

    val selectedPeriod: StateFlow<PeriodFilter> = userPreferencesRepository.statisticsTrendPeriod
        .stateIn(viewModelScope, ViewModelDefaults.WhileSubscribed, PeriodFilter.SEVEN_DAYS)

    val categories: StateFlow<List<Category>> = categoryRepository.getAllCategories()
        .stateIn(viewModelScope, ViewModelDefaults.WhileSubscribed, emptyList())

    val categoryCounts: StateFlow<Map<Long, CategoryCountInfo>> = currentLanguage
        .flatMapLatest { language ->
            if (language == null) {
                flowOf(emptyMap())
            } else {
                entryRepository.getCategoryCounts(language.code).map { counts ->
                    counts.mapValues { CategoryCountInfo(it.value, it.value) }
                }
            }
        }
        .stateIn(viewModelScope, ViewModelDefaults.WhileSubscribed, emptyMap())

    private data class StatisticsKey(
        val languageCode: String,
        val categoryId: Long?
    )

    private val selectedStatisticsKey: Flow<StatisticsKey?> = combine(
        currentLanguage,
        userPreferencesRepository.statisticsCategoryId,
        categoryRepository.getAllCategories()
    ) { language, selectedCategory, availableCategories ->
        val effectiveCategory = selectedCategory?.takeIf { selected ->
            availableCategories.any { it.id == selected }
        }
        language?.let { StatisticsKey(it.code, effectiveCategory) }
    }.distinctUntilChanged()

    private val _uiState = MutableStateFlow<StatisticsUiState>(StatisticsUiState.Loading)
    val uiState: StateFlow<StatisticsUiState> = _uiState.asStateFlow()
    private var currentKey: StatisticsKey? = null
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            selectedStatisticsKey.collect { key ->
                currentKey = key
                requestLoad(key)
            }
        }
    }

    init {
        viewModelScope.launch {
            combine(selectedCategoryId, categories) { selected, available ->
                selected != null && available.isNotEmpty() && available.none { it.id == selected }
            }.collect { invalid ->
                if (invalid) userPreferencesRepository.setStatisticsCategoryId(null)
            }
        }
    }

    fun setCategory(categoryId: Long?) {
        viewModelScope.launch {
            userPreferencesRepository.setStatisticsCategoryId(categoryId)
        }
    }

    fun onPeriodSelected(period: PeriodFilter) {
        viewModelScope.launch {
            userPreferencesRepository.setStatisticsTrendPeriod(period)
        }
    }

    fun refresh() {
        currentKey?.let { requestLoad(it, showLoading = false) }
    }

    private fun requestLoad(key: StatisticsKey?, showLoading: Boolean = true) {
        if (key == null) {
            loadJob?.cancel()
            _uiState.value = StatisticsUiState.Empty
            return
        }

        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (showLoading || _uiState.value !is StatisticsUiState.Content) {
                _uiState.value = StatisticsUiState.Loading
            }
            try {
                val snapshot = statisticsRepository.loadSnapshot(
                    langCode = key.languageCode,
                    categoryId = key.categoryId
                )
                if (currentKey == key) {
                    _uiState.value = StatisticsUiState.Content(snapshot)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (currentKey != key) return@launch
                _uiState.value = StatisticsUiState.Error(error.message.orEmpty())
            }
        }
    }
}
