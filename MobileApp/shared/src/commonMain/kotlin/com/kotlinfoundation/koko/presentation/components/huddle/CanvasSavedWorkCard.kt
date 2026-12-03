package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.generated.resources.Res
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
    wallet: Boolean = false,
) {
    HistoryCanvasTile(
        id = work.id,
        title = work.title,
        date = work.updatedAtEpochMillis.asFormattedDate(),
        description = stringResource(Res.string.canvas_saved_open, work.title),
        isPrivateDraft = work.kind == CanvasSavedWorkKind.DRAFT,
        enabled = enabled,
        onOpen = onOpen,
        preview = { previewModifier ->
            work.preview?.let { CanvasDocumentThumbnail(it, previewModifier, backgroundColor = Color.Transparent) }
        },
        modifier = modifier.testTag("saved-canvas-${work.id}"),
        wallet = wallet,
    )
}
