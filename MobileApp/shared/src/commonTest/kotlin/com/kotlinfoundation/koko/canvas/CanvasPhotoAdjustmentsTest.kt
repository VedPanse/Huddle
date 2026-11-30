package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasReplayCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCrop
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasPhotoAdjustmentsTest {
    @Test
    fun `older saved photos retain their asset crop and neutral colors`() {
        val document = CanvasDocumentCodec.decode(storedPhoto())
        val element = document.elements.single()
        val photo = element.content as CanvasContent.Photo
        assertEquals("source-jpeg", photo.assetId)
        assertEquals(CanvasCrop(0.1, 0.2, 0.8, 0.9), photo.crop)
        assertEquals(CanvasPhotoAdjustments(), photo.adjustments)
        assertEquals(2L, element.version)
        assertEquals("alex", element.authorId)
        assertEquals(setOf("source-jpeg"), document.assetIds)
    }

    @Test
    fun `neutral photos keep the established serialized form`() {
        val document = photoDocument(CanvasPhotoAdjustments())
        val encoded = CanvasDocumentCodec.encode(document)
        assertFalse(encoded.contains("photo_adjustments"))
        assertEquals(document, CanvasDocumentCodec.decode(encoded))
    }

    @Test
    fun `every filter and all adjustment values survive document and operation boundaries`() {
        CanvasPhotoFilter.entries.forEach { filter ->
            val adjustments = CanvasPhotoAdjustments(0.25, 1.5, 0.7, -0.4, filter)
            val document = photoDocument(adjustments)
            val encoded = CanvasDocumentCodec.encode(document)
            assertTrue(encoded.contains("photo_adjustments"))
            assertEquals(document, CanvasDocumentCodec.decode(encoded))
            val element = document.elements.single()
            val operation = CanvasOperation("photo-edit", 0, CanvasCommand.Update(element.id, 1, element))
            assertEquals(operation, CanvasDocumentCodec.decodeOperation(CanvasDocumentCodec.encodeOperation(operation)))
            assertEquals("source-jpeg", (element.content as CanvasContent.Photo).assetId)
        }
    }

    @Test
    fun `an older partial adjustment object fills only omitted settings with neutral defaults`() {
        val document = CanvasDocumentCodec.decode(storedPhoto("""{"brightness":0.25}"""))
        assertEquals(CanvasPhotoAdjustments(brightness = 0.25), (document.elements.single().content as CanvasContent.Photo).adjustments)
    }

    @Test
    fun `malformed serialized photo adjustments are rejected before becoming a document`() {
        val invalid =
            listOf(
                """{"brightness":1.01}""",
                """{"contrast":-0.01}""",
                """{"saturation":2.01}""",
                """{"warmth":-1.01}""",
                """{"filter":"UNKNOWN"}""",
                """{"unexpected":true}""",
                """{"brightness":NaN}""",
                """{"contrast":1e999}""",
            )
        invalid.forEach { adjustments ->
            assertFailsWith<IllegalArgumentException> { CanvasDocumentCodec.decode(storedPhoto(adjustments)) }
        }
    }

    @Test
    fun `adjustment endpoints are allowed while nonfinite and outside values are rejected`() {
        CanvasPhotoAdjustments(brightness = -1.0, contrast = 0.0, saturation = 2.0, warmth = 1.0)
        CanvasPhotoAdjustments(brightness = 1.0, contrast = 2.0, saturation = 0.0, warmth = -1.0)
        val nonfinite = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        nonfinite.forEach { value ->
            assertFailsWith<IllegalArgumentException> { CanvasPhotoAdjustments(brightness = value) }
            assertFailsWith<IllegalArgumentException> { CanvasPhotoAdjustments(contrast = value) }
            assertFailsWith<IllegalArgumentException> { CanvasPhotoAdjustments(saturation = value) }
            assertFailsWith<IllegalArgumentException> { CanvasPhotoAdjustments(warmth = value) }
        }
        assertFailsWith<IllegalArgumentException> { CanvasPhotoAdjustments(brightness = -1.01) }
        assertFailsWith<IllegalArgumentException> { CanvasPhotoAdjustments(warmth = 1.01) }
        assertFailsWith<IllegalArgumentException> { CanvasPhotoAdjustments(contrast = 2.01) }
        assertFailsWith<IllegalArgumentException> { CanvasPhotoAdjustments(saturation = -0.01) }
    }

    @Test
    fun `accepted photo adjustments undo redo and replay without replacing the original asset`() {
        val host = CanvasHost("alex")
        val original = photoDocument(CanvasPhotoAdjustments()).elements.single().copy(version = 0)
        host.apply(operation("add-photo", CanvasCommand.Add(original)), "alex", 0)
        var replay = CanvasReplay(host.document)
        val accepted = host.document.elements.single()
        val adjusted = accepted.copy(content = (accepted.content as CanvasContent.Photo).copy(adjustments = coloredPhoto()))
        val update = operation("adjust-photo", CanvasCommand.Update(accepted.id, accepted.version, adjusted))
        val encoded = CanvasDocumentCodec.encodeOperation(update)
        host.apply(CanvasDocumentCodec.decodeOperation(encoded), "alex", 1)
        replay = replay.append(host.document)
        assertEquals(coloredPhoto(), photo(host.document).adjustments)
        host.apply(operation("undo-photo", CanvasCommand.Undo), "alex", 2)
        replay = replay.append(host.document)
        assertEquals(CanvasPhotoAdjustments(), photo(host.document).adjustments)
        host.apply(operation("redo-photo", CanvasCommand.Redo), "alex", 3)
        replay = replay.append(host.document)

        val restored = CanvasReplayCodec.decode(CanvasReplayCodec.encode(replay))
        assertEquals(replay, restored)
        assertEquals(CanvasPhotoAdjustments(), photo(restored.frame(0)).adjustments)
        assertEquals(coloredPhoto(), photo(restored.frame(1)).adjustments)
        assertEquals(CanvasPhotoAdjustments(), photo(restored.frame(2)).adjustments)
        assertEquals(coloredPhoto(), photo(restored.frame(3)).adjustments)
        (0 until restored.frameCount).forEach { frame ->
            assertEquals("source-jpeg", photo(restored.frame(frame)).assetId)
        }
    }

    private fun operation(
        id: String,
        command: CanvasCommand,
    ) = CanvasOperation(id, 0, command)

    private fun coloredPhoto() = CanvasPhotoAdjustments(0.2, 1.25, 0.6, -0.3, CanvasPhotoFilter.SEPIA)

    private fun photo(document: CanvasDocument) = document.elements.single().content as CanvasContent.Photo

    private fun photoDocument(adjustments: CanvasPhotoAdjustments) =
        CanvasDocument(
            "photo-canvas",
            revision = 2,
            elements =
                listOf(
                    CanvasElement(
                        "photo",
                        "alex",
                        CanvasBounds(0.0, 0.0, 80.0, 60.0),
                        CanvasContent.Photo("source-jpeg", CanvasCrop(0.1, 0.2, 0.8, 0.9), adjustments),
                        version = 2,
                    ),
                ),
        )

    private fun storedPhoto(adjustments: String? = null): String {
        val adjustmentField = adjustments?.let { ",\"photo_adjustments\":$it" }.orEmpty()
        return """
            {"schema_version":1,"document":{"id":"photo-canvas","revision":3,"generation":0,"elements":[
              {"id":"photo","author_id":"alex","bounds":{"x":0.0,"y":0.0,"width":80.0,"height":60.0},
               "content":{"kind":"photo","asset_id":"source-jpeg","crop":{"left":0.1,"top":0.2,"right":0.8,"bottom":0.9}$adjustmentField},
               "version":2}
            ]}}
            """.trimIndent()
    }
}
