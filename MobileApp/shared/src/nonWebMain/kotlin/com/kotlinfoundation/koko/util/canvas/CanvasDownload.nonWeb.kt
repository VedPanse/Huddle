package com.kotlinfoundation.koko.util.canvas

import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.size
import io.github.vinceglb.filekit.source
import io.github.vinceglb.filekit.startAccessingSecurityScopedResource
import io.github.vinceglb.filekit.stopAccessingSecurityScopedResource
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.io.Buffer
import kotlinx.io.readByteArray

/** Android/JVM save destinations are picked explicitly; iOS exports a populated temporary file. */
internal suspend fun saveCanvasWithPicker(
    bytes: ByteArray,
    suggestedName: String,
): Boolean {
    val name = canvasSafeFilename(suggestedName)
    val extension = name.substringAfterLast('.', "bin")
    val base = name.substringBeforeLast('.', name).ifBlank { "canvas" }
    val destination = FileKit.openFileSaver(suggestedName = base, defaultExtension = extension) ?: return false
    currentCoroutineContext().ensureActive()
    destination.write(bytes)
    return true
}

/** Reads at most the accepted limit plus one byte, including files changed after the size check. */
internal actual suspend fun readCanvasSource(
    file: PlatformFile,
    maximum: Int,
): ByteArray {
    require(file.size() in 1..maximum.toLong()) { "This file exceeds the supported size limit." }
    // Avoid FileKit's JVM-21 inline wrapper while preserving balanced scoped access on iOS/macOS.
    val scopedAccess = file.startAccessingSecurityScopedResource()
    try {
        return file.source().use { source ->
            val buffer = Buffer()
            while (buffer.size <= maximum) {
                currentCoroutineContext().ensureActive()
                val count = source.readAtMostTo(buffer, minOf(8192L, maximum + 1L - buffer.size))
                if (count == -1L) break
                check(count > 0) { "The selected file stopped producing data." }
            }
            require(buffer.size in 1..maximum.toLong()) { "This file exceeds the supported size limit." }
            buffer.readByteArray()
        }
    } finally {
        if (scopedAccess) file.stopAccessingSecurityScopedResource()
    }
}
