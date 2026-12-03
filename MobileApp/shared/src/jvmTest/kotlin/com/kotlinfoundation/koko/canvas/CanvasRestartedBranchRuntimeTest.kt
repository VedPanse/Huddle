package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasBranchSource
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeDocumentConflictKind
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.presentation.canvas.CanvasBranchNavigation
import com.kotlinfoundation.koko.presentation.canvas.CanvasBranchServices
import com.kotlinfoundation.koko.presentation.canvas.CanvasBranchesRuntime
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasRestartedBranchRuntimeTest {
    @Test
    fun `an ancestor branch reviews under the admitted target ID and records only its canonical host receipt`() =
        runBlocking {
            withOfflineRuntime {
                withRestartedBranch {
                    val frozen = assertNotNull(source.branches.get(draft.id, source.guest.id).getOrThrow())
                    review()
                    val current = assertNotNull(state.review)
                    assertEquals(source.liveId, current.plan.remote.id)
                    assertEquals(source.liveId, current.resolution.documentId)
                    assertTrue(current.resolution.canApply)
                    source.holdConfirmations()
                    manager.handle(CanvasOfflineUiEvent.Apply)
                    await { source.mergeRequests().isNotEmpty() }
                    await { source.host.repository.canvasState.value.document.revision > current.plan.remote.revision }
                    assertTrue(state.isWorking)
                    assertNull(
                        source.branches
                            .get(draft.id, source.guest.id)
                            .getOrThrow()
                            ?.mergedTargetDocumentId,
                    )
                    source.deliverConfirmation()
                    await {
                        !state.isWorking && source.branches
                            .get(draft.id, source.guest.id)
                            .getOrThrow()
                            ?.mergedTargetDocumentId == source.liveId
                    }
                    val merged = assertNotNull(source.branches.get(draft.id, source.guest.id).getOrThrow())
                    assertEquals(frozen.baseDocumentJson, merged.baseDocumentJson)
                    assertEquals(frozen.baseSha256, merged.baseSha256)
                    val sharedNote =
                        source.host.repository.canvasState.value.document.elements
                            .single()
                            .content as CanvasContent.Note
                    assertEquals("Private ancestor input", sharedNote.text)
                    assertEquals(
                        privateJson,
                        source.storage
                            .get(draft.id)
                            .getOrThrow()
                            ?.documentJson,
                    )
                }
            }
        }

    @Test
    fun `a claimed ancestor cannot expose a branch to a current host outside its original participants`() =
        runBlocking {
            withOfflineRuntime {
                withRestartedBranch(allowCurrentHost = false) {
                    await { state.canReview }
                    assertTrue(state.pending.isEmpty())
                    manager.handle(CanvasOfflineUiEvent.Review(draft.id))
                    await { state.error != null && !state.isWorking }
                    assertNull(state.review)
                    assertTrue(source.mergeRequests().isEmpty())
                    assertEquals(
                        privateJson,
                        source.storage
                            .get(draft.id)
                            .getOrThrow()
                            ?.documentJson,
                    )
                }
            }
        }

    @Test
    fun `a clear after the source archive stays an explicit unmergeable board conflict`() =
        runBlocking {
            withOfflineRuntime {
                withRestartedBranch {
                    source.host.repository
                        .submitCanvas(CanvasCommand.Clear)
                        .getOrThrow()
                    await { source.guest.repository.canvasState.value.document.generation == 1L }
                    review()
                    val reviewed = assertNotNull(state.review)
                    assertEquals(CanvasMergeDocumentConflictKind.GENERATION_CHANGED, reviewed.plan.documentConflict?.kind)
                    assertFalse(reviewed.resolution.canApply)
                    manager.handle(CanvasOfflineUiEvent.Apply)
                    await { state.error != null && !state.isWorking }
                    assertTrue(source.mergeRequests().isEmpty())
                    assertNull(
                        source.branches
                            .get(draft.id, source.guest.id)
                            .getOrThrow()
                            ?.mergedTargetDocumentId,
                    )
                }
            }
        }
}

private class RestartedBranchRuntime(
    val source: CanvasOfflineRuntimeFixture,
    private val scope: CoroutineScope,
) {
    private val lineage = lineageRepository(source.database)
    private val editor = CanvasEditorController().apply { updateShared(source.state.shared) }
    lateinit var draft: CanvasSavedWork
        private set
    lateinit var privateJson: String
        private set
    val manager =
        CanvasBranchesRuntime(
            scope,
            editor,
            source.guest.repository,
            CanvasBranchServices(source.branches, source.storage, source.guest.assets, lineage = lineage),
            CanvasBranchNavigation({ false }, {}, { error("The prepared private branch is already stored.") }, {}, editor::pauseInput),
        )
    val state get() = editor.uiState.value.offline

    init {
        scope.launch { source.runtime.uiState.collect { editor.updateShared(it.shared) } }
    }

    suspend fun prepare(allowCurrentHost: Boolean) {
        val remote = source.guest.repository.canvasState.value.document
        val original = remote.copy(id = "previous-huddle")
        lineage.accept(remote, source.guest.id, source.host.id, listOf(lineageAncestor(original))).getOrThrow()
        val participants =
            listOf(
                Participant(source.guest.id, "Owner"),
                Participant(
                    if (allowCurrentHost) source.host.id else "retired-host",
                    "Original host",
                ),
            )
        val branch = CanvasBranchSource(original, original.id, participants.last().id, source.guest.id, "Older offline copy", participants)
        val before = source.branches.create(branch, "ancestor-private-copy").getOrThrow()
        val document = CanvasDocumentCodec.decode(before.documentJson)
        val edited =
            document.copy(
                revision = document.revision + 1,
                elements =
                    listOf(
                        document.elements.single().copy(
                            version = document.elements.single().version + 1,
                            content = CanvasContent.Note("Private ancestor input"),
                        ),
                    ),
            )
        privateJson = CanvasDocumentCodec.encode(edited)
        draft = before.copy(documentJson = privateJson, updatedAtEpochMillis = before.updatedAtEpochMillis + 1)
        source.storage.save(draft).getOrThrow()
        // Database observation may already be waiting for the old target; a reload picks up accepted lineage atomically.
        manager.handle(CanvasOfflineUiEvent.Refresh)
        await { state.canReview && (!allowCurrentHost || state.pending.any { it.id == draft.id }) }
    }

    suspend fun review() {
        manager.handle(CanvasOfflineUiEvent.Review(draft.id))
        await { state.review != null && !state.isWorking }
    }

    fun close() {
        manager.close()
        scope.cancel()
    }
}

private suspend fun CanvasOfflineRuntimeFixture.withRestartedBranch(
    allowCurrentHost: Boolean = true,
    block: suspend RestartedBranchRuntime.() -> Unit,
) {
    val scope = CoroutineScope(currentCoroutineContext() + SupervisorJob(currentCoroutineContext().job))
    val fixture = RestartedBranchRuntime(this, scope)
    try {
        fixture.prepare(allowCurrentHost)
        fixture.block()
    } finally {
        fixture.close()
    }
}
