package com.kotlinfoundation.koko.util.permissions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBCentralManagerOptionShowPowerAlertKey
import platform.CoreBluetooth.CBManager
import platform.CoreBluetooth.CBManagerAuthorizationAllowedAlways
import platform.CoreBluetooth.CBManagerAuthorizationDenied
import platform.CoreBluetooth.CBManagerAuthorizationNotDetermined
import platform.CoreBluetooth.CBManagerAuthorizationRestricted
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.darwin.NSObject

/** Checks consent without creating a radio manager until the user explicitly requests access. */
@Composable
actual fun rememberNearbyPermissionState(onResult: (Boolean) -> Unit): AppPermissionState {
    val callback by rememberUpdatedState(onResult)
    val permission = remember { IosNearbyPermissionState { callback(it) } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, permission) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) permission.refreshAuthorization()
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(permission) {
        onDispose { permission.close() }
    }
    return permission
}

@OptIn(ExperimentalForeignApi::class)
private class IosNearbyPermissionState(
    private val onResult: (Boolean) -> Unit,
) : AppPermissionState {
    private var authorization by mutableStateOf(CBManager.authorization)
    private var manager: CBCentralManager? = null
    private var authorizationDelegate: BluetoothAuthorizationDelegate? = null
    private var awaitingResult = false

    override val isGranted: Boolean
        get() = authorization == CBManagerAuthorizationAllowedAlways

    override val shouldShowRationale: Boolean
        get() = authorization == CBManagerAuthorizationDenied || authorization == CBManagerAuthorizationRestricted

    override fun request() {
        if (awaitingResult) {
            refreshAuthorization()
            return
        }
        authorization = CBManager.authorization
        if (authorization != CBManagerAuthorizationNotDetermined) {
            onResult(isGranted)
        } else {
            awaitingResult = true
            val delegate = BluetoothAuthorizationDelegate(::refreshAuthorization)
            authorizationDelegate = delegate
            // Allocating the manager requests Bluetooth consent; no scan or advertisement is started.
            manager =
                CBCentralManager(
                    delegate = delegate,
                    queue = null,
                    options = mapOf(CBCentralManagerOptionShowPowerAlertKey to false),
                )
        }
    }

    override fun openSettings() {
        val settings = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(settings, options = emptyMap<Any?, Any>(), completionHandler = null)
    }

    fun refreshAuthorization() {
        authorization = CBManager.authorization
        if (awaitingResult && authorization != CBManagerAuthorizationNotDetermined) {
            awaitingResult = false
            onResult(isGranted)
        }
    }

    fun close() {
        awaitingResult = false
        manager?.delegate = null
        manager = null
        authorizationDelegate?.onUpdate = null
        authorizationDelegate = null
    }
}

@OptIn(ExperimentalForeignApi::class)
private class BluetoothAuthorizationDelegate(
    var onUpdate: (() -> Unit)?,
) : NSObject(),
    CBCentralManagerDelegateProtocol {
    override fun centralManagerDidUpdateState(central: CBCentralManager) {
        onUpdate?.invoke()
    }
}
