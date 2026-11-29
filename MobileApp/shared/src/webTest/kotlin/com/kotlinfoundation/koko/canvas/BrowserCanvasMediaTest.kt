@file:OptIn(ExperimentalWasmJsInterop::class)

package com.kotlinfoundation.koko.canvas

import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.window.ComposeViewport
import com.kotlinfoundation.koko.data.source.nearby.encodeProfileThumbnail
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.nearby.requireSafeProfileThumbnail
import com.kotlinfoundation.koko.util.canvas.canvasBrowserFile
import com.kotlinfoundation.koko.util.canvas.canvasJpegDimensions
import com.kotlinfoundation.koko.util.canvas.encodeCanvasPng
import com.kotlinfoundation.koko.util.canvas.prepareCanvasImage
import com.kotlinfoundation.koko.util.canvas.readCanvasSource
import com.kotlinfoundation.koko.util.canvas.validateCanvasPng
import io.github.vinceglb.filekit.BrowserFile
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.WebFile
import kotlinx.browser.document
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.impl.use
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLDivElement
import kotlin.io.encoding.Base64
import kotlin.js.toJsNumber
import kotlin.js.toJsString
import kotlin.js.unsafeCast
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Real Chromium image/Blob/canvas operations, shared by the JS and Wasm browser test targets. */
class BrowserCanvasMediaTest {
    @Test
    fun photoImportBoundsPixelsPreservesAspectAndFlattensAlpha() =
        runTest {
            awaitRenderer()
            val source =
                browserImage(1600, 800) { context ->
                    context.fillStyle = "rgb(240,30,30)".toJsString()
                    context.fillRect(0.0, 0.0, 800.0, 800.0)
                }
            val prepared = prepareCanvasImage(source)
            assertEquals(1024, prepared.width)
            assertEquals(512, prepared.height)
            assertTrue(prepared.bytes.size <= CanvasAssetLimits.MAX_PHOTO_BYTES)
            assertEquals(1024 to 512, canvasJpegDimensions(prepared.bytes))
            withDecoded(prepared.bytes) { bitmap ->
                assertColor(bitmap.getColor(256, 256), TestColor.RED)
                assertColor(bitmap.getColor(768, 256), TestColor.WHITE)
            }
        }

    @Test
    fun profileImportCenterCropsToBoundedPublicThumbnail() =
        runTest {
            awaitRenderer()
            val source =
                browserImage(360, 240) { context ->
                    context.fillStyle = "rgb(240,30,30)".toJsString()
                    context.fillRect(0.0, 0.0, 120.0, 240.0)
                    context.fillStyle = "rgb(30,220,30)".toJsString()
                    context.fillRect(120.0, 0.0, 120.0, 240.0)
                    context.fillStyle = "rgb(30,30,240)".toJsString()
                    context.fillRect(240.0, 0.0, 120.0, 240.0)
                }
            val bytes = encodeProfileThumbnail(source)
            assertTrue(bytes.size <= NearbyLimits.MAX_PHOTO_BYTES)
            requireSafeProfileThumbnail(bytes.toList())
            assertEquals(128 to 128, canvasJpegDimensions(bytes))
            withDecoded(bytes) { bitmap ->
                assertColor(bitmap.getColor(8, 64), TestColor.RED)
                assertColor(bitmap.getColor(64, 64), TestColor.GREEN)
                assertColor(bitmap.getColor(120, 64), TestColor.BLUE)
            }
        }

