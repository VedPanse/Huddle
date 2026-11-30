package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationAckResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationReceipts
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasOperationReceiptsTest {
    @Test
    fun `only a matching current request completes once with the canonical outcome`() =
        runTest {
            val receipts = CanvasOperationReceipts()
            val pending = receipts.begin("room", "operation", 0)
            val accepted = CanvasOperationAckResponse("room", "operation", 0, 7)
            assertFalse(receipts.complete(accepted.copy(activityId = "another-room")))
            assertFalse(receipts.complete(accepted.copy(operationId = "other-operation")))
            assertFalse(receipts.complete(accepted.copy(requestGeneration = 1)))
            assertFalse(receipts.complete(accepted.copy(generation = 2, revision = 1)))
            assertTrue(pending.isActive)
            assertTrue(receipts.complete(accepted))
            assertEquals(7L, pending.await().revision)
            assertTrue(pending.await().accepted)
            assertFalse(receipts.complete(accepted))
        }

    @Test
    fun `a stale rejection correlates its request generation independently of the current host generation`() =
        runTest {
            val receipts = CanvasOperationReceipts()
            val pending = receipts.begin("room", "operation", 0)
            val rejected = CanvasOperationAckResponse("room", "operation", 1, 4, "The canvas generation changed.", requestGeneration = 0)
            assertTrue(receipts.complete(rejected))
            val result = pending.await()
            assertFalse(result.accepted)
            assertEquals(1L, result.generation)
            assertEquals("The canvas generation changed.", result.error)
        }

    @Test
    fun `a confirmed clear can advance canonical generation while preserving original correlation`() =
        runTest {
            val receipts = CanvasOperationReceipts()
            val pending = receipts.begin("room", "clear-operation", 3)
            assertFalse(receipts.complete(CanvasOperationAckResponse("room", "clear-operation", 9, 10, requestGeneration = 3)))
            assertTrue(receipts.complete(CanvasOperationAckResponse("room", "clear-operation", 4, 7, requestGeneration = 3)))
            assertEquals(4L, pending.await().generation)
        }

    @Test
    fun `canonical clear preserves its pending receipt and cancels other operations`() =
        runTest {
            val receipts = CanvasOperationReceipts()
            val earlier = receipts.begin("room", "merge-operation", 3)
            val clear = receipts.begin("room", "clear-operation", 3)
            receipts.clearExcept("clear-operation")
            assertTrue(earlier.isCancelled)
            assertTrue(clear.isActive)
            assertFalse(receipts.complete(CanvasOperationAckResponse("room", "merge-operation", 3, 6)))
            assertFailsWith<IllegalArgumentException> { receipts.begin("room", "clear-operation", 3) }
            assertTrue(clear.isActive)
            assertTrue(receipts.complete(CanvasOperationAckResponse("room", "clear-operation", 4, 7, requestGeneration = 3)))
            assertEquals(4L, clear.await().generation)
        }

    @Test
    fun `an untracked clear cancels every outstanding receipt and allows a new context`() {
        val receipts = CanvasOperationReceipts()
        val earlier = receipts.begin("room", "earlier", 3)
        val latest = receipts.begin("room", "latest", 3)
        receipts.clearExcept("someone-elses-clear")
        assertTrue(earlier.isCancelled)
        assertTrue(latest.isCancelled)
        assertFalse(receipts.complete(CanvasOperationAckResponse("room", "earlier", 3, 6)))
        val replacement = receipts.begin("new-room", "earlier", 0)
        assertTrue(replacement.isActive)
        receipts.clear()
        assertTrue(replacement.isCancelled)
    }

    @Test
    fun `cancel timeout and context replacement leave no receipt that a late packet can satisfy`() {
        val receipts = CanvasOperationReceipts()
        val cancelled = receipts.begin("room", "cancelled", 0)
        receipts.forget("cancelled")
        assertTrue(cancelled.isCancelled)
        assertFalse(receipts.complete(CanvasOperationAckResponse("room", "cancelled", 0, 1)))
        val previous = receipts.begin("room", "previous", 0)
        val replacement = receipts.begin("new-room", "new-operation", 0)
        assertTrue(previous.isCancelled)
        assertTrue(replacement.isActive)
        receipts.clear()
        assertTrue(replacement.isCancelled)
        assertFalse(receipts.complete(CanvasOperationAckResponse("new-room", "new-operation", 0, 1)))
    }

    @Test
    fun `the confirmation buffer refuses overflow and cancellation releases a slot`() {
        val receipts = CanvasOperationReceipts()
        val pending = List(16) { receipts.begin("room", "op-$it", 0) }
        assertFailsWith<IllegalStateException> { receipts.begin("room", "overflow", 0) }
        receipts.forget("op-0")
        assertTrue(pending.first().isCancelled)
        val replacement = receipts.begin("room", "replacement", 0)
        receipts.clear()
        assertTrue(replacement.isCancelled)
        assertTrue(pending.all { it.isCancelled })
    }
}
