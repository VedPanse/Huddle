package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePreviewData

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleWelcomePreview() {
    AppTheme { HuddleScreen(HuddleUiState(canHost = false), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
private fun HuddleWelcomeDesktopPreview() {
    AppTheme { HuddleScreen(HuddleUiState(canHost = true), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleJoinPreview() {
    AppTheme { HuddleScreen(HuddleUiState(stage = HuddleStage.JOIN), {}) }
}

@Preview(device = "spec:width=390dp,height=600dp,dpi=420", fontScale = 1.3f)
@Composable
private fun HuddleJoinLargeTextPreview() {
    val density = LocalDensity.current
    // The local recorder applies device dimensions; make this font scale explicit as well.
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.3f)) {
        AppTheme { HuddleScreen(HuddleUiState(stage = HuddleStage.JOIN), {}) }
    }
}

@Preview(device = "spec:width=900dp,height=650dp,dpi=160")
@Composable
private fun HuddleCompactDesktopPreview() {
    AppTheme { HuddleScreen(HuddleUiState(canHost = true), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleConnectedPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected().copy(stage = HuddleStage.ROOM), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleCanvasDarkPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected().copy(stage = HuddleStage.CANVAS), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
private fun HuddleCanvasDesktopPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected(isHost = true).copy(stage = HuddleStage.CANVAS), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleToolsPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected().copy(stage = HuddleStage.TOOLS), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleDisconnectedPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.disconnected().copy(stage = HuddleStage.CANVAS), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleNearbyEmptyPreview() {
    AppTheme { HuddleScreen(nearbyPreviewState(), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleNearbyPeoplePreview() {
    AppTheme { HuddleScreen(nearbyPreviewState(people = true), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
private fun HuddleNearbyDesktopPreview() {
    AppTheme { HuddleScreen(nearbyPreviewState(people = true), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleProfilePreview() {
    AppTheme { HuddleScreen(nearbyPreviewState().copy(isEditingProfile = true, displayName = "Ved"), {}) }
}

/** Named fixtures exist only in design previews and never populate the production discovery list. */
private fun nearbyPreviewState(people: Boolean = false): HuddleUiState =
    HuddleUiState(
        stage = HuddleStage.NEARBY,
        nearby =
            NearbyPeopleState(
                profile = PeerProfile("preview-ved", "Ved"),
                isLoadingProfile = false,
                people =
                    if (people) {
                        listOf("Alex", "Mia", "Sam").mapIndexed { index, name ->
                            NearbyPerson("preview-endpoint-$index", PeerProfile("preview-person-$index", name))
                        }
                    } else {
                        emptyList()
                    },
            ),
    )

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
private fun HuddleUnsupportedLocalPhonePreview() {
    AppTheme {
        HuddleScreen(
            HuddleUiState(stage = HuddleStage.NEARBY, nearby = NearbyPeopleState(isLoadingProfile = false, isSupported = false)),
            {},
        )
    }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
private fun HuddleUnsupportedLocalDesktopPreview() {
    AppTheme {
        HuddleScreen(
            HuddleUiState(stage = HuddleStage.NEARBY, nearby = NearbyPeopleState(isLoadingProfile = false, isSupported = false)),
            {},
        )
    }
}
