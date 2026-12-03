package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobAssembler
import com.kotlinfoundation.koko.data.source.nearby.CanvasDeltaResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasDocumentSnapshotOrderTest {
    @Test
    fun `stale snapshots cannot regress an accepted board during gap recovery or same-activity reconnect`() =
        runTest {
            for (reconnect in listOf(false, true)) {
                val network = BridgeNetwork(this)
                network.start()
                repeat(5) { network.host.submit(CanvasCommand.Add(mergeTestElement("first-$it", "Accepted"))) }
                network.deliver()
                val stale = network.bob.state.value.document
                repeat(5) { network.host.submit(CanvasCommand.Add(mergeTestElement("later-$it", "Accepted later"))) }
                network.deliver()
                val accepted = network.bob.state.value.document
                assertEquals(10L, accepted.revision)
                repeat(2) { network.host.submit(CanvasCommand.Add(mergeTestElement("gap-$it", "Newest"))) }
                val missingStep = network.sent.last { it.to == "bob" && it.packet is CanvasDeltaResponse }.packet
                network.bob.receive("host", missingStep)
                assertFalse(network.bob.state.value.ready)
                assertEquals(accepted, network.bob.state.value.document)
                if (reconnect) {
                    network.bob.disconnected("host")
                    network.bob.configureClient("activity", "bob", "host", accepted)
                }
                sendDocumentSnapshot(network.bob, stale)
                assertEquals(accepted, network.bob.state.value.document)
                assertFalse(network.bob.state.value.ready)
                network.deliver()
                assertTrue(network.bob.state.value.ready)
                assertEquals(network.host.state.value.document, network.bob.state.value.document)
                assertEquals(12L, network.bob.state.value.document.revision)
            }
        }

    @Test
    fun `a new activity can replace its unaccepted legacy placeholder with the actual lower-revision host snapshot`() =
        runTest {
            val client = CanvasRoomBridge(backgroundScope, { _, _ -> })
            val placeholder = mergeTestBase(mergeTestElement("legacy", "Unaccepted legacy placeholder"))
            client.configureClient("old-activity", "guest", "host", placeholder)
            sendDocumentSnapshot(client, placeholder.copy(id = "old-activity"))
            assertTrue(client.state.value.ready)
            client.configureClient("new-activity", "guest", "host", placeholder)
            assertEquals(10L, client.state.value.document.revision)
            assertFalse(client.state.value.ready)
            val actual = CanvasDocument(id = "new-activity")
            sendDocumentSnapshot(client, actual)
            assertEquals(actual, client.state.value.document)
            assertTrue(client.state.value.ready)
        }
}

private suspend fun sendDocumentSnapshot(
    bridge: CanvasRoomBridge,
    document: CanvasDocument,
) {
    val bytes = CanvasDocumentCodec.encode(document).encodeToByteArray()
    val metadata = """{"ink_authority":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","ink_connection":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"}"""
    CanvasBlobAssembler.split(document.id, "document", metadata, bytes).forEach { bridge.receive("host", it) }
}
