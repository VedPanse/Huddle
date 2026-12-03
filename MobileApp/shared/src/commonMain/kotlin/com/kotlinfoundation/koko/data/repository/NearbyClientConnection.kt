package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityHostResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityPhaseResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityResumeRequest
import com.kotlinfoundation.koko.data.source.nearby.asActivityPhase
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomErrorResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Applies host-bound guest connection updates under the repository's operation lock.
 * Activities are supplied per call; the repository retains their lifetime and admission authority.
 */
internal class NearbyClientConnection(
    private val directory: NearbyPeerDirectory,
    private val canvas: NearbyCanvasConfiguration,
    private val admission: NearbyAdmissionWatchdog,
    private val roomState: MutableStateFlow<DrawingRoomState>,
    private val changed: () -> Unit,
    private val checkpoint: () -> Unit,
) {
    suspend fun reconnect(
        activity: NearbyClientActivity,
        ownProfile: () -> PeerProfile,
    ) {
        require(roomState.value.status == RoomConnectionStatus.DISCONNECTED) { "This activity is not disconnected." }
        require(activity.credential.isNotEmpty()) { "Ask this person for a new activity invitation." }
        val person = directory.people.firstOrNull { it.profile.id == activity.hostProfileId }
        activity.awaitSnapshot()
        if (person != null) {
            activity.hostEndpoint = person.endpointId
            roomState.update { it.copy(status = RoomConnectionStatus.CONNECTING, error = null) }
            directory.send(person.endpointId, ActivityResumeRequest(activity.id, activity.credential))
        } else {
            val endpoint =
                directory.announcedEndpoint(activity.hostProfileId)
                    ?: error("Bring the host nearby and refresh before reconnecting.")
            activity.hostEndpoint = endpoint
            roomState.update { it.copy(status = RoomConnectionStatus.CONNECTING, error = null) }
            directory.connect(endpoint, ownProfile())
        }
        admission.watch(activity)
    }

    suspend fun publicProfile(
        activity: NearbyClientActivity,
        endpointId: String,
        profileId: String,
    ) {
        if (activity.credential.isEmpty() || activity.hostProfileId != profileId) return
        if (roomState.value.status == RoomConnectionStatus.DISCONNECTED || activity.awaitingSnapshot) {
            activity.awaitSnapshot()
            activity.hostEndpoint = endpointId
            roomState.update { it.copy(status = RoomConnectionStatus.CONNECTING, error = null) }
            admission.watch(activity)
            directory.send(endpointId, ActivityResumeRequest(activity.id, activity.credential))
        }
    }

    suspend fun hostUpdate(
        activity: NearbyClientActivity,
        person: NearbyPerson,
        update: ActivityHostResponse,
        ownProfile: () -> PeerProfile,
    ) {
        activity.requireHost(person, update.activityId)
        val message = update.message
        if (message is RoomSnapshotResponse) {
            val room = activity.acceptSnapshot(update, message, ownProfile().id)
            admission.cancel()
            roomState.value = room
            if (activity.phase == NearbyActivityPhase.CANVAS) canvas.configureClient(activity, ownProfile().id, room)
        } else {
            roomState.update { activity.applyChange(message, it, ownProfile().id) }
        }
        changed()
        if (message !is RoomErrorResponse) checkpoint()
    }

    suspend fun phaseUpdate(
        activity: NearbyClientActivity,
        person: NearbyPerson,
        update: ActivityPhaseResponse,
        ownProfile: () -> PeerProfile,
    ) {
        activity.requireHost(person, update.activityId)
        require(activity.credential.isNotEmpty()) { "Accept the studio invitation before opening its canvas." }
        val phase = update.phase.asActivityPhase()
        if (phase == NearbyActivityPhase.CANVAS && activity.openCanvas()) {
            canvas.configureClient(activity, ownProfile().id, roomState.value)
        }
        changed()
    }

    /** The lifecycle owner discards unadmitted activity before publishing the disconnected room. */
    fun disconnected(
        activity: NearbyClientActivity,
        discard: () -> Unit,
    ) {
        admission.cancel()
        if (activity.credential.isEmpty()) {
            discard()
            roomState.value = DrawingRoomState(error = "The host disconnected before this activity was joined.")
        } else {
            roomState.update {
                it.copy(
                    status = RoomConnectionStatus.DISCONNECTED,
                    error = "The host connection was lost. Bring the host nearby and reconnect.",
                )
            }
        }
    }
}
