package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasTransferCheckpointRepository
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferProgress
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.CanvasTransferCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasTransferResource
import com.kotlinfoundation.koko.domain.model.CanvasTransferScope
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent

/** Durable intent belongs to the local downloader, independently of any native endpoint or transfer nonce. */
internal class CanvasFilePersistence(
    private val session: CanvasFileTransferSession,
    private val repository: CanvasTransferCheckpointRepository?,
) {
    private val resumption = repository?.let { CanvasFileResumption(session, it) }
    private val scope: CanvasTransferScope?
        get() =
            session.context().let { context ->
                if (context.isHost || context.activityId.isEmpty() || context.hostProfileId == null) {
                    null
                } else {
                    CanvasTransferScope(
                        context.selfId,
                        context.activityId,
                        session.state.value.document.id,
                        context.generation,
                        context.hostProfileId,
                    )
                }
            }

    suspend fun begin(id: String): CanvasTransferCheckpoint? {
        val storage = repository ?: return null
        val binding = requireNotNull(scope) { "Rejoin the admitted host before downloading a file." }
        val resource = session.fileCard(id).transferResource()
        val checkpoint = result(id, resource.byteCount, storage.begin(binding, resource))
        if (checkpoint.receivedBytes > 0) resumption?.explicit(checkpoint, resource)
        return checkpoint
    }

    suspend fun pinOffer(
        offer: CanvasFileOfferResponse,
        sourcePeerId: String,
    ): CanvasTransferCheckpoint? {
        val id = offer.manifest.assetId
        val intent = session.requests[id]
        val checkpointId = intent?.checkpointId ?: return null
        val binding = requireNotNull(scope)
        val pinned = requireNotNull(repository).pin(checkpointId, binding, offer.manifest.transferResource(), sourcePeerId)
        return result(id, offer.manifest.byteCount, pinned)
    }

    /** Null retires an obsolete queued chunk without pulling or publishing into another activity. */
    suspend fun accept(
        file: CanvasIncomingFile,
        offset: Int,
        bytes: ByteArray,
    ): Boolean? {
        if (!isCurrent(file)) return null
        file.validateChunk(offset, bytes)
        val checkpointId = file.checkpointId
        val mayAdvance =
            if (checkpointId != null) {
                val binding = requireNotNull(file.checkpointScope)
                val persisted = requireNotNull(repository).append(checkpointId, binding, offset, bytes)
                result(file.manifest.assetId, file.manifest.byteCount, persisted)
                scope == binding && isCurrent(file)
            } else {
                true
            }
        return if (mayAdvance) file.accept(offset, bytes, session.nowMillis()) else null
    }

    /** Called after the verified final asset is durable and this receiver is removed from memory. */
    suspend fun completed(file: CanvasIncomingFile) {
        val id = file.checkpointId ?: return
        val binding = requireNotNull(file.checkpointScope)
        result(file.manifest.assetId, file.manifest.byteCount, requireNotNull(repository).removeById(id, binding))
        synchronize(advance = true)
    }

    /** Cancellation of queued consent works even when no in-memory receiver has been restored yet. */
    suspend fun cancel(id: String) {
        val binding = scope
        val total =
            session.state.value.assetTransfers[id]
                ?.totalBytes ?: session.incoming[id]?.manifest?.byteCount ?: 1
        if (binding != null && repository != null) result(id, total, repository.remove(binding, id))
    }

    suspend fun revoke() {
        val binding = scope
        if (binding != null && repository != null) repository.remove(binding).getOrThrow()
        clearMemory()
    }

    suspend fun synchronize(
        freshSnapshot: Boolean = false,
        advance: Boolean = false,
    ) {
        val binding = scope ?: return
        if (session.state.value.ready && (freshSnapshot || !session.awaitingSnapshot)) {
            val activated = resumption?.synchronize(binding, freshSnapshot, advance) == true
            if (activated && !session.awaitingSnapshot) CanvasFileRequests(session).resume()
        }
    }

    fun clearMemory() {
        resumption?.clear()
    }

    private fun isCurrent(file: CanvasIncomingFile): Boolean {
        val endpoint = file.endpoint ?: return false
        val context = session.context()
        val admitted = context.isAllowed(endpoint) && context.peerId(endpoint) == file.peerId
        val current = session.incoming[file.manifest.assetId] === file && context.generation == file.generation
        val card =
            session.state.value.document.elements.firstNotNullOfOrNull { element ->
                (element.content as? CanvasContent.FileCard)?.takeIf { it.assetId == file.manifest.assetId }
            }
        val resourceMatches = file.checkpointId == null || card?.transferResource()?.matches(file.manifest.transferResource()) == true
        return admitted && current && resourceMatches
    }

    private fun <T> result(
        id: String,
        totalBytes: Int,
        operation: Result<T>,
    ): T =
        operation.getOrElse { error ->
            val previous =
                session.state.value.assetTransfers[id]
                    ?.takeIf { it.totalBytes == totalBytes }
            session.publish(
                CanvasAssetTransferProgress(
                    id,
                    previous?.receivedBytes ?: 0,
                    totalBytes,
                    CanvasAssetTransferStatus.PAUSED,
                    error.message?.take(MAX_PERSISTENCE_ERROR_LENGTH)
                        ?: "This file download could not be saved. Retry after checking device storage.",
                ),
            )
            throw error
        }
}

internal fun CanvasContent.FileCard.transferResource(): CanvasTransferResource =
    CanvasTransferResource(assetId, name, mimeType, sizeBytes.toInt())

internal fun CanvasFileManifestResponse.transferResource(): CanvasTransferResource =
    CanvasTransferResource(assetId, name, mimeType, byteCount, sha256)

private const val MAX_PERSISTENCE_ERROR_LENGTH = 200
