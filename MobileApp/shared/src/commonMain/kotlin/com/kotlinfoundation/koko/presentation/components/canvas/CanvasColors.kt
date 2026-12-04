package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_custom_color
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import org.jetbrains.compose.resources.stringResource

private val traySwatches = listOf(0xFFFFFFFF, 0xFF007AFF, 0xFF2CAE48, 0xFFDAAD00, 0xFFDC132D)
private val presets = listOf(0xFFF2F1EB, 0xFFA9F4C5, 0xFF93ACFF, 0xFFFF8E91, 0xFFF7D28C, 0xFF080D0B)
internal val spectrumColors = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)

/** Compact tray swatch. The spectrum rim opens the mixer directly. */
@Composable
internal fun CanvasTrayColor(
    argb: Long,
    enabled: Boolean,
    onChoose: (Long) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.canvas_custom_color)
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button) { open = true }
            .huddlePointer(enabled)
            .testTag("canvas-dock-color")
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(29.dp)
                .border(2.5.dp, Brush.sweepGradient(spectrumColors), CircleShape)
                .padding(5.dp)
                .background(Color(argb), CircleShape),
        )
    }
    if (open && enabled) {
        CanvasColorMixer(argb, onDismiss = { open = false }) { color ->
            open = false
            onChoose(color)
        }
    }
}

@Composable
internal fun CanvasColors(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean = false,
    stacked: Boolean = false,
) {
    val initial = if (compact) selectedColor(state) ?: state.colorArgb else state.colorArgb
    val editable = state.canEdit && state.shared.isConnected
    var mixing by remember(state.selection) { mutableStateOf(false) }
    val label = canvasText(CanvasCopy.Color)
    val swatches = if (stacked) traySwatches else presets
    val colors = swatches + listOf(null)
    val rows = if (stacked) colors.chunked(3) else listOf(colors)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { row ->
            Row(
                if (stacked) Modifier else Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                row.forEach { color ->
                    val custom = color == null
                    val chosen = if (custom) initial !in swatches else color == initial
                    val name = swatchName(color, label)
                    val target = if (stacked) Modifier.size(37.dp) else Modifier.weight(1f).height(44.dp)
                    ColorSwatch(color, chosen, name, target, editable) {
                        if (color == null) mixing = true else onEvent(CanvasWorkspaceUiEvent.ColorSelected(color))
                    }
                }
            }
        }
    }
    if (mixing && editable) {
        CanvasColorMixer(initial, onDismiss = { mixing = false }) { argb ->
            mixing = false
            onEvent(CanvasWorkspaceUiEvent.ColorSelected(argb))
        }
    }
}

private fun selectedColor(state: CanvasWorkspaceUiState): Long? =
    when (val content = state.selectedElements.singleOrNull()?.content) {
        is CanvasContent.Ink -> content.colorArgb
        is CanvasContent.Text -> content.colorArgb
        is CanvasContent.Note -> content.colorArgb
        is CanvasContent.Shape -> content.strokeArgb
        else -> null
    }

@Composable
internal fun ColorSwatch(
    argb: Long?,
    chosen: Boolean,
    label: String,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .huddlePointer(enabled)
            .semantics {
                contentDescription = label
                selected = chosen
            },
        contentAlignment = Alignment.Center,
    ) {
        val ring = if (chosen) Modifier.border(2.dp, Color.White, CircleShape) else Modifier
        val fill =
            if (argb == null) {
                Modifier.background(Brush.sweepGradient(spectrumColors))
            } else {
                Modifier.background(Color(argb))
            }
        Box(
            Modifier
                .size(35.dp)
                .then(ring)
                .padding(4.dp)
                .clip(CircleShape)
                .then(fill)
                .border(0.5.dp, Color.White.copy(alpha = 0.28f), CircleShape),
        )
    }
}

@Composable
private fun swatchName(
    color: Long?,
    label: String,
): String =
    if (color == null) {
        stringResource(Res.string.canvas_custom_color)
    } else {
        "$label #${color.toString(HEX_RADIX).takeLast(RGB_HEX_DIGITS)}"
    }

private const val HEX_RADIX = 16
private const val RGB_HEX_DIGITS = 6
