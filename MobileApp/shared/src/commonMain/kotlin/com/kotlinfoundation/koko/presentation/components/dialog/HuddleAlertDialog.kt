package com.kotlinfoundation.koko.presentation.components.dialog

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.DialogProperties

/** Presentation slots shared by the native Material dialog and the browser's single-scene host. */
class HuddleDialogContent internal constructor(
    val onDismissRequest: () -> Unit,
    val confirmButton: @Composable () -> Unit,
    val modifier: Modifier,
    val dismissButton: (@Composable () -> Unit)?,
    val title: (@Composable () -> Unit)?,
    val text: (@Composable () -> Unit)?,
    val containerColor: Color,
    val properties: DialogProperties,
)

/** Allows the browser to host modal content without creating another Compose semantics owner. */
interface HuddleDialogPresenter {
    @Composable
    fun Present(content: HuddleDialogContent)
}

/** Defaults to the unmodified native Material implementation. */
val LocalHuddleDialogPresenter = staticCompositionLocalOf<HuddleDialogPresenter> { MaterialDialogPresenter }

/** Native platforms retain Material's dialog; browsers may provide an equivalent modal host. */
@Composable
internal fun HuddleAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = AlertDialogDefaults.containerColor,
    properties: DialogProperties = DialogProperties(),
) {
    LocalHuddleDialogPresenter.current.Present(
        HuddleDialogContent(onDismissRequest, confirmButton, modifier, dismissButton, title, text, containerColor, properties),
    )
}

private object MaterialDialogPresenter : HuddleDialogPresenter {
    @Composable
    override fun Present(content: HuddleDialogContent) {
        AlertDialog(
            onDismissRequest = content.onDismissRequest,
            confirmButton = content.confirmButton,
            modifier = content.modifier,
            dismissButton = content.dismissButton,
            title = content.title,
            text = content.text,
            containerColor = content.containerColor,
            properties = content.properties,
        )
    }
}
