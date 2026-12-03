package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasErrorResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationFeedback
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasIntentFeedbackTest {
    @Test
    fun `actual host validation rejection carries only the originating guest intent through native wire roundtrip`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val note = feedbackNote()
            network.host.submit(CanvasCommand.Add(note))
            network.deliver()
            network.alice.submit(CanvasCommand.Update(note.id, 0, note.copy(content = CanvasContent.Note("Stale"))), "local-intent")
            network.deliver()
            val rejected =
                network.alice.state.value.rejectedIntents
                    .single()
            assertEquals("local-intent", rejected.intentId)
            assertEquals("activity", rejected.documentId)
            assertEquals(0L, rejected.generation)
            assertEquals(network.host.state.value.document, network.alice.state.value.document)
            val packet =
                network.sent
                    .map { it.packet }
                    .filterIsInstance<CanvasErrorResponse>()
                    .single { it.definitive }
            network.alice.receive("host", packet)
            assertEquals(listOf(rejected), network.alice.state.value.rejectedIntents)
        }

    @Test
    fun `a storage or quorum failure stays uncertain even when the failure is an argument exception`() =
        runTest {
            val bridge = CanvasRoomBridge(backgroundScope, { _, _ -> }) { 1_000 }
            bridge.configureCommitReplication { throw IllegalArgumentException("The vote may already be durable") }
            bridge.configureHost("activity", Participant("host", "Host"), emptyMap(), CanvasDocument("activity"))
            bridge.setRecoveryReady(true)
            bridge.submit(CanvasCommand.Add(feedbackNote()), "local-intent")
            runCurrent()
            assertNotNull(bridge.state.value.error)
            assertTrue(
                bridge.state.value.rejectedIntents
                    .isEmpty(),
            )
            assertTrue(
                bridge.state.value.document.elements
                    .isEmpty(),
            )
            bridge.end()
        }

    @Test
    fun `correlation is bounded single-use and cleared on both generation and session changes`() {
        val state = MutableStateFlow(CanvasLiveState(CanvasDocument("activity")))
        val feedback = CanvasOperationFeedback(state)
        repeat(200) { index -> feedback.remember(CanvasOperation("op-$index", 0, CanvasCommand.Clear), "intent-$index") }
        feedback.reject("op-0", "Evicted outcome stays uncertain")
        assertTrue(state.value.rejectedIntents.isEmpty())
        repeat(200) { index -> feedback.reject("op-$index", "Rejected") }
        assertEquals(128, state.value.rejectedIntents.size)
        feedback.reject("op-199", "Duplicate")
        assertEquals(128, state.value.rejectedIntents.size)
        state.value = state.value.copy(document = CanvasDocument("activity", generation = 1, revision = 1))
        feedback.synchronize()
        assertTrue(state.value.rejectedIntents.isEmpty())
        feedback.remember(CanvasOperation("later", 1, CanvasCommand.Clear), "later-intent")
        feedback.clear()
        feedback.reject("later", "Old admission")
        assertTrue(state.value.rejectedIntents.isEmpty())
    }
}

private fun feedbackNote(): CanvasElement =
    CanvasElement("note", "host-person", CanvasBounds(0.0, 0.0, 100.0, 100.0), CanvasContent.Note("Accepted"))
