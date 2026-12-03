import SwiftUI
import Charts

struct DashboardView: View {
    @Environment(AppModel.self) private var model
    var switchTab: (String) -> Void
    @State private var adding = false
    @State private var selected: Fillup?

    var body: some View {
        @Bindable var model = model
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    VStack(spacing: 10) {
                        ChipBar(items: Period.presets + customPeriod, selection: $model.period, title: { $0.title })
                        if model.cars.count > 1 {
                            ChipBar(items: [nil] + model.cars.map { Optional($0.id) }, selection: $model.carId,
                                    title: { id in id.flatMap { id in model.cars.first { $0.id == id }?.name } ?? L("All vehicles") },
                                    symbol: { id in id.flatMap { id in model.cars.first { $0.id == id }?.symbol } ?? "square.grid.2x2.fill" })
                        }
                    }
                    .padding(.horizontal, -16)

                    if let error = model.error {
                        ErrorBanner(message: error) { Task { await model.refreshAll() } }
                    }
                    if model.filter.isActive { FilterNotice() }

                    HeroCard().appear(0)

                    if !model.alerts.isEmpty || model.dueServiceCount > 0 || !model.snapshot.fillups.isEmpty {
                        InsightRow(switchTab: switchTab).appear(1)
                    }

                    ChartCard(selected: $selected).appear(2)

                    StatsGrid().appear(3)

                    RecentFillups(selected: $selected, switchTab: switchTab).appear(4)
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 90)
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L("Overview"))
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    if model.loading { ProgressView().transition(.scale.combined(with: .opacity)) }
                }
                if model.isDemo {
                    ToolbarItem(placement: .topBarLeading) {
                        Label(L("Demo"), systemImage: "sparkles").font(.caption.weight(.bold)).labelStyle(.titleAndIcon)
                            .padding(.horizontal, 10).padding(.vertical, 5).background(Theme.amber.opacity(0.18), in: Capsule())
                            .foregroundStyle(Theme.amber)
                    }
                }
            }
            .refreshable { await model.refreshAll() }
            .overlay(alignment: .bottomTrailing) { FloatingAddButton(label: L("Add fill-up")) { adding = true } }
            .sheet(isPresented: $adding) { FillupEditor(fill: nil) }
            .sheet(item: $selected) { fill in FillupDetail(fill: fill) }
        }
    }

    private var customPeriod: [Period] {
        if case .custom = model.period { return [model.period] }
        return []
    }
}

/// Shown when filters from the Fill-ups tab narrow the statistics.
struct FilterNotice: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "line.3.horizontal.decrease.circle.fill").foregroundStyle(Theme.sky).font(.title3)
            VStack(alignment: .leading, spacing: 2) {
                Text(model.filterUnsupported ? L("This server ignores fill-up filters") : L("Filters are applied (%d)", model.filter.count))
                    .font(.subheadline.weight(.semibold))
                Text(model.filterUnsupported ? L("Update the Fuel Log server to filter by station, fuel type and ranges.") : L("Statistics cover only the matching fill-ups."))
                    .font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            Button(L("Clear")) { withMotion(.snappy) { model.filter = .none } }.font(.subheadline.weight(.bold))
        }
        .card(padding: 12)
        .transition(.move(edge: .top).combined(with: .opacity))
    }
}

struct HeroCard: View {
    @Environment(AppModel.self) private var model
    @State private var shine = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let stats = model.snapshot.statistics
        let units = model.units
        let placeholder = !model.loadedOnce
        VStack(alignment: .leading, spacing: 18) {
            HStack {
                Label(model.period.title, systemImage: "calendar").font(.caption.weight(.bold)).foregroundStyle(.white.opacity(0.75))
                Spacer()
                if let days = Insights.daysSinceLast(model.snapshot.fillups) {
                    Text(days == 0 ? L("Filled up today") : L("%d days since last fill-up", days))
                        .font(.caption.weight(.semibold)).foregroundStyle(.white.opacity(0.75))
                }
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(L("Total spent")).font(.subheadline.weight(.medium)).foregroundStyle(.white.opacity(0.7))
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    RollingNumber(value: stats.totalPaid, format: { Fmt.number($0, digits: 2, minDigits: 2) }, font: .system(size: 44, weight: .heavy, design: .rounded))
                        .foregroundStyle(.white)
                        .lineLimit(1).minimumScaleFactor(0.5)
                    Text(model.currency).font(.title3.weight(.bold)).foregroundStyle(Theme.amber)
                }
                .accessibilityIdentifier("total-spent")
            }
            HStack(spacing: 0) {
                heroMetric(L("Fuel added"), units.volume(stats.totalLiters), units.volumeLabel, "drop.fill")
                Divider().frame(height: 34).overlay(.white.opacity(0.2))
                heroMetric(L("Distance"), units.distance(stats.distanceKm), units.distanceLabel, "road.lanes", digits: 0)
                Divider().frame(height: 34).overlay(.white.opacity(0.2))
                heroMetric(L("Fill-ups"), Double(stats.fillCount), "", "fuelpump.fill", digits: 0)
            }
        }
        .padding(20)
        .background {
            ZStack {
                Theme.heroGradient
                Circle().fill(Theme.flame.opacity(0.55)).frame(width: 220).blur(radius: 70).offset(x: 130, y: -70)
                Circle().fill(Theme.amber.opacity(0.35)).frame(width: 160).blur(radius: 60).offset(x: -120, y: 80)
                LinearGradient(colors: [.clear, .white.opacity(0.10), .clear], startPoint: .leading, endPoint: .trailing)
                    .rotationEffect(.degrees(20))
                    .offset(x: shine ? 420 : -420)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
        .shadow(color: Theme.plum.opacity(0.35), radius: 18, y: 10)
        .redacted(reason: placeholder ? .placeholder : [])
        .shimmer(placeholder && model.loading)
        .onAppear {
            guard !reduceMotion else { return }
            withAnimation(.easeInOut(duration: 2.4).delay(0.6)) { shine = true }
        }
    }

    private func heroMetric(_ title: String, _ value: Double?, _ unit: String, _ symbol: String, digits: Int = 1) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Label(title, systemImage: symbol).font(.caption2.weight(.semibold)).foregroundStyle(.white.opacity(0.65)).lineLimit(1)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                RollingNumber(value: value, format: { Fmt.number($0, digits: digits) }, font: .headline.weight(.bold)).foregroundStyle(.white)
                if !unit.isEmpty { Text(unit).font(.caption2.weight(.bold)).foregroundStyle(.white.opacity(0.6)) }
            }
            .lineLimit(1).minimumScaleFactor(0.6)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 6)
        .accessibilityElement(children: .combine)
    }
}

