package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalIcon
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalOrb
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalVectorIcon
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
internal fun CanvasWorkspaceDock(state: CanvasWorkspaceUiState, onEvent: (CanvasWorkspaceUiEvent) -> Unit, compact: Boolean) {
    Row(
        Modifier.testTag("canvas-dock").clip(RoundedCornerShape(22.dp)).background(Color(0xF2111718)).border(1.dp, Color(0xFF293234), RoundedCornerShape(22.dp)).padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 6.dp),
    ) {
        DockButton(CanvasCopy.Draw, OrbitalIcon.Pen, state.tool in listOf(CanvasTool.DRAW, CanvasTool.HIGHLIGHTER, CanvasTool.ERASER), state.canEdit) {
            if (state.tool == CanvasTool.DRAW) onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.DRAW)) else onEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.DRAW))
        }
        DockButton(CanvasCopy.Select, OrbitalIcon.Pointer, state.tool == CanvasTool.SELECT, true) { onEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.SELECT)) }
        DockButton(CanvasCopy.Hand, OrbitalIcon.Move, state.tool == CanvasTool.HAND || state.spacePressed, true) { onEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.HAND)) }
        DockButton(CanvasCopy.Add, OrbitalIcon.Layers, state.panel == CanvasPanel.ADD, state.canEdit && state.activeGameId == null) { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.ADD)) }
        DockButton(CanvasCopy.Undo, OrbitalIcon.Undo, false, state.canUndo && state.canEdit) { onEvent(CanvasWorkspaceUiEvent.Undo) }
        DockButton(CanvasCopy.Redo, OrbitalIcon.Undo, false, state.canRedo && state.canEdit, mirror = true) { onEvent(CanvasWorkspaceUiEvent.Redo) }
    }
}

