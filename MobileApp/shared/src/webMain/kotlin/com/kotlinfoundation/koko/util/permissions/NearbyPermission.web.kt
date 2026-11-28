package com.kotlinfoundation.koko.util.permissions

import androidx.compose.runtime.Composable

@Composable
actual fun rememberNearbyPermissionState(onResult: (Boolean) -> Unit): AppPermissionState = GrantedNearbyPermission
