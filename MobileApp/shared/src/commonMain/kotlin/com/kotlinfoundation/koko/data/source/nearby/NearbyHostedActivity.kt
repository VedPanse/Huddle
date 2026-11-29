package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.response.drawing.BoardClearedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantsChangedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.StrokeUpdatedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.asResponse
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits

/** Host-only authority. Public connections never appear in this activity until explicit admission. */
internal class NearbyHostedActivity(
    private var owner: PeerProfile,
) {
    val id: String = uuid4().toString()
    var board: DrawingBoard = DrawingBoard()
        private set
    private val admitted = linkedMapOf<String, PeerProfile>()
    private val credentials = linkedMapOf<String, String>()
    val endpoints: Set<String> get() = admitted.keys.toSet()
    val hasGuests: Boolean get() = admitted.isNotEmpty()

    fun admit(
        endpointId: String,
        profile: PeerProfile,
    ) {
        require(profile.id != owner.id) { "The host is already in this room." }
        require(admitted.none { it.key != endpointId && it.value.id == profile.id }) { "This person is already connected." }
        require(endpointId in admitted || admitted.size < NearbyLimits.MAX_PARTICIPANTS - 1) { "This room already has eight people." }
        if (profile.id !in credentials) {
            while (credentials.size >= NearbyLimits.MAX_PARTICIPANTS - 1) {
                val inactive =
                    credentials.keys.firstOrNull { id -> admitted.values.none { it.id == id } }
                        ?: error("This room already has eight people.")
                credentials.remove(inactive)
            }
            credentials[profile.id] = uuid4().toString().replace("-", "")
        }
        admitted[endpointId] = profile
    }

    fun resume(
        endpointId: String,
        profile: PeerProfile,
        credential: String,
    ) {
        require(credential.length == 32 && credentials[profile.id] == credential) { "This person needs a new activity invitation." }
        admit(endpointId, profile)
    }

    fun remove(
        endpointId: String,
        revoke: Boolean,
    ): Boolean {
        val removed = admitted.remove(endpointId) ?: return false
        if (revoke) credentials.remove(removed.id)
        return true
    }

    fun updateProfile(
        endpointId: String,
        profile: PeerProfile,
    ) {
        val previous = admitted[endpointId] ?: return
        require(previous.id == profile.id)
        admitted[endpointId] = profile
    }

    fun updateOwner(profile: PeerProfile) {
        require(owner.id == profile.id)
        owner = profile
    }

    fun update(
        endpointId: String,
        request: ActivityStrokeRequest,
    ): ActivityHostResponse? {
        require(request.activityId == id) { "This drawing activity has ended." }
        val profile = requireNotNull(admitted[endpointId]) { "Accept an activity invitation before drawing." }
        return update(request.stroke.asDomain(profile.id), request.generation)
    }

    fun updateOwn(
        stroke: DrawingStroke,
        generation: Long,
    ): ActivityHostResponse? {
        require(stroke.authorId == owner.id) { "You can only send your own strokes." }
        return update(stroke, generation)
    }

    private fun update(
        stroke: DrawingStroke,
        generation: Long,
    ): ActivityHostResponse? {
        require(generation == board.generation) { "The canvas was cleared. Start a new stroke." }
        val next = board.update(stroke)
        if (next === board) return null
        ensureSnapshotFits(next)
        board = next
        return ActivityHostResponse(id, StrokeUpdatedResponse(next.revision, stroke.asResponse(), next.generation))
    }

    fun clear(): ActivityHostResponse {
        board = board.clear()
        return ActivityHostResponse(id, BoardClearedResponse(board.revision, board.generation))
    }

    fun snapshot(endpointId: String): ActivityHostResponse {
        val participant = requireNotNull(admitted[endpointId])
        return ActivityHostResponse(id, snapshotBody(), requireNotNull(credentials[participant.id]))
    }

    fun members(): ActivityHostResponse = ActivityHostResponse(id, ParticipantsChangedResponse(participants().map { it.asResponse() }))

    fun asRoomState(): DrawingRoomState =
        DrawingRoomState(
            status = RoomConnectionStatus.CONNECTED,
            board = board,
            participants = participants(),
            participantId = owner.id,
            isHost = true,
        )

    private fun participants(): List<Participant> =
        listOf(Participant(owner.id, owner.displayName)) + admitted.values.map { Participant(it.id, it.displayName) }

    private fun snapshotBody(value: DrawingBoard = board): RoomSnapshotResponse =
        RoomSnapshotResponse(
            id,
            value.asResponse(),
            participants().map {
                it.asResponse()
            },
        )

    private fun ensureSnapshotFits(value: DrawingBoard) {
        require(NearbyProtocol.encode(ActivityHostResponse(id, snapshotBody(value))).size <= DrawingProtocol.MAX_FRAME_BYTES - 4096) {
            "This canvas is full. The host can clear it to make room for more drawing."
        }
    }
}
