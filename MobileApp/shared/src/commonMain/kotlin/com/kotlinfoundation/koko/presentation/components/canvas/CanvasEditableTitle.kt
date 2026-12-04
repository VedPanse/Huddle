package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.designsystem.theme.HuddleFontFamily
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.roundToInt

private val titleStyle = TextStyle(color = Color.White, fontFamily = HuddleFontFamily, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)

@Composable
internal fun CanvasEditableTitle(
    state: CanvasWorkspaceUiState,
    title: String,
    more: String,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    val editable = state.canEdit && state.shared.isConnected && !state.shared.isOpening && state.activeGameId == null
    var original by remember(state.document.id, editable) { mutableStateOf<String?>(null) }
    val editing = original
    if (editing != null) {
        InlineTitleInput(title, onFinish = { input ->
            original = null
            if (input != null && input != editing) {
                if ((editing.isNotEmpty() || input != title) && CanvasDocument.isValidTitle(input)) {
                    onEvent(CanvasWorkspaceUiEvent.RenameHuddle(input, expectedTitle = editing))
                }
            }
        })
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f, fill = false).widthIn(max = 142.dp)) {
            CanvasChromeTapTarget(
                canvasText(CanvasCopy.Rename),
                { original = state.document.title },
                enabled = editable,
                modifier = Modifier.testTag("canvas-title"),
            ) {
                Text(title, style = titleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!state.shared.isOpening && (state.shared.readOnly || state.replayIndex != null)) {
                Text(canvasText(CanvasCopy.ReadOnlyBadge), color = Color.LightGray, fontSize = 10.sp)
            }
        }
        var anchor by remember { mutableStateOf(IntRect.Zero) }
        Box(
            Modifier.onGloballyPositioned {
                val bounds = it.boundsInWindow()
                anchor = IntRect(bounds.left.roundToInt(), bounds.top.roundToInt(), bounds.right.roundToInt(), bounds.bottom.roundToInt())
            },
        ) {
            CanvasChromeTapTarget(
                "$title, $more",
                { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MORE)) },
                Modifier.canvasMenuAnchor(CanvasPanel.MORE).testTag("canvas-board-menu"),
                enabled = !state.shared.isOpening,
                selected = state.panel == CanvasPanel.MORE,
            ) {
                Box(Modifier.size(20.dp).background(Color(TITLE_MENU_INDICATOR_ARGB), CircleShape), contentAlignment = Alignment.Center) {
                    CanvasChromeGlyph(CanvasChromeIcon.CHEVRON_DOWN, Color.LightGray, Modifier.size(12.dp))
                }
            }
            CanvasBoardDropdown(state, onEvent, anchor) {
                onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MORE))
                original = state.document.title
            }
        }
    }
}

@Composable
private fun InlineTitleInput(
    title: String,
    onFinish: (String?) -> Unit,
) {
    var value by remember { mutableStateOf(TextFieldValue(title, TextRange(0, title.length))) }
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    fun finish(save: Boolean) {
        if (finished) return
        finished = true
        onFinish(if (save) value.text.trim() else null)
    }
    Row(Modifier.widthIn(max = 178.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = value,
            onValueChange = { if (it.text.length <= CanvasDocument.MAX_TITLE_LENGTH) value = it },
            modifier =
                Modifier
                    .widthIn(max = 126.dp)
                    .weight(1f, fill = false)
                    .focusRequester(focus)
                    .onFocusChanged {
                        if (focused && !it.isFocused) finish(true)
                        focused = it.isFocused
                    }.onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.Escape)) {
                            finish(it.key == Key.Enter)
                            true
                        } else {
                            false
                        }
                    }.onKeyEvent { true }
                    .testTag("canvas-name-input"),
            singleLine = true,
            textStyle = titleStyle,
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { finish(true) }),
        )
        CanvasChromeIconButton(CanvasChromeIcon.CHECK, canvasText(CanvasCopy.Save), { finish(true) })
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

private const val TITLE_MENU_INDICATOR_ARGB = 0xFF29292C
