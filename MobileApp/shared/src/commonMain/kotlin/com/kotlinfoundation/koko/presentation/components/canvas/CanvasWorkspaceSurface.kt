package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.roundToInt

/** Native scene graph: shared world objects beneath local selection, cursors, and camera. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun CanvasWorkspaceSurface(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val currentState by rememberUpdatedState(state)
    val currentEvent by rememberUpdatedState(onEvent)
    val description = canvasText(if (state.activeGameId == null) CanvasCopy.DrawSurface else CanvasCopy.GameCanvas)
    Box(
        modifier
            .fillMaxSize()
            .testTag("huddle_canvas")
            .semantics {
                contentDescription = description
                if (!state.canEdit) disabled()
            }.onSizeChanged { onEvent(CanvasWorkspaceUiEvent.SizeChanged(it.width / density.toDouble(), it.height / density.toDouble())) }
            .pointerInput(density) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        when (event.type) {
                            PointerEventType.Move -> {
                                event.changes.firstOrNull { it.type == PointerType.Mouse && !it.pressed }?.let { change ->
                                    val point = CanvasPoint(change.position.x / density.toDouble(), change.position.y / density.toDouble())
                                    currentEvent(CanvasWorkspaceUiEvent.Hover(currentState.viewport.worldAt(point)))
                                }
                            }

                            PointerEventType.Exit -> {
                                currentEvent(CanvasWorkspaceUiEvent.Hover(null))
                            }

                            PointerEventType.Scroll -> {
                                event.changes.firstOrNull()?.let { change ->
                                    val anchor = CanvasPoint(change.position.x / density.toDouble(), change.position.y / density.toDouble())
                                    currentEvent(
                                        CanvasWorkspaceUiEvent.Navigate(
                                            zoomFactor = kotlin.math.exp(-change.scrollDelta.y * 0.08),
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
            }.pointerInput(density) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)

                    fun world(position: Offset) =
                        currentState.viewport.worldAt(
                            CanvasPoint(
                                position.x / density.toDouble(),
                                position.y / density.toDouble(),
                            ),
                        )
                    currentEvent(CanvasWorkspaceUiEvent.PointerDown(world(down.position)))
                    down.consume()
                    var navigation = false
                    try {
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed > 1) {
                                if (!navigation) currentEvent(CanvasWorkspaceUiEvent.CancelGesture)
                                navigation = true
                                val centroid = event.calculateCentroid(useCurrent = true)
                                val pan = event.calculatePan()
                                currentEvent(
                                    CanvasWorkspaceUiEvent.Navigate(
                                        pan.x / density.toDouble(),
                                        pan.y / density.toDouble(),
                                        event.calculateZoom().toDouble(),
                                        CanvasPoint(centroid.x / density.toDouble(), centroid.y / density.toDouble()),
                                    ),
                                )
                            } else if (!navigation) {
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change != null &&
                                    change.pressed
                                ) {
                                    currentEvent(CanvasWorkspaceUiEvent.PointerMoved(world(change.position)))
                                }
                            }
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        if (!navigation) currentEvent(CanvasWorkspaceUiEvent.PointerUp)
                    } finally {
                        currentEvent(CanvasWorkspaceUiEvent.CancelGesture)
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) { drawRect(CanvasWorkspaceBackground) }
        val elements = state.elements
        elements.forEach { element -> CanvasObject(element, state, onEvent, density) }
        if (state.replayIndex ==
            null
        ) {
            (state.activeGame?.previews ?: state.shared.previews)
                .filter { preview ->
                    preview.authorId != state.shared.userId &&
                        elements.none { it.id == preview.id }
                }.forEach { CanvasObject(it, state, onEvent, density) }
        }
        state.draft?.let { CanvasObject(it, state, onEvent, density) }
        Canvas(Modifier.fillMaxSize()) {
            val camera = state.viewport

            fun screen(point: CanvasPoint): Offset =
                camera.screenAt(point).let { Offset(it.x.toFloat() * density, it.y.toFloat() * density) }
            state.selectedElements.forEach { element ->
                val topLeft = screen(CanvasPoint(element.bounds.x, element.bounds.y))
                val extent =
                    Size(
                        (element.bounds.width * camera.zoom * density).toFloat(),
                        (element.bounds.height * camera.zoom * density).toFloat(),
                    )
                rotate(element.rotationDegrees.toFloat(), screen(element.bounds.center)) {
                    drawRect(Color(0xFFA9F4C5), topLeft, extent, style = Stroke(1.dp.toPx()))
                    listOf(
                        topLeft,
                        topLeft + Offset(extent.width, 0f),
                        topLeft + Offset(0f, extent.height),
                        topLeft + Offset(extent.width, extent.height),
                    ).forEach { drawCircle(Color(0xFFA9F4C5), 3.dp.toPx(), it) }
                }
            }
            if (state.canEdit && state.selection.isNotEmpty()) {
                unionBounds(state.selectedElements.map { it.bounds })?.let { bounds ->
                    val top = screen(CanvasPoint(bounds.center.x, bounds.y))
                    val rotateHandle = top - Offset(0f, 26.dp.toPx())
                    drawLine(Color(0xFFA9F4C5), top, rotateHandle, 1.dp.toPx())
                    drawCircle(Color(0xFF10271D), 6.dp.toPx(), rotateHandle)
                    drawCircle(Color(0xFFA9F4C5), 6.dp.toPx(), rotateHandle, style = Stroke(1.dp.toPx()))
                    drawCircle(Color(0xFFA9F4C5), 5.dp.toPx(), screen(CanvasPoint(bounds.x + bounds.width, bounds.y + bounds.height)))
                }
            }
            state.selectionBox?.let { bounds ->
                val topLeft = screen(CanvasPoint(bounds.x, bounds.y))
                val extent = Size((bounds.width * camera.zoom * density).toFloat(), (bounds.height * camera.zoom * density).toFloat())
                drawRect(Color(0xFFA9F4C5).copy(alpha = 0.08f), topLeft, extent)
                drawRect(Color(0xFFA9F4C5).copy(alpha = 0.6f), topLeft, extent, style = Stroke(1.dp.toPx()))
            }
        }
        if (state.activeGameId == null && state.replayIndex == null) {
            state.shared.presence.filter { it.personId != state.shared.userId && it.cursor != null }.forEach { presence ->
                val location = state.viewport.screenAt(presence.cursor!!)
                val name =
                    state.shared.people
                        .firstOrNull { it.id == presence.personId }
                        ?.name ?: return@forEach
                Text(
                    name,
                    modifier =
                        Modifier
                            .offset { IntOffset((location.x * density).roundToInt(), (location.y * density).roundToInt()) }
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF193126))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    color = Color(0xFFA9F4C5),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun CanvasObject(
    element: CanvasElement,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    density: Float,
) {
    val camera = state.viewport
    val position = camera.screenAt(CanvasPoint(element.bounds.x, element.bounds.y))
    val width = element.bounds.width * camera.zoom
    val height = element.bounds.height * camera.zoom
    if (position.x + width < -100 || position.y + height < -100 || position.x > camera.width + 100 ||
        position.y > camera.height + 100
    ) {
        return
    }
    val modifier =
        Modifier
            .offset { IntOffset((position.x * density).roundToInt(), (position.y * density).roundToInt()) }
            .size(width.coerceIn(0.01, 100_000.0).dp, height.coerceIn(0.01, 100_000.0).dp)
            .graphicsLayer { rotationZ = element.rotationDegrees.toFloat() }
    when (val content = element.content) {
        is CanvasContent.Ink -> {
            Canvas(modifier) { drawCanvasInk(content, size, (camera.zoom * density).toFloat()) }
        }

        is CanvasContent.Shape -> {
            Canvas(modifier) { drawCanvasShape(content, size, (camera.zoom * density).toFloat()) }
        }

        is CanvasContent.Text -> {
            Text(
                content.text,
                modifier,
                color = Color(content.colorArgb),
                fontSize = (content.fontSize * camera.zoom).sp,
                lineHeight =
                    (
                        content.fontSize *
                            camera.zoom *
                            1.35
                    ).sp,
                overflow = TextOverflow.Clip,
            )
        }

        is CanvasContent.Note -> {
            Box(
                modifier.clip(RoundedCornerShape((4 * camera.zoom).dp)).background(Color(content.colorArgb)).padding((18 * camera.zoom).dp),
            ) {
                Text(
                    content.text,
                    color = Color(0xFF17221B),
                    fontSize = (18 * camera.zoom).sp,
                    lineHeight = (26 * camera.zoom).sp,
                    overflow = TextOverflow.Clip,
                )
            }
        }

        is CanvasContent.Frame -> {
            Box(modifier) {
                Canvas(Modifier.fillMaxSize()) {
                    drawRoundRect(
                        Color(0xFF71828C).copy(alpha = 0.4f),
                        cornerRadius =
                            androidx.compose.ui.geometry
                                .CornerRadius(12.dp.toPx()),
                        style = Stroke(1.dp.toPx()),
                    )
                }
                Text(
                    content.title,
                    Modifier.offset(y = (-28 * camera.zoom).dp),
                    color = Color(0xFF9DA9AD),
                    fontSize = (13 * camera.zoom).sp,
                )
            }
        }

        is CanvasContent.Photo -> {
            val bytes = state.shared.assets[content.assetId]
            if (bytes == null) {
                AssetPlaceholder(modifier)
            } else {
                Box(modifier.clip(RoundedCornerShape((3 * camera.zoom).dp))) {
                    val crop = content.crop
                    AsyncImage(
                        bytes,
                        contentDescription = null,
                        modifier =
                            Modifier.fillMaxSize().graphicsLayer {
                                scaleX = (1 / (crop.right - crop.left)).toFloat()
                                scaleY = (1 / (crop.bottom - crop.top)).toFloat()
                                translationX = ((0.5 - (crop.left + crop.right) / 2) * size.width / (crop.right - crop.left)).toFloat()
                                translationY = ((0.5 - (crop.top + crop.bottom) / 2) * size.height / (crop.bottom - crop.top)).toFloat()
                            },
                        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                    )
                }
            }
        }

        is CanvasContent.FileCard -> {
            CanvasZoomCard(element, state, onEvent, modifier) { cardModifier -> CanvasFileCard(content, cardModifier, state, onEvent) }
        }

        is CanvasContent.Widget -> {
            CanvasZoomCard(
                element,
                state,
                onEvent,
                modifier,
            ) { cardModifier -> CanvasWidgetCard(element, content.widget, cardModifier, state, onEvent) }
        }

        is CanvasContent.Activity -> {
            CanvasZoomCard(
                element,
                state,
                onEvent,
                modifier,
            ) { cardModifier -> CanvasActivityCard(content.activityId, cardModifier, state, onEvent) }
        }
    }
}

@Composable
private fun AssetPlaceholder(modifier: Modifier) {
    Box(modifier.background(Color(0xFF101818)).padding(12.dp)) {
        Text(canvasText(CanvasCopy.Unavailable), color = HuddleStyle.colors.muted, style = MaterialTheme.typography.bodySmall)
    }
}
