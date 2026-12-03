package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityHostResponse
import com.kotlinfoundation.koko.data.source.nearby.asActivityPhase
import com.kotlinfoundation.koko.data.source.remote.response.drawing.BoardClearedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantsChangedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomErrorResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ServerMessageResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.StrokeUpdatedResponse
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson

/** Binds client admission and resume credentials to one host identity and native endpoint. */
internal class NearbyClientActivity(
    val id: String,
    val hostProfileId: String,
    var hostEndpoint: String,
) {
    var phase = NearbyActivityPhase.WAITING
        private set
    val presentation: NearbyActivityState get() = NearbyActivityState(id, hostProfileId, phase)
    var credential: String = ""
        private set
    var awaitingSnapshot: Boolean = true
        private set
    var awaitingRecoveryConfiguration: Boolean = false
        private set

    /** A control-only acknowledgement extends the bounded wait once and grants no canvas access. */
    fun recoveryPending(): Boolean {
        if (awaitingRecoveryConfiguration || !awaitingSnapshot || credential.isNotEmpty()) return false
        awaitingRecoveryConfiguration = true
        return true
    }

    fun awaitSnapshot() {
        awaitingSnapshot = true
    }

    fun requireHost(
        person: NearbyPerson,
        activityId: String,
    ) {
        require(activityId == id && person.profile.id == hostProfileId && person.endpointId == hostEndpoint) {
            "Only the admitted host can update this drawing activity."
        }
    }

    /** Accepts only a requested snapshot that admits both this person and the bound host. */
    fun acceptSnapshot(
        update: ActivityHostResponse,
        snapshot: RoomSnapshotResponse,
        selfId: String,
    ): DrawingRoomState {
        require(awaitingSnapshot && snapshot.roomId == id) { "An activity snapshot was not requested." }
        require(
            update.resumeCredential.length == RESUME_CREDENTIAL_LENGTH && update.resumeCredential.all { it in '0'..'9' || it in 'a'..'f' },
        ) {
            "Invalid activity resume credential."
        }
        val participants = validateMembers(snapshot.participants.map { it.asDomain() }, selfId)
        val snapshotPhase = requireNotNull(update.phase) { "The activity snapshot has no phase." }.asActivityPhase()
        val board = snapshot.board.asDomain()
        require(snapshotPhase == NearbyActivityPhase.CANVAS || board.strokes.isEmpty()) { "A waiting studio cannot contain a canvas." }
        if (snapshotPhase == NearbyActivityPhase.CANVAS) phase = snapshotPhase
        credential = update.resumeCredential
        awaitingSnapshot = false
        return DrawingRoomState(
            status = RoomConnectionStatus.CONNECTED,
            board = board,
            participants = participants,
            participantId = selfId,
        )
    }

    /** Returns true only for the one forward transition of this admitted activity. */
    fun openCanvas(): Boolean {
        require(credential.isNotEmpty() && !awaitingSnapshot) { "Complete activity admission before opening its canvas." }
        if (phase == NearbyActivityPhase.CANVAS) return false
        phase = NearbyActivityPhase.CANVAS
        return true
    }

    /** Applies host changes after the repository verifies the sender and handles initial admission. */
    fun applyChange(
        message: ServerMessageResponse,
        room: DrawingRoomState,
        selfId: String,
    ): DrawingRoomState =
        when (message) {
            is StrokeUpdatedResponse -> {
                require(phase == NearbyActivityPhase.CANVAS) { "Wait for the host to choose a canvas." }
                require(room.status == RoomConnectionStatus.CONNECTED) { "Refresh the activity snapshot first." }
                room.copy(
                    board = room.board.applyRemoteStroke(message.revision, message.stroke.asDomain(), message.generation),
                    error = null,
                )
            }

            is BoardClearedResponse -> {
                require(phase == NearbyActivityPhase.CANVAS) { "Wait for the host to choose a canvas." }
                room.copy(
                    board = room.board.applyRemoteClear(message.revision, message.generation),
                    error = null,
                )
            }

            is ParticipantsChangedResponse -> {
                room.copy(
                    participants = validateMembers(message.participants.map { it.asDomain() }, selfId),
                )
            }

            is RoomErrorResponse -> {
                room.copy(error = message.message.take(MAX_ERROR_LENGTH))
            }

            is RoomSnapshotResponse -> {
                error("Activity snapshots must complete admission before applying further changes.")
            }
        }

    private fun validateMembers(
        members: List<Participant>,
        selfId: String,
    ): List<Participant> {
        require(members.size in 2..NearbyLimits.MAX_PARTICIPANTS && members.map { it.id }.distinct().size == members.size) {
            "Invalid activity participants."
        }
        require(members.any { it.id == selfId } && members.any { it.id == hostProfileId }) {
            "This activity has not admitted this person."
        }
        return members
    }

    companion object {
        /** A granted successor credential still requires its new host's admission snapshot. */
        fun fromHandoff(
            id: String,
            hostProfileId: String,
            endpoint: String,
            credential: String,
        ): NearbyClientActivity {
            requireHandoffCredential(credential)
            return NearbyClientActivity(id, hostProfileId, endpoint).also { it.credential = credential }
        }
    }
}

private const val RESUME_CREDENTIAL_LENGTH = 32
private const val MAX_ERROR_LENGTH = 200
