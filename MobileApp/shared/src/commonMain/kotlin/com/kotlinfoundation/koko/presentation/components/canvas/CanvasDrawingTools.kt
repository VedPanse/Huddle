package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasEraserSize
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

private val trayTools =
    listOf(
        CanvasTool.PEN,
        CanvasTool.DRAW,
        CanvasTool.FOUNTAIN_PEN,
        CanvasTool.HIGHLIGHTER,
        CanvasTool.ERASER,
        CanvasTool.REGION_SELECT,
        CanvasTool.RULER,
        CanvasTool.BRUSH,
    )

private val compactTrayTools =
    listOf(
        CanvasTool.DRAW,
        CanvasTool.PEN,
        CanvasTool.HIGHLIGHTER,
        CanvasTool.ERASER,
        CanvasTool.REGION_SELECT,
        CanvasTool.FOUNTAIN_PEN,
        CanvasTool.RULER,
        CanvasTool.BRUSH,
    )

/** A single row of life-size instruments. The handle ends disappear behind the capsule lip. */
@Composable
internal fun CanvasDrawingToolbar(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val editable = state.canEdit && state.shared.isConnected
    val shell = RoundedCornerShape(52.dp)
    BoxWithConstraints(modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
        val narrow = maxWidth < 680.dp
        val tools = if (narrow) compactTrayTools else trayTools
        val inset = if (narrow) 18.dp else 12.dp
        val instrumentSpace = maxWidth - inset * 2 - 6.dp - 88.dp
        val slots =
            if (narrow && instrumentSpace < InstrumentSlotWidth * tools.size) {
                ((instrumentSpace - InstrumentPeekWidth) / InstrumentSlotWidth).toInt().coerceIn(1, tools.size)
            } else {
                tools.size
            }
        val height = if (narrow) 94.dp else 102.dp
        Box(
            Modifier
                .canvasMenuAnchor(CanvasPanel.DRAW)
                .testTag("canvas-dock")
                .clip(shell)
                .background(Color(DRAWING_DOCK_ARGB))
                .border(0.8.dp, Color(DRAWING_DOCK_BORDER_ARGB), shell),
        ) {
            Row(
                Modifier.height(height).padding(horizontal = inset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!narrow) {
                    TrayHistory(state, onEvent, editable)
                    Spacer(Modifier.width(8.dp))
                }
                CanvasInstrumentStrip(tools, slots, state.tool) { tool ->
                    TrayInstrument(tool, state, onEvent, editable, narrow)
                }
                Spacer(Modifier.width(6.dp))
                TrayAccessories(state, onEvent, editable, narrow)
            }
            Spacer(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 5.dp)
                    .size(23.dp, 3.dp)
                    .background(Color(DRAWING_DOCK_HANDLE_ARGB), CircleShape),
            )
        }
    }
}

@Composable
private fun TrayAccessories(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    editable: Boolean,
    narrow: Boolean,
) {
    if (narrow) {
        CanvasTrayColor(state.colorArgb, editable) { onEvent(CanvasWorkspaceUiEvent.ColorSelected(it)) }
    } else {
        CanvasColors(state, onEvent, stacked = true)
    }
    if (!narrow || (editable && state.activeGame == null)) {
        TrayButton(CanvasChromeIcon.ADD, CanvasCopy.Add, "canvas-dock-add", editable && state.activeGame == null) {
            onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.ADD))
        }
    }
    if (!narrow || !editable || state.activeGame != null) {
        TrayButton(CanvasChromeIcon.MORE, CanvasCopy.More, "canvas-tool-settings") {
            onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.DRAW))
        }
    }
}

@Composable
private fun TrayHistory(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    editable: Boolean,
) {
    TrayButton(CanvasChromeIcon.UNDO, CanvasCopy.Undo, "canvas-dock-undo", editable && state.canUndo) {
        onEvent(CanvasWorkspaceUiEvent.Undo)
    }
    TrayButton(CanvasChromeIcon.REDO, CanvasCopy.Redo, "canvas-dock-redo", editable && state.canRedo) {
        onEvent(CanvasWorkspaceUiEvent.Redo)
    }
}

@Composable
private fun TrayButton(
    icon: CanvasChromeIcon,
    label: CanvasCopy,
    tag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val description = canvasText(label)
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .huddlePointer(enabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .testTag(tag)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(31.dp).background(Color(DOCK_ACTION_BACKGROUND_ARGB), CircleShape), contentAlignment = Alignment.Center) {
            CanvasChromeGlyph(icon, if (enabled) Color.White else Color(DISABLED_DOCK_ACTION_ARGB), Modifier.size(18.dp))
        }
    }
}

