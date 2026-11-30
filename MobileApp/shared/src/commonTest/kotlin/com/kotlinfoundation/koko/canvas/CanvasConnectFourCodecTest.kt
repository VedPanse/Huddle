package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasReplayCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasConnectFourCodecTest {
    @Test
    fun `game seats and legal moves survive checkpoint and replay decoding`() {
        val initial = document(CanvasConnectFour())
        val seated = document(CanvasConnectFour(listOf("alex", "mia")), revision = 2)
        val played = document(CanvasConnectFour(listOf("alex", "mia"), listOf(0, 1, 0)), revision = 3)
        listOf(initial, seated, played).forEach { checkpoint ->
            assertEquals(checkpoint, CanvasDocumentCodec.decode(CanvasDocumentCodec.encode(checkpoint)))
        }
        val replay = CanvasReplay(initial).append(seated).append(played)
        val restored = CanvasReplayCodec.decode(CanvasReplayCodec.encode(replay))
        assertEquals(replay, restored)
        assertEquals(played, restored.frame(2))
    }

    @Test
    fun `join play and reset intents use typed action names and a dedicated column field`() {
        val actions =
            listOf(
                CanvasWidgetAction.JoinConnectFour,
                CanvasWidgetAction.PlayConnectFour(3),
                CanvasWidgetAction.ResetConnectFour,
            )
        actions.forEachIndexed { index, action ->
            val operation = CanvasOperation("game-action-$index", 0, CanvasCommand.WidgetAction("game", 2, action))
            val encoded = CanvasDocumentCodec.encodeOperation(operation)
            assertEquals(operation, CanvasDocumentCodec.decodeOperation(encoded))
            assertFalse(encoded.contains("option_index"))
            if (action is CanvasWidgetAction.PlayConnectFour) {
                assertTrue(encoded.contains("\"column\":3"))
                assertTrue(encoded.contains("play_connect_four"))
            } else {
                assertFalse(encoded.contains("\"column\""))
            }
        }
    }

    @Test
    fun `invalid game seats turns columns and completed-game continuations cannot enter checkpoints`() {
        val invalid =
            listOf(
                """{"kind":"connect_four","moves":[0]}""",
                """{"kind":"connect_four","players":["alex","alex"]}""",
                """{"kind":"connect_four","players":["alex","mia","sam"]}""",
                """{"kind":"connect_four","players":["alex","mia"],"moves":[7]}""",
                """{"kind":"connect_four","players":["alex","mia"],"moves":[0,0,0,0,0,0,0]}""",
                """{"kind":"connect_four","players":["alex","mia"],"moves":[0,1,0,1,0,1,0,2]}""",
            )
        invalid.forEach { widget ->
            assertFails { CanvasDocumentCodec.decode(storedGame(widget)) }
        }
    }

    @Test
    fun `playing requires a present column within the board`() {
        val operation = CanvasOperation("play", 0, CanvasCommand.WidgetAction("game", 2, CanvasWidgetAction.PlayConnectFour(3)))
        val encoded = CanvasDocumentCodec.encodeOperation(operation)
        assertFails { CanvasDocumentCodec.decodeOperation(encoded.replace("\"column\":3", "\"column\":null")) }
        assertFails { CanvasDocumentCodec.decodeOperation(encoded.replace("\"column\":3", "\"column\":-1")) }
        assertFails { CanvasDocumentCodec.decodeOperation(encoded.replace("\"column\":3", "\"column\":7")) }
    }

    private fun document(
        game: CanvasConnectFour,
        revision: Long = 1,
    ) = CanvasDocument(
        "game-canvas",
        revision = revision,
        elements =
            listOf(
                CanvasElement(
                    "game",
                    "alex",
                    CanvasBounds(0.0, 0.0, 560.0, 480.0),
                    CanvasContent.Widget(game),
                    version = revision,
                ),
            ),
    )

    private fun storedGame(widget: String) =
        """
        {"schema_version":1,"document":{"id":"game-canvas","revision":1,"generation":0,"elements":[
          {"id":"game","author_id":"alex","bounds":{"x":0.0,"y":0.0,"width":560.0,"height":480.0},
           "content":{"kind":"widget","widget":$widget},"version":1}
        ]}}
        """.trimIndent()
}
