package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityAnswerRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityEndedResponse
import com.kotlinfoundation.koko.data.source.nearby.InvitationCancelledResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex

/**
 * Owns pending invitations and their one-minute expiry, independently from admitted activity members.
 * Mutations and expiry callbacks use the repository's operation lock.
 */
internal class NearbyInvitations(
    scope: CoroutineScope,
    operations: Mutex,
    private val send: suspend (String, NearbyMessage) -> Unit,
    private val changed: () -> Unit,
    private val outgoingExpired: (Pending) -> Unit = {},
) {
    private val incomingById = linkedMapOf<String, Pending>()
    private val outgoingById = linkedMapOf<String, Pending>()
    private val expiry = NearbyInvitationExpiry(scope, operations)

    val incoming: List<Pending> get() = incomingById.values.toList()
    val outgoing: List<Pending> get() = outgoingById.values.toList()

    fun findIncoming(id: String): Pending? = incomingById[id]

    fun findOutgoing(id: String): Pending? = outgoingById[id]

    fun offer(invitation: Pending) {
        outgoingById[invitation.id] = invitation
    }

    /** Optional public presentation changes never alter consent, expiry, or admission. */
    fun refresh(person: NearbyPerson) {
        incomingById.entries.forEach { entry -> if (entry.value.endpointId == person.endpointId) entry.setValue(entry.value.copy(person = person)) }
        outgoingById.entries.forEach { entry -> if (entry.value.endpointId == person.endpointId) entry.setValue(entry.value.copy(person = person)) }
    }

    fun sent(id: String) {
        expiry.schedule(id, outgoing = true, remove = { outgoingById.remove(id) }) { invitation ->
            outgoingExpired(invitation)
            send(invitation.endpointId, InvitationCancelledResponse(id))
            changed()
        }
    }

    fun receive(invitation: Pending) {
        incomingById[invitation.id] = invitation
        expiry.schedule(invitation.id, outgoing = false, remove = { incomingById.remove(invitation.id) }) { pending ->
            decline(pending, expired = true)
            changed()
        }
    }

    fun removeIncoming(id: String): Pending? {
        val invitation = incomingById.remove(id)
        expiry.cancel(id, outgoing = false)
        return invitation
    }

    fun removeOutgoing(id: String): Pending? {
        val invitation = outgoingById.remove(id)
        expiry.cancel(id, outgoing = true)
        return invitation
    }

    fun forgetEndpoint(endpointId: String) {
        incoming.filter { it.endpointId == endpointId }.forEach { removeIncoming(it.id) }
        outgoing.filter { it.endpointId == endpointId }.forEach { removeOutgoing(it.id) }
    }

    suspend fun decline(
        invitation: Pending,
        expired: Boolean = false,
    ) {
        expiry.cancel(invitation.id, outgoing = false)
        send(invitation.endpointId, ActivityAnswerRequest(invitation.id, accepted = false, reason = if (expired) "expired" else null))
    }

    suspend fun declineRemainingIncoming() {
        incoming.forEach { decline(it) }
        incomingById.clear()
    }

    suspend fun cancelOutgoing() {
        outgoing.forEach {
            send(it.endpointId, ActivityEndedResponse(it.activityId))
            send(it.endpointId, InvitationCancelledResponse(it.id))
            expiry.cancel(it.id, outgoing = true)
        }
        outgoingById.clear()
        changed()
    }

    data class Pending(
        val id: String,
        val endpointId: String,
        val activityId: String,
        val person: NearbyPerson,
    )
}
