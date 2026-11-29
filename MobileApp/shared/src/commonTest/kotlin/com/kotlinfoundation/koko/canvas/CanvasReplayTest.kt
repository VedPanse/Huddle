package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasPreviewCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasReplayCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CanvasReplayTest {
    @Test
    fun `replay round trips accepted edits removal and clear without changing the current document`() {
        val start = CanvasDocument(id = "drawing")
        val ink =
            CanvasElement(
                "ink",
                "artist",
                CanvasBounds(-600.0, 1200.0, 40.0, 60.0),
                CanvasContent.Ink(listOf(CanvasPoint(0.0, 0.0), CanvasPoint(1.0, 1.0)), 0xFFA9F4C5, 3.0),
                version = 1,
            )
        val added = start.copy(revision = 1, elements = listOf(ink))
        val moved = added.copy(revision = 2, elements = listOf(ink.copy(bounds = ink.bounds.copy(x = 500.0), version = 2)))
        val cleared = moved.copy(revision = 3, generation = 1, elements = emptyList())
        val replay =
            listOf(
                added,
                moved,
                cleared,
            ).fold(CanvasReplay(start)) { journal, document -> CanvasReplayCodec.appendBounded(journal, document) }
        val decoded = CanvasReplayCodec.decode(CanvasReplayCodec.encode(replay))
        assertEquals(listOf(start, added, moved, cleared), (0 until decoded.frameCount).map(decoded::frame))
        assertEquals(cleared, decoded.frame(decoded.frameCount - 1))
        assertFailsWith<IllegalArgumentException> { decoded.frame(4) }
    }

    @Test
    fun `old transitions fold into a real checkpoint within the replay bound`() {
        var document = CanvasDocument(id = "bounded")
        var replay = CanvasReplay(document)
        repeat(CanvasReplay.MAX_STEPS + 12) { index ->
            document = document.copy(revision = index.toLong() + 1)
            replay = replay.append(document)
        }
        assertEquals(CanvasReplay.MAX_STEPS + 1, replay.frameCount)
        assertEquals(12L, replay.base.revision)
        assertEquals(document, replay.frame(replay.frameCount - 1))
        assertTrue(CanvasReplayCodec.encode(replay).encodeToByteArray().size < CanvasReplayCodec.MAX_BYTES)
    }

    @Test
    fun `history preview samples ink endpoints and text while preserving the canonical document`() {
        val points = List(1000) { CanvasPoint(it / 999.0, it / 999.0) }
        val content = CanvasContent.Ink(points, 0xFFA9F4C5, 3.0)
        val document =
            CanvasDocument(
                id = "large",
                elements =
                    List(16) { index ->
                        CanvasElement(
                            "ink-$index",
                            "artist",
                            CanvasBounds(index * 300.0, 0.0, 200.0, 200.0),
                            content,
                        )
                    },
            )
        val preview = CanvasPreviewCodec.decode(CanvasPreviewCodec.encode(document))
        assertEquals(12, preview.elements.size)
        val sampled = (preview.elements.first().content as CanvasContent.Ink).points
        assertEquals(48, sampled.size)
        assertEquals(points.first(), sampled.first())
        assertEquals(points.last(), sampled.last())
        assertEquals(1000, (document.elements.first().content as CanvasContent.Ink).points.size)
    }
}
