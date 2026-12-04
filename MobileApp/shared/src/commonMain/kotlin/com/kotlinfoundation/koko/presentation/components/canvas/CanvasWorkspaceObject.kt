package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.roundToInt

@Composable
internal fun CanvasObject(
    element: CanvasElement,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    density: Float,
) {
    when (element.content) {
        is CanvasContent.Ink, is CanvasContent.Shape, is CanvasContent.Text, is CanvasContent.Note, is CanvasContent.Frame -> {
            CanvasStaticObject(element, state.viewport, density)
            return
        }

        else -> {
            Unit
        }
    }
    val camera = state.viewport
    val position = camera.screenAt(CanvasPoint(x = element.bounds.x, y = element.bounds.y))
    val width = element.bounds.width * camera.zoom
    val height = element.bounds.height * camera.zoom
    if (outsideLeadingEdge(position, width, height) ||
        position.x > camera.width + OBJECT_CULLING_MARGIN || position.y > camera.height + OBJECT_CULLING_MARGIN
    ) {
        return
    }
    val modifier =
        remember(position, width, height, density, element.rotationDegrees) {
            Modifier
                .offset { IntOffset(x = (position.x * density).roundToInt(), y = (position.y * density).roundToInt()) }
                .size(width.coerceIn(0.01, 100_000.0).dp, height.coerceIn(0.01, 100_000.0).dp)
                .graphicsLayer { rotationZ = element.rotationDegrees.toFloat() }
        }
    CanvasInteractiveObject(element, state, onEvent, density, modifier)
}

