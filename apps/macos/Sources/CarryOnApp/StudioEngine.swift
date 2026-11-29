/*
 * StudioEngine.swift — real Carry-On engine integration for Carry-On Studio
 * (`org.carryon.studio.v1`).
 *
 * Drives `org.carryon.editor` over ONE TLS 1.3 `NetSession` with:
 *   - CORE-004 SHA-256 verification on both store publish and object read,
 *   - L4 single-writer authority transfer (`may_mutate` flips true → false on
 *     source and false → true on destination),
 *   - durable evidence export + `verifyEvidence` on every transfer,
 *   - auto-accept background TLS listener (retaining `NetListener` strongly so
 *     ARC never calls `carryon_listener_free` while a thread is blocked inside
 *     `NetSession.accept`),
 *   - and an honest `LOCAL` loopback round-trip runner (`127.0.0.1`).
 *
 * Claim-label law (§2): loopback runs are ALWAYS labeled `local` (`LOCAL`);
 * non-loopback LAN peers are labeled `physical` (`PHYSICAL`). No platform is
 * claimed "supported" (§30).
 */

import CarryOnKit
import CryptoKit
import Foundation
import Observation

// MARK: - Thread-safe trust snapshot shared with the background accept loop

private final class StudioTrustBox: @unchecked Sendable {
    private let lock = NSLock()
    private var trustJSON: String = "{\"peers\":{}}"
    private var manualPin: String = ""
    private var usePairedTrust: Bool = true

    func update(trustJSON: String, manualPin: String, usePairedTrust: Bool) {
        lock.lock()
        self.trustJSON = trustJSON
        self.manualPin = manualPin.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        self.usePairedTrust = usePairedTrust
        lock.unlock()
    }

    func snapshot() -> (trustJSON: String, manualPin: String, usePairedTrust: Bool) {
        lock.lock()
        defer { lock.unlock() }
        return (trustJSON, manualPin, usePairedTrust)
    }
}

// MARK: - Low-level engine operations (all run off the main actor)

private enum StudioEngineOps {

