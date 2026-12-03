import Foundation
import CoreBluetooth
import NearbyConnections

private let sdkRevision = "a2ba4a485152f4ea648e56ab09d4a1a27311487b"
private let maximumLineBytes = 65_536
private let maximumEndpoints = 128

private struct BridgeCommandRequest: Decodable {
    let type: String
    let endpoint: String?
    let base64: String?
    let requestID: String?
    let generation: Int64?

    enum CodingKeys: String, CodingKey {
        case type, endpoint, base64, generation
        case requestID = "request_id"
    }
}

private struct Configuration {
    let serviceID: String
    let maximumPayloadBytes: Int
    let maximumEndpointInfoBytes: Int

    init(arguments: [String]) throws {
        func value(after flag: String) -> String? {
            guard let index = arguments.firstIndex(of: flag), arguments.indices.contains(index + 1) else { return nil }
            return arguments[index + 1]
        }
        guard let serviceID = value(after: "--service-id"), !serviceID.isEmpty, serviceID.utf8.count <= 128,
              let payload = value(after: "--max-payload-bytes").flatMap(Int.init), (1...32_768).contains(payload),
              let info = value(after: "--max-endpoint-info-bytes").flatMap(Int.init), (1...131).contains(info) else {
            throw BridgeError.invalidConfiguration
        }
        self.serviceID = serviceID
        maximumPayloadBytes = payload
        maximumEndpointInfoBytes = info
    }
}

private enum BridgeError: Error {
    case invalidConfiguration
}

/// Standard output contains only bounded JSON lines. SDK diagnostics use standard error.
private final class Events {
    private let lock = NSLock()

    func emit(_ type: String, _ fields: [String: Any] = [:]) {
        var event = fields
        event["type"] = type
        guard var bytes = try? JSONSerialization.data(withJSONObject: event, options: [.sortedKeys]),
              bytes.count < maximumLineBytes else { return }
        bytes.append(0x0A)
        lock.lock()
        defer { lock.unlock() }
        FileHandle.standardOutput.write(bytes)
    }

    func failure(_ message: String, endpoint: EndpointID? = nil, discoveryStopped: Bool = false, retryable: Bool = true) {
        var fields: [String: Any] = ["message": String(message.prefix(512)), "discovery_stopped": discoveryStopped, "discovery_retryable": retryable]
        fields["endpoint"] = endpoint
        emit("failure", fields)
    }
}

/// Owns one manager for the process lifetime, so refreshing advertisements retains live connections.
/// The advertised bytes describe a public profile. Activity consent is handled in shared Kotlin.
private final class NearbyBridge: NSObject, AdvertiserDelegate, DiscovererDelegate, ConnectionManagerDelegate, CBCentralManagerDelegate {
    private let configuration: Configuration
    private let events: Events
    private let manager: ConnectionManager
    private let advertiser: Advertiser
    private let discoverer: Discoverer
    private var invitations: [EndpointID: (Bool) -> Void] = [:]
    private var verifications: [EndpointID: (Bool) -> Void] = [:]
    private var approvedEndpoints = Set<EndpointID>()
    private var activeEndpoints = Set<EndpointID>()
    private var connectionAttempts: [EndpointID: UUID] = [:]
    private var discoveredEndpoints = Set<EndpointID>()
    private var discoveryStarted = false
    private var discoveryRequested = false
    private var discoveryGeneration = 0
    private var advertisementGeneration = 0
    private var bluetooth: CBCentralManager?
    private var authorizationTimer: Timer?
    private var announcement: Data?
    private var startPending = false
    private var requestedGeneration: Int64?
    private var startupEpoch = 0
    private var startupTimeout: DispatchWorkItem?
    private var retiredPayloads = Set<PayloadID>()
    private var advertisingReady = false
    private var scanningReady = false
    private var lastReadyGeneration: Int?
    private var shutdownRequested = false
    private struct OutgoingPayload {
        let requestID: String
        let endpoint: EndpointID
        let token: CancellationToken
    }
    // Fixed SDK/OS namespaces only. NSError descriptions and userInfo may contain peer data.
    private static let nativeErrorDomains: Set<String> = [
        "com.google.nearby.connections.error", "com.google.nearby.ble.error",
        "CBErrorDomain", "CBATTErrorDomain", "NSCocoaErrorDomain", "NSPOSIXErrorDomain"
    ]
    private var outgoing: [PayloadID: OutgoingPayload] = [:]

