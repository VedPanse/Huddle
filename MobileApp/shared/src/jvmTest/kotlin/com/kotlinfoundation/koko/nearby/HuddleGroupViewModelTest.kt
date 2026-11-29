package com.kotlinfoundation.koko.nearby

import androidx.lifecycle.ViewModelStore
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.data.source.local.entity.PeerProfileEntity
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiEvent
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real Huddle owners, editor, storage and three consent-gated native repository peers. */
@OptIn(ExperimentalCoroutinesApi::class)
class HuddleGroupViewModelTest {
    @Test
    fun `invited subset restarts a larger earlier board while accepted guests wait for the host choice`() =
        runTest {
            withGroup { fixture ->
                val before = fixture.storage.get("yesterday").getOrThrow()
                assertWaitingBeforeBoardChoice(fixture)

                fixture.viewModel.onUiEvent(HuddleUiEvent.CreateHuddle)
                runCurrent()
                assertEquals(HuddleStage.GROUP, fixture.viewModel.uiState.value.stage)
                assertEquals(
                    listOf("yesterday"),
                    fixture.viewModel.uiState.value.group.history
                        .map { it.id },
                )
                assertEquals(HuddleStage.ROOM, fixture.alexViewModel.uiState.value.stage)
                fixture.viewModel.onUiEvent(HuddleUiEvent.Group(HuddleGroupUiEvent.Restart("yesterday")))
                settle()
                val liveId = fixture.self.repository.canvasState.value.document.id
                assertNotEquals("yesterday", liveId)
                assertEquals(HuddleStage.CANVAS, fixture.viewModel.uiState.value.stage)
                assertEquals(HuddleStage.CANVAS, fixture.alexViewModel.uiState.value.stage)
                assertEquals(2, fixture.network.invites().size)
                assertEquals("Yesterday's ideas", noteText(fixture.alex.repository.canvasState.value.document))
                assertEquals(
                    "former",
                    fixture.self.repository.canvasState.value.document.elements
                        .single()
                        .authorId,
                )
                assertEquals(HuddleStage.NEARBY, fixture.miaViewModel.uiState.value.stage)
                assertTrue(
                    fixture.mia.repository.canvasState.value.document.elements
                        .isEmpty(),
                )
                accept(fixture.mia, fixture.miaViewModel)
                assertEquals(HuddleStage.CANVAS, fixture.miaViewModel.uiState.value.stage)
                assertEquals("Yesterday's ideas", noteText(fixture.mia.repository.canvasState.value.document))
                addNote(fixture.viewModel, "Today's addition")
                runCurrent()
                advanceTimeBy(500)
                runCurrent()
                assertEquals(before, fixture.storage.get("yesterday").getOrThrow())
                val group = setOf(fixture.self.id, fixture.alex.id, fixture.mia.id)
                val saved =
                    fixture.storage
                        .groupPage(group)
                        .getOrThrow()
                        .works
                assertEquals(setOf("yesterday", liveId), saved.map { it.id }.toSet())
                assertEquals(2, saved.first { it.id == liveId }.elementCount)
                assertEquals(
                    group,
                    fixture.storage
                        .get(liveId)
                        .getOrThrow()!!
                        .participants
                        .map { it.id }
                        .toSet(),
                )
            }
        }

    @Test
    fun `wrong-group restart leaves invitees waiting and New huddle reuses their accepted studio`() =
        runTest {
            withGroup { fixture ->
                val old = fixture.storage.get("yesterday").getOrThrow()!!
                fixture.storage
                    .save(
                        old.copy(
                            id = "other-group",
                            participants = listOf(Participant(fixture.self.id, "Ved"), Participant("stranger", "Other")),
                            documentJson = CanvasDocumentCodec.encode(CanvasDocument("other-group")),
                        ),
                    ).getOrThrow()
                inviteGroup(fixture)
                accept(fixture.alex, fixture.alexViewModel)
                fixture.viewModel.onUiEvent(HuddleUiEvent.CreateHuddle)
                runCurrent()
                fixture.viewModel.onUiEvent(HuddleUiEvent.Group(HuddleGroupUiEvent.Restart("other-group")))
                runCurrent()
                assertEquals(2, fixture.network.invites().size)
                assertEquals(HuddleStage.GROUP, fixture.viewModel.uiState.value.stage)
                assertEquals(HuddleStage.ROOM, fixture.alexViewModel.uiState.value.stage)
                assertTrue(
                    fixture.viewModel.uiState.value.group.error
                        .orEmpty()
                        .isNotBlank(),
                )
                assertTrue(fixture.network.packets.none { it.message is CanvasWireMessage })
                fixture.viewModel.onUiEvent(HuddleUiEvent.Group(HuddleGroupUiEvent.StartNew))
                settle()
                assertEquals(HuddleStage.CANVAS, fixture.viewModel.uiState.value.stage)
                assertEquals(HuddleStage.CANVAS, fixture.alexViewModel.uiState.value.stage)
                assertTrue(
                    fixture.self.repository.canvasState.value.document.elements
                        .isEmpty(),
                )
                assertTrue(
                    fixture.alex.repository.canvasState.value.document.elements
                        .isEmpty(),
                )
                assertEquals(2, fixture.network.invites().size)
                assertEquals(old, fixture.storage.get("yesterday").getOrThrow())
            }
        }

