package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import kotlinx.coroutines.flow.MutableStateFlow

/** A locked view of admission, current authority and snapshot readiness. */
internal data class CanvasDocumentContext(
    val room: CanvasRoomContext,
    val authority: CanvasHost?,
    val documentReady: Boolean,
    val editingReady: Boolean,
)

/** Owns canonical document relay, bounded delta recovery and lineage-gated snapshots under the bridge mutex. */
internal class CanvasRoomDocuments(
    private val mutable: MutableStateFlow<CanvasLiveState>,
    private val read: () -> CanvasDocumentContext,
    private val setDocumentReady: (Boolean) -> Unit,
    private val receipts: CanvasOperationReceipts,
    private val feedback: CanvasOperationFeedback,
    private val lineage: CanvasLineageSync,
    private val games: CanvasRoomGames,
    private val media: CanvasRoomMedia,
    private val transients: CanvasRoomTransients,
    private val requireHost: (String) -> Unit,
    private val queue: (CanvasRoomTransfer) -> Unit,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    private val broadcast: suspend (CanvasWireMessage) -> Unit,
    private val inkMetadata: (String) -> Pair<String, String> = { "" to "" },
    private val acceptInk: (CanvasSnapshotMetadataResponse) -> Unit = {},
    private val acceptedSnapshot: suspend (CanvasSnapshotMetadataResponse) -> Unit = {},
) {
    private val pendingDeltas = mutableListOf<CanvasDeltaResponse>()

    // Clearing a gap/reconnect queue never makes this accepted identity an untrusted legacy placeholder again.
    private var acceptedDocumentId: String? = null

    fun clear() {
        pendingDeltas.clear()
    }

    suspend fun publishAccepted(
        operation: CanvasOperation,
        previous: CanvasDocument,
        next: CanvasDocument,
        previousLeases: Map<String, String>,
    ) {
        if (operation.command !is CanvasCommand.Add) transients.recordRemovals(previous, next)
        transients.synchronizeCanonical()
        feedback.accepted(operation.id)
        val session = read()
        val authority = requireNotNull(session.authority)
        val room = session.room
        media.ensurePhotos()
        val ids = room.members.values.map { it.id } + room.selfId
        if (next != previous) {
            val previousById = previous.elements.associateBy { it.id }
            val changed = next.elements.filter { it != previousById[it.id] }
            val deleted = previous.elements.map { it.id }.filter { id -> next.elements.none { it.id == id } }
            val titleChange = next.title.takeUnless { it == previous.title }.orEmpty()
            val encoded = CanvasDocumentCodec.encode(next.copy(elements = changed, title = titleChange))
            if (encoded.encodeToByteArray().size > MAX_INLINE_DELTA_BYTES) {
                room.members.keys.forEach { snapshot(it) }
            } else {
                broadcast(
                    CanvasDeltaResponse(
                        room.activityId,
                        operation.id,
                        encoded,
                        deleted,
                        ids.filter(authority::canUndo),
                        ids.filter(authority::canRedo),
                    ),
                )
            }
        }
        if (previousLeases != mutable.value.leases) broadcast(CanvasLeaseResponse(room.activityId, mutable.value.leases))
    }

    /** Tracks canonical removals only for the public delta receive path, preserving paged replay handling. */
    suspend fun acceptDeltaWithPreviews(packet: CanvasDeltaResponse) {
        val previous = mutable.value.document
        acceptDelta(packet)
        if (packet.deleted.isNotEmpty()) transients.recordRemovals(previous, mutable.value.document)
        transients.synchronizeCanonical()
    }

    fun handoffDocument(): CanvasDocument {
        val authority = requireNotNull(read().authority) { "Only the current host can transfer this canvas." }
        require(mutable.value.ready && !games.hasDrawingGames) { "Finish the current drawing round before transferring hosting." }
        require(!media.files.hasPending) { "Finish or cancel file transfers before transferring hosting." }
        return authority.document
    }

    fun validateHandoff(document: CanvasDocument) {
        require(!media.files.hasPending) { "Finish or cancel file transfers before accepting hosting." }
        restoredLobbyIds(document)
    }

    suspend fun acceptDelta(packet: CanvasDeltaResponse) {
        val delta = CanvasDocumentCodec.decode(packet.document)
        require(delta.id == read().room.activityId) { "The delta belongs to another huddle." }
        require(
            packet.deleted.size <= CanvasLimits.MAX_ELEMENTS &&
                packet.deleted.distinct().size == packet.deleted.size &&
                packet.deleted.none { id -> delta.elements.any { it.id == id } },
        ) { "Invalid deleted objects." }
        feedback.accepted(packet.operationId)
        val previous = mutable.value.document
        if (!read().documentReady) {
            require(pendingDeltas.size < MAX_PENDING_DELTAS) { "Refresh the canvas snapshot." }
            pendingDeltas += packet
            return
        }
        if (delta.revision > previous.revision) {
            if (delta.revision != previous.revision + 1) {
                mutable.value = mutable.value.copy(ready = false)
                setDocumentReady(false)
                send(requireNotNull(read().room.hostEndpoint), CanvasSnapshotRequest(read().room.activityId))
                pendingDeltas += packet
            } else {
                mergeDelta(packet, delta, previous)
            }
        }
    }

    private suspend fun mergeDelta(
        packet: CanvasDeltaResponse,
        delta: CanvasDocument,
        previous: CanvasDocument,
    ) {
        val changed = delta.elements.associateBy { it.id }
        if (delta.generation != previous.generation) receipts.clearExcept(packet.operationId)
        val existingIds = previous.elements.map { it.id }.toSet()
        val merged =
            delta.copy(
                title = delta.title.ifEmpty { previous.title },
                elements =
                    previous.elements.mapNotNull { old ->
                        if (old.id in packet.deleted) null else changed[old.id] ?: old
                    } + delta.elements.filterNot { it.id in existingIds },
            )
        mutable.value =
            mutable.value.copy(
                document = merged,
                canUndo = read().room.selfId in packet.undo,
                canRedo = read().room.selfId in packet.redo,
                error = null,
            )
        media.ensurePhotos()
    }

    suspend fun snapshot(endpoint: String) {
        val session = read()
        val authority = requireNotNull(session.authority)
        val room = session.room
        val doc = authority.document
        val actor = room.members.getValue(endpoint).id
        check(lineage.ready) { "The huddle ancestry is still being saved." }
        val origin = lineage.payload()
        val ink = inkMetadata(endpoint)
        val metadata =
            canvasRoomMetadataJson.encodeToString(
                CanvasSnapshotMetadataResponse(authority.canUndo(actor), authority.canRedo(actor), origin?.sha256, ink.first, ink.second),
            )
        origin?.let { queue(CanvasRoomTransfer(endpoint, room.activityId, "lineage", "", it.bytes)) }
        queue(CanvasRoomTransfer(endpoint, room.activityId, "document", metadata, CanvasDocumentCodec.encode(doc).encodeToByteArray()))
        send(endpoint, CanvasLeaseResponse(room.activityId, mutable.value.leases))
    }

    suspend fun completeBlob(
        endpoint: String,
        blob: CanvasBlobAssembler.Completed,
    ) {
        when (blob.kind) {
            "document" -> {
                requireHost(endpoint)
                val doc = CanvasDocumentCodec.decode(blob.bytes.decodeToString(throwOnInvalidSequence = true))
                require(doc.id == read().room.activityId) { "The document belongs to another huddle." }
                val metadata = canvasRoomMetadataJson.decodeFromString<CanvasSnapshotMetadataResponse>(blob.metadata)
                if (!lineage.receiveSnapshot(doc, metadata)) {
                    setDocumentReady(false)
                    mutable.value = mutable.value.copy(ready = false)
                }
            }

            "lineage" -> {
                requireHost(endpoint)
                lineage.receiveLineage(blob.bytes)
            }

            "asset" -> {
                media.acceptBlob(endpoint, blob)
            }

            "game_projection" -> {
                requireHost(endpoint)
                games.recovery.acceptProjection(
                    CanvasDocumentCodec.decodeProjection(blob.bytes.decodeToString(throwOnInvalidSequence = true)),
                )
            }

            "game_document" -> {
                requireHost(endpoint)
                games.recovery.acceptDocument(blob)
            }
        }
    }

    /** Canonical replacement retires matching transient ink before the bridge confirms native support. */
    suspend fun acceptSnapshotWithPreviews(
        doc: CanvasDocument,
        metadata: CanvasSnapshotMetadataResponse,
    ) {
        val previous = mutable.value.document
        acceptSnapshot(doc, metadata)
        transients.recordRemovals(previous, mutable.value.document)
        transients.synchronizeCanonical()
        acceptedSnapshot(metadata)
    }

    suspend fun acceptSnapshot(
        doc: CanvasDocument,
        metadata: CanvasSnapshotMetadataResponse,
    ) {
        val current = mutable.value.document
        val acceptedCurrent = acceptedDocumentId == current.id
        if (acceptedCurrent && (doc.revision < current.revision || doc.generation < current.generation)) {
            if (!read().documentReady) {
                val room = read().room
                send(requireNotNull(room.hostEndpoint), CanvasSnapshotRequest(room.activityId))
            }
            return
        }
        if (doc.revision >= mutable.value.document.revision || !read().documentReady) {
            acceptInk(metadata)
            if (doc.generation != mutable.value.document.generation) receipts.clear()
            setDocumentReady(true)
            acceptedDocumentId = doc.id
            mutable.value =
                mutable.value.copy(
                    document = doc,
                    ready = read().editingReady,
                    canUndo = metadata.canUndo,
                    canRedo = metadata.canRedo,
                    error = null,
                )
        }
        val queued = pendingDeltas.toList().sortedBy { CanvasDocumentCodec.decode(it.document).revision }
        pendingDeltas.clear()
        queued.forEach { acceptDelta(it) }
        feedback.synchronize()
        media.files.synchronize(freshSnapshot = true)
        media.ensurePhotos()
    }
}

private const val MAX_INLINE_DELTA_BYTES = 80 * 1024
private const val MAX_PENDING_DELTAS = 128