    @Test
    fun allExifOrientationsRenderUprightAndPrivateMetadataIsRemoved() =
        runTest {
            awaitRenderer()
            val source =
                browserImage(96, 48, jpeg = true) { context ->
                    listOf(TestColor.RED, TestColor.GREEN, TestColor.BLUE, TestColor.YELLOW).forEachIndexed { index, color ->
                        context.fillStyle = color.css.toJsString()
                        context.fillRect((index % 2 * 48).toDouble(), (index / 2 * 24).toDouble(), 48.0, 24.0)
                    }
                }
            val expectedCorners =
                listOf(
                    listOf(TestColor.RED, TestColor.GREEN, TestColor.BLUE, TestColor.YELLOW),
                    listOf(TestColor.GREEN, TestColor.RED, TestColor.YELLOW, TestColor.BLUE),
                    listOf(TestColor.YELLOW, TestColor.BLUE, TestColor.GREEN, TestColor.RED),
                    listOf(TestColor.BLUE, TestColor.YELLOW, TestColor.RED, TestColor.GREEN),
                    listOf(TestColor.RED, TestColor.BLUE, TestColor.GREEN, TestColor.YELLOW),
                    listOf(TestColor.BLUE, TestColor.RED, TestColor.YELLOW, TestColor.GREEN),
                    listOf(TestColor.YELLOW, TestColor.GREEN, TestColor.BLUE, TestColor.RED),
                    listOf(TestColor.GREEN, TestColor.YELLOW, TestColor.RED, TestColor.BLUE),
                )
            for (orientation in 1..8) {
                val prepared = prepareCanvasImage(withPrivateExif(source, orientation))
                assertEquals(if (orientation < 5) 96 to 48 else 48 to 96, prepared.width to prepared.height)
                assertEquals(prepared.width to prepared.height, canvasJpegDimensions(prepared.bytes))
                assertFalse(
                    prepared.bytes.decodeToString().contains(PRIVATE_METADATA),
                    "Source metadata must not leave the selected device",
                )
                withDecoded(prepared.bytes) { bitmap ->
                    val xs = listOf(bitmap.width / 4, bitmap.width * 3 / 4)
                    val ys = listOf(bitmap.height / 4, bitmap.height * 3 / 4)
                    expectedCorners[orientation - 1].forEachIndexed { index, expected ->
                        assertColor(bitmap.getColor(xs[index % 2], ys[index / 2]), expected, "EXIF orientation $orientation, corner $index")
                    }
                }
            }
        }

    @Test
    fun corruptAndOversizedInputsFailBeforePixelDecode() =
        runTest {
            awaitRenderer()
            assertFailsWith<IllegalArgumentException> { prepareCanvasImage(byteArrayOf()) }
            assertFailsWith<IllegalArgumentException> { prepareCanvasImage(byteArrayOf(1, 2, 3, 4)) }
            assertFailsWith<IllegalArgumentException> { prepareCanvasImage(ByteArray(CanvasAssetLimits.MAX_SOURCE_BYTES + 1)) }
            val fixture = browserImage(4, 4) {}
            for ((width, height) in listOf(40_000 to 1, 20_000 to 20_000)) {
                val failure = assertFailsWith<IllegalArgumentException> { prepareCanvasImage(withPngDimensions(fixture, width, height)) }
                assertTrue(
                    failure.message.orEmpty().contains("unsupported dimensions"),
                    "Dimensions must be checked before asking the browser to decode pixels",
                )
            }
        }

    @Test
    fun composePngEncoderProducesRealPixelsAndEnforcesExportDimensions() =
        runTest {
            awaitRenderer()
            val image = ImageBitmap(32, 24)
            try {
                Canvas(image).drawRect(0f, 0f, 32f, 24f, Paint().apply { color = Color.Red })
                val bytes = encodeCanvasPng(image)
                validateCanvasPng(bytes)
                withDecoded(bytes) { bitmap ->
                    assertEquals(32, bitmap.width)
                    assertEquals(24, bitmap.height)
                    val pixel = bitmap.getColor(16, 12)
                    assertTrue(pixel ushr 16 and 255 > 240)
                    assertTrue(pixel ushr 8 and 255 < 10)
                    assertTrue(pixel and 255 < 10)
                }
            } finally {
                image.asSkiaBitmap().close()
            }
            val oversized = ImageBitmap(4097, 1)
            try {
                assertFailsWith<IllegalArgumentException> { encodeCanvasPng(oversized) }
            } finally {
                oversized.asSkiaBitmap().close()
            }
        }

    @Test
    fun localFileReadsCompleteAndRejectOversizedSelection() =
        runTest {
            val bytes = "offline".encodeToByteArray()
            val file = PlatformFile(WebFile.FileWrapper(canvasBrowserFile(bytes, "source.bin").unsafeCast<BrowserFile>()))
            assertContentEquals(bytes, readCanvasSource(file, bytes.size))
            assertFailsWith<IllegalArgumentException> { readCanvasSource(file, bytes.size - 1) }
        }

    private suspend fun awaitRenderer() = BrowserRendererBootstrap.awaitReady()

