package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_eraser_diameter
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasEraserSize
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import org.jetbrains.compose.resources.stringResource

/** An anchored eraser inspector that keeps mode and footprint available together. */
@Composable
internal fun CanvasEraserPicker(
    mode: CanvasTool,
    size: CanvasEraserSize,
    onMode: (CanvasTool) -> Unit,
    onSize: (CanvasEraserSize) -> Unit,
    onDismiss: () -> Unit,
) {
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    Popup(
        popupPositionProvider = remember(gap) { AboveEraserPosition(gap) },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        EraserControls(
            mode,
            size,
            onMode,
            onSize,
            Modifier
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    if (event.key == Key.Escape && event.type == KeyEventType.KeyDown) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                }.focusable(),
        )
    }
}

@Composable
private fun EraserControls(
    mode: CanvasTool,
    size: CanvasEraserSize,
    onMode: (CanvasTool) -> Unit,
    onSize: (CanvasEraserSize) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier
            .width(320.dp)
            .clip(shape)
            .background(Color(ERASER_PICKER_ARGB))
            .border(1.dp, Color.White.copy(alpha = 0.1f), shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .selectableGroup()
                .background(Color(ERASER_MODE_TRACK_ARGB), CircleShape)
                .padding(2.dp),
        ) {
            for (tool in listOf(CanvasTool.PIXEL_ERASER, CanvasTool.ERASER)) {
                val selected = mode == tool
                Box(
                    Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(if (selected) Color(SELECTED_ERASER_MODE_ARGB) else Color.Transparent)
                        .huddlePointer()
                        .selectable(selected, role = Role.RadioButton) { onMode(tool) }
                        .testTag("canvas-eraser-mode-${tool.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    val label = if (tool == CanvasTool.PIXEL_ERASER) CanvasCopy.PixelEraser else CanvasCopy.ObjectEraser
                    Text(canvasText(label), color = Color.White, fontSize = 14.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
            CanvasEraserSize.entries.forEach { option ->
                SizeRing(option, selected = size == option, onClick = { onSize(option) })
            }
        }
    }
}

@Composable
private fun SizeRing(
    option: CanvasEraserSize,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val label = stringResource(Res.string.canvas_eraser_diameter, option.radiusDp * 2)
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) Color.White else Color.Transparent)
            .huddlePointer()
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag("canvas-eraser-size-${option.name.lowercase()}"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size((option.radiusDp + ERASER_PREVIEW_DIAMETER_PADDING_DP).dp)
                .border(2.dp, if (selected) Color.Black else Color(UNSELECTED_ERASER_PREVIEW_ARGB), CircleShape),
        )
    }
}

private class AboveEraserPosition(
    private val gap: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val availableX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val availableY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(
            (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, availableX),
            (anchorBounds.top - popupContentSize.height - gap).coerceIn(0, availableY),
        )
    }
}

@Preview(device = "spec:width=340dp,height=140dp,dpi=320")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun EraserControlsPreview() {
    Box(Modifier.background(Color.Black).padding(8.dp)) {
        EraserControls(CanvasTool.PIXEL_ERASER, CanvasEraserSize.SMALL, {}, {})
    }
}

private const val ERASER_PICKER_ARGB = 0xFF222225
private const val ERASER_MODE_TRACK_ARGB = 0xFF353538
private const val SELECTED_ERASER_MODE_ARGB = 0xFF66666A
private const val ERASER_PREVIEW_DIAMETER_PADDING_DP = 6
private const val UNSELECTED_ERASER_PREVIEW_ARGB = 0xFF858588
