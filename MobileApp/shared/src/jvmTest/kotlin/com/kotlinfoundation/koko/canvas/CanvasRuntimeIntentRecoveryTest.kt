package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasErrorResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.canvas.CanvasRecoveryDrafts
import com.kotlinfoundation.koko.presentation.canvas.completedLocalDocument
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real editor/runtime, admitted native framing and Room rows exercise errors before authority replacement captures completed work. */
class CanvasRuntimeIntentRecoveryTest {
    @Test
    fun `an actual correlated host rejection rolls back its stale edit while preserving an unrelated completed addition`() =
        runBlocking {
            withOfflineRuntime {
                network.packetDelivery = { it.from != guest.endpoint || it.message !is CanvasOperationRequest }
                runtime.onUiEvent(CanvasWorkspaceUiEvent.SelectElement(CanvasOfflineRuntimeFixture.NOTE_ID))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.EditSelectedText)
                runtime.onUiEvent(CanvasWorkspaceUiEvent.EditorTextChanged("Stale private intention"))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.SaveEditor)
                addPendingText("Unrelated completed addition")
                await {
                    network.packets.any {
                        val request = it.message as? CanvasOperationRequest
                        request != null && CanvasDocumentCodec.decodeOperation(request.operation).command is CanvasCommand.Update
                    }
                }
                val request =
                    network.packets.mapNotNull { it.message as? CanvasOperationRequest }.single {
                        CanvasDocumentCodec.decodeOperation(it.operation).command is CanvasCommand.Update
                    }
                editRemoteNote("New canonical host content")
                network.packetDelivery = { packet ->
                    val edit = packet.message as? CanvasOperationRequest
                    packet.from != guest.endpoint || edit == null || edit.operation == request.operation
                }
                network.send(guest.endpoint, host.endpoint, request)
                await {
                    guest.repository.canvasState.value.rejectedIntents
                        .isNotEmpty() && state.optimistic.size == 1
                }
                assertFalse(CanvasOfflineRuntimeFixture.NOTE_ID in state.optimistic)
                val pendingText =
                    state.optimistic.values
                        .single()
                        ?.content as CanvasContent.Text
                assertEquals("Unrelated completed addition", pendingText.text)
                assertEquals(guest.repository.canvasState.value.document, state.shared.document)
                val pending = state.optimistic
                network.send(guest.endpoint, host.endpoint, request)
                await { network.packets.filter { it.message is CanvasErrorResponse }.size >= 2 }
                assertEquals(pending, state.optimistic)
                network.packetDelivery = null
            }
        }

    @Test
    fun `a live delivery advisory preserves another completed intention and its exact recoverable private copy`() =
        runBlocking {
            withOfflineRuntime {
                val archive = assertNotNull(storage.get(liveId).getOrThrow())
                network.packetDelivery = { it.from != guest.endpoint || it.message !is CanvasOperationRequest }
                addPendingText("Completed while the other edit finishes delivery")
                await { network.packets.any { it.from == guest.endpoint && it.message is CanvasOperationRequest } }
                val before = state
                val message = "The edit was accepted, but delivery stopped. Refresh the canvas to recover."
                network.send(host.endpoint, guest.endpoint, CanvasErrorResponse(liveId, "accepted-earlier-edit", message, false))
                await { state.error == message }
                assertEquals(before.optimistic, state.optimistic)
                val saved = assertNotNull(CanvasRecoveryDrafts(branches, storage).preserve(state, liveId, host.id, archive.participants))
                assertEquals(before.completedLocalDocument().copy(id = saved.id), CanvasDocumentCodec.decode(saved.documentJson))
                val branch = assertNotNull(branches.get(saved.id, guest.id).getOrThrow())
                assertEquals(before.shared.document, CanvasDocumentCodec.decode(branch.baseDocumentJson))
                assertEquals(archive, storage.get(liveId).getOrThrow())
                network.packetDelivery = null
            }
        }

    @Test
    fun `native readiness failure while completed edits wait in the runtime queue cannot erase their recovery capture`() =
        runBlocking {
            withOfflineRuntime {
                val acceptedId = liveId
                val archive = assertNotNull(storage.get(acceptedId).getOrThrow())
                network.partition(host.endpoint, guest.endpoint)
                addPendingText("First queued completed intention")
                addPendingText("Second queued completed intention")
                val completed = state
                await { errors.isNotEmpty() && state.shared.readOnly }
                assertEquals(completed.optimistic, state.optimistic)
                assertNotNull(state.error)
                val saved =
                    assertNotNull(CanvasRecoveryDrafts(branches, storage).preserve(state, acceptedId, host.id, archive.participants))
                assertEquals(completed.completedLocalDocument().copy(id = saved.id), CanvasDocumentCodec.decode(saved.documentJson))
                assertTrue(state.optimistic.isNotEmpty())
                runtime.onUiEvent(CanvasWorkspaceUiEvent.DismissError)
                assertEquals(completed.optimistic, state.optimistic)
            }
        }

    @Test
    fun `pausing input completes the active stroke before the recoverable snapshot is captured`() =
        runBlocking {
            withOfflineRuntime {
                val archive = assertNotNull(storage.get(liveId).getOrThrow())
                network.packetDelivery = { it.from != guest.endpoint || it.message !is CanvasOperationRequest }
                runtime.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(20.0, 30.0)))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(CanvasPoint(70.0, 80.0)))
                assertNotNull(state.inkDraft)
                assertTrue(state.optimistic.isEmpty())
                runtime.inputGate.recovery(true)
                val captured = state
                assertNull(captured.inkDraft)
                assertTrue(captured.optimistic.values.any { it?.content is CanvasContent.Ink })
                val saved =
                    assertNotNull(CanvasRecoveryDrafts(branches, storage).preserve(captured, liveId, host.id, archive.participants))
                assertEquals(captured.completedLocalDocument().copy(id = saved.id), CanvasDocumentCodec.decode(saved.documentJson))
                network.packetDelivery = null
            }
        }
}
