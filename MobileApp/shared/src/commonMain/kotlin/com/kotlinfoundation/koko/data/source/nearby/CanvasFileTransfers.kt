package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * FILE-only pull transport. Each requested 16 KiB page yields through the existing bulk scheduler;
 * incomplete bytes remain private in-process and are never exposed as durable assets.
 */
internal class CanvasFileTransfers(
    state: MutableStateFlow<CanvasLiveState>,
    context: () -> CanvasRoomContext,
    assets: CanvasAssetRepository?,
    nowMillis: () -> Long,
    send: suspend (String, CanvasWireMessage) -> Unit,
    queue: (CanvasRoomTransfer) -> Unit,
    stored: suspend (CanvasAsset) -> Unit,
    ensureTicker: () -> Unit,
) {
    private val session = CanvasFileTransferSession(state, context, assets, nowMillis, send, queue, stored, ensureTicker)
    private val requests = CanvasFileRequests(session)
    private val lifecycle = CanvasFileTransferLifecycle(session, requests)
    private val receiver = CanvasFilePacketReceiver(session)

    val hasPending: Boolean get() = hasIncomingWork || hasOutgoingWork

    private val hasIncomingWork: Boolean get() = session.incoming.isNotEmpty() || session.requests.isNotEmpty()
    private val hasOutgoingWork: Boolean get() = session.outgoing.entries.isNotEmpty() || session.deferred.isNotEmpty()

    fun clear() = session.clear()

    suspend fun request(id: String) = requests.request(id)

    suspend fun register(asset: CanvasAsset) {
        requests.register(asset)
        receiver.serveRegistered(asset)
    }

    suspend fun receive(
        endpoint: String,
        packet: CanvasWireMessage,
    ) = receiver.receive(endpoint, packet)

    suspend fun cancel(id: String) = lifecycle.cancel(id)

    fun disconnected(
        endpoint: String,
        revoked: Boolean,
    ) = lifecycle.disconnected(endpoint, revoked)

    suspend fun synchronize(
        freshSnapshot: Boolean = false,
        reconnecting: Boolean = false,
    ) = lifecycle.synchronize(freshSnapshot, reconnecting)

    fun tick() = lifecycle.tick()

    fun canSend(transfer: CanvasRoomTransfer): Boolean =
        transfer.fileTransferId?.let { id ->
            session.outgoing.entries.any {
                it.transferId == id && it.endpoint == transfer.endpoint &&
                    it.peerId == session.context().peerId(transfer.endpoint) &&
                    it.generation == session.context().generation
            }
        } ?: true
}
