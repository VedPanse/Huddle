package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleNearbyEmptyPreview() {
    AppTheme { HuddleScreen(nearbyPreviewState(), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleNearbyPeoplePreview() {
    AppTheme { HuddleScreen(nearbyPreviewState(people = true), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleNearbyDesktopPreview() {
    AppTheme { HuddleScreen(nearbyPreviewState(people = true), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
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
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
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
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleUnsupportedLocalDesktopPreview() {
    AppTheme {
        HuddleScreen(
            HuddleUiState(stage = HuddleStage.NEARBY, nearby = NearbyPeopleState(isLoadingProfile = false, isSupported = false)),
            {},
        )
    }
}
