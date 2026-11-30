package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChoice
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasOfflineMergeRuntimeTest {
    @Test
    fun `conflicts require an explicit choice and a changed live board invalidates the reviewed choice`() =
        runBlocking {
            withOfflineRuntime {
                val draft = createCopy()
                editPrivateNote("Offline edit")
                returnLive()
                editRemoteNote("Someone else's edit")
                review(draft.id)
                val frozen = assertNotNull(state.offline.review)
                assertEquals(listOf(CanvasOfflineRuntimeFixture.NOTE_ID), frozen.plan.conflicts.map { it.elementId })
                assertFalse(frozen.resolution.canApply)
                runtime.onUiEvent(CanvasOfflineUiEvent.Apply)
                await { state.offline.error != null && !state.offline.isWorking }
                assertTrue(mergeRequests().isEmpty())
                assertNull(branches.get(draft.id, guest.id).getOrThrow()?.mergedLocalRevision)

                runtime.onUiEvent(CanvasOfflineUiEvent.Choose(CanvasOfflineRuntimeFixture.NOTE_ID, CanvasMergeChoice.USE_LOCAL))
                await {
                    state.offline.review
                        ?.resolution
                        ?.canApply == true
                }
                editRemoteNote("An even later shared edit")
                await { state.offline.review?.isStale == true }
                runtime.onUiEvent(CanvasOfflineUiEvent.Apply)
                await { state.offline.error != null && !state.offline.isWorking }
                assertTrue(mergeRequests().isEmpty())
                assertNull(branches.get(draft.id, guest.id).getOrThrow()?.mergedSharedRevision)

                runtime.onUiEvent(CanvasOfflineUiEvent.Refresh)
                await {
                    state.offline.review?.let { !it.isStale && it.plan.remote.revision > frozen.plan.remote.revision } == true &&
                        !state.offline.isWorking
                }
                val refreshed = assertNotNull(state.offline.review)
                assertTrue(refreshed.choices.isEmpty())
                assertFalse(refreshed.resolution.canApply)
                runtime.onUiEvent(CanvasOfflineUiEvent.Choose(CanvasOfflineRuntimeFixture.NOTE_ID, CanvasMergeChoice.KEEP_REMOTE))
                await {
                    state.offline.review
                        ?.resolution
                        ?.canApply == true
                }
                assertTrue(mergeRequests().isEmpty())
                assertNotNull(storage.get(draft.id).getOrThrow())
            }
        }

    @Test
    fun `native delivery and an accepted delta do not mark a branch merged before the correlated host receipt`() =
        runBlocking {
            withOfflineRuntime {
                val draft = createCopy()
                editPrivateNote("Approved offline work")
                val privateJson = assertNotNull(storage.get(draft.id).getOrThrow()).documentJson
                returnLive()
                review(draft.id)
                applyWithoutConfirmation()

                assertEquals(1, mergeRequests().size)
                assertTrue(mergeRequests().single().requestAck)
                assertTrue(state.offline.isWorking)
                assertEquals(
                    "Approved offline work",
                    (
                        host.repository.canvasState.value.document.elements
                            .single()
                            .content as CanvasContent.Note
                    ).text,
                )
                assertNull(branches.get(draft.id, guest.id).getOrThrow()?.mergedLocalRevision)
                assertEquals(privateJson, storage.get(draft.id).getOrThrow()?.documentJson)

                deliverConfirmation()
                await { branches.get(draft.id, guest.id).getOrThrow()?.mergedLocalRevision != null && !state.offline.isWorking }
                val receipt = assertNotNull(branches.get(draft.id, guest.id).getOrThrow())
                assertEquals(CanvasDocumentCodec.decode(privateJson).revision, receipt.mergedLocalRevision)
                assertEquals(host.repository.canvasState.value.document.revision, receipt.mergedSharedRevision)
                assertEquals(privateJson, storage.get(draft.id).getOrThrow()?.documentJson)
                assertNull(state.offline.review)
                assertEquals(liveId, state.document.id)
                assertTrue(errors.isEmpty())
            }
        }

    @Test
    fun `owner change activity leave and runtime cancellation never record success from a late acknowledgement`() =
        runBlocking {
            for (interruption in MergeInterruption.entries) {
                withOfflineRuntime {
                    val ownerId = guest.id
                    val draft = createCopy()
                    editPrivateNote("Work awaiting confirmation")
                    returnLive()
                    review(draft.id)
                    applyWithoutConfirmation()
                    when (interruption) {
                        MergeInterruption.OWNER_CHANGED -> {
                            val oldProfile = assertNotNull(guest.profile.row.value)
                            guest.profile.row.value = oldProfile.copy(id = "replacement-owner")
                            guest.repository.initialize().getOrThrow()
                            await { state.shared.userId == "replacement-owner" && state.offline.review == null }
                        }

                        MergeInterruption.ACTIVITY_LEFT -> {
                            guest.repository.leave().getOrThrow()
                            await { guest.repository.peopleState.value.activity == null && state.offline.review == null }
                        }

                        MergeInterruption.RUNTIME_CLOSED -> {
                            runtime.close()
                        }
                    }
                    deliverConfirmation()
                    yield()
                    val saved = assertNotNull(branches.get(draft.id, ownerId).getOrThrow())
                    assertNull(saved.mergedLocalRevision, interruption.name)
                    assertNull(saved.mergedSharedRevision, interruption.name)
                    assertNotNull(storage.get(draft.id).getOrThrow())
                }
            }
        }

    private enum class MergeInterruption { OWNER_CHANGED, ACTIVITY_LEFT, RUNTIME_CLOSED }
}
