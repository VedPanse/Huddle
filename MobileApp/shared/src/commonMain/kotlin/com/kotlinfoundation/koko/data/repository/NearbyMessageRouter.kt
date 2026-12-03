package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityAdmissionPendingResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityAnswerRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityEndedResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityHostResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityInviteRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityLeaveRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityPhaseResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityResumeRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityStrokeRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffMessage
import com.kotlinfoundation.koko.data.source.nearby.InvitationCancelledResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileResponse
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson

/** Routes profile-first envelopes to typed handlers; callers hold the repository's operation lock. */
internal class NearbyMessageRouter(
    private val directory: NearbyPeerDirectory,
    private val publicProfile: suspend (String, PeerProfile) -> Unit,
    private val invitation: suspend (NearbyPerson, ActivityInviteRequest) -> Unit,
    private val answer: suspend (String, ActivityAnswerRequest) -> Unit,
    private val cancelInvitation: suspend (String, InvitationCancelledResponse) -> Unit,
    private val resume: suspend (NearbyPerson, ActivityResumeRequest) -> Unit,
    private val hostStroke: suspend (String, ActivityStrokeRequest) -> Unit,
    private val hostUpdate: suspend (NearbyPerson, ActivityHostResponse) -> Unit,
    private val phase: suspend (NearbyPerson, ActivityPhaseResponse) -> Unit,
    private val guestLeft: suspend (String, ActivityLeaveRequest) -> Unit,
    private val hostEnded: suspend (NearbyPerson, ActivityEndedResponse) -> Unit,
    private val canvas: suspend (String, CanvasWireMessage) -> Unit,
    private val handoff: suspend (NearbyPerson, HostHandoffMessage) -> Unit,
    private val recovery: suspend (NearbyPerson, NearbyCrashRecoveryMessage) -> Unit = { _, _ -> },
    private val admissionPending: suspend (NearbyPerson, ActivityAdmissionPendingResponse) -> Unit = { _, _ -> },
) {
    suspend fun receive(
        endpointId: String,
        message: NearbyMessage,
    ) {
        if (message is PublicProfileResponse) {
            publicProfile(endpointId, message.profile.asDomain())
            return
        }
        val person = requireNotNull(directory[endpointId]) { "A public profile must be exchanged first." }
        when (message) {
            is CanvasWireMessage -> canvas(endpointId, message)
            is HostHandoffMessage -> handoff(person, message)
            is NearbyCrashRecoveryMessage -> recovery(person, message)
            is ActivityAdmissionPendingResponse -> admissionPending(person, message)
            else -> receiveActivity(endpointId, person, message)
        }
    }

    private suspend fun receiveActivity(
        endpointId: String,
        person: NearbyPerson,
        message: NearbyMessage,
    ) {
        when (message) {
            is ActivityInviteRequest -> invitation(person, message)
            is ActivityAnswerRequest -> answer(endpointId, message)
            is InvitationCancelledResponse -> cancelInvitation(endpointId, message)
            is ActivityResumeRequest -> resume(person, message)
            is ActivityStrokeRequest -> hostStroke(endpointId, message)
            is ActivityHostResponse -> hostUpdate(person, message)
            is ActivityPhaseResponse -> phase(person, message)
            is ActivityLeaveRequest -> guestLeft(endpointId, message)
            is ActivityEndedResponse -> hostEnded(person, message)
            is PublicProfileResponse -> Unit
            else -> error("Only activity admission and drawing packets belong to this handler.")
        }
    }
}
