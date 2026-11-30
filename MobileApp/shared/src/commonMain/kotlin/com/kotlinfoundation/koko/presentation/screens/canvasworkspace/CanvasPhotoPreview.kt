package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments

/** A private slider draft. It never enters saved documents, exported images or transport messages. */
data class CanvasPhotoPreview(
    val source: CanvasElement,
    val accepted: CanvasElement,
    val documentId: String,
    val documentGeneration: Long,
    val userId: String,
    val adjustments: CanvasPhotoAdjustments,
) {
    val elementId: String get() = source.id

    /** An accepted echo may replace its optimistic copy; any other revision ends the private draft. */
    fun matches(
        state: CanvasWorkspaceUiState,
        element: CanvasElement,
    ): Boolean =
        matchesContext(state) && element == source &&
            state.document.elements
                .firstOrNull { it.id == elementId }
                .let { it == accepted || it == source } &&
            element.content is CanvasContent.Photo && state.shared.leases[elementId].let { it == null || it == userId }

    private fun matchesContext(state: CanvasWorkspaceUiState): Boolean =
        state.canEdit && state.shared.isConnected && state.activeGameId == null && state.panel == CanvasPanel.PHOTO &&
            state.selection == setOf(elementId) && state.document.id == documentId && state.document.generation == documentGeneration &&
            state.shared.userId == userId
}
