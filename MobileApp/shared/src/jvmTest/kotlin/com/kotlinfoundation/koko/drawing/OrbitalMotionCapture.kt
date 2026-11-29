package com.kotlinfoundation.koko.drawing

import androidx.compose.ui.graphics.ImageBitmap
import java.awt.image.BufferedImage
import java.io.Closeable
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadataNode
import javax.imageio.stream.FileImageOutputStream
import kotlin.math.abs

internal const val ORBITAL_CAPTURE_FRAME_COUNT = 300
internal const val ORBITAL_CAPTURE_FRAME_DELAY_MILLIS = 40

/** Captured pixels from the production Compose renderer, not generated/interpolated artwork. */
internal data class OrbitalMotionFrame(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    companion object {
        fun capture(image: ImageBitmap): OrbitalMotionFrame =
            OrbitalMotionFrame(
                image.width,
                image.height,
                IntArray(image.width * image.height).also { image.readPixels(it) },
            )
    }
}

internal data class OrbitalPixelDeltaStats(
    val sampledPixels: Int,
    val changedPixels: Int,
    val meanRgbDelta: Double,
    val maximumRgbDelta: Int,
) {
    val changedFraction: Double get() = changedPixels.toDouble() / sampledPixels
}

/** Samples the visible liquid interior, excluding the source sphere's fixed specular rim. */
internal fun orbitalPixelDeltaStats(
    first: OrbitalMotionFrame,
    second: OrbitalMotionFrame,
): OrbitalPixelDeltaStats {
    require(first.width == second.width && first.height == second.height)
    val diameter = minOf(first.width, first.height)
    val centerX = first.width * .5
    val centerY = first.height * .492
    val radius = diameter * .37
    var sampled = 0
    var changed = 0
    var totalDelta = 0L
    var maximum = 0
    repeat(first.height) { y ->
        repeat(first.width) { x ->
            val dx = x + .5 - centerX
            val dy = y + .5 - centerY
            if (dx * dx + dy * dy <= radius * radius) {
                val before = first.pixels[y * first.width + x]
                val after = second.pixels[y * second.width + x]
                val delta =
                    abs((before shr 16 and 255) - (after shr 16 and 255)) +
                        abs((before shr 8 and 255) - (after shr 8 and 255)) +
                        abs((before and 255) - (after and 255))
                sampled++
                if (delta > 15) changed++
                totalDelta += delta
                maximum = maxOf(maximum, delta)
            }
        }
    }
    check(sampled > 0)
    return OrbitalPixelDeltaStats(sampled, changed, totalDelta.toDouble() / sampled, maximum)
}

/** Streams a nominal 12-second live renderer period to PNG/GIF with bounded memory. */
internal class OrbitalMotionRecorder(
    val directory: Path,
    private val frameDelayMillis: Int = ORBITAL_CAPTURE_FRAME_DELAY_MILLIS,
) : Closeable {
    private val frames = directory.resolve("frames")
    private val gifWriter = ImageIO.getImageWritersByFormatName("gif").asSequence().first()
    private val output: FileImageOutputStream
    private var count = 0

    init {
        require(frameDelayMillis > 0 && frameDelayMillis % 10 == 0)
        Files.createDirectories(frames)
        output = FileImageOutputStream(directory.resolve("orbital-motion.gif").toFile())
        gifWriter.output = output
        gifWriter.prepareWriteSequence(null)
    }

    fun append(frame: OrbitalMotionFrame) {
        val image = BufferedImage(frame.width, frame.height, BufferedImage.TYPE_INT_RGB)
        try {
            image.setRGB(0, 0, frame.width, frame.height, frame.pixels, 0, frame.width)
            check(ImageIO.write(image, "png", frames.resolve("frame-${count.toString().padStart(3, '0')}.png").toFile()))
            val parameters = gifWriter.defaultWriteParam
            val metadata = gifWriter.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(image), parameters)
            val format = requireNotNull(metadata.nativeMetadataFormatName)
            val root = metadata.getAsTree(format) as IIOMetadataNode
            root.child("GraphicControlExtension").apply {
                setAttribute("disposalMethod", "none")
                setAttribute("userInputFlag", "FALSE")
                setAttribute("transparentColorFlag", "FALSE")
                setAttribute("delayTime", (frameDelayMillis / 10).toString())
                setAttribute("transparentColorIndex", "0")
            }
            if (count == 0) {
                root.child("ApplicationExtensions").appendChild(
                    IIOMetadataNode("ApplicationExtension").apply {
                        setAttribute("applicationID", "NETSCAPE")
                        setAttribute("authenticationCode", "2.0")
                        userObject = byteArrayOf(1, 0, 0)
                    },
                )
            }
            metadata.setFromTree(format, root)
            gifWriter.writeToSequence(IIOImage(image, null, metadata), parameters)
            count++
        } finally {
            image.flush()
        }
    }

    fun describe(
        first: OrbitalMotionFrame,
        oneSecond: OrbitalMotionFrame,
    ) {
        val stats = orbitalPixelDeltaStats(first, oneSecond)
        val loopNote =
            "GIF covers the nominal 12000ms production period; " +
                "no interpolated/reversed frames or asserted pixel-perfect closure"
        Files.writeString(
            directory.resolve("motion-metrics.json"),
            """
            {
              "renderer": "production OrbitalOrb with live Compose animation clock",
              "palette": "emerald",
              "heroSizeDp": 176,
              "captureDensity": 2,
              "widthPixels": ${first.width},
              "heightPixels": ${first.height},
              "frameCount": $count,
              "frameDelayMillis": $frameDelayMillis,
              "durationMillis": ${count * frameDelayMillis},
              "comparisonMillis": 1000,
              "interiorRadiusFractionOfDiameter": 0.37,
              "rgbDeltaThreshold": 15,
              "changedInteriorFraction": ${stats.changedFraction},
              "meanInteriorRgbDelta": ${stats.meanRgbDelta},
              "maximumInteriorRgbDelta": ${stats.maximumRgbDelta},
              "loopNote": "$loopNote"
            }
            """.trimIndent() + "\n",
        )
        Files.writeString(
            directory.resolve("README.txt"),
            "Actual 176dp Huddle Orbital hero at 2x density. 300 live-clock frames, 40ms apart.\n" +
                "The GIF covers the nominal 12-second production period (12000ms playback interval).\n" +
                "Frames span 0..11960ms, followed by the last frame's 40ms display interval before repeating.\n" +
                "Pixel-perfect loop closure is not asserted by this capture utility.\n" +
                "No phase override, interpolation, reversed frames, network, or Apple artwork is used.\n" +
                "PNG originals are in frames/. motion-metrics.json compares the first and 1-second frames.\n",
        )
    }

    override fun close() {
        try {
            gifWriter.endWriteSequence()
        } finally {
            gifWriter.dispose()
            output.close()
        }
    }
}

internal fun orbitalMotionCaptureDirectory(): Path {
    val working = Path.of(System.getProperty("user.dir"))
    val shared =
        listOf(working, working.resolve("shared"), working.resolve("MobileApp/shared"))
            .firstOrNull { Files.isDirectory(it.resolve("src/jvmTest")) }
            ?: error("Run the Orbital capture from the Huddle checkout.")
    return shared.resolve("build/reports/orbital-motion/emerald-hero")
}

private fun IIOMetadataNode.child(name: String): IIOMetadataNode {
    val children = getElementsByTagName(name)
    if (children.length > 0) return children.item(0) as IIOMetadataNode
    return IIOMetadataNode(name).also(::appendChild)
}
