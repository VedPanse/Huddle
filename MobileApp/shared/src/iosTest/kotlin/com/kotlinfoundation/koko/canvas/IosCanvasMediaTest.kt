package com.kotlinfoundation.koko.canvas

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import com.kotlinfoundation.koko.data.source.nearby.encodeProfileThumbnail
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.domain.model.nearby.requireSafeProfileThumbnail
import com.kotlinfoundation.koko.util.canvas.canvasJpegDimensions
import com.kotlinfoundation.koko.util.canvas.encodeCanvasPng
import com.kotlinfoundation.koko.util.canvas.prepareCanvasImage
import com.kotlinfoundation.koko.util.canvas.validateCanvasPng
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Executes the real iOS ImageIO preparation and native Skia PNG encoder. */
class IosCanvasMediaTest {
    @Test
    fun `canvas photo preparation bounds decode and preserves aspect ratio`() =
        runTest {
            val source =
                fixture(2400, 1200) { canvas ->
                    canvas.drawRect(
                        Rect(0f, 0f, 2400f, 1200f),
                        Paint().apply {
                            color =
                                Color(0xFFDD7733)
                        },
                    )
                }
            val prepared = prepareCanvasImage(source)
            assertEquals(1024 to 512, prepared.width to prepared.height)
            assertTrue(prepared.bytes.size <= CanvasAssetLimits.MAX_PHOTO_BYTES)
            assertEquals(prepared.width to prepared.height, canvasJpegDimensions(prepared.bytes))
        }

    @Test
    fun `transparent imports are flattened white while PNG exports preserve alpha`() =
        runTest {
            val source =
                fixture(40, 24) { canvas ->
                    canvas.drawRect(
                        Rect(0f, 0f, 20f, 24f),
                        Paint().apply {
                            color =
                                Color.Red.copy(alpha = .5f)
                        },
                    )
                }
            validateCanvasPng(source)
            withPixels(source) { bitmap ->
                assertEquals(40, bitmap.width)
                assertEquals(24, bitmap.height)
                assertTrue((bitmap.getColor(5, 12) ushr 24) in 126..129)
                assertEquals(0, bitmap.getColor(30, 12) ushr 24)
            }
            val prepared = prepareCanvasImage(source)
            withPixels(prepared.bytes) { bitmap ->
                val empty = Color(bitmap.getColor(30, 12))
                assertTrue(empty.red > .95f && empty.green > .95f && empty.blue > .95f)
                val red = Color(bitmap.getColor(5, 12))
                assertTrue(red.red > .95f && red.green in 0.35f..0.65f && red.blue in 0.35f..0.65f)
                assertTrue(red.alpha > .99f)
            }
        }

    @Test
    fun `profile photos use a centered metadata free 128 pixel square`() =
        runTest {
            val source =
                fixture(320, 160) { canvas ->
                    canvas.drawRect(Rect(0f, 0f, 320f, 160f), Paint().apply { color = Color.Red })
                    canvas.drawRect(Rect(80f, 0f, 240f, 160f), Paint().apply { color = Color.Green })
                }
            val prepared = encodeProfileThumbnail(source)
            requireSafeProfileThumbnail(prepared.toList())
            assertTrue(prepared.size <= 16 * 1024)
            assertEquals(128 to 128, canvasJpegDimensions(prepared))
            withPixels(prepared) { bitmap ->
                for (point in listOf(16 to 16, 112 to 16, 16 to 112, 112 to 112)) {
                    val color = Color(bitmap.getColor(point.first, point.second))
                    assertTrue(
                        color.green > .8f && color.red < .2f && color.blue < .2f,
                        "The profile must crop the center, rather than stretching or letterboxing: $color",
                    )
                }
            }
        }