    @Test
    fun `swapping inviter and invitee preserves the waiting and canvas flow`() =
        runTest {
            withGroup { fixture ->
                fixture.alexViewModel.onUiEvent(HuddleUiEvent.PeerSelected(fixture.self.endpoint))
                runCurrent()
                assertEquals(1, fixture.network.invites().size)
                assertNotNull(fixture.self.repository.peopleState.value.invitation)
                assertEquals(HuddleStage.NEARBY, fixture.alexViewModel.uiState.value.stage)
                accept(fixture.self, fixture.viewModel)
                assertEquals(HuddleStage.ROOM, fixture.viewModel.uiState.value.stage)
                assertEquals(HuddleStage.NEARBY, fixture.alexViewModel.uiState.value.stage)
                assertNull(fixture.mia.repository.peopleState.value.invitation)
                fixture.alexViewModel.onUiEvent(HuddleUiEvent.CreateHuddle)
                runCurrent()
                assertEquals(HuddleStage.GROUP, fixture.alexViewModel.uiState.value.stage)
                assertEquals(HuddleStage.ROOM, fixture.viewModel.uiState.value.stage)
                fixture.alexViewModel.onUiEvent(HuddleUiEvent.Group(HuddleGroupUiEvent.StartNew))
                settle()
                assertEquals(HuddleStage.CANVAS, fixture.alexViewModel.uiState.value.stage)
                assertEquals(HuddleStage.CANVAS, fixture.viewModel.uiState.value.stage)
                assertEquals(1, fixture.network.invites().size)
                addNote(fixture.alexViewModel, "The other person is hosting")
                settle()
                assertEquals("The other person is hosting", noteText(fixture.self.repository.canvasState.value.document))
            }
        }

    @Test
    fun `cancelling the waiting studio clears invitations without archiving an unopened board`() =
        runTest {
            withGroup { fixture ->
                inviteGroup(fixture)
                accept(fixture.alex, fixture.alexViewModel)
                fixture.viewModel.onUiEvent(HuddleUiEvent.Leave)
                settle()
                assertEquals(HuddleStage.NEARBY, fixture.viewModel.uiState.value.stage)
                assertEquals(HuddleStage.NEARBY, fixture.alexViewModel.uiState.value.stage)
                assertNull(fixture.self.repository.peopleState.value.activity)
                assertNull(fixture.alex.repository.peopleState.value.activity)
                assertNull(fixture.mia.repository.peopleState.value.invitation)
                advanceTimeBy(500)
                runCurrent()
                val group = setOf(fixture.self.id, fixture.alex.id, fixture.mia.id)
                assertEquals(
                    listOf("yesterday"),
                    fixture.storage
                        .groupPage(group)
                        .getOrThrow()
                        .works
                        .map { it.id },
                )
            }
        }

    @Test
    fun `leaving during pre-invitation flush prevents its stale continuation from creating a studio`() =
        runTest {
            withGroup { fixture ->
                fixture.viewModel.onUiEvent(HuddleUiEvent.NewPrivateCanvas)
                runCurrent()
                addNote(fixture.viewModel, "Keep this private draft")
                runCurrent()
                val draftId = fixture.viewModel.uiState.value.workspace.document.id
                fixture.viewModel.onUiEvent(HuddleUiEvent.OpenNearby)
                runCurrent()
                val pause = WritePause()
                fixture.workDao.nextWrite = pause
                try {
                    fixture.viewModel.onUiEvent(HuddleUiEvent.PeerSelected(fixture.alex.endpoint))
                    runCurrent()
                    assertTrue(pause.entered.isCompleted, "The invitation must actually be suspended in durable flush.")
                    assertTrue(fixture.network.invites().isEmpty())
                    fixture.viewModel.onUiEvent(HuddleUiEvent.Leave)
                    runCurrent()
                } finally {
                    pause.release.complete(Unit)
                }
                settle()
                assertTrue(fixture.network.invites().isEmpty())
                assertNull(fixture.self.repository.peopleState.value.activity)
                assertNull(fixture.alex.repository.peopleState.value.invitation)
                assertEquals(HuddleStage.NEARBY, fixture.viewModel.uiState.value.stage)
                val draft = assertNotNull(fixture.storage.get(draftId).getOrThrow())
                assertEquals("Keep this private draft", noteText(CanvasDocumentCodec.decode(draft.documentJson)))
                fixture.viewModel.onUiEvent(HuddleUiEvent.NewPrivateCanvas)
                runCurrent()
                assertTrue(fixture.viewModel.uiState.value.isPrivateCanvas)
                assertEquals(HuddleStage.CANVAS, fixture.viewModel.uiState.value.stage)
                assertTrue(fixture.network.invites().isEmpty())
            }
        }

