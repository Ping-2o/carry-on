/*
 * DesignSystem.swift — "The Relay Studio" design system for Carry-On on macOS.
 *
 * Visual language:
 *  - One locked accent: International Relay Vermilion (#FF4F17 / #FF6433).
 *  - One warm neutral family: Alabaster surround (#F5F3EE) & Archival paper
 *    (#FFFDF9) in Light Mode; Studio Obsidian (#0B0B0C / #171719) in Dark Mode.
 *  - Semantic status only: Emerald (active writer), Amber (read-only lock),
 *    Crimson (error / destructive).
 *  - One continuous squircle shape scale: Capsule (CTAs & pills), 24pt (artboards
 *    & hero sheets), 14pt (cards & grouped sections), 10pt (chips & swatches).
 *  - macOS 26 Liquid Glass in the functional layer (floating docks, pills,
 *    toolbars) gated by `#if compiler(>=6.2)` AND `if #available(macOS 26.0, *)`,
 *    with crisp material + specular-rim fallbacks on macOS 14–15.
 */

import AppKit
import SwiftUI

// MARK: - Tokens

enum DS {
    enum Space {
        static let xxs: CGFloat = 2
        static let xs: CGFloat = 4
        static let s: CGFloat = 8
        static let m: CGFloat = 12
        static let l: CGFloat = 16
        static let xl: CGFloat = 24
        static let xxl: CGFloat = 32
    }

    /// Unified continuous squircle shape scale.
    enum Radius {
        /// Compact chips, swatches, inline badges.
        static let chip: CGFloat = 10
        static let s: CGFloat = 10
        /// Cards & grouped sections.
        static let card: CGFloat = 14
        static let m: CGFloat = 14
        static let l: CGFloat = 14
        /// Artboards & hero sheets.
        static let hero: CGFloat = 24
        static let xl: CGFloat = 24
    }

    /// Readable line length for content panes.
    static let contentMaxWidth: CGFloat = 920

    // MARK: Locked Accent — International Relay Vermilion

    static let brand = adaptive(
        light: NSColor(srgbRed: 1.0, green: 79.0 / 255.0, blue: 23.0 / 255.0, alpha: 1.0),
        dark: NSColor(srgbRed: 1.0, green: 100.0 / 255.0, blue: 51.0 / 255.0, alpha: 1.0)
    )

    static let brandDeep = adaptive(
        light: NSColor(srgbRed: 0.851, green: 0.239, blue: 0.043, alpha: 1.0),
        dark: NSColor(srgbRed: 0.910, green: 0.322, blue: 0.133, alpha: 1.0)
    )

    static let brandGradient = LinearGradient(
        colors: [
            Color(red: 1.0, green: 0.37, blue: 0.15),
            Color(red: 0.92, green: 0.25, blue: 0.06),
        ],
        startPoint: .topLeading,
        endPoint: .bottomTrailing
    )

    // MARK: Warm Neutral Family (Light & Dark)

    /// Canvas & page surround: #F5F3EE (Light) / #0B0B0C (Dark).
    static let surround = adaptive(
        light: NSColor(srgbRed: 245.0 / 255.0, green: 243.0 / 255.0, blue: 238.0 / 255.0, alpha: 1.0),
        dark: NSColor(srgbRed: 11.0 / 255.0, green: 11.0 / 255.0, blue: 12.0 / 255.0, alpha: 1.0)
    )

    /// Raised card & sheet surface: #FFFFFF (Light) / #171719 (Dark).
    static let sheet = adaptive(
        light: NSColor(srgbRed: 1.0, green: 1.0, blue: 1.0, alpha: 1.0),
        dark: NSColor(srgbRed: 23.0 / 255.0, green: 23.0 / 255.0, blue: 25.0 / 255.0, alpha: 1.0)
    )

    /// Alias kept for surface consistency.
    static let surface = sheet

    /// Recessed secondary control surface: #ECE9E2 (Light) / #222225 (Dark).
    static let secondarySurface = adaptive(
        light: NSColor(srgbRed: 236.0 / 255.0, green: 233.0 / 255.0, blue: 226.0 / 255.0, alpha: 1.0),
        dark: NSColor(srgbRed: 34.0 / 255.0, green: 34.0 / 255.0, blue: 37.0 / 255.0, alpha: 1.0)
    )

