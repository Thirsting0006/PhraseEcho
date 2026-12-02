package com.example.phraseecho.domain

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatisticsStringsLocaleTest {
    private val locales = listOf("zh", "en", "es", "fr", "de", "ja", "ko")

    @Test
    fun `supported statistics locales have translated section labels`() {
        val values = locales.map { StatisticsStrings.forLocale(Locale(it)) }
        values.forEach { strings ->
            assertTrue(strings.addedCompleted.isNotBlank())
            assertTrue(strings.added7.isNotBlank())
            assertTrue(strings.completed7.isNotBlank())
            assertTrue(strings.noTrainableContent.isNotBlank())
        }
        assertNotEquals(values[1].addedCompleted, values[0].addedCompleted)
        assertNotEquals(values[1].addedCompleted, values[2].addedCompleted)
        assertNotEquals(values[1].addedCompleted, values[3].addedCompleted)
        assertNotEquals(values[1].addedCompleted, values[4].addedCompleted)
        assertNotEquals(values[1].addedCompleted, values[5].addedCompleted)
        assertNotEquals(values[1].addedCompleted, values[6].addedCompleted)
    }

    @Test
    fun `all supported locales have non-blank metric and toggle strings`() {
        locales.forEach { lang ->
            val strings = StatisticsStrings.forLocale(Locale(lang))
            assertTrue("todayTitle in $lang must not be blank", strings.todayTitle.isNotBlank())
            assertTrue("trendTitle in $lang must not be blank", strings.trendTitle.isNotBlank())
            assertTrue("flowTitle in $lang must not be blank", strings.flowTitle.isNotBlank())
            assertTrue("practicedCountLabel in $lang must not be blank", strings.practicedCountLabel.isNotBlank())
            assertTrue("dueCountLabel in $lang must not be blank", strings.dueCountLabel.isNotBlank())
            assertTrue("addedCountLabel in $lang must not be blank", strings.addedCountLabel.isNotBlank())
            assertTrue("recentNearlyCompleteLabel in $lang must not be blank", strings.recentNearlyCompleteLabel.isNotBlank())
            assertTrue("recentCompletedLabel in $lang must not be blank", strings.recentCompletedLabel.isNotBlank())
            assertTrue("flowWindowLabel in $lang must not be blank", strings.flowWindowLabel.isNotBlank())
            assertTrue("period7d in $lang must not be blank", strings.period7d.isNotBlank())
            assertTrue("period30d in $lang must not be blank", strings.period30d.isNotBlank())

            // Test String.format with numbers
            val formattedToday = strings.continuousToday.format(12)
            assertTrue(formattedToday.contains("12"))
            val formattedTrend = strings.continuousCovered.format(38)
            assertTrue(formattedTrend.contains("38"))

            // Verify continuous listening does not include period constraints like "in 7 days"
            assertFalse(strings.continuousCovered.contains("in 7 days", ignoreCase = true))
            assertFalse(strings.continuousCovered.contains("7天"))
        }
    }

    @Test
    fun `flowWindowLabel is verified across languages`() {
        assertEquals("7日滚动", StatisticsStrings.forLocale(Locale("zh")).flowWindowLabel)
        assertEquals("7-day rolling", StatisticsStrings.forLocale(Locale("en")).flowWindowLabel)
        assertEquals("Ventana móvil · 7 d", StatisticsStrings.forLocale(Locale("es")).flowWindowLabel)
        assertEquals("Glissant · 7 j.", StatisticsStrings.forLocale(Locale("fr")).flowWindowLabel)
        assertEquals("Rollend · 7 T.", StatisticsStrings.forLocale(Locale("de")).flowWindowLabel)
        assertEquals("7日間ローリング", StatisticsStrings.forLocale(Locale("ja")).flowWindowLabel)
        assertEquals("7일 롤링", StatisticsStrings.forLocale(Locale("ko")).flowWindowLabel)
    }

    @Test
    fun `flowTitle uses added and completed semantic across languages`() {
        assertEquals("新增与完成", StatisticsStrings.forLocale(Locale("zh")).flowTitle)
        assertEquals("Added & Completed", StatisticsStrings.forLocale(Locale("en")).flowTitle)
        assertEquals("Añadidas y completadas", StatisticsStrings.forLocale(Locale("es")).flowTitle)
        assertEquals("Ajouts et complétions", StatisticsStrings.forLocale(Locale("fr")).flowTitle)
        assertEquals("Neu & Abgeschlossen", StatisticsStrings.forLocale(Locale("de")).flowTitle)
        assertEquals("追加と完了", StatisticsStrings.forLocale(Locale("ja")).flowTitle)
        assertEquals("추가 및 완료", StatisticsStrings.forLocale(Locale("ko")).flowTitle)
    }

    @Test
    fun `trend toggle period labels are concise across languages`() {
        val zh = StatisticsStrings.forLocale(Locale("zh"))
        assertEquals("7天", zh.period7d)
        assertEquals("30天", zh.period30d)

        val en = StatisticsStrings.forLocale(Locale("en"))
        assertEquals("7D", en.period7d)
        assertEquals("30D", en.period30d)

        val es = StatisticsStrings.forLocale(Locale("es"))
        assertEquals("7D", es.period7d)
        assertEquals("30D", es.period30d)

        val de = StatisticsStrings.forLocale(Locale("de"))
        assertEquals("7 T", de.period7d)
        assertEquals("30 T", de.period30d)

        val fr = StatisticsStrings.forLocale(Locale("fr"))
        assertEquals("7 j", fr.period7d)
        assertEquals("30 j", fr.period30d)
    }

    @Test
    fun `review button copy matches statistics status copy across all locales`() {
        locales.forEach { lang ->
            val statStrings = StatisticsStrings.forLocale(Locale(lang))
            val uiStrings = UiStrings.forLocale(Locale(lang))

            assertEquals("forgot copy mismatch in $lang", statStrings.forgot, uiStrings.reviewForgot)
            assertEquals("fuzzy copy mismatch in $lang", statStrings.fuzzy, uiStrings.reviewFuzzy)
            assertEquals("good copy mismatch in $lang", statStrings.good, uiStrings.reviewGotIt)
        }

        // Verify specific standard memory labels
        val zh = StatisticsStrings.forLocale(Locale("zh"))
        assertEquals("忘记", zh.forgot)
        assertEquals("模糊", zh.fuzzy)
        assertEquals("记得", zh.good)

        val en = StatisticsStrings.forLocale(Locale("en"))
        assertEquals("Forgot", en.forgot)
        assertEquals("Fuzzy", en.fuzzy)
        assertEquals("Good", en.good)

        val es = StatisticsStrings.forLocale(Locale("es"))
        assertEquals("Olvidé", es.forgot)
        assertEquals("Dudoso", es.fuzzy)
        assertEquals("Bien", es.good)

        val de = StatisticsStrings.forLocale(Locale("de"))
        assertEquals("Vergessen", de.forgot)
        assertEquals("Unsicher", de.fuzzy)
        assertEquals("Gut", de.good)

        val fr = StatisticsStrings.forLocale(Locale("fr"))
        assertEquals("Oublié", fr.forgot)
        assertEquals("Flou", fr.fuzzy)
        assertEquals("Bien", fr.good)

        val ja = StatisticsStrings.forLocale(Locale("ja"))
        assertEquals("忘れた", ja.forgot)
        assertEquals("あいまい", ja.fuzzy)
        assertEquals("覚えた", ja.good)

        val ko = StatisticsStrings.forLocale(Locale("ko"))
        assertEquals("잊음", ko.forgot)
        assertEquals("애매함", ko.fuzzy)
        assertEquals("기억함", ko.good)
    }

    @Test
    fun `practiced label and continuous listening are concise and unitless`() {
        val zh = StatisticsStrings.forLocale(Locale("zh"))
        assertEquals("已练习", zh.practicedCountLabel)
        assertEquals("连续听 · 12", zh.continuousToday.format(12))

        val en = StatisticsStrings.forLocale(Locale("en"))
        assertEquals("Practiced", en.practicedCountLabel)
        assertEquals("Continuous listening · 12", en.continuousToday.format(12))

        val es = StatisticsStrings.forLocale(Locale("es"))
        assertEquals("Practicadas", es.practicedCountLabel)
        assertEquals("Escucha continua · 12", es.continuousToday.format(12))

        val ja = StatisticsStrings.forLocale(Locale("ja"))
        assertEquals("練習済み", ja.practicedCountLabel)
        assertEquals("掛け流し · 12", ja.continuousToday.format(12))

        val ko = StatisticsStrings.forLocale(Locale("ko"))
        assertEquals("연습함", ko.practicedCountLabel)
        assertEquals("이어듣기 · 12", ko.continuousToday.format(12))

        val fr = StatisticsStrings.forLocale(Locale("fr"))
        assertEquals("Pratiquées", fr.practicedCountLabel)
        assertEquals("Écoute continue · 12", fr.continuousToday.format(12))

        val de = StatisticsStrings.forLocale(Locale("de"))
        assertEquals("Geübt", de.practicedCountLabel)
        assertEquals("Dauerhören · 12", de.continuousToday.format(12))

        locales.forEach { lang ->
            val strings = StatisticsStrings.forLocale(Locale(lang))
            assertTrue("overdueUnstartedFormat in $lang must not be blank", strings.overdueUnstartedFormat.isNotBlank())
            val formatted = strings.overdueUnstartedFormat.format(2)
            assertTrue("formatted overdue in $lang should contain 2", formatted.contains("2"))
            assertTrue("formatted overdue in $lang should contain warning emoji", formatted.contains("⚠️"))
        }
    }
}

