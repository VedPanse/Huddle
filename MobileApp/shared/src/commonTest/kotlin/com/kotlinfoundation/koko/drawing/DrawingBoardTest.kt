package com.kotlinfoundation.koko.drawing

import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingLimits
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class DrawingBoardTest {
    @Test
    fun `normalized coordinates reject non finite and out of bounds input`() {
        listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -0.01f, 1.01f).forEach { value ->
            assertFailsWith<IllegalArgumentException> { DrawingPoint(value, 0.5f) }
            assertFailsWith<IllegalArgumentException> { DrawingPoint(0.5f, value) }
        }
        assertEquals(DrawingPoint(0f, 1f), DrawingPoint(0f, 1f))
    }

    @Test
    fun `stroke identifiers and payload sizes are bounded`() {
        assertFailsWith<IllegalArgumentException> { stroke().copy(id = "") }
        assertFailsWith<IllegalArgumentException> { stroke().copy(authorId = "another person") }
        assertFailsWith<IllegalArgumentException> { stroke().copy(id = "a".repeat(DrawingLimits.MAX_ID_LENGTH + 1)) }
        assertFailsWith<IllegalArgumentException> { stroke().copy(points = emptyList()) }
        assertFailsWith<IllegalArgumentException> {
            stroke().copy(points = List(DrawingLimits.MAX_POINTS_PER_STROKE + 1) { DrawingPoint(0f, 0f) })
        }
        assertFailsWith<IllegalArgumentException> { stroke().copy(width = Float.NaN) }
        assertFailsWith<IllegalArgumentException> { stroke().copy(width = 0f) }
        assertFailsWith<IllegalArgumentException> { stroke().copy(colorArgb = 0x1FFFFFFFFL) }
    }

    @Test
    fun `new contributions preserve order and advance revision`() {
        val first = stroke()
        val second = stroke().copy(id = "second", authorId = "guest")
        val board = DrawingBoard().update(first).update(second)

        assertEquals(2L, board.revision)
        assertEquals(listOf(first, second), board.strokes)
    }

    @Test
    fun `extending a stroke retains one stroke and increments revision`() {
        val first = stroke()
        val extended = first.copy(points = first.points + DrawingPoint(0.8f, 0.9f))
        val board = DrawingBoard().update(first).update(extended)

        assertEquals(2L, board.revision)
        assertEquals(listOf(extended), board.strokes)
    }

    @Test
    fun `duplicate and delayed shorter prefixes do not duplicate accepted work`() {
        val first = stroke()
        val extended = first.copy(points = first.points + DrawingPoint(0.8f, 0.9f))
        val board = DrawingBoard().update(extended)

        assertSame(board, board.update(extended))
        assertSame(board, board.update(first))
        assertEquals(1L, board.revision)
    }

    @Test
    fun `authors cannot overwrite another contribution by reusing its identifier`() {
        val first = stroke()
        val board = DrawingBoard().update(first)

        assertFailsWith<IllegalArgumentException> { board.update(first.copy(authorId = "intruder")) }
        assertEquals(listOf(first), board.strokes)
    }

    @Test
    fun `accepted points and stroke metadata cannot be rewritten`() {
        val first = stroke()
        val board = DrawingBoard().update(first)

        assertFailsWith<IllegalArgumentException> {
            board.update(first.copy(points = listOf(DrawingPoint(0.9f, 0.9f))))
        }
        assertFailsWith<IllegalArgumentException> { board.update(first.copy(colorArgb = 0xFFFF0000L)) }
        assertFailsWith<IllegalArgumentException> { board.update(first.copy(width = 0.02f)) }
    }

    @Test
    fun `board rejects too many strokes without losing accepted work`() {
        val full =
            DrawingBoard(
                revision = DrawingLimits.MAX_STROKES.toLong(),
                strokes = List(DrawingLimits.MAX_STROKES) { stroke().copy(id = "stroke-$it") },
            )

        assertFailsWith<IllegalArgumentException> { full.update(stroke().copy(id = "overflow")) }
        assertEquals(DrawingLimits.MAX_STROKES, full.strokes.size)
    }

    @Test
    fun `remote updates ignore duplicates and require an uninterrupted host sequence`() {
        val first = stroke()
        val board = DrawingBoard().applyRemoteStroke(1, first)

        assertSame(board, board.applyRemoteStroke(1, first))
        assertSame(board, board.applyRemoteStroke(0, first))
        assertFailsWith<IllegalArgumentException> {
            board.applyRemoteStroke(3, first.copy(id = "missing-update"))
        }
        assertFailsWith<IllegalArgumentException> { board.applyRemoteStroke(2, first) }
    }

    @Test
    fun `clear increments revision and generation and rejects delayed old generation strokes`() {
        val first = stroke()
        val cleared = DrawingBoard().update(first).clear()

        assertEquals(2L, cleared.revision)
        assertEquals(1L, cleared.generation)
        assertEquals(emptyList(), cleared.strokes)
        assertFailsWith<IllegalArgumentException> {
            cleared.applyRemoteStroke(revision = 3, stroke = first, generation = 0)
        }
        val next = cleared.applyRemoteStroke(3, first.copy(id = "new-gesture"), generation = 1)
        assertEquals(3L, next.revision)
    }

    @Test
    fun `remote clears cannot skip events or reuse the previous generation`() {
        val board = DrawingBoard().update(stroke())

        assertFailsWith<IllegalArgumentException> { board.applyRemoteClear(3, 1) }
        assertFailsWith<IllegalArgumentException> { board.applyRemoteClear(2, 0) }
        val cleared = board.applyRemoteClear(2, 1)
        assertEquals(board.clear(), cleared)
        assertSame(cleared, cleared.applyRemoteClear(2, 1))
    }

    @Test
    fun `invalid snapshots and participant names are rejected`() {
        assertFailsWith<IllegalArgumentException> { DrawingBoard(revision = -1) }
        assertFailsWith<IllegalArgumentException> { DrawingBoard(generation = 1) }
        assertFailsWith<IllegalArgumentException> { DrawingBoard(strokes = listOf(stroke(), stroke())) }
        assertFailsWith<IllegalArgumentException> { Participant("guest", "  ") }
        assertFailsWith<IllegalArgumentException> { Participant("guest", "name\nwith-control") }
        assertFailsWith<IllegalArgumentException> {
            Participant("guest", "a".repeat(DrawingLimits.MAX_NAME_LENGTH + 1))
        }
    }

    private fun stroke(): DrawingStroke =
        DrawingStroke(
            id = "stroke-1",
            authorId = "artist",
            colorArgb = 0xFF142850L,
            width = 0.005f,
            points = listOf(DrawingPoint(0.1f, 0.2f), DrawingPoint(0.3f, 0.4f)),
        )
}
