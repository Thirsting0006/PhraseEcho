package com.example.phraseecho.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.phraseecho.data.local.preferences.SecurePreferencesManager
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.TranslationTarget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class UserPreferencesRepositoryTranslationTargetTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `legacy native language migrates to a manual canonical target`() = runBlocking {
        val context = mockContext("legacy-manual")
        seedPreferences(context, "native_language", "Spanish")

        val repository = UserPreferencesRepository(context, mock())

        assertEquals(
            TranslationTarget.Manual(SupportedLanguage.SPANISH),
            repository.translationTarget.first()
        )
        assertEquals("es-ES", readPreference(context, "translation_target"))
    }

    @Test
    fun `missing or invalid legacy target migrates to follow system`() = runBlocking {
        val missingContext = mockContext("missing-legacy")
        clearPreference(missingContext, "translation_target")
        clearPreference(missingContext, "native_language")
        val missingRepository = UserPreferencesRepository(missingContext, mock())
        assertEquals(TranslationTarget.FollowSystem, missingRepository.translationTarget.first())
        assertEquals("followSystem", readPreference(missingContext, "translation_target"))

        val invalidContext = mockContext("invalid-legacy")
        clearPreference(invalidContext, "translation_target")
        seedPreferences(invalidContext, "native_language", "Not a language")
        val invalidRepository = UserPreferencesRepository(invalidContext, mock())
        assertEquals(TranslationTarget.FollowSystem, invalidRepository.translationTarget.first())
    }

    @Test
    fun `canonical new target wins over the legacy value`() = runBlocking {
        val context = mockContext("new-target")
        seedPreferences(context, "native_language", "Spanish")
        seedPreferences(context, "translation_target", "ja-JP")

        val repository = UserPreferencesRepository(context, mock())

        assertEquals(
            TranslationTarget.Manual(SupportedLanguage.JAPANESE),
            repository.translationTarget.first()
        )
    }

    @Test
    fun `unknown persisted learning language remains explicitly unavailable`() = runBlocking {
        val context = mockContext("unknown-learning-language")
        seedPreferences(context, "current_language", "xx-XX")

        val repository = UserPreferencesRepository(context, mock())

        assertEquals(null, repository.currentLanguage.first())
    }

    private fun mockContext(name: String): Context {
        val context = mock<Context>()
        whenever(context.applicationContext).thenReturn(context)
        whenever(context.filesDir).thenReturn(temporaryFolder.newFolder(name))
        return context
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun seedPreferences(context: Context, key: String, value: String) {
        dataStore(context).edit { preferences ->
            preferences[stringPreferencesKey(key)] = value
        }
    }

    private suspend fun clearPreference(context: Context, key: String) {
        dataStore(context).edit { preferences ->
            preferences.remove(stringPreferencesKey(key))
        }
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun readPreference(context: Context, key: String): String? =
        dataStore(context).data.first()[stringPreferencesKey(key)]

    @Suppress("UNCHECKED_CAST")
    private fun dataStore(context: Context): DataStore<Preferences> {
        val accessor = Class.forName(
            "com.example.phraseecho.data.repository.UserPreferencesRepositoryKt"
        ).getDeclaredMethod("access\$getUserPreferencesDataStore", Context::class.java)
        return accessor.invoke(null, context) as DataStore<Preferences>
    }
}
