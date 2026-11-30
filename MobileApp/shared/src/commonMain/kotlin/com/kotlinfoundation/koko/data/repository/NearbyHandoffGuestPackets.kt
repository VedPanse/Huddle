package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffAbort
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffCommit
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffComplete
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffDocumentPart
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffGrant
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffGrantAck
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffJoin
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffMessage
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffNotice
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffOffer
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPrepare
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPrepared
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPromoted
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffQuery
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffSeal
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.sync.withLock

/** Successor/member transitions require the current old-host binding before allocating staged state. */
@Suppress("TooManyFunctions")
internal class NearbyHandoffGuestPackets(
    private val owner: NearbyHostHandoff,
) {
    fun offer(
        person: NearbyPerson,
        message: HostHandoffOffer,
    ) {
        if (!admittedHost(person, message.activityId) || owner.source != null || owner.isRetired(message.proposalId)) return
        require(message.successorId == owner.binding.profile().id)
        val descriptor =
            HandoffDescriptor(
                message.proposalId,
                message.activityId,
                message.targetActivityId,
                person.profile.id,
                message.successorId,
                message.commitHash,
            )
        val existing = owner.guest
        if (existing != null) {
            require(existing.descriptor == descriptor && existing.sourceEndpoint == person.endpointId)
        } else {
            owner.guest = HandoffGuest(descriptor, person.endpointId, owner.binding.profile().id)
        }
    }

    fun prepareFromHost(
        person: NearbyPerson,
        message: HostHandoffPrepare,
    ) {
        if (!admittedHost(person, message.activityId) || owner.source != null || owner.isRetired(message.proposalId)) return
        val descriptor =
            HandoffDescriptor(
                message.proposalId,
                message.activityId,
                message.targetActivityId,
                person.profile.id,
                message.successorId,
                message.commitHash,
            )
        val existing = owner.guest
        if (message.successorId == owner.binding.profile().id) require(existing?.accepted == true) { "Accept hosting before preparing it." }
        val pending = existing ?: HandoffGuest(descriptor, person.endpointId, owner.binding.profile().id).also { owner.guest = it }
        require(pending.descriptor == descriptor && pending.sourceEndpoint == person.endpointId)
        pending.acceptPrepare(message)
    }

    suspend fun receive(
        person: NearbyPerson,
        message: HostHandoffMessage,
    ) {
        val pending = owner.guest ?: return
        when (message) {
            is HostHandoffJoin -> {
                join(pending, person, message)
            }

            is HostHandoffGrant -> {
                grant(pending, person, message)
            }

            is HostHandoffGrantAck -> {
                require(pending.isSuccessor)
                val grant = requireNotNull(pending.grants[person.profile.id])
                require(grant.endpoint == person.endpointId)
                pending.grants[person.profile.id] = grant.copy(acknowledged = true)
                maybePrepared(pending)
            }

            is HostHandoffSeal -> {
                seal(pending, person, message)
            }

            is HostHandoffDocumentPart -> {
                documentPart(pending, person, message)
            }

            is HostHandoffCommit -> {
                commit(pending, person, message)
            }

            is HostHandoffComplete -> {
                requireOldHost(pending, person)
                require(pending.promoted)
                pending.completed = true
            }

            is HostHandoffNotice -> {
                notice(pending, person, message)
            }

            is HostHandoffQuery -> {
                query(pending, person, message)
            }

            is HostHandoffAbort -> {
                abort(pending, person, message)
            }

            else -> {}
        }
    }

    suspend fun beginPeerJoin(pending: HandoffGuest) {
        val needsSuccessorGrant = !pending.isSuccessor && pending.credential.isEmpty()
        if (!needsSuccessorGrant || pending.joinSent || !pending.quiesced) return
        val target = owner.directory.people.singleOrNull { it.profile.id == pending.descriptor.successorId }
        if (target == null) {
            val endpoint = owner.directory.announcedEndpoint(pending.descriptor.successorId)
            if (endpoint != null) owner.directory.connect(endpoint, owner.binding.profile())
            pending.error = "Waiting for a direct nearby connection to the selected host. Keep discovery enabled."
            return
        }
        pending.error = null
        pending.successorEndpoint = target.endpointId
        pending.joinSent = true
        owner.send(target.endpointId, HostHandoffJoin(pending.descriptor.proposalId, pending.descriptor.activityId, pending.proof))
    }

    suspend fun maybePrepared(pending: HandoffGuest) {
        val awaitsPreparation = pending.isSuccessor && !pending.preparedSent && !pending.committed
        if (awaitsPreparation) {
            val sealedContentReady = pending.finalReady && pending.stagedDocument != null
            val admittedRosterReady = pending.hasGrants && pending.withdrawn.isEmpty()
            if (sealedContentReady && admittedRosterReady) {
                pending.preparedSent = true
                owner.send(pending.sourceEndpoint, HostHandoffPrepared(pending.descriptor.proposalId, pending.descriptor.activityId))
            }
        }
    }

    private suspend fun join(
        pending: HandoffGuest,
        person: NearbyPerson,
        message: HostHandoffJoin,
    ) {
        require(pending.isSuccessor && pending.members.isNotEmpty() && !pending.committed)
        require(person.profile.id in pending.members && person.profile.id != pending.selfId)
        requireHandoffCredential(message.proof)
        require(pending.successorProofs[person.profile.id] == message.proof) { "This person has no hosting transfer proof." }
        val previous = pending.grants[person.profile.id]
        require(previous == null || previous.endpoint == person.endpointId) { "This hosting transfer proof has already been used." }
        val grant =
            previous ?: HandoffGrant(person.endpointId, person.profile, handoffCredential()).also {
                pending.grants[person.profile.id] = it
            }
        owner.send(person.endpointId, HostHandoffGrant(message.proposalId, message.activityId, grant.credential))
    }

    private suspend fun grant(
        pending: HandoffGuest,
        person: NearbyPerson,
        message: HostHandoffGrant,
    ) {
        require(!pending.isSuccessor && pending.quiesced && person.profile.id == pending.descriptor.successorId)
        require(person.endpointId == pending.successorEndpoint)
        requireHandoffCredential(message.credential)
        require(pending.credential.isEmpty() || pending.credential == message.credential)
        pending.credential = message.credential
        owner.send(person.endpointId, HostHandoffGrantAck(message.proposalId, message.activityId))
    }

    private fun seal(
        pending: HandoffGuest,
        person: NearbyPerson,
        message: HostHandoffSeal,
    ) {
        requireOldHost(pending, person)
        require(pending.quiesced && message.revision >= 0 && message.generation in 0..message.revision)
        requireHandoffHash(message.snapshotHash)
        require(pending.seal == null || pending.seal == message)
        pending.seal = message
        owner.canvasChanged()
    }

    private fun documentPart(
        pending: HandoffGuest,
        person: NearbyPerson,
        message: HostHandoffDocumentPart,
    ) {
        requireOldHost(pending, person)
        require(pending.isSuccessor && pending.quiesced && pending.seal != null)
        if (pending.stagedDocument != null || pending.committed || pending.preparingDocument) return
        val assembler =
            pending.documentParts ?: HandoffDocumentParts(message.total, message.snapshotHash).also {
                pending.documentParts = it
            }
        val bytes = assembler.accept(message) ?: return
        pending.documentParts = null
        pending.preparingDocument = true
        owner.prepare(pending.descriptor.proposalId) {
            val document = CanvasDocumentCodec.decode(bytes.decodeToString(throwOnInvalidSequence = true))
            require(document.id == pending.descriptor.targetActivityId)
            require(document.revision == pending.seal?.revision && document.generation == pending.seal?.generation)
            owner.canvas.validateHandoffDocument(document)
            owner.operations.withLock {
                if (owner.guest !== pending || pending.committed) return@withLock
                pending.stagedDocument = document
                maybePrepared(pending)
                owner.changed()
            }
        }
    }

    private suspend fun commit(
        pending: HandoffGuest,
        person: NearbyPerson,
        message: HostHandoffCommit,
    ) {
        requireOldHost(pending, person)
        require(pending.isSuccessor && (pending.preparedSent || pending.promoted))
        requireHandoffCredential(message.commitToken)
        require(canvasSha256(message.commitToken.encodeToByteArray()) == pending.descriptor.commitHash)
        pending.committed = true
        pending.commitToken = message.commitToken
        if (!pending.promoted) {
            val document = requireNotNull(pending.stagedDocument)
            val grants = pending.grants.filterKeys { it !in pending.withdrawn }
            owner.binding.promote(
                HandoffPromotion(
                    pending.descriptor.targetActivityId,
                    document,
                    grants.values.associate { it.endpoint to it.profile },
                    grants.mapValues { it.value.credential },
                ),
            )
            pending.promoted = true
            pending.stagedDocument = null
            pending.documentParts = null
            pending.successorProofs.clear()
        }
        owner.send(pending.sourceEndpoint, HostHandoffPromoted(message.proposalId, message.activityId, message.commitToken))
    }

    private suspend fun notice(
        pending: HandoffGuest,
        person: NearbyPerson,
        message: HostHandoffNotice,
    ) {
        require(!pending.isSuccessor && pending.finalReady && pending.credential.isNotEmpty())
        val oldHost = person.endpointId == pending.sourceEndpoint && person.profile.id == pending.descriptor.sourceId
        val newHost = person.endpointId == pending.successorEndpoint && person.profile.id == pending.descriptor.successorId
        require(oldHost || newHost)
        requireHandoffCredential(message.commitToken)
        require(canvasSha256(message.commitToken.encodeToByteArray()) == pending.descriptor.commitHash)
        pending.committed = true
        owner.binding.rebind(
            HandoffRebind(
                pending.descriptor.targetActivityId,
                pending.descriptor.successorId,
                requireNotNull(pending.successorEndpoint),
                pending.credential,
            ),
        )
        owner.clear()
        owner.binding.changed()
    }

    private suspend fun query(
        pending: HandoffGuest,
        person: NearbyPerson,
        message: HostHandoffQuery,
    ) {
        if (!pending.isSuccessor || !pending.promoted) return
        val grant = pending.grants[person.profile.id] ?: return
        require(grant.endpoint == person.endpointId && grant.credential == message.credential && person.profile.id !in pending.withdrawn)
        owner.send(person.endpointId, HostHandoffNotice(message.proposalId, message.activityId, pending.commitToken))
    }

    private suspend fun abort(
        pending: HandoffGuest,
        person: NearbyPerson,
        message: HostHandoffAbort,
    ) {
        require(message.message.length <= HANDOFF_ERROR_LENGTH)
        if (person.endpointId == pending.sourceEndpoint && person.profile.id == pending.descriptor.sourceId) {
            if (!pending.committed) {
                owner.clear()
                owner.binding.showError(message.message)
            }
        } else if (pending.isSuccessor) {
            val grant = pending.grants[person.profile.id] ?: return
            require(grant.endpoint == person.endpointId)
            pending.withdrawn += person.profile.id
            if (pending.promoted) {
                owner.binding.withdrawSuccessorPeer(person.endpointId, pending.descriptor.targetActivityId)
            } else {
                owner.bestEffort(pending.sourceEndpoint, message)
            }
        }
    }

    private fun admittedHost(
        person: NearbyPerson,
        activityId: String,
    ): Boolean {
        val client = owner.binding.client() ?: return false
        return client.id == activityId && client.hostProfileId == person.profile.id && client.hostEndpoint == person.endpointId &&
            client.credential.isNotEmpty() && client.phase == NearbyActivityPhase.CANVAS
    }

    private fun requireOldHost(
        pending: HandoffGuest,
        person: NearbyPerson,
    ) {
        require(person.endpointId == pending.sourceEndpoint && person.profile.id == pending.descriptor.sourceId) {
            "Only the admitted host can authorize hosting transfer."
        }
    }
}
