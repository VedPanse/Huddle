package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.PI
import kotlin.math.abs

/** Claim a twist on the selected object even when fingers straddle a small selection. */
internal fun CanvasWorkspaceUiState.rotationTargets(
    first: CanvasPoint,
    midpoint: CanvasPoint,
): Set<String> {
    val selectMode = tool == CanvasTool.SELECT && !spacePressed
    if (!selectMode || !canEdit || !shared.isConnected) return emptySet()
    val hit = hitTest(elements, first, 8.0 / viewport.zoom)
    val targets =
        when {
            hit != null && hit.id !in selection -> elements.filter { it.id == hit.id || (hit.groupId != null && it.groupId == hit.groupId) }
            hit != null || unionBounds(selectedElements.map { it.bounds })?.contains(midpoint) == true -> selectedElements
            else -> emptyList()
        }
    return if (targets.any { shared.leases[it.id]?.let { owner -> owner != shared.userId } == true }) {
        emptySet()
    } else {
        targets.mapTo(mutableSetOf()) { it.id }
    }
}

/** Lock each two-finger gesture to rotation or camera movement once it crosses touch slop. */
internal class CanvasTouchPair(
    private val targets: Set<String>,
    private val touchSlop: Float,
) {
    private var mode = if (targets.isEmpty()) Mode.NAVIGATE else Mode.PENDING
    private var degrees = 0f
    private var zoom = 1f
    private var pan = Offset.Zero

    fun move(
        event: PointerEvent,
        density: Float,
        onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    ) {
        if (mode == Mode.FINISHED) return
        val fingers = event.changes.filter { it.pressed && it.previousPressed }
        if (fingers.size < 2) return
        degrees += event.calculateRotation()
        pan += event.calculatePan()
        zoom *= event.calculateZoom()
        val ready =
            mode != Mode.PENDING || chooseMode(fingers[0].previousPosition, fingers[1].previousPosition, onEvent)
        if (ready) {
            if (mode == Mode.ROTATE) {
                onEvent(CanvasWorkspaceUiEvent.RotationChanged(degrees.toDouble()))
            } else {
                val centroid = event.calculateCentroid(useCurrent = true)
                onEvent(
                    CanvasWorkspaceUiEvent.Navigate(
                        pan.x / density.toDouble(),
                        pan.y / density.toDouble(),
                        zoom.toDouble(),
                        CanvasPoint(centroid.x / density.toDouble(), centroid.y / density.toDouble()),
                    ),
                )
                pan = Offset.Zero
                zoom = 1f
            }
        }
    }

    private fun chooseMode(
        first: Offset,
        second: Offset,
        onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    ): Boolean {
        val radius = (first - second).getDistance() / 2
        val arc = abs(degrees) * PI / 180 * radius
        val travel = maxOf(pan.getDistance(), abs(zoom - 1f) * radius)
        if (arc < touchSlop && travel < touchSlop) return false
        mode = if (arc > travel) Mode.ROTATE else Mode.NAVIGATE
        onEvent(if (mode == Mode.ROTATE) CanvasWorkspaceUiEvent.BeginRotation(targets) else CanvasWorkspaceUiEvent.CancelGesture)
        return true
    }

    fun finish(
        cancelled: Boolean,
        onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    ) {
        if (mode == Mode.FINISHED) return
        onEvent(if (mode == Mode.ROTATE && !cancelled) CanvasWorkspaceUiEvent.PointerUp else CanvasWorkspaceUiEvent.CancelGesture)
        mode = Mode.FINISHED
    }

    private enum class Mode { PENDING, NAVIGATE, ROTATE, FINISHED }
}
