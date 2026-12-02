package com.example.phraseecho.ui.viewmodel

import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.TranslationTarget
import com.example.phraseecho.domain.systemPreferredLocales
import com.example.phraseecho.domain.manager.AudioRecorderManager
import com.example.phraseecho.domain.manager.CategoryManager
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.manager.NetworkMonitorManager
import com.example.phraseecho.domain.manager.TranslationManager
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.domain.usecase.AnalyzeEntryUseCase
import com.example.phraseecho.domain.usecase.CancelWhisperRecordingUseCase
import com.example.phraseecho.domain.usecase.PrepareWhisperPreviewUseCase
import com.example.phraseecho.domain.usecase.SaveEntryUseCase
import com.example.phraseecho.domain.usecase.StartWhisperRecordingUseCase
import com.example.phraseecho.domain.usecase.StopWhisperRecordingUseCase
import com.example.phraseecho.domain.usecase.TranslateTextUseCase
import com.example.phraseecho.domain.model.RecordingState
import com.example.phraseecho.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.Mockito.mockStatic

@OptIn(ExperimentalCoroutinesApi::class)
class AddEntryViewModelSmokeTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `isGroqAvailable should be true when network and api key are both available`() = runTest {
        val viewModel = buildViewModel(
            networkAvailable = true,
            groqApiKey = "test-key",
            modelDownloadSuccess = true
        )

