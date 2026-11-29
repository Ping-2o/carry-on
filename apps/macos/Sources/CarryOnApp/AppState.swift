/*
 * AppState.swift — observable app state for Carry-On on macOS:
 * Studio canvas model, file relay model, Keychain trust store, device pairing,
 * engine discovery, and the 4 consumer destinations (Studio, Files, Devices, History).
 */

import CarryOnKit
import Foundation
import Observation

/// One run's per-stage UI state (retained for DemoModel compatibility).
enum StageUIState: Equatable {
    case pending
    case running
    case finished(StageOutcome)

    var outcome: StageOutcome? {
        if case .finished(let o) = self { return o }
        return nil
    }
}

@MainActor
@Observable
final class DemoModel {
    var running = false
    var runningStage: DemoStage?
    var stageStates: [DemoStage: StageUIState] =
        Dictionary(uniqueKeysWithValues: DemoStage.allCases.map { ($0, .pending) })
    var consoleLines: [ConsoleLine] = []
    var bytesSent: UInt64 = 0
    var bytesRecv: UInt64 = 0
    var lastResult: DemoResult?
    var lastError: String?
    var config = DemoConfig()

    private(set) var sourceSessions: [(id: String, state: SessionState)] = []
    private(set) var destSessions: [(id: String, state: SessionState)] = []
    private(set) var mayMutateDest: Bool?
    private(set) var mayMutateSource: Bool?

    private var runToken = UUID()

    func reset() {
        guard !running else { return }
        running = false
        runningStage = nil
        stageStates = Dictionary(uniqueKeysWithValues: DemoStage.allCases.map { ($0, .pending) })
        consoleLines = []
        bytesSent = 0
        bytesRecv = 0
        lastResult = nil
        lastError = nil
        sourceSessions = []
        destSessions = []
        mayMutateDest = nil
        mayMutateSource = nil
    }

    func run() async {
        guard !running else { return }
        reset()
        running = true
        let token = UUID()
        runToken = token
        defer { if runToken == token { running = false } }
        do {
            let result = try await DemoPipeline().run(config) { [weak self] event in
                let s = self
                let t = token
                Task { @MainActor in
                    s?.apply(event, token: t)
                }
            }
            guard runToken == token else { return }
            lastResult = result
            mayMutateDest = result.mayMutateDestination
            mayMutateSource = result.mayMutateSource
            if result.verifyOK {
                stageStates[.evidence] = .finished(.ok)
            }
        } catch is CancellationError {
            guard runToken == token else { return }
            lastError = "Run cancelled"
        } catch {
            guard runToken == token else { return }
            lastError = error.localizedDescription
            if let runningStage {
                stageStates[runningStage] = .finished(.failed(error.localizedDescription))
            }
        }
    }

    private func apply(_ event: DemoEvent, token: UUID) {
        guard token == runToken else { return }
        switch event {
        case .console(let line):
            consoleLines.append(line)
        case .stageStarted(let stage):
            runningStage = stage
            stageStates[stage] = .running
        case .stageFinished(let stage, let outcome):
            runningStage = nil
            stageStates[stage] = .finished(outcome)
        case .counters(let sent, let recv):
            bytesSent = sent
            bytesRecv = recv
        case .mutationFlipped(let side, _, let may):
            if side == .destination { mayMutateDest = may } else { mayMutateSource = may }
        case .sessionState(let side, let session, let state):
            if side == .source {
                upsert(&sourceSessions, session, state)
            } else {
                upsert(&destSessions, session, state)
            }
        case .finished(let result):
            lastResult = result
        case .failed(let why):
            lastError = why
        }
    }

    private func upsert(
        _ list: inout [(id: String, state: SessionState)],
        _ id: String,
        _ state: SessionState
    ) {
        if let idx = list.firstIndex(where: { $0.id == id }) {
            list[idx].state = state
        } else {
            list.append((id, state))
        }
    }
}

/// One prepared file hand-off ready to transfer or already sent.
@MainActor
@Observable
final class ArmedSession: Identifiable {
    let id = UUID()
    let prepared: PreparedHandoff
    let preparedAt = Date()
    var state: SessionState = .cutSealed
    var servedResult: FileHandoffResult?
    var destinationName: String?

    var title: String { prepared.fileName }
    var subtitle: String { CarryFormat.bytes(UInt64(max(prepared.fileBytes, 0))) }

    init(prepared: PreparedHandoff) {
        self.prepared = prepared
    }
}

