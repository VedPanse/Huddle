package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyHandoffPreconditionsTest {
    @Test
    fun `promotion never silently downloads an explicitly shared file missing on the successor`() =
        runTest {
            val room = HandoffTestRoom(this)
            try {
                room.open()
                val asset = addSharedFile(room)
                room.settle()
                assertFalse(
                    room.successor.assets
                        .exists(asset.id)
                        .getOrThrow(),
                )
                val reads =
                    room.successor.assetDao.reads
                        .toList()
                val old = room.host.repository.canvasState.value.document
                val proposal = room.offer()
                room.successor.repository
                    .acceptHostHandoff(proposal)
                    .getOrThrow()
                runCurrent()
                listOf(room.successor, room.member).forEach { it.repository.confirmHostHandoffQuiesced(proposal).getOrThrow() }
                room.settle()
                assertNull(room.host.repository.peopleState.value.hostHandoff)
                assertNull(room.successor.repository.peopleState.value.hostHandoff)
                assertTrue(
                    room.host.repository.peopleState.value.error
                        .orEmpty()
                        .contains("Download every shared file"),
                )
                assertEquals(old, room.host.repository.canvasState.value.document)
                assertTrue(room.host.repository.state.value.isHost)
                assertFalse(room.successor.repository.state.value.isHost)
                assertFalse(
                    room.successor.assets
                        .exists(asset.id)
                        .getOrThrow(),
                )
                assertEquals(reads, room.successor.assetDao.reads)
            } finally {
                room.close()
            }
        }

    @Test
    fun `a private drawing round must finish before any hosting offer is sent`() =
        runTest {
            val room = HandoffTestRoom(this)
            try {
                room.open()
                room.host.repository
                    .canvasGame("create")
                    .getOrThrow()
                room.settle()
                val gameId =
                    room.host.repository.canvasState.value.games.keys
                        .single()
                room.successor.repository
                    .canvasGame("join", gameId)
                    .getOrThrow()
                runCurrent()
                room.host.repository
                    .canvasGame("start", gameId)
                    .getOrThrow()
                runCurrent()
                assertEquals(
                    DrawGuessPhase.DRAWING,
                    room.host.repository.canvasState.value.games
                        .getValue(gameId)
                        .phase,
                )
                assertTrue(
                    room.host.repository
                        .requestHostHandoff(room.successor.id)
                        .isFailure,
                )
                assertNull(room.successor.repository.peopleState.value.hostHandoff)
                assertNotNull(
                    room.host.repository.canvasState.value.games
                        .getValue(gameId)
                        .secretWord,
                )
            } finally {
                room.close()
            }
        }

    private suspend fun addSharedFile(room: HandoffTestRoom): CanvasAsset {
        val bytes = "Locally shared file".encodeToByteArray()
        val asset =
            CanvasAsset(
                "handoff-file",
                "shared.txt",
                "text/plain",
                0,
                0,
                canvasSha256(bytes),
                bytes.toList(),
                CanvasAssetKind.FILE,
            )
        room.host.repository
            .registerCanvasAsset(asset)
            .getOrThrow()
        val card =
            CanvasElement(
                "file-card",
                room.host.id,
                CanvasBounds(0.0, 0.0, 200.0, 100.0),
                CanvasContent.FileCard(asset.id, asset.name, asset.mimeType, bytes.size.toLong()),
            )
        room.host.repository
            .submitCanvas(CanvasCommand.Add(card))
            .getOrThrow()
        return asset
    }
}
