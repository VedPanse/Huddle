package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.roundToInt

/** Native scene graph: shared world objects beneath local selection, cursors, and camera. */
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
            }.onSizeChanged {
                currentEvent(
                    CanvasWorkspaceUiEvent.SizeChanged(it.width / density.toDouble(), it.height / density.toDouble()),
                )
            }.canvasMouseInput(
                density,
                { currentState },
                { currentEvent(it) },
            ).canvasGestureInput(density, { currentState }, { currentEvent(it) }),
    ) {
        CanvasDotGrid(state.viewport)
        CanvasWorkspaceObjects(state, onEvent, density)
        if (state.editor?.kind != CanvasAddKind.TEXT && state.editor?.kind != CanvasAddKind.NOTE) CanvasSelectionOverlay(state, density)
        CanvasPresenceLabels(state, density)
        if (state.drawModeEnabled) state.ruler?.let { CanvasStraightedge(it) }
    }
}

private const val ROTATION_HANDLE_FILL_ARGB = 0xFF10271D
private const val CANVAS_ERROR_BACKGROUND_ARGB = 0xFF193126

@Composable
private fun CanvasWorkspaceObjects(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    density: Float,
) {
    val elements = remember(state.document, state.optimistic, state.erasePreview, state.replayIndex) { state.elements }
    val editingTextId = state.editor?.takeIf { it.kind == CanvasAddKind.TEXT || it.kind == CanvasAddKind.NOTE }?.elementId
    elements.forEach { element ->
        if (element.id != editingTextId) key(element.id) { CanvasObject(element, state, onEvent, density) }
    }
    if (state.replayIndex ==
        null
    ) {
        (state.activeGame?.previews ?: state.shared.previews)
            .filter { preview ->
                preview.authorId != state.shared.userId &&
                    elements.none { it.id == preview.id }
            }.forEach { preview ->
                key("remote-ink", preview.authorId, preview.id) { CanvasRemoteInk(preview, state.viewport, density) }
            }
    }
    val inkDraft = state.inkDraft
    if (inkDraft != null) {
        CanvasActiveInk(inkDraft, state.viewport, density)
    } else {
        state.draft?.let { CanvasObject(it, state, onEvent, density) }
    }
}

@Composable
private fun CanvasSelectionOverlay(
    state: CanvasWorkspaceUiState,
    density: Float,
) {
    if (state.selection.isEmpty() && state.selectionBox == null && state.lassoPoints.isEmpty()) return
    Canvas(Modifier.fillMaxSize()) {
        val camera = state.viewport

        fun screen(point: CanvasPoint): Offset =
            camera.screenAt(point).let { Offset(x = it.x.toFloat() * density, y = it.y.toFloat() * density) }
        drawSelectionHandles(state, density, ::screen)
        if (state.lassoPoints.size >= 2) {
            val outline =
                Path().apply {
                    state.lassoPoints.forEachIndexed { index, point ->
                        val at = screen(point)
                        if (index == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y)
                    }
                    close()
                }
            drawPath(outline, HuddlePalette.orbital.accent.copy(alpha = 0.07f))
            val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
            drawPath(outline, HuddlePalette.orbital.accent, style = Stroke(1.5.dp.toPx(), pathEffect = dash))
        }
        state.selectionBox?.let { bounds ->
            val topLeft = screen(CanvasPoint(x = bounds.x, y = bounds.y))
            val extent =
                Size(
                    width = (bounds.width * camera.zoom * density).toFloat(),
                    height = (bounds.height * camera.zoom * density).toFloat(),
                )
            drawRect(HuddlePalette.orbital.accent.copy(alpha = 0.08f), topLeft, extent)
            drawRect(HuddlePalette.orbital.accent.copy(alpha = 0.6f), topLeft, extent, style = Stroke(1.dp.toPx()))
        }
    }
}

private fun DrawScope.drawSelectionHandles(
    state: CanvasWorkspaceUiState,
    density: Float,
    screen: (CanvasPoint) -> Offset,
) {
    val camera = state.viewport
    state.selectedElements.forEach { element ->
        val topLeft = screen(CanvasPoint(x = element.bounds.x, y = element.bounds.y))
        val extent =
            Size(
                width = (element.bounds.width * camera.zoom * density).toFloat(),
                height = (element.bounds.height * camera.zoom * density).toFloat(),
            )
        rotate(element.rotationDegrees.toFloat(), screen(element.bounds.center)) {
            drawRect(HuddlePalette.orbital.accent, topLeft, extent, style = Stroke(1.dp.toPx()))
            listOf(
                topLeft,
                topLeft + Offset(x = extent.width, y = 0f),
                topLeft + Offset(x = 0f, y = extent.height),
                topLeft + Offset(x = extent.width, y = extent.height),
            ).forEach { drawCircle(HuddlePalette.orbital.accent, 3.dp.toPx(), it) }
        }
    }
    if (state.canEdit && state.selection.isNotEmpty()) {
        unionBounds(state.selectedElements.map { it.bounds })?.let { bounds ->
            val top = screen(CanvasPoint(x = bounds.center.x, y = bounds.y))
            val rotateHandle = top - Offset(x = 0f, y = 26.dp.toPx())
            drawLine(HuddlePalette.orbital.accent, top, rotateHandle, 1.dp.toPx())
            drawCircle(Color(ROTATION_HANDLE_FILL_ARGB), 6.dp.toPx(), rotateHandle)
            drawCircle(HuddlePalette.orbital.accent, 6.dp.toPx(), rotateHandle, style = Stroke(1.dp.toPx()))
            drawCircle(
                HuddlePalette.orbital.accent,
                5.dp.toPx(),
                screen(
                    CanvasPoint(
                        x = bounds.x + bounds.width,
                        y =
                            bounds.y + bounds.height,
                    ),
                ),
            )
        }
    }
}

@Composable
private fun CanvasPresenceLabels(
    state: CanvasWorkspaceUiState,
    density: Float,
) {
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
                        .offset { IntOffset(x = (location.x * density).roundToInt(), y = (location.y * density).roundToInt()) }
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(CANVAS_ERROR_BACKGROUND_ARGB))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                color = HuddlePalette.orbital.accent,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
