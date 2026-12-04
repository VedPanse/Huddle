package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasSnapshotRequest
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Covers the canvas arrow's real OpenHistory effect instead of the explicit Leave action. */
@OptIn(ExperimentalCoroutinesApi::class)
class HuddleCanvasBackNavigationTest {
    @Test
    fun `host and invitee return to nearby after flushing while their shared activity remains admitted`() =
        runTest {
            for (hostView in listOf(true, false)) {
                withCanvasBackRoom(hostView) {
                    open()
                    val id = activityId
                    val expected = accepted
                    assertEquals(HuddleStage.CANVAS, state.stage)
                    assertTrue(selected.repository.canvasState.value.ready)
                    assertNull(storage.get(id).getOrThrow())

                    back()

                    assertEquals(HuddleStage.NEARBY, state.stage)
                    assertRoomRetained(id)
                    assertEquals(expected, savedDocument(id))
                    assertEquals(CanvasSavedWorkKind.HUDDLE, storage.get(id).getOrThrow()?.kind)
                    viewModel.onUiEvent(HuddleUiEvent.OpenCanvas)
                    runCurrent()
                    assertEquals(HuddleStage.CANVAS, state.stage)
                    assertEquals(expected, state.workspace.document)
                }
            }
        }

    @Test
    fun `back during guest snapshot opening does not checkpoint a placeholder or leave the studio`() =
        runTest {
            withCanvasBackRoom(hostView = false) {
                open(holdSnapshot = true)
                val id = activityId
                assertEquals(HuddleStage.CANVAS, state.stage)
                assertFalse(guest.repository.canvasState.value.ready)
                assertNull(storage.get(id).getOrThrow())

                back()

                assertEquals(HuddleStage.NEARBY, state.stage)
                assertRoomRetained(id)
                assertNull(storage.get(id).getOrThrow())
                network.packetDelivery = null
                network.send(guest.endpoint, host.endpoint, CanvasSnapshotRequest(id))
                advanceTimeBy(100)
                runCurrent()
                assertTrue(guest.repository.canvasState.value.ready)
                assertEquals(accepted, guest.repository.canvasState.value.document)
                assertEquals(HuddleStage.NEARBY, state.stage)
                assertRoomRetained(id)
            }
        }

    @Test
    fun `back waits for an outstanding checkpoint write before changing the destination`() =
        runTest {
            withCanvasBackRoom {
                open()
                val id = activityId
                val expected = accepted
                dao.saveGate = CompletableDeferred()

                back()

                assertTrue(dao.saveStarted)
                assertEquals(HuddleStage.CANVAS, state.stage)
                assertNull(storage.get(id).getOrThrow())
                assertRoomRetained(id)
                assertNotNull(dao.saveGate).complete(Unit)
                runCurrent()
                assertEquals(HuddleStage.NEARBY, state.stage)
                assertEquals(expected, savedDocument(id))
                assertRoomRetained(id)
            }
        }

    @Test
    fun `failed shared checkpoint prevents back and a successful retry keeps every accepted object`() =
        runTest {
            withCanvasBackRoom {
                open()
                val id = activityId
                val expected = accepted
                dao.failWrites = true

                back()

                assertEquals(HuddleStage.CANVAS, state.stage)
                assertTrue(state.actionError?.contains("Storage unavailable") == true)
                assertNull(storage.get(id).getOrThrow())
                assertRoomRetained(id)
                dao.failWrites = false
                back()
                assertEquals(HuddleStage.NEARBY, state.stage)
                assertEquals(expected, savedDocument(id))
                assertNull(state.actionError)
                assertRoomRetained(id)
            }
        }

    @Test
    fun `switch saves the old canvas and invites the chosen identity to a new waiting studio`() =
        runTest {
            withCanvasBackRoom(hostView = false) {
                val third = network.node("ipad")
                open()
                third.discover()
                runCurrent()
                val old = activityId
                val original = accepted
                back()
                viewModel.onUiEvent(HuddleUiEvent.LeaveAndInvite(old, third.id))
                runCurrent()
                assertEquals(original, savedDocument(old))
                val waiting = assertNotNull(selected.repository.peopleState.value.activity)
                assertTrue(waiting.id != old)
                assertEquals(selected.id, waiting.hostProfileId)
                assertEquals(selected.id, assertNotNull(third.repository.peopleState.value.invitation).from.profile.id)
                assertEquals(HuddleStage.NEARBY, state.stage)
            }
        }

    @Test
    fun `failed save or stale switch confirmation keeps the current admission`() =
        runTest {
            withCanvasBackRoom {
                open()
                val old = activityId
                viewModel.onUiEvent(HuddleUiEvent.LeaveAndInvite("past-room", guest.id))
                runCurrent()
                assertRoomRetained(old)
                dao.failWrites = true
                viewModel.onUiEvent(HuddleUiEvent.LeaveAndInvite(old, guest.id))
                runCurrent()
                assertRoomRetained(old)
                assertFalse(state.isLeavingHuddle)
                assertTrue(state.actionError?.contains("Storage unavailable") == true)
            }
        }

    @Test
    fun `private draft back retries a failed save then restores the existing live huddle`() =
        runTest {
            withCanvasBackRoom {
                open()
                val id = activityId
                addPrivateNote()
                val privateDocument = state.workspace.document
                assertTrue(state.isPrivateCanvas)
                assertTrue(privateDocument.elements.isNotEmpty())
                dao.failWrites = true

                back()

                assertEquals(HuddleStage.CANVAS, state.stage)
                assertTrue(state.isPrivateCanvas)
                assertEquals(privateDocument, state.workspace.document)
                assertTrue(state.actionError?.contains("Storage unavailable") == true)
                assertRoomRetained(id)
                dao.failWrites = false
                back()
                assertEquals(HuddleStage.NEARBY, state.stage)
                assertFalse(state.isPrivateCanvas)
                assertEquals(privateDocument, savedDocument(privateDocument.id))
                assertEquals(CanvasSavedWorkKind.DRAFT, storage.get(privateDocument.id).getOrThrow()?.kind)
                assertEquals(accepted, state.workspace.document)
                assertRoomRetained(id)
            }
        }

    @Test
    fun `read only archive back restores live workspace without rewriting the accepted archive`() =
        runTest {
            withCanvasBackRoom {
                open()
                val id = activityId
                val document = accepted.copy(id = "old-accepted-board")
                val archive =
                    CanvasSavedWork(
                        id = document.id,
                        title = "Past huddle",
                        kind = CanvasSavedWorkKind.HUDDLE,
                        ownerId = selected.id,
                        participants = listOf(Participant(host.id, "Mac"), Participant(guest.id, "Phone")),
                        documentJson = CanvasDocumentCodec.encode(document),
                        startedAtEpochMillis = 1,
                        updatedAtEpochMillis = 1,
                    )
                storage.save(archive).getOrThrow()
                val before = assertNotNull(storage.get(archive.id).getOrThrow())
                viewModel.onUiEvent(HuddleUiEvent.SavedCanvasSelected(archive.id))
                runCurrent()
                assertEquals(HuddleStage.HISTORY, state.stage)
                assertTrue(state.workspace.shared.readOnly)

                back()

                assertEquals(HuddleStage.NEARBY, state.stage)
                assertFalse(state.isPrivateCanvas)
                assertEquals(accepted, state.workspace.document)
                assertEquals(before, storage.get(archive.id).getOrThrow())
                assertRoomRetained(id)
            }
        }
}
