package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.sampleInkOutline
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
        val preview = sample(element) ?: return null
        val encoded = CanvasDocumentCodec.encode(CanvasDocument(id = documentId, elements = listOf(preview)))
        return encoded.takeIf { it.encodeToByteArray().size <= MAX_BYTES }
    }

    /** Share one display geometry budget between live input and the subsequent submitted-stroke outline. */
    fun sample(element: CanvasElement): CanvasElement? {
        val ink = element.content as? CanvasContent.Ink ?: return null
        return if (ink.breaks.isNotEmpty()) {
            null
        } else {
            val sample = sampleInkOutline(ink.points, MAX_POINTS, element.bounds.width, element.bounds.height)
            val points = sample.map { point -> CanvasPoint(round(point.x * 1_000) / 1_000, round(point.y * 1_000) / 1_000) }
            element.copy(content = ink.copy(points = points))
        }
    }
}
