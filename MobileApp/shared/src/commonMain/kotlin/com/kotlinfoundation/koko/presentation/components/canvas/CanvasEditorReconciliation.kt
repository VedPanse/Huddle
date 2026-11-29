package com.kotlinfoundation.koko.presentation.components.canvas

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
    val accepted = acceptedDocument.elements.associateBy { it.id }
    val remaining =
        if (changedDocument) {
            emptyMap()
        } else {
            current.optimistic.filter { (id, local) ->
                if (local == null) {
                    accepted.containsKey(id)
                } else {
                    accepted[id]?.let {
                        it.content != local.content || it.bounds != local.bounds ||
                            it.rotationDegrees != local.rotationDegrees || it.groupId != local.groupId || it.zIndex != local.zIndex
                    } ?: true
                }
            }
        }
    var next =
        current.copy(
            shared = shared,
            optimistic = remaining,
            selection = if (changedDocument) emptySet() else beforeCancellation.selection,
            replayIndex = if (changedDocument) null else beforeCancellation.replayIndex,
            galleryRoundIndex = if (changedDocument) null else beforeCancellation.galleryRoundIndex,
            editor = if (changedDocument) null else beforeCancellation.editor,
            activeGameId = if (changedDocument) null else beforeCancellation.activeGameId,
            panel = if (changedDocument) CanvasPanel.NONE else beforeCancellation.panel,
        )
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
    return next
}
