package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_opening_huddle
import com.kotlinfoundation.koko.generated.resources.problem_generic_title
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleInlineNotice
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleNoticeAction
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasButton
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasCopy
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasDrawingToolbar
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasFileActionCard
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGameHeader
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassScene
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassSurface
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasRecoveryCard
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasSelectionTools
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasViewportControls
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspaceBackground
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspacePanels
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspaceSurface
import com.kotlinfoundation.koko.presentation.components.canvas.canvasGlassSource
import com.kotlinfoundation.koko.presentation.components.canvas.canvasText
import com.kotlinfoundation.koko.presentation.components.canvas.renderCanvasPng
import com.kotlinfoundation.koko.presentation.components.canvas.unionBounds
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import org.jetbrains.compose.resources.stringResource

/** Repository-free scene. All changes leave through typed editor events. */
@Composable
fun CanvasWorkspaceScreen(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
    notice: CanvasWorkspaceNotice? = null,
    safeInsets: WindowInsets = WindowInsets.safeDrawing,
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
                CanvasWorkspaceSurface(uiState, onUiEvent, Modifier.canvasGlassSource())
                CanvasWorkspaceContent(uiState, onUiEvent, notice, safeInsets)
            }
        }
    }
}

@Composable
private fun BoxWithConstraintsScope.CanvasWorkspaceContent(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    notice: CanvasWorkspaceNotice?,
    safeInsets: WindowInsets,
) {
    val insets = safeInsets.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val safeWidth = maxWidth - insets.calculateLeftPadding(direction) - insets.calculateRightPadding(direction)
    val compact = safeWidth < 600.dp
    val singleRow = safeWidth >= 750.dp
    val edge = if (safeWidth < 900.dp) 10.dp else 16.dp
    val headerBottom = insets.calculateTopPadding() + if (singleRow) 64.dp else 130.dp
    var gameHeaderHeight by remember(uiState.activeGameId) { mutableStateOf(0.dp) }
    val hasInspector =
        uiState.tool == CanvasTool.SELECT && uiState.selection.isNotEmpty() && uiState.panel == CanvasPanel.NONE &&
            uiState.editor == null
    CanvasWorkspaceHeader(
        uiState,
        onUiEvent,
        compact,
        singleRow,
        safeWidth < 400.dp,
        edge,
        Modifier.windowInsetsPadding(safeInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    )
    CanvasWorkspaceFloatingTools(
        uiState,
        onUiEvent,
        safeWidth < 1050.dp,
        edge,
        Modifier.windowInsetsPadding(safeInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
    )
    if (uiState.activeGame != null) {
        CanvasWorkspaceGame(uiState, onUiEvent, compact, headerBottom, edge, maxHeight) { gameHeaderHeight = it }
    }
    if (hasInspector && !uiState.shared.isOpening) {
        CanvasWorkspaceInspector(uiState, onUiEvent, compact, edge, headerBottom, maxWidth, maxHeight - insets.calculateBottomPadding())
    }
    if (!uiState.shared.isOpening) CanvasWorkspacePanels(uiState, onUiEvent, compact, headerBottom)
    if (uiState.shared.isOpening) {
        CanvasWorkspaceOpening(uiState, onUiEvent, edge, headerBottom + gameHeaderHeight, notice)
    } else {
        CanvasWorkspaceFeedback(uiState, onUiEvent, compact, edge, headerBottom, gameHeaderHeight, notice)
    }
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
    insetModifier: Modifier,
) {
    if (uiState.drawModeEnabled) {
        CanvasDrawingToolbar(uiState, onUiEvent, Modifier.align(Alignment.BottomCenter).then(insetModifier).padding(bottom = 16.dp))
    }
    CanvasViewportControls(
        uiState,
        onUiEvent,
        Modifier.align(Alignment.BottomStart).then(insetModifier).padding(
            start = edge,
            bottom =
                if (compact &&
                    uiState.drawModeEnabled
                ) {
                    116.dp
                } else {
                    16.dp
                },
        ),
        compact,
    )
    uiState.followPersonId?.let { id ->
        val name =
            uiState.shared.people
                .firstOrNull { it.id == id }
                ?.name
                .orEmpty()
        val bottom = if (uiState.drawModeEnabled) 120.dp else 16.dp
        CanvasGlassSurface(Modifier.align(Alignment.BottomCenter).then(insetModifier).padding(bottom = bottom), cornerRadius = 22.dp) {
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
    val bounds = unionBounds(uiState.selectedElements.map { it.bounds }) ?: return
    val placement = inspectorPlacement(bounds, uiState.viewport, compact, edge, headerBottom, maxWidth, maxHeight)
    Box(
        Modifier.absoluteOffset(placement.x, placement.top).width(placement.width).height(placement.height),
        contentAlignment = if (placement.openAbove) Alignment.BottomStart else Alignment.TopStart,
    ) {
        CanvasSelectionTools(uiState, onUiEvent, compact)
    }
}

private data class InspectorPlacement(
    val x: Dp,
    val top: Dp,
    val width: Dp,
    val height: Dp,
    val openAbove: Boolean,
)

private fun inspectorPlacement(
    bounds: CanvasBounds,
    camera: CanvasViewport,
    compact: Boolean,
    edge: Dp,
    headerBottom: Dp,
    maxWidth: Dp,
    maxHeight: Dp,
): InspectorPlacement {
    val topLeft = camera.screenAt(CanvasPoint(bounds.x, bounds.y))
    val bottomLeft = camera.screenAt(CanvasPoint(bounds.x, bounds.y + bounds.height))
    val menuWidth = minOf(276.dp, (maxWidth - edge * 2).coerceAtLeast(1.dp))
    val topLimit = minOf(headerBottom, (maxHeight - 44.dp).coerceAtLeast(0.dp))
    val bottomLimit = (maxHeight - 84.dp).coerceAtLeast(topLimit + 1.dp)
    val below = (bottomLeft.y.dp + 8.dp).coerceIn(topLimit, bottomLimit)
    val above = (topLeft.y.dp - 8.dp).coerceIn(topLimit, bottomLimit)
    val right = topLeft.x.dp + (bounds.width * camera.zoom).dp + 8.dp
    val left = topLeft.x.dp - menuWidth - 8.dp
    val maxX = (maxWidth - edge - menuWidth).coerceAtLeast(edge)
    val roomBelow = bottomLimit - below
    val roomAbove = above - topLimit
    val side = inspectorSide(compact, maxOf(roomAbove, roomBelow), right, left, edge..maxX)
    val x = side ?: topLeft.x.dp.coerceIn(edge, maxX)
    val openAbove = side == null && roomBelow < 344.dp && roomAbove > roomBelow
    val availableHeight =
        when {
            side != null -> bottomLimit - topLimit
            openAbove -> roomAbove
            else -> roomBelow
        }
    // An oversized selection can span the whole view. Keep its commands reachable along the bottom edge.
    val overlapSelection = availableHeight < 132.dp
    val regionTop =
        when {
            side != null -> topLeft.y.dp.coerceIn(topLimit, (bottomLimit - 344.dp).coerceAtLeast(topLimit))
            overlapSelection -> bottomLimit - minOf(280.dp, bottomLimit - topLimit)
            openAbove -> topLimit
            else -> below
        }
    val regionHeight = if (openAbove && !overlapSelection) roomAbove else bottomLimit - regionTop
    return InspectorPlacement(x, regionTop, menuWidth, regionHeight.coerceAtLeast(1.dp), openAbove)
}

private fun inspectorSide(
    compact: Boolean,
    verticalRoom: Dp,
    right: Dp,
    left: Dp,
    horizontal: ClosedRange<Dp>,
): Dp? =
    when {
        compact || verticalRoom >= 344.dp -> null
        right in horizontal -> right
        left in horizontal -> left
        else -> null
    }

@Composable
private fun BoxScope.CanvasWorkspaceFeedback(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
    edge: Dp,
    headerBottom: Dp,
    gameHeaderHeight: Dp,
    notice: CanvasWorkspaceNotice?,
) {
    if (uiState.error == null && uiState.fileAction == null && notice?.isVisible != true) {
        uiState.shared.recoveryMessage?.let { message ->
            CanvasRecoveryCard(
                message,
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = headerBottom + gameHeaderHeight + 12.dp, start = edge, end = edge)
                    .widthIn(max = 360.dp)
                    .fillMaxWidth(),
            )
        }
    }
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
    val noticeModifier =
        Modifier
            .align(Alignment.TopCenter)
            .padding(top = headerBottom + gameHeaderHeight, start = edge, end = edge)
    if (notice != null) {
        Box(noticeModifier.testTag("canvas-notice-slot")) { notice.content() }
    } else {
        uiState.error?.let { message ->
            CanvasWorkspaceError(
                message,
                onUiEvent,
                noticeModifier,
            )
        }
    }
}

@Composable
private fun BoxScope.CanvasWorkspaceOpening(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    edge: Dp,
    topInset: Dp,
    notice: CanvasWorkspaceNotice?,
) {
    val error = uiState.error?.takeUnless { it == OBSOLETE_OPENING_ERROR }
    Column(
        Modifier.align(Alignment.TopCenter).padding(top = topInset + 24.dp, start = edge, end = edge).widthIn(max = 600.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (notice != null) {
            Box(Modifier.fillMaxWidth().testTag("canvas-notice-slot")) { notice.content() }
        } else {
            error?.let { CanvasWorkspaceError(it, onUiEvent, Modifier.fillMaxWidth()) }
        }
        CanvasOpeningStatus()
    }
}

@Composable
private fun CanvasWorkspaceError(
    message: String,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    HuddleInlineNotice(
        title = stringResource(Res.string.problem_generic_title),
        body = message,
        actions = listOf(HuddleNoticeAction(canvasText(CanvasCopy.ErrorClose), { onUiEvent(CanvasWorkspaceUiEvent.DismissError) })),
        modifier = modifier.testTag("canvas-error"),
        outerPadding = PaddingValues(vertical = 8.dp),
    )
}

@Composable
private fun CanvasOpeningStatus(modifier: Modifier = Modifier) {
    Row(
        modifier.testTag("canvas-opening-status").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(14.dp), color = HuddleStyle.colors.muted, strokeWidth = 1.5.dp)
        Text(
            stringResource(Res.string.canvas_opening_huddle),
            color = HuddleStyle.colors.muted,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

private const val OBSOLETE_OPENING_ERROR = "Wait for the shared canvas to finish opening."
