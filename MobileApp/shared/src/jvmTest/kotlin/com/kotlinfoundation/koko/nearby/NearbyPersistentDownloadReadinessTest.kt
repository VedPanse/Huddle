package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyPersistentDownloadReadinessTest {
    @Test
    fun `a reopened explicit download resumes from its durable offset when the already accepted snapshot becomes ready`() =
        runTest {
            for (resume in listOf(true, false)) {
                val fixture = CanvasDownloadReadyBridgeFixture(this)
                try {
                    fixture.open()
                    fixture.client.requestAsset(fixture.asset.id)
                    fixture.deliver { fixture.receivedBytes >= CanvasTransferLimits.CHUNK_BYTES }
                    val checkpoint =
                        fixture.database
                            .canvasTransferCheckpointDao()
                            .getAll()
                            .single()
                    assertEquals(CanvasTransferLimits.CHUNK_BYTES, checkpoint.receivedBytes)
                    val original = fixture.requests.single()
                    fixture.restartFencedClient()
                    val requestCount = fixture.requests.size
                    val offsetCount = fixture.offsets.size
                    fixture.deliver()
                    val snapshot = fixture.client.state.value
                    assertFalse(snapshot.ready)
                    assertEquals(fixture.document, snapshot.document)
                    val card =
                        snapshot.document.elements
                            .single()
                            .content as CanvasContent.FileCard
                    assertEquals(fixture.asset.id, card.assetId)
                    assertEquals(requestCount, fixture.requests.size)
                    assertFalse(fixture.downloaded.exists(fixture.asset.id).getOrThrow())

                    if (resume) fixture.client.resumeRecovery() else fixture.client.setRecoveryReady(true)
                    fixture.deliver()
                    assertTrue(fixture.client.state.value.ready)
                    val renewed = fixture.requests.last()
                    assertNotEquals(original.transferId, renewed.transferId)
                    assertEquals(checkpoint.receivedBytes, fixture.offsets.drop(offsetCount).first())
                    val stored = assertNotNull(fixture.downloaded.get(fixture.asset.id).getOrThrow())
                    assertContentEquals(fixture.asset.bytes.copyCanvasAssetBytes(), stored.bytes.copyCanvasAssetBytes())
                    val progress = fixture.client.state.value.assetTransfers[fixture.asset.id]
                    assertEquals(CanvasAssetTransferStatus.COMPLETE, progress?.status)
                    assertTrue(fixture.asset.id in fixture.client.state.value.availableFileIds)
                    assertTrue(
                        fixture.database
                            .canvasTransferCheckpointDao()
                            .getAll()
                            .isEmpty(),
                    )
                } finally {
                    fixture.close()
                }
            }
        }
}
