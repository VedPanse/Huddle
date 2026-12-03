package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasHuddleLineageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasHuddleLineageCodec
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineage
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.util.canvas.canvasSha256

/** Immutable lineage body queued before its hash-bound document snapshot. */
internal class CanvasLineagePayload(
    val bytes: ByteArray,
    val sha256: String,
)

/** Owns one admission's bounded ancestry handshake; every call runs under the bridge's session mutex. */
internal class CanvasLineageSync(
    private val repository: CanvasHuddleLineageRepository?,
    private val context: () -> CanvasRoomContext,
    private val deliver: suspend (CanvasDocument, CanvasSnapshotMetadataResponse) -> Unit,
) {
    private var binding: LineageBinding? = null
    private var received: ReceivedLineage? = null
    private var pending: PendingLineageSnapshot? = null
    private var installed: CanvasLineagePayload? = null
    var ancestorDocumentIds: List<String> = emptyList()
        private set
    var ready: Boolean = repository == null
        private set

    fun reset() {
        binding = null
        received = null
        pending = null
        installed = null
        ancestorDocumentIds = emptyList()
        ready = repository == null
    }

    /** A restart is prepared from actual durable accepted work before the current native session changes. */
    suspend fun prepare(
        source: CanvasDocument?,
        targetId: String,
        ownerId: String,
        hostId: String,
        archiveId: String? = null,
    ): CanvasHuddleLineage? =
        repository?.let { store ->
            if (source == null) {
                CanvasHuddleLineage(targetId, ownerId, hostId, emptyList(), 0)
            } else {
                store.prepareRestart(archiveId ?: source.id, targetId, ownerId, hostId).getOrThrow().also { prepared ->
                    val checkpoint = prepared.ancestors.first()
                    require(
                        checkpoint.documentId == source.id && checkpoint.generation == source.generation &&
                            checkpoint.revision == source.revision && checkpoint.checkpointSha256 == lineageCheckpointDigest(source),
                    ) { "The selected huddle archive changed before it could restart." }
                }
            }
        }

    suspend fun installHost(
        document: CanvasDocument,
        prepared: CanvasHuddleLineage?,
    ) {
        val room = context()
        require(room.isHost && document.id == room.activityId) { "Only the current admitted host can install huddle ancestry." }
        if (repository != null) {
            val value = requireNotNull(prepared) { "Prepare this huddle's ancestry before publishing it." }
            require(value.id == document.id && value.ownerId == room.selfId && value.hostProfileId == room.selfId) {
                "The prepared huddle ancestry belongs to another native host."
            }
            val accepted = repository.accept(document, room.selfId, room.selfId, value.ancestors).getOrThrow()
            ancestorDocumentIds = accepted.ancestors.map { it.documentId }
            val bytes = CanvasHuddleLineageCodec.encode(accepted.ancestors).encodeToByteArray()
            installed = CanvasLineagePayload(bytes, canvasSha256(bytes))
        }
        binding = room.lineageBinding()
        ready = true
    }

    fun payload(): CanvasLineagePayload? {
        require(binding == null || binding == context().lineageBinding()) { "The native huddle changed before ancestry publication." }
        return installed
    }

    suspend fun receiveLineage(bytes: ByteArray) {
        val room = receiveContext()
        require(bytes.size in 1..CanvasHuddleLineageLimits.MAX_ENCODED_BYTES) { "The huddle ancestry is too large." }
        val ancestors = CanvasHuddleLineageCodec.decode(bytes.decodeToString(throwOnInvalidSequence = true))
        CanvasHuddleLineage(room.activityId, room.selfId, requireNotNull(room.hostProfileId), ancestors, 0)
        val candidate = ReceivedLineage(ancestors, canvasSha256(bytes))
        require(repository == null || !ready || received == candidate) { "The admitted huddle ancestry changed after acceptance." }
        received = candidate
        pending?.takeIf { it.metadata.lineageSha256 == candidate.sha256 }?.let { snapshot ->
            acceptSnapshot(snapshot.document, snapshot.metadata, room)
        }
    }

    /** Returns false while a valid document waits for its separately bounded, authenticated lineage body. */
    suspend fun receiveSnapshot(
        document: CanvasDocument,
        metadata: CanvasSnapshotMetadataResponse,
    ): Boolean {
        val room = receiveContext()
        require(document.id == room.activityId) { "The document belongs to another huddle." }
        CanvasDocumentCodec.encode(document)
        return if (repository == null) {
            deliver(document, metadata)
            true
        } else {
            val hash = requireNotNull(metadata.lineageSha256) { "The host did not bind this canvas to its huddle ancestry." }
            require(hash.length == LINEAGE_SHA_LENGTH && hash.all { it in '0'..'9' || it in 'a'..'f' }) {
                "Invalid huddle ancestry digest."
            }
            if (received?.sha256 == hash) {
                acceptSnapshot(document, metadata, room)
                true
            } else {
                require(!ready) { "The accepted canvas cannot replace its recorded huddle ancestry." }
                val previous = pending
                if (previous == null || document.revision >= previous.document.revision) {
                    pending = PendingLineageSnapshot(document, metadata)
                }
                false
            }
        }
    }

    private fun receiveContext(): CanvasRoomContext {
        val room = context()
        require(!room.isHost && room.hostEndpoint != null && room.hostProfileId != null) { "An admitted source host is required." }
        val current = room.lineageBinding()
        require(binding == null || binding == current) { "The native huddle changed during ancestry synchronization." }
        binding = current
        return room
    }

    private suspend fun acceptSnapshot(
        document: CanvasDocument,
        metadata: CanvasSnapshotMetadataResponse,
        room: CanvasRoomContext,
    ) {
        val body = requireNotNull(received) { "The snapshot's huddle ancestry has not arrived." }
        require(body.sha256 == metadata.lineageSha256) { "The snapshot's huddle ancestry digest does not match." }
        repository?.accept(document, room.selfId, requireNotNull(room.hostProfileId), body.ancestors)?.getOrThrow()
        ancestorDocumentIds = body.ancestors.map { it.documentId }
        pending = null
        ready = true
        deliver(document, metadata)
    }
}

private data class LineageBinding(
    val activityId: String,
    val selfId: String,
    val hostProfileId: String?,
    val hostEndpoint: String?,
)

private fun CanvasRoomContext.lineageBinding(): LineageBinding = LineageBinding(activityId, selfId, hostProfileId, hostEndpoint)

private data class ReceivedLineage(
    val ancestors: List<CanvasHuddleAncestor>,
    val sha256: String,
)

private data class PendingLineageSnapshot(
    val document: CanvasDocument,
    val metadata: CanvasSnapshotMetadataResponse,
)

private fun lineageCheckpointDigest(document: CanvasDocument): String =
    canvasSha256(CanvasDocumentCodec.encode(document).encodeToByteArray())

private const val LINEAGE_SHA_LENGTH = 64
