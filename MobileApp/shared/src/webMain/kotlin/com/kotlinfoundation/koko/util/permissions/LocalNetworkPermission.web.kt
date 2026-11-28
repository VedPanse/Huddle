package com.kotlinfoundation.koko.util.permissions

import androidx.compose.runtime.Composable

@Composable
actual fun rememberLocalNetworkPermissionState(onResult: (Boolean) -> Unit): AppPermissionState = GrantedLocalNetworkPermission
