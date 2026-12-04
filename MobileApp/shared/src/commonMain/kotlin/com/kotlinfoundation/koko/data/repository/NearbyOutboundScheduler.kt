package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.nearby.ActivityHostResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityPhaseResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewResponse
import com.kotlinfoundation.koko.data.source.nearby.CompactInkOperationPacket
import com.kotlinfoundation.koko.data.source.nearby.CompactInkPacket
import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyWireCompression
import com.kotlinfoundation.koko.data.source.nearby.RecoveryBootstrap
import com.kotlinfoundation.koko.data.source.nearby.replaceable
import com.kotlinfoundation.koko.data.source.nearby.sameGesture
import com.kotlinfoundation.koko.data.source.nearby.scopedInk
import com.kotlinfoundation.koko.data.source.nearby.withFinishedOutline
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** Captured under admission ownership; evaluated again before every native frame without holding any IO lock. */
internal class NearbyOutboundGuard(
    val current: () -> Boolean,
)

/**
 * Bounded delivery lanes shared by discovery and admitted activity traffic. Enqueue is deliberately
 * separate from terminal native delivery. Logical messages yield between physical frames, before the SDK's serial byte executor.
 */
internal class NearbyOutboundScheduler(
    private val scope: CoroutineScope,
    private val transport: NearbyTransport,
    private val capture: (String, NearbyMessage) -> NearbyOutboundGuard = { _, _ -> NearbyOutboundGuard { true } },
    private val validate: suspend (NearbyOutboundGuard) -> Boolean = { it.current() },
    private val failure: suspend (String, Throwable) -> Unit = { _, _ -> },
    private val diagnostics: NearbyDiagnostics = NearbyDiagnostics(),
    private val nowMillis: () -> Long = outboundClock(),
    private val frameProgress: suspend (String, NearbyMessage) -> Unit = { _, _ -> },
) {
    private val mutex = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private data class Connection(
        val incarnation: Long,
        val frameBodyBytes: Int,
    )

    private val connections = MutableStateFlow<Map<String, Connection>>(emptyMap())
    private val queue = DeliveryQueue()
    private var closed = false
    private var nextOrder = 0L
    private val nativeLimit = transport.maximumConcurrentSends.coerceIn(1, MAX_IN_FLIGHT)
    private val worker = scope.launch { for (ignored in wake) schedule() }

    fun connected(
        endpoint: String,
        incarnation: Long,
        frameBodyBytes: Int = NearbyFramer.CHUNK_BYTES,
    ) {
        requireFrameSize(frameBodyBytes)
        connections.update { it + (endpoint to Connection(incarnation, frameBodyBytes)) }
        wake.trySend(Unit)
    }

    fun disconnected(
        endpoint: String,
        incarnation: Long,
    ) {
        connections.update { if (it[endpoint]?.incarnation == incarnation) it - endpoint else it }
        wake.trySend(Unit)
    }

    /** Reliable callers explicitly await the returned ticket only after releasing their state locks. */
    suspend fun enqueue(
        endpoint: String,
        incarnation: Long,
        message: NearbyMessage,
        guard: NearbyOutboundGuard? = null,
        progress: suspend () -> Unit = {},
    ): Deferred<Unit> {
        val raw = NearbyProtocol.encode(message)
        val encoded = NearbyWireCompression.encode(raw)
        val lane = outboundLane(message)
        val stream = outboundStream(message)
        val accountedBytes = retainedPayloadBytes(message, raw)
        val delivery =
            Delivery(
                endpoint,
                incarnation,
                encoded,
                lane,
                stream,
                isReplaceableOutbound(message),
                guard ?: capture(endpoint, message),
                nowMillis(),
                connections.value[endpoint]?.frameBodyBytes ?: NearbyFramer.CHUNK_BYTES,
                accountedBytes,
                message,
                NearbySessionTrace.describe(message),
                progress = {
                    frameProgress(endpoint, message)
                    progress()
                },
            )
        delivery.liveInk = carriesLiveInk(message)
        delivery.barrier = message is ActivityPhaseResponse ||
            (message is ActivityHostResponse && message.message is RoomSnapshotResponse) ||
            message is RecoveryBootstrap
        mutex.withLock {
            check(!closed && connections.value[endpoint]?.incarnation == incarnation) { "This nearby connection has changed." }
            delivery.order = nextOrder++
            delivery.fairOrder = delivery.order
            queue.append(delivery)
        }
        NearbySessionTrace.packet(delivery.diagnosticMessage, "queued") {
            "item=${delivery.order} lane=$lane bytes=${raw.size} " +
                "frames=${delivery.frames.count}"
        }
        wake.trySend(Unit)
        if (!delivery.submissionOutline && (lane == NearbyOutboundLane.CONTROL || lane == NearbyOutboundLane.CANONICAL)) {
            currentCoroutineContext()[NearbyDeliveryBatch]?.retain(delivery.done)
        }
        delivery.done.invokeOnCompletion { if (delivery.done.isCancelled) wake.trySend(Unit) }
        return delivery.done
    }

    fun close() {
        connections.value = emptyMap()
        closed = true
        wake.trySend(Unit)
    }

    private suspend fun schedule() {
        mutex.withLock {
            queue.pending.filter { !nativeCurrent(it) || (it.done.isCancelled && it.nextFrame == 0) }.forEach { delivery ->
                queue.pending.remove(delivery)
                queue.bytes -= delivery.accountedBytes
                delivery.done.completeExceptionally(StaleNearbyDelivery())
            }
            queue.active.filter { !nativeCurrent(it) || it.done.isCancelled }.forEach { it.job?.cancel(StaleNearbyDelivery()) }
            if (closed) {
                queue.pending.forEach { it.done.completeExceptionally(StaleNearbyDelivery()) }
                queue.pending.clear()
                queue.active.forEach { it.job?.cancel() }
                queue.bytes = queue.active.sumOf { it.accountedBytes }
                worker.cancel()
                return@withLock
            }
            while (queue.active.size < nativeLimit) {
                val next = queue.select() ?: break
                queue.pending.remove(next)
                queue.active += next
                if (next.nextFrame == 0) diagnostics.measure(NearbyDiagnosticMetric.QUEUE_WAIT, nowMillis() - next.enqueuedAt)
                if (next.nextFrame == 0) {
                    NearbySessionTrace.packet(next.diagnosticMessage, "dispatch") {
                        "item=${next.order} wait_ms=${nowMillis() - next.enqueuedAt} " +
                            "pending=${queue.pending.size} queued_bytes=${queue.bytes}"
                    }
                }
                next.job = scope.launch { deliverFrame(next) }
            }
        }
    }

    @Suppress("TooGenericExceptionCaught") // Native failure completes precisely this ticket and preserves structural cancellation.
    private suspend fun deliverFrame(delivery: Delivery) {
        var problem: Throwable? = null
        var yielded = false
        val started = nowMillis()
        try {
            sendCurrentFrame(delivery, started)
            delivery.nextFrame++
            yielded = delivery.nextFrame < delivery.frames.count
            if (!yielded) {
                NearbySessionTrace.packet(delivery.diagnosticMessage, "delivered") {
                    "item=${delivery.order} lane=${delivery.lane} " +
                        "elapsed_ms=${nowMillis() - delivery.enqueuedAt} frames=${delivery.frames.count}"
                }
                delivery.done.complete(Unit)
                diagnostics.measure(NearbyDiagnosticMetric.NATIVE_DELIVERY, nowMillis() - delivery.enqueuedAt)
                diagnostics.record(NearbyDiagnosticEvent.DELIVERED)
            }
        } catch (error: Exception) {
            abortStaleTransfer(delivery, error)
            NearbySessionTrace.packet(delivery.diagnosticMessage, "failed") {
                "item=${delivery.order} lane=${delivery.lane} frame=${delivery.nextFrame} " +
                    "elapsed_ms=${nowMillis() - delivery.enqueuedAt} cause=${error::class.simpleName}"
            }
            val reported = if (error is TimeoutCancellationException) NearbyDeliveryTimeout(error) else error
            if (error is TimeoutCancellationException) diagnostics.record(NearbyDiagnosticEvent.DELIVERY_TIMED_OUT)
            problem = reported
            delivery.done.completeExceptionally(reported)
            if (error !is StaleNearbyDelivery) diagnostics.record(NearbyDiagnosticEvent.DELIVERY_FAILED)
        } finally {
            finishFrame(delivery, yielded)
        }
        problem?.takeIf { it !is CancellationException || it is TimeoutCancellationException }?.let { failure(delivery.endpoint, it) }
    }

    private suspend fun sendCurrentFrame(
        delivery: Delivery,
        started: Long,
    ) {
        withTimeout(DELIVERY_TIMEOUT_MILLIS.milliseconds) {
            if (!nativeCurrent(delivery) || delivery.done.isCancelled) throw StaleNearbyDelivery()
            val outline = delivery.finishedOutline
            val frame =
                when {
                    outline != null && validate(outline.guard) -> outline.bytes
                    validate(delivery.guard) -> delivery.frames.frame(delivery.nextFrame)
                    else -> throw StaleNearbyDelivery()
                }
            sendFrame(delivery, frame)
            diagnostics.frame(frame.size, nowMillis() - started)
            if (validate(delivery.guard)) delivery.progress()
        }
    }

    @Suppress("TooGenericExceptionCaught") // Abort cleanup is best-effort after native delivery has already failed.
    private suspend fun abortStaleTransfer(delivery: Delivery, error: Exception) {
        val hasPartialReassembly = delivery.nextFrame > 0 && delivery.frames.chunkBytes == NearbyFramer.PREFERRED_CHUNK_BYTES
        if (error is StaleNearbyDelivery && hasPartialReassembly && nativeCurrent(delivery)) {
            // This empty control frame only releases this connection's old reassembly reservation.
            // It carries no document bytes and cannot revive the authority whose guard just failed.
            withContext(NonCancellable) {
                try {
                    withTimeout(DELIVERY_TIMEOUT_MILLIS.milliseconds) { sendFrame(delivery, delivery.frames.abort()) }
                } catch (_: Exception) {
                    // A failed/uncertain native send already retires only this peer channel.
                }
            }
        }
    }

    private suspend fun finishFrame(
        delivery: Delivery,
        yielded: Boolean,
    ) {
        withContext(NonCancellable) {
            mutex.withLock {
                queue.active.remove(delivery)
                if (yielded && !closed && nativeCurrent(delivery)) {
                    queue.pending += delivery
                } else {
                    queue.bytes -= delivery.accountedBytes
                    if (yielded) delivery.done.completeExceptionally(StaleNearbyDelivery())
                }
                diagnostics.queue(queue.bytes, queue.pending.size + queue.active.size)
            }
            wake.trySend(Unit)
        }
    }

    private suspend fun sendFrame(
        delivery: Delivery,
        frame: ByteArray,
    ) {
        val token = uuid4().toString()
        try {
            transport.send(delivery.endpoint, frame, token)
        } catch (error: CancellationException) {
            withContext(NonCancellable) { transport.cancelSend(delivery.endpoint, token) }
            throw error
        }
    }

    private fun nativeCurrent(delivery: Delivery): Boolean = connections.value[delivery.endpoint]?.incarnation == delivery.incarnation

    // Queue mutations run under the scheduler mutex.
    private inner class DeliveryQueue {
        val pending = mutableListOf<Delivery>()
        val active = mutableSetOf<Delivery>()
        var bytes = 0
        private var turn = 0
        private var inkOpportunity = true

        fun select(): Delivery? {
            // A complete fresh ink packet can go at the next physical boundary. Alternate this opportunity
            // with the normal weighted rotation so a continuously moving pen cannot starve a reliable lane.
            val reserve = minOf(CONTROL_RESERVE, nativeLimit - 1)
            val hasDataSlot = active.count { it.lane != NearbyOutboundLane.CONTROL } < nativeLimit - reserve
            val freshInk =
                if (inkOpportunity && hasDataSlot) {
                    pending
                        .asSequence()
                        .filter { it.liveInk && it.frames.count == 1 && eligible(it) }
                        .minByOrNull { it.fairOrder }
                } else {
                    null
                }
            return if (freshInk == null) {
                selectWeighted(hasDataSlot)
            } else {
                inkOpportunity = false
                freshInk
            }
        }

        private fun selectWeighted(hasDataSlot: Boolean): Delivery? {
            repeat(WEIGHTS.size) {
                val lane = WEIGHTS[turn]
                turn = (turn + 1) % WEIGHTS.size
                if (lane != NearbyOutboundLane.CONTROL && !hasDataSlot) return@repeat
                val candidate = pending.firstOrNull { it.lane == lane && eligible(it) }
                if (candidate != null) {
                    inkOpportunity = true
                    return candidate
                }
            }
            return null
        }

        /** Earlier work in the same stream and admission barriers must reach the peer first. */
        private fun eligible(candidate: Delivery): Boolean =
            canDispatch(candidate) &&
                (pending.asSequence() + active.asSequence()).none {
                    it.endpoint == candidate.endpoint && it.order < candidate.order && (it.stream == candidate.stream || it.barrier)
                }

        /** A held bulk receipt retains one data slot; one priority packet can still service the same peer. */
        private fun canDispatch(candidate: Delivery): Boolean {
            val peer = active.filter { it.endpoint == candidate.endpoint }
            val bulkHasPrioritySlot = peer.singleOrNull()?.lane == NearbyOutboundLane.BULK && candidate.lane != NearbyOutboundLane.BULK
            val nativeSlot = peer.isEmpty() || bulkHasPrioritySlot
            if (!nativeSlot || candidate.nextFrame > 0 || candidate.frames.count == 1) return nativeSlot
            val partial =
                (pending.asSequence() + active.asSequence()).count {
                    it !== candidate && it.endpoint == candidate.endpoint && it.frames.count > 1 && (it.nextFrame > 0 || it in active)
                }
            return partial < NearbyFramer.MAX_TRANSFERS_PER_PEER
        }

        fun append(delivery: Delivery) {
            coalesceReplaceableUpdates(delivery)
            checkQueueBudget(delivery)
            coalesceFinishedInk(delivery)
            pending += delivery
            bytes += delivery.accountedBytes
            diagnostics.queue(bytes, pending.size + active.size)
        }

        private fun coalesceReplaceableUpdates(delivery: Delivery) {
            if (delivery.replaceable) {
                val replaceableUpdates =
                    pending.filter {
                        it.endpoint == delivery.endpoint && it.stream == delivery.stream && it.replaceable && it.nextFrame == 0
                    }
                replaceableUpdates.forEach { coalesce(delivery, it) }
            }
        }

        private fun checkQueueBudget(delivery: Delivery) {
            val retained = pending.filter { it.endpoint == delivery.endpoint } + active.filter { it.endpoint == delivery.endpoint }
            if (delivery.submissionOutline) {
                check(retained.count { it.submissionOutline } < MAX_SUBMISSION_OUTLINES) { "The ink display queue is busy." }
            }
            check(
                delivery.submissionOutline || delivery.replaceable ||
                    retained.count { !it.replaceable && !it.submissionOutline } < MAX_RELIABLE_PER_ENDPOINT,
            ) {
                "This person's delivery queue is full. Keep Huddle open while it catches up."
            }
            check(
                retained.sumOf { it.accountedBytes } + delivery.accountedBytes <= MAX_ENDPOINT_BYTES &&
                    bytes + delivery.accountedBytes <= MAX_GLOBAL_BYTES,
            ) {
                "Nearby transfers are busy. Wait a moment, then retry."
            }
        }

        private fun coalesceFinishedInk(delivery: Delivery) {
            if (delivery.message.scopedInk?.phase == "finished") combineFinalOutline(delivery)
            val seal = delivery.message.scopedInk?.takeIf { it.finishSequence != null }
            if (seal != null) {
                pending
                    .filter { queued ->
                        queued.endpoint == delivery.endpoint && queued.incarnation == delivery.incarnation &&
                            queued.stream == delivery.stream &&
                            queued.replaceable && queued.nextFrame == 0 &&
                            queued.message.scopedInk?.let { it.sameGesture(seal) && it.sequence <= seal.sequence } == true
                    }.forEach { coalesce(delivery, it) }
            }
        }

        private fun coalesce(
            delivery: Delivery,
            superseded: Delivery,
        ) {
            delivery.fairOrder = minOf(delivery.fairOrder, superseded.fairOrder)
            pending.remove(superseded)
            bytes -= superseded.accountedBytes
            superseded.done.complete(Unit)
            diagnostics.record(NearbyDiagnosticEvent.PREVIEW_COALESCED)
        }

        private fun combineFinalOutline(terminal: Delivery) {
            val previous =
                pending
                    .asSequence()
                    .filter {
                        it.endpoint == terminal.endpoint && it.incarnation == terminal.incarnation && it.stream == terminal.stream
                    }.maxByOrNull { it.order } ?: return
            val packet = combinedOutlinePacket(terminal, previous) ?: return
            val receipt = previous.done
            val originalGuard = previous.guard
            val terminalGuard = terminal.guard
            terminal.finishedOutline =
                GuardedFrame(
                    NearbyFramer().outgoing(packet, terminal.frames.chunkBytes).frame(0),
                    NearbyOutboundGuard { terminalGuard.current() && !receipt.isCancelled && originalGuard.current() },
                )
            terminal.fairOrder = previous.fairOrder
            terminal.accountedBytes += previous.accountedBytes
            pending.remove(previous)
            bytes -= previous.accountedBytes
            terminal.done.invokeOnCompletion { cause ->
                if (cause == null) receipt.complete(Unit) else receipt.completeExceptionally(cause)
            }
        }

        private fun combinedOutlinePacket(
            terminal: Delivery,
            previous: Delivery,
        ): ByteArray? {
            val canReplace = previous.replaceable && previous.nextFrame == 0 && !previous.done.isCancelled
            if (!canReplace || terminal.frames.count != 1) return null
            return terminal.message.withFinishedOutline(previous.message)?.let(CompactInkPacket::encode)
        }
    }

    private class GuardedFrame(
        val bytes: ByteArray,
        val guard: NearbyOutboundGuard,
    )

    private class Delivery(
        val endpoint: String,
        val incarnation: Long,
        val bytes: ByteArray,
        val lane: NearbyOutboundLane,
        val stream: String,
        val replaceable: Boolean,
        val guard: NearbyOutboundGuard,
        val enqueuedAt: Long,
        frameBodyBytes: Int,
        var accountedBytes: Int,
        val message: NearbyMessage,
        val diagnosticMessage: NearbySessionTrace.Packet,
        val progress: suspend () -> Unit,
        val done: CompletableDeferred<Unit> = CompletableDeferred(),
        var job: Job? = null,
        var barrier: Boolean = false,
    ) {
        val submissionOutline = message is CanvasOperationRequest && message.submittedInk != null
        val frames = NearbyFramer().outgoing(bytes, frameBodyBytes)
        var finishedOutline: GuardedFrame? = null
        var nextFrame = 0
        var order = 0L

        // Replacing an unsent update keeps its place among other authors/recipients.
        var fairOrder = 0L
        var liveInk = false
    }

    companion object {
        private const val MAX_RELIABLE_PER_ENDPOINT = 64
        private const val MAX_SUBMISSION_OUTLINES = 32
        private const val MAX_ENDPOINT_BYTES = 1024 * 1024
        private const val MAX_GLOBAL_BYTES = 8 * 1024 * 1024
        private const val MAX_IN_FLIGHT = 16
        private const val CONTROL_RESERVE = 4
        private const val DELIVERY_TIMEOUT_MILLIS = 15_000L
        private val WEIGHTS =
            arrayOf(
                NearbyOutboundLane.CONTROL,
                NearbyOutboundLane.CONTROL,
                NearbyOutboundLane.CANONICAL,
                NearbyOutboundLane.CONTROL,
                NearbyOutboundLane.TRANSIENT,
                NearbyOutboundLane.CANONICAL,
                NearbyOutboundLane.CONTROL,
                NearbyOutboundLane.BULK,
            )
    }
}

