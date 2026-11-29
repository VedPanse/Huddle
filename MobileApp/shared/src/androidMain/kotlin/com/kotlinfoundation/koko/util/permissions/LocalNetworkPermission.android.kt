package com.kotlinfoundation.koko.util.permissions

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

@Composable
actual fun rememberLocalNetworkPermissionState(onResult: (Boolean) -> Unit): AppPermissionState {
    if (Build.VERSION.SDK_INT < LOCAL_NETWORK_PERMISSION_API) return GrantedLocalNetworkPermission
    val context = LocalContext.current
    val activity = context.findActivity()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val callback by rememberUpdatedState(onResult)

    fun granted() = context.checkSelfPermission(LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED
    var permissionGranted by remember { mutableStateOf(granted()) }
    var rationale by remember { mutableStateOf(activity?.shouldShowRequestPermissionRationale(LOCAL_NETWORK_PERMISSION) == true) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { accepted ->
            permissionGranted = accepted
            rationale = activity?.shouldShowRequestPermissionRationale(LOCAL_NETWORK_PERMISSION) == true
            callback(accepted)
        }
    DisposableEffect(lifecycle, context) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    permissionGranted = granted()
                    rationale = activity?.shouldShowRequestPermissionRationale(LOCAL_NETWORK_PERMISSION) == true
                }
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return remember(context, launcher) {
        object : AppPermissionState {
            override val isGranted get() = permissionGranted
            override val shouldShowRationale get() = rationale

            override fun request() = launcher.launch(LOCAL_NETWORK_PERMISSION)

            override fun openSettings() {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private const val LOCAL_NETWORK_PERMISSION_API = 37