    /// Subtle hairline border: primary 8% (Light) / white 11% (Dark).
    static let hairline = adaptive(
        light: NSColor.black.withAlphaComponent(0.08),
        dark: NSColor.white.withAlphaComponent(0.11)
    )

    /// Primary editorial ink: #141413 (Light) / #F6F5F1 (Dark).
    static let inkPrimary = adaptive(
        light: NSColor(srgbRed: 20.0 / 255.0, green: 20.0 / 255.0, blue: 19.0 / 255.0, alpha: 1.0),
        dark: NSColor(srgbRed: 246.0 / 255.0, green: 245.0 / 255.0, blue: 241.0 / 255.0, alpha: 1.0)
    )

    /// Secondary ink: #6B6862 (Light) / #9A968E (Dark).
    static let inkSecondary = adaptive(
        light: NSColor(srgbRed: 107.0 / 255.0, green: 104.0 / 255.0, blue: 98.0 / 255.0, alpha: 1.0),
        dark: NSColor(srgbRed: 154.0 / 255.0, green: 150.0 / 255.0, blue: 142.0 / 255.0, alpha: 1.0)
    )

    // MARK: Archival Studio Paper (Matches Android 1:1)

    /// Archival warm white drafting paper: #FFFDF9.
    static let studioPaper = Color(red: 1.0, green: 253.0 / 255.0, blue: 249.0 / 255.0)
    /// Subtle studio dot grid: #E6E2D8.
    static let studioDotGrid = Color(red: 230.0 / 255.0, green: 226.0 / 255.0, blue: 216.0 / 255.0)

    // MARK: Semantic Status Only

    /// Active Writer Emerald: #28CD41 (Light) / #30D158 (Dark).
    static let emerald = adaptive(
        light: NSColor(srgbRed: 40.0 / 255.0, green: 205.0 / 255.0, blue: 65.0 / 255.0, alpha: 1.0),
        dark: NSColor(srgbRed: 48.0 / 255.0, green: 209.0 / 255.0, blue: 88.0 / 255.0, alpha: 1.0)
    )

    /// Read-Only Lock Amber: #FF9500 (Light) / #FF9F0A (Dark).
    static let amber = adaptive(
        light: NSColor(srgbRed: 1.0, green: 149.0 / 255.0, blue: 0.0, alpha: 1.0),
        dark: NSColor(srgbRed: 1.0, green: 159.0 / 255.0, blue: 10.0 / 255.0, alpha: 1.0)
    )

    /// Error Crimson: #FF3B30 (Light) / #FF453A (Dark).
    static let crimson = adaptive(
        light: NSColor(srgbRed: 1.0, green: 59.0 / 255.0, blue: 48.0 / 255.0, alpha: 1.0),
        dark: NSColor(srgbRed: 1.0, green: 69.0 / 255.0, blue: 58.0 / 255.0, alpha: 1.0)
    )

    private static func adaptive(light: NSColor, dark: NSColor) -> Color {
        Color(nsColor: NSColor(name: nil) { appearance in
            appearance.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua ? dark : light
        })
    }
}

// MARK: - Semantic Tone

enum StatusTone {
    case neutral, info, success, warning, danger

    var color: Color {
        switch self {
        case .neutral: return DS.inkSecondary
        case .info: return DS.brand
        case .success: return DS.emerald
        case .warning: return DS.amber
        case .danger: return DS.crimson
        }
    }
}

// MARK: - Surfaces

/// A quiet, elevated content surface on the warm neutral sheet token.
struct Card<Content: View>: View {
    private let padding: CGFloat
    private let cornerRadius: CGFloat
    private let content: Content

    init(
        padding: CGFloat = DS.Space.l,
        cornerRadius: CGFloat = DS.Radius.card,
        @ViewBuilder content: () -> Content
    ) {
        self.padding = padding
        self.cornerRadius = cornerRadius
        self.content = content()
    }

    var body: some View {
        content
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(DS.sheet, in: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .strokeBorder(DS.hairline, lineWidth: 1)
            )
            .shadow(color: .black.opacity(0.045), radius: 8, y: 3)
    }
}

/// A titled card section with an optional trailing accessory.
struct CardSection<Accessory: View, Content: View>: View {
    let title: String
    var systemImage: String?
    private let accessory: Accessory
    private let content: Content

