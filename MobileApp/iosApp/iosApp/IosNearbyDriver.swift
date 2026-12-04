import CoreBluetooth
import Foundation
import NearbyConnections
import Shared
import UIKit

/// The simulator has no physical Bluetooth transport. Creating a driver never starts its radios.
final class IosNearbyDriverFactoryImpl: NSObject, IosNearbyDriverFactory {
    var isSupported: Bool {
        #if targetEnvironment(simulator)
        return false
        #else
        return true
        #endif
    }

    func create() -> NativeNearbyDriver { IosNearbyDriver() }
}

/// The only iOS owner of the pinned Nearby SDK. Profile approval is distinct from activity consent,
/// which remains entirely in the shared repository. All native state and callbacks use the main queue.
private final class IosNearbyDriver: NSObject, NativeNearbyDriver, CBCentralManagerDelegate,
    AdvertiserDelegate, DiscovererDelegate, ConnectionManagerDelegate {
    private static let serviceID = NearbyConfiguration.shared.SERVICE_ID
    private static let maximumPayloadBytes = Int(NearbyConfiguration.shared.MAX_PAYLOAD_BYTES)
    private static let maximumEndpointInfoBytes = Int(NearbyConfiguration.shared.MAX_ENDPOINT_INFO_BYTES)
    private static let maximumEndpoints = 128
    private static let maximumPendingCommands = 64
    private static let maximumOutgoingPayloads = 64

    private typealias Completion = (String?) -> Void

    private struct WaitingSend {
        let commandID: UUID
        let endpoint: EndpointID
        let data: Data
    }

    private struct OutgoingPayload {
        let commandID: UUID
        let endpoint: EndpointID
        let token: NearbyConnections.CancellationToken
    }

    private var listener: NativeNearbyListener?
    private var bluetooth: CBCentralManager?
    private var manager: ConnectionManager?
    private var advertiser: Advertiser?
    private var discoverer: Discoverer?
    private var completions: [UUID: Completion] = [:]
    private var pendingStart: UUID?
    private var startCommand: UUID?
    private var requestedInfo: Data?
    private var requestedGeneration: Int64 = 0
    private var discoveryRequested: Bool { requestedInfo != nil }
    private var startupTimeout: DispatchWorkItem?
    private var advertisingReady = false
    private var scanningReady = false
    private var deliveryCommands: [String: UUID] = [:]
    private var retiredPayloads = Set<PayloadID>()
    private var waitingSend: WaitingSend?
    private var outgoing: [PayloadID: OutgoingPayload] = [:]
    private var invitations: [EndpointID: (Bool) -> Void] = [:]
    private var verifications: [EndpointID: (Bool) -> Void] = [:]
    private var connectionAttempts: [EndpointID: UUID] = [:]
    private var approvedEndpoints = Set<EndpointID>()
    private var activeEndpoints = Set<EndpointID>()
    private var connectedEndpoints = Set<EndpointID>()
    private var discoveredEndpoints = Set<EndpointID>()
    private var discovering = false
    private var advertisementGeneration = 0
    private var discoveryGeneration = 0
    private var closed = false

    func setListener(listener: NativeNearbyListener?) {
        onMain { self.listener = self.closed ? nil : listener }
    }

    func execute(command: NativeNearbyCommand, endpointId: String?, bytes: KotlinByteArray?,
                 completion: @escaping (String?) -> Void) {
        onMain {
            guard !self.closed else {
                completion("Nearby sharing has closed. Reopen Huddle to retry.")
                return
            }
            guard self.completions.count < Self.maximumPendingCommands else {
                completion("Too many nearby operations are waiting.")
                return
            }
            let id = UUID()
            self.completions[id] = completion
            self.perform(command, endpoint: endpointId, bytes: bytes, id: id)
        }
    }

    func startDiscovery(endpointInfo: KotlinByteArray, generation: Int64, completion: @escaping (String?) -> Void) {
        onMain {
            guard !self.closed, self.completions.count < Self.maximumPendingCommands else {
                return completion("Nearby operations are busy. Wait before trying again.")
            }
            self.requestedGeneration = generation
            let id = UUID()
            self.completions[id] = { _ in }
            self.perform(.start, endpoint: nil, bytes: endpointInfo, id: id)
            completion(nil)
        }
    }

    func send(endpointId: String, bytes: KotlinByteArray, deliveryId: String, completion: @escaping (String?) -> Void) {
        onMain {
            guard !self.closed, self.deliveryCommands[deliveryId] == nil,
                  self.completions.count < Self.maximumPendingCommands else {
                return completion("Nearby delivery is unavailable or already pending.")
            }
            let id = UUID()
            self.deliveryCommands[deliveryId] = id
            self.completions[id] = completion
            self.perform(.send, endpoint: endpointId, bytes: bytes, id: id)
        }
    }

    func cancelSend(endpointId: String, deliveryId: String) {
        onMain {
            guard let id = self.deliveryCommands[deliveryId],
                  self.outgoing.values.contains(where: { $0.commandID == id && $0.endpoint == endpointId }) ||
                    (self.waitingSend?.commandID == id && self.waitingSend?.endpoint == endpointId) else { return }
            self.clear(endpointId)
            self.manager?.disconnect(from: endpointId)
            self.listener?.disconnected(endpointId: endpointId)
        }
    }

    func close() {
        onMain {
            guard !self.closed else { return }
            self.closed = true
            self.requestedInfo = nil
            self.resetSession(notify: false)
            self.bluetooth?.delegate = nil
            self.bluetooth = nil
            self.listener = nil
            self.finishAll("Nearby sharing has closed.")
        }
    }

    private func perform(_ command: NativeNearbyCommand, endpoint: String?, bytes: KotlinByteArray?, id: UUID) {
        if command == .start {
            guard let info = Self.data(bytes, maximum: Self.maximumEndpointInfoBytes), !info.isEmpty else {
                return finish(id, "Invalid public-profile announcement.")
            }
            if let previous = startCommand { finish(previous, "Nearby discovery was restarted.") }
            startCommand = id
            requestedInfo = info
            traceRadio("start_requested")
            startupTimeout?.cancel()
            pendingStart = id
            if bluetooth == nil {
                bluetooth = CBCentralManager(delegate: self, queue: .main,
                                             options: [CBCentralManagerOptionShowPowerAlertKey: false])
            }
            guard CBManager.authorization != .denied && CBManager.authorization != .restricted else {
                let message = "Allow Bluetooth for Huddle in Settings to find people nearby."
                reportDiscovery(.waitingPermission, message, retryable: false)
                pendingStart = nil
                return finish(id, message)
            }
            reportDiscovery(CBManager.authorization == .notDetermined ? .waitingPermission : .waitingRadio)
            updateBluetoothState()
            return
        }
        if command == .stopDiscovery {
            stopDiscovery(id: id)
            return
        }
        if command == .refreshDiscovery {
            refreshDiscovery(id: id)
            return
        }
        guard let endpoint = endpoint, Self.validEndpoint(endpoint) else {
            return finish(id, "Invalid nearby endpoint.")
        }
        guard let manager = manager, bluetooth?.state == .poweredOn else {
            return finish(id, "Turn on Bluetooth and retry nearby discovery.")
        }
        if command == .connect {
            guard let info = Self.data(bytes, maximum: Self.maximumEndpointInfoBytes), !info.isEmpty,
                  activeEndpoints.contains(endpoint) || activeEndpoints.count < Self.maximumEndpoints else {
                return finish(id, "Invalid connection request or too many nearby connections.")
            }
            activeEndpoints.insert(endpoint)
            approvedEndpoints.insert(endpoint)
            let attempt = UUID()
            connectionAttempts[endpoint] = attempt
            discoverer?.requestConnection(to: endpoint, using: info, mediums: [.ble]) { [weak self] error in
                self?.onMain {
                    guard let self = self, !self.closed, self.manager === manager,
                          self.completions[id] != nil else { return }
                    // Nearby's tie-break can replace an outbound attempt with an incoming one.
                    // Its later failure must not clear the winning connection or report stale failure.
                    guard self.connectionAttempts[endpoint] == attempt else {
                        return self.finish(id, nil)
                    }
                    if error != nil {
                        self.clear(endpoint)
                        self.listener?.disconnected(endpointId: endpoint)
                    }
                    self.finish(id, error == nil ? nil : "Bluetooth connection failed. Try again.")
                }
            }
        } else if command == .approve {
            guard activeEndpoints.contains(endpoint) || invitations[endpoint] != nil || verifications[endpoint] != nil else {
                return finish(id, "No nearby profile connection is waiting for approval.")
            }
            approvedEndpoints.insert(endpoint)
            // Accepting can synchronously call the verification delegate.
            invitations.removeValue(forKey: endpoint)?(true)
            verifications.removeValue(forKey: endpoint)?(true)
            finish(id, nil)
        } else if command == .reject || command == .disconnect {
            clear(endpoint)
            manager.disconnect(from: endpoint) { [weak self] error in
                self?.onMain { self?.finish(id, error == nil ? nil : "Bluetooth disconnect failed.") }
            }
        } else if command == .send {
            guard connectedEndpoints.contains(endpoint),
                  let data = Self.data(bytes, maximum: Self.maximumPayloadBytes) else {
                return finish(id, "The nearby connection is unavailable or the message is too large.")
            }
            let send = WaitingSend(commandID: id, endpoint: endpoint, data: data)
            if outgoing.count < Self.maximumOutgoingPayloads {
                sendBytes(send)
            } else if waitingSend == nil {
                // Native dispatch is serialized and Kotlin bounds concurrent delivery waits.
                // Keep the SDK's native outgoing queue bounded as a second line of defense.
                waitingSend = send
            } else {
                finish(id, "Nearby transfer capacity is full. Try again.")
            }
        } else {
            finish(id, "Unsupported nearby operation.")
        }
    }

    private func updateBluetoothState() {
        guard !closed, let bluetooth = bluetooth else { return }
        let transition = IosNearbyRadioTransition.next(
            state: bluetooth.state, authorization: CBManager.authorization, discoveryRequested: discoveryRequested,
            hasSession: manager != nil, pendingStart: pendingStart != nil,
            startingOrReady: startCommand != nil || (advertisingReady && scanningReady)
        )
        switch transition {
        case .idle:
            return
        case .waitForPermission:
            reportDiscovery(.waitingPermission)
            return
        case .startDiscovery:
            guard let info = requestedInfo else { return }
            let id = pendingStart ?? UUID()
            if pendingStart == nil { completions[id] = { _ in } }
            startCommand = id
            pendingStart = nil
            startDiscovery(info: info, id: id)
            return
        case .radioUnavailable:
            break
        }

        switch bluetooth.state {
        case .poweredOn:
            return
        case .unknown:
            if manager != nil {
                resetSession(notify: true)
                finishAll("Bluetooth is restarting.")
            }
            if discoveryRequested {
                reportDiscovery(CBManager.authorization == .notDetermined ? .waitingPermission : .waitingRadio)
            }
        case .poweredOff, .unauthorized, .unsupported, .resetting:
            let phase: NearbyDiscoveryPhase = bluetooth.state == .unauthorized ? .waitingPermission : .waitingRadio
            let message: String
            switch bluetooth.state {
            case .poweredOff: message = "Turn on Bluetooth to find people nearby."
            case .unauthorized: message = "Allow Bluetooth for Huddle in Settings to find people nearby."
            case .unsupported: message = "This device does not support nearby Bluetooth sharing."
            default: message = "Bluetooth is restarting. Huddle will continue searching when it is ready."
            }
            resetSession(notify: true)
            finishAll(message)
            if discoveryRequested {
                reportDiscovery(bluetooth.state == .unsupported ? .failed : phase, message, retryable: false)
            }
        @unknown default:
            resetSession(notify: true)
            finishAll("Bluetooth is unavailable on this device.")
            if discoveryRequested { reportDiscovery(.failed, "Bluetooth is unavailable on this device.", retryable: false) }
        }
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        guard central === bluetooth else { return }
        traceRadio("system_state")
        updateBluetoothState()
    }

    private func traceRadio(_ action: String) {
        #if DEBUG
        let visibility: String
        switch UIApplication.shared.applicationState {
        case .active: visibility = "active"
        case .inactive: visibility = "inactive"
        case .background: visibility = "background"
        @unknown default: visibility = "unknown"
        }
        NSLog("huddle_radio action=%@ app=%@ state=%ld discovery_requested=%d generation=%lld active_peers=%ld",
              action, visibility, bluetooth?.state.rawValue ?? -1, discoveryRequested ? 1 : 0,
              requestedGeneration, activeEndpoints.count)
        #endif
    }

    private func reportDiscovery(_ phase: NearbyDiscoveryPhase, _ message: String? = nil, retryable: Bool = true) {
        listener?.discoveryState(generation: requestedGeneration, phase: phase, message: message, retryable: retryable)
    }

    private func failStartup(_ id: UUID, _ message: String) {
        startupTimeout?.cancel()
        startupTimeout = nil
        advertisementGeneration += 1
        discoveryGeneration += 1
        advertisingReady = false
        scanningReady = false
        discovering = false
        advertiser?.stopAdvertising()
        discoverer?.stopDiscovery()
        reportDiscovery(.failed, message)
        finish(id, message)
    }

    private func ready(_ id: UUID) {
        guard discoveryRequested, advertisingReady, scanningReady else { return }
        startupTimeout?.cancel()
        startupTimeout = nil
        reportDiscovery(.ready)
        finish(id, nil)
    }

    private func startDiscovery(info: Data, id: UUID) {
        if manager == nil {
            let manager = ConnectionManager(serviceID: Self.serviceID, strategy: .cluster, queue: .main)
            self.manager = manager
            advertiser = Advertiser(connectionManager: manager)
            discoverer = Discoverer(connectionManager: manager)
            manager.delegate = self
            advertiser?.delegate = self
            discoverer?.delegate = self
        }
        advertisementGeneration += 1
        let generation = advertisementGeneration
        advertisingReady = false
        reportDiscovery(.starting)
        startupTimeout?.cancel()
        let timeout = DispatchWorkItem { [weak self] in
            guard let self = self, self.isCurrent(generation, id: id) else { return }
            self.failStartup(id, "Bluetooth could not start searching. Huddle will retry.")
        }
        startupTimeout = timeout
        DispatchQueue.main.asyncAfter(deadline: .now() + .seconds(10), execute: timeout)
        // Only replace advertising; an edited profile must not tear down an admitted canvas.
        advertiser?.stopAdvertising { [weak self] error in
            self?.onMain {
                guard let self = self, self.isCurrent(generation, id: id) else { return }
                guard error == nil else { return self.failStartup(id, "Bluetooth advertising could not restart.") }
                self.advertiser?.startAdvertising(using: info, mediums: [.ble]) { [weak self] error in
                    self?.onMain {
                        guard let self = self, self.isCurrent(generation, id: id) else { return }
                        guard error == nil else { return self.failStartup(id, "Bluetooth advertising failed. Try again.") }
                        self.advertisingReady = true
                        guard !self.discovering else { return self.ready(id) }
                        self.discovering = true
                        self.discoveryGeneration += 1
                        let scanGeneration = self.discoveryGeneration
                        self.discoverer?.startDiscovery(mediums: [.ble]) { [weak self] error in
                            self?.onMain {
                                guard let self = self, !self.closed, self.discoveryRequested,
                                      self.discoveryGeneration == scanGeneration else { return }
                                if error != nil {
                                    self.discovering = false
                                    if let current = self.startCommand { self.failStartup(current, "Bluetooth discovery failed. Try again.") }
                                } else {
                                    self.scanningReady = true
                                    if let current = self.startCommand { self.ready(current) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private func stopDiscovery(id: UUID) {
        requestedInfo = nil
        traceRadio("stop_requested")
        startupTimeout?.cancel()
        startupTimeout = nil
        advertisingReady = false
        scanningReady = false
        reportDiscovery(.stopped)
        advertisementGeneration += 1
        discoveryGeneration += 1
        let stoppedGeneration = advertisementGeneration
        pendingStart = nil
        if let start = startCommand { finish(start, "Nearby discovery stopped.") }
        discovering = false
        for endpoint in discoveredEndpoints { listener?.lost(endpointId: endpoint) }
        discoveredEndpoints.removeAll()
        guard let advertiser = advertiser, let discoverer = discoverer else { return finish(id, nil) }
        advertiser.stopAdvertising { [weak self] advertisingError in
            self?.onMain {
                guard let self = self, !self.closed, self.completions[id] != nil else { return }
                guard self.advertisementGeneration == stoppedGeneration, !self.discoveryRequested else { return self.finish(id, nil) }
                discoverer.stopDiscovery { [weak self] discoveryError in
                    self?.onMain {
                        self?.finish(id, advertisingError == nil && discoveryError == nil ? nil : "Bluetooth discovery could not stop.")
                    }
                }
            }
        }
    }

    /// A fresh scan recovers suppressed/missed Found callbacks without replacing the connection manager.
    private func refreshDiscovery(id: UUID) {
        guard discoveryRequested, let discoverer = discoverer, bluetooth?.state == .poweredOn else {
            return finish(id, "Turn on Bluetooth and retry nearby discovery.")
        }
        discoveryGeneration += 1
        let generation = discoveryGeneration
        discovering = false
        discoverer.stopDiscovery { [weak self] error in
            self?.onMain {
                guard let self = self, !self.closed, self.discoveryGeneration == generation,
                      self.completions[id] != nil else { return }
                guard error == nil else { return self.finish(id, "Bluetooth discovery could not refresh. Try again.") }
                self.discovering = true
                discoverer.startDiscovery(mediums: [.ble]) { [weak self] error in
                    self?.onMain {
                        guard let self = self, !self.closed, self.discoveryGeneration == generation,
                              self.completions[id] != nil else { return }
                        if error != nil { self.discovering = false }
                        self.finish(id, error == nil ? nil : "Bluetooth discovery could not refresh. Try again.")
                    }
                }
            }
        }
    }

    private func sendBytes(_ send: WaitingSend) {
        guard !closed, completions[send.commandID] != nil, connectedEndpoints.contains(send.endpoint), let manager = manager else {
            return finish(send.commandID, "The nearby connection was lost.")
        }
        var candidateID = Int64.random(in: 1...Int64.max)
        while outgoing[candidateID] != nil || retiredPayloads.contains(candidateID) { candidateID = Int64.random(in: 1...Int64.max) }
        let payloadID = candidateID
        // Nearby's send completion acknowledges only enqueueing. Keep the Kotlin command pending
        // until its terminal delivery update so a slow BLE link backpressures drawing and snapshots.
        let token = manager.send(send.data, to: [send.endpoint], id: payloadID) { [weak self] error in
            self?.onMain {
                guard let self = self, !self.closed, self.manager === manager, error != nil,
                      self.outgoing[payloadID]?.commandID == send.commandID else { return }
                self.clear(send.endpoint)
                manager.disconnect(from: send.endpoint)
                self.listener?.peerFailure(endpointId: send.endpoint, message: "Bluetooth message could not be sent. Reconnect to receive the current canvas.")
                self.listener?.disconnected(endpointId: send.endpoint)
            }
        }
        outgoing[payloadID] = OutgoingPayload(commandID: send.commandID, endpoint: send.endpoint, token: token)
    }

    private func drainWaitingSend() {
        guard !closed, outgoing.count < Self.maximumOutgoingPayloads, let waiting = waitingSend else { return }
        waitingSend = nil
        sendBytes(waiting)
    }

    private func resetSession(notify: Bool) {
        startupTimeout?.cancel()
        startupTimeout = nil
        advertisingReady = false
        scanningReady = false
        advertisementGeneration += 1
        discoveryGeneration += 1
        pendingStart = nil
        waitingSend = nil
        discovering = false
        advertiser?.delegate = nil
        discoverer?.delegate = nil
        manager?.delegate = nil
        advertiser?.stopAdvertising()
        discoverer?.stopDiscovery()
        let transfers = outgoing
        outgoing.removeAll()
        for (id, transfer) in transfers { retire(id); transfer.token.cancel() }
        let disconnected = activeEndpoints
        let lost = discoveredEndpoints
        for endpoint in disconnected {
            invitations.removeValue(forKey: endpoint)?(false)
            verifications.removeValue(forKey: endpoint)?(false)
            manager?.disconnect(from: endpoint)
        }
        invitations.removeAll()
        verifications.removeAll()
        connectionAttempts.removeAll()
        activeEndpoints.removeAll()
        connectedEndpoints.removeAll()
        approvedEndpoints.removeAll()
        discoveredEndpoints.removeAll()
        advertiser = nil
        discoverer = nil
        manager = nil
        if notify {
            for endpoint in disconnected { listener?.disconnected(endpointId: endpoint) }
            for endpoint in lost { listener?.lost(endpointId: endpoint) }
        }
    }

    private func clear(_ endpoint: EndpointID) {
        connectionAttempts.removeValue(forKey: endpoint)
        approvedEndpoints.remove(endpoint)
        activeEndpoints.remove(endpoint)
        connectedEndpoints.remove(endpoint)
        invitations.removeValue(forKey: endpoint)?(false)
        verifications.removeValue(forKey: endpoint)?(false)
        let payloads = outgoing.filter { $0.value.endpoint == endpoint }
        for (id, payload) in payloads {
            outgoing.removeValue(forKey: id)
            retire(id)
            payload.token.cancel()
            finish(payload.commandID, "The nearby connection was lost.")
        }
        if let waiting = waitingSend, waiting.endpoint == endpoint {
            waitingSend = nil
            finish(waiting.commandID, "The nearby connection was lost.")
        }
        drainWaitingSend()
    }

    private func isCurrent(_ generation: Int, id: UUID) -> Bool {
        !closed && discoveryRequested && advertisementGeneration == generation && completions[id] != nil
    }

    private func finish(_ id: UUID, _ message: String?) {
        guard let completion = completions.removeValue(forKey: id) else { return }
        if startCommand == id { startCommand = nil }
        deliveryCommands = deliveryCommands.filter { $0.value != id }
        completion(message)
    }

    private func finishAll(_ message: String) {
        let pending = Array(completions.values)
        completions.removeAll()
        startCommand = nil
        deliveryCommands.removeAll()
        for completion in pending { completion(message) }
    }

    private func retire(_ id: PayloadID) {
        if retiredPayloads.count >= 256, let oldest = retiredPayloads.first { retiredPayloads.remove(oldest) }
        retiredPayloads.insert(id)
    }

    private func onMain(_ action: @escaping () -> Void) {
        if Thread.isMainThread { action() } else { DispatchQueue.main.async(execute: action) }
    }

    private static func validEndpoint(_ endpoint: String) -> Bool {
        !endpoint.isEmpty && endpoint.utf8.count <= 128 && endpoint.unicodeScalars.allSatisfy { $0.value >= 32 && $0.value != 127 }
    }

    private static func data(_ bytes: KotlinByteArray?, maximum: Int) -> Data? {
        guard let bytes = bytes, bytes.size >= 0, bytes.size <= maximum else { return nil }
        return Data((0..<Int(bytes.size)).map { UInt8(bitPattern: bytes.get(index: Int32($0))) })
    }

    private static func kotlinBytes(_ data: Data) -> KotlinByteArray {
        let bytes = KotlinByteArray(size: Int32(data.count))
        for (index, byte) in data.enumerated() { bytes.set(index: Int32(index), value: Int8(bitPattern: byte)) }
        return bytes
    }

    func advertiser(_ advertiser: Advertiser, didReceiveConnectionRequestFrom endpointID: EndpointID,
                    with context: Data, connectionRequestHandler: @escaping (Bool) -> Void) {
        guard !closed, advertiser === self.advertiser, Self.validEndpoint(endpointID), !context.isEmpty,
              context.count <= Self.maximumEndpointInfoBytes,
              activeEndpoints.contains(endpointID) || activeEndpoints.count < Self.maximumEndpoints else {
            connectionRequestHandler(false)
            return
        }
        connectionAttempts.removeValue(forKey: endpointID)
        activeEndpoints.insert(endpointID)
        invitations.removeValue(forKey: endpointID)?(false)
        if approvedEndpoints.contains(endpointID) {
            connectionRequestHandler(true)
        } else {
            invitations[endpointID] = connectionRequestHandler
        }
        listener?.connectionRequested(endpointId: endpointID, endpointInfo: Self.kotlinBytes(context))
    }

    func discoverer(_ discoverer: Discoverer, didFind endpointID: EndpointID, with context: Data) {
        guard !closed, discovering, discoverer === self.discoverer, Self.validEndpoint(endpointID),
              !context.isEmpty, context.count <= Self.maximumEndpointInfoBytes,
              discoveredEndpoints.contains(endpointID) || discoveredEndpoints.count < Self.maximumEndpoints else { return }
        discoveredEndpoints.insert(endpointID)
        listener?.found(endpointId: endpointID, endpointInfo: Self.kotlinBytes(context))
    }

    func discoverer(_ discoverer: Discoverer, didLose endpointID: EndpointID) {
        guard !closed, discoverer === self.discoverer, discoveredEndpoints.remove(endpointID) != nil else { return }
        listener?.lost(endpointId: endpointID)
    }

    func connectionManager(_ connectionManager: ConnectionManager, didReceive verificationCode: String,
                           from endpointID: EndpointID, verificationHandler: @escaping (Bool) -> Void) {
        guard !closed, connectionManager === manager, activeEndpoints.contains(endpointID) else {
            verificationHandler(false)
            return
        }
        if approvedEndpoints.contains(endpointID) {
            verificationHandler(true)
        } else {
            verifications.removeValue(forKey: endpointID)?(false)
            verifications[endpointID] = verificationHandler
        }
    }

    func connectionManager(_ connectionManager: ConnectionManager, didReceive data: Data,
                           withID payloadID: PayloadID, from endpointID: EndpointID) {
        guard !closed, connectionManager === manager, connectedEndpoints.contains(endpointID) else { return }
        guard data.count <= Self.maximumPayloadBytes else {
            listener?.failure(message: "A nearby device sent an oversized message.")
            clear(endpointID)
            connectionManager.disconnect(from: endpointID)
            listener?.disconnected(endpointId: endpointID)
            return
        }
        listener?.bytesReceived(endpointId: endpointID, bytes: Self.kotlinBytes(data))
    }

    func connectionManager(_ connectionManager: ConnectionManager, didReceive stream: InputStream,
                           withID payloadID: PayloadID, from endpointID: EndpointID,
                           cancellationToken token: NearbyConnections.CancellationToken) {
        token.cancel()
        stream.close()
        if !closed && connectionManager === manager { listener?.failure(message: "Nearby streams are unsupported. Use bounded byte messages.") }
    }

    func connectionManager(_ connectionManager: ConnectionManager, didStartReceivingResourceWithID payloadID: PayloadID,
                           from endpointID: EndpointID, at localURL: URL, withName name: String,
                           cancellationToken token: NearbyConnections.CancellationToken) {
        token.cancel()
        if !closed && connectionManager === manager { listener?.failure(message: "Nearby native files are unsupported. Use Huddle's file cards.") }
    }

    func connectionManager(_ connectionManager: ConnectionManager, didReceiveTransferUpdate update: TransferUpdate,
                           from endpointID: EndpointID, forPayload payloadID: PayloadID) {
        guard !closed, connectionManager === manager, !retiredPayloads.contains(payloadID) else { return }
        switch update {
        case .success:
            if outgoing[payloadID]?.endpoint == endpointID,
               let payload = outgoing.removeValue(forKey: payloadID) {
                retire(payloadID)
                finish(payload.commandID, nil)
            }
            drainWaitingSend()
        case .failure, .canceled:
            // Nearby reports both directions here. Only the sender owns the delivery receipt
            // and can associate this failure with a pending frame on the current connection.
            guard outgoing[payloadID]?.endpoint == endpointID else { return }
            clear(endpointID)
            connectionManager.disconnect(from: endpointID)
            listener?.peerFailure(endpointId: endpointID, message: "Bluetooth message delivery failed. Reconnect to receive the current canvas.")
            listener?.disconnected(endpointId: endpointID)
        case .progress:
            break
        }
    }

    func connectionManager(_ connectionManager: ConnectionManager, didChangeTo state: ConnectionState,
                           for endpointID: EndpointID) {
        guard !closed, connectionManager === manager, Self.validEndpoint(endpointID) else { return }
        switch state {
        case .connected:
            guard activeEndpoints.contains(endpointID) else {
                connectionManager.disconnect(from: endpointID)
                return
            }
            connectionAttempts.removeValue(forKey: endpointID)
            approvedEndpoints.remove(endpointID)
            connectedEndpoints.insert(endpointID)
            listener?.connected(endpointId: endpointID)
        case .disconnected, .rejected:
            guard activeEndpoints.contains(endpointID) else { return }
            clear(endpointID)
            listener?.disconnected(endpointId: endpointID)
        case .connecting:
            break
        }
    }
}
