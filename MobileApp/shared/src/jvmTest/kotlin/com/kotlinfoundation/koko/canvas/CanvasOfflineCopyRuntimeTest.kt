package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Exercises runtime capture/navigation against actual Room rows, not a second implementation of branch creation. */
class CanvasOfflineCopyRuntimeTest {
    @Test
    fun `an offline copy freezes accepted state separately from pending local input and never overwrites its archive`() =
        runBlocking {
            withOfflineRuntime {
                val accepted = guest.repository.canvasState.value.document
                val archive = assertNotNull(storage.get(liveId).getOrThrow())
                assertEquals(CanvasSavedWorkKind.HUDDLE, archive.kind)
                network.packetDelivery = { it.from != guest.endpoint || it.message !is CanvasOperationRequest }
                addPendingText("Not accepted by the host")
                val local = state.elements
                assertTrue(state.optimistic.isNotEmpty())
                val draft = createCopy()
                network.packetDelivery = null

                val branch = assertNotNull(branches.get(draft.id, guest.id).getOrThrow())
                assertEquals(accepted, CanvasDocumentCodec.decode(branch.baseDocumentJson))
                assertEquals(local, CanvasDocumentCodec.decode(draft.documentJson).elements)
                assertEquals(draft.id, state.document.id)
                assertEquals(CanvasSavedWorkKind.DRAFT, draft.kind)
                assertEquals(guest.id, branch.ownerId)
                assertEquals(liveId, branch.sourceActivityId)
                assertEquals(host.id, branch.sourceHostProfileId)
                assertEquals(accepted, host.repository.canvasState.value.document)
                assertEquals(archive, storage.get(liveId).getOrThrow())
                assertTrue(modes.last())
                assertFalse(state.shared.readOnly)
                assertTrue(errors.isEmpty())
            }
        }

    @Test
    fun `returning to the live canvas flushes the private edits and retains both saved records`() =
        runBlocking {
            withOfflineRuntime {
                val archive = assertNotNull(storage.get(liveId).getOrThrow())
                val draft = createCopy()
                editPrivateNote("A private improvement")
                val privateDocument = state.shared.document
                returnLive()

                val savedDraft = assertNotNull(storage.get(draft.id).getOrThrow())
                assertEquals(draft.participants, savedDraft.participants)
                assertEquals(privateDocument, CanvasDocumentCodec.decode(savedDraft.documentJson))
                assertEquals(CanvasSavedWorkKind.DRAFT, savedDraft.kind)
                assertEquals("A private improvement", (privateDocument.elements.single().content as CanvasContent.Note).text)
                assertEquals(archive, storage.get(liveId).getOrThrow())
                assertEquals(guest.repository.canvasState.value.document, state.shared.document)
                assertFalse(modes.last())
                assertNotNull(branches.get(draft.id, guest.id).getOrThrow())
                await { state.offline.pending.map { it.id } == listOf(draft.id) }
                assertEquals(listOf(draft.id), state.offline.pending.map { it.id })
                runtime.openSaved(draft.id)
                editPrivateNote("A private improvement after reopening")
                returnLive()
                val reopened = assertNotNull(storage.get(draft.id).getOrThrow())
                assertEquals(draft.participants, reopened.participants)
                review(draft.id)
                val eligible = assertNotNull(state.offline.review)
                assertTrue(eligible.resolution.canApply && eligible.resolution.hasChanges)
                assertTrue(errors.isEmpty())
            }
        }
}
