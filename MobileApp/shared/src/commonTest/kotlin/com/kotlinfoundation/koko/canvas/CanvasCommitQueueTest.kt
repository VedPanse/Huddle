package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasCommitQueue
import com.kotlinfoundation.koko.data.source.nearby.CanvasQueuedEdit
import com.kotlinfoundation.koko.data.source.nearby.CanvasStagedEdit
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperationReceipt
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplicatedEdit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasCommitQueueTest {
    @Test
    fun `scope cancellation cancels active and unstarted receipts releases drain and closes admission`() =
        runTest {
            val owner = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val fixture = CommitQueueFixture(owner)
            val first = fixture.queue.enqueue(queueRequest("first"))
            val second = fixture.queue.enqueue(queueRequest("second"))
            runCurrent()
            assertTrue(fixture.replicationEntered.isCompleted)
            val drained = async { fixture.queue.drain() }
            val captured = async { runCatching { fixture.queue.awaitCurrent() } }
            runCurrent()
            assertFalse(drained.isCompleted)
            owner.cancel()
            assertFailsWith<IllegalStateException> { fixture.queue.enqueue(queueRequest("cancelled-before-cleanup")) }
            runCurrent()
            assertTrue(first.receipt.isCancelled)
            assertTrue(second.receipt.isCancelled)
            assertTrue(drained.isCompleted)
            assertTrue(captured.await().isFailure)
            drained.await()
            assertTrue(fixture.committed.isEmpty())
            assertFailsWith<IllegalStateException> { fixture.queue.enqueue(queueRequest("after-close")) }
        }

    @Test
    fun `a scope cancelled before consumer launch cannot accept a permanently unprocessed intention`() =
        runTest {
            val owner = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            owner.cancel()
            val fixture = CommitQueueFixture(owner)
            runCurrent()
            assertFailsWith<IllegalStateException> { fixture.queue.enqueue(queueRequest("never-started")) }
            fixture.queue.drain()
            assertFalse(fixture.replicationEntered.isCompleted)
        }

    @Test
    fun `session invalidation still permits a later session while cancelled work never commits`() =
        runTest {
            val owner = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val fixture = CommitQueueFixture(owner)
            try {
                val obsolete = fixture.queue.enqueue(queueRequest("obsolete"))
                runCurrent()
                fixture.queue.invalidate()
                runCurrent()
                fixture.queue.drain()
                assertTrue(obsolete.receipt.isCancelled)
                val next = fixture.queue.enqueue(queueRequest("replacement"))
                fixture.allowReplication.complete(Unit)
                runCurrent()
                assertTrue(next.receipt.await().accepted)
                assertEquals(listOf("replacement"), fixture.committed)
                fixture.queue.drain()
            } finally {
                owner.cancel()
            }
        }

    @Test
    fun `current completion waits for held quorum acceptance without waiting for intentions enqueued later`() =
        runTest {
            val owner = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val firstGate = CompletableDeferred<Unit>()
            val laterGate = CompletableDeferred<Unit>()
            val laterEntered = CompletableDeferred<Unit>()
            val fixture =
                CommitQueueFixture(owner) { edit ->
                    if (edit.operationId == "captured") {
                        firstGate.await()
                    } else {
                        laterEntered.complete(Unit)
                        laterGate.await()
                    }
                }
            try {
                fixture.queue.enqueue(queueRequest("captured"))
                runCurrent()
                val flush = async { fixture.queue.awaitCurrent() }
                runCurrent()
                assertFalse(flush.isCompleted)
                val later = fixture.queue.enqueue(queueRequest("later"))
                firstGate.complete(Unit)
                runCurrent()
                assertTrue(flush.isCompleted)
                flush.await()
                assertTrue(laterEntered.isCompleted)
                assertFalse(later.receipt.isCompleted)
                laterGate.complete(Unit)
                runCurrent()
                fixture.queue.drain()
            } finally {
                owner.cancel()
            }
        }

    @Test
    fun `a rejected captured operation makes current completion fail with its canonical rejection`() =
        runTest {
            val owner = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val fixture = CommitQueueFixture(owner)
            try {
                val request = queueRequest("wrong-generation")
                fixture.queue.enqueue(request.copy(operation = request.operation.copy(generation = 1)))
                val flush = async { runCatching { fixture.queue.awaitCurrent() } }
                runCurrent()
                val result = flush.await()
                assertTrue(result.isFailure)
                assertEquals("The canvas was cleared. Refresh before editing.", result.exceptionOrNull()?.message)
                assertTrue(fixture.committed.isEmpty())
            } finally {
                owner.cancel()
            }
        }

    @Test
    fun `forgetting an exposed receipt cannot complete a flush before the independent canonical outcome`() =
        runTest {
            val owner = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val fixture = CommitQueueFixture(owner)
            try {
                val submitted = fixture.queue.enqueue(queueRequest("public-cancelled"))
                runCurrent()
                fixture.queue.forgetReceipt(submitted.operationId)
                assertTrue(submitted.receipt.isCancelled)
                val flush = async { fixture.queue.awaitCurrent() }
                runCurrent()
                assertFalse(flush.isCompleted)
                fixture.allowReplication.complete(Unit)
                runCurrent()
                flush.await()
                assertEquals(listOf("public-cancelled"), fixture.committed)
            } finally {
                owner.cancel()
            }
        }
}

private class CommitQueueFixture(
    scope: CoroutineScope,
    replication: (suspend (CanvasReplicatedEdit) -> Unit)? = null,
) {
    private var authority = CanvasHost("host")
    val replicationEntered = CompletableDeferred<Unit>()
    val allowReplication = CompletableDeferred<Unit>()
    val committed = mutableListOf<String>()
    val queue =
        CanvasCommitQueue(
            scope,
            prepare = { request ->
                val original = authority
                val proposed = original.fork()
                proposed.apply(request.operation, request.actorId, 0)
                CanvasStagedEdit(
                    request,
                    original,
                    proposed,
                    CanvasReplicatedEdit(request.operation.id, request.actorId, original.document, proposed.document),
                    emptyMap(),
                )
            },
            replicate = { edit, publish ->
                replicationEntered.complete(Unit)
                if (replication != null) replication(edit) else allowReplication.await()
                publish()
            },
            commit = { staged ->
                authority = staged.proposed
                committed += staged.request.operation.id
                CanvasOperationReceipt(staged.request.operation.id, authority.document.generation, authority.document.revision)
            },
            report = { _, _ -> },
        )
}

private fun queueRequest(id: String): CanvasQueuedEdit =
    CanvasQueuedEdit("canvas", 0, CanvasOperation(id, 0, CanvasCommand.Add(mergeTestElement("object-$id", "Queued"))), "host", 0, 0)
