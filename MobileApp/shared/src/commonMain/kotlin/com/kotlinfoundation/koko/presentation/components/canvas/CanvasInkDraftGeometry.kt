package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.sampleInkOutline
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasInkDraft

/** Full precision is normalized once for acceptance; disposable projections have a constant point budget. */
internal fun CanvasInkDraft.element(preview: Boolean = false): CanvasElement {
    val normalized =
        if (preview) {
            sampleInkOutline(points, MAX_DRAFT_PREVIEW_POINTS).map(bounds::local)
        } else {
            points.map(bounds::local)
        }
    return CanvasElement(id, authorId, bounds, CanvasContent.Ink(normalized, colorArgb, width, nib), zIndex = zIndex)
}

private const val MAX_DRAFT_PREVIEW_POINTS = 16
