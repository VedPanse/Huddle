package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_leave
import com.kotlinfoundation.koko.generated.resources.huddle_cancel
import com.kotlinfoundation.koko.generated.resources.session_add_current
import com.kotlinfoundation.koko.generated.resources.session_choose_body
import com.kotlinfoundation.koko.generated.resources.session_choose_title
import com.kotlinfoundation.koko.generated.resources.session_leave_body
import com.kotlinfoundation.koko.generated.resources.session_leave_title
import com.kotlinfoundation.koko.generated.resources.session_leaving
import com.kotlinfoundation.koko.generated.resources.session_saving
import com.kotlinfoundation.koko.generated.resources.session_switch_action
import com.kotlinfoundation.koko.generated.resources.session_switch_body
import com.kotlinfoundation.koko.generated.resources.session_switch_title
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import org.jetbrains.compose.resources.stringResource

internal data class SessionDeparture(
    val person: PeerProfile? = null,
    val canAdd: Boolean = false,
)

@Composable
internal fun HuddleDepartureDialog(
    choice: SessionDeparture,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onConfirm: () -> Unit,
) {
    val person = choice.person
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    choice.canAdd && person != null -> stringResource(Res.string.session_choose_title, person.displayName)
                    person == null -> stringResource(Res.string.session_leave_title)
                    else -> stringResource(Res.string.session_switch_title)
                },
            )
        },
        text = {
            if (choice.canAdd) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.session_choose_body))
                    TextButton(onClick = onAdd, modifier = Modifier.huddlePointer()) {
                        Text(stringResource(Res.string.session_add_current))
                    }
                }
            } else {
                Text(
                    if (person ==
                        null
                    ) {
                        stringResource(Res.string.session_leave_body)
                    } else {
                        stringResource(Res.string.session_switch_body, person.displayName)
                    },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.huddlePointer().testTag("confirm-session-departure")) {
                Text(stringResource(if (person == null) Res.string.canvas_leave else Res.string.session_switch_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.huddle_cancel)) }
        },
        containerColor = HuddleStyle.colors.paper,
    )
}

@Composable
internal fun HuddleDepartureProgress(leaving: Boolean) {
    AlertDialog(
        onDismissRequest = {},
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(stringResource(if (leaving) Res.string.session_leaving else Res.string.session_saving))
            }
        },
        confirmButton = {},
        containerColor = HuddleStyle.colors.paper,
    )
}
