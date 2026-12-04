package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Enforces the current admission, canvas phase and host-transfer gate for local canvas actions. */
internal class NearbyCanvasRequests(
    private val backgroundExecutor: BackgroundExecutor,
    private val operations: Mutex,
    private val operationRunner: NearbyOperationRunner,
    private val canvasBridge: CanvasRoomBridge,
    private val activityId: () -> String?,
    private val canvasPhase: () -> Boolean,
    private val connected: () -> Boolean,
    private val permitsLocalEdits: () -> Boolean,
) {
    suspend fun submit(
        command: CanvasCommand,
        intentId: String?,
    ): Result<Unit> = canvasOperation { submit(command, intentId) }

    suspend fun preview(
        element: CanvasElement?,
        gameId: String?,
    ): Result<Unit> = canvasOperation(allowDuringHandoff = element == null, discardWhileUnavailable = true) { preview(element, gameId) }

    suspend fun preview(emission: CanvasInkEmission): Result<Unit> =
        canvasOperation(allowDuringHandoff = emission.phase != CanvasInkPhase.UPDATE, discardWhileUnavailable = true) {
            preview(emission)
        }

    suspend fun presence(
        cursor: CanvasPoint?,
        viewport: CanvasBounds,
    ): Result<Unit> = canvasOperation(allowDuringHandoff = true, discardWhileUnavailable = true) { presence(cursor, viewport) }

    suspend fun registerAsset(asset: CanvasAsset): Result<Unit> = canvasOperation { registerAsset(asset) }

    suspend fun requestAsset(id: String): Result<Unit> = canvasOperation(allowDuringHandoff = true) { requestAsset(id) }

    suspend fun sendText(
        expectedActivityId: String,
        text: String,
    ): Result<Unit> = canvasOperation(awaitDelivery = true) { sendTextMessage(expectedActivityId, text) }

    suspend fun canvasOperation(
        allowDuringHandoff: Boolean = false,
        discardWhileUnavailable: Boolean = false,
        awaitDelivery: Boolean = false,
        block: suspend CanvasRoomBridge.() -> Unit,
    ): Result<Unit> =
        operationRunner.operation(awaitDelivery = awaitDelivery) {
            if (discardWhileUnavailable) {
                val activityId = activityId()
                val joinedCanvas = canvasPhase() && connected()
                val snapshotReady = canvasBridge.state.value.ready && canvasBridge.state.value.document.id == activityId
                if (!joinedCanvas || !snapshotReady) return@operation
            }
            requireConnectedCanvas()
            require(allowDuringHandoff || permitsLocalEdits()) { "Wait until hosting transfer finishes before editing." }
            canvasBridge.block()
        }

    fun requireConnectedCanvas(requireReady: Boolean = true) {
        val activityId = activityId()
        require(canvasPhase()) { "Wait for the host to choose a canvas." }
        require(connected()) { "Reconnect before editing this huddle." }
        require(!requireReady || (canvasBridge.state.value.ready && canvasBridge.state.value.document.id == activityId)) {
            "Wait for the shared canvas to finish opening."
        }
    }

    suspend fun flushCanvasCommits(): Result<Unit> =
        backgroundExecutor.execute {
            canvasBridge.awaitReplicatedEdits()
            Result.success(Unit)
        }

    suspend fun cancelCanvasAsset(
        id: String,
        expectedActivityId: String? = null,
        expectedGeneration: Long? = null,
    ): Result<Unit> =
        backgroundExecutor.execute {
            operations.withLock {
                val activityId = activityId()
                if (expectedActivityId != null && activityId != expectedActivityId) return@withLock
                if (expectedGeneration != null && canvasBridge.state.value.document.generation != expectedGeneration) return@withLock
                canvasBridge.cancelAsset(id)
            }
            Result.success(Unit)
        }
}
