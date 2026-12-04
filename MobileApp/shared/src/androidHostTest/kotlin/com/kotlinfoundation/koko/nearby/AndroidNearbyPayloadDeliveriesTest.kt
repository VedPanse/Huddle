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
    fun deliveryTokenCancellationRetiresOnlyItsExactEndpointAndIgnoresStaleReceipts() =
        runTest {
            val cancelled = mutableListOf<Long>()
            val deliveries = AndroidNearbyPayloadDeliveries(cancelled::add)
            val slow = async { runCatching { deliveries.send("slow", SLOW_PAYLOAD_ID, "slow-token") { } } }
            val fast = async { deliveries.send("fast", FAST_PAYLOAD_ID, "fast-token") { } }
            runCurrent()
            assertFalse(deliveries.cancel("fast", "slow-token"))
            assertTrue(deliveries.cancel("slow", "slow-token"))
            runCurrent()
            assertIs<IOException>(slow.await().exceptionOrNull())
            assertEquals(listOf(SLOW_PAYLOAD_ID), cancelled)
            assertFalse(fast.isCompleted)
            assertTrue(deliveries.complete("slow", SLOW_PAYLOAD_ID))
            assertFalse(fast.isCompleted)
            deliveries.complete("fast", FAST_PAYLOAD_ID)
            runCurrent()
            fast.await()
        }

    @Test
    fun sdkEnqueueDoesNotCompleteSendAndOnlyMatchingTerminalSuccessReleasesIt() =
        runTest {
            val cancelled = mutableListOf<Long>()
            val deliveries = AndroidNearbyPayloadDeliveries(cancelled::add)
            var enqueued = false
            val send = async { deliveries.send("phone", MATCHING_PAYLOAD_ID) { enqueued = true } }
            runCurrent()
            assertTrue(enqueued)
            assertFalse(send.isCompleted)
            assertFalse(deliveries.complete("other", MATCHING_PAYLOAD_ID))
            assertFalse(deliveries.complete("phone", OTHER_PAYLOAD_ID))
            assertFalse(send.isCompleted)

            assertTrue(deliveries.complete("phone", MATCHING_PAYLOAD_ID))
            runCurrent()

            send.await()
            assertTrue(deliveries.complete("phone", MATCHING_PAYLOAD_ID))
            assertTrue(cancelled.isEmpty())
        }

    @Test
    fun synchronousTerminalUpdateIsRetainedWhileSdkEnqueueIsStillPending() =
        runTest {
            val deliveries = AndroidNearbyPayloadDeliveries({ })
            val enqueue = CompletableDeferred<Unit>()
            val send =
                async {
                    deliveries.send("phone", OTHER_PAYLOAD_ID) {
                        assertTrue(deliveries.complete("phone", OTHER_PAYLOAD_ID))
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
    fun terminalFailureWakesAnUnfinishedSdkEnqueueAndCannotBecomeALaterSuccess() =
        runTest {
            val deliveries = AndroidNearbyPayloadDeliveries({ })
            val enqueue = CompletableDeferred<Unit>()
            val failure = IOException("SDK terminal delivery failed")
            val send = async { runCatching { deliveries.send("phone", FAILED_PAYLOAD_ID) { enqueue.await() } } }
            runCurrent()

            assertTrue(deliveries.complete("phone", FAILED_PAYLOAD_ID, failure))
            runCurrent()

            val reported = assertIs<IOException>(send.await().exceptionOrNull())
            assertEquals(failure.message, reported.message)
            assertTrue(deliveries.complete("phone", FAILED_PAYLOAD_ID))
            assertFalse(enqueue.isCompleted)
        }

    @Test
    fun disconnectFailsOnlyThatEndpointAndReleasesPendingSdkWorkImmediately() =
        runTest {
            val cancelled = mutableListOf<Long>()
            val deliveries = AndroidNearbyPayloadDeliveries(cancelled::add)
            val enqueue = CompletableDeferred<Unit>()
            val phone = async { runCatching { deliveries.send("phone", DISCONNECTED_PAYLOAD_ID) { enqueue.await() } } }
            val other = async { deliveries.send("other", OTHER_ENDPOINT_PAYLOAD_ID) { } }
            runCurrent()

            deliveries.disconnected("phone")
            runCurrent()

            assertIs<IOException>(phone.await().exceptionOrNull())
            assertFalse(other.isCompleted)
            assertEquals(listOf(DISCONNECTED_PAYLOAD_ID), cancelled)
            assertTrue(deliveries.complete("phone", DISCONNECTED_PAYLOAD_ID, IOException("Late cancelled callback")))
            assertTrue(deliveries.complete("other", OTHER_ENDPOINT_PAYLOAD_ID))
            runCurrent()
            other.await()
        }

    @Test
    fun timeoutCancelsTheExactPayloadBeforeLateCallbacksAndPermitsAFreshSend() =
        runTest {
            val cancelled = mutableListOf<Long>()
            val deliveries = AndroidNearbyPayloadDeliveries(cancelled::add, timeoutMillis = DELIVERY_TIMEOUT_MILLIS)
            val send = async { runCatching { deliveries.send("phone", TIMED_OUT_PAYLOAD_ID) { } } }
            runCurrent()
            advanceTimeBy(DELIVERY_TIMEOUT_MILLIS + 1)
            runCurrent()
            assertIs<IOException>(send.await().exceptionOrNull())
            assertEquals(listOf(TIMED_OUT_PAYLOAD_ID), cancelled)
            assertTrue(deliveries.complete("phone", TIMED_OUT_PAYLOAD_ID))

            val retry = async { deliveries.send("phone", RETRY_PAYLOAD_ID) { } }
            runCurrent()
            assertFalse(retry.isCompleted)
            assertTrue(deliveries.complete("phone", RETRY_PAYLOAD_ID))
            runCurrent()
            retry.await()
        }

    @Test
    fun callerCancellationAndTransportCloseRemainStructuralAndRetireCallbacksOnce() =
        runTest {
            val cancelled = mutableListOf<Long>()
            val deliveries = AndroidNearbyPayloadDeliveries(cancelled::add)
            val send = async { deliveries.send("phone", CANCELLED_PAYLOAD_ID) { } }
            val closing = async { runCatching { deliveries.send("other", CLOSING_PAYLOAD_ID) { CompletableDeferred<Unit>().await() } } }
            runCurrent()
            send.cancel()
            runCurrent()
            assertTrue(send.isCancelled)
            assertEquals(listOf(CANCELLED_PAYLOAD_ID), cancelled)
            assertTrue(deliveries.complete("phone", CANCELLED_PAYLOAD_ID, IOException("SDK cancelled")))

            deliveries.close()
            runCurrent()

            assertIs<CancellationException>(closing.await().exceptionOrNull())
            assertEquals(listOf(CANCELLED_PAYLOAD_ID, CLOSING_PAYLOAD_ID), cancelled)
            assertTrue(deliveries.complete("other", CLOSING_PAYLOAD_ID))
            val afterClose = runCatching { deliveries.send("phone", AFTER_CLOSE_PAYLOAD_ID) { error("Must not enqueue") } }
            assertIs<IllegalStateException>(afterClose.exceptionOrNull())
        }

    @Test
    fun pendingBoundAndOverflowCleanupHandleSynchronousSdkCancellationEchoesWithoutLoops() =
        runTest {
            val cancelled = mutableListOf<Long>()
            lateinit var deliveries: AndroidNearbyPayloadDeliveries
            deliveries =
                AndroidNearbyPayloadDeliveries({ id ->
                    cancelled += id
                    assertTrue(deliveries.complete("phone", id, IOException("SDK cancellation echo")))
                })
            val sends = List(PENDING_SEND_LIMIT) { id -> async { runCatching { deliveries.send("phone", id.toLong()) { } } } }
            runCurrent()
            var overflowEnqueued = false
            val overflow = runCatching { deliveries.send("phone", PENDING_SEND_LIMIT.toLong()) { overflowEnqueued = true } }
            assertIs<IllegalStateException>(overflow.exceptionOrNull())
            assertFalse(overflowEnqueued)

            deliveries.overflow()
            runCurrent()

            sends.forEach { assertIs<IOException>(it.await().exceptionOrNull()) }
            assertEquals((0L until PENDING_SEND_LIMIT.toLong()).toList(), cancelled)
            val retry = async { deliveries.send("phone", OVERFLOW_RETRY_PAYLOAD_ID) { } }
            runCurrent()
            assertTrue(deliveries.complete("phone", OVERFLOW_RETRY_PAYLOAD_ID))
            runCurrent()
            retry.await()
        }

    @Test
    fun aTerminalSuccessCannotHideFailureOfTheSdkEnqueueOperation() =
        runTest {
            val deliveries = AndroidNearbyPayloadDeliveries({ })
            val failure = IOException("SDK enqueue failed")
            val send =
                async {
                    runCatching {
                        deliveries.send("phone", ENQUEUE_FAILURE_PAYLOAD_ID) {
                            deliveries.complete("phone", ENQUEUE_FAILURE_PAYLOAD_ID)
                            throw failure
                        }
                    }
                }
            runCurrent()
            val reported = assertIs<IOException>(send.await().exceptionOrNull())
            assertEquals(failure.message, reported.message)
        }
}

private const val SLOW_PAYLOAD_ID = 201L
private const val FAST_PAYLOAD_ID = 202L
private const val MATCHING_PAYLOAD_ID = 11L
private const val OTHER_PAYLOAD_ID = 12L
private const val FAILED_PAYLOAD_ID = 13L
private const val DISCONNECTED_PAYLOAD_ID = 14L
private const val OTHER_ENDPOINT_PAYLOAD_ID = 15L
private const val TIMED_OUT_PAYLOAD_ID = 16L
private const val RETRY_PAYLOAD_ID = 17L
private const val CANCELLED_PAYLOAD_ID = 18L
private const val CLOSING_PAYLOAD_ID = 19L
private const val AFTER_CLOSE_PAYLOAD_ID = 20L
private const val ENQUEUE_FAILURE_PAYLOAD_ID = 21L
private const val OVERFLOW_RETRY_PAYLOAD_ID = 100L
private const val PENDING_SEND_LIMIT = 16
private const val DELIVERY_TIMEOUT_MILLIS = 50L
