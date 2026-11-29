package com.kotlinfoundation.koko.util.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.w3c.dom.HTMLAnchorElement
import org.w3c.dom.url.URL
import org.w3c.files.File

internal expect fun canvasBrowserFile(
    bytes: ByteArray,
    name: String,
): File

private const val MAX_PENDING_BROWSER_DOWNLOADS = 8
private const val MAX_RETAINED_BROWSER_BYTES = 32L * 1024 * 1024
private const val BROWSER_DOWNLOAD_RETENTION_MILLIS = 60_000

// All access runs on Main, including expiry callbacks. Admission bounds Blob memory even when
// a background tab's timers are throttled; URLs are never evicted during a possible handoff.
private val pendingBrowserDownloads = LinkedHashMap<String, Int>()

/**
 * Requests a browser download only after the user's explicit save action. A successful request does
 * not certify a completed filesystem write: browsers do not expose that completion or cancellation.
 * At most eight URLs / 32 MiB remain live. Their delayed cleanup outlives coroutine cancellation;
 * failed requests revoke immediately. Timer throttling cannot grow the retained-memory budget.
 */
internal actual suspend fun saveCanvasBytes(
    bytes: ByteArray,
    suggestedName: String,
): Boolean {
    require(bytes.size in 1..CanvasAssetLimits.MAX_EXPORT_BYTES) { "This download exceeds the supported size limit." }
    return withContext(Dispatchers.Main) {
        currentCoroutineContext().ensureActive()
        val retainedBytes = pendingBrowserDownloads.values.sumOf { it.toLong() }
        check(
            pendingBrowserDownloads.size < MAX_PENDING_BROWSER_DOWNLOADS &&
                bytes.size.toLong() <= MAX_RETAINED_BROWSER_BYTES - retainedBytes,
        ) {
            "Wait for current downloads to start before saving another file."
        }
        val body = requireNotNull(document.body) { "The browser download page is not ready." }
        val anchor = document.createElement("a") as HTMLAnchorElement
        val name = canvasSafeFilename(suggestedName)
        val url = URL.createObjectURL(canvasBrowserFile(bytes, name))
        pendingBrowserDownloads[url] = bytes.size
        var handedOff = false
        try {
            anchor.href = url
            anchor.download = name
            anchor.style.display = "none"
            body.appendChild(anchor)
            anchor.click()
            window.setTimeout({
                releaseBrowserDownload(url)
                null
            }, BROWSER_DOWNLOAD_RETENTION_MILLIS)
            handedOff = true
            true
        } finally {
            anchor.remove()
            if (!handedOff) releaseBrowserDownload(url)
        }
    }
}

private fun releaseBrowserDownload(url: String) {
    URL.revokeObjectURL(url)
    pendingBrowserDownloads.remove(url)
}
