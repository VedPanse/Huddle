package com.kotlinfoundation.koko.presentation.screens.huddleprofile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleProfilePhonePreview() {
    AppTheme {
        HuddleTheme { HuddleProfileScreen(HuddleProfileUiState(displayName = "Ved"), {}) }
    }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleProfileDesktopPreview() {
    AppTheme {
        HuddleTheme {
            HuddleProfileScreen(HuddleProfileUiState(displayName = "Ved", canDismiss = true, orbColor = OrbColor.LAVA), {})
        }
    }
}

@Preview(device = "spec:width=390dp,height=560dp,dpi=160", fontScale = 1.4f)
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleProfileShortLargeTextPreview() {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.4f)) {
        AppTheme {
            HuddleTheme {
                HuddleProfileScreen(HuddleProfileUiState(displayName = "Ved Panse", canDismiss = true), {})
            }
        }
    }
}
