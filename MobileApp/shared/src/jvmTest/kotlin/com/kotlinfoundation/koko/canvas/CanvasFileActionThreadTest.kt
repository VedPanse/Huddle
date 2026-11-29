package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.canvas.CanvasFileActions
import com.kotlinfoundation.koko.presentation.canvas.CanvasFileContext
import com.kotlinfoundation.koko.presentation.canvas.CanvasFileOutcome
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasFileActionThreadTest {
    @Test
    fun `background encoder and save callbacks inspect context and publish state on the owning thread`() =
        runBlocking {
            val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "canvas-file-owner") }.asCoroutineDispatcher()
            val scope = CoroutineScope(SupervisorJob() + dispatcher)
            val context = CanvasFileContext("canvas", 0, "self", 0, false, null, null, RoomConnectionStatus.CONNECTED)
            val ownerThread = withContext(dispatcher) { Thread.currentThread() }
            val callbackThreads = mutableListOf<Thread>()
            val contextThreads = mutableListOf<Thread>()
            val finished = CompletableDeferred<CanvasFileActionUiState>()
            try {
                val actions =
                    CanvasFileActions(
                        scope = scope,
                        currentContext = {
                            contextThreads += Thread.currentThread()
                            context
                        },
                        onState = { state ->
                            callbackThreads += Thread.currentThread()
                            if (state != null && !state.isActive) finished.complete(state)
                        },
                    ) {
                        withContext(Dispatchers.Default) {
                            phase(CanvasFileActionStage.PREPARING, "board.png")
                            ensureCurrent()
                            beginCommit()
                            CanvasFileOutcome.COMPLETED
                        }
                    }
                withContext(dispatcher) {
                    assertTrue(actions.start(CanvasWorkspaceEffect.DownloadAsset("asset", "board.png"), context))
                }
                val terminal = withTimeout(5_000) { finished.await() }
                assertEquals(CanvasFileActionStage.SUCCEEDED, terminal.stage)
                assertFalse(terminal.canCancel)
                assertFalse(terminal.canRetry)
                assertTrue(callbackThreads.size >= 4)
                assertTrue(contextThreads.size >= 4)
                // Coroutine debugging can decorate thread names; identity verifies actual confinement.
                assertTrue(callbackThreads.all { it === ownerThread }, "State callbacks left the owner thread: $callbackThreads")
                assertTrue(contextThreads.all { it === ownerThread }, "Context reads left the owner thread: $contextThreads")
            } finally {
                scope.cancel()
                dispatcher.close()
            }
        }
}
