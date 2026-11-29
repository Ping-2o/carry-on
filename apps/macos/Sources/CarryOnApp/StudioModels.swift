/*
 * StudioModels.swift — cross-platform data & wire contract for Carry-On Studio
 * (`org.carryon.studio.v1`).
 *
 * Wire compatibility: `CanvasDocument`, `CanvasStroke`, `CanvasToolState`, and
 * `StudioDescriptor` match the Android Studio implementation 1:1. Every field
 * crossing the wire is pure data (no executable paths, class names, or shell
 * strings — spec §3.8).
 */

import CarryOnKit
import Foundation
import SwiftUI

// MARK: - Tool & Palette

enum CanvasToolKind: String, Codable, CaseIterable, Sendable, Identifiable {
    case pen
    case marker
    case eraser

    init(from decoder: Decoder) throws {
        let raw = (try? decoder.singleValueContainer().decode(String.self))?.lowercased() ?? "pen"
        switch raw {
        case "marker": self = .marker
        case "eraser": self = .eraser
        default: self = .pen
        }
    }

    var id: String { rawValue }

    var title: String {
        switch self {
        case .pen: return "Pen"
        case .marker: return "Highlighter"
        case .eraser: return "Eraser"
        }
    }

    var symbol: String {
        switch self {
        case .pen: return "pencil.tip"
        case .marker: return "highlighter"
        case .eraser: return "eraser"
        }
    }

    var strokeOpacity: Double {
        switch self {
        case .pen: return 1.0
        case .marker: return 0.36
        case .eraser: return 1.0
        }
    }

    var widthMultiplier: Double {
        switch self {
        case .pen: return 1.0
        case .marker: return 2.5
        case .eraser: return 2.4
        }
    }
}

struct StudioColorSwatch: Identifiable, Equatable, Sendable {
    let hex: String
    let name: String

    var id: String { hex }
    var color: Color { Color(studioHex: hex) }

    /// Curated studio ink palette (compatible with Android Studio).
    static let all: [StudioColorSwatch] = [
        StudioColorSwatch(hex: "#141413", name: "Graphite Ink"),
        StudioColorSwatch(hex: "#FF4F17", name: "Vermilion"),
        StudioColorSwatch(hex: "#007AFF", name: "Cobalt"),
        StudioColorSwatch(hex: "#28CD41", name: "Emerald"),
        StudioColorSwatch(hex: "#FF9500", name: "Amber"),
        StudioColorSwatch(hex: "#5856D6", name: "Indigo"),
    ]
}

enum StudioBrushSize: CaseIterable, Identifiable, Equatable, Sendable {
    case small
    case medium
    case large

    var id: String { label }

    var label: String {
        switch self {
        case .small: return "S"
        case .medium: return "M"
        case .large: return "L"
        }
    }

    var normalizedWidth: Double {
        switch self {
        case .small: return 0.005
        case .medium: return 0.009
        case .large: return 0.018
        }
    }

    var dotDiameter: CGFloat {
        switch self {
        case .small: return 5
        case .medium: return 8.5
        case .large: return 12.5
        }
    }

    static func closest(to width: Double) -> StudioBrushSize {
        allCases.min(by: { abs($0.normalizedWidth - width) < abs($1.normalizedWidth - width) }) ?? .medium
    }
}

// MARK: - Wire Document Schema (`org.carryon.studio.v1`)

struct CanvasToolState: Codable, Equatable, Sendable {
    var color: String
    var width: Double
    var kind: CanvasToolKind

    init(color: String = "#141413", width: Double = 0.009, kind: CanvasToolKind = .pen) {
        self.color = color
        self.width = width
        self.kind = kind
    }

    private enum CodingKeys: String, CodingKey {
        case color, width, kind
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        color = try c.decodeIfPresent(String.self, forKey: .color) ?? "#141413"
        let rawW = try c.decodeIfPresent(Double.self, forKey: .width) ?? 0.009
        width = rawW.isFinite ? max(0.001, min(0.1, rawW)) : 0.009
        kind = try c.decodeIfPresent(CanvasToolKind.self, forKey: .kind) ?? .pen
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(color, forKey: .color)
        try c.encode(CanvasStroke.round4(max(0.001, min(0.1, width))), forKey: .width)
        try c.encode(kind, forKey: .kind)
    }
}

