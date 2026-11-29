/*
 * PairingView.swift — sleek modal pairing sheet presented from Devices.
 *
 * Drives the real PairingFlow engine (QR code + 6-digit code + mutual
 * verification string confirmation + Keychain trust storage) in calm,
 * human consumer language.
 */

import AppKit
import CarryOnKit
import CoreImage
import CoreImage.CIFilterBuiltins
import SwiftUI

struct PairingView: View {
    @Environment(AppState.self) private var app
    @Environment(\.dismiss) private var dismiss

    enum Mode: String, CaseIterable, Identifiable {
        case showQR = "Show QR Code"
        case enterCode = "Enter Code"
        var id: String { rawValue }
    }

    @State private var mode: Mode = .showQR
    @State private var copiedPayload = false

    var body: some View {
        VStack(spacing: 0) {
            // Sheet header
            HStack(spacing: DS.Space.m) {
                GlyphTile(systemImage: "qrcode", size: 36)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Pair a Device")
                        .font(.title3.weight(.bold))
                        .foregroundStyle(DS.inkPrimary)
                    Text("Connect your phone or another Mac over your Wi-Fi.")
                        .font(.callout)
                        .foregroundStyle(DS.inkSecondary)
                }
                Spacer()
                Button("Done") {
                    app.pairing.reset()
                    dismiss()
                }
                .keyboardShortcut(.cancelAction)
                .secondaryActionStyle()
                .controlSize(.small)
            }
            .padding(DS.Space.l)
            .background(DS.surround)

            Rectangle()
                .fill(DS.hairline)
                .frame(height: 1)

            ScrollView {
                VStack(alignment: .leading, spacing: DS.Space.l) {
                    Picker("Pairing mode", selection: $mode) {
                        ForEach(Mode.allCases) { m in
                            Text(m.rawValue).tag(m)
                        }
                    }
                    .pickerStyle(.segmented)
                    .labelsHidden()
                    .disabled(app.pairing.isWaitingForPeer || app.pairing.awaiting != nil)
                    .onChange(of: mode) { _, newMode in
                        app.pairing.reset()
                        if newMode == .showQR {
                            app.pairing.armDestination(topology: app.topology)
                        } else {
                            app.pairing.role = .source
                        }
                    }

                    if case .awaitingConfirm(let name, _, let verificationString)? = app.pairing.awaiting {
                        confirmCard(peerName: name, verificationString: verificationString)
                    } else if mode == .showQR {
                        showQRContent
                    } else {
                        enterCodeContent
                    }

                    if let message = app.pairing.result {
                        Callout(
                            title: app.pairing.resultIsSuccess ? "Device Paired" : "Pairing Update",
                            message: message,
                            tone: app.pairing.resultIsSuccess ? .success : .warning,
                            systemImage: app.pairing.resultIsSuccess ? "checkmark.seal.fill" : "exclamationmark.triangle.fill"
                        )
                    }
                }
                .padding(DS.Space.xl)
            }
            .background(DS.surround)
        }
        .frame(width: 540, height: 520)
        .task {
            if !UIFixtures.isActive {
                _ = try? await app.topology.ensureIdentity()
            }
            if mode == .showQR && app.pairing.armed == nil && app.topology.localIdentity != nil {
                app.pairing.armDestination(topology: app.topology)
            }
        }
    }

    // MARK: - Show QR Code (Destination)

    @ViewBuilder
    private var showQRContent: some View {
        if let armed = app.pairing.armed {
            Card(padding: DS.Space.l, cornerRadius: DS.Radius.hero) {
                HStack(alignment: .center, spacing: DS.Space.xl) {
                    // Crisp white QR frame so phone cameras scan reliably in Dark Mode too
                    ZStack {
                        RoundedRectangle(cornerRadius: DS.Radius.card, style: .continuous)
                            .fill(Color.white)
                            .shadow(color: .black.opacity(0.08), radius: 8, y: 3)
                        if let qr = qrImage(armed.payloadURI) {
                            Image(nsImage: qr)
                                .interpolation(.none)
                                .resizable()
                                .scaledToFit()
                                .padding(12)
                        } else {
                            Image(systemName: "qrcode")
                                .font(.system(size: 48))
                                .foregroundStyle(DS.inkSecondary)
                        }
                    }
                    .frame(width: 196, height: 196)

                    VStack(alignment: .leading, spacing: DS.Space.m) {
                        VStack(alignment: .leading, spacing: DS.Space.xs) {
                            Text("6-digit pairing code")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(DS.inkSecondary)
                            Text(formattedCode(armed.code))
                                .font(.system(size: 30, weight: .bold, design: .monospaced))
                                .foregroundStyle(DS.inkPrimary)
                                .textSelection(.enabled)
                        }

                        VStack(alignment: .leading, spacing: 2) {
                            Text("Address")
                                .font(.caption)
                                .foregroundStyle(DS.inkSecondary)
                            Text(armed.displayAddr)
                                .font(.callout.monospaced())
                                .foregroundStyle(DS.inkPrimary)
                                .textSelection(.enabled)
                        }

                        HStack(spacing: DS.Space.s) {
                            if app.pairing.isWaitingForPeer {
                                HStack(spacing: 8) {
                                    ProgressView().controlSize(.small)
                                    Text("Waiting for device…")
                                        .font(.callout.weight(.medium))
                                        .foregroundStyle(DS.brand)
                                }
                            } else {
                                Button("Wait for Device") {
                                    app.pairing.awaitPairing(topology: app.topology)
                                }
                                .primaryActionStyle()
                            }

                            Button(copiedPayload ? "Copied" : "Copy Link") {
                                NSPasteboard.general.clearContents()
                                NSPasteboard.general.setString(armed.payloadURI, forType: .string)
                                copiedPayload = true
                                Task {
                                    try? await Task.sleep(nanoseconds: 1_500_000_000)
                                    copiedPayload = false
                                }
                            }
                            .secondaryActionStyle()
                        }
                    }
                }
            }

            Text("Scan this QR code from Carry-On on your phone, then click Wait for Device to confirm the matching security code.")
                .font(.caption)
                .foregroundStyle(DS.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
        } else {
            Card {
                EmptyStateView(
                    "Ready to pair this Mac",
                    message: "Generate a one-time QR code and 6-digit pairing code to trust a new device.",
                    systemImage: "qrcode"
                ) {
                    Button("Show QR Code") {
                        app.pairing.reset()
                        Task {
                            await app.pairing.armDestinationWhenReady(topology: app.topology)
                        }
                    }
                    .primaryActionStyle()
                }
            }
        }
    }

    // MARK: - Enter Code (Source)

    private var enterCodeContent: some View {
        @Bindable var model = app.pairing
        return Card {
            VStack(alignment: .leading, spacing: DS.Space.m) {
                VStack(alignment: .leading, spacing: DS.Space.xs) {
                    Text("Device address")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(DS.inkSecondary)
                    TextField("192.168.1.24:54321", text: $model.srcAddr)
                        .textFieldStyle(.roundedBorder)
                        .font(.body.monospaced())
                }

                VStack(alignment: .leading, spacing: DS.Space.xs) {
                    Text("6-digit code shown on the other device")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(DS.inkSecondary)
                    TextField("123456", text: $model.srcCode)
                        .textFieldStyle(.roundedBorder)
                        .font(.title3.monospaced())
                        .frame(width: 160)
                }

                VStack(alignment: .leading, spacing: DS.Space.xs) {
                    Text("Setup link (optional)")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(DS.inkSecondary)
                    TextField("carryon://pair?…", text: $model.srcPayload, axis: .vertical)
                        .textFieldStyle(.roundedBorder)
                        .font(.callout.monospaced())
                        .lineLimit(2...3)
                }

                HStack {
                    Spacer()
                    if app.pairing.isWaitingForPeer {
                        HStack(spacing: 8) {
                            ProgressView().controlSize(.small)
                            Text("Connecting…")
                                .font(.callout)
                                .foregroundStyle(DS.inkSecondary)
                        }
                    } else {
                        Button("Connect & Pair") {
                            app.pairing.joinDestination(topology: app.topology)
                        }
                        .primaryActionStyle()
                        .disabled(
                            model.srcAddr.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                            || model.srcCode.trimmingCharacters(in: .whitespacesAndNewlines).count != 6
                        )
                    }
                }
            }
        }
    }

    // MARK: - Mutual Verification Confirmation

    private func confirmCard(peerName: String, verificationString: String) -> some View {
        Card(padding: DS.Space.xl, cornerRadius: DS.Radius.hero) {
            VStack(alignment: .center, spacing: DS.Space.l) {
                Image(systemName: "checkmark.shield.fill")
                    .font(.system(size: 32, weight: .medium))
                    .foregroundStyle(DS.emerald)

                VStack(spacing: DS.Space.xs) {
                    Text("Confirm Security Code")
                        .font(.title3.weight(.bold))
                        .foregroundStyle(DS.inkPrimary)
                    Text("Check that \(peerName) displays this exact code:")
                        .font(.callout)
                        .foregroundStyle(DS.inkSecondary)
                }

                Text(verificationString)
                    .font(.system(size: 24, weight: .bold, design: .monospaced))
                    .foregroundStyle(DS.inkPrimary)
                    .padding(.horizontal, DS.Space.l)
                    .padding(.vertical, DS.Space.m)
                    .background(DS.secondarySurface, in: RoundedRectangle(cornerRadius: DS.Radius.card, style: .continuous))
                    .textSelection(.enabled)

                HStack(spacing: DS.Space.m) {
                    Button("Cancel") {
                        app.pairing.confirmTap(false)
                    }
                    .secondaryActionStyle()
                    .controlSize(.large)

                    Button("Codes Match — Pair") {
                        app.pairing.confirmTap(true)
                    }
                    .primaryActionStyle()
                    .controlSize(.large)
                    .keyboardShortcut(.return, modifiers: [.command])
                }
            }
            .frame(maxWidth: .infinity)
        }
    }

    // MARK: - Helpers

    private func formattedCode(_ raw: String) -> String {
        let digits = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard digits.count == 6 else { return digits }
        let idx = digits.index(digits.startIndex, offsetBy: 3)
        return "\(digits[..<idx]) \(digits[idx...])"
    }

    private func qrImage(_ payload: String) -> NSImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(payload.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage else { return nil }
        let scaled = output.transformed(by: CGAffineTransform(scaleX: 10, y: 10))
        let rep = NSCIImageRep(ciImage: scaled)
        let image = NSImage(size: rep.size)
        image.addRepresentation(rep)
        return image
    }
}
