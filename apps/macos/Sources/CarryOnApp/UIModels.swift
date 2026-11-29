/*
 * UIModels.swift — clean consumer presentation models for Carry-On on macOS.
 *
 * Views read these value types so both live engine state and deterministic
 * `--snapshots` UI fixtures render through the exact same SwiftUI hierarchy.
 */

import AppKit
import CarryOnKit
import Foundation
import SwiftUI

// MARK: - Devices

struct DeviceItem: Identifiable, Hashable {
    enum Kind: Hashable {
        case laptop, desktop, phone, tablet, unknown

        init(deviceClass: String) {
            switch deviceClass.lowercased() {
            case "mobile", "phone", "handset": self = .phone
            case "tablet": self = .tablet
            case "laptop", "notebook": self = .laptop
            case "desktop", "workstation", "mac": self = .desktop
            default: self = .unknown
            }
        }

        init(guessingFrom name: String) {
            let n = name.lowercased()
            if n.contains("pixel") || n.contains("phone") || n.contains("galaxy") || n.contains("android") {
                self = .phone
            } else if n.contains("ipad") || n.contains("tab") {
                self = .tablet
            } else if n.contains("macbook") || n.contains("laptop") {
                self = .laptop
            } else if n.contains("imac") || n.contains("mac mini") || n.contains("studio") || n.contains("desktop") {
                self = .desktop
            } else {
                self = .unknown
            }
        }
    }

    enum Status: Hashable {
        case nearby, paired, revoked, thisDevice

        var title: String {
            switch self {
            case .nearby: return "Nearby"
            case .paired: return "Trusted"
            case .revoked: return "Revoked"
            case .thisDevice: return "This Mac"
            }
        }

        var symbol: String {
            switch self {
            case .nearby: return "wifi"
            case .paired: return "checkmark.shield.fill"
            case .revoked: return "xmark.shield"
            case .thisDevice: return "laptopcomputer"
            }
        }

        var tone: StatusTone {
            switch self {
            case .nearby: return .info
            case .paired: return .success
            case .revoked: return .danger
            case .thisDevice: return .neutral
            }
        }
    }

    let id: String
    let name: String
    let kind: Kind
    let detail: String
    let status: Status
    let address: String?
    var pin: String?

    var symbol: String {
        switch kind {
        case .laptop: return "laptopcomputer"
        case .desktop: return "desktopcomputer"
        case .phone: return "iphone"
        case .tablet: return "ipad"
        case .unknown: return "display"
        }
    }
}

// MARK: - Relay History

struct RelayHistoryItem: Identifiable, Hashable {
    enum Category: Hashable {
        case studio
        case file
    }

    enum Outcome: Hashable {
        case sent
        case received
        case localPreview
        case prepared
        case failed

        var label: String {
            switch self {
            case .sent: return "Sent"
            case .received: return "Received"
            case .localPreview: return "Local Preview"
            case .prepared: return "Ready to Send"
            case .failed: return "Couldn't Complete"
            }
        }

        var symbol: String {
            switch self {
            case .sent: return "arrow.up.right"
            case .received: return "arrow.down.left"
            case .localPreview: return "arrow.triangle.2.circlepath"
            case .prepared: return "doc.badge.clock"
            case .failed: return "exclamationmark.triangle"
            }
        }

        var tone: StatusTone {
            switch self {
            case .sent, .received: return .success
            case .localPreview: return .warning
            case .prepared: return .info
            case .failed: return .danger
            }
        }
    }

    let id: String
    let title: String
    let subtitle: String
    let category: Category
    let outcome: Outcome
    var when: Date?

    var iconSymbol: String {
        switch category {
        case .studio: return "scribble.variable"
        case .file: return "doc.fill"
        }
    }
}

// MARK: - File Relay Presentation

struct PreparedItem: Identifiable, Hashable {
    let id: UUID
    let fileName: String
    let detail: String
    let statusLabel: String
    let statusTone: StatusTone
}