@Composable
private fun CanvasInteractiveObject(
    element: CanvasElement,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    density: Float,
    modifier: Modifier,
) {
    val camera = state.viewport
    when (val content = element.content) {
        is CanvasContent.Ink -> {
            CanvasCachedInk(element.id, content, (camera.zoom * density).toFloat(), modifier)
        }

        is CanvasContent.Shape -> {
            Canvas(modifier) { drawCanvasShape(content, size, (camera.zoom * density).toFloat()) }
        }

        is CanvasContent.Text -> {
            CanvasTextObject(content, modifier, camera.zoom)
        }

        is CanvasContent.Note -> {
            CanvasNoteObject(content, modifier, camera.zoom)
        }

        is CanvasContent.Frame -> {
            CanvasFrameObject(content, modifier, camera.zoom)
        }

        is CanvasContent.Photo -> {
            val local = state.photoPreview?.takeIf { it.matches(state, element) }?.adjustments
            val anchor =
                if (state.panel == CanvasPanel.PHOTO &&
                    element.id in state.selection
                ) {
                    modifier.canvasMenuAnchor(CanvasPanel.PHOTO)
                } else {
                    modifier
                }
            CanvasPhotoObject(if (local == null) content else content.copy(adjustments = local), anchor, camera.zoom, state)
        }

        is CanvasContent.FileCard -> {
            CanvasZoomCard(element, state, onEvent, modifier) { cardModifier -> CanvasFileCard(content, cardModifier, onEvent) }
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

/** Unrelated ink/cursor/chrome state never enters the accepted-object composition boundary. */
@Composable
private fun CanvasStaticObject(
    element: CanvasElement,
    camera: CanvasViewport,
    density: Float,
) {
    val position = camera.screenAt(CanvasPoint(element.bounds.x, element.bounds.y))
    val width = element.bounds.width * camera.zoom
    val height = element.bounds.height * camera.zoom
    if (outsideLeadingEdge(position, width, height) ||
        position.x > camera.width + OBJECT_CULLING_MARGIN || position.y > camera.height + OBJECT_CULLING_MARGIN
    ) {
        return
    }
    val modifier =
        remember(position, width, height, density, element.rotationDegrees) {
            Modifier
                .offset { IntOffset((position.x * density).roundToInt(), (position.y * density).roundToInt()) }
                .size(width.coerceIn(0.01, 100_000.0).dp, height.coerceIn(0.01, 100_000.0).dp)
                .graphicsLayer { rotationZ = element.rotationDegrees.toFloat() }
        }
    when (val content = element.content) {
        is CanvasContent.Ink -> CanvasCachedInk(element.id, content, (camera.zoom * density).toFloat(), modifier)
        is CanvasContent.Shape -> Canvas(modifier) { drawCanvasShape(content, size, (camera.zoom * density).toFloat()) }
        is CanvasContent.Text -> CanvasTextObject(content, modifier, camera.zoom)
        is CanvasContent.Note -> CanvasNoteObject(content, modifier, camera.zoom)
        is CanvasContent.Frame -> CanvasFrameObject(content, modifier, camera.zoom)
        else -> Unit
    }
}

@Composable
private fun AssetPlaceholder(modifier: Modifier) {
    Box(modifier.background(Color(ACTIVITY_BACKGROUND_ARGB)).padding(12.dp)) {
        Text(canvasText(CanvasCopy.Unavailable), color = HuddleStyle.colors.muted, style = MaterialTheme.typography.bodySmall)
    }
}

private const val NOTE_TEXT_ARGB = 0xFF17221B
private const val FRAME_BORDER_ARGB = 0xFF71828C
private const val FRAME_TEXT_ARGB = 0xFF9DA9AD
private const val ACTIVITY_BACKGROUND_ARGB = 0xFF101818
private const val OBJECT_CULLING_MARGIN = 100
private const val PHOTO_CENTER_FRACTION = 0.5
private const val NOTE_TEXT_PADDING = 18
private const val NOTE_CORNER_RADIUS = 4
private const val PHOTO_CORNER_RADIUS = 3

@Composable
private fun CanvasPhotoObject(
    content: CanvasContent.Photo,
    modifier: Modifier,
    zoom: Double,
    state: CanvasWorkspaceUiState,
) {
    val bytes = state.shared.assets[content.assetId]
    if (bytes == null) {
        AssetPlaceholder(modifier)
    } else {
        val colorFilter = remember(content.adjustments) { canvasPhotoColorFilter(content.adjustments) }
        Box(modifier.clip(RoundedCornerShape((PHOTO_CORNER_RADIUS * zoom).dp))) {
            val crop = content.crop
            AsyncImage(
                bytes,
                contentDescription = null,
                modifier =
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = (1 / (crop.right - crop.left)).toFloat()
                        scaleY = (1 / (crop.bottom - crop.top)).toFloat()
                        val horizontalTranslation =
                            (PHOTO_CENTER_FRACTION - (crop.left + crop.right) / 2) * size.width / (crop.right - crop.left)
                        translationX = horizontalTranslation.toFloat()
                        val verticalTranslation =
                            (PHOTO_CENTER_FRACTION - (crop.top + crop.bottom) / 2) * size.height / (crop.bottom - crop.top)
                        translationY = verticalTranslation.toFloat()
                    },
                contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                colorFilter = colorFilter,
            )
        }
    }
}

@Composable
private fun CanvasFrameObject(
    content: CanvasContent.Frame,
    modifier: Modifier,
    zoom: Double,
) {
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(
                Color(FRAME_BORDER_ARGB).copy(alpha = 0.4f),
                cornerRadius =
                    androidx.compose.ui.geometry
                        .CornerRadius(12.dp.toPx()),
                style = Stroke(1.dp.toPx()),
            )
        }
        Text(
            content.title,
            Modifier.offset(y = (-28 * zoom).dp),
            color = Color(FRAME_TEXT_ARGB),
            fontSize = (13 * zoom).sp,
        )
    }
}

@Composable
private fun CanvasNoteObject(
    content: CanvasContent.Note,
    modifier: Modifier,
    zoom: Double,
) {
    val textPadding = NOTE_TEXT_PADDING * zoom
    Box(
        modifier.clip(RoundedCornerShape((NOTE_CORNER_RADIUS * zoom).dp)).background(Color(content.colorArgb)).padding(textPadding.dp),
    ) {
        Text(
            content.text,
            color = Color(NOTE_TEXT_ARGB),
            fontSize = (NOTE_TEXT_PADDING * zoom).sp,
            lineHeight = (26 * zoom).sp,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun CanvasTextObject(
    content: CanvasContent.Text,
    modifier: Modifier,
    zoom: Double,
) {
    val lineHeight = content.fontSize * zoom * 1.35
    Text(
        content.text,
        modifier,
        color = Color(content.colorArgb),
        fontSize = (content.fontSize * zoom).sp,
        lineHeight = lineHeight.sp,
        overflow = TextOverflow.Clip,
    )
}

private fun outsideLeadingEdge(
    position: CanvasPoint,
    width: Double,
    height: Double,
): Boolean = position.x + width < -OBJECT_CULLING_MARGIN || position.y + height < -OBJECT_CULLING_MARGIN
