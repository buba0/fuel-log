import SwiftUI
import Charts

/// Economy, monthly spending and price charts. The line draws itself in when data changes; touch to inspect.
struct ChartCard: View {
    enum Mode: String, CaseIterable, Identifiable {
        case economy, spending, price
        var id: String { rawValue }
        var title: String {
            switch self {
            case .economy: return L("Economy")
            case .spending: return L("Spending")
            case .price: return L("Price")
            }
        }
    }

    @Environment(AppModel.self) private var model
    @Binding var selected: Fillup?
    @AppStorage("chartMode") private var modeKey = Mode.economy.rawValue
    @State private var reveal: CGFloat = 0
    @State private var probe: Date?
    @State private var probeMonth: String?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var mode: Mode { Mode(rawValue: modeKey) ?? .economy }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(heading).font(.headline)
                    Text(subtitle).font(.caption).foregroundStyle(.secondary).contentTransition(.opacity)
                }
                Spacer()
            }
            Picker(L("Chart"), selection: Binding(get: { mode }, set: { new in
                Haptics.selection()
                modeKey = new.rawValue
                redraw()
            })) {
                ForEach(Mode.allCases) { Text($0.title).tag($0) }
            }
            .pickerStyle(.segmented)

            Group {
                if !model.loadedOnce {
                    ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                switch mode {
                case .economy: economyChart
                case .spending: spendingChart
                case .price: priceChart
                }
                }
            }
            .frame(height: 220)
            .mask(alignment: .leading) {
                GeometryReader { proxy in Rectangle().frame(width: proxy.size.width * reveal) }
            }
            .id(mode)
            .transition(.opacity)
        }
        .card()
        .onAppear { redraw() }
        .onChange(of: model.snapshot) { _, _ in redraw() }
        .onChange(of: model.units) { _, _ in redraw() }
    }

    private func redraw() {
        reveal = reduceMotion ? 1 : 0
        guard !reduceMotion else { return }
        withAnimation(.easeOut(duration: 0.9).delay(0.1)) { reveal = 1 }
    }

    private var heading: String {
        switch mode {
        case .economy: return L("Fuel economy") + " · " + model.units.economyLabel
        case .spending: return L("Monthly spending") + " · " + model.currency
        case .price: return L("Fuel price") + " · " + model.currency + "/" + model.units.priceLabel
        }
    }

    private var subtitle: String {
        switch mode {
        case .economy:
            if let probe, let fill = nearest(probe) {
                return Fmt.date(fill.filledAt) + " · " + fill.carName + " · " + Fmt.with(model.units.economy(fill.economy), model.units.economyLabel)
            }
            return L("Tap a point to inspect it, tap again for details.")
        case .spending:
            if let probeMonth, let group = months.first(where: { $0.id == probeMonth }) {
                return Fmt.month(group.id) + " · " + Fmt.money(group.cost, model.currency) + " · " + L("%d fill-ups", group.count)
            }
            return L("Tap a bar to see the month.")
        case .price:
            let prices = Insights.prices(model.snapshot.fillups)
            return L("Lowest") + " " + Fmt.number(model.units.price(prices.lowest), digits: 3) + " · " + L("Highest") + " " + Fmt.number(model.units.price(prices.highest), digits: 3)
        }
    }

    private var economyRows: [Fillup] { model.snapshot.fillups.filter { $0.economy != nil }.sorted { $0.filledAt < $1.filledAt } }
    private var months: [Insights.Group] { Insights.months(model.snapshot.fillups) }

    private func nearest(_ date: Date) -> Fillup? {
        economyRows.min { abs($0.date.timeIntervalSince(date)) < abs($1.date.timeIntervalSince(date)) }
    }

    @ViewBuilder private var economyChart: some View {
        let rows = economyRows
        if rows.count < 1 {
            placeholder(L("Two usable fill-ups are needed to calculate fuel economy."))
        } else {
            let average = model.units.economy(model.snapshot.statistics.avgConsumption)
            let highlight = probe.flatMap(nearest)
            Chart {
                ForEach(rows) { fill in
                    if let value = model.units.economy(fill.economy) {
                        LineMark(x: .value(L("Date"), fill.date), y: .value(L("Economy"), value))
                            .foregroundStyle(by: .value(L("Vehicle"), fill.carName))
                            .interpolationMethod(.catmullRom)
                            .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round))
                        PointMark(x: .value(L("Date"), fill.date), y: .value(L("Economy"), value))
                            .foregroundStyle(by: .value(L("Vehicle"), fill.carName))
                            .symbolSize(highlight?.id == fill.id ? 140 : 30)
                    }
                }
                if let average {
                    RuleMark(y: .value(L("Average"), average))
                        .foregroundStyle(.secondary.opacity(0.6))
                        .lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 4]))
                        .annotation(position: .top, alignment: .leading) {
                            Text(L("avg") + " " + Fmt.number(average, digits: 1)).font(.caption2.weight(.semibold)).foregroundStyle(.secondary)
                        }
                }
                if let highlight, let value = model.units.economy(highlight.economy) {
                    RuleMark(x: .value(L("Date"), highlight.date)).foregroundStyle(Theme.amber.opacity(0.5))
                        .annotation(position: .top, overflowResolution: .init(x: .fit(to: .chart), y: .disabled)) {
                            Text(Fmt.number(value, digits: 1)).font(.caption.weight(.bold)).padding(.horizontal, 8).padding(.vertical, 4)
                                .background(.regularMaterial, in: Capsule())
                        }
                }
            }
            .chartForegroundStyleScale(range: Theme.palette)
            .chartYScale(domain: .automatic(includesZero: false))
            .chartLegend(model.cars.count > 1 && model.carId == nil ? .visible : .hidden)
            .chartOverlay { proxy in
                GeometryReader { geometry in
                    Rectangle().fill(.clear).contentShape(Rectangle())
                        .gesture(SpatialTapGesture().onEnded { value in
                            guard let frame = proxy.plotFrame else { return }
                            let x = value.location.x - geometry[frame].origin.x
                            guard let date: Date = proxy.value(atX: x), let fill = nearest(date) else { return }
                            Haptics.selection()
                            if probe.flatMap(nearest)?.id == fill.id { selected = fill } else { withMotion(.snappy) { probe = fill.date } }
                        })
                }
            }
            .accessibilityIdentifier("economy-chart")
        }
    }

    @ViewBuilder private var spendingChart: some View {
        let groups = months.suffix(14)
        if groups.isEmpty {
            placeholder(L("No fill-ups in this view"))
        } else {
            Chart(Array(groups)) { group in
                BarMark(x: .value(L("Month"), Day.local(group.id + "-15") ?? Date(), unit: .month), y: .value(L("Spent"), group.cost))
                    .foregroundStyle(probeMonth == nil || probeMonth == group.id ? AnyShapeStyle(Theme.accentGradient) : AnyShapeStyle(Color.secondary.opacity(0.3)))
                    .cornerRadius(6)
            }
            .chartXAxis {
                AxisMarks(values: .stride(by: .month, count: groups.count > 7 ? 2 : 1)) { _ in
                    AxisValueLabel(format: .dateTime.month(.abbreviated))
                }
            }
            .chartOverlay { proxy in
                GeometryReader { geometry in
                    Rectangle().fill(.clear).contentShape(Rectangle())
                        .gesture(SpatialTapGesture().onEnded { value in
                            guard let frame = proxy.plotFrame else { return }
                            guard let date: Date = proxy.value(atX: value.location.x - geometry[frame].origin.x) else { return }
                            let month = String(Day.string(date).prefix(7))
                            Haptics.selection()
                            withMotion(.snappy) { probeMonth = probeMonth == month ? nil : month }
                        })
                }
            }
        }
    }

    @ViewBuilder private var priceChart: some View {
        let paid = Insights.prices(model.snapshot.fillups).paid
        if paid.isEmpty {
            placeholder(L("No paid fuel purchases"))
        } else {
            Chart(paid) { fill in
                let value = model.units.price(fill.pricePerLiter) ?? 0
                AreaMark(x: .value(L("Date"), fill.date), y: .value(L("Price"), value))
                    .foregroundStyle(LinearGradient(colors: [Theme.mint.opacity(0.35), Theme.mint.opacity(0.0)], startPoint: .top, endPoint: .bottom))
                    .interpolationMethod(.monotone)
                LineMark(x: .value(L("Date"), fill.date), y: .value(L("Price"), value))
                    .foregroundStyle(Theme.mint)
                    .interpolationMethod(.monotone)
                    .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round))
            }
            .chartYScale(domain: .automatic(includesZero: false))
        }
    }

    private func placeholder(_ text: String) -> some View {
        VStack(spacing: 10) {
            Image(systemName: "chart.xyaxis.line").font(.largeTitle).foregroundStyle(.tertiary)
            Text(text).font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
