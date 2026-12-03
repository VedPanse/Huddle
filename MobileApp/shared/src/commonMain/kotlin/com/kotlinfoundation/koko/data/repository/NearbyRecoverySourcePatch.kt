package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.sync.withLock

/** Only public game resets differ from an ADOPT's source. The rest is reconstructed from its durable exact document. */
internal data class NearbyRecoverySourcePatch(
    val originalWidgets: CanvasDocument,
    val checkpointSha256: String,
    val documentHostProfileId: String,
) {
    init {
        requireRecoveryHash(checkpointSha256)
        requireValidDrawingId(documentHostProfileId)
        require(originalWidgets.elements.all { (it.content as? CanvasContent.Widget)?.widget is CanvasConnectFour }) {
            "A recovery source patch may restore only the public game lobbies reset by adoption."
        }
    }

    fun restore(next: CanvasDocument): CanvasDocument {
        val originals = originalWidgets.elements.associateBy { it.id }
        require(
            next.elements
                .map { it.id }
                .toSet()
                .containsAll(originals.keys),
        )
        val restored = originalWidgets.copy(elements = next.elements.map { originals[it.id] ?: it })
        require(canvasSha256(CanvasDocumentCodec.encode(restored).encodeToByteArray()) == checkpointSha256) {
            "The durable adoption source does not match its exact checkpoint."
        }
        return restored
    }
}

/** Newest first, matching the accepted lineage; a failed intermediate adoption cannot erase an older unpromoted source. */
internal fun pendingRecoverySources(value: NearbyCrashRecoveryValue): List<NearbyCrashRecoveryValue> {
    var current = value.document
    require(value.sources.size <= CanvasHuddleLineageLimits.MAX_ANCESTORS && value.sources.size <= value.ancestors.size)
    return value.sources.mapIndexed { index, patch ->
        val document = patch.restore(current)
        val ancestor = value.ancestors[index]
        require(document.id == ancestor.documentId && document.generation == ancestor.generation && document.revision == ancestor.revision)
        require(patch.checkpointSha256 == ancestor.checkpointSha256)
        current = document
        NearbyCrashRecoveryValue(
            document,
            patch.documentHostProfileId,
            value.operationId,
            patch.documentHostProfileId,
            value.ancestors.drop(index + 1),
            documentHostProfileId = patch.documentHostProfileId,
        )
    }
}

internal fun recoverySourcePatch(
    source: NearbyCrashRecoveryValue,
    next: CanvasDocument,
): NearbyRecoverySourcePatch {
    val replacements = next.elements.associateBy { it.id }
    val resetWidgets = source.document.elements.filter { replacements[it.id] != it }
    val hash = canvasSha256(CanvasDocumentCodec.encode(source.document).encodeToByteArray())
    return NearbyRecoverySourcePatch(source.document.copy(elements = resetWidgets), hash, source.documentHostProfileId)
}

/** Called only with a learnt quorum decision. Speculative accepted values never overwrite a committed archive. */
internal suspend fun NearbyCrashRecovery.promoteArchives(
    context: NearbyCrashRecoveryContext,
    value: NearbyCrashRecoveryValue,
    decision: CanvasRecoveryCheckpoint? = null,
) {
    val proof = decision ?: operations.withLock { requireNotNull(context.row) }
    require(proof.committedSequence >= 0 && proof.committedValueSha256 == NearbyCrashRecoveryCodec.hash(value)) {
        "The adoption source is still speculative; wait for its durable majority decision."
    }
    if (context.publicArchiveId == value.document.id) return
    pendingRecoverySources(value).asReversed().forEach { source ->
        binding.archive(source.document, context.configuration.members, source.ancestors, source.documentHostProfileId)
    }
    binding.archive(value.document, context.configuration.members, value.ancestors, value.documentHostProfileId)
    operations.withLock { context.publicArchiveId = value.document.id }
}
