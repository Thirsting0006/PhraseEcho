package com.example.phraseecho.domain.usecase

import android.content.ContentResolver
import android.net.Uri
import com.example.phraseecho.data.backup.BackupCategoryDto
import com.example.phraseecho.data.backup.BackupEntryDto
import com.example.phraseecho.data.backup.BackupJsonCodec
import com.example.phraseecho.data.backup.BackupManifest
import com.example.phraseecho.data.backup.BackupPayload
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.repository.UserPreferencesRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.ByteArrayOutputStream

class BackupDataManagerWriteTest {
    @Test
    fun `backup uses truncating rwt destination mode`() = runBlocking {
        val uri = mock<Uri>()
        val resolver = mock<ContentResolver>()
        val output = ByteArrayOutputStream()
        doReturn(output).whenever(resolver).openOutputStream(uri, "rwt")
        val manager = BackupDataManager(mock<AppDatabase>(), mock<UserPreferencesRepository>())
        val payload = BackupPayload(
            manifest = BackupManifest(1, "2.1", 1, 1, 1, 0),
            categories = listOf(BackupCategoryDto(1, "General", 1, 0, 1)),
            entries = listOf(
                BackupEntryDto(
                    1, "WORD", "a", "b", null, 1, "[]", 50, 1, 0,
                    0, 0, false, 0, 0, 1, 1, null, "en-US", 2.5, 0, 1, null, null
                )
            ),
            reviewLogs = emptyList()
        )
        val prepared = BackupDataManager.PreparedBackup(
            bytes = BackupJsonCodec.encodedBytes(payload),
            fileName = "PhraseEcho_backup_19700101_000000.json"
        )

        val result = manager.writeBackup(prepared, uri, resolver)

        verify(resolver).openOutputStream(uri, "rwt")
        assertTrue(result is BackupDataManager.ExportResult.Success)
    }

    @Test
    fun `backup write failure attempts to delete destination`() = runBlocking {
        val uri = mock<Uri>()
        val resolver = mock<ContentResolver>()
        org.mockito.kotlin.doThrow(IllegalStateException("disk full"))
            .whenever(resolver).openOutputStream(uri, "rwt")
        val manager = BackupDataManager(mock<AppDatabase>(), mock<UserPreferencesRepository>())
        val prepared = BackupDataManager.PreparedBackup(
            bytes = byteArrayOf(1),
            fileName = "backup.json"
        )

        val result = manager.writeBackup(prepared, uri, resolver)

        verify(resolver).delete(uri, null, null)
        assertTrue(result is BackupDataManager.ExportResult.Error)
    }
}
