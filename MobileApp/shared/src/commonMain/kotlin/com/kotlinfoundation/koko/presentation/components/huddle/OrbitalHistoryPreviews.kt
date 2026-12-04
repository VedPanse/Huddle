package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.domain.model.HuddleHistory
import com.kotlinfoundation.koko.domain.model.HuddleHistorySummary
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState

/** Display fixtures only. Production lists come exclusively from persisted accepted sessions. */
private fun historyPreviewState(): HuddleUiState {
    val room = HuddlePreviewData.connected().room
    val history =
        listOf(
            HuddleHistorySummary(
                id = "preview-history",
                title = "Earlier sketches",
                participants = room.participants,
                preview = room.board,
                strokeCount = room.board.strokes.size,
                startedAtEpochMillis = HISTORY_PREVIEW_DATE,
                updatedAtEpochMillis = HISTORY_PREVIEW_DATE,
            ),
        )
    return HuddleUiState(
        stage = HuddleStage.NEARBY,
        nearby = NearbyPeopleState(profile = PeerProfile("preview-self", "Ved"), isLoadingProfile = false),
        history = history,
        savedCanvases = savedCanvasPreviews(),
    )
}

/** Bounded documents exercise real thumbnail rendering without loading stored boards or media. */
private fun savedCanvasPreviews(): List<CanvasSavedWorkSummary> {
    val participants = HuddlePreviewData.connected().room.participants
    val titles =
        listOf(
            "Sunday sketches",
            "A tiny mountain",
            "Ideas over coffee",
            "Orbit studies",
            "The very long title we gave to our next adventure together",
            "A little space",
        )
    return titles.mapIndexed { index, title ->
        val document = historyDocumentPreview(index)
        CanvasSavedWorkSummary(
            id = "preview-canvas-$index",
            title = title,
            kind = if (index == titles.lastIndex) CanvasSavedWorkKind.DRAFT else CanvasSavedWorkKind.HUDDLE,
            ownerId = participants.first().id,
            participants = if (index == titles.lastIndex) participants.take(1) else participants,
            elementCount = document.elements.size,
            startedAtEpochMillis = HISTORY_PREVIEW_DATE - index * 86_400_000L,
            updatedAtEpochMillis = HISTORY_PREVIEW_DATE - index * 86_400_000L,
            preview = document,
        )
    }
}

@Composable
private fun HistoryFeedPreview(walletHistory: Boolean) {
    val state = historyPreviewState()
    AppTheme {
        HuddleTheme {
            Column(Modifier.fillMaxSize().background(Color.Black)) {
                OrbitalHeader(state, {}, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp))
                OrbitalNearbyScene(
                    state,
                    {},
                    Modifier.weight(1f),
                    grid = rememberLazyGridState(initialFirstVisibleItemIndex = 1),
                    walletHistory = walletHistory,
                )
            }
        }
    }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun OrbitalHistoryPhonePreview() = HistoryFeedPreview(walletHistory = true)

@Preview(device = "spec:width=1200dp,height=840dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun OrbitalHistoryDesktopPreview() = HistoryFeedPreview(walletHistory = false)

@Preview(device = "spec:width=320dp,height=740dp,dpi=160", fontScale = 1.3f)
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun OrbitalHistoryLargeTextPreview() {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.3f)) {
        HistoryFeedPreview(walletHistory = true)
    }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun OrbitalSavedCanvasPreview() {
    val state = historyPreviewState()
    val summary = state.history.first()
    val saved =
        HuddleHistory(
            summary.id,
            summary.title,
            summary.participants,
            summary.preview,
            summary.startedAtEpochMillis,
            summary.updatedAtEpochMillis,
        )
    AppTheme { HuddleScreen(state.copy(stage = HuddleStage.HISTORY, selectedHistory = saved), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun OrbitalLavaProfilePreview() {
    val state = historyPreviewState().copy(isEditingProfile = true, displayName = "Ved", profileOrbColor = OrbColor.LAVA)
    AppTheme { HuddleScreen(state, {}) }
}

private const val HISTORY_PREVIEW_DATE = 1_795_737_600_000L
