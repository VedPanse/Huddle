package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.canvas.CanvasFileActions
import com.kotlinfoundation.koko.presentation.canvas.CanvasFileContext
import com.kotlinfoundation.koko.presentation.canvas.CanvasFileOutcome
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasFileActionTest {
    @Test
    fun `the system chooser owns cancellation until preparation actually begins`() =
        runTest {
            val picker = CompletableDeferred<Unit>()
            val preparation = CompletableDeferred<Unit>()
            val harness =
                Harness(backgroundScope) {
                    withContext(NonCancellable) { picker.await() }
                    ensureCurrent()
                    phase(CanvasFileActionStage.PREPARING, "photo.jpg")
                    preparation.await()
                    CanvasFileOutcome.COMPLETED
                }
            harness.start(CanvasWorkspaceEffect.ImportPhoto(CanvasPoint(0.0, 0.0)))
            runCurrent()
            assertEquals(CanvasFileActionStage.CHOOSING, harness.state?.stage)
            assertFalse(harness.state!!.canCancel)
            harness.actions.cancel(harness.state!!.id)
            assertEquals(CanvasFileActionStage.CHOOSING, harness.state?.stage)
            picker.complete(Unit)
            runCurrent()
            assertEquals(CanvasFileActionStage.PREPARING, harness.state?.stage)
            assertTrue(harness.state!!.canCancel)
            harness.actions.cancel(harness.state!!.id)
            runCurrent()
            assertEquals(CanvasFileActionStage.CANCELLED, harness.state?.stage)
        }

    @Test
    fun `a view switch holds the chooser slot until its native callback arrives and discards that result`() =
        runTest {
            val picker = CompletableDeferred<Unit>()
            var preparedResults = 0
            val harness =
                Harness(backgroundScope) {
                    withContext(NonCancellable) { picker.await() }
                    ensureCurrent()
                    preparedResults++
                    CanvasFileOutcome.COMPLETED
                }
            val request = CanvasWorkspaceEffect.ImportFile(CanvasPoint(0.0, 0.0))
            harness.start(request)
            runCurrent()
            harness.context = harness.context.copy(viewEpoch = 1)
            harness.actions.contextChanged()
            assertEquals(CanvasFileActionStage.CANCELLING, harness.state?.stage)
            assertTrue(harness.actions.isBusy)
            repeat(20) { assertFalse(harness.start(request)) }
            picker.complete(Unit)
            runCurrent()
            assertNull(harness.state)
            assertFalse(harness.actions.isBusy)
            assertEquals(0, preparedResults)
        }

    @Test
    fun `one active request rejects bursts without starting background downloads`() =
        runTest {
            val ready = CompletableDeferred<Unit>()
            var requests = 0
            val harness =
                Harness(backgroundScope) {
                    requests++
                    phase(CanvasFileActionStage.WAITING_FOR_PEER, "notes.pdf")
                    ready.await()
                    ensureCurrent()
                    CanvasFileOutcome.COMPLETED
                }
            assertTrue(harness.start())
            repeat(100) { assertFalse(harness.start()) }
            runCurrent()
            assertEquals(1, requests)
            assertEquals(CanvasFileActionStage.WAITING_FOR_PEER, harness.state?.stage)
            assertEquals("notes.pdf", harness.state?.fileName)
            assertTrue(harness.actions.isBusy)
            ready.complete(Unit)
            runCurrent()
            assertEquals(CanvasFileActionStage.SUCCEEDED, harness.state?.stage)
            assertFalse(harness.actions.isBusy)
            assertFalse(harness.state!!.canRetry)
        }

    @Test
    fun `a failed action is retried only by an explicit current ID event`() =
        runTest {
            var attempts = 0
            val harness =
                Harness(backgroundScope) {
                    attempts++
                    if (attempts == 1) error("Keep the host nearby and retry.")
                    CanvasFileOutcome.COMPLETED
                }
            harness.start()
            runCurrent()
            val failed = harness.state!!
            assertEquals(CanvasFileActionStage.FAILED, failed.stage)
            assertEquals("Keep the host nearby and retry.", failed.error)
            assertTrue(failed.canRetry)
            runCurrent()
            assertEquals(1, attempts)
            harness.actions.retry(failed.id + 1)
            runCurrent()
            assertEquals(1, attempts)
            harness.actions.retry(failed.id)
            runCurrent()
            assertEquals(2, attempts)
            assertNotEquals(failed.id, harness.state!!.id)
            assertEquals(CanvasFileActionStage.SUCCEEDED, harness.state?.stage)
        }

    @Test
    fun `cancelling a noncancellable picker prevents its delayed save and keeps one worker until it settles`() =
        runTest {
            val picker = CompletableDeferred<Unit>()
            var writes = 0
            val harness =
                Harness(backgroundScope) {
                    withContext(NonCancellable) { picker.await() }
                    ensureCurrent()
                    beginCommit()
                    writes++
                    CanvasFileOutcome.COMPLETED
                }
            harness.start()
            runCurrent()
            harness.actions.cancel(harness.state!!.id)
            assertEquals(CanvasFileActionStage.CANCELLING, harness.state?.stage)
            assertFalse(harness.state!!.canCancel)
            repeat(20) { assertFalse(harness.start()) }
            picker.complete(Unit)
            runCurrent()
            assertEquals(0, writes)
            assertEquals(CanvasFileActionStage.CANCELLED, harness.state?.stage)
            assertTrue(harness.state!!.canRetry)
            harness.actions.retry(harness.state!!.id)
            runCurrent()
            assertEquals(1, writes)
            assertEquals(CanvasFileActionStage.SUCCEEDED, harness.state?.stage)
        }

    @Test
    fun `stale document identity generation admission and view results never mutate the new canvas`() =
        runTest {
            val context = initialContext()
            val replacements =
                listOf(
                    context.copy(documentId = "another-canvas"),
                    context.copy(generation = 1),
                    context.copy(actorId = "another-person"),
                    context.copy(viewEpoch = 1),
                    context.copy(privateMode = true),
                    context.copy(gameId = "game"),
                    context.copy(replayIndex = 0),
                    context.copy(connectionStatus = RoomConnectionStatus.DISCONNECTED),
                )
            for (replacement in replacements) {
                val picker = CompletableDeferred<Unit>()
                var writes = 0
                val harness =
                    Harness(backgroundScope) {
                        withContext(NonCancellable) { picker.await() }
                        ensureCurrent()
                        beginCommit()
                        writes++
                        CanvasFileOutcome.COMPLETED
                    }
                harness.start()
                runCurrent()
                val obsoleteId = harness.state!!.id
                harness.context = replacement
                harness.actions.contextChanged()
                picker.complete(Unit)
                runCurrent()
                assertEquals(0, writes, replacement.toString())
                assertNull(harness.state)
                harness.actions.retry(obsoleteId)
                runCurrent()
                assertEquals(0, writes)
                harness.actions.close()
            }
        }

    @Test
    fun `ambiguous canonical commit failures cannot duplicate an insertion on retry`() =
        runTest {
            var commits = 0
            val harness =
                Harness(backgroundScope) {
                    beginCommit()
                    commits++
                    error("The acknowledgement was interrupted.")
                }
            harness.start()
            runCurrent()
            val failed = harness.state!!
            assertEquals(CanvasFileActionStage.FAILED, failed.stage)
            assertFalse(failed.canRetry)
            assertFalse(failed.canCancel)
            harness.actions.retry(failed.id)
            harness.actions.cancel(failed.id)
            runCurrent()
            assertEquals(1, commits)
            harness.actions.dismiss(failed.id)
            assertNull(harness.state)
        }

    @Test
    fun `confirmed platform picker cancellation can be retried without treating a file as saved`() =
        runTest {
            var attempts = 0
            val harness =
                Harness(backgroundScope) {
                    beginCommit()
                    attempts++
                    if (attempts == 1) CanvasFileOutcome.CANCELLED else CanvasFileOutcome.COMPLETED
                }
            harness.start()
            runCurrent()
            val cancelled = harness.state!!
            assertEquals(CanvasFileActionStage.CANCELLED, cancelled.stage)
            assertTrue(cancelled.canRetry)
            harness.actions.retry(cancelled.id)
            runCurrent()
            assertEquals(2, attempts)
            assertEquals(CanvasFileActionStage.SUCCEEDED, harness.state?.stage)
        }

    @Test
    fun `stale cancel and dismiss events cannot affect a subsequent action`() =
        runTest {
            val release = CompletableDeferred<Unit>()
            var attempts = 0
            val harness =
                Harness(backgroundScope) {
                    attempts++
                    if (attempts == 1) error("Try again.")
                    release.await()
                    CanvasFileOutcome.COMPLETED
                }
            harness.start()
            runCurrent()
            val obsoleteId = harness.state!!.id
            harness.actions.retry(obsoleteId)
            runCurrent()
            val activeId = harness.state!!.id
            harness.actions.cancel(obsoleteId)
            harness.actions.dismiss(obsoleteId)
            assertEquals(activeId, harness.state!!.id)
            assertTrue(harness.actions.isBusy)
            release.complete(Unit)
            runCurrent()
            assertEquals(CanvasFileActionStage.SUCCEEDED, harness.state?.stage)
        }

    private class Harness(
        scope: CoroutineScope,
        execute: suspend CanvasFileActions.Action.(CanvasWorkspaceEffect) -> CanvasFileOutcome,
    ) {
        var context = initialContext()
        var state: CanvasFileActionUiState? = null
        val actions = CanvasFileActions(scope, { context }, { state = it }, execute)

        fun start(effect: CanvasWorkspaceEffect = CanvasWorkspaceEffect.DownloadAsset("asset", "notes.pdf")): Boolean =
            actions.start(effect, context)
    }

    companion object {
        private fun initialContext() =
            CanvasFileContext(
                documentId = "canvas",
                generation = 0,
                actorId = "self",
                viewEpoch = 0,
                privateMode = false,
                gameId = null,
                replayIndex = null,
                connectionStatus = RoomConnectionStatus.CONNECTED,
            )
    }
}
