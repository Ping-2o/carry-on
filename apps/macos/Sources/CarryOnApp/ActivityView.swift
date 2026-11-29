/*
 * ActivityView.swift — "History" tab: clean, human-readable timeline of
 * completed Studio hand-offs and sent files.
 *
 * Zero raw state-machine jargon or developer legends.
 */

import CarryOnKit
import SwiftUI

struct ActivityView: View {
    @Environment(AppState.self) private var app
    @State private var filter: Filter = .all
    @State private var query = ""

    enum Filter: String, CaseIterable, Identifiable {
        case all = "All"
        case studio = "Studio"
        case files = "Files"
        var id: String { rawValue }
    }

    private func matches(_ item: RelayHistoryItem) -> Bool {
        let byFilter: Bool
        switch filter {
        case .all: byFilter = true
        case .studio: byFilter = item.category == .studio
        case .files: byFilter = item.category == .file
        }
        guard byFilter else { return false }
        guard !query.isEmpty else { return true }
        return item.title.localizedCaseInsensitiveContains(query)
            || item.subtitle.localizedCaseInsensitiveContains(query)
    }

    var body: some View {
        let all = app.historyItems
        let items = all.filter(matches)

        PageScroll {
            PageHeader(
                "History",
                subtitle: "Canvases and files you've passed between devices.",
                systemImage: "clock"
            ) {
                Picker("Filter", selection: $filter) {
                    ForEach(Filter.allCases) { f in
                        Text(f.rawValue).tag(f)
                    }
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .frame(width: 240)
            }

            Card(padding: DS.Space.m) {
                if items.isEmpty {
                    EmptyStateView(
                        all.isEmpty ? "Your relay log is quiet" : "No matching relays",
                        message: all.isEmpty
                            ? "Canvases and files you hand off between your Mac and phone will appear here."
                            : "Try a different filter or search phrase.",
                        systemImage: all.isEmpty ? "clock" : "magnifyingglass"
                    ) {
                        if all.isEmpty {
                            Button {
                                app.pane = .studio
                            } label: {
                                Label("Open Studio", systemImage: "scribble.variable")
                            }
                            .primaryActionStyle()
                        }
                    }
                } else {
                    VStack(spacing: 0) {
                        ForEach(items) { item in
                            HistoryRow(item: item)
                                .padding(.horizontal, DS.Space.s)
                            if item.id != items.last?.id {
                                Divider().padding(.leading, 56)
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("History")
        .searchable(text: $query, placement: .toolbar, prompt: "Search history")
    }
}

private struct HistoryRow: View {
    let item: RelayHistoryItem

    var body: some View {
        HStack(spacing: DS.Space.m) {
            Image(systemName: item.iconSymbol)
                .font(.system(size: 16, weight: .medium))
                .foregroundStyle(item.category == .studio ? DS.brand : DS.inkPrimary)
                .frame(width: 38, height: 38)
                .background(
                    item.category == .studio ? DS.brand.opacity(0.11) : DS.secondarySurface,
                    in: RoundedRectangle(cornerRadius: DS.Radius.chip, style: .continuous)
                )

            VStack(alignment: .leading, spacing: 2) {
                Text(item.title)
                    .font(.body.weight(.medium))
                    .foregroundStyle(DS.inkPrimary)
                    .lineLimit(1)
                Text(item.subtitle)
                    .font(.caption)
                    .foregroundStyle(DS.inkSecondary)
                    .lineLimit(1)
            }

            Spacer(minLength: DS.Space.s)

            VStack(alignment: .trailing, spacing: 3) {
                StatusPill(
                    text: item.outcome.label,
                    systemImage: item.outcome.symbol,
                    tone: item.outcome.tone
                )
                if let when = item.when {
                    Text(when, format: .relative(presentation: .named))
                        .font(.caption2)
                        .foregroundStyle(DS.inkSecondary)
                }
            }
        }
        .padding(.vertical, DS.Space.s)
        .accessibilityElement(children: .combine)
    }
}
