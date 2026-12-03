package com.kotlinfoundation.koko.nearby

import androidx.lifecycle.ViewModelStore
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasReplayCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasAssetDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkSummaryEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiEvent
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Exercises the actual editor, repositories, native-event fake, and checkpoint worker together. */
@OptIn(ExperimentalCoroutinesApi::class)
class HuddleCanvasViewModelTest {
    @Test
    fun `replay loads a deleted photo locally and camera changes release the bounded display cache`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            val storage = CanvasStorageRepository(RuntimeCanvasWorkDao(), executor)
            val assets = CanvasAssetRepository(RuntimeCanvasAssetDao(), executor)
            val network = FakeNearbyNetwork()
            val repository = network.repository("self", dispatcher)
            val store = ViewModelStore()
            try {
                repository.saveProfile("Ved", emptyList()).getOrThrow()
                val bytes = jpegHeader(100, 100)
                val asset = CanvasAsset("old-photo", "photo.jpg", "image/jpeg", 100, 100, canvasSha256(bytes.toByteArray()), bytes)
                assets.storeReceived(asset).getOrThrow()
                val original =
                    CanvasDocument(
                        "saved",
                        elements =
                            listOf(
                                CanvasElement("photo", "owner", CanvasBounds(400.0, 300.0, 200.0, 150.0), CanvasContent.Photo(asset.id)),
                            ),
                    )
                val latest = original.copy(revision = 1, elements = emptyList())
                val replay = CanvasReplay(original).append(latest)
                storeReplay(storage, latest, replay)
                val viewModel = HuddleViewModel(repository, ProfilePhotoLoader(executor), storage = storage, assets = assets)
                store.put("huddle", viewModel)
                runCurrent()
                assertReplayCache(viewModel, asset, bytes)
                assertEquals(0, network.startCalls)
            } finally {
                store.clear()
                runCurrent()
                repository.close()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `launch profile editing retains saved identity and never starts discovery itself`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val network = FakeNearbyNetwork()
            val repository = network.repository("self", dispatcher)
            val store = ViewModelStore()
            try {
                repository.saveProfile("Ved", emptyList(), OrbColor.VIOLET).getOrThrow()
                val id =
                    repository.peopleState.value.profile!!
                        .id
                val viewModel =
                    HuddleViewModel(
                        repository,
                        ProfilePhotoLoader(BackgroundExecutor(dispatcher, reportError = {})),
                        showProfileOnLaunch = true,
                    )
                assertTrue(viewModel.uiState.value.isEditingProfile)
                store.put("huddle", viewModel)
                runCurrent()
                assertTrue(viewModel.uiState.value.isEditingProfile)
                assertEquals("Ved", viewModel.uiState.value.displayName)
                assertEquals(OrbColor.VIOLET, viewModel.uiState.value.profileOrbColor)
                assertEquals(
                    id,
                    viewModel.uiState.value.nearby
                        ?.profile
                        ?.id,
                )
                assertEquals(0, network.startCalls)
            } finally {
                store.clear()
                runCurrent()
                repository.close()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `private drafts save locally while accepted archives open read only and duplicate as editable copies`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            val storage = CanvasStorageRepository(RuntimeCanvasWorkDao(), executor)
            val network = FakeNearbyNetwork()
            val repository = network.repository("self", dispatcher)
            val store = ViewModelStore()
            try {
                repository.saveProfile("Ved", emptyList()).getOrThrow()
                val viewModel = HuddleViewModel(repository, ProfilePhotoLoader(executor), storage = storage)
                store.put("huddle", viewModel)
                runCurrent()
                viewModel.onUiEvent(HuddleUiEvent.NewPrivateCanvas)
                runCurrent()
                assertEquals(HuddleStage.CANVAS, viewModel.uiState.value.stage)
                assertTrue(viewModel.uiState.value.isPrivateCanvas)
                addNote(viewModel, "Keep this idea")
                runCurrent()
                advanceTimeBy(500)
                runCurrent()
                val summary = storage.observeSaved().first().single()
                assertEquals(CanvasSavedWorkKind.DRAFT, summary.kind)
                val saved = storage.get(summary.id).getOrThrow()!!
                assertTrue(CanvasReplayCodec.decode(saved.replayJson).frameCount >= 2)
                assertEquals(
                    "Keep this idea",
                    noteText(saved),
                )
                assertEquals(RoomConnectionStatus.IDLE, repository.state.value.status)
                assertEquals(0, network.startCalls)

                storage.save(saved.copy(kind = CanvasSavedWorkKind.HUDDLE)).getOrThrow()
                viewModel.onUiEvent(HuddleUiEvent.SavedCanvasSelected(saved.id))
                runCurrent()
                assertEquals(HuddleStage.HISTORY, viewModel.uiState.value.stage)
                assertTrue(viewModel.uiState.value.workspace.shared.readOnly)
                addNote(viewModel, "Must not be added")
                runCurrent()
                assertEquals(1, viewModel.uiState.value.workspace.document.elements.size)
                viewModel.onUiEvent(HuddleUiEvent.DuplicateSavedCanvas)
                runCurrent()
                assertEquals(HuddleStage.CANVAS, viewModel.uiState.value.stage)
                assertFalse(viewModel.uiState.value.workspace.shared.readOnly)
                assertNotEquals(saved.id, viewModel.uiState.value.workspace.document.id)
                assertEquals(CanvasSavedWorkKind.HUDDLE, storage.get(saved.id).getOrThrow()?.kind)
                assertEquals(saved.documentJson, storage.get(saved.id).getOrThrow()?.documentJson)

                viewModel.onUiEvent(HuddleUiEvent.SavedCanvasSelected("missing"))
                runCurrent()
                assertFalse(viewModel.uiState.value.isWorking)
                assertTrue(
                    viewModel.uiState.value.actionError
                        ?.contains("no longer available") == true,
                )
            } finally {
                store.clear()
                runCurrent()
                repository.close()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `pending host rich work remains a draft until explicit remote acceptance then leave flushes it`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            val storage = CanvasStorageRepository(RuntimeCanvasWorkDao(), executor)
            val network = FakeNearbyNetwork()
            val host = network.repository("a", dispatcher)
            val guest = network.repository("b", dispatcher)
            val store = ViewModelStore()
            try {
                host.saveProfile("Alex", emptyList()).getOrThrow()
                guest.saveProfile("Sam", emptyList()).getOrThrow()
                val viewModel = HuddleViewModel(host, ProfilePhotoLoader(executor), storage = storage)
                store.put("huddle", viewModel)
                runCurrent()
                viewModel.onUiEvent(HuddleUiEvent.StartDiscovery)
                guest.startDiscovery().getOrThrow()
                runCurrent()
                val invitation = openPendingGroup(viewModel, host, guest)
                assertPendingDraft(viewModel, storage, guest)
                val nativeId = host.canvasState.value.document.id
                val privateId = forkPendingDraft(viewModel, nativeId)

                guest.acceptInvitation(invitation.id).getOrThrow()
                runCurrent()
                assertEquals(
                    NearbyActivityPhase.CANVAS,
                    guest.peopleState.value.activity
                        ?.phase,
                )
                assertEquals(host.canvasState.value.document, guest.canvasState.value.document)
                assertEquals(1, host.canvasState.value.document.elements.size)
                viewModel.onUiEvent(HuddleUiEvent.OpenCanvas)
                runCurrent()
                viewModel.onUiEvent(HuddleUiEvent.Back)
                runCurrent()
                assertEquals(HuddleStage.NEARBY, viewModel.uiState.value.stage)
                assertTrue(viewModel.uiState.value.hasRoom)
                viewModel.onUiEvent(HuddleUiEvent.OpenCanvas)
                runCurrent()
                viewModel.onUiEvent(HuddleUiEvent.Leave)
                runCurrent()
                assertSavedArchiveAndPrivateCopy(storage, nativeId, privateId)
                assertEquals(HuddleStage.NEARBY, viewModel.uiState.value.stage)
            } finally {
                store.clear()
                runCurrent()
                host.close()
                guest.close()
                Dispatchers.resetMain()
            }
        }

    private fun TestScope.assertReplayCache(
        viewModel: HuddleViewModel,
        asset: CanvasAsset,
        bytes: List<Byte>,
    ) {
        viewModel.onUiEvent(HuddleUiEvent.SavedCanvasSelected("saved"))
        runCurrent()
        advanceTimeBy(100)
        runCurrent()
        assertTrue(
            viewModel.uiState.value.workspace.shared.assets
                .isEmpty(),
        )
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.ReplayPositionChanged(0)))
        runCurrent()
        advanceTimeBy(100)
        runCurrent()
        assertTrue(
            viewModel.uiState.value.workspace.shared.assets
                .getValue(asset.id)
                .contentEquals(bytes.toByteArray()),
        )
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.Navigate(panX = -10_000.0)))
        runCurrent()
        advanceTimeBy(100)
        runCurrent()
        assertTrue(
            viewModel.uiState.value.workspace.shared.assets
                .isEmpty(),
        )
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.FitContent))
        runCurrent()
        advanceTimeBy(100)
        runCurrent()
        assertTrue(asset.id in viewModel.uiState.value.workspace.shared.assets)
    }

    private fun TestScope.forkPendingDraft(
        viewModel: HuddleViewModel,
        nativeId: String,
    ): String {
        viewModel.onUiEvent(HuddleUiEvent.SavedCanvasSelected(nativeId))
        runCurrent()
        val privateId = viewModel.uiState.value.workspace.document.id
        assertNotEquals(nativeId, privateId)
        addNote(viewModel, "Private addition")
        runCurrent()
        return privateId
    }

    private suspend fun TestScope.assertPendingDraft(
        viewModel: HuddleViewModel,
        storage: CanvasStorageRepository,
        guest: NearbyRoomRepository,
    ) {
        addNote(viewModel, "Shared after consent")
        runCurrent()
        advanceTimeBy(500)
        runCurrent()
        assertEquals(
            CanvasSavedWorkKind.DRAFT,
            storage
                .observeSaved()
                .first()
                .single()
                .kind,
        )
        assertTrue(
            guest.canvasState.value.document.elements
                .isEmpty(),
        )
    }

    private suspend fun assertSavedArchiveAndPrivateCopy(
        storage: CanvasStorageRepository,
        nativeId: String,
        privateId: String,
    ) {
        val saved = storage.get(nativeId).getOrThrow()!!
        assertEquals(CanvasSavedWorkKind.HUDDLE, saved.kind)
        assertEquals(setOf("Alex", "Sam"), saved.participants.map { it.name }.toSet())
        assertEquals(
            "Shared after consent",
            noteText(saved),
        )
        val privateCopy = storage.get(privateId).getOrThrow()!!
        assertEquals(CanvasSavedWorkKind.DRAFT, privateCopy.kind)
        assertEquals(2, CanvasDocumentCodec.decode(privateCopy.documentJson).elements.size)
    }

    private fun TestScope.openPendingGroup(
        viewModel: HuddleViewModel,
        host: NearbyRoomRepository,
        guest: NearbyRoomRepository,
    ): com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitation {
        viewModel.onUiEvent(HuddleUiEvent.PeerSelected("b"))
        runCurrent()
        val invitation = assertNotNull(guest.peopleState.value.invitation)
        assertEquals(setOf("b"), host.peopleState.value.outgoingInvitations)
        assertEquals(HuddleStage.NEARBY, viewModel.uiState.value.stage)
        assertEquals(
            NearbyActivityPhase.WAITING,
            host.peopleState.value.activity
                ?.phase,
        )
        assertTrue(
            host.canvasState.value.document.elements
                .isEmpty(),
        )
        assertFalse(viewModel.uiState.value.canOpenCanvas)
        viewModel.onUiEvent(HuddleUiEvent.CreateHuddle)
        runCurrent()
        assertEquals(HuddleStage.GROUP, viewModel.uiState.value.stage)
        assertEquals(invitation, guest.peopleState.value.invitation)
        assertEquals(
            NearbyActivityPhase.WAITING,
            host.peopleState.value.activity
                ?.phase,
        )
        assertFalse(viewModel.uiState.value.canOpenCanvas)
        viewModel.onUiEvent(HuddleUiEvent.Group(HuddleGroupUiEvent.StartNew))
        runCurrent()
        assertEquals(HuddleStage.CANVAS, viewModel.uiState.value.stage)
        assertEquals(invitation, guest.peopleState.value.invitation)
        assertEquals(
            NearbyActivityPhase.CANVAS,
            host.peopleState.value.activity
                ?.phase,
        )
        assertFalse(
            guest.state.value.participants
                .any { it.id == guest.state.value.participantId },
        )
        return invitation
    }

    private suspend fun storeReplay(
        storage: CanvasStorageRepository,
        latest: CanvasDocument,
        replay: CanvasReplay,
    ) {
        storage
            .save(
                CanvasSavedWork(
                    "saved",
                    "A past canvas",
                    CanvasSavedWorkKind.HUDDLE,
                    "owner",
                    listOf(Participant("owner", "Ved")),
                    CanvasDocumentCodec.encode(latest),
                    0,
                    0,
                    replayJson = CanvasReplayCodec.encode(replay),
                ),
            ).getOrThrow()
    }

    private fun noteText(saved: CanvasSavedWork): String {
        val note =
            CanvasDocumentCodec
                .decode(saved.documentJson)
                .elements
                .single()
                .content as CanvasContent.Note
        return note.text
    }

    private fun addNote(
        viewModel: HuddleViewModel,
        text: String,
    ) {
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.Add(CanvasAddKind.NOTE)))
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.EditorTextChanged(text)))
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.SaveEditor))
    }
}

internal class RuntimeCanvasWorkDao : CanvasSavedWorkDao {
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
                val matchesGroup = row.kind == CanvasSavedWorkKind.HUDDLE.name && people.map { it.id }.toSet().containsAll(participantIds)
                if (!matchesGroup) return@filter false
                val beforeCursor =
                    beforeUpdatedAt == null || row.updatedAtEpochMillis < beforeUpdatedAt ||
                        (row.updatedAtEpochMillis == beforeUpdatedAt && row.id < requireNotNull(beforeId))
                beforeCursor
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

private class RuntimeCanvasAssetDao : CanvasAssetDao {
    private val rows = mutableMapOf<String, CanvasAssetEntity>()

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
