package com.kotlinfoundation.koko.canvas

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.presentation.components.canvas.canvasWorkspaceGamePreviewState
import com.kotlinfoundation.koko.presentation.components.canvas.canvasWorkspacePreviewState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import org.jetbrains.skia.Image
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertTrue

/** Native frosted-glass captures supplement Android's genuine API-32 fallback previews. */
@OptIn(ExperimentalTestApi::class)
class CanvasWorkspaceCaptureTest {
    @Test
    fun `desktop workspace renders through native Skia with frosted controls`() = captureWorkspace("canvas-desktop", IntSize(1280, 860))

    @Test
    fun `phone workspace renders through native Skia with frosted controls`() = captureWorkspace("canvas-phone", IntSize(390, 844))

    @Test
    fun `empty desktop workspace preserves the black open canvas`() =
        captureWorkspace("canvas-empty-desktop", IntSize(1280, 860), empty = true)

    @Test
    fun `active game board renders its shared ink with frosted controls`() = captureWorkspace("canvas-game", IntSize(390, 844), game = true)

    private fun captureWorkspace(
        name: String,
        size: IntSize,
        empty: Boolean = false,
        game: Boolean = false,
    ) = runSkikoComposeUiTest(size = Size(size.width.toFloat(), size.height.toFloat()), density = Density(1f)) {
        mainClock.autoAdvance = false
        val fixture = if (game) canvasWorkspaceGamePreviewState() else canvasWorkspacePreviewState(compact = size.width < 600)
        val state = if (empty) fixture.copy(shared = fixture.shared.copy(document = CanvasDocument())) else fixture
        setContent { CanvasWorkspaceScreen(state, {}, Modifier.testTag("workspace-capture")) }
        mainClock.advanceTimeBy(400)
        onNodeWithTag("canvas-dock").assertIsDisplayed()
        onNodeWithTag("canvas-insert-draw").assertIsDisplayed()
        val bitmap = onNodeWithTag("workspace-capture").captureToImage()
        if (game) {
            val pixels = bitmap.toPixelMap()
            val inkPixels =
                (350 until 510).sumOf { y ->
                    (140 until 320).count { x ->
                        pixels[x, y].let {
                            it.green > 0.55f &&
                                it.green > it.red * 1.1f
                        }
                    }
                }
            assertTrue(inkPixels > 10, "The active game must visibly render its accepted ink")
        }
        val directory = Files.createDirectories(Path.of("build/reports/canvas-ui"))
        Image.makeFromBitmap(bitmap.asSkiaBitmap()).use { image ->
            requireNotNull(image.encodeToData()).use { data -> Files.write(directory.resolve("$name.png"), data.bytes) }
        }
    }
}
