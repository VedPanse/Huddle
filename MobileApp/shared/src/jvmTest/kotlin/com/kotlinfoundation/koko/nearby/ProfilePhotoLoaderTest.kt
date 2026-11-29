package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.data.source.nearby.encodeProfileThumbnail
import com.kotlinfoundation.koko.data.source.nearby.profilePhotoOrientation
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.nearby.requireSafeProfileThumbnail
import io.github.vinceglb.filekit.PlatformFile
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProfilePhotoLoaderTest {
    @Test
    fun `wide images are cropped centrally and emitted as bounded JPEGs`() =
        runTest {
            val source = BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB)
            val graphics = source.createGraphics()
            try {
                graphics.color = Color.RED
                graphics.fillRect(0, 0, 600, 400)
                graphics.color = Color.GREEN
                graphics.fillRect(100, 0, 400, 400)
            } finally {
                graphics.dispose()
            }
            val thumbnail = encodeProfileThumbnail(imageBytes(source, "png"))
            requireSafeProfileThumbnail(thumbnail.toList())
            val image = ImageIO.read(ByteArrayInputStream(thumbnail))
            assertEquals(128, image.width)
            assertEquals(128, image.height)
            assertTrue(Color(image.getRGB(2, 64)).green > 200)
            assertTrue(thumbnail.size <= NearbyLimits.MAX_PHOTO_BYTES)
        }

    @Test
    fun `EXIF rotation is applied to pixels and source metadata is stripped`() =
        runTest {
            val source = BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB)
            val graphics = source.createGraphics()
            try {
                graphics.color = Color.RED
                graphics.fillRect(0, 0, 64, 64)
                graphics.color = Color.GREEN
                graphics.fillRect(64, 0, 64, 64)
                graphics.color = Color.BLUE
                graphics.fillRect(0, 64, 64, 64)
                graphics.color = Color.YELLOW
                graphics.fillRect(64, 64, 64, 64)
            } finally {
                graphics.dispose()
            }
            val jpeg = imageBytes(source, "jpeg")
            val oriented = jpeg.copyOfRange(0, 2) + ORIENTATION_SIX + jpeg.copyOfRange(2, jpeg.size)
            assertEquals(6, profilePhotoOrientation(oriented))
            val thumbnail = encodeProfileThumbnail(oriented)
            val decoded = ImageIO.read(ByteArrayInputStream(thumbnail))
            val rotatedRed = Color(decoded.getRGB(96, 32))
            assertTrue(rotatedRed.red > 200 && rotatedRed.green < 50 && rotatedRed.blue < 50)
            assertEquals(1, profilePhotoOrientation(thumbnail))
            assertFalse(String(thumbnail, Charsets.ISO_8859_1).contains("Exif"))
        }

    @Test
    fun `high detail thumbnails fit the public profile byte limit`() =
        runTest {
            val random = Random(42)
            val source = BufferedImage(512, 512, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until source.height) for (x in 0 until source.width) source.setRGB(x, y, random.nextInt())
            val thumbnail = encodeProfileThumbnail(imageBytes(source, "png"))
            requireSafeProfileThumbnail(thumbnail.toList())
            assertTrue(thumbnail.size <= NearbyLimits.MAX_PHOTO_BYTES)
        }

    @Test
    fun `invalid selected files return a useful failure`() =
        runTest {
            val file = Files.createTempFile("huddle-invalid-photo", ".jpg").toFile()
            try {
                file.writeText("This is not an image")
                val loader = ProfilePhotoLoader(BackgroundExecutor(StandardTestDispatcher(testScheduler), reportError = {}))
                val result = loader.load(PlatformFile(file))
                assertTrue(result.isFailure)
                assertTrue(result.exceptionOrNull()?.message?.contains("photo", ignoreCase = true) == true)
            } finally {
                file.delete()
            }
        }

    @Test
    fun `oversized inputs fail before their contents are decoded`() =
        runTest {
            val file = Files.createTempFile("huddle-large-photo", ".jpg").toFile()
            try {
                RandomAccessFile(file, "rw").use { it.setLength(20L * 1024 * 1024 + 1) }
                val loader = ProfilePhotoLoader(BackgroundExecutor(StandardTestDispatcher(testScheduler), reportError = {}))
                val result = loader.load(PlatformFile(file))
                assertTrue(result.isFailure)
                assertTrue(result.exceptionOrNull()?.message?.contains("20 MB") == true)
            } finally {
                file.delete()
            }
        }

    @Test
    fun `truncated EXIF never indexes beyond available metadata`() =
        runTest {
            for (length in 0 until ORIENTATION_SIX.size) {
                val bytes = byteArrayOf(0xff.toByte(), 0xd8.toByte()) + ORIENTATION_SIX.copyOf(length)
                assertEquals(1, profilePhotoOrientation(bytes))
            }
        }

    private fun imageBytes(
        image: BufferedImage,
        format: String,
    ): ByteArray =
        ByteArrayOutputStream().use {
            check(ImageIO.write(image, format, it))
            it.toByteArray()
        }

    private companion object {
        // APP1, Exif header, little-endian TIFF, one SHORT orientation field with value6.
        val ORIENTATION_SIX =
            byteArrayOf(
                0xff.toByte(),
                0xe1.toByte(),
                0,
                34,
                69,
                120,
                105,
                102,
                0,
                0,
                73,
                73,
                42,
                0,
                8,
                0,
                0,
                0,
                1,
                0,
                18,
                1,
                3,
                0,
                1,
                0,
                0,
                0,
                6,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
            )
    }
}
