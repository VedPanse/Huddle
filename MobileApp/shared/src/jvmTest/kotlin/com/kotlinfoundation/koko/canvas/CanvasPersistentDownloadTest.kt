package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CanvasPersistentDownloadTest {
    @Test
    fun `a real Room reopen resumes only original consent after fresh admission at the verified durable offset`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset(3 * 1024 * 1024 + 31)
                start(asset)
                guest.request(asset.id)
                deliver { (guestState.value.assetTransfers[asset.id]?.receivedBytes ?: 0) >= 3 * CanvasTransferLimits.CHUNK_BYTES }
                val received = assertNotNull(guestState.value.assetTransfers[asset.id]).receivedBytes
                val checkpoint = database.canvasTransferCheckpointDao().getAll().single()
                assertEquals(received, checkpoint.receivedBytes)
                val oldNonce = requests.last().transferId
                val beforeRequests = requests.size
                val beforeOffsets = offsets.size
                restart()
                guest.synchronize(freshSnapshot = true, reconnecting = true)
                assertEquals(beforeRequests, requests.size)
                assertTrue(guestState.value.assetTransfers.isEmpty())

                admit()
                deliver()
                assertEquals(received, offsets.drop(beforeOffsets).first())
                assertTrue(requests.last().transferId != oldNonce)
                val saved = assertNotNull(downloaded.get(asset.id).getOrThrow())
                assertContentEquals(asset.bytes.copyCanvasAssetBytes(), saved.bytes.copyCanvasAssetBytes())
                assertEquals(CanvasAssetTransferStatus.COMPLETE, guestState.value.assetTransfers[asset.id]?.status)
                assertTrue(asset.id in guestState.value.availableFileIds)
                assertFalse(asset.id in guestState.value.assets)
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
                assertEquals(0, database.canvasTransferChunkDao().summary(checkpoint.id).chunkCount)
                assertTrue(maximumWireBytes <= 24 * 1024)
            }
        }

    @Test
    fun `durable cancellation survives reopening and ignores late chunks without recreating consent`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset()
                start(asset)
                guest.request(asset.id)
                deliver { (guestState.value.assetTransfers[asset.id]?.receivedBytes ?: 0) > 0 }
                val checkpoint = database.canvasTransferCheckpointDao().getAll().single()
                val stale = assertNotNull(lastChunk)
                guest.cancel(asset.id)
                deliver()
                guest.receive(hostEndpoint, stale)
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
                assertEquals(0, database.canvasTransferChunkDao().summary(checkpoint.id).chunkCount)
                val before = requests.size
                restart()
                admit()
                deliver()
                assertEquals(before, requests.size)
                assertFalse(downloaded.exists(asset.id).getOrThrow())
            }
        }

    @Test
    fun `a changed generation or file card retires saved consent instead of fetching new bytes`() =
        runBlocking {
            for (changedGeneration in listOf(true, false)) {
                withTransferRestartFixture {
                    val asset = CanvasFileNetwork.asset()
                    start(asset)
                    guest.request(asset.id)
                    deliver { (guestState.value.assetTransfers[asset.id]?.receivedBytes ?: 0) > 0 }
                    val document = guestState.value.document
                    val changed =
                        if (changedGeneration) {
                            document.copy(generation = 1)
                        } else {
                            val element = document.elements.single()
                            val card = element.content as CanvasContent.FileCard
                            document.copy(elements = listOf(element.copy(content = card.copy(sizeBytes = card.sizeBytes + 1))))
                        }
                    val before = requests.size
                    restart()
                    admit(changed)
                    deliver()
                    assertEquals(before, requests.size)
                    assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
                    assertFalse(downloaded.exists(asset.id).getOrThrow())
                }
            }
        }

    @Test
    fun `another local profile cannot resume the original owner's saved download`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset()
                start(asset)
                guest.request(asset.id)
                deliver { (guestState.value.assetTransfers[asset.id]?.receivedBytes ?: 0) > 0 }
                val before = requests.size
                restart()
                admit(owner = "another-local-profile")
                deliver()
                assertEquals(before, requests.size)
                assertEquals(1, database.canvasTransferCheckpointDao().getAll().size)
                assertFalse(downloaded.exists(asset.id).getOrThrow())
            }
        }

    @Test
    fun `a corrupt stored chunk is deleted and surfaced before any resumed request or false availability`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset()
                start(asset)
                guest.request(asset.id)
                deliver { (guestState.value.assetTransfers[asset.id]?.receivedBytes ?: 0) > 0 }
                val checkpoint = database.canvasTransferCheckpointDao().getAll().single()
                corruptFirstChunk()
                val before = requests.size
                restart()
                assertFailsWith<IllegalArgumentException> { admit() }
                assertEquals(before, requests.size)
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
                assertEquals(0, database.canvasTransferChunkDao().summary(checkpoint.id).chunkCount)
                assertFalse(downloaded.exists(asset.id).getOrThrow())
                assertFalse(asset.id in guestState.value.availableFileIds)
            }
        }
}
