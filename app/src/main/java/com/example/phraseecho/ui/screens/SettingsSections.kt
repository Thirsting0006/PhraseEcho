package com.example.phraseecho.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.TranslationTarget
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.ui.theme.WarningOrange
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun SettingsLanguageSection(
    learningLanguage: SupportedLanguage?,
    translationTargetLabel: String,
    uiLocale: Locale,
    uiStrings: UiStrings,
    onSelectLearningLanguage: (SupportedLanguage) -> Unit,
    onSelectTranslationTarget: (TranslationTarget) -> Unit
) {
    val colors = PhraseEchoColors.current
    val primaryTextColor = MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    var showLearningLanguageMenu by remember { mutableStateOf(false) }
    var showTranslationTargetMenu by remember { mutableStateOf(false) }

    // 1. Learning language is owned by LanguageManager and is independent of the UI locale.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(uiStrings.settingsLearningLangTitle, color = primaryTextColor)

        Box {
            Row(
                modifier = Modifier.clickable { showLearningLanguageMenu = true },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = learningLanguage?.displayName(uiLocale)
                        ?: uiStrings.settingsLearningLanguageUnavailable,
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryTextColor
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = null,
                    tint = secondaryTextColor,
                    modifier = Modifier.size(20.dp)
                )
            }

            DropdownMenu(
                expanded = showLearningLanguageMenu,
                onDismissRequest = { showLearningLanguageMenu = false },
                containerColor = colors.surfaceElevated,
                shadowElevation = 2.dp,
                tonalElevation = 0.dp
            ) {
                SupportedLanguage.entries.forEach { language ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = language.displayName(uiLocale),
                                style = MaterialTheme.typography.bodyMedium,
                                color = primaryTextColor
                            )
                        },
                        onClick = {
                            onSelectLearningLanguage(language)
                            showLearningLanguageMenu = false
                        },
                        colors = MenuDefaults.itemColors(textColor = primaryTextColor)
                    )
                }
            }
        }
    }

    // 2. Translation target (independent from UI and learning language).
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(uiStrings.settingsTranslationTargetTitle, color = primaryTextColor)

        Box {
            Row(
                modifier = Modifier.clickable { showTranslationTargetMenu = true },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = translationTargetLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryTextColor
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = null,
                    tint = secondaryTextColor,
                    modifier = Modifier.size(20.dp)
                )
            }

            DropdownMenu(
                expanded = showTranslationTargetMenu,
                onDismissRequest = { showTranslationTargetMenu = false },
                containerColor = colors.surfaceElevated,
                shadowElevation = 2.dp,
                tonalElevation = 0.dp
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = uiStrings.settingsTranslationFollowSystem,
                            style = MaterialTheme.typography.bodyMedium,
                            color = primaryTextColor
                        )
                    },
                    onClick = {
                        onSelectTranslationTarget(TranslationTarget.FollowSystem)
                        showTranslationTargetMenu = false
                    },
                    colors = MenuDefaults.itemColors(textColor = primaryTextColor)
                )
                SupportedLanguage.entries.forEach { lang ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = lang.displayName(uiLocale),
                                style = MaterialTheme.typography.bodyMedium,
                                color = primaryTextColor
                            )
                        },
                        onClick = {
                            onSelectTranslationTarget(TranslationTarget.Manual(lang))
                            showTranslationTargetMenu = false
                        },
                        colors = MenuDefaults.itemColors(textColor = primaryTextColor)
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsDataTransferSection(
    expandedSection: SettingsTransferSection,
    isOperating: Boolean,
    isFullBackupBusy: Boolean,
    isExportingCsv: Boolean,
    isFullRestoreBusy: Boolean,
    isImportingCsv: Boolean,
    uiStrings: UiStrings,
    onToggleSection: (SettingsTransferSection) -> Unit,
    onPrepareFullBackup: () -> Unit,
    onExportCsv: () -> Unit,
    onOpenFullRestore: () -> Unit,
    onImportCsv: () -> Unit
) {
    TransferGroupHeader(
        title = uiStrings.settingsBackupGroupTitle,
        expanded = expandedSection == SettingsTransferSection.BACKUP,
        enabled = !isOperating,
        onClick = { onToggleSection(SettingsTransferSection.BACKUP) }
    )
    AnimatedVisibility(expandedSection == SettingsTransferSection.BACKUP) {
        Column {
            TransferActionRow(
                title = uiStrings.settingsFullBackupTitle,
                subtitle = uiStrings.settingsFullBackupSubtitle,
                enabled = !isOperating,
                loading = isFullBackupBusy,
                loadingText = uiStrings.settingsTransferProgress.format(uiStrings.settingsFullBackupTitle),
                onClick = onPrepareFullBackup
            )
            TransferActionRow(
                title = uiStrings.settingsBackupTitle,
                subtitle = uiStrings.settingsCsvExportSubtitle,
                enabled = !isOperating,
                loading = isExportingCsv,
                loadingText = uiStrings.settingsTransferProgress.format(uiStrings.settingsBackupTitle),
                onClick = onExportCsv
            )
        }
    }

    TransferGroupHeader(
        title = uiStrings.settingsRestoreGroupTitle,
        expanded = expandedSection == SettingsTransferSection.RESTORE,
        enabled = !isOperating,
        onClick = { onToggleSection(SettingsTransferSection.RESTORE) }
    )
    AnimatedVisibility(expandedSection == SettingsTransferSection.RESTORE) {
        Column {
            TransferActionRow(
                title = uiStrings.settingsFullRestoreTitle,
                subtitle = uiStrings.settingsFullRestoreSubtitle,
                enabled = !isOperating,
                loading = isFullRestoreBusy,
                loadingText = uiStrings.settingsTransferProgress.format(uiStrings.settingsFullRestoreTitle),
                warning = true,
                onClick = onOpenFullRestore
            )
            TransferActionRow(
                title = uiStrings.settingsRestoreTitle,
                subtitle = uiStrings.settingsCsvImportSubtitle,
                enabled = !isOperating,
                loading = isImportingCsv,
                loadingText = uiStrings.settingsTransferProgress.format(uiStrings.settingsRestoreTitle),
                onClick = onImportCsv
            )
        }
    }
}

