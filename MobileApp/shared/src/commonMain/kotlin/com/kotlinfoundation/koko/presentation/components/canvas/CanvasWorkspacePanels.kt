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
import com.kotlinfoundation.koko.presentation.components.dialog.HuddleAlertDialog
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
internal fun BoxScope.CanvasWorkspacePanels(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
    topInset: Dp,
    narrow: Boolean,
) {
    if (state.panel != CanvasPanel.NONE) {
        CanvasInspector(
            Modifier
                .align(if (compact || state.panel == CanvasPanel.DRAW) Alignment.BottomCenter else Alignment.TopEnd)
                .padding(
                    start = 12.dp,
                    end =
                        if (compact ||
                            state.panel == CanvasPanel.DRAW
                        ) {
                            12.dp
                        } else {
                            20.dp
                        },
                    top = topInset,
                    bottom = 84.dp,
                ).width(if (compact) 360.dp else 350.dp)
                .heightIn(max = if (compact) 430.dp else 600.dp)
                .testTag("canvas-panel"),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    canvasText(
                        when (state.panel) {
                            CanvasPanel.DRAW -> CanvasCopy.Draw
                            CanvasPanel.ADD -> CanvasCopy.Add
                            CanvasPanel.SHAPES -> CanvasCopy.Shapes
                            CanvasPanel.MEDIA -> CanvasCopy.Media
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
                CanvasChromeIconButton(
                    CanvasChromeIcon.CLOSE,
                    canvasText(CanvasCopy.Close),
                    { onEvent(CanvasWorkspaceUiEvent.PanelSelected(state.panel)) },
                )
            }
            when (state.panel) {
                CanvasPanel.DRAW -> {
                    DrawPanel(state, onEvent)
                }

                CanvasPanel.ADD -> {
                    AddPanel(state, onEvent)
                }

                CanvasPanel.SHAPES -> {
                    InsertionPanel(
                        state,
                        onEvent,
                        listOf(
                            CanvasAddKind.RECTANGLE,
                            CanvasAddKind.ELLIPSE,
                            CanvasAddKind.LINE,
                            CanvasAddKind.ARROW,
                            CanvasAddKind.FRAME,
                        ),
                    )
                }

                CanvasPanel.MEDIA -> {
                    InsertionPanel(state, onEvent, listOf(CanvasAddKind.PHOTO, CanvasAddKind.FILE))
                }

                CanvasPanel.PEOPLE -> {
                    PeoplePanel(state, onEvent)
                }

                CanvasPanel.EXPORT -> {
                    CanvasButton(canvasText(CanvasCopy.ExportView), {
                        onEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.VIEWPORT))
                    }, Modifier.fillMaxWidth())
                    CanvasButton(canvasText(CanvasCopy.ExportSelection), {
                        onEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.SELECTION))
                    }, Modifier.fillMaxWidth(), enabled = state.selection.isNotEmpty())
                    CanvasButton(canvasText(CanvasCopy.ExportAll), {
                        onEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.ALL))
                    }, Modifier.fillMaxWidth(), enabled = state.elements.isNotEmpty())
                }

                CanvasPanel.MORE -> {
                    if (narrow) CanvasUndoRedoToolbar(state, onEvent)
                    CanvasButton(
                        canvasText(CanvasCopy.Add),
                        { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.ADD)) },
                        Modifier.fillMaxWidth().testTag("canvas-tool-add"),
                        enabled = state.canEdit && state.shared.isConnected && state.activeGame == null,
                    )
                    CanvasButton(
                        canvasText(CanvasCopy.Export),
                        { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.EXPORT)) },
                        Modifier.fillMaxWidth(),
                    )
                    CanvasButton(
                        canvasText(CanvasCopy.Replay),
                        { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.REPLAY)) },
                        Modifier.fillMaxWidth(),
                        enabled =
                            (state.shared.replay?.frameCount ?: 0) > 1,
                    )
                    CanvasButton(canvasText(CanvasCopy.Fit), { onEvent(CanvasWorkspaceUiEvent.FitContent) }, Modifier.fillMaxWidth())
                    CanvasButton(
                        canvasText(CanvasCopy.SaveDraft),
                        { onEvent(CanvasWorkspaceUiEvent.SavePrivateDraft) },
                        Modifier.fillMaxWidth(),
                    )
                    CanvasButton(canvasText(CanvasCopy.History), { onEvent(CanvasWorkspaceUiEvent.OpenHistory) }, Modifier.fillMaxWidth())
                    if (state.shared.isHost && state.activeGameId == null) {
                        CanvasButton(
                            canvasText(CanvasCopy.Clear),
                            { onEvent(CanvasWorkspaceUiEvent.RequestClear) },
                            Modifier.fillMaxWidth(),
                            enabled = state.canEdit && state.shared.isConnected,
                        )
                    }
                    CanvasButton(canvasText(CanvasCopy.Leave), { onEvent(CanvasWorkspaceUiEvent.Leave) }, Modifier.fillMaxWidth())
                }

                CanvasPanel.REPLAY -> {
                    val replay = state.shared.replay
                    if (replay != null) {
                        Text(
                            canvasText(CanvasCopy.ReplayPosition, (state.replayIndex ?: 0) + 1, replay.frameCount),
                            color = HuddleStyle.colors.muted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Slider(
                            (state.replayIndex ?: 0).toFloat(),
                            { onEvent(CanvasWorkspaceUiEvent.ReplayPositionChanged(it.toInt())) },
                            valueRange =
                                0f..(replay.frameCount - 1).coerceAtLeast(1).toFloat(),
                            steps = (replay.frameCount - 2).coerceAtLeast(0),
                            modifier = Modifier.huddlePointer().testTag("canvas-replay-slider"),
                        )
                    }
                    CanvasButton(
                        canvasText(CanvasCopy.ReplayExit),
                        { onEvent(CanvasWorkspaceUiEvent.ReplayPositionChanged(null)) },
                        strong = true,
                    )
                }

                CanvasPanel.NONE -> {}
            }
        }
    }
    if (state.clearRequested) {
        HuddleAlertDialog(
            onDismissRequest = { onEvent(CanvasWorkspaceUiEvent.DismissClear) },
            title = { Text(canvasText(CanvasCopy.ClearTitle)) },
            text = { Text(canvasText(CanvasCopy.ClearMessage)) },
            confirmButton = {
                CanvasButton(
                    canvasText(CanvasCopy.Clear),
                    { onEvent(CanvasWorkspaceUiEvent.ConfirmClear) },
                    Modifier.testTag("canvas-confirm-clear"),
                    enabled =
                        state.canEdit && state.shared.isHost && state.activeGameId == null,
                    strong = true,
                )
            },
            dismissButton = { CanvasButton(canvasText(CanvasCopy.Cancel), { onEvent(CanvasWorkspaceUiEvent.DismissClear) }) },
            containerColor = Color(0xFF111718),
        )
    }
    state.activeGame?.gallery?.firstOrNull { it.roundIndex == state.galleryRoundIndex }?.let { round ->
        HuddleAlertDialog(
            onDismissRequest = { onEvent(CanvasWorkspaceUiEvent.ShowGameGallery(null)) },
            title = { Text(round.word, style = MaterialTheme.typography.titleLarge) },
            text = { CanvasDocumentThumbnail(round.document, Modifier.fillMaxWidth().height(260.dp), state.shared.assets) },
            confirmButton = { CanvasButton(canvasText(CanvasCopy.Close), { onEvent(CanvasWorkspaceUiEvent.ShowGameGallery(null)) }) },
            containerColor = Color(0xFF111718),
        )
    }
    state.editor?.let { editor ->
        val title = canvasText(editor.kind.copy())
        HuddleAlertDialog(
            onDismissRequest = { onEvent(CanvasWorkspaceUiEvent.DismissEditor) },
            title = { Text(title, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val hint =
                        when (editor.kind) {
                            CanvasAddKind.VOTE -> CanvasCopy.VoteHint
                            CanvasAddKind.NOTE -> CanvasCopy.NoteHint
                            CanvasAddKind.FRAME -> CanvasCopy.FrameHint
                            CanvasAddKind.STICKER -> CanvasCopy.StickerHint
                            else -> CanvasCopy.Write
                        }
                    Text(canvasText(hint), style = MaterialTheme.typography.bodySmall, color = HuddleStyle.colors.muted)
                    OutlinedTextField(
                        editor.text,
                        {
                            onEvent(CanvasWorkspaceUiEvent.EditorTextChanged(it))
                        },
                        Modifier
                            .fillMaxWidth()
                            .heightIn(
                                min = 130.dp,
                            ).testTag("canvas-text-input"),
                        textStyle = MaterialTheme.typography.bodyMedium,
                        maxLines = 8,
                    )
                }
            },
            confirmButton = {
                CanvasButton(
                    canvasText(CanvasCopy.Save),
                    { onEvent(CanvasWorkspaceUiEvent.SaveEditor) },
                    enabled =
                        editor.text.isNotBlank() &&
                            (editor.kind != CanvasAddKind.VOTE || editor.text.lines().count { it.isNotBlank() } >= 3),
                    strong = true,
                )
            },
            dismissButton = { CanvasButton(canvasText(CanvasCopy.Cancel), { onEvent(CanvasWorkspaceUiEvent.DismissEditor) }) },
            containerColor = Color(0xFF111718),
        )
    }
}
