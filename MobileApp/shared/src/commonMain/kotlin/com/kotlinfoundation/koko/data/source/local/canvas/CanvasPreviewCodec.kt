package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument

/** History queries carry a small drawing preview, never the canonical document, replay, or images. */
object CanvasPreviewCodec {
    private const val MAX_BYTES = 48 * 1024
    private const val MAX_ELEMENTS = 12
    private const val MAX_POINTS = 48

    fun encode(document: CanvasDocument): String {
        val elements =
            document.elements.take(MAX_ELEMENTS).map { element ->
                element.copy(
                    content =
                        when (val content = element.content) {
                            is CanvasContent.Ink -> {
                                content.copy(
                                    points =
                                        if (content.points.size <=
                                            MAX_POINTS
                                        ) {
                                            content.points
                                        } else {
                                            List(MAX_POINTS) { index ->
                                                content.points[
                                                    (
                                                        index *
                                                            (content.points.lastIndex.toDouble() / (MAX_POINTS - 1))
                                                    ).toInt(),
                                                ]
                                            }
                                        },
                                )
                            }

                            is CanvasContent.Text -> {
                                content.copy(text = content.text.take(160))
                            }

                            is CanvasContent.Note -> {
                                content.copy(text = content.text.take(160))
                            }

                            else -> {
                                content
                            }
                        },
                )
            }
        var preview = document.copy(elements = elements)
        while (true) {
            val encoded = CanvasDocumentCodec.encode(preview)
            if (encoded.encodeToByteArray().size <= MAX_BYTES) return encoded
            preview = preview.copy(elements = preview.elements.dropLast(1))
        }
    }

    fun decode(value: String): CanvasDocument {
        require(value.encodeToByteArray().size in 1..MAX_BYTES) { "Invalid canvas preview size." }
        return CanvasDocumentCodec.decode(value).also { require(it.elements.size <= MAX_ELEMENTS) }
    }
}
