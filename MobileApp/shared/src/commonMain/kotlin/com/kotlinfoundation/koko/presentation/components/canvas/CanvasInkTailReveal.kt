package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import com.kotlinfoundation.koko.data.repository.NearbySessionTrace
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import kotlin.math.hypot
import kotlin.math.min
import kotlin.time.TimeSource

/** Scalar-only reveal state: the renderer retains no previous preview point list or predicted tip. */
internal class CanvasInkTailReveal {
    private var from = 0.0
    private var target = 0.0
    private var startedAt = 0L

    fun update(
        length: Double,
        nowMillis: Long,
        reducedMotion: Boolean = false,
    ) {
        val shown = visibleLength(nowMillis)
        target = length.coerceAtLeast(0.0)
        from = if (reducedMotion || target < shown) target else shown.coerceAtMost(target)
        startedAt = nowMillis
    }

    fun visibleLength(nowMillis: Long): Double {
        val fraction = ((nowMillis - startedAt).toDouble() / MAX_REVEAL_MILLIS).coerceIn(0.0, 1.0)
        return from + (target - from) * fraction
    }

    fun complete(nowMillis: Long): Boolean = from == target || nowMillis - startedAt >= MAX_REVEAL_MILLIS

    internal companion object {
        const val MAX_REVEAL_MILLIS = 50L
    }
}

/** Reveals received geometry only; canonical ink, export and the immediate local painter are unchanged. */
@Composable
internal fun CanvasRemoteInk(
    element: CanvasElement,
    camera: CanvasViewport,
    density: Float,
) {
    val ink = element.content as? CanvasContent.Ink ?: return
    val mark = remember(element.id) { NearbySessionTrace.firstPaint("remote_first_draw", element.id) }
    val reveal = remember(element.id) { CanvasInkTailReveal() }
    val frame = remember(element.id) { mutableLongStateOf(0) }
    val coroutineScope = rememberCoroutineScope()
    val factor = coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val reducedMotion = !factor.isFinite() || factor <= 0f
    val arrival = remember(element) { TimeSource.Monotonic.markNow() }
    val length =
        remember(element) {
            ink.points
                .zipWithNext { a, b ->
                    hypot((b.x - a.x) * element.bounds.width, (b.y - a.y) * element.bounds.height)
                }.sum()
        }
    LaunchedEffect(element, reducedMotion) {
        // Mutate renderer state only after composition commits. Frame-clock time also makes this
        // finite animation deterministic under Compose's controlled test clock.
        val firstFrame = withFrameNanos { it / NANOS_PER_MILLISECOND }
        val alreadyWaiting = arrival.elapsedNow().inWholeMilliseconds.coerceIn(0, CanvasInkTailReveal.MAX_REVEAL_MILLIS)
        val startedAt = firstFrame - alreadyWaiting
        reveal.update(length, startedAt, reducedMotion)
        frame.longValue = firstFrame
        while (!reveal.complete(frame.longValue)) {
            withFrameNanos { frame.longValue = it / NANOS_PER_MILLISECOND }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        mark()
        NearbySessionTrace.ink("remote_draw", element.id, ink.points.size)
        val visible = if (reducedMotion) length else reveal.visibleLength(frame.longValue)
        paintRemoteInk(element, ink, camera, density, visible)
    }
}

private fun DrawScope.paintRemoteInk(
    element: CanvasElement,
    ink: CanvasContent.Ink,
    camera: CanvasViewport,
    density: Float,
    visibleLength: Double,
) {
    var remaining = visibleLength
    val color = Color(ink.colorArgb)
    val width = (ink.width * camera.zoom * density).toFloat()

    fun screen(point: CanvasPoint): Offset {
        val world = element.bounds.world(point)
        val position = camera.screenAt(world)
        return Offset((position.x * density).toFloat(), (position.y * density).toFloat())
    }
    val pivot = camera.screenAt(element.bounds.center)
    rotate(element.rotationDegrees.toFloat(), Offset((pivot.x * density).toFloat(), (pivot.y * density).toFloat())) {
        val path = Path()
        val first = screen(ink.points.first())
        path.moveTo(first.x, first.y)
        var segments = 0
        for (index in 1 until ink.points.size) {
            if (remaining <= 0) break
            val a = ink.points[index - 1]
            val b = ink.points[index]
            val length = hypot((b.x - a.x) * element.bounds.width, (b.y - a.y) * element.bounds.height)
            val fraction = if (length == 0.0) 1.0 else (remaining / length).coerceIn(0.0, 1.0)
            val start = screen(a)
            val end = screen(b)
            if (ink.points.size > com.kotlinfoundation.koko.data.source.nearby.CanvasInkPreviewCodec.MAX_POINTS) {
                val tip = start + (end - start) * fraction.toFloat()
                path.lineTo(tip.x, tip.y)
            } else {
                val previous = screen(ink.points.getOrElse(index - 2) { a })
                val next = screen(ink.points.getOrElse(index + 1) { b })
                path.appendRevealedCurve(previous, start, end, next, fraction.toFloat())
            }
            segments++
            remaining -= length
        }
        val dabs = if (segments == 0) listOf(first) else emptyList()
        paintCanvasNib(CanvasInkShape(path, dabs), ink.nib, color, width)
    }
}

private fun Path.appendRevealedCurve(
    previous: Offset,
    start: Offset,
    end: Offset,
    next: Offset,
    fraction: Float,
) {
    val c1 = start + previewTangent(previous, start, end)
    val c2 = end - previewTangent(start, end, next)
    // Split the cubic at the revealed fraction so its visible prefix stays on the same curve.
    val t = fraction
    val ab = start + (c1 - start) * t
    val bc = c1 + (c2 - c1) * t
    val cd = c2 + (end - c2) * t
    val first = ab + (bc - ab) * t
    val last = bc + (cd - bc) * t
    val tip = first + (last - first) * t
    cubicTo(ab.x, ab.y, first.x, first.y, tip.x, tip.y)
}

/** Short, length-limited handles interpolate gentle turns and leave sharp corners at the sampled vertex. */
internal fun previewTangent(
    previous: Offset,
    point: Offset,
    next: Offset,
): Offset {
    val incoming = point - previous
    val outgoing = next - point
    val before = incoming.getDistance()
    val after = outgoing.getDistance()
    if (before == 0f || after == 0f) return Offset.Zero
    val a = incoming / before
    val b = outgoing / after
    val cosine = a.x * b.x + a.y * b.y
    return (a + b) * (min(before, after) * cosine.coerceIn(0f, 1f) / CUBIC_TANGENT_DIVISOR)
}

private const val NANOS_PER_MILLISECOND = 1_000_000L

private const val CUBIC_TANGENT_DIVISOR = 6f