    static func sha256Hex(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    static func nowMs() -> Double {
        Double(DispatchTime.now().uptimeNanoseconds) / 1_000_000.0
    }

    /// JSON params for the compiled-in `org.carryon.editor` L3/L4 adapter.
    /// Both sender and receiver pass the EXACT same `canvasJSON` string for
    /// `document` and `unsaved` so `EditorAdapter::auth_hash` matches byte-for-byte.
    static func editorAdapterParamsJSON(
        sessionID: String,
        canvasJSON: String,
        revision: UInt64,
        activeTab: String
    ) throws -> String {
        let payload: [String: Any] = [
            "session": sessionID,
            "document": canvasJSON,
            "unsaved": canvasJSON,
            "cursor": revision,
            "active_tab": activeTab,
        ]
        let data = try JSONSerialization.data(withJSONObject: payload, options: [])
        guard let json = String(data: data, encoding: .utf8) else {
            throw StudioError.adapterParamsEncodingFailed
        }
        return json
    }

    static func parseEpoch(from receiptJSON: String) -> UInt64? {
        guard let v = parseAnyJSON(receiptJSON), case .object(let o) = v,
              let n = o["new_epoch"]?.numberValue else {
            return nil
        }
        return UInt64(n)
    }

    static func parseCompletedCut(from importJSON: String) throws -> UInt64 {
        guard let v = parseAnyJSON(importJSON), case .object(let o) = v,
              o["completed"]?.boolValue == true,
              let cutNum = o["mirror_cut"]?.numberValue else {
            throw StudioError.importIncomplete(importJSON)
        }
        return UInt64(cutNum)
    }

    /// Build a fresh `TrustStore` handle for the sender side so C handles are never aliased.
    static func buildSenderTrust(
        usePairedTrust: Bool,
        fallbackTrustJSON: String,
        manualPin: String
    ) throws -> TrustStore {
        if usePairedTrust {
            let store: TrustStore
            if let keychain = SecureStore.loadTrust() {
                store = keychain
            } else {
                store = try TrustStore.fromJSON(fallbackTrustJSON)
            }
            let activePeers = (try? store.records().filter { !$0.revoked }) ?? []
            guard !activePeers.isEmpty else {
                throw StudioError.noTrustedPeers
            }
            return store
        } else {
            let cleanPin = manualPin.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            guard HandoffValidation.isValidPinHex(cleanPin) else {
                throw StudioError.invalidPin
            }
            let store = try TrustStore.fromJSON("{\"peers\":{}}")
            try store.pair(name: "peer", pinHex: cleanPin, utc: PairingFlow.utcNow())
            return store
        }
    }

    /// Build a fresh `TrustStore` handle for the receiver accept loop.
    /// Returns nil when there are 0 active non-revoked peers (so the loop waits cleanly).
    static func buildReceiverTrust(snapshot: (trustJSON: String, manualPin: String, usePairedTrust: Bool)) -> (store: TrustStore, count: Int)? {
        let baseJSON: String
        if let keychain = SecureStore.loadTrust(), let j = try? keychain.toJSON() {
            baseJSON = j
        } else {
            baseJSON = snapshot.trustJSON.isEmpty ? "{\"peers\":{}}" : snapshot.trustJSON
        }

        guard let store = try? TrustStore.fromJSON(baseJSON) else {
            return nil
        }

        // If a manual PIN is configured, also admit it into this accept snapshot
        // (without resurrecting a revoked peer).
        let cleanPin = snapshot.manualPin
        if HandoffValidation.isValidPinHex(cleanPin) {
            let existing = (try? store.records()) ?? []
            let isRevoked = existing.first(where: { $0.pin_hex == cleanPin })?.revoked ?? false
            if !isRevoked {
                try? store.pair(name: "manual-peer", pinHex: cleanPin, utc: PairingFlow.utcNow())
            }
        }

        let activeCount = ((try? store.records()) ?? []).filter { !$0.revoked }.count
        guard activeCount > 0 else { return nil }
        return (store, activeCount)
    }

    // MARK: Sender (TLS Client)

    static func sendCanvas(
        document: CanvasDocument,
        targetAddr: String,
        peerName: String,
        localDeviceName: String,
        usePairedTrust: Bool,
        fallbackTrustJSON: String,
        manualPin: String,
        overrideIdentity: DeviceIdentity? = nil,
        overrideTrust: TrustStore? = nil
    ) throws -> StudioTransferReceipt {
        let t0 = nowMs()
        let trimmedAddr = targetAddr.trimmingCharacters(in: .whitespacesAndNewlines)
        guard HandoffValidation.isValidReceiverAddr(trimmedAddr) else {
            throw StudioError.invalidAddress(trimmedAddr)
        }

        let identity: DeviceIdentity
        if let overrideIdentity {
            identity = overrideIdentity
        } else {
            identity = try SecureStore.loadOrCreateIdentity(name: localDeviceName)
        }

        let trust: TrustStore
        if let overrideTrust {
            trust = overrideTrust
        } else {
            trust = try buildSenderTrust(
                usePairedTrust: usePairedTrust,
                fallbackTrustJSON: fallbackTrustJSON,
                manualPin: manualPin
            )
        }

        var outgoingDoc = document
        outgoingDoc.last_editor = localDeviceName
        let canvasData = try outgoingDoc.encodeJSONData()
        guard let canvasJSON = String(data: canvasData, encoding: .utf8) else {
            throw StudioError.encodingFailed
        }
        let docHash = sha256Hex(canvasData)

        let workDir = (NSTemporaryDirectory() as NSString)
            .appendingPathComponent("carryon-studio-send-\(UUID().uuidString)")
        try FileManager.default.createDirectory(atPath: workDir, withIntermediateDirectories: true)

        let engine = try Engine.open(dataDir: workDir)
        defer { engine.close() }

        let adapterParams = try editorAdapterParamsJSON(
            sessionID: outgoingDoc.id,
            canvasJSON: canvasJSON,
            revision: outgoingDoc.revision,
            activeTab: outgoingDoc.tool.color
        )
        _ = try engine.registerAdapter(id: "org.carryon.editor", paramsJSON: adapterParams)

        let sid = try engine.createSession(
            adapterID: "org.carryon.editor",
            title: outgoingDoc.title.isEmpty ? "Carry-On Studio" : outgoingDoc.title,
            privacy: "personal",
            authorityMode: "single_writer"
        )
        let cut = try engine.createCut(sessionID: sid)

        let evidenceClass = HandoffValidation.evidenceClass(dialing: trimmedAddr)
        let descriptor = StudioDescriptor(
            session: sid,
            cut: cut.number,
            docHash: docHash,
            docId: outgoingDoc.id,
            from: localDeviceName,
            rev: outgoingDoc.revision,
            evidenceClass: evidenceClass
        )

        let wire = try NetSession.connect(addr: trimmedAddr, identity: identity, trust: trust)
        defer { wire.teardown() }

        _ = try wire.clientNegotiate(features: descriptor.features)
        try engine.serveCut(session: wire)

        let receiptJSON = try engine.serveAuthorityTransfer(
            session: wire,
            sessionID: sid,
            cutNumber: cut.number
        )
        let stillWriter = try engine.mayMutate(sessionID: sid)
        guard !stillWriter else {
            throw StudioError.authorityInvariantViolated("source still had may_mutate=true after relinquish")
        }

        let counters = try wire.byteCounters()
        wire.teardown()

        let elapsed = nowMs() - t0
        let newEpoch = parseEpoch(from: receiptJSON)
        let extra: AnyJSON = .object([
            "protocol": .string(StudioDescriptor.marker),
            "role": .string("studio-sender"),
            "doc_id": .string(outgoingDoc.id),
            "doc_sha256": .string(docHash),
            "revision": .number(Double(outgoingDoc.revision)),
            "strokes": .number(Double(outgoingDoc.strokes.count)),
            "evidence_class": .string(evidenceClass),
            "bytes_sent": .number(Double(counters.sent)),
            "bytes_recv": .number(Double(counters.recv)),
            "elapsed_ms": .number(elapsed),
            "may_mutate_after": .bool(stillWriter),
            "peer_name": .string(peerName),
        ])
        let bundleJSON = try engine.exportEvidence(sessionID: sid, extraMetricsJSON: extra.jsonEncoded)
        let evidencePath = workDir + "/studio-send-evidence.json"
        try bundleJSON.write(toFile: evidencePath, atomically: true, encoding: .utf8)
        let verify = try engine.verifyEvidence(atPath: evidencePath)

        return StudioTransferReceipt(
            id: UUID(),
            direction: .sent,
            peerName: peerName,
            elapsedMS: elapsed,
            bytesSent: counters.sent,
            bytesRecv: counters.recv,
            docHash: docHash,
            evidenceClass: evidenceClass,
            verifyOK: verify.ok,
            verifyMessage: verify.message,
            sessionID: sid,
            cutNumber: cut.number,
            newEpoch: newEpoch,
            mayMutateAfter: stillWriter,
            timestamp: Date(),
            evidencePath: evidencePath,
            bundleJSON: bundleJSON
        )
    }

    // MARK: Receiver (TLS Server session handler)

    struct ReceivedStudioPayload: Sendable {
        let document: CanvasDocument
        let receipt: StudioTransferReceipt
        let fromPeer: String
    }

    static func handleIncomingSession(
        wire: NetSession,
        forceEvidenceClass: String? = nil
    ) throws -> ReceivedStudioPayload? {
        defer { wire.teardown() }
        let t0 = nowMs()

        let feats = try wire.serverNegotiate(features: [])
        guard let d = StudioDescriptor.parse(features: feats) else {
            return nil
        }

        let workDir = (NSTemporaryDirectory() as NSString)
            .appendingPathComponent("carryon-studio-recv-\(UUID().uuidString)")
        try FileManager.default.createDirectory(atPath: workDir, withIntermediateDirectories: true)

        let engine = try Engine.open(dataDir: workDir)
        defer { engine.close() }

        let impJSON = try engine.importCut(
            session: wire,
            remoteSession: d.session,
            remoteCut: d.cut
        )
        let mirrorCut = try parseCompletedCut(from: impJSON)

        let rawData = try engine.readObject(hex: d.docHash)
        let measuredHash = sha256Hex(rawData)
        guard measuredHash == d.docHash.lowercased() else {
            throw StudioError.digestMismatch(expected: d.docHash, actual: measuredHash)
        }
        guard let rawJSON = String(data: rawData, encoding: .utf8) else {
            throw StudioError.invalidDocumentJSON
        }
        let doc = try CanvasDocument.decode(from: rawData)

        // Register org.carryon.editor with the EXACT rawJSON string for both
        // document and unsaved so EditorAdapter::auth_hash agrees byte-for-byte.
        let adapterParams = try editorAdapterParamsJSON(
            sessionID: d.docId,
            canvasJSON: rawJSON,
            revision: d.rev,
            activeTab: doc.tool.color
        )
        _ = try engine.registerAdapter(id: "org.carryon.editor", paramsJSON: adapterParams)

        let mirrorSid = try engine.mirrorSessionID(remoteSession: d.session)
        let restore = try engine.executeActionAs(
            cut: CutRef(session: mirrorSid, number: mirrorCut),
            class: "session.restore",
            params: .object([:]),
            adapterID: "org.carryon.editor"
        )
        guard restore.oracleAgreed else {
            throw StudioError.oracleDisagreed(restore.oracle.detail)
        }

        let preMutate = try engine.mayMutate(sessionID: mirrorSid)
        guard !preMutate else {
            throw StudioError.authorityInvariantViolated("mirror started with may_mutate=true before transfer")
        }

        let receiptJSON = try engine.requestAuthorityTransfer(
            session: wire,
            mirrorSessionID: mirrorSid,
            adapterID: "org.carryon.editor"
        )
        let postMutate = try engine.mayMutate(sessionID: mirrorSid)
        guard postMutate else {
            throw StudioError.authorityInvariantViolated("destination remained may_mutate=false after transfer")
        }

        let counters = try wire.byteCounters()
        wire.teardown()

        let elapsed = nowMs() - t0
        let evidenceClass = forceEvidenceClass ?? d.evidenceClass
        let newEpoch = parseEpoch(from: receiptJSON)
        let extra: AnyJSON = .object([
            "protocol": .string(StudioDescriptor.marker),
            "role": .string("studio-receiver"),
            "doc_id": .string(d.docId),
            "doc_sha256": .string(measuredHash),
            "revision": .number(Double(d.rev)),
            "strokes": .number(Double(doc.strokes.count)),
            "evidence_class": .string(evidenceClass),
            "bytes_sent": .number(Double(counters.sent)),
            "bytes_recv": .number(Double(counters.recv)),
            "elapsed_ms": .number(elapsed),
            "oracle_restore_agreed": .bool(restore.oracleAgreed),
            "may_mutate_pre": .bool(preMutate),
            "may_mutate_after": .bool(postMutate),
            "from_peer": .string(d.from),
        ])
        let bundleJSON = try engine.exportEvidence(sessionID: mirrorSid, extraMetricsJSON: extra.jsonEncoded)
        let evidencePath = workDir + "/studio-recv-evidence.json"
        try bundleJSON.write(toFile: evidencePath, atomically: true, encoding: .utf8)
        let verify = try engine.verifyEvidence(atPath: evidencePath)

        let receipt = StudioTransferReceipt(
            id: UUID(),
            direction: forceEvidenceClass == "local" ? .localLoopback : .received,
            peerName: d.from,
            elapsedMS: elapsed,
            bytesSent: counters.sent,
            bytesRecv: counters.recv,
            docHash: measuredHash,
            evidenceClass: evidenceClass,
            verifyOK: verify.ok,
            verifyMessage: verify.message,
            sessionID: mirrorSid,
            cutNumber: mirrorCut,
            newEpoch: newEpoch,
            mayMutateAfter: postMutate,
            timestamp: Date(),
            evidencePath: evidencePath,
            bundleJSON: bundleJSON
        )

        return ReceivedStudioPayload(document: doc, receipt: receipt, fromPeer: d.from)
    }

    // MARK: Local Loopback Round-Trip (LOCAL evidence, §2)

    static func runLocalLoopback(
        document: CanvasDocument,
        localDeviceName: String
    ) async throws -> ReceivedStudioPayload {
        let srcID = try DeviceIdentity.generate(name: "\(localDeviceName)-A")
        let dstID = try DeviceIdentity.generate(name: "\(localDeviceName)-B")
        let pairing = try pairDevices(srcID, dstID, utc: PairingFlow.utcNow())
        let srcTrust = try TrustStore.fromJSON(pairing.localTrustJSON)
        let dstTrust = try TrustStore.fromJSON(pairing.remoteTrustJSON)

        let listener = try NetListener.bind("127.0.0.1:0")
        let addr = try listener.addr()

        let docSnapshot = document
        let nameSnapshot = localDeviceName

        let serverTask = Task.detached(priority: .userInitiated) { () throws -> ReceivedStudioPayload in
            let wire = try NetSession.accept(listener: listener, identity: dstID, trust: dstTrust)
            guard let payload = try StudioEngineOps.handleIncomingSession(wire: wire, forceEvidenceClass: "local") else {
                throw StudioError.invalidDocumentJSON
            }
            return payload
        }

        let clientTask = Task.detached(priority: .userInitiated) { () throws -> StudioTransferReceipt in
            try StudioEngineOps.sendCanvas(
                document: docSnapshot,
                targetAddr: addr,
                peerName: "\(nameSnapshot) (Local Preview)",
                localDeviceName: nameSnapshot,
                usePairedTrust: true,
                fallbackTrustJSON: "{\"peers\":{}}",
                manualPin: "",
                overrideIdentity: srcID,
                overrideTrust: srcTrust
            )
        }

        let senderReceipt = try await clientTask.value
        let receiverPayload = try await serverTask.value
        guard !senderReceipt.mayMutateAfter && receiverPayload.receipt.mayMutateAfter else {
            throw StudioError.authorityInvariantViolated("local loopback L4 flip check failed")
        }

        return receiverPayload
    }
}

// MARK: - Observable Studio model

@MainActor
@Observable
final class StudioModel {
    // Document & drawing state
    var document = CanvasDocument()
    var activeStroke: CanvasStroke?
    private(set) var undoStack: [[CanvasStroke]] = []
    var authority: StudioAuthority = .activeWriter
    private var strokeCounter: Int = 1

