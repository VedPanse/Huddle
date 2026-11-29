package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityAnswerRequest
import com.kotlinfoundation.koko.data.source.nearby.InvitationCancelledResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Owns pending invitations and their one-minute expiry, independently from admitted activity members.
 * Mutations and expiry callbacks use the repository's operation lock.
 */
internal class NearbyInvitations(
    private val scope: CoroutineScope,
    private val operations: Mutex,
    private val send: suspend (String, NearbyMessage) -> Unit,
    private val changed: () -> Unit,
) {
    private val incomingById = linkedMapOf<String, Pending>()
    private val outgoingById = linkedMapOf<String, Pending>()
    private val timers = mutableMapOf<String, Job>()

    val incoming: List<Pending> get() = incomingById.values.toList()
    val outgoing: List<Pending> get() = outgoingById.values.toList()

    fun findIncoming(id: String): Pending? = incomingById[id]

    fun findOutgoing(id: String): Pending? = outgoingById[id]

    fun offer(invitation: Pending) {
        outgoingById[invitation.id] = invitation
    }

    fun sent(id: String) {
        expire(id, outgoing = true)
    }

    fun receive(invitation: Pending) {
        incomingById[invitation.id] = invitation
        expire(invitation.id, outgoing = false)
    }

    fun removeIncoming(id: String): Pending? {
        val invitation = incomingById.remove(id)
        cancelTimer(id, outgoing = false)
        return invitation
    }

    fun removeOutgoing(id: String): Pending? {
        val invitation = outgoingById.remove(id)
        cancelTimer(id, outgoing = true)
        return invitation
    }

    fun forgetEndpoint(endpointId: String) {
        incoming.filter { it.endpointId == endpointId }.forEach { removeIncoming(it.id) }
        outgoing.filter { it.endpointId == endpointId }.forEach { removeOutgoing(it.id) }
    }

    suspend fun decline(invitation: Pending) {
        cancelTimer(invitation.id, outgoing = false)
        send(invitation.endpointId, ActivityAnswerRequest(invitation.id, accepted = false))
    }

    suspend fun declineRemainingIncoming() {
        incoming.forEach { decline(it) }
        incomingById.clear()
    }

    suspend fun cancelOutgoing() {
        outgoing.forEach {
            send(it.endpointId, InvitationCancelledResponse(it.id))
            cancelTimer(it.id, outgoing = true)
        }
        outgoingById.clear()
        changed()
    }

    private fun expire(
        id: String,
        outgoing: Boolean,
    ) {
        val key = timerKey(id, outgoing)
        cancelTimer(id, outgoing)
        timers[key] =
            scope.launch {
                delay(60_000)
                operations.withLock {
                    val invitation = if (outgoing) outgoingById.remove(id) else incomingById.remove(id)
                    timers.remove(key)
                    if (invitation != null) {
                        if (outgoing) send(invitation.endpointId, InvitationCancelledResponse(id)) else decline(invitation)
                        changed()
                    }
                }
            }
    }

    private fun cancelTimer(
        id: String,
        outgoing: Boolean,
    ) {
        timers.remove(timerKey(id, outgoing))?.cancel()
    }

    private fun timerKey(
        id: String,
        outgoing: Boolean,
    ): String = if (outgoing) "out:$id" else "in:$id"

    data class Pending(
        val id: String,
        val endpointId: String,
        val activityId: String,
        val person: NearbyPerson,
    )
}
