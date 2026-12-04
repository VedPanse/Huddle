package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Replay short bursts independently of receipt time, so a blocked sender cannot slow the simulated pen. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyHandwritingReplayTest {
    @Test
    fun `one minute of handwriting converges through the host on a serial three-device link`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, nativeBytesPerSecond = 10_000, nativeFrameOverheadMillis = 250)
            try {
                room.open()
                val writer = room.guests.first()
                val observers = listOf(room.host, room.guests.last())
                val document = writer.repository.canvasState.value.document
                val started = mutableMapOf<String, Long>()
                val expected = mutableMapOf<String, CanvasContent>()
                val firstSeen = observers.associateWith { mutableMapOf<String, Long>() }
                val previews = observers.associateWith { mutableSetOf<String>() }
                val committedAt = mutableMapOf<GroupNearbyFixture.Node, Long>()
                val strokes = 36
                for (node in observers) {
                    backgroundScope.launch {
                        node.repository.canvasState.collect { canvas ->
                            previews.getValue(node).addAll(canvas.previews.map { it.id })
                            for (element in canvas.previews + canvas.document.elements) {
                                val down = started[element.id] ?: continue
                                firstSeen.getValue(node).putIfAbsent(element.id, testScheduler.currentTime - down)
                            }
                            if (canvas.document.elements.size == strokes) {
                                committedAt.putIfAbsent(node, testScheduler.currentTime)
                            }
                        }
                    }
                }
                val finalLift = replayHandwriting(writer, document, started, expected, strokes)
                // Measure when each observer converges, independently of the drain deadline.
                repeat(240) { if (committedAt.size < observers.size) room.settle(1_000) }
                observers.forEach { peer ->
                    assertEquals(
                        expected,
                        peer.repository.canvasState.value.document.elements
                            .associate { it.id to it.content },
                        peer.endpoint,
                    )
                    val sorted = firstSeen.getValue(peer).values.sorted()
                    assertEquals(strokes, sorted.size)
                    val firstMarkP95 = sorted[(strokes * 95 + 99) / 100 - 1]
                    assertEquals(strokes, previews.getValue(peer).size, "Short strokes must appear before canonical catch-up")
                    assertTrue(firstMarkP95 <= 4_000, "Preview starvation on ${peer.endpoint}: ${firstMarkP95}ms")
                    println(
                        "handwriting_replay peer=${peer.endpoint} first_visible_p95_ms=$firstMarkP95 " +
                            "previewed=${previews.getValue(peer).size}/$strokes convergence_ms=${committedAt.getValue(peer) - finalLift}",
                    )
                }
                assertTrue(room.nodes.all { it.repository.canvasState.value.ready })
            } finally {
                room.close()
            }
        }

    private suspend fun TestScope.replayHandwriting(
        writer: GroupNearbyFixture.Node,
        document: CanvasDocument,
        started: MutableMap<String, Long>,
        expected: MutableMap<String, CanvasContent>,
        strokes: Int,
    ): Long {
        val start = testScheduler.currentTime
        var finalLift = start
        repeat(strokes) { index ->
            val down = start + index / 3 * 5_000L + index % 3 * 550L
            delay((down - testScheduler.currentTime).coerceAtLeast(0))
            val count = listOf(1, 64, 107)[index % 3]
            val points =
                List(count) {
                    CanvasPoint(it / count.toDouble(), (sin(it * 0.133 + index) + 1) / 2)
                }
            val ink = CanvasContent.Ink(points, 0xFFA6EFC2, 3.0)
            val stroke = CanvasElement("sample-$index", writer.id, CanvasBounds(index * 8.0, 0.0, 42.0, 50.0), ink)
            started[stroke.id] = testScheduler.currentTime
            expected[stroke.id] = ink

            fun emission(
                sequence: Long,
                phase: CanvasInkPhase,
                element: CanvasElement? = null,
            ) = CanvasInkEmission(document.id, document.generation, stroke.id, index + 1L, sequence, phase, element)
            launch {
                writer.repository
                    .previewCanvas(
                        emission(1, CanvasInkPhase.UPDATE, stroke.copy(content = ink.copy(points = points.take(1)))),
                    ).getOrThrow()
            }
            delay(200)
            launch { writer.repository.previewCanvas(emission(2, CanvasInkPhase.UPDATE, stroke)).getOrThrow() }
            delay(50)
            finalLift = testScheduler.currentTime
            launch {
                writer.repository.previewCanvas(emission(3, CanvasInkPhase.FINISHED)).getOrThrow()
                writer.repository.submitCanvas(CanvasCommand.Add(stroke)).getOrThrow()
            }
        }
        return finalLift
    }
}
