package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.nearby.ActivityAnswerRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityEndedResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityInviteRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.InvitationCancelledResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/** Invitation delivery and withdrawal under the repository's lock; it owns no independent authority. */
internal class NearbyStudioMembership(
    private val directory: NearbyPeerDirectory,
    private val invitations: NearbyInvitations,
    private val canvas: CanvasRoomBridge,
    private val send: suspend (String, NearbyMessage) -> Unit,
) {
    suspend fun offer(
        host: NearbyHostedActivity,
        person: NearbyPerson,
    ) {
        val pending = NearbyInvitations.Pending(uuid4().toString(), person.endpointId, host.id, person)
        NearbySessionTrace.invitation("offer", pending.id)
        invitations.outbox.offer(pending)
        // Failed delivery can still have shown the prompt; rollback preserves cancellation afterward.
        @Suppress("TooGenericExceptionCaught")
        try {
            directory.send(person.endpointId, ActivityInviteRequest(pending.id, host.id))
            invitations.outbox.sent(pending.id)
            host.studio.mark(person.profile.id, NearbyInvitationStatus.INVITED)
        } catch (error: Exception) {
            invitations.outbox.remove(pending.id)
            withContext(NonCancellable) {
                withTimeoutOrNull(INVITATION_ROLLBACK_MILLIS.milliseconds) {
                    send(person.endpointId, ActivityEndedResponse(host.id))
                    send(person.endpointId, InvitationCancelledResponse(pending.id))
                }
            }
            host.studio.mark(person.profile.id, NearbyInvitationStatus.FAILED)
            throw error
        }
    }

    suspend fun receive(
        person: NearbyPerson,
        request: ActivityInviteRequest,
        idle: Boolean,
    ) {
        requireValidDrawingId(request.id)
        requireValidDrawingId(request.activityId)
        if (invitations.inbox[request.id] != null) return
        if (!idle || invitations.inbox.pending.size >= NearbyLimits.MAX_PARTICIPANTS) {
            NearbySessionTrace.invitation("unavailable", request.id)
            send(person.endpointId, ActivityAnswerRequest(request.id, accepted = false))
            return
        }
        invitations.inbox.receive(NearbyInvitations.Pending(request.id, person.endpointId, request.activityId, person))
    }

    suspend fun answer(
        authority: NearbyHostedActivity?,
        endpointId: String,
        answer: ActivityAnswerRequest,
    ): NearbyHostedActivity? {
        requireValidDrawingId(answer.id)
        require(answer.reason == null || answer.reason == "expired") { "Unsupported invitation answer." }
        val invitation = invitations.outbox[answer.id]?.takeIf { it.endpointId == endpointId } ?: return null
        invitations.outbox.remove(answer.id)
        val host = requireNotNull(authority?.takeIf { it.id == invitation.activityId })
        return if (answer.accepted) {
            host.admit(endpointId, requireNotNull(directory[endpointId]).profile)
            directory.send(endpointId, host.snapshot(endpointId))
            host
        } else {
            host.studio.mark(
                invitation.person.profile.id,
                if (answer.reason == "expired") NearbyInvitationStatus.EXPIRED else NearbyInvitationStatus.DECLINED,
            )
            null
        }
    }

    suspend fun withdraw(
        host: NearbyHostedActivity,
        profileId: String,
    ) {
        require(host.studio.phase == NearbyActivityPhase.WAITING) { "The canvas has already opened." }
        require(profileId in host.studio.profileIds) { "This person is not selected." }
        val pending = invitations.outbox.pending.filter { it.activityId == host.id && it.person.profile.id == profileId }
        pending.forEach { invitations.outbox.remove(it.id) }
        val admittedEndpoint = host.withdraw(profileId)
        admittedEndpoint?.let { canvas.disconnected(it, revoked = true) }
        (pending.map { it.endpointId } + listOfNotNull(admittedEndpoint)).distinct().forEach {
            send(it, ActivityEndedResponse(host.id))
        }
        pending.forEach { send(it.endpointId, InvitationCancelledResponse(it.id)) }
    }
}

private const val INVITATION_ROLLBACK_MILLIS = 3_000L
