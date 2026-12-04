package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Models the measured payload overhead as well as byte cost; simulated timing is not radio acceptance. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbySlowFrameCanvasSessionTest {
    @Test
    fun `healthy three voter connections do not campaign or disconnect while a Pencil stroke transfers slowly`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 3, nativeBytesPerSecond = 10_000, nativeFrameOverheadMillis = 600)
            try {
                room.open()
                val timeline = mutableListOf<String>()
                room.network.afterDelivery = { packet ->
                    timeline += "${testScheduler.currentTime} ${packet.from}->${packet.to} ${packet.message::class.simpleName}"
                }
                val guest = room.guests.first()
                val stages = mutableListOf<NearbyCrashRecoveryStage>()
                backgroundScope.launch { guest.repository.recoveryState.collect { stages += it.stage } }
                val stroke =
                    CanvasElement(
                        "slow-pencil",
                        guest.id,
                        CanvasBounds(0.0, 0.0, 500.0, 400.0),
                        CanvasContent.Ink(List(512) { CanvasPoint(it / 511.0, (sin(it * 0.037) + 1) / 2) }, 0xFFA6EFC2, 3.0),
                    )
                val result = guest.repository.submitCanvasConfirmed(CanvasCommand.Add(stroke))
                room.settle(30_000)
                assertTrue(result.isSuccess, "${result.exceptionOrNull()} / ${room.errors()} / ${timeline.joinToString("\n")}")
                assertTrue(stages.all { it == NearbyCrashRecoveryStage.ACTIVE }, "stages=$stages / ${room.errors()}")
                assertTrue(room.nodes.all { it.repository.canvasState.value.ready }, room.errors())
                val canonical = room.host.repository.canvasState.value.document
                assertEquals(stroke.content, canonical.elements.single { it.id == stroke.id }.content)
                room.guests.forEach { assertEquals(canonical, it.repository.canvasState.value.document) }
                assertTrue(room.nodes.all { it.repository.peopleState.value.people.size == 2 }, room.errors())
            } finally {
                room.close()
            }
        }
}
