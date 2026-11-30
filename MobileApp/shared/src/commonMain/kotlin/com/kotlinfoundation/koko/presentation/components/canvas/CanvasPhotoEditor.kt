package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPhotoPreview
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

/** Keeps slider drafts private and commits one versioned edit when a deliberate adjustment finishes. */
internal class CanvasPhotoEditor(
    private val currentState: () -> CanvasWorkspaceUiState,
    private val updateState: (CanvasWorkspaceUiState) -> Unit,
    private val commit: (CanvasCommand) -> Unit,
    private val updateElement: (CanvasElement) -> Unit,
) {
    fun preview(adjustments: CanvasPhotoAdjustments) {
        val state = currentState()
        val selected = editablePhoto(state)?.takeIf { state.panel == CanvasPanel.PHOTO } ?: return
        val previous = state.photoPreview
        if (previous != null && !previous.matches(state, selected)) {
            cancel()
        } else {
            if (previous == null) commit(CanvasCommand.AcquireLease(selected.id))
            capturePreview(state, selected, adjustments)
        }
    }

    private fun capturePreview(
        sourceState: CanvasWorkspaceUiState,
        selected: CanvasElement,
        adjustments: CanvasPhotoAdjustments,
    ) {
        val current = currentState()
        if (!samePhotoContext(sourceState, current, selected)) return
        val accepted = current.document.elements.firstOrNull { it.id == selected.id } ?: return
        updateState(
            current.copy(
                photoPreview =
                    CanvasPhotoPreview(
                        selected,
                        accepted,
                        current.document.id,
                        current.document.generation,
                        current.shared.userId,
                        adjustments,
                    ),
            ),
        )
    }

    private fun samePhotoContext(
        source: CanvasWorkspaceUiState,
        current: CanvasWorkspaceUiState,
        selected: CanvasElement,
    ): Boolean =
        current.document.id == source.document.id && current.document.generation == source.document.generation &&
            current.shared.userId == source.shared.userId &&
            editablePhoto(current)?.let { it.id == selected.id && it.version == selected.version } == true

    fun finish() {
        val state = currentState()
        val preview = state.photoPreview ?: return
        val selected = editablePhoto(state)
        updateState(state.copy(photoPreview = null))
        if (selected != null && preview.matches(state, selected)) {
            apply(selected, preview.adjustments)
            commit(CanvasCommand.ReleaseLease(preview.elementId))
        }
    }

    fun filter(filter: CanvasPhotoFilter) {
        cancel()
        val selected = editablePhoto(currentState()) ?: return
        val photo = selected.content as CanvasContent.Photo
        apply(selected, photo.adjustments.copy(filter = filter))
    }

    fun reset() {
        cancel()
        editablePhoto(currentState())?.let { apply(it, CanvasPhotoAdjustments()) }
    }

    fun cancel() {
        val state = currentState()
        val preview = state.photoPreview ?: return
        updateState(state.copy(photoPreview = null))
        commit(CanvasCommand.ReleaseLease(preview.elementId))
    }

    private fun apply(
        selected: CanvasElement,
        adjustments: CanvasPhotoAdjustments,
    ) {
        val photo = selected.content as CanvasContent.Photo
        if (photo.adjustments != adjustments) updateElement(selected.copy(content = photo.copy(adjustments = adjustments)))
    }
}

internal fun editablePhoto(state: CanvasWorkspaceUiState): CanvasElement? {
    if (!state.canEdit || !state.shared.isConnected || state.activeGameId != null) return null
    return state.selectedElements.singleOrNull()?.takeIf { selected ->
        val accepted = state.document.elements.firstOrNull { it.id == selected.id }
        selected.content is CanvasContent.Photo && accepted != null &&
            (accepted == selected || accepted.version < selected.version) &&
            state.shared.leases[selected.id].let { owner -> owner == null || owner == state.shared.userId }
    }
}
