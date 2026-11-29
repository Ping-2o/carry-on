/*
 * StudioView.swift — "The Relay Studio" for macOS.
 *
 * Archival warm-white 4:3 drafting paper (#FFFDF9 + #E6E2D8 dot grid) floating
 * over a warm alabaster/obsidian surround, anchored by a macOS 26 Liquid Glass
 * tool dock and one-click Relay Vermilion continuation to a nearby device.
 *
 * Backed 100% by the real Carry-On engine (`StudioEngine.swift`).
 */

import AppKit
import CarryOnKit
import SwiftUI

struct StudioView: View {
    @Environment(AppState.self) private var app
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var showManualPopover = false
    @State private var showDetailsPopover = false
    @State private var blockedDragNotified = false

    var body: some View {
        let model = app.studio
        let peers = model.nonSelfNearbyPeers(from: app.nearbyDevices)

        VStack(spacing: 0) {
            studioHeader(model: model, peers: peers)

            Rectangle()
                .fill(DS.hairline)
                .frame(height: 1)

            ZStack {
                studioArtboard(model: model)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .padding(.horizontal, DS.Space.xxl)
                    .padding(.top, DS.Space.l)
                    .padding(.bottom, DS.Space.xl + 10)

                // Floating macOS 26 Liquid Glass dock hovering over the drafting desk & artboard
                VStack {
                    Spacer(minLength: 0)
                    studioDock(model: model)
                        .padding(.horizontal, DS.Space.xl)
                        .padding(.bottom, DS.Space.l)
                }

                // Transient top floating feedback pills
                VStack(spacing: DS.Space.s) {
                    if let toast = model.toastReceipt {
                        StudioToastPill(
                            receipt: toast,
                            onInspect: { showDetailsPopover = true },
                            onDismiss: {
                                withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                                    model.dismissToast()
                                }
                            }
                        )
                        .transition(reduceMotion ? .opacity : .move(edge: .top).combined(with: .opacity))
                    } else if let error = model.lastError {
                        StudioErrorPill(message: error) {
                            withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                                model.lastError = nil
                            }
                        }
                        .transition(reduceMotion ? .opacity : .move(edge: .top).combined(with: .opacity))
                    } else if model.needsPairingNotice && !UIFixtures.isActive && model.isListening {
                        StudioPairingHintPill(
                            onPair: { app.openPairing() },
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
        .background(DS.surround.ignoresSafeArea().extendsUnderSidebar())
        .navigationTitle("Studio")
        .onAppear {
            model.activateStudio()
            model.syncSelectedPeer(from: app.nearbyDevices)
        }
        .onDisappear {
            model.saveStateNow()
        }
        .onChange(of: app.nearbyDevices) { _, newPeers in
            model.syncSelectedPeer(from: newPeers)
        }
        .onChange(of: app.topology.records) { _, _ in
            model.syncTrustSnapshot()
        }
        .onChange(of: model.document.title) { _, _ in
            model.scheduleSave()
        }
        .onChange(of: model.document.note) { _, _ in
            model.scheduleSave()
        }
    }

    // MARK: - Top Studio Header

    @ViewBuilder
    private func studioHeader(model: StudioModel, peers: [DeviceItem]) -> some View {
        @Bindable var bindableModel = model
        HStack(spacing: DS.Space.m) {
            HStack(spacing: DS.Space.s) {
                TextField("Untitled Canvas", text: $bindableModel.document.title)
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(DS.inkPrimary)
                    .textFieldStyle(.plain)
                    .disabled(!model.authority.canEdit)
                    .frame(minWidth: 130, idealWidth: 200, maxWidth: 280)
                    .help(model.authority.canEdit ? "Rename this canvas" : "Editing is currently active on another device")

                Text("v\(model.document.revision)")
                    .font(.caption.monospacedDigit().weight(.medium))
                    .foregroundStyle(DS.inkSecondary)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(DS.secondarySurface, in: Capsule())
                    .contentTransition(reduceMotion ? .identity : .numericText())
            }

            authorityPill(model.authority)
                .animation(carryonSpring(reduceMotion: reduceMotion), value: model.authority)

            Spacer(minLength: DS.Space.s)

            LiquidGlassCluster(spacing: 8) {
                HStack(spacing: DS.Space.s) {
                    peerPickerPill(model: model, peers: peers)
                        .popover(isPresented: $showManualPopover, arrowEdge: .bottom) {
                            StudioManualPopover(
                                model: model,
                                localPinShort: app.localPinShort,
                                localPinFull: app.topology.localPin,
                                onDone: { showManualPopover = false }
                            )
                        }

                    overflowMenu(model: model)
                        .popover(isPresented: $showDetailsPopover, arrowEdge: .bottom) {
                            StudioTransferDetailsPopover(model: model)
                        }
                }
            }
        }
        .padding(.horizontal, DS.Space.xl)
        .padding(.vertical, DS.Space.m)
    }

    private func authorityPill(_ authority: StudioAuthority) -> some View {
        HStack(spacing: 6) {
            if case .transferring = authority {
                ProgressView()
                    .controlSize(.mini)
            } else {
                Image(systemName: authority.pillSymbol)
                    .font(.caption.weight(.medium))
            }
            Text(authority.pillTitle)
                .font(.caption.weight(.semibold))
                .lineLimit(1)
        }
        .foregroundStyle(authority.pillTone.color)
        .padding(.horizontal, 10)
        .padding(.vertical, 5)
        .background(authority.pillTone.color.opacity(0.12), in: Capsule())
        .overlay(
            Capsule()
                .strokeBorder(authority.pillTone.color.opacity(0.22), lineWidth: 0.75)
        )
        .accessibilityElement(children: .combine)
    }

    private func peerPickerPill(model: StudioModel, peers: [DeviceItem]) -> some View {
        let hasPeer = model.hasReachableTarget
        let activePeer = peers.first(where: { $0.address == model.effectiveTargetAddress })
        let iconName = activePeer?.symbol ?? (hasPeer ? "network" : "antenna.radiowaves.left.and.right")

        return Menu {
            if peers.isEmpty {
                Text("Looking for nearby devices…")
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
                Label("Connect by IP & PIN…", systemImage: "keyboard")
            }

            Button {
                app.openPairing()
            } label: {
                Label("Pair a Device…", systemImage: "qrcode")
            }

            if model.isListening && !model.listenDisplayAddr.isEmpty {
                Divider()
                Button {
                    copyToPasteboard(model.listenDisplayAddr)
                } label: {
                    Label("Copy This Mac Address", systemImage: "doc.on.doc")
                }
            }
        } label: {
            HStack(spacing: 7) {
                Circle()
                    .fill(hasPeer ? DS.emerald : DS.inkSecondary.opacity(0.45))
                    .frame(width: 7, height: 7)
                Image(systemName: iconName)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(DS.inkSecondary)
                Text(hasPeer ? model.effectiveTargetName : "No device nearby")
                    .font(.callout.weight(.medium))
                    .foregroundStyle(hasPeer ? DS.inkPrimary : DS.inkSecondary)
                    .lineLimit(1)
                Image(systemName: "chevron.down")
                    .font(.system(size: 9, weight: .semibold))
                    .foregroundStyle(DS.inkSecondary)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .liquidGlassPill(interactive: true)
        }
        .menuStyle(.borderlessButton)
        .menuIndicator(.hidden)
        .fixedSize()
        .help("Choose a device to continue on")
    }

    private func overflowMenu(model: StudioModel) -> some View {
        Menu {
            Button {
                showManualPopover = true
            } label: {
                Label("Connect by IP & PIN…", systemImage: "network")
            }

            Button {
                Task { await model.runLocalLoopbackHandoff() }
            } label: {
                Label("Local Preview", systemImage: "arrow.triangle.2.circlepath")
            }
            .disabled(model.isTransferring || UIFixtures.isActive)

            Divider()

            if !model.authority.canEdit {
                Button {
                    withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                        model.takeBackAsNewSession()
                    }
                } label: {
                    Label("Resume Editing Here", systemImage: "lock.open")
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
                showDetailsPopover = true
            } label: {
                Label("Transfer Details…", systemImage: "info.circle")
            }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(DS.inkPrimary)
                .frame(width: 30, height: 30)
                .liquidGlassPill(interactive: true)
        }
        .menuStyle(.borderlessButton)
        .menuIndicator(.hidden)
        .fixedSize()
        .help("More Studio options")
    }

    // MARK: - Centerpiece 4:3 Archival Paper Artboard

    @ViewBuilder
    private func studioArtboard(model: StudioModel) -> some View {
        @Bindable var bindableModel = model
        GeometryReader { outer in
            let availW = max(320, outer.size.width)
            let availH = max(240, outer.size.height)
            let ratio: CGFloat = 4.0 / 3.0
            let artW = min(availW, availH * ratio)
            let artH = artW / ratio
            let isDefaultPaper = model.document.bg.caseInsensitiveCompare("#FFFFFF") == .orderedSame
                || model.document.bg.caseInsensitiveCompare("#FFFDF9") == .orderedSame
            let paperBG = isDefaultPaper ? DS.studioPaper : Color(studioHex: model.document.bg)
            let paperInk = Color(red: 20.0 / 255.0, green: 20.0 / 255.0, blue: 19.0 / 255.0)

            VStack(spacing: 0) {
                // Archival top note strip
                HStack(spacing: DS.Space.s) {
                    Image(systemName: "note.text")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(paperInk.opacity(0.42))
                    TextField("Add a note…", text: $bindableModel.document.note)
                        .font(.callout)
                        .foregroundStyle(paperInk)
                        .textFieldStyle(.plain)
                        .disabled(!model.authority.canEdit)
                    Spacer(minLength: DS.Space.s)
                    Text("\(model.document.strokes.count) \(model.document.strokes.count == 1 ? "stroke" : "strokes")")
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(paperInk.opacity(0.38))
                }
                .padding(.horizontal, DS.Space.l)
                .frame(height: 38)
                .background(Color(red: 0.90, green: 0.88, blue: 0.84).opacity(0.22))
                .overlay(alignment: .bottom) {
                    Rectangle()
                        .fill(DS.studioDotGrid.opacity(0.85))
                        .frame(height: 1)
                }

                // Drawing surface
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
                            VStack(spacing: 8) {
                                Image(systemName: "scribble.variable")
                                    .font(.system(size: 28, weight: .light))
                                    .foregroundStyle(paperInk.opacity(0.18))
                                Text("Start sketching, then continue on your phone")
                                    .font(.callout)
                                    .foregroundStyle(paperInk.opacity(0.32))
                            }
                            .allowsHitTesting(false)
                        }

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
            .clipShape(RoundedRectangle(cornerRadius: DS.Radius.hero, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: DS.Radius.hero, style: .continuous)
                    .strokeBorder(
                        model.authority.canEdit ? DS.hairline : DS.amber.opacity(0.55),
                        lineWidth: model.authority.canEdit ? 1 : 1.75
                    )
            )
            .shadow(color: .black.opacity(0.11), radius: 28, y: 12)
            .shadow(color: .black.opacity(0.04), radius: 4, y: 1)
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
        let dotRadius: CGFloat = 1.2
        var y: CGFloat = spacing
        while y < size.height {
            var x: CGFloat = spacing
            while x < size.width {
                let rect = CGRect(x: x - dotRadius, y: y - dotRadius, width: dotRadius * 2, height: dotRadius * 2)
                context.fill(Path(ellipseIn: rect), with: .color(DS.studioDotGrid))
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

    // MARK: - Bottom Floating Liquid Glass Dock

    private func studioDock(model: StudioModel) -> some View {
        let canEdit = model.authority.canEdit
        let activeBrush = StudioBrushSize.closest(to: model.document.tool.width)

        return LiquidGlassCluster(spacing: 12) {
            HStack(spacing: DS.Space.m) {
                // Tool capsule
                HStack(spacing: DS.Space.m) {
                    // 1. Studio ink swatches
                    HStack(spacing: 6) {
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
                                        .frame(width: 20, height: 20)
                                        .shadow(color: swatch.color.opacity(0.28), radius: isSelected ? 4 : 1, y: 1)
                                    if isSelected {
                                        Circle()
                                            .strokeBorder(.white, lineWidth: 2)
                                            .frame(width: 16, height: 16)
                                        Circle()
                                            .strokeBorder(swatch.color, lineWidth: 2)
                                            .frame(width: 26, height: 26)
                                    }
                                }
                                .frame(width: 28, height: 28)
                                .scaleEffect(isSelected ? 1.06 : 1.0)
                            }
                            .buttonStyle(TactilePressButtonStyle())
                            .disabled(!canEdit)
                            .opacity(canEdit ? 1.0 : 0.42)
                            .help(swatch.name)
                            .accessibilityLabel("\(swatch.name) color")
                        }
                    }

                    dockDivider

                    // 2. Pen / Highlighter / Eraser
                    HStack(spacing: 4) {
                        ForEach(CanvasToolKind.allCases) { kind in
                            let active = model.document.tool.kind == kind
                            Button {
                                withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                                    model.selectTool(kind)
                                }
                            } label: {
                                Image(systemName: kind.symbol)
                                    .font(.system(size: 13.5, weight: .medium))
                                    .foregroundStyle(active ? DS.brand : DS.inkPrimary)
                                    .frame(width: 30, height: 30)
                                    .background(
                                        active ? DS.brand.opacity(0.14) : Color.clear,
                                        in: RoundedRectangle(cornerRadius: DS.Radius.chip, style: .continuous)
                                    )
                            }
                            .buttonStyle(TactilePressButtonStyle())
                            .disabled(!canEdit)
                            .opacity(canEdit ? 1.0 : 0.42)
                            .help(kind.title)
                            .accessibilityLabel(kind.title)
                        }
                    }

                    dockDivider

                    // 3. Brush sizes (S / M / L)
                    HStack(spacing: 4) {
                        ForEach(StudioBrushSize.allCases) { size in
                            let active = activeBrush == size
                            Button {
                                withAnimation(carryonSpring(reduceMotion: reduceMotion)) {
                                    model.selectBrushSize(size)
                                }
                            } label: {
                                Circle()
                                    .fill(active ? DS.inkPrimary : DS.inkSecondary.opacity(0.55))
                                    .frame(width: size.dotDiameter, height: size.dotDiameter)
                                    .frame(width: 26, height: 26)
                                    .background(
                                        active ? DS.inkPrimary.opacity(0.09) : Color.clear,
                                        in: Circle()
                                    )
                            }
                            .buttonStyle(TactilePressButtonStyle())
                            .disabled(!canEdit)
                            .opacity(canEdit ? 1.0 : 0.42)
                            .help("Brush size \(size.label)")
                            .accessibilityLabel("Brush size \(size.label)")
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
                                .foregroundStyle(DS.inkPrimary)
                                .frame(width: 30, height: 30)
                        }
                        .buttonStyle(TactilePressButtonStyle())
                        .disabled(!model.canUndo)
                        .opacity(model.canUndo ? 1.0 : 0.32)
                        .keyboardShortcut("z", modifiers: .command)
                        .help("Undo (⌘Z)")

                        Button {
                            model.clearCanvas()
                        } label: {
                            Image(systemName: "trash")
                                .font(.system(size: 13.5, weight: .medium))
                                .foregroundStyle(DS.inkPrimary)
                                .frame(width: 30, height: 30)
                        }
                        .buttonStyle(TactilePressButtonStyle())
                        .disabled(!model.canClear)
                        .opacity(model.canClear ? 1.0 : 0.32)
                        .help("Clear strokes")
                    }
                }
                .padding(.horizontal, DS.Space.l)
                .padding(.vertical, 8)
                .liquidGlassPill(interactive: true)

                // 5. Primary Continuity CTA
                primaryDockCTA(model: model)
            }
        }
    }

    @ViewBuilder
    private func primaryDockCTA(model: StudioModel) -> some View {
        switch model.authority {
        case .activeWriter:
            if model.hasReachableTarget {
                Button {
                    Task { await model.continueOnPeer() }
                } label: {
                    Label("Continue on \(model.effectiveTargetName)", systemImage: "arrow.up.forward")
                        .font(.callout.weight(.semibold))
                        .padding(.horizontal, 4)
                }
                .controlSize(.large)
                .primaryActionStyle()
                .keyboardShortcut(.return, modifiers: .command)
                .disabled(model.isTransferring || UIFixtures.isActive)
                .help("Continue this canvas on \(model.effectiveTargetName) (⌘↩)")
            } else {
                Button {
                    showManualPopover = true
                } label: {
                    Label("Connect Device…", systemImage: "antenna.radiowaves.left.and.right")
                        .font(.callout.weight(.medium))
                        .padding(.horizontal, 4)
                }
                .controlSize(.large)
                .secondaryActionStyle()
                .help("Pick a nearby device or connect by IP")
            }

        case .transferring(let peer):
            HStack(spacing: DS.Space.s) {
                ProgressView()
                    .controlSize(.small)
                Text("Sending to \(peer)…")
                    .font(.callout.weight(.semibold))
            }
            .foregroundStyle(DS.brand)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .liquidGlassPill()

        case .readOnly(let peer):
            HStack(spacing: DS.Space.s) {
                Image(systemName: "antenna.radiowaves.left.and.right")
                    .font(.callout.weight(.medium))
                    .symbolEffect(.pulse, options: .repeating, isActive: !reduceMotion)
                Text("Waiting for \(peer)…")
                    .font(.callout.weight(.semibold))
            }
            .foregroundStyle(DS.amber)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .liquidGlassPill()
        }
    }

    private var dockDivider: some View {
        Rectangle()
            .fill(DS.hairline)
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
                .font(.body.weight(.medium))
                .foregroundStyle(DS.amber)
                .frame(width: 34, height: 34)
                .background(DS.amber.opacity(0.14), in: Circle())

            VStack(alignment: .leading, spacing: 2) {
                Text("Editing on \(peerName)")
                    .font(.callout.weight(.semibold))
                    .foregroundStyle(DS.inkPrimary)
                Text("Waiting for \(peerName) to send it back, or resume editing here.")
                    .font(.caption)
                    .foregroundStyle(DS.inkSecondary)
            }

            Spacer(minLength: DS.Space.s)

            Button("Resume Here", action: onTakeBack)
                .secondaryActionStyle()
                .controlSize(.small)
                .help("Start editing a fresh copy on this Mac")
        }
        .padding(.horizontal, DS.Space.l)
        .padding(.vertical, DS.Space.m)
        .liquidGlassSurface(cornerRadius: DS.Radius.card)
        .frame(maxWidth: 520)
    }
}

// MARK: - Transient Toasts & Notices

private struct StudioToastPill: View {
    let receipt: StudioTransferReceipt
    let onInspect: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: DS.Space.s) {
            Button(action: onInspect) {
                HStack(spacing: DS.Space.s) {
                    Image(systemName: receipt.verifyOK ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                        .font(.callout.weight(.medium))
                        .foregroundStyle(receipt.verifyOK ? DS.emerald : DS.amber)
                    Text(receipt.toastHeadline)
                        .font(.callout.weight(.medium))
                        .foregroundStyle(DS.inkPrimary)
                        .lineLimit(1)
                    Text("Details")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(DS.brand)
                }
            }
            .buttonStyle(.plain)

            Button(action: onDismiss) {
                Image(systemName: "xmark")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(DS.inkSecondary)
            }
            .buttonStyle(.plain)
            .help("Dismiss")
        }
        .padding(.horizontal, DS.Space.l)
        .padding(.vertical, 9)
        .liquidGlassPill(interactive: true)
    }
}

private struct StudioErrorPill: View {
    let message: String
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: DS.Space.s) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundStyle(DS.crimson)
            Text(message)
                .font(.callout)
                .foregroundStyle(DS.inkPrimary)
                .lineLimit(2)
            Button(action: onDismiss) {
                Image(systemName: "xmark")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(DS.inkSecondary)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, DS.Space.l)
        .padding(.vertical, 9)
        .liquidGlassSurface(cornerRadius: DS.Radius.card)
        .overlay(
            RoundedRectangle(cornerRadius: DS.Radius.card, style: .continuous)
                .strokeBorder(DS.crimson.opacity(0.32), lineWidth: 1)
        )
        .frame(maxWidth: 600)
    }
}

