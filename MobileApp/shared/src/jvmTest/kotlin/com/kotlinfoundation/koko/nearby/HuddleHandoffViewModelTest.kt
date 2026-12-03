package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasSnapshotRequest
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPromoted
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HuddleHandoffViewModelTest {
    @Test
    fun `hosting invitation opens People and accepting drains queued edits before automatic handoff`() =
        runTest {
            val fixture = HandoffViewModelRoom(this)
            try {
                fixture.open()
                fixture.successor.onUiEvent(HuddleUiEvent.Back)
                runCurrent()
                assertEquals(HuddleStage.NEARBY, fixture.successor.uiState.value.stage)
                val oldId = fixture.room.host.repository.canvasState.value.document.id
                fixture.handoff(fixture.host, CanvasHostHandoffUiEvent.Request(fixture.room.successor.id))
                runCurrent()
                val proposal = assertNotNull(fixture.successor.uiState.value.workspace.hostHandoff).state
                assertTrue(proposal.canAccept)
                assertEquals(CanvasPanel.PEOPLE, fixture.successor.uiState.value.workspace.panel)
                assertEquals(HuddleStage.CANVAS, fixture.successor.uiState.value.stage)
                assertFalse(fixture.successor.uiState.value.workspace.inputPaused)
                fixture.addNote(fixture.successor, "Queued before accepting hosting")
                fixture.handoff(fixture.successor, CanvasHostHandoffUiEvent.Accept(proposal.proposalId))
                fixture.room.settle()
                val promoted = fixture.room.successor.repository.canvasState.value.document
                assertNotEquals(oldId, promoted.id)
                assertTrue(promoted.elements.any { (it.content as? CanvasContent.Note)?.text == "Queued before accepting hosting" })
                assertTrue(fixture.successor.uiState.value.workspace.shared.isHost)
                assertTrue(fixture.successor.uiState.value.workspace.canEdit)
                assertEquals(promoted, fixture.member.uiState.value.workspace.document)
                assertEquals(HuddleStage.NEARBY, fixture.host.uiState.value.stage)
                assertEquals(RoomConnectionStatus.IDLE, fixture.host.uiState.value.room.status)
                assertNotNull(fixture.saved(fixture.room.host).get(oldId).getOrThrow())
                assertNull(fixture.host.uiState.value.workspace.hostHandoff)
            } finally {
                fixture.close()
            }
        }

    @Test
    fun `a rebound member remains read only until the successor rich snapshot has arrived`() =
        runTest {
            val fixture = HandoffViewModelRoom(this)
            try {
                fixture.open()
                val oldId = fixture.room.host.repository.canvasState.value.document.id
                fixture.room.network.packetDelivery = { packet ->
                    val message = packet.message
                    val successorDocument =
                        packet.to == fixture.room.member.endpoint && message is CanvasBlobResponse &&
                            message.kind == "document" && message.activityId != oldId
                    !successorDocument
                }
                fixture.handoff(fixture.host, CanvasHostHandoffUiEvent.Request(fixture.room.successor.id))
                runCurrent()
                val proposal = assertNotNull(fixture.successor.uiState.value.workspace.hostHandoff).state.proposalId
                fixture.handoff(fixture.successor, CanvasHostHandoffUiEvent.Accept(proposal))
                fixture.room.settle()
                val nextId = fixture.room.successor.repository.canvasState.value.document.id
                assertNotEquals(oldId, nextId)
                assertEquals(RoomConnectionStatus.CONNECTED, fixture.room.member.repository.state.value.status)
                assertFalse(fixture.room.member.repository.canvasState.value.ready)
                assertFalse(fixture.member.uiState.value.workspace.canEdit)
                assertFalse(fixture.member.uiState.value.canDraw)
                assertTrue(
                    fixture.room.member.repository
                        .submitCanvas(note("too-early", fixture.room.member.id))
                        .isFailure,
                )
                val stroke = DrawingStroke("too-early-legacy", fixture.room.member.id, 0xFFA9F4C5, 0.01f, listOf(DrawingPoint(0.2f, 0.3f)))
                assertTrue(
                    fixture.room.member.repository
                        .sendStroke(stroke, 0)
                        .isFailure,
                )
                fixture.addNote(fixture.member, "Must wait for the snapshot")
                runCurrent()
                assertTrue(
                    fixture.room.successor.repository.canvasState.value.document.elements.none {
                        it.id == "too-early" || (it.content as? CanvasContent.Note)?.text == "Must wait for the snapshot"
                    },
                )
                fixture.room.network.packetDelivery = null
                fixture.room.network.send(fixture.room.member.endpoint, fixture.room.successor.endpoint, CanvasSnapshotRequest(nextId))
                fixture.room.settle()
                assertTrue(fixture.room.member.repository.canvasState.value.ready)
                assertTrue(fixture.member.uiState.value.workspace.canEdit)
                assertTrue(fixture.member.uiState.value.canDraw)
            } finally {
                fixture.close()
            }
        }

    @Test
    fun `cancelling an offered transfer restores editing while a committing error remains frozen until retry`() =
        runTest {
            val fixture = HandoffViewModelRoom(this)
            try {
                fixture.open()
                fixture.handoff(fixture.host, CanvasHostHandoffUiEvent.Request(fixture.room.successor.id))
                runCurrent()
                val cancelled = assertNotNull(fixture.host.uiState.value.workspace.hostHandoff).state.proposalId
                fixture.handoff(fixture.host, CanvasHostHandoffUiEvent.Cancel(cancelled))
                runCurrent()
                assertFalse(fixture.host.uiState.value.workspace.inputPaused)
                assertTrue(fixture.host.uiState.value.workspace.canEdit)
                assertTrue(fixture.successor.uiState.value.workspace.canEdit)
                fixture.room.network.packetDelivery = { it.message !is HostHandoffPromoted }
                fixture.handoff(fixture.host, CanvasHostHandoffUiEvent.Request(fixture.room.successor.id))
                runCurrent()
                val committed = assertNotNull(fixture.successor.uiState.value.workspace.hostHandoff).state.proposalId
                fixture.handoff(fixture.successor, CanvasHostHandoffUiEvent.Accept(committed))
                advanceTimeBy(11_000)
                runCurrent()
                val state = assertNotNull(fixture.host.uiState.value.workspace.hostHandoff).state
                assertEquals(NearbyHostHandoffStage.COMMITTING, state.stage)
                assertTrue(fixture.host.uiState.value.workspace.inputPaused)
                assertFalse(fixture.host.uiState.value.workspace.canEdit)
                assertTrue(
                    fixture.host.uiState.value.nearby
                        ?.error
                        .orEmpty()
                        .contains("committed"),
                )
                fixture.handoff(fixture.host, CanvasHostHandoffUiEvent.Cancel(committed))
                runCurrent()
                assertTrue(fixture.host.uiState.value.workspace.inputPaused)
                fixture.room.network.packetDelivery = null
                fixture.handoff(fixture.host, CanvasHostHandoffUiEvent.Commit(committed))
                fixture.room.settle()
                assertEquals(HuddleStage.NEARBY, fixture.host.uiState.value.stage)
                assertTrue(fixture.member.uiState.value.workspace.canEdit)
            } finally {
                fixture.close()
            }
        }
}
