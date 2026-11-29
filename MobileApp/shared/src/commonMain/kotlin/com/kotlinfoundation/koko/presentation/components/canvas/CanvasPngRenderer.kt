@file:OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)

package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.util.canvas.encodeCanvasPng
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Called with the live screen's font resolver. Private cameras and cursors never enter an export. */
suspend fun renderCanvasPng(
    document: CanvasDocument,
    assets: Map<String, ByteArray>,
    bounds: CanvasBounds,
    maxDimension: Int = 4096,
    textMeasurer: TextMeasurer,
): ByteArray {
    require(maxDimension in 1..4096)
    val factor = (maxDimension / max(bounds.width, bounds.height)).coerceAtMost(2.0)
    val width = (bounds.width * factor).roundToInt().coerceIn(1, maxDimension)
    val height = (bounds.height * factor).roundToInt().coerceIn(1, maxDimension)
    val bitmap = ImageBitmap(width, height)
    val images =
        document.elements
            .mapNotNull { (it.content as? CanvasContent.Photo)?.assetId }
            .distinct()
            .mapNotNull { id -> assets[id]?.let { bytes -> runCatching { id to bytes.decodeToImageBitmap() }.getOrNull() } }
            .toMap()
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) {
        drawRect(CanvasWorkspaceBackground)
        clipRect {
            scale(factor.toFloat(), pivot = Offset.Zero) {
                translate(-bounds.x.toFloat(), -bounds.y.toFloat()) {
                    document.elements.sortedBy { it.zIndex }.forEach { element ->
                        translate(element.bounds.x.toFloat(), element.bounds.y.toFloat()) {
                            rotate(
                                element.rotationDegrees.toFloat(),
                                Offset(
                                    element.bounds.width.toFloat() / 2,
                                    element.bounds.height.toFloat() / 2,
                                ),
                            ) {
                                drawExportObject(element, images, textMeasurer)
                            }
                        }
                    }
                }
            }
        }
    }
    return encodeCanvasPng(bitmap)
}

