package com.kotlinfoundation.koko.nearby

import androidx.lifecycle.ViewModelStore
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain

/** Actual ViewModels, checkpoint workers, editor controllers and three admitted nearby repositories. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class HandoffViewModelRoom(
    private val scope: TestScope,
) {
    val room = HandoffTestRoom(scope)
    private val dispatcher = StandardTestDispatcher(scope.testScheduler)
    private val store = ViewModelStore()
    private val models = mutableMapOf<String, HuddleViewModel>()
    private val storage = mutableMapOf<String, CanvasStorageRepository>()
    val host: HuddleViewModel get() = models.getValue(room.host.endpoint)
    val successor: HuddleViewModel get() = models.getValue(room.successor.endpoint)
    val member: HuddleViewModel get() = models.getValue(room.member.endpoint)

    suspend fun open() {
        Dispatchers.setMain(dispatcher)
        room.open()
        room.nodes.forEach { node ->
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            val saved = CanvasStorageRepository(RuntimeCanvasWorkDao(), executor)
            storage[node.endpoint] = saved
            val model = HuddleViewModel(node.repository, ProfilePhotoLoader(executor), storage = saved, assets = node.assets)
            models[node.endpoint] = model
            store.put(node.endpoint, model)
        }
        scope.runCurrent()
        models.values.forEach { it.onUiEvent(HuddleUiEvent.OpenCanvas) }
        scope.runCurrent()
    }

    fun handoff(
        model: HuddleViewModel,
        event: CanvasHostHandoffUiEvent,
    ) {
        model.onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.HostHandoff(event)))
    }

    fun addNote(
        model: HuddleViewModel,
        text: String,
    ) {
        listOf(
            CanvasWorkspaceUiEvent.Add(CanvasAddKind.NOTE),
            CanvasWorkspaceUiEvent.EditorTextChanged(text),
            CanvasWorkspaceUiEvent.SaveEditor,
        ).forEach { model.onUiEvent(HuddleUiEvent.Workspace(it)) }
    }

    fun saved(node: GroupNearbyFixture.Node): CanvasStorageRepository = storage.getValue(node.endpoint)

    fun close() {
        store.clear()
        scope.runCurrent()
        room.close()
        Dispatchers.resetMain()
    }
}
