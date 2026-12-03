package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasFileManifestResponse
import com.kotlinfoundation.koko.data.source.nearby.transferResource
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CanvasTransferAdmissionTest {
    @Test
    fun `accepted ancestor admission resumes the pinned file in its new activity after process death`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset()
                start(asset)
                guest.request(asset.id)
                deliver { (guestState.value.assetTransfers[asset.id]?.receivedBytes ?: 0) > 0 }
                val original = database.canvasTransferCheckpointDao().getAll().single()
                val descendant = guestState.value.document.copy(id = "admitted-descendant")
                val previousOffsets = offsets.size
                restart()
                admit(descendant, ancestorDocumentIds = listOf(original.documentId))
                val rebound = database.canvasTransferCheckpointDao().getAll().single()
                assertEquals(original.id, rebound.id)
                assertEquals(descendant.id, rebound.activityId)
                assertEquals(descendant.id, rebound.documentId)
                assertEquals(original.expectedSha256, rebound.expectedSha256)
                assertEquals(original.receivedBytes, rebound.receivedBytes)
                deliver()
                assertEquals(original.receivedBytes, offsets.drop(previousOffsets).first())
                val saved = assertNotNull(downloaded.get(asset.id).getOrThrow())
                assertContentEquals(asset.bytes.copyCanvasAssetBytes(), saved.bytes.copyCanvasAssetBytes())
                assertEquals(CanvasAssetTransferStatus.COMPLETE, guestState.value.assetTransfers[asset.id]?.status)
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
            }
        }

    @Test
    fun `a fresh unrelated admitted huddle durably retires old consent even when its file card matches`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset()
                start(asset)
                guest.request(asset.id)
                deliver { (guestState.value.assetTransfers[asset.id]?.receivedBytes ?: 0) > 0 }
                val original = database.canvasTransferCheckpointDao().getAll().single()
                val unrelated = guestState.value.document.copy(id = "unrelated-admitted-huddle")
                val before = requests.size
                restart()
                admit(unrelated)
                deliver()
                assertEquals(before, requests.size)
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
                assertEquals(0, database.canvasTransferChunkDao().summary(original.id).chunkCount)
                assertFalse(downloaded.exists(asset.id).getOrThrow())
            }
        }

    @Test
    fun `accepted ancestry never carries file consent across Clear`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset()
                start(asset)
                guest.request(asset.id)
                deliver { (guestState.value.assetTransfers[asset.id]?.receivedBytes ?: 0) > 0 }
                val original = database.canvasTransferCheckpointDao().getAll().single()
                val cleared = guestState.value.document.copy(id = "cleared-descendant", generation = 1)
                val before = requests.size
                restart()
                admit(cleared, ancestorDocumentIds = listOf(original.documentId))
                deliver()
                assertEquals(before, requests.size)
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
                assertFalse(downloaded.exists(asset.id).getOrThrow())
            }
        }

    @Test
    fun `cancelling the active saved intent advances the next already consented file without fetching other cards`() =
        runBlocking {
            withTransferRestartFixture {
                val first = CanvasFileNetwork.asset()
                val second = CanvasFileNetwork.asset(65 * 1024)
                val untouched = CanvasFileNetwork.asset(66 * 1024)
                start(first)
                start(second)
                val document =
                    guestState.value.document.copy(
                        elements = listOf(first, second, untouched).map { CanvasFileNetwork.fileCard(it) },
                    )
                val firstResource = CanvasFileManifestResponse.from(first).transferResource()
                val secondResource = CanvasFileManifestResponse.from(second).transferResource()
                checkpoints.begin(scope, firstResource).getOrThrow()
                checkpoints.begin(scope, secondResource).getOrThrow()
                admit(document)
                deliver {
                    guestState.value.assetTransfers.values
                        .any { it.receivedBytes > 0 }
                }
                val activeId =
                    guestState.value.assetTransfers.values
                        .first { it.receivedBytes > 0 }
                        .assetId
                val remaining = listOf(first, second).first { it.id != activeId }
                guest.cancel(activeId)
                deliver()
                assertFalse(activeId in guestState.value.assetTransfers)
                assertFalse(downloaded.exists(activeId).getOrThrow())
                assertTrue(downloaded.exists(remaining.id).getOrThrow())
                assertFalse(downloaded.exists(untouched.id).getOrThrow())
                assertTrue(requests.none { it.assetId == untouched.id })
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
            }
        }
}
