package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferProgress
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.canvas.CanvasFileActions
import com.kotlinfoundation.koko.presentation.canvas.CanvasFileContext
import com.kotlinfoundation.koko.presentation.canvas.CanvasFileOutcome
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasResumableFileActionTest {
    @Test
    fun `the same admitted native download survives a radio drop and reconnect`() =
        runTest {
            var context = nativeContext()
            var visible: CanvasFileActionUiState? = null
            val arrived = CompletableDeferred<Unit>()
            var saves = 0
            val actions =
                CanvasFileActions(backgroundScope, { context }, { visible = it }) {
                    transfer(progress())
                    arrived.await()
                    ensureCurrent()
                    saves++
                    CanvasFileOutcome.COMPLETED
                }
            assertTrue(actions.start(download(), context))
            runCurrent()
            val id = requireNotNull(visible).id
            assertEquals(1024, visible?.receivedBytes)
            context = context.copy(connectionStatus = RoomConnectionStatus.DISCONNECTED)
            actions.contextChanged()
            runCurrent()
            assertTrue(actions.isBusy)
            assertEquals(id, visible?.id)
            context = context.copy(connectionStatus = RoomConnectionStatus.CONNECTED)
            actions.contextChanged()
            arrived.complete(Unit)
            runCurrent()
            assertEquals(1, saves)
            assertEquals(CanvasFileActionStage.SUCCEEDED, visible?.stage)
        }

    @Test
    fun `resuming cannot reuse a different activity host generation or view`() =
        runTest {
            val original = nativeContext()
            val replacements =
                listOf(
                    original.copy(activityId = "another-room"),
                    original.copy(hostProfileId = "another-host"),
                    original.copy(generation = 1),
                    original.copy(viewEpoch = 1),
                )
            replacements.forEach { replacement ->
                var context = original
                var visible: CanvasFileActionUiState? = null
                val pending = CompletableDeferred<Unit>()
                var saves = 0
                val actions =
                    CanvasFileActions(backgroundScope, { context }, { visible = it }) {
                        transfer(progress())
                        pending.await()
                        ensureCurrent()
                        saves++
                        CanvasFileOutcome.COMPLETED
                    }
                actions.start(download(), context)
                runCurrent()
                context = replacement
                actions.contextChanged()
                runCurrent()
                pending.complete(Unit)
                runCurrent()
                assertFalse(actions.isBusy)
                assertNull(visible)
                assertEquals(0, saves)
            }
        }

    @Test
    fun `paused cancellation and retry use a fresh request and the current connection context`() =
        runTest {
            var context = nativeContext()
            var visible: CanvasFileActionUiState? = null
            val pending = CompletableDeferred<Unit>()
            var requests = 0
            val actions =
                CanvasFileActions(backgroundScope, { context }, { visible = it }) {
                    requests++
                    transfer(progress().copy(receivedBytes = if (requests == 1) 1024 else 0, status = CanvasAssetTransferStatus.PAUSED))
                    pending.await()
                    CanvasFileOutcome.COMPLETED
                }
            actions.start(download(), context)
            runCurrent()
            val id = requireNotNull(visible).id
            context = context.copy(connectionStatus = RoomConnectionStatus.DISCONNECTED)
            actions.contextChanged()
            actions.cancel(id)
            runCurrent()
            assertEquals(CanvasFileActionStage.CANCELLED, visible?.stage)
            assertTrue(requireNotNull(visible).canRetry)
            actions.retry(id)
            runCurrent()
            assertEquals(2, requests)
            assertEquals(0, visible?.receivedBytes)
            assertTrue(actions.isBusy)
        }

    private fun nativeContext() =
        CanvasFileContext(
            "board",
            0,
            "guest",
            0,
            false,
            null,
            null,
            RoomConnectionStatus.CONNECTED,
            activityId = "activity",
            hostProfileId = "host",
        )

    private fun download() = CanvasWorkspaceEffect.DownloadAsset("asset", "notes.pdf")

    private fun progress() = CanvasAssetTransferProgress("asset", 1024, 4096, CanvasAssetTransferStatus.RECEIVING)
}