    // Peer selection & manual fallback
    var selectedPeerAddr: String = "" {
        didSet { UserDefaults.standard.set(selectedPeerAddr, forKey: "carryon.studio.lastAddr") }
    }
    var selectedPeerName: String = ""
    var manualAddr: String {
        didSet { UserDefaults.standard.set(manualAddr, forKey: "carryon.studio.manualAddr") }
    }
    var manualPin: String = "" {
        didSet { syncTrustSnapshot() }
    }
    var usePairedTrust: Bool = true {
        didSet { syncTrustSnapshot() }
    }

    // Listener status
    private(set) var isListening = false
    private(set) var listenDisplayAddr: String = ""
    private(set) var listenPort: UInt16 = 0
    private(set) var listenerStatus: String = "Idle"
    private(set) var needsPairingNotice = false

    // Transfer state & receipts
    private(set) var isTransferring = false
    private(set) var lastReceipt: StudioTransferReceipt?
    private(set) var receiptHistory: [StudioTransferReceipt] = []
    var toastReceipt: StudioTransferReceipt?
    var lastError: String?

    // Read-only shake feedback counter
    var readOnlyShakeCount: Double = 0

    // External wiring (set by AppState.init)
    var topology: TopologyModel?
    var discovery: EngineDiscovery?
    var onEvidence: ((String) -> Void)?

