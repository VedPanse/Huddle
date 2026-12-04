package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasTextRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasTextResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.domain.model.nearby.HuddleTextMessage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasTextMessageTest {
    @Test
    fun `admitted messages use the host identity binding and echo once to every ready participant`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            assertTrue(network.host.state.value.messagingAvailable)
            network.alice.sendTextMessage("activity", "  hello  ")
            network.deliver()
            val request =
                network.sent
                    .map { it.packet }
                    .filterIsInstance<CanvasTextRequest>()
                    .single()
            val aliceEcho = network.sent.single { it.to == "alice" && it.packet is CanvasTextResponse }.packet as CanvasTextResponse
            network.host.receive("alice", request)
            network.host.receive("bob", request.copy(id = "another"))
            network.alice.receive("host", aliceEcho)
            assertFailsWith<IllegalArgumentException> { network.host.receive("stranger", request) }
            network.host.sendTextMessage("activity", "hi Alice")
            network.deliver()
            val history = network.host.state.value.messages
            assertEquals(listOf("alice", "host-person"), history.map { it.authorId })
            assertEquals(listOf("Alice", "Host"), history.map { it.authorName })
            assertEquals(listOf("hello", "hi Alice"), history.map { it.text })
            assertEquals(history, network.alice.state.value.messages)
            assertEquals(history, network.bob.state.value.messages)
            network.replaceAlice()
            assertTrue(
                network.alice.state.value.messages
                    .isEmpty(),
            )
            network.host.disconnected("alice", revoked = true)
            network.host.receive("alice", request.copy(id = "stale"))
            network.host.sendTextMessage("activity", "still here")
            network.deliver()
            assertTrue(
                network.alice.state.value.messages
                    .isEmpty(),
            )
            assertEquals(
                "still here",
                network.bob.state.value.messages
                    .last()
                    .text,
            )
            network.host.end()
            assertTrue(
                network.host.state.value.messages
                    .isEmpty(),
            )
            assertFalse(network.host.state.value.messagingAvailable)
        }

    @Test
    fun `limits reject invalid submissions and retain only the newest session messages`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            for (invalid in listOf(" ", "a\u0000b", "a".repeat(HuddleTextMessage.MAX_LENGTH + 1))) {
                assertFailsWith<IllegalArgumentException> { network.host.sendTextMessage("activity", invalid) }
            }
            assertFailsWith<IllegalArgumentException> { network.alice.sendTextMessage("previous-huddle", "too late") }
            repeat(HuddleTextMessage.HISTORY_LIMIT + 1) { number ->
                network.host.sendTextMessage("activity", "message $number")
            }
            network.deliver()
            val history = network.bob.state.value.messages
            assertEquals(HuddleTextMessage.HISTORY_LIMIT, history.size)
            assertEquals("message 1", history.first().text)
            assertEquals("message ${HuddleTextMessage.HISTORY_LIMIT}", history.last().text)
        }

    @Test
    fun `older peers are excluded before session messages can be exchanged`() {
        assertEquals("person", NearbyProtocol.announcedProfileId(NearbyProtocol.announcement("person")))
        assertFailsWith<IllegalArgumentException> { NearbyProtocol.announcedProfileId("HDL12:person".encodeToByteArray()) }
    }
}
