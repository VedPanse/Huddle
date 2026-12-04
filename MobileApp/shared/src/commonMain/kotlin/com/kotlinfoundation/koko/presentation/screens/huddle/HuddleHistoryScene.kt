package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_archive_back
import com.kotlinfoundation.koko.generated.resources.canvas_edit_copy
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalHistoryScene
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceNotice
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun HuddleHistoryScene(
    uiState: HuddleUiState,
    onUiEvent: (HuddleUiEvent) -> Unit,
    scene: Modifier,
    notice: CanvasWorkspaceNotice? = null,
) {
    if (uiState.selectedHistory == null) {
        val headerInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        Column(scene) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(headerInsets).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        onUiEvent(HuddleUiEvent.Back)
                    },
                    modifier = Modifier.huddlePointer(),
                ) { Text(stringResource(Res.string.canvas_archive_back)) }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = {
                        onUiEvent(HuddleUiEvent.DuplicateSavedCanvas)
                    },
                    modifier = Modifier.huddlePointer(),
                ) { Text(stringResource(Res.string.canvas_edit_copy)) }
            }
            CanvasWorkspaceScreen(
                uiState = uiState.workspace,
                onUiEvent = { onUiEvent(HuddleUiEvent.Workspace(it)) },
                modifier = Modifier.weight(1f),
                safeInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                notice = notice,
            )
        }
    } else {
        OrbitalHistoryScene(uiState, scene)
    }
}
