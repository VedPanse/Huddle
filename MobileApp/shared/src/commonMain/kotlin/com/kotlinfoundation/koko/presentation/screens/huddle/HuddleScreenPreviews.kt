package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePreviewData

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleWelcomePreview() {
    AppTheme { HuddleScreen(HuddleUiState(canHost = false), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleWelcomeDesktopPreview() {
    AppTheme { HuddleScreen(HuddleUiState(canHost = true), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleJoinPreview() {
    AppTheme { HuddleScreen(HuddleUiState(stage = HuddleStage.JOIN), {}) }
}

@Preview(device = "spec:width=390dp,height=600dp,dpi=420", fontScale = 1.3f)
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleJoinLargeTextPreview() {
    val density = LocalDensity.current
    // The local recorder applies device dimensions; make this font scale explicit as well.
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.3f)) {
        AppTheme { HuddleScreen(HuddleUiState(stage = HuddleStage.JOIN), {}) }
    }
}

@Preview(device = "spec:width=900dp,height=650dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleCompactDesktopPreview() {
    AppTheme { HuddleScreen(HuddleUiState(canHost = true), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleConnectedPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected().copy(stage = HuddleStage.ROOM), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleCanvasDarkPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected().copy(stage = HuddleStage.CANVAS), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleCanvasDesktopPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected(isHost = true).copy(stage = HuddleStage.CANVAS), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleToolsPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected().copy(stage = HuddleStage.TOOLS), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleDisconnectedPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.disconnected().copy(stage = HuddleStage.CANVAS), {}) }
}
