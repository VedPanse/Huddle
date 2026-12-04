package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.nearby.HuddleTextMessage
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasMessageDraft
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasMessagesPhonePreview() = MessagesPreview()

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasMessagesDesktopPreview() = MessagesPreview()

@Composable
private fun MessagesPreview() {
    HuddleTheme {
        Box(Modifier.fillMaxSize().background(HuddleStyle.colors.background).padding(24.dp), contentAlignment = Alignment.Center) {
            CanvasGlassScene {
                CanvasMessagesCard(
                    CanvasWorkspaceUiState(
                        shared =
                            CanvasWorkspaceSharedState(
                                messageActivityId = "studio",
                                messages =
                                    listOf(
                                        HuddleTextMessage("1", "river", "River", "Can you mark the trailhead on the map?"),
                                        HuddleTextMessage("2", "alex", "Alex", "I put a blue dot next to the bridge."),
                                    ),
                            ),
                        messageDraft = CanvasMessageDraft(text = "Found it!"),
                    ),
                    {},
                )
            }
        }
    }
}
