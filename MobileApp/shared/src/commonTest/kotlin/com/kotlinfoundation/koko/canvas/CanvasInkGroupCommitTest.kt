package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasReplicatedCommits
import com.kotlinfoundation.koko.data.source.nearby.CanvasReplicationContext
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomContext
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplicatedEdit
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasInkGroupCommitTest {
    @Test
    fun adjacentInkWaitsForOneDurableDecisionAndKeepsSeparateReceiptsAndUndo() =
        runTest {
            val f = Fixture(backgroundScope)
            val receipts = (1..10).map { f.add("stroke-$it").receipt }
            runCurrent()
            assertEquals(listOf(8), f.rounds.map { it.operationCount })
            assertTrue(
                f.host.document.elements
                    .isEmpty(),
            )
            assertTrue(receipts.none { it.isCompleted })
            f.proceed.complete(Unit)
            assertEquals((1L..10L).toList(), receipts.map { it.await().revision })
            assertEquals(listOf(8, 2), f.rounds.map { it.operationCount })
            assertEquals((1L..10L).toList(), f.relayedRevisions)
            f.commits
                .enqueue(CanvasOperation("undo", 0, CanvasCommand.Undo), "writer", "device")
                .receipt
                .await()
            assertEquals(
                (1..9).map { "stroke-$it" },
                f.host.document.elements
                    .map { it.id },
            )
        }

    @Test
    fun invalidDuplicateDoesNotDiscardNeighborsAndUndoSeparatesBatches() =
        runTest {
            val f = Fixture(backgroundScope)
            f.proceed.complete(Unit)
            val a = f.add("a")
            val duplicate = f.add("a", "bad")
            val b = f.add("b")
            val undo = f.commits.enqueue(CanvasOperation("undo", 0, CanvasCommand.Undo), "writer", "device")
            val c = f.add("c")
            val d = f.add("d")
            assertTrue(a.receipt.await().accepted)
            assertTrue(duplicate.receipt.await().definitiveRejection)
            listOf(b, undo, c, d).forEach { assertTrue(it.receipt.await().accepted) }
            assertEquals(
                listOf("a", "c", "d"),
                f.host.document.elements
                    .map { it.id },
            )
            assertEquals(listOf(1, 1, 1, 2), f.rounds.map { it.operationCount })
        }

    @Test
    fun failedOrAmbiguousDurabilityDoesNotPublishOrRetryAnInkBatch() =
        runTest {
            val f = Fixture(backgroundScope, fail = true)
            val receipts = (1..3).map { f.add("stroke-$it").receipt }
            f.proceed.complete(Unit)
            receipts.forEach {
                assertFalse(it.await().accepted)
                assertFalse(it.await().definitiveRejection)
            }
            assertTrue(
                f.host.document.elements
                    .isEmpty(),
            )
            assertTrue(f.relayedRevisions.isEmpty())
            assertEquals(1, f.rounds.size)
        }

    @Test
    fun largeCombinedDeltaFallsBackBeforeAnyVoteAndPreservesBothLargeStrokes() =
        runTest {
            val f = Fixture(backgroundScope)
            f.proceed.complete(Unit)
            val points = List(2048) { i -> CanvasPoint(i / 2047.0, 1 - i / 2047.0) }
            val a = f.add("a", points = points)
            val b = f.add("b", points = points)
            assertTrue(a.receipt.await().accepted)
            assertTrue(b.receipt.await().accepted)
            assertEquals(listOf(1, 1), f.rounds.map { it.operationCount })
            assertEquals(
                points,
                (
                    f.host.document.elements
                        .last()
                        .content as CanvasContent.Ink
                ).points,
            )
        }

    @Test
    fun revokedEndpointCannotSubmitQueuedInkGroup() =
        runTest {
            val f = Fixture(backgroundScope)
            val receipts = (1..2).map { f.add("stroke-$it").receipt }
            f.members = emptyMap()
            f.proceed.complete(Unit)
            receipts.forEach { assertFalse(it.await().accepted) }
            assertTrue(f.rounds.isEmpty())
            assertTrue(
                f.host.document.elements
                    .isEmpty(),
            )
        }

    private class Fixture(
        scope: CoroutineScope,
        fail: Boolean = false,
    ) {
        val proceed = CompletableDeferred<Unit>()
        val rounds = mutableListOf<CanvasReplicatedEdit>()
        val relayedRevisions = mutableListOf<Long>()
        var members = mapOf("device" to Participant("writer", "Writer"))
        var host = CanvasHost("host", participants = setOf("host", "writer"))
        val commits =
            CanvasReplicatedCommits(
                scope = scope,
                mutex = Mutex(),
                read = {
                    val room = CanvasRoomContext("room", "host", Participant("host", "Host"), members, null, true)
                    CanvasReplicationContext(room, 1, host, host.document, emptyMap(), ready = true, frozen = false)
                },
                publishHost = { host = it },
                publishAccepted = { _, _, next, _ -> relayedRevisions += next.revision },
                send = { _, _ -> },
                cancelCreation = {},
                reportError = {},
                ensureTicker = {},
                nowMillis = { 0L },
            ).also { commits ->
                commits.configure { edit, publish ->
                    rounds += edit
                    proceed.await()
                    check(!fail) { "Simulated disconnect during vote." }
                    publish()
                }
            }

        fun add(
            id: String,
            operationId: String = "add-$id",
            points: List<CanvasPoint> = listOf(CanvasPoint(0.5, 0.5)),
        ) = commits.enqueue(
            CanvasOperation(
                operationId,
                0,
                CanvasCommand.Add(
                    CanvasElement(
                        id,
                        "writer",
                        CanvasBounds(0.0, 0.0, 100.0, 100.0),
                        CanvasContent.Ink(points, 0xFFFFFFFF, 3.0),
                    ),
                ),
            ),
            "writer",
            "device",
        )
    }
}