    init(configuration: Configuration, events: Events) {
        self.configuration = configuration
        self.events = events
        let manager = ConnectionManager(serviceID: configuration.serviceID, strategy: .cluster)
        self.manager = manager
        advertiser = Advertiser(connectionManager: manager)
        discoverer = Discoverer(connectionManager: manager)
        super.init()
        manager.delegate = self
        advertiser.delegate = self
        discoverer.delegate = self
        manager.enableBLEV2()
    }

    func handle(_ command: BridgeCommandRequest) {
        guard !shutdownRequested else { return }
        switch command.type {
        case "start":
            guard let info = decode(command.base64, maximumBytes: configuration.maximumEndpointInfoBytes), !info.isEmpty else {
                return events.failure("Invalid public-profile announcement")
            }
            requestedGeneration = command.generation
            announcement = info
            discoveryRequested = true
            startPending = true
            requestBluetoothStart()
        case "refresh-discovery":
            refreshDiscovery()
        case "connect":
            guard let endpoint = endpoint(command),
                  let info = decode(command.base64, maximumBytes: configuration.maximumEndpointInfoBytes), !info.isEmpty,
                  activeEndpoints.contains(endpoint) || activeEndpoints.count < maximumEndpoints else {
                return events.failure("Invalid connection request or too many nearby connections", endpoint: endpoint(command))
            }
            // An outbound public-profile request approves its own later verification callback.
            approvedEndpoints.insert(endpoint)
            activeEndpoints.insert(endpoint)
            let attempt = UUID()
            connectionAttempts[endpoint] = attempt
            discoverer.requestConnection(to: endpoint, using: info, mediums: [.ble]) { [weak self] error in
                DispatchQueue.main.async {
                    guard let self = self, let error = error, !self.shutdownRequested,
                          self.connectionAttempts[endpoint] == attempt else { return }
                    self.clear(endpoint)
                    let native = error as NSError
                    var fields: [String: Any] = [
                        "endpoint": endpoint,
                        "message": "Bluetooth connection failed. Try again.",
                        "native_code": Int64(native.code)
                    ]
                    if Self.nativeErrorDomains.contains(native.domain), native.domain.count <= 64 {
                        fields["native_domain"] = native.domain
                    }
                    self.events.emit("failure", fields)
                    self.events.emit("disconnected", ["endpoint": endpoint])
                }
            }
        case "approve":
            guard let endpoint = endpoint(command),
                  activeEndpoints.contains(endpoint) || invitations[endpoint] != nil || verifications[endpoint] != nil else {
                return events.failure("No pending nearby profile connection to approve", endpoint: endpoint(command))
            }
            approvedEndpoints.insert(endpoint)
            // Accepting an invitation may synchronously produce the verification callback.
            invitations.removeValue(forKey: endpoint)?(true)
            verifications.removeValue(forKey: endpoint)?(true)
        case "reject":
            guard let endpoint = endpoint(command) else { return events.failure("Invalid endpoint") }
            clear(endpoint)
            manager.disconnect(from: endpoint)
        case "send":
            guard let requestID = command.requestID, UUID(uuidString: requestID) != nil else {
                return events.failure("Invalid nearby delivery receipt")
            }
            guard let endpoint = endpoint(command), activeEndpoints.contains(endpoint), outgoing.count < 64,
                  let bytes = decode(command.base64, maximumBytes: configuration.maximumPayloadBytes) else {
                return finishSend(requestID, "The nearby connection is unavailable or the byte payload is invalid.")
            }
            var payloadID = Int64.random(in: 1...Int64.max)
            while outgoing[payloadID] != nil || retiredPayloads.contains(payloadID) { payloadID = Int64.random(in: 1...Int64.max) }
            let id = payloadID
            // The SDK completion only confirms enqueueing. Release the Kotlin send on terminal delivery instead.
            let token = manager.send(bytes, to: [endpoint], id: id) { [weak self] error in
                DispatchQueue.main.async {
                    guard let self = self, error != nil, self.outgoing[id]?.requestID == requestID else { return }
                    self.clear(endpoint)
                    self.manager.disconnect(from: endpoint)
                    self.events.emit("disconnected", ["endpoint": endpoint])
                }
            }
            outgoing[id] = OutgoingPayload(requestID: requestID, endpoint: endpoint, token: token)
        case "cancel-send":
            guard let endpoint = endpoint(command), let requestID = command.requestID,
                  outgoing.values.contains(where: { $0.endpoint == endpoint && $0.requestID == requestID }) else { return }
            // An uncertain payload invalidates only this channel; other peers retain their session.
            clear(endpoint)
            manager.disconnect(from: endpoint)
            events.emit("disconnected", ["endpoint": endpoint])
        case "disconnect":
            guard let endpoint = endpoint(command) else { return events.failure("Invalid endpoint") }
            clear(endpoint)
            manager.disconnect(from: endpoint) { [events] error in
                if let error = error { events.failure("Bluetooth disconnect failed: \(error.localizedDescription)", endpoint: endpoint) }
            }
        case "stop-discovery":
            stopDiscovery()
        case "shutdown":
            shutdown()
        default:
            events.failure("Unknown nearby bridge command")
        }
    }