/// One completed (or failed) file relay persisted to `history.json` so History
/// survives quitting and reopening Carry-On.
struct PersistedFileRelay: Codable, Identifiable, Equatable, Sendable {
    var id: UUID
    var fileName: String
    var fileSizeBytes: UInt64
    var destinationName: String
    var succeeded: Bool
    var openedOnDevice: Bool
    var timestamp: Date
}

private enum RelayHistoryPersistence {
    static func historyURL() -> URL? {
        let fm = FileManager.default
        let base = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? fm.homeDirectoryForCurrentUser.appendingPathComponent("Library/Application Support", isDirectory: true)
        let dir = base.appendingPathComponent("CarryOn", isDirectory: true)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("history.json", isDirectory: false)
    }

    static func load() -> [PersistedFileRelay] {
        guard let url = historyURL(),
              let data = try? Data(contentsOf: url) else {
            return []
        }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return (try? decoder.decode([PersistedFileRelay].self, from: data)) ?? []
    }

    static func save(_ items: [PersistedFileRelay]) {
        guard let url = historyURL() else { return }
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        encoder.outputFormatting = [.withoutEscapingSlashes]
        guard let data = try? encoder.encode(items) else { return }
        try? data.write(to: url, options: .atomic)
    }
}

/// File relay model: seals a chosen file and transfers it to a nearby or manual receiver.
@MainActor
@Observable
final class CarryModel {
    var running = false
    var preparing = false
    var consoleLines: [ConsoleLine] = []
    var ladderStates: [HandoffLadderStep: StageOutcome] = [:]
    var sessionState: SessionState?
    var bytesSent: UInt64 = 0
    var bytesRecv: UInt64 = 0
    var lastResult: FileHandoffResult?
    var lastError: String?
    var evidenceClass: String?
    var armedSessions: [ArmedSession] = []
    var selectedArmedID: UUID?
    var sourcePinHex = ""
    private(set) var persistedFileHistory: [PersistedFileRelay] = []

    var fileURL: URL? {
        didSet { UserDefaults.standard.set(fileURL?.path, forKey: "carryon.handoff.lastFile") }
    }
    var receiverAddr: String {
        didSet {
            UserDefaults.standard.set(receiverAddr, forKey: "carryon.handoff.lastAddr")
            discoveryLatencyMS = nil
        }
    }
    var receiverName: String = ""
    var receiverPin = ""
    var usePairedTrust = true
    var integrityNegative = false
    var discoveryLatencyMS: Double?

    private var runToken = UUID()
    private var pipeline = FileHandoffPipeline()

    var appTopology: TopologyModel?

    init() {
        let d = UserDefaults.standard
        if let p = d.string(forKey: "carryon.handoff.lastFile"), !p.isEmpty,
           FileManager.default.fileExists(atPath: p) {
            fileURL = URL(fileURLWithPath: p)
        }
        receiverAddr = d.string(forKey: "carryon.handoff.lastAddr") ?? ""
        if !UIFixtures.isActive && !SnapshotRenderer.isActive {
            persistedFileHistory = RelayHistoryPersistence.load()
        }
    }

    var selectedArmed: ArmedSession? {
        armedSessions.first { $0.id == selectedArmedID }
    }

    var hasPairedRecords: Bool {
        if let topo = appTopology {
            return topo.records.contains { !$0.revoked }
        }
        let count = (try? SecureStore.loadTrust()?.records().filter { !$0.revoked }.count) ?? 0
        return count > 0
    }

    var prepareValid: Bool {
        guard let file = fileURL,
              FileManager.default.fileExists(atPath: file.path) else { return false }
        return true
    }

    var transferValid: Bool {
        guard (selectedArmed != nil || prepareValid),
              HandoffValidation.isValidReceiverAddr(receiverAddr) else { return false }
        return usePairedTrust ? hasPairedRecords : HandoffValidation.isValidPinHex(receiverPin)
    }

    var addrValid: Bool { HandoffValidation.isValidReceiverAddr(receiverAddr) }
    var pinValid: Bool { HandoffValidation.isValidPinHex(receiverPin) }

    var durablePinTruncated: String {
        guard let pin = appTopology?.localPin, !pin.isEmpty else { return "…" }
        return String(pin.prefix(12)) + "…"
    }

