package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasButton
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasCopy
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasDrawingToolbar
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasFileActionCard
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGameHeader
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassScene
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassSurface
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasSelectionTools
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasViewportControls
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspaceBackground
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspacePanels
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspaceSidebar
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspaceSurface
import com.kotlinfoundation.koko.presentation.components.canvas.canvasGlassSource
import com.kotlinfoundation.koko.presentation.components.canvas.canvasText
import com.kotlinfoundation.koko.presentation.components.canvas.renderCanvasPng
import com.kotlinfoundation.koko.presentation.components.canvas.unionBounds
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme

/** Repository-free scene. All changes leave through typed editor events. */
@Composable
fun CanvasWorkspaceScreen(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    HuddleTheme {
        val focus = remember { FocusRequester() }
        val textMeasurer = rememberTextMeasurer()
        val renderer: CanvasPngRenderer =
            remember(textMeasurer) {
                { document, assets, bounds, maxDimension ->
                    renderCanvasPng(document, assets, bounds, maxDimension, textMeasurer)
                }
            }
        LaunchedEffect(renderer) { onUiEvent(CanvasWorkspaceUiEvent.RendererReady(renderer)) }
        LaunchedEffect(Unit) { focus.requestFocus() }
        CanvasGlassScene {
            BoxWithConstraints(
                modifier.fillMaxSize().background(CanvasWorkspaceBackground).focusRequester(focus).focusable().onKeyEvent { event ->
                    canvasWorkspaceKeyEvent(event, uiState, onUiEvent)
                },
            ) {
                val sidebarAvailable = maxWidth >= 1100.dp
                val sidebarShown = sidebarAvailable && uiState.sidebarVisible
                if (sidebarShown) {
                    CanvasWorkspaceSidebar(
                        uiState,
                        onUiEvent,
                        Modifier.align(Alignment.CenterStart).width(216.dp).fillMaxHeight(),
                    )
                }
                BoxWithConstraints(Modifier.fillMaxSize().padding(start = if (sidebarShown) 216.dp else 0.dp)) {
                    CanvasWorkspaceContent(uiState, onUiEvent, sidebarAvailable, sidebarShown)
                }
            }
        }
    }
}

@Composable
private fun BoxWithConstraintsScope.CanvasWorkspaceContent(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    sidebarAvailable: Boolean,
    sidebarShown: Boolean,
) {
    val compact = maxWidth < 600.dp
    val singleRow = maxWidth >= 900.dp
    val narrow = maxWidth < 360.dp
    val edge = if (compact) 12.dp else 20.dp
    val headerBottom = if (singleRow) 78.dp else 130.dp
    var gameHeaderHeight by remember(uiState.activeGameId) { mutableStateOf(0.dp) }
    val hasInspector =
        uiState.tool == CanvasTool.SELECT && uiState.selection.isNotEmpty() && uiState.panel == CanvasPanel.NONE &&
            uiState.editor == null
    CanvasWorkspaceSurface(uiState, onUiEvent, Modifier.canvasGlassSource())
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(headerBottom)
            .background(Color(WORKSPACE_HEADER_ARGB)),
    )
    CanvasWorkspaceHeader(uiState, onUiEvent, compact, singleRow, narrow, edge, sidebarAvailable, sidebarShown)
    if (uiState.activeGame != null) {
        CanvasWorkspaceGame(uiState, onUiEvent, compact, headerBottom, edge, maxHeight) { gameHeaderHeight = it }
    }
    CanvasWorkspaceFloatingTools(uiState, onUiEvent, compact, edge)
    if (hasInspector) {
        CanvasWorkspaceInspector(uiState, onUiEvent, compact, edge, headerBottom, maxWidth, maxHeight)
    }
    CanvasWorkspacePanels(uiState, onUiEvent, compact, headerBottom, narrow)
    CanvasWorkspaceFeedback(uiState, onUiEvent, compact, edge, headerBottom, gameHeaderHeight)
}

@Composable
private fun BoxScope.CanvasWorkspaceGame(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
    headerBottom: Dp,
    edge: Dp,
    maxHeight: Dp,
    onHeight: (Dp) -> Unit,
) {
    val density = LocalDensity.current

    Box(
        Modifier
            .align(Alignment.TopCenter)
            .padding(top = headerBottom, start = edge, end = edge)
            .fillMaxWidth()
            .heightIn(max = (maxHeight - headerBottom - 140.dp).coerceIn(44.dp, if (compact) 176.dp else 200.dp))
            .onSizeChanged { onHeight(with(density) { it.height.toDp() }) }
            .verticalScroll(rememberScrollState()),
    ) { CanvasGameHeader(uiState, onUiEvent, compact) }
}

