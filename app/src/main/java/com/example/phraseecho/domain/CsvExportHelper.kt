package com.example.phraseecho.domain

import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.repository.CategoryRepository
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

/**
 * RFC 4180 CSV export helper.
 *
 * Column order (24 columns):
 * type, text, phonetic, translation, notes, tags, categoryName, weight, level, streak,
 * isMastered, nextReviewAt, lastReviewedAt, totalReviews, correctReviews,
 * createdAt, updatedAt, targetLanguageCode, userAudioPath, ttsAudioPath,
 * easinessFactor, currentInterval, maxLevelReached, lastGrade
 *
 * Notes:
 * - Entry IDs are omitted and regenerated on import.
 * - Audio paths are always exported as empty strings.
 * - Exports human-readable categoryName rather than categoryId.
 */
@Singleton
class CsvExportHelper @Inject constructor(
    private val categoryRepository: CategoryRepository
) {

    /** Generates a 24-column RFC 4180 CSV string with header row. */
    fun generateCsv(entries: List<Entry>): String {
        val sb = StringBuilder()
        
        // 1. Write header row
        sb.append("type,text,phonetic,translation,notes,tags,categoryName,weight,level,streak,isMastered,nextReviewAt,lastReviewedAt,totalReviews,correctReviews,createdAt,updatedAt,targetLanguageCode,userAudioPath,ttsAudioPath,easinessFactor,currentInterval,maxLevelReached,lastGrade")
        sb.append("\n")

        // 2. Write data rows
        for (entry in entries) {
            val categoryName = runBlocking {
                categoryRepository.getCategoryById(entry.categoryId)?.name ?: "General"
            }
            
            val row = listOf(
                entry.type,                 // 1. type (EntryType enum)
                entry.text,                 // 2. text
                entry.phonetic,             // 3. phonetic (nullable)
                entry.translation,          // 4. translation
                entry.notes,                // 5. notes (nullable)
                entry.tags,                 // 6. tags (frozen JSON array string)
                categoryName,               // 7. categoryName (human-readable)
                entry.weight,               // 8. weight
                entry.level,                // 9. level
                entry.streak,               // 10. streak
                entry.isMastered,           // 11. isMastered (boolean)
                entry.nextReviewAt,         // 12. nextReviewAt (timestamp)
                entry.lastReviewedAt,       // 13. lastReviewedAt (timestamp)
                entry.totalReviews,         // 14. totalReviews
                entry.correctReviews,       // 15. correctReviews
                entry.createdAt,            // 16. createdAt (timestamp)
                entry.updatedAt,            // 17. updatedAt (timestamp)
                entry.targetLanguageCode,   // 18. targetLanguageCode
                "",                         // 19. userAudioPath (always empty)
                "",                         // 20. ttsAudioPath (always empty)
                entry.easinessFactor,       // 21. easinessFactor
                entry.currentInterval,      // 22. currentInterval
                entry.maxLevelReached,      // 23. maxLevelReached
                entry.lastGrade ?: ""       // 24. lastGrade (empty string when null)
            ).joinToString(",") { escape(it) }
            
            sb.append(row)
            sb.append("\n")
        }
        
        return sb.toString()
    }

    /**
     * Escapes a CSV field per RFC 4180:
     * wraps values containing `,`, `"`, or `\n` in double quotes and doubles internal quotes.
     */
    private fun escape(value: Any?): String {
        if (value == null) return ""
        val stringValue = value.toString()
        
        // Quote fields containing commas, double quotes, or newlines
        if (stringValue.contains(",") || stringValue.contains("\"") || stringValue.contains("\n")) {
            return "\"" + stringValue.replace("\"", "\"\"") + "\""
        }
        return stringValue
    }
}