struct CanvasStroke: Codable, Equatable, Identifiable, Sendable {
    var id: String
    var color: String
    var width: Double
    var kind: CanvasToolKind
    /// Normalized `[x, y]` pairs in `0.0...1.0`.
    var points: [[Double]]

    private enum CodingKeys: String, CodingKey {
        case id, color, width, kind, points
    }

    init(id: String, color: String, width: Double, kind: CanvasToolKind, points: [[Double]]) {
        self.id = id
        self.color = color
        self.width = width.isFinite ? max(0.001, min(0.1, width)) : 0.009
        self.kind = kind
        self.points = points.compactMap { pair in
            guard pair.count >= 2, pair[0].isFinite, pair[1].isFinite else { return nil }
            return [Self.clamp01(pair[0]), Self.clamp01(pair[1])]
        }
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        color = try c.decodeIfPresent(String.self, forKey: .color) ?? "#141413"
        let rawW = try c.decodeIfPresent(Double.self, forKey: .width) ?? 0.009
        width = rawW.isFinite ? max(0.001, min(0.1, rawW)) : 0.009
        kind = try c.decodeIfPresent(CanvasToolKind.self, forKey: .kind) ?? .pen
        let rawPoints = try c.decodeIfPresent([[Double]].self, forKey: .points) ?? []
        points = rawPoints.compactMap { pair in
            guard pair.count >= 2, pair[0].isFinite, pair[1].isFinite else { return nil }
            return [Self.clamp01(pair[0]), Self.clamp01(pair[1])]
        }
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(color, forKey: .color)
        try c.encode(Self.round4(width), forKey: .width)
        try c.encode(kind, forKey: .kind)
        let rounded: [[Double]] = points.compactMap { pair in
            guard pair.count >= 2, pair[0].isFinite, pair[1].isFinite else { return nil }
            return [Self.round4(Self.clamp01(pair[0])), Self.round4(Self.clamp01(pair[1]))]
        }
        try c.encode(rounded, forKey: .points)
    }

    static func clamp01(_ value: Double) -> Double {
        min(1.0, max(0.0, value))
    }

    static func round4(_ value: Double) -> Double {
        (value * 10_000.0).rounded() / 10_000.0
    }
}

struct CanvasDocument: Codable, Equatable, Sendable {
    var v: Int
    var id: String
    var title: String
    var note: String
    var bg: String
    var tool: CanvasToolState
    var strokes: [CanvasStroke]
    var revision: UInt64
    var last_editor: String

    private enum CodingKeys: String, CodingKey {
        case v, id, title, note, bg, tool, strokes, revision, last_editor
    }

    init(
        v: Int = 1,
        id: String = "studio-canvas-1",
        title: String = "Untitled Canvas",
        note: String = "",
        bg: String = "#FFFDF9",
        tool: CanvasToolState = CanvasToolState(),
        strokes: [CanvasStroke] = [],
        revision: UInt64 = 1,
        last_editor: String = "MacBook"
    ) {
        self.v = v
        self.id = id
        self.title = title
        self.note = note
        self.bg = bg
        self.tool = tool
        self.strokes = strokes
        self.revision = revision
        self.last_editor = last_editor
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        v = try c.decodeIfPresent(Int.self, forKey: .v) ?? 1
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? "studio-canvas-1"
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? "Untitled Canvas"
        note = try c.decodeIfPresent(String.self, forKey: .note) ?? ""
        bg = try c.decodeIfPresent(String.self, forKey: .bg) ?? "#FFFDF9"
        tool = try c.decodeIfPresent(CanvasToolState.self, forKey: .tool) ?? CanvasToolState()
        strokes = try c.decodeIfPresent([CanvasStroke].self, forKey: .strokes) ?? []
        revision = try c.decodeIfPresent(UInt64.self, forKey: .revision) ?? 1
        last_editor = try c.decodeIfPresent(String.self, forKey: .last_editor) ?? "Peer"
    }

