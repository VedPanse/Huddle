package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

/** One bounded, transient file action. It is never part of a saved/shared document. */
data class CanvasFileActionUiState(
    val id: Long,
    val kind: CanvasFileActionKind,
    val stage: CanvasFileActionStage,
    val fileName: String? = null,
    val error: String? = null,
    val canCancel: Boolean = false,
    val canRetry: Boolean = false,
    val receivedBytes: Int = 0,
    val totalBytes: Int? = null,
) {
    init {
        require(receivedBytes >= 0 && (totalBytes == null || (totalBytes > 0 && receivedBytes <= totalBytes))) {
            "Invalid file progress."
        }
    }

    val isActive: Boolean
        get() =
            when (stage) {
                CanvasFileActionStage.SUCCEEDED, CanvasFileActionStage.CANCELLED, CanvasFileActionStage.FAILED -> false
                else -> true
            }
}

enum class CanvasFileActionKind { IMPORT_PHOTO, IMPORT_FILE, DOWNLOAD, EXPORT }

/** Indeterminate phases reflect real work; platforms without measured byte progress do not invent percentages. */
enum class CanvasFileActionStage {
    CHOOSING,
    PREPARING,
    WAITING_FOR_PEER,
    RECEIVING,
    PAUSED,
    VERIFYING,
    SAVING,
    CANCELLING,
    SUCCEEDED,
    CANCELLED,
    FAILED,
}
