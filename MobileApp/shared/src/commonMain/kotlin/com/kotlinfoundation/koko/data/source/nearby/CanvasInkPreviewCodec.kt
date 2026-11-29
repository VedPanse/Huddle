package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlin.math.round

/** Bounded, disposable ink geometry; canonical operations and saved documents keep full precision. */
internal object CanvasInkPreviewCodec {
    const val MAX_POINTS = 16
    const val MAX_BYTES = 2_048

    /** Retains the existing preview wire format and skips previews whose metadata exceeds its budget. */
    fun encode(
        element: CanvasElement,
        documentId: String,
    ): String? {
        val ink = element.content as? CanvasContent.Ink
        return if (ink == null || ink.points.isEmpty()) null else encodeInk(element, documentId, ink)
    }

    private fun encodeInk(
        element: CanvasElement,
        documentId: String,
        ink: CanvasContent.Ink,
    ): String? {
        val count = minOf(ink.points.size, MAX_POINTS)
        val points =
            List(count) { index ->
                val sourceIndex = if (count == 1) 0 else index * ink.points.lastIndex / (count - 1)
                val point = ink.points[sourceIndex]
                CanvasPoint(round(point.x * 1_000) / 1_000, round(point.y * 1_000) / 1_000)
            }
        val preview = element.copy(content = ink.copy(points = points))
        val encoded = CanvasDocumentCodec.encode(CanvasDocument(id = documentId, elements = listOf(preview)))
        return encoded.takeIf { it.encodeToByteArray().size <= MAX_BYTES }
    }
}