    @Test
    fun `closing during restored photo loading does not archive a ready but unopened studio`() =
        runTest {
            withGroup { fixture ->
                val before = addSavedPhoto(fixture)
                inviteGroup(fixture)
                accept(fixture.alex, fixture.alexViewModel)
                fixture.viewModel.onUiEvent(HuddleUiEvent.CreateHuddle)
                runCurrent()
                val activityId = assertNotNull(fixture.self.repository.peopleState.value.activity).id
                val reading = CompletableDeferred<Unit>()
                val resume = CompletableDeferred<Unit>()
                fixture.self.assetDao.beforeRead = { id ->
                    if (id == "closing-photo") {
                        reading.complete(Unit)
                        resume.await()
                    }
                }
                try {
                    fixture.viewModel.onUiEvent(HuddleUiEvent.Group(HuddleGroupUiEvent.Restart("yesterday")))
                    runCurrent()
                    assertTrue(reading.isCompleted, "The seeded canvas must be suspended while loading its restored photo.")
                    val live = fixture.self.repository.canvasState.value
                    assertTrue(live.ready)
                    assertEquals(activityId, live.document.id)
                    assertEquals(2, live.document.elements.size)
                    assertEquals(
                        NearbyActivityPhase.WAITING,
                        fixture.self.repository.peopleState.value.activity
                            ?.phase,
                    )
                    assertEquals(HuddleStage.GROUP, fixture.viewModel.uiState.value.stage)
                    assertEquals(HuddleStage.ROOM, fixture.alexViewModel.uiState.value.stage)
                    assertTrue(fixture.network.packets.none { it.message is CanvasWireMessage })
                    fixture.store.clear()
                } finally {
                    fixture.self.assetDao.beforeRead = {}
                    resume.complete(Unit)
                }
                settle()
                advanceTimeBy(500)
                runCurrent()
                assertNull(fixture.storage.get(activityId).getOrThrow())
                assertEquals(before, fixture.storage.get("yesterday").getOrThrow())
            }
        }

    private suspend fun addSavedPhoto(fixture: Fixture): CanvasSavedWork {
        val bytes = jpegHeader(100, 100)
        val asset = CanvasAsset("closing-photo", "photo.jpg", "image/jpeg", 100, 100, canvasSha256(bytes.toByteArray()), bytes)
        fixture.self.assets
            .storeReceived(asset)
            .getOrThrow()
        val saved = assertNotNull(fixture.storage.get("yesterday").getOrThrow())
        val document = CanvasDocumentCodec.decode(saved.documentJson)
        val photo = CanvasElement("old-photo", "former", CanvasBounds(0.0, 0.0, 100.0, 100.0), CanvasContent.Photo(asset.id))
        val restored = document.copy(revision = document.revision + 1, elements = document.elements + photo)
        fixture.storage.save(saved.copy(documentJson = CanvasDocumentCodec.encode(restored))).getOrThrow()
        return assertNotNull(fixture.storage.get(saved.id).getOrThrow())
    }

    private suspend fun TestScope.assertWaitingBeforeBoardChoice(fixture: Fixture) {
        inviteGroup(fixture)
        assertEquals(2, fixture.network.invites().size)
        assertNotNull(fixture.alex.repository.peopleState.value.invitation)
        assertNotNull(fixture.mia.repository.peopleState.value.invitation)
        assertEquals(HuddleStage.NEARBY, fixture.viewModel.uiState.value.stage)
        accept(fixture.alex, fixture.alexViewModel)
        assertEquals(HuddleStage.ROOM, fixture.alexViewModel.uiState.value.stage)
        assertEquals(HuddleStage.NEARBY, fixture.viewModel.uiState.value.stage)
        fixture.alexViewModel.onUiEvent(HuddleUiEvent.OpenCanvas)
        fixture.viewModel.onUiEvent(HuddleUiEvent.OpenCanvas)
        runCurrent()
        assertEquals(HuddleStage.ROOM, fixture.alexViewModel.uiState.value.stage)
        assertEquals(HuddleStage.NEARBY, fixture.viewModel.uiState.value.stage)
        assertTrue(fixture.network.packets.none { it.message is CanvasWireMessage })
    }

