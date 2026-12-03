package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.RecoveryArm
import com.kotlinfoundation.koko.data.source.nearby.RecoveryBootstrap
import com.kotlinfoundation.koko.data.source.nearby.RecoveryHello
import com.kotlinfoundation.koko.data.source.nearby.RecoveryHelloAck
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPrepared
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryStatus
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

/** Fresh private pair grants preflight the complete admitted roster before it can form a voting group. */
internal class NearbyCrashRecoveryBootstrap(
    private val owner: NearbyCrashRecovery,
) {
    suspend fun formHost(reauthorizedProfileId: String?) =
        with(owner) {
            val host = operations.withLock { binding.host()?.takeIf { it.studio.phase == NearbyActivityPhase.CANVAS } } ?: return@with
            if (host.hasDisconnectedMembers && operations.withLock { active == null }) return@with
            val roster = operations.withLock { host.admittedProfiles.map { Participant(it.id, it.displayName) }.sortedBy { it.id } }
            var old = operations.withLock { active?.takeIf { !it.retired } }
            if (old?.configuration?.profileIds == roster.map { it.id }.toSet() && reauthorizedProfileId == null) {
                replication.read(old, uuid4().toString(), old.selfId)
                operations.withLock { binding.resume() }
                return@with
            }
            if (old != null && reauthorizedProfileId in old.configuration.profileIds) {
                reauthorize(old)
                old = operations.withLock { active }
            }
            val document = operations.withLock { binding.document() }
            val ancestry = old?.value?.ancestors ?: binding.ancestry(document.id)
            val initial = NearbyCrashRecoveryValue(document, binding.profile().id, uuid4().toString(), binding.profile().id, ancestry)
            val configuration =
                NearbyCrashRecoveryConfiguration(
                    uuid4().toString(),
                    document.id,
                    roster,
                    old?.configuration?.groupId,
                    old?.row?.acceptedValueSha256,
                )
            val prepared = createHost(configuration, initial)
            prepareAll(prepared, reauthorize = false)
            var terminalSha: String? = null
            var parentVoters: Set<String> = emptySet()
            if (old != null) {
                val terminal =
                    NearbyCrashRecoveryTerminal(
                        NearbyCrashRecoveryTerminalKind.RECONFIGURE,
                        configuration,
                        binding.profile().id,
                        prepared.bootstrapSha256,
                    )
                parentVoters = replication.terminal(old, terminal)
                terminalSha = requireNotNull(old.row).acceptedValueSha256
            }
            arm(prepared, terminalSha, parentVoters)
        }

    private suspend fun reauthorize(context: NearbyCrashRecoveryContext) =
        with(owner) {
            // Fresh explicit admission is the authority for these new links; durable promises are retained verbatim.
            val refreshed = createHost(context.configuration, requireNotNull(context.value), reauthorize = true)
            prepareAll(refreshed, reauthorize = true)
            election.campaign(refreshed, retainActivity = true)
            check(refreshed.value?.leaderProfileId == binding.profile().id) { "A newer host already owns this recovery group." }
            active = refreshed
        }

    private suspend fun createHost(
        configuration: NearbyCrashRecoveryConfiguration,
        value: NearbyCrashRecoveryValue,
        reauthorize: Boolean = false,
    ): NearbyCrashRecoveryContext =
        with(owner) {
            val ownId = binding.profile().id
            val proofs =
                configuration.profileIds.associateWith { receiver ->
                    configuration.profileIds.filterNot { it == receiver }.associateWith { recoveryProof() }
                }
            val encoded = NearbyCrashRecoveryCodec.configuration(configuration)
            val outgoing = configuration.profileIds.filterNot { it == ownId }.associateWith { proofs.getValue(it).getValue(ownId) }
            val context =
                NearbyCrashRecoveryContext(
                    configuration,
                    encoded,
                    canvasSha256(encoded.encodeToByteArray()),
                    null,
                    proofs.getValue(ownId),
                    outgoing,
                    ownId,
                )
            context.bootstrapSha256 = NearbyCrashRecoveryCodec.hash(value)
            context.value = value
            context.reauthorizing = reauthorize
            val row = checkpoints.get(configuration.groupId).getOrThrow()
            if (row != null) {
                require(reauthorize && row.configurationSha256 == context.configurationSha256 && row.status !in RECOVERY_TERMINAL_STATUSES)
                context.install(row)
            } else {
                val initial = initialRow(context, value, nowMillis())
                context.install(checkpoints.create(initial).getOrThrow())
            }
            operations.withLock {
                require(binding.host()?.id == value.document.id) { "The native host changed before recovery was prepared." }
                contexts.entries.removeAll { it.value.retired }
                contexts[configuration.groupId]?.retired = true
                contexts[configuration.groupId] = context
                distribute(context, value, proofs, reauthorize)
                context.prepared += ownId
                mutable.value =
                    NearbyCrashRecoveryState(configuration.groupId, NearbyCrashRecoveryStage.FORMING, ownId, 1, configuration.quorum)
            }
            configuration.profileIds.filterNot { it == ownId }.forEach { id ->
                sendParts(context, id, configuration.groupId, NearbyCrashRecoveryCodec.value(value))
            }
            if (configuration.profileIds.size == 1) context.bootstrapReady.complete(Unit)
            context
        }

    /** Private per-recipient grants are emitted only while native admission ownership is serialized. */
    private suspend fun distribute(
        context: NearbyCrashRecoveryContext,
        value: NearbyCrashRecoveryValue,
        proofs: Map<String, Map<String, String>>,
        reauthorize: Boolean,
    ) = with(owner) {
        val configuration = context.configuration
        val ownId = context.selfId
        val encoded = context.configurationJson
        val people = directory.people.associateBy { it.profile.id }
        configuration.profileIds.filterNot { it == ownId }.forEach { id ->
            val endpoint =
                requireNotNull(
                    people[id],
                ) { "Reconnect every admitted person before changing the recovery group." }.endpointId
            val admitted = endpoint in binding.host()?.endpoints.orEmpty()
            val previous = active
            val proven = previous != null && previous.bindings[id] == endpoint && id in previous.liveBindings
            require(admitted || proven) { "This person needs a fresh invitation or the retained private reconnect proof." }
            context.bindings[id] = endpoint
            context.liveBindings += id
            context.profiles[id] = requireNotNull(people[id]).profile
            val incoming = proofs.getValue(id)
            val outgoing = configuration.profileIds.filterNot { it == id }.associateWith { proofs.getValue(it).getValue(id) }
            directory.send(
                endpoint,
                RecoveryBootstrap(
                    configuration.groupId,
                    value.document.id,
                    encoded,
                    context.configurationSha256,
                    incoming,
                    outgoing,
                    context.bootstrapSha256,
                    NearbyCrashRecoveryCodec.value(value).encodeToByteArray().size,
                    reauthorize,
                ),
            )
        }
    }

    private suspend fun prepareAll(
        context: NearbyCrashRecoveryContext,
        reauthorize: Boolean,
    ) = with(owner) {
        operations.withLock { hello(context) }
        withTimeout(RECOVERY_BOOTSTRAP_TIMEOUT_MILLIS.milliseconds) { context.bootstrapReady.await() }
        operations.withLock {
            require(context.prepared == context.configuration.profileIds && !context.retired)
            context.active = reauthorize
            if (reauthorize) context.votingReady.complete(Unit)
        }
    }

    suspend fun receive(
        person: NearbyPerson,
        message: RecoveryBootstrap,
    ) = with(owner) {
        val client = requireNotNull(binding.client()) { "Accept an invitation before configuring recovery." }
        client.requireHost(person, message.activityId)
        require(client.credential.isNotEmpty() && client.phase == NearbyActivityPhase.CANVAS)
        require(canvasSha256(message.configuration.encodeToByteArray()) == message.configurationSha256)
        val configuration = NearbyCrashRecoveryCodec.configuration(message.configuration)
        val self = binding.profile().id
        val profiles = configuration.profileIds
        require(configuration.groupId == message.groupId && self in profiles && client.hostProfileId in profiles)
        val expected = configuration.profileIds - self
        require(message.incomingProofs.keys == expected && message.outgoingProofs.keys == expected)
        (message.incomingProofs.values + message.outgoingProofs.values).forEach(::requireHandoffCredential)
        contexts.entries.removeAll { it.value.retired }
        require(contexts.size < MAX_RECOVERY_CONTEXTS || message.groupId in contexts) { "Too many pending recovery configurations." }
        val previous = contexts[message.groupId]
        require(previous == null || message.reauthorize) { "This recovery group was already configured." }
        previous?.retired = true
        val incoming = message.incomingProofs
        val outgoing = message.outgoingProofs
        val context =
            NearbyCrashRecoveryContext(
                configuration,
                message.configuration,
                message.configurationSha256,
                person.endpointId,
                incoming,
                outgoing,
                self,
            )
        context.bootstrapSha256 = message.valueSha256
        context.bootstrapParts = NearbyCrashRecoveryParts(message.valueBytes, message.valueSha256)
        context.reauthorizing = message.reauthorize
        context.bindings[person.profile.id] = person.endpointId
        context.liveBindings += person.profile.id
        context.profiles[person.profile.id] = person.profile
        contexts[message.groupId] = context
        hello(context)
    }

    suspend fun hello(context: NearbyCrashRecoveryContext) =
        with(owner) {
            context.outgoingProofs.forEach { (id, proof) ->
                directory.people.singleOrNull { it.profile.id == id }?.let { person ->
                    val needsProof = context.bindings[id] != person.endpointId || id !in context.liveBindings
                    if (person.endpointId in directory.connectedEndpoints && needsProof) {
                        directory.send(person.endpointId, RecoveryHello(context.configuration.groupId, proof))
                    }
                }
            }
        }

    suspend fun proof(
        person: NearbyPerson,
        groupId: String,
        proof: String,
        acknowledgement: Boolean,
    ) = with(owner) {
        val context = contexts[groupId] ?: return@with
        require(
            !context.retired && context.incomingProofs[person.profile.id] == proof,
        ) { "This recovery channel has no private admission proof." }
        val oldEndpoint = context.bindings[person.profile.id]
        require(oldEndpoint == null || oldEndpoint == person.endpointId || oldEndpoint !in directory.connectedEndpoints)
        context.bindings[person.profile.id] = person.endpointId
        context.liveBindings += person.profile.id
        context.profiles[person.profile.id] = person.profile
        context.contacts[person.profile.id] = nowMillis()
        if (!acknowledgement) {
            directory.send(person.endpointId, RecoveryHelloAck(groupId, context.outgoingProofs.getValue(person.profile.id)))
        }
        maybePrepared(context)
    }

    suspend fun completeDocument(
        context: NearbyCrashRecoveryContext,
        encoded: String,
    ) = with(owner) {
        val value = NearbyCrashRecoveryCodec.value(encoded)
        require(value.document.id == binding.client()?.id && value.leaderProfileId == binding.client()?.hostProfileId)
        val existing = checkpoints.get(context.configuration.groupId).getOrThrow()
        val row =
            if (existing == null) {
                require(!context.reauthorizing) { "The previous voting promise is unavailable; fresh membership cannot erase it." }
                checkpoints.create(initialRow(context, value, nowMillis())).getOrThrow()
            } else {
                require(
                    context.reauthorizing && existing.configurationSha256 == context.configurationSha256 &&
                        existing.status !in RECOVERY_TERMINAL_STATUSES,
                )
                existing
            }
        operations.withLock {
            if (contexts[context.configuration.groupId] !== context || context.retired) return@withLock
            context.install(row)
            context.bootstrapParts = null
            maybePrepared(context)
        }
    }

    suspend fun maybePrepared(context: NearbyCrashRecoveryContext) =
        with(owner) {
            if (context.row == null || context.bindings.keys != context.configuration.profileIds - context.selfId) return@with
            if (context.reauthorizing) {
                context.active = true
                context.votingReady.complete(Unit)
                active = context
            }
            if (context.sourceEndpoint == null) {
                if (context.prepared == context.configuration.profileIds) context.bootstrapReady.complete(Unit)
            } else if (!context.announced) {
                context.announced = true
                directory.send(context.sourceEndpoint, RecoveryPrepared(context.configuration.groupId, context.bootstrapSha256))
            }
        }

    suspend fun arm(
        context: NearbyCrashRecoveryContext,
        terminalSha: String?,
        parentVoters: Set<String>,
    ) = with(owner) {
        val row = requireNotNull(context.row)
        val voters = context.prepared.toList()
        require(context.configuration.hasQuorum(voters))
        val committed = checkpoints.committed(context.configuration.groupId, row.acceptedSequence, row.acceptedValueSha256).getOrThrow()
        operations.withLock {
            context.install(committed)
            if (context.promisedBallot != context.acceptedBallot) {
                context.active = true
                context.votingReady.complete(Unit)
                active = context
                binding.ready(false, "A newer successor term is being chosen…")
                return@withLock
            }
            context.active = true
            context.votingReady.complete(Unit)
            context.committedVoters = voters.toSet()
            context.lastLeaderContact = nowMillis()
            active?.takeIf { it !== context }?.retired = true
            active = context
            context.configuration.profileIds.filterNot { it == context.selfId }.forEach { id ->
                directory.send(
                    context.bindings.getValue(id),
                    RecoveryArm(context.configuration.groupId, row.acceptedValueSha256, voters, terminalSha, parentVoters.toList()),
                )
            }
            mutable.value =
                NearbyCrashRecoveryState(
                    context.configuration.groupId,
                    NearbyCrashRecoveryStage.ACTIVE,
                    context.selfId,
                    voters.size,
                    context.configuration.quorum,
                )
            binding.resume()
        }
    }
}

private fun initialRow(
    context: NearbyCrashRecoveryContext,
    value: NearbyCrashRecoveryValue,
    nowMillis: Long,
): CanvasRecoveryCheckpoint {
    val encoded = NearbyCrashRecoveryCodec.value(value)
    return CanvasRecoveryCheckpoint(
        context.configuration.groupId,
        context.selfId,
        context.configurationJson,
        context.configurationSha256,
        0,
        value.leaderProfileId,
        0,
        value.leaderProfileId,
        0,
        encoded,
        canvasSha256(encoded.encodeToByteArray()),
        updatedAtEpochMillis = nowMillis,
    )
}

internal fun recoveryProof(): String = uuid4().toString().replace("-", "")

internal val RECOVERY_TERMINAL_STATUSES =
    setOf(CanvasRecoveryStatus.TERMINAL, CanvasRecoveryStatus.LEFT, CanvasRecoveryStatus.HANDOFF_COMMITTED)
private const val MAX_RECOVERY_CONTEXTS = 3
