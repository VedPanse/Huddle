package com.kotlinfoundation.koko.canvas

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWorkspaceSurface
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasTouchRotationTest {
    @Test
    fun `moving and twisting the ruler keeps the camera still and creates no shared edits`() =
        runComposeUiTest {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceSurface(state, editor::onUiEvent)
            }
            runOnIdle { editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.RULER)) }
            val camera = editor.uiState.value.viewport
            val board = onNodeWithTag("huddle_canvas")
            board.performTouchInput {
                down(0, center - Offset(60f, 0f))
                down(1, center + Offset(60f, 0f))
                updatePointerTo(0, center + Offset(20f, -60f))
                updatePointerTo(1, center + Offset(20f, 60f))
                move()
                up(1)
                up(0)
            }
            runOnIdle {
                val ruler = assertNotNull(editor.uiState.value.ruler)
                assertEquals(90.0, ruler.angleDegrees, 0.01)
                assertTrue(ruler.center.x > camera.width / 2)
                assertEquals(camera.height / 2, ruler.center.y, 1.0)
                assertEquals(camera, editor.uiState.value.viewport)
                assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit || it is CanvasWorkspaceEffect.InkPreview })
            }
        }

    @Test
    fun `twisting a note previews immediately and releases one versioned rotation`() =
        runComposeUiTest {
            val commands = mutableListOf<CanvasCommand>()
            val editor = CanvasEditorController { if (it is CanvasWorkspaceEffect.Commit) commands += it.command }
            val note = CanvasElement("note", "author", CanvasBounds(312.0, 184.0, 400.0, 400.0), CanvasContent.Note("Hello"), version = 3)
            selectNote(editor, note)
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceSurface(state, editor::onUiEvent)
            }
            val board = onNodeWithTag("huddle_canvas")
            board.performTouchInput {
                down(0, center - Offset(60f, 0f))
                down(1, center + Offset(60f, 0f))
                updatePointerTo(0, center - Offset(0f, 60f))
                updatePointerTo(1, center + Offset(0f, 60f))
                move()
            }
            runOnIdle {
                assertEquals(
                    90.0,
                    editor.uiState.value.elements
                        .single()
                        .rotationDegrees,
                    0.01,
                )
                assertTrue(commands.none { it is CanvasCommand.Transform })
            }
            board.performTouchInput {
                up(1)
                up(0)
            }
            runOnIdle {
                val rotation = commands.filterIsInstance<CanvasCommand.Transform>().single()
                assertEquals(3L, rotation.targets.single().version)
                assertEquals(note.bounds.center, rotation.transform.pivot)
                assertEquals(90.0, rotation.transform.rotationDegrees, 0.01)
                assertEquals(1, commands.filterIsInstance<CanvasCommand.AcquireLease>().size)
                assertEquals(1, commands.filterIsInstance<CanvasCommand.ReleaseLease>().size)
            }
            val before = editor.uiState.value.viewport.zoom
            board.performTouchInput {
                down(0, center - Offset(30f, 0f))
                down(1, center + Offset(30f, 0f))
                updatePointerTo(0, center - Offset(70f, 0f))
                updatePointerTo(1, center + Offset(70f, 0f))
                move()
                up(1)
                up(0)
            }
            runOnIdle {
                assertZoomKeepsRotation(editor, commands, before)
            }
        }

    private fun selectNote(
        editor: CanvasEditorController,
        note: CanvasElement,
    ) {
        editor.updateShared(
            CanvasWorkspaceSharedState(
                userId = "author",
                isConnected = true,
                document = CanvasDocument(revision = 3, elements = listOf(note)),
            ),
        )
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.SELECT))
    }

    private fun assertZoomKeepsRotation(
        editor: CanvasEditorController,
        commands: List<CanvasCommand>,
        before: Double,
    ) {
        assertTrue(editor.uiState.value.viewport.zoom > before)
        assertEquals(1, commands.filterIsInstance<CanvasCommand.Transform>().size)
        assertEquals(
            90.0,
            editor.uiState.value.elements
                .single()
                .rotationDegrees,
            0.01,
        )
    }
}
