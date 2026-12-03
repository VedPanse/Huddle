package com.kotlinfoundation.koko.canvas

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileManifestResponse
import com.kotlinfoundation.koko.data.source.nearby.transferResource
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CanvasDownloadStorageRecoveryTest {
    @Test
    fun `failed chunk storage never advances progress and repeated retries release their old sender slots`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset()
                start(asset)
                transferSql(
                    """
                    CREATE TRIGGER reject_chunk BEFORE INSERT ON canvas_transfer_chunk
                    BEGIN SELECT RAISE(ABORT, 'Injected file storage failure'); END
                    """.trimIndent(),
                )
                repeat(6) {
                    guest.request(asset.id)
                    assertFails { deliver() }
                    val progress = assertNotNull(guestState.value.assetTransfers[asset.id])
                    assertEquals(CanvasAssetTransferStatus.PAUSED, progress.status)
                    assertEquals(0, progress.receivedBytes)
                    assertNotNull(progress.error)
                    val checkpoint = database.canvasTransferCheckpointDao().getAll().single()
                    assertEquals(0, checkpoint.receivedBytes)
                    assertEquals(0, database.canvasTransferChunkDao().summary(checkpoint.id).chunkCount)
                    assertFalse(asset.id in guestState.value.availableFileIds)
                }
                transferSql("DROP TRIGGER reject_chunk")
                guest.request(asset.id)
                deliver()
                assertContentEquals(
                    asset.bytes.copyCanvasAssetBytes(),
                    downloaded
                        .get(asset.id)
                        .getOrThrow()
                        ?.bytes
                        ?.copyCanvasAssetBytes(),
                )
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
            }
        }

    @Test
    fun `failed durable cancellation remains visible and keeps consent until a successful retry`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset()
                start(asset)
                guest.request(asset.id)
                deliver { (guestState.value.assetTransfers[asset.id]?.receivedBytes ?: 0) > 0 }
                val before = database.canvasTransferCheckpointDao().getAll().single()
                transferSql(
                    """
                    CREATE TRIGGER reject_cancel BEFORE DELETE ON canvas_transfer_checkpoint
                    BEGIN SELECT RAISE(ABORT, 'Injected cancellation storage failure'); END
                    """.trimIndent(),
                )
                assertFails { guest.cancel(asset.id) }
                assertEquals(before, database.canvasTransferCheckpointDao().getAll().single())
                val progress = assertNotNull(guestState.value.assetTransfers[asset.id])
                assertEquals(CanvasAssetTransferStatus.PAUSED, progress.status)
                assertNotNull(progress.error)
                transferSql("DROP TRIGGER reject_cancel")
                guest.cancel(asset.id)
                val requestsBeforeRestart = requests.size
                restart()
                admit()
                deliver()
                assertEquals(requestsBeforeRestart, requests.size)
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
                assertFalse(downloaded.exists(asset.id).getOrThrow())
            }
        }

    @Test
    fun `a crash after the final saved chunk promotes verified bytes without requesting or opening a picker`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset(CanvasTransferLimits.CHUNK_BYTES + 31)
                start(asset)
                val resource = CanvasFileManifestResponse.from(asset).transferResource()
                val checkpoint = checkpoints.begin(scope, resource).getOrThrow()
                checkpoints.pin(checkpoint.id, scope, resource, scope.hostProfileId).getOrThrow()
                val bytes = asset.bytes.copyCanvasAssetBytes()
                checkpoints.append(checkpoint.id, scope, 0, bytes.copyOf(CanvasTransferLimits.CHUNK_BYTES)).getOrThrow()
                val finalChunk = bytes.copyOfRange(CanvasTransferLimits.CHUNK_BYTES, bytes.size)
                checkpoints.append(checkpoint.id, scope, CanvasTransferLimits.CHUNK_BYTES, finalChunk).getOrThrow()
                restart()
                assertFalse(downloaded.exists(asset.id).getOrThrow())
                admit()
                deliver()
                assertTrue(requests.isEmpty())
                val saved = assertNotNull(downloaded.get(asset.id).getOrThrow())
                assertContentEquals(bytes, saved.bytes.copyCanvasAssetBytes())
                assertEquals(CanvasAssetTransferStatus.COMPLETE, guestState.value.assetTransfers[asset.id]?.status)
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
            }
        }
}

private fun CanvasTransferRestartFixture.transferSql(sql: String) {
    BundledSQLiteDriver().open(path.toString()).use { connection -> connection.prepare(sql).use { it.step() } }
}