    func encodeJSONData() throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.withoutEscapingSlashes]
        return try encoder.encode(self)
    }

    static func decode(from data: Data) throws -> CanvasDocument {
        try JSONDecoder().decode(CanvasDocument.self, from: data)
    }

    /// Deterministic sample sketch for `--snapshots` UI screenshots.
    static func fixtureSample() -> CanvasDocument {
        CanvasDocument(
            v: 1,
            id: "studio-canvas-1",
            title: "Cabin Floorplan Sketch",
            note: "South terrace opening — continuing sketch on Pixel 9 Pro.",
            bg: "#FFFDF9",
            tool: CanvasToolState(color: "#FF4F17", width: 0.009, kind: .pen),
            strokes: [
                // Warm highlighter band
                CanvasStroke(
                    id: "s-1",
                    color: "#FF9500",
                    width: 0.015,
                    kind: .marker,
                    points: [
                        [0.16, 0.30], [0.26, 0.295], [0.36, 0.30], [0.46, 0.305]
                    ]
                ),
                // Main studio room outline
                CanvasStroke(
                    id: "s-2",
                    color: "#141413",
                    width: 0.008,
                    kind: .pen,
                    points: [
                        [0.16, 0.38], [0.44, 0.38], [0.44, 0.72], [0.16, 0.72], [0.16, 0.38]
                    ]
                ),
                // Vermilion sightline arrow
                CanvasStroke(
                    id: "s-3",
                    color: "#FF4F17",
                    width: 0.010,
                    kind: .pen,
                    points: [
                        [0.47, 0.54], [0.52, 0.48], [0.58, 0.47], [0.63, 0.52]
                    ]
                ),
                CanvasStroke(
                    id: "s-4",
                    color: "#FF4F17",
                    width: 0.010,
                    kind: .pen,
                    points: [
                        [0.605, 0.485], [0.635, 0.522], [0.598, 0.545]
                    ]
                ),
                // East terrace deck box
                CanvasStroke(
                    id: "s-5",
                    color: "#007AFF",
                    width: 0.008,
                    kind: .pen,
                    points: [
                        [0.67, 0.36], [0.83, 0.36], [0.83, 0.72], [0.67, 0.72], [0.67, 0.36]
                    ]
                ),
                // Approval mark inside terrace
                CanvasStroke(
                    id: "s-6",
                    color: "#28CD41",
                    width: 0.010,
                    kind: .pen,
                    points: [
                        [0.72, 0.54], [0.745, 0.575], [0.79, 0.50]
                    ]
                ),
            ],
            revision: 7,
            last_editor: "Studio MacBook Pro"
        )
    }
}

// MARK: - Feature-Negotiation Descriptor (`org.carryon.studio.v1`)

struct StudioDescriptor: Sendable, Equatable {
    static let marker = "org.carryon.studio.v1"

    var session: String
    var cut: UInt64
    var docHash: String
    var docId: String
    var from: String
    var rev: UInt64
    var evidenceClass: String
    var replyAddr: String?

    init(
        session: String,
        cut: UInt64,
        docHash: String,
        docId: String,
        from: String,
        rev: UInt64,
        evidenceClass: String,
        replyAddr: String? = nil
    ) {
        self.session = session
        self.cut = cut
        self.docHash = docHash.lowercased()
        self.docId = Self.sanitize(docId, fallback: "studio-canvas-1")
        self.from = Self.sanitize(from, fallback: "MacBook")
        self.rev = rev
        self.evidenceClass = evidenceClass == "physical" ? "physical" : "local"
        if let rawReply = replyAddr {
            let clean = Self.sanitize(rawReply, fallback: "")
            self.replyAddr = Self.isValidReplyAddr(clean) ? clean : nil
        } else {
            self.replyAddr = nil
        }
    }

    var features: [String] {
        var out = [
            Self.marker,
            "session=\(session)",
            "cut=\(cut)",
            "doc_hash=\(docHash)",
            "doc_id=\(docId)",
            "from=\(from)",
            "rev=\(rev)",
            "evid=\(evidenceClass)",
        ]
        if let replyAddr, Self.isValidReplyAddr(replyAddr) {
            out.append("reply_addr=\(replyAddr)")
        }
        return out
    }

    static func isValidReplyAddr(_ raw: String) -> Bool {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !trimmed.contains(where: { $0.isWhitespace }) else { return false }
        if HandoffValidation.isValidReceiverAddr(trimmed) {
            return true
        }
        // Also accept bracketed IPv6 `[host]:port` for wire parity with Android.
        guard trimmed.hasPrefix("["), let close = trimmed.range(of: "]:") else { return false }
        let host = String(trimmed[trimmed.index(after: trimmed.startIndex)..<close.lowerBound])
        let portText = String(trimmed[close.upperBound...])
        guard !host.isEmpty,
              let port = UInt32(portText), (1...65535).contains(port),
              portText.count <= 5, !portText.hasPrefix("0") else {
            return false
        }
        return true
    }

