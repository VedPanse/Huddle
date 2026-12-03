package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBulkSender
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomTransfer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasRoomBulkEpochTest {
    @Test
    fun `an old inflight failure cannot annotate a replacement room but current delivery failures remain visible`() =
        runTest {
            val mutex = Mutex()
            var epoch = 0L
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val errors = mutableListOf<String>()
            val sender =
                CanvasRoomBulkSender(
                    scope = backgroundScope,
                    mutex = mutex,
                    epoch = { epoch },
                    allowed = { it.epoch == epoch },
                    send = { _, _ ->
                        entered.complete(Unit)
                        release.await()
                        error("Injected native delivery failure")
                    },
                    reportError = errors::add,
                )
            val transfer = CanvasRoomTransfer("peer", "old-activity", "document", "{}", byteArrayOf(1))
            mutex.withLock { sender.enqueue(transfer) }
            runCurrent()
            assertTrue(entered.isCompleted)
            mutex.withLock {
                epoch++
                sender.clear()
            }
            release.complete(Unit)
            runCurrent()
            assertTrue(errors.isEmpty())
            mutex.withLock { sender.enqueue(transfer.copy(activityId = "new-activity")) }
            runCurrent()
            assertEquals(listOf("A canvas transfer stopped. Reconnect to retry."), errors)
        }
}
