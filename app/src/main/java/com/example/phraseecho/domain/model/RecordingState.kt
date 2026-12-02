package com.example.phraseecho.domain.model

/**
 * Voice recording state machine.
 */
sealed class RecordingState {
    object Idle : RecordingState()
    data class Recording(
        val durationMs: Long,
        val isCancelling: Boolean = false
    ) : RecordingState()
    object Cancelled : RecordingState()
    object Processing : RecordingState()
}