    // Listener retention: NEVER free a NetListener while a thread is blocked in accept.
    private var activeListener: NetListener?
    private var acceptLoopTask: Task<Void, Never>?
    private var toastDismissTask: Task<Void, Never>?
    private let trustBox = StudioTrustBox()
    private var fixturesLoaded = false

    init() {
        let d = UserDefaults.standard
        manualAddr = d.string(forKey: "carryon.studio.manualAddr") ?? ""
        selectedPeerAddr = d.string(forKey: "carryon.studio.lastAddr") ?? ""
        document.last_editor = Host.current().localizedName ?? "MacBook"
    }

    // MARK: - Fixture installation for `--snapshots`

    func installFixturesIfNeeded() {
        guard UIFixtures.isActive, !fixturesLoaded else { return }
        fixturesLoaded = true
        document = CanvasDocument.fixtureSample()
        authority = .activeWriter
        isListening = true
        listenDisplayAddr = "192.168.1.14:47120"
        listenPort = 47120
        listenerStatus = "Listening"
        needsPairingNotice = false
        selectedPeerAddr = "192.168.1.24:47110"
        selectedPeerName = "Pixel 9 Pro"
        let sampleReceipt = StudioTransferReceipt(
            id: UUID(uuidString: "9E2F5A10-4D31-4C7A-9F2B-1A0C8D7E6F55") ?? UUID(),
            direction: .received,
            peerName: "Pixel 9 Pro",
            elapsedMS: 138,
            bytesSent: 1_840,
            bytesRecv: 10_620,
            docHash: "a4f92c8103e7d6b19a20c4f8e71234567890abcdef1234567890abcdef123456",
            evidenceClass: "physical",
            verifyOK: true,
            verifyMessage: "evidence bundle hashes verified",
            sessionID: "studio-canvas-1",
            cutNumber: 4,
            newEpoch: 3,
            mayMutateAfter: true,
            timestamp: Date().addingTimeInterval(-120),
            evidencePath: "/tmp/studio-recv-evidence.json",
            bundleJSON: "{}"
        )
        lastReceipt = sampleReceipt
        receiptHistory = [sampleReceipt]
    }

