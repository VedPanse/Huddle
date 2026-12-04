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
    val left = center.x - TEMPLATE_HALF_WIDTH
    val top = center.y - TEMPLATE_HALF_HEIGHT
    val specifications =
        mutableListOf<Pair<CanvasBounds, CanvasContent>>(
            Pair(
                CanvasBounds(x = left, y = top, width = TEMPLATE_WIDTH, height = TEMPLATE_HEIGHT),
                CanvasContent.Frame(event.title.take(MAX_FRAME_TITLE_LENGTH)),
            ),
        )
    when (event.template) {
        CanvasTemplate.DRAWING -> {
            specifications +=
                Pair(
                    CanvasBounds(
                        x = left + DRAWING_CAPTION_LEFT,
                        y = top + DRAWING_CAPTION_TOP,
                        width = DRAWING_CAPTION_WIDTH,
                        height = DRAWING_CAPTION_HEIGHT,
                    ),
                    CanvasContent.Text(event.caption, DRAWING_CAPTION_ARGB, DRAWING_CAPTION_FONT_SIZE),
                )
        }

        CanvasTemplate.IDEAS -> {
            repeat(IDEAS_NOTE_COUNT) { index ->
                specifications +=
                    Pair(
                        CanvasBounds(
                            x = left + IDEAS_NOTE_LEFT + index * IDEAS_NOTE_STRIDE,
                            y = top + IDEAS_NOTE_TOP,
                            width = IDEAS_NOTE_SIDE,
                            height = IDEAS_NOTE_SIDE,
                        ),
                        CanvasContent.Note(event.caption, listOf(DEFAULT_NOTE_ARGB, IDEAS_MINT_ARGB, IDEAS_BLUE_ARGB)[index]),
                    )
            }
        }

        CanvasTemplate.PHOTO_ANNOTATION -> {
            specifications +=
                Pair(
                    CanvasBounds(
                        x = left + PHOTO_NOTE_LEFT,
                        y = top + PHOTO_NOTE_TOP,
                        width = PHOTO_NOTE_WIDTH,
                        height = PHOTO_NOTE_HEIGHT,
                    ),
                    CanvasContent.Note(event.caption),
                )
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
            CanvasContent.Note(text, (existing?.content as? CanvasContent.Note)?.colorArgb ?: DEFAULT_NOTE_ARGB)
        }

        CanvasAddKind.FRAME -> {
            CanvasContent.Frame(text.take(MAX_FRAME_TITLE_LENGTH))
        }

        CanvasAddKind.VOTE -> {
            canvasVoteContent(text)
        }

        CanvasAddKind.STICKER -> {
            CanvasContent.Widget(CanvasWidget.Sticker(text.take(MAX_STICKER_LENGTH)))
        }

        else -> {
            CanvasContent.Text(
                text,
                (existing?.content as? CanvasContent.Text)?.colorArgb ?: colorArgb,
                (existing?.content as? CanvasContent.Text)?.fontSize ?: DEFAULT_TEXT_FONT_SIZE,
            )
        }
    }
}

private fun canvasVoteContent(text: String): CanvasContent.Widget? {
    val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
    if (lines.size < MIN_VOTE_LINES) return null
    return CanvasContent.Widget(
        CanvasWidget.Vote(
            lines.first().take(MAX_VOTE_QUESTION_LENGTH),
            lines.drop(1).take(MAX_VOTE_OPTIONS).map {
                it.take(MAX_VOTE_OPTION_LENGTH)
            },
        ),
    )
}

private const val DRAWING_CAPTION_LEFT = 32
private const val MIN_VOTE_LINES = 3
private const val MAX_VOTE_QUESTION_LENGTH = 240
private const val MAX_VOTE_OPTIONS = 8
private const val MAX_VOTE_OPTION_LENGTH = 120
private const val TEMPLATE_HALF_WIDTH = 500
private const val TEMPLATE_HALF_HEIGHT = 320
private const val TEMPLATE_WIDTH = 1000.0
private const val TEMPLATE_HEIGHT = 640.0
private const val MAX_FRAME_TITLE_LENGTH = 160
private const val MAX_STICKER_LENGTH = 32
private const val DRAWING_CAPTION_TOP = 28
private const val DRAWING_CAPTION_WIDTH = 700.0
private const val DRAWING_CAPTION_HEIGHT = 60.0
private const val DRAWING_CAPTION_ARGB = 0xFF82958B
private const val DRAWING_CAPTION_FONT_SIZE = 18.0
private const val IDEAS_NOTE_COUNT = 3
private const val IDEAS_NOTE_LEFT = 40
private const val IDEAS_NOTE_STRIDE = 312
private const val IDEAS_NOTE_TOP = 140
private const val IDEAS_NOTE_SIDE = 280.0
internal const val STICKY_NOTE_WIDTH = 240.0
internal const val STICKY_NOTE_HEIGHT = 220.0
internal const val DEFAULT_NOTE_ARGB = 0xFFF7D28C
private const val IDEAS_MINT_ARGB = 0xFFA9F4C5
private const val IDEAS_BLUE_ARGB = 0xFF93ACFF
private const val PHOTO_NOTE_LEFT = 730
private const val PHOTO_NOTE_TOP = 120
private const val PHOTO_NOTE_WIDTH = 230.0
private const val PHOTO_NOTE_HEIGHT = 320.0
internal const val DEFAULT_TEXT_FONT_SIZE = 28.0
internal const val TEXT_BOX_WIDTH = 360.0
internal const val TEXT_BOX_HEIGHT = 120.0
