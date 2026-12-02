package com.example.phraseecho.domain

import android.util.Log
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.repository.CategoryRepository
import java.io.InputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Exception thrown when the language code in the CSV file doesn't match the current active language.
 */
class LanguageMismatchException(val detectedLanguage: String) : Exception("Language mismatch: $detectedLanguage")

/**
 * RFC 4180 CSV import helper supporting standard 20-24 column app exports.
 *
 * Column index mapping:
 * [0] type, [1] text, [2] phonetic, [3] translation, [4] notes, [5] tags,
 * [6] categoryName, [7] weight, [8] level, [9] streak, [10] isMastered,
 * [11] nextReviewAt, [12] lastReviewedAt, [13] totalReviews, [14] correctReviews,
 * [15] createdAt, [16] updatedAt, [17] targetLanguageCode, [18] userAudioPath, [19] ttsAudioPath,
 * [20] easinessFactor, [21] currentInterval, [22] maxLevelReached, [23] lastGrade
 *
 * Compatibility:
 * - Supports quoted multiline fields via quote-parity buffering.
 * - Legacy 20-23 column files default missing algorithm fields (EF=2.5, interval=0, maxLevel=level, lastGrade=null).
 * - tags column is ignored and frozen to "[]".
 * - EntryType is always re-derived from text via TextNormalizer.
 */
