package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.presentation.canvas.CanvasBranchNavigation
import com.kotlinfoundation.koko.presentation.canvas.CanvasBranchServices
import com.kotlinfoundation.koko.presentation.canvas.CanvasBranchesRuntime
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CanvasOfflineCopyPreparationTest {
    @Test
    fun `a private fork preserves completed input without awaiting the unavailable native quorum flush`() =
        runBlocking {
            withOfflineRuntime {
                withCopyPreparation({}) {
                    addCompletedText()
                    val frozen = editor.uiState.value
                    editor.updateShared(frozen.shared.copy(readOnly = true))
                    manager.handle(CanvasOfflineUiEvent.CreateCopy("Copied during recovery"))
                    await { opened.isNotEmpty() && !editor.uiState.value.offline.isWorking }
                    assertEquals(CanvasPanel.NONE, editor.uiState.value.panel)
                    val saved = opened.single()
                    val branch = assertNotNull(source.branches.get(saved.id, source.guest.id).getOrThrow())
                    assertEquals(frozen.shared.document, CanvasDocumentCodec.decode(branch.baseDocumentJson))
                    assertEquals(
                        frozen.optimistic.values.filterNotNull(),
                        CanvasDocumentCodec
                            .decode(saved.documentJson)
                            .elements
                            .filter {
                                it.id !in
                                    frozen.shared.document.elements
                                        .map { accepted -> accepted.id }
                            },
                    )
                    assertTrue(editor.uiState.value.offline.error == null)
                }
            }
        }

    @Test
    fun `preparation failure remains visible while the already saved exact private capture stays discoverable`() =
        runBlocking {
            withOfflineRuntime {
                withCopyPreparation({ error("Injected local checkpoint failure") }) {
                    addCompletedText()
                    val frozen = editor.uiState.value
                    manager.handle(CanvasOfflineUiEvent.CreateCopy("Recoverable preparation failure"))
                    await { editor.uiState.value.offline.error != null && !editor.uiState.value.offline.isWorking }
                    assertEquals("Injected local checkpoint failure", editor.uiState.value.offline.error)
                    assertTrue(opened.isEmpty())
                    val summary =
                        source.storage
                            .observeSaved()
                            .first()
                            .single { it.kind == CanvasSavedWorkKind.DRAFT }
                    val saved = assertNotNull(source.storage.get(summary.id).getOrThrow())
                    assertEquals(
                        frozen.shared.document.copy(
                            id = saved.id,
                            elements =
                                frozen.shared.document.elements +
                                    frozen.optimistic.values.filterNotNull(),
                        ),
                        CanvasDocumentCodec.decode(saved.documentJson),
                    )
                    assertTrue(
                        source.branches
                            .observePending(source.liveId, source.guest.id)
                            .first()
                            .any { it.id == saved.id },
                    )
                }
            }
        }
}

private class CopyPreparation(
    val source: CanvasOfflineRuntimeFixture,
    scope: CoroutineScope,
    prepare: suspend () -> Unit,
) {
    val editor = CanvasEditorController().apply { updateShared(source.state.shared) }
    val opened = mutableListOf<CanvasSavedWork>()
    val manager =
        CanvasBranchesRuntime(
            scope,
            editor,
            source.guest.repository,
            CanvasBranchServices(source.branches, source.storage, source.guest.assets),
            CanvasBranchNavigation(
                isPrivate = { false },
                flush = { error("Creating a private fork must not await native quorum confirmation.") },
                openWork = opened::add,
                openLive = {},
                pause = editor::pauseInput,
                prepareCopy = prepare,
            ),
        )

    fun addCompletedText() {
        editor.onUiEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.TEXT))
        editor.onUiEvent(CanvasWorkspaceUiEvent.EditorTextChanged("Unconfirmed local input"))
        editor.onUiEvent(CanvasWorkspaceUiEvent.SaveEditor)
    }
}

private suspend fun CanvasOfflineRuntimeFixture.withCopyPreparation(
    prepare: suspend () -> Unit,
    block: suspend CopyPreparation.() -> Unit,
) {
    val scope = CoroutineScope(currentCoroutineContext() + SupervisorJob(currentCoroutineContext().job))
    val fixture = CopyPreparation(this, scope, prepare)
    try {
        await { fixture.editor.uiState.value.offline.canCreate }
        fixture.block()
    } finally {
        fixture.manager.close()
        scope.cancel()
    }
}
