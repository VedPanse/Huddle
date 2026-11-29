package com.kotlinfoundation.koko.drawing

import androidx.lifecycle.ViewModelStore
import com.kotlinfoundation.koko.data.repository.DrawingSession
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HuddleBackpressureTest {
    @Test
    fun `a stalled peer cannot accumulate unlimited completed gestures or previews`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val store = ViewModelStore()
            try {
                val viewModel = HuddleViewModel(StalledSession())
                store.put("huddle", viewModel)
                runCurrent()
                viewModel.onUiEvent(HuddleUiEvent.OpenCanvas)
                runCurrent()
                repeat(200) {
                    viewModel.onUiEvent(HuddleUiEvent.StrokeStarted(DrawingPoint(0.2f, 0.3f)))
                    viewModel.onUiEvent(HuddleUiEvent.StrokeEnded)
                    runCurrent()
                }
                assertTrue(viewModel.uiState.value.pendingPreviews.size in 1..32)
                assertNotNull(viewModel.uiState.value.actionError)
                assertEquals(null, viewModel.uiState.value.draftStroke)
            } finally {
                store.clear()
                Dispatchers.resetMain()
            }
        }

    private class StalledSession : DrawingSession {
        override val state =
            MutableStateFlow(
                DrawingRoomState(
                    status = RoomConnectionStatus.CONNECTED,
                    participants = listOf(Participant("self", "Self")),
                    participantId = "self",
                ),
            )

        override suspend fun sendStroke(
            stroke: DrawingStroke,
            boardGeneration: Long,
        ): Result<Unit> = awaitCancellation()

        override suspend fun clearBoard(): Result<Unit> = Result.success(Unit)

        override suspend fun leave(): Result<Unit> = Result.success(Unit)

        override fun close() = Unit
    }
}
