package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.RecoveryFetch
import com.kotlinfoundation.koko.data.source.nearby.RecoveryGrant
import com.kotlinfoundation.koko.data.source.nearby.RecoveryHeartbeat
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPrepare
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPromise
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

/** Majority election with durable promises. Deterministic delays affect liveness, never voting authority. */
internal class NearbyCrashRecoveryElection(
    private val owner: NearbyCrashRecovery,
) {
    private val grants = NearbyRecoveryGrantAcceptance(owner)
    private val liveness = NearbyRecoveryLiveness(owner)

    suspend fun tick() = liveness.tick()

    suspend fun heartbeat(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        packet: RecoveryHeartbeat,
    ) = liveness.heartbeat(context, person, packet)

    private val publication = NearbyCrashRecoveryPublication(owner)
    private val children = NearbyRecoveryChildren(owner)

    suspend fun campaign(
        context: NearbyCrashRecoveryContext,
        retainActivity: Boolean,
    ) = with(owner) {
        val durable = requireNotNull(checkpoints.get(context.configuration.groupId).getOrThrow())
        operations.withLock { context.install(durable) }
        val round = begin(context) ?: return@with
        var completed = false
        try {
            persistOwnPromise(context, round)
            context.bindings.keys
                .toList()
                .forEach { id -> scope.launch { requestPromise(context, id, round) } }
            val promises = withTimeout(RECOVERY_ROUND_TIMEOUT_MILLIS.milliseconds) { round.complete.await() }
            val chosen = select(context, promises)
            val selected = chosen.value
            val keepId = mayRetainActivity(context, selected, retainActivity)
            val targetId = if (keepId || selected.terminal != null) selected.document.id else uuid4().toString()
            val adopted = adoptionValue(selected, targetId, context.selfId).copy(operationId = uuid4().toString())
            operations.withLock {
                require(context.round === round && context.promisedBallot == round.ballot && !context.retired)
                context.adoptedSource = selected
                mutable.value = mutable.value.copy(stage = NearbyCrashRecoveryStage.ADOPTING)
            }
            replication.adopt(context, round.ballot, MathSafe.next(chosen.sequence), selected, adopted)
            finishAdoption(context, selected, adopted)
            operations.withLock { context.needsRepair = false }
            completed = true
        } finally {
            withContext(NonCancellable) {
                operations.withLock {
                    if (context.round === round) context.round = null
                    val superseded = context.promisedBallot?.let { it > round.ballot } == true
                    if (!completed && !context.retired && !superseded) {
                        context.needsRepair = true
                        binding.ready(false, RECOVERING_EDITS_MESSAGE)
                    }
                }
            }
        }
    }

    private suspend fun persistOwnPromise(
        context: NearbyCrashRecoveryContext,
        round: NearbyCrashRecoveryRound.Promises,
    ) = with(owner) {
        val promised = checkpoints.promise(context.configuration.groupId, context.configurationSha256, round.ballot).getOrThrow()
        operations.withLock {
            require(!context.retired && context.round === round)
            context.install(promised)
            round.replies[context.selfId] =
                RecoveryPromise(
                    context.configuration.groupId,
                    round.requestId,
                    round.ballot.round,
                    context.selfId,
                    promised.acceptedRound,
                    promised.acceptedCandidateId,
                    promised.acceptedSequence,
                    promised.acceptedValueSha256,
                )
            if (context.configuration.hasQuorum(round.replies.keys)) round.complete.complete(round.replies.toMap())
            mutable.value = mutable.value.copy(stage = NearbyCrashRecoveryStage.CAMPAIGNING, error = null)
        }
    }

    private fun mayRetainActivity(
        context: NearbyCrashRecoveryContext,
        selected: NearbyCrashRecoveryValue,
        requested: Boolean,
    ): Boolean {
        if (!requested || selected.leaderProfileId != context.selfId) return false
        return owner.binding.host()?.id == selected.document.id && owner.binding.document() == selected.document
    }

    private suspend fun select(
        context: NearbyCrashRecoveryContext,
        promises: Map<String, RecoveryPromise>,
    ): Selected {
        val highest =
            promises.entries.maxWith(
                compareBy(
                    { it.value.acceptedRound },
                    { it.value.acceptedCandidateId },
                    { it.value.sequence },
                ),
            )
        val selected = fetch(context, highest.key, highest.value.valueSha256)
        require(context.configuration.hasQuorum(promises.keys))
        val previousBallot = CanvasRecoveryBallot(highest.value.acceptedRound, highest.value.acceptedCandidateId)
        promises.values
            .filter {
                CanvasRecoveryBallot(it.acceptedRound, it.acceptedCandidateId) == previousBallot &&
                    it.sequence == highest.value.sequence
            }.forEach { require(it.valueSha256 == highest.value.valueSha256) { "Conflicting durable recovery votes." } }
        return Selected(selected, highest.value.sequence)
    }

    private data class Selected(
        val value: NearbyCrashRecoveryValue,
        val sequence: Long,
    )

    private suspend fun finishAdoption(
        context: NearbyCrashRecoveryContext,
        selected: NearbyCrashRecoveryValue,
        adopted: NearbyCrashRecoveryValue,
    ) = with(owner) {
        if (selected.terminal == null) {
            operations.withLock {
                context.active = adopted.document.id == selected.document.id
                active = context
            }
            if (adopted.document.id != selected.document.id) {
                publication.activate(context, selected, adopted)
            } else {
                operations.withLock { binding.resume() }
            }
        } else {
            operations.withLock {
                context.active = false
                mutable.value =
                    mutable.value.copy(
                        stage = NearbyCrashRecoveryStage.FENCED,
                        error = "The previous host committed an authority transition. Reconnect to its admitted successor.",
                    )
            }
            sealTerminal(context)
            if (selected.terminal.kind == NearbyCrashRecoveryTerminalKind.RECONFIGURE) children.advance(context)
        }
    }

    suspend fun grant(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryGrant,
    ) = grants.receive(context, person, message)

    private suspend fun begin(context: NearbyCrashRecoveryContext): NearbyCrashRecoveryRound.Promises? =
        with(owner) {
            binding.ready(false, RECOVERING_HOST_MESSAGE)
            operations.withLock {
                require(!context.retired && context.row?.status !in RECOVERY_TERMINAL_STATUSES)
                if (context.awaitingCandidate(nowMillis())) return@withLock null
                val promised = requireNotNull(context.promisedBallot)
                val observed = context.highestObservedBallot ?: promised
                val ballot = CanvasRecoveryBallot(MathSafe.next(maxOf(promised.round, observed.round)), context.selfId)
                NearbyCrashRecoveryRound.Promises(uuid4().toString(), ballot).also {
                    context.round?.cancelRecoveryRound()
                    context.round = it
                }
            }
        }

    private suspend fun fetch(
        context: NearbyCrashRecoveryContext,
        profileId: String,
        digest: String,
    ): NearbyCrashRecoveryValue =
        with(owner) {
            val local = operations.withLock { context.row?.takeIf { it.acceptedValueSha256 == digest }?.acceptedValueJson }
            if (local != null) return@with NearbyCrashRecoveryCodec.value(local)
            val request = NearbyCrashRecoveryFetch(uuid4().toString(), profileId, digest)
            operations.withLock { context.fetch = request }
            try {
                send(context, profileId, RecoveryFetch(context.configuration.groupId, request.requestId, digest))
                NearbyCrashRecoveryCodec.value(withTimeout(RECOVERY_FETCH_TIMEOUT_MILLIS.milliseconds) { request.complete.await() })
            } finally {
                operations.withLock { if (context.fetch === request) context.fetch = null }
            }
        }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun requestPromise(
        context: NearbyCrashRecoveryContext,
        id: String,
        round: NearbyCrashRecoveryRound.Promises,
    ) = with(owner) {
        try {
            send(context, id, RecoveryPrepare(context.configuration.groupId, round.requestId, round.ballot.round, context.selfId))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            operations.withLock { context.contacts.remove(id) }
        }
    }
}

private const val RECOVERY_FETCH_TIMEOUT_MILLIS = 120_000L
