package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasInkEnvelope
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkPreviewCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkScope
import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.data.source.nearby.CanvasPresenceRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomContext
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomTransients
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CanvasScopedInkTest {
    @Test
    fun `a finished preview has one geometry and expires exactly at its original five second deadline`() {
        val fixture = Fixture()
        assertTrue(fixture.accept(fixture.packet(1), fixture.encoded))
        assertTrue(fixture.accept(fixture.packet(5, "finished"), null))
        fixture.now = 4_999
        assertTrue(fixture.accept(fixture.packet(5), fixture.encoded))
        fixture.transients.expire(fixture.now)
        assertEquals(1, fixture.state.value.previews.size)
        assertTrue(
            (
                fixture.state.value.previews
                    .single()
                    .content as CanvasContent.Ink
            ).points.size <= 16,
        )
        fixture.now = 5_000
        fixture.transients.expire(fixture.now)
        assertTrue(
            fixture.state.value.previews
                .isEmpty(),
        )
        assertFalse(fixture.accept(fixture.packet(5, "finished"), null))
    }

    @Test
    fun `canonical ink wins and a delayed update cannot resurrect it after undo`() {
        val fixture = Fixture()
        assertTrue(fixture.accept(fixture.packet(1), fixture.encoded))
        val accepted =
            fixture.state.value.previews
                .single()
        fixture.state.value =
            fixture.state.value.copy(
                document =
                    fixture.state.value.document
                        .copy(elements = listOf(accepted)),
            )
        fixture.transients.synchronizeCanonical()
        assertTrue(
            fixture.state.value.previews
                .isEmpty(),
        )
        fixture.state.value =
            fixture.state.value.copy(
                document =
                    fixture.state.value.document
                        .copy(elements = emptyList()),
            )
        assertFalse(fixture.accept(fixture.packet(2), fixture.encoded))
        assertTrue(
            fixture.state.value.previews
                .isEmpty(),
        )
    }

    @Test
    fun `a late finish for a committed stroke leaves the next gesture visible`() {
        val fixture = Fixture()
        fixture.state.value =
            fixture.state.value.copy(
                document =
                    fixture.state.value.document
                        .copy(elements = listOf(fixture.element)),
            )
        val next = fixture.element.copy(id = "next")
        val nextPacket = fixture.packet(1).copy(gestureId = next.id, gestureOrdinal = 2)
        assertTrue(fixture.accept(nextPacket, CanvasInkPreviewCodec.encode(next, "board")))
        assertFalse(fixture.accept(fixture.packet(3, "finished"), null))
        assertEquals(
            next.id,
            fixture.state.value.previews
                .single()
                .id,
        )
    }

    @Test
    fun `wrong document generation and game turn never enter transient state`() {
        val fixture = Fixture()
        assertFalse(fixture.accept(fixture.packet(1).let { it.copy(scope = it.scope.copy(documentId = "other")) }, fixture.encoded))
        assertFalse(fixture.accept(fixture.packet(1).let { it.copy(scope = it.scope.copy(generation = 1)) }, fixture.encoded))
        assertFalse(fixture.accept(fixture.packet(1).let { it.copy(scope = it.scope.copy(turnIndex = 1)) }, fixture.encoded))
        assertTrue(
            fixture.state.value.previews
                .isEmpty(),
        )
    }

    @Test
    fun `drawing suppresses cursor motion while publishing changed viewports and pen departure`() {
        val fixture = Fixture()
        val position = CanvasPresenceRequest("room", 1.0, 1.0, 0.0, 0.0, 320.0, 240.0)
        assertTrue(fixture.transients.presence.canSendPresence(position))
        fixture.now = 600
        fixture.transients.presence.noteLocalInk()
        assertFalse(fixture.transients.presence.canSendPresence(position.copy(x = 2.0)))
        assertTrue(fixture.transients.presence.canSendPresence(position.copy(viewX = 32.0)))
        fixture.now = 1100
        fixture.transients.presence.noteLocalInk()
        assertTrue(fixture.transients.presence.canSendPresence(position.copy(x = null, y = null, viewX = 32.0)))
        fixture.now = 1600
        assertTrue(fixture.transients.presence.canSendPresence(position.copy(x = 16.0, viewX = 32.0)))
    }

    private class Fixture {
        var now = 0L
        val state = MutableStateFlow(CanvasLiveState(document = CanvasDocument("board")))
        val transients =
            CanvasRoomTransients(
                state,
                { CanvasRoomContext("board", "host", Participant("host", "Host"), emptyMap(), null, true) },
                { now },
                { _, _, _ -> },
                {},
            )
        val element =
            CanvasElement(
                "ink",
                "forged-author",
                CanvasBounds(0.0, 0.0, 100.0, 100.0),
                CanvasContent.Ink(List(16) { CanvasPoint(it / 15.0, it / 15.0) }, 0xFFFFFFFF, 3.0),
            )
        val encoded = assertNotNull(CanvasInkPreviewCodec.encode(element, "board"))

        fun packet(
            sequence: Long,
            phase: String = "update",
        ) = CanvasInkEnvelope(CanvasInkScope("board", 0, "authority", "connection"), "ink", 1, sequence, phase)

        fun accept(
            packet: CanvasInkEnvelope,
            geometry: String?,
        ): Boolean = transients.previews.acceptScopedPreview("artist", geometry, null, packet)
    }
}
