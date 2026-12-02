package com.example.phraseecho.domain

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class UiStringsLocaleTest {
    @Test
    fun `supported system locales select the matching existing UI copy`() {
        assertEquals("设置", UiStrings.forLocale(Locale.SIMPLIFIED_CHINESE).settingsTitle)
        assertEquals("设置", UiStrings.forLocale(Locale.forLanguageTag("zh-Hans")).settingsTitle)
        assertEquals("Settings", UiStrings.forLocale(Locale.US).settingsTitle)
        assertEquals("Ajustes", UiStrings.forLocale(Locale("es", "ES")).settingsTitle)
        assertEquals("Paramètres", UiStrings.forLocale(Locale.FRANCE).settingsTitle)
        assertEquals("Einstellungen", UiStrings.forLocale(Locale.GERMANY).settingsTitle)
        assertEquals("設定", UiStrings.forLocale(Locale.JAPAN).settingsTitle)
        assertEquals("설정", UiStrings.forLocale(Locale.KOREA).settingsTitle)
    }

    @Test
    fun `unsupported system locales fall back to English UI copy`() {
        assertEquals("Settings", UiStrings.forLocale(Locale.ITALY).settingsTitle)
        assertEquals("Settings", UiStrings.forLocale(Locale.TRADITIONAL_CHINESE).settingsTitle)
        assertEquals(Locale.ENGLISH, UiStrings.uiLocaleOrEnglish(Locale.ITALY))
        assertNotEquals("设置", UiStrings.forLocale(Locale.ITALY).settingsTitle)
    }

    @Test
    fun `translation target UI copy is available in every supported UI locale`() {
        val strings = listOf(
            UiStrings.forLocale(Locale.SIMPLIFIED_CHINESE), UiStrings.forLocale(Locale.US),
            UiStrings.forLocale(Locale("es")), UiStrings.forLocale(Locale.FRENCH),
            UiStrings.forLocale(Locale.GERMAN), UiStrings.forLocale(Locale.JAPANESE),
            UiStrings.forLocale(Locale.KOREAN)
        )
        strings.forEach {
            assertNotEquals("", it.settingsTranslationTargetTitle)
            assertNotEquals("", it.settingsTranslationFollowSystem)
            assertNotEquals("", it.settingsTranslationUnsupported)
        }
    }

    @Test
    fun `german review and time labels use natural german copy`() {
        val strings = UiStrings.forLocale(Locale.GERMAN)

        assertEquals("Vergessen", strings.reviewForgot)
        assertEquals("In %d Stunden", strings.timeInHours)
    }

    @Test
    fun `android UI does not hardcode English accessibility descriptions`() {
        val componentDirectory = File("src/main/java/com/example/phraseecho/ui")
        val hardcodedLabels = listOf(
            "Search", "Filter", "Settings", "Close search", "Close filter",
            "Cancel Selection", "Reset filters", "Selected", "Edit"
        )

        componentDirectory.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val source = file.readText()
                hardcodedLabels.forEach { label ->
                    assertFalse(
                        "Hardcoded accessibility label '$label' remains in ${file.name}",
                        source.contains("contentDescription = \"$label\"")
                    )
                }
            }
    }
}
