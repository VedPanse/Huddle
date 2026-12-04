package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkNib
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint

/** Local world-space ink; immutable append snapshots avoid renormalizing an unfinished stroke. */
class CanvasInkDraft internal constructor(
    val id: String,
    val authorId: String,
    val bounds: CanvasBounds,
    val colorArgb: Long,
    val width: Double,
    val zIndex: Int,
    internal val samples: CanvasInkSamples,
    val nib: CanvasInkNib = CanvasInkNib.PEN,
) {
    val points: List<CanvasPoint> get() = samples
}

/** Persistent indexed prefixes: append/index cost logarithmic work without copying earlier samples. */
internal class CanvasInkSamples private constructor(
    private val latest: InkSampleNode,
    override val size: Int,
    val minimumX: Double,
    val minimumY: Double,
    val maximumX: Double,
    val maximumY: Double,
) : AbstractList<CanvasPoint>() {
    fun append(point: CanvasPoint): CanvasInkSamples {
        val source = if (size < CanvasLimits.MAX_POINTS_PER_INK) this else thinned()
        return source.appendRetained(point)
    }

    private fun appendRetained(point: CanvasPoint) =
        CanvasInkSamples(
            InkSampleNode(point, latest),
            size + 1,
            minOf(minimumX, point.x),
            minOf(minimumY, point.y),
            maxOf(maximumX, point.x),
            maxOf(maximumY, point.y),
        )

    private fun thinned(): CanvasInkSamples {
        val retained = iterator().asSequence().filterIndexed { index, _ -> index % 2 == 0 }.iterator()
        var next = start(retained.next())
        while (retained.hasNext()) next = next.appendRetained(retained.next())
        return next
    }

    override fun get(index: Int): CanvasPoint {
        require(index in indices) { "Ink sample index is outside this immutable stroke." }
        var node = latest
        var distance = lastIndex - index
        var power = 0
        while (distance != 0) {
            if ((distance and 1) != 0) node = node.ancestors[power]
            distance = distance ushr 1
            power++
        }
        return node.point
    }

    override fun iterator(): Iterator<CanvasPoint> = after(null).points.iterator()

    /** An incremental painter consumes each appended vertex once; thinning starts a fresh bounded path. */
    fun after(previous: CanvasInkSamples?): CanvasInkAppend {
        if (this === previous) return CanvasInkAppend(false, emptyList())
        val suffix = ArrayList<CanvasPoint>()
        var node: InkSampleNode? = latest
        val stop = previous?.latest
        while (node != null && node !== stop) {
            suffix += node.point
            node = node.previous
        }
        suffix.reverse()
        return CanvasInkAppend(previous == null || node == null, suffix)
    }

    private class InkSampleNode(
        val point: CanvasPoint,
        val previous: InkSampleNode?,
    ) {
        val ancestors: List<InkSampleNode> =
            buildList {
                var ancestor = previous
                var power = 0
                while (ancestor != null) {
                    val current = ancestor
                    add(current)
                    ancestor = current.ancestors.getOrNull(power)
                    power++
                }
            }
    }

    companion object {
        fun start(point: CanvasPoint): CanvasInkSamples =
            CanvasInkSamples(InkSampleNode(point, null), 1, point.x, point.y, point.x, point.y)
    }
}

internal data class CanvasInkAppend(
    val reset: Boolean,
    val points: List<CanvasPoint>,
)
