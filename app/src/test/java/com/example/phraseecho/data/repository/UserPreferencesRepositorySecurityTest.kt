package com.example.phraseecho.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.phraseecho.data.local.preferences.SecurePreferencesManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class UserPreferencesRepositorySecurityTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun mockAppContext(testName: String): Context {
        val context: Context = mock()
        val filesDir = temporaryFolder.newFolder(testName)
        whenever(context.applicationContext).thenReturn(context)
        whenever(context.filesDir).thenReturn(filesDir)
        return context
    }

    @Test
    fun `customApiKey should fail closed to null when encrypted read throws`() = runBlocking {
        val context = mockAppContext("prefs-security-custom")
        val secureManager: SecurePreferencesManager = mock()
        whenever(secureManager.getApiKey()).thenThrow(SecurityException("encryption unavailable"))

        val repository = UserPreferencesRepository(context, secureManager)

        val value = repository.customApiKey.first()
        assertNull(value)
    }

    @Test
    fun `setCustomApiKey preserves legacy value on failed write and removes it on success`() = runBlocking {
        val failedContext = mockAppContext("prefs-security-write-failed")
        seedLegacyApiKey(failedContext, "legacy-key")
        val failedSecureManager: SecurePreferencesManager = mock()
        whenever(failedSecureManager.saveApiKey(any())).thenReturn(false)
        val failedRepository = UserPreferencesRepository(failedContext, failedSecureManager)

        val failure = runCatching {
            failedRepository.setCustomApiKey("new-key")
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertNull(failedRepository.customApiKey.first())
        whenever(failedSecureManager.saveApiKey("legacy-key")).thenReturn(true)
        whenever(failedSecureManager.getApiKey()).thenReturn("legacy-key")
        assertEquals("legacy-key", failedRepository.customApiKey.first())
        verify(failedSecureManager, times(2)).saveApiKey("legacy-key")

        val successfulContext = mockAppContext("prefs-security-write-successful")
        seedLegacyApiKey(successfulContext, "legacy-key")
        val successfulSecureManager: SecurePreferencesManager = mock()
        whenever(successfulSecureManager.saveApiKey(any())).thenReturn(true)
        whenever(successfulSecureManager.getApiKey()).thenReturn("new-key")
        val successfulRepository = UserPreferencesRepository(successfulContext, successfulSecureManager)

        successfulRepository.setCustomApiKey("new-key")

        assertEquals("new-key", successfulRepository.customApiKey.first())
        verify(successfulSecureManager, never()).saveApiKey("legacy-key")
        Unit
    }

    @Test
    fun `groqApiKey should fail closed to null when encrypted read throws`() = runBlocking {
        val context = mockAppContext("prefs-security-groq")
        val secureManager: SecurePreferencesManager = mock()
        whenever(secureManager.getGroqApiKey()).thenThrow(SecurityException("encryption unavailable"))

        val repository = UserPreferencesRepository(context, secureManager)

        val value = repository.groqApiKey.first()
        assertNull(value)
    }

    @Test
    fun `saving groqApiKey publishes the new value immediately`() = runBlocking {
        val context = mockAppContext("prefs-groq-immediate-update")
        val secureManager: SecurePreferencesManager = mock()
        whenever(secureManager.getGroqApiKey()).thenReturn("")
        val repository = UserPreferencesRepository(context, secureManager)

        assertNull(repository.groqApiKey.first())

        repository.setGroqApiKey("gsk-new-key")

        assertEquals("gsk-new-key", repository.groqApiKey.first())
        verify(secureManager).saveGroqApiKey("gsk-new-key")
    }

    @Test
    fun `groqEnabled defaults to system mode and preserves an explicit true`() = runBlocking {
        val context = mockAppContext("prefs-groq-enabled")
        val secureManager: SecurePreferencesManager = mock()
        val repository = UserPreferencesRepository(context, secureManager)

        assertEquals(false, repository.groqEnabled.first())

        repository.setGroqEnabled(true)

        assertEquals(true, repository.groqEnabled.first())
    }

    @Test
    fun `secure storage availability flow should expose manager status`() = runBlocking {
        val context = mockAppContext("prefs-security-state")
        val secureManager: SecurePreferencesManager = mock()
        whenever(secureManager.isSecureStorageAvailable()).thenReturn(false)

        val repository = UserPreferencesRepository(context, secureManager)

        val value = repository.isSecureStorageAvailable.first()
        assertEquals(false, value)
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun seedLegacyApiKey(context: Context, key: String) {
        val accessor = Class.forName(
            "com.example.phraseecho.data.repository.UserPreferencesRepositoryKt"
        ).getDeclaredMethod("access\$getUserPreferencesDataStore", Context::class.java)
        val dataStore = accessor.invoke(null, context) as DataStore<Preferences>
        dataStore.edit { preferences ->
            preferences[stringPreferencesKey("custom_api_key")] = key
        }
    }
}
