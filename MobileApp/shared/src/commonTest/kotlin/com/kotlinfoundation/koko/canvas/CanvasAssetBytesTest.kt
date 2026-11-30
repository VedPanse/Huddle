package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class CanvasAssetBytesTest {
    @Test
    fun `storage snapshots caller-owned collections before accepting a file`() =
        runTest {
            val dao = FileAssetDao()
            val repository = CanvasAssetRepository(dao, BackgroundExecutor(StandardTestDispatcher(testScheduler), reportError = {}))
            val bytes = mutableListOf<Byte>(1, 2, 3)
            val hash = canvasSha256(bytes.toByteArray())
            val original = CanvasAsset("asset-$hash", "test.bin", "application/octet-stream", 0, 0, hash, bytes, CanvasAssetKind.FILE)
            repository.storeReceived(original).getOrThrow()
            bytes[0] = 9
            val loaded = requireNotNull(repository.get(original.id).getOrThrow())
            assertEquals(listOf<Byte>(1, 2, 3), loaded.bytes)
            val io = loaded.bytes.copyCanvasAssetBytes()
            io[0] = 7
            assertContentEquals(byteArrayOf(1, 2, 3), loaded.bytes.copyCanvasAssetBytes())
        }

    @Test
    fun `a domain asset does not borrow a mutable Room entity buffer`() {
        val bytes = byteArrayOf(1, 2, 3)
        val entity = CanvasAssetEntity("file", "test.bin", "application/octet-stream", 0, 0, canvasSha256(bytes), bytes, "FILE")
        val loaded = entity.toModel()
        bytes[0] = 4
        assertContentEquals(byteArrayOf(1, 2, 3), loaded.bytes.copyCanvasAssetBytes())
    }
}
