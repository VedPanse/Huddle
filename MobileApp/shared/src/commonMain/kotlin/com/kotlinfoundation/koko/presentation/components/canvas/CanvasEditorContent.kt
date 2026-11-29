package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTemplate
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTextEditor
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent

/** Pure template geometry; identity allocation and photo-import effects stay in the controller. */
internal fun canvasTemplateContent(
    event: CanvasWorkspaceUiEvent.AddTemplate,
    center: CanvasPoint,
): List<Pair<CanvasBounds, CanvasContent>> {
    val left = center.x - 500
    val top = center.y - 320
    val specifications =
        mutableListOf<Pair<CanvasBounds, CanvasContent>>(
            CanvasBounds(left, top, 1000.0, 640.0) to CanvasContent.Frame(event.title.take(160)),
        )
    when (event.template) {
        CanvasTemplate.DRAWING -> {
            specifications +=
                CanvasBounds(left + 32, top + 28, 700.0, 60.0) to CanvasContent.Text(event.caption, 0xFF82958B, 18.0)
        }

        CanvasTemplate.IDEAS -> {
            repeat(3) { index ->
                specifications += CanvasBounds(left + 40 + index * 312, top + 140, 280.0, 280.0) to
                    CanvasContent.Note(event.caption, listOf(0xFFF7D28C, 0xFFA9F4C5, 0xFF93ACFF)[index])
            }
        }

        CanvasTemplate.PHOTO_ANNOTATION -> {
            specifications +=
                CanvasBounds(left + 730, top + 120, 230.0, 320.0) to CanvasContent.Note(event.caption)
        }
    }
    return specifications
}

/** Returns no content for an empty editor or a vote without a question and two choices. */
internal fun canvasTextContent(
    editor: CanvasTextEditor,
    existing: CanvasElement?,
    colorArgb: Long,
): CanvasContent? {
    val text = editor.text.trim()
    if (text.isEmpty()) return null
    return when (editor.kind) {
        CanvasAddKind.NOTE -> {
            CanvasContent.Note(text, (existing?.content as? CanvasContent.Note)?.colorArgb ?: 0xFFF7D28C)
        }

        CanvasAddKind.FRAME -> {
            CanvasContent.Frame(text.take(160))
        }

        CanvasAddKind.VOTE -> {
            val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
            if (lines.size < 3) return null
            CanvasContent.Widget(CanvasWidget.Vote(lines.first().take(240), lines.drop(1).take(8).map { it.take(120) }))
        }

        CanvasAddKind.STICKER -> {
            CanvasContent.Widget(CanvasWidget.Sticker(text.take(32)))
        }

        else -> {
            CanvasContent.Text(
                text,
                (existing?.content as? CanvasContent.Text)?.colorArgb ?: colorArgb,
                (existing?.content as? CanvasContent.Text)?.fontSize ?: 28.0,
            )
        }
    }
}