    init(
        _ title: String,
        systemImage: String? = nil,
        @ViewBuilder accessory: () -> Accessory,
        @ViewBuilder content: () -> Content
    ) {
        self.title = title
        self.systemImage = systemImage
        self.accessory = accessory()
        self.content = content()
    }

    var body: some View {
        Card {
            VStack(alignment: .leading, spacing: DS.Space.m) {
                HStack(spacing: DS.Space.s) {
                    if let systemImage {
                        Image(systemName: systemImage)
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(DS.brand)
                            .imageScale(.medium)
                    }
                    Text(title)
                        .font(.headline.weight(.semibold))
                        .foregroundStyle(DS.inkPrimary)
                    Spacer(minLength: DS.Space.s)
                    accessory
                }
                content
            }
        }
    }
}

extension CardSection where Accessory == EmptyView {
    init(_ title: String, systemImage: String? = nil, @ViewBuilder content: () -> Content) {
        self.init(title, systemImage: systemImage, accessory: { EmptyView() }, content: content)
    }
}

// MARK: - Page Chrome

/// Editorial page header: crisp Vermilion symbol mark, display title, subtitle, trailing accessory.
struct PageHeader<Accessory: View>: View {
    let title: String
    let subtitle: String
    let systemImage: String
    private let accessory: Accessory

    init(
        _ title: String,
        subtitle: String,
        systemImage: String,
        @ViewBuilder accessory: () -> Accessory
    ) {
        self.title = title
        self.subtitle = subtitle
        self.systemImage = systemImage
        self.accessory = accessory()
    }

    var body: some View {
        HStack(alignment: .center, spacing: DS.Space.l) {
            GlyphTile(systemImage: systemImage, size: 42)
            VStack(alignment: .leading, spacing: DS.Space.xxs) {
                Text(title)
                    .font(.system(size: 28, weight: .bold))
                    .foregroundStyle(DS.inkPrimary)
                    .accessibilityAddTraits(.isHeader)
                Text(subtitle)
                    .font(.callout)
                    .foregroundStyle(DS.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: DS.Space.l)
            accessory
        }
    }
}

extension PageHeader where Accessory == EmptyView {
    init(_ title: String, subtitle: String, systemImage: String) {
        self.init(title, subtitle: subtitle, systemImage: systemImage, accessory: { EmptyView() })
    }
}

/// Crisp Relay Vermilion squircle tile carrying a medium-weight SF Symbol.
struct GlyphTile: View {
    let systemImage: String
    var size: CGFloat = 36

    var body: some View {
        let radius: CGFloat = size >= 40 ? DS.Radius.card : DS.Radius.chip
        Image(systemName: systemImage)
            .font(.system(size: size * 0.45, weight: .medium))
            .foregroundStyle(.white)
            .frame(width: size, height: size)
            .background(DS.brandGradient, in: RoundedRectangle(cornerRadius: radius, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .strokeBorder(.white.opacity(0.22), lineWidth: 0.75)
            )
            .shadow(color: DS.brand.opacity(0.24), radius: 6, y: 3)
            .accessibilityHidden(true)
    }
}

/// Scrollable, centered page container framed by the warm Relay surround.
struct PageScroll<Content: View>: View {
    private let content: Content

    init(@ViewBuilder content: () -> Content) {
        self.content = content()
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DS.Space.xl) {
                content
            }
            .padding(.horizontal, DS.Space.xxl)
            .padding(.vertical, DS.Space.xl)
            .frame(maxWidth: DS.contentMaxWidth, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(DS.surround.ignoresSafeArea().extendsUnderSidebar())
    }
}

// MARK: - Status & Empty States

struct StatusPill: View {
    let text: String
    var systemImage: String?
    var tone: StatusTone = .neutral

    var body: some View {
        HStack(spacing: 5) {
            if let systemImage {
                Image(systemName: systemImage)
                    .font(.caption2.weight(.medium))
            }
            Text(text)
                .lineLimit(1)
        }
        .font(.caption.weight(.semibold))
        .foregroundStyle(tone.color)
        .padding(.horizontal, 9)
        .padding(.vertical, 4)
        .background(tone.color.opacity(0.12), in: Capsule())
        .overlay(
            Capsule()
                .strokeBorder(tone.color.opacity(0.20), lineWidth: 0.75)
        )
        .accessibilityElement(children: .combine)
    }
}

/// Tactile empty state with concentric warm halo and pulsing SF Symbol.
struct EmptyStateView<Actions: View>: View {
    let title: String
    let message: String
    let systemImage: String
    var showsProgress = false
    private let actions: Actions

