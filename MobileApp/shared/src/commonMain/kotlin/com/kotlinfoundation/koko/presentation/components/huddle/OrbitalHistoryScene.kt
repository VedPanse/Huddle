package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.HuddleHistorySummary
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.orbital_history_open
import com.kotlinfoundation.koko.generated.resources.orbital_history_preview
import com.kotlinfoundation.koko.generated.resources.orbital_history_read_only
import com.kotlinfoundation.koko.presentation.components.drawing.SharedDrawingCanvas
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
) {
    val description = stringResource(Res.string.orbital_history_open, history.title)
    Surface(
        onClick = onOpen,
        enabled = enabled,
        shape = RoundedCornerShape(20.dp),
        color = HuddleStyle.colors.paper,
        modifier = modifier.fillMaxWidth().huddlePointer(enabled).semantics { contentDescription = description },
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SharedDrawingCanvas(
                strokes = history.preview.strokes,
                pendingPreviews = emptyList(),
                draftStroke = null,
                enabled = false,
                description = stringResource(Res.string.orbital_history_preview),
                onStrokeStarted = {},
                onStrokeMoved = {},
                onStrokeEnded = {},
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(HISTORY_CANVAS_ASPECT_RATIO)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.horizontalGradient(listOf(Color.Black, Color(HISTORY_GRADIENT_END_ARGB))))
                        .clearAndSetSemantics {},
            )
            Text(history.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                history.updatedAtEpochMillis.asFormattedDate(),
                style = MaterialTheme.typography.labelSmall,
                color = HuddleStyle.colors.muted,
            )
        }
    }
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

private const val HISTORY_GRADIENT_END_ARGB = 0xFF101B36

private const val HISTORY_CANVAS_ASPECT_RATIO = 4f / 3f