@Composable
private fun TrayInstrument(
    tool: CanvasTool,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    editable: Boolean,
    narrow: Boolean,
) {
    val isEraser = tool == CanvasTool.ERASER
    val actual = if (isEraser) state.eraserMode else tool
    val active = if (tool == CanvasTool.RULER) state.ruler != null else state.tool == actual && !state.spacePressed
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val drop by animateDpAsState(
        instrumentDrop(active, editable, hovered, narrow),
        animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
        label = "Instrument height",
    )
    var chooseMode by remember { mutableStateOf(false) }
    val options = canvasText(CanvasCopy.EraserOptions)
    val label = canvasText(actual.instrumentName())
    val pick: () -> Unit = {
        onEvent(
            if (active && !isEraser && tool != CanvasTool.RULER) {
                CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.DRAW)
            } else {
                CanvasWorkspaceUiEvent.ToolSelected(actual)
            },
        )
    }
    val tap =
        instrumentTap(
            isEraser,
            interactions,
            editable,
            options,
            pick,
            onDoubleClick = {
                onEvent(CanvasWorkspaceUiEvent.ToolSelected(actual))
                chooseMode = true
            },
            showOptions = { chooseMode = true },
        )
    Box(
        instrumentSlot(tool, narrow, tap, editable, label, active, options, allowModeChoice = isEraser && editable) { chooseMode = true },
        contentAlignment = Alignment.BottomCenter,
    ) {
        CanvasInstrument(
            actual,
            Color(state.colorArgb),
            Modifier
                .offset(y = drop)
                .size(28.dp, if (narrow) 82.dp else 91.dp)
                .testTag("canvas-instrument-art-${tool.name.lowercase()}")
                .graphicsLayer { alpha = if (editable) 1f else DISABLED_INSTRUMENT_ALPHA },
        )
        if (isEraser && editable && chooseMode) {
            TrayEraserSettings(actual, state.eraserSize, active, onEvent) { chooseMode = false }
        }
    }
}

private fun instrumentDrop(
    active: Boolean,
    editable: Boolean,
    hovered: Boolean,
    narrow: Boolean,
): Dp =
    when {
        active || (editable && hovered) -> 0.dp
        narrow -> 11.dp
        else -> 16.dp
    }

private fun instrumentSlot(
    tool: CanvasTool,
    narrow: Boolean,
    tap: Modifier,
    editable: Boolean,
    label: String,
    active: Boolean,
    options: String,
    allowModeChoice: Boolean,
    showOptions: () -> Unit,
): Modifier =
    Modifier
        .width(InstrumentSlotWidth)
        .height(if (narrow) 92.dp else 100.dp)
        .then(tap)
        .huddlePointer(editable)
        .testTag("canvas-tool-${tool.name.lowercase()}")
        .semantics {
            contentDescription = label
            selected = active
            if (allowModeChoice) {
                customActions =
                    listOf(
                        CustomAccessibilityAction(options) {
                            showOptions()
                            true
                        },
                    )
            }
        }

private fun instrumentTap(
    isEraser: Boolean,
    interactions: MutableInteractionSource,
    editable: Boolean,
    options: String,
    pick: () -> Unit,
    onDoubleClick: () -> Unit,
    showOptions: () -> Unit,
): Modifier =
    if (isEraser) {
        Modifier.combinedClickable(
            interactionSource = interactions,
            indication = null,
            enabled = editable,
            role = Role.Button,
            onClick = pick,
            onDoubleClick = onDoubleClick,
            onLongClickLabel = options,
            onLongClick = showOptions,
        )
    } else {
        Modifier.clickable(interactionSource = interactions, indication = null, enabled = editable, role = Role.Button, onClick = pick)
    }

@Composable
private fun TrayEraserSettings(
    mode: CanvasTool,
    size: CanvasEraserSize,
    active: Boolean,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    onDismiss: () -> Unit,
) {
    CanvasEraserPicker(
        mode = mode,
        size = size,
        onMode = { onEvent(CanvasWorkspaceUiEvent.ToolSelected(it)) },
        onSize = {
            if (!active) onEvent(CanvasWorkspaceUiEvent.ToolSelected(mode))
            onEvent(CanvasWorkspaceUiEvent.EraserSizeSelected(it))
        },
        onDismiss = onDismiss,
    )
}

@Composable
internal fun CanvasBrushPicker(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf(CanvasTool.SELECT to CanvasChromeIcon.SELECT, CanvasTool.HAND to CanvasChromeIcon.HAND).forEach { (tool, icon) ->
            CanvasMenuRow(
                canvasText(tool.instrumentName()),
                icon,
                { onEvent(CanvasWorkspaceUiEvent.ToolSelected(tool)) },
                Modifier.testTag("canvas-tool-${tool.name.lowercase()}").semantics { selected = state.tool == tool },
            )
        }
        CanvasMenuDivider()
    }
}

private fun CanvasTool.instrumentName() =
    when (this) {
        CanvasTool.DRAW -> CanvasCopy.Pencil
        CanvasTool.PEN -> CanvasCopy.Pen
        CanvasTool.HIGHLIGHTER -> CanvasCopy.Highlighter
        CanvasTool.ERASER -> CanvasCopy.ObjectEraser
        CanvasTool.PIXEL_ERASER -> CanvasCopy.PixelEraser
        CanvasTool.REGION_SELECT -> CanvasCopy.RegionSelect
        CanvasTool.RULER -> CanvasCopy.Ruler
        CanvasTool.FOUNTAIN_PEN -> CanvasCopy.FountainPen
        CanvasTool.BRUSH -> CanvasCopy.Brush
        CanvasTool.SELECT -> CanvasCopy.Select
        CanvasTool.HAND -> CanvasCopy.Hand
    }

private const val DRAWING_DOCK_ARGB = 0xFF202022
private const val DRAWING_DOCK_BORDER_ARGB = 0xFF38383A
private const val DRAWING_DOCK_HANDLE_ARGB = 0xFF444446
private const val DOCK_ACTION_BACKGROUND_ARGB = 0xFF3B3B3D
private const val DISABLED_DOCK_ACTION_ARGB = 0xFF67676A
private const val DISABLED_INSTRUMENT_ALPHA = 0.35f
