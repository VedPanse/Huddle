package com.kotlinfoundation.koko.presentation.components.huddle

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind

internal fun historyDocumentPreview(index: Int): CanvasDocument {
    if (index == 0) return CanvasDocument.fromLegacy(HuddlePreviewData.connected().room.board)
    val elements =
        when (index) {
            1 -> {
                listOf(
                    historyInk(
                        "mountain",
                        listOf(
                            CanvasPoint(0.0, 0.9),
                            CanvasPoint(0.3, 0.2),
                            CanvasPoint(0.46, 0.55),
                            CanvasPoint(0.65, 0.08),
                            CanvasPoint(1.0, 0.9),
                        ),
                    ),
                )
            }

            2 -> {
                historyNotesPreview()
            }

            3 -> {
                historyOrbitElements
            }

            4 -> {
                listOf(
                    historyInk(
                        "wave",
                        listOf(
                            CanvasPoint(0.0, 0.6),
                            CanvasPoint(0.18, 0.15),
                            CanvasPoint(0.38, 0.85),
                            CanvasPoint(0.6, 0.2),
                            CanvasPoint(0.8, 0.7),
                            CanvasPoint(1.0, 0.4),
                        ),
                    ),
                )
            }

            else -> {
                emptyList()
            }
        }
    return CanvasDocument(elements = elements)
}

private fun historyInk(
    id: String,
    points: List<CanvasPoint>,
) = historyElement(
    id,
    CanvasBounds(0.0, 0.0, HISTORY_INK_WIDTH, HISTORY_INK_HEIGHT),
    CanvasContent.Ink(points, HISTORY_INK_ARGB, HISTORY_INK_STROKE_WIDTH),
)

private fun historyElement(
    id: String,
    bounds: CanvasBounds,
    content: CanvasContent,
) = CanvasElement(id = id, authorId = "alex", bounds = bounds, content = content, version = 1)

private val historyOrbitElements =
    listOf(
        historyElement(
            "planet",
            CanvasBounds(135.0, 75.0, 130.0, 130.0),
            CanvasContent.Shape(
                CanvasShapeKind.ELLIPSE,
                fillArgb = 0xAA62EEC3,
                strokeArgb = 0xFFB6FFE6,
                strokeWidth = 5.0,
            ),
        ),
        historyElement(
            "orbit",
            CanvasBounds(10.0, 100.0, 380.0, 80.0),
            CanvasContent.Shape(CanvasShapeKind.ELLIPSE, strokeArgb = 0xFFF8D86A, strokeWidth = 5.0),
        ).copy(rotationDegrees = -23.0),
    )

private fun historyNotesPreview(): List<CanvasElement> =
    listOf(
        historyElement(
            "note-one",
            CanvasBounds(0.0, HISTORY_FIRST_NOTE_Y, HISTORY_NOTE_WIDTH, HISTORY_NOTE_HEIGHT),
            CanvasContent.Note("Make room\nfor a little\nwonder."),
        ),
        historyElement(
            "note-two",
            CanvasBounds(HISTORY_SECOND_NOTE_X, 0.0, HISTORY_NOTE_WIDTH, HISTORY_NOTE_HEIGHT),
            CanvasContent.Note("Start small.\nKeep going.", HISTORY_SECOND_NOTE_ARGB),
        ),
    )

private const val HISTORY_INK_WIDTH = 420.0
private const val HISTORY_INK_HEIGHT = 230.0
private const val HISTORY_INK_ARGB = 0xFFA9F4C5
private const val HISTORY_INK_STROKE_WIDTH = 6.0

private const val HISTORY_FIRST_NOTE_Y = 35.0
private const val HISTORY_NOTE_WIDTH = 170.0
private const val HISTORY_NOTE_HEIGHT = 160.0
private const val HISTORY_SECOND_NOTE_X = 205.0
private const val HISTORY_SECOND_NOTE_ARGB = 0xFFF39BDB
