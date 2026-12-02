package com.example.phraseecho.data.repository

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.TranslationTarget
import com.example.phraseecho.domain.model.PeriodFilter
import com.example.phraseecho.domain.model.RadioScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(name = "user_preferences")

@Singleton
class UserPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val securePreferencesManager: com.example.phraseecho.data.local.preferences.SecurePreferencesManager // Phase 117-1
) {
    private companion object {
        private const val RADIO_HEARD_PREFIX = "radio_heard_v1_"
    }

    // Phase 097-1: Settings Infrastructure
    private object PreferencesKeys {
        val CURRENT_LANGUAGE = stringPreferencesKey("current_language")
        val AI_ENABLED = booleanPreferencesKey("ai_enabled")
        val CUSTOM_API_KEY = stringPreferencesKey("custom_api_key")
        val AI_MODEL = stringPreferencesKey("ai_model")
        val NATIVE_LANGUAGE = stringPreferencesKey("native_language")
        val TRANSLATION_TARGET = stringPreferencesKey("translation_target")
        val SELECTED_CATEGORY_ID = stringPreferencesKey("selected_category_id") // Phase 122
        val REVIEW_CATEGORY_ID = longPreferencesKey("review_category_id") // Phase 123 - Fix9
        val STATISTICS_CATEGORY_ID = longPreferencesKey("statistics_category_id")
        val STATISTICS_TREND_PERIOD = stringPreferencesKey("statistics_trend_period")
        val REVIEW_RADIO_MODE_ENABLED = booleanPreferencesKey("review_radio_mode_enabled")
        val REVIEW_RADIO_SCOPE = stringPreferencesKey("review_radio_scope")
        val PHASE_141_CLEANED = booleanPreferencesKey("phase_141_cleaned") // Phase 141.1: One-time cleanup flag
        val GROQ_ENABLED = booleanPreferencesKey("groq_enabled") // Phase 142 Task 3: Groq STT enabled
    }

    /**
     * Emits the active learning language, defaulting to ENGLISH when unset.
     */
    val currentLanguage: Flow<SupportedLanguage?> = context.userPreferencesDataStore.data.map { preferences ->
        val languageCode = preferences[PreferencesKeys.CURRENT_LANGUAGE]
        if (languageCode == null) {
            // Preserve Android's established first-use default.
            SupportedLanguage.ENGLISH
        } else {
            // An unknown persisted value is an explicit invalid state, not English.
            SupportedLanguage.fromCode(languageCode)
        }
    }

    /** Updates the active learning language. */
    suspend fun setLanguage(language: SupportedLanguage) {
        context.userPreferencesDataStore.edit { preferences ->
            preferences[PreferencesKeys.CURRENT_LANGUAGE] = language.code
        }
    }

    // AI settings flows
    val aiEnabled: Flow<Boolean> = context.userPreferencesDataStore.data.map { 
        it[PreferencesKeys.AI_ENABLED] ?: true 
    }
    
    // Read API key from encrypted storage, migrating any legacy DataStore value once.
    val customApiKey: Flow<String?> = context.userPreferencesDataStore.data.map { preferences ->
        val datastoreKey = preferences[PreferencesKeys.CUSTOM_API_KEY]
        if (!datastoreKey.isNullOrBlank()) {
            val migrated = securePreferencesManager.saveApiKey(datastoreKey)
            if (!migrated) return@map null
            context.userPreferencesDataStore.edit { prefs ->
                prefs.remove(PreferencesKeys.CUSTOM_API_KEY)
            }
            Log.d("UserPreferencesRepository", "API Key migrated to encrypted storage")
        }
        
        // Read from encrypted storage
        runCatching { securePreferencesManager.getApiKey() }
            .onFailure { error ->
                Log.e("UserPreferencesRepository", "Failed to read encrypted API Key, fallback to null", error)
            }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }
    
    // Groq API key: encrypted storage is the persisted source of truth; StateFlow publishes in-process writes immediately.
    private val _groqApiKey = MutableStateFlow(
        runCatching {
            securePreferencesManager.getGroqApiKey()
        }.onFailure { error ->
            Log.e("UserPreferencesRepository", "Failed to read encrypted Groq API Key, fallback to null", error)
        }.getOrNull()
            .orEmpty()
            .ifBlank { null }
    )
    val groqApiKey: Flow<String?> = _groqApiKey.asStateFlow()

    // Exposes secure storage availability so the UI can surface degradation notices.
    val isSecureStorageAvailable: Flow<Boolean> = flow {
        emit(securePreferencesManager.isSecureStorageAvailable())
    }
    
    val aiModel: Flow<String> = context.userPreferencesDataStore.data.map { 
        it[PreferencesKeys.AI_MODEL] ?: "google/gemini-2.0-flash-lite-001" 
    }
    
    /**
     * Translation target preference. The first read performs the one-time legacy
     * `native_language` migration into the new canonical storage key.
     */
    val translationTarget: Flow<TranslationTarget> = flow {
        val initialPreferences = context.userPreferencesDataStore.data.first()
        if (!initialPreferences.contains(PreferencesKeys.TRANSLATION_TARGET)) {
            val migrated = legacyTranslationTarget(initialPreferences[PreferencesKeys.NATIVE_LANGUAGE])
            context.userPreferencesDataStore.edit { preferences ->
                preferences[PreferencesKeys.TRANSLATION_TARGET] = migrated.storageValue
            }
        }
        emitAll(
            context.userPreferencesDataStore.data.map { preferences ->
                TranslationTarget.fromStorage(preferences[PreferencesKeys.TRANSLATION_TARGET])
            }
        )
    }

    // Phase 097-1: AI Settings Update Methods
    suspend fun setAiEnabled(enabled: Boolean) {
        context.userPreferencesDataStore.edit { preferences ->
            preferences[PreferencesKeys.AI_ENABLED] = enabled
        }
    }

    // Save AI API key to encrypted storage and remove any legacy DataStore copy.
    suspend fun setCustomApiKey(key: String) {
        if (!securePreferencesManager.saveApiKey(key)) {
            throw IllegalStateException("Encrypted API Key write failed")
        }
        context.userPreferencesDataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.CUSTOM_API_KEY)
        }
    }
    
    // Save Groq API key to encrypted storage.
    suspend fun setGroqApiKey(key: String) {
        securePreferencesManager.saveGroqApiKey(key)
        _groqApiKey.value = key.ifBlank { null }
    }

    suspend fun setAiModel(model: String) {
        context.userPreferencesDataStore.edit { preferences ->
            preferences[PreferencesKeys.AI_MODEL] = model
        }
    }

    suspend fun setTranslationTarget(target: TranslationTarget) {
        context.userPreferencesDataStore.edit { preferences ->
            preferences[PreferencesKeys.TRANSLATION_TARGET] = target.storageValue
        }
    }

    private fun legacyTranslationTarget(value: String?): TranslationTarget {
        val language = when (value) {
            "Chinese (Simplified)" -> SupportedLanguage.CHINESE
            "English" -> SupportedLanguage.ENGLISH
            "Spanish" -> SupportedLanguage.SPANISH
            "Japanese" -> SupportedLanguage.JAPANESE
            "French" -> SupportedLanguage.FRENCH
            "German" -> SupportedLanguage.GERMAN
            "Korean" -> SupportedLanguage.KOREAN
            else -> SupportedLanguage.fromCode(value.orEmpty())
        }
        return language?.let(TranslationTarget::Manual) ?: TranslationTarget.FollowSystem
    }
    
    // Phase 122: Selected Category ID
    val selectedCategoryId: Flow<Long?> = context.userPreferencesDataStore.data.map {
        it[PreferencesKeys.SELECTED_CATEGORY_ID]?.toLongOrNull()
    }
    
    suspend fun setSelectedCategoryId(categoryId: Long) {
        context.userPreferencesDataStore.edit { preferences ->
            preferences[PreferencesKeys.SELECTED_CATEGORY_ID] = categoryId.toString()
        }
    }
    
    // Phase 123 - Fix9: Review Category Filter Persistence
    /**
     * Get the selected category ID for review screen.
     * Phase 123 - Fix9: Persists review category filter across app restarts
     */
    val reviewCategoryId: Flow<Long?> = context.userPreferencesDataStore.data
        .map { preferences -> preferences[PreferencesKeys.REVIEW_CATEGORY_ID] }
    
    /**
     * Set the selected category ID for review screen.
     * Phase 123 - Fix9
     * 
     * @param categoryId Category ID to filter by (null for all categories)
     */
    suspend fun setReviewCategoryId(categoryId: Long?) {
        context.userPreferencesDataStore.edit { preferences ->
            if (categoryId != null) {
                preferences[PreferencesKeys.REVIEW_CATEGORY_ID] = categoryId
            } else {
                preferences.remove(PreferencesKeys.REVIEW_CATEGORY_ID)
            }
        }
    }

    /** Statistics owns its category scope and must never mutate Review. */
    val statisticsCategoryId: Flow<Long?> = context.userPreferencesDataStore.data
        .map { preferences -> preferences[PreferencesKeys.STATISTICS_CATEGORY_ID] }

    suspend fun setStatisticsCategoryId(categoryId: Long?) {
        context.userPreferencesDataStore.edit { preferences ->
            if (categoryId == null) {
                preferences.remove(PreferencesKeys.STATISTICS_CATEGORY_ID)
            } else {
                preferences[PreferencesKeys.STATISTICS_CATEGORY_ID] = categoryId
            }
        }
    }

    val statisticsTrendPeriod: Flow<PeriodFilter> = context.userPreferencesDataStore.data
        .map { preferences ->
            when (preferences[PreferencesKeys.STATISTICS_TREND_PERIOD]) {
                "30d" -> PeriodFilter.THIRTY_DAYS
                else -> PeriodFilter.SEVEN_DAYS
            }
        }

    suspend fun setStatisticsTrendPeriod(period: PeriodFilter) {
        context.userPreferencesDataStore.edit { preferences ->
            preferences[PreferencesKeys.STATISTICS_TREND_PERIOD] = when (period) {
                PeriodFilter.THIRTY_DAYS -> "30d"
                PeriodFilter.SEVEN_DAYS -> "7d"
            }
        }
    }

    suspend fun getReviewRadioModeEnabled(): Boolean? =
        context.userPreferencesDataStore.data.first()[PreferencesKeys.REVIEW_RADIO_MODE_ENABLED]

    suspend fun setReviewRadioModeEnabled(enabled: Boolean) {
        context.userPreferencesDataStore.edit { preferences ->
            preferences[PreferencesKeys.REVIEW_RADIO_MODE_ENABLED] = enabled
        }
    }

    suspend fun getReviewRadioScope(): RadioScope? =
        when (context.userPreferencesDataStore.data.first()[PreferencesKeys.REVIEW_RADIO_SCOPE]) {
            RadioScope.COMPLETED_ONLY.name -> RadioScope.COMPLETED_ONLY
            RadioScope.ALL.name -> RadioScope.ALL
            else -> null
        }

    suspend fun setReviewRadioScope(scope: RadioScope) {
        context.userPreferencesDataStore.edit { preferences ->
            preferences[PreferencesKeys.REVIEW_RADIO_SCOPE] = scope.name
        }
    }

    /**
     * Radio persists only the IDs heard in the current round.  Language,
     * category, and play scope are part of the key so every listening scope
     * advances independently; null is the explicit "all categories" scope.
     */
    suspend fun getRadioHeardEntryIds(languageCode: String, categoryId: Long?): Set<Long> =
        getRadioHeardEntryIds(languageCode, categoryId, RadioScope.ALL)

    suspend fun getRadioHeardEntryIds(
        languageCode: String,
        categoryId: Long?,
        scope: RadioScope
    ): Set<Long> {
        val stored = context.userPreferencesDataStore.data.first()[radioHeardKey(languageCode, categoryId, scope)]
        return stored.orEmpty().mapNotNullTo(mutableSetOf(), String::toLongOrNull)
    }

    suspend fun setRadioHeardEntryIds(
        languageCode: String,
        categoryId: Long?,
        entryIds: Set<Long>
    ) = setRadioHeardEntryIds(languageCode, categoryId, entryIds, RadioScope.ALL)

    suspend fun setRadioHeardEntryIds(
        languageCode: String,
        categoryId: Long?,
        entryIds: Set<Long>,
        scope: RadioScope
    ) {
        val key = radioHeardKey(languageCode, categoryId, scope)
        context.userPreferencesDataStore.edit { preferences ->
            if (entryIds.isEmpty()) {
                preferences.remove(key)
            } else {
                preferences[key] = entryIds.mapTo(mutableSetOf(), Long::toString)
            }
        }
    }

    suspend fun markRadioEntryHeard(languageCode: String, categoryId: Long?, entryId: Long) =
        markRadioEntryHeard(languageCode, categoryId, entryId, RadioScope.ALL)

    suspend fun markRadioEntryHeard(
        languageCode: String,
        categoryId: Long?,
        entryId: Long,
        scope: RadioScope
    ) {
        val key = radioHeardKey(languageCode, categoryId, scope)
        context.userPreferencesDataStore.edit { preferences ->
            preferences[key] = preferences[key].orEmpty() + entryId.toString()
        }
    }

    private fun radioHeardKey(
        languageCode: String,
        categoryId: Long?,
        scope: RadioScope = RadioScope.ALL
    ) = stringSetPreferencesKey(
        buildString {
            append(RADIO_HEARD_PREFIX)
            append(languageCode.length)
            append('_')
            append(languageCode)
            append('_')
            append(categoryId?.let { "category_$it" } ?: "all")
            if (scope == RadioScope.COMPLETED_ONLY) {
                append("_completed")
            }
        }
    )

    /**
     * Full restore post-commit cleanup. This is deliberately one DataStore edit and leaves
     * native language, API settings and every unrelated preference untouched.
     */
    suspend fun resetDataFiltersAfterRestore() {
        context.userPreferencesDataStore.edit { preferences ->
            preferences[PreferencesKeys.SELECTED_CATEGORY_ID] = "1"
            preferences.remove(PreferencesKeys.REVIEW_CATEGORY_ID)
            preferences.remove(PreferencesKeys.STATISTICS_CATEGORY_ID)
            preferences.remove(PreferencesKeys.STATISTICS_TREND_PERIOD)
        }
    }
    
    // ========== Phase 141: Legacy TTS Cleanup ==========
    
    /**
     * Phase 141.1: Check if Phase 141 cleanup has been performed.
     * Used to ensure one-time cleanup on first launch after upgrade.
     */
    val isPhase141Cleaned: Flow<Boolean> = context.userPreferencesDataStore.data.map { prefs ->
        prefs[PreferencesKeys.PHASE_141_CLEANED] ?: false
    }
    
    /**
     * Phase 141.1: Mark Phase 141 cleanup as completed.
     * Should be called after successful cleanup.
     */
    suspend fun setPhase141Cleaned() {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[PreferencesKeys.PHASE_141_CLEANED] = true
            android.util.Log.d("UserPreferences", "✅ Phase 141: 标记清理完成")
        }
    }

    /** Groq STT enabled status (defaults to system speech recognition). */
    val groqEnabled: Flow<Boolean> = context.userPreferencesDataStore.data.map { prefs ->
        prefs[PreferencesKeys.GROQ_ENABLED] ?: false
    }

    /**
     * Phase 142 Task 3: Set Groq STT enabled status
     */
    suspend fun setGroqEnabled(enabled: Boolean) {
        context.userPreferencesDataStore.edit { prefs ->
            prefs[PreferencesKeys.GROQ_ENABLED] = enabled
            android.util.Log.d("UserPreferences", "✅ Phase 142: STT增强 → ${if (enabled) "Groq按压录音" else "系统语音识别"}")
        }
    }
    
    /**
     * Clean up legacy TTS preferences from Phase 139.
     * Should be called once on app startup after Phase 141 migration.
     */
    suspend fun cleanupLegacyTtsData() {
        context.userPreferencesDataStore.edit { prefs ->
            prefs.remove(stringPreferencesKey("selected_tts_engine"))
            prefs.remove(longPreferencesKey("tts_monthly_usage"))
            prefs.remove(stringPreferencesKey("last_reset_month"))
            android.util.Log.d("UserPreferences", "✅ Phase 141: 清理旧TTS配置")
        }
    }
}
