package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.data.source.nearby.RecoveryAccepted
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyHandwritingContinuityTest {
    @Test
    fun `both observers recover exact host curves before their votes reach the host`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val held = mutableListOf<GroupNearbyFixture.Packet>()
                room.network.packetDelivery = { packet ->
                    if (packet.message is RecoveryAccepted) {
                        held += packet
                        false
                    } else {
                        true
                    }
                }
                val curve = stroke(room.host.id, 'S', 0)
                room.host.repository
                    .submitCanvas(CanvasCommand.Add(curve))
                    .getOrThrow()
                room.settle(1_000)
                assertTrue(held.isNotEmpty())
                for (guest in room.guests) {
                    val state = guest.repository.canvasState.value
                    assertTrue(state.document.elements.isEmpty())
                    assertEquals(curve.content, state.previews.single().content)
                }
                room.network.packetDelivery = null
                held.forEach { room.network.send(it.from, it.to, it.message) }
                room.settle()
                for (guest in room.guests) {
                    val state = guest.repository.canvasState.value
                    assertEquals(
                        curve.content,
                        state.document.elements
                            .single()
                            .content,
                    )
                    assertTrue(state.previews.isEmpty())
                }
            } finally {
                room.close()
            }
        }

    @Test
    fun `pen-up shape stays visible in the host and observer editors before the full Add reaches the host`() =
        runTest { checkDelayedHandwriting() }

    @Test
    fun `a multi-frame Pencil stroke stays visible while its full geometry is in flight on a serial link`() =
        runTest { checkSlowStrokeFrames() }

    @Test
    fun `a word remains visible to both observers while confirmation stalls past pen-up expiry`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val writer = room.guests.first()
                val observers = listOf(room.host, room.guests.last())
                val document = writer.repository.canvasState.value.document
                val strokes = "Nascar".mapIndexed { index, letter -> stroke(writer.id, letter, index) }
                val ids = strokes.map { it.id }
                val histories = observers.associateWith { VisibilityHistory() }
                for ((peer, history) in histories) {
                    backgroundScope.launch {
                        peer.repository.canvasState.collect { history.observe(it, testScheduler.currentTime) }
                    }
                }

                // Leave N canonical. Delay just the votes for the rest of the word. Other traffic still flows.
                writer.draw(document, strokes.first(), 1)
                room.settle(300)
                for (peer in observers) {
                    val canonical = peer.repository.canvasState.value.document.elements
                    assertEquals(listOf(ids.first()), canonical.map { it.id }, peer.endpoint)
                }
                val votes = mutableSetOf<GroupNearbyFixture.Packet>()
                room.network.packetDelivery = { packet ->
                    if (packet.to == room.host.endpoint && packet.message is RecoveryAccepted) {
                        votes += packet
                        false
                    } else {
                        true
                    }
                }
                for (index in 1..strokes.lastIndex) {
                    writer.draw(document, strokes[index], index + 1L)
                    room.settle(250)
                }
                assertTrue(votes.isNotEmpty(), "Expected a pending vote for the second stroke")
                histories.forEach { (peer, history) ->
                    assertEquals(ids.toSet(), history.seen, "Every letter should already have appeared on ${peer.endpoint}")
                }

                room.settle(6_000)
                observers.forEach { peer ->
                    val canonical = peer.repository.canvasState.value.document.elements
                    assertEquals(listOf(ids.first()), canonical.map { it.id }, peer.endpoint)
                }
                room.network.packetDelivery = null
                votes.forEach { room.network.send(it.from, it.to, it.message) }
                room.settle(1_000)

                assertConfirmedWord(histories, ids, strokes)
            } finally {
                room.close()
            }
        }

    private suspend fun GroupNearbyFixture.Node.draw(
        document: CanvasDocument,
        stroke: CanvasElement,
        ordinal: Long,
    ) {
        val full = stroke.content as CanvasContent.Ink
        val sample = stroke.copy(content = full.copy(points = listOf(full.points.first(), full.points.last())))
        val update =
            CanvasInkEmission(
                document.id,
                document.generation,
                stroke.id,
                ordinal,
                1,
                CanvasInkPhase.UPDATE,
                sample,
            )
        repository.previewCanvas(update).getOrThrow()
        repository.previewCanvas(update.copy(sequence = 2, phase = CanvasInkPhase.FINISHED, element = null)).getOrThrow()
        repository.submitCanvas(CanvasCommand.Add(stroke)).getOrThrow()
    }

    private fun stroke(
        author: String,
        letter: Char,
        index: Int,
    ): CanvasElement {
        val points = List(25) { sample -> CanvasPoint(sample / 24.0, ((sample + index) % 7) / 6.0) }
        val ink = CanvasContent.Ink(points, 0xFFA6EFC2, 3.0)
        return CanvasElement("letter-$index-$letter", author, CanvasBounds(index * 20.0, 0.0, 20.0, 40.0), ink)
    }

    private class VisibilityHistory {
        val seen = mutableSetOf<String>()
        val firstLoss = mutableMapOf<String, Long>()

        fun observe(
            state: CanvasLiveState,
            now: Long,
        ) {
            val visible = (state.document.elements + state.previews).mapTo(mutableSetOf()) { it.id }
            (seen - visible).forEach { id -> firstLoss.putIfAbsent(id, now) }
            seen += visible
        }
    }

    private fun assertConfirmedWord(
        histories: Map<GroupNearbyFixture.Node, VisibilityHistory>,
        ids: List<String>,
        strokes: List<CanvasElement>,
    ) {
        for ((peer, history) in histories) {
            val final = peer.repository.canvasState.value
            assertEquals(ids, final.document.elements.map { it.id }, "Stroke order on ${peer.endpoint}")
            val geometry = final.document.elements.map { it.content }
            assertEquals(strokes.map { it.content }, geometry, "Full geometry on ${peer.endpoint}")
            assertTrue(final.previews.isEmpty(), "All handoffs should retire on ${peer.endpoint}")
            assertTrue(
                history.firstLoss.isEmpty(),
                "Ink disappeared before confirmation on ${peer.endpoint}: ${history.firstLoss}",
            )
        }
    }
}
