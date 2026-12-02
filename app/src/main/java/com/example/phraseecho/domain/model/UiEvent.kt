package com.example.phraseecho.domain.model

/**
 * EchoFlow v5.3: Device-local Radio play scope.
 */
enum class RadioScope {
    ALL,
    COMPLETED_ONLY
}

/**
 * Phase 144.5: Unified UI event system
 * Base sealed interface for all ViewModel UI events
 */
sealed interface UiEvent {
    data class ShowSnackbar(val message: String) : UiEvent
    data class ShowError(
        val message: String,
        val actionLabel: String? = null,
        val action: (() -> Unit)? = null
    ) : UiEvent
}

/**
 * Phase 144.5: Library screen UI events
 */
sealed interface LibraryUiEvent {
    data object DeleteSuccess : LibraryUiEvent
    data class DeleteError(val message: String) : LibraryUiEvent
    data object UpdateSuccess : LibraryUiEvent
    data class UpdateError(val message: String) : LibraryUiEvent
    data object RestoreSuccess : LibraryUiEvent
    data class RestoreError(val message: String) : LibraryUiEvent
    data class BatchDeleteSuccess(val count: Int) : LibraryUiEvent
    data class BatchDeleteError(val message: String) : LibraryUiEvent
    data class MoveSuccess(val count: Int, val categoryName: String) : LibraryUiEvent
    data class MoveError(val message: String) : LibraryUiEvent
    data class SpeakError(val message: String) : LibraryUiEvent
    data class RetrainError(val message: String) : LibraryUiEvent
}

/**
 * Phase 144.5: Review screen UI events
 */
sealed interface ReviewUiEvent {
    data object SubmitSuccess : ReviewUiEvent
    data class SubmitError(val message: String) : ReviewUiEvent
    data object UpdateSuccess : ReviewUiEvent
    data class UpdateError(val message: String) : ReviewUiEvent
    data object DeleteSuccess : ReviewUiEvent
    data class DeleteError(val message: String) : ReviewUiEvent
    data class SpeakError(val message: String) : ReviewUiEvent
    // EchoFlow toast feedback events
    data class GoodToast(val intervalMs: Long) : ReviewUiEvent          // Good feedback carrying the next review interval
    data class RetrainError(val message: String) : ReviewUiEvent
}
