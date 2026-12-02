package com.example.phraseecho.ui.viewmodel

import androidx.paging.PagingData
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.repository.CategoryRepository
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.domain.model.LibraryFilter
import com.example.phraseecho.domain.model.LibraryQuery
import com.example.phraseecho.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelPagingTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun searchUpdatesImmediatelyButPagingQueryWaitsForDebounce() = runTest {
        val entryRepository = mock<EntryRepository>()
        val viewModel = buildViewModel(entryRepository)
        val collectJob = launch { viewModel.pagingData.collect { } }
        advanceUntilIdle()
        clearInvocations(entryRepository)

        viewModel.updateSearchQuery("hello")
        assertEquals("hello", viewModel.searchQuery.value)
        advanceTimeBy(299)
        runCurrent()
        verify(entryRepository, org.mockito.kotlin.never()).getLibraryEntries(
            argThat { searchQuery == "hello" }
        )

        advanceTimeBy(2)
        advanceUntilIdle()
        verify(entryRepository).getLibraryEntries(
            argThat { searchQuery == "hello" }
        )
        collectJob.cancel()
    }

    @Test
    fun selectAllAndInvertUseTheCompleteQueryResultIds() = runTest {
        val entryRepository = mock<EntryRepository>()
        whenever(entryRepository.getLibraryEntryIds(any())).thenReturn(listOf(1L, 2L, 3L))
        val viewModel = buildViewModel(entryRepository)

        viewModel.selectAll()
        advanceUntilIdle()
        assertEquals(setOf(1L, 2L, 3L), viewModel.selectedIds.value)

        viewModel.invertSelection()
        advanceUntilIdle()
        assertEquals(emptySet<Long>(), viewModel.selectedIds.value)
    }

    @Test
    fun invertSelectionOnlyInvertsTheCurrentCompleteResult() = runTest {
        val entryRepository = mock<EntryRepository>()
        whenever(entryRepository.getLibraryEntryIds(any())).thenReturn(listOf(1L, 2L, 3L))
        val viewModel = buildViewModel(entryRepository)

        viewModel.enterSelectionMode(99L)
        viewModel.invertSelection()
        advanceUntilIdle()

        assertEquals(setOf(1L, 2L, 3L), viewModel.selectedIds.value)
    }

    @Test
    fun clearingSelectionCancelsPendingSelectAllResult() = runTest {
        val entryRepository = mock<EntryRepository>()
        whenever(entryRepository.getLibraryEntryIds(any())).thenReturn(listOf(1L, 2L, 3L))
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val viewModel = buildViewModel(entryRepository)

        viewModel.selectAll()
        viewModel.clearSelection()
        advanceUntilIdle()

        assertEquals(emptySet<Long>(), viewModel.selectedIds.value)
        assertEquals(false, viewModel.selectionMode.value)
    }

    @Test
    fun initialLibraryQueryUsesTheLanguageManagerCurrentLanguage() = runTest {
        val entryRepository = mock<EntryRepository>()
        val viewModel = buildViewModel(entryRepository, SupportedLanguage.SPANISH)

        assertEquals(SupportedLanguage.SPANISH.code, viewModel.libraryQuery.value.languageCode)
    }

    @Test
    fun resettingFacetsLeavesSearchQueryUntouched() = runTest {
        val entryRepository = mock<EntryRepository>()
        val viewModel = buildViewModel(entryRepository)

        viewModel.updateSearchQuery("hello")
        viewModel.selectCategory(7L)
        viewModel.selectType(EntryType.SENTENCE)
        viewModel.updateFilter(LibraryFilter.LEARNING)

        viewModel.resetFacetFilters()

        assertEquals("hello", viewModel.searchQuery.value)
        assertEquals(null, viewModel.selectedCategoryId.value)
        assertEquals(null, viewModel.selectedType.value)
        assertEquals(LibraryFilter.ALL, viewModel.filter.value)
    }

    @Test
    fun clearingSearchLeavesFacetFiltersUntouched() = runTest {
        val entryRepository = mock<EntryRepository>()
        val viewModel = buildViewModel(entryRepository)

        viewModel.updateSearchQuery("hello")
        viewModel.selectCategory(7L)
        viewModel.selectType(EntryType.SENTENCE)
        viewModel.updateFilter(LibraryFilter.LEARNING)

        viewModel.clearSearchQuery()

        assertEquals("", viewModel.searchQuery.value)
        assertEquals(7L, viewModel.selectedCategoryId.value)
        assertEquals(EntryType.SENTENCE, viewModel.selectedType.value)
        assertEquals(LibraryFilter.LEARNING, viewModel.filter.value)
    }

    @Test
    fun categoryNormalizationWaitsForAuthoritativeDefaultAndKeepsValidSelection() = runTest {
        val entryRepository = mock<EntryRepository>()
        val categoryFlow = MutableStateFlow<List<Category>>(emptyList())
        val viewModel = buildViewModel(entryRepository, categoryFlow = categoryFlow)
        val collectJob = launch { viewModel.categories.collect { } }

        viewModel.selectCategory(7L)
        categoryFlow.value = emptyList()
        runCurrent()
        assertEquals(7L, viewModel.selectedCategoryId.value)

        categoryFlow.value = listOf(
            Category(id = 1L, name = "General", isDefault = 1),
            Category(id = 7L, name = "Travel"),
            Category(id = 9L, name = "Work")
        )
        runCurrent()
        assertEquals(7L, viewModel.selectedCategoryId.value)

        categoryFlow.value = listOf(
            Category(id = 1L, name = "General", isDefault = 1),
            Category(id = 7L, name = "Travel")
        )
        runCurrent()
        assertEquals(7L, viewModel.selectedCategoryId.value)

        categoryFlow.value = listOf(Category(id = 1L, name = "General", isDefault = 1))
        runCurrent()
        assertEquals(null, viewModel.selectedCategoryId.value)
        collectJob.cancel()
    }

    private fun buildViewModel(
        entryRepository: EntryRepository,
        language: SupportedLanguage = SupportedLanguage.ENGLISH,
        categoryFlow: MutableStateFlow<List<Category>>? = null
    ): LibraryViewModel {
        whenever(entryRepository.getLibraryEntries(any())).thenReturn(flowOf(PagingData.empty()))
        whenever(entryRepository.getGlobalCategoryCounts()).thenReturn(flowOf(emptyMap()))
        whenever(entryRepository.getLibraryCategoryCounts(any())).thenReturn(flowOf(emptyMap()))
        whenever(entryRepository.getLibraryTypeCounts(any())).thenReturn(flowOf(emptyMap()))
        whenever(entryRepository.getLibraryProgressCounts(any())).thenReturn(flowOf(emptyMap()))

        val languageManager = mock<LanguageManager>()
        whenever(languageManager.currentLanguage)
            .thenReturn(MutableStateFlow(language))
        val categoryRepository = mock<CategoryRepository>()
        whenever(categoryRepository.getAllCategories()).thenReturn(categoryFlow ?: MutableStateFlow(emptyList()))

        return LibraryViewModel(
            entryRepository = entryRepository,
            userPreferencesRepository = mock<UserPreferencesRepository>(),
            categoryRepository = categoryRepository,
            ttsManager = mock<TtsManager>(),
            languageManager = languageManager
        )
    }
}
