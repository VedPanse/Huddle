package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.repository.DrawingSession
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The real editor/runtime keeps private readiness and file failures independent of native sessions and drawing. */
@OptIn(ExperimentalCoroutinesApi::class)
class CanvasFileActionRuntimeTest {
    @Test
    fun `a private canvas exposes ready insertion tools without fabricating an admitted native session`() =
        runTest {
            val session = NoNativeSession()
            val errors = mutableListOf<Throwable>()
            val runtime = HuddleCanvasRuntime(backgroundScope, session, null, null, null, errors::add, {}, {})
            try {
                runtime.newPrivate()
                assertTrue(runtime.uiState.value.shared.isConnected)
                assertTrue(runtime.uiState.value.shared.isHost)
                assertTrue(runtime.uiState.value.canEdit)
                assertEquals(RoomConnectionStatus.IDLE, session.state.value.status)
                runtime.onUiEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.TEXT))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.EditorTextChanged("A private idea"))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.SaveEditor)
                runCurrent()
                val accepted =
                    runtime.uiState.value.shared.document.elements
                        .single()
                        .content as CanvasContent.Text
                assertEquals("A private idea", accepted.text)
                assertTrue(errors.isEmpty())
            } finally {
                runtime.close()
                runCurrent()
            }
        }

    @Test
    fun `file failures stay in the action card while ordinary editor commands continue`() =
        runTest {
            val errors = mutableListOf<Throwable>()
            val runtime = HuddleCanvasRuntime(backgroundScope, NoNativeSession(), null, null, null, errors::add, {}, {})
            try {
                runtime.newPrivate()
                runtime.onUiEvent(CanvasWorkspaceUiEvent.DownloadAsset("asset", "notes.pdf"))
                runCurrent()
                val failed = runtime.uiState.value.fileAction!!
                assertEquals(CanvasFileActionStage.FAILED, failed.stage)
                assertEquals("Canvas file storage is unavailable.", failed.error)
                assertTrue(failed.canRetry)
                assertNull(runtime.uiState.value.error)
                assertTrue(errors.isEmpty())
                runtime.onUiEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.TEXT))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.EditorTextChanged("Drawing still works"))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.SaveEditor)
                runCurrent()
                assertEquals(1, runtime.uiState.value.shared.document.elements.size)
                assertEquals(
                    failed.id,
                    runtime.uiState.value.fileAction
                        ?.id,
                )
                runtime.onUiEvent(CanvasWorkspaceUiEvent.DismissFileAction(failed.id))
                assertNull(runtime.uiState.value.fileAction)
            } finally {
                runtime.close()
                runCurrent()
            }
        }

    private class NoNativeSession : DrawingSession {
        override val state = MutableStateFlow(DrawingRoomState())

        override suspend fun sendStroke(
            stroke: DrawingStroke,
            boardGeneration: Long,
        ): Result<Unit> = error("Private work must not send native strokes.")

        override suspend fun clearBoard(): Result<Unit> = error("Private work must not clear a native board.")

        override suspend fun leave(): Result<Unit> = error("Private work must not join or leave a native room.")

        override fun close() = Unit
    }
}
