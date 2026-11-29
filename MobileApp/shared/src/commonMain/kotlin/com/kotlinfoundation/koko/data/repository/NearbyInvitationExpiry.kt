package com.kotlinfoundation.koko.data.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.milliseconds

/** Owns expiry jobs; pending-invitation removal and notifications retain their repository-lock order. */
internal class NearbyInvitationExpiry(
    private val scope: CoroutineScope,
    private val operations: Mutex,
) {
    private val timers = mutableMapOf<String, Job>()

    fun schedule(
        id: String,
        outgoing: Boolean,
        remove: () -> NearbyInvitations.Pending?,
        expired: suspend (NearbyInvitations.Pending) -> Unit,
    ) {
        val key = timerKey(id, outgoing)
        cancel(id, outgoing)
        timers[key] =
            scope.launch {
                delay(INVITATION_EXPIRY_MILLIS.milliseconds)
                operations.withLock {
                    val invitation = remove()
                    timers.remove(key)
                    if (invitation != null) expired(invitation)
                }
            }
    }

    fun cancel(
        id: String,
        outgoing: Boolean,
    ) {
        timers.remove(timerKey(id, outgoing))?.cancel()
    }

    private fun timerKey(
        id: String,
        outgoing: Boolean,
    ): String = if (outgoing) "out:$id" else "in:$id"
}

private const val INVITATION_EXPIRY_MILLIS = 60_000L
