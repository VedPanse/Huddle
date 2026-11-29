package com.kotlinfoundation.koko.util.permissions

import androidx.compose.runtime.Composable

/** Combined native discovery permissions, exposed without platform or Calf types in the UI. */
@Composable
expect fun rememberNearbyPermissionState(onResult: (Boolean) -> Unit = {}): AppPermissionState

/** Native transport capability and permission availability are separate concerns. */
internal object GrantedNearbyPermission : AppPermissionState {
    override val isGranted = true
    override val shouldShowRationale = false

    override fun request() = Unit

    override fun openSettings() = Unit
}
