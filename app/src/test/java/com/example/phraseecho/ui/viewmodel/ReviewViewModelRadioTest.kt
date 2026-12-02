package com.example.phraseecho.ui.viewmodel

import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.repository.CategoryRepository
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.RadioExposureRepository
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModelRadioTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `radio mode restores paused when the review screen is recreated`() = runTest {
        val repository: EntryRepository = mock()
        val preferences: UserPreferencesRepository = mock()
        val categories: CategoryRepository = mock()
        val tts: TtsManager = mock()
        val language: LanguageManager = mock()
        val entry = Entry(
            id = 1,
            type = EntryType.WORD,
            text = "one",
            translation = "一",
            weight = 1,
            targetLanguageCode = SupportedLanguage.ENGLISH.code
        )

        whenever(language.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(preferences.reviewCategoryId).thenReturn(MutableStateFlow(null))
        whenever(preferences.getReviewRadioModeEnabled()).thenReturn(true)
        whenever(preferences.getRadioHeardEntryIds("en-US", null)).thenReturn(emptySet())
        whenever(categories.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(repository.getDueEntriesForReview("en-US", 20)).thenReturn(emptyList())
        whenever(repository.getDueCountForReview("en-US")).thenReturn(0)
        doReturn(listOf(entry)).whenever(repository).getAllEntriesForRadio("en-US", null)

        val viewModel = ReviewViewModel(repository, preferences, categories, tts, language)
        advanceUntilIdle()

        assertEquals(ReviewMode.RADIO, viewModel.mode.value)
        assertEquals(entry, viewModel.radioEntry.value)
        assertEquals(false, viewModel.radioIsPlaying.value)
        verify(tts, never()).speak(any<String>(), any(), any())
    }

    @Test
    fun `same category emission from a radio preference write does not reload playback`() = runTest {
        val repository: EntryRepository = mock()
        val preferences: UserPreferencesRepository = mock()
        val categories: CategoryRepository = mock()
        val tts: TtsManager = mock()
        val language: LanguageManager = mock()
        val categoryId = 7L
        val reviewCategories = MutableSharedFlow<Long?>(replay = 1)
        reviewCategories.tryEmit(categoryId)
        val entry = Entry(
            id = 1,
            type = EntryType.WORD,
            text = "one",
            translation = "一",
            weight = 1,
            categoryId = categoryId,
            targetLanguageCode = SupportedLanguage.ENGLISH.code
        )

        whenever(language.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(preferences.reviewCategoryId).thenReturn(reviewCategories)
        whenever(preferences.getRadioHeardEntryIds("en-US", categoryId)).thenReturn(emptySet())
        whenever(categories.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(repository.getDueEntriesForReviewByCategory("en-US", categoryId, 20))
            .thenReturn(emptyList())
        whenever(repository.getDueCountForReviewByCategory("en-US", categoryId)).thenReturn(0)
        doReturn(listOf(entry)).whenever(repository).getAllEntriesForRadio("en-US", categoryId)

        val viewModel = ReviewViewModel(repository, preferences, categories, tts, language)
        advanceUntilIdle()
        viewModel.setMode(ReviewMode.RADIO)
        advanceUntilIdle()

        reviewCategories.emit(categoryId)
        advanceUntilIdle()

        verify(repository, times(1)).getAllEntriesForRadio("en-US", categoryId)
        assertEquals(entry, viewModel.radioEntry.value)
    }

    @Test
    fun `radio loads all states for locked language and selected category without review writes`() = runTest {
        val repository: EntryRepository = mock()
        val preferences: UserPreferencesRepository = mock()
        val categories: CategoryRepository = mock()
        val tts: TtsManager = mock()
        val language: LanguageManager = mock()
        val categoryId = 7L
        val entries = listOf(
            Entry(id = 1, type = EntryType.WORD, text = "one", translation = "一", weight = 1,
                categoryId = categoryId, targetLanguageCode = SupportedLanguage.ENGLISH.code),
            Entry(id = 2, type = EntryType.SENTENCE, text = "two", translation = "二", weight = 1,
                categoryId = categoryId, isMastered = true, targetLanguageCode = SupportedLanguage.ENGLISH.code),
            Entry(id = 3, type = EntryType.WORD, text = "other", translation = "别的", weight = 1,
                categoryId = categoryId, targetLanguageCode = SupportedLanguage.SPANISH.code)
        )

        whenever(language.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(preferences.reviewCategoryId).thenReturn(MutableStateFlow(categoryId))
        whenever(preferences.getRadioHeardEntryIds("en-US", categoryId)).thenReturn(emptySet())
        whenever(categories.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(repository.getDueEntriesForReviewByCategory("en-US", categoryId, 20))
            .thenReturn(entries.take(1))
        whenever(repository.getDueCountForReviewByCategory("en-US", categoryId)).thenReturn(1)
        doReturn(entries.take(2)).whenever(repository).getAllEntriesForRadio("en-US", categoryId)

        val viewModel = ReviewViewModel(repository, preferences, categories, tts, language)
        advanceUntilIdle()
        viewModel.setMode(ReviewMode.RADIO)
        advanceUntilIdle()

        assertEquals(ReviewMode.RADIO, viewModel.mode.value)
        assertEquals(2, viewModel.radioTotal.value)
        val firstId = viewModel.radioEntry.value!!.id
        assertEquals(true, firstId == 1L || firstId == 2L)
        viewModel.radioNext()
        advanceUntilIdle()
        assertNotEquals(firstId, viewModel.radioEntry.value!!.id)
        verify(repository, never()).submitFormalReview(any(), any(), any(), any(), any())
        verify(repository).getAllEntriesForRadio("en-US", categoryId)

        // Switching modes must not throw away the daily review card state.
        val dailyEntry = viewModel.currentEntry.value
        viewModel.reveal()
        val dailyIndex = viewModel.currentIndex.value
        viewModel.setMode(ReviewMode.DAILY)
        advanceUntilIdle()
        assertEquals(dailyEntry, viewModel.currentEntry.value)
        assertEquals(dailyIndex, viewModel.currentIndex.value)
        assertEquals(true, viewModel.isRevealed.value)
        verify(preferences).setReviewRadioModeEnabled(true)
        verify(preferences).setReviewRadioModeEnabled(false)
    }

    @Test
    fun `radio advances only after both utterances and all category passes null`() = runTest {
        val repository: EntryRepository = mock()
        val preferences: UserPreferencesRepository = mock()
        val categories: CategoryRepository = mock()
        val tts: TtsManager = mock()
        val language: LanguageManager = mock()
        val entries = listOf(
            Entry(id = 11, type = EntryType.WORD, text = "first", translation = "一", weight = 1,
                targetLanguageCode = SupportedLanguage.ENGLISH.code),
            Entry(id = 12, type = EntryType.WORD, text = "second", translation = "二", weight = 1,
                targetLanguageCode = SupportedLanguage.ENGLISH.code)
        )
        val callbacks = mutableListOf<(Result<Unit>) -> Unit>()
        whenever(language.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(preferences.reviewCategoryId).thenReturn(MutableStateFlow(null))
        whenever(preferences.getRadioHeardEntryIds("en-US", null)).thenReturn(emptySet())
        whenever(categories.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(repository.getDueEntriesForReview("en-US", 20)).thenReturn(emptyList())
        whenever(repository.getDueCountForReview("en-US")).thenReturn(0)
        doReturn(entries).whenever(repository).getAllEntriesForRadio("en-US", null)
        doAnswer { invocation ->
            invocation.getArgument<() -> Unit>(1).invoke()
            callbacks += invocation.getArgument<(Result<Unit>) -> Unit>(2)
            Result.success(Unit)
        }.whenever(tts).speak(any<String>(), any(), any())

        val viewModel = ReviewViewModel(repository, preferences, categories, tts, language)
        advanceUntilIdle()
        viewModel.setMode(ReviewMode.RADIO)
        advanceUntilIdle()
        viewModel.startRadio()
        runCurrent()
        assertEquals(1, callbacks.size)
        val firstIndex = viewModel.radioIndex.value

        callbacks[0](Result.success(Unit))
        advanceTimeBy(799)
        runCurrent()
        assertEquals(1, callbacks.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, callbacks.size)

        callbacks[1](Result.success(Unit))
        advanceTimeBy(1_199)
        runCurrent()
        assertEquals(firstIndex, viewModel.radioIndex.value)
        advanceTimeBy(1)
        runCurrent()
        assertNotEquals(firstIndex, viewModel.radioIndex.value)
        viewModel.stopRadio()
        verify(repository).getAllEntriesForRadio("en-US", null)
    }

    @Test
    fun `radio stops after every entry fails and stale completion cannot restart it`() = runTest {
        val repository: EntryRepository = mock()
        val preferences: UserPreferencesRepository = mock()
        val categories: CategoryRepository = mock()
        val tts: TtsManager = mock()
        val language: LanguageManager = mock()
        val callbacks = mutableListOf<(Result<Unit>) -> Unit>()
        whenever(language.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(preferences.reviewCategoryId).thenReturn(MutableStateFlow(null))
        whenever(preferences.getRadioHeardEntryIds("en-US", null)).thenReturn(emptySet())
        whenever(categories.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(repository.getDueEntriesForReview("en-US", 20)).thenReturn(emptyList())
        whenever(repository.getDueCountForReview("en-US")).thenReturn(0)
        doReturn(listOf(Entry(id = 21, type = EntryType.WORD, text = "broken", translation = "", weight = 1)))
            .whenever(repository).getAllEntriesForRadio("en-US", null)
        doAnswer { invocation ->
            invocation.getArgument<() -> Unit>(1).invoke()
            callbacks += invocation.getArgument<(Result<Unit>) -> Unit>(2)
            Result.success(Unit)
        }.whenever(tts).speak(any<String>(), any(), any())

        val viewModel = ReviewViewModel(repository, preferences, categories, tts, language)
        advanceUntilIdle()
        viewModel.setMode(ReviewMode.RADIO)
        advanceUntilIdle()
        viewModel.startRadio()
        runCurrent()
        callbacks.single()(Result.failure(IllegalStateException("unavailable")))
        advanceUntilIdle()
        assertEquals(false, viewModel.radioIsPlaying.value)
        assertEquals(UiStrings.forLocale(java.util.Locale.getDefault()).radioStopped, viewModel.radioError.value)

        // A completion from a task cancelled by stop must not alter state.
        viewModel.startRadio()
        runCurrent()
        val indexBeforeStop = viewModel.radioIndex.value
        viewModel.stopRadio()
        callbacks.last()(Result.success(Unit))
        runCurrent()
        assertEquals(false, viewModel.radioIsPlaying.value)
        assertEquals(indexBeforeStop, viewModel.radioIndex.value)
    }

    @Test
    fun `radio resumes the persisted scope and marks an entry when playback starts`() = runTest {
        val repository: EntryRepository = mock()
        val preferences: UserPreferencesRepository = mock()
        val categories: CategoryRepository = mock()
        val tts: TtsManager = mock()
        val language: LanguageManager = mock()
        val exposure: RadioExposureRepository = mock()
        val categoryId = 9L
        val entries = listOf(
            Entry(id = 31, type = EntryType.WORD, text = "heard", translation = "已听", weight = 1,
                categoryId = categoryId, targetLanguageCode = SupportedLanguage.ENGLISH.code),
            Entry(id = 32, type = EntryType.WORD, text = "remaining", translation = "未听", weight = 1,
                categoryId = categoryId, targetLanguageCode = SupportedLanguage.ENGLISH.code)
        )
        val starts = mutableListOf<() -> Unit>()
        val callbacks = mutableListOf<(Result<Unit>) -> Unit>()

        whenever(language.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(preferences.reviewCategoryId).thenReturn(MutableStateFlow(categoryId))
        whenever(preferences.getRadioHeardEntryIds("en-US", categoryId)).thenReturn(setOf(31L))
        whenever(categories.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(repository.getDueEntriesForReviewByCategory("en-US", categoryId, 20))
            .thenReturn(emptyList())
        whenever(repository.getDueCountForReviewByCategory("en-US", categoryId)).thenReturn(0)
        doReturn(entries).whenever(repository).getAllEntriesForRadio("en-US", categoryId)
        doAnswer { invocation ->
            starts += invocation.getArgument<() -> Unit>(1)
            callbacks += invocation.getArgument<(Result<Unit>) -> Unit>(2)
            Result.success(Unit)
        }.whenever(tts).speak(any<String>(), any(), any())

        val viewModel = ReviewViewModel(repository, preferences, categories, tts, language, exposure)
        advanceUntilIdle()
        viewModel.setMode(ReviewMode.RADIO)
        advanceUntilIdle()

        assertEquals(32L, viewModel.radioEntry.value!!.id)
        viewModel.startRadio()
        runCurrent()

        verify(preferences, never()).markRadioEntryHeard("en-US", categoryId, 32L)
        starts.single().invoke()
        runCurrent()
        verify(preferences).markRadioEntryHeard("en-US", categoryId, 32L)
        verify(exposure).recordStarted(org.mockito.kotlin.eq(32L), any())
        assertEquals(1, callbacks.size)
        viewModel.stopRadio()
    }

    @Test
    fun `radio clears only the exhausted scope before choosing a new round`() = runTest {
        val repository: EntryRepository = mock()
        val preferences: UserPreferencesRepository = mock()
        val categories: CategoryRepository = mock()
        val tts: TtsManager = mock()
        val language: LanguageManager = mock()
        val categoryId = 10L
        val entries = listOf(
            Entry(id = 41, type = EntryType.WORD, text = "one", translation = "一", weight = 1,
                categoryId = categoryId, targetLanguageCode = SupportedLanguage.ENGLISH.code),
            Entry(id = 42, type = EntryType.WORD, text = "two", translation = "二", weight = 1,
                categoryId = categoryId, targetLanguageCode = SupportedLanguage.ENGLISH.code)
        )

        whenever(language.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(preferences.reviewCategoryId).thenReturn(MutableStateFlow(categoryId))
        whenever(preferences.getRadioHeardEntryIds("en-US", categoryId)).thenReturn(setOf(41L, 42L))
        whenever(categories.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(repository.getDueEntriesForReviewByCategory("en-US", categoryId, 20))
            .thenReturn(emptyList())
        whenever(repository.getDueCountForReviewByCategory("en-US", categoryId)).thenReturn(0)
        doReturn(entries).whenever(repository).getAllEntriesForRadio("en-US", categoryId)

        val viewModel = ReviewViewModel(repository, preferences, categories, tts, language)
        advanceUntilIdle()
        viewModel.setMode(ReviewMode.RADIO)
        advanceUntilIdle()

        verify(preferences).setRadioHeardEntryIds("en-US", categoryId, emptySet())
        assertEquals(true, viewModel.radioEntry.value!!.id in setOf(41L, 42L))
    }

    @Test
    fun `radio naturally selects new entries and prunes deleted ids`() = runTest {
        val repository: EntryRepository = mock()
        val preferences: UserPreferencesRepository = mock()
        val categories: CategoryRepository = mock()
        val tts: TtsManager = mock()
        val language: LanguageManager = mock()
        val categoryId = 11L
        val entries = listOf(
            Entry(id = 51, type = EntryType.WORD, text = "old one", translation = "旧一", weight = 1,
                categoryId = categoryId, targetLanguageCode = SupportedLanguage.ENGLISH.code),
            Entry(id = 52, type = EntryType.WORD, text = "old two", translation = "旧二", weight = 1,
                categoryId = categoryId, targetLanguageCode = SupportedLanguage.ENGLISH.code),
            Entry(id = 53, type = EntryType.WORD, text = "new", translation = "新", weight = 1,
                categoryId = categoryId, targetLanguageCode = SupportedLanguage.ENGLISH.code)
        )

        whenever(language.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(preferences.reviewCategoryId).thenReturn(MutableStateFlow(categoryId))
        whenever(preferences.getRadioHeardEntryIds("en-US", categoryId))
            .thenReturn(setOf(51L, 52L, 999L))
        whenever(categories.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(repository.getDueEntriesForReviewByCategory("en-US", categoryId, 20))
            .thenReturn(emptyList())
        whenever(repository.getDueCountForReviewByCategory("en-US", categoryId)).thenReturn(0)
        doReturn(entries).whenever(repository).getAllEntriesForRadio("en-US", categoryId)

        val viewModel = ReviewViewModel(repository, preferences, categories, tts, language)
        advanceUntilIdle()
        viewModel.setMode(ReviewMode.RADIO)
        advanceUntilIdle()

        assertEquals(53L, viewModel.radioEntry.value!!.id)
        verify(preferences).setRadioHeardEntryIds("en-US", categoryId, setOf(51L, 52L))
    }

    @Test
    fun `radio automatically starts a new round without repeating the boundary entry`() = runTest {
        val repository: EntryRepository = mock()
        val preferences: UserPreferencesRepository = mock()
        val categories: CategoryRepository = mock()
        val tts: TtsManager = mock()
        val language: LanguageManager = mock()
        val entries = listOf(
            Entry(id = 61, type = EntryType.WORD, text = "heard", translation = "已听", weight = 1,
                targetLanguageCode = SupportedLanguage.ENGLISH.code),
            Entry(id = 62, type = EntryType.WORD, text = "last", translation = "最后", weight = 1,
                targetLanguageCode = SupportedLanguage.ENGLISH.code)
        )
        val callbacks = mutableListOf<(Result<Unit>) -> Unit>()

        whenever(language.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(preferences.reviewCategoryId).thenReturn(MutableStateFlow(null))
        whenever(preferences.getRadioHeardEntryIds("en-US", null)).thenReturn(setOf(61L))
        whenever(categories.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(repository.getDueEntriesForReview("en-US", 20)).thenReturn(emptyList())
        whenever(repository.getDueCountForReview("en-US")).thenReturn(0)
        doReturn(entries).whenever(repository).getAllEntriesForRadio("en-US", null)
        doAnswer { invocation ->
            invocation.getArgument<() -> Unit>(1).invoke()
            callbacks += invocation.getArgument<(Result<Unit>) -> Unit>(2)
            Result.success(Unit)
        }.whenever(tts).speak(any<String>(), any(), any())

        val viewModel = ReviewViewModel(repository, preferences, categories, tts, language)
        advanceUntilIdle()
        viewModel.setMode(ReviewMode.RADIO)
        advanceUntilIdle()
        assertEquals(62L, viewModel.radioEntry.value!!.id)

        viewModel.startRadio()
        runCurrent()
        callbacks[0](Result.success(Unit))
        advanceTimeBy(800)
        runCurrent()
        callbacks[1](Result.success(Unit))
        advanceTimeBy(1_200)
        runCurrent()

        verify(preferences).setRadioHeardEntryIds("en-US", null, emptySet())
        assertEquals(61L, viewModel.radioEntry.value!!.id)
        viewModel.stopRadio()
    }

    @Test
    fun `completed only scope shows empty state without falling back to all and keeps undo window non-destructive`() = runTest {
        val repository: EntryRepository = mock()
        val preferences: UserPreferencesRepository = mock()
        val categories: CategoryRepository = mock()
        val tts: TtsManager = mock()
        val language: LanguageManager = mock()
        val masteredEntry = Entry(
            id = 71,
            type = EntryType.SENTENCE,
            text = "Break a leg",
            translation = "祝你好运",
            weight = 1,
            isMastered = true,
            targetLanguageCode = SupportedLanguage.ENGLISH.code
        )

        whenever(language.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(preferences.reviewCategoryId).thenReturn(MutableStateFlow(null))
        whenever(preferences.getReviewRadioScope())
            .thenReturn(com.example.phraseecho.domain.model.RadioScope.ALL)
        whenever(preferences.getRadioHeardEntryIds("en-US", null)).thenReturn(emptySet())
        whenever(
            preferences.getRadioHeardEntryIds(
                "en-US",
                null,
                com.example.phraseecho.domain.model.RadioScope.COMPLETED_ONLY
            )
        ).thenReturn(emptySet())
        whenever(categories.getAllCategories()).thenReturn(flowOf(emptyList<Category>()))
        whenever(repository.getDueEntriesForReview("en-US", 20)).thenReturn(emptyList())
        whenever(repository.getDueCountForReview("en-US")).thenReturn(0)
        doReturn(listOf(masteredEntry)).whenever(repository).getAllEntriesForRadio("en-US", null)
        doReturn(emptyList<Entry>()).whenever(repository).getCompletedEntriesForRadio("en-US", null)
        doReturn(
            EntryRepository.RetrainResult.Success(
                entry = masteredEntry.copy(isMastered = false),
                reviewLog = com.example.phraseecho.data.local.entity.ReviewLog(
                    id = 1L,
                    entryId = 71L,
                    grade = 1,
                    levelBefore = 3,
                    levelAfter = 2,
                    reviewedAt = 100L,
                    scheduledDueAt = 90L
                )
            )
        ).whenever(repository).retrainCompletedEntry(org.mockito.kotlin.eq(71L), org.mockito.kotlin.eq("en-US"), any())

        val viewModel = ReviewViewModel(repository, preferences, categories, tts, language)
        advanceUntilIdle()
        viewModel.setMode(ReviewMode.RADIO)
        advanceUntilIdle()
        assertEquals(71L, viewModel.radioEntry.value?.id)

        // Request retrain and undo before 5s: nothing committed to DB
        viewModel.requestRadioRetrain()
        assertEquals(71L, viewModel.pendingRetrainEntryId.value)
        advanceTimeBy(3_000)
        viewModel.undoRadioRetrain()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(null, viewModel.pendingRetrainEntryId.value)
        verify(repository, never()).retrainCompletedEntry(any(), any(), any())

        // Request retrain and let 5s window expire: commits to DB
        viewModel.requestRadioRetrain()
        advanceTimeBy(5_000)
        runCurrent()
        verify(repository).retrainCompletedEntry(org.mockito.kotlin.eq(71L), org.mockito.kotlin.eq("en-US"), any())
        assertEquals(setOf(71L), viewModel.retrainedEntryIds.value)

        // Switch to COMPLETED_ONLY when empty: stays empty and does not fall back to ALL
        viewModel.setRadioScope(com.example.phraseecho.domain.model.RadioScope.COMPLETED_ONLY)
        advanceUntilIdle()
        assertEquals(com.example.phraseecho.domain.model.RadioScope.COMPLETED_ONLY, viewModel.radioScope.value)
        assertEquals(0, viewModel.radioTotal.value)
        assertEquals(null, viewModel.radioEntry.value)
    }

}
