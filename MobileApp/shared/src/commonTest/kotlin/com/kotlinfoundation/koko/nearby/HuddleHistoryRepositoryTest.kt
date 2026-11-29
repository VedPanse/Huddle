package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import com.kotlinfoundation.koko.data.source.local.dao.HuddleHistoryDao
import com.kotlinfoundation.koko.data.source.local.entity.HuddleHistoryEntity
import com.kotlinfoundation.koko.data.source.local.entity.HuddleHistorySummaryEntity
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HuddleHistoryRepositoryTest {
    @Test
    fun `canonical work survives preview sampling and stale checkpoints cannot restore cleared work`() =
        runTest {
            var now = 1_000L
            val dao = FakeHuddleHistoryDao()
            val repository =
                HuddleHistoryRepository(dao, BackgroundExecutor(StandardTestDispatcher(testScheduler), reportError = {})) { now }
            val people = listOf(Participant("alex", "Alex"), Participant("sam", "Sam"))
            val original =
                DrawingBoard(
                    revision = 30,
                    strokes =
                        List(30) { strokeIndex ->
                            DrawingStroke(
                                "stroke-$strokeIndex",
                                "alex",
                                0xffa9f4c5,
                                0.006f,
                                List(100) { point ->
                                    DrawingPoint(
                                        point / 99f,
                                        strokeIndex / 29f,
                                    )
                                },
                            )
                        },
                )
            repository.save("activity", people, original).getOrThrow()
            val full = assertNotNull(repository.get("activity").getOrThrow())
            assertEquals(original, full.board)
            val summary = repository.observeHistory().first().single()
            assertEquals(30, summary.strokeCount)
            assertEquals(24, summary.preview.strokes.size)
            assertEquals(
                original.strokes.first().id,
                summary.preview.strokes
                    .first()
                    .id,
            )
            assertEquals(
                original.strokes.last().id,
                summary.preview.strokes
                    .last()
                    .id,
            )
            summary.preview.strokes.forEach { preview ->
                val canonical = original.strokes.single { it.id == preview.id }
                assertTrue(preview.points.size <= 64)
                assertEquals(canonical.points.first(), preview.points.first())
                assertEquals(canonical.points.last(), preview.points.last())
            }
            now = 2_000
            val cleared = original.clear()
            repository.save("activity", listOf(people.first()), cleared).getOrThrow()
            val updated = assertNotNull(repository.get("activity").getOrThrow())
            assertEquals(cleared, updated.board)
            assertEquals(people, updated.participants)
            assertEquals(1_000L, updated.startedAtEpochMillis)
            assertEquals(2_000L, updated.updatedAtEpochMillis)
            now = 3_000
            repository.save("activity", people, original).getOrThrow()
            assertEquals(updated, repository.get("activity").getOrThrow())
            assertFalse(
                dao.rows.value
                    .getValue("activity")
                    .boardJson
                    .contains("resume_credential"),
            )
        }

    @Test
    fun `requested pages preserve all past activities and a backwards clock preserves dates`() =
        runTest {
            var now = 1_000L
            val dao = FakeHuddleHistoryDao()
            val repository =
                HuddleHistoryRepository(dao, BackgroundExecutor(StandardTestDispatcher(testScheduler), reportError = {})) { now }
            val people = listOf(Participant("alex", "Alex"), Participant("sam", "Sam"))
            repeat(101) { index ->
                now += 1
                repository.save("activity-$index", people, DrawingBoard()).getOrThrow()
            }
            assertEquals(101, dao.rows.value.size)
            assertNotNull(repository.get("activity-0").getOrThrow())
            assertEquals(20, repository.observeHistory().first().size)
            assertEquals(40, repository.observeHistory(40).first().size)
            val summaries = repository.observeHistory(101).first()
            assertEquals(101, summaries.size)
            assertEquals("activity-100", summaries.first().id)
            assertTrue(summaries.zipWithNext().all { (first, second) -> first.updatedAtEpochMillis >= second.updatedAtEpochMillis })
            val before = assertNotNull(repository.get("activity-100").getOrThrow())
            now = 500
            repository.save(before.id, people, DrawingBoard()).getOrThrow()
            assertEquals(before.updatedAtEpochMillis, repository.get(before.id).getOrThrow()?.updatedAtEpochMillis)
            assertTrue(repository.save("invalid", emptyList(), DrawingBoard()).isFailure)
            assertNull(repository.get("invalid").getOrThrow())
        }
}

internal class FakeHuddleHistoryDao : HuddleHistoryDao {
    val rows = MutableStateFlow<Map<String, HuddleHistoryEntity>>(emptyMap())
    var writeDelayMillis = 0L
    var writes = 0

    override suspend fun getById(id: String): HuddleHistoryEntity? = rows.value[id]

    override fun observeSummaries(limit: Int) =
        rows.map { entries ->
            entries.values
                .sortedWith(
                    compareByDescending<HuddleHistoryEntity> { it.updatedAtEpochMillis }.thenByDescending { it.id },
                ).take(limit)
                .map {
                    HuddleHistorySummaryEntity(
                        it.id,
                        it.title,
                        it.participantsJson,
                        it.previewJson,
                        it.strokeCount,
                        it.startedAtEpochMillis,
                        it.updatedAtEpochMillis,
                    )
                }
        }

    override suspend fun upsert(entity: HuddleHistoryEntity) {
        delay(writeDelayMillis)
        writes += 1
        rows.update { it + (entity.id to entity) }
    }
}
