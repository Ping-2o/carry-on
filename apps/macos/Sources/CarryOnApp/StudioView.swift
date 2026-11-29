/*
 * StudioView.swift — Carry-On Studio (Live Canvas) for macOS.
 *
 * Apple HIG / Freeform / PencilKit craft backed 100% by the real Carry-On
 * engine (`org.carryon.editor`, LAN TLS 1.3, CORE-004 SHA-256, L4 single-writer
 * authority transfer via `may_mutate`).
 *
 * Claim-label law (§2): every transfer receipt and disclosure honestly labels
 * loopback runs `LOCAL` and non-loopback LAN runs `PHYSICAL`. No platform is
 * claimed "supported" (§30).
 */

import AppKit
import CarryOnKit
import SwiftUI

struct StudioView: View {
    @Environment(AppState.self) private var app
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var showManualPopover = false
    @State private var showDetailsSheet = false
    @State private var blockedDragNotified = false

    var body: some View {
        let model = app.studio
        let peers = model.nonSelfNearbyPeers(from: app.nearbyDevices)

        VStack(spacing: 0) {
            studioHeader(model: model, peers: peers)
            Divider()

            ZStack {
                // Quiet studio workspace surface (adapts to Light & Dark Mode)
                Color(nsColor: .underPageBackgroundColor)
                    .ignoresSafeArea()

                VStack(spacing: 0) {
                    studioArtboard(model: model)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .padding(.horizontal, DS.Space.xl)
                        .padding(.top, DS.Space.l)
                        .padding(.bottom, DS.Space.s)

                    studioDock(model: model)
                        .padding(.horizontal, DS.Space.xl)
                        .padding(.bottom, DS.Space.l)
                }

                // Transient top-floating toast / error / pairing hint overlays
                VStack(spacing: DS.Space.s) {
                    if let toast = model.toastReceipt {
                        StudioToastBanner(receipt: toast, onInspect: {
                            showDetailsSheet = true
                        }, onDismiss: {
                            withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                                model.dismissToast()
                            }
                        })
                        .transition(reduceMotion ? .opacity : .move(edge: .top).combined(with: .opacity))
                    } else if let error = model.lastError {
                        StudioErrorBanner(message: error) {
                            withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                                model.lastError = nil
                            }
                        }
                        .transition(reduceMotion ? .opacity : .move(edge: .top).combined(with: .opacity))
                    } else if model.needsPairingNotice && !UIFixtures.isActive && model.isListening {
                        StudioPairingHintBanner(
                            onPair: { app.pane = .pairing },
                            onManual: { showManualPopover = true }
                        )
                        .transition(.opacity)
                    }
                    Spacer()
                }
                .padding(.top, DS.Space.m)
                .padding(.horizontal, DS.Space.xl)
                .animation(carryonSpring(reduceMotion: reduceMotion), value: model.toastReceipt?.id)
                .animation(carryonSpring(reduceMotion: reduceMotion), value: model.lastError)
            }
        }
        .navigationTitle("Studio")
        .onAppear {
            model.activateStudio()
            model.syncSelectedPeer(from: app.nearbyDevices)
        }
        .onDisappear {
            model.deactivateStudio()
        }
        .onChange(of: app.nearbyDevices) { _, newPeers in
            model.syncSelectedPeer(from: newPeers)
        }
        .onChange(of: app.topology.records) { _, _ in
            model.syncTrustSnapshot()
        }
        .sheet(isPresented: $showDetailsSheet) {
            StudioDetailsSheet(model: model, localPinShort: app.localPinShort)
        }
    }

    // MARK: - Top Header Bar

    @ViewBuilder
    private func studioHeader(model: StudioModel, peers: [DeviceItem]) -> some View {
        @Bindable var bindableModel = model
        HStack(spacing: DS.Space.m) {
            // Document title + revision tag
            HStack(spacing: DS.Space.s) {
                TextField("Carry-On Studio", text: $bindableModel.document.title)
                    .font(.title3.weight(.semibold))
                    .textFieldStyle(.plain)
                    .disabled(!model.authority.canEdit)
                    .frame(minWidth: 120, idealWidth: 190, maxWidth: 260)
                    .help(model.authority.canEdit ? "Edit Studio canvas title" : "Read-only while editing is active on another device")

                Text("r\(model.document.revision)")
                    .font(.caption.monospacedDigit().weight(.medium))
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 2)
                    .background(Color.primary.opacity(0.06), in: Capsule())
                    .contentTransition(reduceMotion ? .identity : .numericText())
            }

            // Animated Cupertino L4 authority pill
            authorityPill(model.authority)
                .animation(carryonSpring(reduceMotion: reduceMotion), value: model.authority)

            Spacer(minLength: DS.Space.s)

            // Live peer picker pill
            peerPickerPill(model: model, peers: peers)

            // Overflow actions (`···`)
            Menu {
                Button {
                    showManualPopover = true
                } label: {
                    Label("Manual IP & PIN…", systemImage: "network")
                }

                Button {
                    Task { await model.runLocalLoopbackHandoff() }
                } label: {
                    Label("Try Local Hand-Off (LOCAL)", systemImage: "arrow.triangle.2.circlepath")
                }
                .disabled(model.isTransferring || UIFixtures.isActive)

                Divider()

                if !model.authority.canEdit {
                    Button {
                        withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                            model.takeBackAsNewSession()
                        }
                    } label: {
                        Label("Take Back Authority (New Session)", systemImage: "lock.open")
                    }
                    .disabled(model.isTransferring)
                }

                Button {
                    withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                        model.startFreshCanvas()
                    }
                } label: {
                    Label("New Blank Canvas", systemImage: "doc.badge.plus")
                }
                .disabled(model.isTransferring)

                Divider()

                Button {
                    showDetailsSheet = true
                } label: {
                    Label("Technical Details & Evidence…", systemImage: "checkmark.seal")
                }
            } label: {
                Image(systemName: "ellipsis.circle")
                    .font(.system(size: 16, weight: .medium))
                    .foregroundStyle(.secondary)
                    .frame(width: 28, height: 28)
                    .contentShape(Circle())
            }
            .menuStyle(.borderlessButton)
            .menuIndicator(.hidden)
            .fixedSize()
            .help("Studio options")
            .popover(isPresented: $showManualPopover, arrowEdge: .bottom) {
                StudioManualPopover(
                    model: model,
                    localPinShort: app.localPinShort,
                    localPinFull: app.topology.localPin,
                    onDone: { showManualPopover = false }
                )
            }
        }
        .padding(.horizontal, DS.Space.xl)
        .padding(.vertical, DS.Space.m)
        .background(Color(nsColor: .windowBackgroundColor))
    }

    private func authorityPill(_ authority: StudioAuthority) -> some View {
        HStack(spacing: 6) {
            if case .transferring = authority {
                ProgressView()
                    .controlSize(.mini)
            } else {
                Image(systemName: authority.pillSymbol)
                    .font(.caption.weight(.semibold))
            }
            Text(authority.pillTitle)
                .font(.caption.weight(.semibold))
                .lineLimit(1)
        }
        .foregroundStyle(authority.pillTone.color)
        .padding(.horizontal, 10)
        .padding(.vertical, 5)
        .background(authority.pillTone.color.opacity(0.13), in: Capsule())
        .overlay(
            Capsule()
                .strokeBorder(authority.pillTone.color.opacity(0.24), lineWidth: 1)
        )
        .accessibilityElement(children: .combine)
    }

    private func peerPickerPill(model: StudioModel, peers: [DeviceItem]) -> some View {
        let hasPeer = model.hasReachableTarget
        let activePeer = peers.first(where: { $0.address == model.effectiveTargetAddress })
        let iconName = activePeer?.symbol ?? (hasPeer ? "network" : "antenna.radiowaves.left.and.right")

        return Menu {
            if peers.isEmpty {
                Text("Searching for nearby Carry-On devices…")
            } else {
                Section("Nearby Devices") {
                    ForEach(peers) { peer in
                        Button {
                            model.pickPeer(peer)
                        } label: {
                            HStack {
                                Label(peer.name, systemImage: peer.symbol)
                                if peer.address == model.effectiveTargetAddress {
                                    Image(systemName: "checkmark")
                                }
                            }
                        }
                    }
                }
            }

            Divider()

            Button {
                showManualPopover = true
            } label: {
                Label("Enter IP & PIN Manually…", systemImage: "keyboard")
            }

            if model.isListening && !model.listenDisplayAddr.isEmpty {
                Divider()
                Button {
                    copyToPasteboard(model.listenDisplayAddr)
                } label: {
                    Label("Copy This Mac (\(model.listenDisplayAddr))", systemImage: "doc.on.doc")
                }
            }
        } label: {
            HStack(spacing: 6) {
                Circle()
                    .fill(hasPeer ? DS.brand : Color.secondary.opacity(0.45))
                    .frame(width: 7, height: 7)
                Image(systemName: iconName)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.secondary)
                Text(hasPeer ? model.effectiveTargetName : "No Nearby Device")
                    .font(.callout.weight(.medium))
                    .foregroundStyle(hasPeer ? .primary : .secondary)
                    .lineLimit(1)
                Image(systemName: "chevron.down")
                    .font(.system(size: 9, weight: .semibold))
                    .foregroundStyle(.tertiary)
            }
            .padding(.horizontal, 11)
            .padding(.vertical, 5)
            .background(Color.primary.opacity(0.055), in: Capsule())
            .overlay(
                Capsule()
                    .strokeBorder(DS.hairline, lineWidth: 1)
            )
        }
        .menuStyle(.borderlessButton)
        .menuIndicator(.hidden)
        .fixedSize()
        .help("Select destination device for Studio hand-off")
    }

    // MARK: - Centerpiece 4:3 Paper Artboard

    @ViewBuilder
    private func studioArtboard(model: StudioModel) -> some View {
        @Bindable var bindableModel = model
        GeometryReader { outer in
            let availW = max(320, outer.size.width)
            let availH = max(240, outer.size.height)
            let ratio: CGFloat = 4.0 / 3.0
            let artW = min(availW, availH * ratio)
            let artH = artW / ratio
            let paperBG = Color(studioHex: model.document.bg)

            VStack(spacing: 0) {
                // Subtle inline sticky-note bar along the top of the paper
                HStack(spacing: DS.Space.s) {
                    Image(systemName: "note.text")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(Color(studioHex: "#1C1C1E").opacity(0.45))
                    TextField("Add a studio note…", text: $bindableModel.document.note)
                        .font(.callout)
                        .foregroundStyle(Color(studioHex: "#1C1C1E"))
                        .textFieldStyle(.plain)
                        .disabled(!model.authority.canEdit)
                    Spacer(minLength: DS.Space.s)
                    Text("\(model.document.strokes.count) \(model.document.strokes.count == 1 ? "stroke" : "strokes")")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(Color(studioHex: "#1C1C1E").opacity(0.40))
                }
                .padding(.horizontal, DS.Space.m)
                .frame(height: 36)
                .background(Color.black.opacity(0.026))
                .overlay(alignment: .bottom) {
                    Rectangle()
                        .fill(Color.black.opacity(0.06))
                        .frame(height: 1)
                }

                // Drawing canvas
                GeometryReader { canvasGeo in
                    let canvasSize = canvasGeo.size
                    ZStack {
                        Canvas { context, size in
                            drawDotGrid(in: &context, size: size)
                            for stroke in model.document.strokes {
                                drawStroke(stroke, paperColor: paperBG, in: &context, size: size)
                            }
                            if let live = model.activeStroke {
                                drawStroke(live, paperColor: paperBG, in: &context, size: size)
                            }
                        }

                        if model.document.strokes.isEmpty && model.activeStroke == nil && model.authority.canEdit {
                            VStack(spacing: 6) {
                                Image(systemName: "scribble.variable")
                                    .font(.system(size: 26, weight: .light))
                                    .foregroundStyle(Color.black.opacity(0.18))
                                Text("Sketch here — then continue on another device")
                                    .font(.callout)
                                    .foregroundStyle(Color.black.opacity(0.28))
                            }
                            .allowsHitTesting(false)
                        }

                        // Frosted Read-Only lock banner (preserves full visibility of the canvas)
                        if case .readOnly(let peerName) = model.authority {
                            VStack {
                                Spacer()
                                ReadOnlyLockBanner(peerName: peerName) {
                                    withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                                        model.takeBackAsNewSession()
                                    }
                                }
                                .padding(.bottom, DS.Space.l)
                                .padding(.horizontal, DS.Space.l)
                            }
                            .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
                        }
                    }
                    .contentShape(Rectangle())
                    .gesture(
                        DragGesture(minimumDistance: 0, coordinateSpace: .local)
                            .onChanged { value in
                                guard canvasSize.width > 1, canvasSize.height > 1 else { return }
                                if model.authority.canEdit {
                                    let nx = Double(value.location.x / canvasSize.width)
                                    let ny = Double(value.location.y / canvasSize.height)
                                    model.beginOrAppendPoint(normalizedX: nx, normalizedY: ny)
                                } else if !blockedDragNotified {
                                    blockedDragNotified = true
                                    triggerReadOnlyShake(model: model)
                                }
                            }
                            .onEnded { _ in
                                if model.authority.canEdit {
                                    model.endStroke()
                                }
                                blockedDragNotified = false
                            }
                    )
                }
            }
            .frame(width: artW, height: artH)
            .background(paperBG)
            .clipShape(RoundedRectangle(cornerRadius: DS.Radius.l, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: DS.Radius.l, style: .continuous)
                    .strokeBorder(
                        model.authority.canEdit ? Color.black.opacity(0.08) : Color.orange.opacity(0.42),
                        lineWidth: model.authority.canEdit ? 1 : 1.5
                    )
            )
            .shadow(color: .black.opacity(0.10), radius: 22, y: 10)
            .shadow(color: .black.opacity(0.04), radius: 3, y: 1)
            .modifier(ShakeEffect(shakes: CGFloat(model.readOnlyShakeCount)))
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .center)
        }
    }

    private func triggerReadOnlyShake(model: StudioModel) {
        guard !reduceMotion else { return }
        withAnimation(.spring(response: 0.34, dampingFraction: 0.42)) {
            model.readOnlyShakeCount += 2
        }
    }

    private func drawDotGrid(in context: inout GraphicsContext, size: CGSize) {
        let spacing: CGFloat = 24
        let dotRadius: CGFloat = 1.15
        let dotColor = Color.black.opacity(0.065)
        var y: CGFloat = spacing
        while y < size.height {
            var x: CGFloat = spacing
            while x < size.width {
                let rect = CGRect(x: x - dotRadius, y: y - dotRadius, width: dotRadius * 2, height: dotRadius * 2)
                context.fill(Path(ellipseIn: rect), with: .color(dotColor))
                x += spacing
            }
            y += spacing
        }
    }

    private func drawStroke(
        _ stroke: CanvasStroke,
        paperColor: Color,
        in context: inout GraphicsContext,
        size: CGSize
    ) {
        guard !stroke.points.isEmpty else { return }
        let baseDim = min(size.width, size.height)
        let lineWidth = max(1.5, CGFloat(stroke.width * stroke.kind.widthMultiplier) * baseDim)
        let inkColor: Color = (stroke.kind == .eraser ? paperColor : Color(studioHex: stroke.color))
            .opacity(stroke.kind.strokeOpacity)

        let cgPoints: [CGPoint] = stroke.points.compactMap { pair in
            guard pair.count >= 2 else { return nil }
            return CGPoint(x: CGFloat(pair[0]) * size.width, y: CGFloat(pair[1]) * size.height)
        }
        guard let first = cgPoints.first else { return }

        if cgPoints.count == 1 {
            let r = lineWidth * 0.5
            let dotRect = CGRect(x: first.x - r, y: first.y - r, width: lineWidth, height: lineWidth)
            context.fill(Path(ellipseIn: dotRect), with: .color(inkColor))
            return
        }

        var path = Path()
        path.move(to: first)
        if cgPoints.count == 2 {
            path.addLine(to: cgPoints[1])
        } else {
            for i in 1..<cgPoints.count {
                let prev = cgPoints[i - 1]
                let curr = cgPoints[i]
                let mid = CGPoint(x: (prev.x + curr.x) * 0.5, y: (prev.y + curr.y) * 0.5)
                if i == 1 {
                    path.addLine(to: mid)
                } else {
                    path.addQuadCurve(to: mid, control: prev)
                }
            }
            if let last = cgPoints.last {
                path.addLine(to: last)
            }
        }

        context.stroke(
            path,
            with: .color(inkColor),
            style: StrokeStyle(lineWidth: lineWidth, lineCap: .round, lineJoin: .round)
        )
    }

    // MARK: - Bottom Floating Translucent Cupertino Dock

    private func studioDock(model: StudioModel) -> some View {
        let canEdit = model.authority.canEdit
        let activeBrush = StudioBrushSize.closest(to: model.document.tool.width)

        return HStack(spacing: DS.Space.m) {
            // 1. Curated Apple HIG color swatches
            HStack(spacing: 7) {
                ForEach(StudioColorSwatch.all) { swatch in
                    let isSelected = model.document.tool.color.caseInsensitiveCompare(swatch.hex) == .orderedSame
                        && model.document.tool.kind != .eraser
                    Button {
                        withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                            model.selectColor(swatch.hex)
                        }
                    } label: {
                        ZStack {
                            Circle()
                                .fill(swatch.color)
                                .frame(width: 21, height: 21)
                                .shadow(color: swatch.color.opacity(0.28), radius: isSelected ? 4 : 1, y: 1)
                            if isSelected {
                                Circle()
                                    .strokeBorder(.white, lineWidth: 2)
                                    .frame(width: 17, height: 17)
                                Circle()
                                    .strokeBorder(swatch.color, lineWidth: 2)
                                    .frame(width: 27, height: 27)
                            }
                        }
                        .frame(width: 28, height: 28)
                        .scaleEffect(isSelected ? 1.06 : 1.0)
                    }
                    .buttonStyle(.plain)
                    .disabled(!canEdit)
                    .opacity(canEdit ? 1.0 : 0.45)
                    .help(swatch.name)
                    .accessibilityLabel("\(swatch.name) color")
                }
            }

            dockDivider

            // 2. Pen / Highlighter / Eraser tools
            HStack(spacing: 4) {
                ForEach(CanvasToolKind.allCases) { kind in
                    let active = model.document.tool.kind == kind
                    Button {
                        withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                            model.selectTool(kind)
                        }
                    } label: {
                        Image(systemName: kind.symbol)
                            .font(.system(size: 13.5, weight: active ? .semibold : .regular))
                            .foregroundStyle(active ? DS.brand : .primary)
                            .frame(width: 30, height: 30)
                            .background(
                                active ? DS.brand.opacity(0.14) : Color.clear,
                                in: RoundedRectangle(cornerRadius: 8, style: .continuous)
                            )
                    }
                    .buttonStyle(.plain)
                    .disabled(!canEdit)
                    .opacity(canEdit ? 1.0 : 0.45)
                    .help(kind.title)
                    .accessibilityLabel(kind.title)
                }
            }

            dockDivider

            // 3. Brush size dots (S / M / L)
            HStack(spacing: 4) {
                ForEach(StudioBrushSize.allCases) { size in
                    let active = activeBrush == size
                    Button {
                        withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                            model.selectBrushSize(size)
                        }
                    } label: {
                        Circle()
                            .fill(active ? Color.primary : Color.secondary.opacity(0.55))
                            .frame(width: size.dotDiameter, height: size.dotDiameter)
                            .frame(width: 26, height: 26)
                            .background(
                                active ? Color.primary.opacity(0.09) : Color.clear,
                                in: Circle()
                            )
                    }
                    .buttonStyle(.plain)
                    .disabled(!canEdit)
                    .opacity(canEdit ? 1.0 : 0.45)
                    .help("Stroke width: \(size.label)")
                    .accessibilityLabel("Stroke size \(size.label)")
                }
            }

            dockDivider

            // 4. Undo & Clear
            HStack(spacing: 4) {
                Button {
                    model.undo()
                } label: {
                    Image(systemName: "arrow.uturn.backward")
                        .font(.system(size: 13.5, weight: .medium))
                        .frame(width: 30, height: 30)
                }
                .buttonStyle(.plain)
                .disabled(!model.canUndo)
                .opacity(model.canUndo ? 1.0 : 0.35)
                .keyboardShortcut("z", modifiers: .command)
                .help("Undo stroke (⌘Z)")

                Button {
                    model.clearCanvas()
                } label: {
                    Image(systemName: "trash")
                        .font(.system(size: 13.5, weight: .medium))
                        .frame(width: 30, height: 30)
                }
                .buttonStyle(.plain)
                .disabled(!model.canClear)
                .opacity(model.canClear ? 1.0 : 0.35)
                .help("Clear strokes")
            }

            dockDivider

            // 5. Primary Continuity Pill CTA
            primaryDockCTA(model: model)
        }
        .padding(.horizontal, DS.Space.l)
        .padding(.vertical, 10)
        .floatingSurface(cornerRadius: DS.Radius.xl)
    }

    @ViewBuilder
    private func primaryDockCTA(model: StudioModel) -> some View {
        switch model.authority {
        case .activeWriter:
            if model.hasReachableTarget {
                Button {
                    Task { await model.continueOnPeer() }
                } label: {
                    Label("Continue on \(model.effectiveTargetName)", systemImage: "arrow.up.forward.app.fill")
                        .font(.callout.weight(.semibold))
                        .padding(.horizontal, 4)
                }
                .controlSize(.large)
                .primaryActionStyle()
                .clipShape(Capsule())
                .keyboardShortcut(.return, modifiers: .command)
                .disabled(model.isTransferring || UIFixtures.isActive)
                .help("Seal cut, transfer over TLS 1.3, and move L4 single-writer authority (⌘↩)")
            } else {
                Button {
                    showManualPopover = true
                } label: {
                    Label("Choose Device…", systemImage: "antenna.radiowaves.left.and.right")
                        .font(.callout.weight(.semibold))
                        .padding(.horizontal, 4)
                }
                .controlSize(.large)
                .secondaryActionStyle()
                .clipShape(Capsule())
                .help("Pick a nearby device or enter an IPv4:port address")
            }

        case .transferring(let peer):
            HStack(spacing: DS.Space.s) {
                ProgressView()
                    .controlSize(.small)
                Text("Handing off to \(peer)…")
                    .font(.callout.weight(.semibold))
            }
            .foregroundStyle(DS.brand)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .background(DS.brand.opacity(0.12), in: Capsule())

        case .readOnly(let peer):
            HStack(spacing: DS.Space.s) {
                Image(systemName: "antenna.radiowaves.left.and.right")
                    .font(.callout.weight(.medium))
                    .symbolEffect(.pulse, options: .repeating, isActive: !reduceMotion)
                Text("Listening for \(peer)…")
                    .font(.callout.weight(.semibold))
            }
            .foregroundStyle(.orange)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .background(Color.orange.opacity(0.13), in: Capsule())
            .overlay(Capsule().strokeBorder(Color.orange.opacity(0.24), lineWidth: 1))
        }
    }

    private var dockDivider: some View {
        Rectangle()
            .fill(Color.primary.opacity(0.10))
            .frame(width: 1, height: 22)
    }

    private func copyToPasteboard(_ text: String) {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
    }
}

