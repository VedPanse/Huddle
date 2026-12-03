package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.AndroidNearbyPayloadDeliveries
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Exercises the same bounded callback/await boundary used by the SDK adapter without mocking Google Tasks. */
@OptIn(ExperimentalCoroutinesApi::class)
class AndroidNearbyPayloadDeliveriesTest {
    @Test
    fun `delivery token cancellation retires only its exact endpoint and ignores stale receipts`() = runTest {
        val cancelled = mutableListOf<Long>()
        val deliveries = AndroidNearbyPayloadDeliveries(cancelled::add)
        val slow = async { runCatching { deliveries.send("slow", 201, "slow-token") { } } }
        val fast = async { deliveries.send("fast", 202, "fast-token") { } }
        runCurrent()
        assertFalse(deliveries.cancel("fast", "slow-token"))
        assertTrue(deliveries.cancel("slow", "slow-token"))
        runCurrent()
        assertIs<IOException>(slow.await().exceptionOrNull())
        assertEquals(listOf(201L), cancelled)
        assertFalse(fast.isCompleted)
        assertTrue(deliveries.complete("slow", 201))
        assertFalse(fast.isCompleted)
        deliveries.complete("fast", 202)
        runCurrent()
        fast.await()
    }

    @Test
    fun `SDK enqueue does not complete send and only matching terminal success releases it`() =
        runTest {
            val cancelled = mutableListOf<Long>()
            val deliveries = AndroidNearbyPayloadDeliveries(cancelled::add)
            var enqueued = false
            val send = async { deliveries.send("phone", 11) { enqueued = true } }
            runCurrent()
            assertTrue(enqueued)
            assertFalse(send.isCompleted)
            assertFalse(deliveries.complete("other", 11))
            assertFalse(deliveries.complete("phone", 12))
            assertFalse(send.isCompleted)

            assertTrue(deliveries.complete("phone", 11))
            runCurrent()

            send.await()
            assertTrue(deliveries.complete("phone", 11))
            assertTrue(cancelled.isEmpty())
        }

    @Test
    fun `synchronous terminal update is retained while SDK enqueue is still pending`() =
        runTest {
            val deliveries = AndroidNearbyPayloadDeliveries({ })
            val enqueue = CompletableDeferred<Unit>()
            val send = async {
                deliveries.send("phone", 12) {
                    assertTrue(deliveries.complete("phone", 12))
                    enqueue.await()
                }
            }
            runCurrent()
            assertFalse(send.isCompleted)
            enqueue.complete(Unit)
            runCurrent()
            send.await()
        }

    @Test
    fun `terminal failure wakes an unfinished SDK enqueue and cannot become a later success`() =
        runTest {
            val deliveries = AndroidNearbyPayloadDeliveries({ })
            val enqueue = CompletableDeferred<Unit>()
            val failure = IOException("SDK terminal delivery failed")
            val send = async { runCatching { deliveries.send("phone", 13) { enqueue.await() } } }
            runCurrent()

            assertTrue(deliveries.complete("phone", 13, failure))
            runCurrent()

            val reported = assertIs<IOException>(send.await().exceptionOrNull())
            assertEquals(failure.message, reported.message)
            assertTrue(deliveries.complete("phone", 13))
            assertFalse(enqueue.isCompleted)
        }

    @Test
    fun `disconnect fails only that endpoint and releases pending SDK work immediately`() =
        runTest {
            val cancelled = mutableListOf<Long>()
            val deliveries = AndroidNearbyPayloadDeliveries(cancelled::add)
            val enqueue = CompletableDeferred<Unit>()
            val phone = async { runCatching { deliveries.send("phone", 14) { enqueue.await() } } }
            val other = async { deliveries.send("other", 15) { } }
            runCurrent()

            deliveries.disconnected("phone")
            runCurrent()

            assertIs<IOException>(phone.await().exceptionOrNull())
            assertFalse(other.isCompleted)
            assertEquals(listOf(14L), cancelled)
            assertTrue(deliveries.complete("phone", 14, IOException("Late cancelled callback")))
            assertTrue(deliveries.complete("other", 15))
            runCurrent()
            other.await()
        }

    @Test
    fun `timeout cancels the exact payload before late callbacks and permits a fresh send`() =
        runTest {
            val cancelled = mutableListOf<Long>()
            val deliveries = AndroidNearbyPayloadDeliveries(cancelled::add, timeoutMillis = 50)
            val send = async { runCatching { deliveries.send("phone", 16) { } } }
            runCurrent()
            advanceTimeBy(51)
            runCurrent()
            assertIs<IOException>(send.await().exceptionOrNull())
            assertEquals(listOf(16L), cancelled)
            assertTrue(deliveries.complete("phone", 16))

            val retry = async { deliveries.send("phone", 17) { } }
            runCurrent()
            assertFalse(retry.isCompleted)
            assertTrue(deliveries.complete("phone", 17))
            runCurrent()
            retry.await()
        }

    @Test
    fun `caller cancellation and transport close remain structural and retire callbacks once`() =
        runTest {
            val cancelled = mutableListOf<Long>()
            val deliveries = AndroidNearbyPayloadDeliveries(cancelled::add)
            val send = async { deliveries.send("phone", 18) { } }
            val closing = async { runCatching { deliveries.send("other", 19) { CompletableDeferred<Unit>().await() } } }
            runCurrent()
            send.cancel()
            runCurrent()
            assertTrue(send.isCancelled)
            assertEquals(listOf(18L), cancelled)
            assertTrue(deliveries.complete("phone", 18, IOException("SDK cancelled")))

            deliveries.close()
            runCurrent()

            assertIs<CancellationException>(closing.await().exceptionOrNull())
            assertEquals(listOf(18L, 19L), cancelled)
            assertTrue(deliveries.complete("other", 19))
            val afterClose = runCatching { deliveries.send("phone", 20) { error("Must not enqueue") } }
            assertIs<IllegalStateException>(afterClose.exceptionOrNull())
        }

    @Test
    fun `pending bound and overflow cleanup handle synchronous SDK cancellation echoes without loops`() =
        runTest {
            val cancelled = mutableListOf<Long>()
            lateinit var deliveries: AndroidNearbyPayloadDeliveries
            deliveries = AndroidNearbyPayloadDeliveries({ id ->
                cancelled += id
                assertTrue(deliveries.complete("phone", id, IOException("SDK cancellation echo")))
            })
            val sends = List(16) { id -> async { runCatching { deliveries.send("phone", id.toLong()) { } } } }
            runCurrent()
            var overflowEnqueued = false
            val overflow = runCatching { deliveries.send("phone", 16) { overflowEnqueued = true } }
            assertIs<IllegalStateException>(overflow.exceptionOrNull())
            assertFalse(overflowEnqueued)

            deliveries.overflow()
            runCurrent()

            sends.forEach { assertIs<IOException>(it.await().exceptionOrNull()) }
            assertEquals((0L until 16L).toList(), cancelled)
            val retry = async { deliveries.send("phone", 100) { } }
            runCurrent()
            assertTrue(deliveries.complete("phone", 100))
            runCurrent()
            retry.await()
        }

    @Test
    fun `a terminal success cannot hide failure of the SDK enqueue operation`() =
        runTest {
            val deliveries = AndroidNearbyPayloadDeliveries({ })
            val failure = IOException("SDK enqueue failed")
            val send = async {
                runCatching {
                    deliveries.send("phone", 21) {
                        deliveries.complete("phone", 21)
                        throw failure
                    }
                }
            }
            runCurrent()
            val reported = assertIs<IOException>(send.await().exceptionOrNull())
            assertEquals(failure.message, reported.message)
        }
}
