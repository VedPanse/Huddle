package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.HuddleHistory
import com.kotlinfoundation.koko.domain.model.HuddleHistorySummary
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState

/** Display fixtures only. Production lists come exclusively from persisted accepted sessions. */
private fun historyPreviewState(): HuddleUiState {
    val room = HuddlePreviewData.connected().room
    val history =
        List(6) { index ->
            HuddleHistorySummary(
                id = "preview-history-$index",
                title =
                    listOf(
                        "Sunday sketches",
                        "A tiny mountain",
                        "After the workshop",
                        "Ideas over coffee",
                        "Our next adventure",
                        "Just one more drawing",
                    )[index],
                participants = room.participants,
                preview = room.board,
                strokeCount = room.board.strokes.size,
                startedAtEpochMillis = 1_795_737_600_000L - index * 86_400_000L,
                updatedAtEpochMillis = 1_795_737_600_000L - index * 86_400_000L,
            )
        }
    return HuddleUiState(
        stage = HuddleStage.NEARBY,
        nearby = NearbyPeopleState(profile = PeerProfile("preview-self", "Ved"), isLoadingProfile = false),
        history = history,
    )
}

@Composable
private fun HistoryFeedPreview() {
    val state = historyPreviewState()
    AppTheme {
        HuddleTheme {
            Column(Modifier.fillMaxSize().background(Color.Black)) {
                OrbitalHeader(state, {}, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp))
                OrbitalNearbyScene(state, {}, Modifier.weight(1f), grid = rememberLazyGridState(initialFirstVisibleItemIndex = 1))
            }
        }
    }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun OrbitalHistoryPhonePreview() = HistoryFeedPreview()

@Preview(device = "spec:width=1200dp,height=840dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun OrbitalHistoryDesktopPreview() = HistoryFeedPreview()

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
    AppTheme { HuddleScreen(historyPreviewState().copy(isEditingProfile = true, displayName = "Ved", profileOrbColor = OrbColor.LAVA), {}) }
}
