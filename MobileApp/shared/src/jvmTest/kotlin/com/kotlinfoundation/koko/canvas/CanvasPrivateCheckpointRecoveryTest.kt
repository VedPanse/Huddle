package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasBranchRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasBranchSource
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.SavedWorkLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasPrivateCheckpointRecoveryTest {
    @Test
    fun `a failed private record blocks return and stale review until a safe retry captures the latest document`() =
        runBlocking {
            withOfflineRuntime {
                withRecoveryRuntime {
                    val draft = openFutureCopy()
                    val durableBefore = assertNotNull(source.storage.get(draft.id).getOrThrow())
                    editNote("Latest accepted private work")
                    val latest = state.shared.document
                    assertTrue(errors.any { it.message == "Invalid saved canvas dates." })
                    assertTrue(runtime.flush().isFailure)

                    runtime.onUiEvent(CanvasOfflineUiEvent.ReturnToShared)
                    await { state.offline.error != null && !state.offline.isWorking }
                    assertEquals(draft.id, state.document.id)
                    assertEquals(durableBefore, source.storage.get(draft.id).getOrThrow())
                    runtime.onUiEvent(CanvasOfflineUiEvent.DismissReview)
                    await { state.offline.error == null }
                    runtime.onUiEvent(CanvasOfflineUiEvent.Review(draft.id))
                    await { state.offline.error != null && !state.offline.isWorking }
                    assertNull(state.offline.review)
                    assertEquals(draft.id, state.document.id)

                    now = RECOVERED_TIME
                    runtime.onUiEvent(CanvasOfflineUiEvent.Review(draft.id))
                    await { state.offline.review != null && !state.offline.isWorking }
                    assertEquals(latest, assertNotNull(state.offline.review).plan.local)
                    runtime.onUiEvent(CanvasOfflineUiEvent.DismissReview)
                    runtime.onUiEvent(CanvasOfflineUiEvent.ReturnToShared)
                    await { state.document.id == source.liveId && !state.offline.isWorking }
                    val recovered = assertNotNull(source.storage.get(draft.id).getOrThrow())
                    assertEquals(latest, CanvasDocumentCodec.decode(recovered.documentJson))
                    assertEquals(CanvasSavedWorkKind.DRAFT, recovered.kind)
                }
            }
        }

    @Test
    fun `an editable private document at the asset limit saves and reopens without losing references`() =
        runBlocking {
            withOfflineRuntime {
                val document =
                    CanvasDocument(
                        id = "private-at-asset-limit",
                        elements =
                            List(SavedWorkLimits.MAX_ASSETS) { index ->
                                CanvasElement(
                                    "file-$index",
                                    guest.id,
                                    CanvasBounds(0.0, 0.0, 20.0, 20.0),
                                    CanvasContent.FileCard("asset-$index", "file-$index.txt", "text/plain", 1),
                                )
                            } +
                                CanvasElement(
                                    CanvasOfflineRuntimeFixture.NOTE_ID,
                                    guest.id,
                                    CanvasBounds(0.0, 0.0, 200.0, 100.0),
                                    CanvasContent.Note("Before edit"),
                                ),
                    )
                storage
                    .save(
                        CanvasSavedWork(
                            document.id,
                            "Private with files",
                            CanvasSavedWorkKind.DRAFT,
                            guest.id,
                            listOf(Participant(guest.id, "Phone")),
                            CanvasDocumentCodec.encode(document),
                            1_000,
                            1_000,
                            document.assetIds.sorted(),
                        ),
                    ).getOrThrow()
                runtime.openSaved(document.id)
                editPrivateNote("Still editable at the limit")
                val accepted = state.shared.document
                runtime.flush().getOrThrow()
                runtime.openLive()
                runtime.openSaved(document.id)
                assertEquals(accepted, state.shared.document)
                assertEquals(SavedWorkLimits.MAX_ASSETS, state.shared.document.assetIds.size)
                assertEquals(CanvasSavedWorkKind.DRAFT, storage.get(document.id).getOrThrow()?.kind)
                assertTrue(errors.isEmpty())
            }
        }

    @Test
    fun `close retries the latest private authority after an earlier metadata failure`() =
        runBlocking {
            withOfflineRuntime {
                withRecoveryRuntime {
                    val draft = openFutureCopy()
                    editNote("Captured at close")
                    val latest = state.shared.document
                    assertTrue(errors.isNotEmpty())
                    now = RECOVERED_TIME
                    runtime.close()
                    await {
                        source.storage.get(draft.id).getOrThrow()?.let {
                            CanvasDocumentCodec.decode(it.documentJson) == latest
                        } == true
                    }
                    assertEquals(
                        CanvasSavedWorkKind.DRAFT,
                        source.storage
                            .get(draft.id)
                            .getOrThrow()
                            ?.kind,
                    )
                }
            }
        }

    @Test
    fun `flushing and closing a read-only archive never rewrite it as a private draft`() =
        runBlocking {
            withOfflineRuntime {
                runtime.openSaved(liveId)
                val before = assertNotNull(storage.get(liveId).getOrThrow())
                assertTrue(state.shared.readOnly)
                runtime.flush().getOrThrow()
                assertEquals(before, storage.get(liveId).getOrThrow())
                runtime.close()
                yield()
                assertEquals(before, storage.get(liveId).getOrThrow())
                assertEquals(CanvasSavedWorkKind.HUDDLE, storage.get(liveId).getOrThrow()?.kind)
            }
        }
}

