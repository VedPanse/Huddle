package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.CanvasAssetRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Restore reads durable photos while attachment bytes remain behind explicit download intent. */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupHuddleMediaTest {
    @Test
    fun `missing photos fail before invitations including a file identifier used as a photo`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                val file = file("not-a-photo")
                host.assets.storeReceived(file).getOrThrow()
                host.assetDao.reads.clear()
                listOf("missing-photo", file.id).forEach { id ->
                    val board = CanvasDocument("saved", elements = listOf(photoElement(id, host.id)))
                    assertTrue(host.repository.startGroupHuddle(setOf(guest.id), board).isFailure)
                    assertEquals(RoomConnectionStatus.IDLE, host.repository.state.value.status)
                    assertTrue(network.invites().isEmpty())
                    assertTrue(host.assetDao.reads.isEmpty(), "Availability checks must not read FILE BLOBs.")
                }
            } finally {
                network.close()
            }
        }

    @Test
    fun `available photos display after admission while existing file bytes wait for a download`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                val photo = photo()
                val file = file("shared-file")
                host.assets.storeReceived(photo).getOrThrow()
                host.assets.storeReceived(file).getOrThrow()
                host.assetDao.reads.clear()
                val board = CanvasDocument("saved", elements = listOf(photoElement(photo.id, host.id), fileElement(file, host.id)))
                host.repository.startGroupHuddle(setOf(guest.id), board).getOrThrow()
                runCurrent()
                assertFalse(file.id in host.assetDao.reads)
                assertTrue(network.packets.none { (it.message as? CanvasBlobResponse)?.kind == "asset" })

                guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                repeat(10) {
                    advanceTimeBy(10)
                    runCurrent()
                }
                assertTrue(photo.id in guest.repository.canvasState.value.assets)
                assertFalse(file.id in guest.repository.canvasState.value.assets)
                assertFalse(file.id in host.assetDao.reads)
                assertTrue(network.packets.none { (it.message as? CanvasAssetRequest)?.assetId == file.id })

                guest.repository.requestCanvasAsset(file.id).getOrThrow()
                repeat(10) {
                    advanceTimeBy(10)
                    runCurrent()
                }
                assertEquals(file, guest.assets.get(file.id).getOrThrow())
                assertTrue(file.id in host.assetDao.reads)
            } finally {
                network.close()
            }
        }

    @Test
    fun `a missing file preserves its card and reports availability only after an explicit request`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                val missing = file("missing-file")
                val board = CanvasDocument("saved", elements = listOf(fileElement(missing, host.id)))
                host.repository.startGroupHuddle(setOf(guest.id), board).getOrThrow()
                runCurrent()
                assertTrue(host.assetDao.reads.isEmpty())
                assertEquals(board.elements, host.repository.canvasState.value.document.elements)
                val localRequest = host.repository.requestCanvasAsset(missing.id)
                assertTrue(localRequest.isFailure)
                assertTrue(localRequest.exceptionOrNull()?.message?.contains("not stored") == true)

                guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                advanceTimeBy(20)
                runCurrent()
                val canonical = guest.repository.canvasState.value.document
                guest.repository.requestCanvasAsset(missing.id).getOrThrow()
                runCurrent()
                assertTrue(
                    guest.repository.canvasState.value.error
                        ?.contains("not stored") == true,
                )
                assertEquals(canonical, guest.repository.canvasState.value.document)

                // The explicit request remains deferred. If its owner shares the file later, that
                // original authorized request can finish without an automatic FILE announcement.
                host.repository.registerCanvasAsset(missing).getOrThrow()
                repeat(10) {
                    advanceTimeBy(10)
                    runCurrent()
                }
                assertEquals(missing, guest.assets.get(missing.id).getOrThrow())
                assertEquals(canonical, guest.repository.canvasState.value.document)
            } finally {
                network.close()
            }
        }

    private fun file(id: String): CanvasAsset {
        val bytes = "offline attachment".encodeToByteArray()
        return CanvasAsset(id, "shared.txt", "text/plain", 0, 0, canvasSha256(bytes), bytes.toList(), CanvasAssetKind.FILE)
    }

    private fun fileElement(
        file: CanvasAsset,
        author: String,
    ) = CanvasElement(
        "file-card",
        author,
        CanvasBounds(400.0, 0.0, 320.0, 160.0),
        CanvasContent.FileCard(file.id, file.name, file.mimeType, file.bytes.size.toLong()),
    )

    private fun photoElement(
        id: String,
        author: String,
    ) = CanvasElement("photo", author, CanvasBounds(0.0, 0.0, 300.0, 240.0), CanvasContent.Photo(id))

    private fun photo(): CanvasAsset {
        val bytes =
            Base64.decode(
                "/9j/4AAQSkZJRgABAQAASABIAAD/wAARCAABAAEDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL" +
                    "/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0" +
                    "NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5" +
                    "usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL" +
                    "/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygp" +
                    "KjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3" +
                    "uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9sAQwADAwMDAwMFAwMFBwUFBQcJBwcHBwkMCQkJCQkM" +
                    "DgwMDAwMDA4ODg4ODg4OERERERERFBQUFBQWFhYWFhYWFhYW/9sAQwEDBAQGBQYKBQUKFxANEBcXFxcXFxcXFxcXFxcXFxcX" +
                    "FxcXFxcXFxcXFxcXFxcXFxcXFxcXFxcXFxcXFxcXFxcX/90ABAAB/9oADAMBAAIRAxEAPwD8qqKKKAP/2Q==",
            )
        return CanvasAsset("shared-photo", "photo.jpg", "image/jpeg", 1, 1, canvasSha256(bytes), bytes.toList())
    }
}
