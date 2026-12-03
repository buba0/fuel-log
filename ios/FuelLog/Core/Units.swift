import Foundation

/// The account's display units (Preferences on the web). API values are always kilometres, litres,
/// litres per 100 km and currency per litre; these convert them with the server's exact factors.
struct UnitPrefs: Equatable, Hashable, Codable {
    var distance: String = "km"
    var volume: String = "l"
    var economy: String = "l_100km"
    var price: String = "l"

    static let metric = UnitPrefs()
    static let us = UnitPrefs(distance: "mi", volume: "us_gal", economy: "mpg_us", price: "us_gal")
    static let uk = UnitPrefs(distance: "mi", volume: "uk_gal", economy: "mpg_uk", price: "uk_gal")
    static let presets: [(id: String, units: UnitPrefs)] = [("metric", .metric), ("us", .us), ("uk", .uk)]

    static let kmPerMile = 1.609344
    static let litersPerUSGallon = 3.785411784
    static let litersPerUKGallon = 4.54609

    static let options: [String: [(code: String, label: String)]] = [
        "distance": [("km", "km"), ("mi", "mi")],
        "volume": [("l", "L"), ("us_gal", "US gal"), ("uk_gal", "UK gal")],
        "economy": [("l_100km", "L/100 km"), ("mpg_us", "mpg (US)"), ("mpg_uk", "mpg (UK)"), ("km_l", "km/L")],
        "price": [("l", "L"), ("us_gal", "US gal"), ("uk_gal", "UK gal")],
    ]

    init(distance: String = "km", volume: String = "l", economy: String = "l_100km", price: String = "l") {
        self.distance = distance; self.volume = volume; self.economy = economy; self.price = price
    }

    init(json: JSON) {
        let fallback = UnitPrefs.metric
        func pick(_ key: String, _ value: String) -> String {
            let raw = json[key].string
            return UnitPrefs.options[key]!.contains { $0.code == raw } ? raw : value
        }
        self.init(distance: pick("distance", fallback.distance), volume: pick("volume", fallback.volume),
                  economy: pick("economy", fallback.economy), price: pick("price", fallback.price))
    }

    /// "metric", "us", "uk" or "custom".
    var preset: String { UnitPrefs.presets.first { $0.units == self }?.id ?? "custom" }

    var json: [String: String] { ["distance": distance, "volume": volume, "economy": economy, "price": price] }

    // MARK: Factors (the same table as fuel_unit_definitions on the server)

    static func factor(_ dimension: String, _ unit: String) -> Double {
        switch (dimension, unit) {
        case ("distance", "mi"): return kmPerMile
        case ("volume", "us_gal"): return litersPerUSGallon
        case ("volume", "uk_gal"): return litersPerUKGallon
        case ("economy", "mpg_us"): return 100 * litersPerUSGallon / kmPerMile
        case ("economy", "mpg_uk"): return 100 * litersPerUKGallon / kmPerMile
        case ("economy", "km_l"): return 100
        case ("price", "us_gal"): return 1 / litersPerUSGallon
        case ("price", "uk_gal"): return 1 / litersPerUKGallon
        default: return 1
        }
    }

    static func fromMetric(_ value: Double, _ dimension: String, _ unit: String) -> Double? {
        let f = factor(dimension, unit)
        if dimension == "economy" && unit != "l_100km" { return value > 0 ? f / value : nil }
        return value / f
    }

    static func toMetric(_ value: Double, _ dimension: String, _ unit: String) -> Double? {
        let f = factor(dimension, unit)
        if dimension == "economy" && unit != "l_100km" { return value > 0 ? f / value : nil }
        return value * f
    }

    func distance(_ km: Double?) -> Double? { km.flatMap { UnitPrefs.fromMetric($0, "distance", distance) } }
    func volume(_ liters: Double?) -> Double? { liters.flatMap { UnitPrefs.fromMetric($0, "volume", volume) } }
    func economy(_ l100: Double?) -> Double? { l100.flatMap { UnitPrefs.fromMetric($0, "economy", economy) } }
    func price(_ perLiter: Double?) -> Double? { perLiter.flatMap { UnitPrefs.fromMetric($0, "price", price) } }

    func kilometers(_ value: Double) -> Double { UnitPrefs.toMetric(value, "distance", distance) ?? value }
    func liters(_ value: Double) -> Double { UnitPrefs.toMetric(value, "volume", volume) ?? value }
    func litersPer100(_ value: Double) -> Double? { UnitPrefs.toMetric(value, "economy", economy) }
    func perLiter(_ value: Double) -> Double { UnitPrefs.toMetric(value, "price", price) ?? value }

    /// Cost per one display distance unit from cost per kilometre.
    func costPerDistance(_ perKm: Double?) -> Double? { perKm.map { $0 * UnitPrefs.factor("distance", distance) } }

    static func label(_ dimension: String, _ code: String) -> String {
        options[dimension]?.first { $0.code == code }?.label ?? code
    }

    var distanceLabel: String { UnitPrefs.label("distance", distance) }
    var volumeLabel: String { UnitPrefs.label("volume", volume) }
    var economyLabel: String { UnitPrefs.label("economy", economy) }
    var priceLabel: String { UnitPrefs.label("price", price) }

    /// Lower economy numbers are better for L/100 km; higher are better for mpg and km/L.
    var lowerEconomyIsBetter: Bool { economy == "l_100km" }

    /// The `range_units` the filter API understands for the volume and price ranges, or nil when the
    /// volume and price units belong to different systems (the ranges are then sent in metric).
    var rangeUnits: String? {
        switch (volume, price) {
        case ("l", "l"): return "metric"
        case ("us_gal", "us_gal"): return "us"
        case ("uk_gal", "uk_gal"): return "uk"
        default: return nil
        }
    }
}
