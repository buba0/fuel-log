import Foundation

/// A number for an API request: plain decimal notation, at most six decimals, no trailing zeros.
func apiNumber(_ value: Double) -> String {
    var text = String(format: "%.6f", locale: Locale(identifier: "en_US_POSIX"), value)
    while text.hasSuffix("0") { text.removeLast() }
    if text.hasSuffix(".") { text.removeLast() }
    return text == "-0" ? "0" : text
}

/// Parses a number typed by the user, accepting a comma or a dot as the decimal separator.
func parseNumber(_ text: String) -> Double? {
    let clean = text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")
        .replacingOccurrences(of: " ", with: "").replacingOccurrences(of: "\u{00a0}", with: "")
    guard !clean.isEmpty, let value = Double(clean), value.isFinite else { return nil }
    return value
}

/// The dashboard and history timeframe.
enum Period: Hashable, Identifiable {
    case lifetime, last30, last90, thisYear, last365
    case custom(from: String, to: String)

    static let presets: [Period] = [.lifetime, .last30, .last90, .thisYear, .last365]

    var id: String { key }

    var key: String {
        switch self {
        case .lifetime: return "lifetime"
        case .last30: return "30"
        case .last90: return "90"
        case .thisYear: return "year"
        case .last365: return "365"
        case .custom(let from, let to): return "custom:\(from):\(to)"
        }
    }

    init(key: String) {
        switch key {
        case "30": self = .last30
        case "90": self = .last90
        case "year": self = .thisYear
        case "365": self = .last365
        default:
            let parts = key.split(separator: ":", omittingEmptySubsequences: false).map(String.init)
            if parts.count == 3 && parts[0] == "custom" { self = .custom(from: parts[1], to: parts[2]) } else { self = .lifetime }
        }
    }

    var title: String {
        switch self {
        case .lifetime: return L("Lifetime")
        case .last30: return L("30 days")
        case .last90: return L("90 days")
        case .thisYear: return L("This year")
        case .last365: return L("365 days")
        case .custom: return L("Custom")
        }
    }

    /// Inclusive server dates (nil means open).
    func range(today: String = Day.today()) -> (from: String?, to: String?) {
        switch self {
        case .lifetime: return (nil, nil)
        case .last30: return (Day.adding(days: -30, to: today), nil)
        case .last90: return (Day.adding(days: -90, to: today), nil)
        case .last365: return (Day.adding(days: -365, to: today), nil)
        case .thisYear: return (String(today.prefix(4)) + "-01-01", nil)
        case .custom(let from, let to): return (from.isEmpty ? nil : from, to.isEmpty ? nil : to)
        }
    }
}

/// History order, matching the web history's "Sort by" menu and the export `sort` parameter.
enum FillupSort: String, CaseIterable, Identifiable {
    case dateDesc = "date_desc", dateAsc = "date_asc", distanceDesc = "distance_desc"
    case economyAsc = "economy_asc", economyDesc = "economy_desc", paidDesc = "paid_desc"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .dateDesc: return L("Newest first")
        case .dateAsc: return L("Oldest first")
        case .distanceDesc: return L("Longest distance")
        case .economyAsc: return L("Most efficient first")
        case .economyDesc: return L("Least efficient first")
        case .paidDesc: return L("Highest amount paid")
        }
    }

    var symbol: String {
        switch self {
        case .dateDesc: return "calendar.badge.clock"
        case .dateAsc: return "calendar"
        case .distanceDesc: return "road.lanes"
        case .economyAsc: return "leaf"
        case .economyDesc: return "flame"
        case .paidDesc: return "banknote"
        }
    }

    /// Sorts in canonical units; rows without the value go last, ties by newest date.
    func apply(_ rows: [Fillup]) -> [Fillup] {
        func newer(_ a: Fillup, _ b: Fillup) -> Bool { a.filledAt != b.filledAt ? a.filledAt > b.filledAt : a.id > b.id }
        func by(_ key: (Fillup) -> Double?, descending: Bool) -> [Fillup] {
            rows.sorted { a, b in
                switch (key(a), key(b)) {
                case let (x?, y?) where x != y: return descending ? x > y : x < y
                case (nil, _?): return false
                case (_?, nil): return true
                default: return newer(a, b)
                }
            }
        }
        switch self {
        case .dateDesc: return rows.sorted(by: newer)
        case .dateAsc: return rows.sorted { newer($1, $0) }
        case .distanceDesc: return by({ $0.distanceKm }, descending: true)
        case .economyAsc: return by({ $0.economy }, descending: false)
        case .economyDesc: return by({ $0.economy }, descending: true)
        case .paidDesc: return by({ $0.totalPaid }, descending: true)
        }
    }
}

/// Fill-up filters applied by the server (station, fuel type, kind and ranges). Ranges are in display units.
struct FillupFilter: Equatable, Hashable {
    static let fuelTypes = Car.fuelTypes
    static let flags = ["alert", "estimated", "gifted", "paid"]
    static let ranges = ["volume", "price", "total"]

    var stationId: Int?
    var fuelType: String?
    var flag: String?
    var minVolume: Double?
    var maxVolume: Double?
    var minPrice: Double?
    var maxPrice: Double?
    var minTotal: Double?
    var maxTotal: Double?

    static let none = FillupFilter()

    func bounds(_ range: String) -> (min: Double?, max: Double?) {
        switch range {
        case "volume": return (minVolume, maxVolume)
        case "price": return (minPrice, maxPrice)
        default: return (minTotal, maxTotal)
        }
    }

    /// The number of active criteria; a range counts once.
    var count: Int {
        var n = (stationId == nil ? 0 : 1) + (fuelType == nil ? 0 : 1) + (flag == nil ? 0 : 1)
        for range in FillupFilter.ranges { let b = bounds(range); if b.min != nil || b.max != nil { n += 1 } }
        return n
    }

    var isActive: Bool { count > 0 }

    /// An English message for an invalid range, or nil.
    var problem: String? {
        for range in FillupFilter.ranges {
            let b = bounds(range)
            if (b.min ?? 0) < 0 || (b.max ?? 0) < 0 { return "Enter zero or a positive number for each range." }
            if let lo = b.min, let hi = b.max, lo > hi { return "Enter each range with the minimum at or below the maximum." }
        }
        return nil
    }

    /// API query parameters. Volume and price ranges go in `range_units` when the account units map to
    /// one of the server's systems; mixed custom units are converted to metric first.
    func query(units: UnitPrefs) -> [(String, String)] {
        var items: [(String, String)] = []
        if let stationId { items.append(("station_id", String(stationId))) }
        if let fuelType { items.append(("fuel_type", fuelType)) }
        if let flag { items.append(("flag", flag)) }
        let system = units.rangeUnits
        var ranged = false
        for range in FillupFilter.ranges {
            let b = bounds(range)
            for (end, value) in [("min", b.min), ("max", b.max)] {
                guard var value else { continue }
                if system == nil {
                    if range == "volume" { value = units.liters(value) }
                    if range == "price" { value = units.perLiter(value) }
                }
                items.append(("\(end)_\(range)", apiNumber(value)))
                ranged = true
            }
        }
        if ranged { items.append(("range_units", system ?? "metric")) }
        return items
    }
}
