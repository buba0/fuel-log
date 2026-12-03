import SwiftUI
import Charts

/// Fuel price statistics, the cheapest stations and the monthly trend (paid fill-ups only).
struct PricesView: View {
    @Environment(AppModel.self) private var model
    @State private var reveal: CGFloat = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let prices = Insights.prices(model.snapshot.fillups)
        let u = model.units
        let unit = model.currency + "/" + u.priceLabel
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if prices.paid.isEmpty {
                    EmptyState(symbol: "tag", title: L("No paid fuel purchases"), message: L("Gifted fuel is excluded from price statistics.")).card()
                } else {
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
                        StatTile(title: L("Average fuel price"), value: u.price(prices.average), unit: unit, symbol: "equal.circle.fill", tint: Theme.amber, digits: 3).appear(0)
                        StatTile(title: L("Latest price"), value: u.price(prices.latest), unit: unit, symbol: "clock.fill", tint: Theme.sky, digits: 3,
                                 footnote: prices.latestDay.map { Fmt.date($0, style: .medium) }).appear(1)
                        StatTile(title: L("Lowest price"), value: u.price(prices.lowest), unit: unit, symbol: "arrow.down.circle.fill", tint: .green, digits: 3).appear(2)
                        StatTile(title: L("Highest price"), value: u.price(prices.highest), unit: unit, symbol: "arrow.up.circle.fill", tint: Theme.flame, digits: 3).appear(3)
                    }

                    VStack(alignment: .leading, spacing: 12) {
                        Text(L("Monthly price trend")).font(.headline)
                        Chart(prices.byMonth) { group in
                            let value = u.price(group.pricePerLiter) ?? 0
                            AreaMark(x: .value(L("Month"), Day.local(group.id + "-15") ?? Date(), unit: .month), y: .value(L("Price"), value))
                                .foregroundStyle(LinearGradient(colors: [Theme.amber.opacity(0.35), .clear], startPoint: .top, endPoint: .bottom))
                                .interpolationMethod(.monotone)
                            LineMark(x: .value(L("Month"), Day.local(group.id + "-15") ?? Date(), unit: .month), y: .value(L("Price"), value))
                                .foregroundStyle(Theme.accentGradient)
                                .interpolationMethod(.monotone)
                                .lineStyle(StrokeStyle(lineWidth: 3, lineCap: .round))
                                .symbol { Circle().fill(Theme.amber).frame(width: 7, height: 7) }
                        }
                        .chartYScale(domain: .automatic(includesZero: false))
                        .frame(height: 200)
                        .mask(alignment: .leading) { GeometryReader { proxy in Rectangle().frame(width: proxy.size.width * reveal) } }
                    }
                    .card()
                    .appear(4)

                    VStack(alignment: .leading, spacing: 12) {
                        Text(L("Average prices by station")).font(.headline)
                        let top = (prices.byStation.map(\.pricePerLiter).max() ?? 1)
                        let bottom = (prices.byStation.map(\.pricePerLiter).min() ?? 0) * 0.97
                        ForEach(Array(prices.byStation.enumerated()), id: \.element.id) { index, group in
                            VStack(alignment: .leading, spacing: 4) {
                                HStack {
                                    if index == 0 && prices.byStation.count > 1 { Image(systemName: "crown.fill").foregroundStyle(Theme.amber).font(.caption) }
                                    Text(group.name).font(.subheadline.weight(.semibold))
                                    Spacer()
                                    Text(Fmt.number(u.price(group.pricePerLiter), digits: 3) + " " + unit).font(.subheadline.weight(.bold)).monospacedDigit()
                                }
                                GeometryReader { proxy in
                                    let share = top > bottom ? (group.pricePerLiter - bottom) / (top - bottom) : 1
                                    Capsule().fill(Color(uiColor: .tertiarySystemFill))
                                        .overlay(alignment: .leading) {
                                            Capsule().fill(index == 0 ? AnyShapeStyle(Theme.mint.gradient) : AnyShapeStyle(Theme.accentGradient))
                                                .frame(width: proxy.size.width * max(0.08, share) * reveal)
                                        }
                                }
                                .frame(height: 8)
                                Text(L("%d fill-ups", group.count) + " · " + Fmt.with(u.volume(group.liters), u.volumeLabel, digits: 0))
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                    .card()
                    .appear(5)

                    Text(L("Gifted fuel is excluded from price statistics.") + " " + L("Prices follow the timeframe and vehicle chosen on the Overview."))
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            .padding(16)
        }
        .background(Color(uiColor: .systemGroupedBackground))
        .navigationTitle(L("Fuel prices"))
        .onAppear {
            if reduceMotion { reveal = 1 } else { withAnimation(.easeOut(duration: 1.0).delay(0.2)) { reveal = 1 } }
        }
    }
}
