package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobAssembler
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileChunkMetadataResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileCompleteResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileFailureResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileManifestResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileOfferResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.FILE_CHUNK_BYTES
import com.kotlinfoundation.koko.data.source.nearby.canvasRoomMetadataJson
import com.kotlinfoundation.koko.domain.model.CanvasAssetTransferStatus
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasFileCompletionTest {
    @Test
    fun `a failed final uploader receipt cannot strand another admitted recipient waiting for that file`() =
        runTest {
            val fixture = FileCompletionFixture(this, IllegalStateException("Uploader disconnected after its last page"))
            fixture.prepare()
            fixture.upload()
            assertEquals(1, fixture.receiptAttempts)
            assertTrue(
                fixture.sent.any { (endpoint, message) ->
                    endpoint == "bob" && message is CanvasFileOfferResponse && message.transferId == "bob-request"
                },
            )
            val stored = assertNotNull(fixture.assets.get(fixture.asset.id).getOrThrow())
            assertContentEquals(fixture.bytes, stored.bytes.copyCanvasAssetBytes())
            assertTrue(fixture.asset.id in fixture.host.state.value.availableFileIds)
            assertEquals(
                CanvasAssetTransferStatus.COMPLETE,
                fixture.host.state.value.assetTransfers[fixture.asset.id]
                    ?.status,
            )
        }

    @Test
    fun `structured cancellation at the final uploader receipt still propagates after durable completion`() =
        runTest {
            val cancellation = CancellationException("Native owner cancelled")
            val fixture = FileCompletionFixture(this, cancellation)
            fixture.prepare()
            assertEquals(cancellation, assertFailsWith<CancellationException> { fixture.upload() })
            assertTrue(fixture.assets.exists(fixture.asset.id).getOrThrow())
            assertTrue(fixture.asset.id in fixture.host.state.value.availableFileIds)
            assertEquals(
                CanvasAssetTransferStatus.COMPLETE,
                fixture.host.state.value.assetTransfers[fixture.asset.id]
                    ?.status,
            )
            assertTrue(fixture.sent.none { it.second is CanvasFileOfferResponse })
        }
}

/** Real admission, chunk reassembly, hash validation and storage; only the final native send is fault-injected. */
@OptIn(ExperimentalCoroutinesApi::class)
private class FileCompletionFixture(
    scope: TestScope,
    finalReceiptFailure: Exception,
) {
    val asset = CanvasFileNetwork.asset(2 * FILE_CHUNK_BYTES + 17)
    val bytes = asset.bytes.copyCanvasAssetBytes()
    val assets = CanvasAssetRepository(FileAssetDao(), BackgroundExecutor(StandardTestDispatcher(scope.testScheduler), reportError = {}))
    val sent = mutableListOf<Pair<String, CanvasWireMessage>>()
    var receiptAttempts = 0
        private set
    val host =
        CanvasRoomBridge(
            scope.backgroundScope,
            { endpoint, packet ->
                if (endpoint == "alice" && packet is CanvasFileCompleteResponse) {
                    receiptAttempts++
                    throw finalReceiptFailure
                }
                sent += endpoint to packet
            },
            assets,
            nowMillis = { scope.testScheduler.currentTime },
        )

    suspend fun prepare() {
        host.configureHost(
            "activity",
            Participant("host", "Host"),
            mapOf("alice" to Participant("alice", "Alice"), "bob" to Participant("bob", "Bob")),
            CanvasDocument("activity"),
        )
        host.submit(CanvasCommand.Add(CanvasFileNetwork.fileCard(asset)))
        host.receive("bob", CanvasFileRequest("activity", "bob-request", asset.id, 0))
        val waiting = sent.mapNotNull { it.second as? CanvasFileFailureResponse }.single()
        check(waiting.waitingForAsset)
    }

    suspend fun upload() {
        host.receive("alice", CanvasFileOfferResponse("activity", "alice-upload", 0, CanvasFileManifestResponse.from(asset), upload = true))
        for (offset in bytes.indices step FILE_CHUNK_BYTES) {
            val metadata = canvasRoomMetadataJson.encodeToString(CanvasFileChunkMetadataResponse("alice-upload", asset.id, 0, offset))
            val page = bytes.copyOfRange(offset, minOf(offset + FILE_CHUNK_BYTES, bytes.size))
            CanvasBlobAssembler.split("activity", "file_chunk", metadata, page).forEach { host.receive("alice", it) }
        }
    }
}
