package com.kotlinfoundation.koko.canvas

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Real Room/SQLite durability; document rows and media BLOBs remain separate after reopening. */
class CanvasStorageDatabaseTest {
    @Test
    fun `saved documents and lazy asset bytes survive reopening and explicit work deletion`() =
        runTest {
            val directory = Files.createTempDirectory("huddle-canvas-storage")
            val path = directory.resolve("canvas.db")
            val bytes = "A deliberately shared file".encodeToByteArray()
            val asset =
                CanvasAsset("asset-file", "shared.txt", "text/plain", 0, 0, canvasSha256(bytes), bytes.toList(), CanvasAssetKind.FILE)
            val document = fileDocument(asset, bytes.size)
            val executor = BackgroundExecutor(Dispatchers.Default, reportError = {})
            try {
                val database = open(path)
                try {
                    CanvasAssetRepository(database.canvasAssetDao(), executor).storeReceived(asset).getOrThrow()
                    CanvasStorageRepository(database.canvasSavedWorkDao(), executor) { 1_000 }
                        .save(
                            CanvasSavedWork(
                                "saved",
                                "Our document",
                                CanvasSavedWorkKind.DRAFT,
                                "owner",
                                listOf(Participant("owner", "Ved")),
                                CanvasDocumentCodec.encode(document),
                                100,
                                100,
                            ),
                        ).getOrThrow()
                } finally {
                    database.close()
                }
                val reopened = open(path)
                try {
                    val works = CanvasStorageRepository(reopened.canvasSavedWorkDao(), executor) { 2_000 }
                    val assets = CanvasAssetRepository(reopened.canvasAssetDao(), executor)
                    val saved = assertNotNull(works.get("saved").getOrThrow())
                    assertEquals(document, CanvasDocumentCodec.decode(saved.documentJson))
                    assertEquals(listOf(asset.id), saved.assetIds)
                    assertEquals(
                        1,
                        works
                            .observeSaved()
                            .first()
                            .single()
                            .elementCount,
                    )
                    assertEquals(asset, assets.get(asset.id).getOrThrow())
                    works.remove("saved").getOrThrow()
                    assertNull(works.get("saved").getOrThrow())
                    assertNotNull(
                        assets.get(asset.id).getOrThrow(),
                        "Removing one work must not delete an asset another work may reference.",
                    )
                } finally {
                    reopened.close()
                }
            } finally {
                directory.toFile().deleteRecursively()
            }
        }

    private fun fileDocument(
        asset: CanvasAsset,
        byteCount: Int,
    ): CanvasDocument =
        CanvasDocument(
            "document",
            revision = 1,
            elements =
                listOf(
                    CanvasElement(
                        "file-card",
                        "owner",
                        CanvasBounds(0.0, 0.0, 320.0, 160.0),
                        CanvasContent.FileCard(asset.id, asset.name, asset.mimeType, byteCount.toLong()),
                    ),
                ),
        )

    private fun open(path: Path): AppDatabase =
        Room
            .databaseBuilder<AppDatabase>(name = path.toString())
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
}
