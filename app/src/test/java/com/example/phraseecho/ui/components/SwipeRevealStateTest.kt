package com.example.phraseecho.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeRevealStateTest {

    @Test
    fun `left drag past threshold settles into revealed state`() {
        val state = SwipeRevealState(revealDistance = 120f)

        state.dragBy(-80f)

        assertEquals(SwipeRevealValue.Revealed, state.settle())
        assertEquals(-120f, state.offset, 0f)
    }

    @Test
    fun `right drag cannot reveal the action area`() {
        val state = SwipeRevealState(revealDistance = 120f)

        state.dragBy(80f)

        assertEquals(SwipeRevealValue.Closed, state.settle())
        assertEquals(0f, state.offset, 0f)
    }

    @Test
    fun `left drag before threshold settles back to closed`() {
        val state = SwipeRevealState(revealDistance = 120f)

        state.dragBy(-40f)

        assertEquals(SwipeRevealValue.Closed, state.settle())
        assertEquals(0f, state.offset, 0f)
    }
}
