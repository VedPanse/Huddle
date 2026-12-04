package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Native delivery receipts remain independent, bounded and terminal rather than acknowledging enqueue. */
@OptIn(ExperimentalCoroutinesApi::class)
class NativeNearbySendCompletionTest {
    @Test
    fun `a slow peer does not block another send or lifecycle command and receipts stay correlated`() =
        runTest {
            val driver = DeliveryDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            try {
                val slow = async { transport.send("slow", byteArrayOf(1)) }
                val fast = async { transport.send("fast", byteArrayOf(2)) }
                val approval = async { transport.approve("new-peer") }
                runCurrent()

                assertEquals(listOf(NativeNearbyCommand.SEND, NativeNearbyCommand.SEND, NativeNearbyCommand.APPROVE), driver.commands)
                assertFalse(slow.isCompleted)
                assertFalse(fast.isCompleted)
                assertFalse(approval.isCompleted)
                driver.complete(1)
                driver.complete(2)
                runCurrent()
                fast.await()
                approval.await()
                assertFalse(slow.isCompleted, "Another recipient's receipt must not release this send.")
                driver.complete(1, "Late duplicate failure")
                runCurrent()
                assertFalse(slow.isCompleted)
                assertEquals(0, driver.closeCount)

                driver.complete(0)
                runCurrent()
                slow.await()
            } finally {
                transport.close()
            }
        }

    @Test
    fun `delivery capacity is bounded and exact completion releases a slot`() =
        runTest {
            val driver = DeliveryDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            try {
                val pending = (0 until 16).map { index -> async { transport.send("peer-$index", byteArrayOf(1)) } }
                runCurrent()
                assertEquals(16, driver.commands.size)
                assertTrue(pending.none { it.isCompleted })
                val overflow = async { runCatching { transport.send("overflow", byteArrayOf(2)) } }
                runCurrent()
                assertIs<IllegalStateException>(overflow.await().exceptionOrNull())
                assertEquals(16, driver.commands.size)
                assertEquals(0, driver.closeCount)

                driver.complete(0)
                runCurrent()
                pending.first().await()
                val next = async { transport.send("next-peer", byteArrayOf(3)) }
                runCurrent()
                assertEquals(17, driver.commands.size)
                (1..16).forEach { driver.complete(it) }
                runCurrent()
                pending.drop(1).forEach { it.await() }
                next.await()
            } finally {
                transport.close()
            }
        }

    @Test
    fun `closing releases every send even when native delivery never completes`() =
        runTest {
            val driver = DeliveryDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            val pending = (0 until 3).map { index -> async { runCatching { transport.send("peer-$index", byteArrayOf(1)) } } }
            runCurrent()
            transport.close()
            runCurrent()

            pending.forEach { assertIs<IllegalStateException>(it.await().exceptionOrNull()) }
            assertEquals(1, driver.closeCount)
            driver.commands.indices.forEach { driver.complete(it) }
            transport.close()
            assertEquals(1, driver.closeCount)
        }

    @Test
    fun `cancelling one in flight send leaves another peers terminal receipt pending and usable`() =
        runTest {
            val driver = DeliveryDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            try {
                val first = async { transport.send("first", byteArrayOf(1), "first-delivery") }
                val second = async { transport.send("second", byteArrayOf(2), "second-delivery") }
                runCurrent()
                first.cancel()
                runCurrent()
                first.join()
                assertEquals(listOf("first" to "first-delivery"), driver.cancelled)
                assertEquals(0, driver.closeCount)
                assertFalse(second.isCompleted)
                driver.complete(0)
                runCurrent()
                assertFalse(second.isCompleted, "A cancelled peer's stale receipt cannot release another delivery.")
                driver.complete(1)
                runCurrent()
                second.await()
            } finally {
                transport.close()
            }
        }
}

private class DeliveryDriver : NativeNearbyDriver {
    private val completions = mutableListOf<(String?) -> Unit>()
    val commands = mutableListOf<NativeNearbyCommand>()
    val cancelled = mutableListOf<Pair<String, String>>()
    var closeCount = 0
        private set

    override fun setListener(listener: NativeNearbyListener?) = Unit

    override fun execute(
        command: NativeNearbyCommand,
        endpointId: String?,
        bytes: ByteArray?,
        completion: (String?) -> Unit,
    ) {
        commands += command
        completions += completion
    }

    override fun cancelSend(
        endpointId: String,
        deliveryId: String,
    ) {
        cancelled += endpointId to deliveryId
    }

    fun complete(
        index: Int,
        error: String? = null,
    ) = completions[index](error)

    override fun close() {
        closeCount++
    }
}
