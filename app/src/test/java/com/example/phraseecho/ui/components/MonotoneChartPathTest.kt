package com.example.phraseecho.ui.components

import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertTrue
import org.junit.Test

class MonotoneChartPathTest {
    @Test
    fun `急升缓升急升 never leaves each adjacent range`() = assertBounded(listOf(0f, 10f, 12f, 24f))

    @Test
    fun `platform segment stays flat`() = assertBounded(listOf(4f, 4f, 4f, 9f))

    @Test
    fun `turn from rising to falling has no overshoot`() = assertBounded(listOf(0f, 10f, 3f, 1f))

    private fun assertBounded(values: List<Float>) {
        val samples = monotoneHermiteSamples(values, samplesPerSegment = 40)
        values.zipWithNext().forEachIndexed { index, (start, end) ->
            val segment = samples.subList(index * 40, index * 40 + 41)
            val low = min(start, end) - .0001f
            val high = max(start, end) + .0001f
            assertTrue(segment.all { it in low..high })
        }
    }
}
