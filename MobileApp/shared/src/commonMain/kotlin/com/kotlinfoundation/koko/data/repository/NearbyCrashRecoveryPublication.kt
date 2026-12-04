package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.RecoveryGrant
import com.kotlinfoundation.koko.data.source.nearby.RecoveryHeartbeat
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Publishes only a majority-durable adoption, with new private resume credentials on the surviving proof-bound links. */
internal class NearbyCrashRecoveryPublication(
    private val owner: NearbyCrashRecovery,
) {
    suspend fun activate(
        context: NearbyCrashRecoveryContext,
        source: NearbyCrashRecoveryValue,
        adopted: NearbyCrashRecoveryValue,
    ) = with(owner) {
        promoteArchives(context, adopted)
        binding.beforeReplacement()
        operations.withLock {
            require(!context.retired && context.value == adopted && context.row?.acceptedSequence == context.row?.committedSequence)
            val profiles =
                context.configuration.members.associate { participant ->
                    participant.id to (context.profiles[participant.id] ?: PeerProfile(participant.id, participant.name))
                }
            val connected =
                context.bindings.filter { (id, endpoint) ->
                    id in context.liveBindings && directory[endpoint]?.profile?.id == id &&
                        endpoint in directory.connectedEndpoints
                }
            val admitted =
                connected.filterKeys { it != context.selfId }.entries.associate { (id, endpoint) ->
                    endpoint to profiles.getValue(id)
                }
            val credentials =
                context.configuration.profileIds
                    .filterNot { it == context.selfId }
                    .associateWith { recoveryProof() }
            val dormant = profiles.filterKeys { it != context.selfId && it !in connected }.values.toList()
            binding.activate(
                NearbyCrashRecoveryActivation(adopted.document, source.document, adopted.ancestors, admitted, credentials, dormant),
            )
            context.grants = credentials
            context.active = true
            context.lastLeaderContact = nowMillis()
            mutable.value =
                NearbyCrashRecoveryState(
                    context.configuration.groupId,
                    NearbyCrashRecoveryStage.ACTIVE,
                    context.selfId,
                    requireNotNull(context.row).let { context.configuration.quorum },
                    context.configuration.quorum,
                )
            binding.resume()
            retryGrants(context)
        }
    }

    fun retryGrants(context: NearbyCrashRecoveryContext) =
        with(owner) {
            val row = requireNotNull(context.row)
            val activityId = requireNotNull(context.value).document.id
            context.grants.filterKeys { it !in context.grantAcks }.forEach { (id, credential) ->
                if (!context.grantDeliveries.add(id)) return@forEach
                launchRecovery {
                    try {
                        sendGrant(
                            context,
                            id,
                            RecoveryGrant(
                                context.configuration.groupId,
                                activityId,
                                row.acceptedRound,
                                row.acceptedCandidateId,
                                credential,
                                sequence = row.committedSequence,
                            ),
                        )
                    } finally {
                        withContext(NonCancellable) { operations.withLock { context.grantDeliveries.remove(id) } }
                    }
                }
            }
        }

    /** At most one delivery per bound peer; a slow native send never accumulates stale heartbeat jobs. */
    fun queueHeartbeat(
        context: NearbyCrashRecoveryContext,
        profileId: String,
        heartbeat: RecoveryHeartbeat,
    ) = with(owner) {
        if (!heartbeat.response) {
            val last =
                maxOf(
                    context.heartbeatCompletedAt[profileId] ?: Long.MIN_VALUE / 2,
                    context.contacts[profileId] ?: Long.MIN_VALUE / 2,
                )
            if (nowMillis() - last < RECOVERY_HEARTBEAT_INTERVAL_MILLIS) return@with
        }
        if (!context.heartbeats.add(profileId)) return@with
        launchRecovery {
            try {
                sendHeartbeat(context, profileId, heartbeat)
            } finally {
                withContext(NonCancellable) { operations.withLock { context.heartbeats.remove(profileId) } }
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun sendHeartbeat(
        context: NearbyCrashRecoveryContext,
        profileId: String,
        heartbeat: RecoveryHeartbeat,
    ) = with(owner) {
        try {
            val delivery =
                operations.withLock {
                    check(!context.retired && contexts[context.configuration.groupId] === context)
                    require(profileId in context.liveBindings) { "This voting channel needs its current private reconnect proof." }
                    val endpoint = requireNotNull(context.bindings[profileId]) { "This admitted voting channel is disconnected." }
                    directory.enqueue(endpoint, heartbeat)
                }
            // Retain the per-peer reservation until terminal delivery; enqueue alone permits an unbounded stale ping backlog.
            delivery.await()
            operations.withLock {
                if (!context.retired) context.heartbeatCompletedAt[profileId] = nowMillis()
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            operations.withLock { context.contacts.remove(profileId) }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun sendGrant(
        context: NearbyCrashRecoveryContext,
        profileId: String,
        grant: RecoveryGrant,
    ) = with(owner) {
        try {
            send(context, profileId, grant)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            operations.withLock { context.contacts.remove(profileId) }
        }
    }
}

private const val RECOVERY_HEARTBEAT_INTERVAL_MILLIS = 2_000L
