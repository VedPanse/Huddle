package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint

/** Editor requests executed by the owning runtime, outside composables. */
sealed interface CanvasWorkspaceEffect {
    data class Offline(
        val event: CanvasOfflineUiEvent,
    ) : CanvasWorkspaceEffect

    data class Commit(
        val command: CanvasCommand,
        val intentId: String? = null,
    ) : CanvasWorkspaceEffect

    data class InkPreview(
        val element: CanvasElement?,
        val gameId: String? = null,
        val emission: CanvasInkEmission? = null,
    ) : CanvasWorkspaceEffect

    data class ImportPhoto(
        val center: CanvasPoint,
    ) : CanvasWorkspaceEffect

    data class ImportFile(
        val center: CanvasPoint,
    ) : CanvasWorkspaceEffect

    data class DownloadAsset(
        val assetId: String,
        val name: String,
    ) : CanvasWorkspaceEffect

    data class Export(
        val scope: CanvasExportScope,
        val selection: Set<String>,
        val viewport: CanvasBounds,
        val renderer: CanvasPngRenderer? = null,
        val document: CanvasDocument? = null,
    ) : CanvasWorkspaceEffect

    data class SavePrivateDraft(
        val document: CanvasDocument,
    ) : CanvasWorkspaceEffect

    data object OpenHistory : CanvasWorkspaceEffect

    data object Leave : CanvasWorkspaceEffect

    data class PresenceChanged(
        val cursor: CanvasPoint?,
        val viewport: CanvasBounds,
    ) : CanvasWorkspaceEffect

    data class Game(
        val action: CanvasGameAction,
    ) : CanvasWorkspaceEffect
}

sealed interface CanvasGameAction {
    data class Create(
        val center: CanvasPoint,
    ) : CanvasGameAction

    data class Start(
        val activityId: String,
    ) : CanvasGameAction

    data class Join(
        val activityId: String,
    ) : CanvasGameAction

    data class Guess(
        val activityId: String,
        val text: String,
    ) : CanvasGameAction

    data class Advance(
        val activityId: String,
    ) : CanvasGameAction

    data class Draw(
        val activityId: String,
        val command: CanvasCommand,
    ) : CanvasGameAction

    data class Leave(
        val activityId: String,
    ) : CanvasGameAction
}