@Composable
private fun BoxScope.CanvasWorkspaceFloatingTools(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
    edge: Dp,
) {
    CanvasDrawingToolbar(uiState, onUiEvent, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    CanvasViewportControls(
        uiState,
        onUiEvent,
        Modifier.align(Alignment.BottomStart).padding(start = edge, bottom = if (compact) 84.dp else 16.dp),
        compact,
    )
    uiState.followPersonId?.let { id ->
        val name =
            uiState.shared.people
                .firstOrNull { it.id == id }
                ?.name
                .orEmpty()
        CanvasGlassSurface(Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp), cornerRadius = 22.dp) {
            Row(Modifier.padding(start = 14.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    canvasText(CanvasCopy.Following, name),
                    color = HuddlePalette.orbital.accent,
                    style = MaterialTheme.typography.labelSmall,
                )
                CanvasButton(canvasText(CanvasCopy.StopFollow), { onUiEvent(CanvasWorkspaceUiEvent.FollowPerson(null)) })
            }
        }
    }
}

@Composable
private fun BoxScope.CanvasWorkspaceInspector(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
    edge: Dp,
    headerBottom: Dp,
    maxWidth: Dp,
    maxHeight: Dp,
) {
    if (compact) {
        Box(Modifier.align(Alignment.BottomCenter).padding(start = edge, end = edge, bottom = 84.dp)) {
            CanvasSelectionTools(uiState, onUiEvent, compact = true)
        }
    } else {
        val bounds = unionBounds(uiState.selectedElements.map { it.bounds })
        val anchor = bounds?.let { uiState.viewport.screenAt(CanvasPoint(it.x + it.width, it.y)) }
        val contextX =
            ((anchor?.x ?: 0.0) + 20).coerceIn(
                edge.value.toDouble(),
                (maxWidth.value - INSPECTOR_WIDTH).coerceAtLeast(edge.value).toDouble(),
            )
        val maximumContextY = maxHeight.value - INSPECTOR_HEIGHT
        val contextY =
            (anchor?.y ?: headerBottom.value.toDouble()).coerceIn(
                headerBottom.value.toDouble(),
                maximumContextY.coerceAtLeast(headerBottom.value).toDouble(),
            )
        val availableHeight = maxHeight - contextY.dp - 84.dp
        Box(
            Modifier.align(Alignment.TopStart).offset(contextX.dp, contextY.dp).heightIn(
                max = availableHeight.coerceAtLeast(44.dp),
            ),
        ) {
            CanvasSelectionTools(uiState, onUiEvent, compact = false)
        }
    }
}

@Composable
private fun BoxScope.CanvasWorkspaceFeedback(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
    edge: Dp,
    headerBottom: Dp,
    gameHeaderHeight: Dp,
) {
    uiState.fileAction?.let { action ->
        CanvasFileActionCard(
            action,
            onUiEvent,
            Modifier
                .align(if (compact) Alignment.TopCenter else Alignment.BottomEnd)
                .padding(
                    start = edge,
                    end = edge,
                    top = if (compact) headerBottom + gameHeaderHeight + 12.dp else 0.dp,
                    bottom = if (compact) 0.dp else 96.dp,
                ).widthIn(max = 360.dp)
                .fillMaxWidth(),
        )
    }
    uiState.error?.let { message ->
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = headerBottom + gameHeaderHeight, start = edge, end = edge)
                .background(
                    Color(WORKSPACE_ERROR_BACKGROUND_ARGB),
                    androidx.compose.foundation.shape
                        .RoundedCornerShape(12.dp),
                ).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                message,
                modifier = Modifier.weight(1f),
                color = Color(WORKSPACE_ERROR_TEXT_ARGB),
                style = MaterialTheme.typography.bodySmall,
            )
            CanvasButton(canvasText(CanvasCopy.ErrorClose), { onUiEvent(CanvasWorkspaceUiEvent.DismissError) })
        }
    }
}

private const val WORKSPACE_HEADER_ARGB = 0xFF101010
private const val WORKSPACE_ERROR_BACKGROUND_ARGB = 0xFF3B2225
private const val WORKSPACE_ERROR_TEXT_ARGB = 0xFFFFB9BC
private const val INSPECTOR_WIDTH = 320
private const val INSPECTOR_HEIGHT = 440
