package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import kotlinx.coroutines.CoroutineScope

/** Outgoing ink geometry, terminal fences and relay cadence share the bridge's serialized admission context. */
internal class CanvasInkDelivery(
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long,
    private val context: () -> CanvasRoomContext,
    private val state: () -> CanvasLiveState,
    private val session: CanvasInkSession,
    private val transients: CanvasRoomTransients,
    private val dispatch: CanvasInkDispatch,
) {
    private data class Relay(
        val endpoint: String,
        val packet: CanvasPreviewResponse,
    )

    private val relays = linkedMapOf<Pair<String, String?>, CanvasInkCadence<Relay>>()
    private var legacyGesture: CanvasInkEmission? = null
    private var legacyOrdinal = 0L

    suspend fun preview(
        element: CanvasElement?,
        gameId: String?,
    ) {
        val previous = legacyGesture
        if (element == null && previous == null) return
        val fresh = element != null && previous?.gestureId != element.id
        if (fresh) legacyOrdinal++
        val document = if (gameId == null) state().document else state().gameDocuments[gameId] ?: return
        val emission =
            CanvasInkEmission(
                document.id,
                document.generation,
                element?.id ?: requireNotNull(previous).gestureId,
                if (fresh) legacyOrdinal else requireNotNull(previous).gestureOrdinal,
                if (fresh) 1 else requireNotNull(previous).sequence + 1,
                if (element == null) CanvasInkPhase.CANCELLED else CanvasInkPhase.UPDATE,
                element,
                gameId,
                gameId?.let { state().games[it]?.turnNumber },
            )
        legacyGesture = emission.takeIf { element != null }
        emit(emission)
    }

    suspend fun emit(emission: CanvasInkEmission) {
        if (context().activityId.isEmpty()) return
        val response = response(emission)
        if (response != null) {
            if (response.element != null) transients.presence.noteLocalInk()
            val room = context()
            if (room.isHost) {
                dispatch.broadcast(response, null)
            } else {
                room.hostEndpoint?.let {
                    dispatch.send(it, CanvasPreviewRequest(room.activityId, response.element, emission.gameId, response.ink))
                }
            }
        }
    }

    private fun response(emission: CanvasInkEmission): CanvasPreviewResponse? {
        matchingDocument(emission) ?: return null
        dispatch.validateActor(context().selfId, emission.gameId, emission.phase != CanvasInkPhase.UPDATE)
        return session.envelope(emission)?.let { envelope -> boundedResponse(emission, envelope) }
    }

    private fun matchingDocument(emission: CanvasInkEmission): CanvasDocument? {
        val current = state()
        val document = if (emission.gameId == null) current.document else current.gameDocuments[emission.gameId]
        val sameDocument = document != null && emission.documentId == document.id && emission.generation == document.generation
        val sameTurn = emission.gameId?.let { current.games[it]?.turnNumber == emission.turnIndex } != false
        return document.takeIf { sameDocument && sameTurn }
    }

    private fun boundedResponse(
        emission: CanvasInkEmission,
        ink: CanvasInkEnvelope,
    ): CanvasPreviewResponse? {
        require(emission.element == null || emission.element.content is CanvasContent.Ink) { "Only ink has a transient preview." }
        val encoded = emission.element?.let { CanvasInkPreviewCodec.encode(it, emission.documentId) }
        val room = context()
        val sample = CanvasPreviewResponse(room.activityId, room.selfId, encoded, emission.gameId, ink)
        val hasGeometry = emission.element == null || encoded != null
        return if (hasGeometry && NearbyProtocol.encode(sample).size <= CanvasInkPreviewCodec.MAX_BYTES) {
            sample
        } else {
            ink.finishSequence?.let { finish ->
                sample.copy(element = null, ink = ink.copy(phase = "finished", sequence = finish, finishSequence = null))
            }
        }
    }

    fun relay(
        except: String,
        packet: CanvasPreviewResponse,
    ) {
        val key = packet.personId to packet.gameId
        val ink = packet.ink ?: return
        if (key !in relays && relays.size >= MAX_INK_RELAYS) relays.remove(relays.keys.first())?.close()
        val cadence =
            relays.getOrPut(key) {
                CanvasInkCadence(
                    scope,
                    nowMillis,
                    sameGesture = { a, b ->
                        a.endpoint == b.endpoint && requireNotNull(a.packet.ink).sameGesture(requireNotNull(b.packet.ink))
                    },
                    seal = { sample, finish ->
                        (finish.packet.withFinishedOutline(sample.packet) as? CanvasPreviewResponse)?.let { finish.copy(packet = it) }
                    },
                ) { (source, latest) ->
                    dispatch.serialized {
                        if (outgoingCurrent(latest)) dispatch.broadcast(latest, source)
                    }
                }
            }
        val value = Relay(except, packet)
        if (ink.phase == "update") cadence.update(value) else cadence.finish(value, cancelled = ink.phase == "cancelled")
    }

    fun outgoingCurrent(
        packet: CanvasWireMessage,
        endpoint: String? = null,
    ): Boolean {
        val submitted = (packet as? CanvasOperationRequest)?.submittedInk
        if (submitted != null) return currentSubmission(submitted, endpoint)
        return session.outgoingCurrent(packet, context().selfId) &&
            when (packet) {
                is CanvasPreviewRequest -> currentPreview(packet.ink?.scope, packet.gameId)
                is CanvasPreviewResponse -> currentPreview(packet.ink?.scope, packet.gameId)
                else -> true
            }
    }

    private fun currentSubmission(
        submitted: CanvasSubmittedInkScope,
        endpoint: String?,
    ): Boolean {
        val room = context()
        val document = state().document
        val stream =
            if (submitted.origin && endpoint != null && endpoint == room.hostEndpoint) {
                session.clientSubmissionStream()
            } else {
                endpoint?.let(session.peers::submissionStream)
            }
        return submitted.streamId == stream && document.id == submitted.documentId && document.generation == submitted.generation
    }

    private fun currentPreview(
        scope: CanvasInkScope?,
        gameId: String?,
    ): Boolean {
        if (scope == null) return false
        val current = state()
        val document = if (gameId == null) current.document else current.gameDocuments[gameId]
        val sameDocument = document != null && scope.documentId == document.id && scope.generation == document.generation
        return sameDocument && (gameId == null || scope.turnIndex == current.games[gameId]?.turnNumber)
    }

    fun disconnected(actor: String) {
        relays.keys.filter { it.first == actor }.forEach { relays.remove(it)?.close() }
    }

    fun clear() {
        relays.values.forEach { it.close() }
        relays.clear()
        legacyGesture = null
        legacyOrdinal = 0
    }
}

/** Callbacks retain transport and lock ownership in the bridge; the ink owner never opens another scope. */
internal class CanvasInkDispatch(
    val send: suspend (String, CanvasWireMessage) -> Unit,
    val broadcast: suspend (CanvasWireMessage, String?) -> Unit,
    val validateActor: (String, String?, Boolean) -> Unit,
    val serialized: suspend (suspend () -> Unit) -> Unit,
)

private const val MAX_INK_RELAYS = 16