    func prepareSession() async {
        guard !preparing, prepareValid, let file = fileURL else { return }
        preparing = true
        defer { preparing = false }
        let config = FileHandoffConfig(
            fileURL: file,
            receiverAddr: "",
            receiverPin: "",
            identity: appTopology?.localIdentity,
            integrityNegative: integrityNegative
        )
        reset()
        do {
            let prepared = try await FileHandoffPipeline().prepare(config) { [weak self] event in
                Task { @MainActor [weak self] in self?.apply(event, token: self?.runToken ?? UUID()) }
            }
            let armed = ArmedSession(prepared: prepared)
            armedSessions.insert(armed, at: 0)
            selectedArmedID = armed.id
        } catch {
            lastError = "Couldn't prepare file: \(error.localizedDescription)"
            sessionState = .failed
        }
    }

    /// One-click consumer relay: prepares the chosen file automatically if needed, then sends.
    func sendSelectedFile(destinationDisplayName: String? = nil) async {
        if let name = destinationDisplayName, !name.isEmpty {
            receiverName = name
        }
        let needsPrepare: Bool = {
            guard let armed = selectedArmed else { return true }
            if armed.servedResult != nil { return true }
            if let file = fileURL, armed.prepared.fileName != file.lastPathComponent { return true }
            return false
        }()
        if needsPrepare && prepareValid {
            await prepareSession()
        }
        await transfer()
    }

    func transfer() async {
        guard !running, let armed = selectedArmed else { return }
        running = true
        let token = UUID()
        runToken = token
        pipeline = FileHandoffPipeline()
        ladderStates = [:]
        bytesSent = 0
        bytesRecv = 0
        lastResult = nil
        lastError = nil
        evidenceClass = nil
        armed.state = .importing
        armed.destinationName = receiverName.isEmpty ? receiverAddr : receiverName
        sessionState = .importing
        defer { if runToken == token { running = false } }

        let resolvedIdentity: DeviceIdentity?
        if let topo = appTopology {
            resolvedIdentity = (try? await topo.ensureIdentity()) ?? armed.prepared.identity
        } else {
            resolvedIdentity = armed.prepared.identity
        }

        let trustJSON: String?
        if usePairedTrust {
            let liveTrust: TrustStore? = {
                if let topoTrust = appTopology?.trust,
                   let recs = try? topoTrust.records(),
                   !recs.isEmpty {
                    return topoTrust
                }
                return SecureStore.loadTrust()
            }()
            guard let store = liveTrust else {
                armed.state = .failed
                lastError = "No trusted devices paired yet. Pair a device in Devices, or enter a manual PIN."
                return
            }
            guard let json = try? store.toJSON() else {
                armed.state = .failed
                lastError = "Could not read your trusted devices list."
                return
            }
            trustJSON = json
        } else {
            guard HandoffValidation.isValidPinHex(receiverPin) else {
                armed.state = .failed
                lastError = "Enter the receiver's 64-character verification PIN to connect manually."
                return
            }
            trustJSON = nil
        }

        do {
            let prepared = armed.prepared
            prepared.identity = resolvedIdentity
            let result = try await pipeline.serve(
                prepared: prepared,
                receiverAddr: receiverAddr,
                receiverPin: usePairedTrust ? "" : receiverPin,
                trustJSON: trustJSON,
                discoveryFirstPeerMS: discoveryLatencyMS,
                serveLegs: 3
            ) { [weak self] event in
                let s = self
                let t = token
                Task { @MainActor in
                    s?.apply(event, token: t)
                }
            }
            guard runToken == token else { return }
            armed.state = .actionReady
            armed.servedResult = result
            lastResult = result
            evidenceClass = result.evidenceClass
            recordFileHistory(
                id: armed.id,
                fileName: armed.title,
                fileSizeBytes: UInt64(max(armed.prepared.fileBytes, 0)),
                destinationName: armed.destinationName ?? (receiverName.isEmpty ? receiverAddr : receiverName),
                succeeded: true,
                openedOnDevice: {
                    if case .ok? = ladderStates[.l1Open] { return true }
                    return false
                }()
            )
        } catch is CancellationError {
            guard runToken == token else { return }
            armed.state = .failed
            lastError = "Transfer cancelled."
        } catch {
            guard runToken == token else { return }
            armed.state = .failed
            lastError = error.localizedDescription
            if let step = HandoffLadderStep.allCases.first(where: { ladderStates[$0] == nil }) {
                ladderStates[step] = .failed(error.localizedDescription)
            } else {
                ladderStates[.l0Carry] = .failed(error.localizedDescription)
            }
            recordFileHistory(
                id: armed.id,
                fileName: armed.title,
                fileSizeBytes: UInt64(max(armed.prepared.fileBytes, 0)),
                destinationName: armed.destinationName ?? (receiverName.isEmpty ? receiverAddr : receiverName),
                succeeded: false,
                openedOnDevice: false
            )
        }
    }

