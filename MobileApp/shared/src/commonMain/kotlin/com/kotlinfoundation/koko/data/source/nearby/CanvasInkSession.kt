package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.flow.MutableStateFlow

private const val AUTHORITY_VERSION_INDEX = 12
private const val AUTHORITY_VERSION = '8'
private const val INK_TOKEN_TEXT_LENGTH = 32

/** Process-local public nonces scope ink to a private, current admission without exposing its credential. */
internal class CanvasInkSession {
    private data class Peer(
        val actor: String,
        val incarnation: Long,
        val token: String,
        val submittedInk: Boolean = false,
        val messaging: Boolean = false,
    )

    private data class Binding(
        val authority: String = "",
        val self: String = "",
        val peers: Map<String, Peer> = emptyMap(),
    )

    private val binding = MutableStateFlow(Binding())

    fun clear() {
        binding.value = Binding()
    }

    // Earlier HDL12 authorities always used UUIDv4. UUIDv8 advertises this optional ink encoding
    // without adding a field to the strictly decoded legacy snapshot. Admission is checked separately.
    fun clientSubmissionStream(): String? =
        binding.value.takeIf { it.authority.getOrNull(AUTHORITY_VERSION_INDEX) == AUTHORITY_VERSION }?.self

    fun clientMessagingStream(): String? = binding.value.self.takeIf { it.isNotEmpty() }

    fun acceptsSubmission(streamId: String): Boolean = streamId.isNotEmpty() && streamId == binding.value.self

    fun accept(metadata: CanvasSnapshotMetadataResponse): Boolean {
        require(validToken(metadata.inkAuthority) && validToken(metadata.inkConnection)) { "Refresh this huddle's ink session." }
        val previous = binding.value
        binding.value = Binding(metadata.inkAuthority, metadata.inkConnection)
        return previous.authority != metadata.inkAuthority || previous.self != metadata.inkConnection
    }

    fun envelope(emission: CanvasInkEmission): CanvasInkEnvelope? {
        val session = binding.value
        if (session.authority.isEmpty() || session.self.isEmpty()) return null
        return CanvasInkEnvelope(
            CanvasInkScope(emission.documentId, emission.generation, session.authority, session.self, emission.turnIndex),
            emission.gestureId,
            emission.gestureOrdinal,
            emission.sequence,
            emission.phase.name.lowercase(),
            emission.finishSequence,
        )
    }

    fun valid(
        room: CanvasRoomContext,
        endpoint: String,
        actor: String,
        ink: CanvasInkEnvelope,
    ): Boolean {
        val session = binding.value
        val currentAuthority = ink.scope.authorityToken == session.authority && session.authority.isNotEmpty()
        val currentGeneration = ink.scope.turnIndex != null || ink.scope.generation == room.generation
        if (!currentAuthority || !currentGeneration || !validToken(ink.scope.connectionToken)) return false
        return if (room.isHost) {
            val peer = session.peers[endpoint]
            peer != null && peer.actor == actor && peer.token == ink.scope.connectionToken
        } else {
            endpoint == room.hostEndpoint
        }
    }

    /** Host relay queues also retire ink from a sender whose admission has changed since enqueue. */
    fun outgoingCurrent(
        packet: CanvasWireMessage,
        selfId: String,
    ): Boolean {
        val isPreview = packet is CanvasPreviewRequest || packet is CanvasPreviewResponse
        val ink = packet.scopedInk
        val session = binding.value
        return when {
            !isPreview -> {
                true
            }

            ink == null || session.authority != ink.scope.authorityToken -> {
                false
            }

            else -> {
                val actor = (packet as? CanvasPreviewResponse)?.personId ?: selfId
                if (actor == selfId) {
                    session.self == ink.scope.connectionToken
                } else {
                    session.peers.values.any { it.actor == actor && it.token == ink.scope.connectionToken }
                }
            }
        }
    }

    /** Host-side peer incarnation, capability negotiation and stream metadata share one binding. */
    inner class PeerBindings internal constructor() {
        fun host(
            members: Map<String, Participant>,
            incarnations: Map<String, Long>,
        ): Set<String> {
            val previous = binding.value
            val peers =
                members.mapValues { (endpoint, person) ->
                    val incarnation = incarnations[endpoint] ?: 0L
                    previous.peers[endpoint]?.takeIf { it.actor == person.id && it.incarnation == incarnation }
                        ?: Peer(person.id, incarnation, token())
                }
            binding.value =
                Binding(
                    previous.authority.ifEmpty {
                        token().replaceRange(AUTHORITY_VERSION_INDEX, AUTHORITY_VERSION_INDEX + 1, AUTHORITY_VERSION.toString())
                    },
                    previous.self.ifEmpty(::token),
                    peers,
                )
            return previous.peers
                .filter { (endpoint, peer) -> peers[endpoint] != peer }
                .values
                .mapTo(mutableSetOf()) { it.actor }
        }

        fun forget(endpoint: String) {
            val current = binding.value
            binding.value = current.copy(peers = current.peers - endpoint)
        }

        fun metadata(endpoint: String): Pair<String, String> = binding.value.let { it.authority to it.peers.getValue(endpoint).token }

        fun messagingStream(endpoint: String): String? =
            binding.value.peers[endpoint]
                ?.takeIf { it.messaging }
                ?.token

        fun confirmSupport(
            endpoint: String,
            stream: String,
            messaging: Boolean = false,
        ) {
            val current = binding.value
            val peer = current.peers[endpoint] ?: return
            val newlySupportsMessaging = messaging && !peer.messaging
            if (peer.token == stream && (!peer.submittedInk || newlySupportsMessaging)) {
                val confirmed = peer.copy(submittedInk = true, messaging = peer.messaging || messaging)
                binding.value = current.copy(peers = current.peers + (endpoint to confirmed))
            }
        }

        fun submissionStream(endpoint: String): String? =
            binding.value.peers[endpoint]
                ?.takeIf { it.submittedInk }
                ?.token
    }

    val peers = PeerBindings()

    private fun validToken(value: String): Boolean = value.length == INK_TOKEN_TEXT_LENGTH && value.all { it in '0'..'9' || it in 'a'..'f' }

    private fun token(): String = uuid4().toString().replace("-", "")
}