    init(
        _ title: String,
        message: String,
        systemImage: String,
        showsProgress: Bool = false,
        @ViewBuilder actions: () -> Actions
    ) {
        self.title = title
        self.message = message
        self.systemImage = systemImage
        self.showsProgress = showsProgress
        self.actions = actions()
    }

    var body: some View {
        VStack(spacing: DS.Space.m) {
            ZStack {
                Circle()
                    .fill(DS.brand.opacity(0.06))
                    .frame(width: 78, height: 78)
                Circle()
                    .fill(DS.brand.opacity(0.11))
                    .frame(width: 54, height: 54)
                Image(systemName: systemImage)
                    .font(.system(size: 22, weight: .medium))
                    .foregroundStyle(DS.brand)
                    .symbolEffect(.pulse, options: .repeating, isActive: showsProgress)
            }
            VStack(spacing: DS.Space.xs) {
                Text(title)
                    .font(.headline.weight(.semibold))
                    .foregroundStyle(DS.inkPrimary)
                Text(message)
                    .font(.callout)
                    .foregroundStyle(DS.inkSecondary)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: 340)
                    .fixedSize(horizontal: false, vertical: true)
            }
            actions.padding(.top, DS.Space.xs)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, DS.Space.xl)
    }
}

extension EmptyStateView where Actions == EmptyView {
    init(_ title: String, message: String, systemImage: String, showsProgress: Bool = false) {
        self.init(
            title,
            message: message,
            systemImage: systemImage,
            showsProgress: showsProgress,
            actions: { EmptyView() }
        )
    }
}

/// Semantic callout for errors and notices.
struct Callout: View {
    let title: String
    let message: String
    var tone: StatusTone = .danger
    var systemImage = "exclamationmark.triangle.fill"

    var body: some View {
        HStack(alignment: .top, spacing: DS.Space.m) {
            Image(systemName: systemImage)
                .foregroundStyle(tone.color)
                .font(.title3.weight(.medium))
            VStack(alignment: .leading, spacing: DS.Space.xxs) {
                Text(title)
                    .font(.callout.weight(.semibold))
                    .foregroundStyle(DS.inkPrimary)
                Text(message)
                    .font(.callout)
                    .foregroundStyle(DS.inkSecondary)
                    .textSelection(.enabled)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
        }
        .padding(DS.Space.m)
        .background(tone.color.opacity(0.10), in: RoundedRectangle(cornerRadius: DS.Radius.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: DS.Radius.card, style: .continuous)
                .strokeBorder(tone.color.opacity(0.24), lineWidth: 1)
        )
        .accessibilityElement(children: .combine)
    }
}

// MARK: - Rows

/// Clean device row shared across Files and Devices.
struct DeviceRow<Trailing: View>: View {
    let device: DeviceItem
    var selected = false
    private let trailing: Trailing

    init(device: DeviceItem, selected: Bool = false, @ViewBuilder trailing: () -> Trailing) {
        self.device = device
        self.selected = selected
        self.trailing = trailing()
    }

    var body: some View {
        HStack(spacing: DS.Space.m) {
            Image(systemName: device.symbol)
                .font(.system(size: 17, weight: .medium))
                .foregroundStyle(selected ? Color.white : DS.inkPrimary)
                .frame(width: 38, height: 38)
                .background(
                    selected ? AnyShapeStyle(DS.brandGradient) : AnyShapeStyle(DS.secondarySurface),
                    in: RoundedRectangle(cornerRadius: DS.Radius.chip, style: .continuous)
                )
            VStack(alignment: .leading, spacing: 2) {
                Text(device.name)
                    .font(.body.weight(.medium))
                    .foregroundStyle(DS.inkPrimary)
                    .lineLimit(1)
                Text(device.detail)
                    .font(.caption)
                    .foregroundStyle(DS.inkSecondary)
                    .lineLimit(1)
            }
            Spacer(minLength: DS.Space.s)
            StatusPill(text: device.status.title, systemImage: device.status.symbol, tone: device.status.tone)
            trailing
        }
        .padding(.vertical, DS.Space.xs + 2)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

extension DeviceRow where Trailing == EmptyView {
    init(device: DeviceItem, selected: Bool = false) {
        self.init(device: device, selected: selected, trailing: { EmptyView() })
    }
}

/// Two-column key/value row for popovers and settings.
struct DetailRow: View {
    let label: String
    let value: String
    var monospaced = false

    var body: some View {
        LabeledContent(label) {
            Text(value)
                .font(monospaced ? .callout.monospaced() : .callout)
                .foregroundStyle(DS.inkPrimary)
                .textSelection(.enabled)
                .lineLimit(1)
                .truncationMode(.middle)
        }
        .font(.callout)
        .foregroundStyle(DS.inkSecondary)
    }
}

// MARK: - Tactile Button Styles (macOS 14–15 fallback + dock controls)

struct RelayProminentButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.controlSize) private var controlSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var horizontalPadding: CGFloat {
        switch controlSize {
        case .mini, .small: return 11
        case .large, .extraLarge: return 18
        default: return 15
        }
    }

