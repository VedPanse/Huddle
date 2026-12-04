package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Native enqueueing is insufficient: only the matching terminal helper receipt releases a send. */
class MacNearbySendCompletionTest {
    @Test
    fun `cancelling one endpoint token preserves another pending delivery and rejects stale receipts`() =
        runTest {
            val deliveries = MacNearbyDeliveries()
            val slowId = UUID.randomUUID().toString()
            val fastId = UUID.randomUUID().toString()
            val slow = deliveries.expect(slowId, "slow")
            val fast = deliveries.expect(fastId, "fast")
            assertFalse(deliveries.cancel(slowId, "fast"))
            assertTrue(deliveries.cancel(slowId, "slow"))
            assertFailsWith<IOException> { slow.await() }
            deliver(slowId, deliveries)
            assertFalse(fast.isCompleted)
            deliver(fastId, deliveries)
            fast.await()
        }

    @Test
    fun `independent peers complete out of order without releasing each others receipts`() =
        runTest {
            val deliveries = MacNearbyDeliveries()
            val slowId = UUID.randomUUID().toString()
            val fastId = UUID.randomUUID().toString()
            val slow = deliveries.expect(slowId)
            val fast = deliveries.expect(fastId)
            deliver(fastId, deliveries)
            fast.await()
            assertFalse(slow.isCompleted)
            deliveries.fail("The helper stopped.")
            assertFailsWith<IOException> { slow.await() }
        }

    @Test
    fun `pending native receipts are bounded without losing existing callers`() =
        runTest {
            val deliveries = MacNearbyDeliveries()
            val pending = List(64) { deliveries.expect(UUID.randomUUID().toString()) }
            assertFailsWith<IOException> { deliveries.expect(UUID.randomUUID().toString()) }
            assertTrue(pending.none { it.isCompleted })
            deliveries.fail("The helper stopped.")
            pending.forEach { assertFailsWith<IOException> { it.await() } }
        }

    @Test
    fun `writing a native command and receiving unrelated or duplicate receipts cannot complete the next send`() =
        runTest {
            val deliveries = MacNearbyDeliveries()
            val firstId = UUID.randomUUID().toString()
            val secondId = UUID.randomUUID().toString()
            val first = deliveries.expect(firstId)
            val encoded = MacNearbyLineProtocol.encode("send", "peer", byteArrayOf(1), firstId).decodeToString()
            assertTrue(encoded.contains(firstId))
            assertFalse(first.isCompleted)
            deliver(secondId, deliveries)
            assertFalse(first.isCompleted)
            deliver(firstId, deliveries)
            first.await()
            val second = deliveries.expect(secondId)
            deliver(firstId, deliveries)
            assertFalse(second.isCompleted)
            deliver(secondId, deliveries)
            second.await()
        }

    @Test
    fun `native delivery failure reaches the awaiting caller without claiming accepted delivery`() =
        runTest {
            val deliveries = MacNearbyDeliveries()
            val id = UUID.randomUUID().toString()
            val receipt = deliveries.expect(id)
            val packet = """{"type":"send-result","request_id":"$id","message":"Bluetooth delivery stopped."}"""
            assertNull(MacNearbyLineProtocol.decode(packet.encodeToByteArray(), deliveries::complete))
            assertFailsWith<IOException> { receipt.await() }
        }

    @Test
    fun `helper teardown releases pending delivery before event collection and ignores a late success`() =
        runTest {
            val deliveries = MacNearbyDeliveries()
            val id = UUID.randomUUID().toString()
            val receipt = deliveries.expect(id)
            deliveries.fail("The helper stopped.")
            deliver(id, deliveries)
            assertFailsWith<IOException> { receipt.await() }
            assertFailsWith<IOException> { deliveries.expect(UUID.randomUUID().toString()) }
        }

    @Test
    fun `invalid delivery identifiers are rejected before they can release an unrelated receipt`() {
        val deliveries = MacNearbyDeliveries()
        val receipt = deliveries.expect(UUID.randomUUID().toString())
        assertFailsWith<IllegalArgumentException> {
            MacNearbyLineProtocol.decode(
                """{"type":"send-result","request_id":"not-an-id"}""".encodeToByteArray(),
                deliveries::complete,
            )
        }
        assertFalse(receipt.isCompleted)
        deliveries.fail("Test owner closed.")
    }

    private fun deliver(
        requestId: String,
        deliveries: MacNearbyDeliveries,
    ) {
        assertNull(
            MacNearbyLineProtocol.decode(
                """{"type":"send-result","request_id":"$requestId"}""".encodeToByteArray(),
                deliveries::complete,
            ),
        )
    }
}
