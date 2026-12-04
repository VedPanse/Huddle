package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Typed packet handling under the bridge mutex; the bridge performs activity admission before dispatch. */
internal class CanvasRoomReceiver(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val games: CanvasRoomGames,
    private val media: CanvasRoomMedia,
    private val transients: CanvasRoomTransients,
    private val assembler: CanvasBlobAssembler,
    private val apply: suspend (CanvasOperation, String) -> Unit,
    private val snapshot: suspend (String) -> Unit,
    private val acceptDelta: suspend (CanvasDeltaResponse) -> Unit,
    private val requireHost: (String) -> Unit,
    private val validatePreviewActor: (String, String?, Boolean) -> Unit,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    private val broadcast: suspend (CanvasWireMessage, String?) -> Unit,
    private val completeBlob: suspend (String, CanvasBlobAssembler.Completed) -> Unit,
    private val nowMillis: () -> Long,
    private val deferOperation: suspend (String, CanvasOperation, String, Boolean) -> Boolean = { _, _, _, _ -> false },
    private val rejectOperation: (String, String) -> Unit = { _, _ -> },
    private val validateInkScope: (String, String, CanvasInkEnvelope) -> Boolean = { _, _, _ -> false },
    private val relayInk: ((String, CanvasPreviewResponse) -> Unit)? = null,
    private val receiveSubmittedInk: suspend (String, CanvasOperationRequest, CanvasSubmittedInkScope) -> Unit,
    private val confirmInkSupport: (String, String, Boolean) -> Unit,
    private val messages: CanvasTextMessages,
    private val withdrawInk: suspend (String, String) -> Unit,
    private val confirmOperation: (CanvasOperationAckResponse) -> Unit = {},
) {
    suspend fun receive(
        endpoint: String,
        packet: CanvasWireMessage,
    ) {
        when (packet) {
            is CanvasInkReadyRequest -> if (context().isHost) confirmInkSupport(endpoint, packet.streamId, packet.textMessages)

            is CanvasTextRequest -> messages.requested(endpoint, packet)

            is CanvasTextResponse -> messages.received(endpoint, packet)

            is CanvasOperationRequest,
            is CanvasSnapshotRequest,
            is CanvasDeltaResponse,
            is CanvasLeaseResponse,
            is CanvasErrorResponse,
            is CanvasOperationAckResponse,
            -> receiveDocumentPacket(endpoint, packet)

            is CanvasPreviewRequest,
            is CanvasPreviewResponse,
            is CanvasPresenceRequest,
            is CanvasPresenceResponse,
            -> receiveTransientPacket(endpoint, packet)

            is CanvasAssetRequest, is CanvasBlobResponse -> receiveMediaPacket(endpoint, packet)

            is CanvasFileRequest, is CanvasFileOfferResponse, is CanvasFileChunkRequest,
            is CanvasFileCompleteResponse, is CanvasFileCancelRequest, is CanvasFileFailureResponse,
            -> media.files.receive(endpoint, packet)

            is CanvasGameRequest, is CanvasGameResponse, is CanvasGameDeltaResponse -> receiveGamePacket(endpoint, packet)
        }
    }

    private suspend fun receiveDocumentPacket(
        endpoint: String,
        packet: CanvasWireMessage,
    ) {
        when (packet) {
            is CanvasOperationRequest -> {
                val submitted = packet.submittedInk
                if (submitted == null) receiveOperation(endpoint, packet) else receiveSubmittedInk(endpoint, packet, submitted)
            }

            is CanvasOperationAckResponse -> {
                requireHost(endpoint)
                confirmOperation(packet)
            }

            is CanvasSnapshotRequest -> {
                require(context().isHost)
                if (packet.gameId == null) {
                    snapshot(endpoint)
                    games.publish(endpoint)
                } else {
                    games.snapshot(endpoint, packet.gameId)
                }
            }

            is CanvasDeltaResponse -> {
                requireHost(endpoint)
                acceptDelta(packet)
            }

            is CanvasLeaseResponse -> {
                requireHost(endpoint)
                require(packet.leases.size <= CanvasLimits.MAX_ELEMENTS)
                state.value = state.value.copy(leases = packet.leases.toMap())
            }

            is CanvasErrorResponse -> {
                requireHost(endpoint)
                if (packet.definitive) rejectOperation(packet.operationId, packet.message.take(MAX_ERROR_LENGTH))
                state.value = state.value.copy(error = packet.message.take(MAX_ERROR_LENGTH))
                if (packet.refreshRequired) send(endpoint, CanvasSnapshotRequest(context().activityId))
            }

            else -> {
                error("Unexpected packet in receiveDocumentPacket.")
            }
        }
    }

    // Pure host rejection becomes a correlated receipt; native receipt delivery failures remain ambiguous.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun receiveOperation(
        endpoint: String,
        packet: CanvasOperationRequest,
    ) {
        require(context().isHost) { "Only a canvas host accepts edits." }
        val operation = CanvasDocumentCodec.decodeOperation(packet.operation)
        val failure =
            try {
                val actor = context().members.getValue(endpoint).id
                if (deferOperation(endpoint, operation, actor, packet.requestAck)) return
                apply(operation, actor)
                null
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                error
            }
        val rejection =
            failure?.let {
                it.message?.take(MAX_REJECTION_LENGTH)?.takeIf(String::isNotBlank)
                    ?: "This edit could not be applied."
            }
        if (packet.requestAck) {
            val canonical = state.value.document
            send(
                endpoint,
                CanvasOperationAckResponse(
                    context().activityId,
                    operation.id,
                    canonical.generation,
                    canonical.revision,
                    rejection,
                    operation.generation,
                ),
            )
        }
        if (rejection != null) {
            withdrawInk(operation.id, context().members.getValue(endpoint).id)
            send(
                endpoint,
                CanvasErrorResponse(context().activityId, operation.id, rejection, definitive = failure is CanvasCommandRejected),
            )
        }
    }

    private suspend fun receiveTransientPacket(
        endpoint: String,
        packet: CanvasWireMessage,
    ) {
        when (packet) {
            is CanvasPreviewRequest -> {
                receivePreviewRequest(endpoint, packet)
            }

            is CanvasPreviewResponse -> {
                receivePreviewResponse(endpoint, packet)
            }

            is CanvasPresenceRequest -> {
                require(context().isHost)
                val actor = context().members.getValue(endpoint).id
                val last = transients.presence.lastPresenceAt(actor)
                if (last != null && nowMillis() - last < CanvasRoomTransients.PRESENCE_INTERVAL_MILLIS) return
                transients.presence.acceptPresence(actor, packet)
                broadcast(CanvasPresenceResponse(context().activityId, actor, packet), endpoint)
            }

            is CanvasPresenceResponse -> {
                requireHost(endpoint)
                if (packet.personId != context().selfId) transients.presence.acceptPresence(packet.personId, packet.presence)
            }

            else -> {
                error("Unexpected packet in receiveTransientPacket.")
            }
        }
    }

    private suspend fun receiveMediaPacket(
        endpoint: String,
        packet: CanvasWireMessage,
    ) {
        when (packet) {
            is CanvasAssetRequest -> {
                media.transfers.receiveRequest(endpoint, packet.assetId)
            }

            is CanvasBlobResponse -> {
                if (packet.kind == "file_chunk") {
                    media.files.receive(endpoint, packet)
                    return
                }
                // Reject guest checkpoints before they can reserve any reassembly memory.
                if (packet.kind != "asset") requireHost(endpoint)
                if (packet.kind == "lineage") {
                    require(packet.total in 1..CanvasHuddleLineageLimits.MAX_ENCODED_BYTES) { "The huddle ancestry is too large." }
                }
                if (packet.kind == "asset") {
                    require(
                        canvasRoomMetadataJson
                            .parseToJsonElement(packet.metadata)
                            .jsonObject
                            .getValue("kind")
                            .jsonPrimitive.content ==
                            "PHOTO",
                    ) {
                        "Files require an explicit resumable transfer."
                    }
                }
                assembler.accept(endpoint, packet)?.let { completeBlob(endpoint, it) }
            }

            else -> {
                error("Unexpected packet in receiveMediaPacket.")
            }
        }
    }

    private suspend fun receiveGamePacket(
        endpoint: String,
        packet: CanvasWireMessage,
    ) {
        when (packet) {
            is CanvasGameRequest -> {
                require(context().isHost)
                require(state.value.ready) { "Wait for the huddle's recovery quorum before playing." }
                // Canonical relay boundary maps any rejected operation/transfer to existing error state; cancellation is rethrown.
                @Suppress("TooGenericExceptionCaught")
                try {
                    games.action(context().members.getValue(endpoint).id, packet)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    send(
                        endpoint,
                        CanvasErrorResponse(
                            context().activityId,
                            "",
                            error.message?.take(MAX_REJECTION_LENGTH) ?: "This game action was rejected.",
                            refreshRequired = false,
                        ),
                    )
                }
            }

            is CanvasGameResponse -> {
                requireHost(endpoint)
                games.recovery.acceptProjection(CanvasDocumentCodec.decodeProjection(packet.projection))
            }

            is CanvasGameDeltaResponse -> {
                requireHost(endpoint)
                games.recovery.acceptDelta(packet)
            }

            else -> {
                error("Unexpected packet in receiveGamePacket.")
            }
        }
    }

    private suspend fun receivePreviewRequest(
        endpoint: String,
        packet: CanvasPreviewRequest,
    ) {
        require(context().isHost)
        val actor = context().members.getValue(endpoint).id
        try {
            val ink = packet.ink ?: return
            val withinBudget = NearbyProtocol.encode(packet).size <= CanvasInkPreviewCodec.MAX_BYTES
            if (withinBudget && validateInkScope(endpoint, actor, ink)) {
                validatePreviewActor(actor, packet.gameId, packet.element == null)
                if (transients.previews.acceptScopedPreview(actor, packet.element, packet.gameId, ink)) {
                    relayPreview(endpoint, actor, packet, ink)
                }
            }
        } catch (error: IllegalArgumentException) {
            send(
                endpoint,
                CanvasErrorResponse(
                    context().activityId,
                    "",
                    error.message?.take(MAX_REJECTION_LENGTH) ?: "This preview was rejected.",
                    refreshRequired = false,
                ),
            )
        }
    }

    private suspend fun relayPreview(
        endpoint: String,
        actor: String,
        packet: CanvasPreviewRequest,
        ink: CanvasInkEnvelope,
    ) {
        val encoded =
            if (packet.element == null) {
                null
            } else {
                transients.previews.previewElement(actor, packet.gameId, ink.gestureId)?.let {
                    CanvasInkPreviewCodec.encode(it, ink.scope.documentId)
                }
            }
        val response = CanvasPreviewResponse(context().activityId, actor, encoded, packet.gameId, ink)
        val relay = relayInk
        if (relay == null) broadcast(response, endpoint) else relay(endpoint, response)
    }

    private fun receivePreviewResponse(
        endpoint: String,
        packet: CanvasPreviewResponse,
    ) {
        requireHost(endpoint)
        val ink = packet.ink ?: return
        if (NearbyProtocol.encode(packet).size > CanvasInkPreviewCodec.MAX_BYTES) return
        if (packet.personId != context().selfId && validateInkScope(endpoint, packet.personId, ink)) {
            transients.previews.acceptScopedPreview(packet.personId, packet.element, packet.gameId, ink)
        }
    }
}

private const val MAX_REJECTION_LENGTH = 180
private const val MAX_ERROR_LENGTH = 200
