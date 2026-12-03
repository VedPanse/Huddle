package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasFileManifestResponse
import com.kotlinfoundation.koko.data.source.nearby.transferResource
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.CanvasTransferResource
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasTransferCheckpointDatabaseTest {
    @Test
    fun `chunk offset conflicts cannot overwrite a saved prefix and exact duplicates are idempotent`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset()
                val resource = CanvasFileManifestResponse.from(asset).transferResource()
                val checkpoint = checkpoints.begin(scope, resource).getOrThrow()
                checkpoints.pin(checkpoint.id, scope, resource, scope.hostProfileId).getOrThrow()
                val bytes = asset.bytes.copyCanvasAssetBytes().copyOf(CanvasTransferLimits.CHUNK_BYTES)
                val skippedOffset = checkpoints.append(checkpoint.id, scope, bytes.size, bytes)
                assertTrue(skippedOffset.isFailure)
                checkpoints.append(checkpoint.id, scope, 0, bytes).getOrThrow()
                checkpoints.append(checkpoint.id, scope, 0, bytes).getOrThrow()
                val corrupt = bytes.copyOf().also { it[0] = (it[0] + 1).toByte() }
                val conflictingChunk = checkpoints.append(checkpoint.id, scope, 0, corrupt)
                assertTrue(conflictingChunk.isFailure)
                val restored = checkpoints.restore(scope, listOf(resource)).getOrThrow().single()
                assertEquals(bytes.size, restored.checkpoint.receivedBytes)
                assertContentEquals(bytes, restored.takeBuffer().copyOf(bytes.size))
                val chunks = database.canvasTransferChunkDao().summary(checkpoint.id)
                assertEquals(1, chunks.chunkCount)
            }
        }

    @Test
    fun `saved intents reserve no more than two downloads or thirty-two MiB before allocating chunks`() =
        runBlocking {
            withTransferRestartFixture {
                val reservedBytes = CanvasTransferLimits.MAX_RESERVED_BYTES
                val large = CanvasTransferResource("large", "large.bin", "application/octet-stream", reservedBytes)
                checkpoints.begin(scope, large).getOrThrow()
                val small = CanvasTransferResource("small", "small.bin", "application/octet-stream", 1)
                assertTrue(checkpoints.begin(scope, small).isFailure)
                checkpoints.remove(scope).getOrThrow()
                checkpoints.begin(scope, small).getOrThrow()
                checkpoints.begin(scope, small.copy(assetId = "second")).getOrThrow()
                val thirdRequest = checkpoints.begin(scope, small.copy(assetId = "third"))
                assertTrue(thirdRequest.isFailure)
                assertEquals(2, database.canvasTransferCheckpointDao().getAll().size)
            }
        }

    @Test
    fun `a fully persisted checkpoint must pass its pinned final SHA before restart promotion`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset(CanvasTransferLimits.CHUNK_BYTES + 31)
                val manifest = CanvasFileManifestResponse.from(asset).transferResource().copy(sha256 = "0".repeat(64))
                val checkpoint = checkpoints.begin(scope, manifest).getOrThrow()
                checkpoints.pin(checkpoint.id, scope, manifest, scope.hostProfileId).getOrThrow()
                val bytes = asset.bytes.copyCanvasAssetBytes()
                checkpoints.append(checkpoint.id, scope, 0, bytes.copyOf(CanvasTransferLimits.CHUNK_BYTES)).getOrThrow()
                val finalChunk = bytes.copyOfRange(CanvasTransferLimits.CHUNK_BYTES, bytes.size)
                checkpoints.append(checkpoint.id, scope, CanvasTransferLimits.CHUNK_BYTES, finalChunk).getOrThrow()
                restart()
                val restored = checkpoints.restore(scope, listOf(manifest))
                assertTrue(restored.isFailure)
                val remaining = database.canvasTransferCheckpointDao().getAll()
                assertTrue(remaining.isEmpty())
                val chunks = database.canvasTransferChunkDao().summary(checkpoint.id)
                assertEquals(0, chunks.chunkCount)
                assertFalse(downloaded.exists(asset.id).getOrThrow())
            }
        }

    @Test
    fun `validated resource rebinding preserves chunks but changed owner or clear cannot inherit consent`() =
        runBlocking {
            withTransferRestartFixture {
                val asset = CanvasFileNetwork.asset()
                val resource = CanvasFileManifestResponse.from(asset).transferResource()
                val checkpoint = checkpoints.begin(scope, resource).getOrThrow()
                checkpoints.pin(checkpoint.id, scope, resource, scope.hostProfileId).getOrThrow()
                val prefix = asset.bytes.copyCanvasAssetBytes().copyOf(CanvasTransferLimits.CHUNK_BYTES)
                checkpoints.append(checkpoint.id, scope, 0, prefix).getOrThrow()
                val successor =
                    scope.copy(
                        activityId = "accepted-descendant",
                        documentId = "accepted-descendant",
                        hostProfileId = "successor",
                    )
                val changedOwner = successor.copy(ownerProfileId = "another-owner")
                val wrongOwner = checkpoints.rebindValidated(scope, changedOwner, listOf(resource))
                assertTrue(wrongOwner.isFailure)
                val changedGeneration = successor.copy(generation = 1)
                val clearedSource = checkpoints.rebindValidated(scope, changedGeneration, listOf(resource))
                assertTrue(clearedSource.isFailure)
                val reboundCount = checkpoints.rebindValidated(scope, successor, listOf(resource)).getOrThrow()
                assertEquals(1, reboundCount)
                val originalSource = checkpoints.restore(scope, listOf(resource)).getOrThrow()
                assertTrue(originalSource.isEmpty())
                val restored = checkpoints.restore(successor, listOf(resource)).getOrThrow().single()
                assertEquals(checkpoint.id, restored.checkpoint.id)
                assertEquals(successor.hostProfileId, restored.checkpoint.sourcePeerId)
                assertContentEquals(prefix, restored.takeBuffer().copyOf(prefix.size))
                val conflictingManifest = resource.copy(sha256 = "0".repeat(64))
                val conflictingOffer = checkpoints.pin(checkpoint.id, successor, conflictingManifest, successor.hostProfileId)
                assertTrue(conflictingOffer.isFailure)
                checkpoints.remove(successor).getOrThrow()
                assertTrue(database.canvasTransferCheckpointDao().getAll().isEmpty())
            }
        }
}
