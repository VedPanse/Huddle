package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.canvas.CanvasMergePlanner
import com.kotlinfoundation.koko.domain.model.CanvasBranchSummary
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineReview
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

/** Fictional snapshots exercise real three-way decisions without loading saved records or starting a radio. */
internal fun canvasOfflinePreviewState(): CanvasOfflineUiState {
    val note =
        CanvasElement(
            "shared-note",
            "ved",
            CanvasBounds(120.0, 160.0, 300.0, 180.0),
            CanvasContent.Note("Meet at 5"),
            version = 3,
        )
    val added =
        CanvasElement(
            "private-note",
            "mia",
            CanvasBounds(160.0, 390.0, 300.0, 180.0),
            CanvasContent.Note("Bring the film camera"),
            version = 1,
        )
    val base = CanvasDocument("picnic-huddle", revision = 10, elements = listOf(note))
    val local =
        base.copy(
            id = "private-preview",
            revision = 11,
            elements = listOf(note.copy(content = CanvasContent.Note("Meet at 6"), version = 4), added),
        )
    val remote = base.copy(revision = 12, elements = listOf(note.copy(content = CanvasContent.Note("Meet at 5:30"), version = 4)))
    val plan = CanvasMergePlanner.plan(base, local, remote)
    val branch = CanvasBranchSummary(local.id, "Sunday picnic", base.id, base.id, "ved", "mia", 1_000, local.revision, null)
    return CanvasOfflineUiState(
        available = true,
        pending = listOf(branch),
        canCreate = true,
        canReview = true,
        review = CanvasOfflineReview(branch, plan, emptyMap(), CanvasMergePlanner.resolve(plan)),
    )
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasOfflineCreatePhonePreview() {
    val state = canvasOfflinePreviewState()
    OfflineWorkspacePreview(compact = true, state.copy(review = null))
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasOfflineReviewPhonePreview() {
    OfflineWorkspacePreview(compact = true, canvasOfflinePreviewState())
}

@Preview(device = "spec:width=1280dp,height=860dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasOfflineReviewDesktopPreview() {
    OfflineWorkspacePreview(compact = false, canvasOfflinePreviewState())
}

@Composable
private fun OfflineWorkspacePreview(
    compact: Boolean,
    offline: CanvasOfflineUiState,
) {
    val remote = canvasOfflinePreviewState().review?.plan?.remote ?: return
    AppTheme {
        CanvasWorkspaceScreen(
            CanvasWorkspaceUiState(
                shared =
                    CanvasWorkspaceSharedState(
                        document = remote,
                        userId = "mia",
                        people = listOf(CanvasPersonUiState("ved", "Ved"), CanvasPersonUiState("mia", "Mia")),
                        isConnected = true,
                    ),
                viewport =
                    CanvasViewport(
                        center = CanvasPoint(if (compact) OFFLINE_PHONE_CENTER_X else OFFLINE_DESKTOP_CENTER_X, OFFLINE_PREVIEW_CENTER_Y),
                        zoom = if (compact) 0.45 else 0.9,
                        width = if (compact) 390.0 else 1280.0,
                        height = if (compact) 844.0 else 860.0,
                    ),
                tool = CanvasTool.SELECT,
                sidebarVisible = false,
                panel = CanvasPanel.OFFLINE,
                offline = offline,
            ),
            {},
        )
    }
}

private const val OFFLINE_PHONE_CENTER_X = 350.0
private const val OFFLINE_DESKTOP_CENTER_X = 400.0
private const val OFFLINE_PREVIEW_CENTER_Y = 340.0
