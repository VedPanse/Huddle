package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasDeltaResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasGameRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasGameResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomContext
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomGames
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasAcceptedGameRelayTest {
    @Test
    fun `accepted game Add survives delta or projection relay failure and recovers through its snapshot`() =
        runTest {
            for (failure in GameRelayFailure.entries) {
                val network = AcceptedGameNetwork(this, failure)
                network.start()
                network.host.game("create", value = "512,384")
                network.deliver()
                val document = network.host.state.value.document
                assertEquals(1L, document.revision)
                val activity = document.elements.single().content as CanvasContent.Activity
                val lobby = assertNotNull(network.host.state.value.games[activity.activityId])
                assertEquals(DrawGuessPhase.LOBBY, lobby.phase)
                assertNull(lobby.secretWord)
                network.guest.requestSnapshot()
                network.deliver()
                assertEquals(document, network.guest.state.value.document)
                assertEquals(lobby, network.guest.state.value.games[activity.activityId])
                assertNotNull(network.guest.state.value.gameDocuments[activity.activityId])
                network.host.game("create", value = "512,384")
                assertEquals("Finish the current game first.", network.host.state.value.error)
                assertTrue(network.host.state.value.error != "The previous game is still being confirmed.")
                network.host.end()
                network.guest.end()
            }
        }

    @Test
    fun `turn replacement installs its local drawing and redacted projection before a document queue failure`() =
        runTest {
            val owner = Participant("host", "Host")
            val guest = Participant("guest", "Guest")
            val room = CanvasRoomContext("activity", owner.id, owner, mapOf("guest-endpoint" to guest), null, true, owner.id)
            val state = MutableStateFlow(CanvasLiveState(CanvasDocument(id = room.activityId)))
            var failQueue = false
            val games =
                CanvasRoomGames(
                    state = state,
                    context = { room },
                    nowMillis = { 1_000 },
                    send = { _, _ -> },
                    queue = { if (failQueue) error("Injected round drawing queue failure") },
                    applyCanvas = { _, _, completed -> completed() },
                    clearPreviews = {},
                    ensureTicker = {},
                )
            games.action(owner.id, CanvasGameRequest(room.activityId, "", "create", "512,384"))
            val id =
                state.value.games.keys
                    .single()
            games.action(guest.id, CanvasGameRequest(room.activityId, id, "join"))
            games.action(owner.id, CanvasGameRequest(room.activityId, id, "start"))
            assertNotNull(
                state.value.games
                    .getValue(id)
                    .secretWord,
            )
            failQueue = true
            assertFailsWith<IllegalStateException> { games.action(owner.id, CanvasGameRequest(room.activityId, id, "advance")) }
            val next = state.value.games.getValue(id)
            assertEquals(1, next.turnIndex)
            assertEquals(guest.id, next.artistId)
            assertNull(next.secretWord)
            assertTrue(
                state.value.gameDocuments
                    .getValue(id)
                    .elements
                    .isEmpty(),
            )
            failQueue = false
            games.publish("guest-endpoint")
        }
}

private enum class GameRelayFailure { DELTA, PROJECTION }

@OptIn(ExperimentalCoroutinesApi::class)
private class AcceptedGameNetwork(
    private val scope: TestScope,
    private var failure: GameRelayFailure?,
) {
    private val packets = ArrayDeque<Pair<String, CanvasWireMessage>>()
    val host =
        CanvasRoomBridge(
            scope.backgroundScope,
            { _, packet ->
                val reject =
                    (failure == GameRelayFailure.DELTA && packet is CanvasDeltaResponse) ||
                        (failure == GameRelayFailure.PROJECTION && packet is CanvasGameResponse)
                if (reject) {
                    failure = null
                    error("Injected accepted game relay failure")
                }
                packets.addLast("guest" to wireCopy(packet))
            },
            nowMillis = { 1_000 + scope.testScheduler.currentTime },
        )
    val guest =
        CanvasRoomBridge(
            scope.backgroundScope,
            { _, packet ->
                packets.addLast("host" to wireCopy(packet))
            },
            nowMillis = { 1_000 + scope.testScheduler.currentTime },
        )

    suspend fun start() {
        host.configureCommitReplication { }
        host.configureHost(
            "activity",
            Participant("host", "Host"),
            mapOf("guest" to Participant("guest", "Guest")),
            CanvasDocument("activity"),
        )
        host.setRecoveryReady(true)
        guest.configureClient("activity", "guest", "host", CanvasDocument("activity"))
        host.admitted("guest")
        deliver()
    }

    suspend fun deliver() {
        repeat(MAX_DELIVERY_PASSES) {
            while (packets.isNotEmpty()) {
                val (target, packet) = packets.removeFirst()
                if (target == "host") host.receive("guest", packet) else guest.receive("host", packet)
            }
            scope.runCurrent()
            if (packets.isEmpty()) {
                scope.advanceTimeBy(3)
                scope.runCurrent()
                if (packets.isEmpty()) return
            }
        }
        error("Accepted game recovery packets did not settle.")
    }
}

private fun wireCopy(packet: CanvasWireMessage): CanvasWireMessage =
    NearbyProtocol.decode(NearbyProtocol.encode(packet)) as CanvasWireMessage

private const val MAX_DELIVERY_PASSES = 2_000
