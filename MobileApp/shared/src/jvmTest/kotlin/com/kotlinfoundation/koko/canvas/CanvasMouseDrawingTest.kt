package com.kotlinfoundation.koko.canvas

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspaceSurface
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises Compose's mouse path; operating-system event synthesis still needs a physical check. */
@OptIn(ExperimentalTestApi::class)
class CanvasMouseDrawingTest {
    @Test
    fun `mouse drawing over a photo publishes each move before committing one stroke`() =
        runSkikoComposeUiTest(size = Size(1000f, 700f), density = Density(1f)) {
            mainClock.autoAdvance = false
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            val photo = preparePhotoEditor(editor)
            setContent {
                val state by editor.uiState.collectAsState()
                HuddleTheme { CanvasWorkspaceSurface(state, editor::onUiEvent) }
            }
            mainClock.advanceTimeBy(100)
            val expectedPath =
                listOf(
                    CanvasPoint(300.0, 250.0),
                    CanvasPoint(420.0, 330.0),
                    CanvasPoint(580.0, 260.0),
                    CanvasPoint(720.0, 430.0),
                )
            val mousePath =
                runOnIdle {
                    assertTrue(expectedPath.all(photo.bounds::contains))
                    expectedPath.map { point ->
                        editor.uiState.value.viewport
                            .screenAt(point)
                            .let { Offset(it.x.toFloat(), it.y.toFloat()) }
                    }
                }
            onNodeWithTag("huddle_canvas").performMouseInput {
                moveTo(mousePath.first())
                press(MouseButton.Primary)
                mousePath.drop(1).forEach { moveTo(it) }
            }
            mainClock.advanceTimeBy(100)
            runOnIdle {
                assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit }, "A held mouse gesture must remain transient.")
                val preview = assertNotNull(effects.filterIsInstance<CanvasWorkspaceEffect.InkPreview>().last().element)
                assertInkPath(expectedPath, preview)
                val cursors = effects.filterIsInstance<CanvasWorkspaceEffect.PresenceChanged>().mapNotNull { it.cursor }
                assertTrue(cursors.distinct().size >= expectedPath.size, "Presence must move while the primary button is held.")
                assertPoint(expectedPath.last(), cursors.last())
            }
            onNodeWithTag("huddle_canvas").performMouseInput { release(MouseButton.Primary) }
            mainClock.advanceTimeBy(100)
            runOnIdle {
                val command = assertIs<CanvasCommand.Add>(effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().single().command)
                assertInkPath(expectedPath, command.element)
                assertEquals(
                    photo,
                    editor.uiState.value.elements
                        .single { it.id == photo.id },
                )
                assertEquals(2, editor.uiState.value.elements.size)
                assertNull(editor.uiState.value.draft)
                assertNull(effects.filterIsInstance<CanvasWorkspaceEffect.InkPreview>().last().element)
            }
        }

    private fun preparePhotoEditor(editor: CanvasEditorController): CanvasElement {
        val photo =
            CanvasElement(
                id = "photo",
                authorId = "host",
                bounds = CanvasBounds(112.0, 84.0, 800.0, 600.0),
                content = CanvasContent.Photo("photo-asset"),
                version = 1,
            )
        editor.updateShared(
            CanvasWorkspaceSharedState(
                document = CanvasDocument(revision = 1, elements = listOf(photo)),
                userId = "host",
                assets = mapOf("photo-asset" to photoBytes()),
                isConnected = true,
            ),
        )
        return photo
    }

    private fun assertInkPath(
        expected: List<CanvasPoint>,
        element: CanvasElement,
    ) {
        val points = assertIs<CanvasContent.Ink>(element.content).points.map(element.bounds::world)
        assertEquals(expected.size, points.size, "The stroke must retain every mouse sample in order.")
        expected.zip(points).forEach { (expectedPoint, actualPoint) -> assertPoint(expectedPoint, actualPoint) }
    }

    private fun assertPoint(
        expected: CanvasPoint,
        actual: CanvasPoint,
    ) {
        assertEquals(expected.x, actual.x, 0.001)
        assertEquals(expected.y, actual.y, 0.001)
    }

    private fun photoBytes(): ByteArray =
        ByteArrayOutputStream().use { output ->
            val image = BufferedImage(16, 12, BufferedImage.TYPE_INT_RGB)
            check(ImageIO.write(image, "png", output))
            output.toByteArray()
        }
}
