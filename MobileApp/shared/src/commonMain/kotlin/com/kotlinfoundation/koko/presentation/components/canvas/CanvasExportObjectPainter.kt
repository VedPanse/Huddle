package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import kotlin.math.roundToInt

/** Object-local export painting; font measurement and pixel geometry use the caller's draw scope. */
internal class CanvasExportObjectPainter(
    private val scope: DrawScope,
    private val element: CanvasElement,
    private val assets: Map<String, ImageBitmap>,
    private val textMeasurer: TextMeasurer,
) {
    private val width = element.bounds.width.toFloat()
    private val height = element.bounds.height.toFloat()
    private val extent = Size(width = width, height = height)

    fun paint() =
        with(scope) {
            when (val content = element.content) {
                is CanvasContent.Ink -> {
                    drawCanvasInk(content, extent, 1f)
                }

                is CanvasContent.Shape -> {
                    drawCanvasShape(content, extent, 1f)
                }

                is CanvasContent.Text -> {
                    clipRect(0f, 0f, width, height) { text(content.text, Color(content.colorArgb), content.fontSize.toFloat(), 0f) }
                }

                is CanvasContent.Note -> {
                    drawRoundRect(
                        Color(content.colorArgb),
                        size = extent,
                        cornerRadius =
                            androidx.compose.ui.geometry
                                .CornerRadius(NOTE_CORNER_RADIUS),
                    )
                    text(content.text, Color(NOTE_TEXT_ARGB))
                }

                is CanvasContent.Frame -> {
                    drawRoundRect(
                        Color(FRAME_BORDER_ARGB),
                        size = extent,
                        cornerRadius =
                            androidx.compose.ui.geometry
                                .CornerRadius(FRAME_CORNER_RADIUS),
                        style = Stroke(1f),
                    )
                    text(content.title, Color(FRAME_TEXT_ARGB), FRAME_TEXT_SIZE)
                }

                is CanvasContent.Photo -> {
                    paintPhoto(content)
                }

                is CanvasContent.FileCard -> {
                    paintFileCard(content)
                }

                is CanvasContent.Widget -> {
                    paintWidget(content)
                }

                is CanvasContent.Activity -> {
                    paintActivity(content)
                }
            }
        }

    private fun text(
        value: String,
        color: Color = Color(DEFAULT_TEXT_ARGB),
        fontSize: Float = DEFAULT_TEXT_SIZE,
        padding: Float = DEFAULT_TEXT_PADDING,
    ) {
        if (value.isEmpty()) return
        with(scope) {
            val lineHeight = fontSize * TEXT_LINE_HEIGHT_RATIO
            val layout =
                textMeasurer.measure(
                    value,
                    TextStyle(
                        color = color,
                        fontFamily = FontFamily.Monospace,
                        fontSize = fontSize.sp,
                        lineHeight = lineHeight.sp,
                    ),
                    constraints =
                        androidx.compose.ui.unit
                            .Constraints(
                                maxWidth = (width - padding * 2).toInt().coerceAtLeast(1),
                                maxHeight = (height - padding * 2).toInt().coerceAtLeast(1),
                            ),
                    density = Density(1f),
                )
            drawText(layout, topLeft = Offset(x = padding, y = padding))
        }
    }

    private fun paintPhoto(content: CanvasContent.Photo) =
        with(scope) {
            val bitmap = assets[content.assetId]
            if (bitmap != null) {
                val crop = content.crop
                val sourceWidth = (crop.right - crop.left) * bitmap.width
                drawImage(
                    bitmap,
                    IntOffset(x = (crop.left * bitmap.width).toInt(), y = (crop.top * bitmap.height).toInt()),
                    IntSize(
                        width = sourceWidth.roundToInt().coerceAtLeast(1),
                        height = ((crop.bottom - crop.top) * bitmap.height).roundToInt().coerceAtLeast(1),
                    ),
                    dstSize = IntSize(width = width.roundToInt().coerceAtLeast(1), height = height.roundToInt().coerceAtLeast(1)),
                    colorFilter = canvasPhotoColorFilter(content.adjustments),
                )
            } else {
                drawRect(Color(MISSING_PHOTO_ARGB), size = extent)
            }
        }

    private fun paintFileCard(content: CanvasContent.FileCard) =
        with(scope) {
            drawRoundRect(
                Color(CARD_BACKGROUND_ARGB),
                size = extent,
                cornerRadius =
                    androidx.compose.ui.geometry
                        .CornerRadius(CARD_CORNER_RADIUS),
            )
            text("${content.name}\n${(content.sizeBytes / BYTES_PER_KIBIBYTE).coerceAtLeast(1)} KB")
        }

    private fun paintWidget(content: CanvasContent.Widget) =
        with(scope) {
            drawRoundRect(
                Color(CARD_BACKGROUND_ARGB),
                size = extent,
                cornerRadius =
                    androidx.compose.ui.geometry
                        .CornerRadius(CARD_CORNER_RADIUS),
            )
            when (val widget = content.widget) {
                is CanvasWidget.Vote -> {
                    text(
                        widget.question + "\n\n" +
                            widget.options
                                .mapIndexed { index, option ->
                                    "$option  ·  ${widget.votes.values.count { it == index }}"
                                }.joinToString("\n"),
                    )
                }

                is CanvasWidget.Timer -> {
                    text(
                        "${widget.durationSeconds / SECONDS_PER_MINUTE}:${
                            (widget.durationSeconds % SECONDS_PER_MINUTE).toString().padStart(
                                2,
                                '0',
                            )
                        }",
                        Color(WIDGET_TEXT_ARGB),
                        TIMER_TEXT_SIZE,
                    )
                }

                is CanvasWidget.Dice -> {
                    text(widget.value.toString(), Color(WIDGET_TEXT_ARGB), DICE_TEXT_SIZE)
                }

                is CanvasWidget.Sticker -> {
                    text(widget.emoji, fontSize = STICKER_TEXT_SIZE)
                }

                is CanvasConnectFour -> {
                    drawConnectFourBoard(widget, extent)
                }
            }
        }

    private fun paintActivity(content: CanvasContent.Activity) =
        with(scope) {
            drawRoundRect(
                Color(CARD_BACKGROUND_ARGB),
                size = extent,
                cornerRadius =
                    androidx.compose.ui.geometry
                        .CornerRadius(CARD_CORNER_RADIUS),
            )
            text(content.kind.replace('_', ' '))
        }
}

private const val CARD_CORNER_RADIUS = 18f
private const val DEFAULT_TEXT_ARGB = 0xFFF2F1EB
private const val DEFAULT_TEXT_SIZE = 18f
private const val DEFAULT_TEXT_PADDING = 14f
private const val TEXT_LINE_HEIGHT_RATIO = 1.35f
private const val NOTE_CORNER_RADIUS = 4f
private const val NOTE_TEXT_ARGB = 0xFF17221B
private const val FRAME_BORDER_ARGB = 0xFF71828C
private const val FRAME_CORNER_RADIUS = 12f
private const val FRAME_TEXT_ARGB = 0xFF9DA9AD
private const val FRAME_TEXT_SIZE = 13f
private const val MISSING_PHOTO_ARGB = 0xFF16221C
private const val CARD_BACKGROUND_ARGB = 0xFF111718
private const val BYTES_PER_KIBIBYTE = 1024
private const val SECONDS_PER_MINUTE = 60
private const val WIDGET_TEXT_ARGB = 0xFFA9F4C5
private const val TIMER_TEXT_SIZE = 34f
private const val DICE_TEXT_SIZE = 48f
private const val STICKER_TEXT_SIZE = 40f
