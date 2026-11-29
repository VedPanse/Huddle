package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasAssetDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity
import com.kotlinfoundation.koko.data.source.nearby.CanvasAssetRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobAssembler
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasGameDeltaResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasGameResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.CanvasSnapshotRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.drawing.Participant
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

/** Real bridge instances and encoded wire messages, with no native radio, permissions, or storage UI. */
@OptIn(ExperimentalCoroutinesApi::class)
class CanvasRoomBridgeTest {
    @Test
    fun `three admitted bridges converge in canonical order and snapshots restore recipient undo state`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            network.alice.submit(CanvasCommand.Add(ink("first", "forged")))
            network.deliver()
            network.host.submit(CanvasCommand.Add(ink("second", "host")))
            network.deliver()
            assertEquals(network.host.state.value.document, network.alice.state.value.document)
            assertEquals(network.host.state.value.document, network.bob.state.value.document)
            assertEquals(
                "alice",
                network.host.state.value.document.elements
                    .first()
                    .authorId,
            )
            val old =
                network.alice.state.value.document.elements
                    .first()
            network.alice.submit(CanvasCommand.Update(old.id, old.version, old.copy(bounds = old.bounds.copy(x = 20.0))))
            network.deliver()
            assertEquals(
                listOf("first", "second"),
                network.bob.state.value.document.elements
                    .map { it.id },
            )
            assertEquals(network.host.state.value.document, network.bob.state.value.document)
            assertTrue(network.alice.state.value.canUndo)
            network.replaceAlice()
            assertTrue(network.alice.state.value.canUndo, "A fresh client's snapshot must restore its host-authoritative undo state.")
            network.alice.submit(CanvasCommand.Undo)
            network.deliver()
            assertTrue(network.alice.state.value.canRedo)
            network.replaceAlice()
            assertTrue(network.alice.state.value.canRedo, "Snapshot metadata must preserve redo independently from undo.")
            val accepted = network.host.state.value.document
            network.host.end()
            assertEquals(accepted, network.host.state.value.document)
            assertFalse(network.host.state.value.ready)
            assertTrue(
                network.host.state.value.leases
                    .isEmpty(),
            )
        }

    @Test
    fun `explicit viewport extents survive relay while unadmitted edits fail and transient previews expire`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val viewport = CanvasBounds(-120.0, 40.0, 1234.0, 567.0)
            network.alice.presence(CanvasPoint(12.0, 13.0), viewport)
            network.alice.preview(ink("preview", "forged"))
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
                network.alice.preview(fullGuestInk.copy(content = prefix))
                network.host.preview(fullHostInk.copy(content = prefix))
                network.deliver()
            }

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

            val beforeClear = network.sent.size
            network.alice.preview(null)
            network.host.preview(null)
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
            network.alice.preview(ink("next-gesture", "forged-author"))
            network.deliver()
            assertEquals(
                "next-gesture",
                network.bob.state.value.previews
                    .single()
                    .id,
                "Clearing must reset the next gesture's preview budget.",
            )
            network.alice.preview(null)
            network.alice.submit(CanvasCommand.Add(fullGuestInk))
            network.deliver()
            network.host.submit(CanvasCommand.Add(fullHostInk))
            network.deliver()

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

    @Test
    fun `host bounds legacy preview relays and derives the actor without delaying clears`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val legacyInk = detailedInk("legacy-preview", "forged-host-person")
            val legacy = CanvasDocumentCodec.encode(CanvasDocument("activity", elements = listOf(legacyInk)))
            assertTrue(legacy.encodeToByteArray().size in 80 * 1024..128 * 1024)
            val request = CanvasPreviewRequest("activity", legacy)
            val before = network.sent.size
            repeat(50) { network.host.receive("alice", request) }
            network.deliver()

            val relays = network.sent.drop(before).filter { it.to == "bob" && it.packet is CanvasPreviewResponse }
            assertEquals(1, relays.size, "An older peer cannot bypass the host's transient traffic limit.")
            val relay = relays.single().packet as CanvasPreviewResponse
            assertEquals("alice", relay.personId)
            val encoded = assertNotNull(relay.element)
            assertTrue(encoded.encodeToByteArray().size <= 2_048)
            assertTrue(relays.single().wireBytes <= 3_072)
            val bounded = CanvasDocumentCodec.decode(encoded).elements.single()
            assertEquals("alice", bounded.authorId)
            assertTrue((bounded.content as CanvasContent.Ink).points.size <= 16)
            assertEquals(
                "alice",
                network.host.state.value.previews
                    .single()
                    .authorId,
            )
            assertEquals(
                bounded,
                network.bob.state.value.previews
                    .single(),
            )
            assertTrue(
                network.host.state.value.document.elements
                    .isEmpty(),
            )

            network.host.receive("alice", CanvasPreviewRequest("activity", null))
            network.deliver()
            assertTrue(
                network.host.state.value.previews
                    .isEmpty(),
            )
            assertTrue(
                network.bob.state.value.previews
                    .isEmpty(),
            )
            network.host.receive("alice", request)
            network.deliver()
            assertEquals(
                legacyInk.id,
                network.bob.state.value.previews
                    .single()
                    .id,
                "A new gesture must relay immediately after its predecessor clears.",
            )
        }

    @Test
    fun `game projections preserve private words current artist previews and completed round galleries`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            network.host.game("create", value = "512,384")
            network.deliver()
            val id =
                network.host.state.value.games.keys
                    .single()
            network.alice.game("join", id)
            network.bob.game("join", id)
            network.deliver()
            network.host.game("start", id)
            network.deliver()
            val word =
                assertNotNull(
                    network.host.state.value.games[id]
                        ?.secretWord,
                )
            assertNull(
                network.alice.state.value.games[id]
                    ?.secretWord,
            )
            assertNull(
                network.bob.state.value.games[id]
                    ?.secretWord,
            )
            val snapshotsBeforeError = network.sent.count { it.packet is CanvasSnapshotRequest }
            network.alice.game(
                "draw",
                id,
                CanvasDocumentCodec.encodeOperation(CanvasOperation("unauthorized", 0, CanvasCommand.Add(ink("bad-game-ink", "alice")))),
            )
            network.deliver()
            assertNotNull(network.alice.state.value.error)
            assertEquals(
                snapshotsBeforeError,
                network.sent.count {
                    it.packet is CanvasSnapshotRequest
                },
                "A semantic game rejection must not disconnect or trigger a canvas resync.",
            )
            assertTrue(network.alice.state.value.ready)
            network.host.preview(ink("live-game", "host"), id)
            network.deliver()
            val stalePreview = network.sent.last { it.to == "bob" && it.packet is CanvasPreviewResponse }.packet
            assertEquals(
                "host-person",
                network.bob.state.value.gamePreviews[id]
                    ?.single()
                    ?.authorId,
            )
            assertTrue(
                network.bob.state.value.previews
                    .isEmpty(),
            )
            assertFailsWith<IllegalArgumentException> { network.alice.preview(ink("wrong-preview", "alice"), id) }
            network.host.game(
                "draw",
                id,
                CanvasDocumentCodec.encodeOperation(CanvasOperation("draw-round", 0, CanvasCommand.Add(ink("round-ink", "host-person")))),
            )
            network.deliver()
            assertTrue(network.host.state.value.gameCanUndo[id] == true)
            assertFalse(network.alice.state.value.gameCanUndo[id] == true)
            val staleRoundPackets = network.sent.filter { it.to == "bob" && it.packet is CanvasGameDeltaResponse }.map { it.packet }
            assertTrue(staleRoundPackets.isNotEmpty(), "Small strokes must use semantic game deltas, not full drawing snapshots.")
            network.host.game("advance", id)
            network.deliver()
            val gallery =
                network.bob.state.value.games
                    .getValue(id)
                    .gallery
                    .single()
            assertEquals(0, gallery.roundIndex)
            assertEquals("host-person", gallery.artistId)
            assertEquals(word, gallery.word)
            assertEquals(
                "round-ink",
                gallery.document.elements
                    .single()
                    .id,
            )
            assertNotNull(
                network.alice.state.value.games[id]
                    ?.secretWord,
            )
            assertNull(
                network.host.state.value.games[id]
                    ?.secretWord,
            )
            assertNull(
                network.bob.state.value.games[id]
                    ?.secretWord,
            )
            assertTrue(
                network.bob.state.value.gamePreviews[id]
                    .orEmpty()
                    .isEmpty(),
            )
            network.bob.receive("host", stalePreview)
            assertTrue(network.bob.state.value.ready, "An old artist's delayed transient preview must not reject the admitted host.")
            assertTrue(
                network.bob.state.value.gamePreviews[id]
                    .orEmpty()
                    .isEmpty(),
            )
            staleRoundPackets.forEach { network.bob.receive("host", it) }
            assertTrue(
                network.bob.state.value.gameDocuments
                    .getValue(id)
                    .elements
                    .isEmpty(),
                "Late prior-round chunks must not restore its drawing after a turn change.",
            )
            network.alice.preview(ink("next-live", "alice"), id)
            network.deliver()
            assertEquals(
                "alice",
                network.bob.state.value.gamePreviews[id]
                    ?.single()
                    ?.authorId,
            )
            network.alice.game(
                "draw",
                id,
                CanvasDocumentCodec.encodeOperation(CanvasOperation("alice-draw", 0, CanvasCommand.Add(ink("alice-round", "alice")))),
            )
            network.deliver()
            assertTrue(network.alice.state.value.gameCanUndo[id] == true)
            assertFalse(network.bob.state.value.gameCanUndo[id] == true)
            network.alice.game("draw", id, CanvasDocumentCodec.encodeOperation(CanvasOperation("alice-undo", 0, CanvasCommand.Undo)))
            network.deliver()
            assertTrue(network.alice.state.value.gameCanRedo[id] == true)
            network.alice.requestSnapshot()
            network.deliver()
            assertTrue(
                network.alice.state.value.gameCanRedo[id] == true,
                "The focused game's snapshot must carry its own actor-specific redo state.",
            )
            network.host.game("advance", id)
            network.host.game("advance", id)
            network.deliver()
            assertEquals(
                DrawGuessPhase.FINISHED,
                network.bob.state.value.games[id]
                    ?.phase,
            )
            assertEquals(
                3,
                network.bob.state.value.games
                    .getValue(id)
                    .gallery.size,
            )
            assertNull(
                network.bob.state.value.games[id]
                    ?.secretWord,
            )
            network.bob.receive("host", stalePreview)
            assertTrue(
                network.bob.state.value.gamePreviews[id]
                    .orEmpty()
                    .isEmpty(),
                "Finished games must ignore in-flight drawing previews.",
            )
        }

    @Test
    fun `admitted guests cannot reserve partial host checkpoint transfers`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            for (kind in listOf("document", "game_document", "game_projection")) {
                // A single incomplete chunk would otherwise silently reserve its whole declared size.
                val packet = CanvasBlobAssembler.split("activity", kind, "{}", ByteArray(30_000)).first()
                val error = assertFailsWith<IllegalArgumentException> { network.host.receive("alice", packet) }
                assertEquals("Only the admitted host can update this canvas.", error.message)
            }
            assertTrue(network.host.state.value.ready)
            assertTrue(
                network.host.state.value.document.elements
                    .isEmpty(),
            )
        }

    @Test
    fun `file cards fetch only after explicit intent and the byte cache stays bounded`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val bytes = "shared attachment".encodeToByteArray()
            val asset = CanvasAsset("file", "shared.txt", "text/plain", 0, 0, canvasSha256(bytes), bytes.toList(), CanvasAssetKind.FILE)
            network.host.registerAsset(asset)
            network.host.submit(
                CanvasCommand.Add(
                    CanvasElement(
                        "card",
                        "host-person",
                        CanvasBounds(0.0, 0.0, 320.0, 160.0),
                        CanvasContent.FileCard(asset.id, asset.name, asset.mimeType, bytes.size.toLong()),
                    ),
                ),
            )
            network.deliver()
            network.alice.ensureAssets()
            network.deliver()
            assertNull(
                network.assets
                    .getValue("alice")
                    .get(asset.id)
                    .getOrThrow(),
            )
            assertFalse(asset.id in network.alice.state.value.assets)
            network.alice.requestAsset(asset.id)
            network.deliver()
            assertEquals(
                asset,
                network.assets
                    .getValue("alice")
                    .get(asset.id)
                    .getOrThrow(),
            )
            assertTrue(asset.id in network.alice.state.value.assets)
            assertNull(
                network.assets
                    .getValue("bob")
                    .get(asset.id)
                    .getOrThrow(),
            )
            repeat(34) { index ->
                val extra = asset.copy(id = "file-$index")
                network.host.registerAsset(extra)
                network.host.submit(
                    CanvasCommand.Add(
                        CanvasElement(
                            "card-$index",
                            "host-person",
                            CanvasBounds(index.toDouble(), 200.0, 100.0, 80.0),
                            CanvasContent.FileCard(extra.id, extra.name, extra.mimeType, extra.bytes.size.toLong()),
                        ),
                    ),
                )
                network.host.requestAsset(extra.id)
            }
            assertTrue(network.host.state.value.assets.size <= 32)
            assertTrue(
                network.host.state.value.assets.values
                    .sumOf { it.size.toLong() } <= 8L * 1024 * 1024,
            )
        }

    @Test
    fun `accepted photos load automatically for existing and late peers including an upload racing its element`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val hostPhoto = photo("host-photo")
            network.host.registerAsset(hostPhoto)
            network.host.submit(CanvasCommand.Add(photoElement(hostPhoto.id, 0.0)))
            network.deliver()
            assertContentEquals(hostPhoto.bytes.toByteArray(), network.alice.state.value.assets[hostPhoto.id])
            assertContentEquals(hostPhoto.bytes.toByteArray(), network.bob.state.value.assets[hostPhoto.id])
            network.replaceAlice(clearAssets = true)
            assertContentEquals(
                hostPhoto.bytes.toByteArray(),
                network.alice.state.value.assets[hostPhoto.id],
                "A fresh late peer must fetch the photo referenced by its checkpoint.",
            )

            // The control delta can arrive before the background media upload finishes.
            val guestPhoto = photo("guest-photo")
            network.alice.registerAsset(guestPhoto)
            network.alice.submit(CanvasCommand.Add(photoElement(guestPhoto.id, 400.0)))
            network.deliver()
            assertContentEquals(guestPhoto.bytes.toByteArray(), network.host.state.value.assets[guestPhoto.id])
            assertContentEquals(guestPhoto.bytes.toByteArray(), network.bob.state.value.assets[guestPhoto.id])
            assertTrue(network.bob.state.value.ready)
        }

    @Test
    fun `photo paging prioritizes the visible viewport with two requests in flight and a bounded cache`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val photos = List(40) { photo("photo-$it") }
            photos.forEach {
                network.assets
                    .getValue("host")
                    .storeReceived(it)
                    .getOrThrow()
            }
            network.host.restore(
                CanvasDocument(
                    "saved",
                    elements =
                        photos.mapIndexed { index, asset ->
                            photoElement(
                                asset.id,
                                index * 2000.0,
                            )
                        },
                ),
            )
            network.deliver()
            assertEquals(32, network.bob.state.value.assets.size)
            assertTrue("photo-0" in network.bob.state.value.assets)
            assertFalse("photo-39" in network.bob.state.value.assets)
            val before = network.sent.size
            network.bob.presence(null, CanvasBounds(78_000.0, 0.0, 250.0, 150.0))
            val initial =
                network.sent
                    .drop(before)
                    .filter { it.from == "bob" }
                    .mapNotNull { it.packet as? CanvasAssetRequest }
            assertEquals(
                listOf("photo-39", "photo-38"),
                initial.map {
                    it.assetId
                },
                "Visible photos must precede the nearest offscreen photos, with bounded concurrent requests.",
            )
            network.deliver()
            assertEquals((8..39).map { "photo-$it" }.toSet(), network.bob.state.value.assets.keys)
            assertTrue(
                network.bob.state.value.assets.values
                    .sumOf { it.size.toLong() } <= 8L * 1024 * 1024,
            )
            assertTrue(network.bob.state.value.ready)
        }

    @Test
    fun `an interrupted automatic photo request retries after the host resumes`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val asset = photo("delayed-photo")
            network.host.restore(CanvasDocument("saved", elements = listOf(photoElement(asset.id, 0.0))))
            network.deliver()

            fun requests() = network.sent.count { it.from == "bob" && (it.packet as? CanvasAssetRequest)?.assetId == asset.id }
            assertEquals(1, requests())
            network.bob.disconnected("host")
            network.bob.configureClient("activity", "bob", "host", network.bob.state.value.document)
            network.deliver()
            assertEquals(2, requests(), "Interrupted transfer IDs must not suppress a retry in the resumed session.")
            network.host.registerAsset(asset)
            network.deliver()
            assertContentEquals(asset.bytes.toByteArray(), network.bob.state.value.assets[asset.id])
        }

    @Test
    fun `blob assembly validates kind limits conflicting duplicates and expiry`() {
        var now = 0L
        val assembler = CanvasBlobAssembler { now }
        val packets = CanvasBlobAssembler.split("activity", "document", "{}", ByteArray(30_000) { it.toByte() })
        assertNull(assembler.accept("host", packets[1]))
        assertNull(assembler.accept("host", packets[1]))
        assertNull(assembler.accept("host", packets[0]))
        assertEquals(30_000, assembler.accept("host", packets[2])?.bytes?.size)
        assertFailsWith<IllegalArgumentException> { assembler.accept("host", packets[0].copy(kind = "unrecognized")) }
        assertFailsWith<IllegalArgumentException> { assembler.accept("host", packets[0].copy(kind = "game_document", total = 200_000)) }
        assembler.accept("host", packets[0])
        now = 30_000
        assertNull(assembler.accept("host", packets[1]))
        assembler.forget("host")
        assertNull(assembler.accept("host", packets[2]))
        assertNull(assembler.accept("host", packets[0]))
        assembler.clear()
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

    private fun photoElement(
        assetId: String,
        x: Double,
    ) = CanvasElement("element-$assetId", "host-person", CanvasBounds(x, 0.0, 200.0, 100.0), CanvasContent.Photo(assetId))

    /** An actual 1x1 RGB JPEG with EXIF/Photoshop/comment segments removed. */
    private fun photo(id: String): CanvasAsset {
        val bytes =
            Base64.decode(
                "/9j/4AAQSkZJRgABAQAASABIAAD/wAARCAABAAEDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL" +
                    "/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0" +
                    "NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5" +
                    "usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL" +
                    "/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygp" +
                    "KjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3" +
                    "uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9sAQwADAwMDAwMFAwMFBwUFBQcJBwcHBwkMCQkJCQkM" +
                    "DgwMDAwMDA4ODg4ODg4OERERERERFBQUFBQWFhYWFhYWFhYW/9sAQwEDBAQGBQYKBQUKFxANEBcXFxcXFxcXFxcXFxcXFxcX" +
                    "FxcXFxcXFxcXFxcXFxcXFxcXFxcXFxcXFxcXFxcXFxcX/90ABAAB/9oADAMBAAIRAxEAPwD8qqKKKAP/2Q==",
            )
        return CanvasAsset(id, "photo.jpg", "image/jpeg", 1, 1, canvasSha256(bytes), bytes.toList())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class BridgeNetwork(
    private val scope: TestScope,
) {
    val now get() = 1000L + scope.testScheduler.currentTime
    val sent = mutableListOf<BridgeEnvelope>()
    private val queue = ArrayDeque<BridgeEnvelope>()
    val assets = mutableMapOf<String, CanvasAssetRepository>()
    private val bridges = mutableMapOf<String, CanvasRoomBridge>()
    val host get() = bridges.getValue("host")
    val alice get() = bridges.getValue("alice")
    val bob get() = bridges.getValue("bob")

    suspend fun start() {
        listOf("host", "alice", "bob").forEach { bridges[it] = bridge(it) }
        host.configureHost(
            "activity",
            Participant("host-person", "Host"),
            mapOf(
                "alice" to Participant("alice", "Alice"),
                "bob" to Participant("bob", "Bob"),
            ),
            CanvasDocument("activity"),
        )
        alice.configureClient("activity", "alice", "host", CanvasDocument("activity"))
        bob.configureClient("activity", "bob", "host", CanvasDocument("activity"))
        host.admitted("alice")
        host.admitted("bob")
        deliver()
    }

    suspend fun replaceAlice(clearAssets: Boolean = false) {
        alice.end()
        if (clearAssets) assets.remove("alice")
        bridges["alice"] = bridge("alice")
        alice.configureClient("activity", "alice", "host", CanvasDocument("activity"))
        host.admitted("alice")
        deliver()
    }

    private fun bridge(id: String): CanvasRoomBridge {
        val repository =
            assets.getOrPut(id) {
                CanvasAssetRepository(BridgeAssetDao(), BackgroundExecutor(StandardTestDispatcher(scope.testScheduler), reportError = {}))
            }
        return CanvasRoomBridge(scope.backgroundScope, { to, message ->
            val encoded = NearbyProtocol.encode(message)
            val packet = NearbyProtocol.decode(encoded) as CanvasWireMessage
            BridgeEnvelope(id, to, packet, encoded.size).also {
                queue.addLast(it)
                sent += it
            }
        }, repository) { now }
    }

    suspend fun deliver() {
        repeat(4000) {
            while (queue.isNotEmpty()) {
                val envelope = queue.removeFirst()
                bridges.getValue(envelope.to).receive(envelope.from, envelope.packet)
            }
            scope.runCurrent()
            if (queue.isEmpty()) {
                scope.advanceTimeBy(3)
                scope.runCurrent()
                if (queue.isEmpty()) return
            }
        }
        error("Bridge packets failed to settle within their bounded transfer budget.")
    }
}

private data class BridgeEnvelope(
    val from: String,
    val to: String,
    val packet: CanvasWireMessage,
    val wireBytes: Int,
)

private class BridgeAssetDao : CanvasAssetDao {
    private val rows = mutableMapOf<String, CanvasAssetEntity>()

    override suspend fun getById(id: String): CanvasAssetEntity? = rows[id]

    override suspend fun upsert(entity: CanvasAssetEntity) {
        rows[entity.id] = entity
    }

    override suspend fun deleteById(id: String) {
        rows.remove(id)
    }
}
