import SwiftUI

struct FillupsView: View {
    @Environment(AppModel.self) private var model
    @State private var search = ""
    @State private var adding = false
    @State private var editing: Fillup?
    @State private var selected: Fillup?
    @State private var filtering = false
    @State private var exporting = false
    @State private var confirmDelete: Fillup?

    private var rows: [Fillup] {
        let all = model.sort.apply(model.snapshot.fillups)
        let query = search.trimmingCharacters(in: .whitespaces)
        guard !query.isEmpty else { return all }
        return all.filter { fill in
            [fill.carName, fill.stationName, fill.filledAt, Fmt.date(fill.filledAt)].contains { $0.localizedCaseInsensitiveContains(query) }
        }
    }

    /// Month sections when sorted by date; one section otherwise.
    private var sections: [(id: String, title: String, rows: [Fillup])] {
        let list = rows
        guard model.sort == .dateDesc || model.sort == .dateAsc else { return [("all", model.sort.title, list)] }
        var result: [(id: String, title: String, rows: [Fillup])] = []
        for fill in list {
            if result.last?.id == fill.month { result[result.count - 1].rows.append(fill) } else { result.append((fill.month, Fmt.month(fill.month), [fill])) }
        }
        return result
    }

    var body: some View {
        @Bindable var model = model
        NavigationStack {
            List {
                if let error = model.error {
                    ErrorBanner(message: error) { Task { await model.refreshAll() } }
                        .listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
                }
                if model.filter.isActive {
                    FilterNotice().listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
                }
                if !model.loadedOnce && model.loading {
                    ForEach(0..<6, id: \.self) { _ in FillupRow.placeholder.shimmer() }
                } else if rows.isEmpty {
                    EmptyState(symbol: search.isEmpty ? "fuelpump" : "magnifyingglass",
                               title: search.isEmpty ? L("No fill-ups in this view") : L("No matches"),
                               message: search.isEmpty ? L("Log a fill-up or adjust your filters.") : L("Try another vehicle, station or date."),
                               action: search.isEmpty ? (title: L("Add fill-up"), run: { adding = true }) : nil)
                        .listRowBackground(Color.clear)
                }
                ForEach(sections, id: \.id) { section in
                    Section {
                        ForEach(section.rows) { fill in
                            Button { selected = fill } label: { FillupRow(fill: fill, alert: model.alerts.contains { $0.fillId == fill.id }) }
                                .buttonStyle(.plain)
                                .swipeActions(edge: .trailing) {
                                    Button(role: .destructive) { confirmDelete = fill } label: { Label(L("Delete"), systemImage: "trash") }
                                    Button { editing = fill } label: { Label(L("Edit"), systemImage: "pencil") }.tint(Theme.sky)
                                }
                                .swipeActions(edge: .leading) {
                                    Button { withMotion(.snappy) { model.carId = fill.carId } } label: { Label(L("Only this vehicle"), systemImage: "car.fill") }.tint(Theme.amber)
                                }
                                .contextMenu {
                                    Button { editing = fill } label: { Label(L("Edit"), systemImage: "pencil") }
                                    Button { withMotion(.snappy) { model.carId = fill.carId } } label: { Label(L("Only this vehicle"), systemImage: "car.fill") }
                                    Button { model.filter.stationId = fill.stationId } label: { Label(L("Only this station"), systemImage: "mappin.and.ellipse") }
                                    Divider()
                                    Button(role: .destructive) { confirmDelete = fill } label: { Label(L("Delete"), systemImage: "trash") }
                                } preview: {
                                    FillupPreview(fill: fill)
                                }
                        }
                    } header: {
                        HStack {
                            Text(section.title)
                            Spacer()
                            if section.id != "all" {
                                Text(Fmt.money(section.rows.reduce(0) { $0 + $1.totalPaid }, model.currency)).monospacedDigit()
                            }
                        }
                    }
                }
            }
            .listStyle(.insetGrouped)
            .animation(.snappy, value: rows.map(\.id))
            .safeAreaInset(edge: .top, spacing: 0) {
                VStack(spacing: 8) {
                    ChipBar(items: Period.presets + (model.period.isCustom ? [model.period] : []), selection: $model.period, title: { $0.title })
                    if model.cars.count > 1 {
                        ChipBar(items: [nil] + model.cars.map { Optional($0.id) }, selection: $model.carId,
                                title: { id in id.flatMap { id in model.cars.first { $0.id == id }?.name } ?? L("All vehicles") })
                    }
                }
                .padding(.vertical, 8)
                .background(.bar)
            }
            .searchable(text: $search, prompt: L("Vehicle, station or date"))
            .navigationTitle(L("Fill-ups"))
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Menu {
                        Picker(L("Sort by"), selection: $model.sort) {
                            ForEach(FillupSort.allCases) { Label($0.title, systemImage: $0.symbol).tag($0) }
                        }
                    } label: { Image(systemName: "arrow.up.arrow.down.circle") }
                        .accessibilityLabel(L("Sort by"))
                    Button { filtering = true } label: {
                        Image(systemName: model.filter.isActive ? "line.3.horizontal.decrease.circle.fill" : "line.3.horizontal.decrease.circle")
                            .overlay(alignment: .topTrailing) {
                                if model.filter.isActive {
                                    Text("\(model.filter.count)").font(.system(size: 10, weight: .bold)).foregroundStyle(.white)
                                        .padding(4).background(Theme.flame, in: Circle()).offset(x: 8, y: -8)
                                        .transition(.scale.combined(with: .opacity))
                                }
                            }
                            .animation(.spring(response: 0.35, dampingFraction: 0.6), value: model.filter.count)
                    }
                    .accessibilityLabel(L("Filters"))
                    .accessibilityIdentifier("filters-button")
                    Button { exporting = true } label: { Image(systemName: "square.and.arrow.up") }
                        .accessibilityLabel(L("Export"))
                        .accessibilityIdentifier("export-button")
                }
            }
            .refreshable { await model.refreshAll() }
            .overlay(alignment: .bottomTrailing) { FloatingAddButton(label: L("Add fill-up")) { adding = true } }
            .sheet(isPresented: $adding) { FillupEditor(fill: nil) }
            .sheet(item: $editing) { fill in FillupEditor(fill: fill) }
            .sheet(item: $selected) { fill in FillupDetail(fill: fill) }
            .sheet(isPresented: $filtering) { FilterSheet() }
            .sheet(isPresented: $exporting) { ExportSheet() }
            .confirmationDialog(L("Delete this fill-up?"), isPresented: Binding(get: { confirmDelete != nil }, set: { if !$0 { confirmDelete = nil } }),
                                titleVisibility: .visible, presenting: confirmDelete) { fill in
                Button(L("Delete fill-up"), role: .destructive) {
                    Task {
                        do { try await model.deleteFill(fill) } catch { Haptics.error(); model.show(.error(error.localizedDescription)) }
                    }
                }
                Button(L("Cancel"), role: .cancel) {}
            } message: { _ in
                Text(L("This permanently deletes the fill-up and recalculates your statistics. This cannot be undone."))
            }
        }
    }
}