    // MARK: - Studio pane lifecycle

    func activateStudio() {
        if UIFixtures.isActive {
            installFixturesIfNeeded()
            return
        }
        syncTrustSnapshot()
        discovery?.startBrowsing()

        if activeListener != nil {
            if listenPort > 0 {
                discovery?.startAdvertising(pairingRequired: true, port: listenPort)
            }
            isListening = true
            return
        }

        startBackgroundListener()
    }

    func deactivateStudio() {
        guard !UIFixtures.isActive else { return }
        // Foreground-first discovery (§18.3 battery hygiene); keep activeListener
        // strongly retained so the background accept thread is never freed mid-accept.
        discovery?.stopBrowsing()
        discovery?.stopAdvertising()
    }

    func syncTrustSnapshot() {
        let json: String
        if let t = topology?.trust, let serialized = try? t.toJSON() {
            json = serialized
        } else if let keychain = SecureStore.loadTrust(), let serialized = try? keychain.toJSON() {
            json = serialized
        } else {
            json = "{\"peers\":{}}"
        }
        trustBox.update(trustJSON: json, manualPin: manualPin, usePairedTrust: usePairedTrust)

        let hasPaired = ((try? TrustStore.fromJSON(json).records()) ?? []).contains { !$0.revoked }
        let hasManual = HandoffValidation.isValidPinHex(manualPin.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
        needsPairingNotice = !(hasPaired || hasManual)
    }

    private func startBackgroundListener() {
        let deviceName = Host.current().localizedName ?? "MacBook"
        let trustBox = self.trustBox

        Task { [weak self] in
            guard let self else { return }
            do {
                let bound = try await Task.detached(priority: .userInitiated) { () throws -> (NetListener, DeviceIdentity, UInt16, String) in
                    let id = try SecureStore.loadOrCreateIdentity(name: deviceName)
                    let listener = try NetListener.bind("0.0.0.0:0")
                    let wireAddr = try listener.addr()
                    let port = UInt16(wireAddr.split(separator: ":").last ?? "0") ?? 0
                    let host = PairingFlow.siteLocalIPv4() ?? "127.0.0.1"
                    return (listener, id, port, "\(host):\(port)")
                }.value

                let (listener, identity, port, displayAddr) = bound
                // Strong retention on MainActor guarantees ARC never frees `listener` mid-accept.
                self.activeListener = listener
                self.listenPort = port
                self.listenDisplayAddr = displayAddr
                self.isListening = true
                self.listenerStatus = "Listening on \(displayAddr)"
                self.discovery?.startAdvertising(pairingRequired: true, port: port)

                self.acceptLoopTask = Task.detached(priority: .utility) { [weak self] in
                    while !Task.isCancelled {
                        let snap = trustBox.snapshot()
                        guard let resolved = StudioEngineOps.buildReceiverTrust(snapshot: snap) else {
                            await MainActor.run {
                                self?.needsPairingNotice = true
                                self?.listenerStatus = "Pair a device first"
                            }
                            try? await Task.sleep(nanoseconds: 800_000_000)
                            continue
                        }

                        await MainActor.run {
                            self?.needsPairingNotice = false
                            self?.listenerStatus = "Listening (\(resolved.count) trusted)"
                        }

                        do {
                            let wire = try NetSession.accept(
                                listener: listener,
                                identity: identity,
                                trust: resolved.store
                            )
                            do {
                                if let payload = try StudioEngineOps.handleIncomingSession(wire: wire) {
                                    await MainActor.run {
                                        self?.applyReceivedPayload(payload)
                                    }
                                }
                            } catch {
                                await MainActor.run {
                                    self?.lastError = "Incoming Studio hand-off refused: \(error.localizedDescription)"
                                }
                            }
                        } catch {
                            // Unpaired peer rejected by TLS 1.3 or socket interrupted — keep listening.
                            try? await Task.sleep(nanoseconds: 250_000_000)
                        }
                    }
                }
            } catch {
                self.isListening = false
                self.listenerStatus = "Listener unavailable"
                self.lastError = "Could not start Studio listener: \(error.localizedDescription)"
            }
        }
    }

    private func applyReceivedPayload(_ payload: StudioEngineOps.ReceivedStudioPayload) {
        document = payload.document
        activeStroke = nil
        undoStack = []
        strokeCounter = max(strokeCounter, payload.document.strokes.count + 1)
        authority = .activeWriter
        lastError = nil
        recordReceipt(payload.receipt)
        onEvidence?(payload.receipt.bundleJSON)
    }

    // MARK: - Drawing & editing (gated by L4 authority)

    var canUndo: Bool {
        authority.canEdit && !document.strokes.isEmpty
    }

    var canClear: Bool {
        authority.canEdit && (!document.strokes.isEmpty || !document.note.isEmpty)
    }

    func beginOrAppendPoint(normalizedX: Double, normalizedY: Double) {
        guard authority.canEdit else {
            return
        }
        let x = CanvasStroke.clamp01(normalizedX)
        let y = CanvasStroke.clamp01(normalizedY)

        if var current = activeStroke {
            if let last = current.points.last, last.count >= 2 {
                let dx = x - last[0]
                let dy = y - last[1]
                if (dx * dx + dy * dy) < (0.0014 * 0.0014) {
                    return
                }
            }
            current.points.append([x, y])
            activeStroke = current
        } else {
            let strokeID = "s-\(strokeCounter)"
            strokeCounter += 1
            activeStroke = CanvasStroke(
                id: strokeID,
                color: document.tool.color,
                width: document.tool.width,
                kind: document.tool.kind,
                points: [[x, y]]
            )
        }
    }

    func endStroke() {
        guard authority.canEdit, let finished = activeStroke else {
            activeStroke = nil
            return
        }
        activeStroke = nil
        guard !finished.points.isEmpty else { return }
        pushUndoSnapshot()
        document.strokes.append(finished)
        document.revision += 1
        document.last_editor = Host.current().localizedName ?? "MacBook"
    }

    func undo() {
        guard authority.canEdit else { return }
        if let previous = undoStack.popLast() {
            document.strokes = previous
        } else if !document.strokes.isEmpty {
            document.strokes.removeLast()
        }
        document.revision += 1
        document.last_editor = Host.current().localizedName ?? "MacBook"
    }

    func clearCanvas() {
        guard authority.canEdit else { return }
        pushUndoSnapshot()
        document.strokes = []
        document.revision += 1
        document.last_editor = Host.current().localizedName ?? "MacBook"
    }

    func selectColor(_ hex: String) {
        document.tool.color = hex
        if document.tool.kind == .eraser {
            document.tool.kind = .pen
        }
    }

    func selectTool(_ kind: CanvasToolKind) {
        document.tool.kind = kind
    }

    func selectBrushSize(_ size: StudioBrushSize) {
        document.tool.width = size.normalizedWidth
    }

    /// Start a fresh local canvas (new session ID) or explicitly reclaim editing
    /// locally as a fresh L4 session.
    func startFreshCanvas() {
        guard !isTransferring else { return }
        activeStroke = nil
        undoStack = []
        strokeCounter = 1
        let shortID = String(UUID().uuidString.prefix(8)).lowercased()
        document = CanvasDocument(
            v: 1,
            id: "studio-\(shortID)",
            title: "Untitled Canvas",
            note: "",
            bg: "#FFFDF9",
            tool: document.tool,
            strokes: [],
            revision: 1,
            last_editor: Host.current().localizedName ?? "MacBook"
        )
        authority = .activeWriter
        lastError = nil
    }

    /// Explicit local take-back while keeping the current strokes as a new local session.
    func takeBackAsNewSession() {
        guard !isTransferring else { return }
        let shortID = String(UUID().uuidString.prefix(8)).lowercased()
        document.id = "studio-\(shortID)"
        document.revision += 1
        document.last_editor = Host.current().localizedName ?? "MacBook"
        authority = .activeWriter
        lastError = nil
    }

    private func pushUndoSnapshot() {
        undoStack.append(document.strokes)
        if undoStack.count > 40 {
            undoStack.removeFirst()
        }
    }

    // MARK: - Peer resolution (filters out self!)

    func nonSelfNearbyPeers(from allNearby: [DeviceItem]) -> [DeviceItem] {
        let selfInstance = discovery?.instanceName ?? ""
        let selfAdvertised = discovery?.advertisedName ?? ""
        let selfAddr = listenDisplayAddr

        return allNearby.filter { item in
            if !selfAddr.isEmpty, item.address == selfAddr { return false }
            if !selfInstance.isEmpty, item.id == selfInstance { return false }
            if !selfAdvertised.isEmpty, item.name.lowercased() == selfAdvertised.lowercased() { return false }
            if let peers = discovery?.peers,
               let match = peers.first(where: { $0.address == item.address }) {
                if match.instanceName == selfInstance || match.instanceName == selfAdvertised {
                    return false
                }
            }
            return true
        }
    }

    func syncSelectedPeer(from nearby: [DeviceItem]) {
        let candidates = nonSelfNearbyPeers(from: nearby)
        if let current = candidates.first(where: { $0.address == selectedPeerAddr }) {
            selectedPeerName = current.name
            return
        }
        if let first = candidates.first, let addr = first.address {
            selectedPeerAddr = addr
            selectedPeerName = first.name
        } else if !manualAddr.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            selectedPeerAddr = manualAddr.trimmingCharacters(in: .whitespacesAndNewlines)
            selectedPeerName = selectedPeerAddr
        }
    }

