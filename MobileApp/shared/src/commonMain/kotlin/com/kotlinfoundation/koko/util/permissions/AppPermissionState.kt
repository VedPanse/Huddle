package com.kotlinfoundation.koko.util.permissions

import androidx.compose.runtime.Stable

/** Platform-neutral Nearby/local-network permission state; screens never depend on platform types. */
@Stable
interface AppPermissionState {
    val isGranted: Boolean
    val shouldShowRationale: Boolean

    fun request()

    fun openSettings()

    fun openBluetoothSettings() = openSettings()
}
