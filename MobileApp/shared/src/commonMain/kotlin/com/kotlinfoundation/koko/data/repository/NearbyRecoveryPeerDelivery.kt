package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.RecoveryAccepted
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPropose
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryLimits
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/**
 * Ordered checkpoint fanout, independent of the majority wait. Each proven peer finishes accepting
 * one proposal before receiving the next; a quicker majority cannot abandon its slower copies.
 * All public methods are called while the owner's operations mutex is held.
 */
internal class NearbyRecoveryPeerDelivery(private val owner: NearbyCrashRecovery) {
    private class Plan(val header: RecoveryPropose, val payload: String, val bytes: Int) {
        var references = 0
    }

    private data class PlanKey(val context: NearbyCrashRecoveryContext, val requestId: String)
    private class Pending(val plan: Plan) {
        val accepted = CompletableDeferred<Unit>()
    }

    private class Peer(
        val context: NearbyCrashRecoveryContext,
        val profileId: String,
        val endpoint: String,
        val incarnation: Long,
        val ballot: CanvasRecoveryBallot,
        val incomingProof: String,
        val outgoingProof: String,
    ) {
        val queue = ArrayDeque<Pending>()
        var current: Pending? = null
        var bytes = 0
        var job: Job? = null
        var failed = false
    }

    private val peers = mutableMapOf<NearbyCrashRecoveryContext, MutableMap<String, Peer>>()
    private val plans = mutableMapOf<PlanKey, Plan>()
    private var retainedBytes = 0

    /** Raw payloads are retained once across recipients; queue bounds include the in-flight item. */
    fun enqueue(context: NearbyCrashRecoveryContext, profileId: String, header: RecoveryPropose, payload: String) {
        val endpoint = context.bindings[profileId] ?: return
        val incarnation = owner.directory.connectionId(endpoint) ?: return
        val incomingProof = context.incomingProofs[profileId] ?: return
        val outgoingProof = context.outgoingProofs[profileId] ?: return
        val ballot = CanvasRecoveryBallot(header.round, header.candidateId)
        if (context.retired || owner.contexts[header.groupId] !== context || profileId !in context.liveBindings ||
            profileId !in context.configuration.profileIds || ballot != context.promisedBallot ||
            header.candidateId != context.selfId || owner.directory[endpoint]?.profile?.id != profileId
        ) return
        val group = peers.getOrPut(context) { mutableMapOf() }
        val previous = group[profileId]
        val sameChannel = previous?.let {
            it.endpoint == endpoint && it.incarnation == incarnation && it.ballot == ballot &&
                it.incomingProof == incomingProof && it.outgoingProof == outgoingProof
        } == true
        val peer = if (sameChannel) requireNotNull(previous) else {
            previous?.let(::retire)
            Peer(context, profileId, endpoint, incarnation, ballot, incomingProof, outgoingProof).also { group[profileId] = it }
        }
        if (peer.failed) return
        peer.queue.firstOrNull { it.plan.header.requestId == header.requestId }?.let {
            require(it.plan.header == header && it.plan.payload == payload) { "Conflicting queued recovery proposal." }
            return
        }
        val key = PlanKey(context, header.requestId)
        val retained = plans[key]
        val plan = retained ?: run {
            require(header.payloadBytes in 1..CanvasRecoveryLimits.MAX_VALUE_BYTES)
            require(payload.encodeToByteArray().size == header.payloadBytes) { "Invalid queued recovery payload size." }
            Plan(
                header.copy(deleted = header.deleted.toList(), previousVoters = header.previousVoters.toList()),
                payload,
                header.payloadBytes + NearbyProtocol.encode(header).size,
            )
        }
        require(plan.header == header && plan.payload == payload) { "Conflicting queued recovery proposal." }
        if (peer.queue.size >= MAX_PEER_MESSAGES || peer.bytes.toLong() + plan.bytes > MAX_PEER_BYTES ||
            retained == null && retainedBytes.toLong() + plan.bytes > MAX_RETAINED_BYTES
        ) {
            pause(peer)
            return
        }
        if (retained == null) {
            plans[key] = plan
            retainedBytes += plan.bytes
        }
        plan.references++
        peer.queue.addLast(Pending(plan))
        peer.bytes += plan.bytes
        if (peer.job == null) {
            val job = owner.scope.launch(start = CoroutineStart.LAZY) { work(peer) }
            peer.job = job
            job.start()
        }
    }

    /** A late exact acceptance still advances that peer's FIFO after the majority round has ended. */
    fun accepted(context: NearbyCrashRecoveryContext, person: NearbyPerson, packet: RecoveryAccepted): Boolean {
        val peer = peers[context]?.get(person.profile.id) ?: return false
        val pending = peer.current ?: return false
        val header = pending.plan.header
        val matching = packet.groupId == header.groupId && packet.requestId == header.requestId &&
            packet.round == header.round && packet.candidateId == header.candidateId &&
            packet.sequence == header.sequence && packet.valueSha256 == header.valueSha256
        if (!matching || person.endpointId != peer.endpoint || !current(peer)) return false
        context.contacts[peer.profileId] = owner.nowMillis()
        return pending.accepted.complete(Unit)
    }