@Composable
private fun DockButton(copy: CanvasCopy, icon: OrbitalIcon, selected: Boolean, enabled: Boolean, mirror: Boolean = false, onClick: () -> Unit) {
    val label = canvasText(copy)
    Column(
        Modifier.width(52.dp).heightIn(min = 62.dp).clip(RoundedCornerShape(15.dp)).background(if (selected) Color(0xFF20352B) else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).huddlePointer(enabled).testTag("canvas-tool-${copy.name.lowercase()}")
            .semantics {
                contentDescription = label
                this.selected = selected
            }.padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        OrbitalVectorIcon(
            icon,
            modifier = Modifier.size(21.dp).graphicsLayer { scaleX = if (mirror) -1f else 1f },
            tint = if (!enabled) {
                Color(0xFF47564F)
            } else if (selected) {
                Color(0xFFA9F4C5)
            } else {
                HuddleStyle.colors.ink
            },
        )
        Text(
            label,
            color = if (!enabled) {
                Color(0xFF47564F)
            } else if (selected) {
                Color(0xFFA9F4C5)
            } else {
                HuddleStyle.colors.ink
            },
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
internal fun CanvasPeopleRow(state: CanvasWorkspaceUiState, onEvent: (CanvasWorkspaceUiEvent) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        state.shared.people.forEach { person ->
            Row(Modifier.clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button) { onEvent(CanvasWorkspaceUiEvent.JumpToPerson(person.id)) }.huddlePointer().padding(end = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                OrbitalOrb(Modifier.size(28.dp), color = person.orbColor, animateSmall = true)
                Text(person.name, color = if (person.id == state.shared.userId) Color(0xFFA9F4C5) else Color(0xFFA5B2AD), style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun CanvasSelectionTools(state: CanvasWorkspaceUiState, onEvent: (CanvasWorkspaceUiEvent) -> Unit, compact: Boolean) {
    val selected = state.selectedElements
    val locked = selected.any { state.shared.leases[it.id]?.let { owner -> owner != state.shared.userId } ?: false }
    CanvasCard(Modifier.width(if (compact) 340.dp else 292.dp).heightIn(max = if (compact) 206.dp else 540.dp).verticalScroll(rememberScrollState()).testTag("canvas-context")) {
        Text(canvasText(CanvasCopy.SelectionCount, selected.size), color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall)
        if (locked) Text(canvasText(CanvasCopy.SelectionLocked), color = Color(0xFFF7D28C), style = MaterialTheme.typography.bodySmall)
        selected.singleOrNull()?.let { element ->
            when (val content = element.content) {
                is CanvasContent.Widget -> CanvasWidgetContent(element, content.widget, state, onEvent)

                is CanvasContent.FileCard -> {
                    Text(content.name, color = HuddleStyle.colors.ink, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    CanvasButton(canvasText(CanvasCopy.Download), { onEvent(CanvasWorkspaceUiEvent.DownloadAsset(content.assetId, content.name)) })
                }

                is CanvasContent.Activity -> CanvasButton(canvasText(CanvasCopy.GameWatch), { onEvent(CanvasWorkspaceUiEvent.FocusGame(content.activityId)) }, enabled = state.shared.games.any { it.id == content.activityId })

                else -> Unit
            }
        }
        if (state.canEdit && !locked) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (selected.singleOrNull()?.content.let { it is CanvasContent.Text || it is CanvasContent.Note || it is CanvasContent.Frame }) CanvasButton(canvasText(CanvasCopy.Edit), { onEvent(CanvasWorkspaceUiEvent.EditSelectedText) })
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
                Slider(text.fontSize.toFloat().coerceIn(8f, 120f), { onEvent(CanvasWorkspaceUiEvent.FontSizeChanged(it.toDouble())) }, valueRange = 8f..120f, modifier = Modifier.huddlePointer())
            }
        }
    }
}

@Composable
private fun SelectionButton(copy: CanvasCopy, action: CanvasEditAction, onEvent: (CanvasWorkspaceUiEvent) -> Unit) {
    CanvasButton(canvasText(copy), { onEvent(CanvasWorkspaceUiEvent.EditSelection(action)) })
}

@Composable
internal fun BoxScope.CanvasWorkspacePanels(state: CanvasWorkspaceUiState, onEvent: (CanvasWorkspaceUiEvent) -> Unit, compact: Boolean) {
    if (state.panel != CanvasPanel.NONE) {
        CanvasCard(
            Modifier.align(if (compact) Alignment.BottomCenter else Alignment.TopEnd).padding(start = 14.dp, end = 14.dp, top = 80.dp, bottom = if (compact) 132.dp else 24.dp)
                .width(if (compact) 360.dp else 350.dp).heightIn(max = if (compact) 430.dp else 600.dp).verticalScroll(rememberScrollState()).testTag("canvas-panel"),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    canvasText(
                        when (state.panel) {
                            CanvasPanel.DRAW -> CanvasCopy.Draw
                            CanvasPanel.ADD -> CanvasCopy.Add
                            CanvasPanel.PEOPLE -> CanvasCopy.People
                            CanvasPanel.EXPORT -> CanvasCopy.Export
                            CanvasPanel.REPLAY -> CanvasCopy.Replay
                            else -> CanvasCopy.More
                        },
                    ),
                    color = HuddleStyle.colors.ink,
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.weight(1f))
                CanvasButton(canvasText(CanvasCopy.Close), { onEvent(CanvasWorkspaceUiEvent.PanelSelected(state.panel)) })
            }
            when (state.panel) {
                CanvasPanel.DRAW -> DrawPanel(state, onEvent)

                CanvasPanel.ADD -> AddPanel(state, onEvent)

                CanvasPanel.PEOPLE -> PeoplePanel(state, onEvent)

                CanvasPanel.EXPORT -> {
                    CanvasButton(canvasText(CanvasCopy.ExportView), { onEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.VIEWPORT)) }, Modifier.fillMaxWidth())
                    CanvasButton(canvasText(CanvasCopy.ExportSelection), { onEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.SELECTION)) }, Modifier.fillMaxWidth(), enabled = state.selection.isNotEmpty())
                    CanvasButton(canvasText(CanvasCopy.ExportAll), { onEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.ALL)) }, Modifier.fillMaxWidth(), enabled = state.elements.isNotEmpty())
                }

                CanvasPanel.MORE -> {
                    CanvasButton(canvasText(CanvasCopy.Replay), { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.REPLAY)) }, Modifier.fillMaxWidth(), enabled = (state.shared.replay?.frameCount ?: 0) > 1)
                    CanvasButton(canvasText(CanvasCopy.Fit), { onEvent(CanvasWorkspaceUiEvent.FitContent) }, Modifier.fillMaxWidth())
                    CanvasButton(canvasText(CanvasCopy.SaveDraft), { onEvent(CanvasWorkspaceUiEvent.SavePrivateDraft) }, Modifier.fillMaxWidth())
                    CanvasButton(canvasText(CanvasCopy.History), { onEvent(CanvasWorkspaceUiEvent.OpenHistory) }, Modifier.fillMaxWidth())
                    if (state.shared.isHost && state.activeGameId == null) CanvasButton(canvasText(CanvasCopy.Clear), { onEvent(CanvasWorkspaceUiEvent.RequestClear) }, Modifier.fillMaxWidth(), enabled = state.canEdit)
                    CanvasButton(canvasText(CanvasCopy.Leave), { onEvent(CanvasWorkspaceUiEvent.Leave) }, Modifier.fillMaxWidth())
                }

                CanvasPanel.REPLAY -> {
                    val replay = state.shared.replay
                    if (replay != null) {
                        Text(canvasText(CanvasCopy.ReplayPosition, (state.replayIndex ?: 0) + 1, replay.frameCount), color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall)
                        Slider((state.replayIndex ?: 0).toFloat(), { onEvent(CanvasWorkspaceUiEvent.ReplayPositionChanged(it.toInt())) }, valueRange = 0f..(replay.frameCount - 1).coerceAtLeast(1).toFloat(), steps = (replay.frameCount - 2).coerceAtLeast(0), modifier = Modifier.huddlePointer().testTag("canvas-replay-slider"))
                    }
                    CanvasButton(canvasText(CanvasCopy.ReplayExit), { onEvent(CanvasWorkspaceUiEvent.ReplayPositionChanged(null)) }, strong = true)
                }

                CanvasPanel.NONE -> Unit
            }
        }
    }
    if (state.clearRequested) {
        AlertDialog(
            onDismissRequest = { onEvent(CanvasWorkspaceUiEvent.DismissClear) },
            title = { Text(canvasText(CanvasCopy.ClearTitle)) },
            text = { Text(canvasText(CanvasCopy.ClearMessage)) },
            confirmButton = { CanvasButton(canvasText(CanvasCopy.Clear), { onEvent(CanvasWorkspaceUiEvent.ConfirmClear) }, Modifier.testTag("canvas-confirm-clear"), enabled = state.canEdit && state.shared.isHost && state.activeGameId == null, strong = true) },
            dismissButton = { CanvasButton(canvasText(CanvasCopy.Cancel), { onEvent(CanvasWorkspaceUiEvent.DismissClear) }) },
            containerColor = Color(0xFF111718),
        )
    }
    state.activeGame?.gallery?.firstOrNull { it.roundIndex == state.galleryRoundIndex }?.let { round ->
        AlertDialog(
            onDismissRequest = { onEvent(CanvasWorkspaceUiEvent.ShowGameGallery(null)) },
            title = { Text(round.word, style = MaterialTheme.typography.titleLarge) },
            text = { CanvasDocumentThumbnail(round.document, Modifier.fillMaxWidth().height(260.dp), state.shared.assets) },
            confirmButton = { CanvasButton(canvasText(CanvasCopy.Close), { onEvent(CanvasWorkspaceUiEvent.ShowGameGallery(null)) }) },
            containerColor = Color(0xFF111718),
        )
    }
    state.editor?.let { editor ->
        val title = canvasText(editor.kind.copy())
        AlertDialog(
            onDismissRequest = { onEvent(CanvasWorkspaceUiEvent.DismissEditor) },
            title = { Text(title, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val hint = when (editor.kind) {
                        CanvasAddKind.VOTE -> CanvasCopy.VoteHint
                        CanvasAddKind.NOTE -> CanvasCopy.NoteHint
                        CanvasAddKind.FRAME -> CanvasCopy.FrameHint
                        CanvasAddKind.STICKER -> CanvasCopy.StickerHint
                        else -> CanvasCopy.Write
                    }
                    Text(canvasText(hint), style = MaterialTheme.typography.bodySmall, color = HuddleStyle.colors.muted)
                    OutlinedTextField(editor.text, { onEvent(CanvasWorkspaceUiEvent.EditorTextChanged(it)) }, Modifier.fillMaxWidth().heightIn(min = 130.dp).testTag("canvas-text-input"), textStyle = MaterialTheme.typography.bodyMedium, maxLines = 8)
                }
            },
            confirmButton = { CanvasButton(canvasText(CanvasCopy.Save), { onEvent(CanvasWorkspaceUiEvent.SaveEditor) }, enabled = editor.text.isNotBlank() && (editor.kind != CanvasAddKind.VOTE || editor.text.lines().count { it.isNotBlank() } >= 3), strong = true) },
            dismissButton = { CanvasButton(canvasText(CanvasCopy.Cancel), { onEvent(CanvasWorkspaceUiEvent.DismissEditor) }) },
            containerColor = Color(0xFF111718),
        )
    }
}