    private func recordFileHistory(
        id: UUID,
        fileName: String,
        fileSizeBytes: UInt64,
        destinationName: String,
        succeeded: Bool,
        openedOnDevice: Bool
    ) {
        guard !UIFixtures.isActive else { return }
        let entry = PersistedFileRelay(
            id: id,
            fileName: fileName,
            fileSizeBytes: fileSizeBytes,
            destinationName: destinationName,
            succeeded: succeeded,
            openedOnDevice: openedOnDevice,
            timestamp: Date()
        )
        persistedFileHistory.removeAll { $0.id == id }
        persistedFileHistory.insert(entry, at: 0)
        if persistedFileHistory.count > 40 {
            persistedFileHistory = Array(persistedFileHistory.prefix(40))
        }
        let snapshot = persistedFileHistory
        Task.detached(priority: .utility) {
            RelayHistoryPersistence.save(snapshot)
        }
    }

    func discard(_ session: ArmedSession) {
        guard !running else { return }
        session.prepared.discard()
        armedSessions.removeAll { $0.id == session.id }
        if selectedArmedID == session.id { selectedArmedID = armedSessions.first?.id }
    }

    func reset() {
        guard !running else { return }
        consoleLines = []
        ladderStates = [:]
        sessionState = nil
        bytesSent = 0
        bytesRecv = 0
        lastResult = nil
        lastError = nil
        evidenceClass = nil
    }

    private func apply(_ event: HandoffEvent, token: UUID) {
        guard token == runToken else { return }
        switch event {
        case .console(let line):
            consoleLines.append(line)
        case .sourcePin(let pin):
            sourcePinHex = pin
        case .ladder(let step, let outcome):
            ladderStates[step] = outcome
        case .state(let s):
            sessionState = s
        case .counters(let sent, let recv):
            bytesSent = sent
            bytesRecv = recv
        case .finished(let result):
            lastResult = result
            evidenceClass = result.evidenceClass
        case .failed(let why):
            lastError = why
        }
    }
}

@MainActor
@Observable
final class TopologyModel {
    private(set) var localIdentity: DeviceIdentity?
    private(set) var localPin: String = ""

    var trust: TrustStore?
    private(set) var records: [TrustRecord] = []
    /// Fired whenever paired/revoked trust changes so listeners reload immediately.
    var onTrustChanged: (() -> Void)?

    private var identityTask: Task<DeviceIdentity, Error>?
    private var trustJSON: String {
        didSet { UserDefaults.standard.set(trustJSON, forKey: "carryon.trust.json") }
    }

    init() {
        if let t = SecureStore.loadTrust(), let j = try? t.toJSON() {
            trustJSON = j
            trust = t
        } else {
            let fallback = UserDefaults.standard.string(forKey: "carryon.trust.json") ?? "{\"peers\":{}}"
            trustJSON = fallback
            if let t = try? TrustStore.fromJSON(fallback) {
                trust = t
                if ((try? t.records())?.isEmpty == false) {
                    try? SecureStore.saveTrust(json: fallback)
                }
            }
        }
        reloadTrust()
        if !UIFixtures.isActive && !SnapshotRenderer.isActive {
            Task { [weak self] in
                _ = try? await self?.ensureIdentity()
            }
        }
    }

    /// Single-flight authoritative `DeviceIdentity` loader shared by Pairing,
    /// Studio listener, Studio sender, and File hand-off so every subsystem
    /// always presents the exact same TLS certificate and fingerprint.
    func ensureIdentity() async throws -> DeviceIdentity {
        if let existing = localIdentity {
            return existing
        }
        if let inflight = identityTask {
            return try await inflight.value
        }
        let deviceName = Host.current().localizedName ?? "carryon-mac"
        let task = Task.detached(priority: .userInitiated) { () throws -> DeviceIdentity in
            try SecureStore.loadOrCreateIdentity(name: deviceName)
        }
        identityTask = task
        do {
            let id = try await task.value
            localIdentity = id
            localPin = (try? id.pinHex()) ?? ""
            return id
        } catch {
            identityTask = nil
            throw error
        }
    }

