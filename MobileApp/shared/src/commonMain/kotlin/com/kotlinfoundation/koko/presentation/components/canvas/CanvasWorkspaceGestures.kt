package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

internal fun Modifier.canvasMouseInput(
    density: Float,
    currentState: () -> CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
): Modifier =
    pointerInput(density) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                when (event.type) {
                    PointerEventType.Move -> {
                        event.changes.firstOrNull { it.type == PointerType.Mouse && !it.pressed }?.let { change ->
                            val point =
                                CanvasPoint(
                                    x = change.position.x / density.toDouble(),
                                    y =
                                        change.position.y / density.toDouble(),
                                )
                            onEvent(CanvasWorkspaceUiEvent.Hover(currentState().viewport.worldAt(point)))
                        }
                    }

                    PointerEventType.Exit -> {
                        onEvent(CanvasWorkspaceUiEvent.Hover(null))
                    }

                    PointerEventType.Scroll -> {
                        event.changes.firstOrNull()?.let { change ->
                            val anchor =
                                CanvasPoint(
                                    x = change.position.x / density.toDouble(),
                                    y =
                                        change.position.y / density.toDouble(),
                                )
                            onEvent(
                                CanvasWorkspaceUiEvent.Navigate(
                                    zoomFactor = kotlin.math.exp(-change.scrollDelta.y * SCROLL_ZOOM_RATE),
                                    anchor = anchor,
                                ),
                            )
                            change.consume()
                        }
                    }

                    else -> {}
                }
            }
        }
    }

internal fun Modifier.canvasGestureInput(
    density: Float,
    currentState: () -> CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
): Modifier =
    pointerInput(density) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)

            fun world(position: Offset) =
                currentState().viewport.worldAt(
                    CanvasPoint(
                        x = position.x / density.toDouble(),
                        y = position.y / density.toDouble(),
                    ),
                )
            onEvent(CanvasWorkspaceUiEvent.PointerDown(world(down.position)))
            down.consume()
            var navigation = false
            try {
                do {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.count { it.pressed }
                    if (pressed > 1) {
                        if (!navigation) onEvent(CanvasWorkspaceUiEvent.CancelGesture)
                        navigation = true
                        val centroid = event.calculateCentroid(useCurrent = true)
                        val pan = event.calculatePan()
                        onEvent(
                            CanvasWorkspaceUiEvent.Navigate(
                                pan.x / density.toDouble(),
                                pan.y / density.toDouble(),
                                event.calculateZoom().toDouble(),
                                CanvasPoint(x = centroid.x / density.toDouble(), y = centroid.y / density.toDouble()),
                            ),
                        )
                    } else if (!navigation) {
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change != null) {
                            // A fast native drag can coalesce all movement into its release event.
                            val historical = change.historical
                                .filter { it.uptimeMillis > change.previousUptimeMillis && it.uptimeMillis <= change.uptimeMillis }
                                .sortedBy { it.uptimeMillis }
                                .filter { it.position.x.isFinite() && it.position.y.isFinite() }
                            if (historical.isEmpty()) {
                                onEvent(CanvasWorkspaceUiEvent.PointerMoved(world(change.position)))
                            } else {
                                onEvent(CanvasWorkspaceUiEvent.PointerSamples(historical.map { world(it.position) } + world(change.position)))
                            }
                        }
                    }
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
                if (!navigation) onEvent(CanvasWorkspaceUiEvent.PointerUp)
            } finally {
                onEvent(CanvasWorkspaceUiEvent.CancelGesture)
            }
        }
    }

private const val SCROLL_ZOOM_RATE = 0.08
