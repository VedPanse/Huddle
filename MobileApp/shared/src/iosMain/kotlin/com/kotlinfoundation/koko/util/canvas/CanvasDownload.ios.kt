package com.kotlinfoundation.koko.util.canvas

import com.kotlinfoundation.koko.util.isDebug
import com.kotlinfoundation.koko.util.logging.AppLogger
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.Foundation.NSURL
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIPresentationController
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIViewController
import platform.UIKit.UIWindowScene
import platform.UIKit.presentationController
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

private val iosCanvasExportDialog = Mutex()

internal enum class IosCanvasExportDestination {
    DESTINATION,
    SOURCE,
    STAGING,
    MISSING,
    INVALID,
}

/** Export callbacks must identify the new copy, outside this call's private staging directory. */
internal fun classifyIosCanvasExportDestination(
    source: NSURL,
    selectedUrls: List<*>,
): IosCanvasExportDestination {
    if (selectedUrls.isEmpty()) return IosCanvasExportDestination.MISSING
    return validExportPaths(source, selectedUrls)?.let { (sourcePath, selectedPath) ->
        val stagingPath = sourcePath.substringBeforeLast('/')
        when {
            selectedPath == sourcePath -> IosCanvasExportDestination.SOURCE
            selectedPath == stagingPath || selectedPath.startsWith("$stagingPath/") -> IosCanvasExportDestination.STAGING
            else -> IosCanvasExportDestination.DESTINATION
        }
    } ?: IosCanvasExportDestination.INVALID
}

private fun validExportPaths(
    source: NSURL,
    selectedUrls: List<*>,
): Pair<String, String>? {
    if (selectedUrls.size != 1) return null
    return (selectedUrls.single() as? NSURL)?.let { selected ->
        normalizedExportPath(source)?.let { sourcePath ->
            normalizedExportPath(selected)?.let { selectedPath -> sourcePath to selectedPath }
        }
    }
}

/** Only an explicit Cancel/dismiss callback passes null; an empty picked-URL callback is a failure. */
internal fun iosCanvasExportResult(
    source: NSURL,
    selectedUrls: List<*>?,
): Result<Boolean> =
    runCatching {
        if (selectedUrls == null) return@runCatching false
        check(classifyIosCanvasExportDestination(source, selectedUrls) == IosCanvasExportDestination.DESTINATION) {
            "The system did not confirm a destination for the exported file."
        }
        true
    }

private fun normalizedExportPath(url: NSURL): String? =
    if (url.fileURL) url.URLByResolvingSymlinksInPath?.URLByStandardizingPath?.path else null

private fun logIosCanvasExport(message: String) {
    if (isDebug) AppLogger.d("HuddleCanvasExport: $message")
}

/** The system copies a complete private staging file; picked destinations are never modified here. */
internal actual suspend fun saveCanvasBytes(
    bytes: ByteArray,
    suggestedName: String,
): Boolean =
    iosCanvasExportDialog.withLock {
        withIosCanvasExportFile(bytes, suggestedName) { file ->
            withContext(Dispatchers.Main.immediate) {
                val session = IosCanvasExportSession(requireExportPresenter(), file)
                try {
                    session.awaitResult()
                } finally {
                    // The caller's cancellation must still dismiss its own native picker and then
                    // release staging bytes. It never resumes the call as a successful export.
                    withContext(NonCancellable) { session.dismiss() }
                }
            }
        }
    }

private fun requireExportPresenter(): UIViewController {
    val window =
        UIApplication.sharedApplication.connectedScenes
            .filterIsInstance<UIWindowScene>()
            .firstOrNull { it.activationState == UISceneActivationStateForegroundActive }
            ?.keyWindow
    var controller = requireNotNull(window?.rootViewController) { "Open Huddle before exporting a file." }
    while (true) controller = controller.presentedViewController ?: return controller
}

/** A local session retains its delegates until dismissal, including coroutine cancellation. */
private class IosCanvasExportSession(
    private val presenter: UIViewController,
    source: NSURL,
) {
    private val picker = UIDocumentPickerViewController(forExportingURLs = listOf(source), asCopy = true)
    private var continuation: CancellableContinuation<Boolean>? = null
    private val delegate = IosCanvasExportDelegate(source, ::complete)

    suspend fun awaitResult(): Boolean =
        suspendCancellableCoroutine { pending ->
            if (!pending.isActive) return@suspendCancellableCoroutine
            continuation = pending
            picker.delegate = delegate
            picker.presentationController?.delegate = delegate
            logIosCanvasExport(
                "event=present mode=${picker.documentPickerMode} presenter=${presenter::class.simpleName} " +
                    "attached=${presenter.viewIfLoaded?.window != null}",
            )
            presenter.presentViewController(picker, animated = true) {
                logIosCanvasExport(
                    "event=presented mode=${picker.documentPickerMode} attached=${picker.viewIfLoaded?.window != null} " +
                        "presenting=${picker.presentingViewController != null}",
                )
                if (continuation != null) picker.presentationController?.delegate = delegate
            }
        }

    private fun complete(result: Result<Boolean>) {
        val pending = continuation ?: return
        continuation = null
        if (pending.isActive) pending.resumeWith(result)
    }

    suspend fun dismiss() {
        continuation = null
        delegate.clear()
        picker.delegate = null
        picker.presentationController?.delegate = null
        if (picker.presentingViewController == null) return
        // UIKit can already be finishing an interactive/system dismissal. Bound the completion
        // wait so an absent callback cannot retain private staging files indefinitely.
        withTimeoutOrNull(EXPORT_DISMISS_TIMEOUT_MILLIS.milliseconds) {
            suspendCancellableCoroutine { pending ->
                picker.dismissViewControllerAnimated(false) {
                    if (pending.isActive) pending.resume(Unit)
                }
            }
        }
    }
}

private class IosCanvasExportDelegate(
    private val source: NSURL,
    private var onResult: ((Result<Boolean>) -> Unit)?,
) : NSObject(),
    UIDocumentPickerDelegateProtocol,
    UIAdaptivePresentationControllerDelegateProtocol {
    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>,
    ) {
        selected(controller, "didPickDocumentsAtURLs", didPickDocumentsAtURLs)
    }

    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentAtURL: NSURL,
    ) {
        selected(controller, "didPickDocumentAtURL", listOf(didPickDocumentAtURL))
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        selected(controller, "documentPickerWasCancelled", null)
    }

    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) {
        val controller = presentationController.presentedViewController as? UIDocumentPickerViewController
        selected(controller, "presentationControllerDidDismiss", null)
    }

    private fun selected(
        controller: UIDocumentPickerViewController?,
        selector: String,
        urls: List<*>?,
    ) {
        // Never throw a Kotlin validation error through UIKit's Objective-C delegate boundary.
        val result =
            runCatching {
                val category = urls?.let { classifyIosCanvasExportDestination(source, it).name } ?: "CANCELLED"
                logIosCanvasExport(
                    "callback=$selector mode=${controller?.documentPickerMode} count=${urls?.size ?: 0} category=$category",
                )
                iosCanvasExportResult(source, urls).getOrThrow()
            }
        onResult?.invoke(result)
    }

    fun clear() {
        onResult = null
    }
}

private const val EXPORT_DISMISS_TIMEOUT_MILLIS = 2_000L
