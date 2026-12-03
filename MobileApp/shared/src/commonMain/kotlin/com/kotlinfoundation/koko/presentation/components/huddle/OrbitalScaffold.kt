package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.group_heading
import com.kotlinfoundation.koko.generated.resources.huddle_reconnect
import com.kotlinfoundation.koko.generated.resources.huddle_reconnect_description
import com.kotlinfoundation.koko.generated.resources.huddle_reconnect_title
import com.kotlinfoundation.koko.generated.resources.nearby_edit_profile
import com.kotlinfoundation.koko.generated.resources.orbital_back
import com.kotlinfoundation.koko.generated.resources.orbital_canvas_heading
import com.kotlinfoundation.koko.generated.resources.orbital_history_heading
import com.kotlinfoundation.koko.generated.resources.orbital_join_heading
import com.kotlinfoundation.koko.generated.resources.orbital_studio
import com.kotlinfoundation.koko.generated.resources.orbital_tools_heading
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import org.jetbrains.compose.resources.stringResource

/** Native colour fields continue behind each scene instead of framing the canvas in a card. */
internal fun Modifier.orbitalAtmosphere(stage: HuddleStage): Modifier =
    when (stage) {
        HuddleStage.ROOM -> {
            background(
                Brush.verticalGradient(
                    0f to Color(ROOM_GRADIENT_START_ARGB),
                    ROOM_WARM_STOP to Color(ROOM_GRADIENT_WARM_ARGB),
                    ROOM_MID_STOP to Color(ROOM_GRADIENT_MID_ARGB),
                    ROOM_WINE_STOP to Color(ROOM_GRADIENT_WINE_ARGB),
                    1f to Color(ROOM_GRADIENT_END_ARGB),
                ),
            )
        }

        HuddleStage.CANVAS, HuddleStage.HISTORY -> {
            background(Brush.horizontalGradient(listOf(Color.Black, Color(CANVAS_GRADIENT_MID_ARGB), Color(CANVAS_GRADIENT_END_ARGB))))
        }

        else -> {
            background(Color.Black)
        }
    }

/** Small app-level labels preserve the reference's quiet top edge. */
@Composable
internal fun OrbitalHeader(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = orbitalHeaderTitle(state.stage)
    Row(
        modifier.heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.showsHeaderBack()) {
            TextButton(onClick = { onEvent(HuddleUiEvent.Back) }, modifier = Modifier.size(48.dp).huddlePointer()) {
                OrbitalVectorIcon(OrbitalIcon.Back, stringResource(Res.string.orbital_back), Modifier.size(18.dp))
            }
        }
        if (title == null) {
            Spacer(Modifier.weight(1f))
        } else {
            Text(title, style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.ink, modifier = Modifier.weight(1f))
        }
        if (state.stage == HuddleStage.NEARBY && state.nearby != null) {
            TextButton(
                onClick = { onEvent(HuddleUiEvent.EditProfile) },
                enabled = !state.isWorking && !state.nearby.isLoadingProfile,
                modifier =
                    Modifier.huddlePointer(!state.isWorking && !state.nearby.isLoadingProfile),
            ) {
                OrbitalProfilePhoto(
                    state.nearby.profile
                        ?.photoBytes
                        .orEmpty(),
                    Modifier.size(32.dp),
                    color = state.nearby.profile?.orbColor ?: com.kotlinfoundation.koko.domain.model.OrbColor.EMERALD,
                    animated = false,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    state.nearby.profile?.displayName ?: stringResource(Res.string.nearby_edit_profile),
                    style = MaterialTheme.typography.labelMedium,
                    color = HuddleStyle.colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 200.dp),
                )
            }
        }
    }
}

@Composable
internal fun ReconnectNotice(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().background(HuddleStyle.colors.paper, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(Res.string.huddle_reconnect_title), style = MaterialTheme.typography.labelLarge)
        Text(
            state.actionError ?: state.room.error ?: stringResource(Res.string.huddle_reconnect_description),
            style = MaterialTheme.typography.bodySmall,
            color = HuddleStyle.colors.muted,
        )
        TextButton(
            enabled = !state.isWorking,
            onClick = {
                onEvent(HuddleUiEvent.Reconnect)
            },
            modifier = Modifier.huddlePointer(!state.isWorking),
        ) { Text(stringResource(Res.string.huddle_reconnect)) }
    }
}

private const val ROOM_GRADIENT_START_ARGB = 0xFF9C9685
private const val ROOM_GRADIENT_WARM_ARGB = 0xFF9E7E73
private const val ROOM_GRADIENT_MID_ARGB = 0xFF4A343D
private const val ROOM_GRADIENT_WINE_ARGB = 0xFF5C2E43
private const val ROOM_GRADIENT_END_ARGB = 0xFFFF525A
private const val CANVAS_GRADIENT_MID_ARGB = 0xFF050D14
private const val CANVAS_GRADIENT_END_ARGB = 0xFF101B36
private const val ROOM_WARM_STOP = .25f
private const val ROOM_WINE_STOP = .69f
private const val ROOM_MID_STOP = .5f

@Composable
private fun orbitalHeaderTitle(stage: HuddleStage): String? =
    when (stage) {
        HuddleStage.ENTRY -> "HUDDLE"
        HuddleStage.JOIN -> stringResource(Res.string.orbital_join_heading)
        HuddleStage.NEARBY -> null
        HuddleStage.GROUP -> stringResource(Res.string.group_heading)
        HuddleStage.ROOM -> stringResource(Res.string.orbital_studio)
        HuddleStage.CANVAS -> stringResource(Res.string.orbital_canvas_heading)
        HuddleStage.TOOLS -> stringResource(Res.string.orbital_tools_heading)
        HuddleStage.HISTORY -> stringResource(Res.string.orbital_history_heading)
    }

private fun HuddleUiState.showsHeaderBack(): Boolean =
    when (stage) {
        HuddleStage.JOIN, HuddleStage.TOOLS, HuddleStage.HISTORY -> true
        HuddleStage.NEARBY -> canGoBack
        else -> false
    }
