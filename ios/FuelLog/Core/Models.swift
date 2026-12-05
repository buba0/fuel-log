import Foundation

/// A calendar day as the server stores it ("YYYY-MM-DD"), independent of time zones.
enum Day {
    static let formatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.timeZone = TimeZone(identifier: "UTC")
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter
    }()

    /// Noon UTC of the day, so it never shifts across midnight in any time zone.
    static func date(_ text: String) -> Date? {
        guard text.count >= 10, let day = formatter.date(from: String(text.prefix(10))) else { return nil }
        return day.addingTimeInterval(12 * 3600)
    }

    /// The local calendar day of `date` as "YYYY-MM-DD".
    static func string(_ date: Date, calendar: Calendar = .current) -> String {
        let parts = calendar.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", parts.year ?? 1970, parts.month ?? 1, parts.day ?? 1)
    }

    /// A local date at noon for a server day, for date pickers.
    static func local(_ text: String, calendar: Calendar = .current) -> Date? {
        let parts = text.prefix(10).split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return nil }
        return calendar.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2], hour: 12))
    }

    static func today(calendar: Calendar = .current) -> String { string(Date(), calendar: calendar) }

    static func days(from start: String, to end: String) -> Double? {
        guard let a = date(start), let b = date(end) else { return nil }
        return b.timeIntervalSince(a) / 86400
    }

    static func adding(days: Int, to text: String) -> String? {
        guard let date = date(text) else { return nil }
        return formatter.string(from: date.addingTimeInterval(Double(days) * 86400))
    }
}

struct Statistics: Equatable {
    var fillCount = 0
    var totalLiters = 0.0
    var totalPaid = 0.0
    var distanceKm: Double?
    var avgDistanceKm: Double?
    var avgDays: Double?
    var avgConsumption: Double?
    var bestConsumption: Double?
    var worstConsumption: Double?
    var avgPricePerLiter: Double?
    var costPerKm: Double?

    init() {}

    init(json: JSON) {
        fillCount = json["fill_count"].int ?? 0
        totalLiters = json["total_liters"].double ?? 0
        totalPaid = json["total_paid"].double ?? 0
        distanceKm = json["distance_km"].double
        avgDistanceKm = json["avg_distance_km"].double
        avgDays = json["avg_days"].double
        avgConsumption = json["avg_consumption"].double
        bestConsumption = json["best_consumption"].double
        worstConsumption = json["worst_consumption"].double
        avgPricePerLiter = json["avg_price_per_liter"].double
        costPerKm = json["cost_per_km"].double
    }
}

struct Fillup: Identifiable, Hashable {
    var id: Int
    var carId: Int
    var stationId: Int
    var filledAt: String
    var liters: Double
    var pricePerLiter: Double
    var totalPaid: Double
    var odometerKm: Double?
    var tankBeforePercent: Double?
    var tankCapacityLiters: Double?
    var tankBeforeLiters: Double?
    var anomalyDismissed: Bool
    var estimatedTank: Bool
    var estimatedOdometer: Bool
    var reportedConsumption: Double?
    var carName: String
    var fuelType: String
    var stationName: String
    var distanceKm: Double?
    var intervalDays: Double?
    var economy: Double?

    init(json: JSON) {
        id = json["id"].int ?? 0
        carId = json["car_id"].int ?? 0
        stationId = json["station_id"].int ?? 0
        filledAt = String(json["filled_at"].string.prefix(10))
        liters = json["liters"].double ?? 0
        pricePerLiter = json["price_per_liter"].double ?? 0
        totalPaid = json["total_paid"].double ?? ((liters * pricePerLiter) * 100).rounded() / 100
        odometerKm = json["odometer_km"].double
        tankBeforePercent = json["tank_before_percent"].double
        tankCapacityLiters = json["tank_capacity_liters"].double
        tankBeforeLiters = json["tank_before_liters"].double
        anomalyDismissed = json["anomaly_dismissed"].bool
        estimatedTank = json["estimated_tank"].bool
        estimatedOdometer = json["estimated_odometer"].bool
        reportedConsumption = json["reported_consumption"].double
        carName = json["car_name"].string
        fuelType = json["fuel_type"].optionalString ?? "other"
        stationName = json["station_name"].string
        distanceKm = json["calculated_distance_km"].double
        intervalDays = json["calculated_interval_days"].double
        economy = json["calculated_consumption_l_100km"].double
    }

    var date: Date { Day.date(filledAt) ?? .distantPast }
    var month: String { String(filledAt.prefix(7)) }
    var gifted: Bool { pricePerLiter == 0 }
    var estimated: Bool { estimatedTank || estimatedOdometer }
}

