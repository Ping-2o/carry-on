/*
 * RootView.swift — consumer macOS shell for Carry-On ("The Relay Studio").
 *
 * Four crisp top-level destinations: Studio (default), Files, Devices, History.
 * Floating system sidebar on macOS 26 Liquid Glass with a calm device identity
 * footer — zero developer or debug chrome.
 */

import AppKit
import SwiftUI

struct RootView: View {
    @Environment(AppState.self) private var app
    @AppStorage("carryon.onboarding.done") private var onboardingDone = false
    @State private var showOnboarding = false

    var body: some View {
        NavigationSplitView {
            SidebarView()
                .navigationSplitViewColumnWidth(min: 204, ideal: 224, max: 272)
        } detail: {
            DetailView(pane: app.pane)
        }
        .frame(minWidth: 980, minHeight: 660)
        .onAppear {
            showOnboarding = !onboardingDone && !UIFixtures.isActive
            if !UIFixtures.isActive {
                app.discovery.startBrowsing()
                app.studio.activateStudio()
                app.studio.syncSelectedPeer(from: app.nearbyDevices)
            }
        }
        .onChange(of: app.nearbyDevices) { _, newPeers in
            if !UIFixtures.isActive {
                app.studio.syncSelectedPeer(from: newPeers)
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: NSApplication.willTerminateNotification)) { _ in
            app.studio.saveStateNow(synchronous: true)
        }
        .sheet(isPresented: $showOnboarding, onDismiss: { onboardingDone = true }) {
            OnboardingView { showOnboarding = false }
        }
    }
}

private struct DetailView: View {
    let pane: AppState.Pane

    var body: some View {
        switch pane {
        case .studio: StudioView()
        case .files: SendView()
        case .devices: DevicesView()
        case .history: ActivityView()
        }
    }
}

private struct SidebarView: View {
    @Environment(AppState.self) private var app

    var body: some View {
        @Bindable var app = app
        List(selection: $app.pane) {
            ForEach(AppState.Pane.allCases) { pane in
                let isSelected = app.pane == pane
                Label {
                    Text(pane.title)
                        .font(.body.weight(isSelected ? .semibold : .regular))
                } icon: {
                    Image(systemName: isSelected ? pane.activeSymbol : pane.symbol)
                        .font(.body.weight(.medium))
                }
                .tag(pane)
                .contentShape(Rectangle())
                .badge(badge(for: pane))
            }
        }
        .listStyle(.sidebar)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            SidebarFooter()
        }
    }

    private func badge(for pane: AppState.Pane) -> Int {
        switch pane {
        case .devices:
            return app.nearbyDevices.count
        default:
            return 0
        }
    }
}

/// Calm local-device identity footer at the base of the sidebar.
private struct SidebarFooter: View {
    @Environment(AppState.self) private var app

    private var isReady: Bool {
        UIFixtures.isActive || app.studio.isListening || app.discovery.advertising || app.topology.localIdentity != nil
    }

    var body: some View {
        HStack(spacing: DS.Space.m) {
            Image(systemName: "laptopcomputer")
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(DS.inkPrimary)
                .frame(width: 32, height: 32)
                .background(DS.secondarySurface, in: RoundedRectangle(cornerRadius: DS.Radius.chip, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: DS.Radius.chip, style: .continuous)
                        .strokeBorder(DS.hairline, lineWidth: 1)
                )

            VStack(alignment: .leading, spacing: 2) {
                Text(app.localDeviceName)
                    .font(.callout.weight(.semibold))
                    .foregroundStyle(DS.inkPrimary)
                    .lineLimit(1)

                HStack(spacing: 5) {
                    Circle()
                        .fill(isReady ? DS.emerald : DS.inkSecondary.opacity(0.4))
                        .frame(width: 6, height: 6)
                    Text(isReady ? "Ready nearby" : "Starting…")
                        .font(.caption)
                        .foregroundStyle(DS.inkSecondary)
                        .lineLimit(1)
                }
            }

            Spacer(minLength: 0)
        }
        .padding(.horizontal, DS.Space.m)
        .padding(.vertical, DS.Space.m)
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay(alignment: .top) {
            Rectangle()
                .fill(DS.hairline)
                .frame(height: 1)
        }
    }
}
