/*
 * SendView.swift — "Files" tab: clean, human-language file relay.
 *
 * Drop any file, choose a nearby Android or Mac, and click Send — the file
 * arrives verified and opens straight in the right app on the receiving device.
 * Backed by the real CarryModel engine pipeline.
 */

import AppKit
import CarryOnKit
import SwiftUI
import UniformTypeIdentifiers

struct SendView: View {
    @Environment(AppState.self) private var app
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var dropTargeted = false
    @State private var showManual = false

    var body: some View {
        @Bindable var model = app.carry
        let p = app.sendPresentation

        PageScroll {
            PageHeader(
                "Files",
                subtitle: "Drop any file and open it straight on a nearby device over your Wi-Fi.",
                systemImage: "doc.on.doc"
            )

            HStack(alignment: .top, spacing: DS.Space.l) {
                fileCard(p)
                    .frame(maxWidth: .infinity)
                destinationCard(p, carry: model)
                    .frame(maxWidth: .infinity)
            }

            if p.running || p.verified != nil || p.error != nil {
                transferStatusCard(p)
                    .transition(reduceMotion ? .opacity : .move(edge: .top).combined(with: .opacity))
            }

            // Room above the floating Liquid Glass action bar
            Color.clear.frame(height: 72)
        }
        .navigationTitle("Files")
        .animation(carryonSpring(reduceMotion: reduceMotion), value: p.running)
        .animation(carryonSpring(reduceMotion: reduceMotion), value: p.verified)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            actionBar(p)
        }
        .onAppear { if !UIFixtures.isActive { app.discovery.startBrowsing() } }
        .onDisappear { if !UIFixtures.isActive { app.discovery.stopBrowsing() } }
    }

    // MARK: - File Card

    @ViewBuilder
    private func fileCard(_ p: SendPresentation) -> some View {
        CardSection("Choose a File", systemImage: "doc") {
            VStack(alignment: .leading, spacing: DS.Space.m) {
                dropZone(p)

                if !p.prepared.isEmpty {
                    VStack(alignment: .leading, spacing: DS.Space.xs) {
                        Text("Recent files")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(DS.inkSecondary)

                        ForEach(p.prepared) { item in
                            preparedRow(item, selected: item.id == p.selectedPreparedID)
                        }
                    }
                }

                HStack {
                    Text("Up to 16 MB · Verified end to end")
                        .font(.caption)
                        .foregroundStyle(DS.inkSecondary)
                    Spacer()
                    if p.preparing {
                        HStack(spacing: 6) {
                            ProgressView().controlSize(.small)
                            Text("Preparing…")
                                .font(.caption)
                                .foregroundStyle(DS.inkSecondary)
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func dropZone(_ p: SendPresentation) -> some View {
        let shape = RoundedRectangle(cornerRadius: DS.Radius.card, style: .continuous)
        Button(action: pickFile) {
            HStack(spacing: DS.Space.m) {
                if let path = app.carry.fileURL?.path, !UIFixtures.isActive {
                    Image(nsImage: NSWorkspace.shared.icon(forFile: path))
                        .resizable()
                        .frame(width: 44, height: 44)
                } else {
                    Image(systemName: p.fileName == nil ? "arrow.down.doc" : "doc.richtext")
                        .font(.system(size: 20, weight: .medium))
                        .foregroundStyle(p.fileName == nil ? DS.brand : .white)
                        .frame(width: 44, height: 44)
                        .background(
                            p.fileName == nil ? AnyShapeStyle(DS.brand.opacity(0.11)) : AnyShapeStyle(DS.brandGradient),
                            in: RoundedRectangle(cornerRadius: DS.Radius.chip, style: .continuous)
                        )
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(p.fileName ?? "Drop a file here")
                        .font(.headline.weight(.semibold))
                        .foregroundStyle(DS.inkPrimary)
                        .lineLimit(1)
                        .truncationMode(.middle)
                    Text(p.fileDetail ?? "Or click to browse Finder…")
                        .font(.callout)
                        .foregroundStyle(DS.inkSecondary)
                        .lineLimit(1)
                }

                Spacer()

                if p.fileName != nil {
                    Text("Change…")
                        .font(.callout.weight(.medium))
                        .foregroundStyle(DS.brand)
                }
            }
            .padding(DS.Space.l)
            .frame(maxWidth: .infinity, minHeight: 88, alignment: .leading)
            .background(dropTargeted ? DS.brand.opacity(0.10) : DS.secondarySurface.opacity(0.55), in: shape)
            .overlay(
                shape.strokeBorder(
                    dropTargeted ? DS.brand : DS.hairline,
                    style: StrokeStyle(lineWidth: dropTargeted ? 2 : 1, dash: p.fileName == nil ? [6, 4] : [])
                )
            )
            .contentShape(shape)
        }
        .buttonStyle(.plain)
        .dropDestination(for: URL.self) { urls, _ in
            guard let url = urls.first, url.isFileURL else { return false }
            app.carry.fileURL = url
            return true
        } isTargeted: { dropTargeted = $0 }
        .accessibilityLabel(p.fileName.map { "File \($0). Choose another file" } ?? "Choose a file")
    }

    private func preparedRow(_ item: PreparedItem, selected: Bool) -> some View {
        Button {
            if !UIFixtures.isActive { app.carry.selectedArmedID = item.id }
        } label: {
            HStack(spacing: DS.Space.s) {
                Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                    .font(.callout.weight(.medium))
                    .foregroundStyle(selected ? DS.brand : DS.inkSecondary.opacity(0.5))
                VStack(alignment: .leading, spacing: 1) {
                    Text(item.fileName)
                        .font(.callout.weight(.medium))
                        .foregroundStyle(DS.inkPrimary)
                        .lineLimit(1)
                    Text(item.detail)
                        .font(.caption)
                        .foregroundStyle(DS.inkSecondary)
                }
                Spacer()
                StatusPill(text: item.statusLabel, tone: item.statusTone)
            }
            .padding(.horizontal, DS.Space.s)
            .padding(.vertical, 6)
            .background(
                selected ? DS.brand.opacity(0.08) : Color.clear,
                in: RoundedRectangle(cornerRadius: DS.Radius.chip, style: .continuous)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .contextMenu {
            if let s = app.carry.armedSessions.first(where: { $0.id == item.id }) {
                Button("Remove", role: .destructive) { app.carry.discard(s) }
            }
        }
    }

    // MARK: - Destination Card

    @ViewBuilder
    private func destinationCard(_ p: SendPresentation, carry: CarryModel) -> some View {
        @Bindable var model = carry
        CardSection("Send To", systemImage: "laptopcomputer.and.iphone", accessory: {
            if !UIFixtures.isActive && app.discovery.browsing && p.devices.isEmpty {
                ProgressView().controlSize(.small)
            }
        }) {
            VStack(alignment: .leading, spacing: DS.Space.m) {
                if p.devices.isEmpty {
                    EmptyStateView(
                        "Looking for nearby devices…",
                        message: "Make sure Carry-On is open on your phone on the same Wi-Fi.",
                        systemImage: "antenna.radiowaves.left.and.right",
                        showsProgress: !reduceMotion
                    ) {
                        Button("Pair a Device") {
                            app.openPairing()
                        }
                        .secondaryActionStyle()
                    }
                } else {
                    VStack(spacing: DS.Space.xs) {
                        ForEach(p.devices) { device in
                            let selected = device.address == p.receiverAddress
                            Button {
                                if !UIFixtures.isActive {
                                    model.receiverAddr = device.address ?? ""
                                    model.receiverName = device.name
                                }
                            } label: {
                                DeviceRow(device: device, selected: selected) {
                                    if selected {
                                        Image(systemName: "checkmark.circle.fill")
                                            .font(.title3.weight(.medium))
                                            .foregroundStyle(DS.brand)
                                    }
                                }
                                .padding(.horizontal, DS.Space.s)
                                .background(
                                    selected ? DS.brand.opacity(0.08) : Color.clear,
                                    in: RoundedRectangle(cornerRadius: DS.Radius.chip, style: .continuous)
                                )
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                Divider()

                DisclosureGroup("Connect manually", isExpanded: $showManual) {
                    VStack(alignment: .leading, spacing: DS.Space.s) {
                        TextField("192.168.1.24:47110", text: $model.receiverAddr)
                            .textFieldStyle(.roundedBorder)
                            .font(.body.monospaced())
                        if !model.usePairedTrust {
                            TextField("Receiver PIN (64 hex)", text: $model.receiverPin)
                                .textFieldStyle(.roundedBorder)
                                .font(.body.monospaced())
                        }
                    }
                    .padding(.top, DS.Space.xs)
                }
                .font(.callout.weight(.medium))
                .foregroundStyle(DS.inkSecondary)

                Toggle(isOn: $model.usePairedTrust) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Use trusted devices")
                            .font(.callout)
                            .foregroundStyle(DS.inkPrimary)
                        Text(p.hasPairedDevices
                             ? "Connects automatically with devices you've paired."
                             : "Pair a device first, or switch off to enter a PIN.")
                            .font(.caption)
                            .foregroundStyle(DS.inkSecondary)
                    }
                }
                .toggleStyle(.switch)
                .controlSize(.small)
            }
        }
    }

    // MARK: - Transfer Status Card

    @ViewBuilder
    private func transferStatusCard(_ p: SendPresentation) -> some View {
        CardSection(
            p.running ? "Sending File…" : (p.error == nil ? "Sent Successfully" : "Transfer Interrupted"),
            systemImage: p.running ? "arrow.up.circle" : (p.error == nil ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
        ) {
            VStack(alignment: .leading, spacing: DS.Space.m) {
                if p.running {
                    ProgressView()
                        .progressViewStyle(.linear)
                        .tint(DS.brand)
                }

                HStack(spacing: DS.Space.s) {
                    if p.verified == true {
                        StatusPill(text: "Verified", systemImage: "checkmark.shield.fill", tone: .success)
                    }
                    if p.openedOnDevice {
                        StatusPill(text: "Opened on \(p.destinationName)", systemImage: "arrow.up.forward.app.fill", tone: .success)
                    }
                    if p.bytesSent > 0 {
                        StatusPill(text: CarryFormat.bytes(p.bytesSent), systemImage: "doc", tone: .neutral)
                    }
                    if let ms = p.elapsedMS {
                        StatusPill(text: CarryFormat.milliseconds(ms), systemImage: "timer", tone: .neutral)
                    }
                    Spacer()
                }

                if let error = p.error {
                    Callout(title: "Couldn't complete transfer", message: error, tone: .danger)
                }
            }
        }
    }

    // MARK: - Floating Liquid Glass Action Bar

    private func actionBar(_ p: SendPresentation) -> some View {
        LiquidGlassCluster(spacing: 12) {
            HStack(spacing: DS.Space.m) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(p.fileName ?? "No file selected")
                        .font(.callout.weight(.semibold))
                        .foregroundStyle(DS.inkPrimary)
                        .lineLimit(1)
                        .truncationMode(.middle)
                    Label(
                        p.hasDestination ? "Ready for \(p.destinationName)" : "Choose a nearby device",
                        systemImage: p.selectedDevice?.symbol ?? "laptopcomputer.and.iphone"
                    )
                    .font(.caption)
                    .foregroundStyle(DS.inkSecondary)
                    .lineLimit(1)
                }

                Spacer(minLength: DS.Space.l)

                Button {
                    Task {
                        await app.carry.sendSelectedFile(destinationDisplayName: p.destinationName)
                    }
                } label: {
                    let buttonTitle = p.running
                        ? "Sending…"
                        : (p.hasDestination ? "Send to \(p.destinationName)" : "Send File")
                    Label(buttonTitle, systemImage: "paperplane.fill")
                        .padding(.horizontal, 4)
                }
                .controlSize(.large)
                .primaryActionStyle()
                .keyboardShortcut(.return, modifiers: .command)
                .disabled(!p.canSend || UIFixtures.isActive)
                .help("Send file to \(p.destinationName) (⌘↩)")
            }
            .padding(.horizontal, DS.Space.l)
            .padding(.vertical, DS.Space.m)
            .liquidGlassPill()
            .frame(maxWidth: DS.contentMaxWidth - DS.Space.xl * 2)
            .padding(.horizontal, DS.Space.xl)
            .padding(.bottom, DS.Space.l)
        }
    }

    // MARK: - File Picker

    private func pickFile() {
        guard !UIFixtures.isActive else { return }
        let panel = NSOpenPanel()
        panel.canChooseFiles = true
        panel.canChooseDirectories = false
        panel.allowsMultipleSelection = false
        panel.message = "Choose a file to open on a nearby device (up to 16 MB)"
        panel.prompt = "Choose"
        if let last = UserDefaults.standard.url(forKey: "carryon.handoff.lastDir") {
            panel.directoryURL = last
        }
        if panel.runModal() == .OK, let url = panel.url {
            app.carry.fileURL = url
            UserDefaults.standard.set(url.deletingLastPathComponent(), forKey: "carryon.handoff.lastDir")
        }
    }
}