    private var verticalPadding: CGFloat {
        switch controlSize {
        case .mini, .small: return 5
        case .large, .extraLarge: return 9
        default: return 7
        }
    }

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font((controlSize == .small || controlSize == .mini) ? .caption.weight(.semibold) : .callout.weight(.semibold))
            .foregroundStyle(.white)
            .padding(.horizontal, horizontalPadding)
            .padding(.vertical, verticalPadding)
            .background(
                Capsule().fill(DS.brand)
            )
            .overlay(
                Capsule()
                    .strokeBorder(.white.opacity(0.22), lineWidth: 0.75)
            )
            .shadow(color: DS.brand.opacity(isEnabled ? 0.30 : 0.0), radius: 10, y: 4)
            .opacity(isEnabled ? (configuration.isPressed ? 0.90 : 1.0) : 0.45)
            .scaleEffect(configuration.isPressed && !reduceMotion ? 0.97 : 1.0)
            .animation(reduceMotion ? nil : .spring(response: 0.24, dampingFraction: 0.72), value: configuration.isPressed)
    }
}

struct RelaySecondaryButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.controlSize) private var controlSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var horizontalPadding: CGFloat {
        switch controlSize {
        case .mini, .small: return 10
        case .large, .extraLarge: return 16
        default: return 13
        }
    }

    private var verticalPadding: CGFloat {
        switch controlSize {
        case .mini, .small: return 5
        case .large, .extraLarge: return 8
        default: return 6
        }
    }

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font((controlSize == .small || controlSize == .mini) ? .caption.weight(.medium) : .callout.weight(.medium))
            .foregroundStyle(DS.inkPrimary)
            .padding(.horizontal, horizontalPadding)
            .padding(.vertical, verticalPadding)
            .background(Capsule().fill(DS.secondarySurface))
            .overlay(Capsule().strokeBorder(DS.hairline, lineWidth: 1))
            .opacity(isEnabled ? (configuration.isPressed ? 0.80 : 1.0) : 0.45)
            .scaleEffect(configuration.isPressed && !reduceMotion ? 0.97 : 1.0)
            .animation(reduceMotion ? nil : .spring(response: 0.24, dampingFraction: 0.72), value: configuration.isPressed)
    }
}

/// Tactile press spring for floating dock tools and swatches.
struct TactilePressButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed && !reduceMotion ? 0.92 : 1.0)
            .opacity(configuration.isPressed ? 0.85 : 1.0)
            .animation(reduceMotion ? nil : .spring(response: 0.22, dampingFraction: 0.68), value: configuration.isPressed)
    }
}

// MARK: - macOS 26 Liquid Glass Cluster & Modifiers

/// Groups nearby Liquid Glass controls so their lenses blend and morph fluidly
/// on macOS 26+, while rendering cleanly as a plain container on macOS 14–15.
struct LiquidGlassCluster<Content: View>: View {
    private let spacing: CGFloat
    private let content: Content

    init(spacing: CGFloat = 12, @ViewBuilder content: () -> Content) {
        self.spacing = spacing
        self.content = content()
    }

    var body: some View {
        #if compiler(>=6.2)
        if #available(macOS 26.0, *) {
            GlassEffectContainer(spacing: spacing) {
                content
            }
        } else {
            content
        }
        #else
        content
        #endif
    }
}

