package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasInkDraft
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasInkSamples
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport

/** Accepted ink geometry is cached independently of cursors, local gestures and panel state. */
@Composable
internal fun CanvasCachedInk(
    ink: CanvasContent.Ink,
    scale: Float,
    modifier: Modifier,
) {
    val drawing =
        remember(ink, scale) {
            Modifier.drawWithCache {
                val color = Color(ink.colorArgb)
                val width = ink.width.toFloat() * scale
                val first = ink.points.first()
                val path = if (ink.points.size > 1) normalizedInkPath(ink, size) else null
                onDrawBehind {
                    if (path == null) {
                        drawCircle(color, width / 2, Offset(first.x.toFloat() * size.width, first.y.toFloat() * size.height))
                    } else {
                        drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
        }
    Box(modifier.then(drawing))
}

/** Camera and brush changes redraw the same path; only newly appended local samples extend it. */
@Composable
internal fun CanvasActiveInk(
    draft: CanvasInkDraft,
    camera: CanvasViewport,
    density: Float,
) {
    val cache = remember(draft.id) { CanvasInkPathCache() }
    val prepared = remember(draft) { cache.update(draft) }
    Canvas(Modifier.fillMaxSize()) {
        val position = camera.screenAt(prepared.origin)
        val drawScale = (camera.zoom * density).toFloat()
        withTransform({
            translate((position.x * density).toFloat(), (position.y * density).toFloat())
            scale(drawScale, drawScale, pivot = Offset.Zero)
        }) {
            val color = Color(draft.colorArgb)
            if (prepared.count == 1) {
                drawCircle(color, draft.width.toFloat() / 2, Offset.Zero)
            } else {
                drawPath(prepared.path, color, style = Stroke(draft.width.toFloat(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/** Renderer-owned mutable path; immutable draft prefixes never share this graphics buffer. */
internal class CanvasInkPathCache {
    private var samples: CanvasInkSamples? = null
    private var path = Path()
    private var origin = CanvasPoint(0.0, 0.0)
    private var count = 0
    var processedVertices: Long = 0
        private set

    fun update(draft: CanvasInkDraft): PreparedCanvasInkPath {
        val appended = draft.samples.after(samples)
        if (appended.reset) {
            path = Path()
            origin = appended.points.first()
            count = 0
        }
        appended.points.forEach { point ->
            val x = (point.x - origin.x).toFloat()
            val y = (point.y - origin.y).toFloat()
            if (count == 0) path.moveTo(x, y) else path.lineTo(x, y)
            count++
            processedVertices++
        }
        samples = draft.samples
        return PreparedCanvasInkPath(path, origin, count)
    }
}

internal class PreparedCanvasInkPath(
    val path: Path,
    val origin: CanvasPoint,
    val count: Int,
)

private fun normalizedInkPath(
    ink: CanvasContent.Ink,
    extent: Size,
): Path =
    Path().apply {
        ink.points.forEachIndexed { index, point ->
            val x = point.x.toFloat() * extent.width
            val y = point.y.toFloat() * extent.height
            if (index == 0) moveTo(x, y) else lineTo(x, y)
        }
    }
