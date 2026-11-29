package com.kotlinfoundation.koko.util.permissions

import androidx.compose.runtime.Composable

/** Combined native discovery permissions, exposed without platform or Calf types in the UI. */
@Composable
expect fun rememberNearbyPermissionState(onResult: (Boolean) -> Unit = {}): AppPermissionState