    static func isRoutableReplyAddr(_ raw: String) -> Bool {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard isValidReplyAddr(trimmed) else { return false }
        let host: String
        if trimmed.hasPrefix("["), let close = trimmed.firstIndex(of: "]") {
            host = String(trimmed[trimmed.index(after: trimmed.startIndex)..<close]).lowercased()
        } else if let colon = trimmed.lastIndex(of: ":") {
            host = String(trimmed[..<colon]).lowercased()
        } else {
            return false
        }
        if host.isEmpty || host == "127.0.0.1" || host == "localhost" || host == "::1" {
            return false
        }
        if host == "0.0.0.0" || host == "::" || host.hasPrefix("fe80:") {
            return false
        }
        return true
    }

    static func sanitize(_ raw: String, fallback: String) -> String {
        let filtered = raw.unicodeScalars.filter { scalar in
            if scalar == "=" || scalar == "\n" || scalar == "\r" { return false }
            if CharacterSet.controlCharacters.contains(scalar) { return false }
            return true
        }
        let trimmed = String(String.UnicodeScalarView(filtered))
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let capped = String(trimmed.prefix(64))
        return capped.isEmpty ? fallback : capped
    }

    static func parse(features: [String]) -> StudioDescriptor? {
        guard features.contains(marker) else { return nil }
        var session: String?
        var cut: UInt64?
        var docHash: String?
        var docId: String?
        var from: String?
        var rev: UInt64?
        var evid: String?
        var seenReplyAddr = false
        var replyAddr: String?

        for f in features {
            guard let eq = f.firstIndex(of: "=") else { continue }
            let key = String(f[f.startIndex..<eq])
            let value = String(f[f.index(after: eq)...]).trimmingCharacters(in: .whitespacesAndNewlines)
            switch key {
            case "session":
                if session != nil { return nil }
                session = value
            case "cut":
                if cut != nil { return nil }
                guard let parsedCut = UInt64(value) else { return nil }
                cut = parsedCut
            case "doc_hash":
                if docHash != nil { return nil }
                docHash = value.lowercased()
            case "doc_id":
                if docId != nil { return nil }
                docId = Self.sanitize(value, fallback: "")
            case "from":
                if from != nil { return nil }
                from = Self.sanitize(value, fallback: "")
            case "rev":
                if rev != nil { return nil }
                guard let parsedRev = UInt64(value) else { return nil }
                rev = parsedRev
            case "evid":
                if evid != nil { return nil }
                evid = value
            case "reply_addr":
                if seenReplyAddr { return nil }
                seenReplyAddr = true
                let clean = Self.sanitize(value, fallback: "")
                if Self.isValidReplyAddr(clean) {
                    replyAddr = clean
                }
            default: break
            }
        }

        guard let s = session, !s.isEmpty,
              let c = cut,
              let h = docHash, HandoffValidation.isValidPinHex(h),
              let dId = docId, !dId.isEmpty,
              let fName = from, !fName.isEmpty,
              let r = rev,
              let e = evid, e == "local" || e == "physical"
        else { return nil }

        return StudioDescriptor(
            session: s,
            cut: c,
            docHash: h,
            docId: dId,
            from: fName,
            rev: r,
            evidenceClass: e,
            replyAddr: replyAddr
        )
    }
}

// MARK: - Authority & Receipts

enum StudioAuthority: Equatable, Sendable {
    case activeWriter
    case transferring(to: String)
    case readOnly(heldBy: String)

    var canEdit: Bool {
        if case .activeWriter = self { return true }
        return false
    }

    var pillTitle: String {
        switch self {
        case .activeWriter: return "Editing here"
        case .transferring(let peer): return "Sending to \(peer)…"
        case .readOnly(let peer): return "Editing on \(peer)"
        }
    }

    var pillSymbol: String {
        switch self {
        case .activeWriter: return "pencil.circle.fill"
        case .transferring: return "arrow.triangle.2.circlepath"
        case .readOnly: return "lock.fill"
        }
    }

