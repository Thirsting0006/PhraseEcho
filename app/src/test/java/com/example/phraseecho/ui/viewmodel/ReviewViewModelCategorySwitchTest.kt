package com.example.phraseecho.ui.viewmodel

import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.repository.CategoryRepository
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.testutil.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModelCategorySwitchTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `a fast category switch keeps the last completed selection`() = runTest {
        val entryRepository: EntryRepository = mock()
        val userPreferencesRepository: UserPreferencesRepository = mock()
        val categoryRepository: CategoryRepository = mock()
        val ttsManager: TtsManager = mock()
        val languageManager: LanguageManager = mock()
        val firstLoad = CompletableDeferred<List<Entry>>()
        val secondLoad = CompletableDeferred<List<Entry>>()
        val categoryCalls = AtomicInteger(0)
        val firstEntry = entry(1)
        val secondEntry = entry(2)

        whenever(languageManager.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(userPreferencesRepository.reviewCategoryId).thenReturn(MutableStateFlow(null))
        whenever(categoryRepository.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(entryRepository.getDueCategoryCounts(any())).thenReturn(flowOf(emptyMap()))
        whenever(entryRepository.getCategoryCounts(any())).thenReturn(flowOf(emptyMap()))
        whenever(entryRepository.getDueEntriesForReview("en-US", 20)).thenReturn(emptyList())
        whenever(entryRepository.getDueCountForReview("en-US")).thenReturn(0)
        whenever(entryRepository.getDueCountForReviewByCategory(any(), any())).thenReturn(1)
        whenever(entryRepository.getDueEntriesForReviewByCategory(any(), any(), eq(20), eq(true)))
            .doSuspendableAnswer { invocation ->
                when (invocation.getArgument<Long>(1)) {
                    1L -> {
                        categoryCalls.incrementAndGet()
                        firstLoad.await()
                    }
                    else -> {
                        categoryCalls.incrementAndGet()
                        secondLoad.await()
                    }
                }
            }

        val viewModel = ReviewViewModel(
            entryRepository = entryRepository,
            userPreferencesRepository = userPreferencesRepository,
            categoryRepository = categoryRepository,
            ttsManager = ttsManager,
            languageManager = languageManager
        )
        advanceUntilIdle()

        viewModel.loadDueEntries(1)
        viewModel.loadDueEntries(2)
        while (categoryCalls.get() < 2) {
            yield()
        }

        secondLoad.complete(listOf(secondEntry))
        firstLoad.complete(listOf(firstEntry))
        advanceUntilIdle()

        assertEquals(2L, viewModel.currentEntry.value?.id)
        verify(entryRepository).getDueEntriesForReviewByCategory("en-US", 1, 20, true)
        verify(entryRepository).getDueEntriesForReviewByCategory("en-US", 2, 20, true)
    }

    private fun entry(id: Long) = Entry(
        id = id,
        type = EntryType.WORD,
        text = "entry-$id",
        translation = "translation-$id",
        weight = 50,
        targetLanguageCode = SupportedLanguage.ENGLISH.code
    )
}
