package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.RecoveryHeartbeat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyRecoveryHeartbeatDeliveryTest {
    @Test
    fun `a slow native heartbeat receipt retains its reservation instead of queuing stale heartbeats`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            val receipt = CompletableDeferred<Unit>()
            var held = false
            try {
                room.open()
                room.network.afterDelivery = { packet ->
                    val heartbeat = packet.message as? RecoveryHeartbeat
                    if (packet.from == room.host.endpoint && heartbeat != null && !heartbeat.response) {
                        held = true
                        receipt.await()
                    }
                }
                room.settle(4_100)
                assertTrue(held)
                assertEquals(1, room.host.repository.diagnosticState.value.queuedMessages)
                assertTrue(room.nodes.all { it.repository.canvasState.value.ready }, room.errors())
                receipt.complete(Unit)
                room.settle()
                assertEquals(0, room.host.repository.diagnosticState.value.queuedMessages)
                room.settle(2_000)
                assertTrue(room.nodes.all { it.repository.canvasState.value.ready }, room.errors())
            } finally {
                receipt.complete(Unit)
                room.close()
            }
        }
}
