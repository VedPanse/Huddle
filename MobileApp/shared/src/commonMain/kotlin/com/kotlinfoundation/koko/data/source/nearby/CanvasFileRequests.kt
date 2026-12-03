package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferProgress
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.CanvasTransferCheckpoint
import com.kotlinfoundation.koko.domain.model.immutableCanvasAssetBytes
import kotlinx.coroutines.CancellationException

/** Explicit local download intent and the sender's explicit share action have separate lifetimes. */
internal class CanvasFileRequests(
    private val session: CanvasFileTransferSession,
) {
    suspend fun request(id: String) {
        val card = session.fileCard(id)
        val repository = requireNotNull(session.assets) { "Media storage is unavailable." }
        if (repository.availableFileIds(setOf(id)).getOrThrow().contains(id)) {
            session.persistence.cancel(id)
            session.state.value = session.state.value.copy(availableFileIds = session.state.value.availableFileIds + id)
        } else if (session.context().isHost) {
            check(id in session.incoming) { UNAVAILABLE_MEDIA_MESSAGE }
        } else {
            requestFromHost(id, card.sizeBytes.toInt())
        }
    }

    private suspend fun requestFromHost(
        id: String,
        totalBytes: Int,
    ) {
        val endpoint = requireNotNull(session.context().hostEndpoint) { "Reconnect to the admitted host to download this file." }
        val peerId = session.peer(endpoint)
        if (id in session.requests) {
            if (!session.awaitingSnapshot && session.state.value.assetTransfers[id]
                    ?.status == CanvasAssetTransferStatus.PAUSED
            ) {
                resume()
            }
            return
        }
        require(session.requests.isEmpty()) { "Finish or cancel the current file download first." }
        val checkpoint = session.persistence.begin(id)
        if (id in session.state.value.availableFileIds) return
        if (id in session.requests) {
            if (!session.awaitingSnapshot) resume()
        } else {
            startRequest(id, totalBytes, endpoint, peerId, checkpoint)
        }
    }

    private suspend fun startRequest(
        id: String,
        totalBytes: Int,
        endpoint: String,
        peerId: String,
        checkpoint: CanvasTransferCheckpoint?,
    ) {
        val intent =
            CanvasFileTransferSession.DownloadIntent(
                id,
                peerId,
                session.context().generation,
                uuid4().toString(),
                session.nowMillis(),
                checkpoint?.id,
                checkpoint?.resource ?: session.fileCard(id).transferResource(),
            )
        session.requests[id] = intent
        val received = session.incoming[id]?.receivedBytes ?: 0
        session.publish(
            CanvasAssetTransferProgress(
                id,
                received,
                totalBytes,
                if (session.awaitingSnapshot) CanvasAssetTransferStatus.PAUSED else CanvasAssetTransferStatus.RECEIVING,
            ),
        )
        if (!session.awaitingSnapshot) sendRequest(intent, endpoint)
        session.ensureTicker()
    }

    suspend fun register(asset: CanvasAsset) {
        if (session.context().isHost) {
            session.state.value = session.state.value.copy(availableFileIds = session.state.value.availableFileIds + asset.id)
            return
        }
        check(!session.awaitingSnapshot) { "Wait for the current canvas before sharing a file." }
        val endpoint = requireNotNull(session.context().hostEndpoint)
        session.outgoing.entries
            .filter { it.upload && it.asset.id == asset.id }
            .forEach { session.outgoing.remove(it) }
        offerUpload(asset.copy(bytes = asset.bytes.immutableCanvasAssetBytes()), endpoint)
    }

    suspend fun resume() {
        val endpoint = session.context().hostEndpoint ?: return
        val peerId = session.peer(endpoint)
        for (intent in session.requests.values.toList()) {
            if (intent.peerId == peerId && intent.generation == session.context().generation) {
                val superseded = intent.transferId
                intent.transferId = uuid4().toString()
                intent.lastActivityMillis = session.nowMillis()
                session.retire(superseded, peerId)
                sendRequest(intent, endpoint, superseded)
            }
        }
        for (source in session.outgoing.entries.filter { it.upload && it.endpoint == null }) {
            session.outgoing.remove(source)
            if (source.peerId == peerId && source.asset.id in session.state.value.document.assetIds &&
                source.generation == session.context().generation
            ) {
                offerUpload(source.asset, endpoint)
            }
        }
    }

    // A broken native send pauses an existing local intent; structured cancellation still propagates.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun sendRequest(
        intent: CanvasFileTransferSession.DownloadIntent,
        endpoint: String,
        superseded: String? = null,
    ) {
        try {
            if (superseded != null) {
                session.send(
                    endpoint,
                    CanvasFileCancelRequest(session.context().activityId, superseded, intent.assetId, intent.generation),
                )
            }
            session.send(endpoint, CanvasFileRequest(session.context().activityId, intent.transferId, intent.assetId, intent.generation))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            session.awaitingSnapshot = true
            session.incoming[intent.assetId]?.endpoint = null
            session.state.value.assetTransfers[intent.assetId]
                ?.let { session.publish(it.copy(status = CanvasAssetTransferStatus.PAUSED)) }
        }
    }

    private suspend fun offerUpload(
        asset: CanvasAsset,
        endpoint: String,
    ) {
        val id = uuid4().toString()
        session.outgoing.add(
            CanvasOutgoingFiles.Entry(id, endpoint, session.peer(endpoint), asset, session.context().generation, true, session.nowMillis()),
        )
        session.send(
            endpoint,
            CanvasFileOfferResponse(
                session.context().activityId,
                id,
                session.context().generation,
                CanvasFileManifestResponse.from(asset),
                true,
            ),
        )
        session.ensureTicker()
    }
}