/// GET ?page=api&format=json
struct Snapshot: Equatable {
    var user = ""
    var currency = ""
    var statistics = Statistics()
    var fillups: [Fillup] = []
    /// False when the server ignored the fill-up filters (older servers omit the `filters` echo).
    var filtersApplied = true

    init() {}

    init?(json: JSON) {
        guard let rows = json["fillups"].array, json["statistics"].object != nil else { return nil }
        user = json["user"].string
        currency = json["currency"].string
        statistics = Statistics(json: json["statistics"])
        fillups = rows.map(Fillup.init(json:))
        filtersApplied = json["filters"].exists
    }
}

struct Car: Identifiable, Hashable {
    static let vehicleTypes = ["car", "moped", "motorcycle", "truck", "van", "other"]
    static let fuelTypes = ["petrol", "diesel", "lpg", "hybrid", "electric", "other"]

    var id: Int = 0
    var name = ""
    var capacityLiters: Double?
    var vehicleType = "car"
    var fuelType = "petrol"
    var make = ""
    var model = ""
    var modelYear: Int?
    var engine = ""
    var registration = ""
    var fuelMetering = false
    var fillCount = 0

    init() {}

    init(json: JSON) {
        id = json["id"].int ?? 0
        name = json["name"].string
        capacityLiters = json["tank_capacity_liters"].double
        vehicleType = json["vehicle_type"].optionalString ?? "car"
        fuelType = json["fuel_type"].optionalString ?? "other"
        make = json["make"].string
        model = json["model"].string
        modelYear = json["model_year"].int
        engine = json["engine"].string
        registration = json["registration"].string
        fuelMetering = json["fuel_metering"].bool
        fillCount = json["fill_count"].int ?? 0
    }

    /// "Toyota Corolla 2019 · WX 12345"
    var subtitle: String {
        let model = [make, self.model, modelYear.map(String.init) ?? ""].filter { !$0.isEmpty }.joined(separator: " ")
        return [model, registration].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    var symbol: String {
        switch vehicleType {
        case "moped": return "scooter"
        case "motorcycle": return "motorcycle"
        case "truck": return "truck.box.fill"
        case "van": return "bus.fill"
        case "other": return "steeringwheel"
        default: return fuelType == "electric" ? "bolt.car.fill" : "car.fill"
        }
    }
}

struct Station: Identifiable, Hashable {
    var id: Int = 0
    var name = ""
    var location = ""
    var fillCount = 0

    init() {}

    init(json: JSON) {
        id = json["id"].int ?? 0
        name = json["name"].string
        location = json["location"].string
        fillCount = json["fill_count"].int ?? 0
    }

    var title: String { location.isEmpty ? name : name + " · " + location }
}

struct OdometerReading: Equatable { var date: String; var km: Double }

/// GET ?page=api&resource=fill-form
struct FillForm: Equatable {
    var cars: [Car] = []
    var stations: [Station] = []
    var currency = ""
    var defaultCarId: Int?
    var defaultStationId: Int?
    var lastPrice: Double?
    var history: [Int: [OdometerReading]] = [:]

    init() {}

    init?(json: JSON) {
        guard let cars = json["cars"].array, let stations = json["stations"].array else { return nil }
        self.cars = cars.map(Car.init(json:))
        self.stations = stations.map(Station.init(json:))
        currency = json["currency"].string
        defaultCarId = json["defaults"]["car_id"].int
        defaultStationId = json["defaults"]["station_id"].int
        lastPrice = json["defaults"]["price"].double
        for (key, rows) in json["history"].object ?? [:] {
            guard let id = Int(key) else { continue }
            history[id] = rows.items.compactMap { row in
                row["km"].double.map { OdometerReading(date: row["date"].string, km: $0) }
            }.sorted { $0.date < $1.date }
        }
    }
}

/// GET ?page=api&resource=settings
struct Preferences: Equatable {
    static let themes = ["system", "light", "dark"]
    static let languages = ["en", "pl"]

    var currency = "PLN"
    var language = "en"
    var theme = "system"
    var units = UnitPrefs.metric
    var defaultCarId: Int?
    var defaultStationId: Int?

    init() {}

    init(json: JSON) {
        currency = json["currency"].optionalString ?? "PLN"
        language = json["language"].optionalString ?? "en"
        theme = json["theme"].optionalString ?? "system"
        units = UnitPrefs(json: json["units"])
        defaultCarId = json["default_car_id"].int
        defaultStationId = json["default_station_id"].int
    }