        advanceUntilIdle()
        assertEquals(true, viewModel.isGroqAvailable.value)
        assertEquals(AddEntryViewModel.ModelDownloadStatus.Ready, viewModel.modelDownloadStatus.value)
    }

    @Test
    fun `isGroqAvailable should be false when network is unavailable`() = runTest {
        val viewModel = buildViewModel(
            networkAvailable = false,
            groqApiKey = "test-key",
            modelDownloadSuccess = true
        )

        advanceUntilIdle()
        assertEquals(false, viewModel.isGroqAvailable.value)
    }

    @Test
    fun `groqEnabled starts in system mode before and after preferences are collected`() = runTest {
        val viewModel = buildViewModel(
            networkAvailable = true,
            groqApiKey = "test-key",
            groqPreference = false,
            modelDownloadSuccess = true
        )

        assertEquals(false, viewModel.groqEnabled.value)
        advanceUntilIdle()
        assertEquals(false, viewModel.groqEnabled.value)
    }

    @Test
    fun `whisper recording does not start when Groq is enabled but currently unavailable`() = runTest {
        val startUseCase: StartWhisperRecordingUseCase = mock()
        val viewModel = buildViewModel(
            networkAvailable = false,
            groqApiKey = "test-key",
            groqPreference = true,
            startWhisperRecordingUseCase = startUseCase,
            modelDownloadSuccess = true
        )

        viewModel.startWhisperRecording()
        advanceUntilIdle()

        verify(startUseCase, never()).invoke(any())
    }

    @Test
    fun `empty recording resets immediately without emitting an error`() = runTest {
        val startUseCase: StartWhisperRecordingUseCase = mock()
        val stopUseCase: StopWhisperRecordingUseCase = mock()
        whenever(startUseCase.invoke(true)).thenReturn(
            StartWhisperRecordingUseCase.Output.Success("recording.m4a")
        )
        whenever(stopUseCase.invoke(any())).thenReturn(
            StopWhisperRecordingUseCase.Output.NoInput
        )
        val viewModel = buildViewModel(
            networkAvailable = true,
            groqApiKey = "test-key",
            groqPreference = true,
            startWhisperRecordingUseCase = startUseCase,
            stopWhisperRecordingUseCase = stopUseCase,
            modelDownloadSuccess = true
        )
        advanceUntilIdle()
        viewModel.startWhisperRecording()
        runCurrent()
        assertEquals(true, viewModel.recordingState.value is RecordingState.Recording)
        viewModel.stopWhisperRecording()
        runCurrent()

        assertEquals(RecordingState.Idle, viewModel.recordingState.value)

        viewModel.startWhisperRecording()
        runCurrent()

        assertEquals(true, viewModel.recordingState.value is RecordingState.Recording)
        verify(startUseCase, org.mockito.kotlin.times(2)).invoke(true)

        viewModel.stopWhisperRecording()
        runCurrent()
        assertEquals(RecordingState.Idle, viewModel.recordingState.value)
    }

    @Test
    fun `empty transcription completes without speaking or emitting an error`() = runTest {
        val startUseCase: StartWhisperRecordingUseCase = mock()
        val stopUseCase: StopWhisperRecordingUseCase = mock()
        val previewUseCase: PrepareWhisperPreviewUseCase = mock()
        val ttsManager: TtsManager = mock()
        whenever(startUseCase.invoke(true)).thenReturn(
            StartWhisperRecordingUseCase.Output.Success("recording.m4a")
        )
        whenever(stopUseCase.invoke(any())).thenReturn(
            StopWhisperRecordingUseCase.Output.NoInput
        )
        whenever(previewUseCase.invoke(any())).thenReturn(
            PrepareWhisperPreviewUseCase.Output(recognizedText = "", duplicateId = null)
        )
        val viewModel = buildViewModel(
            networkAvailable = true,
            groqApiKey = "test-key",
            groqPreference = true,
            startWhisperRecordingUseCase = startUseCase,
            stopWhisperRecordingUseCase = stopUseCase,
            prepareWhisperPreviewUseCase = previewUseCase,
            ttsManager = ttsManager,
            modelDownloadSuccess = true
        )
        advanceUntilIdle()

        viewModel.startWhisperRecording()
        runCurrent()
        viewModel.stopWhisperRecording()
        advanceUntilIdle()

        assertEquals(RecordingState.Idle, viewModel.recordingState.value)
        verify(ttsManager, never()).speak("")
    }

    @Test
    fun `switching translation target to learning language replaces stale translation with source text`() = runTest {
        @Suppress("UNCHECKED_CAST")
        val systemLocales = mockStatic(
            Class.forName("com.example.phraseecho.domain.TranslationTargetKt") as Class<Any>
        )
        systemLocales.`when`<List<java.util.Locale>> { systemPreferredLocales() }
            .thenReturn(listOf(java.util.Locale.ENGLISH))
        val translationTarget = MutableStateFlow<TranslationTarget>(
            TranslationTarget.Manual(SupportedLanguage.SPANISH)
        )
        val translateTextUseCase: TranslateTextUseCase = mock()
        whenever(
            translateTextUseCase.invoke(
                "hello",
                SupportedLanguage.ENGLISH,
                SupportedLanguage.SPANISH
            )
        ).thenReturn(TranslateTextUseCase.Output.Success("hola"))
        val viewModel = buildViewModel(
            networkAvailable = true,
            groqApiKey = "test-key",
            modelDownloadSuccess = true,
            translationTargetFlow = translationTarget,
            translateTextUseCase = translateTextUseCase
        )
        advanceUntilIdle()

        viewModel.onTextChanged("hello")
        advanceUntilIdle()
        viewModel.updateManualTranslation("stale translation")

        translationTarget.value = TranslationTarget.Manual(SupportedLanguage.ENGLISH)
        advanceUntilIdle()

        assertEquals("hello", viewModel.translatedText.value)
        systemLocales.close()
    }

    private fun buildViewModel(
        networkAvailable: Boolean,
        groqApiKey: String?,
        groqPreference: Boolean = true,
        startWhisperRecordingUseCase: StartWhisperRecordingUseCase = mock(),
        stopWhisperRecordingUseCase: StopWhisperRecordingUseCase = mock(),
        prepareWhisperPreviewUseCase: PrepareWhisperPreviewUseCase = mock(),
        ttsManager: TtsManager = mock(),
        modelDownloadSuccess: Boolean,
        translationTargetFlow: Flow<TranslationTarget> = flowOf(TranslationTarget.FollowSystem),
        translateTextUseCase: TranslateTextUseCase = mock()
    ): AddEntryViewModel {
        val entryRepository: EntryRepository = mock()
        val translationManager: TranslationManager = mock()
        val userPreferencesRepository: UserPreferencesRepository = mock()
        val categoryManager: CategoryManager = mock()
        val analyzeEntryUseCase: AnalyzeEntryUseCase = mock()
        val audioRecorder: AudioRecorderManager = mock()
        val networkMonitor: NetworkMonitorManager = mock()
        val languageManager: LanguageManager = mock()
        val saveEntryUseCase: SaveEntryUseCase = mock()
        val cancelWhisperRecordingUseCase: CancelWhisperRecordingUseCase = mock()

        runBlocking {
            whenever(translationManager.downloadModelIfNeeded()).thenReturn(modelDownloadSuccess)
        }
        whenever(networkMonitor.isNetworkAvailable).thenReturn(MutableStateFlow(networkAvailable))
        whenever(languageManager.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        whenever(userPreferencesRepository.groqApiKey).thenReturn(flowOf(groqApiKey))
        whenever(userPreferencesRepository.groqEnabled).thenReturn(flowOf(groqPreference))
        whenever(userPreferencesRepository.translationTarget).thenReturn(translationTargetFlow)
        whenever(userPreferencesRepository.aiEnabled).thenReturn(flowOf(true))
        whenever(categoryManager.categories).thenReturn(flowOf(emptyList<Category>()))
        whenever(categoryManager.currentCategory).thenReturn(flowOf<Category?>(null))
        whenever(categoryManager.getCategoryCounts(any<Flow<String>>())).thenReturn(flowOf(emptyMap()))
        whenever(categoryManager.getGlobalCategoryCounts()).thenReturn(flowOf(emptyMap<Long, Int>()))

        return AddEntryViewModel(
            entryRepository = entryRepository,
            translationManager = translationManager,
            userPreferencesRepository = userPreferencesRepository,
            categoryManager = categoryManager,
            analyzeEntryUseCase = analyzeEntryUseCase,
            ttsManager = ttsManager,
            audioRecorder = audioRecorder,
            networkMonitor = networkMonitor,
            languageManager = languageManager,
            translateTextUseCase = translateTextUseCase,
            saveEntryUseCase = saveEntryUseCase,
            prepareWhisperPreviewUseCase = prepareWhisperPreviewUseCase,
            startWhisperRecordingUseCase = startWhisperRecordingUseCase,
            stopWhisperRecordingUseCase = stopWhisperRecordingUseCase,
            cancelWhisperRecordingUseCase = cancelWhisperRecordingUseCase
        )
    }
}
