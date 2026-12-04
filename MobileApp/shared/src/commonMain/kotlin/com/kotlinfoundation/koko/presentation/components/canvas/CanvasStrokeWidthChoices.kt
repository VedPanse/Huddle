package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer

private val strokeWidths = listOf(1.0, 3.0, 8.0, 16.0, 32.0)

/** Circle diameters show the base stroke width; the slider still allows intermediate values. */
@Composable
internal fun CanvasStrokeWidthChoices(
    width: Double,
    onWidth: (Double) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val label = canvasText(CanvasCopy.Width)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        strokeWidths.forEach { option ->
            val selected = width == option
            val ink = if (selected) Color.Black else Color.White
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (selected) Color.White.copy(alpha = if (enabled) 1f else 0.35f) else Color.Transparent)
                    .huddlePointer(enabled)
                    .selectable(selected, enabled = enabled, role = Role.RadioButton) { onWidth(option) }
                    .semantics { contentDescription = "$label: ${option.toInt()}" }
                    .testTag("canvas-stroke-width-${option.toInt()}"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(option.dp)
                        .background(ink.copy(alpha = if (enabled) 1f else 0.35f), CircleShape)
                        .testTag("canvas-stroke-width-sample-${option.toInt()}"),
                )
            }
        }
    }
}
