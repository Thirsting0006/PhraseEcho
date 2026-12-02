package com.example.phraseecho

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.example.phraseecho.data.repository.UserPreferencesRepository
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.ui.navigation.NavGraph
import com.example.phraseecho.ui.theme.PhraseEchoTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    
    companion object {
        private const val TAG = "MainActivity"
    }
    
    @Inject
    lateinit var ttsManager: TtsManager
    
    @Inject
    lateinit var userPreferencesRepository: UserPreferencesRepository  // Phase 139 Task 4
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Phase 129: Initialize global TTS on app startup
        ttsManager.initialize()
        
        // Phase 141.2: One-time cleanup with delay (only on first launch after upgrade)
        lifecycleScope.launch {
            val alreadyCleaned = userPreferencesRepository.isPhase141Cleaned.first()
            
            if (!alreadyCleaned) {
                // Phase 141.2: Delay 5 seconds to ensure user has entered the app
                delay(5000)
                
                Log.d(TAG, "🧹 Phase 141: 开始一次性清理...")
                
                try {
                    // Clean up TTS cache files (IO thread)
                    withContext(Dispatchers.IO) {
                        val ttsCache = File(filesDir, "tts_cache")
                        if (ttsCache.exists()) {
                            val sizeMB = ttsCache.walkTopDown().sumOf { it.length() } / 1024 / 1024
                            ttsCache.deleteRecursively()
                            Log.d(TAG, "✅ Phase 141: 清理TTS缓存 ${sizeMB}MB")
                        }
                        
                        cacheDir.listFiles()?.filter { 
                            it.name.startsWith("tts_") || 
                            it.name.contains("google_tts") ||
                            it.name.startsWith("preview_")
                        }?.forEach { 
                            it.delete()
                            Log.d(TAG, "✅ Phase 141: 删除 ${it.name}")
                        }
                    }
                    
                    // Clean up DataStore preferences (Main thread)
                    userPreferencesRepository.cleanupLegacyTtsData()
                    
                    // Mark as cleaned
                    userPreferencesRepository.setPhase141Cleaned()
                    
                    Log.d(TAG, "✅ Phase 141: 一次性清理完成")
                } catch (e: Exception) {
                    Log.e(TAG, "❌ Phase 141: 清理失败", e)
                    // Still mark as cleaned to avoid retry on every launch
                    userPreferencesRepository.setPhase141Cleaned()
                }
            } else {
                Log.d(TAG, "⏭️ Phase 141: 已清理，跳过")
            }
        }
        
        setContent {
            PhraseEchoTheme {
                NavGraph()
            }
        }
    }
    
    override fun onDestroy() {
        // Phase 129: Shutdown TTS on app destroy
        if (!isChangingConfigurations) ttsManager.shutdown()
        super.onDestroy()
    }
}
