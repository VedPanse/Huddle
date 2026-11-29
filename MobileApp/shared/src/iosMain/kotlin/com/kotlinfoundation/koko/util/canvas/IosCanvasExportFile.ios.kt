@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.kotlinfoundation.koko.util.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.temporaryDirectory

/**
 * Supplies populated bytes before opening the native export picker. Only this call's unique staging
 * directory is removed on success, cancel or failure; the destination URL is never accepted here.
 * This export boundary must catch every original failure, including cancellation and native errors,
 * and preserve it if best-effort staging cleanup also fails. A cleanup-only failure must still surface.
 */
@Suppress("TooGenericExceptionCaught", "ThrowingExceptionFromFinally")
internal suspend fun <T> withIosCanvasExportFile(
    bytes: ByteArray,
    suggestedName: String,
    block: suspend (NSURL) -> T,
): T {
    require(bytes.size in 1..CanvasAssetLimits.MAX_EXPORT_BYTES) { "The file exceeds the supported export size limit." }
    val temporary = IosCanvasExportFile(canvasSafeFilename(suggestedName))
    var failure: Throwable? = null
    try {
        withContext(Dispatchers.IO) { temporary.populate(bytes) }
        return block(temporary.file)
    } catch (error: Throwable) {
        failure = error
        throw error
    } finally {
        try {
            withContext(NonCancellable + Dispatchers.IO) { temporary.remove() }
        } catch (cleanup: Throwable) {
            // Cleanup must not turn cancellation (or the real export failure) into another error.
            if (failure != null) failure.addSuppressed(cleanup) else throw cleanup
        }
    }
}

private class IosCanvasExportFile(
    filename: String,
) {
    private val manager = NSFileManager.defaultManager
    private val directory =
        requireNotNull(manager.temporaryDirectory.URLByAppendingPathComponent("huddle-export-${NSUUID().UUIDString}", isDirectory = true))
    val file: NSURL = requireNotNull(directory.URLByAppendingPathComponent(filename, isDirectory = false))
    private var ownsDirectory = false

    suspend fun populate(bytes: ByteArray) {
        check(manager.createDirectoryAtURL(directory, withIntermediateDirectories = false, attributes = null, error = null)) {
            "The temporary export could not be created."
        }
        ownsDirectory = true
        PlatformFile(file).write(bytes)
    }

    fun remove() {
        if (!ownsDirectory) return
        val removed = manager.removeItemAtURL(directory, error = null)
        check(removed || !manager.fileExistsAtPath(requireNotNull(directory.path))) { "The temporary export could not be removed." }
        ownsDirectory = false
    }
}
