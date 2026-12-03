import Foundation

/// Calculations the app derives from the fill-ups it loaded (the web's price page and charts do the same).
enum Insights {
    struct Group: Identifiable, Equatable {
        var id: String
        var name: String
        var cost = 0.0
        var liters = 0.0
        var count = 0
        var pricePerLiter: Double { liters > 0 ? cost / liters : 0 }
    }

    struct Prices: Equatable {
        var average: Double?
        var lowest: Double?
        var highest: Double?
        var latest: Double?
        var latestDay: String?
        var byStation: [Group] = []
        var byMonth: [Group] = []
        var paid: [Fillup] = []
    }

    /// Price statistics over paid fill-ups; gifted fuel is excluded.
    static func prices(_ rows: [Fillup]) -> Prices {
        let paid = rows.filter { $0.pricePerLiter > 0 }.sorted { ($0.filledAt, $0.id) < ($1.filledAt, $1.id) }
        var result = Prices(paid: paid)
        guard !paid.isEmpty else { return result }
        let liters = paid.reduce(0) { $0 + $1.liters }
        result.average = liters > 0 ? paid.reduce(0) { $0 + $1.totalPaid } / liters : nil
        result.lowest = paid.map(\.pricePerLiter).min()
        result.highest = paid.map(\.pricePerLiter).max()
        result.latest = paid.last?.pricePerLiter
        result.latestDay = paid.last?.filledAt
        result.byStation = group(paid, key: { String($0.stationId) }, name: { $0.stationName }).sorted { $0.pricePerLiter < $1.pricePerLiter }
        result.byMonth = group(paid, key: { $0.month }, name: { $0.month }).sorted { $0.id < $1.id }
        return result
    }

    /// Spending and fuel per month, oldest first (gifted fuel included).
    static func months(_ rows: [Fillup]) -> [Group] {
        group(rows, key: { $0.month }, name: { $0.month }).sorted { $0.id < $1.id }
    }

    static func group(_ rows: [Fillup], key: (Fillup) -> String, name: (Fillup) -> String) -> [Group] {
        var groups: [String: Group] = [:]
        for row in rows {
            let id = key(row)
            var group = groups[id] ?? Group(id: id, name: name(row))
            group.cost += row.totalPaid
            group.liters += row.liters
            group.count += 1
            groups[id] = group
        }
        return Array(groups.values)
    }

    /// The odometer estimate the web form offers: the vehicle's average distance per day between its first
    /// and latest earlier readings, projected to `day`. Nil without two earlier readings on different days.
    static func estimateOdometer(history: [OdometerReading], day: String) -> Double? {
        let earlier = history.filter { $0.date < day }
        guard earlier.count >= 2, let first = earlier.first, let last = earlier.last, first.date != last.date,
              let span = Day.days(from: first.date, to: last.date), span > 0,
              let elapsed = Day.days(from: last.date, to: day) else { return nil }
        return last.km + (last.km - first.km) / span * elapsed
    }

    /// The previous reading of a vehicle before a day, for odometer hints.
    static func previousReading(history: [OdometerReading], before day: String, excludingKm: Double? = nil) -> OdometerReading? {
        history.filter { $0.date <= day && $0.km != excludingKm }.max { ($0.date, $0.km) < ($1.date, $1.km) }
    }

    /// Days since the newest fill-up.
    static func daysSinceLast(_ rows: [Fillup], today: String = Day.today()) -> Int? {
        guard let newest = rows.map(\.filledAt).max(), let days = Day.days(from: newest, to: today) else { return nil }
        return max(0, Int(days.rounded()))
    }
}
