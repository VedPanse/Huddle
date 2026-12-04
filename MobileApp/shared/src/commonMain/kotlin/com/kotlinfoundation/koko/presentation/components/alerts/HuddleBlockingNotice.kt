package com.kotlinfoundation.koko.presentation.components.alerts

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.huddle_app_icon
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleAlertResult
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleSystemAlert
import com.kotlinfoundation.koko.presentation.components.alerts.LocalHuddleSystemAlertPresenter
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.painterResource

/** One decision per current blocking episode. Native alerts are installed only by the lifecycle entry. */
@Composable
internal fun HuddleBlockingNotice(
    alert: HuddleSystemAlert,
    onPrimary: () -> Unit,
    recoveryActions: List<HuddleNoticeAction>,
) {
    val presenter = LocalHuddleSystemAlertPresenter.current
    val currentPrimary by rememberUpdatedState(onPrimary)
    var answered by remember(alert.key) { mutableStateOf(false) }
    var nativeFailed by remember(alert.key, presenter) { mutableStateOf(false) }
    val choose: (HuddleAlertResult) -> Unit = { result ->
        // Close the application alert before requesting an OS permission or leaving for Settings.
        answered = true
        if (result == HuddleAlertResult.PRIMARY) currentPrimary()
    }
    if (answered) {
        HuddleInlineNotice(alert.title, alert.message, recoveryActions)
    } else if (presenter != null && !nativeFailed) {
        LaunchedEffect(alert.key, presenter) {
            // Fall back to the shared alert if native presentation fails.
            @Suppress("TooGenericExceptionCaught")
            try {
                choose(presenter.present(alert))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Napier.e("Could not show the system alert; using the shared alert.", error)
                nativeFailed = true
            }
        }
    } else {
        Dialog(
            onDismissRequest = { choose(HuddleAlertResult.SECONDARY) },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            HuddleBlockingAlertContent(alert, { choose(HuddleAlertResult.PRIMARY) }, { choose(HuddleAlertResult.SECONDARY) })
        }
    }
}

/** Shared fallback and headless design preview. Native targets normally use their own system alert. */
@Composable
internal fun HuddleBlockingAlertContent(
    alert: HuddleSystemAlert,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
) {
    Column(
        Modifier
            .widthIn(max = 300.dp)
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .background(Color(BLOCKING_NOTICE_BACKGROUND_ARGB), RoundedCornerShape(16.dp))
            .testTag("huddle-blocking-alert")
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Image(painterResource(Res.drawable.huddle_app_icon), contentDescription = null, modifier = Modifier.size(56.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                alert.title,
                style = HuddleNoticeText.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.testTag("huddle-blocking-title"),
            )
            Text(alert.message, style = HuddleNoticeText.copy(fontSize = 12.sp), modifier = Modifier.testTag("huddle-blocking-body"))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AlertButton(alert.primaryLabel, onPrimary, true)
            AlertButton(alert.secondaryLabel, onSecondary, false)
        }
    }
}

@Composable
private fun AlertButton(
    label: String,
    onClick: () -> Unit,
    primary: Boolean,
) {
    Button(
        onClick,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .huddlePointer()
                .testTag(if (primary) "huddle-blocking-primary" else "huddle-blocking-secondary"),
        shape = RoundedCornerShape(BLOCKING_ACTION_CORNER_PERCENT),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = if (primary) HuddleNoticeBlue else Color(BLOCKING_SECONDARY_ACTION_ARGB),
                contentColor = Color.White,
            ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, style = HuddleNoticeText.copy(color = Color.White))
    }
}

private const val BLOCKING_NOTICE_BACKGROUND_ARGB = 0xFF292929
private const val BLOCKING_ACTION_CORNER_PERCENT = 50
private const val BLOCKING_SECONDARY_ACTION_ARGB = 0xFF3B3B3B
