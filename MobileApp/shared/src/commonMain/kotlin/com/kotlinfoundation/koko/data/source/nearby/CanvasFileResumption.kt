package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.CanvasRestoredTransfer
import com.kotlinfoundation.koko.data.repository.CanvasTransferCheckpointRepository
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferProgress
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.CanvasTransferCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasTransferResource
import com.kotlinfoundation.koko.domain.model.CanvasTransferScope
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent

/** Admission restores saved consent; a logical download is activated one at a time, with bounded receiver memory. */
internal class CanvasFileResumption(
    private val session: CanvasFileTransferSession,
    private val repository: CanvasTransferCheckpointRepository,
) {
    private var admittedScope: CanvasTransferScope? = null

    fun clear() {
        admittedScope = null
    }

    suspend fun explicit(
        checkpoint: CanvasTransferCheckpoint,
        resource: CanvasTransferResource,
    ) {
        admittedScope = checkpoint.scope
        val restored = repository.load(checkpoint.scope, resource).getOrThrow()
        if (restored != null) restore(restored)
    }

    suspend fun synchronize(
        scope: CanvasTransferScope,
        freshSnapshot: Boolean,
        advance: Boolean,
    ): Boolean {
        val cards =
            session.state.value.document.elements
                .mapNotNull { (it.content as? CanvasContent.FileCard)?.transferResource() }
        val ancestors = session.context().ancestorDocumentIds.takeIf { freshSnapshot }
        repository.prune(scope, cards, ancestors).getOrThrow()
        discardChanged(cards)
        if (freshSnapshot) admittedScope = scope
        val mayActivate = admittedScope == scope && (freshSnapshot || advance)
        if (!mayActivate || session.requests.isNotEmpty()) return false
        val pending = repository.pending(scope, cards).getOrThrow()
        pending.forEach { checkpoint ->
            session.publish(
                CanvasAssetTransferProgress(
                    checkpoint.resource.assetId,
                    checkpoint.receivedBytes,
                    checkpoint.resource.byteCount,
                    CanvasAssetTransferStatus.PAUSED,
                ),
            )
        }
        var activated = false
        for (checkpoint in pending) {
            if (activated) break
            val resource = requireNotNull(cards.firstOrNull { it.assetId == checkpoint.resource.assetId })
            val restored = repository.load(scope, resource).getOrThrow()
            if (restored != null) activated = restore(restored)
        }
        return activated
    }

    private suspend fun restore(restored: CanvasRestoredTransfer): Boolean {
        val checkpoint = restored.checkpoint
        val resource = checkpoint.resource
        if (checkpoint.receivedBytes == resource.byteCount) {
            session.stored(restored.completedAsset())
            repository.removeById(checkpoint.id, checkpoint.scope).getOrThrow()
            session.state.value = session.state.value.copy(availableFileIds = session.state.value.availableFileIds + resource.assetId)
            session.publish(
                CanvasAssetTransferProgress(resource.assetId, resource.byteCount, resource.byteCount, CanvasAssetTransferStatus.COMPLETE),
            )
            return false
        }
        val peerId = checkpoint.scope.hostProfileId
        val nonce = uuid4().toString()
        if (resource.sha256 != null) {
            require(checkpoint.sourcePeerId == peerId) { "The saved download belongs to another admitted host." }
            val manifest =
                CanvasFileManifestResponse(
                    resource.assetId,
                    resource.name,
                    resource.mimeType,
                    resource.sha256,
                    resource.byteCount,
                )
            session.incoming[resource.assetId] =
                CanvasIncomingFile(
                    peerId,
                    null,
                    nonce,
                    manifest,
                    checkpoint.scope.generation,
                    session.nowMillis(),
                    restored,
                )
        }
        session.requests[resource.assetId] =
            CanvasFileTransferSession.DownloadIntent(
                resource.assetId,
                peerId,
                checkpoint.scope.generation,
                nonce,
                session.nowMillis(),
                checkpoint.id,
                resource,
            )
        return true
    }

    private fun discardChanged(resources: List<CanvasTransferResource>) {
        val obsolete =
            session.requests.values.filter { intent ->
                intent.resource?.let { old -> resources.none { old.matches(it) } } == true
            }
        for (intent in obsolete) {
            session.requests.remove(intent.assetId)
            session.incoming.remove(intent.assetId)?.let { session.retire(it.transferId, it.peerId) }
            session.retire(intent.transferId, intent.peerId)
            session.state.value = session.state.value.copy(assetTransfers = session.state.value.assetTransfers - intent.assetId)
        }
    }
}
