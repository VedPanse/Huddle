package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffState
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_accept
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_cancel
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_changing_title
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_committing_peer
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_committing_source
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_foreground
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_irreversible
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_media_required
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_observer_offer
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_offer_title
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_preparing
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_preserved
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_quiescing
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_ready_peer
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_ready_source
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_reject
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_retry
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_source_offer
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_target_offer
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_title
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffUiEvent
import org.jetbrains.compose.resources.stringResource

/**
 * Role-specific foreground transfer feedback. The surrounding inspector owns scrolling and glass;
 * this content exposes no dismiss action while transfer completion is unresolved.
 */
@Composable
internal fun CanvasHostHandoffPanel(
    state: NearbyHostHandoffState,
    sourceHostName: String,
    successorName: String,
    onEvent: (CanvasHostHandoffUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().testTag("canvas-host-handoff"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(handoffTitle(state), color = HuddleStyle.colors.ink, style = MaterialTheme.typography.titleSmall)
        Text(
            handoffStageMessage(state, sourceHostName, successorName),
            color = HuddleStyle.colors.ink,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("canvas-host-handoff-status").semantics { liveRegion = LiveRegionMode.Polite },
        )
        Text(
            stringResource(Res.string.canvas_handoff_preserved),
            color = HuddleStyle.colors.muted,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            stringResource(Res.string.canvas_handoff_media_required),
            color = HuddleStyle.colors.muted,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            stringResource(
                if (state.stage == NearbyHostHandoffStage.COMMITTING) {
                    Res.string.canvas_handoff_irreversible
                } else {
                    Res.string.canvas_handoff_foreground
                },
            ),
            color = HuddleStyle.colors.muted,
            style = MaterialTheme.typography.labelSmall,
        )
        state.error?.let { error ->
            Text(
                error,
                color = Color(HANDOFF_ERROR_ARGB),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("canvas-host-handoff-error").semantics { liveRegion = LiveRegionMode.Assertive },
            )
        }
        HandoffActions(state, onEvent)
    }
}

@Composable
private fun HandoffActions(
    state: NearbyHostHandoffState,
    onEvent: (CanvasHostHandoffUiEvent) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.canAccept) {
            CanvasButton(
                stringResource(Res.string.canvas_handoff_accept),
                { onEvent(CanvasHostHandoffUiEvent.Accept(state.proposalId)) },
                Modifier.testTag("canvas-host-handoff-accept"),
                strong = true,
            )
            CanvasButton(
                stringResource(Res.string.canvas_handoff_reject),
                { onEvent(CanvasHostHandoffUiEvent.Reject(state.proposalId)) },
                Modifier.testTag("canvas-host-handoff-reject"),
            )
        } else if (state.canCancel) {
            CanvasButton(
                stringResource(Res.string.canvas_handoff_cancel),
                { onEvent(CanvasHostHandoffUiEvent.Cancel(state.proposalId)) },
                Modifier.testTag("canvas-host-handoff-cancel"),
            )
        }
        if (state.isSourceHost && state.stage == NearbyHostHandoffStage.COMMITTING) {
            CanvasButton(
                stringResource(Res.string.canvas_handoff_retry),
                { onEvent(CanvasHostHandoffUiEvent.Commit(state.proposalId)) },
                Modifier.testTag("canvas-host-handoff-retry"),
                strong = true,
            )
        }
    }
}

@Composable
private fun handoffTitle(state: NearbyHostHandoffState): String =
    stringResource(
        when {
            state.canAccept -> Res.string.canvas_handoff_offer_title
            state.isSourceHost -> Res.string.canvas_handoff_title
            else -> Res.string.canvas_handoff_changing_title
        },
    )

@Composable
private fun handoffStageMessage(
    state: NearbyHostHandoffState,
    sourceHostName: String,
    successorName: String,
): String =
    when (state.stage) {
        NearbyHostHandoffStage.OFFERED -> {
            when {
                state.isSourceHost -> stringResource(Res.string.canvas_handoff_source_offer, successorName)
                state.isSuccessor -> stringResource(Res.string.canvas_handoff_target_offer, sourceHostName)
                else -> stringResource(Res.string.canvas_handoff_observer_offer, sourceHostName, successorName)
            }
        }

        NearbyHostHandoffStage.QUIESCING -> {
            stringResource(Res.string.canvas_handoff_quiescing)
        }

        NearbyHostHandoffStage.PREPARING -> {
            stringResource(Res.string.canvas_handoff_preparing)
        }

        NearbyHostHandoffStage.READY -> {
            stringResource(
                if (state.isSourceHost) Res.string.canvas_handoff_ready_source else Res.string.canvas_handoff_ready_peer,
            )
        }

        NearbyHostHandoffStage.COMMITTING -> {
            stringResource(
                if (state.isSourceHost) Res.string.canvas_handoff_committing_source else Res.string.canvas_handoff_committing_peer,
            )
        }
    }

private const val HANDOFF_ERROR_ARGB = 0xFFFFB9BC
