package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasEditAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

@Composable
internal fun CanvasSelectionTools(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
) {
    val selected = state.selectedElements
    val locked = selected.any { state.shared.leases[it.id]?.let { owner -> owner != state.shared.userId } ?: false }
    CanvasInspector(
        Modifier.width(if (compact) 360.dp else 292.dp).heightIn(max = if (compact) 240.dp else 540.dp).testTag("canvas-context"),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                canvasText(CanvasCopy.SelectionCount, selected.size),
                color = HuddleStyle.colors.muted,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.weight(1f),
            )
            CanvasChromeIconButton(
                CanvasChromeIcon.CLOSE,
                canvasText(CanvasCopy.ClearSelection),
                { onEvent(CanvasWorkspaceUiEvent.Escape) },
            )
        }
        if (locked) Text(canvasText(CanvasCopy.SelectionLocked), color = HuddlePalette.honey, style = MaterialTheme.typography.bodySmall)
        CanvasSelectedContent(state, selected, onEvent)
        if (state.canEdit && state.shared.isConnected && !locked) {
            CanvasSelectionActions(state, selected, onEvent)
        }
    }
}

@Composable
private fun SelectionButton(
    copy: CanvasCopy,
    action: CanvasEditAction,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    CanvasButton(canvasText(copy), { onEvent(CanvasWorkspaceUiEvent.EditSelection(action)) })
}

private const val MAX_FONT_SLIDER_SIZE = 120f
private const val MIN_FONT_SLIDER_SIZE = 8f

@Composable
private fun CanvasSelectedContent(
    state: CanvasWorkspaceUiState,
    selected: List<CanvasElement>,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    selected.singleOrNull()?.let { element ->
        when (val content = element.content) {
            is CanvasContent.Widget -> {
                CanvasWidgetContent(element, content.widget, state, onEvent)
            }

            is CanvasContent.FileCard -> {
                Text(
                    content.name,
                    color = HuddleStyle.colors.ink,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                CanvasButton(
                    canvasText(CanvasCopy.Download),
                    { onEvent(CanvasWorkspaceUiEvent.DownloadAsset(content.assetId, content.name)) },
                )
            }

            is CanvasContent.Activity -> {
                CanvasButton(
                    canvasText(CanvasCopy.GameWatch),
                    { onEvent(CanvasWorkspaceUiEvent.FocusGame(content.activityId)) },
                    enabled =
                        state.shared.games.any {
                            it.id ==
                                content.activityId
                        },
                )
            }

            is CanvasContent.Photo -> {
                CanvasButton(
                    canvasText(CanvasCopy.PhotoAdjustments),
                    { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PHOTO)) },
                    Modifier.fillMaxWidth().testTag("canvas-photo-adjust"),
                    enabled = editablePhoto(state) != null,
                )
            }

            else -> {}
        }
    }
}

@Composable
private fun CanvasSelectionActions(
    state: CanvasWorkspaceUiState,
    selected: List<CanvasElement>,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (
            selected.singleOrNull()?.content.let {
                it is CanvasContent.Text || it is CanvasContent.Note || it is CanvasContent.Frame
            }
        ) {
            CanvasButton(canvasText(CanvasCopy.Edit), { onEvent(CanvasWorkspaceUiEvent.EditSelectedText) })
        }
        SelectionButton(CanvasCopy.Duplicate, CanvasEditAction.DUPLICATE, onEvent)
        SelectionButton(CanvasCopy.Delete, CanvasEditAction.DELETE, onEvent)
        if (selected.size > 1) SelectionButton(CanvasCopy.Group, CanvasEditAction.GROUP, onEvent)
        if (selected.any { it.groupId != null }) SelectionButton(CanvasCopy.Ungroup, CanvasEditAction.UNGROUP, onEvent)
        SelectionButton(CanvasCopy.Grow, CanvasEditAction.GROW, onEvent)
        SelectionButton(CanvasCopy.Shrink, CanvasEditAction.SHRINK, onEvent)
        SelectionButton(CanvasCopy.RotateLeft, CanvasEditAction.ROTATE_LEFT, onEvent)
        SelectionButton(CanvasCopy.RotateRight, CanvasEditAction.ROTATE_RIGHT, onEvent)
        SelectionButton(CanvasCopy.Front, CanvasEditAction.FRONT, onEvent)
        SelectionButton(CanvasCopy.Back, CanvasEditAction.BACK, onEvent)
        if (selected.any { it.content is CanvasContent.Photo }) {
            SelectionButton(CanvasCopy.Crop, CanvasEditAction.CROP_SQUARE, onEvent)
            SelectionButton(CanvasCopy.CropReset, CanvasEditAction.CROP_RESET, onEvent)
        }
    }
    CanvasColors(state, onEvent)
    (selected.singleOrNull()?.content as? CanvasContent.Text)?.let { text ->
        Text(canvasText(CanvasCopy.Font), color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall)
        Slider(
            text.fontSize.toFloat().coerceIn(MIN_FONT_SLIDER_SIZE, MAX_FONT_SLIDER_SIZE),
            { onEvent(CanvasWorkspaceUiEvent.FontSizeChanged(it.toDouble())) },
            valueRange =
                MIN_FONT_SLIDER_SIZE..MAX_FONT_SLIDER_SIZE,
            modifier = Modifier.huddlePointer(),
        )
    }
}