    private fun browserImage(
        width: Int,
        height: Int,
        jpeg: Boolean = false,
        draw: (CanvasRenderingContext2D) -> Unit,
    ): ByteArray {
        val canvas =
            (document.createElement("canvas") as HTMLCanvasElement).apply {
                this.width = width
                this.height = height
            }
        try {
            val context = requireNotNull(canvas.getContext("2d") as? CanvasRenderingContext2D)
            draw(context)
            val encoded = canvas.toDataURL(if (jpeg) "image/jpeg" else "image/png", 0.98.toJsNumber())
            return Base64.Default.decode(encoded.substringAfter(','))
        } finally {
            canvas.width = 0
            canvas.height = 0
        }
    }

    private fun <T> withDecoded(
        bytes: ByteArray,
        block: (Bitmap) -> T,
    ): T =
        Data.makeFromBytes(bytes).use { data ->
            Codec.makeFromData(data).use { codec -> codec.readPixels().use(block) }
        }

    private fun assertColor(
        pixel: Int,
        expected: TestColor,
        label: String = "JPEG pixel",
    ) {
        val channels = listOf(pixel ushr 16 and 255, pixel ushr 8 and 255, pixel and 255)
        assertTrue(
            channels.zip(expected.channels).all { (actual, target) ->
                abs(actual - target) < 55
            },
            "$label: expected $expected, got $channels",
        )
    }

    private fun withPrivateExif(
        jpeg: ByteArray,
        orientation: Int,
    ): ByteArray {
        val exif =
            intArrayOf(
                0xff,
                0xe1,
                0,
                34,
                0x45,
                0x78,
                0x69,
                0x66,
                0,
                0,
                0x49,
                0x49,
                0x2a,
                0,
                8,
                0,
                0,
                0,
                1,
                0,
                0x12,
                1,
                3,
                0,
                1,
                0,
                0,
                0,
                orientation,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
            ).map(Int::toByte).toByteArray()
        val text = PRIVATE_METADATA.encodeToByteArray()
        val comment = byteArrayOf(0xff.toByte(), 0xfe.toByte(), 0, (text.size + 2).toByte()) + text
        return jpeg.copyOfRange(0, 2) + exif + comment + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun withPngDimensions(
        source: ByteArray,
        width: Int,
        height: Int,
    ): ByteArray =
        source.copyOf().apply {
            writeInt(16, width)
            writeInt(20, height)
            var crc = -1
            for (index in 12 until 29) {
                crc = crc xor (this[index].toInt() and 255)
                repeat(8) { crc = (crc ushr 1) xor if (crc and 1 == 1) 0xedb88320.toInt() else 0 }
            }
            writeInt(29, crc.inv())
        }

    private fun ByteArray.writeInt(
        offset: Int,
        value: Int,
    ) {
        repeat(4) { this[offset + it] = (value ushr (24 - it * 8)).toByte() }
    }

    private enum class TestColor(
        val channels: List<Int>,
    ) {
        RED(listOf(240, 30, 30)),
        GREEN(listOf(30, 220, 30)),
        BLUE(listOf(30, 30, 240)),
        YELLOW(listOf(240, 220, 30)),
        WHITE(listOf(255, 255, 255)),
        ;

        val css: String get() = "rgb(${channels.joinToString(",")})"
    }

    private companion object {
        const val PRIVATE_METADATA = "huddle-private-source-metadata"
    }
}

/** The pinned Skiko exposes no public loader; ComposeViewport supplies its supported native startup. */
@OptIn(ExperimentalComposeUiApi::class)
private object BrowserRendererBootstrap {
    private val ready = CompletableDeferred<Unit>()
    private var requested = false

    suspend fun awaitReady() {
        if (!requested) {
            val host =
                (document.createElement("div") as HTMLDivElement).apply {
                    style.position = "fixed"
                    style.left = "0px"
                    style.top = "0px"
                    style.opacity = "0"
                    style.width = "1px"
                    style.height = "1px"
                    style.setProperty("pointer-events", "none", "")
                }
            requireNotNull(document.body).appendChild(host)
            requested = true
            // Composition runs after Compose's own native-runtime readiness gate. Keep one empty
            // viewport alive for the test-page lifetime; Karma disposes the page after the suite.
            ComposeViewport(host, configure = { isA11YEnabled = false }) {
                SideEffect { ready.complete(Unit) }
            }
        }
        ready.await()
    }
}
