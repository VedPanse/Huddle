package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CanvasInkPreviewCodecTest {
    @Test
    fun tightTurnsBetweenUniformSamplePositionsSurviveTheRadioPreview() {
        val points =
            List(151) { i ->
                CanvasPoint(
                    i / 150.0,
                    when (i) {
                        53 -> 1.0
                        56 -> 0.0
                        else -> 0.5
                    },
                )
            }
        val outline = assertNotNull(CanvasInkPreviewCodec.sample(stroke(points)))
        val sampled = assertIs<CanvasContent.Ink>(outline.content).points
        assertTrue(sampled.any { it.y == 1.0 } && sampled.any { it.y == 0.0 })
    }

    @Test
    fun `long precise stroke becomes a small preview without changing canonical geometry`() {
        val points =
            List(CanvasLimits.MAX_POINTS_PER_INK) { index ->
                CanvasPoint(
                    0.123456789012345 + 0.86419753197531 * index / (CanvasLimits.MAX_POINTS_PER_INK - 1),
                    0.5 + 0.4 * sin(index * 0.127),
                )
            }
        val source = stroke(points)
        val canonical = CanvasDocument(id = "canvas", revision = 9, generation = 2, elements = listOf(source))
        val saved = CanvasDocumentCodec.encode(canonical)

        val encoded = assertNotNull(CanvasInkPreviewCodec.encode(source, "canvas"))
        val preview = CanvasDocumentCodec.decode(encoded).elements.single()
        val ink = assertIs<CanvasContent.Ink>(preview.content)

        assertTrue(encoded.encodeToByteArray().size <= CanvasInkPreviewCodec.MAX_BYTES)
        assertEquals(CanvasInkPreviewCodec.MAX_POINTS, ink.points.size)
        assertTrue(saved.encodeToByteArray().size > encoded.encodeToByteArray().size * 20)
        assertClose(points.first(), ink.points.first())
        assertClose(points.last(), ink.points.last())
        val intervals = ink.points.zipWithNext { first, second -> second.x - first.x }
        assertTrue(intervals.all { it > 0.0 })
        assertSame(points, assertIs<CanvasContent.Ink>(source.content).points)
        assertEquals(saved, CanvasDocumentCodec.encode(canonical))
        assertEquals(source, preview.copy(content = source.content))
    }

    @Test
    fun `single point and two point strokes retain their endpoints and appearance`() {
        val first = CanvasPoint(0.123456789, 0.987654321)
        val last = CanvasPoint(0.876543219, 0.234567891)
        listOf(listOf(first), listOf(first, last)).forEach { points ->
            val source = stroke(points)
            val encoded = assertNotNull(CanvasInkPreviewCodec.encode(source, "game-board"))
            val document = CanvasDocumentCodec.decode(encoded)
            val preview = document.elements.single()
            val ink = assertIs<CanvasContent.Ink>(preview.content)

            assertEquals("game-board", document.id)
            assertEquals(points.size, ink.points.size)
            points.zip(ink.points).forEach { (original, compact) -> assertClose(original, compact) }
            assertEquals(source, preview.copy(content = source.content))
            assertEquals(assertIs<CanvasContent.Ink>(source.content).colorArgb, ink.colorArgb)
            assertEquals(assertIs<CanvasContent.Ink>(source.content).width, ink.width)
        }
    }

    @Test
    fun `non ink objects are skipped`() {
        val note = stroke(listOf(CanvasPoint(0.0, 0.0))).copy(content = CanvasContent.Note("An ordinary object"))

        assertNull(CanvasInkPreviewCodec.encode(note, "canvas"))
    }

    @Test
    fun `metadata over the utf8 budget skips a preview deterministically without truncation`() {
        val points = List(CanvasInkPreviewCodec.MAX_POINTS) { CanvasPoint(it / 100.0, 0.123) }
        val source =
            stroke(points).copy(
                id = "中".repeat(128),
                authorId = "文".repeat(128),
                groupId = "群".repeat(128),
                bounds = CanvasBounds(123456.12345678901, 98765.987654321, 555555.123456789, 123456.987654321),
                rotationDegrees = 180.12345678901235,
                zIndex = Int.MAX_VALUE,
                version = Long.MAX_VALUE,
            )
        val documentId = "界".repeat(128)
        val canonical = CanvasDocument(id = documentId, elements = listOf(source))
        val saved = CanvasDocumentCodec.encode(canonical)
        assertTrue(saved.length < CanvasInkPreviewCodec.MAX_BYTES)
        assertTrue(saved.encodeToByteArray().size > CanvasInkPreviewCodec.MAX_BYTES)

        assertNull(CanvasInkPreviewCodec.encode(source, documentId))
        assertNull(CanvasInkPreviewCodec.encode(source, documentId))
        assertEquals(saved, CanvasDocumentCodec.encode(canonical))
    }

    private fun stroke(points: List<CanvasPoint>) =
        CanvasElement(
            id = "stroke-id",
            authorId = "artist-id",
            bounds = CanvasBounds(-123.456789, 321.987654, 812.3456789, 456.7891234),
            content = CanvasContent.Ink(points, 0x55A9F4C5, 12.3456789),
            rotationDegrees = 42.123456789,
            zIndex = 17,
            version = 7,
            groupId = "group-id",
        )

    private fun assertClose(
        original: CanvasPoint,
        preview: CanvasPoint,
    ) {
        assertTrue(abs(original.x - preview.x) <= 0.000500000001)
        assertTrue(abs(original.y - preview.y) <= 0.000500000001)
    }
}
