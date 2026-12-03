package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasAssetDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkSummaryEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasStorageRepositoryTest {
    @Test
    fun `canonical checkpoints reject stale saves and pages and forks preserve original work`() =
        runTest {
            var now = 1000L
            val dao = MemoryCanvasWorkDao()
            val repository =
                CanvasStorageRepository(dao, BackgroundExecutor(StandardTestDispatcher(testScheduler), reportError = {})) { now }
            repository.save(work("original", 2)).getOrThrow()
            val saved = assertNotNull(repository.get("original").getOrThrow())
            now = 2000
            repository.save(work("original", 1).copy(title = "stale")).getOrThrow()
            assertEquals(saved, repository.get("original").getOrThrow())
            val fork = repository.fork("original", "fork", "My copy").getOrThrow()
            assertEquals(CanvasSavedWorkKind.DRAFT, fork.kind)
            assertEquals("fork", CanvasDocumentCodec.decode(fork.documentJson).id)
            assertEquals(saved, repository.get("original").getOrThrow())
            repeat(25) { index ->
                now++
                repository.save(work("draft-$index", 0)).getOrThrow()
            }
            assertEquals(20, repository.observeSaved().first().size)
            assertEquals(27, repository.observeSaved(40).first().size)
            repository.remove("fork").getOrThrow()
            assertNull(repository.get("fork").getOrThrow())
            assertNotNull(repository.get("original").getOrThrow())
            assertFalse(saved.documentJson.contains("resume_credential"))
            assertTrue(repository.save(work("invalid", 0).copy(documentJson = "not JSON")).isFailure)
            assertNull(repository.get("invalid").getOrThrow())
        }

    @Test
    fun `asset writes copy caller bytes and reject mismatched digests before storage`() =
        runTest {
            val dao = MemoryCanvasAssetDao()
            val repository = CanvasAssetRepository(dao, BackgroundExecutor(StandardTestDispatcher(testScheduler), reportError = {}))
            val bytes = "public file".encodeToByteArray().toMutableList()
            val asset =
                CanvasAsset("asset", "readme.txt", "text/plain", 0, 0, canvasSha256(bytes.toByteArray()), bytes, CanvasAssetKind.FILE)
            repository.storeReceived(asset).getOrThrow()
            bytes[0] = 0
            assertEquals(
                "public file",
                repository
                    .get("asset")
                    .getOrThrow()!!
                    .bytes
                    .toByteArray()
                    .decodeToString(),
            )
            assertTrue(repository.storeReceived(asset.copy(id = "invalid", sha256 = "0".repeat(64))).isFailure)
            assertNull(dao.getById("invalid"))
            assertEquals(1, dao.rows.size)
        }

    private fun work(
        id: String,
        revision: Long,
    ) = CanvasSavedWork(
        id,
        "A canvas",
        CanvasSavedWorkKind.HUDDLE,
        "owner",
        listOf(Participant("owner", "Ved")),
        CanvasDocumentCodec.encode(CanvasDocument(id, revision)),
        100,
        100,
    )
}

private class MemoryCanvasWorkDao : CanvasSavedWorkDao {
    private val rows = MutableStateFlow<Map<String, CanvasSavedWorkEntity>>(emptyMap())

    override suspend fun getById(id: String) = rows.value[id]

    override fun observeSummaries(limit: Int) =
        rows.map { entries ->
            entries.values.sortedByDescending { it.updatedAtEpochMillis }.take(limit).map {
                CanvasSavedWorkSummaryEntity(
                    it.id,
                    it.title,
                    it.kind,
                    it.ownerId,
                    it.participantsJson,
                    it.elementCount,
                    it.startedAtEpochMillis,
                    it.updatedAtEpochMillis,
                )
            }
        }

    override suspend fun upsert(entity: CanvasSavedWorkEntity) {
        rows.value = rows.value + (entity.id to entity)
    }

    override suspend fun groupSummaries(
        participantIds: List<String>,
        participantCount: Int,
        beforeUpdatedAt: Long?,
        beforeId: String?,
        limit: Int,
    ): List<CanvasSavedWorkSummaryEntity> =
        rows.value.values
            .filter { row ->
                val people = row.toModel().participants
                val matchesPeople =
                    row.kind == CanvasSavedWorkKind.HUDDLE.name && people.size == participantCount &&
                        people.map { it.id }.toSet() == participantIds.toSet()
                if (matchesPeople) {
                    val matchesCursor =
                        beforeUpdatedAt == null || row.updatedAtEpochMillis < beforeUpdatedAt ||
                            (row.updatedAtEpochMillis == beforeUpdatedAt && row.id < requireNotNull(beforeId))
                    matchesCursor
                } else {
                    false
                }
            }.sortedWith(compareByDescending<CanvasSavedWorkEntity> { it.updatedAtEpochMillis }.thenByDescending { it.id })
            .take(limit)
            .map { row ->
                CanvasSavedWorkSummaryEntity(
                    row.id,
                    row.title,
                    row.kind,
                    row.ownerId,
                    row.participantsJson,
                    row.elementCount,
                    row.startedAtEpochMillis,
                    row.updatedAtEpochMillis,
                    row.previewJson,
                )
            }

    override suspend fun deleteById(id: String) {
        rows.value = rows.value - id
    }
}

private class MemoryCanvasAssetDao : CanvasAssetDao {
    val rows = mutableMapOf<String, CanvasAssetEntity>()

    override suspend fun exists(id: String): Boolean = id in rows

    override suspend fun getById(id: String) = rows[id]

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
