package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.awaitNearbyProgress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Transport progress affects liveness only; it cannot manufacture or cancel a durable receipt. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyProgressAwaitTest {
    @Test
    fun `advancing validated progress extends the idle deadline but still needs the actual result`() =
        runTest {
            val receipt = CompletableDeferred<String>()
            val progress = MutableStateFlow(testScheduler.currentTime)
            val waiting = async { receipt.awaitNearbyProgress(1_000, 10_000, { testScheduler.currentTime }, { progress.value }) }
            runCurrent()

            repeat(4) {
                advanceTimeBy(900)
                runCurrent()
                progress.value = testScheduler.currentTime
                runCurrent()
                assertFalse(waiting.isCompleted)
                assertFalse(receipt.isCompleted)
            }
            assertTrue(testScheduler.currentTime > 1_000)

            receipt.complete("durably accepted")
            runCurrent()

            assertEquals("durably accepted", waiting.await())
        }

    @Test
    fun `stopped progress expires the idle deadline without cancelling the independent receipt`() =
        runTest {
            val receipt = CompletableDeferred<Int>()
            val progress = MutableStateFlow(testScheduler.currentTime)
            val waiting = async { receipt.awaitNearbyProgress(1_000, 10_000, { testScheduler.currentTime }, { progress.value }) }
            runCurrent()
            advanceTimeBy(900)
            progress.value = testScheduler.currentTime

            advanceTimeBy(999)
            runCurrent()
            assertFalse(waiting.isCompleted)
            advanceTimeBy(2)
            runCurrent()

            assertFailsWith<TimeoutCancellationException> { waiting.await() }
            assertTrue(receipt.isActive)
            receipt.complete(42)
            assertEquals(42, receipt.await())
        }

    @Test
    fun `continuous progress cannot exceed the absolute transfer budget`() =
        runTest {
            val receipt = CompletableDeferred<Unit>()
            val progress = MutableStateFlow(testScheduler.currentTime)
            val waiting = async { receipt.awaitNearbyProgress(1_000, 5_000, { testScheduler.currentTime }, { progress.value }) }
            runCurrent()

            repeat(5) {
                advanceTimeBy(900)
                runCurrent()
                progress.value = testScheduler.currentTime
                assertFalse(waiting.isCompleted)
            }
            advanceTimeBy(500)
            runCurrent()

            assertEquals(5_000L, testScheduler.currentTime)
            assertFailsWith<TimeoutCancellationException> { waiting.await() }
            assertTrue(receipt.isActive)
            receipt.complete(Unit)
        }

    @Test
    fun `caller cancellation leaves the independent acknowledgement available to its owner`() =
        runTest {
            val receipt = CompletableDeferred<Int>()
            val waiting = async { receipt.awaitNearbyProgress(1_000, 5_000, { testScheduler.currentTime }, { 0L }) }
            runCurrent()
            advanceTimeBy(500)

            waiting.cancelAndJoin()

            assertTrue(waiting.isCancelled)
            assertTrue(receipt.isActive)
            receipt.complete(73)
            assertEquals(73, receipt.await())
        }

    @Test
    fun `a nullable acknowledgement is a completed result rather than an idle timeout`() =
        runTest {
            val receipt = CompletableDeferred<String?>()
            val waiting = async { receipt.awaitNearbyProgress(1_000, 5_000, { testScheduler.currentTime }, { 0L }) }
            runCurrent()

            receipt.complete(null)
            runCurrent()

            assertTrue(waiting.isCompleted)
            assertNull(waiting.await())
            assertEquals(0L, testScheduler.currentTime)
        }
}
