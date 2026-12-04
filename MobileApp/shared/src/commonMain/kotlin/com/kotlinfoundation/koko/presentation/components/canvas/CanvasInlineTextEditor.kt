package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.kotlinfoundation.koko.designsystem.theme.HuddleFontFamily
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

/** An uncommitted text object stays local until Done, at the position captured when insertion began. */
@Composable
internal fun CanvasInlineTextEditor(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    topInset: Dp,
) {
    val editor = state.editor ?: return
    val element = editor.elementId?.let { id -> state.elements.firstOrNull { it.id == id } }
    val content = element?.content as? CanvasContent.Text
    val note = editor.kind == CanvasAddKind.NOTE
    val widthInBoard = if (note) STICKY_NOTE_WIDTH else TEXT_BOX_WIDTH
    val heightInBoard = if (note) STICKY_NOTE_HEIGHT else TEXT_BOX_HEIGHT
    val camera = state.viewport
    val center = editor.insertionCenter ?: camera.center
    val bounds =
        element?.bounds ?: safeBounds(center.x - widthInBoard / 2, center.y - heightInBoard / 2, widthInBoard, heightInBoard)
    val origin = camera.screenAt(CanvasPoint(bounds.x, bounds.y))
    val accent = if (note) Color(0xFF007AFF) else HuddlePalette.orbital.accent
    val focus = remember(editor.elementId, editor.kind) { FocusRequester() }
    val matchingContent = if (note) element?.content is CanvasContent.Note else content != null
    val editableTarget = canEditInlineText(state, editor.elementId, matchingContent)
    val canSave = state.canEdit && state.shared.isConnected && editableTarget && editor.text.isNotBlank()
    val appearance =
        if (note) {
            val paper = Color((element?.content as? CanvasContent.Note)?.colorArgb ?: DEFAULT_NOTE_ARGB)
            val ink = if (paper.luminance() > BLACK_WHITE_CONTRAST_CROSSOVER) Color(0xFF17221B) else Color.White
            InlineTextFieldAppearance(
                ink,
                paper,
                MaterialTheme.typography.bodyLarge.copy(
                    color = ink,
                    fontSize = (18 * camera.zoom).sp,
                    lineHeight = (26 * camera.zoom).sp,
                ),
                canvasText(CanvasCopy.Note),
                accent,
            )
        } else {
            inlineTextAppearance(content, camera.zoom, state.colorArgb, accent)
        }
    if (LocalNavigationEventDispatcherOwner.current != null) {
        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            onBackCompleted = { onEvent(CanvasWorkspaceUiEvent.DismissEditor) },
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        // Consume board taps beneath the editor so they cannot draw or move the selected object.
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
        val edge = 8.dp
        val availableWidth = (maxWidth - edge * 2).coerceAtLeast(1.dp)
        val width = (bounds.width * camera.zoom).dp.coerceIn(minOf(if (note) 120.dp else 200.dp, availableWidth), availableWidth)
        val availableHeight = (maxHeight - 64.dp).coerceAtLeast(32.dp)
        val height = (bounds.height * camera.zoom).dp.coerceIn(minOf(64.dp, availableHeight), availableHeight)
        val maxX = (maxWidth - width - edge).coerceAtLeast(0.dp)
        val maxY = (maxHeight - height - 56.dp).coerceAtLeast(0.dp)
        val x = origin.x.dp.coerceIn(minOf(edge, maxX), maxX)
        val y = origin.y.dp.coerceIn(minOf(topInset, maxY), maxY)
        Column(
            Modifier.absoluteOffset(x, y).width(width),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CanvasInlineTextField(
                editor.text,
                onEvent,
                appearance,
                height,
                focus,
                canSave,
                note,
            )
            CanvasGlassSurface(cornerRadius = 24.dp) {
                Row(Modifier.padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    InlineTextAction(canvasText(CanvasCopy.Cancel), { onEvent(CanvasWorkspaceUiEvent.DismissEditor) })
                    InlineTextAction(canvasText(CanvasCopy.Done), { onEvent(CanvasWorkspaceUiEvent.SaveEditor) }, canSave, accent)
                }
            }
        }
    }
    LaunchedEffect(focus) { focus.requestFocus() }
}

