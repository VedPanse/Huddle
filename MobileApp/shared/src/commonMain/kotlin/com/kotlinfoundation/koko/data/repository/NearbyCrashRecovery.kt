package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyWireCompression
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPart
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryLimits
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryStatus
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperationReceipt
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplicatedEdit
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.milliseconds

/**
 * Native recovery authority. Timers request elections; only persisted majority votes authorize writes.
 * Profiles alone never restore a voting channel, and no process-local proof is loaded from Room.
 */
internal class NearbyCrashRecovery(
    internal val scope: CoroutineScope,
    internal val operations: Mutex,
    internal val directory: NearbyPeerDirectory,
    internal val checkpoints: CanvasRecoveryCheckpointRepository,
    internal val binding: NearbyCrashRecoveryBinding,
    internal val nowMillis: () -> Long,
) {
    internal val transitions = Mutex()
    internal val contexts = linkedMapOf<String, NearbyCrashRecoveryContext>()
    internal var active: NearbyCrashRecoveryContext? = null
    internal val mutable = MutableStateFlow(NearbyCrashRecoveryState(stage = NearbyCrashRecoveryStage.FORMING))
    val state = mutable.asStateFlow()
    internal val bootstrap = NearbyCrashRecoveryBootstrap(this)
    internal val replication = NearbyCrashRecoveryReplication(this)
    internal val peerDelivery = NearbyRecoveryPeerDelivery(this)
    internal val packets = NearbyCrashRecoveryPackets(this)
    internal val election = NearbyCrashRecoveryElection(this)
    private var membership: Job? = null
    private var stopped = false
    private var departing = false
    private val heartbeat =
        scope.launch {
            while (true) {
                delay(RECOVERY_HEARTBEAT_MILLIS.milliseconds)
                operations.withLock { if (!stopped && !departing) election.tick() }
            }
        }

    suspend fun receive(
        person: NearbyPerson,
        message: NearbyCrashRecoveryMessage,
    ) = packets.receive(person, message)

    /** Enqueues native lifecycle changes; draining never waits while the admission mutex is held. */
    fun membershipChanged(reauthorizedProfileId: String? = null) {
        departing = false
        if (membership?.isActive == true) return
        membership =
            launchRecovery {
                binding.pauseAndDrain()
                transitions.withLock { bootstrap.formHost(reauthorizedProfileId) }
            }
    }

    suspend fun replicate(edit: CanvasReplicatedEdit) = transitions.withLock { replication.edit(edit) }

    /** Keeps ordered reads and elections outside the gap between a durable vote and local canonical publication. */
    suspend fun replicateAndPublish(
        edit: CanvasReplicatedEdit,
        publish: suspend () -> CanvasOperationReceipt,
    ): CanvasOperationReceipt =
        transitions.withLock {
            val context = operations.withLock { requireNotNull(active).also { it.publishing = true } }
            var confirmed = false
            try {
                replication.edit(edit)
                confirmed = true
                publish()
            } finally {
                withContext(NonCancellable) {
                    operations.withLock {
                        context.publishing = false
                        if (confirmed && !context.retired && binding.document() != edit.next) {
                            context.needsRepair = true
                            binding.ready(false, "The devices are restoring the last confirmed canvas before editing resumes.")
                        }
                    }
                }
            }
        }

    /** Membership mutation and its old/new quorum fence share one lane with canonical writes. */
    suspend fun change(
        reauthorizedProfileId: String? = null,
        mutation: suspend () -> Unit,
    ) {
        binding.pauseAndDrain()
        transitions.withLock {
            val previous = operations.withLock { active?.takeUnless { it.retired } }
            val reauthorizing = previous != null && reauthorizedProfileId in previous.configuration.profileIds
            if (previous != null && !reauthorizing) {
                replication.read(
                    previous,
                    com.benasher44.uuid
                        .uuid4()
                        .toString(),
                    previous.selfId,
                )
            }
            operations.withLock { mutation() }
            bootstrap.formHost(reauthorizedProfileId)
        }
    }

    /** A terminal value is irreversible once proposed, even if its acknowledgements are lost. */
    suspend fun terminate(kind: NearbyCrashRecoveryTerminalKind) {
        binding.pauseAndDrain()
        transitions.withLock {
            val context = operations.withLock { requireNotNull(active) { "Wait for the recovery group to finish forming." } }
            replication.terminal(context, NearbyCrashRecoveryTerminal(kind))
        }
    }

    fun disconnected(endpoint: String) {
        contexts.values.forEach { context ->
            context.bindings.forEach { (id, bound) ->
                if (bound == endpoint) {
                    context.contacts.remove(id)
                    context.liveBindings.remove(id)
                }
            }
        }
    }

    suspend fun directoryChanged() {
        contexts.values.filterNot { it.retired }.forEach { bootstrap.hello(it) }
    }

    /** Local withdrawal grants no global END; a surviving majority can still recover its accepted work. */
    suspend fun leaveLocally() {
        val retained = operations.withLock { contexts.values.filterNot { it.retired }.toList() }
        retained.forEach { checkpoints.fence(it.configuration.groupId, CanvasRecoveryStatus.LEFT).getOrThrow() }
        operations.withLock {
            // Public discovery can stay on after Leave. Retire the old leader's proof-bound connections
            // so an election cannot treat that still-visible device as a member of the recovered canvas.
            val leaderLinks =
                if (binding.host() != null && active?.value?.terminal == null) {
                    active
                        ?.bindings
                        ?.values
                        ?.toSet()
                        .orEmpty()
                } else {
                    emptySet()
                }
            departing = true
            reset()
            leaderLinks.forEach { directory.disconnectPublic(it) }
        }
    }

    fun reset() {
        peerDelivery.reset()
        membership?.cancel()
        contexts.values.forEach { context ->
            context.retired = true
            context.election?.cancel()
            context.grantJob?.cancel()
            context.reads.values.forEach { it.complete.cancel() }
            context.bootstrapReady.cancel()
            context.votingReady.cancel()
            context.round?.cancelRecoveryRound()
            context.fetch?.complete?.cancel()
        }
        contexts.clear()
        active = null
        mutable.value = NearbyCrashRecoveryState(stage = NearbyCrashRecoveryStage.FORMING)
    }

    fun close() {
        stopped = true
        heartbeat.cancel()
        reset()
    }
}