@Composable
internal fun SettingsSecureStorageWarningCard(
    message: String
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        colors = CardDefaults.cardColors(
            containerColor = WarningOrange.copy(alpha = 0.08f)
        ),
        border = BorderStroke(
            width = 1.dp,
            color = WarningOrange.copy(alpha = 0.25f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.Warning,
                contentDescription = null,
                tint = WarningOrange,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = WarningOrange
            )
        }
    }
}

@Composable
internal fun SettingsAiEnhancementSection(
    aiEnabled: Boolean,
    apiKeyInput: String,
    savedApiKey: String?,
    modelInput: String,
    savedModel: String,
    uiStrings: UiStrings,
    onAiEnabledChange: (Boolean) -> Unit,
    onApiKeyInputChange: (String) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onModelInputChange: (String) -> Unit,
    onSaveModel: (String) -> Unit
) {
    val primaryTextColor = MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(uiStrings.settingsAiTitle, color = primaryTextColor, fontWeight = FontWeight.Medium)
        SettingsToggleSwitch(
            checked = aiEnabled,
            onCheckedChange = onAiEnabledChange,
            secondaryTextColor = secondaryTextColor
        )
    }

    if (aiEnabled) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp)
        ) {
            SettingsInlineTextFieldRow(
                value = apiKeyInput,
                savedValue = savedApiKey ?: "",
                placeholder = uiStrings.settingsApiKeyHint,
                saveContentDescription = uiStrings.reviewGotIt,
                onValueChange = onApiKeyInputChange,
                onSave = { onSaveApiKey(apiKeyInput) }
            )
            Spacer(Modifier.height(12.dp))
            SettingsInlineTextFieldRow(
                value = modelInput,
                savedValue = savedModel,
                placeholder = uiStrings.settingsModelHint,
                saveContentDescription = uiStrings.reviewGotIt,
                onValueChange = onModelInputChange,
                onSave = { onSaveModel(modelInput) }
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
internal fun SettingsGroqSttSection(
    groqEnabled: Boolean,
    groqApiKeyInput: String,
    savedGroqApiKey: String?,
    uiStrings: UiStrings,
    onGroqEnabledChange: (Boolean) -> Unit,
    onGroqApiKeyInputChange: (String) -> Unit,
    onSaveGroqApiKey: (String) -> Unit
) {
    val secondaryTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = uiStrings.settingsSttTitle,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            val statusText = if (groqEnabled) uiStrings.settingsSttGroqHint else uiStrings.settingsSttSystemHint
            // System speech is the normal primary path, not a degraded state.
            val statusColor = if (groqEnabled) MaterialTheme.colorScheme.primary else secondaryTextColor
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        SettingsToggleSwitch(
            checked = groqEnabled,
            onCheckedChange = onGroqEnabledChange,
            secondaryTextColor = secondaryTextColor
        )
    }

    if (groqEnabled) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp)
        ) {
            SettingsInlineTextFieldRow(
                value = groqApiKeyInput,
                savedValue = savedGroqApiKey ?: "",
                placeholder = uiStrings.settingsGroqKeyHint,
                saveContentDescription = uiStrings.reviewGotIt,
                onValueChange = onGroqApiKeyInputChange,
                onSave = { onSaveGroqApiKey(groqApiKeyInput) }
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SettingsToggleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    secondaryTextColor: Color
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = Modifier.scale(0.75f),
        colors = SwitchDefaults.colors(
            checkedThumbColor = MaterialTheme.colorScheme.primary,
            checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
            checkedBorderColor = MaterialTheme.colorScheme.primary,
            uncheckedThumbColor = secondaryTextColor.copy(alpha = 0.4f),
            uncheckedTrackColor = Color.Transparent,
            uncheckedBorderColor = secondaryTextColor.copy(alpha = 0.2f)
        )
    )
}

