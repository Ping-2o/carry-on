/*
 * OnboardingView.swift — tactile 2-step welcome sheet for Carry-On.
 *
 * Step 1: Animated drafting sheet lifting from phone onto Mac with spring physics.
 * Step 2: Three quiet privacy & single-writer promises + "Start in Studio".
 * Honors Reduce Motion throughout.
 */

import SwiftUI

struct OnboardingView: View {
    var onFinish: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var step = 0

    var body: some View {
        VStack(spacing: 0) {
            ZStack {
                if step == 0 {
                    welcomeStep
                        .transition(reduceMotion ? .opacity : .asymmetric(
                            insertion: .move(edge: .leading).combined(with: .opacity),
                            removal: .move(edge: .leading).combined(with: .opacity)
                        ))
                } else {
                    privacyStep
                        .transition(reduceMotion ? .opacity : .asymmetric(
                            insertion: .move(edge: .trailing).combined(with: .opacity),
                            removal: .move(edge: .trailing).combined(with: .opacity)
                        ))
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .padding(.horizontal, DS.Space.xxl)
            .padding(.top, DS.Space.xxl)

            // Page dots
            HStack(spacing: DS.Space.s) {
                ForEach(0..<2, id: \.self) { index in
                    Capsule()
                        .fill(index == step ? DS.brand : DS.inkSecondary.opacity(0.28))
                        .frame(width: index == step ? 24 : 7, height: 7)
                        .onTapGesture { go(to: index) }
                        .accessibilityLabel("Step \(index + 1) of 2")
                }
            }
            .padding(.bottom, DS.Space.l)

            // Footer controls
            HStack(spacing: DS.Space.m) {
                Button("Skip") { onFinish() }
                    .keyboardShortcut(.escape)
                    .buttonStyle(.plain)
                    .font(.callout.weight(.medium))
                    .foregroundStyle(DS.inkSecondary)

                Spacer()

                if step == 1 {
                    Button("Back") { go(to: 0) }
                        .secondaryActionStyle()
                        .controlSize(.large)
                }

                Button(step == 0 ? "Continue" : "Start in Studio") {
                    if step == 0 {
                        go(to: 1)
                    } else {
                        onFinish()
                    }
                }
                .keyboardShortcut(.defaultAction)
                .controlSize(.large)
                .primaryActionStyle()
            }
            .padding(.horizontal, DS.Space.xxl)
            .padding(.bottom, DS.Space.xl)
        }
        .frame(width: 600, height: 560)
        .background(DS.surround)
    }

    // MARK: - Step 1: Tactile Relay Illustration

    private var welcomeStep: some View {
        VStack(spacing: DS.Space.xl) {
            RelaySheetIllustration(reduceMotion: reduceMotion)
                .frame(height: 220)

            VStack(spacing: DS.Space.s) {
                Text("Pick up right where you left off.")
                    .font(.system(size: 28, weight: .bold))
                    .foregroundStyle(DS.inkPrimary)
                    .multilineTextAlignment(.center)

                Text("Draw, write, or share a file on one device — then pass it to the other in a single tap.")
                    .font(.title3)
                    .foregroundStyle(DS.inkSecondary)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: 440)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    // MARK: - Step 2: Privacy & Single-Writer Guarantees

    private var privacyStep: some View {
        VStack(spacing: DS.Space.xl) {
            VStack(spacing: DS.Space.m) {
                GlyphTile(systemImage: "scribble.variable", size: 54)
                Text("Private, local, one writer at a time.")
                    .font(.system(size: 26, weight: .bold))
                    .foregroundStyle(DS.inkPrimary)
                    .multilineTextAlignment(.center)
            }

            VStack(spacing: DS.Space.m) {
                promiseRow(
                    symbol: "wifi",
                    title: "Direct over Wi-Fi — no cloud",
                    detail: "Sketches and files travel straight between your devices on your own network."
                )
                promiseRow(
                    symbol: "lock.shield.fill",
                    title: "End-to-end encrypted once paired",
                    detail: "Pair once with a QR code. Only the devices you trust can connect."
                )
                promiseRow(
                    symbol: "pencil.and.outline",
                    title: "Only one device edits at a time",
                    detail: "Hand off your canvas cleanly so you never lose work or overwrite changes."
                )
            }
            .frame(maxWidth: 470)
        }
    }

    private func promiseRow(symbol: String, title: String, detail: String) -> some View {
        HStack(alignment: .center, spacing: DS.Space.l) {
            Image(systemName: symbol)
                .font(.system(size: 18, weight: .medium))
                .foregroundStyle(DS.brand)
                .frame(width: 40, height: 40)
                .background(DS.brand.opacity(0.11), in: RoundedRectangle(cornerRadius: DS.Radius.chip, style: .continuous))

            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.headline.weight(.semibold))
                    .foregroundStyle(DS.inkPrimary)
                Text(detail)
                    .font(.callout)
                    .foregroundStyle(DS.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            Spacer(minLength: 0)
        }
        .padding(.horizontal, DS.Space.l)
        .padding(.vertical, DS.Space.m)
        .background(DS.sheet, in: RoundedRectangle(cornerRadius: DS.Radius.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: DS.Radius.card, style: .continuous)
                .strokeBorder(DS.hairline, lineWidth: 1)
        )
    }

    private func go(to index: Int) {
        if reduceMotion {
            step = index
        } else {
            withAnimation(.spring(response: 0.42, dampingFraction: 0.84)) {
                step = index
            }
        }
    }
}

// MARK: - Animated Drafting Sheet Illustration

private struct RelaySheetIllustration: View {
    let reduceMotion: Bool

    /// 0 = resting on phone (left), 1 = lifted mid-arc, 2 = arriving on Mac (right).
    @State private var phase: Int = 1

    private var sheetOffset: CGSize {
        switch phase {
        case 0: return CGSize(width: -124, height: 14)
        case 1: return CGSize(width: 0, height: -26)
        default: return CGSize(width: 118, height: 4)
        }
    }

    private var sheetRotation: Double {
        switch phase {
        case 0: return -7
        case 1: return -2
        default: return 3
        }
    }

    private var sheetScale: CGFloat {
        phase == 1 ? 1.06 : 0.94
    }

    var body: some View {
        ZStack {
            // Subtle warm ambient card stage
            RoundedRectangle(cornerRadius: DS.Radius.hero, style: .continuous)
                .fill(DS.sheet)
                .overlay(
                    RoundedRectangle(cornerRadius: DS.Radius.hero, style: .continuous)
                        .strokeBorder(DS.hairline, lineWidth: 1)
                )
                .shadow(color: .black.opacity(0.05), radius: 14, y: 6)

            // Soft vermilion atmospheric glow behind the lifted sheet
            Ellipse()
                .fill(DS.brand.opacity(phase == 1 ? 0.16 : 0.09))
                .frame(width: 190, height: 96)
                .blur(radius: 28)
                .offset(x: sheetOffset.width * 0.55, y: sheetOffset.height * 0.45)

            // Relay arc path between Phone and Mac
            RelayArcPath()
                .stroke(
                    DS.brand.opacity(0.32),
                    style: StrokeStyle(lineWidth: 2, lineCap: .round, dash: [5, 6])
                )
                .frame(width: 240, height: 76)
                .offset(y: -26)

            // Device silhouettes
            HStack(spacing: 144) {
                VStack(spacing: DS.Space.xs) {
                    Image(systemName: "iphone")
                        .font(.system(size: 56, weight: .ultraLight))
                        .foregroundStyle(DS.inkPrimary.opacity(phase == 0 ? 0.95 : 0.55))
                    Text("Phone")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(DS.inkSecondary)
                }

                VStack(spacing: DS.Space.xs) {
                    Image(systemName: "laptopcomputer")
                        .font(.system(size: 62, weight: .ultraLight))
                        .foregroundStyle(DS.inkPrimary.opacity(phase == 2 ? 0.95 : 0.55))
                    Text("Mac")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(DS.inkSecondary)
                }
            }
            .offset(y: 20)

            // Floating warm glowing drafting sheet
            MiniDraftingSheet()
                .scaleEffect(sheetScale)
                .rotationEffect(.degrees(sheetRotation))
                .offset(sheetOffset)
                .shadow(color: DS.brand.opacity(phase == 1 ? 0.24 : 0.10), radius: phase == 1 ? 18 : 8, y: phase == 1 ? 12 : 4)
        }
        .accessibilityHidden(true)
        .task {
            if reduceMotion || UIFixtures.isActive {
                phase = 1
                return
            }
            phase = 0
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 1_100_000_000)
                guard !Task.isCancelled else { break }
                withAnimation(.spring(response: 0.65, dampingFraction: 0.74)) {
                    phase = 1
                }
                try? await Task.sleep(nanoseconds: 1_100_000_000)
                guard !Task.isCancelled else { break }
                withAnimation(.spring(response: 0.65, dampingFraction: 0.76)) {
                    phase = 2
                }
                try? await Task.sleep(nanoseconds: 1_500_000_000)
                guard !Task.isCancelled else { break }
                withAnimation(.spring(response: 0.65, dampingFraction: 0.80)) {
                    phase = 0
                }
            }
        }
    }
}

private struct MiniDraftingSheet: View {
    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(DS.studioPaper)
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .strokeBorder(DS.brand.opacity(0.35), lineWidth: 1.2)
                )

            // Miniature sketch stroke
            Path { p in
                p.move(to: CGPoint(x: 16, y: 40))
                p.addCurve(
                    to: CGPoint(x: 70, y: 24),
                    control1: CGPoint(x: 32, y: 16),
                    control2: CGPoint(x: 52, y: 46)
                )
            }
            .stroke(DS.brand, style: StrokeStyle(lineWidth: 3, lineCap: .round))

            // Subtle second ink accent
            Path { p in
                p.move(to: CGPoint(x: 18, y: 50))
                p.addLine(to: CGPoint(x: 54, y: 50))
            }
            .stroke(Color(red: 0.08, green: 0.08, blue: 0.075).opacity(0.28),
                    style: StrokeStyle(lineWidth: 2, lineCap: .round))
        }
        .frame(width: 88, height: 66)
    }
}

private struct RelayArcPath: Shape {
    func path(in rect: CGRect) -> Path {
        var p = Path()
        p.move(to: CGPoint(x: rect.minX, y: rect.maxY))
        p.addQuadCurve(
            to: CGPoint(x: rect.maxX, y: rect.maxY),
            control: CGPoint(x: rect.midX, y: rect.minY)
        )
        return p
    }
}