    var body: Data {
        var fields: [String: Any?] = [
            "currency": currency, "language": language, "theme": theme, "preset": units.preset,
            "default_car_id": defaultCarId.map(String.init) ?? "",
            "default_station_id": defaultStationId.map(String.init) ?? "",
        ]
        for (key, value) in units.json { fields[key] = value }
        return JSON.body(fields)
    }
}

struct APIToken: Identifiable, Hashable {
    var id: String
    var name: String
    var createdAt: String
    var current: Bool
}

struct TokenList: Equatable {
    var tokens: [APIToken] = []
    var legacy = false
    var legacyCurrent = false

    init() {}

    init?(json: JSON) {
        guard let rows = json["tokens"].array else { return nil }
        tokens = rows.map { APIToken(id: $0["id"].string, name: $0["name"].string, createdAt: $0["created_at"].string, current: $0["current"].bool) }
        legacy = json["legacy"].bool
        legacyCurrent = json["legacy_current"].bool
    }
}

struct FuelAlert: Identifiable, Hashable {
    var id: Int { fillId }
    var fillId: Int
    var carId: Int
    var carName: String
    var stationName: String
    var filledAt: String
    var previousFillId: Int?
    var currentEconomy: Double?
    var avgEconomy: Double?
    var intervalDays: Double?
    var avgDays: Double?
    var suspectedMissing: Bool
    var suggestedPercent: Double?
    var suggestedLiters: Double?
    var fingerprint: String

    init(json: JSON) {
        fillId = json["fill_id"].int ?? 0
        carId = json["car_id"].int ?? 0
        carName = json["car_name"].string
        stationName = json["station_name"].string
        filledAt = json["filled_at"].string
        previousFillId = json["previous_fill_id"].int
        currentEconomy = json["current_economy"].double
        avgEconomy = json["avg_economy"].double
        intervalDays = json["interval_days"].double
        avgDays = json["avg_days"].double
        suspectedMissing = json["suspected_missing"].bool
        suggestedPercent = json["suggested_percent"].double
        suggestedLiters = json["suggested_liters"].double
        fingerprint = json["fingerprint"].string
    }
}

struct ServiceRecord: Identifiable, Hashable {
    var id: Int
    var doneAt: String
    var odometerKm: Double?
    var cost: Double?
    var notes: String

    init(json: JSON) {
        id = json["id"].int ?? 0
        doneAt = json["done_at"].string
        odometerKm = json["odometer_km"].double
        cost = json["cost"].double
        notes = json["notes"].string
    }
}

struct MaintenanceTask: Identifiable, Hashable {
    var id: Int
    var carId: Int
    var carName: String
    var name: String
    var intervalKm: Double?
    var intervalMonths: Int?
    var notes: String
    var lastDoneAt: String?
    var lastDoneKm: Double?
    var currentKm: Double?
    var currentKmDate: String?
    var dueKm: Double?
    var remainingKm: Double?
    var dueDate: String?
    var remainingDays: Double?
    var status: String
    var history: [ServiceRecord]

    init(json: JSON) {
        id = json["id"].int ?? 0
        carId = json["car_id"].int ?? 0
        carName = json["car_name"].string
        name = json["name"].string
        intervalKm = json["interval_km"].double
        intervalMonths = json["interval_months"].int
        notes = json["notes"].string
        lastDoneAt = json["last_done_at"].optionalString
        lastDoneKm = json["last_done_km"].double
        currentKm = json["current_km"].double
        currentKmDate = json["current_km_date"].optionalString
        dueKm = json["due_km"].double
        remainingKm = json["remaining_km"].double
        dueDate = json["due_date"].optionalString
        remainingDays = json["remaining_days"].double
        status = json["status"].optionalString ?? "unknown"
        history = json["history"].items.map(ServiceRecord.init(json:))
    }

    /// How much of the interval is used up, 0...1 (more than 1 when overdue), by whichever limit is closer.
    var progress: Double? {
        var values: [Double] = []
        if let interval = intervalKm, interval > 0, let remaining = remainingKm { values.append(1 - remaining / interval) }
        if let months = intervalMonths, months > 0, let remaining = remainingDays {
            values.append(1 - remaining / (Double(months) * 30.4375))
        }
        return values.max().map { max(0, $0) }
    }

    var statusRank: Int { ["overdue": 0, "soon": 1, "ok": 2].first { $0.key == status }?.value ?? 3 }
}

struct MaintenanceList: Equatable {
    var tasks: [MaintenanceTask] = []
    var soonKm: Double = 1000
    var soonDays: Double = 30

    init() {}

    init?(json: JSON) {
        guard let rows = json["tasks"].array else { return nil }
        tasks = rows.map(MaintenanceTask.init(json:))
        soonKm = json["soon_km"].double ?? 1000
        soonDays = json["soon_days"].double ?? 30
    }

    var dueCount: Int { tasks.filter { $0.status == "overdue" || $0.status == "soon" }.count }
}
