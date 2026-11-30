package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffState
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffPresentation
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasHostHandoffWorkspacePhonePreview() {
    AppTheme {
        CanvasWorkspaceScreen(
            CanvasWorkspaceUiState(
                shared =
                    CanvasWorkspaceSharedState(
                        userId = "mia",
                        people = listOf(CanvasPersonUiState("ved", "Ved"), CanvasPersonUiState("mia", "Mia")),
                        isConnected = true,
                    ),
                panel = CanvasPanel.PEOPLE,
                hostHandoff =
                    CanvasHostHandoffPresentation(
                        handoffPreviewState(NearbyHostHandoffStage.OFFERED, isSource = false),
                        "Ved",
                        "Mia",
                    ),
            ),
            {},
        )
    }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasHostHandoffPhonePreview() {
    HandoffPreview(handoffPreviewState(NearbyHostHandoffStage.OFFERED, isSource = false))
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasHostHandoffDesktopPreview() {
    HandoffPreview(handoffPreviewState(NearbyHostHandoffStage.COMMITTING, isSource = true))
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasHostHandoffUnavailableFilePreview() {
    HandoffPreview(
        handoffPreviewState(NearbyHostHandoffStage.PREPARING, isSource = true).copy(
            error = "A shared file is missing on the new host. Download it before trying again.",
        ),
    )
}

@Composable
private fun HandoffPreview(state: NearbyHostHandoffState) {
    AppTheme {
        HuddleTheme {
            CanvasGlassScene {
                Box(Modifier.fillMaxSize().background(Color.Black).padding(24.dp), contentAlignment = Alignment.Center) {
                    CanvasInspector(Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(max = 600.dp)) {
                        CanvasHostHandoffPanel(state, "Ved", "Mia", {})
                    }
                }
            }
        }
    }
}

private fun handoffPreviewState(
    stage: NearbyHostHandoffStage,
    isSource: Boolean,
) = NearbyHostHandoffState(
    proposalId = "handoff-preview",
    sourceActivityId = "current-huddle",
    targetActivityId = "next-huddle",
    sourceHostProfileId = "ved",
    successorProfileId = "mia",
    stage = stage,
    isSourceHost = isSource,
    isSuccessor = !isSource,
)
