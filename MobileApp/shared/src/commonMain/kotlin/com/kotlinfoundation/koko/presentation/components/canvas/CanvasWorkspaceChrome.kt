package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.designsystem.theme.HuddleFontFamily
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalProfilePhoto
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.roundToInt

private val chromeInk = Color(0xFFE9ECEF)
private val chromeMint = HuddlePalette.orbital.accent

/** A common touch target for the workspace's original, platform-independent line icons. */
@Composable
internal fun CanvasChromeIconButton(
    icon: CanvasChromeIcon,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    CanvasChromeTapTarget(label, onClick, modifier.size(44.dp), enabled, selected) {
        CanvasChromeGlyph(
            icon,
            if (!enabled) {
                chromeInk.copy(alpha = 0.28f)
            } else if (selected) {
                chromeMint
            } else {
                chromeInk
            },
        )
    }
}

/** Navigation and document actions remain available while viewing an archive or replay. */
@Composable
internal fun CanvasBoardMenu(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = state.document.title.ifBlank { canvasText(CanvasCopy.Canvas) }
    val more = canvasText(CanvasCopy.More)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        CanvasGlassSurface(cornerRadius = 22.dp) {
            CanvasChromeIconButton(
                CanvasChromeIcon.BACK,
                canvasText(CanvasCopy.Back),
                { onEvent(CanvasWorkspaceUiEvent.OpenHistory) },
                Modifier.testTag("canvas-leave"),
            )
        }
        CanvasEditableTitle(state, title, more, onEvent)
    }
}

/** Undo and redo apply only to this participant's accepted, conditionally reversible edits. */
@Composable
internal fun CanvasUndoRedoToolbar(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) ->
    Unit,
    modifier: Modifier = Modifier,
) {
    val canEdit = state.canEdit && state.shared.isConnected
    CanvasGlassSurface(modifier, cornerRadius = 24.dp) {
        Row(Modifier.padding(2.dp)) {
            CanvasChromeIconButton(
                CanvasChromeIcon.UNDO,
                canvasText(CanvasCopy.Undo),
                { onEvent(CanvasWorkspaceUiEvent.Undo) },
                Modifier.testTag("canvas-tool-undo"),
                enabled = canEdit && state.canUndo,
            )
            CanvasChromeIconButton(
                CanvasChromeIcon.REDO,
                canvasText(CanvasCopy.Redo),
                { onEvent(CanvasWorkspaceUiEvent.Redo) },
                Modifier.testTag("canvas-tool-redo"),
                enabled = canEdit && state.canRedo,
            )
        }
    }
}

/** Direct insertion controls emit editor events; document and admission rules stay in the controller. */
@Composable
internal fun CanvasInsertToolbar(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val canEdit = state.canEdit && state.shared.isConnected
    val canInsert = canEdit && state.activeGame == null
    CanvasGlassSurface(modifier, cornerRadius = 25.dp) {
        Row(
            Modifier.padding(
                horizontal = if (compact) 3.dp else 6.dp,
                vertical = 3.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 4.dp),
        ) {
            CanvasChromeIconButton(
                CanvasChromeIcon.DRAW,
                canvasText(CanvasCopy.Draw),
                { onEvent(CanvasWorkspaceUiEvent.ToggleDrawMode) },
                Modifier.testTag("canvas-insert-draw"),
                selected = state.drawModeEnabled,
            )
            CanvasChromeIconButton(
                CanvasChromeIcon.TEXT,
                canvasText(CanvasCopy.Text),
                { onEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.TEXT)) },
                Modifier.testTag("canvas-add-text"),
                enabled = canInsert,
            )
            CanvasChromeIconButton(
                CanvasChromeIcon.SHAPES,
                canvasText(CanvasCopy.Shapes),
                { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.SHAPES)) },
                Modifier.canvasMenuAnchor(CanvasPanel.SHAPES).testTag("canvas-panel-shapes"),
                enabled = canInsert,
                selected = state.panel == CanvasPanel.SHAPES,
            )
            CanvasChromeIconButton(
                CanvasChromeIcon.NOTE,
                canvasText(CanvasCopy.Note),
                { onEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.NOTE)) },
                Modifier.testTag("canvas-add-note"),
                enabled = canInsert,
            )
            CanvasChromeIconButton(
                CanvasChromeIcon.ATTACH,
                canvasText(CanvasCopy.Media),
                { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MEDIA)) },
                Modifier.canvasMenuAnchor(CanvasPanel.MEDIA).testTag("canvas-panel-media"),
                enabled = canInsert,
                selected = state.panel == CanvasPanel.MEDIA,
            )
            CanvasChromeIconButton(
                CanvasChromeIcon.GAMEPAD,
                canvasText(CanvasCopy.Games),
                { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.GAMES)) },
                Modifier.canvasMenuAnchor(CanvasPanel.GAMES).testTag("canvas-panel-games"),
                enabled = canInsert,
                selected = state.panel == CanvasPanel.GAMES,
            )
        }
    }
}

