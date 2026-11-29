@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.kotlinfoundation.koko.util.canvas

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

private val iosCanvasExportDialog = Mutex()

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
    private val delegate = IosCanvasExportDelegate(::complete)

    suspend fun awaitResult(): Boolean =
        suspendCancellableCoroutine { pending ->
            if (!pending.isActive) return@suspendCancellableCoroutine
            continuation = pending
            picker.delegate = delegate
            picker.presentationController?.delegate = delegate
            presenter.presentViewController(picker, animated = true) {
                if (continuation != null) picker.presentationController?.delegate = delegate
            }
        }

    private fun complete(saved: Boolean) {
        val pending = continuation ?: return
        continuation = null
        if (pending.isActive) pending.resume(saved)
    }

    suspend fun dismiss() {
        continuation = null
        delegate.clear()
        picker.delegate = null
        picker.presentationController?.delegate = null
        if (picker.presentingViewController == null) return
        // UIKit can already be finishing an interactive/system dismissal. Bound the completion
        // wait so an absent callback cannot retain private staging files indefinitely.
        withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine { pending ->
                picker.dismissViewControllerAnimated(false) {
                    if (pending.isActive) pending.resume(Unit)
                }
            }
        }
    }
}

private class IosCanvasExportDelegate(
    private var onResult: ((Boolean) -> Unit)?,
) : NSObject(),
    UIDocumentPickerDelegateProtocol,
    UIAdaptivePresentationControllerDelegateProtocol {
    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>,
    ) {
        onResult?.invoke(didPickDocumentsAtURLs.any { it is NSURL })
    }

    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentAtURL: NSURL,
    ) {
        onResult?.invoke(true)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        onResult?.invoke(false)
    }

    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) {
        onResult?.invoke(false)
    }

    fun clear() {
        onResult = null
    }
}
