package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferProgress
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import kotlinx.coroutines.CancellationException

/** Authorizes offers and allocates bounded sources independently of incoming chunk and receipt handling. */
internal class CanvasFileOffers(
    private val session: CanvasFileTransferSession,
) {
    suspend fun request(
        endpoint: String,
        packet: CanvasFileRequest,
        registered: CanvasAsset? = null,
    ) {
        require(session.context().isHost) { "Only the admitted host serves shared files." }
        if (!session.validate(packet.transferId, packet.assetId, packet.generation, session.peer(endpoint))) return
        val card = session.fileCard(packet.assetId)
        val asset = registered ?: session.outgoing.existingAsset(packet.assetId) ?: session.assets?.get(packet.assetId)?.getOrNull()
        if (asset == null) {
            deferRequest(endpoint, packet)
        } else {
            offerRegisteredFile(endpoint, packet, asset, card)
        }
    }

    private suspend fun deferRequest(
        endpoint: String,
        packet: CanvasFileRequest,
    ) {
        val key = session.peer(endpoint) to packet.transferId
        require(session.deferred.size < MAX_DEFERRED_FILE_REQUESTS || key in session.deferred) { "Too many waiting file requests." }
        session.deferred[key] = CanvasFileTransferSession.DeferredRequest(endpoint, session.peer(endpoint), packet, session.nowMillis())
        session.send(
            endpoint,
            CanvasFileFailureResponse(
                packet.activityId,
                packet.transferId,
                packet.assetId,
                packet.generation,
                UNAVAILABLE_MEDIA_MESSAGE,
                true,
            ),
        )
        session.ensureTicker()
    }

    private suspend fun offerRegisteredFile(
        endpoint: String,
        packet: CanvasFileRequest,
        asset: CanvasAsset,
        card: CanvasContent.FileCard,
    ) {
        require(asset.kind == CanvasAssetKind.FILE && asset.bytes.size.toLong() == card.sizeBytes && asset.mimeType == card.mimeType) {
            "The stored file does not match its card."
        }
        val allocation =
            runCatching {
                session.outgoing.add(
                    CanvasOutgoingFiles.Entry(
                        packet.transferId,
                        endpoint,
                        session.peer(endpoint),
                        asset,
                        packet.generation,
                        false,
                        session.nowMillis(),
                    ),
                )
            }
        if (allocation.isFailure) {
            session.deferred.remove(session.peer(endpoint) to packet.transferId)
            session.send(
                endpoint,
                CanvasFileFailureResponse(
                    packet.activityId,
                    packet.transferId,
                    packet.assetId,
                    packet.generation,
                    "File transfers are busy. Retry shortly.",
                ),
            )
        } else {
            session.deferred.remove(session.peer(endpoint) to packet.transferId)
            session.send(
                endpoint,
                CanvasFileOfferResponse(packet.activityId, packet.transferId, packet.generation, CanvasFileManifestResponse.from(asset)),
            )
            session.ensureTicker()
        }
    }

    suspend fun offer(
        endpoint: String,
        packet: CanvasFileOfferResponse,
    ) {
        val id = packet.manifest.assetId
        if (!session.validate(packet.transferId, id, packet.generation, session.peer(endpoint))) return
        val allowed =
            if (session.context().isHost) {
                require(packet.upload) { "A guest may only offer its own shared upload." }
                true
            } else {
                acceptsDownloadOffer(endpoint, packet)
            }
        if (allowed) {
            val alreadyStored = session.assets?.get(id)?.getOrNull()
            if (alreadyStored != null) {
                completeStoredOffer(endpoint, packet, alreadyStored)
            } else {
                session.pull(session.receiveOffer(endpoint, packet))
                if (session.state.value.error == UNAVAILABLE_MEDIA_MESSAGE) session.state.value = session.state.value.copy(error = null)
            }
        }
    }

    private fun acceptsDownloadOffer(
        endpoint: String,
        packet: CanvasFileOfferResponse,
    ): Boolean {
        val request = session.requests[packet.manifest.assetId]?.takeUnless { session.awaitingSnapshot } ?: return false
        require(!packet.upload && request.peerId == session.peer(endpoint)) { "Only the admitted host can serve this download." }
        return if (request.transferId != packet.transferId) {
            false
        } else {
            val card = session.fileCard(packet.manifest.assetId)
            require(card.sizeBytes == packet.manifest.byteCount.toLong() && card.mimeType == packet.manifest.mimeType) {
                "The offered file does not match its card."
            }
            true
        }
    }

    private suspend fun completeStoredOffer(
        endpoint: String,
        packet: CanvasFileOfferResponse,
        asset: CanvasAsset,
    ) {
        val id = packet.manifest.assetId
        session.persistence.pinOffer(packet, session.peer(endpoint))
        require(CanvasFileManifestResponse.from(asset) == packet.manifest) { "Conflicting stored file metadata." }
        session.persistence.cancel(id)
        session.incoming.remove(id)
        session.requests.remove(id)
        session.state.value = session.state.value.copy(availableFileIds = session.state.value.availableFileIds + id)
        session.publish(
            CanvasAssetTransferProgress(id, packet.manifest.byteCount, packet.manifest.byteCount, CanvasAssetTransferStatus.COMPLETE),
        )
        session.retire(packet.transferId, session.peer(endpoint))
        session.send(endpoint, CanvasFileCompleteResponse(packet.activityId, packet.transferId, id, packet.generation))
    }

    // One waiting recipient's native send failure must not reject the unrelated file uploader.
    @Suppress("TooGenericExceptionCaught")
    suspend fun serveRegistered(asset: CanvasAsset) {
        val waiting =
            session.deferred.values
                .filter { it.packet.assetId == asset.id }
                .toList()
        for (entry in waiting) {
            if (session.context().isAllowed(entry.endpoint) && session.context().peerId(entry.endpoint) == entry.peerId &&
                entry.packet.generation == session.context().generation
            ) {
                try {
                    request(entry.endpoint, entry.packet, asset)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    session.deferred.remove(entry.peerId to entry.packet.transferId)
                    session.outgoing
                        .find(
                            entry.endpoint,
                            entry.packet.transferId,
                            asset.id,
                            entry.packet.generation,
                        )?.let { session.outgoing.remove(it) }
                }
            }
        }
    }
}

private const val MAX_DEFERRED_FILE_REQUESTS = 16
