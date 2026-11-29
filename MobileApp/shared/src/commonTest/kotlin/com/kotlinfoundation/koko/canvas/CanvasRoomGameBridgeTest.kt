package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasGameDeltaResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasSnapshotRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Recipient-specific game projections over real bridges and encoded wire messages. */
@OptIn(ExperimentalCoroutinesApi::class)
class CanvasRoomGameBridgeTest {
    @Test
    fun `game projections preserve private words current artist previews and completed round galleries`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val (id, word) = createDrawingGame(network)
            assertRejectedGuestDrawing(network, id)
            network.host.preview(ink("live-game", "host"), id)
            network.deliver()
            val stalePreview = network.sent.last { it.to == "bob" && it.packet is CanvasPreviewResponse }.packet
            assertEquals(
                "host-person",
                network.bob.state.value.gamePreviews[id]
                    ?.single()
                    ?.authorId,
            )
            assertTrue(
                network.bob.state.value.previews
                    .isEmpty(),
            )
            assertFailsWith<IllegalArgumentException> { network.alice.preview(ink("wrong-preview", "alice"), id) }
            network.host.game(
                "draw",
                id,
                CanvasDocumentCodec.encodeOperation(CanvasOperation("draw-round", 0, CanvasCommand.Add(ink("round-ink", "host-person")))),
            )
            network.deliver()
            assertTrue(network.host.state.value.gameCanUndo[id] == true)
            assertFalse(network.alice.state.value.gameCanUndo[id] == true)
            val staleRoundPackets = network.sent.filter { it.to == "bob" && it.packet is CanvasGameDeltaResponse }.map { it.packet }
            assertTrue(staleRoundPackets.isNotEmpty(), "Small strokes must use semantic game deltas, not full drawing snapshots.")
            network.host.game("advance", id)
            network.deliver()
            assertCompletedRoundAndNewArtist(network, id, word)
            network.bob.receive("host", stalePreview)
            assertTrue(network.bob.state.value.ready, "An old artist's delayed transient preview must not reject the admitted host.")
            assertTrue(
                network.bob.state.value.gamePreviews[id]
                    .orEmpty()
                    .isEmpty(),
            )
            staleRoundPackets.forEach { network.bob.receive("host", it) }
            assertTrue(
                network.bob.state.value.gameDocuments
                    .getValue(id)
                    .elements
                    .isEmpty(),
                "Late prior-round chunks must not restore its drawing after a turn change.",
            )
            assertNextRoundAndFinishedGame(network, id, stalePreview)
        }

    private suspend fun createDrawingGame(network: BridgeNetwork): Pair<String, String> {
        network.host.game("create", value = "512,384")
        network.deliver()
        val id =
            network.host.state.value.games.keys
                .single()
        network.alice.game("join", id)
        network.bob.game("join", id)
        network.deliver()
        network.host.game("start", id)
        network.deliver()
        val word =
            assertNotNull(
                network.host.state.value.games[id]
                    ?.secretWord,
            )
        assertNull(
            network.alice.state.value.games[id]
                ?.secretWord,
        )
        assertNull(
            network.bob.state.value.games[id]
                ?.secretWord,
        )
        return id to word
    }

    private suspend fun assertRejectedGuestDrawing(
        network: BridgeNetwork,
        id: String,
    ) {
        val snapshotsBeforeError = network.sent.count { it.packet is CanvasSnapshotRequest }
        network.alice.game(
            "draw",
            id,
            CanvasDocumentCodec.encodeOperation(CanvasOperation("unauthorized", 0, CanvasCommand.Add(ink("bad-game-ink", "alice")))),
        )
        network.deliver()
        assertNotNull(network.alice.state.value.error)
        assertEquals(
            snapshotsBeforeError,
            network.sent.count {
                it.packet is CanvasSnapshotRequest
            },
            "A semantic game rejection must not disconnect or trigger a canvas resync.",
        )
        assertTrue(network.alice.state.value.ready)
    }

    private fun assertCompletedRoundAndNewArtist(
        network: BridgeNetwork,
        id: String,
        word: String,
    ) {
        val gallery =
            network.bob.state.value.games
                .getValue(id)
                .gallery
                .single()
        assertEquals(0, gallery.roundIndex)
        assertEquals("host-person", gallery.artistId)
        assertEquals(word, gallery.word)
        assertEquals(
            "round-ink",
            gallery.document.elements
                .single()
                .id,
        )
        assertNotNull(
            network.alice.state.value.games[id]
                ?.secretWord,
        )
        assertNull(
            network.host.state.value.games[id]
                ?.secretWord,
        )
        assertNull(
            network.bob.state.value.games[id]
                ?.secretWord,
        )
        assertTrue(
            network.bob.state.value.gamePreviews[id]
                .orEmpty()
                .isEmpty(),
        )
    }

    private suspend fun assertNextRoundAndFinishedGame(
        network: BridgeNetwork,
        id: String,
        stalePreview: CanvasWireMessage,
    ) {
        network.alice.preview(ink("next-live", "alice"), id)
        network.deliver()
        assertEquals(
            "alice",
            network.bob.state.value.gamePreviews[id]
                ?.single()
                ?.authorId,
        )
        network.alice.game(
            "draw",
            id,
            CanvasDocumentCodec.encodeOperation(CanvasOperation("alice-draw", 0, CanvasCommand.Add(ink("alice-round", "alice")))),
        )
        network.deliver()
        assertTrue(network.alice.state.value.gameCanUndo[id] == true)
        assertFalse(network.bob.state.value.gameCanUndo[id] == true)
        network.alice.game("draw", id, CanvasDocumentCodec.encodeOperation(CanvasOperation("alice-undo", 0, CanvasCommand.Undo)))
        network.deliver()
        assertTrue(network.alice.state.value.gameCanRedo[id] == true)
        network.alice.requestSnapshot()
        network.deliver()
        assertTrue(
            network.alice.state.value.gameCanRedo[id] == true,
            "The focused game's snapshot must carry its own actor-specific redo state.",
        )
        network.host.game("advance", id)
        network.host.game("advance", id)
        network.deliver()
        assertEquals(
            DrawGuessPhase.FINISHED,
            network.bob.state.value.games[id]
                ?.phase,
        )
        assertEquals(
            3,
            network.bob.state.value.games
                .getValue(id)
                .gallery.size,
        )
        assertNull(
            network.bob.state.value.games[id]
                ?.secretWord,
        )
        network.bob.receive("host", stalePreview)
        assertTrue(
            network.bob.state.value.gamePreviews[id]
                .orEmpty()
                .isEmpty(),
            "Finished games must ignore in-flight drawing previews.",
        )
    }

    private fun ink(
        id: String,
        author: String,
    ) = CanvasElement(
        id,
        author,
        CanvasBounds(0.0, 0.0, 100.0, 100.0),
        CanvasContent.Ink(listOf(CanvasPoint(.1, .2), CanvasPoint(.7, .8)), 0xffa9f4c5, 4.0),
    )
}
