package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState

/** Display-only fixtures; the pending satellites never imply that a real invitation was accepted. */
private fun orbitPreviewState(): HuddleUiState {
    val state = nearbyDemoState()
    val nearby = requireNotNull(state.nearby)
    return state.copy(
        nearby =
            nearby.copy(
                outgoingInvitations =
                    nearby.people
                        .take(ORBIT_PREVIEW_PEOPLE)
                        .map { it.endpointId }
                        .toSet(),
            ),
    )
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun OrbitalNearbyOrbitPhonePreview() {
    AppTheme { HuddleScreen(orbitPreviewState(), {}) }
}

@Preview(device = "spec:width=1200dp,height=840dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun OrbitalNearbyOrbitDesktopPreview() {
    AppTheme { HuddleScreen(orbitPreviewState(), {}) }
}

private const val ORBIT_PREVIEW_PEOPLE = 3
