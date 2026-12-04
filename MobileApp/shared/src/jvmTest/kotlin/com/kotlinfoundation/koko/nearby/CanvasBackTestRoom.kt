package com.kotlinfoundation.koko.nearby

import androidx.lifecycle.ViewModelStore
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.data.source.nearby.ActivityEndedResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityLeaveRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Actual admission, editor effects and checkpoint worker with a test-owned persistence failure boundary. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CanvasBackTestRoom(
    private val scope: TestScope,
    dispatcher: CoroutineDispatcher,
    hostView: Boolean,
) {
    val network = GroupNearbyFixture(dispatcher)
    val host = network.node("mac")
    val guest = network.node("phone")
    val selected = if (hostView) host else guest
    val dao = CanvasBackWorkDao()
    private val executor = BackgroundExecutor(dispatcher, reportError = {})
    val storage = CanvasStorageRepository(dao, executor)
    private val store = ViewModelStore()
    val viewModel = HuddleViewModel(selected.repository, ProfilePhotoLoader(executor), storage = storage, assets = selected.assets)
    val state get() = viewModel.uiState.value
    val activityId get() = assertNotNull(host.repository.peopleState.value.activity).id
    val accepted get() = host.repository.canvasState.value.document

    init {
        store.put("huddle", viewModel)
    }

    suspend fun open(holdSnapshot: Boolean = false) {
        host.discover()
        guest.discover()
        scope.runCurrent()
        host.repository.invite(guest.endpoint).getOrThrow()
        scope.runCurrent()
        guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
        scope.runCurrent()
        if (holdSnapshot) {
            network.packetDelivery =
                { packet -> packet.to != guest.endpoint || (packet.message as? CanvasBlobResponse)?.kind != "document" }
        }
        val element = CanvasElement("accepted-note", host.id, CanvasBounds(0.0, 0.0, 200.0, 100.0), CanvasContent.Note("Keep this"))
        val seed = CanvasDocument("seed-board", elements = listOf(element))
        host.repository.openHostedCanvas(activityId, setOf(guest.id), seed).getOrThrow()
        scope.advanceTimeBy(100)
        scope.runCurrent()
    }

    fun back() {
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.OpenHistory))
        scope.runCurrent()
    }

    fun addPrivateNote() {
        viewModel.onUiEvent(HuddleUiEvent.NewPrivateCanvas)
        scope.runCurrent()
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.Add(CanvasAddKind.NOTE)))
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.EditorTextChanged("Private unsaved idea")))
        viewModel.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.SaveEditor))
        scope.runCurrent()
    }

    fun assertRoomRetained(expectedActivityId: String) {
        assertTrue(state.hasRoom)
        assertEquals(
            expectedActivityId,
            host.repository.peopleState.value.activity
                ?.id,
        )
        assertEquals(
            expectedActivityId,
            guest.repository.peopleState.value.activity
                ?.id,
        )
        assertTrue(
            host.repository.state.value.participants
                .any { it.id == guest.id },
        )
        assertFalse(network.packets.any { it.message is ActivityLeaveRequest || it.message is ActivityEndedResponse })
    }

    suspend fun savedDocument(id: String): CanvasDocument =
        CanvasDocumentCodec.decode(assertNotNull(storage.get(id).getOrThrow()).documentJson)

    fun close() {
        dao.saveGate?.complete(Unit)
        store.clear()
        scope.runCurrent()
        network.close()
    }
}

internal class CanvasBackWorkDao(
    private val delegate: CanvasSavedWorkDao = RuntimeCanvasWorkDao(),
) : CanvasSavedWorkDao by delegate {
    var failWrites = false
    var saveGate: CompletableDeferred<Unit>? = null
    var saveStarted = false

    override suspend fun upsert(entity: CanvasSavedWorkEntity) {
        saveStarted = true
        saveGate?.await()
        check(!failWrites) { "Storage unavailable." }
        delegate.upsert(entity)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.withCanvasBackRoom(
    hostView: Boolean = true,
    test: suspend CanvasBackTestRoom.() -> Unit,
) {
    val dispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(dispatcher)
    val room = CanvasBackTestRoom(this, dispatcher, hostView)
    try {
        room.test()
    } finally {
        room.close()
        Dispatchers.resetMain()
    }
}
