package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryMessage
import com.kotlinfoundation.koko.data.source.nearby.RecoveryAccepted
import com.kotlinfoundation.koko.data.source.nearby.RecoveryArm
import com.kotlinfoundation.koko.data.source.nearby.RecoveryBootstrap
import com.kotlinfoundation.koko.data.source.nearby.RecoveryCommit
import com.kotlinfoundation.koko.data.source.nearby.RecoveryFetch
import com.kotlinfoundation.koko.data.source.nearby.RecoveryGrant
import com.kotlinfoundation.koko.data.source.nearby.RecoveryGrantAck
import com.kotlinfoundation.koko.data.source.nearby.RecoveryHeartbeat
import com.kotlinfoundation.koko.data.source.nearby.RecoveryHello
import com.kotlinfoundation.koko.data.source.nearby.RecoveryHelloAck
import com.kotlinfoundation.koko.data.source.nearby.RecoveryParentDecision
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPart
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPrepare
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPrepared
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPromise
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPropose
import com.kotlinfoundation.koko.data.source.nearby.RecoveryReadGrant
import com.kotlinfoundation.koko.data.source.nearby.RecoveryReadRequest
import com.kotlinfoundation.koko.data.source.nearby.RecoveryRejected
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson

/** Dispatches only authenticated process-local voting traffic. Native repository holds its operation mutex. */
internal class NearbyCrashRecoveryPackets(
    private val owner: NearbyCrashRecovery,
) {
    private val acceptor = NearbyCrashRecoveryAcceptor(owner)
    private val learner = NearbyCrashRecoveryLearner(owner)
    private val reads = NearbyRecoveryReadPackets(owner)
    private val children = NearbyRecoveryChildren(owner)

    suspend fun receive(
        person: NearbyPerson,
        message: NearbyCrashRecoveryMessage,
    ) = with(owner) {
        when (message) {
            is RecoveryBootstrap -> {
                bootstrap.receive(person, message)
            }

            is RecoveryHello -> {
                bootstrap.proof(person, message.groupId, message.proof, acknowledgement = false)
            }

            is RecoveryHelloAck -> {
                bootstrap.proof(person, message.groupId, message.proof, acknowledgement = true)
            }

            else -> {
                contexts[message.groupId]?.takeUnless { it.retired }?.let { context ->
                    context.requireBound(person.profile.id, person.endpointId)
                    route(context, person, message)
                }
            }
        }
    }

    private suspend fun route(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: NearbyCrashRecoveryMessage,
    ) = with(owner) {
        when (message) {
            is RecoveryPart -> {
                part(context, person, message)
            }

            is RecoveryPrepared -> {
                prepared(context, person, message)
            }

            is RecoveryArm -> {
                learner.arm(context, person, message)
            }

            is RecoveryHeartbeat -> {
                election.heartbeat(context, person, message)
            }

            is RecoveryGrant -> {
                election.grant(context, person, message)
            }

            is RecoveryGrantAck -> {
                require(message.candidateId in context.configuration.profileIds)
                val ballot = CanvasRecoveryBallot(message.round, message.candidateId)
                if (ballot < requireNotNull(context.promisedBallot)) return@with
                require(message.activityId == context.value?.document?.id && message.candidateId == context.selfId)
                require(ballot == context.acceptedBallot)
                context.grantAcks += person.profile.id
            }

            is RecoveryReadRequest -> {
                reads.request(context, person, message)
            }

            is RecoveryReadGrant -> {
                reads.grant(context, person, message)
            }

            is RecoveryParentDecision -> {
                children.receive(context, person, message)
            }

            else -> {
                consensus(context, person, message)
            }
        }
    }

    private fun consensus(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: NearbyCrashRecoveryMessage,
    ) {
        when (message) {
            is RecoveryPrepare -> {
                acceptor.prepare(context, person, message)
            }

            is RecoveryPromise -> {
                promise(context, person, message)
            }

            is RecoveryPropose -> {
                acceptor.header(context, person, message)
            }

            is RecoveryAccepted -> {
                accepted(context, person, message)
            }

            is RecoveryCommit -> {
                learner.commit(context, person, message)
            }

            is RecoveryFetch -> {
                fetch(context, person, message)
            }

            is RecoveryRejected -> {
                rejected(context, person, message)
            }

            else -> {
                error("This packet has a separate recovery phase guard.")
            }
        }
    }

    private fun part(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryPart,
    ) = with(owner) {
        val incoming = context.incoming?.takeIf { it.profileId == person.profile.id && it.message.requestId == message.requestId }
        val fetch = context.fetch?.takeIf { it.profileId == person.profile.id && it.requestId == message.requestId }
        when {
            message.requestId == context.configuration.groupId && context.bootstrapParts != null -> {
                require(person.endpointId == context.sourceEndpoint)
                context.bootstrapParts?.accept(message)?.let { encoded ->
                    context.bootstrapParts = null
                    launchRecovery { bootstrap.completeDocument(context, encoded) }
                }
            }

            incoming != null && !incoming.persisting -> {
                acceptProposalPart(context, person, incoming, message)
            }

            fetch != null -> {
                require(message.sha256 == fetch.sha256)
                if (fetch.parts == null) fetch.parts = NearbyCrashRecoveryParts(null, fetch.sha256)
                fetch.parts?.accept(message)?.let { fetch.complete.complete(it) }
            }
        }
    }

    private fun acceptProposalPart(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        incoming: NearbyCrashRecoveryIncoming,
        message: RecoveryPart,
    ) = with(owner) {
        val parts = requireNotNull(incoming.parts)
        val before = parts.receivedParts
        val encoded = parts.accept(message)
        val ballot = CanvasRecoveryBallot(incoming.message.round, incoming.message.candidateId)
        if (parts.receivedParts > before && ballot == context.promisedBallot) {
            if (incoming.message.adoption) context.remoteCampaign.progress(ballot, nowMillis())
            if (person.profile.id == context.leaderProfileId) {
                context.lastLeaderContact = nowMillis()
                context.lastProposalProgress = nowMillis()
            }
        }
        encoded?.let {
            incoming.persisting = true
            launchRecovery { acceptor.payload(context, incoming, it) }
        }
    }

    private suspend fun prepared(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryPrepared,
    ) = with(owner) {
        require(context.sourceEndpoint == null && message.valueSha256 == context.bootstrapSha256)
        context.prepared += person.profile.id
        context.contacts[person.profile.id] = nowMillis()
        bootstrap.maybePrepared(context)
    }

    private fun promise(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryPromise,
    ) {
        val round = context.round as? NearbyCrashRecoveryRound.Promises ?: return
        if (round.requestId != message.requestId || round.ballot != CanvasRecoveryBallot(message.round, message.candidateId)) return
        require(message.sequence >= 0 && CanvasRecoveryBallot(message.acceptedRound, message.acceptedCandidateId) <= round.ballot)
        require(message.acceptedCandidateId in context.configuration.profileIds)
        requireRecoveryHash(message.valueSha256)
        round.replies[person.profile.id] = message
        if (context.configuration.hasQuorum(round.replies.keys)) round.complete.complete(round.replies.toMap())
    }

    private fun accepted(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryAccepted,
    ) {
        if (owner.peerDelivery.accepted(context, person, message)) owner.replication.learnedByPeer(context, person, message)
        val round = context.round as? NearbyCrashRecoveryRound.Acceptance ?: return
        val correctBallot = round.ballot == CanvasRecoveryBallot(message.round, message.candidateId)
        val exactRequest = round.requestId == message.requestId && correctBallot
        val exactValue = round.sequence == message.sequence && round.valueSha256 == message.valueSha256
        if (exactRequest && exactValue) {
            round.voters += person.profile.id
            context.contacts[person.profile.id] = owner.nowMillis()
            round.lastProgress = owner.nowMillis()
            if (round.hasQuorum(context)) {
                round.complete.complete(round.voters.toSet())
            }
        }
    }

    private fun fetch(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryFetch,
    ) = with(owner) {
        val row = requireNotNull(context.row)
        if (row.acceptedValueSha256 == message.valueSha256) {
            // A successor may need our full accepted checkpoint before it can propose its adoption.
            val ballot = context.promisedBallot?.takeIf { it.candidateId == person.profile.id }
            launchRecovery {
                sendParts(
                    context,
                    person.profile.id,
                    message.requestId,
                    row.acceptedValueJson,
                    onProgress = { ballot?.let { context.remoteCampaign.progress(it, nowMillis()) } },
                )
            }
        }
    }

    private fun rejected(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryRejected,
    ) = with(owner) {
        if (context.round?.requestId == message.requestId) {
            context.contacts.remove(person.profile.id)
            mutable.value = mutable.value.copy(error = message.message.take(RECOVERY_ERROR_LENGTH))
        }
    }
}
