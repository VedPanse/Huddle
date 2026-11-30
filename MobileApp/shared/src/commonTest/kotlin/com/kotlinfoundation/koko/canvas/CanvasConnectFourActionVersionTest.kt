package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class CanvasConnectFourActionVersionTest {
    @Test
    fun `a delayed double click cannot inherit a later turn's accepted version`() {
        val host = host(CanvasConnectFour(listOf("red", "gold")))
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.updateShared(shared(host.document))
        val oldClick = CanvasWorkspaceUiEvent.WidgetAction("game", CanvasWidgetAction.PlayConnectFour(0), VERSION)
        editor.onUiEvent(oldClick)
        host.apply(CanvasOperation("red-first", 0, command(effects)), "red", 0)
        val afterFirst = host.document.elements.single()
        host.apply(
            CanvasOperation("gold-first", 0, CanvasCommand.WidgetAction("game", afterFirst.version, CanvasWidgetAction.PlayConnectFour(1))),
            "gold",
            1,
        )
        val beforeDelayedClick = host.document
        editor.updateShared(shared(beforeDelayedClick))
        editor.onUiEvent(oldClick)
        assertEquals(VERSION, command(effects).expectedVersion)
        assertFailsWith<IllegalArgumentException> {
            host.apply(CanvasOperation("red-delayed-second", 0, command(effects)), "red", 2)
        }
        assertEquals(beforeDelayedClick, host.document)
        assertEquals(listOf(0, 1), game(host.document).moves)
    }

    @Test
    fun `a delayed restart cannot erase a different round's moves`() {
        val host = host(CanvasConnectFour(listOf("red", "gold"), listOf(0, 1)))
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.updateShared(shared(host.document))
        val oldReset = CanvasWorkspaceUiEvent.WidgetAction("game", CanvasWidgetAction.ResetConnectFour, VERSION)
        editor.onUiEvent(oldReset)
        host.apply(CanvasOperation("reset-first", 0, command(effects)), "red", 0)
        val lobby = host.document.elements.single()
        host.apply(
            CanvasOperation("join-next", 0, CanvasCommand.WidgetAction("game", lobby.version, CanvasWidgetAction.JoinConnectFour)),
            "gold",
            1,
        )
        val joined = host.document.elements.single()
        host.apply(
            CanvasOperation("move-next", 0, CanvasCommand.WidgetAction("game", joined.version, CanvasWidgetAction.PlayConnectFour(3))),
            "red",
            2,
        )
        val nextRound = host.document
        editor.updateShared(shared(nextRound))
        editor.onUiEvent(oldReset)
        assertEquals(VERSION, command(effects).expectedVersion)
        assertFailsWith<IllegalArgumentException> { host.apply(CanvasOperation("delayed-reset", 0, command(effects)), "red", 3) }
        assertEquals(nextRound, host.document)
        assertEquals(listOf(3), game(host.document).moves)
    }

    @Test
    fun `ordinary widget buttons retain their current-version behavior when no rendered version is supplied`() {
        val host = host(CanvasWidget.Dice())
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        val ordinaryClick = CanvasWorkspaceUiEvent.WidgetAction("game", CanvasWidgetAction.RollDice)
        editor.updateShared(shared(host.document))
        editor.onUiEvent(ordinaryClick)
        assertEquals(VERSION, command(effects).expectedVersion)
        host.apply(CanvasOperation("roll-first", 0, command(effects)), "red", 0)
        editor.updateShared(shared(host.document))
        editor.onUiEvent(ordinaryClick)
        assertEquals(
            host.document.elements
                .single()
                .version,
            command(effects).expectedVersion,
        )
        host.apply(CanvasOperation("roll-second", 0, command(effects)), "red", 1)
        assertEquals(VERSION + 2, host.document.revision)
    }

    private fun host(widget: CanvasWidget): CanvasHost {
        val element =
            CanvasElement(
                "game",
                "red",
                CanvasBounds(0.0, 0.0, 420.0, 360.0),
                CanvasContent.Widget(widget),
                version = VERSION,
            )
        return CanvasHost("red", CanvasDocument("canvas", VERSION, elements = listOf(element)), setOf("red", "gold"), rollDie = { 6 })
    }

    private fun shared(document: CanvasDocument) = CanvasWorkspaceSharedState(document = document, userId = "red", isConnected = true)

    private fun command(effects: List<CanvasWorkspaceEffect>) =
        assertIs<CanvasCommand.WidgetAction>(effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().last().command)

    private fun game(document: CanvasDocument) = (document.elements.single().content as CanvasContent.Widget).widget as CanvasConnectFour

    private companion object {
        const val VERSION = 7L
    }
}