    /** Retirement cancels only the worker's await, never its independently owned native send ticket. */
    fun close(context: NearbyCrashRecoveryContext) {
        peers.remove(context)?.values?.forEach(::retire)
    }

    fun reset() {
        peers.values.flatMap { it.values }.forEach(::retire)
        peers.clear()
    }

    private fun current(peer: Peer): Boolean = with(owner) {
        val context = peer.context
        !peer.failed && !context.retired && contexts[context.configuration.groupId] === context &&
            peers[context]?.get(peer.profileId) === peer && context.promisedBallot == peer.ballot &&
            peer.profileId in context.liveBindings && context.bindings[peer.profileId] == peer.endpoint &&
            context.incomingProofs[peer.profileId] == peer.incomingProof && context.outgoingProofs[peer.profileId] == peer.outgoingProof &&
            directory.connectionCurrent(peer.endpoint, peer.incarnation) && directory[peer.endpoint]?.profile?.id == peer.profileId
    }

    private suspend fun work(peer: Peer) {
        val job = currentCoroutineContext().job
        try {
            while (true) {
                val pending = owner.operations.withLock {
                    if (!current(peer)) {
                        discard(peer)
                        peer.job = null
                        null
                    } else if (peer.queue.isEmpty()) {
                        peer.job = null
                        null
                    } else peer.queue.first().also { peer.current = it }
                } ?: return
                try {
                    deliver(peer, pending)
                } catch (_: TimeoutCancellationException) {
                    owner.operations.withLock { if (current(peer)) pause(peer, cancelWorker = false) }
                    return
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    owner.operations.withLock { if (current(peer)) pause(peer, cancelWorker = false) }
                    return
                } finally {
                    withContext(NonCancellable) { owner.operations.withLock { finish(peer, pending) } }
                }
            }
        } finally {
            withContext(NonCancellable) {
                owner.operations.withLock {
                    if (peer.job === job) {
                        peer.job = null
                        peer.failed = true
                        discard(peer)
                    }
                }
            }
        }
    }

    private suspend fun deliver(peer: Peer, pending: Pending) = with(owner) {
        val requestId = pending.plan.header.requestId
        val stillCurrent = { current(peer) }
        // The scheduler retains these small callbacks, not the large immutable payload plan.
        val onProgress = {
            if (current(peer)) {
                peer.context.lastProposalProgress = nowMillis()
                val round = peer.context.round as? NearbyCrashRecoveryRound.Acceptance
                if (round?.requestId == requestId && round.ballot == peer.ballot) round.lastProgress = nowMillis()
            }
        }
        withTimeout(RECOVERY_TRANSFER_TIMEOUT_MILLIS.milliseconds) {
            send(peer.context, peer.profileId, pending.plan.header, stillCurrent = stillCurrent, onProgress = onProgress)
            sendParts(
                peer.context, peer.profileId, pending.plan.header.requestId, pending.plan.payload,
                stillCurrent = stillCurrent, onProgress = onProgress,
            )
            awaitReceipt(peer, pending)
        }
    }

    /** A lost vote receipt must not strand this voter's FIFO. Replay only the header after all pages were delivered. */
    private suspend fun awaitReceipt(peer: Peer, pending: Pending) = withTimeout(RECOVERY_ROUND_TIMEOUT_MILLIS.milliseconds) {
        val accepted = pending.accepted
        if (withTimeoutOrNull(RECEIPT_PROBE_DELAY_MILLIS.milliseconds) { accepted.await() } == null) {
            owner.operations.withLock {
                val guard = NearbyOutboundGuard { !accepted.isCompleted && current(peer) }
                if (guard.current()) owner.directory.enqueue(peer.endpoint, pending.plan.header, guard)
            }
            accepted.await()
        }
    }

    private fun pause(peer: Peer, cancelWorker: Boolean = true) {
        peer.context.contacts.remove(peer.profileId)
        peer.failed = true
        if (cancelWorker) peer.job?.cancel(StaleNearbyDelivery())
        discard(peer)
        owner.binding.error(IllegalStateException("Checkpoint delivery paused. Reconnect to catch up."))
    }

    private fun retire(peer: Peer) {
        peer.failed = true
        peer.job?.cancel(StaleNearbyDelivery())
        discard(peer)
    }

    private fun discard(peer: Peer) {
        peer.queue.toList().forEach { finish(peer, it) }
    }

    private fun finish(peer: Peer, pending: Pending) {
        if (!peer.queue.remove(pending)) return
        if (peer.current === pending) peer.current = null
        pending.accepted.cancel()
        peer.bytes -= pending.plan.bytes
        val plan = pending.plan
        plan.references--
        if (plan.references == 0) {
            plans.remove(PlanKey(peer.context, plan.header.requestId))
            retainedBytes -= plan.bytes
        }
    }

    private companion object {
        const val RECEIPT_PROBE_DELAY_MILLIS = RECOVERY_ROUND_TIMEOUT_MILLIS / 3
        const val MAX_PEER_MESSAGES = 64
        const val MAX_HEADER_BYTES = 256 * 1024
        const val MAX_PEER_BYTES = CanvasRecoveryLimits.MAX_VALUE_BYTES + MAX_HEADER_BYTES
        const val MAX_RETAINED_BYTES = 2 * MAX_PEER_BYTES
    }
}
