package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffAbort
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffAnswer
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffCommit
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffComplete
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffDocumentPart
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffFinalReady
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffMessage
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffNotice
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPrepare
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPrepared
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPromoted
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffQuiesced
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffSeal
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.milliseconds

/** Old-host packet transitions never await another peer's acknowledgement under the repository lock. */
internal class NearbyHandoffSourcePackets(
    private val owner: NearbyHostHandoff,
) {
    suspend fun receive(
        person: NearbyPerson,
        message: HostHandoffMessage,
    ) {
        val pending = owner.source ?: return
        val expected = pending.members[person.endpointId] ?: return
        require(expected.id == person.profile.id)
        when (message) {
            is HostHandoffAnswer -> {
                answer(pending, person, message)
            }

            is HostHandoffQuiesced -> {
                quiesced(pending, person)
            }

            is HostHandoffFinalReady -> {
                finalReady(pending, person, message)
            }

            is HostHandoffPrepared -> {
                prepared(pending, person)
            }

            is HostHandoffPromoted -> {
                promoted(pending, person, message)
            }

            is HostHandoffAbort -> {
                abort(pending, message)
            }

            else -> {}
        }
    }

    private fun quiesced(
        pending: HandoffSource,
        person: NearbyPerson,
    ) {
        require(pending.accepted && !pending.commitDecided)
        pending.quiesced += person.endpointId
        if (pending.allQuiesced && !pending.isPreparing) prepare(pending)
    }

    private fun finalReady(
        pending: HandoffSource,
        person: NearbyPerson,
        message: HostHandoffFinalReady,
    ) {
        require(pending.seal?.snapshotHash == message.snapshotHash && person.endpointId in pending.quiesced)
        pending.finalReady += person.endpointId
    }

    private fun prepared(
        pending: HandoffSource,
        person: NearbyPerson,
    ) {
        require(person.endpointId == pending.successorEndpoint && pending.seal != null && pending.allQuiesced)
        pending.prepared = true
    }

    private suspend fun abort(
        pending: HandoffSource,
        message: HostHandoffAbort,
    ) {
        require(message.message.length <= HANDOFF_ERROR_LENGTH)
        if (!pending.commitDecided) {
            owner.abortSource(message.message)
        } else if (pending.commitFenced) {
            owner.bestEffort(
                pending.successorEndpoint,
                HostHandoffCommit(pending.descriptor.proposalId, pending.descriptor.activityId, pending.commitToken),
            )
        }
    }

    private suspend fun answer(
        pending: HandoffSource,
        person: NearbyPerson,
        message: HostHandoffAnswer,
    ) {
        require(person.endpointId == pending.successorEndpoint)
        if (!message.accepted) {
            if (!pending.commitDecided) owner.abortSource("The selected person declined hosting.")
            return
        }
        if (pending.accepted) return
        owner.requireSourceMembers(pending)
        pending.accepted = true
        val descriptor = pending.descriptor
        pending.members.entries.sortedBy { it.key != pending.successorEndpoint }.forEach { (endpoint, profile) ->
            val successor = endpoint == pending.successorEndpoint
            owner.send(
                endpoint,
                HostHandoffPrepare(
                    descriptor.proposalId,
                    descriptor.activityId,
                    descriptor.targetActivityId,
                    descriptor.successorId,
                    descriptor.commitHash,
                    pending.members.asHandoffMembers(),
                    proof = if (successor) "" else pending.proofs.getValue(profile.id),
                    successorProofs = if (successor) pending.proofs else emptyMap(),
                ),
            )
        }
    }

    private fun prepare(pending: HandoffSource) {
        pending.isPreparing = true
        owner.prepare(pending.descriptor.proposalId) work@{
            val document = owner.canvas.handoffDocument()
            val sourceHash = canvasSha256(CanvasDocumentCodec.encode(document).encodeToByteArray())
            val encoded = CanvasDocumentCodec.encode(document.copy(id = pending.descriptor.targetActivityId)).encodeToByteArray()
            val targetHash = canvasSha256(encoded)
            val valid =
                owner.operations.withLock {
                    if (owner.source !== pending) return@withLock false
                    owner.requireSourceMembers(pending)
                    pending.seal =
                        HostHandoffSeal(
                            pending.descriptor.proposalId,
                            pending.descriptor.activityId,
                            document.revision,
                            document.generation,
                            sourceHash,
                        )
                    pending.encodedDocument = encoded
                    pending.members.keys.forEach { endpoint ->
                        owner.canvas.admitted(endpoint)
                        owner.send(endpoint, requireNotNull(pending.seal))
                    }
                    owner.changed()
                    true
                }
            if (!valid) return@work
            val count = (encoded.size + HANDOFF_CHUNK_BYTES - 1) / HANDOFF_CHUNK_BYTES
            repeat(count) { index ->
                val active = owner.operations.withLock { owner.source === pending && !pending.commitDecided }
                if (!active) return@work
                val start = index * HANDOFF_CHUNK_BYTES
                val bytes = encoded.copyOfRange(start, minOf(start + HANDOFF_CHUNK_BYTES, encoded.size))
                owner.sendDelivered(
                    pending.successorEndpoint,
                    HostHandoffDocumentPart(
                        pending.descriptor.proposalId,
                        pending.descriptor.activityId,
                        index,
                        encoded.size,
                        targetHash,
                        Base64.encode(bytes),
                    ),
                ) { owner.source === pending && !pending.commitDecided }
                owner.operations.withLock { if (owner.source === pending) owner.changed() }
                delay(HANDOFF_PAGE_YIELD_MILLIS.milliseconds)
            }
        }
    }

    private suspend fun promoted(
        pending: HandoffSource,
        person: NearbyPerson,
        message: HostHandoffPromoted,
    ) {
        require(pending.commitFenced && person.endpointId == pending.successorEndpoint && message.commitToken == pending.commitToken)
        pending.members.keys.filterNot { it == pending.successorEndpoint }.forEach { endpoint ->
            owner.send(endpoint, HostHandoffNotice(pending.descriptor.proposalId, pending.descriptor.activityId, pending.commitToken))
        }
        owner.send(pending.successorEndpoint, HostHandoffComplete(pending.descriptor.proposalId, pending.descriptor.activityId))
        owner.binding.finishSource()
        owner.clear()
        owner.binding.changed()
    }
}

private const val HANDOFF_PAGE_YIELD_MILLIS = 2L
