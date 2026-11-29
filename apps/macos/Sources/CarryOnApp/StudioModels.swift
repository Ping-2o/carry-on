/*
 * StudioModels.swift — cross-platform data & wire contract for Carry-On Studio
 * (`org.carryon.studio.v1`).
 *
 * Wire compatibility: `CanvasDocument`, `CanvasStroke`, `CanvasToolState`, and
 * `StudioDescriptor` match the Android Studio implementation 1:1. Every field
 * crossing the wire is pure data (no executable paths, class names, or shell
 * strings — spec §3.8).
 *
 * Claim-label law (§2): every receipt carries an explicit evidence class
 * (`physical` only for non-loopback LAN peers; `local` for 127.0.0.1 loopback).
 */

import CarryOnKit
import Foundation
import SwiftUI

// MARK: - Tool & palette

enum CanvasToolKind: String, Codable, CaseIterable, Sendable, Identifiable {
    case pen
    case marker
    case eraser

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

    /// Curated Apple HIG Studio palette (shared 1:1 with Android).
    static let all: [StudioColorSwatch] = [
        StudioColorSwatch(hex: "#1C1C1E", name: "Ink"),
        StudioColorSwatch(hex: "#007AFF", name: "Blue"),
        StudioColorSwatch(hex: "#FF3B30", name: "Coral Red"),
        StudioColorSwatch(hex: "#34C759", name: "Emerald"),
        StudioColorSwatch(hex: "#FF9500", name: "Tangerine"),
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

// MARK: - Wire document schema (`org.carryon.studio.v1`)

struct CanvasToolState: Codable, Equatable, Sendable {
    var color: String
    var width: Double
    var kind: CanvasToolKind

    init(color: String = "#007AFF", width: Double = 0.009, kind: CanvasToolKind = .pen) {
        self.color = color
        self.width = width
        self.kind = kind
    }

    private enum CodingKeys: String, CodingKey {
        case color, width, kind
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        color = try c.decodeIfPresent(String.self, forKey: .color) ?? "#007AFF"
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
        color = try c.decodeIfPresent(String.self, forKey: .color) ?? "#1C1C1E"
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
        title: String = "Carry-On Studio",
        note: String = "",
        bg: String = "#FFFFFF",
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
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? "Carry-On Studio"
        note = try c.decodeIfPresent(String.self, forKey: .note) ?? ""
        bg = try c.decodeIfPresent(String.self, forKey: .bg) ?? "#FFFFFF"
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

    /// Deterministic sample sketch for `--snapshots` UI screenshots (never touches FFI).
    static func fixtureSample() -> CanvasDocument {
        CanvasDocument(
            v: 1,
            id: "studio-canvas-1",
            title: "Product Flow Sketch",
            note: "Drafting L4 authority transfer — continue sketching on Pixel 9 Pro.",
            bg: "#FFFFFF",
            tool: CanvasToolState(color: "#007AFF", width: 0.009, kind: .pen),
            strokes: [
                // Smooth highlighter accent band
                CanvasStroke(
                    id: "s-1",
                    color: "#FF9500",
                    width: 0.014,
                    kind: .marker,
                    points: [
                        [0.16, 0.34], [0.24, 0.33], [0.33, 0.335], [0.42, 0.34]
                    ]
                ),
                // Left device box sketch
                CanvasStroke(
                    id: "s-2",
                    color: "#1C1C1E",
                    width: 0.008,
                    kind: .pen,
                    points: [
                        [0.14, 0.42], [0.38, 0.42], [0.38, 0.68], [0.14, 0.68], [0.14, 0.42]
                    ]
                ),
                // Curved hand-off arrow in Apple Blue
                CanvasStroke(
                    id: "s-3",
                    color: "#007AFF",
                    width: 0.010,
                    kind: .pen,
                    points: [
                        [0.42, 0.54], [0.47, 0.48], [0.53, 0.47], [0.58, 0.52]
                    ]
                ),
                CanvasStroke(
                    id: "s-4",
                    color: "#007AFF",
                    width: 0.010,
                    kind: .pen,
                    points: [
                        [0.555, 0.485], [0.585, 0.522], [0.548, 0.545]
                    ]
                ),
                // Right phone outline in Indigo
                CanvasStroke(
                    id: "s-5",
                    color: "#5856D6",
                    width: 0.008,
                    kind: .pen,
                    points: [
                        [0.64, 0.36], [0.80, 0.36], [0.80, 0.72], [0.64, 0.72], [0.64, 0.36]
                    ]
                ),
                // Checkmark inside destination phone in Emerald
                CanvasStroke(
                    id: "s-6",
                    color: "#34C759",
                    width: 0.010,
                    kind: .pen,
                    points: [
                        [0.69, 0.54], [0.715, 0.575], [0.76, 0.50]
                    ]
                ),
            ],
            revision: 7,
            last_editor: "Studio MacBook Pro"
        )
    }
}

// MARK: - Feature-negotiation descriptor (`org.carryon.studio.v1`)

struct StudioDescriptor: Sendable, Equatable {
    static let marker = "org.carryon.studio.v1"

    var session: String
    var cut: UInt64
    var docHash: String
    var docId: String
    var from: String
    var rev: UInt64
    /// `"physical"` or `"local"` (§2 label law).
    var evidenceClass: String

    init(
        session: String,
        cut: UInt64,
        docHash: String,
        docId: String,
        from: String,
        rev: UInt64,
        evidenceClass: String
    ) {
        self.session = session
        self.cut = cut
        self.docHash = docHash.lowercased()
        self.docId = Self.sanitize(docId, fallback: "studio-canvas-1")
        self.from = Self.sanitize(from, fallback: "MacBook")
        self.rev = rev
        self.evidenceClass = evidenceClass == "physical" ? "physical" : "local"
    }

    var features: [String] {
        [
            Self.marker,
            "session=\(session)",
            "cut=\(cut)",
            "doc_hash=\(docHash)",
            "doc_id=\(docId)",
            "from=\(from)",
            "rev=\(rev)",
            "evid=\(evidenceClass)",
        ]
    }

    /// Strip `=`, newlines, and control characters; cap at 64 chars (§3.8 data-only).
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

    /// Fail-closed parser: refuses missing marker, malformed hash, or invalid evidence class.
    static func parse(features: [String]) -> StudioDescriptor? {
        guard features.contains(marker) else { return nil }
        var session: String?
        var cut: UInt64?
        var docHash: String?
        var docId: String?
        var from: String?
        var rev: UInt64?
        var evid: String?

        for f in features {
            guard let eq = f.firstIndex(of: "=") else { continue }
            let key = String(f[f.startIndex..<eq])
            let value = String(f[f.index(after: eq)...])
            switch key {
            case "session": if session == nil { session = value }
            case "cut": if cut == nil { cut = UInt64(value) }
            case "doc_hash": if docHash == nil { docHash = value.lowercased() }
            case "doc_id": if docId == nil { docId = value }
            case "from": if from == nil { from = value }
            case "rev": if rev == nil { rev = UInt64(value) }
            case "evid": if evid == nil { evid = value }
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
            evidenceClass: e
        )
    }
}

// MARK: - Authority & receipts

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
        case .activeWriter: return "Active · L4 Writer"
        case .transferring(let peer): return "Handing off to \(peer)…"
        case .readOnly(let peer): return "Read-Only · Active on \(peer)"
        }
    }

    var pillSymbol: String {
        switch self {
        case .activeWriter: return "checkmark.seal.fill"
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

struct StudioTransferReceipt: Identifiable, Equatable, Sendable {
    enum Direction: String, Sendable {
        case sent = "Sent"
        case received = "Received"
        case localLoopback = "Local Loopback"
    }

    let id: UUID
    let direction: Direction
    let peerName: String
    let elapsedMS: Double
    let bytesSent: UInt64
    let bytesRecv: UInt64
    let docHash: String
    /// `"physical"` or `"local"` (§2 label law).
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

    var totalBytes: UInt64 { bytesSent + bytesRecv }
    var shortHash: String { String(docHash.prefix(12)) }
    var evidenceLabel: String { evidenceClass == "physical" ? "PHYSICAL" : "LOCAL" }

    var toastHeadline: String {
        let timing = CarryFormat.milliseconds(elapsedMS)
        let size = CarryFormat.bytes(totalBytes)
        let check = verifyOK ? "SHA-256 ✓" : "Verify ✗"
        switch direction {
        case .sent:
            return "Continued on \(peerName) · \(timing) · \(size) · \(check)"
        case .received:
            return "Continued from \(peerName) · \(timing) · \(size) · \(check)"
        case .localLoopback:
            return "Local Hand-Off (LOCAL) · \(timing) · \(size) · \(check)"
        }
    }
}

// MARK: - Studio errors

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
    case oracleDisagreed(String)
    case authorityInvariantViolated(String)
    case evidenceVerificationFailed(String)

    var errorDescription: String? {
        switch self {
        case .missingIdentity:
            return "Device identity is not ready yet."
        case .noTrustedPeers:
            return "No trusted devices paired yet. Pair a device in Devices/Pairing or enter a manual 64-hex PIN."
        case .invalidAddress(let addr):
            return "Invalid destination address '\(addr)'. Expected IPv4:port (e.g. 192.168.1.24:47110)."
        case .invalidPin:
            return "Manual PIN must be a 64-character lowercase hex certificate fingerprint."
        case .encodingFailed:
            return "Could not encode the Studio canvas to UTF-8 JSON."
        case .adapterParamsEncodingFailed:
            return "Could not serialize org.carryon.editor adapter parameters."
        case .importIncomplete(let raw):
            return "Cut import did not complete cleanly: \(raw.prefix(160))"
        case .digestMismatch(let expected, let actual):
            return "CORE-004 digest mismatch (fail closed): expected \(expected.prefix(12))…, got \(actual.prefix(12))…."
        case .invalidDocumentJSON:
            return "Received object was not valid UTF-8 CanvasDocument JSON."
        case .oracleDisagreed(let detail):
            return "session.restore oracle disagreed: \(detail)"
        case .authorityInvariantViolated(let detail):
            return "L4 single-writer authority invariant violated (§21.2): \(detail)"
        case .evidenceVerificationFailed(let msg):
            return "Evidence bundle verification failed: \(msg)"
        }
    }
}

// MARK: - Hex Color helper

extension Color {
    init(studioHex hex: String) {
        let cleaned = hex.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "#", with: "")
        var value: UInt64 = 0
        guard Scanner(string: cleaned).scanHexInt64(&value) else {
            self = Color(red: 0.11, green: 0.11, blue: 0.118)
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
            self = Color(red: 0.11, green: 0.11, blue: 0.118)
        }
    }
}