    /// Construction alone starts no radios. START is the foreground consent boundary.
    private func requestBluetoothStart() {
        guard discoveryRequested, !shutdownRequested else { return }
        switch CBManager.authorization {
        case .denied, .restricted:
            pauseForBluetooth("Allow Bluetooth for Huddle in Settings, then try again.")
            return
        case .notDetermined:
            reportDiscovery("WAITING_PERMISSION")
        case .allowedAlways: break
        @unknown default:
            pauseForBluetooth("Bluetooth authorization is unavailable. Try again.")
            return
        }
        if CBManager.authorization == .allowedAlways {
            authorizationTimer?.invalidate()
            authorizationTimer = nil
        }
        if bluetooth == nil {
            // A fresh, undecided authorization is requested by Core Bluetooth itself. An existing
            // Allow/Don't Allow choice remains owned by macOS; Huddle never resets that decision.
            bluetooth = CBCentralManager(delegate: self, queue: .main,
                                         options: [CBCentralManagerOptionShowPowerAlertKey: false])
        }
        updateBluetoothState()
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        guard central === bluetooth else { return }
        updateBluetoothState()
    }

    private func updateBluetoothState() {
        guard discoveryRequested, !shutdownRequested else { return }
        switch CBManager.authorization {
        case .denied, .restricted:
            pauseForBluetooth("Allow Bluetooth for Huddle in Settings, then try again.")
            return
        case .notDetermined:
            reportDiscovery("WAITING_PERMISSION")
            return // Permission decisions never consume the SDK startup deadline.
        case .allowedAlways: break
        @unknown default: return
        }
        guard let bluetooth = bluetooth else { return }
        switch bluetooth.state {
        case .poweredOn:
            guard startPending, let info = announcement else { return }
            startPending = false
            beginStartup()
            refreshAdvertisement(info)
            if !discoveryStarted {
                discoveryGeneration += 1
                startScanning(generation: discoveryGeneration)
            }
        case .poweredOff:
            pauseForBluetooth("Turn on Bluetooth before looking for nearby people.")
        case .unauthorized:
            pauseForBluetooth("Allow Bluetooth for Huddle in Settings, then try again.")
        case .unsupported:
            pauseForBluetooth("Bluetooth is unavailable on this device.", phase: "FAILED")
        case .resetting, .unknown:
            pauseForBluetooth("Bluetooth is restarting. Huddle will continue searching when it is ready.", phase: "WAITING_RADIO")
        @unknown default: break
        }
    }

