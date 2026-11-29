package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalOrb
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasEditAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasExportScope
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTemplate
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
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
        if (locked) Text(canvasText(CanvasCopy.SelectionLocked), color = Color(0xFFF7D28C), style = MaterialTheme.typography.bodySmall)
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

                else -> {}
            }
        }
        if (state.canEdit && state.shared.isConnected && !locked) {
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
                    text.fontSize.toFloat().coerceIn(8f, 120f),
                    { onEvent(CanvasWorkspaceUiEvent.FontSizeChanged(it.toDouble())) },
                    valueRange =
                        8f..120f,
                    modifier = Modifier.huddlePointer(),
                )
            }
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
