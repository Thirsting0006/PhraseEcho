package com.example.phraseecho.ui.components

internal enum class MicrophonePressAction {
    START,
    STOP,
    CANCEL,
    NONE
}

/** Gesture state shared by the microphone UI and its focused behavior tests. */
internal class MicrophonePressInteraction(
    private val cancelThresholdPx: Float
) {
    private var active = false
    private var cancelArmed = false

    fun press(): MicrophonePressAction {
        if (active) return MicrophonePressAction.NONE
        active = true
        cancelArmed = false
        return MicrophonePressAction.START
    }

    /** Returns the new cancel state only when it changes. */
    fun move(upwardDistancePx: Float): Boolean? {
        if (!active) return null
        val shouldCancel = upwardDistancePx > cancelThresholdPx
        if (shouldCancel == cancelArmed) return null
        cancelArmed = shouldCancel
        return cancelArmed
    }

    fun release(): MicrophonePressAction {
        if (!active) return MicrophonePressAction.NONE
        val action = if (cancelArmed) {
            MicrophonePressAction.CANCEL
        } else {
            MicrophonePressAction.STOP
        }
        reset()
        return action
    }

    fun cancel(): MicrophonePressAction {
        if (!active) return MicrophonePressAction.NONE
        reset()
        return MicrophonePressAction.CANCEL
    }

    private fun reset() {
        active = false
        cancelArmed = false
    }
}