struct SendPresentation {
    var fileName: String?
    var fileDetail: String?
    var filePath: String?
    var prepared: [PreparedItem] = []
    var selectedPreparedID: UUID?
    var devices: [DeviceItem] = []
    var receiverAddress = ""
    var usePairedTrust = true
    var hasPairedDevices = false
    var preparing = false
    var running = false
    var bytesSent: UInt64 = 0
    var bytesReceived: UInt64 = 0
    var elapsedMS: Double?
    var verified: Bool?
    var openedOnDevice: Bool = false
    var evidenceClass: String?
    var error: String?
    var canPrepare = false
    var canSend = false

    var selectedDevice: DeviceItem? {
        devices.first { $0.address == receiverAddress }
    }

    var destinationName: String {
        if let d = selectedDevice { return d.name }
        return receiverAddress.isEmpty ? "Nearby Device" : receiverAddress
    }

    var hasDestination: Bool {
        selectedDevice != nil || !receiverAddress.isEmpty
    }
}

// MARK: - Deterministic Fixtures (Snapshot Renderer)

@MainActor
enum UIFixtures {
    static var isActive = false
    static var localName = "Studio MacBook Pro"
    static var localPin = "7f3a9c21d04e…"
    static var nearby: [DeviceItem] = []
    static var paired: [DeviceItem] = []
    static var history: [RelayHistoryItem] = []
    static var send = SendPresentation()

    static func install() {
        isActive = true
        let now = Date()
        nearby = [
            DeviceItem(
                id: "n1",
                name: "Pixel 9 Pro",
                kind: .phone,
                detail: "Android · Same Wi-Fi",
                status: .nearby,
                address: "192.168.1.24:47110"
            ),
            DeviceItem(
                id: "n2",
                name: "Galaxy Tab S10",
                kind: .tablet,
                detail: "Android · Same Wi-Fi",
                status: .nearby,
                address: "192.168.1.31:47110"
            ),
        ]
        paired = [
            DeviceItem(
                id: "p1",
                name: "Pixel 9 Pro",
                kind: .phone,
                detail: "Paired 3 Nov 2026",
                status: .paired,
                address: nil,
                pin: "c41e0b9a77d2…"
            ),
            DeviceItem(
                id: "p2",
                name: "Mac mini (Studio)",
                kind: .desktop,
                detail: "Paired 28 Oct 2026",
                status: .paired,
                address: nil,
                pin: "09ab44f1c3e8…"
            ),
        ]
        history = [
            RelayHistoryItem(
                id: "h1",
                title: "Cabin Floorplan Sketch",
                subtitle: "From Pixel 9 Pro · 138 ms · 12 KB",
                category: .studio,
                outcome: .received,
                when: now.addingTimeInterval(-3 * 60)
            ),
            RelayHistoryItem(
                id: "h2",
                title: "Quarterly-plan.key",
                subtitle: "To Pixel 9 Pro · 4.8 MB · Opened on device",
                category: .file,
                outcome: .sent,
                when: now.addingTimeInterval(-18 * 60)
            ),
            RelayHistoryItem(
                id: "h3",
                title: "Weekend Wireframes",
                subtitle: "To Galaxy Tab S10 · 112 ms · 9 KB",
                category: .studio,
                outcome: .sent,
                when: now.addingTimeInterval(-2 * 3600)
            ),
            RelayHistoryItem(
                id: "h4",
                title: "Reference-photos.jpg",
                subtitle: "To Pixel 9 Pro · 2.1 MB · Opened in Gallery",
                category: .file,
                outcome: .sent,
                when: now.addingTimeInterval(-5 * 3600)
            ),
        ]
        let prepID = UUID(uuidString: "8B0C6C55-1F7C-4B52-9E0A-3E7C2B0D9A11")!
        send = SendPresentation(
            fileName: "Quarterly-plan.key",
            fileDetail: "Keynote presentation · 4.8 MB",
            filePath: "~/Documents/Quarterly-plan.key",
            prepared: [
                PreparedItem(
                    id: prepID,
                    fileName: "Quarterly-plan.key",
                    detail: "4.8 MB",
                    statusLabel: "Ready",
                    statusTone: .info
                ),
            ],
            selectedPreparedID: prepID,
            devices: nearby,
            receiverAddress: "192.168.1.24:47110",
            usePairedTrust: true,
            hasPairedDevices: true,
            preparing: false,
            running: false,
            bytesSent: 5_033_165,
            bytesReceived: 5_033_165,
            elapsedMS: 412,
            verified: true,
            openedOnDevice: true,
            evidenceClass: "physical",
            error: nil,
            canPrepare: true,
            canSend: true
        )
    }
}