// MARK: - Artboard Read-Only Lock Banner

private struct ReadOnlyLockBanner: View {
    let peerName: String
    let onTakeBack: () -> Void

    var body: some View {
        HStack(spacing: DS.Space.m) {
            Image(systemName: "lock.fill")
                .font(.title3.weight(.semibold))
                .foregroundStyle(.orange)
                .frame(width: 34, height: 34)
                .background(Color.orange.opacity(0.15), in: Circle())

            VStack(alignment: .leading, spacing: 2) {
                Text("Read-Only · Editing active on \(peerName)")
                    .font(.callout.weight(.semibold))
                Text("L4 single-writer authority moved. Waiting for \(peerName) to hand back.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            Spacer(minLength: DS.Space.s)

            Button("Take Back") {
                onTakeBack()
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
            .help("Start a new local L4 writer session from this snapshot")
        }
        .padding(.horizontal, DS.Space.m)
        .padding(.vertical, 10)
        .floatingSurface(cornerRadius: DS.Radius.m)
        .frame(maxWidth: 540)
    }
}

// MARK: - Transient Toasts & Notices

private struct StudioToastBanner: View {
    let receipt: StudioTransferReceipt
    let onInspect: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: DS.Space.s) {
            Button(action: onInspect) {
                HStack(spacing: DS.Space.s) {
                    Image(systemName: receipt.verifyOK ? "checkmark.seal.fill" : "exclamationmark.triangle.fill")
                        .foregroundStyle(receipt.verifyOK ? .green : .orange)
                    Text(receipt.toastHeadline)
                        .font(.callout.weight(.medium))
                        .lineLimit(1)
                    StatusPill(
                        text: receipt.evidenceLabel,
                        tone: receipt.evidenceClass == "physical" ? .info : .warning
                    )
                }
            }
            .buttonStyle(.plain)

            Button(action: onDismiss) {
                Image(systemName: "xmark")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            .buttonStyle(.plain)
            .help("Dismiss")
        }
        .padding(.horizontal, DS.Space.m)
        .padding(.vertical, 8)
        .floatingSurface(cornerRadius: 999)
    }
}

private struct StudioErrorBanner: View {
    let message: String
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: DS.Space.s) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundStyle(.red)
            Text(message)
                .font(.callout)
                .lineLimit(2)
            Button(action: onDismiss) {
                Image(systemName: "xmark")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, DS.Space.m)
        .padding(.vertical, 8)
        .floatingSurface(cornerRadius: DS.Radius.m)
        .overlay(
            RoundedRectangle(cornerRadius: DS.Radius.m, style: .continuous)
                .strokeBorder(Color.red.opacity(0.30), lineWidth: 1)
        )
        .frame(maxWidth: 640)
    }
}