/** A genuine saved draft created after this runtime's injected wall clock, as after a backwards clock correction. */
private class PrivateCheckpointRuntime(
    val source: CanvasOfflineRuntimeFixture,
    scope: CoroutineScope,
) {
    var now = 10_000L
    val errors = mutableListOf<Throwable>()
    private val branches =
        CanvasBranchRepository(source.database.canvasBranchDao(), BackgroundExecutor(Dispatchers.Default, reportError = {})) { 20_000 }
    val runtime =
        HuddleCanvasRuntime(
            scope,
            source.guest.repository,
            source.guest.repository,
            source.storage,
            source.guest.assets,
            errors::add,
            {},
            {},
            nowEpochMillis = { now },
        )
    val state get() = runtime.uiState.value

    init {
        runtime.enableOfflineCopies(branches) {}
    }

    suspend fun openFutureCopy(): CanvasSavedWork {
        await { state.offline.canCreate }
        val base = source.guest.repository.canvasState.value.document
        val origin =
            CanvasBranchSource(
                base,
                source.liveId,
                source.host.id,
                source.guest.id,
                "Retryable private work",
                source.guest.repository.state.value.participants,
            )
        val draft = branches.create(origin, "private-recovery").getOrThrow()
        runtime.openSaved(draft.id)
        await { state.offline.currentBranch?.id == draft.id && state.offline.canReturnToShared }
        return draft
    }

    suspend fun editNote(text: String) {
        runtime.onUiEvent(CanvasWorkspaceUiEvent.SelectElement(CanvasOfflineRuntimeFixture.NOTE_ID))
        runtime.onUiEvent(CanvasWorkspaceUiEvent.EditSelectedText)
        runtime.onUiEvent(CanvasWorkspaceUiEvent.EditorTextChanged(text))
        runtime.onUiEvent(CanvasWorkspaceUiEvent.SaveEditor)
        await {
            val note =
                state.shared.document.elements
                    .single()
                    .content as CanvasContent.Note
            note.text == text
        }
    }
}

private suspend fun CanvasOfflineRuntimeFixture.withRecoveryRuntime(block: suspend PrivateCheckpointRuntime.() -> Unit) {
    val scope = CoroutineScope(currentCoroutineContext() + SupervisorJob(currentCoroutineContext().job))
    val recovery = PrivateCheckpointRuntime(this, scope)
    try {
        recovery.block()
    } finally {
        recovery.now = RECOVERED_TIME
        recovery.runtime.flush().getOrThrow()
        recovery.runtime.close()
        scope.cancel()
        yield()
    }
}

private const val RECOVERED_TIME = 30_000L
