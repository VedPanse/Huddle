package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.AppDatabase
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.presentation.canvas.CanvasRecoveryDrafts
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPhotoPreview
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasRecoveryDraftsTest {
    @Test
    fun `completed intents retain canonical object order frozen accepted base and original counters`() =
        runTest {
            withBranchDatabase { database, branches, _ ->
                val first = mergeTestElement("first", "First").copy(zIndex = 20)
                val second = mergeTestElement("second", "Second").copy(zIndex = -20)
                val third = mergeTestElement("third", "Third").copy(zIndex = 0)
                val base = mergeTestBase(first, second, third).copy(generation = 2)
                val firstChanged = first.copy(version = 4, content = CanvasContent.Note("Private first"))
                val thirdChanged = third.copy(version = 4, content = CanvasContent.Note("Private third"))
                val freshZ = mergeTestElement("fresh-z", "First added", "owner").copy(zIndex = -30)
                val freshA = mergeTestElement("fresh-a", "Second added", "owner").copy(zIndex = -40)
                val optimistic =
                    linkedMapOf(
                        "third" to thirdChanged,
                        "second" to null,
                        "first" to firstChanged,
                        "fresh-z" to freshZ,
                        "fresh-a" to freshA,
                    )
                val state =
                    CanvasWorkspaceUiState(
                        shared = CanvasWorkspaceSharedState(document = base, userId = "owner"),
                        optimistic = optimistic,
                    )
                val storage = recoveryStorage(database)
                val recovery = CanvasRecoveryDrafts(branches, storage)
                val saved = assertNotNull(recovery.preserve(state, base.id, "host", lineageParticipants()))
                val privateDocument = CanvasDocumentCodec.decode(saved.documentJson)
                assertEquals(listOf("first", "third", "fresh-z", "fresh-a"), privateDocument.elements.map { it.id })
                assertEquals(listOf(firstChanged, thirdChanged, freshZ, freshA), privateDocument.elements)
                assertEquals(base.revision, privateDocument.revision)
                assertEquals(base.generation, privateDocument.generation)
                assertEquals("Recovered local edits", saved.title)
                val branch = assertNotNull(branches.get(saved.id, "owner").getOrThrow())
                assertEquals(CanvasDocumentCodec.encode(base), branch.baseDocumentJson)
                assertEquals(lineageDigest(base), branch.baseSha256)
                assertEquals(base.id, branch.sourceDocumentId)
                assertEquals(saved, storage.get(saved.id).getOrThrow())
            }
        }

    @Test
    fun `a native read-only recovery fence retains completed edits without photo drafts ink or private clues`() =
        runTest {
            withBranchDatabase { database, branches, _ ->
                val photo = mergeTestElement("photo", "Unused").copy(content = CanvasContent.Photo("photo-asset"))
                val note = mergeTestElement("note", "Accepted")
                val base = mergeTestBase(photo, note)
                val adjustments = CanvasPhotoAdjustments(brightness = 0.8)
                val preview = CanvasPhotoPreview(photo, photo, base.id, base.generation, "owner", adjustments)
                val shared =
                    CanvasWorkspaceSharedState(
                        document = base,
                        userId = "owner",
                        readOnly = true,
                        games = listOf(CanvasGameUiState("game", secretWord = "private-word-never-saved")),
                        previews = listOf(mergeTestElement("remote-ink-preview", "Transient")),
                    )
                val state =
                    CanvasWorkspaceUiState(
                        shared = shared,
                        draft = mergeTestElement("unfinished-local-ink", "Unfinished"),
                        photoPreview = preview,
                        guess = "private-word-never-saved",
                        optimistic = mapOf(note.id to note.copy(content = CanvasContent.Note("Completed offline note"))),
                    )
                val recovery = CanvasRecoveryDrafts(branches, recoveryStorage(database))
                val saved = assertNotNull(recovery.preserve(state, base.id, "host", lineageParticipants()))
                val local = CanvasDocumentCodec.decode(saved.documentJson)
                assertEquals(listOf("photo", "note"), local.elements.map { it.id })
                assertEquals(photo, local.elements.first())
                assertTrue("private-word-never-saved" !in saved.documentJson)
                assertTrue(saved.replayJson.isEmpty())
            }
        }

    @Test
    fun `empty work replay and focused games never create preservation rows`() =
        runTest {
            withBranchDatabase { database, branches, _ ->
                val storage = recoveryStorage(database)
                val recovery = CanvasRecoveryDrafts(branches, storage)
                val state = recoveryDraftState()
                val empty = state.copy(optimistic = emptyMap())
                val replay = state.copy(replayIndex = 0)
                val focused = state.copy(activeGameId = "game")
                val activityId = state.shared.document.id
                assertNull(recovery.preserve(empty, activityId, "host", lineageParticipants()))
                assertNull(recovery.preserve(replay, activityId, "host", lineageParticipants()))
                assertNull(recovery.preserve(focused, activityId, "host", lineageParticipants()))
                assertTrue(storage.observeSaved().first().isEmpty())
            }
        }

    @Test
    fun `failed transactions can retry and repeated completed preservation queries existing rows without a duplicate`() =
        runTest {
            val driver = BranchRecordingDriver()
            withBranchDatabase(driver) { database, branches, path ->
                val storage = recoveryStorage(database)
                val recovery = CanvasRecoveryDrafts(branches, storage)
                val state = recoveryDraftState()
                database.canvasBranchDao().pendingCount(state.shared.document.id, "owner")
                val rejectBranch =
                    """
                    CREATE TRIGGER reject_recovery_branch BEFORE INSERT ON canvas_branch
                    BEGIN SELECT RAISE(ABORT, 'Injected recovery-copy failure'); END
                    """.trimIndent()
                branchExecute(path, rejectBranch)
                val failed = runCatching { recovery.preserve(state, state.shared.document.id, "host", lineageParticipants()) }
                assertTrue(failed.isFailure)
                assertTrue(storage.observeSaved().first().isEmpty())
                branchExecute(path, "DROP TRIGGER reject_recovery_branch")
                val recovered = assertNotNull(recovery.preserve(state, state.shared.document.id, "host", lineageParticipants()))
                driver.executions.clear()
                assertEquals(recovered, recovery.preserve(state, state.shared.document.id, "host", lineageParticipants()))
                val retrySql = driver.executions.toList()
                assertTrue(retrySql.any { "FROM canvas_branch WHERE id" in it })
                assertTrue(retrySql.any { "FROM canvas_saved_work WHERE id" in it })
                val duplicateWrites = retrySql.filter { recoveryTableWrite.containsMatchIn(it) }
                assertTrue(duplicateWrites.isEmpty(), "A retry rewrote saved recovery work: $duplicateWrites")
                assertEquals(listOf(recovered.id), storage.observeSaved().first().map { it.id })
            }
        }

    @Test
    fun `foreign contexts and over-budget optimistic unions fail before a saved copy can be published`() =
        runTest {
            withBranchDatabase { database, branches, _ ->
                val storage = recoveryStorage(database)
                val recovery = CanvasRecoveryDrafts(branches, storage)
                val state = recoveryDraftState()
                assertFailsWith<IllegalArgumentException> { recovery.preserve(state, "foreign-activity", "host", lineageParticipants()) }
                assertFailsWith<IllegalArgumentException> {
                    recovery.preserve(state, state.shared.document.id, "outsider", lineageParticipants())
                }
                assertFailsWith<IllegalArgumentException> {
                    val foreign = state.copy(shared = state.shared.copy(userId = "other"))
                    recovery.preserve(foreign, state.shared.document.id, "host", lineageParticipants())
                }
                val elements = List(CanvasLimits.MAX_ELEMENTS) { mergeTestElement("object-$it", "Accepted") }
                val full = state.shared.document.copy(elements = elements)
                val overflow =
                    state.copy(
                        shared = state.shared.copy(document = full),
                        optimistic = mapOf("fresh" to mergeTestElement("fresh", "New")),
                    )
                assertFailsWith<IllegalArgumentException> { recovery.preserve(overflow, full.id, "host", lineageParticipants()) }
                assertTrue(storage.observeSaved().first().isEmpty())
            }
        }

    @Test
    fun `a disconnected original host is recovered from captured admitted people or the owned accepted archive`() =
        runTest {
            for (useArchive in listOf(false, true)) {
                withBranchDatabase { database, branches, _ ->
                    val storage = recoveryStorage(database)
                    val initial = recoveryDraftState()
                    val owner = lineageParticipants().first()
                    val shared =
                        initial.shared.copy(
                            readOnly = true,
                            people = if (useArchive) emptyList() else listOf(CanvasPersonUiState("host", "Known original host")),
                        )
                    val state = initial.copy(shared = shared)
                    if (useArchive) storage.save(lineageArchive(state.shared.document)).getOrThrow()
                    val archiveBefore = storage.get(state.shared.document.id).getOrThrow()
                    val recovery = CanvasRecoveryDrafts(branches, storage)
                    val saved = assertNotNull(recovery.preserve(state, state.shared.document.id, "host", listOf(owner)))
                    assertTrue(saved.participants.any { it.id == "host" })
                    assertEquals(archiveBefore, storage.get(state.shared.document.id).getOrThrow())
                    val branch = assertNotNull(branches.get(saved.id, "owner").getOrThrow())
                    assertEquals(state.shared.document, CanvasDocumentCodec.decode(branch.baseDocumentJson))
                }
            }
        }

    @Test
    fun `a full historical roster retains the original host and local owner while admitting a new current participant`() =
        runTest {
            withBranchDatabase { database, branches, _ ->
                val storage = recoveryStorage(database)
                val initial = recoveryDraftState()
                val owner = Participant("owner", "Current local name")
                val newcomer = Participant("new-peer", "New participant")
                val history =
                    buildList {
                        add(Participant("owner", "Old local name"))
                        addAll(List(46) { Participant("former-$it", "Former $it") })
                        add(Participant("host", "Original host"))
                    }
                val archive = lineageArchive(initial.shared.document).copy(participants = history)
                storage.save(archive).getOrThrow()
                val archiveBefore = assertNotNull(storage.get(archive.id).getOrThrow())
                val shared =
                    initial.shared.copy(
                        readOnly = true,
                        people = listOf(CanvasPersonUiState(owner.id, owner.name), CanvasPersonUiState(newcomer.id, newcomer.name)),
                    )
                val state = initial.copy(shared = shared)
                val recovery = CanvasRecoveryDrafts(branches, storage)
                val saved = assertNotNull(recovery.preserve(state, initial.shared.document.id, "host", listOf(owner, newcomer)))
                assertEquals(48, saved.participants.size)
                assertEquals(listOf(owner, newcomer), saved.participants.take(2))
                assertEquals(Participant("host", "Original host"), saved.participants.single { it.id == "host" })
                assertTrue(saved.participants.none { it.id == "former-45" })
                assertEquals(archiveBefore, storage.get(archive.id).getOrThrow())
                assertEquals(history, archiveBefore.participants)
                val branch = assertNotNull(branches.get(saved.id, owner.id).getOrThrow())
                assertEquals(initial.shared.document, CanvasDocumentCodec.decode(branch.baseDocumentJson))
            }
        }
}

// Room's observer bookkeeping may write its own tables; only writes to the captured work/provenance violate retry idempotence.
private val recoveryTableWrite =
    Regex(
        """^\s*(?:INSERT(?:\s+OR\s+\w+)?\s+INTO|UPDATE|DELETE\s+FROM)\s+[`"]?(?:canvas_branch|canvas_saved_work)\b""",
        RegexOption.IGNORE_CASE,
    )

private fun recoveryStorage(database: AppDatabase): CanvasStorageRepository {
    val executor = BackgroundExecutor(Dispatchers.Default, reportError = {})
    return CanvasStorageRepository(database.canvasSavedWorkDao(), executor) { 2_000 }
}

private fun recoveryDraftState(): CanvasWorkspaceUiState {
    val note = mergeTestElement("note", "Accepted")
    val changed = note.copy(content = CanvasContent.Note("Completed private change"), version = note.version + 1)
    return CanvasWorkspaceUiState(
        shared = CanvasWorkspaceSharedState(document = mergeTestBase(note), userId = "owner"),
        optimistic = mapOf(note.id to changed),
    )
}
