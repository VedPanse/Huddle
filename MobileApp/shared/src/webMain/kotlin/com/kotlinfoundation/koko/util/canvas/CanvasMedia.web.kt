@file:OptIn(ExperimentalWasmJsInterop::class)

package com.kotlinfoundation.koko.util.canvas

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.WebFile
import org.jetbrains.skia.impl.use

internal actual fun encodeCanvasPng(image: ImageBitmap): ByteArray {
    require(image.width in 1..4096 && image.height in 1..4096) { "Export a canvas at most 4096 pixels per side." }
    return org.jetbrains.skia.Image.makeFromBitmap(image.asSkiaBitmap()).use { snapshot ->
        val encoded =
            requireNotNull(
                snapshot.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG),
            ) { "This browser could not encode the canvas export." }
        encoded.use {
            require(it.size in 1..CanvasAssetLimits.MAX_EXPORT_BYTES) { "The PNG export is too large." }
            it.bytes.also(::validateCanvasPng)
        }
    }
}

internal actual suspend fun prepareCanvasImage(source: ByteArray): PreparedCanvasImage =
    prepareBrowserJpeg(
        source = source,
        edgeSizes = listOf(1024, 768, 512),
        maximumBytes = CanvasAssetLimits.MAX_PHOTO_BYTES,
    )

internal actual suspend fun readCanvasSource(
    file: PlatformFile,
    maximum: Int,
): ByteArray {
    val localFile = (file.webFile as? WebFile.FileWrapper)?.file ?: throw IllegalArgumentException("Choose a local file.")
    return readBrowserBlob(localFile, maximum)
}
