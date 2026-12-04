package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasInkEnvelope
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkLifecycle
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkPreviewCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkScope
import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomContext
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomTransients
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPlayer
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessProjection
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CanvasInkBurstContinuityTest {
    @Test
    fun eighteenStrokesStayVisibleAndOrderedThroughCanonicalCatchup() {
        val f = Fixture()
        for (n in 1..18) {
            assertTrue(f.update(n))
            assertTrue(f.finish(n))
            f.now += 50
        }
        assertEquals((1..18).map(f::id), f.ids)
        // Stroke 12's more detailed final update can trail the terminal for stroke 18.
        assertTrue(f.update(12, 2))
        assertEquals((1..18).map(f::id), f.ids)
        assertEquals(
            f.id(12),
            f.transients.previews
                .previewElement("artist", null, f.id(12))
                ?.id,
        )
        f.replaceDocument(listOf(f.element(12)))
        assertEquals((1..18).filter { it != 12 }.map(f::id), f.ids)
        f.replaceDocument(emptyList())
        assertFalse(f.update(12, 3))
        assertFalse(f.finish(12))
        assertTrue(f.cancel(5))
        assertFalse(f.update(5, 2))
        assertEquals((1..18).filter { it != 5 && it != 12 }.map(f::id), f.ids)
        assertTrue(
            f.state.value.previews
                .all { (it.content as CanvasContent.Ink).points.size <= 16 },
        )
    }

    @Test
    fun eachFinishKeepsItsOwnDeadlineEvenWhenTheFinalUpdateArrivesLate() {
        val f = Fixture()
        assertTrue(f.finish(1))
        f.now = 100
        assertTrue(f.update(2))
        assertTrue(f.finish(2))
        f.now = 200
        assertTrue(f.update(3))
        assertTrue(f.update(4))
        assertFalse(f.finish(3))
        f.now = 4_999
        f.transients.expire(f.now)
        assertTrue(f.update(1, 2))
        assertFalse(f.finish(1))
        assertEquals(listOf(f.id(1), f.id(2)), f.ids)
        f.now = 5_000
        f.transients.expire(f.now)
        assertEquals(listOf(f.id(2)), f.ids)
        assertFalse(f.update(1, 3))
        f.now = 5_100
        f.transients.expire(f.now)
        assertTrue(f.ids.isEmpty())
        assertFalse(f.finish(2))
    }

    @Test
    fun undoBeforeFirstPreviewAndGenerationClearFenceOldOutlines() {
        val f = Fixture()
        f.replaceDocument(listOf(f.element(1)))
        f.replaceDocument(emptyList())
        assertFalse(f.finish(1))
        assertFalse(f.update(1, 2))
        assertTrue(f.update(2))
        assertTrue(f.finish(2))
        f.replaceDocument(emptyList(), generation = 1)
        assertTrue(f.ids.isEmpty())
        assertFalse(f.update(2, 2))
        f.scope = f.scope.copy(generation = 1)
        assertTrue(f.update(1))
    }

    @Test
    fun oldConnectionCannotReplaceFreshGeometryAndRevocationDropsTheEntireBurst() {
        val f = Fixture()
        val original = f.scope
        for (n in 1..3) {
            assertTrue(f.update(n))
            assertTrue(f.finish(n))
        }
        f.scope = original.copy(connectionToken = "replacement")
        assertTrue(f.update(9))
        assertEquals(listOf(f.id(9)), f.ids)
        f.scope = original
        assertFalse(f.update(10))
        assertEquals(listOf(f.id(9)), f.ids)
        f.transients.disconnected("artist", false)
        assertTrue(f.ids.isEmpty())
    }

    @Test
    fun changingGameTurnsDropsEveryHeldRoundOutlineAndPreservesBoardInk() {
        val f = Fixture()
        assertTrue(f.update(1))
        assertTrue(f.finish(1))
        val game =
            DrawGuessProjection(
                "round",
                DrawGuessPhase.DRAWING,
                listOf(DrawGuessPlayer("artist", "Artist"), DrawGuessPlayer("guest", "Guest")),
                "artist",
                0,
                2,
                1000,
                mapOf("artist" to 0, "guest" to 0),
                emptySet(),
            )
        f.gameId = game.id
        f.scope = f.scope.copy(documentId = game.id, turnIndex = game.turnNumber)
        f.state.value = f.state.value.copy(games = mapOf(game.id to game), gameDocuments = mapOf(game.id to CanvasDocument(game.id)))
        repeat(3) {
            assertTrue(f.update(it + 1))
            assertTrue(f.finish(it + 1))
        }
        assertEquals(
            3,
            f.state.value.gamePreviews
                .getValue(game.id)
                .size,
        )
        f.transients.clearGamePreviews(game.id)
        f.state.value = f.state.value.copy(games = mapOf(game.id to game.copy(turnIndex = 1, artistId = "guest")))
        assertFalse(f.update(2, 2))
        assertTrue(
            f.state.value.gamePreviews
                .isEmpty(),
        )
        assertEquals(listOf(f.id(1)), f.ids)
    }

    @Test
    fun outlinedGeometryIsBoundedPerArtistAndAcrossTheRoom() {
        val f = Fixture()
        for (artist in 1..6) {
            f.actor = "artist-$artist"
            repeat(CanvasInkLifecycle.MAX_OUTLINES_PER_ACTOR + 1) {
                assertTrue(f.update(it + 1))
                assertTrue(f.finish(it + 1))
            }
            assertEquals(
                CanvasInkLifecycle.MAX_OUTLINES_PER_ACTOR,
                f.state.value.previews
                    .count { it.authorId == f.actor },
            )
            assertFalse(f.update(1, 2))
        }
        assertEquals(CanvasInkLifecycle.MAX_OUTLINES, f.ids.size)
        f.transients.disconnected(null, true)
        assertTrue(f.ids.isEmpty())
    }

    private class Fixture {
        var now = 0L
        var actor = "artist"
        var gameId: String? = null
        var scope = CanvasInkScope("board", 0, "authority", "binding")
        val state = MutableStateFlow(CanvasLiveState(document = CanvasDocument("board")))
        val transients =
            CanvasRoomTransients(
                state,
                { CanvasRoomContext("board", "host", Participant("host", "Host"), emptyMap(), null, true) },
                { now },
                { _, _, _ -> },
                {},
            )
        val ids get() = state.value.previews.map { it.id }

        fun id(n: Int) = "$actor-$n"

        fun element(n: Int) =
            CanvasElement(
                id(n),
                actor,
                CanvasBounds(0.0, 0.0, 8.0, 8.0),
                CanvasContent.Ink(listOf(CanvasPoint(0.0, 0.0), CanvasPoint(1.0, 1.0)), 0xFFFFFFFF, 1.0),
            )

        fun replaceDocument(
            elements: List<CanvasElement>,
            generation: Long = 0,
        ) {
            val previous = state.value.document
            val next = previous.copy(elements = elements, generation = generation, revision = previous.revision + 1)
            state.value = state.value.copy(document = next)
            transients.recordRemovals(previous, next)
            transients.synchronizeCanonical()
        }

        fun update(
            n: Int,
            seq: Long = 1,
        ) = receive(n, seq, "update", assertNotNull(CanvasInkPreviewCodec.encode(element(n), scope.documentId)))

        fun finish(n: Int) = receive(n, 3, "finished", null)

        fun cancel(n: Int) = receive(n, 4, "cancelled", null)

        private fun receive(
            n: Int,
            seq: Long,
            phase: String,
            geometry: String?,
        ) = transients.previews.acceptScopedPreview(actor, geometry, gameId, CanvasInkEnvelope(scope, id(n), n.toLong(), seq, phase))
    }
}