// MARK: - Live AppState Derivation

extension AppState {
    var localDeviceName: String {
        UIFixtures.isActive ? UIFixtures.localName : (Host.current().localizedName ?? "This Mac")
    }

    var localPinShort: String {
        UIFixtures.isActive ? UIFixtures.localPin : carry.durablePinTruncated
    }

    var nearbyDevices: [DeviceItem] {
        if UIFixtures.isActive { return UIFixtures.nearby }
        return discovery.peers.map { peer in
            let kind = DeviceItem.Kind(deviceClass: peer.txt.device_class)
            let kindLabel: String = {
                switch kind {
                case .phone: return "Phone"
                case .tablet: return "Tablet"
                case .laptop: return "Laptop"
                case .desktop: return "Desktop"
                case .unknown: return "Device"
                }
            }()
            return DeviceItem(
                id: peer.id,
                name: DeviceItem.displayName(fromInstance: peer.instanceName),
                kind: kind,
                detail: "\(kindLabel) · Same Wi-Fi",
                status: .nearby,
                address: peer.address
            )
        }
    }

    var pairedDevices: [DeviceItem] {
        if UIFixtures.isActive { return UIFixtures.paired }
        return topology.records.map { r in
            DeviceItem(
                id: r.pin_hex,
                name: r.device_name,
                kind: DeviceItem.Kind(guessingFrom: r.device_name),
                detail: r.revoked ? "Revoked" : "Paired \(DeviceItem.friendlyDate(r.paired_utc))",
                status: r.revoked ? .revoked : .paired,
                address: nil,
                pin: r.truncatedPin
            )
        }
    }

    /// Unified consumer timeline of Studio hand-offs and sent files, newest first.
    var historyItems: [RelayHistoryItem] {
        if UIFixtures.isActive { return UIFixtures.history }

        var items: [RelayHistoryItem] = []

        for r in studio.receiptHistory {
            let outcome: RelayHistoryItem.Outcome
            let subtitle: String
            let timing = CarryFormat.milliseconds(r.elapsedMS)
            let size = CarryFormat.bytes(r.totalBytes)
            switch r.direction {
            case .sent:
                outcome = r.verifyOK ? .sent : .failed
                subtitle = "To \(r.peerName) · \(timing) · \(size)"
            case .received:
                outcome = r.verifyOK ? .received : .failed
                subtitle = "From \(r.peerName) · \(timing) · \(size)"
            case .localLoopback:
                outcome = r.verifyOK ? .localPreview : .failed
                subtitle = "On this Mac · \(timing) · \(size)"
            }
            items.append(
                RelayHistoryItem(
                    id: "studio-\(r.id.uuidString)",
                    title: r.documentTitle.isEmpty ? "Studio Canvas" : r.documentTitle,
                    subtitle: subtitle,
                    category: .studio,
                    outcome: outcome,
                    when: r.timestamp
                )
            )
        }

        var seenFileIDs = Set<UUID>()
        for s in carry.armedSessions {
            seenFileIDs.insert(s.id)
            let outcome: RelayHistoryItem.Outcome
            let subtitle: String
            switch s.state {
            case .actionReady, .readOnlyActive:
                outcome = .sent
                let dest = s.destinationName ?? "nearby device"
                subtitle = "To \(dest) · \(s.subtitle) · Opened on device"
            case .failed, .inconclusive, .aborted:
                outcome = .failed
                subtitle = "\(s.subtitle) · Transfer did not finish"
            default:
                outcome = .prepared
                subtitle = "\(s.subtitle) · Ready to send"
            }
            items.append(
                RelayHistoryItem(
                    id: "file-\(s.id.uuidString)",
                    title: s.title,
                    subtitle: subtitle,
                    category: .file,
                    outcome: outcome,
                    when: s.preparedAt
                )
            )
        }

        for entry in carry.persistedFileHistory where !seenFileIDs.contains(entry.id) {
            let size = CarryFormat.bytes(entry.fileSizeBytes)
            let outcome: RelayHistoryItem.Outcome = entry.succeeded ? .sent : .failed
            let subtitle: String = entry.succeeded
                ? "To \(entry.destinationName) · \(size)\(entry.openedOnDevice ? " · Opened on device" : "")"
                : "To \(entry.destinationName) · \(size) · Transfer did not finish"
            items.append(
                RelayHistoryItem(
                    id: "file-\(entry.id.uuidString)",
                    title: entry.fileName,
                    subtitle: subtitle,
                    category: .file,
                    outcome: outcome,
                    when: entry.timestamp
                )
            )
        }

        return items.sorted { ($0.when ?? .distantPast) > ($1.when ?? .distantPast) }
    }