internal class StaleNearbyDelivery : CancellationException("The nearby delivery binding changed.")

internal class NearbyDeliveryTimeout(
    cause: Throwable,
) : IllegalStateException("The nearby connection stopped responding. Reconnect to retry.", cause)

private fun outboundClock(): () -> Long {
    val start = TimeSource.Monotonic.markNow()
    return { start.elapsedNow().inWholeMilliseconds }
}

private fun retainedPayloadBytes(
    message: NearbyMessage,
    raw: ByteArray,
): Int {
    // Compact wire bytes and the original JSON geometry are both retained until terminal delivery.
    val retainedGeometry =
        when (message) {
            is CanvasPreviewRequest -> message.element.takeIf { CompactInkPacket.matches(raw) }
            is CanvasPreviewResponse -> message.element.takeIf { CompactInkPacket.matches(raw) }
            is CanvasOperationRequest -> message.operation.takeIf { CompactInkOperationPacket.matches(raw) }
            else -> null
        }
    return raw.size + 2 * retainedGeometry.orEmpty().length
}

private fun carriesLiveInk(message: NearbyMessage): Boolean =
    when (message) {
        is CanvasOperationRequest -> message.submittedInk != null
        is CanvasPreviewRequest -> message.ink != null
        is CanvasPreviewResponse -> message.ink != null
        else -> false
    }

private fun requireFrameSize(bytes: Int) {
    require(bytes == NearbyFramer.CHUNK_BYTES || bytes == NearbyFramer.PREFERRED_CHUNK_BYTES) { "Unsupported nearby frame size." }
}
