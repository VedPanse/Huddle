package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalProfilePhoto
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

private val SidebarInk = Color(0xFFE6E6E8)
private val SidebarMuted = Color(0xFF8E8E93)

/** The current canvas, real saved history and admitted participants share a quiet desktop rail. */
@Composable
internal fun CanvasWorkspaceSidebar(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .width(216.dp)
                .fillMaxHeight()
                .background(Color(SIDEBAR_BACKGROUND_ARGB))
                .drawBehind {
                    val stroke = 1.dp.toPx()
                    val edge = size.width - stroke / 2f
                    drawLine(Color(SIDEBAR_BORDER_ARGB), Offset(x = edge, y = 0f), Offset(x = edge, y = size.height), strokeWidth = stroke)
                }.testTag("canvas-sidebar"),
    ) {
        CanvasSidebarHeader(onEvent)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CanvasSidebarSectionLabel(canvasText(CanvasCopy.CurrentHuddle))
            CanvasSidebarRow(
                label = state.shared.document.title.ifBlank { canvasText(CanvasCopy.Canvas) },
                onClick = { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MORE)) },
                leading = { CanvasChromeGlyph(CanvasChromeIcon.DRAW, SidebarInk, Modifier.size(20.dp)) },
                modifier = Modifier.testTag("canvas-sidebar-current"),
                selected = true,
            )
            CanvasSidebarRow(
                label = canvasText(CanvasCopy.History),
                onClick = { onEvent(CanvasWorkspaceUiEvent.OpenHistory) },
                leading = { CanvasChromeGlyph(CanvasChromeIcon.HISTORY, SidebarInk, Modifier.size(20.dp)) },
                modifier = Modifier.testTag("canvas-sidebar-history"),
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CanvasSidebarSectionLabel(canvasText(CanvasCopy.People), Modifier.weight(1f))
                CanvasChromeIconButton(
                    CanvasChromeIcon.PEOPLE,
                    canvasText(CanvasCopy.People),
                    { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PEOPLE)) },
                    Modifier.testTag("canvas-sidebar-people"),
                    selected = state.panel == CanvasPanel.PEOPLE,
                )
            }
            state.shared.people.forEach { person ->
                val presence = state.shared.presence.firstOrNull { it.personId == person.id }
                CanvasSidebarRow(
                    label = person.name,
                    onClick = { onEvent(CanvasWorkspaceUiEvent.JumpToPerson(person.id)) },
                    leading = { OrbitalProfilePhoto(person.photoBytes, Modifier.size(28.dp), person.orbColor) },
                    modifier = Modifier.testTag("canvas-sidebar-person-${person.id}"),
                    enabled = presence?.viewport != null || presence?.cursor != null,
                )
            }
        }
    }
}

@Composable
private fun CanvasSidebarSectionLabel(
    label: String,
    modifier: Modifier = Modifier,
) {
    Text(
        label,
        modifier = modifier.padding(start = 10.dp, top = 4.dp, bottom = 6.dp),
        color = SidebarMuted,
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CanvasSidebarRow(
    label: String,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) Color(SIDEBAR_SELECTION_ARGB) else Color.Transparent)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .huddlePointer(enabled)
                .semantics(mergeDescendants = true) { this.selected = selected }
                .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        leading()
        Text(
            label,
            modifier = Modifier.weight(1f),
            color = if (enabled) SidebarInk else SidebarMuted,
            fontFamily = FontFamily.SansSerif,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private const val SIDEBAR_BACKGROUND_ARGB = 0xFF151515
private const val SIDEBAR_BORDER_ARGB = 0xFF282828
private const val SIDEBAR_SELECTION_ARGB = 0xFF2B2B2D

@Composable
private fun CanvasSidebarHeader(onEvent: (CanvasWorkspaceUiEvent) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CanvasChromeIconButton(
            CanvasChromeIcon.SIDEBAR,
            canvasText(CanvasCopy.HideSidebar),
            { onEvent(CanvasWorkspaceUiEvent.SidebarVisibilityChanged(false)) },
            Modifier.testTag("canvas-hide-sidebar"),
        )
        Text(
            canvasText(CanvasCopy.Huddles),
            color = SidebarInk,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
