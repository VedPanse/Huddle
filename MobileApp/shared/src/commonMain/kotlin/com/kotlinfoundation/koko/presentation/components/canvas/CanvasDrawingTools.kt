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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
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
    val isDrawing = state.tool in drawingTools
    val instrument = if (isDrawing) state.tool else CanvasTool.DRAW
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
                        color = Color(0xFFE9ECEF),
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
            selected -> Color(0xFFA9F4C5).copy(alpha = 0.09f)
            else -> Color.Transparent
        }
    Box(
        modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(highlight)
            .clickable(interactionSource = interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .huddlePointer(enabled)
            .graphicsLayer { alpha = if (enabled) 1f else 0.28f }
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
        val instrumentScale = min(size.width / 100f, size.height / 44f)
        withTransform({
            translate((size.width - 100f * instrumentScale) / 2f, (size.height - 44f * instrumentScale) / 2f)
            scale(instrumentScale, instrumentScale, pivot = Offset.Zero)
        }) {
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
        drawPath(path, Color(0xFFBDC3C9), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Original instrument illustrations use a shared 100 × 44 optical coordinate space. */
private fun DrawScope.drawPalettePen(ink: Color) {
    drawRoundRect(Color.Black.copy(alpha = 0.26f), Offset(25f, 26f), Size(68f, 8f), CornerRadius(4f))
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFF7B828B), Color(0xFFF1F3F7), Color(0xFFBFC5CD), Color(0xFF606773)), 17f, 29f),
        Offset(29f, 17f),
        Size(68f, 12f),
        CornerRadius(3f),
    )
    val nib =
        Path().apply {
            moveTo(11f, 23f)
            lineTo(27f, 17.5f)
            lineTo(31f, 18f)
            lineTo(31f, 28f)
            lineTo(27f, 28.5f)
            close()
        }
    drawPath(nib, Brush.verticalGradient(listOf(Color(0xFFEDF0F3), Color(0xFF969CA6), Color(0xFF515964)), 17f, 29f))
    drawLine(ink, Offset(10f, 23f), Offset(15f, 23f), 2f, StrokeCap.Round)
    drawRect(
        Brush.verticalGradient(listOf(ink.copy(alpha = 0.95f), ink.copy(alpha = 0.65f), ink.copy(alpha = 0.40f)), 17f, 29f),
        Offset(43f, 17f),
        Size(13f, 12f),
    )
    drawLine(Color.White.copy(alpha = 0.65f), Offset(32f, 18.5f), Offset(93f, 18.5f), 0.8f)
    drawLine(Color(0xFF454B53), Offset(32f, 18f), Offset(32f, 28f), 0.7f)
    drawLine(Color(0xFF454B53), Offset(58f, 18f), Offset(58f, 28f), 0.7f)
}

private fun DrawScope.drawPaletteHighlighter(ink: Color) {
    drawRoundRect(Color.Black.copy(alpha = 0.26f), Offset(26f, 29f), Size(68f, 7f), CornerRadius(4f))
    val nib =
        Path().apply {
            moveTo(12f, 27f)
            lineTo(17f, 18f)
            lineTo(31f, 18f)
            lineTo(31f, 28f)
            close()
        }
    drawPath(nib, Brush.verticalGradient(listOf(ink, ink.copy(alpha = 0.60f)), 18f, 28f))
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFFB2B7BD), Color(0xFFF3F4F5), Color(0xFF818792)), 16f, 30f),
        Offset(26f, 16f),
        Size(14f, 14f),
        CornerRadius(1f),
    )
    drawRoundRect(
        Brush.verticalGradient(
            listOf(ink.copy(alpha = 0.60f), Color(0xFFE8EBE8), ink.copy(alpha = 0.80f), ink.copy(alpha = 0.40f)),
            13f,
            33f,
        ),
        Offset(37f, 13f),
        Size(60f, 20f),
        CornerRadius(4f),
    )
    drawLine(Color.White.copy(alpha = 0.70f), Offset(42f, 15f), Offset(93f, 15f), 1f)
    drawLine(Color.Black.copy(alpha = 0.32f), Offset(38f, 16f), Offset(38f, 30f), 1f)
    repeat(3) { index ->
        val x = 44f + index * 3f
        drawLine(Color.Black.copy(alpha = 0.12f), Offset(x, 19f), Offset(x, 28f), 0.7f)
    }
}

private fun DrawScope.drawPaletteEraser() {
    drawRoundRect(Color.Black.copy(alpha = 0.26f), Offset(20f, 28f), Size(76f, 8f), CornerRadius(4f))
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFFFFC4C2), Color(0xFFEB959B), Color(0xFFB86675)), 14f, 32f),
        Offset(15f, 14f),
        Size(29f, 18f),
        CornerRadius(3f),
    )
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFF9099A5), Color(0xFFEBEFF4), Color(0xFFADB6C3), Color(0xFF626C7B)), 14f, 32f),
        Offset(39f, 14f),
        Size(57f, 18f),
        CornerRadius(2f),
    )
    drawLine(Color.White.copy(alpha = 0.45f), Offset(19f, 16f), Offset(36f, 16f), 0.8f)
    drawLine(Color.White.copy(alpha = 0.70f), Offset(43f, 16f), Offset(94f, 16f), 0.8f)
    drawLine(Color(0xFF4B5564), Offset(43f, 15f), Offset(43f, 31f), 0.8f)
    drawLine(Color.White.copy(alpha = 0.60f), Offset(46f, 15f), Offset(46f, 31f), 0.7f)
}
