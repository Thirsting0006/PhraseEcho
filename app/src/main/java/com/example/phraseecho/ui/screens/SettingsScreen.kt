package com.example.phraseecho.ui.screens

import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.phraseecho.domain.TranslationTarget
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.systemPreferredLocales
import com.example.phraseecho.domain.usecase.CsvDataManager
import com.example.phraseecho.ui.components.AppToastHost
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.ui.viewmodel.SettingsViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SettingsTransferSection {
    NONE,
    BACKUP,
    RESTORE;

    fun toggled(section: SettingsTransferSection): SettingsTransferSection =
        if (this == section) NONE else section
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val aiEnabled by viewModel.aiEnabled.collectAsStateWithLifecycle()
    val customApiKey by viewModel.customApiKey.collectAsStateWithLifecycle()
    val groqApiKey by viewModel.groqApiKey.collectAsStateWithLifecycle()
    val groqEnabled by viewModel.groqEnabled.collectAsStateWithLifecycle()
    val isSecureStorageAvailable by viewModel.isSecureStorageAvailable.collectAsStateWithLifecycle()
    val aiModel by viewModel.aiModel.collectAsStateWithLifecycle()
    val learningLanguage by viewModel.currentLanguage.collectAsStateWithLifecycle()
    val translationTarget by viewModel.translationTarget.collectAsStateWithLifecycle()
    val uiLocale = UiStrings.uiLocaleOrEnglish(LocalConfiguration.current.locales[0])
    val uiStrings = UiStrings.forLocale(uiLocale)
    val colors = PhraseEchoColors.current

    val importStatus by viewModel.importStatus.collectAsStateWithLifecycle()
    val exportStatus by viewModel.exportStatus.collectAsStateWithLifecycle()
    val backupStatus by viewModel.backupStatus.collectAsStateWithLifecycle()
    val restoreStatus by viewModel.restoreStatus.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val groqKeySaveSucceeded by viewModel.groqKeySaveSucceeded.collectAsStateWithLifecycle()

    val isImporting = importStatus is CsvDataManager.ImportResult.Loading
    val isExporting = exportStatus is CsvDataManager.ExportResult.Loading
    val isFullBackupOperating = backupStatus != null
    val isFullRestoreOperating = restoreStatus != null
    val isOperating = isImporting || isExporting || isFullBackupOperating || isFullRestoreOperating

    val resolvedTranslationTarget = translationTarget.resolve(systemPreferredLocales())
    val translationTargetLabel = when (val selected = translationTarget) {
        TranslationTarget.FollowSystem -> resolvedTranslationTarget?.displayName(uiLocale)?.let {
            uiStrings.settingsTranslationFollowSystemFormat.format(it)
        } ?: uiStrings.settingsTranslationUnsupported
        is TranslationTarget.Manual -> selected.language.displayName(uiLocale)
    }

    var apiKeyInput by remember { mutableStateOf("") }
    var groqApiKeyInput by remember { mutableStateOf("") }
    var modelInput by remember { mutableStateOf("") }
    var expandedTransferSection by remember { mutableStateOf(SettingsTransferSection.NONE) }

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(errorMessage) {
        errorMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearErrorMessage()
        }
    }

    LaunchedEffect(groqKeySaveSucceeded) {
        if (groqKeySaveSucceeded) {
            snackbarHostState.showSnackbar(uiStrings.settingsGroqKeySaved)
            viewModel.consumeGroqKeySaveSuccess()
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { viewModel.importData(it, context.contentResolver) }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        uri?.let { viewModel.exportData(it, context.contentResolver) }
    }

    val fullBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) viewModel.writeFullBackup(uri, context.contentResolver)
        else viewModel.resetBackupStatus()
    }

    val fullRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.readFullRestore(uri, context.contentResolver)
        else viewModel.cancelFullRestore()
    }

    var backupDocumentRequested by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(backupStatus) {
        val ready = backupStatus as? SettingsViewModel.BackupStatus.Ready
        if (ready != null && !backupDocumentRequested) {
            backupDocumentRequested = true
            fullBackupLauncher.launch(ready.prepared.fileName)
        }
        if (backupStatus == null) backupDocumentRequested = false
    }

    LaunchedEffect(customApiKey, aiModel, groqApiKey) {
        apiKeyInput = customApiKey ?: ""
        modelInput = aiModel
        groqApiKeyInput = groqApiKey ?: ""
    }

    LaunchedEffect(importStatus) {
        when (val status = importStatus) {
            is CsvDataManager.ImportResult.Success -> {
                snackbarHostState.showSnackbar(
                    uiStrings.csvImportSuccess.format(status.inserted, status.updated)
                )
                viewModel.resetImportStatus()
            }
            is CsvDataManager.ImportResult.Error -> {
                snackbarHostState.showSnackbar(uiStrings.csvImportError.format(status.message))
                viewModel.resetImportStatus()
            }
            else -> {}
        }
    }

    LaunchedEffect(exportStatus) {
        when (val status = exportStatus) {
            is CsvDataManager.ExportResult.Success -> {
                snackbarHostState.showSnackbar(uiStrings.csvExportSuccess)
                viewModel.resetExportStatus()
            }
            is CsvDataManager.ExportResult.Error -> {
                snackbarHostState.showSnackbar(uiStrings.csvExportError.format(status.message))
                viewModel.resetExportStatus()
            }
            else -> {}
        }
    }

    LaunchedEffect(backupStatus) {
        when (val status = backupStatus) {
            is SettingsViewModel.BackupStatus.Success -> {
                snackbarHostState.showSnackbar(uiStrings.backupSuccess)
                viewModel.resetBackupStatus()
            }
            is SettingsViewModel.BackupStatus.Error -> {
                snackbarHostState.showSnackbar(uiStrings.backupRestoreError.format(status.message))
                viewModel.resetBackupStatus()
            }
            else -> Unit
        }
    }

    LaunchedEffect(restoreStatus) {
        when (val status = restoreStatus) {
            is SettingsViewModel.RestoreStatus.Success -> {
                snackbarHostState.showSnackbar(uiStrings.restoreSuccess)
                viewModel.resetRestoreStatus()
            }
            is SettingsViewModel.RestoreStatus.SuccessWithWarning -> {
                snackbarHostState.showSnackbar(uiStrings.restoreWarning)
                viewModel.resetRestoreStatus()
            }
            is SettingsViewModel.RestoreStatus.Error -> {
                snackbarHostState.showSnackbar(uiStrings.backupRestoreError.format(status.message))
                viewModel.resetRestoreStatus()
            }
            else -> Unit
        }
    }

    val restorePreview = (restoreStatus as? SettingsViewModel.RestoreStatus.Preview)?.preview
    if (restorePreview != null) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelFullRestore() },
            title = { Text(uiStrings.backupRestoreConfirmTitle) },
            text = {
                Text(
                    uiStrings.backupRestorePreview.format(
                        restorePreview.appVersion,
                        Date(restorePreview.createdAt).toString(),
                        restorePreview.categoryCount,
                        restorePreview.entryCount,
                        restorePreview.reviewLogCount
                    ) + "\n\n" + uiStrings.backupRestoreConfirmMessage
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmFullRestore() }) {
                    Text(uiStrings.btnContinue)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelFullRestore() }) {
                    Text(uiStrings.permissionCancel)
                }
            }
        )
    }

    Scaffold(
        containerColor = colors.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = uiStrings.settingsTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = uiStrings.permissionCancel
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        },
        snackbarHost = {
            AppToastHost(
                hostState = snackbarHostState,
                bottomPadding = 8.dp
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 0.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            SettingsLanguageSection(
                learningLanguage = learningLanguage,
                translationTargetLabel = translationTargetLabel,
                uiLocale = uiLocale,
                uiStrings = uiStrings,
                onSelectLearningLanguage = viewModel::updateLearningLanguage,
                onSelectTranslationTarget = viewModel::updateTranslationTarget
            )

            SettingsDataTransferSection(
                expandedSection = expandedTransferSection,
                isOperating = isOperating,
                isFullBackupBusy = backupStatus is SettingsViewModel.BackupStatus.Preparing ||
                    backupStatus is SettingsViewModel.BackupStatus.Writing,
                isExportingCsv = isExporting,
                isFullRestoreBusy = restoreStatus is SettingsViewModel.RestoreStatus.Reading ||
                    restoreStatus is SettingsViewModel.RestoreStatus.Restoring,
                isImportingCsv = isImporting,
                uiStrings = uiStrings,
                onToggleSection = { section ->
                    expandedTransferSection = expandedTransferSection.toggled(section)
                },
                onPrepareFullBackup = viewModel::prepareFullBackup,
                onExportCsv = {
                    val langCode = viewModel.languageManager.currentLanguage.value?.code
                    if (langCode != null) {
                        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                        val fileName = "PhraseEcho_${langCode}_${timeStamp}.csv"
                        Log.d("CsvExport", "Generated filename: $fileName")
                        exportLauncher.launch(fileName)
                    }
                },
                onOpenFullRestore = {
                    fullRestoreLauncher.launch(
                        arrayOf("application/json", "text/json", "text/plain", "application/octet-stream")
                    )
                },
                onImportCsv = { importLauncher.launch("*/*") }
            )

            if (!isSecureStorageAvailable) {
                SettingsSecureStorageWarningCard(message = uiStrings.settingsSecureStorageUnavailable)
            }

            SettingsAiEnhancementSection(
                aiEnabled = aiEnabled,
                apiKeyInput = apiKeyInput,
                savedApiKey = customApiKey,
                modelInput = modelInput,
                savedModel = aiModel,
                uiStrings = uiStrings,
                onAiEnabledChange = viewModel::updateAiEnabled,
                onApiKeyInputChange = { apiKeyInput = it },
                onSaveApiKey = viewModel::updateApiKey,
                onModelInputChange = { modelInput = it },
                onSaveModel = viewModel::updateAiModel
            )

            SettingsGroqSttSection(
                groqEnabled = groqEnabled,
                groqApiKeyInput = groqApiKeyInput,
                savedGroqApiKey = groqApiKey,
                uiStrings = uiStrings,
                onGroqEnabledChange = viewModel::setGroqEnabled,
                onGroqApiKeyInputChange = { groqApiKeyInput = it },
                onSaveGroqApiKey = viewModel::updateGroqApiKey
            )
        }
    }
}