private extension View {
    func fallbackGlassPill() -> some View {
        self
            .background(.ultraThinMaterial, in: Capsule())
            .overlay(
                Capsule()
                    .strokeBorder(
                        LinearGradient(
                            colors: [.white.opacity(0.45), DS.hairline],
                            startPoint: .top,
                            endPoint: .bottom
                        ),
                        lineWidth: 1
                    )
            )
            .shadow(color: .black.opacity(0.10), radius: 14, y: 6)
            .shadow(color: .black.opacity(0.04), radius: 2, y: 1)
    }

    func fallbackGlassSurface(cornerRadius: CGFloat) -> some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        return self
            .background(.regularMaterial, in: shape)
            .overlay(
                shape
                    .strokeBorder(
                        LinearGradient(
                            colors: [.white.opacity(0.38), DS.hairline],
                            startPoint: .top,
                            endPoint: .bottom
                        ),
                        lineWidth: 1
                    )
            )
            .shadow(color: .black.opacity(0.11), radius: 16, y: 6)
            .shadow(color: .black.opacity(0.04), radius: 3, y: 1)
    }
}

#if compiler(>=6.2)
extension View {
    /// Capsule Liquid Glass pill on macOS 26+, ultra-thin material with specular top highlight on macOS 14–15.
    @ViewBuilder
    func liquidGlassPill(interactive: Bool = false) -> some View {
        if #available(macOS 26.0, *) {
            if interactive {
                self.glassEffect(.regular.interactive(), in: Capsule())
            } else {
                self.glassEffect(.regular, in: Capsule())
            }
        } else {
            self.fallbackGlassPill()
        }
    }

    /// Rounded-squircle Liquid Glass surface on macOS 26+, material + hairline on macOS 14–15.
    @ViewBuilder
    func liquidGlassSurface(cornerRadius: CGFloat = DS.Radius.hero) -> some View {
        if #available(macOS 26.0, *) {
            self.glassEffect(.regular, in: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        } else {
            self.fallbackGlassSurface(cornerRadius: cornerRadius)
        }
    }

    /// Floating functional-layer surface alias.
    func floatingSurface(cornerRadius: CGFloat = DS.Radius.hero) -> some View {
        self.liquidGlassSurface(cornerRadius: cornerRadius)
    }

    /// Primary Relay Vermilion CTA: `.glassProminent` on macOS 26+, spring capsule on macOS 14–15.
    @ViewBuilder
    func primaryActionStyle() -> some View {
        if #available(macOS 26.0, *) {
            self.buttonStyle(.glassProminent)
                .buttonBorderShape(.capsule)
                .tint(DS.brand)
        } else {
            self.buttonStyle(RelayProminentButtonStyle())
        }
    }

    /// Secondary glass / warm neutral capsule CTA.
    @ViewBuilder
    func secondaryActionStyle() -> some View {
        if #available(macOS 26.0, *) {
            self.buttonStyle(.glass)
                .buttonBorderShape(.capsule)
        } else {
            self.buttonStyle(RelaySecondaryButtonStyle())
        }
    }

    /// Extends hero content beneath the floating sidebar on macOS 26+.
    @ViewBuilder
    func extendsUnderSidebar() -> some View {
        if #available(macOS 26.0, *) {
            self.backgroundExtensionEffect()
        } else {
            self
        }
    }
}
#else
extension View {
    func liquidGlassPill(interactive: Bool = false) -> some View {
        self.fallbackGlassPill()
    }

    func liquidGlassSurface(cornerRadius: CGFloat = DS.Radius.hero) -> some View {
        self.fallbackGlassSurface(cornerRadius: cornerRadius)
    }

    func floatingSurface(cornerRadius: CGFloat = DS.Radius.hero) -> some View {
        self.fallbackGlassSurface(cornerRadius: cornerRadius)
    }

    func primaryActionStyle() -> some View {
        self.buttonStyle(RelayProminentButtonStyle())
    }

    func secondaryActionStyle() -> some View {
        self.buttonStyle(RelaySecondaryButtonStyle())
    }

    func extendsUnderSidebar() -> some View {
        self
    }
}
#endif

// MARK: - Formatting

enum CarryFormat {
    static func bytes(_ value: UInt64) -> String {
        ByteCountFormatter.string(fromByteCount: Int64(clamping: value), countStyle: .file)
    }

    static func milliseconds(_ ms: Double) -> String {
        if ms >= 1000 { return String(format: "%.2f s", ms / 1000) }
        return String(format: "%.0f ms", ms)
    }
}
