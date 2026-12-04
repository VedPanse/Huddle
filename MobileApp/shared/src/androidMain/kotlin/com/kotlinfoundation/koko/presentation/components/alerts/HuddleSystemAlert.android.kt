package com.kotlinfoundation.koko.presentation.components.alerts

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

@Composable
actual fun rememberHuddleSystemAlertPresenter(): HuddleSystemAlertPresenter {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val presenter = remember(context) { AndroidHuddleSystemAlertPresenter(context.alertActivity()) }
    DisposableEffect(lifecycle, presenter) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_DESTROY) presenter.close()
            }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            presenter.close()
        }
    }
    return presenter
}

/** Owns only its current native dialog; no retained strong Activity or permission state is required. */
internal class AndroidHuddleSystemAlertPresenter(
    activity: Activity?,
) : HuddleSystemAlertPresenter {
    private val activity = WeakReference(activity)
    private val presentations = Mutex()
    private var current: AndroidAlertSession? = null

    override suspend fun present(alert: HuddleSystemAlert): HuddleAlertResult =
        withContext(Dispatchers.Main.immediate) {
            presentations.withLock {
                val host =
                    activity.get()?.takeUnless { it.isFinishing || it.isDestroyed }
                        ?: return@withLock HuddleAlertResult.SECONDARY
                val session = AndroidAlertSession(host, alert)
                current = session
                try {
                    session.awaitResult()
                } finally {
                    session.dismiss()
                    current = null
                }
            }
        }

    fun close() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            current?.close()
        } else {
            Handler(Looper.getMainLooper()).post { current?.close() }
        }
    }
}

private class AndroidAlertSession(
    host: Activity,
    alert: HuddleSystemAlert,
) {
    private var continuation: CancellableContinuation<HuddleAlertResult>? = null
    private val dialog =
        AlertDialog
            .Builder(host, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setIcon(host.applicationInfo.icon)
            .setTitle(alert.title)
            .setMessage(alert.message)
            .setPositiveButton(alert.primaryLabel) { _, _ -> complete(HuddleAlertResult.PRIMARY) }
            .setNegativeButton(alert.secondaryLabel) { _, _ -> complete(HuddleAlertResult.SECONDARY) }
            .setOnCancelListener { complete(HuddleAlertResult.SECONDARY) }
            .create()

    suspend fun awaitResult(): HuddleAlertResult =
        suspendCancellableCoroutine { pending ->
            if (!pending.isActive) return@suspendCancellableCoroutine
            continuation = pending
            dialog.setOnDismissListener { complete(HuddleAlertResult.SECONDARY) }
            try {
                dialog.show()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(Color.rgb(0, SYSTEM_BLUE_GREEN, SYSTEM_BLUE_BLUE))
            } catch (_: WindowManager.BadTokenException) {
                complete(HuddleAlertResult.SECONDARY)
            }
        }

    fun close() {
        complete(HuddleAlertResult.SECONDARY)
        dismiss()
    }

    fun dismiss() {
        continuation = null
        dialog.setOnCancelListener(null)
        dialog.setOnDismissListener(null)
        dialog.dismiss()
    }

    private fun complete(result: HuddleAlertResult) {
        val pending = continuation ?: return
        continuation = null
        if (pending.isActive) pending.resume(result)
    }
}

private fun Context.alertActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private const val SYSTEM_BLUE_GREEN = 122
private const val SYSTEM_BLUE_BLUE = 255
