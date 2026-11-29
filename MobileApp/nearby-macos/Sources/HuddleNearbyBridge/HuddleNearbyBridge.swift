import Foundation
import NearbyConnections

private let sdkRevision = "a2ba4a485152f4ea648e56ab09d4a1a27311487b"
private let maximumLineBytes = 65_536
private let maximumEndpoints = 128

private struct BridgeCommandRequest: Decodable {
    let type: String
    let endpoint: String?
    let base64: String?

    enum CodingKeys: String, CodingKey {
        case type, endpoint, base64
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

    func failure(_ message: String) {
        emit("failure", ["message": String(message.prefix(512))])
    }
}

/// Owns one manager for the process lifetime, so refreshing advertisements retains live connections.
/// The advertised bytes describe a public profile. Activity consent is handled in shared Kotlin.
private final class NearbyBridge: AdvertiserDelegate, DiscovererDelegate, ConnectionManagerDelegate {
    private let configuration: Configuration
    private let events: Events
    private let manager: ConnectionManager
    private let advertiser: Advertiser
    private let discoverer: Discoverer
    private var invitations: [EndpointID: (Bool) -> Void] = [:]
    private var verifications: [EndpointID: (Bool) -> Void] = [:]
    private var approvedEndpoints = Set<EndpointID>()
    private var activeEndpoints = Set<EndpointID>()
    private var discoveredEndpoints = Set<EndpointID>()
    private var discoveryStarted = false
    private var advertisementGeneration = 0
    private var shutdownRequested = false

    init(configuration: Configuration, events: Events) {
        self.configuration = configuration
        self.events = events
        let manager = ConnectionManager(serviceID: configuration.serviceID, strategy: .cluster)
        self.manager = manager
        advertiser = Advertiser(connectionManager: manager)
        discoverer = Discoverer(connectionManager: manager)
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
            refreshAdvertisement(info)
            if !discoveryStarted {
                discoveryStarted = true
                // Explicit BLE selection prevents Wi-Fi LAN, WebRTC or internet fallbacks.
                discoverer.startDiscovery(mediums: [.ble]) { [weak self] error in
                    DispatchQueue.main.async {
                        guard let self = self, let error = error else { return }
                        self.discoveryStarted = false
                        self.events.failure("Bluetooth discovery failed: \(error.localizedDescription)")
                    }
                }
            }
        case "connect":
            guard let endpoint = endpoint(command),
                  let info = decode(command.base64, maximumBytes: configuration.maximumEndpointInfoBytes), !info.isEmpty,
                  activeEndpoints.contains(endpoint) || activeEndpoints.count < maximumEndpoints else {
                return events.failure("Invalid connection request or too many nearby connections")
            }
            // An outbound public-profile request approves its own later verification callback.
            approvedEndpoints.insert(endpoint)
            activeEndpoints.insert(endpoint)
            discoverer.requestConnection(to: endpoint, using: info, mediums: [.ble]) { [weak self] error in
                DispatchQueue.main.async {
                    guard let self = self, let error = error else { return }
                    self.clear(endpoint)
                    self.events.failure("Bluetooth connection failed: \(error.localizedDescription)")
                    self.events.emit("disconnected", ["endpoint": endpoint])
                }
            }
        case "approve":
            guard let endpoint = endpoint(command),
                  activeEndpoints.contains(endpoint) || invitations[endpoint] != nil || verifications[endpoint] != nil else {
                return events.failure("No pending nearby profile connection to approve")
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
            guard let endpoint = endpoint(command),
                  let bytes = decode(command.base64, maximumBytes: configuration.maximumPayloadBytes) else {
                return events.failure("Invalid or oversized nearby byte payload")
            }
            _ = manager.send(bytes, to: [endpoint]) { [events] error in
                if let error = error { events.failure("Bluetooth send failed: \(error.localizedDescription)") }
            }
        case "disconnect":
            guard let endpoint = endpoint(command) else { return events.failure("Invalid endpoint") }
            clear(endpoint)
            manager.disconnect(from: endpoint) { [events] error in
                if let error = error { events.failure("Bluetooth disconnect failed: \(error.localizedDescription)") }
            }
        case "stop-discovery":
            stopDiscovery()
        case "shutdown":
            shutdown()
        default:
            events.failure("Unknown nearby bridge command")
        }
    }

