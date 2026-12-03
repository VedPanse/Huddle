package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    val editable = state.canEdit && state.shared.isConnected && !locked
    var section by remember(state.selection) { mutableStateOf<SelectionSection?>(null) }
    CanvasGlassSurface(
        Modifier.width(276.dp).heightIn(max = if (compact) 336.dp else 520.dp).testTag("canvas-context"),
        cornerRadius = 16.dp,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp)) {
            if (section != null && editable) {
                val current = requireNotNull(section)
                CanvasMenuRow(canvasText(current.title), CanvasChromeIcon.BACK, { section = null })
                CanvasMenuDivider()
                SelectionSubmenu(current, selected, onEvent)
            } else {
                if (selected.size > 1 || !editable) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            canvasText(CanvasCopy.SelectionCount, selected.size),
                            color = HuddleStyle.colors.muted,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                        )
                        CanvasChromeIconButton(CanvasChromeIcon.CLOSE, canvasText(CanvasCopy.ClearSelection), {
                            onEvent(CanvasWorkspaceUiEvent.Escape)
                        })
                    }
                }
                if (locked) {
                    Text(canvasText(CanvasCopy.SelectionLocked), color = HuddlePalette.honey, style = MaterialTheme.typography.bodySmall)
                }
                CanvasSelectedContent(state, selected, onEvent)
                if (editable) {
                    CanvasSelectionActions(state, selected, onEvent) { section = it }
                }
            }
        }
    }
}

private enum class SelectionSection(val title: CanvasCopy, val icon: CanvasChromeIcon) {
    SIZE(CanvasCopy.Size, CanvasChromeIcon.RESIZE),
    ROTATE(CanvasCopy.Rotate, CanvasChromeIcon.ROTATE),
    ARRANGE(CanvasCopy.Arrange, CanvasChromeIcon.LAYERS),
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
    open: (SelectionSection) -> Unit,
) {
    if (selected.singleOrNull()?.content.let { it is CanvasContent.Text || it is CanvasContent.Note || it is CanvasContent.Frame }) {
        CanvasMenuRow(canvasText(CanvasCopy.Edit), CanvasChromeIcon.TEXT, { onEvent(CanvasWorkspaceUiEvent.EditSelectedText) })
    }
    CanvasMenuRow(canvasText(CanvasCopy.Duplicate), CanvasChromeIcon.DUPLICATE, {
        onEvent(CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.DUPLICATE))
    })
    SelectionSection.entries.forEach { section ->
        CanvasMenuRow(canvasText(section.title), section.icon, { open(section) }, trailing = true)
    }
    CanvasMenuDivider()
    CanvasColors(state, onEvent, compact = true)
    CanvasMenuDivider()
    CanvasMenuRow(canvasText(CanvasCopy.Delete), CanvasChromeIcon.DELETE, {
        onEvent(CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.DELETE))
    }, destructive = true)
}

@Composable
private fun SelectionSubmenu(
    section: SelectionSection,
    selected: List<CanvasElement>,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    val commands = when (section) {
        SelectionSection.SIZE -> buildList {
            add(CanvasCopy.Grow to CanvasEditAction.GROW)
            add(CanvasCopy.Shrink to CanvasEditAction.SHRINK)
            if (selected.any { it.content is CanvasContent.Photo }) {
                add(CanvasCopy.Crop to CanvasEditAction.CROP_SQUARE)
                add(CanvasCopy.CropReset to CanvasEditAction.CROP_RESET)
            }
        }
        SelectionSection.ROTATE -> listOf(CanvasCopy.RotateLeft to CanvasEditAction.ROTATE_LEFT, CanvasCopy.RotateRight to CanvasEditAction.ROTATE_RIGHT)
        SelectionSection.ARRANGE -> buildList {
            add(CanvasCopy.Front to CanvasEditAction.FRONT)
            add(CanvasCopy.Back to CanvasEditAction.BACK)
            if (selected.size > 1) add(CanvasCopy.Group to CanvasEditAction.GROUP)
            if (selected.any { it.groupId != null }) add(CanvasCopy.Ungroup to CanvasEditAction.UNGROUP)
        }
    }
    commands.forEach { (label, action) ->
        CanvasMenuRow(canvasText(label), section.icon, { onEvent(CanvasWorkspaceUiEvent.EditSelection(action)) })
    }
    if (section == SelectionSection.SIZE) {
        (selected.singleOrNull()?.content as? CanvasContent.Text)?.let { text ->
            val label = canvasText(CanvasCopy.Font)
            Text(label, color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall)
            Slider(
                text.fontSize.toFloat().coerceIn(MIN_FONT_SLIDER_SIZE, MAX_FONT_SLIDER_SIZE),
                { onEvent(CanvasWorkspaceUiEvent.FontSizeChanged(it.toDouble())) },
                valueRange = MIN_FONT_SLIDER_SIZE..MAX_FONT_SLIDER_SIZE,
                modifier = Modifier.huddlePointer().semantics { contentDescription = label },
            )
        }
    }
}
