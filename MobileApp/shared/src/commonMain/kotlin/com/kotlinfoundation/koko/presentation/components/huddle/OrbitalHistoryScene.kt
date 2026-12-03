package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.HuddleHistorySummary
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.orbital_history_open
import com.kotlinfoundation.koko.generated.resources.orbital_history_read_only
import com.kotlinfoundation.koko.presentation.components.drawing.SharedDrawingCanvas
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasDocumentThumbnail
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import com.kotlinfoundation.koko.util.extensions.asFormattedDate
import org.jetbrains.compose.resources.stringResource

/** A bounded preview comes from accepted local history, never a fabricated past session. */
@Composable
internal fun OrbitalHistoryCard(
    history: HuddleHistorySummary,
    onOpen: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    wallet: Boolean = false,
) {
    val document = remember(history.id, history.preview) { CanvasDocument.fromLegacy(history.preview, history.id) }
    HistoryCanvasTile(
        id = history.id,
        title = history.title,
        date = history.updatedAtEpochMillis.asFormattedDate(),
        description = stringResource(Res.string.orbital_history_open, history.title),
        isPrivateDraft = false,
        enabled = enabled,
        onOpen = onOpen,
        preview = { CanvasDocumentThumbnail(document, it, backgroundColor = Color.Transparent) },
        modifier = modifier.testTag("saved-huddle-${history.id}"),
        wallet = wallet,
    )
}

/** Opening an archive renders its saved board and never changes admission to a live activity. */
@Composable
internal fun OrbitalHistoryScene(
    state: HuddleUiState,
    modifier: Modifier = Modifier,
) {
    val history = state.selectedHistory ?: return
    Column(modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(history.title, style = MaterialTheme.typography.titleLarge)
        Text(history.updatedAtEpochMillis.asFormattedDate(), style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.muted)
        SharedDrawingCanvas(
            strokes = history.board.strokes,
            pendingPreviews = emptyList(),
            draftStroke = null,
            enabled = false,
            description = stringResource(Res.string.orbital_history_read_only),
            onStrokeStarted = {},
            onStrokeMoved = {},
            onStrokeEnded = {},
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        Text(
            stringResource(Res.string.orbital_history_read_only),
            style = MaterialTheme.typography.labelMedium,
            color = HuddleStyle.colors.muted,
        )
    }
}