/// Shortcuts to alerts, service and prices.
struct InsightRow: View {
    @Environment(AppModel.self) private var model
    var switchTab: (String) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 12) {
                if !model.alerts.isEmpty {
                    NavigationLink { AlertsView() } label: {
                        insight(symbol: "bell.badge.fill", tint: Theme.violet, title: L("Alerts"),
                                value: L("%d to review", model.alerts.count))
                    }
                    .accessibilityIdentifier("alerts-card")
                }
                if model.dueServiceCount > 0 {
                    Button { switchTab("service") } label: {
                        insight(symbol: "wrench.and.screwdriver.fill", tint: .orange, title: L("Service"), value: L("%d due", model.dueServiceCount))
                    }
                }
                NavigationLink { PricesView() } label: {
                    let latest = Insights.prices(model.snapshot.fillups).latest
                    insight(symbol: "chart.line.uptrend.xyaxis", tint: Theme.mint, title: L("Fuel prices"),
                            value: latest.map { Fmt.number(model.units.price($0), digits: 3) + " " + model.currency + "/" + model.units.priceLabel } ?? L("No data"))
                }
                .accessibilityIdentifier("prices-card")
            }
            .padding(.horizontal, 16)
        }
        .padding(.horizontal, -16)
        .buttonStyle(PressableStyle())
    }

    private func insight(symbol: String, tint: Color, title: String, value: String) -> some View {
        HStack(spacing: 12) {
            Image(systemName: symbol).font(.headline).foregroundStyle(.white).frame(width: 38, height: 38)
                .background(tint.gradient, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                .symbolEffect(.bounce, options: .nonRepeating, value: value)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.caption.weight(.semibold)).foregroundStyle(.secondary)
                Text(value).font(.subheadline.weight(.bold)).foregroundStyle(.primary).lineLimit(1)
            }
            Image(systemName: "chevron.right").font(.caption.weight(.bold)).foregroundStyle(.tertiary)
        }
        .padding(12)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

struct StatsGrid: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let s = model.snapshot.statistics
        let u = model.units
        let currency = model.currency
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(L("Statistics"))
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
                StatTile(title: L("Average economy"), value: u.economy(s.avgConsumption), unit: u.economyLabel, symbol: "gauge.with.needle.fill", tint: Theme.amber)
                StatTile(title: L("Average price"), value: u.price(s.avgPricePerLiter), unit: currency + "/" + u.priceLabel, symbol: "tag.fill", tint: Theme.mint, digits: 3)
                StatTile(title: L("Best economy"), value: u.economy(s.bestConsumption), unit: u.economyLabel, symbol: "leaf.fill", tint: .green)
                StatTile(title: L("Worst economy"), value: u.economy(s.worstConsumption), unit: u.economyLabel, symbol: "flame.fill", tint: Theme.flame)
                StatTile(title: L("Average distance"), value: u.distance(s.avgDistanceKm), unit: u.distanceLabel, symbol: "road.lanes", tint: Theme.sky, digits: 0)
                StatTile(title: L("Average interval"), value: s.avgDays, unit: L("days"), symbol: "clock.fill", tint: Theme.violet, digits: 1)
                StatTile(title: L("Cost per distance"), value: u.costPerDistance(s.costPerKm), unit: currency + "/" + u.distanceLabel, symbol: "banknote.fill", tint: .pink, digits: 2)
                StatTile(title: L("Fuel added"), value: u.volume(s.totalLiters), unit: u.volumeLabel, symbol: "drop.fill", tint: .teal, digits: 1)
            }
            .redacted(reason: model.loadedOnce ? [] : .placeholder)
        }
    }
}

struct RecentFillups: View {
    @Environment(AppModel.self) private var model
    @Binding var selected: Fillup?
    var switchTab: (String) -> Void

    var body: some View {
        let rows = Array(FillupSort.dateDesc.apply(model.snapshot.fillups).prefix(4))
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(L("Recent fill-ups"), trailing: AnyView(Button(L("View all")) { switchTab("fillups") }.font(.subheadline.weight(.semibold))))
            if rows.isEmpty && model.loadedOnce {
                EmptyState(symbol: "fuelpump", title: L("No fill-ups in this view"), message: L("Log a fill-up or adjust your filters."))
                    .card()
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(rows.enumerated()), id: \.element.id) { index, fill in
                        Button { selected = fill } label: { FillupRow(fill: fill) }
                            .buttonStyle(.plain)
                            .padding(.vertical, 10)
                            .padding(.horizontal, 14)
                        if index < rows.count - 1 { Divider().padding(.leading, 62) }
                    }
                }
                .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: Theme.corner, style: .continuous))
            }
        }
    }
}
