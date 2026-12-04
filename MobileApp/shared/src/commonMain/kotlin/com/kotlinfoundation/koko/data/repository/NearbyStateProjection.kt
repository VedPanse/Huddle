package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitation
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson

/** Builds immutable discovery presentation while the repository holds its operation lock. */
internal fun projectNearbyPeople(
    current: NearbyPeopleState,
    directory: NearbyPeerDirectory,
    invitations: NearbyInvitations,
): NearbyPeopleState =
    current.copy(
        people =
            directory.people.sortedWith(
                compareBy<NearbyPerson> { person -> person.profile.displayName.lowercase() }.thenBy { person -> person.profile.id },
            ),
        invitation =
            invitations.inbox.pending
                .firstOrNull()
                ?.let { invitation -> NearbyInvitation(invitation.id, invitation.person) },
        outgoingInvitations =
            invitations.outbox.pending
                .map { invitation -> invitation.endpointId }
                .toSet(),
    )

/** Selects only previously accepted work; public discovery and pending invitations never become history. */
internal fun acceptedHistoryActivityId(
    hosted: NearbyHostedActivity?,
    client: NearbyClientActivity?,
    acceptedActivityId: String?,
    room: DrawingRoomState,
): String? {
    val open = hosted?.studio?.phase == NearbyActivityPhase.CANVAS || client?.phase == NearbyActivityPhase.CANVAS
    if (!open) return null
    val activityId =
        when {
            hosted?.hasGuests == true -> hosted.id
            hosted != null && acceptedActivityId == hosted.id -> hosted.id
            client?.credential?.isNotEmpty() == true -> client.id
            else -> null
        }
    return activityId?.takeIf { room.participants.any { it.id == room.participantId } }
}
