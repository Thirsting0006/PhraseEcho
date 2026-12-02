package com.example.phraseecho.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.LanguageCount
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.data.repository.CategoryRepository

import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.TranslationTarget
import com.example.phraseecho.domain.TranslationRequestIdentity
import com.example.phraseecho.domain.systemPreferredLocales
import com.example.phraseecho.domain.TranslationResult
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.manager.AudioRecorderManager
import com.example.phraseecho.domain.manager.CategoryManager
import com.example.phraseecho.domain.manager.TranslationManager
import com.example.phraseecho.domain.manager.NetworkMonitorManager
import com.example.phraseecho.domain.usecase.AnalyzeEntryUseCase
import com.example.phraseecho.domain.usecase.CancelWhisperRecordingUseCase
import com.example.phraseecho.domain.usecase.PrepareWhisperPreviewUseCase
import com.example.phraseecho.domain.usecase.SaveEntryUseCase
import com.example.phraseecho.domain.usecase.StartWhisperRecordingUseCase
import com.example.phraseecho.domain.usecase.StopWhisperRecordingUseCase
import com.example.phraseecho.domain.usecase.TranslateTextUseCase
import com.example.phraseecho.domain.model.RecordingState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

data class CategoryDeletionImpact(
    val category: Category,
    val languageCounts: List<LanguageCount>
) {
    val totalCount: Int = languageCounts.sumOf { it.count }
}