    private suspend fun TestScope.accept(
        node: GroupNearbyFixture.Node,
        viewModel: HuddleViewModel,
    ) {
        val invitation = assertNotNull(node.repository.peopleState.value.invitation)
        viewModel.onUiEvent(HuddleUiEvent.PeerInvitationAccepted(invitation.id))
        settle()
    }

    private fun TestScope.inviteGroup(fixture: Fixture) {
        fixture.viewModel.onUiEvent(HuddleUiEvent.PeerSelected(fixture.alex.endpoint))
        fixture.viewModel.onUiEvent(HuddleUiEvent.PeerSelected(fixture.mia.endpoint))
        runCurrent()
    }

    private fun addNote(
        viewModel: HuddleViewModel,
        text: String,
    ) {
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.Add(CanvasAddKind.NOTE)))
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.EditorTextChanged(text)))
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.SaveEditor))
    }

    private fun TestScope.settle() {
        runCurrent()
        advanceTimeBy(20)
        runCurrent()
    }

    private suspend fun TestScope.withGroup(block: suspend TestScope.(Fixture) -> Unit) {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val network = GroupNearbyFixture(dispatcher)
        val self = network.node("mac-today", profile("self", "Ved"))
        val alex = network.node("alex-new-endpoint", profile("alex", "Alex renamed"))
        val mia = network.node("mia-new-endpoint", profile("mia", "Mia renamed"))
        val executor = BackgroundExecutor(dispatcher, reportError = {})
        val workDao = PausableCanvasWorkDao()
        val storage = CanvasStorageRepository(workDao, executor)
        val store = ViewModelStore()
        try {
            storage.save(savedGroup(self.id, alex.id, mia.id)).getOrThrow()
            val viewModel = HuddleViewModel(self.repository, ProfilePhotoLoader(executor), storage = storage, assets = self.assets)
            val alexViewModel = HuddleViewModel(alex.repository, ProfilePhotoLoader(executor), assets = alex.assets)
            val miaViewModel = HuddleViewModel(mia.repository, ProfilePhotoLoader(executor), assets = mia.assets)
            store.put("self", viewModel)
            store.put("alex", alexViewModel)
            store.put("mia", miaViewModel)
            runCurrent()
            listOf(self, alex, mia).forEach { it.discover() }
            runCurrent()
            block(Fixture(network, self, alex, mia, storage, workDao, viewModel, alexViewModel, miaViewModel, store))
        } finally {
            store.clear()
            runCurrent()
            network.close()
            Dispatchers.resetMain()
        }
    }

    private fun savedGroup(
        owner: String,
        alex: String,
        mia: String,
    ) = CanvasSavedWork(
        id = "yesterday",
        title = "Yesterday's studio",
        kind = CanvasSavedWorkKind.HUDDLE,
        ownerId = owner,
        participants =
            listOf(
                Participant(owner, "Old name"),
                Participant(alex, "Alex"),
                Participant(mia, "Mia"),
                Participant("former", "Former guest"),
            ),
        documentJson = CanvasDocumentCodec.encode(savedGroupDocument()),
        startedAtEpochMillis = 0,
        updatedAtEpochMillis = 0,
    )

    private fun savedGroupDocument(): CanvasDocument =
        CanvasDocument(
            id = "yesterday",
            elements =
                listOf(
                    CanvasElement(
                        id = "old-note",
                        authorId = "former",
                        bounds = CanvasBounds(0.0, 0.0, 240.0, 180.0),
                        content = CanvasContent.Note("Yesterday's ideas"),
                    ),
                ),
        )

    private fun profile(
        id: String,
        name: String,
    ) = FakePeerProfileDao().apply { row.value = PeerProfileEntity(id = id, displayName = name) }

    private fun noteText(document: CanvasDocument) = (document.elements.single().content as CanvasContent.Note).text

    private data class Fixture(
        val network: GroupNearbyFixture,
        val self: GroupNearbyFixture.Node,
        val alex: GroupNearbyFixture.Node,
        val mia: GroupNearbyFixture.Node,
        val storage: CanvasStorageRepository,
        val workDao: PausableCanvasWorkDao,
        val viewModel: HuddleViewModel,
        val alexViewModel: HuddleViewModel,
        val miaViewModel: HuddleViewModel,
        val store: ViewModelStore,
    )

    private class PausableCanvasWorkDao(
        private val delegate: CanvasSavedWorkDao = RuntimeCanvasWorkDao(),
    ) : CanvasSavedWorkDao by delegate {
        var nextWrite: WritePause? = null

        override suspend fun upsert(entity: CanvasSavedWorkEntity) {
            val pause = nextWrite
            nextWrite = null
            if (pause != null) {
                pause.entered.complete(Unit)
                pause.release.await()
            }
            delegate.upsert(entity)
        }
    }

    private class WritePause {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
    }
}
