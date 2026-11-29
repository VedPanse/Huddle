package com.kotlinfoundation.koko.drawing

import androidx.lifecycle.ViewModelStore
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.DrawingRoomRepository
import com.kotlinfoundation.koko.data.source.localnetwork.DesktopRoomHost
import com.kotlinfoundation.koko.data.source.localnetwork.RoomHost
import com.kotlinfoundation.koko.data.source.localnetwork.UnavailableRoomHost
import com.kotlinfoundation.koko.data.source.remote.HttpClientFactory
import com.kotlinfoundation.koko.data.source.remote.apiservices.LocalRoomApiService
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.RoomInvite
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests gesture scheduling through the production ViewModel, repository, socket and host. */
@OptIn(ExperimentalCoroutinesApi::class)
class HuddleViewModelIntegrationTest {
    @Test
    fun `unconnected navigation is guarded and brush input is bounded before creating strokes`() =
        runBlocking {
            Dispatchers.setMain(UnconfinedTestDispatcher())
            val store = ViewModelStore()
            val room = repository(UnavailableRoomHost())
            try {
                val viewModel = HuddleViewModel(room)
                store.put("huddle", viewModel)
                viewModel.onUiEvent(HuddleUiEvent.OpenCanvas)
                viewModel.onUiEvent(HuddleUiEvent.OpenTools)
                viewModel.onUiEvent(HuddleUiEvent.OpenRoom)
                assertEquals(HuddleStage.ENTRY, viewModel.uiState.value.stage)
                assertFalse(viewModel.uiState.value.canDraw)

                viewModel.onUiEvent(HuddleUiEvent.OpenJoin)
                assertEquals(HuddleStage.JOIN, viewModel.uiState.value.stage)
                viewModel.onUiEvent(HuddleUiEvent.Back)
                assertEquals(HuddleStage.ENTRY, viewModel.uiState.value.stage)

                viewModel.onUiEvent(HuddleUiEvent.BrushWidthChanged(Float.NaN))
                viewModel.onUiEvent(HuddleUiEvent.BrushWidthChanged(Float.POSITIVE_INFINITY))
                assertEquals(HuddleUiState.DEFAULT_BRUSH_WIDTH, viewModel.uiState.value.brushWidth)
                viewModel.onUiEvent(HuddleUiEvent.BrushWidthChanged(-1f))
                assertEquals(HuddleUiState.MIN_BRUSH_WIDTH, viewModel.uiState.value.brushWidth)
                viewModel.onUiEvent(HuddleUiEvent.BrushWidthChanged(1f))
                assertEquals(HuddleUiState.MAX_BRUSH_WIDTH, viewModel.uiState.value.brushWidth)
                val previousColor = viewModel.uiState.value.selectedColor
                viewModel.onUiEvent(HuddleUiEvent.ColorSelected(-1L))
                assertEquals(previousColor, viewModel.uiState.value.selectedColor)
            } finally {
                store.clear()
                room.close()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `consecutive gestures retain final points and host clear discards an active gesture`() =
        runBlocking {
            Dispatchers.setMain(UnconfinedTestDispatcher())
            val store = ViewModelStore()
            val host = DesktopRoomHost(Dispatchers.IO)
            val owner = repository(host)
            val witness = repository(UnavailableRoomHost())
            try {
                withTimeout(20_000) {
                    owner.host("Alex").getOrThrow()
                    val invitation =
                        RoomInvite
                            .parse(
                                owner.state.value.inviteLinks
                                    .first(),
                            ).copy(host = "127.0.0.1")
                            .asConnectionText()
                    witness.join(invitation, "Sam").getOrThrow()
                    val viewModel = HuddleViewModel(owner)
                    store.put("huddle", viewModel)
                    viewModel.uiState.first { it.isConnected }
                    assertEquals(HuddleStage.ROOM, viewModel.uiState.value.stage)
                    viewModel.onUiEvent(HuddleUiEvent.OpenCanvas)
                    viewModel.uiState.first { it.canDraw }

                    val firstPoints = listOf(DrawingPoint(0.1f, 0.2f), DrawingPoint(0.3f, 0.4f), DrawingPoint(0.6f, 0.7f))
                    val secondPoints = listOf(DrawingPoint(0.8f, 0.2f), DrawingPoint(0.9f, 0.4f))
                    // No acknowledgement or timer between gestures: their final updates must survive
                    // the live-update throttle and preserve independent stroke identities.
                    gesture(viewModel, firstPoints)
                    gesture(viewModel, secondPoints)
                    val accepted =
                        witness.state.first { room ->
                            room.board.strokes.size == 2 && room.board.strokes
                                .last()
                                .points == secondPoints
                        }
                    assertEquals(
                        firstPoints,
                        accepted.board.strokes
                            .first()
                            .points,
                    )
                    assertEquals(
                        secondPoints,
                        accepted.board.strokes
                            .last()
                            .points,
                    )
                    assertNotEquals(
                        accepted.board.strokes
                            .first()
                            .id,
                        accepted.board.strokes
                            .last()
                            .id,
                    )
                    assertTrue(accepted.board.strokes.all { it.authorId == owner.state.value.participantId })

                    viewModel.onUiEvent(HuddleUiEvent.StrokeStarted(DrawingPoint(0.2f, 0.8f)))
                    val active = viewModel.uiState.first { it.draftStroke != null }.draftStroke!!
                    witness.state.first { room -> room.board.strokes.any { it.id == active.id } }
                    host.clearBoard()
                    viewModel.uiState.first { it.room.board.generation == 1L && it.draftStroke == null }
                    assertNull(viewModel.uiState.value.draftStroke)
                    // A trailing pointer event after clear must not resurrect the old gesture.
                    viewModel.onUiEvent(HuddleUiEvent.StrokeMoved(DrawingPoint(0.9f, 0.9f)))
                    viewModel.onUiEvent(HuddleUiEvent.StrokeEnded)

                    val freshPoints = listOf(DrawingPoint(0.4f, 0.1f), DrawingPoint(0.5f, 0.3f))
                    gesture(viewModel, freshPoints)
                    val afterClear =
                        witness.state.first { room ->
                            room.board.generation == 1L && room.board.strokes
                                .singleOrNull()
                                ?.points == freshPoints
                        }
                    assertEquals(
                        freshPoints,
                        afterClear.board.strokes
                            .single()
                            .points,
                    )
                    assertNotEquals(
                        active.id,
                        afterClear.board.strokes
                            .single()
                            .id,
                    )
                    assertTrue(viewModel.uiState.value.actionError == null)
                }
            } finally {
                try {
                    witness.leave().getOrThrow()
                    owner.leave().getOrThrow()
                } finally {
                    store.clear()
                    witness.close()
                    owner.close()
                    host.stop()
                    Dispatchers.resetMain()
                }
            }
        }

    @Test
    fun `tools change the next stroke while room navigation retains the live session`() =
        runBlocking {
            Dispatchers.setMain(UnconfinedTestDispatcher())
            val store = ViewModelStore()
            val host = DesktopRoomHost(Dispatchers.IO)
            val owner = repository(host)
            val witness = repository(UnavailableRoomHost())
            try {
                withTimeout(20_000) {
                    owner.host("Alex").getOrThrow()
                    val invitation =
                        RoomInvite
                            .parse(
                                owner.state.value.inviteLinks
                                    .first(),
                            ).copy(host = "127.0.0.1")
                            .asConnectionText()
                    witness.join(invitation, "Sam").getOrThrow()
                    val viewModel = HuddleViewModel(owner)
                    store.put("huddle", viewModel)
                    viewModel.uiState.first { it.isConnected }
                    val participantId = viewModel.uiState.value.room.participantId

                    // The room and tools are display destinations: pointer events there never draw.
                    gesture(viewModel, listOf(DrawingPoint(0.1f, 0.1f)))
                    assertNull(viewModel.uiState.value.draftStroke)
                    viewModel.onUiEvent(HuddleUiEvent.OpenTools)
                    viewModel.uiState.first { it.stage == HuddleStage.TOOLS }
                    viewModel.onUiEvent(HuddleUiEvent.ColorSelected(HuddleUiState.BRUSH_COLORS[2]))
                    viewModel.onUiEvent(HuddleUiEvent.BrushWidthChanged(0.012f))
                    viewModel.uiState.first { it.brushWidth == 0.012f }
                    viewModel.onUiEvent(HuddleUiEvent.Back)
                    viewModel.uiState.first { it.canDraw }

                    val points = listOf(DrawingPoint(0.2f, 0.3f), DrawingPoint(0.6f, 0.7f))
                    gesture(viewModel, points)
                    val accepted =
                        witness.state
                            .first {
                                it.board.strokes
                                    .singleOrNull()
                                    ?.points == points
                            }.board.strokes
                            .single()
                    assertEquals(0.012f, accepted.width)
                    assertEquals(HuddleUiState.BRUSH_COLORS[2], accepted.colorArgb)
                    viewModel.onUiEvent(HuddleUiEvent.Back)
                    viewModel.uiState.first { it.stage == HuddleStage.ROOM }
                    assertEquals(participantId, viewModel.uiState.value.room.participantId)
                    assertEquals(2, viewModel.uiState.value.room.participants.size)
                    assertTrue(viewModel.uiState.value.isConnected)
                }
            } finally {
                try {
                    witness.leave().getOrThrow()
                    owner.leave().getOrThrow()
                } finally {
                    store.clear()
                    witness.close()
                    owner.close()
                    host.stop()
                    Dispatchers.resetMain()
                }
            }
        }

    private fun gesture(
        viewModel: HuddleViewModel,
        points: List<DrawingPoint>,
    ) {
        viewModel.onUiEvent(HuddleUiEvent.StrokeStarted(points.first()))
        points.drop(1).forEach { viewModel.onUiEvent(HuddleUiEvent.StrokeMoved(it)) }
        viewModel.onUiEvent(HuddleUiEvent.StrokeEnded)
    }

    private fun repository(host: RoomHost): DrawingRoomRepository =
        DrawingRoomRepository(
            host = host,
            api = LocalRoomApiService(HttpClientFactory.localRoom()),
            dispatcher = Dispatchers.IO,
            backgroundExecutor = BackgroundExecutor(Dispatchers.IO, reportError = {}),
        )
}