    var pillTone: StatusTone {
        switch self {
        case .activeWriter: return .success
        case .transferring: return .info
        case .readOnly: return .warning
        }
    }
}

struct StudioTransferReceipt: Identifiable, Equatable, Sendable, Codable {
    enum Direction: String, Sendable, Codable {
        case sent = "Sent"
        case received = "Received"
        case localLoopback = "Local Preview"
    }

    let id: UUID
    let direction: Direction
    let peerName: String
    let documentTitle: String
    let elapsedMS: Double
    let bytesSent: UInt64
    let bytesRecv: UInt64
    let docHash: String
    let evidenceClass: String
    let verifyOK: Bool
    let verifyMessage: String
    let sessionID: String
    let cutNumber: UInt64
    let newEpoch: UInt64?
    let mayMutateAfter: Bool
    let timestamp: Date
    let evidencePath: String
    let bundleJSON: String

    init(
        id: UUID,
        direction: Direction,
        peerName: String,
        documentTitle: String = "Studio Canvas",
        elapsedMS: Double,
        bytesSent: UInt64,
        bytesRecv: UInt64,
        docHash: String,
        evidenceClass: String,
        verifyOK: Bool,
        verifyMessage: String,
        sessionID: String,
        cutNumber: UInt64,
        newEpoch: UInt64?,
        mayMutateAfter: Bool,
        timestamp: Date,
        evidencePath: String,
        bundleJSON: String
    ) {
        self.id = id
        self.direction = direction
        self.peerName = peerName
        self.documentTitle = documentTitle.isEmpty ? "Studio Canvas" : documentTitle
        self.elapsedMS = elapsedMS
        self.bytesSent = bytesSent
        self.bytesRecv = bytesRecv
        self.docHash = docHash
        self.evidenceClass = evidenceClass
        self.verifyOK = verifyOK
        self.verifyMessage = verifyMessage
        self.sessionID = sessionID
        self.cutNumber = cutNumber
        self.newEpoch = newEpoch
        self.mayMutateAfter = mayMutateAfter
        self.timestamp = timestamp
        self.evidencePath = evidencePath
        self.bundleJSON = bundleJSON
    }

    private enum CodingKeys: String, CodingKey {
        case id, direction, peerName, documentTitle, elapsedMS, bytesSent, bytesRecv
        case docHash, evidenceClass, verifyOK, verifyMessage, sessionID, cutNumber
        case newEpoch, mayMutateAfter, timestamp, evidencePath
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(UUID.self, forKey: .id)
        direction = try c.decode(Direction.self, forKey: .direction)
        peerName = try c.decode(String.self, forKey: .peerName)
        documentTitle = try c.decodeIfPresent(String.self, forKey: .documentTitle) ?? "Studio Canvas"
        elapsedMS = try c.decode(Double.self, forKey: .elapsedMS)
        bytesSent = try c.decode(UInt64.self, forKey: .bytesSent)
        bytesRecv = try c.decode(UInt64.self, forKey: .bytesRecv)
        docHash = try c.decode(String.self, forKey: .docHash)
        evidenceClass = try c.decode(String.self, forKey: .evidenceClass)
        verifyOK = try c.decode(Bool.self, forKey: .verifyOK)
        verifyMessage = try c.decode(String.self, forKey: .verifyMessage)
        sessionID = try c.decode(String.self, forKey: .sessionID)
        cutNumber = try c.decode(UInt64.self, forKey: .cutNumber)
        newEpoch = try c.decodeIfPresent(UInt64.self, forKey: .newEpoch)
        mayMutateAfter = try c.decode(Bool.self, forKey: .mayMutateAfter)
        timestamp = try c.decode(Date.self, forKey: .timestamp)
        evidencePath = try c.decodeIfPresent(String.self, forKey: .evidencePath) ?? ""
        bundleJSON = ""
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(direction, forKey: .direction)
        try c.encode(peerName, forKey: .peerName)
        try c.encode(documentTitle, forKey: .documentTitle)
        try c.encode(elapsedMS, forKey: .elapsedMS)
        try c.encode(bytesSent, forKey: .bytesSent)
        try c.encode(bytesRecv, forKey: .bytesRecv)
        try c.encode(docHash, forKey: .docHash)
        try c.encode(evidenceClass, forKey: .evidenceClass)
        try c.encode(verifyOK, forKey: .verifyOK)
        try c.encode(verifyMessage, forKey: .verifyMessage)
        try c.encode(sessionID, forKey: .sessionID)
        try c.encode(cutNumber, forKey: .cutNumber)
        try c.encodeIfPresent(newEpoch, forKey: .newEpoch)
        try c.encode(mayMutateAfter, forKey: .mayMutateAfter)
        try c.encode(timestamp, forKey: .timestamp)
        try c.encode(evidencePath, forKey: .evidencePath)
    }