/** Shared primitive painter; ink points retain their normalized object coordinates at every scale. */
internal fun DrawScope.drawCanvasInk(
    ink: CanvasContent.Ink,
    extent: Size,
    scale: Float,
) {
    val color = Color(ink.colorArgb)
    val first = ink.points.first()
    val width = ink.width.toFloat() * scale
    if (ink.points.size == 1) {
        drawCircle(color, width / 2, Offset(first.x.toFloat() * extent.width, first.y.toFloat() * extent.height))
    } else {
        val path =
            Path().apply {
                moveTo(first.x.toFloat() * extent.width, first.y.toFloat() * extent.height)
                ink.points.drop(1).forEach { lineTo(it.x.toFloat() * extent.width, it.y.toFloat() * extent.height) }
            }
        drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

internal fun DrawScope.drawCanvasShape(
    shape: CanvasContent.Shape,
    extent: Size,
    scale: Float,
) {
    val fill = Color(shape.fillArgb)
    val stroke = Color(shape.strokeArgb)
    val width = shape.strokeWidth.toFloat() * scale
    when (shape.kind) {
        CanvasShapeKind.RECTANGLE -> {
            drawRect(fill, size = extent)
            if (width > 0) drawRect(stroke, size = extent, style = Stroke(width))
        }

        CanvasShapeKind.ELLIPSE -> {
            drawOval(fill, size = extent)
            if (width > 0) drawOval(stroke, size = extent, style = Stroke(width))
        }

        CanvasShapeKind.LINE, CanvasShapeKind.ARROW -> {
            val end = Offset(extent.width, extent.height)
            drawLine(stroke, Offset.Zero, end, width.coerceAtLeast(0.1f), StrokeCap.Round)
            if (shape.kind == CanvasShapeKind.ARROW) {
                val angle = atan2(extent.height, extent.width)
                val length = 18 * scale
                drawLine(
                    stroke,
                    end,
                    end - Offset(cos(angle - PI.toFloat() / 6) * length, sin(angle - PI.toFloat() / 6) * length),
                    width.coerceAtLeast(0.1f),
                    StrokeCap.Round,
                )
                drawLine(
                    stroke,
                    end,
                    end - Offset(cos(angle + PI.toFloat() / 6) * length, sin(angle + PI.toFloat() / 6) * length),
                    width.coerceAtLeast(0.1f),
                    StrokeCap.Round,
                )
            }
        }
    }
}

internal fun DrawScope.drawExportObject(
    element: CanvasElement,
    assets: Map<String, ImageBitmap>,
    textMeasurer: TextMeasurer,
) {
    val width = element.bounds.width.toFloat()
    val height = element.bounds.height.toFloat()
    val extent = Size(width, height)

    fun text(
        value: String,
        color: Color = Color(0xFFF2F1EB),
        fontSize: Float = 18f,
        padding: Float = 14f,
    ) {
        if (value.isEmpty()) return
        val layout =
            textMeasurer.measure(
                value,
                TextStyle(color = color, fontFamily = FontFamily.Monospace, fontSize = fontSize.sp, lineHeight = (fontSize * 1.35f).sp),
                constraints =
                    androidx.compose.ui.unit
                        .Constraints(
                            maxWidth = (width - padding * 2).toInt().coerceAtLeast(1),
                            maxHeight = (height - padding * 2).toInt().coerceAtLeast(1),
                        ),
                density = Density(1f),
            )
        drawText(layout, topLeft = Offset(padding, padding))
    }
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
                        .CornerRadius(4f),
            )
            text(content.text, Color(0xFF17221B))
        }

        is CanvasContent.Frame -> {
            drawRoundRect(
                Color(0xFF71828C),
                size = extent,
                cornerRadius =
                    androidx.compose.ui.geometry
                        .CornerRadius(12f),
                style = Stroke(1f),
            )
            text(content.title, Color(0xFF9DA9AD), 13f)
        }

        is CanvasContent.Photo -> {
            val bitmap = assets[content.assetId]
            if (bitmap != null) {
                val crop = content.crop
                drawImage(
                    bitmap,
                    IntOffset((crop.left * bitmap.width).toInt(), (crop.top * bitmap.height).toInt()),
                    IntSize(
                        (
                            (
                                crop.right -
                                    crop.left
                            ) *
                                bitmap.width
                        ).roundToInt().coerceAtLeast(1),
                        ((crop.bottom - crop.top) * bitmap.height).roundToInt().coerceAtLeast(1),
                    ),
                    dstSize = IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)),
                )
            } else {
                drawRect(Color(0xFF16221C), size = extent)
            }
        }

        is CanvasContent.FileCard -> {
            drawRoundRect(
                Color(0xFF111718),
                size = extent,
                cornerRadius =
                    androidx.compose.ui.geometry
                        .CornerRadius(18f),
            )
            text("${content.name}\n${(content.sizeBytes / 1024).coerceAtLeast(1)} KB")
        }

        is CanvasContent.Widget -> {
            drawRoundRect(
                Color(0xFF111718),
                size = extent,
                cornerRadius =
                    androidx.compose.ui.geometry
                        .CornerRadius(18f),
            )
            when (val widget = content.widget) {
                is CanvasWidget.Vote -> {
                    text(
                        widget.question + "\n\n" +
                            widget.options
                                .mapIndexed {
                                    index,
                                    option,
                                    ->
                                    "$option  ·  ${widget.votes.values.count { it == index }}"
                                }.joinToString("\n"),
                    )
                }

                is CanvasWidget.Timer -> {
                    text(
                        "${widget.durationSeconds / 60}:${(widget.durationSeconds % 60).toString().padStart(2, '0')}",
                        Color(0xFFA9F4C5),
                        34f,
                    )
                }

                is CanvasWidget.Dice -> {
                    text(widget.value.toString(), Color(0xFFA9F4C5), 48f)
                }

                is CanvasWidget.Sticker -> {
                    text(widget.emoji, fontSize = 40f)
                }
            }
        }

        is CanvasContent.Activity -> {
            drawRoundRect(
                Color(0xFF111718),
                size = extent,
                cornerRadius =
                    androidx.compose.ui.geometry
                        .CornerRadius(18f),
            )
            text(content.kind.replace('_', ' '))
        }
    }
}
