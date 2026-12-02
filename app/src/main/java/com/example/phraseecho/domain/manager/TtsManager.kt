package com.example.phraseecho.domain.manager

import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 141: Simplified TTS Manager (System TTS Only)
 * Phase 141.2: Added thread-safe initialization and exception handling
 * 
 * Responsibilities:
 * - Single system TTS instance across the app
 * - Simple speak/stop interface
 * - Exact and same-language-base locale selection
 * - Thread-safe initialization with timeout
 * - Lifecycle management (init/shutdown)
 * - Exception handling for edge cases
 * 
 * Design Constraints:
 * - Uses @ApplicationContext to prevent memory leaks
 * - No caching (system TTS is instant)
 * - No external API dependencies
 * - No file operations
 * 
 * Removed from Phase 139:
 * - Google Cloud TTS integration
 * - Audio file caching system
 * - Multi-engine support
 * - MediaPlayer for cached audio
 * - Network connectivity checks
 * - Usage tracking
 */
@Singleton
class TtsManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val languageManager: LanguageManager  // Phase 144: Inject for simplified API
) {
    
    companion object {
        private const val TAG = "TtsManager"
        private const val INIT_TIMEOUT_MS = 3000L // 3 seconds max wait
        private const val INIT_CHECK_INTERVAL_MS = 100L
    }
    
    private var systemTts: TextToSpeech? = null
    private val isInitialized = AtomicBoolean(false)
    private val isShutdown = AtomicBoolean(false)
    /** Start/completion callbacks are used by foreground Radio playback only. */
    private val startCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private val completionCallbacks = ConcurrentHashMap<String, (Result<Unit>) -> Unit>()
    private val audioManager: AudioManager? by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    
    /**
     * Initialize TTS engine
     */
    /**
     * Phase 141.3: Allow re-initialization after shutdown
     * 
     * Critical fix: Reset isShutdown flag to enable TTS recovery after Activity recreation.
     * Without this, language switching causes permanent TTS failure due to singleton state retention.
     */
    fun initialize() {
        isShutdown.set(false)
        if (systemTts != null) return

        Log.d(TAG, "🔄 Initializing TTS engine...")
        createTtsEngine()
    }
    
    /**
     * Speak text using the current learning language.
     * 
     * Phase 141: Simplified signature - no entryId, no languageCode
     * Phase 141.2: Added initialization wait and exception handling
     * 
     * @param text Text to speak
     */
    suspend fun speak(text: String): Result<Unit> = speakInternal(text, null, null)

    /**
     * Speak and notify when the system TTS utterance has actually finished.
     * The callback is intentionally optional and does not change the existing
     * fire-and-forget API used by review and library screens.
     */
    suspend fun speak(text: String, onComplete: (Result<Unit>) -> Unit): Result<Unit> =
        speakInternal(text, null, onComplete)

    /** Notify Radio when audio actually starts as well as when it finishes. */
    suspend fun speak(
        text: String,
        onStart: () -> Unit,
        onComplete: (Result<Unit>) -> Unit
    ): Result<Unit> = speakInternal(text, onStart, onComplete)

    private suspend fun speakInternal(
        text: String,
        onStart: (() -> Unit)?,
        onComplete: ((Result<Unit>) -> Unit)?
    ): Result<Unit> = withContext(Dispatchers.Main) {
        if (text.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("播放文本为空"))
        }

        val language = languageManager.currentLanguage.value
            ?: return@withContext Result.failure<Unit>(
                IllegalStateException("未选择有效的学习语言")
            )

        // Phase 141.2: Wait for initialization (max 3 seconds)
        if (!awaitInitialization()) {
            if (isShutdown.get()) {
                return@withContext Result.failure<Unit>(IllegalStateException("TTS 已关闭，无法播放"))
            }
            return@withContext Result.failure<Unit>(IllegalStateException("TTS 初始化超时，无法播放"))
        }
        
        if (isShutdown.get()) {
            return@withContext Result.failure<Unit>(IllegalStateException("TTS 已关闭，无法播放"))
        }
        
        try {
            var tts = systemTts
            if (tts == null) {
                return@withContext Result.failure<Unit>(IllegalStateException("TTS 引擎不可用，无法播放"))
            }
            
            logAudioState()

            var actualLocale = selectLocale(tts, language.code)
            if (actualLocale == null) {
                Log.w(TAG, "⚠️ TTS语言设置失败，重建引擎后重试 [language=${language.code}]")
                recreateTtsEngine("locale_selection_failed")
                if (!awaitInitialization()) {
                    if (isShutdown.get()) {
                        return@withContext Result.failure<Unit>(IllegalStateException("TTS 已关闭，无法播放"))
                    }
                    return@withContext Result.failure<Unit>(
                        IllegalStateException("TTS 引擎重连失败，请重试")
                    )
                }

                tts = systemTts
                    ?: return@withContext Result.failure<Unit>(
                        IllegalStateException("TTS 引擎重连失败，请重试")
                    )
                actualLocale = selectLocale(tts, language.code)
            }

            val selectedLocale = actualLocale
                ?: return@withContext Result.failure<Unit>(
                    IllegalStateException("TTS 不支持学习语言 ${language.code}")
                )
            
            // Stop any current playback to prevent overlap
            stop()
            
            // Play
            val utteranceId = "tts_${System.currentTimeMillis()}"
            onStart?.let { startCallbacks[utteranceId] = it }
            onComplete?.let { completionCallbacks[utteranceId] = it }
            val speakResult = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (speakResult == TextToSpeech.ERROR) {
                startCallbacks.remove(utteranceId)
                completionCallbacks.remove(utteranceId)
                Log.e(TAG, "❌ speak() 返回 ERROR，尝试重建引擎后重试一次")
                recreateTtsEngine("speak_return_error")
                if (!awaitInitialization()) {
                    if (isShutdown.get()) {
                        return@withContext Result.failure<Unit>(IllegalStateException("TTS 已关闭，无法播放"))
                    }
                    return@withContext Result.failure<Unit>(
                        IllegalStateException("TTS 引擎重建失败，无法播放")
                    )
                }
                val retryTts = systemTts
                if (retryTts == null || isShutdown.get()) {
                    return@withContext Result.failure<Unit>(IllegalStateException("TTS 引擎重建失败，无法播放"))
                }

                val retryLocale = selectLocale(retryTts, language.code)
                    ?: return@withContext Result.failure<Unit>(
                        IllegalStateException("TTS 不支持学习语言 ${language.code}")
                    )
                val retryUtteranceId = "${utteranceId}_retry"
                onStart?.let { startCallbacks[retryUtteranceId] = it }
                onComplete?.let { completionCallbacks[retryUtteranceId] = it }
                val retryResult = retryTts.speak(
                    text,
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    retryUtteranceId
                )
                if (retryResult == TextToSpeech.ERROR) {
                    startCallbacks.remove(retryUtteranceId)
                    completionCallbacks.remove(retryUtteranceId)
                    return@withContext Result.failure<Unit>(IllegalStateException("TTS 播放失败，请重试"))
                }
                Log.d(TAG, "✅ 重试播放成功 [locale=$retryLocale]")
                return@withContext Result.success(Unit)
            }
            
            Log.d(
                TAG,
                "🔊 播放：${text.take(30)}${if (text.length > 30) "..." else ""} " +
                    "[requestLocale=${language.code}, actualLocale=$selectedLocale, result=$speakResult]"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            Log.e(TAG, "❌ TTS播放失败（可能已shutdown）", e)
            Result.failure(e)
        } catch (e: Exception) {
            Log.e(TAG, "❌ TTS播放异常", e)
            Result.failure(IllegalStateException("TTS 播放异常：${e.message ?: "未知错误"}", e))
        }
    }

    private fun selectLocale(tts: TextToSpeech, languageCode: String): Locale? {
        val exactLocale = Locale.forLanguageTag(languageCode)
        if (tts.setLanguage(exactLocale) >= TextToSpeech.LANG_AVAILABLE) {
            return exactLocale
        }

        val baseLocale = Locale.forLanguageTag(languageCode.substringBefore('-'))
        return if (tts.setLanguage(baseLocale) >= TextToSpeech.LANG_AVAILABLE) {
            baseLocale
        } else {
            null
        }
    }

    private suspend fun awaitInitialization(): Boolean {
        var attempts = 0
        val maxAttempts = (INIT_TIMEOUT_MS / INIT_CHECK_INTERVAL_MS).toInt()
        while (!isInitialized.get() && attempts < maxAttempts) {
            if (isShutdown.get()) return false
            delay(INIT_CHECK_INTERVAL_MS)
            attempts++
        }
        return isInitialized.get() && !isShutdown.get()
    }
    
    /**
     * Stop current speech
     * 
     * Phase 141.2: Added exception handling
     */
    fun stop() {
        try {
            systemTts?.stop()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "⚠️ TTS stop失败（可能已shutdown）")
        } finally {
            failCompletionCallbacks("TTS 播放已停止")
        }
    }
    
    /**
     * Shutdown TTS engine and release resources
     * 
     * Should only be called when app is being destroyed (MainActivity.onDestroy)
     * Phase 141.2: Added shutdown state tracking
     */
    fun shutdown() {
        isShutdown.set(true)
        try {
            systemTts?.shutdown()
            Log.d(TAG, "✅ TtsManager 已关闭")
        } catch (e: Exception) {
            Log.e(TAG, "❌ TtsManager shutdown异常", e)
        } finally {
            systemTts = null
            isInitialized.set(false)
            failCompletionCallbacks("TTS 已关闭，无法播放")
        }
    }

    /** Complete Radio waiters when a stop/recreate clears their callback. */
    private fun failCompletionCallbacks(message: String) {
        startCallbacks.clear()
        val callbacks = completionCallbacks.values.toList()
        completionCallbacks.clear()
        callbacks.forEach { callback ->
            callback(Result.failure(IllegalStateException(message)))
        }
    }
    
    private fun createTtsEngine() {
        isInitialized.set(false)
        systemTts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val tts = systemTts
                if (tts == null) {
                    Log.e(TAG, "❌ 初始化成功但实例为空")
                    return@TextToSpeech
                }
                configureEngine(tts)
                isInitialized.set(true)
                Log.d(TAG, "✅ 系统TTS初始化成功，引擎=${tts.defaultEngine}")
            } else {
                Log.e(TAG, "❌ 系统TTS初始化失败：$status")
                isInitialized.set(false)
            }
        }
    }
    
    private fun recreateTtsEngine(reason: String) {
        Log.w(TAG, "🔄 重建TTS引擎，原因=$reason")
        try {
            systemTts?.stop()
            systemTts?.shutdown()
        } catch (e: Exception) {
            Log.w(TAG, "⚠️ 重建前关闭旧引擎异常", e)
        } finally {
            systemTts = null
            isInitialized.set(false)
        }
        createTtsEngine()
    }
    
    private fun configureEngine(tts: TextToSpeech) {
        try {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            tts.setAudioAttributes(attributes)
        } catch (e: Exception) {
            Log.w(TAG, "⚠️ 设置音频属性失败，使用系统默认", e)
        }
        
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                Log.d(TAG, "▶️ onStart: $utteranceId")
                utteranceId?.let { startCallbacks.remove(it)?.invoke() }
            }
            
            override fun onDone(utteranceId: String?) {
                Log.d(TAG, "✅ onDone: $utteranceId")
                utteranceId?.let {
                    startCallbacks.remove(it)
                    completionCallbacks.remove(it)?.invoke(Result.success(Unit))
                }
            }
            
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                Log.e(TAG, "❌ onError: $utteranceId")
                utteranceId?.let {
                    startCallbacks.remove(it)
                    completionCallbacks.remove(it)?.invoke(
                        Result.failure(IllegalStateException("TTS 播放失败，请重试"))
                    )
                }
            }
            
            override fun onError(utteranceId: String?, errorCode: Int) {
                Log.e(TAG, "❌ onError: $utteranceId, code=$errorCode")
                utteranceId?.let {
                    startCallbacks.remove(it)
                    completionCallbacks.remove(it)?.invoke(
                        Result.failure(IllegalStateException("TTS 播放失败，请重试"))
                    )
                }
            }
        })
    }
    
    @Suppress("DEPRECATION")
    private fun logAudioState() {
        val am = audioManager ?: run {
            Log.w(TAG, "⚠️ AudioManager不可用")
            return
        }
        
        val mediaVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val mediaMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val mediaMuted = am.isStreamMute(AudioManager.STREAM_MUSIC)
        val mode = when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            AudioManager.RINGER_MODE_NORMAL -> "normal"
            else -> "unknown"
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val interrupted = am.isMusicActive
            Log.d(
                TAG,
                "🔉 音频状态: volume=$mediaVolume/$mediaMax, muted=$mediaMuted, " +
                    "ringer=$mode, musicActive=$interrupted"
            )
        } else {
            Log.d(
                TAG,
                "🔉 音频状态: volume=$mediaVolume/$mediaMax, muted=$mediaMuted, ringer=$mode"
            )
        }
    }
}
