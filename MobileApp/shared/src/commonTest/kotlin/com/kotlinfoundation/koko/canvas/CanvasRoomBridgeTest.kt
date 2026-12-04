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
            assertTrue(asset.id in network.alice.state.value.availableFileIds)
            assertFalse(asset.id in network.alice.state.value.assets)
            assertNull(
                network.assets
                    .getValue("bob")
                    .get(asset.id)
                    .getOrThrow(),
            )
            assertFileCacheBudget(network, asset)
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
        val bytes = ByteArray(30_000) { it.toByte() }
        val packets = CanvasBlobAssembler.split("activity", "document", "{}", bytes)
        assertNull(assembler.accept("host", packets[1]))
        assertNull(assembler.accept("host", packets[1]))
        assertNull(assembler.accept("host", packets[0]))
        packets.drop(2).dropLast(1).forEach { assertNull(assembler.accept("host", it)) }
        assertContentEquals(bytes, assertNotNull(assembler.accept("host", packets.last())).bytes)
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

    private suspend fun assertFileCacheBudget(
        network: BridgeNetwork,
        asset: CanvasAsset,
    ) {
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

    private fun ink(
        id: String,
        author: String,
    ) = CanvasElement(
        id,
        author,
        CanvasBounds(0.0, 0.0, 100.0, 100.0),
        CanvasContent.Ink(listOf(CanvasPoint(.1, .2), CanvasPoint(.7, .8)), 0xffa9f4c5, 4.0),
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
internal class BridgeNetwork(
    private val scope: TestScope,
) {
    val now get() = 1000L + scope.testScheduler.currentTime
    val sent = mutableListOf<BridgeEnvelope>()
    private val queue = ArrayDeque<BridgeEnvelope>()
    val assets = mutableMapOf<String, CanvasAssetRepository>()
    private val bridges = mutableMapOf<String, CanvasRoomBridge>()
    private val previewSenders = mutableMapOf<String, CanvasInkEffects>()
    private val previewGestures = mutableMapOf<String, CanvasInkEmission>()
    private val previewOrdinals = mutableMapOf<String, Long>()
    val host get() = bridges.getValue("host")
    val alice get() = bridges.getValue("alice")
    val bob get() = bridges.getValue("bob")

    fun preview(
        sender: String,
        element: CanvasElement?,
        gameId: String? = null,
        finished: Boolean = false,
    ) {
        val previous = previewGestures[sender]
        if (element == null && previous == null) return
        val fresh = element != null && previous?.gestureId != element.id
        if (fresh) previewOrdinals[sender] = (previewOrdinals[sender] ?: 0) + 1
        val live = bridges.getValue(sender).state.value
        val document = if (gameId == null) live.document else live.gameDocuments.getValue(gameId)
        val emission =
            CanvasInkEmission(
                document.id,
                document.generation,
                element?.id ?: requireNotNull(previous).gestureId,
                if (fresh) previewOrdinals.getValue(sender) else requireNotNull(previous).gestureOrdinal,
                if (fresh) 1 else requireNotNull(previous).sequence + if (element == null) 0 else 1,
                bridgePreviewPhase(element, finished),
                element,
                gameId,
                gameId?.let { live.games.getValue(it).turnNumber },
            )
        if (element == null) previewGestures.remove(sender) else previewGestures[sender] = emission
        previewSenders
            .getOrPut(sender) {
                CanvasInkEffects(scope.backgroundScope, { bridges.getValue(sender).preview(it) }, { scope.testScheduler.currentTime })
            }.offer(emission)
    }

    fun advancePreviewSlot() {
        scope.advanceTimeBy(200)
        scope.runCurrent()
    }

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
        return CanvasRoomBridge(
            scope.backgroundScope,
            { to, message ->
                val encoded = NearbyProtocol.encode(message)
                val packet = NearbyProtocol.decode(encoded) as CanvasWireMessage
                BridgeEnvelope(id, to, packet, encoded.size).also {
                    queue.addLast(it)
                    sent += it
                }
            },
            repository,
        ) { now }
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

internal data class BridgeEnvelope(
    val from: String,
    val to: String,
    val packet: CanvasWireMessage,
    val wireBytes: Int,
)

private class BridgeAssetDao : CanvasAssetDao {
    private val rows = mutableMapOf<String, CanvasAssetEntity>()

    override suspend fun exists(id: String): Boolean = id in rows

    override suspend fun getById(id: String): CanvasAssetEntity? = rows[id]

    override suspend fun availableIds(
        ids: List<String>,
        kind: String,
    ): List<String> = ids.filter { rows[it]?.kind == kind }

    override suspend fun upsert(entity: CanvasAssetEntity) {
        rows[entity.id] = entity
    }

    override suspend fun deleteById(id: String) {
        rows.remove(id)
    }
}

private fun bridgePreviewPhase(
    element: CanvasElement?,
    finished: Boolean,
): CanvasInkPhase {
    if (element != null) return CanvasInkPhase.UPDATE
    return if (finished) CanvasInkPhase.FINISHED else CanvasInkPhase.CANCELLED
}
