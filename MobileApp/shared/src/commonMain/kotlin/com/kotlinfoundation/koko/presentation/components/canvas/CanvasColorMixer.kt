package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.HuddleFontFamily
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_blue_channel
import com.kotlinfoundation.koko.generated.resources.canvas_custom_color
import com.kotlinfoundation.koko.generated.resources.canvas_green_channel
import com.kotlinfoundation.koko.generated.resources.canvas_red_channel
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** Keeps drag previews local until Done, so one color choice produces one shared edit. */
@Composable
internal fun CanvasColorMixer(
    initial: Long,
    onDismiss: () -> Unit,
    onChoose: (Long) -> Unit,
) {
    var color by remember(initial) { mutableStateOf(Color(initial)) }
    var marker by remember(initial) { mutableStateOf<Offset?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(MIXER_BACKGROUND_ARGB),
        titleContentColor = Color.White,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(24.dp).background(color, CircleShape))
                Text(stringResource(Res.string.canvas_custom_color), style = MaterialTheme.typography.titleMedium)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                ColorSpectrum(marker) { unit ->
                    marker = unit
                    val lightness = 1f - unit.y
                    color = Color.hsl(unit.x * HUE_RANGE, 1f, lightness)
                }
                val change: (Color) -> Unit = {
                    marker = null
                    color = it
                }
                ChannelSlider(stringResource(Res.string.canvas_red_channel), color.red) { change(color.copy(red = it)) }
                ChannelSlider(stringResource(Res.string.canvas_green_channel), color.green) { change(color.copy(green = it)) }
                ChannelSlider(stringResource(Res.string.canvas_blue_channel), color.blue) { change(color.copy(blue = it)) }
            }
        },
        confirmButton = {
            CanvasButton(canvasText(CanvasCopy.Done), { onChoose(color.toArgb().toUInt().toLong()) }, strong = true)
        },
        dismissButton = { CanvasButton(canvasText(CanvasCopy.Cancel), onDismiss) },
    )
}

@Composable
private fun ColorSpectrum(
    marker: Offset?,
    onChange: (Offset) -> Unit,
) {
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(126.dp)
            .clip(RoundedCornerShape(12.dp))
            .huddlePointer()
            .testTag("canvas-color-spectrum")
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()

                    fun choose(position: Offset) {
                        onChange(
                            Offset(
                                (position.x / size.width).coerceIn(0f, 1f),
                                (position.y / size.height).coerceIn(0f, 1f),
                            ),
                        )
                    }
                    down.consume()
                    choose(down.position)
                    do {
                        val event = awaitPointerEvent()
                        val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                        pointer.consume()
                        choose(pointer.position)
                    } while (pointer.pressed)
                }
            },
    ) {
        drawRect(Brush.horizontalGradient(spectrumColors))
        drawRect(
            Brush.verticalGradient(
                0f to Color.White,
                MIXER_GRADIENT_MIDPOINT to Color.White.copy(alpha = 0f),
                MIXER_GRADIENT_MIDPOINT to Color.Transparent,
                1f to Color.Black,
            ),
        )
        marker?.let {
            val at = Offset(it.x * size.width, it.y * size.height)
            drawCircle(Color.Black, 8.dp.toPx(), at, style = Stroke(3.dp.toPx()))
            drawCircle(Color.White, 8.dp.toPx(), at, style = Stroke(2.dp.toPx()))
        }
    }
}

@Composable
private fun ChannelSlider(
    label: String,
    value: Float,
    onChange: (Float) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(CHANNEL_LABEL_WEIGHT))
        Slider(
            value,
            { onChange((it * CHANNEL_MAX).roundToInt() / CHANNEL_MAX) },
            modifier = Modifier.weight(2f).huddlePointer().semantics { contentDescription = label },
            colors =
                SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.LightGray,
                    inactiveTrackColor = Color.DarkGray,
                ),
        )
        Text(
            (value * CHANNEL_MAX).roundToInt().toString().padStart(CHANNEL_DIGIT_COUNT),
            modifier = Modifier.padding(start = 8.dp),
            color = Color.White,
            fontFamily = HuddleFontFamily,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

private const val HUE_RANGE = 360f
private const val CHANNEL_MAX = 255f

private const val MIXER_BACKGROUND_ARGB = 0xFF242426
private const val MIXER_GRADIENT_MIDPOINT = 0.5f
private const val CHANNEL_LABEL_WEIGHT = 0.85f
private const val CHANNEL_DIGIT_COUNT = 3
