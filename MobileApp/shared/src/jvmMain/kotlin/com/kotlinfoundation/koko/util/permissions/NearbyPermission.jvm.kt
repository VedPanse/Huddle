package com.kotlinfoundation.koko.util.permissions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.aakira.napier.Napier
import java.awt.Desktop
import java.net.URI

/** CoreBluetooth owns the native prompt; Settings opens only after an explicit user action. */
@Composable
actual fun rememberNearbyPermissionState(onResult: (Boolean) -> Unit): AppPermissionState =
    remember {
        object : AppPermissionState {
            override val isGranted = true
            override val shouldShowRationale = false

            override fun request() = Unit

            // Desktop providers may throw arbitrary platform exceptions; report without crashing the UI.
            @Suppress("TooGenericExceptionCaught")
            override fun openSettings() {
                if (!System.getProperty("os.name").contains("mac", ignoreCase = true)) return
                try {
                    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                        Desktop.getDesktop().browse(URI("x-apple.systempreferences:com.apple.preference.security?Privacy_Bluetooth"))
                    }
                } catch (error: Exception) {
                    Napier.e("Could not open Bluetooth privacy settings.", error)
                }
            }
        }
    }
