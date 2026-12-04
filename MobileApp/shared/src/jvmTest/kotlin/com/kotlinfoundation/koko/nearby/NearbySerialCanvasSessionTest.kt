package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A serial byte budget exercises the complete admitted/persisted path; it is not a radio benchmark. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbySerialCanvasSessionTest {
    @Test
    fun `dense completed Pencil strokes converge while live ink and quorum heartbeats share a serial byte budget`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2, nativeBytesPerSecond = 10_000)
            try {
                room.open()
                val guest = room.guests.single()
                val source = guest.repository.canvasState.value.document
                val strokes = List(3) { stroke(it, guest.id) }
                val stages = mutableListOf<NearbyCrashRecoveryStage>()
                val observer =
                    backgroundScope.launch {
                        guest.repository.recoveryState.collect { stages += it.stage }
                    }
                val live =
                    backgroundScope.launch {
                        repeat(40) { index ->
                            guest.repository
                                .previewCanvas(
                                    CanvasInkEmission(
                                        source.id,
                                        source.generation,
                                        "live-gesture",
                                        1,
                                        index.toLong(),
                                        CanvasInkPhase.UPDATE,
                                        strokes.first().copy(id = "live-gesture"),
                                    ),
                                ).getOrThrow()
                            delay(200)
                        }
                    }
                val accepted = strokes.map { element -> async { guest.repository.submitCanvasConfirmed(CanvasCommand.Add(element)) } }
                accepted.forEach { it.await().getOrThrow() }
                live.cancelAndJoin()
                observer.cancelAndJoin()
                room.settle()
                assertTrue(stages.isNotEmpty())
                assertTrue(stages.all { it == NearbyCrashRecoveryStage.ACTIVE }, room.errors())
                assertTrue(room.nodes.all { it.repository.canvasState.value.ready }, room.errors())
                val document = room.host.repository.canvasState.value.document
                assertEquals(document, guest.repository.canvasState.value.document)
                strokes.forEach { expected ->
                    assertEquals(expected.content, document.elements.single { it.id == expected.id }.content)
                }
            } finally {
                room.close()
            }
        }

    private fun stroke(
        index: Int,
        actor: String,
    ): CanvasElement =
        CanvasElement(
            "pencil-$index",
            actor,
            CanvasBounds(index * 12.0, index * 20.0, 500.0, 400.0),
            CanvasContent.Ink(List(512) { point -> CanvasPoint(point / 511.0, (sin(point * 0.037 + index) + 1) / 2) }, 0xFFA6EFC2, 3.0),
        )
}
