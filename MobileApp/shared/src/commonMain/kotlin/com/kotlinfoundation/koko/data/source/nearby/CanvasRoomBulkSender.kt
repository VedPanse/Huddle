package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Lazy pages retain one source buffer, with one independent delivery worker per admitted endpoint. */
internal class CanvasRoomBulkSender(
    private val scope: CoroutineScope,
    private val mutex: Mutex,
    private val epoch: () -> Long,
    private val allowed: (CanvasRoomTransfer) -> Boolean,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    private val reportError: (String) -> Unit,
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val pending = mutableListOf<CanvasRoomTransfer>()
    private val active = mutableMapOf<Pair<String, Boolean>, Active>()
    private var queuedBytes = 0L

    init {
        scope.launch {
            for (ignored in wake) {
                mutex.withLock {
                    pending.map(::lane).distinct().filterNot { it in active }.forEach { key ->
                        val transfer = pending.first { lane(it) == key }
                        pending.remove(transfer)
                        val record = Active(transfer)
                        active[key] = record
                        record.job = scope.launch { deliver(record) }
                    }
                }
            }
        }
    }

    /** Called only under the bridge mutex; the cap includes currently delivered transfers. */
    fun enqueue(transfer: CanvasRoomTransfer) {
        check(pending.size + active.size < MAX_QUEUED_TRANSFERS && queuedBytes + transfer.bytes.size <= MAX_QUEUED_BULK_BYTES) {
            "Canvas transfers are busy. Retry shortly."
        }
        pending += transfer.copy(epoch = epoch())
        queuedBytes += transfer.bytes.size
        wake.trySend(Unit)
    }

    fun clear() {
        pending.clear()
        active.values.forEach { it.job?.cancel() }
        active.clear()
        queuedBytes = 0
    }

    @Suppress("TooGenericExceptionCaught") // A peer failure preserves accepted work and does not stop other endpoint workers.
    private suspend fun deliver(record: Active) {
        val transfer = record.transfer
        try {
            val pages = CanvasBlobAssembler.pages(transfer.activityId, transfer.kind, transfer.metadata, transfer.bytes)
            for (packet in pages) {
                if (!mutex.withLock { allowed(transfer) }) break
                // Terminal delivery waits outside both repository and bridge locks.
                send(transfer.endpoint, packet)
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            mutex.withLock { if (epoch() == transfer.epoch) reportError("A canvas transfer stopped. Reconnect to retry.") }
        } finally {
            mutex.withLock {
                if (active[lane(transfer)] === record) {
                    active.remove(lane(transfer))
                    queuedBytes = (queuedBytes - transfer.bytes.size).coerceAtLeast(0)
                }
            }
            wake.trySend(Unit)
        }
    }

    private class Active(
        val transfer: CanvasRoomTransfer,
        var job: Job? = null,
    )

    private fun lane(transfer: CanvasRoomTransfer): Pair<String, Boolean> =
        transfer.endpoint to
            (transfer.kind in setOf("document", "lineage", "game_document", "game_projection"))
}

private const val MAX_QUEUED_TRANSFERS = 64
private const val MAX_QUEUED_BULK_BYTES = 64L * 1024 * 1024
