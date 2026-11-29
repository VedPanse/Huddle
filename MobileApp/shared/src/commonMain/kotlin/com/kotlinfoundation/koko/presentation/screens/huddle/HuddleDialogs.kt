package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.huddle_cancel
import com.kotlinfoundation.koko.generated.resources.huddle_clear
import com.kotlinfoundation.koko.generated.resources.huddle_clear_message
import com.kotlinfoundation.koko.generated.resources.huddle_clear_title
import com.kotlinfoundation.koko.generated.resources.huddle_close
import com.kotlinfoundation.koko.generated.resources.huddle_host
import com.kotlinfoundation.koko.generated.resources.huddle_name
import com.kotlinfoundation.koko.generated.resources.huddle_name_placeholder
import com.kotlinfoundation.koko.generated.resources.huddle_prototype_hint
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleAction
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleInvitePanel
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalConnectionField
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun HuddleInviteDialog(
    uiState: HuddleUiState,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onDismiss() },
        text = { HuddleInvitePanel(uiState.room.inviteLinks, onCopy = { onCopy(it) }) },
        confirmButton = {
            TextButton(
                onClick = { onDismiss() },
                modifier = Modifier.huddlePointer(),
            ) { Text(stringResource(Res.string.huddle_close)) }
        },
        containerColor = HuddleStyle.colors.paper,
    )
}

@Composable
internal fun HuddleCreateDialog(
    uiState: HuddleUiState,
    onUiEvent: (HuddleUiEvent) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text(stringResource(Res.string.huddle_host), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OrbitalConnectionField(
                    label = stringResource(Res.string.huddle_name),
                    value = uiState.displayName,
                    placeholder = stringResource(Res.string.huddle_name_placeholder),
                    enabled = !uiState.isWorking,
                    onValue = { onUiEvent(HuddleUiEvent.NameChanged(it)) },
                )
                Text(
                    stringResource(Res.string.huddle_prototype_hint),
                    color = HuddleStyle.colors.muted,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        },
        confirmButton = {
            HuddleAction(
                stringResource(Res.string.huddle_host),
                enabled = uiState.canCreate,
                onClick = {
                    onDismiss()
                    onUiEvent(HuddleUiEvent.Host)
                },
            )
        },
        dismissButton = {
            TextButton(
                onClick = { onDismiss() },
                modifier = Modifier.huddlePointer(),
            ) { Text(stringResource(Res.string.huddle_cancel)) }
        },
        containerColor = HuddleStyle.colors.paper,
    )
}

@Composable
internal fun HuddleClearDialog(
    onUiEvent: (HuddleUiEvent) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text(stringResource(Res.string.huddle_clear_title)) },
        text = { Text(stringResource(Res.string.huddle_clear_message)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onUiEvent(HuddleUiEvent.ClearBoard)
                },
                modifier = Modifier.huddlePointer(),
            ) { Text(stringResource(Res.string.huddle_clear)) }
        },
        dismissButton = {
            TextButton(
                onClick = { onDismiss() },
                modifier = Modifier.huddlePointer(),
            ) { Text(stringResource(Res.string.huddle_cancel)) }
        },
        containerColor = HuddleStyle.colors.paper,
    )
}
