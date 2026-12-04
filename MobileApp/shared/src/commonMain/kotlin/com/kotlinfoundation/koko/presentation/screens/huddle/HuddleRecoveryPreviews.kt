package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleBlockingAlertContent
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleSystemAlert

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleRecoveryPhonePreview() {
    AppTheme { HuddleScreen(recoveryPreviewState(), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleRecoveryDesktopPreview() {
    AppTheme { HuddleScreen(recoveryPreviewState(), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleBluetoothPermissionPhonePreview() {
    BlockingPreview()
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleBluetoothPermissionDesktopPreview() {
    BlockingPreview()
}

@Preview(device = "spec:width=320dp,height=700dp,dpi=160", fontScale = 1.3f)
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleRecoveryLargeTextPreview() {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.3f)) {
        AppTheme { HuddleScreen(recoveryPreviewState(), {}) }
    }
}

@Composable
private fun BlockingPreview() {
    AppTheme {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            HuddleBlockingAlertContent(
                HuddleSystemAlert(
                    "permission",
                    "Allow Bluetooth for Huddle",
                    "Allow Huddle to use Bluetooth in Settings, then try again.",
                    "Open settings",
                    "Not now",
                ),
                {},
                {},
            )
        }
    }
}

private fun recoveryPreviewState() =
    HuddleUiState(
        stage = HuddleStage.NEARBY,
        nearby =
            NearbyPeopleState(
                profile = PeerProfile("preview-ved", "Ved"),
                isLoadingProfile = false,
                isRestartingDiscovery = true,
                error = "Nearby discovery stopped.",
            ),
    )
