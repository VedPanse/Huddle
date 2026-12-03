package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import kotlinx.coroutines.CancellationException

/** Handles only admitted file packets; stable identity and the current nonce bind every chunk. */
internal class CanvasFilePacketReceiver(
    private val session: CanvasFileTransferSession,
) {
    private val offers = CanvasFileOffers(session)

    suspend fun receive(
        endpoint: String,
        packet: CanvasWireMessage,
    ) {
        session.peer(endpoint)
        when (packet) {
            is CanvasFileRequest -> {
                offers.request(endpoint, packet)
            }

            is CanvasFileOfferResponse -> {
                offers.offer(endpoint, packet)
            }

            is CanvasFileChunkRequest -> {
                chunkRequest(endpoint, packet)
            }

            is CanvasBlobResponse -> {
                chunk(endpoint, packet)
            }

            is CanvasFileCompleteResponse -> {
                if (session.validate(packet.transferId, packet.assetId, packet.generation, session.peer(endpoint))) {
                    session.outgoing.find(endpoint, packet.transferId, packet.assetId, packet.generation)?.let {
                        session.outgoing.remove(it)
                    }
                }
            }

            is CanvasFileCancelRequest -> {
                cancel(endpoint, packet)
            }

            is CanvasFileFailureResponse -> {
                failure(endpoint, packet)
            }

            else -> {
                error("Unexpected file packet.")
            }
        }
    }

    suspend fun serveRegistered(asset: CanvasAsset) = offers.serveRegistered(asset)

    private fun chunkRequest(
        endpoint: String,
        packet: CanvasFileChunkRequest,
    ) {
        if (!session.validate(packet.transferId, packet.assetId, packet.generation, session.peer(endpoint))) return
        val source = session.outgoing.find(endpoint, packet.transferId, packet.assetId, packet.generation) ?: return
        require(source.peerId == session.peer(endpoint)) { "The file request belongs to another participant." }
        if (!source.upload) session.fileCard(packet.assetId)
        val bytes = source.chunk(packet.offset, session.nowMillis())
        if (bytes != null) {
            val metadata = CanvasFileChunkMetadataResponse(packet.transferId, packet.assetId, packet.generation, packet.offset)
            session.queue(
                CanvasRoomTransfer(
                    endpoint,
                    packet.activityId,
                    "file_chunk",
                    canvasRoomMetadataJson.encodeToString(metadata),
                    bytes,
                    fileTransferId = packet.transferId,
                ),
            )
        }
    }

    private suspend fun chunk(
        endpoint: String,
        packet: CanvasBlobResponse,
    ) {
        require(packet.kind == "file_chunk")
        require(packet.metadata.length <= MAX_FILE_METADATA_LENGTH) { "The file metadata is too large." }
        val metadata = canvasRoomMetadataJson.decodeFromString<CanvasFileChunkMetadataResponse>(packet.metadata)
        if (!session.validate(metadata.transferId, metadata.assetId, metadata.generation, session.peer(endpoint))) return
        val target =
            session.incoming[metadata.assetId]?.takeIf {
                it.endpoint == endpoint && it.transferId == metadata.transferId && it.peerId == session.peer(endpoint)
            } ?: return
        require(metadata.offset in 0 until target.manifest.byteCount && metadata.offset % FILE_CHUNK_BYTES == 0) { "Invalid file offset." }
        require(
            metadata.offset <= target.receivedBytes && packet.total == minOf(FILE_CHUNK_BYTES, target.manifest.byteCount - metadata.offset),
        ) {
            "The file chunk was not requested."
        }
        target.lastActivityMillis = session.nowMillis()
        val blob = session.chunks.accept(endpoint, packet)
        if (blob != null) {
            session.persistence.accept(target, metadata.offset, blob.bytes)?.let { completed ->
                if (completed) {
                    complete(target)
                } else {
                    session.pull(target)
                }
            }
        }
    }

    // A storage/hash failure is scoped to this file; cancellation still propagates to the room owner.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun complete(file: CanvasIncomingFile) {
        val id = file.manifest.assetId
        session.incoming.remove(id)
        session.requests.remove(id)
        session.progress(file, CanvasAssetTransferStatus.VERIFYING)
        val asset: CanvasAsset
        var verified = false
        try {
            asset = file.completedAsset()
            verified = true
            session.stored(asset)
            session.persistence.completed(file)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (!verified) session.persistence.cancel(id)
            val message = "The file could not be verified and stored. Retry the download."
            session.progress(file, CanvasAssetTransferStatus.FAILED, message)
            session.send(
                requireNotNull(file.endpoint),
                CanvasFileFailureResponse(session.context().activityId, file.transferId, id, file.generation, message),
            )
            session.retire(file.transferId, file.peerId)
            return
        }
        session.state.value = session.state.value.copy(availableFileIds = session.state.value.availableFileIds + id)
        session.progress(file, CanvasAssetTransferStatus.COMPLETE)
        session.retire(file.transferId, file.peerId)
        // Bytes are already durable. A failed final receipt must not strand other recipients waiting for this asset.
        try {
            session.send(
                requireNotNull(file.endpoint),
                CanvasFileCompleteResponse(session.context().activityId, file.transferId, id, file.generation),
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
        }
        serveRegistered(asset)
    }

    private suspend fun cancel(
        endpoint: String,
        packet: CanvasFileCancelRequest,
    ) {
        if (!session.validate(packet.transferId, packet.assetId, packet.generation, session.peer(endpoint))) return
        session.deferred.remove(session.peer(endpoint) to packet.transferId)
        session.outgoing.find(endpoint, packet.transferId, packet.assetId, packet.generation)?.let { session.outgoing.remove(it) }
        val incoming = session.incoming[packet.assetId]?.takeIf { it.endpoint == endpoint && it.transferId == packet.transferId }
        val requested =
            session.requests[packet.assetId]?.takeIf {
                it.transferId == packet.transferId && it.peerId == session.peer(endpoint)
            }
        if (incoming == null && requested == null) return
        session.persistence.cancel(packet.assetId)
        session.incoming.remove(packet.assetId)
        session.requests.remove(packet.assetId)
        session.retire(packet.transferId, session.peer(endpoint))
        if (incoming != null) {
            session.progress(incoming, CanvasAssetTransferStatus.FAILED, "The sender stopped this file transfer.")
        } else {
            session.state.value.assetTransfers[packet.assetId]?.let {
                session.publish(it.copy(status = CanvasAssetTransferStatus.FAILED, error = "The sender stopped this file transfer."))
            }
        }
    }

    private suspend fun failure(
        endpoint: String,
        packet: CanvasFileFailureResponse,
    ) {
        if (!session.validate(packet.transferId, packet.assetId, packet.generation, session.peer(endpoint))) return
        session.outgoing.find(endpoint, packet.transferId, packet.assetId, packet.generation)?.let { session.outgoing.remove(it) }
        val request = session.requests[packet.assetId]?.takeIf { it.transferId == packet.transferId && it.peerId == session.peer(endpoint) }
        val incoming = session.incoming[packet.assetId]?.takeIf { it.transferId == packet.transferId && it.endpoint == endpoint }
        if (request != null || incoming != null) {
            if (packet.waitingForAsset && request != null) {
                pauseDownload(packet, request)
            } else {
                failDownload(packet, endpoint)
            }
        }
    }

    private fun pauseDownload(
        packet: CanvasFileFailureResponse,
        request: CanvasFileTransferSession.DownloadIntent,
    ) {
        request.lastActivityMillis = session.nowMillis()
        session.state.value.assetTransfers[packet.assetId]?.let { progress ->
            val reason = packet.message.take(MAX_FILE_ERROR_LENGTH).filter { it >= ' ' }
            session.publish(progress.copy(status = CanvasAssetTransferStatus.PAUSED, error = reason))
            session.state.value = session.state.value.copy(error = reason)
        }
    }

    private suspend fun failDownload(
        packet: CanvasFileFailureResponse,
        endpoint: String,
    ) {
        session.persistence.cancel(packet.assetId)
        session.requests.remove(packet.assetId)
        session.incoming.remove(packet.assetId)
        session.retire(packet.transferId, session.peer(endpoint))
        val previous = session.state.value.assetTransfers[packet.assetId] ?: return
        session.publish(
            previous.copy(
                status = CanvasAssetTransferStatus.FAILED,
                error =
                    packet.message.take(MAX_FILE_ERROR_LENGTH).filter {
                        it >=
                            ' '
                    },
            ),
        )
    }
}

private const val MAX_FILE_METADATA_LENGTH = 4096
private const val MAX_FILE_ERROR_LENGTH = 200
