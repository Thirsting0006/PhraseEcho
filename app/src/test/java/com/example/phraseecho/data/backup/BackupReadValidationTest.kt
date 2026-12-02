package com.example.phraseecho.data.backup

import android.content.ContentResolver
import android.net.Uri
import com.example.phraseecho.data.local.AppDatabase
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.usecase.BackupDataManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.whenever
import java.io.ByteArrayInputStream

class BackupReadValidationTest {
    private val uri = mock<Uri>()

    @Test
    fun `restore read rejects a payload over 64 MiB before parsing`() = runBlocking {
        val resolver = mock<ContentResolver>()
        doReturn(ByteArrayInputStream(ByteArray(BackupValidator.MAX_BYTES.toInt() + 1)))
            .whenever(resolver).openInputStream(uri)
        val manager = BackupDataManager(mock<AppDatabase>(), mock<UserPreferencesRepository>())

        val result = manager.readRestorePreview(uri, resolver)

        assertTrue(result.isFailure)
    }

    @Test
    fun `restore read rejects malformed UTF-8`() = runBlocking {
        val resolver = mock<ContentResolver>()
        doReturn(ByteArrayInputStream(byteArrayOf('{'.code.toByte(), 0xFF.toByte())))
            .whenever(resolver).openInputStream(uri)
        val manager = BackupDataManager(mock<AppDatabase>(), mock<UserPreferencesRepository>())

        val result = manager.readRestorePreview(uri, resolver)

        assertTrue(result.isFailure)
    }
}