private struct StudioPairingHintPill: View {
    let onPair: () -> Void
    let onManual: () -> Void

    var body: some View {
        HStack(spacing: DS.Space.s) {
            Image(systemName: "qrcode")
                .font(.caption.weight(.medium))
                .foregroundStyle(DS.brand)
            Text("Pair your phone to hand off canvases in one tap.")
                .font(.caption)
                .foregroundStyle(DS.inkSecondary)
            Button("Pair a Device", action: onPair)
                .buttonStyle(.plain)
                .font(.caption.weight(.semibold))
                .foregroundStyle(DS.brand)
            Text("·").foregroundStyle(DS.inkSecondary.opacity(0.5))
            Button("Manual IP", action: onManual)
                .buttonStyle(.plain)
                .font(.caption.weight(.medium))
                .foregroundStyle(DS.inkSecondary)
        }
        .padding(.horizontal, DS.Space.l)
        .padding(.vertical, 8)
        .liquidGlassPill(interactive: true)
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
                Label("Connect Manually", systemImage: "network")
                    .font(.headline.weight(.semibold))
                    .foregroundStyle(DS.inkPrimary)
                Spacer()
                Button("Done", action: onDone)
                    .primaryActionStyle()
                    .controlSize(.small)
            }

            VStack(alignment: .leading, spacing: DS.Space.xs) {
                Text("Device address (IP:port)")
                    .font(.caption.weight(.medium))
                    .foregroundStyle(DS.inkSecondary)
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
                    Text("Use trusted device list")
                        .font(.callout)
                        .foregroundStyle(DS.inkPrimary)
                    Text("Turn off to enter a peer's 64-character PIN manually.")
                        .font(.caption2)
                        .foregroundStyle(DS.inkSecondary)
                }
            }
            .toggleStyle(.switch)
            .controlSize(.small)

            if !model.usePairedTrust {
                VStack(alignment: .leading, spacing: DS.Space.xs) {
                    Text("Device PIN")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(DS.inkSecondary)
                    TextField("64-character hex fingerprint", text: $model.manualPin)
                        .textFieldStyle(.roundedBorder)
                        .font(.caption.monospaced())
                }
            }

            Divider()

            VStack(alignment: .leading, spacing: DS.Space.xs) {
                Text("This Mac")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(DS.inkSecondary)
                HStack {
                    Text(model.listenDisplayAddr.isEmpty ? "Starting…" : model.listenDisplayAddr)
                        .font(.callout.monospaced())
                        .foregroundStyle(DS.inkPrimary)
                        .textSelection(.enabled)
                    Spacer()
                    if !model.listenDisplayAddr.isEmpty {
                        Button("Copy") { copy(model.listenDisplayAddr) }
                            .controlSize(.small)
                    }
                }
                HStack {
                    Text("PIN \(localPinShort)")
                        .font(.caption.monospaced())
                        .foregroundStyle(DS.inkSecondary)
                    Spacer()
                    if !localPinFull.isEmpty {
                        Button("Copy PIN") { copy(localPinFull) }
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

// MARK: - Clean Transfer Details Popover (Verification on demand)

private struct StudioTransferDetailsPopover: View {
    let model: StudioModel
    @State private var showVerification = false

    var body: some View {
        VStack(alignment: .leading, spacing: DS.Space.m) {
            HStack(spacing: DS.Space.s) {
                Image(systemName: "arrow.left.arrow.right.circle.fill")
                    .font(.title3.weight(.medium))
                    .foregroundStyle(DS.brand)
                Text("Transfer Details")
                    .font(.headline.weight(.semibold))
                    .foregroundStyle(DS.inkPrimary)
                Spacer()
            }

            if let r = model.lastReceipt {
                VStack(alignment: .leading, spacing: DS.Space.s) {
                    HStack(spacing: DS.Space.s) {
                        StatusPill(
                            text: r.verifyOK ? "Verified" : "Unverified",
                            systemImage: r.verifyOK ? "checkmark.shield.fill" : "exclamationmark.triangle.fill",
                            tone: r.verifyOK ? .success : .danger
                        )
                        StatusPill(
                            text: r.transferScopeLabel,
                            systemImage: r.isLocalOnly ? "laptopcomputer" : "wifi",
                            tone: r.isLocalOnly ? .warning : .info
                        )
                    }

                    Divider()

                    DetailRow(label: "Device", value: r.peerName)
                    DetailRow(label: "Direction", value: r.direction.rawValue)
                    DetailRow(label: "Duration", value: CarryFormat.milliseconds(r.elapsedMS), monospaced: true)
                    DetailRow(label: "Transferred", value: CarryFormat.bytes(r.totalBytes), monospaced: true)
                    DetailRow(label: "Canvas status", value: model.authority.pillTitle)

                    DisclosureGroup("Verification fingerprint", isExpanded: $showVerification) {
                        VStack(alignment: .leading, spacing: DS.Space.xs) {
                            DetailRow(label: "SHA-256", value: r.shortHash + "…", monospaced: true)
                            DetailRow(label: "Revision", value: "v\(model.document.revision)", monospaced: true)
                            if r.isLocalOnly {
                                Text("Local Preview runs on this Mac only and does not cross Wi-Fi to another device.")
                                    .font(.caption2)
                                    .foregroundStyle(DS.inkSecondary)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                        }
                        .padding(.top, DS.Space.xs)
                    }
                    .font(.caption.weight(.medium))
                    .foregroundStyle(DS.inkSecondary)
                }
            } else {
                VStack(alignment: .leading, spacing: DS.Space.xs) {
                    Text("No transfers yet")
                        .font(.callout.weight(.semibold))
                        .foregroundStyle(DS.inkPrimary)
                    Text("Sketch on the canvas and click Continue on a nearby device, or try Local Preview.")
                        .font(.caption)
                        .foregroundStyle(DS.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .padding(DS.Space.l)
        .frame(width: 340)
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
