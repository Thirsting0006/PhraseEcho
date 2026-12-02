package com.example.phraseecho.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

internal enum class SwipeRevealValue {
    Closed,
    Revealed
}

internal class SwipeRevealState(
    private val revealDistance: Float
) {
    init {
        require(revealDistance > 0f) { "revealDistance must be positive" }
    }

    var offset by mutableFloatStateOf(0f)
        private set

    fun dragBy(delta: Float) {
        offset = (offset + delta).coerceIn(-revealDistance, 0f)
    }

    fun settleTarget(): SwipeRevealValue = if (offset <= -revealDistance / 2f) {
        SwipeRevealValue.Revealed
    } else {
        SwipeRevealValue.Closed
    }

    fun settle(): SwipeRevealValue {
        val value = settleTarget()
        updateOffset(targetOffset(value))
        return value
    }

    fun targetOffset(value: SwipeRevealValue): Float = when (value) {
        SwipeRevealValue.Closed -> 0f
        SwipeRevealValue.Revealed -> -revealDistance
    }

    fun updateOffset(value: Float) {
        offset = value.coerceIn(-revealDistance, 0f)
    }

    fun reveal() {
        updateOffset(targetOffset(SwipeRevealValue.Revealed))
    }

    fun close() {
        updateOffset(targetOffset(SwipeRevealValue.Closed))
    }
}
