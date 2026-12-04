package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityAnswerRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityEndedResponse
import com.kotlinfoundation.koko.data.source.nearby.InvitationCancelledResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex

/** Owns separate pending invitation queues, both serialized by the repository operation lock. */
internal class NearbyInvitations(
    scope: CoroutineScope,
    operations: Mutex,
    send: suspend (String, NearbyMessage) -> Unit,
    changed: () -> Unit,
    outgoingExpired: (Pending) -> Unit = {},
) {
    private val expiry = NearbyInvitationExpiry(scope, operations)
    val inbox = Inbox(expiry, send, changed)
    val outbox = Outbox(expiry, send, changed, outgoingExpired)

    fun refresh(person: NearbyPerson) {
        inbox.refresh(person)
        outbox.refresh(person)
    }

    fun forgetEndpoint(endpointId: String) {
        inbox.pending.filter { it.endpointId == endpointId }.forEach { inbox.remove(it.id) }
        outbox.pending.filter { it.endpointId == endpointId }.forEach { outbox.remove(it.id) }
    }

    class Inbox(
        private val expiry: NearbyInvitationExpiry,
        private val send: suspend (String, NearbyMessage) -> Unit,
        private val changed: () -> Unit,
    ) {
        private val entries = linkedMapOf<String, Pending>()
        val pending: List<Pending> get() = entries.values.toList()

        operator fun get(id: String): Pending? = entries[id]

        fun receive(invitation: Pending) {
            entries[invitation.id] = invitation
            expiry.schedule(invitation.id, outgoing = false, remove = { entries.remove(invitation.id) }) { pending ->
                decline(pending, expired = true)
                changed()
            }
        }

        fun remove(id: String): Pending? {
            val invitation = entries.remove(id)
            expiry.cancel(id, outgoing = false)
            return invitation
        }

        fun refresh(person: NearbyPerson) = entries.refreshPerson(person)

        suspend fun decline(
            invitation: Pending,
            expired: Boolean = false,
        ) {
            expiry.cancel(invitation.id, outgoing = false)
            send(invitation.endpointId, ActivityAnswerRequest(invitation.id, accepted = false, reason = if (expired) "expired" else null))
        }

        suspend fun declineRemaining() {
            pending.forEach { decline(it) }
            entries.clear()
        }
    }

    class Outbox(
        private val expiry: NearbyInvitationExpiry,
        private val send: suspend (String, NearbyMessage) -> Unit,
        private val changed: () -> Unit,
        private val outgoingExpired: (Pending) -> Unit,
    ) {
        private val entries = linkedMapOf<String, Pending>()
        val pending: List<Pending> get() = entries.values.toList()

        operator fun get(id: String): Pending? = entries[id]

        fun offer(invitation: Pending) {
            entries[invitation.id] = invitation
        }

        fun sent(id: String) {
            expiry.schedule(id, outgoing = true, remove = { entries.remove(id) }) { invitation ->
                outgoingExpired(invitation)
                send(invitation.endpointId, InvitationCancelledResponse(id))
                changed()
            }
        }

        fun remove(id: String): Pending? {
            val invitation = entries.remove(id)
            expiry.cancel(id, outgoing = true)
            return invitation
        }

        fun refresh(person: NearbyPerson) = entries.refreshPerson(person)

        suspend fun cancelAll() {
            pending.forEach {
                send(it.endpointId, ActivityEndedResponse(it.activityId))
                send(it.endpointId, InvitationCancelledResponse(it.id))
                expiry.cancel(it.id, outgoing = true)
            }
            entries.clear()
            changed()
        }
    }

    data class Pending(
        val id: String,
        val endpointId: String,
        val activityId: String,
        val person: NearbyPerson,
    )
}

private fun MutableMap<String, NearbyInvitations.Pending>.refreshPerson(person: NearbyPerson) {
    entries.forEach { entry ->
        if (entry.value.endpointId == person.endpointId) {
            entry.setValue(entry.value.copy(person = person))
        }
    }
}
