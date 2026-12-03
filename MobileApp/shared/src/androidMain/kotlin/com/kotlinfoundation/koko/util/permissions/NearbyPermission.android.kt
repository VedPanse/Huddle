package com.kotlinfoundation.koko.util.permissions

import android.Manifest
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

private const val NEARBY_WIFI_PERMISSION = "android.permission.NEARBY_WIFI_DEVICES"
private const val NEARBY_LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

/** Refreshes the entire native permission group after a request or return from Settings. */
@Composable
actual fun rememberNearbyPermissionState(onResult: (Boolean) -> Unit): AppPermissionState {
    val context = LocalContext.current
    val activity = context.nearbyActivity()
    val permissions = remember(context) { nearbyRuntimePermissions(context.applicationInfo.targetSdkVersion) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val callback by rememberUpdatedState(onResult)

    fun allGranted() = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun needsRationale() = permissions.any { activity?.shouldShowRequestPermissionRationale(it) == true }
    var permissionGranted by remember(context, permissions) { mutableStateOf(allGranted()) }
    var rationale by remember(context, permissions) { mutableStateOf(needsRationale()) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            permissionGranted = allGranted()
            rationale = needsRationale()
            callback(permissionGranted)
        }
    DisposableEffect(lifecycle, context, permissions) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    permissionGranted = allGranted()
                    rationale = needsRationale()
                }
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return remember(context, launcher, permissions) {
        object : AppPermissionState {
            override val isGranted get() = permissionGranted
            override val shouldShowRationale get() = rationale

            override fun request() {
                val missing = permissions.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                if (missing.isEmpty()) {
                    permissionGranted = true
                    callback(true)
                } else {
                    launcher.launch(missing.toTypedArray())
                }
            }

            override fun openSettings() {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }

            override fun openBluetoothSettings() {
                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

private fun nearbyRuntimePermissions(targetSdk: Int): List<String> =
    buildList {
        if (Build.VERSION.SDK_INT >= BLUETOOTH_PERMISSION_API) {
            add(Manifest.permission.BLUETOOTH_ADVERTISE)
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (Build.VERSION.SDK_INT >= NEARBY_WIFI_PERMISSION_API) {
            add(NEARBY_WIFI_PERMISSION)
        } else {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= PRECISE_LOCATION_PERMISSION_API) add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= LOCAL_NETWORK_PERMISSION_API &&
            targetSdk >= LOCAL_NETWORK_PERMISSION_API
        ) {
            add(NEARBY_LOCAL_NETWORK_PERMISSION)
        }
    }

private fun Context.nearbyActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private const val BLUETOOTH_PERMISSION_API = 31
private const val NEARBY_WIFI_PERMISSION_API = 33
private const val PRECISE_LOCATION_PERMISSION_API = 29
private const val LOCAL_NETWORK_PERMISSION_API = 37
