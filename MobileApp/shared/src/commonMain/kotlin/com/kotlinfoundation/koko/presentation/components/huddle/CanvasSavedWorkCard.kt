package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_saved_draft
import com.kotlinfoundation.koko.generated.resources.canvas_saved_huddle
import com.kotlinfoundation.koko.generated.resources.canvas_saved_open
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasDocumentThumbnail
import com.kotlinfoundation.koko.util.extensions.asFormattedDate
import org.jetbrains.compose.resources.stringResource

/** History pages load lightweight metadata; full documents and images are fetched only when opened. */
@Composable
internal fun CanvasSavedWorkCard(
    work: CanvasSavedWorkSummary,
    onOpen: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(Res.string.canvas_saved_open, work.title)
    Surface(
        onClick = onOpen,
        enabled = enabled,
        shape = RoundedCornerShape(20.dp),
        color = HuddleStyle.colors.paper,
        modifier = modifier.fillMaxWidth().huddlePointer(enabled).semantics { contentDescription = description },
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            work.preview?.let { preview ->
                CanvasDocumentThumbnail(preview, Modifier.fillMaxWidth().aspectRatio(HISTORY_CANVAS_ASPECT_RATIO))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(work.participants.size.coerceAtMost(MAX_HISTORY_PARTICIPANTS)) {
                    OrbitalOrb(Modifier.size(24.dp), animated = false)
                }
            }
            Text(
                work.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(
                    if (work.kind ==
                        CanvasSavedWorkKind.DRAFT
                    ) {
                        Res.string.canvas_saved_draft
                    } else {
                        Res.string.canvas_saved_huddle
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = HuddleStyle.colors.accent,
            )
            Text(
                work.updatedAtEpochMillis.asFormattedDate(),
                style = MaterialTheme.typography.labelSmall,
                color = HuddleStyle.colors.muted,
            )
        }
    }
}

private const val MAX_HISTORY_PARTICIPANTS = 4

private const val HISTORY_CANVAS_ASPECT_RATIO = 4f / 3f
