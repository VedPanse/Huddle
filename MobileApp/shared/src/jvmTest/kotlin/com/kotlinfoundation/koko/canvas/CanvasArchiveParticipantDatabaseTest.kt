package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.SavedWorkLimits
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CanvasArchiveParticipantDatabaseTest {
    @Test
    fun `a new repository retains former collaborators and group lookup while current names take precedence`() =
        runTest {
            withArchiveHistoryDatabase {
                storage.save(archiveHistoryWork()).getOrThrow()
                reopen()
                val current = listOf(Participant("active", "Current active name"), Participant("owner", "Current owner name"))
                val latest = archiveHistoryDocument(revision = 2)
                storage.save(archiveHistoryWork(latest, current)).getOrThrow()
                reopen()

                val saved = assertNotNull(storage.get(latest.id).getOrThrow())
                val expected = current + Participant("former", "Former collaborator")
                assertEquals(expected, saved.participants)
                assertEquals(latest, CanvasDocumentCodec.decode(saved.documentJson))
                assertEquals(CanvasDocumentCodec.encode(latest), saved.documentJson)
                assertEquals(100L, saved.startedAtEpochMillis)
                val formerGroup =
                    storage
                        .groupPage(setOf("owner", "former"))
                        .getOrThrow()
                        .works
                        .single()
                assertEquals(latest.id, formerGroup.id)
                assertEquals(expected, formerGroup.participants)
            }
        }

    @Test
    fun `private drafts replace their roster and promoting a draft cannot invent accepted coauthors`() =
        runTest {
            withArchiveHistoryDatabase {
                storage.save(archiveHistoryWork(kind = CanvasSavedWorkKind.DRAFT)).getOrThrow()
                reopen()
                val current = listOf(Participant("owner", "Current owner name"))
                val draft = archiveHistoryWork(archiveHistoryDocument(2), current, CanvasSavedWorkKind.DRAFT)
                storage.save(draft).getOrThrow()
                assertEquals(current, assertNotNull(storage.get(draft.id).getOrThrow()).participants)
                assertTrue(
                    storage
                        .groupPage(setOf("owner", "former"))
                        .getOrThrow()
                        .works
                        .isEmpty(),
                )
                storage.save(archiveHistoryWork(archiveHistoryDocument(3), current)).getOrThrow()
                assertEquals(current, assertNotNull(storage.get(draft.id).getOrThrow()).participants)
                assertTrue(
                    storage
                        .groupPage(setOf("owner", "former"))
                        .getOrThrow()
                        .works
                        .isEmpty(),
                )
            }
        }

    @Test
    fun `historical membership stays bounded with current participants first and no duplicate stable IDs`() =
        runTest {
            withArchiveHistoryDatabase {
                val previous =
                    listOf(Participant("owner", "Earlier owner")) +
                        (1 until SavedWorkLimits.MAX_PARTICIPANTS).map { Participant("former-$it", "Former $it") }
                storage.save(archiveHistoryWork(participants = previous)).getOrThrow()
                reopen()
                val current =
                    listOf(
                        Participant("new-one", "New one"),
                        Participant("owner", "Current owner"),
                        Participant("new-two", "New two"),
                    )
                storage.save(archiveHistoryWork(archiveHistoryDocument(2), current)).getOrThrow()
                val saved = assertNotNull(storage.get("accepted-archive").getOrThrow())
                val expected = (current + previous.filterNot { it.id == "owner" }).take(SavedWorkLimits.MAX_PARTICIPANTS)
                assertEquals(expected, saved.participants)
                assertEquals(SavedWorkLimits.MAX_PARTICIPANTS, saved.participants.size)
                assertEquals(
                    saved.participants.size,
                    saved.participants
                        .map { it.id }
                        .distinct()
                        .size,
                )
            }
        }

    @Test
    fun `retaining history never relaxes owner kind or accepted revision guards`() =
        runTest {
            withArchiveHistoryDatabase {
                val original = archiveHistoryWork(archiveHistoryDocument(2))
                storage.save(original).getOrThrow()
                val before = assertNotNull(storage.get(original.id).getOrThrow())
                val newer = archiveHistoryWork(archiveHistoryDocument(3), listOf(Participant("owner", "Current owner")))
                assertTrue(storage.save(newer.copy(ownerId = "wrong-owner")).isFailure)
                assertTrue(storage.save(newer.copy(kind = CanvasSavedWorkKind.DRAFT)).isFailure)
                storage.save(archiveHistoryWork(archiveHistoryDocument(1), listOf(Participant("owner", "Stale owner name")))).getOrThrow()
                assertEquals(before, storage.get(original.id).getOrThrow())
            }
        }
}
