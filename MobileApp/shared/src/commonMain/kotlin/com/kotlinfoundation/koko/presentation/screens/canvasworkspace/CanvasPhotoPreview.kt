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
    ): Boolean {
        if (!matchesContext(state) || element != source || element.content !is CanvasContent.Photo) return false
        val current = state.document.elements.firstOrNull { it.id == elementId }
        val leaseOwner = state.shared.leases[elementId]
        return (current == accepted || current == source) && (leaseOwner == null || leaseOwner == userId)
    }

    private fun matchesContext(state: CanvasWorkspaceUiState): Boolean {
        val editableCanvas = state.canEdit && state.shared.isConnected && state.activeGameId == null
        val selectedPhoto = state.panel == CanvasPanel.PHOTO && state.selection == setOf(elementId) && state.shared.userId == userId
        if (!editableCanvas || !selectedPhoto) return false
        val document = state.document
        return document.id == documentId && document.generation == documentGeneration
    }
}
