package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import com.kotlinfoundation.koko.domain.model.CanvasBranchSummary
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChoice
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergePlan
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeResolution

/** Local review state only; no baseline, conflict choice or pending job is sent as document content. */
data class CanvasOfflineUiState(
    val available: Boolean = false,
    val pending: List<CanvasBranchSummary> = emptyList(),
    val currentBranch: CanvasBranchSummary? = null,
    val canCreate: Boolean = false,
    val canReview: Boolean = false,
    val canReturnToShared: Boolean = false,
    val isWorking: Boolean = false,
    val review: CanvasOfflineReview? = null,
    val error: String? = null,
)

data class CanvasOfflineReview(
    val branch: CanvasBranchSummary,
    val plan: CanvasMergePlan,
    val choices: Map<String, CanvasMergeChoice>,
    val resolution: CanvasMergeResolution,
    val isStale: Boolean = false,
    val isApplying: Boolean = false,
)

sealed interface CanvasOfflineUiEvent : CanvasWorkspaceUiEvent {
    data class CreateCopy(
        val title: String,
    ) : CanvasOfflineUiEvent

    data object ReturnToShared : CanvasOfflineUiEvent

    data class Review(
        val branchId: String,
    ) : CanvasOfflineUiEvent

    data class Choose(
        val elementId: String,
        val choice: CanvasMergeChoice,
    ) : CanvasOfflineUiEvent

    data object Refresh : CanvasOfflineUiEvent

    data object Apply : CanvasOfflineUiEvent

    data object DismissReview : CanvasOfflineUiEvent
}