@Composable
private fun inlineTextAppearance(
    content: CanvasContent.Text?,
    zoom: Double,
    colorArgb: Long,
    accent: Color,
): InlineTextFieldAppearance {
    val label = canvasText(CanvasCopy.Text)
    val textSize = ((content?.fontSize ?: DEFAULT_TEXT_FONT_SIZE) * zoom).coerceIn(16.0, 36.0)
    val ink = Color(content?.colorArgb ?: colorArgb).copy(alpha = 1f)
    // The document color can match the board, an imported photo, or ink under the insertion point.
    val paper = if (ink.luminance() < BLACK_WHITE_CONTRAST_CROSSOVER) Color.White else Color.Black
    val textStyle =
        MaterialTheme.typography.bodyLarge.copy(
            color = ink,
            fontSize = textSize.sp,
            lineHeight = (textSize * 1.35).sp,
        )
    return InlineTextFieldAppearance(ink, paper, textStyle, label, accent)
}

private fun canEditInlineText(
    state: CanvasWorkspaceUiState,
    elementId: String?,
    matchingContent: Boolean,
): Boolean =
    elementId == null || (
        matchingContent && state.shared.leases[elementId].let { owner -> owner == null || owner == state.shared.userId }
    )

private class InlineTextFieldAppearance(
    val ink: Color,
    val paper: Color,
    val textStyle: TextStyle,
    val label: String,
    val accent: Color,
)

@Composable
private fun CanvasInlineTextField(
    text: String,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    appearance: InlineTextFieldAppearance,
    height: Dp,
    focus: FocusRequester,
    canSave: Boolean,
    note: Boolean,
) {
    val ink = appearance.ink
    val paper = appearance.paper
    val textStyle = appearance.textStyle
    val label = appearance.label
    val accent = appearance.accent
    var field by remember(focus) { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    BasicTextField(
        value = field,
        onValueChange = { next ->
            val accepted = next.copy(text = next.text.take(CanvasLimits.MAX_TEXT_LENGTH))
            val changed = field.text != accepted.text
            field = accepted
            if (changed) onEvent(CanvasWorkspaceUiEvent.EditorTextChanged(accepted.text))
        },
        textStyle = textStyle,
        cursorBrush = SolidColor(if (note) accent else ink),
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (note) Modifier.height(height) else Modifier.heightIn(min = minOf(44.dp, height), max = height))
                .background(paper, RoundedCornerShape(6.dp))
                .then(if (note) Modifier else Modifier.border(1.dp, accent, RoundedCornerShape(6.dp)))
                .focusRequester(focus)
                .semantics { contentDescription = label }
                .testTag("canvas-text-input")
                .onPreviewKeyEvent { event ->
                    when {
                        event.type != KeyEventType.KeyDown -> {
                            false
                        }

                        event.key == Key.Escape -> {
                            onEvent(CanvasWorkspaceUiEvent.DismissEditor)
                            true
                        }

                        event.key == Key.Enter && (event.isMetaPressed || event.isCtrlPressed) -> {
                            if (canSave) onEvent(CanvasWorkspaceUiEvent.SaveEditor)
                            true
                        }

                        else -> {
                            false
                        }
                    }
                }.padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun InlineTextAction(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    fill: Color = Color.Transparent,
) {
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(if (enabled) fill else fill.copy(alpha = 0.32f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .huddlePointer(enabled)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (fill == Color.Transparent || fill.luminance() < 0.3f) Color.White else Color.Black,
            fontFamily = HuddleFontFamily,
            fontSize = 14.sp,
        )
    }
}

// At this relative luminance black and white have equal contrast against the ink.
private const val BLACK_WHITE_CONTRAST_CROSSOVER = 0.179f
