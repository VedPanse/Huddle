package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasExportScope
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

@Composable
internal fun BoxScope.CanvasWorkspacePanels(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
    topInset: Dp,
) {
    if (state.panel == CanvasPanel.MESSAGES) {
        if (state.shared.messageActivityId != null) CanvasMessagesDialog(state, onEvent)
    } else if (state.panel != CanvasPanel.NONE && state.panel != CanvasPanel.MORE) {
        val anchors = LocalCanvasMenuAnchors.current
        val anchor =
            when (state.panel) {
                CanvasPanel.PHOTO -> anchors[CanvasPanel.PHOTO]
                else -> anchors[state.panel] ?: anchors[CanvasPanel.MORE]
            }
        val width = if (state.panel == CanvasPanel.PHOTO || state.panel == CanvasPanel.OFFLINE) 320.dp else 264.dp
        val content: @Composable () -> Unit = {
            CanvasPanelHeader(state, onEvent)
            CanvasPanelBody(state, onEvent)
        }
        if (anchor != null) {
            CanvasAnchoredInspector(
                anchor,
                width,
                preferAbove = state.panel == CanvasPanel.DRAW,
                onDismiss = { onEvent(CanvasWorkspaceUiEvent.PanelSelected(state.panel)) },
                content = content,
            )
        } else {
            CanvasInspector(
                Modifier
                    .align(if (compact) Alignment.BottomCenter else Alignment.TopEnd)
                    .padding(start = 12.dp, end = 12.dp, top = topInset, bottom = 84.dp)
                    .width(width)
                    .heightIn(max = if (compact) 430.dp else 600.dp)
                    .testTag("canvas-panel"),
            ) { content() }
        }
    }
    CanvasClearDialog(state, onEvent)
    CanvasGalleryDialog(state, onEvent)
    if (state.editor?.kind == CanvasAddKind.TEXT || state.editor?.kind == CanvasAddKind.NOTE) {
        CanvasInlineTextEditor(state, onEvent, topInset)
    } else {
        CanvasEditorDialog(state, onEvent)
    }
}

private const val PANEL_CONTAINER_ARGB = 0xFF111718

@Composable
private fun CanvasExportPanel(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    CanvasMenuRow(canvasText(CanvasCopy.ExportView), CanvasChromeIcon.FIT, {
        onEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.VIEWPORT))
    })
    CanvasMenuRow(
        canvasText(CanvasCopy.ExportSelection),
        CanvasChromeIcon.SELECT,
        { onEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.SELECTION)) },
        enabled = state.selection.isNotEmpty(),
    )
    CanvasMenuRow(
        canvasText(CanvasCopy.ExportAll),
        CanvasChromeIcon.SHARE,
        { onEvent(CanvasWorkspaceUiEvent.Export(CanvasExportScope.ALL)) },
        enabled = state.elements.isNotEmpty(),
    )
}

@Composable
private fun CanvasReplayPanel(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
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

@Composable
private fun CanvasPanelHeader(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            canvasText(
                when (state.panel) {
                    CanvasPanel.DRAW -> CanvasCopy.Draw
                    CanvasPanel.ADD -> CanvasCopy.Add
                    CanvasPanel.SHAPES -> CanvasCopy.Shapes
                    CanvasPanel.GAMES -> CanvasCopy.Games
                    CanvasPanel.MEDIA -> CanvasCopy.Media
                    CanvasPanel.PEOPLE -> CanvasCopy.People
                    CanvasPanel.EXPORT -> CanvasCopy.Export
                    CanvasPanel.REPLAY -> CanvasCopy.Replay
                    CanvasPanel.PHOTO -> CanvasCopy.PhotoAdjustments
                    CanvasPanel.OFFLINE -> CanvasCopy.Offline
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
}

@Composable
private fun CanvasPanelBody(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    when (state.panel) {
        CanvasPanel.DRAW -> {
            DrawPanel(state, onEvent)
        }

        CanvasPanel.ADD -> {
            AddPanel(state, onEvent)
        }

        CanvasPanel.SHAPES -> {
            InsertionPanel(state, onEvent, shapeKinds)
        }

        CanvasPanel.GAMES -> {
            InsertionPanel(state, onEvent, listOf(CanvasAddKind.CONNECT_FOUR, CanvasAddKind.DRAW_GUESS))
        }

        CanvasPanel.MEDIA -> {
            InsertionPanel(state, onEvent, mediaKinds)
        }

        CanvasPanel.PEOPLE -> {
            PeoplePanel(state, onEvent)
        }

        CanvasPanel.EXPORT -> {
            CanvasExportPanel(state, onEvent)
        }

        CanvasPanel.MORE -> {
            Unit
        }

        // The document menu is anchored to its own trigger in the header.

        CanvasPanel.REPLAY -> {
            CanvasReplayPanel(state, onEvent)
        }

        CanvasPanel.PHOTO -> {
            CanvasPhotoPanel(state, onEvent)
        }

        CanvasPanel.OFFLINE -> {
            CanvasOfflinePanel(state.offline, onEvent)
        }

        CanvasPanel.NONE, CanvasPanel.MESSAGES -> {
            Unit
        }
    }
}

@Composable
private fun CanvasClearDialog(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    if (state.clearRequested) {
        AlertDialog(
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
            containerColor = Color(PANEL_CONTAINER_ARGB),
        )
    }
}

@Composable
private fun CanvasGalleryDialog(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    state.activeGame?.gallery?.firstOrNull { it.roundIndex == state.galleryRoundIndex }?.let { round ->
        AlertDialog(
            onDismissRequest = { onEvent(CanvasWorkspaceUiEvent.ShowGameGallery(null)) },
            title = { Text(round.word, style = MaterialTheme.typography.titleLarge) },
            text = { CanvasDocumentThumbnail(round.document, Modifier.fillMaxWidth().height(260.dp), state.shared.assets) },
            confirmButton = { CanvasButton(canvasText(CanvasCopy.Close), { onEvent(CanvasWorkspaceUiEvent.ShowGameGallery(null)) }) },
            containerColor = Color(PANEL_CONTAINER_ARGB),
        )
    }
}

@Composable
private fun CanvasEditorDialog(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    state.editor?.let { editor ->
        val title = canvasText(editor.kind.copy())
        AlertDialog(
            onDismissRequest = { onEvent(CanvasWorkspaceUiEvent.DismissEditor) },
            title = { Text(title, style = MaterialTheme.typography.titleLarge) },
            text = {
                val inputFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) { inputFocus.requestFocus() }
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
                            .focusRequester(inputFocus)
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
            containerColor = Color(PANEL_CONTAINER_ARGB),
        )
    }
}
