package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperationReceipt
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplicatedEdit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

/**
 * One staged value at a time; replication waits outside admission and canvas locks. The bounded
 * queue owns completed intentions, while session-tagged callbacks prevent delivery into a later room.
 */
internal class CanvasCommitQueue(
    scope: CoroutineScope,
    private val prepare: suspend (CanvasQueuedEdit) -> CanvasStagedEdit,
    private val replicate: suspend (CanvasReplicatedEdit, suspend () -> CanvasOperationReceipt) -> CanvasOperationReceipt,
    private val commit: suspend (CanvasStagedEdit) -> CanvasOperationReceipt,
    private val report: suspend (CanvasQueuedEdit, CanvasOperationReceipt) -> Unit,
    private val batchInk: (suspend (List<CanvasQueuedEdit>) -> List<CanvasOperationReceipt>?)? = null,
    private val cancelled: suspend (CanvasQueuedEdit) -> Unit = {},
) {
    private val queue = Channel<CanvasQueuedCompletion>(MAX_PENDING)
    private val ownerJob = scope.coroutineContext[Job]
    private val pending = MutableStateFlow(CanvasCommitQueueState())
    private val active = MutableStateFlow<Job?>(null)

    init {
        scope
            .launch {
                var next: CanvasQueuedCompletion? = null
                while (true) {
                    val first = next ?: queue.receiveCatching().getOrNull() ?: break
                    next = null
                    val group = mutableListOf(first)
                    if (batchInk != null && first.request.isInkAdd) {
                        var collecting = true
                        while (collecting && group.size < CanvasReplicatedEdit.MAX_INK_BATCH) {
                            val following = queue.tryReceive().getOrNull()
                            collecting = following != null && first.request.canBatchWith(following.request)
                            if (collecting) group += requireNotNull(following) else next = following
                        }
                    }
                    supervisorScope {
                        val task = async { executeGroup(group.filterNot { it.canonical.isCancelled }) }
                        active.value = task
                        try {
                            task.await()
                        } catch (error: CancellationException) {
                            currentCoroutineContext().ensureActive()
                            for (item in group) {
                                if (!item.canonical.isCompleted) item.cancel(error)
                                if (item.canonical.isCancelled) cancelled(item.request)
                            }
                        } finally {
                            active.compareAndSet(task, null)
                            pending.update { it.copy(requests = it.requests - group.map { item -> item.request.token }.toSet()) }
                        }
                    }
                }
            }.invokeOnCompletion { terminate() }
    }

    fun enqueue(request: CanvasQueuedEdit): CanvasPendingOperation {
        check(ownerJob?.isActive != false) { "The shared edit queue is closed." }
        val completion = CanvasQueuedCompletion(request)
        while (true) {
            val current = pending.value
            check(!current.closed) { "The shared edit queue is closed." }
            check(current.requests.size < MAX_PENDING) { "Shared edits are waiting for recovery confirmation. Wait before drawing again." }
            if (pending.compareAndSet(current, current.copy(requests = current.requests + (request.token to completion)))) break
        }
        if (!queue.trySend(completion).isSuccess) {
            pending.update { it.copy(requests = it.requests - request.token) }
            completion.cancel(CancellationException("The shared edit queue stopped before accepting this intention."))
            error("Shared edits are waiting for recovery confirmation. Wait before drawing again.")
        }
        return CanvasPendingOperation(request.operation.id, request.receipt)
    }

    fun forgetReceipt(operationId: String) {
        pending.value.requests.values
            .map { it.request }
            .filter { it.endpoint == null && it.operation.id == operationId }
            .forEach { it.receipt.cancel() }
    }

    /** Captures only already-owned intentions; cancelling a caller's receipt never cancels their canonical outcome. */
    suspend fun awaitCurrent() {
        val captured =
            pending.value.requests.values
                .map { it.canonical }
        captured.map { it.await() }.forEach { receipt ->
            check(receipt.accepted) { receipt.error ?: "The shared edit was not durably confirmed." }
        }
    }

    suspend fun drain() {
        pending.first { it.requests.isEmpty() }
    }

    fun invalidate() {
        active.value?.cancel()
        pending.value.requests.values
            .forEach { it.cancel(CancellationException("The admitted canvas changed before confirmation.")) }
        while (true) {
            val completion = queue.tryReceive().getOrNull() ?: break
            pending.update { it.copy(requests = it.requests - completion.request.token) }
        }
    }

    private fun terminate() {
        val abandoned = pending.getAndUpdate { CanvasCommitQueueState(closed = true) }.requests
        val cancellation = CancellationException("The shared edit queue's owner stopped before confirmation.")
        queue.cancel(cancellation)
        abandoned.values.forEach { it.cancel(cancellation) }
    }

    /** A declined grouping has made no durable proposal and may safely return to individual validation. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun executeGroup(group: List<CanvasQueuedCompletion>) {
        val receipts =
            if (group.size < 2) {
                null
            } else {
                try {
                    requireNotNull(batchInk)(group.map { it.request })
                } catch (error: Exception) {
                    if (error is CancellationException) {
                        group.forEach { it.cancel(error) }
                        throw error
                    }
                    // The vote might already have reached a majority. Never retry or roll back on this path.
                    group.map { failure(it.request, error, definitive = false) }
                }
            }
        if (receipts == null) {
            group.forEach { execute(it) }
        } else {
            group.zip(receipts).forEach { (item, receipt) ->
                item.canonical.complete(receipt)
                item.request.receipt.complete(receipt)
            }
            group.zip(receipts).forEach { (item, receipt) -> notifyReceipt(item.request, receipt) }
        }
    }

    // Replication/storage errors reject the intention without publishing its staged authority; cancellation remains structural.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun execute(completion: CanvasQueuedCompletion) {
        val request = completion.request
        val receipt =
            try {
                val staged = prepare(request)
                replicate(staged.edit) { commit(staged) }
            } catch (error: Exception) {
                if (error is CancellationException) {
                    completion.cancel(error)
                    throw error
                }
                failure(request, error, definitive = error is CanvasCommandRejected)
            }
        completion.canonical.complete(receipt)
        request.receipt.complete(receipt)
        notifyReceipt(request, receipt)
    }

    private fun failure(
        request: CanvasQueuedEdit,
        error: Exception,
        definitive: Boolean,
    ) = CanvasOperationReceipt(
        request.operation.id,
        request.baseGeneration,
        request.baseRevision,
        error.message?.take(MAX_ERROR_LENGTH)?.takeIf(String::isNotBlank) ?: "The shared edit could not be durably confirmed.",
        definitiveRejection = definitive,
    )

    private suspend fun notifyReceipt(
        request: CanvasQueuedEdit,
        receipt: CanvasOperationReceipt,
    ) {
        // Result delivery cannot revoke a value already accepted by the quorum; later snapshots repair a lost receipt.
        canvasBestEffortDelivery { report(request, receipt) }
    }

    private companion object {
        const val MAX_PENDING = 32
        const val MAX_ERROR_LENGTH = 180
    }
}

private data class CanvasCommitQueueState(
    val requests: Map<String, CanvasQueuedCompletion> = emptyMap(),
    val closed: Boolean = false,
)

private class CanvasQueuedCompletion(
    val request: CanvasQueuedEdit,
) {
    val canonical = CompletableDeferred<CanvasOperationReceipt>()

    fun cancel(reason: CancellationException) {
        canonical.cancel(reason)
        request.receipt.cancel(reason)
    }
}

internal data class CanvasQueuedEdit(
    val activityId: String,
    val epoch: Long,
    val operation: CanvasOperation,
    val actorId: String,
    val baseRevision: Long,
    val baseGeneration: Long,
    val endpoint: String? = null,
    val requestAck: Boolean = false,
    val token: String = uuid4().toString(),
    val receipt: CompletableDeferred<CanvasOperationReceipt> = CompletableDeferred(),
    val afterCommit: (suspend () -> Unit)? = null,
)

private val CanvasQueuedEdit.isInkAdd: Boolean get() =
    afterCommit == null && (operation.command as? CanvasCommand.Add)?.element?.content is CanvasContent.Ink

private fun CanvasQueuedEdit.canBatchWith(other: CanvasQueuedEdit): Boolean =
    other.isInkAdd && other.activityId == activityId && other.epoch == epoch && other.actorId == actorId &&
        other.endpoint == endpoint && other.operation.generation == operation.generation

internal data class CanvasStagedEdit(
    val request: CanvasQueuedEdit,
    val original: CanvasHost,
    val proposed: CanvasHost,
    val edit: CanvasReplicatedEdit,
    val previousLeases: Map<String, String>,
)
