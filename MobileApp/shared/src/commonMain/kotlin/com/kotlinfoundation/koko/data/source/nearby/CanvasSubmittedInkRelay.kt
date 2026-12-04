package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.requireCanvasId
import kotlinx.coroutines.CancellationException

/** Bridges pen-up to canonical publication. Outlines are never applied, saved, or voted on. */
internal class CanvasSubmittedInkRelay(
    private val context: () -> CanvasRoomContext,
    private val host: () -> CanvasHost?,
    private val session: CanvasInkSession,
    private val transients: CanvasRoomTransients,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
) {
    suspend fun confirmSupport(endpoint: String, stream: String) {
        sendOptional(endpoint, CanvasInkReadyRequest(context().activityId, stream, textMessages = session.clientMessagingStream() != null))
    }

    suspend fun sendOperation(endpoint: String, operation: CanvasOperation, requestAck: Boolean) {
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

    suspend fun submitted(operation: CanvasOperation, actor: String) {
        val authority = host() ?: return
        val previous = transients.submittedOutline(operation.id, actor)
        val element = authority.submittedInk(operation, actor)
        if (previous != null && previous.id != element?.id) withdraw(operation.id, actor)
        if (element == null) return
        if (!transients.submitInk(operation.id, element)) return
        if (context().members.values.none { it.id != actor }) return
        val sampled = CanvasInkPreviewCodec.sample(element) ?: return
        if (sampled == previous) return
        val outline = encodeSample(operation, sampled) ?: return
        relay(actor, outline, withdrawn = false)
    }

    suspend fun withdraw(operationId: String, actor: String) {
        if (transients.withdrawInk(operationId, actor)) relay(actor, operationId, withdrawn = true)
    }

    suspend fun withdrawActor(actor: String) {
        for (id in transients.submittedBy(actor)) withdraw(id, actor)
    }

    suspend fun receive(endpoint: String, packet: CanvasOperationRequest, scope: CanvasSubmittedInkScope) {
        val room = context()
        if (packet.requestAck || scope.documentId != room.activityId || scope.generation != room.generation) return
        if (scope.origin) {
            require(room.isHost) { "Only the host can receive a submitted stroke from its author." }
            val actor = room.members[endpoint]?.id ?: return
            if (scope.withdrawn || actor != scope.authorId) return
            session.confirmSupport(endpoint, scope.streamId)
            if (scope.streamId != session.submissionStream(endpoint)) return
            val operation = decodeOutline(packet, scope) ?: return
            val element = host()?.submittedInk(operation, actor) ?: return
            if (transients.submitInk(operation.id, element, outlineOnly = true)) {
                val payload = encodeSample(operation, element) ?: return
                relay(actor, payload, withdrawn = false)
            }
        } else {
            require(!room.isHost && endpoint == room.hostEndpoint) { "Only the current host can relay submitted ink." }
            if (!session.acceptsSubmission(scope.streamId) || scope.authorId == room.selfId) return
            requireCanvasId(scope.authorId)
            if (scope.withdrawn) {
                requireCanvasId(packet.operation)
                transients.withdrawInk(packet.operation, scope.authorId)
            } else {
                val operation = decodeOutline(packet, scope) ?: return
                val element = (operation.command as CanvasCommand.Add).element
                transients.submitInk(operation.id, element, outlineOnly = true)
            }
        }
    }

    private fun decodeOutline(packet: CanvasOperationRequest, scope: CanvasSubmittedInkScope): CanvasOperation? {
        if (packet.operation.length > CanvasInkPreviewCodec.MAX_BYTES ||
            packet.operation.encodeToByteArray().size > CanvasInkPreviewCodec.MAX_BYTES
        ) return null
        val operation = CanvasDocumentCodec.decodeOperation(packet.operation)
        val element = (operation.command as? CanvasCommand.Add)?.element ?: return null
        val ink = element.content as? CanvasContent.Ink ?: return null
        return operation.takeIf {
            it.generation == scope.generation && element.authorId == scope.authorId &&
                ink.breaks.isEmpty() && ink.points.size <= CanvasInkPreviewCodec.MAX_POINTS
        }
    }

    private fun encodeOutline(operation: CanvasOperation, element: CanvasElement): String? {
        val sampled = CanvasInkPreviewCodec.sample(element) ?: return null
        return encodeSample(operation, sampled)
    }

    private fun encodeSample(operation: CanvasOperation, sampled: CanvasElement): String? =
        CanvasDocumentCodec.encodeOperation(operation.copy(command = CanvasCommand.Add(sampled)))
            .takeIf { it.encodeToByteArray().size <= CanvasInkPreviewCodec.MAX_BYTES }

    private suspend fun relay(actor: String, payload: String, withdrawn: Boolean) {
        val room = context()
        for ((endpoint, peer) in room.members) {
            if (peer.id == actor) continue
            val stream = session.submissionStream(endpoint) ?: continue
            val scope = CanvasSubmittedInkScope(room.activityId, actor, stream, room.generation, withdrawn)
            sendOptional(endpoint, CanvasOperationRequest(room.activityId, payload, submittedInk = scope, compactInk = true))
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun sendOptional(endpoint: String, packet: CanvasWireMessage) {
        try {
            send(endpoint, packet)
        } catch (error: Exception) {
            // Radio or queue failure for a display hint cannot reject the separately queued operation.
            if (error is CancellationException) throw error
        }
    }
}
