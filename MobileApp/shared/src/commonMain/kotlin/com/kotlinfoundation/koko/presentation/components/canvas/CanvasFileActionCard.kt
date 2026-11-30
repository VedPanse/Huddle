package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_added
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_bytes
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_cancelled
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_cancelling
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_choosing
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_download
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_download_ready
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_export
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_export_ready
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_failed
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_import_file
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_import_photo
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_paused
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_preparing
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_receiving
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_retry
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_saving
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_verifying
import com.kotlinfoundation.koko.generated.resources.canvas_file_action_waiting
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Truthful, nonmodal file feedback. The runtime owns progress and decides which actions remain safe. */
@Composable
internal fun CanvasFileActionCard(
    state: CanvasFileActionUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    MaterialTheme(typography = Typography()) {
        CanvasGlassSurface(modifier.testTag("canvas-file-action").semantics { liveRegion = LiveRegionMode.Polite }) {
            Column(
                Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(fileActionTitle(state.kind), style = MaterialTheme.typography.titleSmall, color = Color.White)
                state.fileName?.let {
                    Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    fileActionMessage(state),
                    color = if (state.stage == CanvasFileActionStage.FAILED) Color(FILE_ACTION_FAILURE_ARGB) else HuddleStyle.colors.muted,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("canvas-file-action-message"),
                )
                if (state.isActive) {
                    FileActionProgress(state)
                }
                Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.canCancel) {
                        CanvasButton(canvasText(CanvasCopy.Cancel), { onEvent(CanvasWorkspaceUiEvent.CancelFileAction(state.id)) })
                    }
                    if (state.canRetry) {
                        CanvasButton(
                            stringResource(Res.string.canvas_file_action_retry),
                            { onEvent(CanvasWorkspaceUiEvent.RetryFileAction(state.id)) },
                            strong = true,
                        )
                    }
                    if (!state.isActive) {
                        CanvasButton(canvasText(CanvasCopy.Close), { onEvent(CanvasWorkspaceUiEvent.DismissFileAction(state.id)) })
                    }
                }
            }
        }
    }
}

@Composable
private fun fileActionTitle(kind: CanvasFileActionKind): String =
    stringResource(
        when (kind) {
            CanvasFileActionKind.IMPORT_PHOTO -> Res.string.canvas_file_action_import_photo
            CanvasFileActionKind.IMPORT_FILE -> Res.string.canvas_file_action_import_file
            CanvasFileActionKind.DOWNLOAD -> Res.string.canvas_file_action_download
            CanvasFileActionKind.EXPORT -> Res.string.canvas_file_action_export
        },
    )

@Composable
private fun fileActionMessage(state: CanvasFileActionUiState): String =
    if (state.stage in setOf(CanvasFileActionStage.FAILED, CanvasFileActionStage.PAUSED) && state.error != null) {
        state.error
    } else {
        stringResource(fileActionMessageResource(state.stage, state.kind))
    }

private fun fileActionMessageResource(
    stage: CanvasFileActionStage,
    kind: CanvasFileActionKind,
): StringResource =
    when (stage) {
        CanvasFileActionStage.CHOOSING -> Res.string.canvas_file_action_choosing
        CanvasFileActionStage.PREPARING -> Res.string.canvas_file_action_preparing
        CanvasFileActionStage.WAITING_FOR_PEER -> Res.string.canvas_file_action_waiting
        CanvasFileActionStage.RECEIVING -> Res.string.canvas_file_action_receiving
        CanvasFileActionStage.PAUSED -> Res.string.canvas_file_action_paused
        CanvasFileActionStage.VERIFYING -> Res.string.canvas_file_action_verifying
        CanvasFileActionStage.SAVING -> Res.string.canvas_file_action_saving
        CanvasFileActionStage.CANCELLING -> Res.string.canvas_file_action_cancelling
        CanvasFileActionStage.CANCELLED -> Res.string.canvas_file_action_cancelled
        CanvasFileActionStage.FAILED -> Res.string.canvas_file_action_failed
        CanvasFileActionStage.SUCCEEDED -> fileActionSuccessResource(kind)
    }

private fun fileActionSuccessResource(kind: CanvasFileActionKind): StringResource =
    when (kind) {
        CanvasFileActionKind.IMPORT_PHOTO, CanvasFileActionKind.IMPORT_FILE -> Res.string.canvas_file_action_added
        CanvasFileActionKind.DOWNLOAD -> Res.string.canvas_file_action_download_ready
        CanvasFileActionKind.EXPORT -> Res.string.canvas_file_action_export_ready
    }

private const val FILE_ACTION_FAILURE_ARGB = 0xFFFFB9BC

@Composable
private fun FileActionProgress(state: CanvasFileActionUiState) {
    val total = state.totalBytes
    if (total != null && state.stage in FILE_TRANSFER_STAGES) {
        LinearProgressIndicator(
            progress = { state.receivedBytes.toFloat() / total },
            modifier = Modifier.fillMaxWidth().testTag("canvas-file-transfer-progress"),
            color = HuddlePalette.orbital.accent,
            trackColor = Color.White.copy(alpha = 0.08f),
        )
        Text(
            stringResource(Res.string.canvas_file_action_bytes, fileProgressSize(state.receivedBytes), fileProgressSize(total)),
            color = HuddleStyle.colors.muted,
            style = MaterialTheme.typography.labelSmall,
        )
    } else {
        LinearProgressIndicator(
            Modifier.fillMaxWidth(),
            color = HuddlePalette.orbital.accent,
            trackColor = Color.White.copy(alpha = 0.08f),
        )
    }
}

private val FILE_TRANSFER_STAGES = setOf(CanvasFileActionStage.RECEIVING, CanvasFileActionStage.PAUSED, CanvasFileActionStage.VERIFYING)
private const val KIBIBYTE = 1024
private const val MEBIBYTE = KIBIBYTE * KIBIBYTE

private fun fileProgressSize(bytes: Int): String =
    when {
        bytes >= MEBIBYTE -> "${bytes / MEBIBYTE}.${(bytes % MEBIBYTE) * DECIMAL_DIGITS / MEBIBYTE} MiB"
        bytes >= KIBIBYTE -> "${bytes / KIBIBYTE} KiB"
        else -> "$bytes B"
    }

private const val DECIMAL_DIGITS = 10
