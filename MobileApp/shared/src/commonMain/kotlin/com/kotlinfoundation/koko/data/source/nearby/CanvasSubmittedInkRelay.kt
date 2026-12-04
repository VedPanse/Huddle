package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.requireCanvasId

/** Bridges pen-up to canonical publication. Outlines are never applied, saved, or voted on. */
internal class CanvasSubmittedInkRelay(
    private val context: () -> CanvasRoomContext,
    private val host: () -> CanvasHost?,
    private val session: CanvasInkSession,
    private val transients: CanvasRoomTransients,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
) {
    suspend fun confirmSupport(
        endpoint: String,
        stream: String,
    ) {
        sendOptional(endpoint, CanvasInkReadyRequest(context().activityId, stream, textMessages = session.clientMessagingStream() != null))
    }

    suspend fun sendOperation(
        endpoint: String,
        operation: CanvasOperation,
        requestAck: Boolean,
    ) {
        val room = context()
        val stream = session.clientSubmissionStream()
        val payload = CanvasDocumentCodec.encodeOperation(operation)
        // Queue ownership comes first. Its small outline can then pass the full geometry between radio frames.
        val element = (operation.command as? CanvasCommand.Add)?.element
        val compact = stream != null && element?.content is CanvasContent.Ink
        send(endpoint, CanvasOperationRequest(room.activityId, payload, requestAck, compactInk = compact))
        if (!compact || stream == null || element == null) return
        val outline = encodeOutline(operation, element.copy(authorId = room.selfId, version = 1)) ?: return
        val scope = CanvasSubmittedInkScope(room.activityId, room.selfId, stream, operation.generation, origin = true)
        sendOptional(endpoint, CanvasOperationRequest(room.activityId, outline, submittedInk = scope, compactInk = true))
    }

    suspend fun submitted(
        operation: CanvasOperation,
        actor: String,
    ) {
        val outline = prepareSubmitted(operation, actor) ?: return
        relay(actor, outline, withdrawn = false)
    }

    private suspend fun prepareSubmitted(
        operation: CanvasOperation,
        actor: String,
    ): String? {
        val authority = host() ?: return null
        val previous = transients.submitted.submittedOutline(operation.id, actor)
        val element = authority.submittedInk(operation, actor)
        if (previous != null && previous.id != element?.id) withdraw(operation.id, actor)
        val offered = element != null && transients.submitted.submitInk(operation.id, element)
        return if (!offered || context().members.values.none { it.id != actor }) {
            null
        } else {
            CanvasInkPreviewCodec.sample(requireNotNull(element))?.takeUnless { it == previous }?.let { encodeSample(operation, it) }
        }
    }

    suspend fun withdraw(
        operationId: String,
        actor: String,
    ) {
        if (transients.submitted.withdrawInk(operationId, actor)) relay(actor, operationId, withdrawn = true)
    }

    suspend fun withdrawActor(actor: String) {
        for (id in transients.submitted.submittedBy(actor)) withdraw(id, actor)
    }

    /** Origin and host-relay packets follow distinct admission checks under the same bridge lock. */
    inner class IncomingOutlines internal constructor() {
        suspend fun receive(
            endpoint: String,
            packet: CanvasOperationRequest,
            scope: CanvasSubmittedInkScope,
        ) {
            val room = context()
            if (packet.requestAck || scope.documentId != room.activityId || scope.generation != room.generation) return
            if (scope.origin) receiveOrigin(room, endpoint, packet, scope) else receiveRelay(room, endpoint, packet, scope)
        }

        private suspend fun receiveOrigin(
            room: CanvasRoomContext,
            endpoint: String,
            packet: CanvasOperationRequest,
            scope: CanvasSubmittedInkScope,
        ) {
            require(room.isHost) { "Only the host can receive a submitted stroke from its author." }
            val actor = room.members[endpoint]?.id
            if (actor == null || scope.withdrawn || actor != scope.authorId) return
            session.peers.confirmSupport(endpoint, scope.streamId)
            if (scope.streamId != session.peers.submissionStream(endpoint)) return
            val operation = decodeOutline(packet, scope)
            val element = operation?.let { host()?.submittedInk(it, actor) }
            if (operation != null && element != null && transients.submitted.submitInk(operation.id, element, outlineOnly = true)) {
                encodeSample(operation, element)?.let { relay(actor, it, withdrawn = false) }
            }
        }

        private fun receiveRelay(
            room: CanvasRoomContext,
            endpoint: String,
            packet: CanvasOperationRequest,
            scope: CanvasSubmittedInkScope,
        ) {
            require(!room.isHost && endpoint == room.hostEndpoint) { "Only the current host can relay submitted ink." }
            if (!session.acceptsSubmission(scope.streamId) || scope.authorId == room.selfId) return
            requireCanvasId(scope.authorId)
            if (scope.withdrawn) {
                requireCanvasId(packet.operation)
                transients.submitted.withdrawInk(packet.operation, scope.authorId)
            } else {
                decodeOutline(packet, scope)?.let { operation ->
                    val element = (operation.command as CanvasCommand.Add).element
                    transients.submitted.submitInk(operation.id, element, outlineOnly = true)
                }
            }
        }

        private fun decodeOutline(
            packet: CanvasOperationRequest,
            scope: CanvasSubmittedInkScope,
        ): CanvasOperation? {
            if (packet.operation.length > CanvasInkPreviewCodec.MAX_BYTES ||
                packet.operation.encodeToByteArray().size > CanvasInkPreviewCodec.MAX_BYTES
            ) {
                return null
            }
            val operation = CanvasDocumentCodec.decodeOperation(packet.operation)
            val element = (operation.command as? CanvasCommand.Add)?.element
            val ink = element?.content as? CanvasContent.Ink
            val boundedInk = ink != null && ink.breaks.isEmpty() && ink.points.size <= CanvasInkPreviewCodec.MAX_POINTS
            return operation.takeIf {
                it.generation == scope.generation && element?.authorId == scope.authorId && boundedInk
            }
        }
    }

    val incoming = IncomingOutlines()

    private fun encodeOutline(
        operation: CanvasOperation,
        element: CanvasElement,
    ): String? {
        val sampled = CanvasInkPreviewCodec.sample(element) ?: return null
        return encodeSample(operation, sampled)
    }

    private fun encodeSample(
        operation: CanvasOperation,
        sampled: CanvasElement,
    ): String? =
        CanvasDocumentCodec
            .encodeOperation(operation.copy(command = CanvasCommand.Add(sampled)))
            .takeIf { it.encodeToByteArray().size <= CanvasInkPreviewCodec.MAX_BYTES }

    private suspend fun relay(
        actor: String,
        payload: String,
        withdrawn: Boolean,
    ) {
        val room = context()
        for ((endpoint, peer) in room.members) {
            val stream = if (peer.id == actor) null else session.peers.submissionStream(endpoint)
            if (stream != null) {
                val scope = CanvasSubmittedInkScope(room.activityId, actor, stream, room.generation, withdrawn)
                sendOptional(endpoint, CanvasOperationRequest(room.activityId, payload, submittedInk = scope, compactInk = true))
            }
        }
    }

    private suspend fun sendOptional(
        endpoint: String,
        packet: CanvasWireMessage,
    ) = canvasBestEffortDelivery { send(endpoint, packet) }
}
