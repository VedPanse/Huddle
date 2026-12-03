package com.kotlinfoundation.koko.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.components.canvas.canvasPhotoPreviewBytes
import com.kotlinfoundation.koko.presentation.components.canvas.canvasPhotoPreviewState
import com.kotlinfoundation.koko.presentation.components.canvas.renderCanvasPng
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.util.canvas.encodeCanvasPng
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasPhotoUiTest {
    @Test
    fun `photo presets and the scrollable reset control edit the selected photo`() =
        runComposeUiTest(effectContext = NoPhotoMotion) {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val initial = canvasPhotoPreviewState(compact = true, bytes = canvasPhotoPreviewBytes())
            val editor = CanvasEditorController(effects::add)
            editor.updateShared(initial.shared)
            editor.onUiEvent(CanvasWorkspaceUiEvent.SelectElement("photo-preview"))
            editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PHOTO))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent, Modifier.size(390.dp, 844.dp))
            }
            onNodeWithTag("canvas-photo-filters").performScrollTo().performClick()
            onNodeWithTag("canvas-photo-filter-mono").performScrollTo().assertIsDisplayed().performClick()
            runOnIdle {
                assertEquals(
                    CanvasPhotoFilter.MONO,
                    editor.uiState.value.selectedPhotoAdjustments
                        ?.filter,
                )
                assertEquals(1, effects.updates().size)
            }
            onNodeWithTag("canvas-photo-reset").performScrollTo().assertIsDisplayed().performClick()
            runOnIdle {
                assertEquals(CanvasPhotoAdjustments(), editor.uiState.value.selectedPhotoAdjustments)
                assertEquals(2, effects.updates().size)
            }
        }

    @Test
    fun `a real slider drag submits one completed edit instead of a stream of undo entries`() =
        runComposeUiTest(effectContext = NoPhotoMotion) {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val initial = canvasPhotoPreviewState(compact = true, bytes = canvasPhotoPreviewBytes())
            val editor = CanvasEditorController(effects::add)
            editor.updateShared(initial.shared)
            editor.onUiEvent(CanvasWorkspaceUiEvent.SelectElement("photo-preview"))
            editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PHOTO))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent, Modifier.size(390.dp, 844.dp))
            }
            onNodeWithContentDescription("Brightness").performScrollTo().performTouchInput {
                down(Offset(width * 0.5f, height * 0.5f))
                moveTo(Offset(width * 0.65f, height * 0.5f))
                moveTo(Offset(width * 0.75f, height * 0.5f))
                up()
            }
            runOnIdle {
                val update = effects.updates().single()
                assertTrue(assertIs<CanvasContent.Photo>(update.element.content).adjustments.brightness > 0.0)
                assertEquals(null, editor.uiState.value.photoPreview)
            }
        }

    @Test
    fun `readonly photo controls remain disabled`() =
        runComposeUiTest(effectContext = NoPhotoMotion) {
            val initial = canvasPhotoPreviewState(compact = true, bytes = canvasPhotoPreviewBytes())
            val readonly = initial.copy(shared = initial.shared.copy(readOnly = true))
            setContent { CanvasWorkspaceScreen(readonly, {}, Modifier.size(390.dp, 844.dp)) }
            onNodeWithTag("canvas-photo-filters").performScrollTo().performClick()
            onNodeWithTag("canvas-photo-filter-mono").performScrollTo().assertIsNotEnabled()
            onNodeWithContentDescription("Brightness").assertIsNotEnabled()
            onNodeWithContentDescription("Warmth").performScrollTo().assertIsNotEnabled()
            onNodeWithTag("canvas-photo-reset").performScrollTo().assertIsNotEnabled()
        }

    @Test
    fun `exported photo pixels include the shared adjustment without altering source bytes`() =
        runComposeUiTest(effectContext = NoPhotoMotion) {
            var measurer: TextMeasurer? = null
            setContent { measurer = rememberTextMeasurer() }
            runOnIdle {
                val bitmap = ImageBitmap(8, 8)
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(8f, 8f)) { drawRect(Color.Red) }
                val source = encodeCanvasPng(bitmap)
                val before = source.copyOf()
                val photo =
                    CanvasElement(
                        "photo",
                        "host",
                        CanvasBounds(0.0, 0.0, 8.0, 8.0),
                        CanvasContent.Photo("asset", adjustments = CanvasPhotoAdjustments(filter = CanvasPhotoFilter.MONO)),
                    )
                val png =
                    runBlocking {
                        renderCanvasPng(
                            CanvasDocument(elements = listOf(photo)),
                            mapOf("asset" to source),
                            photo.bounds,
                            8,
                            assertNotNull(measurer),
                        )
                    }
                val pixel = ImageIO.read(ByteArrayInputStream(png)).getRGB(4, 4)
                val red = pixel shr 16 and 255
                val green = pixel shr 8 and 255
                val blue = pixel and 255
                assertTrue(red in 52..56 && abs(red - green) <= 1 && abs(red - blue) <= 1)
                assertContentEquals(before, source)
            }
        }

    private fun List<CanvasWorkspaceEffect>.updates(): List<CanvasCommand.Update> =
        filterIsInstance<CanvasWorkspaceEffect.Commit>().map { it.command }.filterIsInstance<CanvasCommand.Update>()

    private object NoPhotoMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }
}
