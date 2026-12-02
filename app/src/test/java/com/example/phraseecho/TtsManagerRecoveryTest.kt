package com.example.phraseecho

import android.content.Context
import android.speech.tts.TextToSpeech
import com.example.phraseecho.domain.SupportedLanguage
import com.example.phraseecho.domain.manager.LanguageManager
import com.example.phraseecho.domain.manager.TtsManager
import com.example.phraseecho.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.mockito.Mockito.mockConstruction
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.concurrent.atomic.AtomicBoolean
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class TtsManagerRecoveryTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `speak reconnects once when the existing TTS binding is lost`() = runTest {
        val context: Context = mock()
        val languageManager: LanguageManager = mock()
        whenever(languageManager.currentLanguage)
            .thenReturn(MutableStateFlow(SupportedLanguage.SPANISH))

        val staleTts: TextToSpeech = mock()
        whenever(staleTts.setLanguage(any())).thenReturn(TextToSpeech.LANG_NOT_SUPPORTED)

        val manager = TtsManager(context, languageManager)
        setPrivateField(manager, "systemTts", staleTts)
        setPrivateField(manager, "isInitialized", AtomicBoolean(true))

        mockConstruction(TextToSpeech::class.java) { freshTts, _ ->
            whenever(freshTts.setLanguage(any())).thenReturn(TextToSpeech.LANG_AVAILABLE)
            whenever(
                freshTts.speak(
                    any<CharSequence>(),
                    eq(TextToSpeech.QUEUE_FLUSH),
                    isNull(),
                    any<String>()
                )
            ).thenReturn(TextToSpeech.SUCCESS)
            setPrivateField(manager, "isInitialized", AtomicBoolean(true))
        }.use { construction ->
            val result = manager.speak("Hola")

            assertTrue("result=${result.exceptionOrNull()}", result.isSuccess)
            verify(staleTts).setLanguage(Locale.forLanguageTag("es-ES"))
            verify(staleTts).setLanguage(Locale.forLanguageTag("es"))
            verify(staleTts).shutdown()
            verify(construction.constructed().single()).speak(
                any<CharSequence>(),
                eq(TextToSpeech.QUEUE_FLUSH),
                isNull(),
                any<String>()
            )
        }
    }

    private fun setPrivateField(target: Any, name: String, value: Any) {
        target.javaClass.getDeclaredField(name).apply {
            isAccessible = true
            set(target, value)
        }
    }
}
