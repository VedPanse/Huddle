package com.kotlinfoundation.koko.presentation.components.alerts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIUserInterfaceStyle.UIUserInterfaceStyleDark
import platform.UIKit.UIViewController
import platform.UIKit.UIWindowScene
import platform.UIKit.systemBlueColor
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

@Composable
actual fun rememberHuddleSystemAlertPresenter(): HuddleSystemAlertPresenter {
    val presenter = remember { IosHuddleSystemAlertPresenter() }
    DisposableEffect(presenter) {
        onDispose { presenter.close() }
    }
    return presenter
}

/** Presents only from the current foreground scene and releases its UIKit session on cancellation. */
private class IosHuddleSystemAlertPresenter : HuddleSystemAlertPresenter {
    private val presentations = Mutex()
    private var current: IosAlertSession? = null

    override suspend fun present(alert: HuddleSystemAlert): HuddleAlertResult =
        withContext(Dispatchers.Main.immediate) {
            presentations.withLock {
                val host = awaitAlertPresenter() ?: return@withLock HuddleAlertResult.SECONDARY
                val session = IosAlertSession(host, alert)
                current = session
                try {
                    session.awaitResult()
                } finally {
                    withContext(NonCancellable) { session.dismiss() }
                    current = null
                }
            }
        }

    fun close() {
        dispatch_async(dispatch_get_main_queue()) { current?.close() }
    }
}

/** Compose can request its first alert before UIKit attaches the root view to its foreground window. */
private suspend fun awaitAlertPresenter(): UIViewController? =
    withTimeoutOrNull(2_000.milliseconds) {
        var host = alertPresenter()
        while (host == null) {
            delay(16.milliseconds)
            host = alertPresenter()
        }
        host
    }

private fun alertPresenter(): UIViewController? {
    val window =
        UIApplication.sharedApplication.connectedScenes
            .filterIsInstance<UIWindowScene>()
            .firstOrNull { it.activationState == UISceneActivationStateForegroundActive }
            ?.keyWindow
    var controller = window?.rootViewController ?: return null
    while (true) controller = controller.presentedViewController ?: break
    return controller
        .takeUnless { it is UIAlertController || it.isBeingDismissed() || it.isBeingPresented() }
        ?.takeIf { it.viewIfLoaded?.window != null }
}

/** UIKit owns an alert's presentation delegate; results come from its actions and owner cancellation. */
internal class IosAlertSession(
    private val presenter: UIViewController,
    alert: HuddleSystemAlert,
) {
    private val completion = IosAlertCompletion()
    private val controller = UIAlertController.alertControllerWithTitle(alert.title, alert.message, UIAlertControllerStyleAlert)

    init {
        controller.overrideUserInterfaceStyle = UIUserInterfaceStyleDark
        controller.view.tintColor = UIColor.systemBlueColor
        val result = completion
        val primary =
            UIAlertAction.actionWithTitle(alert.primaryLabel, UIAlertActionStyleDefault) {
                result.complete(HuddleAlertResult.PRIMARY)
            }
        controller.addAction(primary)
        controller.addAction(
            UIAlertAction.actionWithTitle(alert.secondaryLabel, UIAlertActionStyleCancel) {
                result.complete(HuddleAlertResult.SECONDARY)
            },
        )
        controller.preferredAction = primary
    }

    suspend fun awaitResult(): HuddleAlertResult =
        suspendCancellableCoroutine { pending ->
            if (!pending.isActive) return@suspendCancellableCoroutine
            completion.pending = pending
            presenter.presentViewController(controller, animated = true) {
                if (controller.presentingViewController == null) completion.complete(HuddleAlertResult.SECONDARY)
            }
        }

    fun close() {
        completion.complete(HuddleAlertResult.SECONDARY)
        controller.dismissViewControllerAnimated(false, null)
    }

    suspend fun dismiss() {
        completion.pending = null
        if (controller.presentingViewController == null) return
        withTimeoutOrNull(2_000.milliseconds) {
            suspendCancellableCoroutine { pending ->
                controller.dismissViewControllerAnimated(false) {
                    if (pending.isActive) pending.resume(Unit)
                }
            }
        }
    }
}

private class IosAlertCompletion {
    var pending: CancellableContinuation<HuddleAlertResult>? = null

    fun complete(result: HuddleAlertResult) {
        val continuation = pending ?: return
        pending = null
        if (continuation.isActive) continuation.resume(result)
    }
}