private struct StudioPairingHintBanner: View {
    let onPair: () -> Void
    let onManual: () -> Void

    var body: some View {
        HStack(spacing: DS.Space.s) {
            Image(systemName: "key.horizontal")
                .foregroundStyle(.orange)
            Text("Pair a device to accept incoming Studio hand-offs automatically.")
                .font(.caption)
                .foregroundStyle(.secondary)
            Button("Pair…", action: onPair)
                .buttonStyle(.link)
                .font(.caption.weight(.semibold))
            Button("Manual PIN…", action: onManual)
                .buttonStyle(.link)
                .font(.caption)
        }
        .padding(.horizontal, DS.Space.m)
        .padding(.vertical, 6)
        .floatingSurface(cornerRadius: 999)
    }
}

// MARK: - Manual IP & PIN Popover

private struct StudioManualPopover: View {
    @Bindable var model: StudioModel
    let localPinShort: String
    let localPinFull: String
    let onDone: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: DS.Space.m) {
            HStack {
                Label("Manual Connection", systemImage: "network")
                    .font(.headline)
                Spacer()
                Button("Done", action: onDone)
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)
            }

            VStack(alignment: .leading, spacing: DS.Space.xs) {
                Text("Destination IPv4:port")
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.secondary)
                HStack(spacing: DS.Space.xs) {
                    TextField("192.168.1.24:47110", text: $model.manualAddr)
                        .textFieldStyle(.roundedBorder)
                        .font(.body.monospaced())
                    Button("Use") {
                        model.applyManualTarget()
                    }
                    .disabled(!HandoffValidation.isValidReceiverAddr(model.manualAddr.trimmingCharacters(in: .whitespacesAndNewlines)))
                }
            }

            Toggle(isOn: $model.usePairedTrust) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("Use paired Keychain trust")
                        .font(.callout)
                    Text("Disable to supply a manual 64-hex peer fingerprint.")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }
            .toggleStyle(.switch)
            .controlSize(.small)

            if !model.usePairedTrust {
                VStack(alignment: .leading, spacing: DS.Space.xs) {
                    Text("Peer Certificate PIN (64 lowercase hex)")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(.secondary)
                    TextField("64-hex SHA-256 fingerprint", text: $model.manualPin)
                        .textFieldStyle(.roundedBorder)
                        .font(.caption.monospaced())
                }
            }

            Divider()

            VStack(alignment: .leading, spacing: DS.Space.xs) {
                Text("This Mac Studio Listener")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
                HStack {
                    Text(model.listenDisplayAddr.isEmpty ? "Starting…" : model.listenDisplayAddr)
                        .font(.callout.monospaced())
                        .textSelection(.enabled)
                    Spacer()
                    if !model.listenDisplayAddr.isEmpty {
                        Button("Copy") { copy(model.listenDisplayAddr) }
                            .controlSize(.small)
                    }
                }
                HStack {
                    Text("Pin \(localPinShort)")
                        .font(.caption.monospaced())
                        .foregroundStyle(.secondary)
                    Spacer()
                    if !localPinFull.isEmpty {
                        Button("Copy Full Pin") { copy(localPinFull) }
                            .controlSize(.small)
                    }
                }
            }
        }
        .padding(DS.Space.l)
        .frame(width: 340)
    }

    private func copy(_ s: String) {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(s, forType: .string)
    }
}