@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class AddEntryViewModel @Inject constructor(
    private val entryRepository: EntryRepository,
    private val translationManager: TranslationManager, // Phase 141: Use TranslationManager
    private val userPreferencesRepository: UserPreferencesRepository,
    private val categoryManager: CategoryManager,
    private val analyzeEntryUseCase: AnalyzeEntryUseCase,
    private val ttsManager: TtsManager,
    private val audioRecorder: AudioRecorderManager,
    private val networkMonitor: NetworkMonitorManager, // Phase 141: Use NetworkMonitorManager
    private val languageManager: LanguageManager, // Phase 140
    private val translateTextUseCase: TranslateTextUseCase,
    private val saveEntryUseCase: SaveEntryUseCase,
    private val prepareWhisperPreviewUseCase: PrepareWhisperPreviewUseCase,
    private val startWhisperRecordingUseCase: StartWhisperRecordingUseCase,
    private val stopWhisperRecordingUseCase: StopWhisperRecordingUseCase,
    private val cancelWhisperRecordingUseCase: CancelWhisperRecordingUseCase
) : ViewModel() {

    companion object {
        private const val TAG = "AddEntryViewModel"
    }
    
    // Phase 129: TTS removed - now using injected TtsManager
    
    // Phase 138: Recording state management
    private val _recordingState = MutableStateFlow<RecordingState>(RecordingState.Idle)
    val recordingState = _recordingState.asStateFlow()
    
    // Derived properties exposed directly to UI
    val isRecording: StateFlow<Boolean> = _recordingState
        .map { it is RecordingState.Recording }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    
    // Phase 141: Use NetworkMonitorManager (no need to create our own flow)
    private val networkAvailableFlow: StateFlow<Boolean> = networkMonitor.isNetworkAvailable
    
    // Groq availability state exposed to UI (combines network status and API key)
    val isGroqAvailable: StateFlow<Boolean> = combine(
        networkAvailableFlow,
        userPreferencesRepository.groqApiKey
    ) { hasNetwork, apiKey ->
        val available = hasNetwork && !apiKey.isNullOrBlank()
        Log.d("AddEntryViewModel", "Groq availability changed: $available (network=$hasNetwork, keyEmpty=${apiKey.isNullOrBlank()})")
        available
    }.stateIn(
        scope = viewModelScope,
        // Eagerly collect on creation so availability doesn't drop after 5s idle
        started = SharingStarted.Eagerly,
        // Synchronous initial check to avoid a brief false flicker on foreground resume
        initialValue = run {
            val initialNetwork = networkMonitor.isNetworkAvailable.value
            val initialKey = runBlocking(Dispatchers.IO) {
                // Single read of current key
                userPreferencesRepository.groqApiKey.first()
            }
            initialNetwork && !initialKey.isNullOrBlank()
        }
    )
    
    private var recordingTimerJob: Job? = null

    // Translation state
    private val _translatedText = MutableStateFlow("")
    val translatedText: StateFlow<String> = _translatedText.asStateFlow()

    private val _isTranslating = MutableStateFlow(false)
    val isTranslating: StateFlow<Boolean> = _isTranslating.asStateFlow()

    private val _modelDownloadStatus = MutableStateFlow<ModelDownloadStatus>(ModelDownloadStatus.Idle)
    val modelDownloadStatus: StateFlow<ModelDownloadStatus> = _modelDownloadStatus.asStateFlow()

    // Save state
    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    // AI analysis result state
    private val _aiResult = MutableStateFlow<TranslationResult?>(null)
    val aiResult = _aiResult.asStateFlow()

    // Translation job handle
    private var translateJob: Job? = null

    // Preview tracking
    private var lastPreviewedText: String? = null
    private var lastPreviewedId: Long? = null

    // Current input text for live duplicate detection
    private val _recognizedText = MutableStateFlow("")
    
    // Exposed recognizedText as the single source of truth
    val recognizedText: StateFlow<String> = _recognizedText.asStateFlow()
    
    // saveMutex is injected via constructor
    
    // UUID for tracking input revisions
    private var currentInputId = UUID.randomUUID().toString()
    
    // The learning language is independent from the translation target and UI locale.
    val currentLanguage: StateFlow<SupportedLanguage?> = languageManager.currentLanguage

    val translationTarget: StateFlow<TranslationTarget> = userPreferencesRepository.translationTarget
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = TranslationTarget.FollowSystem
        )

    // Groq enabled status for UI
    val groqEnabled: StateFlow<Boolean> = userPreferencesRepository.groqEnabled
        .stateIn(viewModelScope, ViewModelDefaults.WhileSubscribed, false)

    // Reactive duplicate detection: flatMapLatest cancels stale DB lookups on new input
    private val duplicateEntry: StateFlow<Entry?> = _recognizedText
        .debounce(150)
        .combine(currentLanguage) { text, language -> text to language?.code }
        .flatMapLatest { (text, langCode) ->
            if (text.isBlank() || langCode.isNullOrBlank()) {
                flowOf<Entry?>(null)
            } else {
                flow {
                    try {
                        val duplicate = entryRepository.findDuplicateCandidate(text, langCode)
                        emit(duplicate)
                        Log.d("AddEntryViewModel", "🔍 Duplicate found: ${duplicate?.id} for text='$text'")
                    } catch (e: Exception) {
                        Log.e("AddEntryViewModel", "🔍 Error finding duplicate", e)
                        emit(null)
                    }
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        )
    
    // The inline marker only exposes the existing review count; it does not
    // change duplicate-save behavior or participate in TTS decisions.
    val duplicateReviewCount: StateFlow<Int?> = duplicateEntry
        .map { duplicate -> duplicate?.totalReviews }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        )

    // Phase 112: AI Master Switch State for UI Placeholder
    val isAiEnabled: StateFlow<Boolean> = userPreferencesRepository.aiEnabled
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = false
        )

    // Subtle inline UI feedback replacing snackbars
    private val _aiFeedbackInfo = MutableStateFlow<String?>(null)
    val aiFeedbackInfo = _aiFeedbackInfo.asStateFlow()

    // Phase 122: Category Management
    // Delegated to CategoryManager
    val categories: StateFlow<List<Category>> = categoryManager.categories
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = emptyList()
        )
    
    val currentCategory: StateFlow<Category?> = categoryManager.currentCategory
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = null
        )
    
    /**
     * Per-category entry counts delegated to CategoryManager.
     */
    val categoryCounts: StateFlow<Map<Long, Int>> = categoryManager
        .getCategoryCounts(currentLanguage.filterNotNull().map { it.code })
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = emptyMap()
        )
    
    private val _categoryDeletionImpact = MutableStateFlow<CategoryDeletionImpact?>(null)
    val categoryDeletionImpact = _categoryDeletionImpact.asStateFlow()
    
    // Phase 122: Snackbar messages for category operations
    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage = _snackbarMessage.asStateFlow()
    
    fun clearSnackbarMessage() {
        _snackbarMessage.value = null
    }
    
    fun selectCategory(category: Category) {
        viewModelScope.launch {
            try {
                categoryManager.selectCategory(category.id)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to select category: ${category.id}", e)
            }
        }
    }
    
    /**
     * Create a new category
     * Delegated to CategoryManager.
     */
    fun createCategory(name: String) {
        if (name.isBlank()) return
        
        viewModelScope.launch {
            try {
                categoryManager.createCategory(name)
            } catch (e: IllegalArgumentException) {
                _snackbarMessage.value = e.message.orEmpty()
            } catch (e: Exception) {
                _snackbarMessage.value = UiStrings.forLocale(Locale.getDefault())
                    .actionErrorFormat.format(e.localizedMessage.orEmpty())
                Log.e("AddEntryViewModel", "Failed to create category", e)
            }
        }
    }
    
    /**
     * Delete a category safely
     * Deletes a category directly (confirmation dialog is handled by UI).
     */
    fun deleteCategory(category: Category) {
        viewModelScope.launch {
            try {
                categoryManager.deleteCategory(category)
            } catch (e: IllegalArgumentException) {
                _snackbarMessage.value = e.message.orEmpty()
            } catch (e: Exception) {
                _snackbarMessage.value = UiStrings.forLocale(Locale.getDefault())
                    .actionDeleteErrorFormat.format(e.localizedMessage.orEmpty())
                Log.e("AddEntryViewModel", "deleteCategory failed", e)
            }
        }
    }

    fun prepareCategoryDeletion(category: Category) {
        viewModelScope.launch {
            try {
                val counts = categoryManager.getDeletionLanguageCounts(category.id)
                _categoryDeletionImpact.value = CategoryDeletionImpact(category, counts)
            } catch (e: Exception) {
                _snackbarMessage.value = UiStrings.forLocale(Locale.getDefault())
                    .actionErrorFormat.format(e.localizedMessage.orEmpty())
                Log.e("AddEntryViewModel", "prepareCategoryDeletion failed", e)
            }
        }
    }

    fun clearCategoryDeletionImpact() {
        _categoryDeletionImpact.value = null
    }
    
    /**
     * Update an existing category name
     * Delegated to CategoryManager.
     */
    fun updateCategory(category: Category, newName: String) {
        val trimmedName = newName.trim()
        if (trimmedName.isBlank() || trimmedName == category.name) return
        
        viewModelScope.launch {
            try {
                categoryManager.updateCategory(category, trimmedName)
            } catch (e: IllegalArgumentException) {
                _snackbarMessage.value = e.message.orEmpty()
            } catch (e: Exception) {
                _snackbarMessage.value = UiStrings.forLocale(Locale.getDefault())
                    .actionUpdateErrorFormat.format(e.localizedMessage.orEmpty())
                Log.e("AddEntryViewModel", "updateCategory failed", e)
            }
        }
    }

    // UI events
    sealed class AddEntryUiEvent {
        data object SaveSuccess : AddEntryUiEvent()
        data class SaveError(val message: String) : AddEntryUiEvent()
        data class RecordingError(val message: String) : AddEntryUiEvent()
    }
    
    private val _uiEvent = MutableSharedFlow<AddEntryUiEvent>(extraBufferCapacity = 1)
    val uiEvent = _uiEvent.asSharedFlow()

    sealed class ModelDownloadStatus {
        object Idle : ModelDownloadStatus()
        object Downloading : ModelDownloadStatus()
        object Ready : ModelDownloadStatus()
        data class Error(val message: String) : ModelDownloadStatus()
    }

    init {
        // Phase 141: Use TranslationManager
        viewModelScope.launch {
            try {
                _modelDownloadStatus.value = ModelDownloadStatus.Downloading
                val success = translationManager.downloadModelIfNeeded()
                _modelDownloadStatus.value = if (success) {
                    ModelDownloadStatus.Ready
                } else {
                    ModelDownloadStatus.Error(UiStrings.forLocale(Locale.getDefault()).translationModelError)
                }
            } catch (e: Exception) {
                Log.e("AddEntryViewModel", "Failed to initialize translation", e)
                _modelDownloadStatus.value = ModelDownloadStatus.Error(
                    UiStrings.forLocale(Locale.getDefault()).actionErrorFormat.format(e.message.orEmpty())
                )
            }
        }

        // A target change must retranslate only the current unsaved draft. Saved
        // entries never flow through this state.
        viewModelScope.launch {
            translationTarget
                .drop(1)
                .distinctUntilChanged()
                .collect { requestTranslationForCurrentDraft() }
        }
        viewModelScope.launch {
            currentLanguage
                .drop(1)
                .distinctUntilChanged()
                .collect { requestTranslationForCurrentDraft() }
        }
        
        // Phase 129: initTTS removed - TTS now managed globally by TtsManager
    }

    // Phase 129: initTTS removed - TTS now managed globally by TtsManager

    /**
     * Phase 144: Simplified TTS call
     */
    fun speakText(text: String) {
        viewModelScope.launch {
            ttsManager.speak(text).onFailure {
                _aiFeedbackInfo.value = UiStrings.forLocale(Locale.getDefault())
                    .actionSpeakErrorFormat.format(it.message.orEmpty())
            }
        }
    }
    
    fun clearTranslation() {
        _translatedText.value = ""
    }

    fun updateManualTranslation(text: String) {
        _translatedText.value = text
    }

    // Update state immediately so live typing reflects in UI without delay
    fun onTextChanged(newText: String) {
        // Preserve raw user input (including trailing spaces) in UI; trimming happens in the data layer.
        _recognizedText.value = newText
        
        Log.d("AddEntryViewModel", "onTextChanged: '$newText' (length: ${newText.length})")
        Log.d("AddEntryViewModel", "Language: ${currentLanguage.value?.code ?: "unknown"}")
        
        // 1. Generate new revision ID
        currentInputId = UUID.randomUUID().toString()
        val inputId = currentInputId

        // 2. Clear stale transient state
        _aiResult.value = null
        _aiFeedbackInfo.value = null
        translateJob?.cancel()

        // 3. Clear translation if trimmed input is blank
        if (newText.trim().isBlank()) {
            _translatedText.value = ""
            return
        }

        requestTranslation(newText, inputId)
    }

    private fun requestTranslationForCurrentDraft() {
        val text = _recognizedText.value
        if (text.trim().isBlank()) return
        currentInputId = UUID.randomUUID().toString()
        _aiResult.value = null
        _aiFeedbackInfo.value = null
        translateJob?.cancel()
        requestTranslation(text, currentInputId)
    }

    private fun requestTranslation(text: String, inputId: String) {
        val sourceLanguage = currentLanguage.value ?: run {
            _aiFeedbackInfo.value = UiStrings.forLocale(Locale.getDefault()).settingsLearningLanguageUnavailable
            return
        }
        val targetLanguage = translationTarget.value.resolve(systemPreferredLocales())
        if (targetLanguage == null) {
            _aiFeedbackInfo.value = UiStrings.forLocale(Locale.getDefault()).settingsTranslationChoosePrompt
            return
        }

        val identity = TranslationRequestIdentity(
            text = text.trim(),
            sourceLanguageCode = sourceLanguage.code,
            targetLanguageCode = targetLanguage.code
        )
        if (sourceLanguage == targetLanguage) {
            _translatedText.value = text.trim()
            return
        }

        Log.d("AddEntryViewModel", "Triggering translation for: ${text.take(30)}...")
        _translatedText.value = ""
        translateJob = viewModelScope.launch {
            when (val translation = translateTextUseCase(text.trim(), sourceLanguage, targetLanguage)) {
                is TranslateTextUseCase.Output.Success -> {
                    if (inputId == currentInputId && isCurrentTranslation(identity)) {
                        _translatedText.value = translation.translation
                    }
                }
                is TranslateTextUseCase.Output.ModelDownloading -> {
                    if (inputId == currentInputId && isCurrentTranslation(identity)) {
                        _translatedText.value = UiStrings.forLocale(Locale.getDefault()).inputLoadingTranslation
                    }
                }
                is TranslateTextUseCase.Output.Failure -> {
                    if (inputId == currentInputId && isCurrentTranslation(identity)) {
                        Log.e("AddEntryViewModel", "Translation failed: ${translation.message}")
                    }
                }
            }
        }
    }

    private fun isCurrentTranslation(identity: TranslationRequestIdentity): Boolean {
        val source = currentLanguage.value ?: return false
        val target = translationTarget.value.resolve(systemPreferredLocales()) ?: return false
        return identity == TranslationRequestIdentity(
            text = _recognizedText.value.trim(),
            sourceLanguageCode = source.code,
            targetLanguageCode = target.code
        )
    }

    // Phase 126: Manual AI Trigger Only - Simplified
    fun onManualAnalyzeClicked() {
        val text = _recognizedText.value
        if (text.isBlank()) return

        viewModelScope.launch {
            _isTranslating.value = true
            
            val sourceLanguage = currentLanguage.value
            val targetLanguage = translationTarget.value.resolve(systemPreferredLocales())
            if (sourceLanguage == null) {
                _aiFeedbackInfo.value = UiStrings.forLocale(Locale.getDefault()).settingsLearningLanguageUnavailable
                _isTranslating.value = false
                return@launch
            }
            if (targetLanguage == null) {
                _aiFeedbackInfo.value = UiStrings.forLocale(Locale.getDefault()).settingsTranslationChoosePrompt
                _isTranslating.value = false
                return@launch
            }
            val sourceLangName = sourceLanguage.displayName(Locale.ENGLISH)
            val targetLang = targetLanguage.displayName(Locale.ENGLISH)
            val langCode = sourceLanguage.code
            val identity = TranslationRequestIdentity(text.trim(), sourceLanguage.code, targetLanguage.code)

            when (
                val analysis = analyzeEntryUseCase(
                    AnalyzeEntryUseCase.Input(
                        text = text,
                        sourceLang = sourceLangName,
                        targetLang = targetLang,
                        langCode = langCode
                    )
                )
            ) {
                is AnalyzeEntryUseCase.Output.Success -> {
                    // Stale check: update UI only if user has not modified input since request start
                    if (isCurrentTranslation(identity)) {
                        _aiResult.value = analysis.result
                        _translatedText.value = analysis.result.translation
                        _aiFeedbackInfo.value = analysis.feedbackMessage
                    }
                }
                is AnalyzeEntryUseCase.Output.Failure -> {
                    Log.e(TAG, "AI Analysis Failed: ${analysis.userMessage}")
                    _aiFeedbackInfo.value = analysis.userMessage
                }
            }
            
            _isTranslating.value = false
        }
    }

    // Task 4: Upgrade saveEntry Logic (Smart Save)
    // Phase 121: Updated to use categoryName instead of SceneType
    fun saveEntry(text: String, categoryName: String = "General", translation: String) {
        if (text.isBlank() || _isSaving.value) return

        // Allow in-flight translation/AI jobs to complete without cancelling them prematurely

        viewModelScope.launch(Dispatchers.IO) { // Task 3: Move to IO thread
            try {
                _isSaving.value = true
                
                // Wait briefly for in-flight translation if needed (up to 500ms)
                if (_translatedText.value.isEmpty() && text.isNotBlank()) {
                    withTimeoutOrNull(500) {
                        while (_translatedText.value.isEmpty()) {
                            delay(50)
                        }
                    }
                }
                
                val currentText = text.trim()
                val currentTranslation = translation.trim()
                val aiResultVal = _aiResult.value

                // Resolve active learning language code
                val langCode = currentLanguage.value?.code ?: run {
                    _uiEvent.emit(
                        AddEntryUiEvent.SaveError(
                            UiStrings.forLocale(Locale.getDefault()).settingsLearningLanguageUnavailable
                        )
                    )
                    return@launch
                }
                val saveOutput = saveEntryUseCase(
                    SaveEntryUseCase.Input(
                        userText = currentText,
                        userTranslation = currentTranslation,
                        aiResult = aiResultVal,
                        categoryName = categoryName,
                        languageCode = langCode
                    )
                )
                val finalText = saveOutput.finalText
                val finalTranslation = saveOutput.finalTranslation
                val finalPhonetic = saveOutput.finalPhonetic
                val savedId = saveOutput.savedId

                Log.d("SaveEntry", """
                    保存成功:
                    - Entry ID: $savedId
                    - 原始输入: $currentText
                    - 最终文本: $finalText
                    - 翻译: $finalTranslation
                    - 音标: $finalPhonetic
                    - 纠错: ${saveOutput.correctionApplied}
                """.trimIndent())

                // Emit save success event (inline animation replaces snackbar)
                _uiEvent.emit(AddEntryUiEvent.SaveSuccess)

                // Clear UI state on main thread to prevent stale draft residue
                withContext(Dispatchers.Main) {
                    _recognizedText.value = ""
                    _translatedText.value = ""
                    _aiResult.value = null
                    _aiFeedbackInfo.value = null
                    // Duplicate review count is derived from the cleared text.
                    
                    Log.d("SaveEntry", "UI 状态已清空")
                }

                // Phase 144: Simplified TTS call
                viewModelScope.launch {
                    ttsManager.speak(finalText).onFailure {
                    _aiFeedbackInfo.value = UiStrings.forLocale(Locale.getDefault())
                        .actionSpeakErrorFormat.format(it.message.orEmpty())
                    }
                }

            } catch (e: IllegalArgumentException) {
                // Input validation failed
                Log.e("SaveEntry", "Validation failed: ${e.message}")
                val message = UiStrings.forLocale(Locale.getDefault())
                    .actionErrorFormat.format(e.message.orEmpty())
                _aiFeedbackInfo.value = message
                _uiEvent.emit(AddEntryUiEvent.SaveError(message))
            } catch (e: Exception) {
                Log.e("SaveEntry", "保存失败", e)
                _uiEvent.emit(
                    AddEntryUiEvent.SaveError(
                        UiStrings.forLocale(Locale.getDefault()).actionErrorFormat.format(e.message.orEmpty())
                    )
                )
            } finally {
                _isSaving.value = false
            }
        }
    }

    private fun emitRecordingError(message: String) {
        _recordingState.value = RecordingState.Idle
        _uiEvent.tryEmit(AddEntryUiEvent.RecordingError(message))
    }

    private fun startRecordingTimer() {
        recordingTimerJob?.cancel()
        recordingTimerJob = viewModelScope.launch {
            val startTime = System.currentTimeMillis()
            while (_recordingState.value is RecordingState.Recording) {
                delay(100)
                val duration = System.currentTimeMillis() - startTime
                val currentState = _recordingState.value as? RecordingState.Recording
                _recordingState.value = RecordingState.Recording(
                    durationMs = duration,
                    isCancelling = currentState?.isCancelling ?: false
                )
            }
        }
    }


    /**
     * Phase 142.3: Start Groq recording only
     * System speech recognition is handled separately by the UI launcher.
     */
    fun startWhisperRecording() {
        viewModelScope.launch {
            ttsManager.stop()
            
            if (_recordingState.value !is RecordingState.Idle) {
                Log.w(TAG, "无法开始录音，当前状态：${_recordingState.value}")
                return@launch
            }

            val groqEnabled = userPreferencesRepository.groqEnabled.first()
            if (!groqEnabled || !isGroqAvailable.value) {
                emitRecordingError(UiStrings.forLocale(Locale.getDefault()).groqUnavailable)
                return@launch
            }

            when (val output = startWhisperRecordingUseCase(groqEnabled)) {
                is StartWhisperRecordingUseCase.Output.Failure -> {
                    emitRecordingError(output.message)
                }
                is StartWhisperRecordingUseCase.Output.Success -> {
                    _recordingState.value = RecordingState.Recording(0)
                    startRecordingTimer()
                    Log.d(TAG, "✅ Groq录音已启动: ${output.fileName}")
                }
            }
        }
    }

    private val _triggerSystemSpeechPicker = MutableStateFlow(false)
    val triggerSystemSpeechPicker: StateFlow<Boolean> = _triggerSystemSpeechPicker.asStateFlow()
    private var systemSpeechPickerActive = false

    fun onSystemSpeechPickerShown() {
        _triggerSystemSpeechPicker.value = false
    }

    /** Request the device-provided system speech recognition Activity. */
    fun startSystemSpeechRecognition() {
        if (systemSpeechPickerActive) return
        systemSpeechPickerActive = true
        _triggerSystemSpeechPicker.value = true
    }

    /** Handle a result returned by the device-provided system speech Activity. */
    fun handleSystemSpeechResult(text: String) {
        systemSpeechPickerActive = false
        viewModelScope.launch {
            Log.d(TAG, "✅ 系统语音识别结果: ${text.take(50)}...")
            _recognizedText.value = text
            onTextChanged(text)
            speakText(text)
            _recordingState.value = RecordingState.Idle
        }
    }

    fun handleSystemSpeechError(error: String) {
        systemSpeechPickerActive = false
        Log.e(TAG, "❌ 系统语音识别失败: $error")
        emitRecordingError(error)
    }

    /**
     * Phase 142.3: Stop Groq recording
     * Stops Groq recording and triggers transcription.
     */
    fun stopWhisperRecording() {
        viewModelScope.launch {
            Log.d(TAG, "⏹️ 停止Groq录音")
            
            recordingTimerJob?.cancel()
            recordingTimerJob = null
            val language = currentLanguage.value ?: run {
                emitRecordingError(UiStrings.forLocale(Locale.getDefault()).settingsLearningLanguageUnavailable)
                return@launch
            }
            _recordingState.value = RecordingState.Processing
            
            when (val output = stopWhisperRecordingUseCase(language)) {
                StopWhisperRecordingUseCase.Output.NoInput -> {
                    onTextChanged("")
                    _recordingState.value = RecordingState.Idle
                }

                is StopWhisperRecordingUseCase.Output.Failure -> {
                    emitRecordingError(output.message)
                }
                is StopWhisperRecordingUseCase.Output.Success -> {
                    val preview = prepareWhisperPreviewUseCase(
                        PrepareWhisperPreviewUseCase.Input(
                            text = output.text,
                            languageCode = language.code
                        )
                    )

                    _recognizedText.value = preview.recognizedText
                    lastPreviewedText = preview.recognizedText
                    lastPreviewedId = preview.duplicateId

                    if (preview.recognizedText.isNotBlank()) {
                        speakText(preview.recognizedText)
                    }
                    onTextChanged(preview.recognizedText)

                    _recordingState.value = RecordingState.Idle
                    Log.d(TAG, "Groq识别完成: '${preview.recognizedText}'")
                }
            }
        }
    }


    
    /**
     * Phase 142.3: Cancel Groq recording
     */
    fun cancelWhisperRecording() {
        viewModelScope.launch {
            Log.d(TAG, "🚫 取消录音")
            recordingTimerJob?.cancel()
            recordingTimerJob = null

            val output = cancelWhisperRecordingUseCase()
            Log.d(TAG, "🗑️ 录音文件删除结果: ${output.fileDeleted}")

            _recordingState.value = RecordingState.Cancelled
            delay(300)
            _recordingState.value = RecordingState.Idle
            Log.d(TAG, "✅ 已重置为Idle")
        }
    }

    /**
     * Phase 138: Update recording cancelling state
     */
    fun onRecordingCancelling(isCancelling: Boolean) {
        val currentState = _recordingState.value
        if (currentState is RecordingState.Recording) {
            _recordingState.value = currentState.copy(isCancelling = isCancelling)
        }
    }

    // Network monitoring is handled by NetworkMonitorManager

    override fun onCleared() {
        // Release active recording timer/recorder resources
        recordingTimerJob?.cancel()
        if (_recordingState.value is RecordingState.Recording) {
            audioRecorder.stopRecording()
        }
        
        super.onCleared()
        Log.d(TAG, "✅ ViewModel cleared")
    }
}
