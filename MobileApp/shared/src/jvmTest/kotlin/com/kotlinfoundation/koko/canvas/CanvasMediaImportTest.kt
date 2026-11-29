package com.kotlinfoundation.koko.canvas

import androidx.compose.ui.graphics.ImageBitmap
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.util.canvas.canvasJpegDimensions
import com.kotlinfoundation.koko.util.canvas.canvasSafeFilename
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import com.kotlinfoundation.koko.util.canvas.encodeCanvasPng
import com.kotlinfoundation.koko.util.canvas.prepareCanvasImage
import com.kotlinfoundation.koko.util.canvas.readCanvasSource
import com.kotlinfoundation.koko.util.canvas.validateCanvasPng
import io.github.vinceglb.filekit.PlatformFile
import kotlinx.coroutines.test.runTest
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CanvasMediaImportTest {
    @Test
    fun `wide transparent local image becomes a bounded aspect preserving metadata free JPEG`() =
        runTest {
            val source = BufferedImage(2400, 1200, BufferedImage.TYPE_INT_ARGB)
            val graphics = source.createGraphics()
            graphics.color = Color(220, 120, 40, 180)
            graphics.fillRect(0, 0, 2400, 1200)
            graphics.dispose()
            val bytes = ByteArrayOutputStream().also { ImageIO.write(source, "png", it) }.toByteArray()
            source.flush()
            val result = prepareCanvasImage(bytes)
            assertEquals(2.0, result.width.toDouble() / result.height, .02)
            assertTrue(maxOf(result.width, result.height) <= 1024)
            assertTrue(result.bytes.size <= CanvasAssetLimits.MAX_PHOTO_BYTES)
            assertEquals(result.width to result.height, canvasJpegDimensions(result.bytes))
            ImageIO.read(ByteArrayInputStream(result.bytes)).also {
                assertEquals(result.width, it.width)
                it.flush()
            }
            assertFailsWith<IllegalArgumentException> { prepareCanvasImage("not an image".encodeToByteArray()) }
        }

    @Test
    fun `portable SHA matches JDK at block boundaries and file reads stop at their configured cap`() =
        runTest {
            for (size in listOf(55, 56, 63, 64, 65, 100_000)) {
                val bytes = ByteArray(size) { it.toByte() }
                val expected =
                    MessageDigest
                        .getInstance(
                            "SHA-256",
                        ).digest(bytes)
                        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
                assertEquals(expected, canvasSha256(bytes))
            }
            val file = Files.createTempFile("huddle-canvas-media", ".bin")
            try {
                Files.write(file, ByteArray(128))
                assertFailsWith<IllegalArgumentException> { readCanvasSource(PlatformFile(file.toString()), 100) }
                assertEquals(128, readCanvasSource(PlatformFile(file.toString()), 128).size)
            } finally {
                Files.deleteIfExists(file)
            }
        }

    @Test
    fun `PNG export and downloaded names reject invalid envelopes and path components`() {
        val image = BufferedImage(32, 24, BufferedImage.TYPE_INT_RGB)
        val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        image.flush()
        validateCanvasPng(png)
        val rendered = encodeCanvasPng(ImageBitmap(32, 24))
        ImageIO.read(ByteArrayInputStream(rendered)).also {
            assertEquals(32, it.width)
            assertEquals(24, it.height)
            it.flush()
        }
        assertFailsWith<IllegalArgumentException> { validateCanvasPng("not PNG".encodeToByteArray()) }
        assertEquals("_secret_file.pdf", canvasSafeFilename("../secret/file.pdf"))
    }
}