// MARK: - Technical Details & Evidence Sheet

private struct StudioDetailsSheet: View {
    let model: StudioModel
    let localPinShort: String
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Label("Studio Technical Details", systemImage: "checkmark.seal")
                    .font(.headline)
                Spacer()
                Button("Done") { dismiss() }
                    .keyboardShortcut(.cancelAction)
            }
            .padding(DS.Space.l)

            Divider()

            ScrollView {
                VStack(alignment: .leading, spacing: DS.Space.l) {
                    CardSection("Engine & Listener", systemImage: "cpu") {
                        DetailRow(label: "Wire protocol", value: StudioDescriptor.marker, monospaced: true)
                        DetailRow(label: "Adapter", value: "org.carryon.editor (L3/L4)", monospaced: true)
                        DetailRow(label: "Authority state", value: model.authority.pillTitle)
                        DetailRow(label: "Listener", value: model.listenDisplayAddr.isEmpty ? model.listenerStatus : model.listenDisplayAddr, monospaced: true)
                        DetailRow(label: "This Mac pin", value: localPinShort, monospaced: true)
                        DetailRow(label: "Document ID", value: model.document.id, monospaced: true)
                        DetailRow(label: "Revision", value: "\(model.document.revision) (\(model.document.strokes.count) strokes)", monospaced: true)
                    }

                    if let r = model.lastReceipt {
                        CardSection("Latest Transfer Receipt", systemImage: "arrow.left.arrow.right") {
                            HStack(spacing: DS.Space.s) {
                                StatusPill(text: r.direction.rawValue, tone: .info)
                                StatusPill(
                                    text: "Evidence: \(r.evidenceLabel)",
                                    systemImage: r.evidenceClass == "physical" ? "wifi" : "flask",
                                    tone: r.evidenceClass == "physical" ? .success : .warning
                                )
                                StatusPill(
                                    text: r.verifyOK ? "SHA-256 Verified" : "Verify Failed",
                                    systemImage: r.verifyOK ? "checkmark" : "xmark",
                                    tone: r.verifyOK ? .success : .danger
                                )
                            }
                            DetailRow(label: "Peer", value: r.peerName)
                            DetailRow(label: "Elapsed", value: CarryFormat.milliseconds(r.elapsedMS), monospaced: true)
                            DetailRow(label: "Wire bytes", value: "sent \(CarryFormat.bytes(r.bytesSent)) · recv \(CarryFormat.bytes(r.bytesRecv))", monospaced: true)
                            DetailRow(label: "Document SHA-256", value: r.docHash, monospaced: true)
                            DetailRow(label: "Session / Cut", value: "\(r.sessionID) · cut #\(r.cutNumber)", monospaced: true)
                            if let epoch = r.newEpoch {
                                DetailRow(label: "L4 Epoch", value: "\(epoch)", monospaced: true)
                            }
                            DetailRow(label: "may_mutate after", value: r.mayMutateAfter ? "true (active writer)" : "false (read-only replica)", monospaced: true)
                            DetailRow(label: "Verify report", value: r.verifyMessage)
                        }
                    } else {
                        Card {
                            EmptyStateView(
                                "No transfers yet",
                                message: "Sketch on the canvas and click Continue on a nearby device, or run Try Local Hand-Off (LOCAL).",
                                systemImage: "arrow.up.forward.app"
                            )
                        }
                    }

                    if model.receiptHistory.count > 1 {
                        CardSection("Transfer History", systemImage: "clock") {
                            VStack(alignment: .leading, spacing: DS.Space.xs) {
                                ForEach(model.receiptHistory) { item in
                                    HStack {
                                        Text(item.toastHeadline)
                                            .font(.caption.monospaced())
                                            .lineLimit(1)
                                        Spacer()
                                        StatusPill(text: item.evidenceLabel, tone: item.evidenceClass == "physical" ? .info : .warning)
                                    }
                                    if item.id != model.receiptHistory.last?.id {
                                        Divider()
                                    }
                                }
                            }
                        }
                    }

                    Text("DISCLOSURE (§2/§30): Local loopback runs are LOCAL evidence on one machine; non-loopback LAN hand-offs are PHYSICAL cross-device evidence over TLS 1.3. Neither claims a supported platform until §30 passes on real hardware.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                .padding(DS.Space.l)
            }
        }
        .frame(width: 580, height: 540)
    }
}

// MARK: - Tactile Horizontal Shake Effect (Read-Only Feedback)

private struct ShakeEffect: GeometryEffect {
    var shakes: CGFloat
    var amplitude: CGFloat = 6.5

    var animatableData: CGFloat {
        get { shakes }
        set { shakes = newValue }
    }

    func effectValue(size: CGSize) -> ProjectionTransform {
        let offset = amplitude * sin(shakes * .pi * 2)
        return ProjectionTransform(CGAffineTransform(translationX: offset, y: 0))
    }
}
