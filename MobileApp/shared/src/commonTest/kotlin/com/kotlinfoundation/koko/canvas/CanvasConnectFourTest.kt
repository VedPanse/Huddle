package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasConnectFourTest {
    @Test
    fun `seats are explicit and turns belong only to the seated actor`() {
        val lobby = CanvasConnectFour().join("red")
        assertNull(lobby.currentPlayerId)
        assertFailsWith<IllegalArgumentException> { lobby.play("red", 0) }
        val game = lobby.join("gold")
        assertEquals("red", game.currentPlayerId)
        assertEquals(game, game.join("red"))
        assertFailsWith<IllegalArgumentException> { game.join("spectator") }
        assertFailsWith<IllegalArgumentException> { game.play("gold", 0) }
        assertFailsWith<IllegalArgumentException> { game.play("spectator", 0) }
        val next = game.play("red", 0)
        assertEquals("gold", next.currentPlayerId)
        assertEquals(1, next.cells[CanvasConnectFour.COLUMNS * (CanvasConnectFour.ROWS - 1)])
        assertTrue(game.cells.all { it == 0 })
    }

    @Test
    fun `horizontal vertical and both diagonal wins stop the game immediately`() {
        val wins =
            listOf(
                listOf(0, 6, 1, 6, 2, 5, 3),
                listOf(0, 1, 0, 1, 0, 1, 0),
                listOf(0, 1, 1, 2, 4, 2, 2, 3, 4, 3, 5, 3, 3),
                listOf(6, 5, 5, 4, 2, 4, 4, 3, 2, 3, 1, 3, 3),
            )
        wins.forEach { moves ->
            val game = CanvasConnectFour(listOf("red", "gold"), moves)
            assertEquals(0, game.winnerIndex)
            assertTrue(game.isFinished)
            assertFalse(game.isDraw)
            assertNull(game.currentPlayerId)
            assertFailsWith<IllegalArgumentException> { game.play("gold", 6) }
            assertFailsWith<IllegalArgumentException> { game.copy(moves = moves + 6) }
        }
    }

    @Test
    fun `a full nonwinning board is a draw and cannot accept more discs`() {
        val columns =
            listOf(
                2,
                0,
                0,
                0,
                0,
                0,
                0,
                1,
                1,
                1,
                1,
                1,
                1,
                2,
                2,
                2,
                2,
                2,
                3,
                3,
                3,
                3,
                3,
                3,
                6,
                4,
                4,
                4,
                4,
                4,
                4,
                5,
                5,
                5,
                5,
                5,
                5,
                6,
                6,
                6,
                6,
                6,
            )
        val game =
            columns.fold(CanvasConnectFour(listOf("red", "gold"))) { current, column ->
                current.play(requireNotNull(current.currentPlayerId), column)
            }
        assertTrue(game.isDraw)
        assertTrue(game.isFinished)
        assertNull(game.winnerIndex)
        assertNull(game.currentPlayerId)
        assertTrue(game.cells.none { it == 0 })
        assertFailsWith<IllegalArgumentException> { game.play("red", 0) }
    }

    @Test
    fun `full columns invalid seats and malformed saved moves are rejected`() {
        val full = CanvasConnectFour(listOf("red", "gold"), List(6) { 0 })
        assertFalse(full.isFinished)
        assertFailsWith<IllegalArgumentException> { full.play("red", 0) }
        assertFailsWith<IllegalArgumentException> { full.play("red", -1) }
        assertFailsWith<IllegalArgumentException> { full.copy(moves = full.moves + 0) }
        assertFailsWith<IllegalArgumentException> { CanvasConnectFour(listOf("red", "red")) }
        assertFailsWith<IllegalArgumentException> { CanvasConnectFour(listOf("a", "b", "c")) }
        assertFailsWith<IllegalArgumentException> { CanvasConnectFour(listOf("red"), listOf(0)) }
        assertFailsWith<IllegalArgumentException> { CanvasConnectFour(listOf("red", "gold"), listOf(7)) }
    }

    @Test
    fun `a spectator cannot reset an active game but can start after its result`() {
        val active = CanvasConnectFour(listOf("red", "gold"), listOf(0, 1))
        assertFailsWith<IllegalArgumentException> { active.restart("spectator") }
        assertEquals(CanvasConnectFour(listOf("gold")), active.restart("gold"))
        val finished = active.copy(moves = listOf(0, 1, 0, 1, 0, 1, 0))
        assertEquals(CanvasConnectFour(listOf("spectator")), finished.restart("spectator"))
    }

    @Test
    fun `host derives seats from admitted actors and rejects forged updates and stale moves atomically`() {
        val host = CanvasHost("red", participants = setOf("red", "gold", "spectator"))
        var sequence = 0

        fun apply(
            actor: String,
            action: CanvasWidgetAction,
        ) {
            val element = host.document.elements.single()
            host.apply(
                CanvasOperation("action-${sequence++}", 0, CanvasCommand.WidgetAction(element.id, element.version, action)),
                actor,
                6_000,
            )
        }

        val board = CanvasElement("game", "forged", CanvasBounds(0.0, 0.0, 420.0, 560.0), CanvasContent.Widget(CanvasConnectFour()))
        host.apply(CanvasOperation("add", 0, CanvasCommand.Add(board)), "red", 0)
        apply("red", CanvasWidgetAction.JoinConnectFour)
        apply("gold", CanvasWidgetAction.JoinConnectFour)
        val before = host.document
        assertFailsWith<IllegalArgumentException> { apply("spectator", CanvasWidgetAction.PlayConnectFour(0)) }
        assertEquals(before, host.document)
        assertFailsWith<IllegalArgumentException> { apply("outsider", CanvasWidgetAction.JoinConnectFour) }
        assertEquals(before, host.document)
        val current = before.elements.single()
        val forged = current.copy(content = CanvasContent.Widget(CanvasConnectFour(listOf("red", "gold"), listOf(0))))
        assertFailsWith<IllegalArgumentException> {
            host.apply(CanvasOperation("forged", 0, CanvasCommand.Update(current.id, current.version, forged)), "spectator", 6_000)
        }
        assertEquals(before, host.document)
        apply("red", CanvasWidgetAction.PlayConnectFour(0))
        val accepted = host.document
        assertFailsWith<IllegalArgumentException> {
            host.apply(
                CanvasOperation("stale", 0, CanvasCommand.WidgetAction(current.id, current.version, CanvasWidgetAction.PlayConnectFour(1))),
                "gold",
                6_001,
            )
        }
        assertEquals(accepted, host.document)
        assertEquals(
            listOf("red", "gold"),
            ((accepted.elements.single().content as CanvasContent.Widget).widget as CanvasConnectFour).players,
        )
    }
}
