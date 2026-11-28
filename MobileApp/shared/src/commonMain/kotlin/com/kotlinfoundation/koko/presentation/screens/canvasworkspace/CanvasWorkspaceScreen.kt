package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasButton
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasCopy
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGameHeader
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasPeopleRow
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasSelectionTools
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspaceDock
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspacePanels
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspaceSurface
import com.kotlinfoundation.koko.presentation.components.canvas.canvasText
import com.kotlinfoundation.koko.presentation.components.canvas.renderCanvasPng
import com.kotlinfoundation.koko.presentation.components.canvas.unionBounds
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme

@Composable
fun CanvasWorkspaceScreen(modifier: Modifier = Modifier, viewModel: CanvasWorkspaceViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    CanvasWorkspaceScreen(modifier, uiState, viewModel::onUiEvent)
}

/** Repository-free scene. All changes leave through typed editor events. */
@Composable
fun CanvasWorkspaceScreen(modifier: Modifier = Modifier, uiState: CanvasWorkspaceUiState, onUiEvent: (CanvasWorkspaceUiEvent) -> Unit) {
    HuddleTheme {
        val focus = remember { FocusRequester() }
        val textMeasurer = rememberTextMeasurer()
        val renderer: CanvasPngRenderer = remember(textMeasurer) { { document, assets, bounds, maxDimension -> renderCanvasPng(document, assets, bounds, maxDimension, textMeasurer) } }
        LaunchedEffect(renderer) { onUiEvent(CanvasWorkspaceUiEvent.RendererReady(renderer)) }
        LaunchedEffect(Unit) { focus.requestFocus() }
        BoxWithConstraints(
            modifier.fillMaxSize().background(Color(0xFF050708)).focusRequester(focus).focusable().onKeyEvent { event ->
                if (event.key == Key.Spacebar) {
                    onUiEvent(CanvasWorkspaceUiEvent.SpacePressed(event.type == KeyEventType.KeyDown))
                    true
                } else if (event.type != KeyEventType.KeyDown || uiState.editor != null) {
                    false
                } else {
                    val command = event.isCtrlPressed || event.isMetaPressed
                    val action = when {
                        command && event.key == Key.Z -> if (event.isShiftPressed) CanvasWorkspaceUiEvent.Redo else CanvasWorkspaceUiEvent.Undo
                        command && event.key == Key.Y -> CanvasWorkspaceUiEvent.Redo
                        command && event.key == Key.A -> CanvasWorkspaceUiEvent.SelectAll
                        command && event.key == Key.D -> CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.DUPLICATE)
                        event.key == Key.Escape -> CanvasWorkspaceUiEvent.Escape
                        event.key == Key.Delete || event.key == Key.Backspace -> CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.DELETE)
                        event.key == Key.V -> CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.SELECT)
                        event.key == Key.B -> CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.DRAW)
                        event.key == Key.H -> CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.HAND)
                        event.key == Key.E -> CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.ERASER)
                        event.key == Key.DirectionLeft -> CanvasWorkspaceUiEvent.TransformSelection(translationX = if (event.isShiftPressed) -10.0 else -1.0)
                        event.key == Key.DirectionRight -> CanvasWorkspaceUiEvent.TransformSelection(translationX = if (event.isShiftPressed) 10.0 else 1.0)
                        event.key == Key.DirectionUp -> CanvasWorkspaceUiEvent.TransformSelection(translationY = if (event.isShiftPressed) -10.0 else -1.0)
                        event.key == Key.DirectionDown -> CanvasWorkspaceUiEvent.TransformSelection(translationY = if (event.isShiftPressed) 10.0 else 1.0)
                        else -> null
                    }
                    if (action == null) {
                        false
                    } else {
                        onUiEvent(action)
                        true
                    }
                }
            },
        ) {
            val compact = maxWidth < 700.dp
            CanvasWorkspaceSurface(uiState, onUiEvent)
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = if (compact) 14.dp else 28.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(canvasText(CanvasCopy.Canvas), color = Color(0xFFF2F1EB), style = MaterialTheme.typography.titleSmall)
                    if (uiState.shared.readOnly && !compact) Text(canvasText(CanvasCopy.ReadOnly), color = Color(0xFF82908D), style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.weight(1f))
                    CanvasButton(canvasText(CanvasCopy.People), { onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PEOPLE)) }, selected = uiState.panel == CanvasPanel.PEOPLE)
                    CanvasButton(canvasText(CanvasCopy.Export), { onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.EXPORT)) }, selected = uiState.panel == CanvasPanel.EXPORT)
                    CanvasButton(canvasText(CanvasCopy.More), { onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MORE)) }, selected = uiState.panel == CanvasPanel.MORE)
                }
                if (uiState.activeGame != null) CanvasGameHeader(uiState, onUiEvent, compact) else CanvasPeopleRow(uiState, onUiEvent)
            }
            if (uiState.elements.isEmpty() && uiState.draft == null && uiState.activeGameId == null) {
                Column(Modifier.align(Alignment.Center).padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(canvasText(CanvasCopy.EmptyTitle), color = Color(0xFF778A82), style = MaterialTheme.typography.headlineMedium)
                    Text(canvasText(CanvasCopy.EmptyCaption), color = Color(0xFF4F615A), style = MaterialTheme.typography.bodySmall)
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                uiState.followPersonId?.let { id ->
                    val name = uiState.shared.people.firstOrNull { it.id == id }?.name ?: ""
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(canvasText(CanvasCopy.Following, name), color = Color(0xFFA9F4C5), style = MaterialTheme.typography.labelSmall)
                        CanvasButton(canvasText(CanvasCopy.StopFollow), { onUiEvent(CanvasWorkspaceUiEvent.FollowPerson(null)) })
                    }
                }
                if (compact && uiState.selection.isNotEmpty() && uiState.panel == CanvasPanel.NONE && uiState.editor == null) CanvasSelectionTools(uiState, onUiEvent, compact = true)
                CanvasWorkspaceDock(uiState, onUiEvent, compact)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(canvasText(if (compact) CanvasCopy.GestureHint else CanvasCopy.KeyboardHint), color = Color(0xFF5A6D65), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    if (!compact) CanvasButton(canvasText(CanvasCopy.ZoomOut), { onUiEvent(CanvasWorkspaceUiEvent.Navigate(zoomFactor = 0.8)) })
                    CanvasButton(canvasText(CanvasCopy.ZoomPercent, (uiState.viewport.zoom * 100).toInt()), { onUiEvent(CanvasWorkspaceUiEvent.FitContent) }, Modifier.testTag("canvas-fit"))
                    if (!compact) CanvasButton(canvasText(CanvasCopy.ZoomIn), { onUiEvent(CanvasWorkspaceUiEvent.Navigate(zoomFactor = 1.25)) })
                }
            }
            if (!compact && uiState.selection.isNotEmpty() && uiState.panel == CanvasPanel.NONE && uiState.editor == null) {
                val bounds = unionBounds(uiState.selectedElements.map { it.bounds })
                val anchor = bounds?.let { uiState.viewport.screenAt(CanvasPoint(it.x + it.width, it.y)) }
                val contextX = ((anchor?.x ?: maxWidth.value.toDouble()) + 20).coerceIn(12.0, (maxWidth.value - 312).coerceAtLeast(12f).toDouble())
                val contextY = (anchor?.y ?: 150.0).coerceIn(146.0, (maxHeight.value - 420).coerceAtLeast(146f).toDouble())
                Box(Modifier.align(Alignment.TopStart).offset(contextX.dp, contextY.dp)) { CanvasSelectionTools(uiState, onUiEvent, compact = false) }
            }
            CanvasWorkspacePanels(uiState, onUiEvent, compact)
            uiState.error?.let { message ->
                Row(Modifier.align(Alignment.TopCenter).padding(top = 118.dp, start = 16.dp, end = 16.dp).background(Color(0xFF3B2225), androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(message, modifier = Modifier.weight(1f), color = Color(0xFFFFB9BC), style = MaterialTheme.typography.bodySmall)
                    CanvasButton(canvasText(CanvasCopy.ErrorClose), { onUiEvent(CanvasWorkspaceUiEvent.DismissError) })
                }
            }
        }
    }
}