    private func reloadTrust() {
        if let t = trust {
            records = (try? t.records()) ?? []
        } else if let t = try? TrustStore.fromJSON(trustJSON) {
            trust = t
            records = (try? t.records()) ?? []
        }
    }

    private func persistTrust() {
        guard let t = trust, let j = try? t.toJSON() else { return }
        trustJSON = j
        try? SecureStore.saveTrust(json: j)
    }

    func recordPairing(name: String, pinHex: String, utc: String) {
        let baseJSON = trustJSON.isEmpty ? "{\"peers\":{}}" : trustJSON
        guard let merged = try? TrustStore.fromJSON(baseJSON) else { return }
        _ = try? merged.pair(name: name, pinHex: pinHex, utc: utc)
        trust = merged
        persistTrust()
        records = (try? merged.records()) ?? []
        onTrustChanged?()
    }

    func absorbPairing(localJSON: String, remoteJSON: String) {
        let baseJSON = trustJSON.isEmpty ? "{\"peers\":{}}" : trustJSON
        guard let merged = try? TrustStore.fromJSON(baseJSON) else { return }
        let persisted = (try? merged.records()) ?? []
        for half in [localJSON, remoteJSON] {
            guard let store = try? TrustStore.fromJSON(half) else { continue }
            for r in (try? store.records()) ?? [] where !r.pin_hex.isEmpty {
                if let existing = persisted.first(where: { $0.pin_hex == r.pin_hex }),
                   existing.revoked { continue }
                _ = try? merged.pair(name: r.device_name, pinHex: r.pin_hex, utc: r.paired_utc)
            }
        }
        trust = merged
        persistTrust()
        records = (try? merged.records()) ?? []
        onTrustChanged?()
    }

    func revoke(_ record: TrustRecord) {
        guard let trust else { return }
        _ = try? trust.revoke(pinHex: record.pin_hex)
        persistTrust()
        records = (try? trust.records()) ?? []
        onTrustChanged?()
    }
}

/// Device pairing flow: QR + 6-digit code, verification match, secure trust persistence.
@MainActor
@Observable
final class PairingModel {
    enum Role: Equatable { case idle, destination, source }

    var role: Role = .idle
    var armed: PairingArmed?
    var awaiting: PairingState?
    var result: String?
    var resultIsSuccess: Bool = false
    var isWaitingForPeer: Bool = false
    var events: [String] = []

    var srcAddr: String = ""
    var srcCode: String = ""
    var srcPayload: String = ""

    private var confirmDecision: CheckedContinuation<Bool, Never>?

    func log(_ s: String) { events.append(s) }

    func armDestinationWhenReady(topology: TopologyModel) async {
        do {
            _ = try await topology.ensureIdentity()
            if armed == nil {
                armDestination(topology: topology)
            }
        } catch {
            result = "Couldn't initialize device identity: \(error.localizedDescription)"
            resultIsSuccess = false
        }
    }

    func armDestination(topology: TopologyModel) {
        guard let identity = topology.localIdentity else {
            result = "Device identity is still starting up. Try again in a moment."
            resultIsSuccess = false
            return
        }
        do {
            let a = try PairingFlow.armDestination(
                identity: identity,
                deviceName: Host.current().localizedName ?? "Mac"
            )
            armed = a
            role = .destination
            result = nil
            resultIsSuccess = false
            log("Ready to pair at \(a.displayAddr)")
        } catch {
            result = "Couldn't start pairing: \(error.localizedDescription)"
            resultIsSuccess = false
            log("Arm failed: \(error)")
        }
    }

    func awaitPairing(topology: TopologyModel) {
        guard let armed, !isWaitingForPeer else { return }
        isWaitingForPeer = true
        result = nil
        Task {
            let identity: DeviceIdentity
            do {
                identity = try await topology.ensureIdentity()
            } catch {
                self.isWaitingForPeer = false
                self.result = "Couldn't load device identity: \(error.localizedDescription)"
                self.resultIsSuccess = false
                return
            }
            let state = await PairingFlow.awaitPairing(armed: armed, identity: identity) { step in
                await self.userConfirm(step)
            } onEvent: { [weak self] line in
                Task { @MainActor in self?.log(line) }
            }
            self.isWaitingForPeer = false
            self.awaiting = nil
            finish(state, topology: topology)
        }
    }

