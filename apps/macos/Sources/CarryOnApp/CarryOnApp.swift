/*
 * CarryOnApp.swift — macOS entry point for Carry-On.
 *
 * Preserves `--smoke-exit` for headless verification (Scripts/make_app.sh)
 * and `--snapshots <dir>` for deterministic CI UI screenshots.
 */

import AppKit
import CarryOnKit
import SwiftUI

@main
struct CarryOnApp: App {
    @State private var app = AppState()

    init() {
        if CommandLine.arguments.contains("--smoke-exit") {
            Self.runSmokeExit()
        }
        if SnapshotRenderer.isActive {
            UIFixtures.install()
            UserDefaults.standard.set(true, forKey: "carryon.onboarding.done")
        }
    }

    /// Headless verification: run the demo pipeline and exit 0 iff evidence verifies.
    static func runSmokeExit() -> Never {
        Task.detached(priority: .userInitiated) {
            let rc = await DemoConsole.runHeadless(config: DemoConfig())
            exit(Int32(rc))
        }
        while true {
            RunLoop.main.run(mode: .default, before: .distantPast)
        }
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(app)
                .tint(DS.brand)
                .task {
                    if SnapshotRenderer.isActive {
                        await SnapshotRenderer.run(app: app)
                    }
                }
        }
        .defaultSize(width: 1200, height: 800)
        .windowToolbarStyle(.unified)

        Settings {
            SettingsView()
                .environment(app)
                .tint(DS.brand)
                .frame(width: 460, height: 240)
        }

        .commands {
            CommandGroup(after: .newItem) {
                Button("New Studio Canvas") {
                    app.newSession()
                }
                .keyboardShortcut("n", modifiers: .command)
                .disabled(app.studio.isTransferring)
            }
            CommandMenu("Go") {
                Button("Studio") { app.pane = .studio }
                    .keyboardShortcut("1", modifiers: .command)
                Button("Files") { app.pane = .files }
                    .keyboardShortcut("2", modifiers: .command)
                Button("Devices") { app.pane = .devices }
                    .keyboardShortcut("3", modifiers: .command)
                Button("History") { app.pane = .history }
                    .keyboardShortcut("4", modifiers: .command)
            }
        }
    }
}

/// Quiet consumer Settings window: device identity and local privacy summary.
struct SettingsView: View {
    @Environment(AppState.self) private var app
    @State private var copied = false

    var body: some View {
        VStack(alignment: .leading, spacing: DS.Space.l) {
            HStack(spacing: DS.Space.m) {
                GlyphTile(systemImage: "laptopcomputer", size: 40)
                VStack(alignment: .leading, spacing: 2) {
                    Text(app.localDeviceName)
                        .font(.headline.weight(.semibold))
                        .foregroundStyle(DS.inkPrimary)
                    Text("Visible to trusted devices on your Wi-Fi")
                        .font(.callout)
                        .foregroundStyle(DS.inkSecondary)
                }
            }

            Divider()

            VStack(alignment: .leading, spacing: DS.Space.s) {
                HStack {
                    Text("Device fingerprint")
                        .font(.callout)
                        .foregroundStyle(DS.inkSecondary)
                    Spacer()
                    Text(app.localPinShort)
                        .font(.callout.monospaced())
                        .foregroundStyle(DS.inkPrimary)
                        .textSelection(.enabled)
                    Button(copied ? "Copied" : "Copy") {
                        let pin = app.topology.localPin
                        guard !pin.isEmpty else { return }
                        NSPasteboard.general.clearContents()
                        NSPasteboard.general.setString(pin, forType: .string)
                        copied = true
                        Task {
                            try? await Task.sleep(nanoseconds: 1_500_000_000)
                            copied = false
                        }
                    }
                    .controlSize(.small)
                    .disabled(app.topology.localPin.isEmpty)
                }

                Text("Private keys never leave this Mac. Every hand-off is encrypted directly over your local Wi-Fi with no cloud account.")
                    .font(.caption)
                    .foregroundStyle(DS.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            Spacer(minLength: 0)
        }
        .padding(DS.Space.xl)
        .background(DS.surround)
    }
}
