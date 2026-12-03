package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasTransferCheckpointRepository
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferProgress
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.CanvasTransferResource
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import kotlinx.coroutines.flow.MutableStateFlow

/** All fields are confined to the bridge mutex; no peer obtains authority from transfer metadata. */
internal class CanvasFileTransferSession(
    val state: MutableStateFlow<CanvasLiveState>,
    val context: () -> CanvasRoomContext,
    val assets: CanvasAssetRepository?,
    val nowMillis: () -> Long,
    val send: suspend (String, CanvasWireMessage) -> Unit,
    val queue: (CanvasRoomTransfer) -> Unit,
    val stored: suspend (CanvasAsset) -> Unit,
    val ensureTicker: () -> Unit,
    checkpoints: CanvasTransferCheckpointRepository? = null,
) {
    val incoming = mutableMapOf<String, CanvasIncomingFile>()
    val requests = mutableMapOf<String, DownloadIntent>()
    val outgoing = CanvasOutgoingFiles()
    val deferred = mutableMapOf<Pair<String, String>, DeferredRequest>()
    val chunks = CanvasBlobAssembler(nowMillis)
    private val retired = linkedSetOf<Pair<String, String>>()
    var awaitingSnapshot = false
    val persistence = CanvasFilePersistence(this, checkpoints)

    fun clear() {
        incoming.clear()
        requests.clear()
        outgoing.clear()
        deferred.clear()
        chunks.clear()
        retired.clear()
        awaitingSnapshot = false
        persistence.clearMemory()
        state.value = state.value.copy(assetTransfers = emptyMap(), availableFileIds = emptySet())
    }

    fun peer(endpoint: String): String {
        require(context().isAllowed(endpoint)) { "Accept an invitation before transferring a file." }
        return requireNotNull(context().peerId(endpoint)) { "The admitted file sender is unavailable." }
    }

    fun fileCard(id: String): CanvasContent.FileCard =
        requireNotNull(
            state.value.document.elements.firstNotNullOfOrNull { element ->
                (element.content as? CanvasContent.FileCard)?.takeIf { card -> card.assetId == id }
            },
        ) {
            "This file is not part of the admitted canvas."
        }

    fun validate(
        transferId: String,
        assetId: String,
        generation: Long,
        peerId: String,
    ): Boolean {
        requireValidDrawingId(transferId)
        requireValidDrawingId(assetId)
        require(generation >= 0) { "Invalid file generation." }
        return generation == context().generation && (peerId to transferId) !in retired
    }

    suspend fun receiveOffer(
        endpoint: String,
        offer: CanvasFileOfferResponse,
    ): CanvasIncomingFile {
        val peerId = peer(endpoint)
        val manifest = offer.manifest
        val checkpoint = persistence.pinOffer(offer, peerId)
        require(offer.activityId == context().activityId && offer.generation == context().generation && peer(endpoint) == peerId) {
            "The admitted canvas changed before this file could resume."
        }
        val previous = incoming[manifest.assetId]
        if (previous != null) {
            require(previous.peerId == peerId && previous.manifest == manifest && previous.generation == offer.generation) {
                "Conflicting resumed file manifest."
            }
            if (previous.transferId != offer.transferId) retire(previous.transferId, previous.peerId)
            previous.endpoint = endpoint
            previous.transferId = offer.transferId
            previous.lastActivityMillis = nowMillis()
            previous.checkpointId = checkpoint?.id
            previous.checkpointScope = checkpoint?.scope
            return previous
        }
        require(incoming.size < MAX_INCOMING_FILES && incoming.values.none { it.peerId == peerId }) {
            "File downloads are busy. Retry shortly."
        }
        require(incoming.values.sumOf { it.manifest.byteCount.toLong() } + manifest.byteCount <= CanvasAssetLimits.MAX_FILE_BYTES) {
            "File download buffers are busy. Retry shortly."
        }
        return CanvasIncomingFile(peerId, endpoint, offer.transferId, manifest, offer.generation, nowMillis()).also {
            it.checkpointId = checkpoint?.id
            it.checkpointScope = checkpoint?.scope
            incoming[manifest.assetId] = it
        }
    }

    fun retire(
        transferId: String,
        peerId: String,
    ) {
        retired += peerId to transferId
        while (retired.size > MAX_RETIRED_TRANSFERS) retired.remove(retired.first())
    }

    fun progress(
        file: CanvasIncomingFile,
        status: CanvasAssetTransferStatus,
        error: String? = null,
    ) {
        publish(CanvasAssetTransferProgress(file.manifest.assetId, file.receivedBytes, file.manifest.byteCount, status, error))
    }

    fun publish(progress: CanvasAssetTransferProgress) {
        val all =
            state.value.assetTransfers
                .toMutableMap()
                .apply { remove(progress.assetId) }
        while (all.size >= MAX_PROGRESS_ENTRIES) {
            val removable =
                all.entries.firstOrNull {
                    it.value.status == CanvasAssetTransferStatus.COMPLETE || it.value.status == CanvasAssetTransferStatus.FAILED
                } ?: break
            all.remove(removable.key)
        }
        all[progress.assetId] = progress
        state.value = state.value.copy(assetTransfers = all.toMap())
    }

    suspend fun pull(file: CanvasIncomingFile) {
        progress(file, CanvasAssetTransferStatus.RECEIVING)
        send(
            requireNotNull(file.endpoint),
            CanvasFileChunkRequest(context().activityId, file.transferId, file.manifest.assetId, file.generation, file.receivedBytes),
        )
        ensureTicker()
    }

    class DownloadIntent(
        val assetId: String,
        val peerId: String,
        val generation: Long,
        var transferId: String,
        var lastActivityMillis: Long,
        val checkpointId: String? = null,
        val resource: CanvasTransferResource? = null,
    )

    class DeferredRequest(
        val endpoint: String,
        val peerId: String,
        val packet: CanvasFileRequest,
        val lastActivityMillis: Long,
    )
}

private const val MAX_INCOMING_FILES = 2
private const val MAX_PROGRESS_ENTRIES = 16
private const val MAX_RETIRED_TRANSFERS = 128