    private func pauseForBluetooth(_ message: String, phase: String? = nil) {
        startupTimeout?.cancel()
        startupTimeout = nil
        startupEpoch += 1
        startPending = true
        advertisementGeneration += 1
        discoveryGeneration += 1
        advertisingReady = false
        scanningReady = false
        discoveryStarted = false
        advertiser.stopAdvertising()
        discoverer.stopDiscovery()
        let state = phase ?? ((CBManager.authorization == .denied || CBManager.authorization == .restricted) ? "WAITING_PERMISSION" : "WAITING_RADIO")
        reportDiscovery(state, message, retryable: false)
        for endpoint in Array(activeEndpoints) {
            clear(endpoint)
            manager.disconnect(from: endpoint)
            events.emit("disconnected", ["endpoint": endpoint])
        }
        for endpoint in discoveredEndpoints { events.emit("lost", ["endpoint": endpoint]) }
        discoveredEndpoints.removeAll()
        if (CBManager.authorization == .denied || CBManager.authorization == .restricted), authorizationTimer == nil {
            // A denied start has no central delegate yet. Observe only authorization; never reset
            // consent or ask again. Resume the user's retained START after an actual Settings grant.
            authorizationTimer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] timer in
                guard let self = self, self.discoveryRequested, !self.shutdownRequested else {
                    timer.invalidate()
                    return
                }
                if CBManager.authorization == .allowedAlways {
                    timer.invalidate()
                    self.authorizationTimer = nil
                    self.requestBluetoothStart()
                }
            }
        }
    }

    private func reportDiscoveryReady() {
        guard discoveryRequested, !shutdownRequested, advertisingReady, scanningReady,
              lastReadyGeneration != advertisementGeneration else { return }
        lastReadyGeneration = advertisementGeneration
        startupTimeout?.cancel()
        startupTimeout = nil
        reportDiscovery("READY")
    }

    private func reportDiscovery(_ phase: String, _ message: String? = nil, retryable: Bool = true) {
        guard let generation = requestedGeneration else {
            if phase == "READY" { events.emit("discovery-ready") }
            else if let message = message { events.failure(message, discoveryStopped: true, retryable: retryable) }
            return
        }
        var fields: [String: Any] = ["generation": generation, "phase": phase, "discovery_retryable": retryable]
        if let message = message { fields["message"] = message }
        events.emit("discovery-state", fields)
    }

    private func beginStartup() {
        startupEpoch += 1
        let epoch = startupEpoch
        startupTimeout?.cancel()
        reportDiscovery("STARTING")
        let timeout = DispatchWorkItem { [weak self] in
            guard let self = self, self.discoveryRequested, !self.shutdownRequested, self.startupEpoch == epoch else { return }
            self.failStartup("Bluetooth could not start searching. Huddle will retry.")
        }
        startupTimeout = timeout
        DispatchQueue.main.asyncAfter(deadline: .now() + .seconds(10), execute: timeout)
    }

    private func failStartup(_ message: String) {
        startupTimeout?.cancel()
        startupTimeout = nil
        startupEpoch += 1
        advertisementGeneration += 1
        discoveryGeneration += 1
        advertisingReady = false
        scanningReady = false
        discoveryStarted = false
        startPending = true
        advertiser.stopAdvertising()
        discoverer.stopDiscovery()
        reportDiscovery("FAILED", message)
    }

    private func refreshAdvertisement(_ info: Data) {
        advertisementGeneration += 1
        let generation = advertisementGeneration
        advertisingReady = false
        // Stopping an advertisement does not stop the manager or its connections.
        advertiser.stopAdvertising { [weak self] error in
            DispatchQueue.main.async {
                guard let self = self, self.advertisementGeneration == generation, !self.shutdownRequested else { return }
                guard error == nil else { return self.failStartup("Bluetooth advertising could not restart. Try again.") }
                self.advertiser.startAdvertising(using: info, mediums: [.ble]) { [weak self] error in
                    DispatchQueue.main.async {
                        guard let self = self, self.discoveryRequested, !self.shutdownRequested,
                              self.advertisementGeneration == generation else { return }
                        guard error == nil else { return self.failStartup("Bluetooth advertising failed. Try again.") }
                        self.advertisingReady = true
                        self.reportDiscoveryReady()
                    }
                }
            }
        }
    }

    private func stopDiscovery() {
        startupTimeout?.cancel()
        startupTimeout = nil
        startupEpoch += 1
        reportDiscovery("STOPPED")
        authorizationTimer?.invalidate()
        authorizationTimer = nil
        advertisementGeneration += 1
        discoveryGeneration += 1
        discoveryRequested = false
        startPending = false
        advertisingReady = false
        scanningReady = false
        advertiser.stopAdvertising()
        discoverer.stopDiscovery()
        discoveryStarted = false
        for endpoint in discoveredEndpoints { events.emit("lost", ["endpoint": endpoint]) }
        discoveredEndpoints.removeAll()
    }

    private func refreshDiscovery() {
        guard discoveryRequested else { return }
        guard CBManager.authorization == .allowedAlways, bluetooth?.state == .poweredOn else {
            requestBluetoothStart()
            return
        }
        discoveryGeneration += 1
        let generation = discoveryGeneration
        discoveryStarted = false
        scanningReady = false
        // Scanner refresh keeps advertisements and the manager's connected/pending channels alive.
        discoverer.stopDiscovery { [weak self] error in
            DispatchQueue.main.async {
                guard let self = self, self.discoveryRequested, !self.shutdownRequested,
                      self.discoveryGeneration == generation else { return }
                guard error == nil else {
                    return self.events.failure("Bluetooth discovery could not refresh. Try again.", discoveryStopped: true)
                }
                self.startScanning(generation: generation)
            }
        }
    }

    private func startScanning(generation: Int) {
        guard discoveryRequested, !shutdownRequested, discoveryGeneration == generation else { return }
        discoveryStarted = true
        // Explicit BLE selection prevents Wi-Fi LAN, WebRTC or internet fallbacks.
        discoverer.startDiscovery(mediums: [.ble]) { [weak self] error in
            DispatchQueue.main.async {
                guard let self = self, self.discoveryRequested, !self.shutdownRequested,
                      self.discoveryGeneration == generation else { return }
                if error != nil {
                    self.discoveryStarted = false
                    self.scanningReady = false
                    self.failStartup("Bluetooth discovery failed. Try again.")
                } else {
                    self.scanningReady = true
                    self.reportDiscoveryReady()
                }
            }
        }
    }

    func shutdown() {
        guard !shutdownRequested else { return }
        shutdownRequested = true
        stopDiscovery()
        bluetooth?.delegate = nil
        bluetooth = nil
        let endpoints = activeEndpoints
        for endpoint in endpoints {
            clear(endpoint)
            manager.disconnect(from: endpoint)
        }
        // Also releases SDK native threads and radio handles on process exit.
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(150)) { exit(0) }
    }

    private func clear(_ endpoint: EndpointID) {
        approvedEndpoints.remove(endpoint)
        activeEndpoints.remove(endpoint)
        connectionAttempts.removeValue(forKey: endpoint)
        invitations.removeValue(forKey: endpoint)?(false)
        verifications.removeValue(forKey: endpoint)?(false)
        let payloads = outgoing.filter { $0.value.endpoint == endpoint }
        for (id, payload) in payloads {
            outgoing.removeValue(forKey: id)
            retire(id)
            payload.token.cancel()
            finishSend(payload.requestID, "Bluetooth message delivery stopped. Reconnect to receive the current canvas.")
        }
    }

    private func retire(_ id: PayloadID) {
        if retiredPayloads.count >= 256, let oldest = retiredPayloads.first { retiredPayloads.remove(oldest) }
        retiredPayloads.insert(id)
    }

    private func finishSend(_ requestID: String, _ message: String? = nil) {
        var fields: [String: Any] = ["request_id": requestID]
        if let message = message { fields["message"] = message }
        events.emit("send-result", fields)
    }

    private func endpoint(_ command: BridgeCommandRequest) -> EndpointID? {
        guard let endpoint = command.endpoint, !endpoint.isEmpty, endpoint.utf8.count <= 128 else { return nil }
        return endpoint
    }

    private func decode(_ encoded: String?, maximumBytes: Int) -> Data? {
        guard let encoded = encoded, encoded.utf8.count <= ((maximumBytes + 2) / 3) * 4,
              let bytes = Data(base64Encoded: encoded), bytes.count <= maximumBytes else { return nil }
        return bytes
    }

    func advertiser(_ advertiser: Advertiser, didReceiveConnectionRequestFrom endpointID: EndpointID, with context: Data, connectionRequestHandler: @escaping (Bool) -> Void) {
        guard !shutdownRequested, !context.isEmpty, context.count <= configuration.maximumEndpointInfoBytes,
              activeEndpoints.contains(endpointID) || activeEndpoints.count < maximumEndpoints else {
            connectionRequestHandler(false)
            return events.failure("Rejected invalid or excess nearby profile connection", endpoint: endpointID)
        }
        activeEndpoints.insert(endpointID)
        // An incoming (possibly nonce-winning) attempt supersedes a previous outgoing completion.
        connectionAttempts.removeValue(forKey: endpointID)
        invitations.removeValue(forKey: endpointID)?(false)
        if approvedEndpoints.contains(endpointID) {
            connectionRequestHandler(true)
        } else {
            invitations[endpointID] = connectionRequestHandler
        }
        events.emit("connection-requested", ["endpoint": endpointID, "base64": context.base64EncodedString()])
    }

    func discoverer(_ discoverer: Discoverer, didFind endpointID: EndpointID, with context: Data) {
        guard !shutdownRequested, discoveryStarted, !context.isEmpty, context.count <= configuration.maximumEndpointInfoBytes,
              discoveredEndpoints.contains(endpointID) || discoveredEndpoints.count < maximumEndpoints else { return }
        discoveredEndpoints.insert(endpointID)
        events.emit("found", ["endpoint": endpointID, "base64": context.base64EncodedString()])
    }

    func discoverer(_ discoverer: Discoverer, didLose endpointID: EndpointID) {
        discoveredEndpoints.remove(endpointID)
        events.emit("lost", ["endpoint": endpointID])
    }

    func connectionManager(_ connectionManager: ConnectionManager, didReceive verificationCode: String, from endpointID: EndpointID, verificationHandler: @escaping (Bool) -> Void) {
        if approvedEndpoints.contains(endpointID) {
            verificationHandler(true)
        } else {
            verifications.removeValue(forKey: endpointID)?(false)
            verifications[endpointID] = verificationHandler
        }
    }

    func connectionManager(_ connectionManager: ConnectionManager, didReceive data: Data, withID payloadID: PayloadID, from endpointID: EndpointID) {
        guard data.count <= configuration.maximumPayloadBytes else {
            return events.failure("Discarded oversized nearby byte payload", endpoint: endpointID)
        }
        events.emit("bytes", ["endpoint": endpointID, "base64": data.base64EncodedString()])
    }

    func connectionManager(_ connectionManager: ConnectionManager, didReceive stream: InputStream, withID payloadID: PayloadID, from endpointID: EndpointID, cancellationToken token: CancellationToken) {
        token.cancel()
        stream.close()
        events.failure("Nearby streams are unsupported; use bounded byte payloads", endpoint: endpointID)
    }

    func connectionManager(_ connectionManager: ConnectionManager, didStartReceivingResourceWithID payloadID: PayloadID, from endpointID: EndpointID, at localURL: URL, withName name: String, cancellationToken token: CancellationToken) {
        token.cancel()
        events.failure("Nearby files are unsupported; use bounded byte payloads", endpoint: endpointID)
    }

    func connectionManager(_ connectionManager: ConnectionManager, didReceiveTransferUpdate update: TransferUpdate, from endpointID: EndpointID, forPayload payloadID: PayloadID) {
        guard !retiredPayloads.contains(payloadID) else { return }
        switch update {
        case .failure, .canceled:
            // Nearby reports both directions here. Only the sender owns the delivery receipt
            // and can associate this failure with a pending frame on the current connection.
            guard outgoing[payloadID]?.endpoint == endpointID else { return }
            clear(endpointID)
            connectionManager.disconnect(from: endpointID)
            events.emit("failure", ["endpoint": endpointID, "message": "Bluetooth byte delivery failed. Reconnect to receive the current canvas."])
            events.emit("disconnected", ["endpoint": endpointID])
        case .success:
            if outgoing[payloadID]?.endpoint == endpointID, let payload = outgoing.removeValue(forKey: payloadID) {
                retire(payloadID)
                finishSend(payload.requestID)
            }
        case .progress: break
        }
    }

    func connectionManager(_ connectionManager: ConnectionManager, didChangeTo state: ConnectionState, for endpointID: EndpointID) {
        switch state {
        case .connected:
            activeEndpoints.insert(endpointID)
            connectionAttempts.removeValue(forKey: endpointID)
            approvedEndpoints.remove(endpointID)
            events.emit("connected", ["endpoint": endpointID])
        case .disconnected, .rejected:
            guard activeEndpoints.contains(endpointID) else { return }
            clear(endpointID)
            events.emit("disconnected", ["endpoint": endpointID])
        case .connecting: break
        }
    }
}