    private func refreshAdvertisement(_ info: Data) {
        advertisementGeneration += 1
        let generation = advertisementGeneration
        // Stopping an advertisement does not stop the manager or its connections.
        advertiser.stopAdvertising { [weak self] _ in
            DispatchQueue.main.async {
                guard let self = self, self.advertisementGeneration == generation, !self.shutdownRequested else { return }
                self.advertiser.startAdvertising(using: info, mediums: [.ble]) { [events = self.events] error in
                    if let error = error { events.failure("Bluetooth advertising failed: \(error.localizedDescription)") }
                }
            }
        }
    }

    private func stopDiscovery() {
        advertisementGeneration += 1
        advertiser.stopAdvertising()
        discoverer.stopDiscovery()
        discoveryStarted = false
        for endpoint in discoveredEndpoints { events.emit("lost", ["endpoint": endpoint]) }
        discoveredEndpoints.removeAll()
    }

    func shutdown() {
        guard !shutdownRequested else { return }
        shutdownRequested = true
        stopDiscovery()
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
        invitations.removeValue(forKey: endpoint)?(false)
        verifications.removeValue(forKey: endpoint)?(false)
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
            return events.failure("Rejected invalid or excess nearby profile connection")
        }
        activeEndpoints.insert(endpointID)
        invitations.removeValue(forKey: endpointID)?(false)
        if approvedEndpoints.contains(endpointID) {
            connectionRequestHandler(true)
        } else {
            invitations[endpointID] = connectionRequestHandler
        }
        events.emit("connection-requested", ["endpoint": endpointID, "base64": context.base64EncodedString()])
    }

    func discoverer(_ discoverer: Discoverer, didFind endpointID: EndpointID, with context: Data) {
        guard !context.isEmpty, context.count <= configuration.maximumEndpointInfoBytes,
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
            return events.failure("Discarded oversized nearby byte payload")
        }
        events.emit("bytes", ["endpoint": endpointID, "base64": data.base64EncodedString()])
    }

    func connectionManager(_ connectionManager: ConnectionManager, didReceive stream: InputStream, withID payloadID: PayloadID, from endpointID: EndpointID, cancellationToken token: CancellationToken) {
        token.cancel()
        stream.close()
        events.failure("Nearby streams are unsupported; use bounded byte payloads")
    }

    func connectionManager(_ connectionManager: ConnectionManager, didStartReceivingResourceWithID payloadID: PayloadID, from endpointID: EndpointID, at localURL: URL, withName name: String, cancellationToken token: CancellationToken) {
        token.cancel()
        events.failure("Nearby files are unsupported; use bounded byte payloads")
    }

    func connectionManager(_ connectionManager: ConnectionManager, didReceiveTransferUpdate update: TransferUpdate, from endpointID: EndpointID, forPayload payloadID: PayloadID) {
        switch update {
        case .failure, .canceled:
            guard activeEndpoints.contains(endpointID) else { return }
            // A failed canonical frame requires reconnect/snapshot recovery; enqueue success
            // alone must not leave the shared canvas accepting edits against stale state.
            clear(endpointID)
            connectionManager.disconnect(from: endpointID)
            events.failure("Bluetooth byte delivery failed. Reconnect to receive the current canvas.")
            events.emit("disconnected", ["endpoint": endpointID])
        case .success, .progress: break
        }
    }

    func connectionManager(_ connectionManager: ConnectionManager, didChangeTo state: ConnectionState, for endpointID: EndpointID) {
        switch state {
        case .connected:
            activeEndpoints.insert(endpointID)
            approvedEndpoints.remove(endpointID)
            events.emit("connected", ["endpoint": endpointID])
        case .disconnected, .rejected:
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
        events.emit("ready", ["mode": "ble", "revision": sdkRevision])
        DispatchQueue.global(qos: .userInitiated).async {
            readCommands(events: events, handle: bridge.handle, end: bridge.shutdown)
        }
        RunLoop.main.run()
        withExtendedLifetime(bridge) {}
    }
}
