package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasMessageDraft
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.min

/** A changed authority or drawing turn must release the current gesture before accepting new state. */
internal fun sharedStateInvalidatesGesture(
    state: CanvasWorkspaceUiState,
    shared: CanvasWorkspaceSharedState,
): Boolean {
    val changedDocument =
        shared.document.id != state.shared.document.id ||
            shared.document.generation != state.shared.document.generation
    val oldGame = state.activeGame
    val newGame = shared.games.firstOrNull { it.id == state.activeGameId }
    return changedDocument || shared.readOnly != state.shared.readOnly || oldGame?.artistId != newGame?.artistId ||
        oldGame?.document?.generation != newGame?.document?.generation
}

/**
 * Reconciles accepted echoes with local edits and private camera state. [beforeCancellation] retains
 * focus from before lease-release effects; [current] includes any state changes caused by those effects.
 */
internal fun reconcileCanvasShared(
    beforeCancellation: CanvasWorkspaceUiState,
    current: CanvasWorkspaceUiState,
    shared: CanvasWorkspaceSharedState,
): CanvasWorkspaceUiState {
    val changedDocument =
        shared.document.id != beforeCancellation.shared.document.id ||
            shared.document.generation != beforeCancellation.shared.document.generation
    val acceptedDocument =
        beforeCancellation.activeGame?.let { game ->
            shared.games.firstOrNull { it.id == game.id }?.document
        } ?: shared.document
    val acceptedChanged = changedDocument || acceptedDocument !== beforeCancellation.document
    val remaining =
        if (acceptedChanged) {
            remainingOptimisticElements(changedDocument, current, acceptedDocument.elements.associateBy { it.id })
        } else {
            current.optimistic
        }
    var next = reconcileCanvasFocus(beforeCancellation, current, shared, changedDocument, remaining)
    val following = shared.presence.firstOrNull { it.personId == next.followPersonId }?.viewport
    if (following != null) {
        next =
            next.copy(
                viewport =
                    next.viewport.copy(
                        center = following.center,
                        zoom =
                            min(next.viewport.width / following.width, next.viewport.height / following.height)
                                .coerceIn(CanvasEditorController.MIN_ZOOM, CanvasEditorController.MAX_ZOOM),
                    ),
            )
    }
    if (next.activeGameId != null && shared.games.none { it.id == next.activeGameId }) {
        next = next.copy(activeGameId = null, selection = emptySet(), optimistic = emptyMap())
    }
    return if (acceptedChanged || shared.readOnly != beforeCancellation.shared.readOnly) reconcilePhotoState(next) else next
}

private fun reconcileCanvasFocus(
    beforeCancellation: CanvasWorkspaceUiState,
    current: CanvasWorkspaceUiState,
    shared: CanvasWorkspaceSharedState,
    changedDocument: Boolean,
    remaining: Map<String, CanvasElement?>,
): CanvasWorkspaceUiState {
    val sameMessageActivity = shared.messageActivityId != null && shared.messageActivityId == current.shared.messageActivityId
    return current.copy(
        shared = shared,
        optimistic = remaining,
        ruler = if (changedDocument) null else current.ruler,
        selection = if (changedDocument) emptySet() else beforeCancellation.selection,
        replayIndex = if (changedDocument) null else beforeCancellation.replayIndex,
        galleryRoundIndex = if (changedDocument) null else beforeCancellation.galleryRoundIndex,
        editor = if (changedDocument) null else beforeCancellation.editor,
        activeGameId = if (changedDocument) null else beforeCancellation.activeGameId,
        panel =
            if (changedDocument ||
                (current.panel == CanvasPanel.MESSAGES && !sameMessageActivity)
            ) {
                CanvasPanel.NONE
            } else {
                beforeCancellation.panel
            },
        lastReadMessageId =
            if (sameMessageActivity && current.panel == CanvasPanel.MESSAGES && !changedDocument) {
                shared.messages.lastOrNull()?.id ?: current.lastReadMessageId
            } else {
                current.lastReadMessageId
            },
        messageDraft = if (sameMessageActivity) current.messageDraft else CanvasMessageDraft(),
    )
}

private fun reconcilePhotoState(state: CanvasWorkspaceUiState): CanvasWorkspaceUiState {
    val preview = state.photoPreview
    val element = preview?.let { state.elements.firstOrNull { element -> element.id == it.elementId } }
    val validPreview = preview == null || (element != null && preview.matches(state, element))
    val next = if (validPreview) state else state.copy(photoPreview = null)
    return if (next.panel == CanvasPanel.PHOTO && editablePhoto(next) == null) next.copy(panel = CanvasPanel.NONE) else next
}

private fun matchesOptimisticElement(
    accepted: CanvasElement,
    local: CanvasElement,
): Boolean =
    accepted.content == local.content && accepted.bounds == local.bounds &&
        accepted.rotationDegrees == local.rotationDegrees && accepted.groupId == local.groupId && accepted.zIndex == local.zIndex

private fun remainingOptimisticElements(
    changedDocument: Boolean,
    current: CanvasWorkspaceUiState,
    accepted: Map<String, CanvasElement>,
): Map<String, CanvasElement?> =
    if (changedDocument) {
        emptyMap()
    } else {
        current.optimistic.filter { (id, local) ->
            if (local == null) {
                accepted.containsKey(id)
            } else {
                accepted[id]?.let { !matchesOptimisticElement(it, local) } ?: true
            }
        }
    }
