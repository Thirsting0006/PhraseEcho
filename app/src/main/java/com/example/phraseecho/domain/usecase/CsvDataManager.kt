package com.example.phraseecho.domain.usecase

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import com.example.phraseecho.data.repository.EntryRepository
import com.example.phraseecho.domain.CsvExportHelper
import com.example.phraseecho.domain.CsvImportHelper
import com.example.phraseecho.domain.LanguageMismatchException
import com.example.phraseecho.domain.UiStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 126 - Task 6: Centralized CSV Data Management
 * 
 * Single source of truth for CSV import/export operations.
 * Benefits:
 * - Reusable across ViewModels
 * - Easier to test
 * - Consistent error handling
 */
@Singleton
class CsvDataManager @Inject constructor(
    private val entryRepository: EntryRepository,
    private val csvImportHelper: CsvImportHelper,
    private val csvExportHelper: CsvExportHelper
) {
    sealed class ImportResult {
        object Loading : ImportResult()
        data class Success(val inserted: Int, val updated: Int) : ImportResult()
        data class Error(val message: String) : ImportResult()
    }

    sealed class ExportResult {
        object Loading : ExportResult()
        data class Success(val filePath: String) : ExportResult()
        data class Error(val message: String) : ExportResult()
    }

    /**
     * Import CSV data from URI
     * 
     * @param uri URI of the CSV file
     * @param contentResolver Content resolver to read the file
     * @param langCode Language code for filtering entries
     * @return ImportResult with success/error details
     */
    suspend fun importCsv(
        uri: Uri,
        contentResolver: ContentResolver,
        langCode: String
    ): ImportResult = withContext(Dispatchers.IO) {
        try {
            Log.d("CsvDataManager", "Starting CSV import from: $uri")
            Log.d("CsvImport", "Importing into active language: $langCode")  // Phase 140 Task 3.2
            
            // Get real filename from ContentResolver
            val fileName = getFileNameFromUri(uri, contentResolver)
            Log.d("CsvDataManager", "Resolved filename: $fileName")
            
            // Validate file extension (since we accept */* MIME type)
            if (!fileName.endsWith(".csv", ignoreCase = true)) {
                Log.e("CsvDataManager", "Invalid file type: $fileName")
                return@withContext ImportResult.Error("Please select a CSV file (.csv)")
            }
            
            // Read and parse CSV
            val inputStream = contentResolver.openInputStream(uri)
                ?: return@withContext ImportResult.Error("Failed to open file")
            
            var entries = csvImportHelper.parse(inputStream, langCode)
            Log.d("CsvDataManager", "Parsed ${entries.size} entries from CSV")
            
            // Filter out any residual header row that bypassed header detection
            val filteredEntries = entries.filter { entry ->
                entry.targetLanguageCode != "targetLanguageCode" && 
                entry.text.lowercase() != "text"
            }
            
            if (filteredEntries.size < entries.size) {
                val removedCount = entries.size - filteredEntries.size
                Log.w("CsvDataManager", "Filtered out $removedCount header-like entries")
                entries = filteredEntries
            }
            
            // Abort if no valid entries remain after filtering
            if (entries.isEmpty()) {
                Log.e("CsvDataManager", "No valid entries after filtering (possibly only header row)")
                return@withContext ImportResult.Error("CSV file contains no valid data entries")
            }
            
            // Fallback language-consistency guard (in case early check in CsvImportHelper was bypassed)
            run {
                // Resolve UI copy from the current system locale once per operation.
                val uiStrings = UiStrings.forLocale(java.util.Locale.getDefault())
                val languageMismatchError = uiStrings.importLanguageMismatch
                
                // Verify first entry's language matches the active language
                val firstEntryLangCode = entries.first().targetLanguageCode
                if (firstEntryLangCode != langCode) {
                    Log.e("CsvDataManager", "Language mismatch: CSV=$firstEntryLangCode, Current=$langCode")
                    return@withContext ImportResult.Error(languageMismatchError)
                }
                
                // Reject mixed-language CSV files
                val allEntriesMatchLang = entries.all { it.targetLanguageCode == langCode }
                if (!allEntriesMatchLang) {
                    Log.e("CsvDataManager", "Mixed language codes in CSV (not all entries match $langCode)")
                    return@withContext ImportResult.Error(languageMismatchError)
                }
            }
            
            // Import entries
            var insertedCount = 0
            var updatedCount = 0
            
            for (entry in entries) {
                val existingEntry = entryRepository.findDuplicateCandidate(
                    entry.text,
                    entry.targetLanguageCode
                )
                
                if (existingEntry != null) {
                    // Update existing entry
                    entryRepository.update(entry.copy(id = existingEntry.id))
                    updatedCount++
                } else {
                    // Insert new entry
                    entryRepository.insert(entry)
                    insertedCount++
                }
            }
            
            Log.d("CsvDataManager", "Import completed: $insertedCount inserted, $updatedCount updated")
            ImportResult.Success(insertedCount, updatedCount)
            
        } catch (e: LanguageMismatchException) {
            Log.e("CsvDataManager", "Language mismatch during early parse: ${e.detectedLanguage}")
            
            // Resolve UI copy from the current system locale.
            val uiStrings = UiStrings.forLocale(java.util.Locale.getDefault())
            
            ImportResult.Error(uiStrings.importLanguageMismatch)
        } catch (e: Exception) {
            Log.e("CsvDataManager", "Import failed", e)
            ImportResult.Error(e.message ?: "Unknown error")
        }
    }

    /**
     * Extract real filename from content:// URI using ContentResolver.
     * 
     * Falls back to URI string if query fails.
     */
    private fun getFileNameFromUri(uri: Uri, contentResolver: ContentResolver): String {
        // Try to query DISPLAY_NAME column
        var fileName = "unknown"
        try {
            contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) {
                        fileName = cursor.getString(nameIndex)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("CsvDataManager", "Failed to query filename, using fallback", e)
        }

        // Fallback: extract from path or use default
        if (fileName == "unknown") {
            fileName = uri.lastPathSegment ?: uri.toString()
        }

        return fileName
    }

    /**
     * Export CSV data to URI
     * 
     * @param uri URI where to save the CSV file
     * @param contentResolver Content resolver to write the file
     * @param langCode Language code for filtering entries
     * @return ExportResult with success/error details
     */
    suspend fun exportCsv(
        uri: Uri,
        contentResolver: ContentResolver,
        langCode: String
    ): ExportResult = withContext(Dispatchers.IO) {
        try {
            Log.d("CsvDataManager", "Starting CSV export to: $uri")
            Log.d("CsvDataManager", "Language code: $langCode")
            
            // Get all entries for the language
            val entries = entryRepository.getAllEntriesSync(langCode)
            Log.d("CsvDataManager", "Exporting ${entries.size} entries for language: $langCode")  // Phase 140 Task 3
            
            if (entries.isEmpty()) {
                return@withContext ExportResult.Error("No entries to export")
            }
            
            // Generate CSV string
            val csvContent = csvExportHelper.generateCsv(entries)
            
            // Write to output stream
            val outputStream = contentResolver.openOutputStream(uri)
                ?: return@withContext ExportResult.Error("Failed to create file")
            
            outputStream.use { stream ->
                stream.write(csvContent.toByteArray())
            }
            
            Log.d("CsvDataManager", "Export completed successfully")
            ExportResult.Success(uri.toString())
            
        } catch (e: Exception) {
            Log.e("CsvDataManager", "Export failed", e)
            ExportResult.Error(e.message ?: "Unknown error")
        }
    }
}
