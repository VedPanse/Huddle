package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.min

/** The board's small, persistent tool capsule; brush settings are a separate popover. */
@Composable
internal fun CanvasDrawingToolbar(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val canDraw = state.canEdit && state.shared.isConnected
    CanvasGlassSurface(modifier.testTag("canvas-dock"), cornerRadius = 27.dp) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CanvasChromeIconButton(
                CanvasChromeIcon.SELECT,
                canvasText(CanvasCopy.Select),
                { onEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.SELECT)) },
                Modifier.testTag("canvas-tool-select"),
                selected = state.tool == CanvasTool.SELECT && !state.spacePressed,
            )
            CanvasChromeIconButton(
                CanvasChromeIcon.HAND,
                canvasText(CanvasCopy.Hand),
                { onEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.HAND)) },
                Modifier.testTag("canvas-tool-hand"),
                selected = state.tool == CanvasTool.HAND || state.spacePressed,
            )
            Box(Modifier.width(1.dp).height(20.dp).background(Color.White.copy(alpha = 0.10f)))
            PaletteDrawTarget(state, onEvent, canDraw)
            PaletteTapTarget(
                label = "${canvasText(CanvasCopy.Color)} · ${canvasText(CanvasCopy.Width)}",
                onClick = { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.DRAW)) },
                modifier = Modifier.size(44.dp).testTag("canvas-tool-settings"),
                enabled = canDraw,
                selected = state.panel == CanvasPanel.DRAW,
            ) {
                Box(
                    Modifier
                        .size(25.dp)
                        .border(1.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                        .padding(3.dp)
                        .clip(CircleShape)
                        .background(Color(state.colorArgb)),
                )
            }
        }
    }
}

@Composable
private fun PaletteDrawTarget(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    canDraw: Boolean,
) {
    val isDrawing = state.tool in drawingTools
    val instrument = if (isDrawing) state.tool else CanvasTool.DRAW
    PaletteTapTarget(
        label = canvasText(instrument.copy()),
        onClick = {
            onEvent(
                if (isDrawing) {
                    CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.DRAW)
                } else {
                    CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.DRAW)
                },
            )
        },
        modifier = Modifier.width(76.dp).height(44.dp).testTag("canvas-tool-draw"),
        enabled = canDraw,
        selected = isDrawing && !state.spacePressed,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            PaletteInstrument(instrument, Color(state.colorArgb), Modifier.width(48.dp).height(30.dp))
            PaletteCaret(Modifier.size(10.dp))
        }
    }
}

/** The three implemented ink tools, presented only while their settings are open. */
@Composable
internal fun CanvasBrushPicker(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val canDraw = state.canEdit && state.shared.isConnected
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        drawingTools.forEach { tool ->
            PaletteTapTarget(
                label = canvasText(tool.copy()),
                onClick = { onEvent(CanvasWorkspaceUiEvent.ToolSelected(tool)) },
                modifier = Modifier.weight(1f).height(68.dp).testTag("canvas-brush-${tool.name.lowercase()}"),
                enabled = canDraw,
                selected = state.tool == tool,
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PaletteInstrument(tool, Color(state.colorArgb), Modifier.fillMaxWidth().height(38.dp))
                    Text(
                        canvasText(if (tool == CanvasTool.DRAW) CanvasCopy.Pen else tool.copy()),
                        color = Color(BRUSH_LABEL_ARGB),
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 11.sp,
                        fontWeight = if (state.tool == tool) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private val drawingTools = listOf(CanvasTool.DRAW, CanvasTool.HIGHLIGHTER, CanvasTool.ERASER)

private fun CanvasTool.copy(): CanvasCopy =
    when (this) {
        CanvasTool.DRAW -> CanvasCopy.Draw
        CanvasTool.HIGHLIGHTER -> CanvasCopy.Highlighter
        CanvasTool.ERASER -> CanvasCopy.Eraser
        CanvasTool.SELECT -> CanvasCopy.Select
        CanvasTool.HAND -> CanvasCopy.Hand
    }

@Composable
private fun PaletteTapTarget(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val highlight =
        when {
            !enabled -> Color.Transparent
            pressed -> Color.White.copy(alpha = 0.14f)
            hovered || focused -> Color.White.copy(alpha = 0.08f)
            selected -> HuddlePalette.orbital.accent.copy(alpha = 0.09f)
            else -> Color.Transparent
        }
    Box(
        modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(highlight)
            .clickable(interactionSource = interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .huddlePointer(enabled)
            .graphicsLayer { alpha = if (enabled) 1f else DISABLED_INSTRUMENT_ALPHA }
            .semantics(mergeDescendants = true) {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun PaletteInstrument(
    tool: CanvasTool,
    ink: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.clipToBounds()) {
        val instrumentScale = min(size.width / INSTRUMENT_OPTICAL_WIDTH, size.height / INSTRUMENT_OPTICAL_HEIGHT)
        withTransform(
            {
                translate(
                    (size.width - INSTRUMENT_OPTICAL_WIDTH * instrumentScale) / 2f,
                    (size.height - INSTRUMENT_OPTICAL_HEIGHT * instrumentScale) / 2f,
                )
                scale(instrumentScale, instrumentScale, pivot = Offset.Zero)
            },
        ) {
            when (tool) {
                CanvasTool.DRAW -> drawPalettePen(ink)
                CanvasTool.HIGHLIGHTER -> drawPaletteHighlighter(ink)
                CanvasTool.ERASER -> drawPaletteEraser()
                CanvasTool.SELECT, CanvasTool.HAND -> Unit
            }
        }
    }
}

@Composable
private fun PaletteCaret(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val path =
            Path().apply {
                moveTo(size.width * 0.2f, size.height * 0.4f)
                lineTo(size.width * 0.5f, size.height * 0.7f)
                lineTo(size.width * 0.8f, size.height * 0.4f)
            }
        drawPath(path, Color(CARET_ARGB), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
    }
}

private const val BRUSH_LABEL_ARGB = 0xFFE9ECEF
private const val DISABLED_INSTRUMENT_ALPHA = 0.28f
private const val INSTRUMENT_OPTICAL_WIDTH = 100f
private const val INSTRUMENT_OPTICAL_HEIGHT = 44f
private const val CARET_ARGB = 0xFFBDC3C9
