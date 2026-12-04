import CoreBluetooth

/// Discovery follows foreground intent. An admitted socket can outlive that intent, but cannot
/// survive Core Bluetooth resetting its service. The SDK owns no retry timer here.
enum IosNearbyRadioTransition {
    case idle, waitForPermission, startDiscovery, radioUnavailable

    static func next(state: CBManagerState, authorization: CBManagerAuthorization, discoveryRequested: Bool,
                     hasSession: Bool, pendingStart: Bool, startingOrReady: Bool) -> Self {
        guard state == .poweredOn else {
            return discoveryRequested || hasSession ? .radioUnavailable : .idle
        }
        guard discoveryRequested else { return .idle }
        guard authorization == .allowedAlways else { return .waitForPermission }
        return pendingStart || !startingOrReady ? .startDiscovery : .idle
    }
}
