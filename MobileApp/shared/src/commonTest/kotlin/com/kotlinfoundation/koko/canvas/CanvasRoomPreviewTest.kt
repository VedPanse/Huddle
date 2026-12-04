package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasAssetDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity
import com.kotlinfoundation.koko.data.source.nearby.CanvasAssetRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobAssembler
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkPreviewCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.presentation.canvas.CanvasInkEffects
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Shared preview cadence, terminal fences and full-precision commits across actual bridges. */
@OptIn(ExperimentalCoroutinesApi::class)
class CanvasRoomPreviewTest {
    @Test
    fun `explicit viewport extents survive relay while unadmitted edits fail and transient previews expire`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val viewport = CanvasBounds(-120.0, 40.0, 1234.0, 567.0)
            network.alice.presence(CanvasPoint(12.0, 13.0), viewport)
            network.preview("alice", ink("preview", "forged"))
            network.deliver()
            assertEquals(
                viewport,
                network.host.state.value.presence
                    .single()
                    .viewport,
            )
            assertEquals(
                viewport,
                network.bob.state.value.presence
                    .single()
                    .viewport,
            )
            assertEquals(
                "alice",
                network.bob.state.value.previews
                    .single()
                    .authorId,
            )
            assertTrue(
                network.bob.state.value.document.elements
                    .isEmpty(),
            )
            val unauthorized =
                CanvasOperationRequest(
                    "activity",
                    CanvasDocumentCodec.encodeOperation(CanvasOperation("bad", 0, CanvasCommand.Add(ink("bad", "intruder")))),
                )
            assertFailsWith<IllegalArgumentException> { network.host.receive("unadmitted", unauthorized) }
            assertTrue(
                network.host.state.value.document.elements
                    .isEmpty(),
            )
            advanceTimeBy(3100)
            runCurrent()
            assertTrue(
                network.host.state.value.previews
                    .isEmpty(),
            )
            assertTrue(
                network.bob.state.value.previews
                    .isEmpty(),
            )
            network.alice.disconnected("host")
            assertTrue(
                network.alice.state.value.leases
                    .isEmpty(),
            )
            assertTrue(
                network.alice.state.value.presence
                    .isEmpty(),
            )
            assertFalse(network.alice.state.value.ready)
        }

    @Test
    fun `three seconds of growing ink keep preview traffic bounded and canonical precision intact`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val fullGuestInk = detailedInk("guest-gesture", "forged-author")
            val fullHostInk = fullGuestInk.copy(id = "host-gesture")
            val fullPoints = (fullGuestInk.content as CanvasContent.Ink).points
            val encodedInk = CanvasDocumentCodec.encode(CanvasDocument("activity", elements = listOf(fullGuestInk))).encodeToByteArray()
            assertTrue(encodedInk.size > 80 * 1024)
            val before = network.sent.size
            val startedAt = testScheduler.currentTime
            for (elapsed in 0L..3_000L step 10) {
                advanceTimeBy((startedAt + elapsed - testScheduler.currentTime).coerceAtLeast(0))
                runCurrent()
                val count = ((elapsed + 10) * fullPoints.size / 3_010).toInt().coerceAtLeast(1)
                val prefix = fullGuestInk.content.copy(points = fullPoints.take(count))
                network.preview("alice", fullGuestInk.copy(content = prefix))
                network.preview("host", fullHostInk.copy(content = prefix))
                network.deliver()
            }

            assertPreviewBudget(network, before)
            assertEquals(
                setOf("alice", "host-person"),
                network.bob.state.value.previews
                    .map { it.authorId }
                    .toSet(),
            )
            assertTrue(
                network.bob.state.value.document.elements
                    .isEmpty(),
            )

            assertClearsAndNextGesture(network)
            network.preview("alice", null)
            network.alice.submit(CanvasCommand.Add(fullGuestInk))
            network.deliver()
            network.host.submit(CanvasCommand.Add(fullHostInk))
            network.deliver()

            assertCanonicalPrecision(network, fullPoints, fullGuestInk, fullHostInk)
        }

    @Test
    fun `a burst of short pen gestures reaches both receivers in pen-up order`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val expected = (1L..8L).toList()
            expected.forEach { ordinal ->
                val point = CanvasContent.Ink(listOf(CanvasPoint(0.0, 0.0)), 0xFFFFFFFF, 2.0)
                val stroke = CanvasElement("ink-$ordinal", "alice", CanvasBounds(0.0, 0.0, 40.0, 40.0), point)
                network.preview("alice", stroke)
                advanceTimeBy(35)
                network.preview("alice", stroke.copy(content = point.copy(points = point.points + CanvasPoint(1.0, 1.0))))
                network.preview("alice", null, finished = true)
                network.deliver()
                advanceTimeBy(35)
            }
            repeat(10) {
                network.advancePreviewSlot()
                network.deliver()
            }
            val direct = network.sent.mapNotNull { it.packet as? CanvasPreviewRequest }
            val relayed = network.sent.filter { it.to == "bob" }.mapNotNull { it.packet as? CanvasPreviewResponse }
            assertEquals(expected, direct.filter { it.element != null }.map { requireNotNull(it.ink).gestureOrdinal }.distinct())
            assertEquals(expected, relayed.filter { it.element != null }.map { requireNotNull(it.ink).gestureOrdinal }.distinct())
            for (stream in listOf(direct.mapNotNull { it.ink }, relayed.mapNotNull { it.ink })) {
                assertEquals(expected, stream.filter { it.phase == "finished" || it.finishSequence != null }.map { it.gestureOrdinal })
            }
        }

    @Test
    fun `a finished gesture keeps its last trailing preview until canonical geometry replaces it`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val full = detailedInk("finished-trailing", "forged")
            val ink = full.content as CanvasContent.Ink
            network.preview("alice", full.copy(content = ink.copy(points = ink.points.take(2))))
            network.deliver()
            advanceTimeBy(50)
            network.preview("alice", full)
            network.preview("alice", null, finished = true)
            network.deliver()
            assertEquals(
                full.id,
                network.bob.state.value.previews
                    .single()
                    .id,
            )
            network.advancePreviewSlot()
            network.deliver()
            val preview =
                network.bob.state.value.previews
                    .single()
            val tip = (preview.content as CanvasContent.Ink).points.last()
            assertEquals(ink.points.last().x, tip.x, 0.001)
            assertEquals(ink.points.last().y, tip.y, 0.001)
            network.alice.submit(CanvasCommand.Add(full))
            network.deliver()
            assertTrue(
                network.bob.state.value.previews
                    .none { it.id == full.id },
            )
            val canonical =
                network.bob.state.value.document.elements
                    .single { it.id == full.id }
            assertEquals(ink.points, (canonical.content as CanvasContent.Ink).points)
        }

    @Test
    fun `HDL7 rejects unscoped oversized ink and bounds scoped relay without delaying cancellation`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val legacyInk = detailedInk("legacy-preview", "forged-host-person")
            val legacy = CanvasDocumentCodec.encode(CanvasDocument("activity", elements = listOf(legacyInk)))
            assertTrue(legacy.encodeToByteArray().size in 80 * 1024..128 * 1024)
            network.host.receive("alice", CanvasPreviewRequest("activity", legacy))
            assertTrue(
                network.host.state.value.previews
                    .isEmpty(),
                "An unscoped HDL6 packet cannot enter an HDL7 canvas.",
            )
            network.preview("alice", legacyInk)
            network.deliver()
            val request = network.sent.last { it.from == "alice" && it.packet is CanvasPreviewRequest }.packet as CanvasPreviewRequest
            val envelope = assertNotNull(request.ink)
            network.host.receive("alice", request.copy(element = legacy, ink = envelope.copy(sequence = 2)))
            val before = network.sent.size
            repeat(50) { network.host.receive("alice", request.copy(ink = envelope.copy(sequence = it + 2L))) }
            advanceTimeBy(200)
            network.deliver()

            assertBoundedRelayBeforeCommit(network, legacyInk, before)

            network.host.receive("alice", request.copy(element = null, ink = envelope.copy(sequence = 51, phase = "cancelled")))
            network.deliver()
            assertTrue(
                network.host.state.value.previews
                    .isEmpty(),
            )
            assertTrue(
                network.bob.state.value.previews
                    .isEmpty(),
            )
            val next = legacyInk.copy(id = "next-scoped-gesture")
            network.host.receive(
                "alice",
                request.copy(
                    element = CanvasInkPreviewCodec.encode(next, "activity"),
                    ink = envelope.copy(gestureId = next.id, gestureOrdinal = 2, sequence = 1),
                ),
            )
            advanceTimeBy(200)
            network.deliver()
            assertEquals(
                next.id,
                network.bob.state.value.previews
                    .single()
                    .id,
                "A new gesture must relay after its bounded cadence slot.",
            )
            network.alice.submit(CanvasCommand.Add(legacyInk))
            network.deliver()
            val canonical =
                network.host.state.value.document.elements
                    .single { it.id == legacyInk.id }
            assertEquals((legacyInk.content as CanvasContent.Ink).points, (canonical.content as CanvasContent.Ink).points)
        }

    private fun assertBoundedRelayBeforeCommit(
        network: BridgeNetwork,
        legacyInk: CanvasElement,
        before: Int,
    ) {
        val relays = network.sent.drop(before).filter { it.to == "bob" && it.packet is CanvasPreviewResponse }
        assertEquals(1, relays.size, "A sender cannot bypass the host's transient traffic limit.")
        val relay = relays.single().packet as CanvasPreviewResponse
        assertEquals("alice", relay.personId)
        val encoded = assertNotNull(relay.element)
        assertTrue(encoded.encodeToByteArray().size <= 2_048)
        assertTrue(relays.single().wireBytes <= 2_048)
        val bounded = CanvasDocumentCodec.decode(encoded).elements.single()
        assertEquals("alice", bounded.authorId)
        assertTrue((bounded.content as CanvasContent.Ink).points.size <= 16)
        assertHostPreviewBudget(network, legacyInk, bounded)
        assertEquals(
            bounded,
            network.bob.state.value.previews
                .single(),
        )
        assertTrue(
            network.host.state.value.document.elements
                .isEmpty(),
        )
    }

    private fun assertHostPreviewBudget(
        network: BridgeNetwork,
        legacyInk: CanvasElement,
        bounded: CanvasElement,
    ) {
        val retained =
            network.host.state.value.previews
                .single()
        assertEquals("alice", retained.authorId)
        assertEquals(bounded, retained, "The host must retain the same bounded preview that it relays.")
        assertTrue((retained.content as CanvasContent.Ink).points.size <= 16)
        val retainedDocument = CanvasDocumentCodec.encode(CanvasDocument("activity", elements = listOf(retained)))
        assertTrue(retainedDocument.encodeToByteArray().size <= 2_048)
        assertEquals(legacyInk.copy(authorId = "alice"), retained.copy(content = legacyInk.content))
    }

    private fun assertPreviewBudget(
        network: BridgeNetwork,
        before: Int,
    ) {
        val previewPackets =
            network.sent
                .drop(
                    before,
                ).filter { it.packet is CanvasPreviewRequest || it.packet is CanvasPreviewResponse }
        val streams =
            previewPackets.groupBy { envelope ->
                Triple(envelope.from, envelope.to, (envelope.packet as? CanvasPreviewResponse)?.personId)
            }
        assertEquals(4, streams.size, "The guest-to-host stream and three recipient streams must all be measured.")
        streams.values.forEach { packets ->
            assertTrue(packets.size in 14..16, "A three-second gesture must not enqueue previews at pointer-event frequency.")
            assertTrue(
                packets.sumOf { it.wireBytes } <= 32 * 1024,
                "Each recipient's complete encoded preview traffic must stay bounded.",
            )
            packets.forEach { envelope ->
                val encoded =
                    when (val packet = envelope.packet) {
                        is CanvasPreviewRequest -> assertNotNull(packet.element)
                        is CanvasPreviewResponse -> assertNotNull(packet.element)
                        else -> error("Expected an ink preview")
                    }
                assertTrue(encoded.encodeToByteArray().size <= 2_048)
                val preview = CanvasDocumentCodec.decode(encoded).elements.single()
                assertTrue((preview.content as CanvasContent.Ink).points.size <= 16)
            }
        }
    }

    private suspend fun assertClearsAndNextGesture(network: BridgeNetwork) {
        val beforeClear = network.sent.size
        network.preview("alice", null)
        network.preview("host", null)
        network.deliver()
        assertTrue(
            network.host.state.value.previews
                .isEmpty(),
        )
        assertTrue(
            network.bob.state.value.previews
                .isEmpty(),
        )
        assertEquals(
            4,
            network.sent.drop(beforeClear).count { envelope ->
                when (val packet = envelope.packet) {
                    is CanvasPreviewRequest -> packet.element == null
                    is CanvasPreviewResponse -> packet.element == null
                    else -> false
                }
            },
            "Clears must pass immediately even inside the preview rate limit.",
        )
        network.preview("alice", ink("next-gesture", "forged-author"))
        network.advancePreviewSlot()
        network.deliver()
        assertEquals(
            "next-gesture",
            network.bob.state.value.previews
                .single()
                .id,
            "The newest gesture must follow its cancellation fence within one cadence slot.",
        )
    }

    private fun assertCanonicalPrecision(
        network: BridgeNetwork,
        fullPoints: List<CanvasPoint>,
        fullGuestInk: CanvasElement,
        fullHostInk: CanvasElement,
    ) {
        assertEquals(network.host.state.value.document, network.alice.state.value.document)
        assertEquals(network.host.state.value.document, network.bob.state.value.document)
        network.host.state.value.document.elements.forEach { element ->
            assertEquals(
                fullPoints,
                (element.content as CanvasContent.Ink).points,
                "Transient simplification must never alter accepted point count or floating-point precision.",
            )
        }
        assertEquals(
            "alice",
            network.host.state.value.document.elements
                .single { it.id == fullGuestInk.id }
                .authorId,
        )
        assertEquals(
            "host-person",
            network.host.state.value.document.elements
                .single { it.id == fullHostInk.id }
                .authorId,
        )
    }

    private fun ink(
        id: String,
        author: String,
    ) = CanvasElement(
        id,
        author,
        CanvasBounds(0.0, 0.0, 100.0, 100.0),
        CanvasContent.Ink(listOf(CanvasPoint(.1, .2), CanvasPoint(.7, .8)), 0xffa9f4c5, 4.0),
    )

    private fun detailedInk(
        id: String,
        author: String,
    ) = ink(id, author).copy(
        content =
            CanvasContent.Ink(
                List(2_048) { index -> CanvasPoint((index + 0.123456789) / 2_049, ((index * 37 % 2_048) + 0.987654321) / 2_049) },
                0xffa9f4c5,
                4.0,
            ),
    )
}
