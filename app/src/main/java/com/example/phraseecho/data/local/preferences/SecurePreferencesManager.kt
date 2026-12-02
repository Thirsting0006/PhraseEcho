package com.example.phraseecho.data.local.preferences

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Secure Preferences Manager backed by EncryptedSharedPreferences.
 *
 * Stores sensitive user credentials (API keys) using AES256-GCM encryption with
 * keys held in Android Keystore. Enforces a fail-closed policy: if encrypted
 * storage is unavailable, writes are refused and never fall back to plaintext.
 */
@Singleton
class SecurePreferencesManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    // Nullable lazy handle to enforce fail-closed behavior if keystore initialization fails.
    private val _encryptedPrefs: SharedPreferences? by lazy {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            EncryptedSharedPreferences.create(
                context,
                PREFS_FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create EncryptedSharedPreferences, security compromised", e)
            null  // Fail closed: never fall back to plaintext storage
        }
    }

    private val isEncryptionAvailable: Boolean
        get() = _encryptedPrefs != null

    private val sharedPreferences: SharedPreferences
        get() = _encryptedPrefs
            ?: throw SecurityException("Encrypted storage unavailable. API keys cannot be saved securely.")

    /**
     * Saves the AI API key synchronously.
     * @return true if the encrypted commit succeeded, false otherwise.
     */
    fun saveApiKey(key: String): Boolean {
        val prefs = _encryptedPrefs ?: return false
        return runCatching {
            prefs.edit().putString(KEY_API_KEY, key).commit()
        }.onFailure { error ->
            Log.e(TAG, "Failed to save API Key securely", error)
        }.getOrDefault(false)
    }

    /**
     * Reads the AI API key.
     * @throws SecurityException if encrypted storage is unavailable.
     */
    @Throws(SecurityException::class)
    fun getApiKey(): String {
        check(isEncryptionAvailable) {
            "Cannot read API Key: encrypted storage is unavailable"
        }
        return sharedPreferences.getString(KEY_API_KEY, "") ?: ""
    }

    /** Clears the stored AI API key. */
    fun clearApiKey() {
        if (!isEncryptionAvailable) {
            Log.w(TAG, "Encryption unavailable, nothing to clear")
            return
        }
        sharedPreferences.edit().remove(KEY_API_KEY).apply()
        Log.d(TAG, "API Key cleared from encrypted storage")
    }

    /**
     * Saves the Groq API key.
     * @throws SecurityException if encrypted storage is unavailable.
     */
    @Throws(SecurityException::class)
    fun saveGroqApiKey(key: String) {
        check(isEncryptionAvailable) {
            "Cannot save Groq API Key: encrypted storage is unavailable"
        }
        sharedPreferences.edit().putString(KEY_GROQ_API_KEY, key).apply()
        Log.d(TAG, "Groq API Key saved to encrypted storage")
    }

    /**
     * Reads the Groq API key.
     * @throws SecurityException if encrypted storage is unavailable.
     */
    @Throws(SecurityException::class)
    fun getGroqApiKey(): String {
        check(isEncryptionAvailable) {
            "Cannot read Groq API Key: encrypted storage is unavailable"
        }
        return sharedPreferences.getString(KEY_GROQ_API_KEY, "") ?: ""
    }

    /** Clears the stored Groq API key. */
    fun clearGroqApiKey() {
        if (!isEncryptionAvailable) {
            Log.w(TAG, "Encryption unavailable, nothing to clear")
            return
        }
        sharedPreferences.edit().remove(KEY_GROQ_API_KEY).apply()
        Log.d(TAG, "Groq API Key cleared from encrypted storage")
    }

    /** Returns whether encrypted storage is available for UI degradation notices. */
    fun isSecureStorageAvailable(): Boolean = isEncryptionAvailable



    companion object {
        private const val TAG = "SecurePreferencesManager"
        private const val PREFS_FILE_NAME = "phrase_echo_secure_prefs"
        private const val KEY_API_KEY = "ai_api_key"
        private const val KEY_GROQ_API_KEY = "groq_api_key"
    }
}