@Singleton
class CsvImportHelper @Inject constructor(
    private val categoryRepository: CategoryRepository
) {

    /**
     * Parses a UTF-8 CSV stream into [Entry] objects scoped to [currentLangCode].
     */
    suspend fun parse(inputStream: InputStream, currentLangCode: String): List<Entry> {
        val entries = mutableListOf<Entry>()
        
        try {
            // Enforce UTF-8 decoding
            val reader = BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8))
            
            // Split on commas outside double quotes
            val csvSplitRegex = ",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)".toRegex()
            
            var line: String?
            val currentRecord = StringBuilder()
            var lineNumber = 0
            
            Log.d("CsvImport", "Starting CSV parsing for language: $currentLangCode")
            
            var firstValidEntryChecked = false
            
            while (reader.readLine().also { line = it } != null) {
                lineNumber++
                currentRecord.append(line)

                // Handle multiline quoted fields using quote-parity buffering
                val quoteCount = currentRecord.count { it == '"' }
                if (quoteCount % 2 != 0) {
                    Log.d("CsvImport", "Line $lineNumber: Unmatched quotes (count=$quoteCount), continuing to next line")
                    currentRecord.append("\n")
                    continue 
                }

                // Balanced quotes: parse accumulated record
                var fullLine = currentRecord.toString().trim()
                currentRecord.clear()

                // Strip UTF-8 BOM (U+FEFF) if present
                if (fullLine.isNotEmpty() && fullLine[0] == '\uFEFF') {
                    fullLine = fullLine.substring(1)
                    Log.d("CsvImport", "Line $lineNumber: Removed BOM character")
                }

                // Skip blank lines
                if (fullLine.isBlank()) {
                    Log.d("CsvImport", "Line $lineNumber: Skipping empty line")
                    continue
                }

                // Skip header row (case-insensitive, BOM/quote tolerant)
                val normalizedLine = fullLine.trim().removePrefix("\uFEFF").lowercase()
                if (normalizedLine.startsWith("type,text") ||
                    normalizedLine.startsWith("\"type\",\"text\"")) {
                    Log.d("CsvImport", "Line $lineNumber: Skipping header line (BOM handled)")
                    continue
                }

                try {
                    // Split columns and unquote RFC 4180 values
                    val tokens = fullLine.split(csvSplitRegex).map { token ->
                        token.trim()
                            .removeSurrounding("\"")
                            .replace("\"\"", "\"")
                    }
                    
                    Log.d("CsvImport", "Line $lineNumber: Parsed ${tokens.size} columns")

                    // Require at least type, text, phonetic, translation
                    if (tokens.size < 4) {
                        Log.w("CsvImport", "Line $lineNumber: Insufficient columns (${tokens.size}), skipping")
                        continue
                    }

                    // Early language validation before parsing remaining fields
                    if (!firstValidEntryChecked && tokens.size > 17) {
                        val csvLangCode = tokens.getOrNull(17)?.ifBlank { null }
                        if (csvLangCode != null && csvLangCode != currentLangCode) {
                            Log.e("CsvImport", "Early termination: Language mismatch found: $csvLangCode (expected $currentLangCode)")
                            throw LanguageMismatchException(csvLangCode)
                        }
                        if (csvLangCode != null) {
                            firstValidEntryChecked = true
                            Log.d("CsvImport", "First entry language validated: $csvLangCode")
                        }
                    }

                    // ========== Strict Column Mapping (0-23) ==========
                    
                    // [0] TYPE: Always re-derived from text via TextNormalizer
                    val rawText = tokens.getOrNull(1) ?: ""
                    val type = if (rawText.isNotBlank()) {
                        TextNormalizer.determineType(rawText)
                    } else {
                        EntryType.WORD
                    }
                    Log.d("CsvImport", "Line $lineNumber: Type auto-calibrated to '$type' for text='${rawText.take(30)}...'")

                    
                    // [1] TEXT (required)
                    val text = tokens.getOrNull(1) ?: ""
                    if (text.isBlank()) {
                        Log.w("CsvImport", "Line $lineNumber: Empty text field, skipping")
                        continue
                    }
                    
                    // [2] PHONETIC (optional)
                    val phonetic = tokens.getOrNull(2)?.ifBlank { null }
                    
                    // [3] TRANSLATION (optional)
                    val translation = tokens.getOrNull(3) ?: ""
                    
                    // [4] NOTES (optional)
                    val notes = tokens.getOrNull(4)?.ifBlank { null }
                    
                    // [5] TAGS: Frozen to "[]"; column retained for CSV compatibility
                    @Suppress("UNUSED_VARIABLE")
                    val ignoredTags = tokens.getOrNull(5)
                    val tagsJson = "[]"
                    
                    // [6] CATEGORY NAME -> categoryId
                    val categoryName = tokens.getOrNull(6)?.ifBlank { null } ?: "General"
                    val categoryId = categoryRepository.ensureCategoryExists(categoryName)
                    
                    // [7] WEIGHT
                    val weight = tokens.getOrNull(7)?.toIntOrNull() ?: 0
                    
                    // [8] LEVEL
                    val level = tokens.getOrNull(8)?.toIntOrNull() ?: 1
                    
                    // [9] STREAK
                    val streak = tokens.getOrNull(9)?.toIntOrNull() ?: 0
                    
                    // [10] IS_MASTERED
                    val isMastered = tokens.getOrNull(10)?.lowercase()?.let {
                        it == "true" || it == "1"
                    } ?: false
                    
                    // [11] NEXT_REVIEW_AT (epoch ms)
                    val nextReviewAt = tokens.getOrNull(11)?.toLongOrNull() ?: 0L
                    
                    // [12] LAST_REVIEWED_AT (epoch ms)
                    val lastReviewedAt = tokens.getOrNull(12)?.toLongOrNull() ?: 0L
                    
                    // [13] TOTAL_REVIEWS
                    val totalReviews = tokens.getOrNull(13)?.toIntOrNull() ?: 0
                    
                    // [14] CORRECT_REVIEWS
                    val correctReviews = tokens.getOrNull(14)?.toIntOrNull() ?: 0
                    
                    // [15] CREATED_AT (epoch ms)
                    val createdAt = tokens.getOrNull(15)?.toLongOrNull() ?: System.currentTimeMillis()
                    
                    // [16] UPDATED_AT (epoch ms)
                    val updatedAt = tokens.getOrNull(16)?.toLongOrNull() ?: System.currentTimeMillis()
                    
                    // [17] TARGET_LANGUAGE_CODE (falls back to active language when absent)
                    val targetLanguageCode = tokens.getOrNull(17)?.ifBlank { null } ?: currentLangCode
                    
                    // [18] USER_AUDIO_PATH and [19] TTS_AUDIO_PATH always import as null
                    
                    // [20] EASINESS_FACTOR (default 2.5)
                    val easinessFactor = tokens.getOrNull(20)?.toDoubleOrNull() ?: 2.5
                    
                    // [21] CURRENT_INTERVAL (default 0L)
                    val currentInterval = tokens.getOrNull(21)?.toLongOrNull() ?: 0L
                    
                    // [22] MAX_LEVEL_REACHED (defaults to current level)
                    val maxLevelReached = tokens.getOrNull(22)?.toIntOrNull() ?: level
                    
                    // [23] LAST_GRADE (null when absent in legacy CSV)
                    val lastGrade = tokens.getOrNull(23)?.toIntOrNull()

                    val entry = Entry(
                        id = 0, // Regenerated by Room auto-increment
                        type = type,
                        text = text,
                        phonetic = phonetic,
                        translation = translation,
                        notes = notes,
                        tags = tagsJson,
                        categoryId = categoryId,
                        weight = weight,
                        level = level,
                        streak = streak,
                        isMastered = isMastered,
                        nextReviewAt = nextReviewAt,
                        lastReviewedAt = lastReviewedAt,
                        totalReviews = totalReviews,
                        correctReviews = correctReviews,
                        createdAt = createdAt,
                        updatedAt = updatedAt,
                        targetLanguageCode = targetLanguageCode,
                        userAudioPath = null,
                        ttsAudioPath = null,
                        easinessFactor = easinessFactor,
                        currentInterval = currentInterval,
                        maxLevelReached = maxLevelReached,
                        lastGrade = lastGrade
                    )
                    
                    entries.add(entry)
                    Log.d("CsvImport", "Line $lineNumber: ✓ Parsed entry: '$text' (level=$level, reviews=$totalReviews)")
                    
                } catch (e: LanguageMismatchException) {
                    // Propagate language mismatch immediately
                    throw e
                } catch (e: Exception) {
                    Log.e("CsvImport", "Line $lineNumber: ✗ Error parsing record: $fullLine", e)
                    Log.e("CsvImport", "Exception: ${e.javaClass.simpleName} - ${e.message}")
                    // Skip malformed row without aborting remaining rows
                }
            }
            
            reader.close()
            
            Log.d("CsvImport", "=== Parsing complete: ${entries.size} entries parsed ===")
            if (entries.isEmpty()) {
                Log.w("CsvImport", "⚠ WARNING: No entries were parsed! Check logs above for details.")
            }
            
            return entries
            
        } catch (e: LanguageMismatchException) {
            // Preserve LanguageMismatchException type for caller handling
            throw e
        } catch (e: Exception) {
            Log.e("CsvImport", "✗ Fatal error reading CSV file", e)
            e.printStackTrace()
            throw Exception("Failed to parse CSV file: ${e.message}", e)
        }
    }
}