extension Period {
    var isCustom: Bool { if case .custom = self { return true }; return false }
}

/// One fill-up in a list.
struct FillupRow: View {
    @Environment(AppModel.self) private var model
    var fill: Fillup
    var alert = false

    static var placeholder: some View {
        HStack(spacing: 12) {
            Circle().frame(width: 38, height: 38)
            VStack(alignment: .leading) { Text("Vehicle name"); Text("Station · date").font(.caption) }
            Spacer()
            Text("00.00 L")
        }
        .redacted(reason: .placeholder)
    }

    var tint: Color {
        let index = model.cars.firstIndex { $0.id == fill.carId } ?? 0
        return Theme.palette[index % Theme.palette.count]
    }

    var body: some View {
        let units = model.units
        HStack(spacing: 12) {
            Image(systemName: model.cars.first { $0.id == fill.carId }?.symbol ?? "car.fill")
                .font(.subheadline.weight(.bold)).foregroundStyle(.white)
                .frame(width: 38, height: 38)
                .background(tint.gradient, in: Circle())
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(fill.carName).font(.subheadline.weight(.semibold)).lineLimit(1)
                    if alert { Image(systemName: "bell.badge.fill").font(.caption2).foregroundStyle(Theme.violet).symbolEffect(.pulse) }
                    if fill.estimated { Image(systemName: "wand.and.stars").font(.caption2).foregroundStyle(.secondary) }
                    if fill.gifted { Image(systemName: "gift.fill").font(.caption2).foregroundStyle(.pink) }
                }
                Text(fill.stationName + " · " + Fmt.date(fill.filledAt, style: .medium)).font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 3) {
                Text(Fmt.money(fill.totalPaid, model.currency)).font(.subheadline.weight(.semibold)).monospacedDigit()
                HStack(spacing: 6) {
                    Text(Fmt.with(units.volume(fill.liters), units.volumeLabel))
                    if let economy = units.economy(fill.economy) {
                        Text(Fmt.number(economy, digits: 1)).foregroundStyle(economyTint(fill.economy))
                    }
                }
                .font(.caption).foregroundStyle(.secondary).monospacedDigit()
            }
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("fillup-\(fill.id)")
    }

    private func economyTint(_ value: Double?) -> Color {
        guard let value, let average = model.snapshot.statistics.avgConsumption, average > 0 else { return .secondary }
        if value < average * 0.95 { return .green }
        if value > average * 1.1 { return .orange }
        return .secondary
    }
}

struct FillupPreview: View {
    @Environment(AppModel.self) private var model
    var fill: Fillup

    var body: some View {
        let u = model.units
        VStack(alignment: .leading, spacing: 10) {
            Text(fill.carName).font(.headline)
            Text(fill.stationName + " · " + Fmt.date(fill.filledAt, style: .long)).font(.subheadline).foregroundStyle(.secondary)
            Divider()
            Grid(alignment: .leading, horizontalSpacing: 16, verticalSpacing: 6) {
                GridRow { Text(L("Fuel added")).foregroundStyle(.secondary); Text(Fmt.with(u.volume(fill.liters), u.volumeLabel)) }
                GridRow { Text(L("Price")).foregroundStyle(.secondary); Text(Fmt.with(u.price(fill.pricePerLiter), model.currency + "/" + u.priceLabel, digits: 3)) }
                GridRow { Text(L("Total paid")).foregroundStyle(.secondary); Text(Fmt.money(fill.totalPaid, model.currency)) }
                GridRow { Text(L("Economy")).foregroundStyle(.secondary); Text(Fmt.with(u.economy(fill.economy), u.economyLabel)) }
            }
            .font(.subheadline)
        }
        .padding(20)
        .frame(width: 300)
    }
}