@Composable
private fun SettingsInlineTextFieldRow(
    value: String,
    savedValue: String,
    placeholder: String,
    saveContentDescription: String,
    onValueChange: (String) -> Unit,
    onSave: () -> Unit
) {
    val colors = PhraseEchoColors.current
    val primaryTextColor = MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    var focused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val animatedLineColor by animateColorAsState(
            targetValue = if (focused) MaterialTheme.colorScheme.primary else colors.mutedIcon.copy(alpha = 0.1f)
        )

        Row(
            modifier = Modifier
                .weight(1f)
                .drawBehind {
                    drawLine(
                        color = animatedLineColor,
                        start = Offset(0f, size.height),
                        end = Offset(size.width, size.height),
                        strokeWidth = (if (focused) 1.5.dp else 0.5.dp).toPx()
                    )
                }
                .padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.isFocused }
                    .padding(horizontal = 4.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = primaryTextColor),
                decorationBox = { innerTextField ->
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = secondaryTextColor.copy(alpha = 0.4f)
                        )
                    }
                    innerTextField()
                },
                singleLine = true
            )
            val hasChanged = value != savedValue
            val iconTint by animateColorAsState(
                targetValue = if (hasChanged) MaterialTheme.colorScheme.primary else secondaryTextColor.copy(alpha = 0.2f),
                label = "SaveIconTint"
            )
            IconButton(
                onClick = { if (hasChanged) onSave() },
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = saveContentDescription,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun TransferGroupHeader(
    title: String,
    expanded: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun TransferActionRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    loading: Boolean,
    loadingText: String,
    warning: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 24.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                if (loading) loadingText else subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    loading -> MaterialTheme.colorScheme.primary
                    warning -> WarningOrange
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// Formatting helpers
fun Long.formatWithComma(): String {
    return NumberFormat.getNumberInstance(Locale.US).format(this)
}

fun Long.formatBytes(): String {
    return when {
        this < 1024 -> "$this B"
        this < 1024 * 1024 -> "${this / 1024} KB"
        else -> String.format(Locale.US, "%.1f MB", this / (1024f * 1024f))
    }
}