/** Profiles identify actual session members without adding a persistent connection badge. */
@Composable
internal fun CanvasSessionToolbar(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val peopleLabel = canvasText(CanvasCopy.People)
    CanvasGlassSurface(modifier, cornerRadius = 25.dp) {
        Row(
            Modifier.padding(
                horizontal = 4.dp,
                vertical = 3.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CanvasChromeTapTarget(
                peopleLabel,
                { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PEOPLE)) },
                Modifier.canvasMenuAnchor(CanvasPanel.PEOPLE).testTag("canvas-panel-people"),
                selected = state.panel == CanvasPanel.PEOPLE,
                shape = RoundedCornerShape(22.dp),
            ) {
                CanvasSessionPeople(state, compact)
            }
            if (!compact) {
                CanvasChromeIconButton(
                    CanvasChromeIcon.SHARE,
                    canvasText(CanvasCopy.Export),
                    { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.EXPORT)) },
                    Modifier.canvasMenuAnchor(CanvasPanel.EXPORT).testTag("canvas-panel-export"),
                    selected = state.panel == CanvasPanel.EXPORT,
                )
                CanvasChromeIconButton(
                    CanvasChromeIcon.MORE,
                    canvasText(CanvasCopy.More),
                    { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MORE)) },
                    Modifier.testTag("canvas-panel-more"),
                    selected = state.panel == CanvasPanel.MORE,
                )
            }
        }
    }
}

/** This camera is private to the current participant; fitting and zooming never move peers. */
@Composable
internal fun CanvasViewportControls(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val percent = canvasText(CanvasCopy.ZoomPercent, (state.viewport.zoom * 100).roundToInt())
    CanvasGlassSurface(modifier, cornerRadius = 18.dp) {
        Row(Modifier.padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!compact) {
                CanvasChromeIconButton(
                    CanvasChromeIcon.MINUS,
                    canvasText(CanvasCopy.ZoomOut),
                    { onEvent(CanvasWorkspaceUiEvent.Navigate(zoomFactor = 0.8)) },
                )
            }
            Box {
                var expanded by remember { mutableStateOf(false) }
                CanvasChromeTapTarget(
                    percent,
                    { expanded = true },
                    Modifier.testTag("canvas-fit"),
                    shape = RoundedCornerShape(15.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 11.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(percent, color = chromeInk, fontFamily = HuddleFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        CanvasChromeGlyph(CanvasChromeIcon.CHEVRON_DOWN, chromeInk.copy(alpha = 0.55f), Modifier.size(12.dp))
                    }
                }
                if (expanded) CanvasZoomMenu(state, onEvent) { expanded = false }
            }
            if (!compact) {
                CanvasChromeIconButton(
                    CanvasChromeIcon.PLUS,
                    canvasText(CanvasCopy.ZoomIn),
                    { onEvent(CanvasWorkspaceUiEvent.Navigate(zoomFactor = 1.25)) },
                )
            }
        }
    }
}

@Composable
internal fun CanvasChromeTapTarget(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    shape: Shape = CircleShape,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val highlight =
        when {
            !enabled -> Color.Transparent
            pressed -> Color.White.copy(alpha = 0.14f)
            hovered || focused -> Color.White.copy(alpha = 0.08f)
            selected -> chromeMint.copy(alpha = 0.09f)
            else -> Color.Transparent
        }
    Box(
        modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .clip(shape)
            .background(highlight)
            .clickable(interactionSource = interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .huddlePointer(enabled)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

private const val PARTICIPANT_BORDER_ARGB = 0xFF262A2E
private const val MAX_HEADER_PARTICIPANTS = 3

private const val PARTICIPANT_AVATAR_OVERLAP = -8

@Composable
private fun CanvasSessionPeople(
    state: CanvasWorkspaceUiState,
    compact: Boolean,
) {
    Row(
        Modifier.padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.shared.people.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(PARTICIPANT_AVATAR_OVERLAP.dp)) {
                state.shared.people.take(if (compact) 1 else MAX_HEADER_PARTICIPANTS).forEach { person ->
                    Box(Modifier.size(28.dp).border(2.dp, Color(PARTICIPANT_BORDER_ARGB), CircleShape).padding(2.dp)) {
                        OrbitalProfilePhoto(
                            person.photoBytes,
                            Modifier.fillMaxSize(),
                            color = person.orbColor,
                            animated = false,
                        )
                    }
                }
            }
        }
        val unread = state.unreadMessageCount
        BadgedBox(
            badge = {
                if (unread > 0) {
                    Badge(containerColor = Color(0xFFB92636), contentColor = Color.White) {
                        Text(if (unread > 9) "9+" else unread.toString())
                    }
                }
            },
        ) {
            CanvasChromeGlyph(
                CanvasChromeIcon.PEOPLE,
                if (state.panel == CanvasPanel.PEOPLE) chromeMint else chromeInk,
                Modifier.size(20.dp),
            )
        }
    }
}