@Composable
private fun DrawPanel(state: CanvasWorkspaceUiState, onEvent: (CanvasWorkspaceUiEvent) -> Unit) {
    Row {
        listOf(CanvasTool.DRAW to CanvasCopy.Pen, CanvasTool.HIGHLIGHTER to CanvasCopy.Highlighter, CanvasTool.ERASER to CanvasCopy.Eraser).forEach { (tool, copy) -> CanvasButton(canvasText(copy), { onEvent(CanvasWorkspaceUiEvent.ToolSelected(tool)) }, selected = state.tool == tool) }
    }
    CanvasColors(state, onEvent)
    val widthLabel = canvasText(CanvasCopy.Width)
    Text(widthLabel, color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall)
    Slider(state.strokeWidth.toFloat(), { onEvent(CanvasWorkspaceUiEvent.WidthSelected(it.toDouble())) }, valueRange = 1f..32f, modifier = Modifier.huddlePointer().semantics { contentDescription = widthLabel })
}

@Composable
private fun CanvasColors(state: CanvasWorkspaceUiState, onEvent: (CanvasWorkspaceUiEvent) -> Unit) {
    val label = canvasText(CanvasCopy.Color)
    Row(horizontalArrangement = Arrangement.spacedBy(11.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        listOf(0xFFF2F1EB, 0xFFA9F4C5, 0xFF93ACFF, 0xFFFF8E91, 0xFFF7D28C, 0xFF080D0B).forEach { color ->
            Box(
                Modifier.size(32.dp).border(if (state.colorArgb == color) 2.dp else 1.dp, if (state.colorArgb == color) Color.White else Color(0xFF49534E), CircleShape).padding(4.dp).clip(CircleShape).background(Color(color)).clickable(role = Role.Button) { onEvent(CanvasWorkspaceUiEvent.ColorSelected(color)) }.huddlePointer().semantics {
                    contentDescription = "$label #${color.toString(16).takeLast(6)}"
                    selected = state.colorArgb == color
                },
            )
        }
    }
}

@Composable
private fun AddPanel(state: CanvasWorkspaceUiState, onEvent: (CanvasWorkspaceUiEvent) -> Unit) {
    Text(canvasText(CanvasCopy.Templates), color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall)
    FlowRow {
        listOf(CanvasTemplate.DRAWING to CanvasCopy.TemplateDrawing, CanvasTemplate.PHOTO_ANNOTATION to CanvasCopy.TemplatePhoto, CanvasTemplate.IDEAS to CanvasCopy.TemplateIdeas).forEach { (template, copy) ->
            val title = canvasText(copy)
            val caption = canvasText(if (template == CanvasTemplate.DRAWING) CanvasCopy.TemplateCaption else CanvasCopy.TemplateNote)
            CanvasButton(title, { onEvent(CanvasWorkspaceUiEvent.AddTemplate(template, title, caption)) }, enabled = state.canEdit)
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CanvasAddKind.entries.forEach { kind ->
            CanvasButton(canvasText(kind.copy()), { onEvent(CanvasWorkspaceUiEvent.Add(kind)) }, enabled = state.canEdit && (kind != CanvasAddKind.DRAW_GUESS || state.shared.canStartGame))
        }
    }
}

@Composable
private fun PeoplePanel(state: CanvasWorkspaceUiState, onEvent: (CanvasWorkspaceUiEvent) -> Unit) {
    state.shared.people.forEach { person ->
        val presence = state.shared.presence.firstOrNull { it.personId == person.id }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OrbitalOrb(Modifier.size(32.dp), color = person.orbColor, animateSmall = true)
            Text(person.name, color = HuddleStyle.colors.ink, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (person.id != state.shared.userId) {
            Row {
                CanvasButton(canvasText(CanvasCopy.Jump), { onEvent(CanvasWorkspaceUiEvent.JumpToPerson(person.id)) }, enabled = presence?.viewport != null || presence?.cursor != null)
                CanvasButton(canvasText(CanvasCopy.Follow), { onEvent(CanvasWorkspaceUiEvent.FollowPerson(person.id)) }, enabled = presence?.viewport != null, selected = state.followPersonId == person.id)
            }
        }
    }
}

internal fun CanvasAddKind.copy(): CanvasCopy = when (this) {
    CanvasAddKind.TEXT -> CanvasCopy.Text
    CanvasAddKind.NOTE -> CanvasCopy.Note
    CanvasAddKind.PHOTO -> CanvasCopy.Photo
    CanvasAddKind.FILE -> CanvasCopy.File
    CanvasAddKind.RECTANGLE -> CanvasCopy.Rectangle
    CanvasAddKind.ELLIPSE -> CanvasCopy.Ellipse
    CanvasAddKind.LINE -> CanvasCopy.Line
    CanvasAddKind.ARROW -> CanvasCopy.Arrow
    CanvasAddKind.FRAME -> CanvasCopy.Frame
    CanvasAddKind.VOTE -> CanvasCopy.Vote
    CanvasAddKind.TIMER -> CanvasCopy.Timer
    CanvasAddKind.DICE -> CanvasCopy.Dice
    CanvasAddKind.STICKER -> CanvasCopy.Sticker
    CanvasAddKind.DRAW_GUESS -> CanvasCopy.DrawGuess
}
