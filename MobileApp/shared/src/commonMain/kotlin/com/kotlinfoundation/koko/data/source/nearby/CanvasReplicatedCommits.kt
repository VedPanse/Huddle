package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperationReceipt
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplicatedEdit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One immutable view of the bridge's admission and authority, read only while its mutex is held. */
internal data class CanvasReplicationContext(
    val room: CanvasRoomContext,
    val epoch: Long,
    val authority: CanvasHost?,
    val document: CanvasDocument,
    val leases: Map<String, String>,
    val ready: Boolean,
    val frozen: Boolean,
)

/** Stages exact host forks, replicates outside session locks, then publishes only into the captured authority. */
internal class CanvasReplicatedCommits(
    scope: CoroutineScope,
    private val mutex: Mutex,
    private val read: () -> CanvasReplicationContext,
    private val publishHost: (CanvasHost) -> Unit,
    private val publishAccepted: suspend (CanvasOperation, CanvasDocument, CanvasDocument, Map<String, String>) -> Unit,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    private val cancelCreation: (String) -> Unit,
    private val reportError: (String?) -> Unit,
    private val ensureTicker: () -> Unit,
    private val nowMillis: () -> Long,
    private val rejectLocal: (String, String) -> Unit = { _, _ -> },
    private val withdrawInk: suspend (String, String) -> Unit = { _, _ -> },
) {
    private var replication: (suspend (CanvasReplicatedEdit, suspend () -> CanvasOperationReceipt) -> CanvasOperationReceipt)? = null
    var paused = false
    val enabled: Boolean get() = replication != null
    val queue =
        CanvasCommitQueue(
            scope = scope,
            prepare = ::prepare,
            replicate = { edit, publish -> requireNotNull(replication)(edit, publish) },
            commit = ::commit,
            report = ::report,
            batchInk = ::batchInk,
            cancelled = { request ->
                mutex.withLock {
                    if (request.epoch == read().epoch) withdrawInk(request.operation.id, request.actorId)
                }
            },
        )

    fun configure(replicate: suspend (CanvasReplicatedEdit, suspend () -> CanvasOperationReceipt) -> CanvasOperationReceipt) {
        check(replication == null) { "Canvas replication is already configured." }
        replication = replicate
    }

    fun enqueue(
        operation: CanvasOperation,
        actor: String,
        endpoint: String? = null,
        acknowledgement: Boolean = false,
        afterCommit: (suspend () -> Unit)? = null,
    ): CanvasPendingOperation {
        val context = read()
        check(!context.frozen && !paused && context.ready) { "Wait for the huddle's recovery quorum before editing." }
        return queue.enqueue(
            CanvasQueuedEdit(
                context.room.activityId,
                context.epoch,
                operation,
                actor,
                context.document.revision,
                context.document.generation,
                endpoint,
                acknowledgement,
                afterCommit = afterCommit,
            ),
        )
    }

    private suspend fun prepare(request: CanvasQueuedEdit): CanvasStagedEdit =
        mutex.withLock {
            val context = read()
            check(request.epoch == context.epoch && request.activityId == context.room.activityId) { "The shared huddle changed." }
            check(!context.frozen && context.ready) { "Wait for the huddle's recovery quorum before editing." }
            if (request.endpoint != null) {
                require(context.room.members[request.endpoint]?.id == request.actorId) { "Accept an invitation first." }
            }
            val original = requireNotNull(context.authority) { "Only the current host can stage shared edits." }
            val proposed = original.fork()
            val document = proposed.applyValidated(request.operation, request.actorId, nowMillis())
            CanvasStagedEdit(
                request,
                original,
                proposed,
                CanvasReplicatedEdit(request.operation.id, request.actorId, original.document, document),
                context.leases,
            )
        }

    /** Stage on one isolated fork; publish only after the group has accepted the final checkpoint. */
    private suspend fun batchInk(requests: List<CanvasQueuedEdit>): List<CanvasOperationReceipt>? {
        val first = requests.first()
        val batch = stageInk(requests) ?: return null
        val edit = batch.edit
        val receipts =
            requests.mapIndexed { index, request ->
                val next = batch.documents[index + 1]
                CanvasOperationReceipt(request.operation.id, next.generation, next.revision)
            }
        val outcome =
            requireNotNull(replication)(edit) {
                mutex.withLock {
                    val context = read()
                    check(
                        context.epoch == first.epoch && context.room.activityId == first.activityId &&
                            context.authority === batch.original && context.authority.document == edit.previous,
                    )
                    batch.proposed.updateParticipants(
                        context.room.members.values
                            .map { it.id }
                            .toSet() + context.room.selfId,
                    )
                    publishHost(batch.proposed)
                    requests.forEachIndexed { index, request ->
                        // Lease subscribers need one final lease map; per-operation deltas retain consecutive revisions.
                        val leases = if (index == requests.lastIndex) batch.previousLeases else read().leases
                        val step =
                            CanvasReplicatedEdit(request.operation.id, first.actorId, batch.documents[index], batch.documents[index + 1])
                        publishCommitted(CanvasStagedEdit(request, batch.original, batch.proposed, step, leases))
                    }
                    receipts.last()
                }
            }
        check(outcome == receipts.last()) { "Recover the accepted huddle checkpoint before drawing again." }
        return receipts
    }

    /** Everything here is reversible; any staging conflict reruns standalone validation in queue order. */
    private suspend fun stageInk(requests: List<CanvasQueuedEdit>): StagedInkBatch? =
        mutex.withLock {
            val first = requests.first()
            val context = read()
            val currentActivity = context.epoch == first.epoch && context.room.activityId == first.activityId
            if (!currentActivity || context.frozen || !context.ready) {
                return@withLock null
            }
            if (first.endpoint != null && context.room.members[first.endpoint]?.id != first.actorId) return@withLock null
            val original = context.authority ?: return@withLock null
            try {
                val proposed = original.fork()
                val documents = mutableListOf(original.document)
                for (request in requests) {
                    val next = proposed.applyValidated(request.operation, request.actorId, nowMillis())
                    // Duplicate IDs still get an individual idempotent receipt.
                    if (next.revision == documents.last().revision) return@withLock null
                    documents += next
                }
                val edit =
                    CanvasReplicatedEdit(
                        requests.last().operation.id,
                        first.actorId,
                        documents.first(),
                        documents.last(),
                        requests.size,
                    )
                // Only group small additions. Large ink follows the already bounded single-edit recovery path.
                val delta = edit.next.copy(elements = edit.next.elements.takeLast(requests.size))
                if (CanvasDocumentCodec.encode(delta).encodeToByteArray().size > MAX_BATCH_DELTA_BYTES) return@withLock null
                StagedInkBatch(original, proposed, documents, context.leases, edit)
            } catch (error: CancellationException) {
                throw error
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: IllegalStateException) {
                null
            }
        }

    private data class StagedInkBatch(
        val original: CanvasHost,
        val proposed: CanvasHost,
        val documents: List<CanvasDocument>,
        val previousLeases: Map<String, String>,
        val edit: CanvasReplicatedEdit,
    )

    private suspend fun commit(staged: CanvasStagedEdit): CanvasOperationReceipt =
        mutex.withLock {
            val context = read()
            check(staged.request.epoch == context.epoch && staged.request.activityId == context.room.activityId) {
                "The shared huddle changed."
            }
            check(context.authority === staged.original && context.authority.document == staged.edit.previous) {
                "The accepted checkpoint changed."
            }
            staged.proposed.updateParticipants(
                context.room.members.values
                    .map { it.id }
                    .toSet() + context.room.selfId,
            )
            publishHost(staged.proposed)
            publishCommitted(staged)
            CanvasOperationReceipt(staged.request.operation.id, staged.edit.next.generation, staged.edit.next.revision)
        }

    // Acceptance survives a failed relay or game-view initialization; the quorum's canonical value is already durable.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun publishCommitted(staged: CanvasStagedEdit) {
        var publishingCancellation: CancellationException? = null
        try {
            publishAccepted(staged.request.operation, staged.edit.previous, staged.edit.next, staged.previousLeases)
        } catch (error: Exception) {
            if (error is CancellationException) {
                publishingCancellation = error
            } else {
                reportError("The edit was accepted, but delivery stopped. Refresh the canvas to recover.")
            }
        }
        try {
            staged.request.afterCommit?.invoke()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            reportError("The edit was accepted, but its game view could not be sent. Refresh to recover.")
        }
        ensureTicker()
        publishingCancellation?.let { throw it }
    }

    // Delivery failure is ambiguous and cannot become a false canonical rejection.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun report(
        request: CanvasQueuedEdit,
        receipt: CanvasOperationReceipt,
    ) = mutex.withLock {
        val context = read()
        if (request.epoch != context.epoch || request.activityId != context.room.activityId) return@withLock
        if (!receipt.accepted) {
            withdrawInk(request.operation.id, request.actorId)
            cancelCreation(request.operation.id)
            reportError(receipt.error)
            if (receipt.definitiveRejection && request.endpoint == null) {
                rejectLocal(request.operation.id, requireNotNull(receipt.error))
            }
        }
        val endpoint = request.endpoint ?: return@withLock
        if (context.room.members[endpoint]?.id != request.actorId) return@withLock
        try {
            if (request.requestAck) {
                send(
                    endpoint,
                    CanvasOperationAckResponse(
                        context.room.activityId,
                        receipt.operationId,
                        receipt.generation,
                        receipt.revision,
                        receipt.error,
                        request.operation.generation,
                    ),
                )
            }
            receipt.error?.let {
                send(
                    endpoint,
                    CanvasErrorResponse(context.room.activityId, request.operation.id, it, definitive = receipt.definitiveRejection),
                )
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            reportError("A shared edit receipt could not be delivered. Refresh the canvas to recover.")
        }
    }
}

private const val MAX_BATCH_DELTA_BYTES = 64 * 1024
