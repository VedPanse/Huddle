package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileChunkRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileOfferResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileRequest
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasResumableFilesTest {
    @Test
    fun `large explicit file resumes at its accepted offset after admitted endpoint replacement`() =
        runTest {
            val network = CanvasFileNetwork(this)
            network.start()
            val asset = CanvasFileNetwork.asset(3 * 1024 * 1024 + 31)
            network.share(asset)
            assertFalse(network.guestAssets.exists(asset.id).getOrThrow())
            assertTrue(network.sent.none { it.packet is CanvasFileRequest || it.packet is CanvasFileOfferResponse })

            network.guest.requestAsset(asset.id)
            network.deliver {
                val progress = network.guest.state.value.assetTransfers[asset.id]
                val receivedBytes = progress?.receivedBytes ?: 0
                receivedBytes > 0
            }
            val note =
                CanvasElement(
                    "during-file",
                    CanvasFileNetwork.HOST.id,
                    CanvasBounds(20.0, 20.0, 200.0, 100.0),
                    CanvasContent.Note("Still drawing"),
                )
            network.host.submit(CanvasCommand.Add(note))
            network.deliver {
                network.guest.state.value.document.elements
                    .any { it.id == note.id }
            }
            assertFalse(network.guestAssets.exists(asset.id).getOrThrow())
            val before = assertNotNull(network.guest.state.value.assetTransfers[asset.id])
            val stale = network.sent.first { (it.packet as? CanvasBlobResponse)?.kind == "file_chunk" }.packet
            network.disconnect()
            assertEquals(
                CanvasAssetTransferStatus.PAUSED,
                network.guest.state.value.assetTransfers[asset.id]
                    ?.status,
            )

            val resumedAt = network.sent.size
            network.reconnect()
            network.deliver()
            val resumedPackets = network.sent.drop(resumedAt)
            assertEquals(before.receivedBytes, resumedPackets.mapNotNull { it.packet as? CanvasFileChunkRequest }.first().offset)
            val transferred =
                resumedPackets
                    .mapNotNull { it.packet as? CanvasBlobResponse }
                    .filter { it.kind == "file_chunk" }
                    .sumOf { Base64.decode(it.data).size }
            assertEquals(asset.bytes.size - before.receivedBytes, transferred)
            val saved = assertNotNull(network.guestAssets.get(asset.id).getOrThrow())
            assertContentEquals(asset.bytes.copyCanvasAssetBytes(), saved.bytes.copyCanvasAssetBytes())
            assertEquals(
                CanvasAssetTransferStatus.COMPLETE,
                network.guest.state.value.assetTransfers[asset.id]
                    ?.status,
            )
            assertTrue(asset.id in network.guest.state.value.availableFileIds)
            assertFalse(asset.id in network.guest.state.value.assets)
            assertTrue(network.sent.all { it.wireBytes <= 24 * 1024 })
            network.guest.receive(network.hostEndpoint, stale)
            assertTrue(asset.id in network.guest.state.value.availableFileIds)
        }

    @Test
    fun `cancel discards private partial data and explicit retry starts with a new nonce`() =
        runTest {
            val network = CanvasFileNetwork(this)
            network.start()
            val asset = CanvasFileNetwork.asset()
            network.share(asset)
            network.guest.requestAsset(asset.id)
            network.deliver {
                val progress = network.guest.state.value.assetTransfers[asset.id]
                val receivedBytes = progress?.receivedBytes ?: 0
                receivedBytes > 0
            }
            val previous =
                network.sent
                    .mapNotNull { it.packet as? CanvasFileRequest }
                    .last()
                    .transferId
            val stale = network.sent.first { (it.packet as? CanvasBlobResponse)?.kind == "file_chunk" }.packet
            network.guest.cancelAsset(asset.id)
            network.deliver()
            network.guest.receive(network.hostEndpoint, stale)
            assertFalse(network.guestAssets.exists(asset.id).getOrThrow())
            assertFalse(asset.id in network.guest.state.value.assetTransfers)

            network.guest.requestAsset(asset.id)
            network.deliver()
            assertTrue(
                network.sent
                    .mapNotNull { it.packet as? CanvasFileRequest }
                    .last()
                    .transferId != previous,
            )
            assertTrue(network.guestAssets.exists(asset.id).getOrThrow())
            network.guest.cancelAsset(asset.id)
            assertTrue(asset.id in network.guest.state.value.availableFileIds)
        }

    @Test
    fun `missing admission and unreferenced file requests reveal no bytes`() =
        runTest {
            val network = CanvasFileNetwork(this)
            network.start()
            val asset = CanvasFileNetwork.asset()
            network.share(asset)
            val before = network.sent.size
            assertFailsWith<IllegalArgumentException> {
                network.host.receive("stranger", CanvasFileRequest("files", "request-one", asset.id, 0))
            }
            assertFailsWith<IllegalArgumentException> {
                network.host.receive(network.guestEndpoint, CanvasFileRequest("files", "request-two", "unknown-file", 0))
            }
            assertEquals(before, network.sent.size)
            assertFalse(network.guestAssets.exists(asset.id).getOrThrow())
        }

    @Test
    fun `a mismatched final digest never becomes a durable available file`() =
        runTest {
            val network = CanvasFileNetwork(this)
            network.start()
            val asset = CanvasFileNetwork.asset()
            network.share(asset)
            network.rewrite = { packet ->
                if (packet is CanvasFileOfferResponse) packet.copy(manifest = packet.manifest.copy(sha256 = "0".repeat(64))) else packet
            }
            network.guest.requestAsset(asset.id)
            network.deliver()
            assertFalse(network.guestAssets.exists(asset.id).getOrThrow())
            assertFalse(asset.id in network.guest.state.value.availableFileIds)
            assertEquals(
                CanvasAssetTransferStatus.FAILED,
                network.guest.state.value.assetTransfers[asset.id]
                    ?.status,
            )
        }

    @Test
    fun `clear invalidates the old file generation and late chunks`() =
        runTest {
            val network = CanvasFileNetwork(this)
            network.start()
            val asset = CanvasFileNetwork.asset()
            network.share(asset)
            network.guest.requestAsset(asset.id)
            network.deliver {
                val progress = network.guest.state.value.assetTransfers[asset.id]
                val receivedBytes = progress?.receivedBytes ?: 0
                receivedBytes > 0
            }
            val old = network.sent.first { (it.packet as? CanvasBlobResponse)?.kind == "file_chunk" }.packet
            network.host.submit(CanvasCommand.Clear)
            network.deliver()
            network.guest.receive(network.hostEndpoint, old)
            assertFalse(network.guestAssets.exists(asset.id).getOrThrow())
            assertTrue(
                network.guest.state.value.assetTransfers
                    .isEmpty(),
            )
        }

    @Test
    fun `revocation clears partial bytes instead of resuming them at readmission`() =
        runTest {
            val network = CanvasFileNetwork(this)
            network.start()
            val asset = CanvasFileNetwork.asset()
            network.share(asset)
            network.guest.requestAsset(asset.id)
            network.deliver {
                val progress = network.guest.state.value.assetTransfers[asset.id]
                val receivedBytes = progress?.receivedBytes ?: 0
                receivedBytes > 0
            }
            network.disconnect(revoked = true)
            val resumedAt = network.sent.size
            network.reconnect()
            network.deliver()
            assertTrue(network.sent.drop(resumedAt).none { it.packet is CanvasFileRequest })
            assertFalse(network.guestAssets.exists(asset.id).getOrThrow())
        }

    @Test
    fun `idle paused buffers expire and can be explicitly requested again`() =
        runTest {
            val network = CanvasFileNetwork(this)
            network.start()
            val asset = CanvasFileNetwork.asset()
            network.share(asset)
            network.guest.requestAsset(asset.id)
            network.deliver {
                val progress = network.guest.state.value.assetTransfers[asset.id]
                val receivedBytes = progress?.receivedBytes ?: 0
                receivedBytes > 0
            }
            network.disconnect()
            advanceTimeBy(121_000)
            runCurrent()
            assertEquals(
                CanvasAssetTransferStatus.FAILED,
                network.guest.state.value.assetTransfers[asset.id]
                    ?.status,
            )
            network.reconnect()
            network.deliver()
            val start = network.sent.size
            network.guest.requestAsset(asset.id)
            network.deliver()
            assertEquals(
                0,
                network.sent
                    .drop(start)
                    .mapNotNull { it.packet as? CanvasFileChunkRequest }
                    .first()
                    .offset,
            )
            assertTrue(network.guestAssets.exists(asset.id).getOrThrow())
        }

    @Test
    fun `cancelling one recipient leaves another recipient's explicit download intact`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val asset = CanvasFileNetwork.asset()
            network.host.registerAsset(asset)
            network.host.submit(CanvasCommand.Add(CanvasFileNetwork.fileCard(asset)))
            network.deliver()
            network.alice.requestAsset(asset.id)
            network.bob.requestAsset(asset.id)
            network.alice.cancelAsset(asset.id)
            network.deliver()
            assertFalse(
                network.assets
                    .getValue("alice")
                    .exists(asset.id)
                    .getOrThrow(),
            )
            assertTrue(
                network.assets
                    .getValue("bob")
                    .exists(asset.id)
                    .getOrThrow(),
            )
        }

    @Test
    fun `durable availability checks never read attachment blobs`() =
        runTest {
            val network = CanvasFileNetwork(this)
            network.start()
            val asset = CanvasFileNetwork.asset()
            network.share(asset)
            repeat(4) { assertFalse(network.guestAssets.exists(asset.id).getOrThrow()) }
            assertEquals(0, network.guestDao.blobReads)
            network.guest.requestAsset(asset.id)
            network.deliver()
            val reads = network.guestDao.blobReads
            repeat(4) { assertTrue(network.guestAssets.exists(asset.id).getOrThrow()) }
            assertEquals(reads, network.guestDao.blobReads)
        }
}
