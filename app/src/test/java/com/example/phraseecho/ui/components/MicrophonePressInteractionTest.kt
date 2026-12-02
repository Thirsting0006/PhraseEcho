package com.example.phraseecho.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class MicrophonePressInteractionTest {

    @Test
    fun `press starts immediately and release stops`() {
        val interaction = MicrophonePressInteraction(cancelThresholdPx = 100f)

        assertEquals(MicrophonePressAction.START, interaction.press())
        assertEquals(MicrophonePressAction.STOP, interaction.release())
    }

    @Test
    fun `sliding above threshold makes release cancel`() {
        val interaction = MicrophonePressInteraction(cancelThresholdPx = 100f)

        interaction.press()
        assertEquals(true, interaction.move(upwardDistancePx = 101f))

        assertEquals(MicrophonePressAction.CANCEL, interaction.release())
    }
}
