package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.presentation.canvas.CanvasBranchNavigation
import com.kotlinfoundation.koko.presentation.canvas.CanvasBranchServices
import com.kotlinfoundation.koko.presentation.canvas.CanvasBranchesRuntime
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasBranchPauseOwnershipTest {
    @Test
    fun `late cleanup from an invalidated action cannot release a newer scene's input pause`() =
        runBlocking {
            withOfflineRuntime {
                val managerScope = CoroutineScope(currentCoroutineContext() + SupervisorJob(currentCoroutineContext().job))
                val race = PauseRace(this, managerScope)
                try {
                    race.startObsoleteCopy()
                    race.startReplacementCopy()
                    race.finishObsoleteCopy()
                    race.finishCurrentCopy()
                } finally {
                    race.close()
                }
            }
        }
}

/** Holds each flush independently so cancellation cleanup can finish after another scene owns the input pause. */
private class PauseRace(
    private val source: CanvasOfflineRuntimeFixture,
    private val managerScope: CoroutineScope,
) {
    private val shared = source.state.shared
    private val editor = CanvasEditorController().apply { updateShared(shared) }
    private val enteredA = CompletableDeferred<Unit>()
    private val releaseA = CompletableDeferred<Unit>()
    private val exitedA = CompletableDeferred<Unit>()
    private val enteredB = CompletableDeferred<Unit>()
    private val releaseB = CompletableDeferred<Unit>()
    private val pauses = mutableListOf<Boolean>()
    private val opened = mutableListOf<CanvasSavedWork>()
    private var privateMode = false
    private var flushCount = 0
    private var releasedBeforeOldCleanup = 0
    private val manager =
        CanvasBranchesRuntime(
            managerScope,
            editor,
            source.guest.repository,
            CanvasBranchServices(source.branches, source.storage, source.guest.assets),
            CanvasBranchNavigation(
                isPrivate = { privateMode },
                flush = ::flush,
                openWork = ::openWork,
                openLive = { error("This test never requests a return to the shared canvas.") },
                pause = ::pause,
            ),
        )

    suspend fun startObsoleteCopy() {
        await { editor.uiState.value.offline.canCreate }
        manager.handle(CanvasOfflineUiEvent.CreateCopy("A obsolete scene"))
        await { enteredA.isCompleted }
        assertTrue(editor.uiState.value.inputPaused)
    }

    suspend fun startReplacementCopy() {
        privateMode = true
        editor.updateShared(shared.copy(document = CanvasDocument(id = "temporary-private-scene")))
        await { !editor.uiState.value.offline.canCreate && !editor.uiState.value.inputPaused }
        assertFalse(exitedA.isCompleted)
        privateMode = false
        editor.updateShared(shared)
        await { editor.uiState.value.offline.canCreate }
        manager.handle(CanvasOfflineUiEvent.CreateCopy("B current scene"))
        await { enteredB.isCompleted }
        assertTrue(editor.uiState.value.inputPaused)
        releasedBeforeOldCleanup = pauses.count { !it }
    }

    suspend fun finishObsoleteCopy() {
        releaseA.complete(Unit)
        await { exitedA.isCompleted }
        yield()
        assertEquals(releasedBeforeOldCleanup, pauses.count { !it })
        assertTrue(editor.uiState.value.inputPaused)
        assertTrue(editor.uiState.value.offline.isWorking)
        assertTrue(opened.isEmpty())
    }

    suspend fun finishCurrentCopy() {
        releaseB.complete(Unit)
        await { opened.isNotEmpty() && !editor.uiState.value.inputPaused }
        assertEquals("B current scene", opened.single().title)
        val retained = source.branches.observePending(source.liveId, source.guest.id).first()
        assertEquals(setOf("A obsolete scene", "B current scene"), retained.map { it.title }.toSet())
        assertEquals(opened.single().id, retained.single { it.title == "B current scene" }.id)
    }

    suspend fun close() {
        releaseA.complete(Unit)
        releaseB.complete(Unit)
        manager.close()
        managerScope.cancel()
        yield()
    }

    private suspend fun flush() {
        when (flushCount++) {
            0 -> {
                enteredA.complete(Unit)
                try {
                    withContext(NonCancellable) { releaseA.await() }
                } finally {
                    exitedA.complete(Unit)
                }
            }

            1 -> {
                enteredB.complete(Unit)
                releaseB.await()
            }

            else -> {
                error("Only the two controlled copy actions should flush.")
            }
        }
    }

    private fun openWork(work: CanvasSavedWork) {
        opened += work
        privateMode = true
        editor.updateShared(shared.copy(document = CanvasDocumentCodec.decode(work.documentJson)))
    }

    private fun pause(paused: Boolean) {
        pauses += paused
        editor.pauseInput(paused)
    }
}
