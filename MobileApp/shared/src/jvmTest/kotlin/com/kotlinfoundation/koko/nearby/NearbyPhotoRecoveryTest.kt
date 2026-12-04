package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobAssembler
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPrepare
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Random
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A real host photo share and automatic admitted-client fetch remain independent of quorum/control progress. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyPhotoRecoveryTest {
    @Test
    fun `slow photo delivery permits heartbeats and edits then verifies every automatic photo byte`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            val photoDelivery = CompletableDeferred<Unit>()
            val photoEntered = CompletableDeferred<Unit>()
            try {
                room.open()
                val guest = room.guests.single()
                val asset = recoveryPhoto()
                val activityId = room.host.repository.canvasState.value.document.id
                var heldPhoto = false
                room.network.afterDelivery = { packet ->
                    if (packet.from == room.host.endpoint && (packet.message as? CanvasBlobResponse)?.kind == "asset" && !heldPhoto) {
                        heldPhoto = true
                        photoEntered.complete(Unit)
                        photoDelivery.await()
                    }
                }
                room.host.repository
                    .registerCanvasAsset(asset)
                    .getOrThrow()
                val element =
                    CanvasElement("photo-object", room.host.id, CanvasBounds(0.0, 0.0, 256.0, 256.0), CanvasContent.Photo(asset.id))
                val share = async { room.host.repository.submitCanvasConfirmed(CanvasCommand.Add(element)) }
                room.settle(100)
                share.await().getOrThrow()
                assertTrue(photoEntered.isCompleted, room.errors())
                assertNull(guest.assets.get(asset.id).getOrThrow())

                room.settle(7_100)

                assertTrue(room.nodes.all { it.repository.canvasState.value.ready }, room.errors())
                assertTrue(room.nodes.all { it.repository.canvasState.value.document.id == activityId }, room.errors())
                assertFalse(room.network.packets.any { it.message is RecoveryPrepare })
                val concurrent = async { guest.repository.submitCanvasConfirmed(note("during-photo", guest.id)) }
                runCurrent()
                room.settle(100)
                concurrent.await().getOrThrow()
                assertTrue(
                    guest.repository.canvasState.value.document.elements
                        .any { it.id == "during-photo" },
                )

                photoDelivery.complete(Unit)
                room.settle(200)

                val stored = assertNotNull(guest.assets.get(asset.id).getOrThrow())
                assertEquals(asset.sha256, stored.sha256)
                assertContentEquals(asset.bytes.toByteArray(), stored.bytes.toByteArray())
                assertEquals(room.host.repository.canvasState.value.document, guest.repository.canvasState.value.document)
                assertTrue(room.nodes.all { it.repository.canvasState.value.ready }, room.errors())
                assertTrue(room.nodes.all { it.repository.canvasState.value.error == null }, room.errors())
            } finally {
                photoDelivery.complete(Unit)
                room.close()
            }
        }
}

private fun recoveryPhoto(): CanvasAsset {
    val image = BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB)
    val random = Random(19)
    for (y in 0 until image.height) {
        for (x in 0 until image.width) image.setRGB(x, y, random.nextInt())
    }
    val bytes =
        ByteArrayOutputStream().use { output ->
            check(ImageIO.write(image, "jpeg", output))
            output.toByteArray()
        }
    assertTrue(bytes.size > CanvasBlobAssembler.CHUNK_BYTES)
    return CanvasAsset("recovery-photo", "shared.jpg", "image/jpeg", image.width, image.height, canvasSha256(bytes), bytes.toList())
}
