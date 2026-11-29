package com.kotlinfoundation.koko.drawing

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.DrawingRoomRepository
import com.kotlinfoundation.koko.data.source.localnetwork.DesktopRoomHost
import com.kotlinfoundation.koko.data.source.localnetwork.UnavailableRoomHost
import com.kotlinfoundation.koko.data.source.remote.apiservices.LocalRoomApiService
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

/** Exercises the production repository, mapper, codec, WebSocket client and desktop host together. */
class DrawingRoomRepositoryIntegrationTest {
    @Test
    fun `production clients converge after bidirectional drawing and late join`() =
        runBlocking {
            val host = DesktopRoomHost(Dispatchers.IO)
            val apis = mutableListOf<LocalRoomApiService>()
            val repositories = mutableListOf<DrawingRoomRepository>()

            fun clientRepository(): DrawingRoomRepository {
                val api = LocalRoomApiService(HttpClient { install(WebSockets) }).also(apis::add)
                return DrawingRoomRepository(
                    host = UnavailableRoomHost(),
                    api = api,
                    dispatcher = Dispatchers.IO,
                    backgroundExecutor = BackgroundExecutor(Dispatchers.IO, reportError = {}),
                ).also(repositories::add)
            }

            try {
                withTimeout(20_000) {
                    val invitation = host.start().localInvite.asConnectionText()
                    val first = clientRepository()
                    val second = clientRepository()
                    first.join(invitation, "Desktop").getOrThrow()
                    second.join(invitation, "Android protocol peer").getOrThrow()
                    assertEquals(RoomConnectionStatus.CONNECTED, second.state.value.status)

                    val firstStroke = contribution("first", first.state.value.participantId)
                    first.sendStroke(firstStroke, boardGeneration = 0).getOrThrow()
                    second.state.first { it.board.revision == 1L }
                    val secondStroke = contribution("second", second.state.value.participantId)
                    second.sendStroke(secondStroke, boardGeneration = 0).getOrThrow()
                    val acceptedFirst = first.state.first { it.board.revision == 2L }
                    val acceptedSecond = second.state.first { it.board.revision == 2L }
                    assertEquals(acceptedFirst.board, acceptedSecond.board)
                    assertEquals(listOf(firstStroke, secondStroke), acceptedFirst.board.strokes)

                    val late = clientRepository()
                    late.join(invitation, "Late participant").getOrThrow()
                    assertEquals(acceptedFirst.board, late.state.value.board)
                    assertEquals(3, late.state.value.participants.size)
                }
            } finally {
                repositories.forEach {
                    it.leave().getOrThrow()
                    it.close()
                }
                apis.forEach(LocalRoomApiService::close)
                host.stop()
            }
        }
}

private fun contribution(
    id: String,
    authorId: String,
): DrawingStroke =
    DrawingStroke(
        id = id,
        authorId = authorId,
        colorArgb = 0xFF264653,
        width = 0.005f,
        points = listOf(DrawingPoint(0.1f, 0.2f), DrawingPoint(0.4f, 0.7f)),
    )