    var sendPresentation: SendPresentation {
        if UIFixtures.isActive { return UIFixtures.send }
        let c = carry
        var p = SendPresentation()
        if let url = c.fileURL {
            p.fileName = url.lastPathComponent
            p.filePath = (url.path as NSString).abbreviatingWithTildeInPath
            let values = try? url.resourceValues(forKeys: [.fileSizeKey, .localizedTypeDescriptionKey])
            let size = values?.fileSize ?? 0
            let kind = values?.localizedTypeDescription
            p.fileDetail = [kind, CarryFormat.bytes(UInt64(max(size, 0)))].compactMap { $0 }.joined(separator: " · ")
        }
        p.prepared = c.armedSessions.map { s in
            let (label, tone): (String, StatusTone) = {
                switch s.state {
                case .actionReady, .readOnlyActive: return ("Sent", .success)
                case .importing: return ("Sending…", .info)
                case .failed, .inconclusive, .aborted: return ("Failed", .danger)
                default: return ("Ready", .info)
                }
            }()
            return PreparedItem(
                id: s.id,
                fileName: s.title,
                detail: s.subtitle,
                statusLabel: label,
                statusTone: tone
            )
        }
        p.selectedPreparedID = c.selectedArmedID
        p.devices = nearbyDevices
        p.receiverAddress = c.receiverAddr
        p.usePairedTrust = c.usePairedTrust
        p.hasPairedDevices = !topology.records.filter { !$0.revoked }.isEmpty
        p.preparing = c.preparing
        p.running = c.running
        p.bytesSent = c.bytesSent
        p.bytesReceived = c.bytesRecv
        if let r = c.lastResult {
            p.elapsedMS = r.elapsedMS
            p.verified = r.verifyOK
        }
        if case .ok? = c.ladderStates[.l1Open] {
            p.openedOnDevice = true
        }
        p.evidenceClass = c.evidenceClass
        p.error = c.lastError
        p.canPrepare = c.prepareValid && !c.preparing && !c.running
        p.canSend = c.transferValid && !c.running
        return p
    }
}

extension DeviceItem {
    /// DNS-SD instance names look like "Pixel-9-Pro (carryon)"; keep it human.
    static func displayName(fromInstance raw: String) -> String {
        var s = raw
        if let r = s.range(of: " (") { s = String(s[..<r.lowerBound]) }
        return s.replacingOccurrences(of: "-", with: " ")
    }

    static func friendlyDate(_ utc: String) -> String {
        let iso = ISO8601DateFormatter()
        if let d = iso.date(from: utc) {
            return d.formatted(date: .abbreviated, time: .omitted)
        }
        if let secs = Double(utc) {
            return Date(timeIntervalSince1970: secs).formatted(date: .abbreviated, time: .omitted)
        }
        return utc
    }
}
