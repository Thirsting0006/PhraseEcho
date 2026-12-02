package com.example.phraseecho.ui.viewmodel

import android.content.ContentResolver
import android.net.Uri
import com.example.phraseecho.data.backup.BackupCategoryDto
import com.example.phraseecho.data.backup.BackupEntryDto
import com.example.phraseecho.data.backup.BackupManifest
import com.example.phraseecho.data.backup.BackupPayload
import com.example.phraseecho.data.backup.BackupReviewLogDto
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.TranslationTarget
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.usecase.BackupDataManager
import com.example.phraseecho.domain.usecase.CsvDataManager
import com.example.phraseecho.testutil.MainDispatcherRule
import com.example.phraseecho.ui.screens.SettingsTransferSection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelBackupTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `transfer section toggle keeps at most one section expanded`() {
        var expanded = SettingsTransferSection.NONE

        expanded = expanded.toggled(SettingsTransferSection.BACKUP)
        assertEquals(SettingsTransferSection.BACKUP, expanded)

        expanded = expanded.toggled(SettingsTransferSection.RESTORE)
        assertEquals(SettingsTransferSection.RESTORE, expanded)

        expanded = expanded.toggled(SettingsTransferSection.RESTORE)
        assertEquals(SettingsTransferSection.NONE, expanded)
    }

    @Test
    fun `preview can be cancelled without restoring and warning is exposed`() = runTest {
        val manager = mock<BackupDataManager>()
        val preview = preview()
        doReturn(Result.success(preview)).whenever(manager).readRestorePreview(any(), any())
        whenever(manager.restore(preview)).thenReturn(
            BackupDataManager.RestoreResult.SuccessWithWarning(1, "filters")
        )
        val viewModel = createViewModel(manager)
        val uri = mock<Uri>()
        val resolver = mock<ContentResolver>()

        viewModel.readFullRestore(uri, resolver)
        advanceUntilIdle()
        assertTrue(viewModel.restoreStatus.value is SettingsViewModel.RestoreStatus.Preview)
        viewModel.cancelFullRestore()
        assertTrue(viewModel.restoreStatus.value == null)

        viewModel.readFullRestore(uri, resolver)
        advanceUntilIdle()
        assertTrue(viewModel.restoreStatus.value is SettingsViewModel.RestoreStatus.Preview)
        viewModel.confirmFullRestore()
        advanceUntilIdle()
        assertTrue(viewModel.restoreStatus.value is SettingsViewModel.RestoreStatus.SuccessWithWarning)
    }

    @Test
    fun `import with unavailable learning language ends loading and exposes an error`() = runTest {
        val languageManager = mock<LanguageManager>()
        whenever(languageManager.currentLanguage).thenReturn(
            MutableStateFlow<SupportedLanguage?>(null)
        )
        val viewModel = createViewModel(mock(), languageManager = languageManager)

        viewModel.importData(mock(), mock())
        advanceUntilIdle()

        assertEquals(null, viewModel.importStatus.value)
        assertEquals(
            UiStrings.forLocale(java.util.Locale.getDefault()).settingsLearningLanguageUnavailable,
            viewModel.errorMessage.value
        )
    }

    @Test
    fun `export with unavailable learning language ends loading and exposes an error`() = runTest {
        val languageManager = mock<LanguageManager>()
        whenever(languageManager.currentLanguage).thenReturn(
            MutableStateFlow<SupportedLanguage?>(null)
        )
        val viewModel = createViewModel(mock(), languageManager = languageManager)

        viewModel.exportData(mock(), mock())
        advanceUntilIdle()

        assertEquals(null, viewModel.exportStatus.value)
        assertEquals(
            UiStrings.forLocale(java.util.Locale.getDefault()).settingsLearningLanguageUnavailable,
            viewModel.errorMessage.value
        )
    }

    @Test
    fun `prepare backup keeps raw failure detail for one screen-level error format`() = runTest {
        val manager = mock<BackupDataManager>()
        doReturn(Result.failure<BackupDataManager.PreparedBackup>(IllegalStateException("backup failed")))
            .whenever(manager).prepareBackup()
        val viewModel = createViewModel(manager)

        viewModel.prepareFullBackup()
        advanceUntilIdle()

        assertEquals(
            SettingsViewModel.BackupStatus.Error("backup failed"),
            viewModel.backupStatus.value
        )
    }

    @Test
    fun `restore preview keeps raw failure detail for one screen-level error format`() = runTest {
        val manager = mock<BackupDataManager>()
        doReturn(Result.failure<BackupDataManager.RestorePreview>(IllegalStateException("restore failed")))
            .whenever(manager).readRestorePreview(any(), any())
        val viewModel = createViewModel(manager)

        viewModel.readFullRestore(mock(), mock())
        advanceUntilIdle()

        assertEquals(
            SettingsViewModel.RestoreStatus.Error("restore failed"),
            viewModel.restoreStatus.value
        )
    }

    @Test
    fun `groqEnabled starts disabled when no saved preference is available`() = runTest {
        val viewModel = createViewModel(mock(), groqPreference = false)

        assertEquals(false, viewModel.groqEnabled.value)
        advanceUntilIdle()
        assertEquals(false, viewModel.groqEnabled.value)
    }

    @Test
    fun `saving groq key exposes a success event`() = runTest {
        val prefs = mock<UserPreferencesRepository>()
        whenever(prefs.aiEnabled).thenReturn(flowOf(true))
        whenever(prefs.customApiKey).thenReturn(flowOf(null))
        whenever(prefs.groqApiKey).thenReturn(flowOf(null))
        whenever(prefs.groqEnabled).thenReturn(flowOf(true))
        whenever(prefs.isSecureStorageAvailable).thenReturn(flowOf(true))
        whenever(prefs.aiModel).thenReturn(flowOf("model"))
        whenever(prefs.translationTarget).thenReturn(flowOf(TranslationTarget.FollowSystem))
        whenever(prefs.currentLanguage).thenReturn(flowOf(SupportedLanguage.ENGLISH))
        val languageManager = mock<LanguageManager>()
        whenever(languageManager.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        val viewModel = SettingsViewModel(
            prefs,
            languageManager,
            mock<CsvDataManager>(),
            mock<BackupDataManager>()
        )

        viewModel.updateGroqApiKey("gsk-new-key")
        advanceUntilIdle()

        verify(prefs).setGroqApiKey("gsk-new-key")
        assertTrue(viewModel.groqKeySaveSucceeded.value)
    }

    @Test
    fun `learning language is exposed from LanguageManager and updates it directly`() = runTest {
        val languageFlow = MutableStateFlow(SupportedLanguage.ENGLISH)
        val languageManager = mock<LanguageManager>()
        whenever(languageManager.currentLanguage).thenReturn(languageFlow)
        val viewModel = createViewModel(mock(), languageManager = languageManager)

        assertSame(languageFlow, viewModel.currentLanguage)

        viewModel.updateLearningLanguage(SupportedLanguage.SPANISH)
        advanceUntilIdle()

        verify(languageManager).setLanguage(SupportedLanguage.SPANISH)
    }

    private fun createViewModel(
        manager: BackupDataManager,
        groqPreference: Boolean = true,
        languageManager: LanguageManager? = null
    ): SettingsViewModel {
        val prefs = mock<UserPreferencesRepository>()
        whenever(prefs.aiEnabled).thenReturn(flowOf(true))
        whenever(prefs.customApiKey).thenReturn(flowOf(null))
        whenever(prefs.groqApiKey).thenReturn(flowOf(null))
        whenever(prefs.groqEnabled).thenReturn(flowOf(groqPreference))
        whenever(prefs.isSecureStorageAvailable).thenReturn(flowOf(true))
        whenever(prefs.aiModel).thenReturn(flowOf("model"))
        whenever(prefs.translationTarget).thenReturn(flowOf(TranslationTarget.FollowSystem))
        whenever(prefs.currentLanguage).thenReturn(flowOf(SupportedLanguage.ENGLISH))
        val resolvedLanguageManager = languageManager ?: mock<LanguageManager>().also {
            whenever(it.currentLanguage).thenReturn(MutableStateFlow(SupportedLanguage.ENGLISH))
        }
        return SettingsViewModel(prefs, resolvedLanguageManager, mock<CsvDataManager>(), manager)
    }


    private fun preview() = BackupDataManager.RestorePreview(
        payload = BackupPayload(
            manifest = BackupManifest(1, "2.1", 1, 1, 1, 0),
            categories = listOf(BackupCategoryDto(1, "General", 1, 0, 1)),
            entries = listOf(
                BackupEntryDto(
                    1, "WORD", "a", "b", null, 1, "[]", 50, 1, 0,
                    0, 0, false, 0, 0, 1, 1, null, "en-US", 2.5, 0, 1, null, null
                )
            ),
            reviewLogs = emptyList()
        ),
        appVersion = "2.1",
        createdAt = 1,
        categoryCount = 1,
        entryCount = 1,
        reviewLogCount = 0
    )
}
