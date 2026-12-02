package com.example.phraseecho.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class UiStringsTest {
    @Test
    fun chineseInputPlaceholderUsesShortRecordingHint() {
        assertEquals(
            "点击输入",
            UiStrings.forLocale(Locale.SIMPLIFIED_CHINESE).inputPlaceholder
        )
    }

    @Test
    fun speechStringsNameSystemSpeechWithoutOfflineFallback() {
        listOf(Locale.SIMPLIFIED_CHINESE, Locale.US, Locale("es"), Locale.FRENCH, Locale.GERMAN, Locale.JAPANESE, Locale.KOREAN)
            .forEach { locale ->
            val strings = UiStrings.forLocale(locale)
            assertEquals(false, strings.systemSpeechClick.contains("offline", ignoreCase = true))
            assertEquals(false, strings.systemSpeechClick.contains("离线"))
            assertEquals(false, strings.systemSpeechClick.contains("オフライン"))
        }
    }

    @Test
    fun learningLanguageSettingsLabelIsAvailableForEverySupportedLocale() {
        listOf(Locale.SIMPLIFIED_CHINESE, Locale.US, Locale("es"), Locale.FRENCH, Locale.GERMAN, Locale.JAPANESE, Locale.KOREAN)
            .forEach { locale ->
            val strings = UiStrings.forLocale(locale)
            assertEquals(false, strings.settingsLearningLangTitle.isBlank())
        }
    }

    @Test
    fun chineseSpeechModeHintsDescribeTheExactMicrophoneGesture() {
        val strings = UiStrings.forLocale(Locale.SIMPLIFIED_CHINESE)

        assertEquals("按住麦克风录入，松开结束", strings.settingsSttGroqHint)
        assertEquals("系统录音，点击录入", strings.settingsSttSystemHint)
    }

    @Test
    fun groqKeySaveSuccessMessageIsAvailableForEverySupportedLocale() {
        listOf(Locale.SIMPLIFIED_CHINESE, Locale.US, Locale("es"), Locale.FRENCH, Locale.GERMAN, Locale.JAPANESE, Locale.KOREAN)
            .forEach { locale ->
            val message = UiStrings.forLocale(locale).settingsGroqKeySaved
            assertEquals(false, message.isBlank())
        }
        assertEquals(
            "保存成功",
            UiStrings.forLocale(Locale.SIMPLIFIED_CHINESE).settingsGroqKeySaved
        )
    }
}
