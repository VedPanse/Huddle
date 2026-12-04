package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.RecoveryAccepted
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPrepare
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPromise
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPropose
import com.kotlinfoundation.koko.data.source.nearby.RecoveryRejected
import com.kotlinfoundation.koko.data.source.nearby.withFreshWidgetGames
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryAcceptance
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryAcceptanceKind
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

/** Storage precedes every promise/acceptance response, including restoration after fresh explicit consent. */
internal class NearbyCrashRecoveryAcceptor(
    private val owner: NearbyCrashRecovery,
) {
    private val reads = NearbyRecoveryReadPackets(owner)

    fun prepare(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryPrepare,
    ) = with(owner) {
        val ballot = CanvasRecoveryBallot(message.round, message.candidateId)
        require(message.candidateId == person.profile.id && message.candidateId in context.configuration.profileIds)
        requireValidDrawingId(message.requestId)
        if (ballot < requireNotNull(context.promisedBallot)) return@with
        context.highestObservedBallot = maxOf(ballot, context.highestObservedBallot ?: ballot)
        launchRecovery {
            withTimeout(RECOVERY_BOOTSTRAP_TIMEOUT_MILLIS.milliseconds) { context.votingReady.await() }
            binding.ready(false, RECOVERING_HOST_MESSAGE)
            val promised = checkpoints.promise(context.configuration.groupId, context.configurationSha256, ballot).getOrThrow()
            operations.withLock {
                if (context.retired || contexts[context.configuration.groupId] !== context) return@withLock
                context.install(promised)
                if (context.promisedBallot != ballot) return@withLock
                context.remoteCampaign.promised(ballot, nowMillis())
                val reply =
                    RecoveryPromise(
                        context.configuration.groupId,
                        message.requestId,
                        ballot.round,
                        ballot.candidateId,
                        promised.acceptedRound,
                        promised.acceptedCandidateId,
                        promised.acceptedSequence,
                        promised.acceptedValueSha256,
                    )
                directory.send(person.endpointId, reply)
            }
        }
    }

    fun header(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryPropose,
    ) = with(owner) {
        require(message.candidateId == person.profile.id)
        val ballot = CanvasRecoveryBallot(message.round, message.candidateId)
        // A previously queued proposal may arrive after a durable newer promise. It has no authority,
        // but closing its proven transport would also discard the newer term's healthy channel.
        if (ballot < requireNotNull(context.promisedBallot)) return@with
        validateProposalHeader(message)
        context.incoming?.takeIf { it.profileId == person.profile.id && it.message.requestId == message.requestId }?.let {
            require(it.message == message) { "Conflicting duplicate recovery proposal." }
            return@with
        }
        val row = requireNotNull(context.row)
        if (row.acceptedRound == ballot.round && row.acceptedCandidateId == ballot.candidateId &&
            row.acceptedSequence == message.sequence
        ) {
            require(row.acceptedValueSha256 == message.valueSha256) { "Conflicting recovery checkpoint." }
            repeatAcceptance(context, person, message, ballot)
        } else {
            val pending = NearbyCrashRecoveryIncoming(person.profile.id, message)
            pending.parts = NearbyCrashRecoveryParts(message.payloadBytes, message.payloadSha256)
            context.incoming = pending
            if (ballot == context.promisedBallot && message.adoption) context.remoteCampaign.progress(ballot, nowMillis())
            if (ballot == context.promisedBallot && message.candidateId == context.leaderProfileId) {
                context.lastLeaderContact = nowMillis()
                context.lastProposalProgress = nowMillis()
            }
        }
    }

    private fun repeatAcceptance(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryPropose,
        ballot: CanvasRecoveryBallot,
    ) = with(owner) {
        launchRecovery {
            withTimeout(RECOVERY_BOOTSTRAP_TIMEOUT_MILLIS.milliseconds) { context.votingReady.await() }
            operations.withLock {
                if (!context.retired && context.acceptedBallot == ballot) {
                    directory.send(
                        person.endpointId,
                        RecoveryAccepted(
                            message.groupId,
                            message.requestId,
                            ballot.round,
                            ballot.candidateId,
                            message.sequence,
                            message.valueSha256,
                        ),
                    )
                }
            }
        }
    }

    /** A full payload is decoded/archived before its durable vote; late completion cannot rebind a replaced group. */
    @Suppress("TooGenericExceptionCaught")
    suspend fun payload(
        context: NearbyCrashRecoveryContext,
        incoming: NearbyCrashRecoveryIncoming,
        encoded: String,
    ) = with(owner) {
        val message = incoming.message
        val ballot = CanvasRecoveryBallot(message.round, message.candidateId)
        try {
            withTimeout(RECOVERY_BOOTSTRAP_TIMEOUT_MILLIS.milliseconds) { context.votingReady.await() }
            val value = reconstruct(context, message, encoded, ballot)
            val proposal = acceptance(context, message, ballot, value)
            val persisted = checkpoints.accept(proposal).getOrThrow()
            acknowledge(context, incoming, ballot, persisted)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            reject(context, incoming, ballot, error)
        }
    }

    private suspend fun reconstruct(
        context: NearbyCrashRecoveryContext,
        message: RecoveryPropose,
        encoded: String,
        ballot: CanvasRecoveryBallot,
    ): NearbyCrashRecoveryValue =
        with(owner) {
            if (message.adoption) {
                val source = NearbyCrashRecoveryCodec.value(encoded)
                val adopted = adoptionValue(source, message.activityId, ballot.candidateId, message.metadata)
                context.adoptedSource = source
                adopted
            } else {
                val (previous, previousValue) = operations.withLock { requireNotNull(context.row) to requireNotNull(context.value) }
                require(previous.acceptedValueSha256 == message.previousSha256) { "The voting checkpoint needs a full refresh." }
                require(previousValue.terminal == null) { "This voting group has closed." }
                if (previousValue.sources.isNotEmpty()) {
                    require(context.configuration.hasQuorum(message.previousVoters))
                    require(message.previousVoters.distinct().size == message.previousVoters.size)
                    require(message.previousVoters.all { it in context.configuration.profileIds })
                    val learned =
                        checkpoints
                            .committed(context.configuration.groupId, previous.acceptedSequence, previous.acceptedValueSha256)
                            .getOrThrow()
                    promoteArchives(context, previousValue, learned)
                }
                appendValue(previousValue, message, encoded)
            }
        }

    private fun acceptance(
        context: NearbyCrashRecoveryContext,
        message: RecoveryPropose,
        ballot: CanvasRecoveryBallot,
        value: NearbyCrashRecoveryValue,
    ): CanvasRecoveryAcceptance {
        require(value.leaderProfileId == ballot.candidateId && value.actorId in context.configuration.profileIds)
        value.terminal?.configuration?.let { configuration ->
            require(configuration.parentGroupId == message.groupId)
            if (!message.adoption) require(configuration.parentValueSha256 == message.previousSha256)
        }
        val encoded = NearbyCrashRecoveryCodec.value(value)
        require(canvasSha256(encoded.encodeToByteArray()) == message.valueSha256) {
            "The reconstructed checkpoint does not match its digest."
        }
        return CanvasRecoveryAcceptance(
            message.groupId,
            context.configurationSha256,
            ballot,
            message.sequence,
            message.previousSha256,
            encoded,
            message.valueSha256,
            if (message.adoption) CanvasRecoveryAcceptanceKind.ADOPT else CanvasRecoveryAcceptanceKind.APPEND,
        )
    }

    private suspend fun acknowledge(
        context: NearbyCrashRecoveryContext,
        incoming: NearbyCrashRecoveryIncoming,
        ballot: CanvasRecoveryBallot,
        persisted: CanvasRecoveryCheckpoint,
    ) = with(owner) {
        val message = incoming.message
        operations.withLock {
            if (context.retired || context.incoming !== incoming) return@withLock
            context.install(persisted)
            reads.learn(context, persisted)
            context.incoming = null
            context.lastLeaderContact = nowMillis()
            val endpoint = context.bindings.getValue(incoming.profileId)
            directory.send(
                endpoint,
                RecoveryAccepted(
                    message.groupId,
                    message.requestId,
                    ballot.round,
                    ballot.candidateId,
                    message.sequence,
                    message.valueSha256,
                ),
            )
            // Display the exact stroke already received on this voter while the host collects acknowledgements.
            val value = context.value
            val client = binding.client()
            val activeDecision = !message.adoption && context.active && active === context
            val ballotCurrent = context.promisedBallot == ballot && context.acceptedBallot == ballot
            if (activeDecision && ballotCurrent && value != null) {
                if (value.terminal == null && client != null && context.hasClientAdmission(client, value)) {
                    binding.refineSubmittedInk(value.document)
                }
            }
        }
    }

    private suspend fun reject(
        context: NearbyCrashRecoveryContext,
        incoming: NearbyCrashRecoveryIncoming,
        ballot: CanvasRecoveryBallot,
        error: Exception,
    ) = with(owner) {
        val message = incoming.message
        operations.withLock {
            if (!context.retired) {
                context.incoming = null
                directory.send(
                    context.bindings.getValue(incoming.profileId),
                    RecoveryRejected(
                        message.groupId,
                        message.requestId,
                        ballot.round,
                        ballot.candidateId,
                        error.message?.take(RECOVERY_ERROR_LENGTH) ?: "Checkpoint storage failed.",
                    ),
                )
            }
        }
    }

    private fun appendValue(
        previous: NearbyCrashRecoveryValue,
        message: RecoveryPropose,
        encoded: String,
    ): NearbyCrashRecoveryValue {
        val delta = CanvasDocumentCodec.decode(encoded)
        require(delta.id == previous.document.id && delta.id == message.activityId)
        require(delta.generation >= previous.document.generation && delta.revision >= previous.document.revision)
        val changes = delta.elements.associateBy { it.id }
        val deleted = message.deleted.toSet()
        require(changes.keys.intersect(deleted).isEmpty())
        val oldIds =
            previous.document.elements
                .map { it.id }
                .toSet()
        val elements =
            previous.document.elements
                .filterNot { it.id in deleted }
                .map { changes[it.id] ?: it } +
                delta.elements.filterNot { it.id in oldIds }
        return NearbyCrashRecoveryCodec.withDocument(message.metadata, delta.copy(elements = elements))
    }
}