/** IO jobs report failure without manufacturing a vote; cancellation remains structural. */
@Suppress("TooGenericExceptionCaught")
internal fun NearbyCrashRecovery.launchRecovery(block: suspend () -> Unit): Job =
    scope.launch {
        try {
            block()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            operations.withLock {
                mutable.value = mutable.value.copy(error = error.message?.take(RECOVERY_ERROR_LENGTH))
                binding.error(error)
            }
        }
    }

internal suspend fun NearbyCrashRecovery.send(
    context: NearbyCrashRecoveryContext,
    profileId: String,
    message: NearbyCrashRecoveryMessage,
    acceptance: NearbyCrashRecoveryRound.Acceptance? = null,
    stillCurrent: () -> Boolean = { true },
    onProgress: () -> Unit = {},
) {
    val delivery =
        operations.withLock {
            check(!context.retired && contexts[context.configuration.groupId] === context) { "This recovery group has changed." }
            require(profileId in context.liveBindings) { "This voting channel needs its current private reconnect proof." }
            val endpoint = requireNotNull(context.bindings[profileId]) { "This admitted voting channel is disconnected." }
            val incarnation = requireNotNull(directory.connectionId(endpoint))
            val guard =
                NearbyOutboundGuard {
                    recoveryChannelCurrent(context, profileId, endpoint, incarnation) &&
                        context.matchesAcceptance(acceptance) && stillCurrent()
                }
            check(guard.current()) { "This recovery delivery has changed." }
            directory.enqueue(endpoint, message, guard, progress = {
                operations.withLock { if (guard.current()) onProgress() }
            })
        }
    delivery.await()
    operations.withLock { if (!context.retired && stillCurrent()) onProgress() }
    if (acceptance != null) {
        operations.withLock {
            if (!context.retired && context.round === acceptance && context.promisedBallot == acceptance.ballot) {
                acceptance.lastProgress = nowMillis()
                context.lastProposalProgress = nowMillis()
            }
        }
    }
}

