package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityLeaveRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/** A departing leader leaves a viable voting group open. Ending a smaller group still needs a durable majority. */
internal suspend fun NearbyCrashRecovery.prepareDeparture(): Boolean {
    val (host, context) = operations.withLock { binding.host() to active }
    if (host != null) {
        if (context != null && context.configuration.hasQuorum(context.configuration.profileIds - context.selfId)) {
            binding.pauseAndDrain()
            return false
        }
        if (context != null) terminate(NearbyCrashRecoveryTerminalKind.ENDED)
    } else {
        val client = operations.withLock { binding.client() }
        if (client != null) {
            operations.withLock { directory.send(client.hostEndpoint, ActivityLeaveRequest(client.id)) }
            if (context != null) awaitDepartureDecision(context)
        }
    }
    return host != null
}

/** Poll only the captured group's durable decision; newer discovery or a bare announcement cannot authorize departure. */
private suspend fun NearbyCrashRecovery.awaitDepartureDecision(context: NearbyCrashRecoveryContext) {
    withTimeoutOrNull(RECOVERY_DEPARTURE_TIMEOUT_MILLIS.milliseconds) {
        while (true) {
            val closed = operations.withLock { departureDecided(context) }
            if (closed) break
            delay(DEPARTURE_POLL_MILLIS.milliseconds)
        }
    }
}

private fun departureDecided(context: NearbyCrashRecoveryContext): Boolean {
    val terminal = context.value?.terminal ?: return false
    val decided = context.row?.let { it.acceptedSequence == it.committedSequence } == true
    val excluded = terminal.configuration?.profileIds?.contains(context.selfId) == false
    return decided && (excluded || terminal.kind != NearbyCrashRecoveryTerminalKind.RECONFIGURE)
}

internal val NearbyCrashRecovery.endedActivityId: String?
    get() {
        val context = active ?: return null
        val ended = context.value?.terminal?.kind == NearbyCrashRecoveryTerminalKind.ENDED
        val decided = context.row?.let { it.acceptedSequence == it.committedSequence } == true
        return if (ended && decided) context.value?.document?.id else null
    }

private const val RECOVERY_DEPARTURE_TIMEOUT_MILLIS = 5_000L
private const val DEPARTURE_POLL_MILLIS = 50L