    @Test
    fun `all eight EXIF orientations are normalized and source metadata is removed`() =
        runTest {
            val source =
                fixture(64, 32) { canvas ->
                    listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow).forEachIndexed { index, color ->
                        val x = (index % 2) * 32f
                        val y = (index / 2) * 16f
                        canvas.drawRect(Rect(x, y, x + 32f, y + 16f), Paint().apply { this.color = color })
                    }
                }
            val jpeg = prepareCanvasImage(source).bytes
            val expected = listOf(Color.Red, Color.Green, Color.Yellow, Color.Blue, Color.Red, Color.Blue, Color.Yellow, Color.Green)
            for (orientation in 1..8) {
                val prepared = prepareCanvasImage(withExifOrientation(jpeg, orientation))
                assertEquals(if (orientation >= 5) 32 to 64 else 64 to 32, prepared.width to prepared.height)
                // The common validator rejects EXIF/comment markers as well as malformed dimensions.
                assertEquals(prepared.width to prepared.height, canvasJpegDimensions(prepared.bytes))
                withPixels(prepared.bytes) { bitmap ->
                    val actual = Color(bitmap.getColor(bitmap.width / 4, bitmap.height / 4))
                    val wanted = expected[orientation - 1]
                    assertTrue(
                        kotlin.math.abs(actual.red - wanted.red) < .2f && kotlin.math.abs(actual.green - wanted.green) < .2f &&
                            kotlin.math.abs(actual.blue - wanted.blue) < .2f,
                        "EXIF $orientation should normalize the top-left quadrant: $actual, expected $wanted",
                    )
                }
            }
        }

    @Test
    fun `empty malformed oversized and excessive pixel inputs fail before full decode`() =
        runTest {
            assertFailsWith<IllegalArgumentException> { prepareCanvasImage(byteArrayOf()) }
            assertFailsWith<IllegalArgumentException> { prepareCanvasImage("not an image".encodeToByteArray()) }
            assertFailsWith<IllegalArgumentException> { prepareCanvasImage(ByteArray(CanvasAssetLimits.MAX_SOURCE_BYTES + 1)) }
            val source = fixture(4, 4) {}
            val oversized = withPngDimensions(source, 32768, 32768)
            val failure = assertFailsWith<IllegalArgumentException> { prepareCanvasImage(oversized) }
            assertTrue(failure.message.orEmpty().contains("dimensions"))
        }

    private fun fixture(
        width: Int,
        height: Int,
        draw: (Canvas) -> Unit,
    ): ByteArray {
        val image = ImageBitmap(width, height)
        draw(Canvas(image))
        return encodeCanvasPng(image)
    }

    private inline fun withPixels(
        bytes: ByteArray,
        block: (Bitmap) -> Unit,
    ) {
        val image = Image.makeFromEncoded(bytes)
        try {
            val bitmap = Bitmap.makeFromImage(image)
            try {
                block(bitmap)
            } finally {
                bitmap.close()
            }
        } finally {
            image.close()
        }
    }

    private fun withExifOrientation(
        jpeg: ByteArray,
        orientation: Int,
    ): ByteArray {
        val payload =
            byteArrayOf(
                'E'.code.toByte(),
                'x'.code.toByte(),
                'i'.code.toByte(),
                'f'.code.toByte(),
                0,
                0,
                'I'.code.toByte(),
                'I'.code.toByte(),
                42,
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
                orientation.toByte(),
                0,
                0,
                0,
                0,
                0,
                0,
                0,
            )
        val length = payload.size + 2
        return jpeg.copyOfRange(0, 2) + byteArrayOf(0xff.toByte(), 0xe1.toByte(), (length ushr 8).toByte(), length.toByte()) + payload +
            jpeg.copyOfRange(2, jpeg.size)
    }

    private fun withPngDimensions(
        png: ByteArray,
        width: Int,
        height: Int,
    ): ByteArray =
        png.copyOf().apply {
            fun writeInt(
                offset: Int,
                value: Int,
            ) {
                repeat(4) { this[offset + it] = (value ushr ((3 - it) * 8)).toByte() }
            }
            writeInt(16, width)
            writeInt(20, height)
            var crc = -1
            for (offset in 12 until 29) {
                crc = crc xor (this[offset].toInt() and 255)
                repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xedb88320.toInt() else crc ushr 1 }
            }
            writeInt(29, crc.inv())
        }
}
