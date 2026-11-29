package com.kotlinfoundation.koko.root

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.huddle_startup_frames
import org.jetbrains.compose.resources.imageResource

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleStartupPhonePreview() {
    AppTheme { HuddleStartupArtwork(imageResource(Res.drawable.huddle_startup_frames), FINAL_PREVIEW_FRAME) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleStartupDesktopPreview() {
    AppTheme { HuddleStartupArtwork(imageResource(Res.drawable.huddle_startup_frames), FINAL_PREVIEW_FRAME) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun HuddleStartupDrawingPreview() {
    AppTheme { HuddleStartupArtwork(imageResource(Res.drawable.huddle_startup_frames), DRAWING_PREVIEW_FRAME) }
}

private const val FINAL_PREVIEW_FRAME = 49
private const val DRAWING_PREVIEW_FRAME = 24
