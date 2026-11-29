/*
 * DevicesView.swift — "Devices" tab: This Mac, Nearby Devices, and Trusted Devices.
 *
 * Pairing lives cleanly inside a modal sheet triggered by "Pair a Device" or
 * "Pair with Code" — zero developer topology tables or raw TXT records.
 */

import AppKit
import CarryOnKit
import SwiftUI

struct DevicesView: View {
    @Environment(AppState.self) private var app
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var pendingRevoke: DeviceItem?
    @State private var showPairingSheet = false

    var body: some View {
        let nearby = app.nearbyDevices
        let paired = app.pairedDevices

        PageScroll {
            PageHeader(
                "Devices",
                subtitle: "Devices on your Wi-Fi and the ones you trust.",
                systemImage: "laptopcomputer.and.iphone"
            ) {
                Button {
                    showPairingSheet = true
                } label: {
                    Label("Pair a Device", systemImage: "qrcode")
                }
                .controlSize(.large)
                .primaryActionStyle()
            }

            ThisMacCard(
                name: app.localDeviceName,
                pinShort: app.localPinShort,
                pinFull: app.topology.localPin,
                visibleNearby: UIFixtures.isActive || app.discovery.advertising || app.studio.isListening
            )

            CardSection("Nearby", systemImage: "dot.radiowaves.left.and.right", accessory: {
                if !UIFixtures.isActive && app.discovery.browsing {
                    ProgressView().controlSize(.small)
                }
            }) {
                if nearby.isEmpty {
                    EmptyStateView(
                        "Looking for nearby devices…",
                        message: "Make sure Carry-On is open on your phone on the same Wi-Fi.",
                        systemImage: "antenna.radiowaves.left.and.right",
                        showsProgress: !reduceMotion
                    ) {
                        Button {
                            showPairingSheet = true
                        } label: {
                            Label("Pair with Code", systemImage: "qrcode")
                        }
                        .secondaryActionStyle()
                    }
                } else {
                    VStack(spacing: 0) {
                        ForEach(nearby) { device in
                            DeviceRow(device: device) {
                                HStack(spacing: DS.Space.xs) {
                                    Button("Studio") {
                                        app.studio.pickPeer(device)
                                        app.pane = .studio
                                    }
                                    .secondaryActionStyle()
                                    .controlSize(.small)

                                    Button("Send File") {
                                        app.carry.receiverAddr = device.address ?? ""
                                        app.carry.receiverName = device.name
                                        app.pane = .files
                                    }
                                    .secondaryActionStyle()
                                    .controlSize(.small)
                                }
                            }
                            if device.id != nearby.last?.id {
                                Divider().padding(.leading, 52)
                            }
                        }
                    }
                }
            }

            CardSection("Trusted Devices", systemImage: "checkmark.shield") {
                if paired.isEmpty {
                    EmptyStateView(
                        "No trusted devices yet",
                        message: "Pair once with a QR code or 6-digit code so your devices connect automatically.",
                        systemImage: "lock.shield"
                    ) {
                        Button("Pair a Device") {
                            showPairingSheet = true
                        }
                        .primaryActionStyle()
                    }
                } else {
                    VStack(spacing: 0) {
                        ForEach(paired) { device in
                            DeviceRow(device: device) {
                                if device.status == .paired {
                                    Menu {
                                        if let pin = device.pin {
                                            Text("Fingerprint \(pin)")
                                        }
                                        Divider()
                                        Button("Revoke Trust…", role: .destructive) {
                                            pendingRevoke = device
                                        }
                                    } label: {
                                        Image(systemName: "ellipsis.circle")
                                            .font(.body.weight(.medium))
                                            .foregroundStyle(DS.inkSecondary)
                                    }
                                    .menuStyle(.borderlessButton)
                                    .menuIndicator(.hidden)
                                    .fixedSize()
                                    .help("Device options")
                                }
                            }
                            if device.id != paired.last?.id {
                                Divider().padding(.leading, 52)
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("Devices")
        .onAppear {
            if !UIFixtures.isActive { app.discovery.startBrowsing() }
            if app.presentPairingSheet {
                app.presentPairingSheet = false
                showPairingSheet = true
            }
        }
        .onChange(of: app.presentPairingSheet) { _, shouldOpen in
            if shouldOpen {
                app.presentPairingSheet = false
                showPairingSheet = true
            }
        }
        .onDisappear { if !UIFixtures.isActive { app.discovery.stopBrowsing() } }
        .sheet(isPresented: $showPairingSheet, onDismiss: {
            app.pairing.reset()
        }) {
            PairingView()
                .environment(app)
                .tint(DS.brand)
        }
        .confirmationDialog(
            "Revoke trust for \(pendingRevoke?.name ?? "this device")?",
            isPresented: Binding(
                get: { pendingRevoke != nil },
                set: { if !$0 { pendingRevoke = nil } }
            ),
            titleVisibility: .visible
        ) {
            Button("Revoke Trust", role: .destructive) {
                if let d = pendingRevoke, !UIFixtures.isActive,
                   let record = app.topology.records.first(where: { $0.pin_hex == d.id }) {
                    app.topology.revoke(record)
                }
                pendingRevoke = nil
            }
        } message: {
            Text("This device will no longer be able to connect until you pair it again.")
        }
    }
}

private struct ThisMacCard: View {
    let name: String
    let pinShort: String
    let pinFull: String
    let visibleNearby: Bool
    @State private var copied = false

    var body: some View {
        Card {
            HStack(spacing: DS.Space.l) {
                GlyphTile(systemImage: "laptopcomputer", size: 48)
                VStack(alignment: .leading, spacing: 3) {
                    Text(name)
                        .font(.title3.weight(.semibold))
                        .foregroundStyle(DS.inkPrimary)
                    HStack(spacing: DS.Space.s) {
                        Text("Fingerprint \(pinShort)")
                            .font(.caption.monospaced())
                            .foregroundStyle(DS.inkSecondary)
                            .textSelection(.enabled)
                        if !pinFull.isEmpty {
                            Button(copied ? "Copied" : "Copy") {
                                NSPasteboard.general.clearContents()
                                NSPasteboard.general.setString(pinFull, forType: .string)
                                copied = true
                                Task {
                                    try? await Task.sleep(nanoseconds: 1_400_000_000)
                                    copied = false
                                }
                            }
                            .buttonStyle(.plain)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(DS.brand)
                        }
                    }
                }
                Spacer()
                StatusPill(
                    text: visibleNearby ? "Ready nearby" : "Standby",
                    systemImage: visibleNearby ? "wifi" : "moon.zzz",
                    tone: visibleNearby ? .success : .neutral
                )
            }
        }
    }
}
