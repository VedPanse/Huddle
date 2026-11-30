package com.kotlinfoundation.koko.presentation.canvas

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasExportScope
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import com.kotlinfoundation.koko.util.canvas.canvasSafeFilename
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
import io.github.vinceglb.filekit.name
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** File pickers/asset IO stay outside editor state; each delayed result is checked before mutation or save. */
internal class CanvasFileOperations(
    private val assets: CanvasAssetRepository?,
    private val nearby: NearbyRoomRepository?,
    private val currentState: () -> CanvasWorkspaceUiState,
    private val isPrivate: () -> Boolean,
    private val actorId: () -> String,
    private val cachePrivatePhoto: (CanvasAsset) -> Unit,
    private val commit: suspend (CanvasCommand) -> Unit,
) {
    suspend fun execute(
        effect: CanvasWorkspaceEffect,
        action: CanvasFileActions.Action,
    ): CanvasFileOutcome =
        when (effect) {
            is CanvasWorkspaceEffect.ImportPhoto -> importAsset(effect.center, photo = true, action = action)
            is CanvasWorkspaceEffect.ImportFile -> importAsset(effect.center, photo = false, action = action)
            is CanvasWorkspaceEffect.DownloadAsset -> download(effect, action)
            is CanvasWorkspaceEffect.Export -> export(effect, action)
            else -> error("This editor effect is not a file action.")
        }

    private suspend fun importAsset(
        center: CanvasPoint,
        photo: Boolean,
        action: CanvasFileActions.Action,
    ): CanvasFileOutcome {
        action.ensureCurrent()
        requireEditable()
        // FileKit's native picker can keep a global delegate after caller cancellation. Keep this
        // slot until the system picker returns; cancellation discards its result rather than opening
        // a second modal over it. The system picker supplies its own Cancel control.
        val file =
            withContext(NonCancellable) {
                FileKit.openFilePicker(type = if (photo) FileKitType.Image else FileKitType.File())
            }
        action.ensureCurrent()
        if (file == null) return CanvasFileOutcome.CANCELLED
        action.phase(CanvasFileActionStage.PREPARING, canvasSafeFilename(file.name))
        val asset = if (photo) requireAssets().importPhoto(file).getOrThrow() else requireAssets().importFile(file).getOrThrow()
        action.ensureCurrent()
        requireEditable()
        if (isPrivate()) {
            if (photo) cachePrivatePhoto(asset)
        } else {
            requireNotNull(nearby).registerCanvasAsset(asset).getOrThrow()
        }
        action.ensureCurrent()
        requireEditable()
        val photoScale = if (photo) 360.0 / maxOf(asset.width, asset.height) else 1.0
        val width = if (photo) asset.width * photoScale else 300.0
        val height = if (photo) asset.height * photoScale else 130.0
        val content =
            if (photo) {
                CanvasContent.Photo(asset.id)
            } else {
                CanvasContent.FileCard(asset.id, asset.name, asset.mimeType, asset.bytes.size.toLong())
            }
        val element =
            CanvasElement(
                id = uuid4().toString(),
                authorId = actorId(),
                bounds = CanvasBounds(x = center.x - width / 2, y = center.y - height / 2, width = width, height = height),
                content = content,
                zIndex = currentState().elements.maxOfOrNull { it.zIndex }?.plus(1) ?: 0,
            )
        action.beginCommit()
        commit(CanvasCommand.Add(element))
        return CanvasFileOutcome.COMPLETED
    }

    private suspend fun export(
        effect: CanvasWorkspaceEffect.Export,
        action: CanvasFileActions.Action,
    ): CanvasFileOutcome {
        action.ensureCurrent()
        val state = currentState()
        val visible = effect.document ?: state.document
        val elements = effect.document?.elements ?: state.elements
        val selected =
            when (effect.scope) {
                CanvasExportScope.SELECTION -> {
                    elements.filter { it.id in effect.selection }
                }

                CanvasExportScope.ALL -> {
                    elements
                }

                CanvasExportScope.VIEWPORT -> {
                    elements.filter { element ->
                        val area = extent(listOf(element))
                        area.x <= effect.viewport.x + effect.viewport.width && area.x + area.width >= effect.viewport.x &&
                            area.y <= effect.viewport.y + effect.viewport.height && area.y + area.height >= effect.viewport.y
                    }
                }
            }
        require(selected.isNotEmpty()) { "Add something to the canvas before exporting." }
        val document = visible.copy(elements = selected)
        val bounds = if (effect.scope == CanvasExportScope.VIEWPORT) effect.viewport else extent(selected)
        val renderer = requireNotNull(effect.renderer) { "Wait for the canvas to finish loading before exporting." }
        val photoAssets =
            resolveCanvasExportAssets(
                document,
                load = {
                    action.ensureCurrent()
                    requireAssets().get(it).getOrThrow()
                },
                request = { id ->
                    action.ensureCurrent()
                    require(!isPrivate()) { "An exported photo is not available on this device." }
                    action.phase(CanvasFileActionStage.WAITING_FOR_PEER, "Huddle.png")
                    requireNotNull(nearby).requestCanvasAsset(id).getOrThrow()
                },
            )
        action.phase(CanvasFileActionStage.PREPARING, "Huddle.png")
        val requested =
            requireAssets()
                .exportPng("Huddle.png", beforeSave = { action.beginCommit() }) {
                    val bytes = renderer(document, photoAssets, bounds, 4096)
                    action.ensureCurrent()
                    bytes
                }.getOrThrow()
        return requested.asOutcome()
    }

    private suspend fun download(
        effect: CanvasWorkspaceEffect.DownloadAsset,
        action: CanvasFileActions.Action,
    ): CanvasFileOutcome {
        action.ensureCurrent()
        action.phase(CanvasFileActionStage.PREPARING, effect.name)
        val repository = requireAssets()
        if (!repository.exists(effect.assetId).getOrThrow()) {
            require(!isPrivate()) { "This file is not available on this device." }
            action.phase(CanvasFileActionStage.WAITING_FOR_PEER)
            awaitDownload(effect.assetId, action)
        }
        action.ensureCurrent()
        val requested = repository.download(effect.assetId, beforeSave = { action.beginCommit() }).getOrThrow()
        return requested.asOutcome()
    }

    private suspend fun awaitDownload(
        assetId: String,
        action: CanvasFileActions.Action,
    ) {
        val room = requireNotNull(nearby)
        val activityId =
            requireNotNull(
                room.peopleState.value.activity
                    ?.id,
            ) { "Join a huddle before downloading this file." }
        val generation = currentState().document.generation
        try {
            room.requestCanvasAsset(assetId).getOrThrow()
            room.canvasState.first { live ->
                action.ensureCurrent()
                live.assetTransfers[assetId]?.let { action.transfer(it) }
                assetId in live.availableFileIds
            }
        } finally {
            // Completion, cancellation and retries release this intent, not another activity's download.
            withContext(NonCancellable) {
                room.cancelCanvasAsset(assetId, activityId, generation)
            }
        }
    }

    private fun requireEditable() {
        require(currentState().canEdit) { "Make an editable copy before importing files." }
        require(currentState().activeGameId == null) { "Use the drawing tools inside a game." }
    }

    private fun requireAssets(): CanvasAssetRepository = requireNotNull(assets) { "Canvas file storage is unavailable." }

    private fun Boolean.asOutcome(): CanvasFileOutcome = if (this) CanvasFileOutcome.COMPLETED else CanvasFileOutcome.CANCELLED

    private fun extent(elements: List<CanvasElement>): CanvasBounds {
        val corners =
            elements.flatMap { element ->
                val bounds = element.bounds
                val rotation = CanvasTransform(rotationDegrees = element.rotationDegrees, pivot = bounds.center)
                listOf(
                    CanvasPoint(x = bounds.x, y = bounds.y),
                    CanvasPoint(x = bounds.x + bounds.width, y = bounds.y),
                    CanvasPoint(x = bounds.x + bounds.width, y = bounds.y + bounds.height),
                    CanvasPoint(x = bounds.x, y = bounds.y + bounds.height),
                ).map(rotation::apply)
            }
        val left = corners.minOf { it.x } - 24
        val top = corners.minOf { it.y } - 24
        val right = corners.maxOf { it.x } + 24
        val bottom = corners.maxOf { it.y } + 24
        return CanvasBounds(x = left, y = top, width = right - left, height = bottom - top)
    }
}
