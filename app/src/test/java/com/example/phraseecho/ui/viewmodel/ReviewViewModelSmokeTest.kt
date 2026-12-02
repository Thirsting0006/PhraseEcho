package com.example.phraseecho.ui.viewmodel

import com.example.phraseecho.data.repository.CategoryRepository
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.ReviewLog
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.domain.model.ReviewGrade
import com.example.phraseecho.domain.model.ReviewResult
import com.example.phraseecho.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModelSmokeTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `init should load empty queue into finished state`() = runTest {
        val entryRepository: EntryRepository = mock()
        val userPreferencesRepository: UserPreferencesRepository = mock()
        val categoryRepository: CategoryRepository = mock()
        val ttsManager: TtsManager = mock()
        val languageManager: LanguageManager = mock()

        whenever(languageManager.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(userPreferencesRepository.reviewCategoryId).thenReturn(MutableStateFlow(null))
        whenever(categoryRepository.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(entryRepository.getDueEntriesForReview("en-US", 20)).thenReturn(emptyList())
        whenever(entryRepository.getDueCountForReview("en-US")).thenReturn(0)

        val viewModel = ReviewViewModel(
            entryRepository = entryRepository,
            userPreferencesRepository = userPreferencesRepository,
            categoryRepository = categoryRepository,
            ttsManager = ttsManager,
            languageManager = languageManager
        )

        advanceUntilIdle()

        assertEquals(true, viewModel.isFinished.value)
        assertEquals(0, viewModel.totalCount.value)
        assertEquals(false, viewModel.isLoading.value)
        verify(entryRepository, times(1)).getDueEntriesForReview("en-US", 20)
        verify(entryRepository, times(1)).getDueCountForReview("en-US")
        assertNull(viewModel.currentEntry.value)
    }

    @Test
    fun `good review delegates persistence and completion to repository`() = runTest {
        val entryRepository: EntryRepository = mock()
        val userPreferencesRepository: UserPreferencesRepository = mock()
        val categoryRepository: CategoryRepository = mock()
        val ttsManager: TtsManager = mock()
        val languageManager: LanguageManager = mock()
        val entry = Entry(
            id = 42,
            type = EntryType.WORD,
            text = "stable",
            translation = "稳定",
            weight = 50,
            level = 4,
            maxLevelReached = 4,
            totalReviews = 9,
            correctReviews = 6,
            easinessFactor = 2.3,
            currentInterval = 5 * 24 * 60 * 60 * 1000L,
            targetLanguageCode = SupportedLanguage.ENGLISH.code
        )

        whenever(languageManager.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(userPreferencesRepository.reviewCategoryId).thenReturn(MutableStateFlow(null))
        whenever(categoryRepository.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(entryRepository.getDueEntriesForReview("en-US", 20)).thenReturn(listOf(entry))
        whenever(entryRepository.getDueCountForReview("en-US")).thenReturn(1)
        val updatedEntry = entry.copy(totalReviews = 10, correctReviews = 7, isMastered = false)
        whenever(
            entryRepository.submitFormalReview(
                eq(entry), eq(ReviewGrade.GOOD), any(), any(), any()
            )
        ).thenReturn(
            EntryRepository.FormalReviewSubmission(
                entry = updatedEntry,
                reviewLog = ReviewLog(
                    entryId = entry.id,
                    grade = ReviewGrade.GOOD.code,
                    levelBefore = entry.level,
                    levelAfter = 5,
                    reviewedAt = 1_000,
                    scheduledDueAt = entry.nextReviewAt
                ),
                result = ReviewResult(
                    nextInterval = 1_000,
                    nextEf = 2.4,
                    newLevel = 5,
                    newStreak = 1,
                    newMaxLevelReached = 5
                )
            )
        )

        val viewModel = ReviewViewModel(
            entryRepository = entryRepository,
            userPreferencesRepository = userPreferencesRepository,
            categoryRepository = categoryRepository,
            ttsManager = ttsManager,
            languageManager = languageManager
        )
        advanceUntilIdle()

        viewModel.submitReview(3)
        advanceUntilIdle()

        verify(entryRepository).submitFormalReview(eq(entry), eq(ReviewGrade.GOOD), any(), any(), any())
        assertEquals(true, viewModel.isFinished.value)
        assertNull(viewModel.currentEntry.value)
    }

    @Test
    fun `stay review keeps repository completion result`() = runTest {
        val entryRepository: EntryRepository = mock()
        val userPreferencesRepository: UserPreferencesRepository = mock()
        val categoryRepository: CategoryRepository = mock()
        val ttsManager: TtsManager = mock()
        val languageManager: LanguageManager = mock()
        val entry = Entry(
            id = 43,
            type = EntryType.WORD,
            text = "borderline",
            translation = "临界",
            weight = 50,
            level = 4,
            maxLevelReached = 4,
            totalReviews = 10,
            correctReviews = 7,
            easinessFactor = 2.3,
            currentInterval = 5 * 24 * 60 * 60 * 1000L,
            isMastered = true,
            targetLanguageCode = SupportedLanguage.ENGLISH.code
        )

        whenever(languageManager.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(userPreferencesRepository.reviewCategoryId).thenReturn(MutableStateFlow(null))
        whenever(categoryRepository.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(entryRepository.getDueEntriesForReview("en-US", 20)).thenReturn(listOf(entry))
        whenever(entryRepository.getDueCountForReview("en-US")).thenReturn(1)
        whenever(
            entryRepository.submitFormalReview(
                eq(entry), eq(ReviewGrade.FUZZY), any(), any(), any()
            )
        ).thenReturn(
            EntryRepository.FormalReviewSubmission(
                entry = entry,
                reviewLog = ReviewLog(
                    entryId = entry.id,
                    grade = ReviewGrade.FUZZY.code,
                    levelBefore = entry.level,
                    levelAfter = entry.level,
                    reviewedAt = 1_000,
                    scheduledDueAt = entry.nextReviewAt
                ),
                result = ReviewResult(
                    nextInterval = entry.currentInterval,
                    nextEf = entry.easinessFactor,
                    newLevel = entry.level,
                    newStreak = entry.streak,
                    newMaxLevelReached = entry.maxLevelReached
                )
            )
        )

        val viewModel = ReviewViewModel(
            entryRepository = entryRepository,
            userPreferencesRepository = userPreferencesRepository,
            categoryRepository = categoryRepository,
            ttsManager = ttsManager,
            languageManager = languageManager
        )
        advanceUntilIdle()

        viewModel.submitReviewAndStay(2)
        advanceUntilIdle()

        verify(entryRepository).submitFormalReview(eq(entry), eq(ReviewGrade.FUZZY), any(), any(), any())
        assertEquals(10, viewModel.currentEntry.value?.totalReviews)
        assertEquals(7, viewModel.currentEntry.value?.correctReviews)
        assertEquals(true, viewModel.currentEntry.value?.isMastered)
    }
}
