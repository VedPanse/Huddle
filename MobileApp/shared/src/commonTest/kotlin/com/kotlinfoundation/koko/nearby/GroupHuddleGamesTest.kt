package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Restart creates new lobbies from saved references without reviving an artist, round or clue. */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupHuddleGamesTest {
    @Test
    fun `saved tables become fresh owner-only lobbies and only one can draw at a time`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                val tables = listOf(table("first", host.id), table("second", host.id))
                host.repository.startGroupHuddle(setOf(guest.id), CanvasDocument("saved", elements = tables)).getOrThrow()
                runCurrent()
                assertEquals(tables, host.repository.canvasState.value.document.elements)
                host.repository.canvasState.value.games.values.forEach { game ->
                    assertEquals(DrawGuessPhase.LOBBY, game.phase)
                    assertEquals(listOf(host.id), game.players.map { it.id })
                    assertEquals(null, game.secretWord)
                    assertEquals(null, game.lastRevealedWord)
                    assertTrue(game.gallery.isEmpty())
                }
                assertEquals(setOf("first", "second"), host.repository.canvasState.value.games.keys)
                assertTrue(
                    host.repository.canvasState.value.gameDocuments.values
                        .all { it.elements.isEmpty() },
                )

                guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                repeat(10) {
                    advanceTimeBy(10)
                    runCurrent()
                }
                assertEquals(setOf("first", "second"), guest.repository.canvasState.value.games.keys)
                assertTrue(
                    guest.repository.canvasState.value.games.values
                        .all { it.players.size == 1 && it.secretWord == null },
                )
                listOf("first", "second").forEach { id -> guest.repository.canvasGame("join", id).getOrThrow() }
                runCurrent()
                host.repository.canvasGame("start", "first").getOrThrow()
                runCurrent()
                assertExclusiveDrawing(host, guest)
            } finally {
                network.close()
            }
        }

    @Test
    fun `unsupported or excessive saved tables fail without sending invitations`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                val future = table("future", host.id).copy(content = CanvasContent.Activity("future", "future_game"))
                val excessive = (0..8).map { table("game-$it", host.id) }
                listOf(listOf(future), excessive).forEach { tables ->
                    assertTrue(host.repository.startGroupHuddle(setOf(guest.id), CanvasDocument("saved", elements = tables)).isFailure)
                    assertEquals(RoomConnectionStatus.IDLE, host.repository.state.value.status)
                    assertTrue(network.invites().isEmpty())
                }
            } finally {
                network.close()
            }
        }

    private suspend fun assertExclusiveDrawing(
        host: GroupNearbyFixture.Node,
        guest: GroupNearbyFixture.Node,
    ) {
        val firstGame =
            host.repository.canvasState.value.games
                .getValue("first")
        val secondGame =
            host.repository.canvasState.value.games
                .getValue("second")
        assertEquals(DrawGuessPhase.DRAWING, firstGame.phase)
        // Host game rejections are exposed in canvas state, just like remote rejections.
        host.repository.canvasGame("start", "second").getOrThrow()
        assertEquals("Finish the current game first.", host.repository.canvasState.value.error)
        assertEquals(
            firstGame,
            host.repository.canvasState.value.games
                .getValue("first"),
        )
        assertEquals(
            secondGame,
            host.repository.canvasState.value.games
                .getValue("second"),
        )
        assertEquals(
            DrawGuessPhase.LOBBY,
            host.repository.canvasState.value.games
                .getValue("second")
                .phase,
        )
        assertEquals(
            null,
            guest.repository.canvasState.value.games
                .getValue("first")
                .secretWord,
        )
    }

    private fun table(
        id: String,
        author: String,
    ) = CanvasElement("table-$id", author, CanvasBounds(0.0, 0.0, 360.0, 240.0), CanvasContent.Activity(id))
}
