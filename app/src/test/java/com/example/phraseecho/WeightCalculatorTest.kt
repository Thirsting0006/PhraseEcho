package com.example.phraseecho.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [WeightCalculator]:
 * - Short words (<= 5 chars) -> 70
 * - Medium words (6-10 chars) -> 50
 * - Long words (> 10 chars) -> 30
 * - Sentences -> 60
 */
class WeightCalculatorTest {

    @Test
    fun `short word should have weight 70`() {
        assertEquals(70, WeightCalculator.calculate("hi", EntryType.WORD))
        assertEquals(70, WeightCalculator.calculate("hello", EntryType.WORD))
        assertEquals(70, WeightCalculator.calculate("is", EntryType.WORD))
        assertEquals(70, WeightCalculator.calculate("have", EntryType.WORD))
    }

    @Test
    fun `medium word should have weight 50`() {
        assertEquals(50, WeightCalculator.calculate("airport", EntryType.WORD))
        assertEquals(50, WeightCalculator.calculate("restaurant", EntryType.WORD))
        assertEquals(50, WeightCalculator.calculate("hospital", EntryType.WORD))
        assertEquals(50, WeightCalculator.calculate("beautiful", EntryType.WORD))
    }

    @Test
    fun `long word should have weight 30`() {
        assertEquals(30, WeightCalculator.calculate("serendipity", EntryType.WORD))
        assertEquals(30, WeightCalculator.calculate("simultaneously", EntryType.WORD))
        assertEquals(30, WeightCalculator.calculate("extraordinary", EntryType.WORD))
    }

    @Test
    fun `word length boundary should work correctly`() {
        // Exactly 5 characters
        assertEquals(70, WeightCalculator.calculate("hello", EntryType.WORD))
        
        // Exactly 6 characters
        assertEquals(50, WeightCalculator.calculate("airport", EntryType.WORD))
        
        // Exactly 10 characters
        assertEquals(50, WeightCalculator.calculate("restaurant", EntryType.WORD))
        
        // Exactly 11 characters
        assertEquals(30, WeightCalculator.calculate("restaurants", EntryType.WORD))
    }

    @Test
    fun `sentence should always have weight 60`() {
        assertEquals(60, WeightCalculator.calculate("Hello world", EntryType.SENTENCE))
        assertEquals(60, WeightCalculator.calculate("How are you?", EntryType.SENTENCE))
        assertEquals(60, WeightCalculator.calculate("Could you please show me the way to the airport?", EntryType.SENTENCE))
        assertEquals(60, WeightCalculator.calculate("Short.", EntryType.SENTENCE))
    }

    @Test
    fun `word with whitespace should be trimmed`() {
        assertEquals(70, WeightCalculator.calculate("  hello  ", EntryType.WORD))
        assertEquals(50, WeightCalculator.calculate("  airport  ", EntryType.WORD))
        assertEquals(30, WeightCalculator.calculate("  serendipity  ", EntryType.WORD))
    }

    @Test
    fun `weight should be in valid range`() {
        val weights = listOf(
            WeightCalculator.calculate("hi", EntryType.WORD),
            WeightCalculator.calculate("airport", EntryType.WORD),
            WeightCalculator.calculate("serendipity", EntryType.WORD),
            WeightCalculator.calculate("Hello world", EntryType.SENTENCE)
        )

        weights.forEach { weight ->
            assertTrue("Weight should be between 1 and 100", weight in 1..100)
        }
    }
}

