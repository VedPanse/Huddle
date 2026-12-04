package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits

internal enum class PublicConnectionCommand { CONNECT, APPROVE, REJECT, DISCONNECT }

/** One bounded native command; only the owning repository may validate its attempt before dispatch. */
internal class PublicConnectionWork(
    val endpointId: String,
    val id: Long,
    val attemptId: Long,
    val command: PublicConnectionCommand,
    announcement: ByteArray? = null,
) {
    private val announcement = announcement?.copyOf()
    val timeoutMillis: Long get() =
        if (command == PublicConnectionCommand.CONNECT ||
            command == PublicConnectionCommand.APPROVE
        ) {
            20_000L
        } else {
            CLEANUP_DEADLINE_MILLIS
        }

    internal fun announcement(): ByteArray = requireNotNull(announcement).copyOf()
}

internal data class PublicConnectionEffects(
    val outgoing: List<PublicConnectionWork> = emptyList(),
    val cancel: List<PublicConnectionWork> = emptyList(),
) {
    operator fun plus(other: PublicConnectionEffects): PublicConnectionEffects =
        PublicConnectionEffects(outgoing + other.outgoing, cancel + other.cancel)
}

/** Native completion cannot strand discovery or mutate an attempt which has since been superseded. */
internal class PublicConnectionCommands(
    private val clock: () -> Long,
) {
    private class Attempt(
        val id: Long,
        val pending: MutableMap<PublicConnectionCommand, PublicConnectionWork> = linkedMapOf(),
        var cleanupAt: Long? = null,
        var approvalCompleted: Boolean = false,
    )

    private val attempts = linkedMapOf<String, Attempt>()
    private var nextAttempt = 0L
    private var nextWork = 0L

    fun closing(endpoint: String): Boolean = attempts[endpoint]?.cleanupAt != null

    fun available(endpoint: String): Boolean = !closing(endpoint) && (endpoint in attempts || attempts.size < MAX_COMMAND_ENDPOINTS)

    fun current(work: PublicConnectionWork): Boolean =
        attempts[work.endpointId]?.let {
            it.id == work.attemptId && it.pending[work.command] === work
        } == true

    fun connect(
        endpoint: String,
        announcement: ByteArray,
    ): PublicConnectionEffects {
        if (!available(endpoint)) return PublicConnectionEffects()
        val old = attempts.remove(endpoint)
        val attempt = Attempt(++nextAttempt)
        attempts[endpoint] = attempt
        return PublicConnectionEffects(
            listOf(work(endpoint, attempt, PublicConnectionCommand.CONNECT, announcement)),
            old
                ?.pending
                ?.values
                ?.toList()
                .orEmpty(),
        )
    }

    fun approve(endpoint: String): PublicConnectionEffects {
        if (!available(endpoint)) return PublicConnectionEffects()
        val attempt = attempts.getOrPut(endpoint) { Attempt(++nextAttempt) }
        // Completion releases the waiting job, but its approval remains valid until this attempt ends.
        return if (attempt.approvalCompleted || PublicConnectionCommand.APPROVE in attempt.pending) {
            PublicConnectionEffects()
        } else {
            // The native nonce winner may be incoming while an old outgoing request is still completing.
            val superseded = attempt.pending.remove(PublicConnectionCommand.CONNECT)
            PublicConnectionEffects(listOf(work(endpoint, attempt, PublicConnectionCommand.APPROVE)), listOfNotNull(superseded))
        }
    }

    fun cleanup(
        endpoint: String,
        reject: Boolean = false,
    ): PublicConnectionEffects {
        val atCapacity = endpoint !in attempts && attempts.size >= MAX_COMMAND_ENDPOINTS
        if (closing(endpoint) || atCapacity) return PublicConnectionEffects()
        val old = attempts.remove(endpoint)
        val attempt = Attempt(++nextAttempt, cleanupAt = clock())
        attempts[endpoint] = attempt
        val command = if (reject) PublicConnectionCommand.REJECT else PublicConnectionCommand.DISCONNECT
        return PublicConnectionEffects(
            listOf(work(endpoint, attempt, command)),
            old
                ?.pending
                ?.values
                ?.toList()
                .orEmpty(),
        )
    }

    fun completed(
        work: PublicConnectionWork,
        successful: Boolean = true,
    ): Boolean {
        if (!current(work)) return false
        val attempt = requireNotNull(attempts[work.endpointId])
        attempt.pending.remove(work.command)
        if (work.command == PublicConnectionCommand.APPROVE && successful) attempt.approvalCompleted = true
        if (attempt.cleanupAt != null) attempts.remove(work.endpointId)
        return true
    }

    fun forget(endpoint: String): PublicConnectionEffects {
        val attempt = attempts[endpoint]?.takeIf { it.cleanupAt == null } ?: return PublicConnectionEffects()
        attempts.remove(endpoint)
        return PublicConnectionEffects(cancel = attempt.pending.values.toList())
    }

    fun maintain(): PublicConnectionEffects {
        val expired =
            attempts
                .filterValues {
                    it.cleanupAt?.let { started ->
                        clock() - started >= CLEANUP_DEADLINE_MILLIS
                    } == true
                }.keys
                .toList()
        val cancel =
            expired.flatMap { endpoint ->
                attempts
                    .remove(endpoint)
                    ?.pending
                    ?.values
                    ?.toList()
                    .orEmpty()
            }
        return PublicConnectionEffects(cancel = cancel)
    }

    private fun work(
        endpoint: String,
        attempt: Attempt,
        command: PublicConnectionCommand,
        announcement: ByteArray? = null,
    ): PublicConnectionWork =
        PublicConnectionWork(endpoint, ++nextWork, attempt.id, command, announcement).also { attempt.pending[command] = it }
}

private const val MAX_COMMAND_ENDPOINTS = NearbyLimits.MAX_PEOPLE * 2
private const val CLEANUP_DEADLINE_MILLIS = 5_000L
