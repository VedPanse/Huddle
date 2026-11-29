package com.kotlinfoundation.koko.util.permissions

import androidx.compose.runtime.Composable

/**
 * Local-network access uses the app permission facade. Android 17 introduces this permission;
 * the current Calf modules do not expose it, so its Android adapter uses the native contract.
 * Other targets do not prompt here; platform hosting support is a separate capability.
 */
@Composable
expect fun rememberLocalNetworkPermissionState(onResult: (Boolean) -> Unit = {}): AppPermissionState

/** Granted facade for targets without Android's local-network runtime permission. */
internal object GrantedLocalNetworkPermission : AppPermissionState {
    override val isGranted = true
    override val shouldShowRationale = false

    override fun request() = Unit

    override fun openSettings() = Unit
}
