import CoreBluetooth

@main
enum IosNearbyRadioTransitionTest {
    static func main() {
        // A foreground session receives a service restart, followed by repeated ready callbacks.
        let foreground = RadioSimulation(requested: true, hasSession: true)
        foreground.observe(.resetting)
        foreground.observe(.unknown)
        foreground.observe(.poweredOn)
        foreground.observe(.poweredOn)
        precondition(foreground.retirements == 1 && foreground.starts == 1)

        // Backgrounding stops public discovery but retains admitted sockets until the radio fails.
        let paused = RadioSimulation(requested: false, hasSession: true)
        paused.observe(.resetting)
        paused.observe(.poweredOff)
        paused.observe(.poweredOn)
        precondition(paused.retirements == 1 && paused.starts == 0)
        paused.requested = true
        paused.observe(.poweredOn)
        precondition(paused.starts == 1)

        let denied = RadioSimulation(requested: true, hasSession: false)
        denied.observe(.poweredOn, authorization: .denied)
        denied.observe(.poweredOn, authorization: .notDetermined)
        precondition(denied.starts == 0)
        denied.observe(.poweredOn, authorization: .allowedAlways)
        precondition(denied.starts == 1)
        precondition(IosNearbyRadioTransition.next(
            state: .poweredOn, authorization: .allowedAlways, discoveryRequested: true, hasSession: true,
            pendingStart: true, startingOrReady: true
        ) == .startDiscovery, "An explicit profile refresh still replaces the announcement")
        print("Passed foreground recovery, paused-session loss, consent, repeated callbacks and profile refresh.")
    }
}

private final class RadioSimulation {
    var requested: Bool
    var hasSession: Bool
    var starts = 0
    var retirements = 0

    init(requested: Bool, hasSession: Bool) {
        self.requested = requested
        self.hasSession = hasSession
    }

    func observe(_ state: CBManagerState, authorization: CBManagerAuthorization = .allowedAlways) {
        let work = IosNearbyRadioTransition.next(
            state: state, authorization: authorization, discoveryRequested: requested, hasSession: hasSession,
            pendingStart: false, startingOrReady: hasSession
        )
        switch work {
        case .radioUnavailable:
            if hasSession { retirements += 1 }
            hasSession = false
        case .startDiscovery:
            starts += 1
            hasSession = true
        case .idle, .waitForPermission:
            break
        }
    }
}
