package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.util.canvas.encodeCanvasPng
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Called with the live screen's font resolver. Private cameras and cursors never enter an export. */
@Suppress("RedundantSuspendModifier") // Public suspend renderer contract is shared with asynchronous asset/export effects.
suspend fun renderCanvasPng(
    document: CanvasDocument,
    assets: Map<String, ByteArray>,
    bounds: CanvasBounds,
    maxDimension: Int = MAX_EXPORT_DIMENSION,
    textMeasurer: TextMeasurer,
): ByteArray {
    require(maxDimension in 1..MAX_EXPORT_DIMENSION)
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
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(width = width.toFloat(), height = height.toFloat())) {
        drawRect(CanvasWorkspaceBackground)
        clipRect {
            scale(factor.toFloat(), pivot = Offset.Zero) {
                translate(-bounds.x.toFloat(), -bounds.y.toFloat()) {
                    document.elements.sortedBy { it.zIndex }.forEach { element ->
                        translate(element.bounds.x.toFloat(), element.bounds.y.toFloat()) {
                            rotate(
                                element.rotationDegrees.toFloat(),
                                Offset(
                                    x = element.bounds.width.toFloat() / 2,
                                    y = element.bounds.height.toFloat() / 2,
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
        drawCircle(color, width / 2, Offset(x = first.x.toFloat() * extent.width, y = first.y.toFloat() * extent.height))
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
            val end = Offset(x = extent.width, y = extent.height)
            drawLine(stroke, Offset.Zero, end, width.coerceAtLeast(MIN_SHAPE_STROKE_WIDTH), StrokeCap.Round)
            if (shape.kind == CanvasShapeKind.ARROW) {
                val angle = atan2(extent.height, extent.width)
                val length = ARROW_HEAD_LENGTH * scale
                drawLine(
                    stroke,
                    end,
                    end -
                        Offset(
                            x = cos(angle - PI.toFloat() / ARROW_HEAD_ANGLE_DIVISOR) * length,
                            y =
                                sin(angle - PI.toFloat() / ARROW_HEAD_ANGLE_DIVISOR) * length,
                        ),
                    width.coerceAtLeast(MIN_SHAPE_STROKE_WIDTH),
                    StrokeCap.Round,
                )
                drawLine(
                    stroke,
                    end,
                    end -
                        Offset(
                            x = cos(angle + PI.toFloat() / ARROW_HEAD_ANGLE_DIVISOR) * length,
                            y =
                                sin(angle + PI.toFloat() / ARROW_HEAD_ANGLE_DIVISOR) * length,
                        ),
                    width.coerceAtLeast(MIN_SHAPE_STROKE_WIDTH),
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
    CanvasExportObjectPainter(this, element, assets, textMeasurer).paint()
}

private const val MAX_EXPORT_DIMENSION = 4096
private const val MIN_SHAPE_STROKE_WIDTH = 0.1f
private const val ARROW_HEAD_LENGTH = 18
private const val ARROW_HEAD_ANGLE_DIVISOR = 6
