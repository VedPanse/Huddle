package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffCommit
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffFinalReady
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffSeal
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HuddleSealedHandoffTest {
    @Test
    fun `a native accepted checkpoint is sealed even when the recipient is viewing a private draft`() =
        runTest {
            val fixture = SealedHandoffRuntimeRoom(this)
            try {
                fixture.open()
                val native = fixture.room.successor.repository.canvasState.value.document
                val runtime = fixture.successor.runtime
                runtime.newPrivate()
                runtime.onUiEvent(CanvasWorkspaceUiEvent.Add(CanvasAddKind.NOTE))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.EditorTextChanged("Private work remains separate"))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.SaveEditor)
                runCurrent()
                val privateId = runtime.uiState.value.document.id
                assertNotEquals(native.id, privateId)
                runtime.handoffCheckpoint.flush(native.id).getOrThrow()
                val archive =
                    assertNotNull(
                        fixture.successor.storage
                            .get(native.id)
                            .getOrThrow(),
                    )
                val draft =
                    assertNotNull(
                        fixture.successor.storage
                            .get(privateId)
                            .getOrThrow(),
                    )
                assertEquals(native, CanvasDocumentCodec.decode(archive.documentJson))
                assertEquals(CanvasSavedWorkKind.HUDDLE, archive.kind)
                assertEquals(CanvasSavedWorkKind.DRAFT, draft.kind)
                assertEquals(privateId, runtime.uiState.value.document.id)
            } finally {
                fixture.close()
            }
        }

    @Test
    fun `a sealed archive storage failure blocks the recipient FinalReady and the source Commit until safe retry`() =
        runTest {
            for (failSource in listOf(false, true)) {
                val fixture = SealedHandoffRuntimeRoom(this)
                try {
                    fixture.open()
                    fixture.host.actions.handle(CanvasHostHandoffUiEvent.Request(fixture.room.successor.id))
                    runCurrent()
                    val proposal = assertNotNull(fixture.room.successor.repository.peopleState.value.hostHandoff).proposalId
                    val failing = if (failSource) fixture.host else fixture.successor
                    fixture.room.network.packetDelivery = { packet ->
                        if (packet.message is HostHandoffSeal) failing.dao.failWrites = true
                        true
                    }
                    fixture.successor.actions.handle(CanvasHostHandoffUiEvent.Accept(proposal))
                    fixture.room.settle()
                    assertTrue(failing.errors.any { it.message == "Storage is unavailable." })
                    assertTrue(
                        fixture.room.network.packets
                            .none { it.message is HostHandoffCommit },
                    )
                    if (!failSource) {
                        assertTrue(
                            fixture.room.network.packets.none {
                                it.from == fixture.room.successor.endpoint && it.message is HostHandoffFinalReady
                            },
                        )
                    }
                    assertTrue(fixture.room.host.repository.state.value.isHost)
                    assertEquals(RoomConnectionStatus.CONNECTED, fixture.room.successor.repository.state.value.status)
                    failing.dao.failWrites = false
                    fixture.room.network.packetDelivery = null
                    fixture.host.actions.handle(CanvasHostHandoffUiEvent.Cancel(proposal))
                    runCurrent()
                    fixture.host.actions.handle(CanvasHostHandoffUiEvent.Request(fixture.room.successor.id))
                    runCurrent()
                    val retry = assertNotNull(fixture.room.successor.repository.peopleState.value.hostHandoff).proposalId
                    fixture.successor.actions.handle(CanvasHostHandoffUiEvent.Accept(retry))
                    fixture.room.settle()
                    assertTrue(fixture.room.successor.repository.state.value.isHost)
                    assertEquals(RoomConnectionStatus.IDLE, fixture.room.host.repository.state.value.status)
                } finally {
                    fixture.close()
                }
            }
        }
}