private fun NearbyCrashRecovery.recoveryChannelCurrent(
    context: NearbyCrashRecoveryContext,
    profileId: String,
    endpoint: String,
    incarnation: Long,
): Boolean =
    !context.retired && contexts[context.configuration.groupId] === context &&
        profileId in context.liveBindings && context.bindings[profileId] == endpoint &&
        directory.connectionCurrent(endpoint, incarnation)

private fun NearbyCrashRecoveryContext.matchesAcceptance(acceptance: NearbyCrashRecoveryRound.Acceptance?): Boolean =
    acceptance == null || (round === acceptance && promisedBallot == acceptance.ballot)

internal suspend fun NearbyCrashRecovery.sendParts(
    context: NearbyCrashRecoveryContext,
    profileId: String,
    requestId: String,
    encoded: String,
    acceptance: NearbyCrashRecoveryRound.Acceptance? = null,
    stillCurrent: () -> Boolean = { true },
    onProgress: () -> Unit = {},
) {
    val raw = encoded.encodeToByteArray()
    val bytes = NearbyWireCompression.encode(raw, CanvasRecoveryLimits.MAX_VALUE_BYTES)
    val hash = canvasSha256(raw)
    var offset = 0
    var index = 0
    while (offset < bytes.size) {
        val end = minOf(offset + RECOVERY_PART_BYTES, bytes.size)
        send(
            context,
            profileId,
            RecoveryPart(context.configuration.groupId, requestId, index, bytes.size, hash, Base64.encode(bytes, offset, end)),
            acceptance,
            stillCurrent,
            onProgress,
        )
        offset = end
        index++
    }
}

internal suspend fun NearbyCrashRecovery.awaitQuorum(
    context: NearbyCrashRecoveryContext,
    round: NearbyCrashRecoveryRound,
): Set<String> =
    run {
        require(round is NearbyCrashRecoveryRound.Acceptance)
        round.complete
            .awaitNearbyProgress(
                RECOVERY_ROUND_TIMEOUT_MILLIS,
                RECOVERY_TRANSFER_TIMEOUT_MILLIS,
                nowMillis,
                { round.lastProgress },
            ).also {
                operations.withLock {
                    check(!context.retired && context.round === round && context.configuration.hasQuorum(it))
                    check(context.promisedBallot == round.ballot) { "A newer recovery term fenced this write." }
                }
            }
    }

internal fun NearbyCrashRecoveryContext.install(row: CanvasRecoveryCheckpoint) {
    val previous = this.row
    if (previous != null) {
        val accepted =
            compareValuesBy(
                row,
                previous,
                CanvasRecoveryCheckpoint::acceptedRound,
                CanvasRecoveryCheckpoint::acceptedCandidateId,
                CanvasRecoveryCheckpoint::acceptedSequence,
            )
        if (accepted < 0) return
    }
    val newerPromise =
        promisedBallot?.let {
            com.kotlinfoundation.koko.domain.model
                .CanvasRecoveryBallot(row.promisedRound, row.promisedCandidateId) >=
                it
        }
    if (newerPromise == false) return
    if (row.acceptedValueJson.isNotEmpty() && (previous?.acceptedValueJson != row.acceptedValueJson || value == null)) {
        value = NearbyCrashRecoveryCodec.value(row.acceptedValueJson)
    }
    this.row = row
    durability.value = row
}

internal fun NearbyCrashRecoveryRound.cancelRecoveryRound() {
    when (this) {
        is NearbyCrashRecoveryRound.Acceptance -> complete.cancel()
        is NearbyCrashRecoveryRound.Promises -> complete.cancel()
    }
}

internal const val RECOVERY_HEARTBEAT_MILLIS = 1_000L
internal const val RECOVERY_LEADER_TIMEOUT_MILLIS = 6_000L
internal const val RECOVERY_ROUND_TIMEOUT_MILLIS = 12_000L
internal const val RECOVERY_BOOTSTRAP_TIMEOUT_MILLIS = 45_000L
internal const val RECOVERY_TRANSFER_TIMEOUT_MILLIS = 120_000L
internal const val RECOVERY_ERROR_LENGTH = 200
