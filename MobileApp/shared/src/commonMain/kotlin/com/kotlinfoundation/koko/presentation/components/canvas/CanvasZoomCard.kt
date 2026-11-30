package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.roundToInt

/** Card contents are measured in world units, then the entire layer follows the private camera. */
@Composable
internal fun CanvasZoomCard(
    element: CanvasElement,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val compact = canvasCardIsCompact(element, state.viewport.zoom, density.fontScale)
    val summary = canvasCardSummary(element)
    val description = "$summary · ${canvasText(CanvasCopy.Select)}"
    val cardModifier =
        modifier.testTag("canvas-card-${element.id}").then(
            if (compact) {
                Modifier
                    .clickable(
                        role = Role.Button,
                    ) { onEvent(CanvasWorkspaceUiEvent.SelectElement(element.id)) }
                    .huddlePointer()
                    .semantics {
                        contentDescription =
                            description
                    }
            } else {
                Modifier
            },
        )
    Layout(
        modifier = cardModifier,
        content = {
            CanvasZoomCardContent(element, state, compact, summary, content)
        },
    ) { measurables, constraints ->
        val worldWidth = (element.bounds.width * density.density).roundToInt().coerceIn(1, 8192)
        val worldHeight = (element.bounds.height * density.density).roundToInt().coerceIn(1, 8192)
        val placeable = measurables.single().measure(Constraints.fixed(worldWidth, worldHeight))
        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
    }
}

internal fun canvasCardIsCompact(
    element: CanvasElement,
    zoom: Double,
    fontScale: Float = 1f,
): Boolean {
    val minimumHeight =
        when (val content = element.content) {
            is CanvasContent.Widget -> {
                when (val widget = content.widget) {
                    is CanvasWidget.Dice -> 145.0
                    is CanvasWidget.Timer -> 135.0
                    is CanvasWidget.Vote -> 120.0 + widget.options.size * 50
                    is CanvasWidget.Sticker -> 100.0
                    is CanvasConnectFour -> 500.0
                }
            }

            is CanvasContent.FileCard -> {
                155.0
            }

            is CanvasContent.Activity -> {
                145.0
            }

            else -> {
                100.0
            }
        }
    return zoom < MIN_INLINE_EDIT_ZOOM || element.bounds.width < MIN_INLINE_EDIT_WIDTH * fontScale ||
        element.bounds.height < minimumHeight * fontScale ||
        element.bounds.width > MAX_INLINE_EDIT_EXTENT ||
        element.bounds.height > MAX_INLINE_EDIT_EXTENT
}

@Composable
private fun canvasCardSummary(element: CanvasElement): String =
    when (val content = element.content) {
        is CanvasContent.FileCard -> {
            content.name
        }

        is CanvasContent.Activity -> {
            canvasText(CanvasCopy.DrawGuess)
        }

        is CanvasContent.Widget -> {
            when (val widget = content.widget) {
                is CanvasWidget.Dice -> {
                    widget.value.toString()
                }

                is CanvasWidget.Timer -> {
                    val now = rememberCanvasTime(widget.startedAtMillis != null)
                    val remaining =
                        widget.startedAtMillis?.let { (widget.durationSeconds - (now - it) / 1000).coerceAtLeast(0) }
                            ?: widget.durationSeconds.toLong()
                    "${remaining / SECONDS_PER_MINUTE}:${(remaining % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"
                }

                is CanvasWidget.Vote -> {
                    widget.question
                }

                is CanvasWidget.Sticker -> {
                    widget.emoji
                }

                is CanvasConnectFour -> {
                    canvasText(CanvasCopy.ConnectFour)
                }
            }
        }

        else -> {
            ""
        }
    }

private const val ZOOM_CARD_BACKGROUND_ARGB = 0xF2111718
private const val MIN_INLINE_EDIT_ZOOM = 0.65
private const val MAX_INLINE_EDIT_EXTENT = 2000
private const val MIN_INLINE_EDIT_WIDTH = 150

@Composable
private fun CanvasZoomCardContent(
    element: CanvasElement,
    state: CanvasWorkspaceUiState,
    compact: Boolean,
    summary: String,
    content: @Composable (Modifier) -> Unit,
) {
    Box(
        Modifier.graphicsLayer {
            scaleX = state.viewport.zoom.toFloat()
            scaleY = state.viewport.zoom.toFloat()
            transformOrigin = TransformOrigin(0f, 0f)
        },
    ) {
        if (compact) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(ZOOM_CARD_BACKGROUND_ARGB))
                    .padding(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    summary,
                    color = HuddlePalette.orbital.accent,
                    fontSize =
                        if (element.content is CanvasContent.FileCard ||
                            element.content is CanvasContent.Activity
                        ) {
                            24.sp
                        } else {
                            48.sp
                        },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            content(Modifier.fillMaxSize())
        }
    }
}

private const val SECONDS_PER_MINUTE = 60
