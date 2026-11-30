package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleHostHandoffActions
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStrokeController
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

@OptIn(ExperimentalCoroutinesApi::class)
internal class SealedHandoffRuntimeRoom(
    private val scope: TestScope,
) {
    val room = HandoffTestRoom(scope)
    private val controllers = mutableMapOf<String, Controller>()
    val host: Controller get() = controllers.getValue(room.host.endpoint)
    val successor: Controller get() = controllers.getValue(room.successor.endpoint)

    suspend fun open() {
        room.open()
        room.nodes.forEach { node ->
            val dao = SealedCheckpointDao()
            val storage = CanvasStorageRepository(dao, BackgroundExecutor(StandardTestDispatcher(scope.testScheduler), reportError = {}))
            val errors = mutableListOf<Throwable>()
            val runtime =
                HuddleCanvasRuntime(
                    scope.backgroundScope,
                    node.repository,
                    node.repository,
                    storage,
                    node.assets,
                    errors::add,
                    {},
                    {},
                )
            val input = MutableStateFlow(HuddleUiState(stage = HuddleStage.CANVAS, room = node.repository.state.value))
            val strokes = HuddleStrokeController(scope.backgroundScope, node.repository, input, { true }, errors::add)
            val actions = HuddleHostHandoffActions(scope.backgroundScope, node.repository, runtime, strokes, {}, errors::add)
            controllers[node.endpoint] = Controller(runtime, strokes, actions, storage, dao, errors)
            scope.backgroundScope.launch { strokes.sendPendingStrokes() }
        }
        scope.runCurrent()
    }

    fun close() {
        controllers.values.forEach {
            it.dao.failWrites = false
            it.strokes.close()
            it.runtime.close()
        }
        scope.runCurrent()
        room.close()
    }

    data class Controller(
        val runtime: HuddleCanvasRuntime,
        val strokes: HuddleStrokeController,
        val actions: HuddleHostHandoffActions,
        val storage: CanvasStorageRepository,
        val dao: SealedCheckpointDao,
        val errors: MutableList<Throwable>,
    )
}
