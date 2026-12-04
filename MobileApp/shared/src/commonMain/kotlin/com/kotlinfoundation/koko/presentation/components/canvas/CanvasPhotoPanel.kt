package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_menu_filters
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import org.jetbrains.compose.resources.stringResource

/** Photo controls emit private previews and explicit commit boundaries; pixels and transport stay outside the UI. */
@Composable
internal fun CanvasPhotoPanel(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    val photo = state.selectedElements.singleOrNull()?.content as? CanvasContent.Photo ?: return
    val adjustments = state.selectedPhotoAdjustments ?: photo.adjustments
    val enabled = editablePhoto(state) != null
    var showFilters by remember(photo.assetId) { mutableStateOf(false) }
    PhotoAdjustmentSlider(
        copy = CanvasCopy.PhotoBrightness,
        value = adjustments.brightness,
        range = -1f..1f,
        enabled = enabled,
        onValue = { onEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed(adjustments.copy(brightness = it))) },
        onFinished = { onEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished) },
    )
    PhotoAdjustmentSlider(
        copy = CanvasCopy.PhotoContrast,
        value = adjustments.contrast,
        range = 0f..2f,
        enabled = enabled,
        onValue = { onEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed(adjustments.copy(contrast = it))) },
        onFinished = { onEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished) },
    )
    PhotoAdjustmentSlider(
        copy = CanvasCopy.PhotoSaturation,
        value = adjustments.saturation,
        range = 0f..2f,
        enabled = enabled,
        onValue = { onEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed(adjustments.copy(saturation = it))) },
        onFinished = { onEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished) },
    )
    PhotoAdjustmentSlider(
        copy = CanvasCopy.PhotoWarmth,
        value = adjustments.warmth,
        range = -1f..1f,
        enabled = enabled,
        onValue = { onEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentsPreviewed(adjustments.copy(warmth = it))) },
        onFinished = { onEvent(CanvasWorkspaceUiEvent.PhotoAdjustmentFinished) },
    )
    CanvasMenuDivider()
    CanvasMenuRow(
        stringResource(Res.string.canvas_menu_filters),
        CanvasChromeIcon.PHOTO,
        { showFilters = !showFilters },
        modifier = Modifier.testTag("canvas-photo-filters"),
        trailing = !showFilters,
    )
    if (showFilters) CanvasPhotoFilters(state.shared.assets[photo.assetId], adjustments, enabled, onEvent)
    CanvasMenuRow(
        canvasText(CanvasCopy.PhotoReset),
        CanvasChromeIcon.UNDO,
        { onEvent(CanvasWorkspaceUiEvent.ResetPhotoAdjustments) },
        Modifier.fillMaxWidth().testTag("canvas-photo-reset"),
        enabled = enabled && adjustments != CanvasPhotoAdjustments(),
    )
}

@Composable
private fun CanvasPhotoFilters(
    bytes: ByteArray?,
    adjustments: CanvasPhotoAdjustments,
    enabled: Boolean,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        maxItemsInEachRow = 3,
    ) {
        CanvasPhotoFilter.entries.forEach { filter ->
            PhotoFilterChoice(bytes, adjustments, filter, enabled, onEvent)
        }
    }
}

@Composable
private fun PhotoFilterChoice(
    bytes: ByteArray?,
    adjustments: CanvasPhotoAdjustments,
    filter: CanvasPhotoFilter,
    enabled: Boolean,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    val label = canvasText(filter.copy())
    val selected = adjustments.filter == filter
    val colorFilter = remember(adjustments, filter) { canvasPhotoColorFilter(adjustments.copy(filter = filter)) }
    Column(
        Modifier
            .width(90.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(if (selected) HuddleStyle.colors.accent.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.025f))
            .border(
                1.dp,
                if (selected) HuddleStyle.colors.accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(13.dp),
            ).selectable(selected, enabled, Role.RadioButton) { onEvent(CanvasWorkspaceUiEvent.PhotoFilterSelected(filter)) }
            .huddlePointer(enabled)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .testTag("canvas-photo-filter-${filter.name.lowercase()}")
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val imageModifier = Modifier.fillMaxWidth().height(45.dp).clip(RoundedCornerShape(8.dp))
        if (bytes == null) {
            Box(imageModifier.background(HuddleStyle.colors.line))
        } else {
            AsyncImage(bytes, null, imageModifier, colorFilter = colorFilter, contentScale = ContentScale.Crop)
        }
        Text(
            label,
            color = if (selected) HuddleStyle.colors.accent else HuddleStyle.colors.ink,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun PhotoAdjustmentSlider(
    copy: CanvasCopy,
    value: Double,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValue: (Double) -> Unit,
    onFinished: () -> Unit,
) {
    val label = canvasText(copy)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = HuddleStyle.colors.ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Slider(
            value.toFloat(),
            { onValue(it.toDouble()) },
            modifier = Modifier.weight(PHOTO_ADJUSTMENT_SLIDER_WEIGHT).huddlePointer(enabled).semantics { contentDescription = label },
            enabled = enabled,
            valueRange = range,
            onValueChangeFinished = onFinished,
            colors = SliderDefaults.colors(thumbColor = HuddleStyle.colors.ink, activeTrackColor = HuddleStyle.colors.accent),
        )
    }
}

private fun CanvasPhotoFilter.copy(): CanvasCopy =
    when (this) {
        CanvasPhotoFilter.ORIGINAL -> CanvasCopy.PhotoOriginal
        CanvasPhotoFilter.MONO -> CanvasCopy.PhotoMono
        CanvasPhotoFilter.SEPIA -> CanvasCopy.PhotoSepia
        CanvasPhotoFilter.VIVID -> CanvasCopy.PhotoVivid
        CanvasPhotoFilter.COOL -> CanvasCopy.PhotoCool
        CanvasPhotoFilter.WARM -> CanvasCopy.PhotoWarm
    }

private const val PHOTO_ADJUSTMENT_SLIDER_WEIGHT = 1.3f
