package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.response.drawing.asResponse
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCrop
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import com.kotlinfoundation.koko.domain.model.canvas.CanvasVersion
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CanvasDocumentCodecTest {
    @Test
    fun `all element and widget types round trip without embedding an asset`() {
        val contents =
            listOf(
                CanvasContent.Ink(listOf(CanvasPoint(0.1, 0.2), CanvasPoint(0.8, 0.9)), 0xFFA9F4C5, 5.0),
                CanvasContent.Text("Together", fontSize = 32.0),
                CanvasContent.Note("A useful idea"),
                CanvasContent.Photo("photo-hash", CanvasCrop(0.1, 0.2, 0.8, 0.9)),
                CanvasContent.FileCard("pdf-hash", "Notes.pdf", "application/pdf", 1_000),
                CanvasContent.Shape(CanvasShapeKind.ARROW),
                CanvasContent.Frame("Our plan"),
                CanvasContent.Widget(CanvasWidget.Vote("Where next?", listOf("Here", "There"), mapOf("alex" to 1))),
                CanvasContent.Widget(CanvasWidget.Timer(90, 1_000)),
                CanvasContent.Widget(CanvasWidget.Dice(5)),
                CanvasContent.Widget(CanvasWidget.Sticker("✨")),
                CanvasContent.Activity("game-one"),
            )
        val document =
            CanvasDocument(
                "document",
                20,
                1,
                contents.mapIndexed {
                    index,
                    content,
                    ->
                    element("element-$index", content).copy(groupId = "group", rotationDegrees = 15.0, zIndex = index, version = 2)
                },
            )
        val encoded = CanvasDocumentCodec.encode(document)
        assertTrue(encoded.contains("\"schema_version\":1"))
        assertEquals(document, CanvasDocumentCodec.decode(encoded))
        assertEquals(setOf("photo-hash", "pdf-hash"), document.assetIds)
    }

    @Test
    fun `every edit intent round trips with expected versions and no actor chosen in payload`() {
        val note = element("note", CanvasContent.Note("Hi"))
        val commands =
            listOf(
                CanvasCommand.Add(note),
                CanvasCommand.Update("note", 1, note.copy(bounds = CanvasBounds(10.0, 20.0, 80.0, 60.0))),
                CanvasCommand.Delete("note", 1),
                CanvasCommand.Transform(listOf(CanvasVersion("note", 1)), CanvasTransform(3.0, 4.0, 2.0, 30.0, CanvasPoint(40.0, 30.0))),
                CanvasCommand.AcquireLease("note"),
                CanvasCommand.ReleaseLease("note"),
                CanvasCommand.WidgetAction("vote", 1, CanvasWidgetAction.Vote(1)),
                CanvasCommand.WidgetAction("timer", 1, CanvasWidgetAction.StartTimer),
                CanvasCommand.WidgetAction("timer", 2, CanvasWidgetAction.ResetTimer),
                CanvasCommand.WidgetAction("die", 1, CanvasWidgetAction.RollDice),
                CanvasCommand.Clear,
                CanvasCommand.Undo,
                CanvasCommand.Redo,
            )
        commands.forEachIndexed { index, command ->
            val operation = CanvasOperation("operation-$index", 0, command)
            assertEquals(operation, CanvasDocumentCodec.decodeOperation(CanvasDocumentCodec.encodeOperation(operation)))
        }
    }

    @Test
    fun `legacy archives retain their aspect ratio line width author and accepted revision`() {
        val stroke = DrawingStroke("stroke", "alex", 0xFFA9F4C5, 0.006f, listOf(DrawingPoint(0.25f, 0.75f)))
        val old = DrawingBoard().update(stroke)
        val converted = CanvasDocumentCodec.decode(DrawingProtocol.json.encodeToString(old.asResponse()), "old-id")
        assertEquals("old-id", converted.id)
        assertEquals(old.revision, converted.revision)
        val element = converted.elements.single()
        assertEquals(CanvasBounds(0.0, 0.0, 1024.0, 768.0), element.bounds)
        assertEquals("alex", element.authorId)
        val ink = element.content as CanvasContent.Ink
        assertEquals(CanvasPoint(0.25, 0.75), ink.points.single())
        assertEquals(stroke.width.toDouble() * 1024, ink.width)
    }

    @Test
    fun `future versions unknown fields nonfinite geometry and invalid crops are rejected`() {
        val valid = CanvasDocumentCodec.encode(CanvasDocument(elements = listOf(element("note", CanvasContent.Note("Hi")))))
        assertFailsWith<IllegalArgumentException> {
            CanvasDocumentCodec.decode(
                valid.replace("\"schema_version\":1", "\"schema_version\":99"),
            )
        }
        assertFailsWith<IllegalArgumentException> { CanvasDocumentCodec.decode(valid.dropLast(1) + ",\"unexpected\":true}") }
        assertFailsWith<IllegalArgumentException> { CanvasPoint(Double.NaN, 0.0) }
        assertFailsWith<IllegalArgumentException> { CanvasBounds(0.0, 0.0, -1.0, 100.0) }
        assertFailsWith<IllegalArgumentException> { CanvasCrop(0.8, 0.0, 0.2, 1.0) }
    }

    private fun element(
        id: String,
        content: CanvasContent,
    ) = CanvasElement(id, "alex", CanvasBounds(0.0, 0.0, 80.0, 60.0), content)
}
