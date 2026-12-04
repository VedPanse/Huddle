package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasInkDraft

/** Full precision is normalized once for acceptance; disposable projections have a constant point budget. */
internal fun CanvasInkDraft.element(preview: Boolean = false): CanvasElement {
    val normalized =
        if (preview) {
            val count = minOf(points.size, MAX_DRAFT_PREVIEW_POINTS)
            List(count) { index ->
                val sourceIndex = if (count == 1) 0 else index * points.lastIndex / (count - 1)
                bounds.local(points[sourceIndex])
            }
        } else {
            points.map(bounds::local)
        }
    return CanvasElement(id, authorId, bounds, CanvasContent.Ink(normalized, colorArgb, width, nib), zIndex = zIndex)
}

private const val MAX_DRAFT_PREVIEW_POINTS = 16