    func pickPeer(_ device: DeviceItem) {
        guard let addr = device.address else { return }
        selectedPeerAddr = addr
        selectedPeerName = device.name
    }

    func applyManualTarget() {
        let trimmed = manualAddr.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        selectedPeerAddr = trimmed
        selectedPeerName = trimmed
        syncTrustSnapshot()
    }

    var effectiveTargetAddress: String {
        let trimmedSelected = selectedPeerAddr.trimmingCharacters(in: .whitespacesAndNewlines)
        if HandoffValidation.isValidReceiverAddr(trimmedSelected) {
            return trimmedSelected
        }
        return manualAddr.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var effectiveTargetName: String {
        if !selectedPeerName.isEmpty && selectedPeerAddr == effectiveTargetAddress {
            return selectedPeerName
        }
        return effectiveTargetAddress.isEmpty ? "Nearby Device" : effectiveTargetAddress
    }

    var hasReachableTarget: Bool {
        HandoffValidation.isValidReceiverAddr(effectiveTargetAddress)
    }

    // MARK: - Real Send Hand-Off (TLS Client + L4 Authority Relinquish)

    func continueOnPeer() async {
        guard !UIFixtures.isActive else { return }
        guard !isTransferring, authority.canEdit else { return }

        let targetAddr = effectiveTargetAddress
        let peerName = effectiveTargetName
        guard HandoffValidation.isValidReceiverAddr(targetAddr) else {
            lastError = "Choose a nearby device or enter an IPv4:port address first."
            return
        }

        syncTrustSnapshot()
        let snap = trustBox.snapshot()
        let docSnapshot = document
        let localName = Host.current().localizedName ?? "MacBook"

        isTransferring = true
        lastError = nil
        authority = .transferring(to: peerName)

        do {
            let receipt = try await Task.detached(priority: .userInitiated) {
                try StudioEngineOps.sendCanvas(
                    document: docSnapshot,
                    targetAddr: targetAddr,
                    peerName: peerName,
                    localDeviceName: localName,
                    usePairedTrust: snap.usePairedTrust,
                    fallbackTrustJSON: snap.trustJSON,
                    manualPin: snap.manualPin
                )
            }.value

            isTransferring = false
            authority = receipt.mayMutateAfter ? .activeWriter : .readOnly(heldBy: peerName)
            recordReceipt(receipt)
            onEvidence?(receipt.bundleJSON)
        } catch {
            isTransferring = false
            authority = .activeWriter
            lastError = error.localizedDescription
        }
    }

    // MARK: - Bonus Local Loopback Hand-Off (LOCAL, §2)

    func runLocalLoopbackHandoff() async {
        guard !UIFixtures.isActive else { return }
        guard !isTransferring else { return }

        let docSnapshot = document
        let localName = Host.current().localizedName ?? "MacBook"

        isTransferring = true
        lastError = nil
        let previousAuthority = authority
        authority = .transferring(to: "Local Preview")

        do {
            let payload = try await StudioEngineOps.runLocalLoopback(
                document: docSnapshot,
                localDeviceName: localName
            )
            isTransferring = false
            document = payload.document
            document.revision += 1
            authority = .activeWriter
            recordReceipt(payload.receipt)
            onEvidence?(payload.receipt.bundleJSON)
        } catch {
            isTransferring = false
            authority = previousAuthority
            lastError = "Local loopback hand-off failed: \(error.localizedDescription)"
        }
    }

    // MARK: - Receipts & Toast

    private func recordReceipt(_ receipt: StudioTransferReceipt) {
        lastReceipt = receipt
        receiptHistory.insert(receipt, at: 0)
        if receiptHistory.count > 20 {
            receiptHistory.removeLast()
        }
        toastReceipt = receipt
        toastDismissTask?.cancel()
        toastDismissTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 6_500_000_000)
            guard !Task.isCancelled else { return }
            self?.toastReceipt = nil
        }
    }

    func dismissToast() {
        toastDismissTask?.cancel()
        toastReceipt = nil
    }
}
