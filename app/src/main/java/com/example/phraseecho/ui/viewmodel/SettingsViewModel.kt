package com.example.phraseecho.ui.viewmodel

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.TranslationTarget
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.manager.LanguageManager  // Phase 140 Task 3
import com.example.phraseecho.domain.usecase.CsvDataManager
import com.example.phraseecho.domain.usecase.BackupDataManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import java.util.Locale

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
    val languageManager: LanguageManager,  // Global language state (exposed for UI)
    private val csvDataManager: CsvDataManager, // Phase 126 - Task 6
    private val backupDataManager: BackupDataManager
) : ViewModel() {

    // Phase 097-2: Settings UI - Convert Flows to StateFlows
    val aiEnabled = userPreferencesRepository.aiEnabled
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = true
        )

    val customApiKey = userPreferencesRepository.customApiKey
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = null
        )
    
    // Phase 138 Task 4: Groq API Key
    val groqApiKey = userPreferencesRepository.groqApiKey
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = null
        )

    // Phase 154 Wave A: expose secure storage health for UI degradation warning
    val isSecureStorageAvailable: StateFlow<Boolean> = userPreferencesRepository.isSecureStorageAvailable
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = true
        )

    /**
     * Phase 142 Task 3: Groq STT enabled status
     */
    val groqEnabled: StateFlow<Boolean> = userPreferencesRepository.groqEnabled
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = false
        )

    val aiModel = userPreferencesRepository.aiModel
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = "google/gemini-2.0-flash-lite-001"
        )

    val translationTarget: StateFlow<TranslationTarget> = userPreferencesRepository.translationTarget
        .stateIn(
            scope = viewModelScope,
            started = ViewModelDefaults.WhileSubscribed,
            initialValue = TranslationTarget.FollowSystem
        )

    /** The single learning-language state owned by the application LanguageManager. */
    val currentLanguage: StateFlow<SupportedLanguage?> = languageManager.currentLanguage

    // Phase 126 - Task 6: CSV Import/Export State
    private val _importStatus = MutableStateFlow<CsvDataManager.ImportResult?>(null)
    val importStatus: StateFlow<CsvDataManager.ImportResult?> = _importStatus.asStateFlow()

    private val _exportStatus = MutableStateFlow<CsvDataManager.ExportResult?>(null)
    val exportStatus: StateFlow<CsvDataManager.ExportResult?> = _exportStatus.asStateFlow()

    sealed class BackupStatus {
        object Preparing : BackupStatus()
        object Writing : BackupStatus()
        data class Ready(val prepared: BackupDataManager.PreparedBackup) : BackupStatus()
        data class Success(val filePath: String) : BackupStatus()
        data class Error(val message: String) : BackupStatus()
    }

    sealed class RestoreStatus {
        object Reading : RestoreStatus()
        object Restoring : RestoreStatus()
        data class Preview(val preview: BackupDataManager.RestorePreview) : RestoreStatus()
        data class Success(val entryCount: Int) : RestoreStatus()
        data class SuccessWithWarning(val entryCount: Int, val warning: String) : RestoreStatus()
        data class Error(val message: String) : RestoreStatus()
    }

    private val _backupStatus = MutableStateFlow<BackupStatus?>(null)
    val backupStatus: StateFlow<BackupStatus?> = _backupStatus.asStateFlow()

    private val _restoreStatus = MutableStateFlow<RestoreStatus?>(null)
    val restoreStatus: StateFlow<RestoreStatus?> = _restoreStatus.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _groqKeySaveSucceeded = MutableStateFlow(false)
    val groqKeySaveSucceeded: StateFlow<Boolean> = _groqKeySaveSucceeded.asStateFlow()
    


    // Phase 097-2: Update Methods
    fun updateAiEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAiEnabled(enabled)
        }
    }

    fun updateApiKey(key: String) {
        viewModelScope.launch {
            try {
                userPreferencesRepository.setCustomApiKey(key)
            } catch (error: Exception) {
                Log.e("SettingsViewModel", "Failed to save API Key", error)
                _errorMessage.value = UiStrings.forLocale(Locale.getDefault()).actionErrorFormat.format(error.localizedMessage.orEmpty())
            }
        }
    }

    fun clearErrorMessage() {
        _errorMessage.value = null
    }
    
    // Update Groq API key
    fun updateGroqApiKey(key: String) {
        viewModelScope.launch {
            _groqKeySaveSucceeded.value = false
            try {
                userPreferencesRepository.setGroqApiKey(key)
                _groqKeySaveSucceeded.value = true
            } catch (error: Exception) {
                Log.e("SettingsViewModel", "Failed to save Groq API Key", error)
                _errorMessage.value = UiStrings.forLocale(Locale.getDefault()).actionErrorFormat.format(error.localizedMessage.orEmpty())
            }
        }
    }

    fun consumeGroqKeySaveSuccess() {
        _groqKeySaveSucceeded.value = false
    }

    /**
     * Phase 142 Task 3: Set Groq STT enabled
     */
    fun setGroqEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setGroqEnabled(enabled)
        }
    }

    fun updateAiModel(model: String) {
        viewModelScope.launch {
            userPreferencesRepository.setAiModel(model)
        }
    }

    fun updateTranslationTarget(target: TranslationTarget) {
        viewModelScope.launch {
            userPreferencesRepository.setTranslationTarget(target)
        }
    }

    fun updateLearningLanguage(language: SupportedLanguage) {
        viewModelScope.launch {
            languageManager.setLanguage(language)
        }
    }

    // Phase 126 - Task 6: CSV Import/Export Methods
    fun importData(uri: Uri, contentResolver: ContentResolver) {
        viewModelScope.launch {
            _importStatus.value = CsvDataManager.ImportResult.Loading
            // Use global LanguageManager
            val langCode = languageManager.currentLanguage.value?.code
            if (langCode == null) {
                _errorMessage.value = UiStrings.forLocale(Locale.getDefault()).settingsLearningLanguageUnavailable
                _importStatus.value = null
                return@launch
            }
            Log.d("CsvImport", "Importing data for language: $langCode")
            _importStatus.value = csvDataManager.importCsv(uri, contentResolver, langCode)
        }
    }

    fun exportData(uri: Uri, contentResolver: ContentResolver) {
        viewModelScope.launch {
            _exportStatus.value = CsvDataManager.ExportResult.Loading
            // Use global LanguageManager
            val langCode = languageManager.currentLanguage.value?.code
            if (langCode == null) {
                _errorMessage.value = UiStrings.forLocale(Locale.getDefault()).settingsLearningLanguageUnavailable
                _exportStatus.value = null
                return@launch
            }
            Log.d("CsvExport", "Exporting data for language: $langCode")
            _exportStatus.value = csvDataManager.exportCsv(uri, contentResolver, langCode)
        }
    }

    fun resetImportStatus() {
        _importStatus.value = null
    }

    fun resetExportStatus() {
        _exportStatus.value = null
    }

    /** Prepare and validate the complete payload before CreateDocument is opened. */
    fun prepareFullBackup() {
        viewModelScope.launch {
            _backupStatus.value = BackupStatus.Preparing
            val result = backupDataManager.prepareBackup()
            _backupStatus.value = result.fold(
                onSuccess = { BackupStatus.Ready(it) },
                onFailure = {
                    BackupStatus.Error(it.message.orEmpty())
                }
            )
        }
    }

    fun writeFullBackup(uri: Uri, contentResolver: ContentResolver) {
        val prepared = (_backupStatus.value as? BackupStatus.Ready)?.prepared ?: return
        viewModelScope.launch {
            _backupStatus.value = BackupStatus.Writing
            when (val result = backupDataManager.writeBackup(prepared, uri, contentResolver)) {
                is BackupDataManager.ExportResult.Success -> _backupStatus.value = BackupStatus.Success(result.filePath)
                is BackupDataManager.ExportResult.Error -> _backupStatus.value = BackupStatus.Error(result.message)
            }
        }
    }

    fun readFullRestore(uri: Uri, contentResolver: ContentResolver) {
        viewModelScope.launch {
            _restoreStatus.value = RestoreStatus.Reading
            val result = backupDataManager.readRestorePreview(uri, contentResolver)
            _restoreStatus.value = result.fold(
                onSuccess = { RestoreStatus.Preview(it) },
                onFailure = {
                    RestoreStatus.Error(it.message.orEmpty())
                }
            )
        }
    }

    fun confirmFullRestore() {
        val preview = (_restoreStatus.value as? RestoreStatus.Preview)?.preview ?: return
        viewModelScope.launch {
            _restoreStatus.value = RestoreStatus.Restoring
            when (val result = backupDataManager.restore(preview)) {
                is BackupDataManager.RestoreResult.Success -> _restoreStatus.value = RestoreStatus.Success(result.entryCount)
                is BackupDataManager.RestoreResult.SuccessWithWarning -> _restoreStatus.value = RestoreStatus.SuccessWithWarning(result.entryCount, result.warning)
                is BackupDataManager.RestoreResult.Error -> _restoreStatus.value = RestoreStatus.Error(result.message)
            }
        }
    }

    fun cancelFullRestore() {
        _restoreStatus.value = null
    }

    fun resetBackupStatus() {
        _backupStatus.value = null
    }

    fun resetRestoreStatus() {
        _restoreStatus.value = null
    }

    

}
