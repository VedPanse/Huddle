package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.flow.MutableStateFlow

/** Process-local public nonces scope ink to a private, current admission without exposing its credential. */
internal class CanvasInkSession {
    private data class Peer(val actor: String, val incarnation: Long, val token: String)
    private data class Binding(val authority: String = "", val self: String = "", val peers: Map<String, Peer> = emptyMap())
    private val binding = MutableStateFlow(Binding())

    fun clear() { binding.value = Binding() }

    fun host(members: Map<String, Participant>, incarnations: Map<String, Long>) {
        val previous = binding.value
        val peers = members.mapValues { (endpoint, person) ->
            val incarnation = incarnations[endpoint] ?: 0L
            previous.peers[endpoint]?.takeIf { it.actor == person.id && it.incarnation == incarnation }
                ?: Peer(person.id, incarnation, token())
        }
        binding.value = Binding(previous.authority.ifEmpty(::token), previous.self.ifEmpty(::token), peers)
    }

    fun metadata(endpoint: String): Pair<String, String> = binding.value.let { it.authority to it.peers.getValue(endpoint).token }

    fun accept(metadata: CanvasSnapshotMetadataResponse) {
        require(validToken(metadata.inkAuthority) && validToken(metadata.inkConnection)) { "Refresh this huddle's ink session." }
        binding.value = Binding(metadata.inkAuthority, metadata.inkConnection)
    }

    fun envelope(emission: CanvasInkEmission): CanvasInkEnvelope? {
        val session = binding.value
        if (session.authority.isEmpty() || session.self.isEmpty()) return null
        return CanvasInkEnvelope(
            CanvasInkScope(emission.documentId, emission.generation, session.authority, session.self, emission.turnIndex),
            emission.gestureId, emission.gestureOrdinal, emission.sequence, emission.phase.name.lowercase(),
        )
    }

    fun valid(room: CanvasRoomContext, endpoint: String, actor: String, ink: CanvasInkEnvelope): Boolean {
        val session = binding.value
        if (ink.scope.authorityToken != session.authority || session.authority.isEmpty()) return false
        if (ink.scope.turnIndex == null && ink.scope.generation != room.generation || !validToken(ink.scope.connectionToken)) return false
        return if (room.isHost) {
            val peer = session.peers[endpoint]
            peer != null && peer.actor == actor && peer.token == ink.scope.connectionToken
        } else {
            endpoint == room.hostEndpoint
        }
    }

    /** Host relay queues also retire ink from a sender whose admission has changed since enqueue. */
    fun outgoingCurrent(packet: CanvasWireMessage, selfId: String): Boolean {
        val ink = when (packet) {
            is CanvasPreviewRequest -> packet.ink
            is CanvasPreviewResponse -> packet.ink
            else -> return true
        } ?: return false
        val session = binding.value
        if (session.authority != ink.scope.authorityToken) return false
        val actor = (packet as? CanvasPreviewResponse)?.personId ?: selfId
        return if (actor == selfId) session.self == ink.scope.connectionToken
        else session.peers.values.any { it.actor == actor && it.token == ink.scope.connectionToken }
    }

    private fun validToken(value: String): Boolean = value.length == 32 && value.all { it in '0'..'9' || it in 'a'..'f' }
    private fun token(): String = uuid4().toString().replace("-", "")
}