    func joinDestination(topology: TopologyModel) {
        let addr = srcAddr.trimmingCharacters(in: .whitespacesAndNewlines)
        let code = srcCode.trimmingCharacters(in: .whitespacesAndNewlines)
        let payload = srcPayload.trimmingCharacters(in: .whitespacesAndNewlines)
        role = .source
        isWaitingForPeer = true
        result = nil
        Task {
            let identity: DeviceIdentity
            do {
                identity = try await topology.ensureIdentity()
            } catch {
                self.isWaitingForPeer = false
                self.role = .idle
                self.result = "Couldn't load device identity: \(error.localizedDescription)"
                self.resultIsSuccess = false
                return
            }
            let state = await PairingFlow.joinDestination(
                identity: identity,
                addr: addr,
                code: code,
                payloadURI: payload.isEmpty ? nil : payload,
                confirm: { step in
                    await self.userConfirm(step)
                },
                onEvent: { [weak self] line in
                    Task { @MainActor in self?.log(line) }
                }
            )
            self.isWaitingForPeer = false
            self.awaiting = nil
            finish(state, topology: topology)
        }
    }

    private func userConfirm(_ step: PairingState) async -> Bool {
        await withCheckedContinuation { cont in
            Task { @MainActor in
                self.awaiting = step
                self.confirmDecision = cont
            }
        }
    }

    func confirmTap(_ yes: Bool) {
        confirmDecision?.resume(returning: yes)
        confirmDecision = nil
        if !yes { awaiting = nil }
    }

    private func finish(_ state: PairingState, topology: TopologyModel) {
        switch state {
        case .paired(let name, let pin, _):
            topology.recordPairing(name: name, pinHex: pin, utc: PairingFlow.utcNow())
            result = "Paired with \(name). You can now hand off canvases and files directly."
            resultIsSuccess = true
            log("Paired with \(name)")
        case .refused(let why):
            result = "Pairing didn't complete: \(why)"
            resultIsSuccess = false
        case .cancelled:
            result = "Pairing was cancelled."
            resultIsSuccess = false
        default:
            break
        }
        armed?.close()
        armed = nil
        role = .idle
    }

    func reset() {
        role = .idle
        isWaitingForPeer = false
        armed?.close()
        armed = nil
        awaiting = nil
        result = nil
        resultIsSuccess = false
        events = []
    }
}

@MainActor
@Observable
final class AppState {
    var pane: Pane = .studio
    var presentPairingSheet = false
    var demo = DemoModel()
    var topology = TopologyModel()
    var carry = CarryModel()
    var pairing = PairingModel()
    var studio = StudioModel()
    let discovery = EngineDiscovery()
    var evidenceJSON: String?

    init() {
        carry.appTopology = topology
        studio.topology = topology
        studio.discovery = discovery
        topology.onTrustChanged = { [weak self] in
            self?.studio.refreshTrustAndWakeListener()
        }
        studio.onEvidence = { [weak self] json in
            self?.evidenceJSON = json
        }
        studio.onReceivedCanvas = { [weak self] in
            self?.pane = .studio
        }
    }

    func runDemo() async {
        await demo.run()
        guard demo.lastError == nil, let r = demo.lastResult else { return }
        topology.absorbPairing(localJSON: r.localTrustJSON, remoteJSON: r.remoteTrustJSON)
        evidenceJSON = r.bundleJSON
    }

    /// ⌘N — start a fresh Studio canvas and focus Studio.
    func newSession() {
        guard !studio.isTransferring else { return }
        studio.startFreshCanvas()
        pane = .studio
    }

    /// Jump to Devices and open the Pairing modal sheet.
    func openPairing() {
        pane = .devices
        presentPairingSheet = true
    }

    enum Pane: String, CaseIterable, Identifiable, Hashable {
        case studio = "Studio"
        case files = "Files"
        case devices = "Devices"
        case history = "History"

        var id: Self { self }
        var title: String { rawValue }

        var symbol: String {
            switch self {
            case .studio: return "scribble.variable"
            case .files: return "doc.on.doc"
            case .devices: return "laptopcomputer.and.iphone"
            case .history: return "clock"
            }
        }

        var activeSymbol: String {
            switch self {
            case .studio: return "scribble.variable"
            case .files: return "doc.on.doc.fill"
            case .devices: return "laptopcomputer.and.iphone"
            case .history: return "clock.fill"
            }
        }
    }
}
