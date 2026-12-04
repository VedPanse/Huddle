package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.data.repository.NearbySessionTrace
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasInkDraft
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasInkSamples
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport

/** Accepted ink geometry is cached independently of cursors, local gestures and panel state. */
@Composable
internal fun CanvasCachedInk(
    elementId: String,
    ink: CanvasContent.Ink,
    scale: Float,
    modifier: Modifier,
) {
    val mark = remember(elementId) { NearbySessionTrace.firstPaint("object_first_draw", elementId) }
    val drawing =
        remember(ink, scale, mark) {
            Modifier.drawWithCache {
                val color = Color(ink.colorArgb)
                val width = ink.width.toFloat() * scale
                val shape = ink.shapeAt(size)
                onDrawBehind {
                    paintCanvasNib(shape, ink.nib, color, width)
                    mark()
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
    val mark = remember(draft.id) { NearbySessionTrace.firstPaint("local_first_draw", draft.id) }
    val cache = remember(draft.id) { CanvasInkPathCache() }
    val prepared = remember(draft) { cache.update(draft) }
    Canvas(Modifier.fillMaxSize()) {
        mark()
        NearbySessionTrace.ink("local_draw", draft.id, prepared.count)
        val position = camera.screenAt(prepared.origin)
        val drawScale = (camera.zoom * density).toFloat()
        withTransform({
            translate((position.x * density).toFloat(), (position.y * density).toFloat())
            scale(drawScale, drawScale, pivot = Offset.Zero)
        }) {
            val color = Color(draft.colorArgb)
            val dabs = if (prepared.count == 1) listOf(Offset.Zero) else emptyList()
            paintCanvasNib(CanvasInkShape(prepared.path, dabs), draft.nib, color, draft.width.toFloat())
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