    var totalBytes: UInt64 { bytesSent + bytesRecv }
    var shortHash: String { String(docHash.prefix(12)) }
    var isLocalOnly: Bool { evidenceClass != "physical" }
    var transferScopeLabel: String { isLocalOnly ? "Local Preview (This Mac)" : "Direct Wi-Fi Transfer" }

    var toastHeadline: String {
        let timing = CarryFormat.milliseconds(elapsedMS)
        let size = CarryFormat.bytes(totalBytes)
        switch direction {
        case .sent:
            return "Sent to \(peerName) · \(timing) · \(size)"
        case .received:
            return "Received from \(peerName) · \(timing) · \(size)"
        case .localLoopback:
            return "Local preview (this Mac) · \(timing) · \(size)"
        }
    }
}

// MARK: - Studio Errors

enum StudioError: LocalizedError, Sendable {
    case missingIdentity
    case noTrustedPeers
    case invalidAddress(String)
    case invalidPin
    case encodingFailed
    case adapterParamsEncodingFailed
    case importIncomplete(String)
    case digestMismatch(expected: String, actual: String)
    case invalidDocumentJSON
    case incompatibleDescriptor(String)
    case oracleDisagreed(String)
    case authorityInvariantViolated(String)
    case evidenceVerificationFailed(String)

    var errorDescription: String? {
        switch self {
        case .missingIdentity:
            return "This Mac is still initializing. Try again in a moment."
        case .noTrustedPeers:
            return "No trusted devices paired yet. Pair a device in Devices or connect with a manual PIN."
        case .invalidAddress(let addr):
            return "Couldn't read address '\(addr)'. Use host:port, such as 192.168.1.24:47110."
        case .invalidPin:
            return "Enter a valid 64-character hex device PIN."
        case .encodingFailed:
            return "Could not prepare the canvas for transfer."
        case .adapterParamsEncodingFailed:
            return "Could not prepare the canvas session."
        case .importIncomplete:
            return "The canvas transfer didn't finish cleanly."
        case .digestMismatch:
            return "Verification failed — the received canvas was rejected."
        case .invalidDocumentJSON:
            return "The received canvas couldn't be read."
        case .incompatibleDescriptor(let detail):
            return "Incoming hand-off wasn't a valid Studio canvas (\(detail))."
        case .oracleDisagreed:
            return "The canvas state couldn't be verified after transfer."
        case .authorityInvariantViolated:
            return "Could not confirm single-writer hand-off."
        case .evidenceVerificationFailed(let msg):
            return "Transfer verification failed: \(msg)"
        }
    }
}

// MARK: - Hex Color Helper

extension Color {
    init(studioHex hex: String) {
        let cleaned = hex.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "#", with: "")
        var value: UInt64 = 0
        guard Scanner(string: cleaned).scanHexInt64(&value) else {
            self = Color(red: 0.08, green: 0.08, blue: 0.075)
            return
        }
        if cleaned.count == 6 {
            let r = Double((value & 0xFF0000) >> 16) / 255.0
            let g = Double((value & 0x00FF00) >> 8) / 255.0
            let b = Double(value & 0x0000FF) / 255.0
            self = Color(red: r, green: g, blue: b)
        } else if cleaned.count == 8 {
            let a = Double((value & 0xFF000000) >> 24) / 255.0
            let r = Double((value & 0x00FF0000) >> 16) / 255.0
            let g = Double((value & 0x0000FF00) >> 8) / 255.0
            let b = Double(value & 0x000000FF) / 255.0
            self = Color(red: r, green: g, blue: b, opacity: a)
        } else {
            self = Color(red: 0.08, green: 0.08, blue: 0.075)
        }
    }
}
