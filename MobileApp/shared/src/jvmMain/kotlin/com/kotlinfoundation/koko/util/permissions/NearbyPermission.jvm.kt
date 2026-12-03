package com.kotlinfoundation.koko.util.permissions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.aakira.napier.Napier

/** CoreBluetooth owns the native prompt; Settings opens only after an explicit user action. */
@Composable
actual fun rememberNearbyPermissionState(onResult: (Boolean) -> Unit): AppPermissionState =
    remember {
        object : AppPermissionState {
            override val isGranted = true
            override val shouldShowRationale = false

            override fun request() = Unit

            override fun openSettings() = openMacSettings("com.apple.preference.security?Privacy_Bluetooth")

            override fun openBluetoothSettings() = openMacSettings("com.apple.BluetoothSettings")
        }
    }

// Desktop providers may throw arbitrary platform exceptions; report without crashing the UI.
@Suppress("TooGenericExceptionCaught")
private fun openMacSettings(destination: String) {
    if (!System.getProperty("os.name").contains("mac", ignoreCase = true)) return
    try {
        ProcessBuilder("/usr/bin/open", "-b", "com.apple.systempreferences", "x-apple.systempreferences:$destination").start()
    } catch (error: Exception) {
        Napier.e("Could not open Bluetooth settings.", error)
    }
}