internal fun adoptionValue(
    source: NearbyCrashRecoveryValue,
    targetId: String,
    candidateId: String,
    metadata: String? = null,
): NearbyCrashRecoveryValue {
    val sourceDocument = source.document
    val document: CanvasDocument
    val ancestors: List<CanvasHuddleAncestor>
    if (targetId == sourceDocument.id) {
        document = sourceDocument
        ancestors = source.ancestors
    } else {
        document = sourceDocument.copy(id = targetId).withFreshWidgetGames()
        val digest = canvasSha256(CanvasDocumentCodec.encode(sourceDocument).encodeToByteArray())
        val parent = CanvasHuddleAncestor(sourceDocument.id, sourceDocument.generation, sourceDocument.revision, digest)
        require(source.ancestors.size < CanvasHuddleLineageLimits.MAX_ANCESTORS) { "This huddle has reached its recovery ancestry limit." }
        ancestors = listOf(parent) + source.ancestors
    }
    val value =
        source.copy(
            document = document,
            leaderProfileId = candidateId,
            actorId = candidateId,
            ancestors = ancestors,
            documentHostProfileId = if (targetId == sourceDocument.id) source.documentHostProfileId else candidateId,
            sources = if (targetId == sourceDocument.id) source.sources else listOf(recoverySourcePatch(source, document)) + source.sources,
        )
    return if (metadata == null) {
        value
    } else {
        NearbyCrashRecoveryCodec.withDocument(metadata, document).also {
            require(it.ancestors == ancestors && it.leaderProfileId == candidateId && it.terminal == source.terminal)
            require(it.documentHostProfileId == value.documentHostProfileId)
            require(it.sources == value.sources)
        }
    }
}

private const val RECOVERY_METADATA_BYTES = 64 * 1024

private fun validateProposalHeader(message: RecoveryPropose) {
    requireValidDrawingId(message.requestId)
    requireValidDrawingId(message.activityId)
    requireRecoveryHash(message.previousSha256)
    requireRecoveryHash(message.valueSha256)
    require(message.deleted.size <= CanvasLimits.MAX_ELEMENTS && message.deleted.distinct().size == message.deleted.size)
    message.deleted.forEach(::requireValidDrawingId)
    require(message.metadata.encodeToByteArray().size <= RECOVERY_METADATA_BYTES)
}
