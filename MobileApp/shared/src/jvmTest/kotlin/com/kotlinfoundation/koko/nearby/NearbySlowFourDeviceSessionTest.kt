package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.NearbyDiagnosticEvent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Four actual repositories share a slow-frame double; no native Android or Bluetooth behavior is claimed. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbySlowFourDeviceSessionTest {
    @Test
    fun `four voters discover every peer and retain shared drawing and later edits under slow frame delivery`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 4, nativeBytesPerSecond = 10_000, nativeFrameOverheadMillis = 600)
            try {
                room.open()
                room.nodes.forEach { observer ->
                    val expected =
                        room.nodes
                            .filterNot { it === observer }
                            .map { it.id }
                            .toSet()
                    assertEquals(
                        expected,
                        observer.repository.peopleState.value.people
                            .map { it.profile.id }
                            .toSet(),
                        room.errors(),
                    )
                }
                val stages = room.nodes.associateWith { mutableListOf<NearbyCrashRecoveryStage>() }
                room.nodes.forEach { node ->
                    backgroundScope.launch { node.repository.recoveryState.collect { stages.getValue(node) += it.stage } }
                }

                // The fourth logical peer represents the previously lagging participant, not an Android radio adapter.
                val sender = room.guests.last()
                val document = sender.repository.canvasState.value.document
                val points = List(256) { CanvasPoint(it / 255.0, (sin(it * 0.057) + 1) / 2) }
                val stroke =
                    CanvasElement(
                        "four-peer-pencil",
                        sender.id,
                        CanvasBounds(0.0, 0.0, 480.0, 320.0),
                        CanvasContent.Ink(points, 0xFFA6EFC2, 3.0),
                    )
                previewStroke(sender, document, stroke, points)
                sender.repository.submitCanvasConfirmed(CanvasCommand.Add(stroke)).getOrThrow()
                val other = room.guests.first()
                other.repository.submitCanvasConfirmed(note("four-peer-follow-up", other.id)).getOrThrow()
                room.settle(30_000)

                assertReplicatedStrokeAndFollowUp(room, stroke, other, stages)
            } finally {
                room.close()
            }
        }

    private suspend fun previewStroke(
        sender: GroupNearbyFixture.Node,
        document: CanvasDocument,
        stroke: CanvasElement,
        points: List<CanvasPoint>,
    ) {
        repeat(15) { update ->
            val last = ((update + 1) * points.lastIndex / 15).coerceAtLeast(15)
            val preview = stroke.copy(content = CanvasContent.Ink(List(16) { points[it * last / 15] }, 0xFFA6EFC2, 3.0))
            sender.repository
                .previewCanvas(
                    CanvasInkEmission(document.id, document.generation, stroke.id, 1, update.toLong(), CanvasInkPhase.UPDATE, preview),
                ).getOrThrow()
            delay(200)
        }
        sender.repository
            .previewCanvas(
                CanvasInkEmission(document.id, document.generation, stroke.id, 1, 15, CanvasInkPhase.FINISHED),
            ).getOrThrow()
    }

    private fun assertReplicatedStrokeAndFollowUp(
        room: CrashRecoveryTestRoom,
        stroke: CanvasElement,
        other: GroupNearbyFixture.Node,
        stages: Map<GroupNearbyFixture.Node, MutableList<NearbyCrashRecoveryStage>>,
    ) {
        val canonical = room.host.repository.canvasState.value.document
        assertEquals(stroke.content, canonical.elements.single { it.id == stroke.id }.content)
        assertEquals(other.id, canonical.elements.single { it.id == "four-peer-follow-up" }.authorId)
        val group = assertNotNull(room.host.repository.recoveryState.value.groupId)
        val latest =
            room.stores
                .getValue(room.host.id)
                .votes.rows.value
                .getValue(group)
        assertEquals(latest.acceptedSequence, latest.committedSequence)
        room.nodes.forEach { node ->
            assertEquals(canonical, node.repository.canvasState.value.document, room.errors())
            assertEquals(group, node.repository.recoveryState.value.groupId, room.errors())
            val checkpoint =
                room.stores
                    .getValue(node.id)
                    .votes.rows.value
                    .getValue(group)
            assertEquals(latest.acceptedSequence, checkpoint.acceptedSequence)
            assertEquals(latest.acceptedValueSha256, checkpoint.acceptedValueSha256)
            assertEquals(latest.acceptedValueJson, checkpoint.acceptedValueJson)
            assertEquals(latest.committedSequence, checkpoint.committedSequence)
            assertEquals(latest.committedValueSha256, checkpoint.committedValueSha256)
            assertEquals(latest.committedValueJson, checkpoint.committedValueJson)
            assertEquals(NearbyCrashRecoveryStage.ACTIVE, node.repository.recoveryState.value.stage, room.errors())
            assertTrue(node.repository.canvasState.value.ready, room.errors())
            assertEquals(3, node.repository.peopleState.value.people.size, room.errors())
            assertEquals(0L, node.repository.diagnosticState.value.counters[NearbyDiagnosticEvent.NATIVE_DISCONNECTED] ?: 0L)
            assertTrue(stages.getValue(node).isNotEmpty())
            assertTrue(stages.getValue(node).all { it == NearbyCrashRecoveryStage.ACTIVE }, room.errors())
        }
    }
}
