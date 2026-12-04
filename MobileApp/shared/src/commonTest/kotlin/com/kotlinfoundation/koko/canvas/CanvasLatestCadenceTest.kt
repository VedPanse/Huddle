package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasLatestCadence
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class CanvasLatestCadenceTest {
    @Test
    fun `the last value sends on its trailing deadline without another pointer event`() =
        runTest {
            val sent = mutableListOf<Int>()
            val cadence = CanvasLatestCadence(backgroundScope, 200L, { value: Int -> sent += value }, { testScheduler.currentTime })
            cadence.offer(1)
            runCurrent()
            advanceTimeBy(100)
            cadence.offer(2)
            cadence.offer(3)
            runCurrent()
            advanceTimeBy(99)
            runCurrent()
            assertEquals(listOf(1), sent)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(listOf(1, 3), sent)
        }

    @Test
    fun `native backpressure retains only the newest update and clearing never cancels delivery`() =
        runTest {
            val delivered = CompletableDeferred<Unit>()
            val sent = mutableListOf<Int>()
            val cadence =
                CanvasLatestCadence(backgroundScope, 200L, { value: Int ->
                    sent += value
                    if (value == 1) delivered.await()
                }, { testScheduler.currentTime })
            cadence.offer(1)
            runCurrent()
            repeat(100) { cadence.offer(it + 2) }
            cadence.clear()
            cadence.offer(500)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(listOf(1), sent)
            delivered.complete(Unit)
            runCurrent()
            assertEquals(listOf(1, 500), sent)
        }
}