/// Rejects oversized input without first allocating an unbounded line.
private func readCommands(events: Events, handle: @escaping (BridgeCommandRequest) -> Void, end: @escaping () -> Void) {
    var line = Data()
    var droppingOversizedLine = false
    let decoder = JSONDecoder()
    let pendingCommands = DispatchSemaphore(value: 64)
    while true {
        let chunk = FileHandle.standardInput.availableData
        if chunk.isEmpty { break }
        for byte in chunk {
            if byte == 0x0A {
                if !droppingOversizedLine && !line.isEmpty {
                    do {
                        let command = try decoder.decode(BridgeCommandRequest.self, from: line)
                        pendingCommands.wait()
                        DispatchQueue.main.async {
                            defer { pendingCommands.signal() }
                            handle(command)
                        }
                    } catch {
                        events.failure("Invalid nearby bridge JSON command")
                    }
                }
                line.removeAll(keepingCapacity: true)
                droppingOversizedLine = false
            } else if !droppingOversizedLine {
                if line.count < maximumLineBytes {
                    line.append(byte)
                } else {
                    line.removeAll(keepingCapacity: true)
                    droppingOversizedLine = true
                    events.failure("Nearby bridge command exceeds the line limit")
                }
            }
        }
    }
    DispatchQueue.main.async { end() }
}

@main
private enum HuddleNearbyBridgeMain {
    static func main() {
        if CommandLine.arguments.contains("--show-system-alert") {
            exit(HuddleSystemAlertMode.run())
        }
        let events = Events()
        // This path does not instantiate Nearby/Core Bluetooth or request a permission.
        guard CommandLine.arguments.contains("--enable-radio") && !CommandLine.arguments.contains("--dry-run") else {
            events.emit("ready", ["mode": "dry-run", "nativeSDKLinked": true, "radiosStarted": false, "revision": sdkRevision])
            return
        }
        let configuration: Configuration
        do {
            configuration = try Configuration(arguments: CommandLine.arguments)
        } catch {
            events.failure("Missing or invalid --service-id/--max-payload-bytes/--max-endpoint-info-bytes")
            exit(2)
        }
        let bridge = NearbyBridge(configuration: configuration, events: events)
        events.emit("ready", ["mode": "ble", "revision": sdkRevision, "delivery_ack": true])
        DispatchQueue.global(qos: .userInitiated).async {
            readCommands(events: events, handle: bridge.handle, end: bridge.shutdown)
        }
        RunLoop.main.run()
        withExtendedLifetime(bridge) {}
    }
}
