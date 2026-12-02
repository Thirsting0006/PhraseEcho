package com.example.phraseecho.domain.usecase

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import com.example.phraseecho.BuildConfig
import com.example.phraseecho.data.backup.BackupCategoryDto
import com.example.phraseecho.data.backup.BackupEntryDto
import com.example.phraseecho.data.backup.BackupJsonCodec
import com.example.phraseecho.data.backup.BackupManifest
import com.example.phraseecho.data.backup.BackupPayload
import com.example.phraseecho.data.backup.BackupReviewLogDto
import com.example.phraseecho.data.backup.BackupValidator
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.data.local.entity.Entry
import com.example.phraseecho.data.local.entity.ReviewLog
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.EntryType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates complete JSON backup/restore. CSV remains in CsvDataManager and is not
 * called from this class.
 */
@Singleton
class BackupDataManager @Inject constructor(
    private val database: AppDatabase,
    private val userPreferencesRepository: UserPreferencesRepository
) {
    data class PreparedBackup(
        val bytes: ByteArray,
        val fileName: String
    )

    data class RestorePreview(
        val payload: BackupPayload,
        val appVersion: String,
        val createdAt: Long,
        val categoryCount: Int,
        val entryCount: Int,
        val reviewLogCount: Int
    )

    sealed class ExportResult {
        data class Success(val filePath: String) : ExportResult()
        data class Error(val message: String) : ExportResult()
    }

    sealed class RestoreResult {
        data class Success(val entryCount: Int) : RestoreResult()
        data class SuccessWithWarning(val entryCount: Int, val warning: String) : RestoreResult()
        data class Error(val message: String) : RestoreResult()
    }

    suspend fun prepareBackup(): Result<PreparedBackup> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = database.withTransaction {
                // Every table is read under the same Room transaction for a consistent snapshot.
                val categories = database.categoryDao().getAllForBackup()
                val entries = database.entryDao().getAllForBackup()
                val logs = database.reviewLogDao().getAllForBackup()
                require(entries.isNotEmpty()) { "Backup contains no entries" }
                BackupPayload(
                    manifest = BackupManifest(
                        formatVersion = BackupValidator.FORMAT_VERSION,
                        appVersion = BuildConfig.VERSION_NAME,
                        createdAt = System.currentTimeMillis(),
                        categoryCount = categories.size,
                        entryCount = entries.size,
                        reviewLogCount = logs.size
                    ),
                    categories = categories.map(::toDto),
                    entries = entries.map(::toDto),
                    reviewLogs = logs.map(::toDto)
                )
            }
            val bytes = BackupJsonCodec.encodedBytes(payload)
            require(bytes.size.toLong() <= BackupValidator.MAX_BYTES) { "Backup exceeds 64 MiB" }
            PreparedBackup(
                bytes = bytes,
                fileName = defaultBackupFileName(Date(payload.manifest.createdAt))
            )
        }
    }

    suspend fun writeBackup(
        prepared: PreparedBackup,
        uri: Uri,
        contentResolver: ContentResolver
    ): ExportResult = withContext(Dispatchers.IO) {
        try {
            require(prepared.bytes.size.toLong() <= BackupValidator.MAX_BYTES) { "Backup exceeds 64 MiB" }
            contentResolver.openOutputStream(uri, "rwt")?.use { output ->
                output.write(prepared.bytes)
                output.flush()
            } ?: throw IllegalStateException("Failed to open destination")
            ExportResult.Success(uri.toString())
        } catch (error: Exception) {
            runCatching { contentResolver.delete(uri, null, null) }
            Log.e(TAG, "JSON backup write failed", error)
            ExportResult.Error(error.message ?: "Backup failed")
        }
    }

    fun defaultBackupFileName(now: Date = Date()): String =
        "PhraseEcho_backup_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now)}.json"

    suspend fun readRestorePreview(
        uri: Uri,
        contentResolver: ContentResolver
    ): Result<RestorePreview> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = contentResolver.openInputStream(uri)?.use(::readAtMostLimit)
                ?: throw IllegalArgumentException("Failed to open backup file")
            val jsonText = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
            val payload = BackupJsonCodec.decode(jsonText)
            RestorePreview(
                payload = payload,
                appVersion = payload.manifest.appVersion,
                createdAt = payload.manifest.createdAt,
                categoryCount = payload.manifest.categoryCount,
                entryCount = payload.manifest.entryCount,
                reviewLogCount = payload.manifest.reviewLogCount
            )
        }
    }

    suspend fun restore(
        preview: RestorePreview
    ): RestoreResult = withContext(Dispatchers.IO) {
        try {
            BackupValidator.validate(preview.payload)
            database.withTransaction {
                val reviewLogDao = database.reviewLogDao()
                val entryDao = database.entryDao()
                val categoryDao = database.categoryDao()
                reviewLogDao.deleteAllForRestore()
                entryDao.deleteAllForRestore()
                categoryDao.deleteAllForRestore()
                categoryDao.insertAllForRestore(preview.payload.categories.map(::toEntity))
                entryDao.insertAllForRestore(preview.payload.entries.map(::toEntity))
                reviewLogDao.insertAllForRestore(preview.payload.reviewLogs.map(::toEntity))
                check(categoryDao.countForRestore() == preview.payload.manifest.categoryCount)
                check(entryDao.countForRestore() == preview.payload.manifest.entryCount)
                check(reviewLogDao.countForRestore() == preview.payload.manifest.reviewLogCount)
            }
            try {
                // One DataStore edit resets all category selectors while preserving every other setting.
                userPreferencesRepository.resetDataFiltersAfterRestore()
                RestoreResult.Success(preview.payload.entries.size)
            } catch (warning: Exception) {
                RestoreResult.SuccessWithWarning(
                    preview.payload.entries.size,
                    warning.message ?: "Data restored, but filters could not be reset"
                )
            }
        } catch (error: Exception) {
            RestoreResult.Error(error.message ?: "Restore failed")
        }
    }

    private fun readAtMostLimit(input: InputStream): ByteArray {
        val max = BackupValidator.MAX_BYTES.toInt()
        val output = java.io.ByteArrayOutputStream(minOf(max, 8192))
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) {
                val one = input.read()
                if (one < 0) break
                total++
                if (total > max) throw IllegalArgumentException("Backup exceeds 64 MiB")
                output.write(one)
                continue
            }
            total += read
            if (total > max) throw IllegalArgumentException("Backup exceeds 64 MiB")
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun toDto(category: Category) = BackupCategoryDto(
        id = category.id,
        name = category.name,
        isDefault = category.isDefault,
        sortOrder = category.sortOrder,
        createdAt = category.createdAt
    )

    private fun toDto(entry: Entry) = BackupEntryDto(
        id = entry.id,
        type = entry.type.name,
        text = entry.text,
        translation = entry.translation,
        notes = entry.notes,
        categoryId = entry.categoryId,
        tags = entry.tags,
        weight = entry.weight,
        level = entry.level,
        streak = entry.streak,
        nextReviewAt = entry.nextReviewAt,
        lastReviewedAt = entry.lastReviewedAt,
        isMastered = entry.isMastered,
        totalReviews = entry.totalReviews,
        correctReviews = entry.correctReviews,
        createdAt = entry.createdAt,
        updatedAt = entry.updatedAt,
        phonetic = entry.phonetic,
        targetLanguageCode = entry.targetLanguageCode,
        easinessFactor = entry.easinessFactor,
        currentInterval = entry.currentInterval,
        maxLevelReached = entry.maxLevelReached,
        lastGrade = entry.lastGrade,
        directCapturedAt = entry.directCapturedAt
    )

    private fun toDto(log: ReviewLog) = BackupReviewLogDto(
        id = log.id,
        entryId = log.entryId,
        grade = log.grade,
        levelBefore = log.levelBefore,
        levelAfter = log.levelAfter,
        reviewedAt = log.reviewedAt,
        replayCount = log.replayCount,
        isRevealed = log.isRevealed,
        scheduledDueAt = log.scheduledDueAt
    )

    private fun toEntity(category: BackupCategoryDto) = Category(
        id = category.id,
        name = category.name,
        isDefault = category.isDefault,
        sortOrder = category.sortOrder,
        createdAt = category.createdAt
    )

    private fun toEntity(entry: BackupEntryDto) = Entry(
        id = entry.id,
        type = EntryType.valueOf(entry.type),
        text = entry.text,
        translation = entry.translation,
        notes = entry.notes,
        userAudioPath = null,
        ttsAudioPath = null,
        categoryId = entry.categoryId,
        tags = entry.tags,
        weight = entry.weight,
        level = entry.level,
        streak = entry.streak,
        nextReviewAt = entry.nextReviewAt,
        lastReviewedAt = entry.lastReviewedAt,
        isMastered = entry.isMastered,
        totalReviews = entry.totalReviews,
        correctReviews = entry.correctReviews,
        createdAt = entry.createdAt,
        updatedAt = entry.updatedAt,
        phonetic = entry.phonetic,
        targetLanguageCode = entry.targetLanguageCode,
        easinessFactor = entry.easinessFactor,
        currentInterval = entry.currentInterval,
        maxLevelReached = entry.maxLevelReached,
        lastGrade = entry.lastGrade,
        directCapturedAt = entry.directCapturedAt
    )

    private fun toEntity(log: BackupReviewLogDto) = ReviewLog(
        id = log.id,
        entryId = log.entryId,
        grade = log.grade,
        levelBefore = log.levelBefore,
        levelAfter = log.levelAfter,
        reviewedAt = log.reviewedAt,
        replayCount = log.replayCount,
        isRevealed = log.isRevealed,
        scheduledDueAt = log.scheduledDueAt
    )

    private companion object {
        const val TAG = "BackupDataManager"
    }
}
