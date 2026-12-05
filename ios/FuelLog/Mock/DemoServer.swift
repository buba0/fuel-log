import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// An in-memory Fuel Log server for the demo mode, UI tests and screenshots. It answers the same API
/// requests as the PHP server, with simplified calculations, and keeps changes until the app quits.
final class DemoServer: Transport {
    static let address = "https://demo.fuel.example.com/"
    static let token = String(repeating: "d", count: 64)

    struct CarRow { var id: Int; var name: String; var capacity: Double; var vehicleType: String; var fuelType: String; var make: String; var model: String; var year: Int?; var engine: String; var registration: String; var metering: Bool }
    struct StationRow { var id: Int; var name: String; var location: String }
    struct FillRow { var id: Int; var carId: Int; var stationId: Int; var date: String; var liters: Double; var price: Double; var odometer: Double; var tankPercent: Double; var estimatedTank = false; var estimatedOdometer = false; var reported: Double?; var dismissed = false }
    struct TaskRow { var id: Int; var carId: Int; var name: String; var intervalKm: Double?; var intervalMonths: Int?; var notes: String }
    struct RecordRow { var id: Int; var taskId: Int; var doneAt: String; var odometer: Double?; var cost: Double?; var notes: String }
    struct TokenRow { var id: Int; var name: String; var created: String }

    var cars: [CarRow] = []
    var stations: [StationRow] = []
    var fills: [FillRow] = []
    var tasks: [TaskRow] = []
    var records: [RecordRow] = []
    var tokens: [TokenRow] = [TokenRow(id: 1, name: "iPhone", created: "2026-01-02 09:30:00")]
    var preferences: [String: Any] = ["currency": "PLN", "language": "en", "theme": "system", "units": UnitPrefs.metric.json, "default_car_id": NSNull(), "default_station_id": NSNull()]
    var latency: UInt64
    private var nextId = 1000
    private let today: String

    init(today: String = Day.today(), latency: Double = 0.35) {
        self.today = today
        self.latency = UInt64(latency * 1_000_000_000)
        seed()
    }

    // MARK: Seed data

    private func seed() {
        cars = [
            CarRow(id: 1, name: "Skoda Octavia", capacity: 50, vehicleType: "car", fuelType: "petrol", make: "Skoda", model: "Octavia", year: 2019, engine: "1.5 TSI", registration: "WX 4821K", metering: false),
            CarRow(id: 2, name: "Toyota Yaris", capacity: 36, vehicleType: "car", fuelType: "hybrid", make: "Toyota", model: "Yaris", year: 2022, engine: "1.5 Hybrid", registration: "KR 7G301", metering: true),
        ]
        stations = [
            StationRow(id: 1, name: "Orlen", location: "Main Street"),
            StationRow(id: 2, name: "Shell", location: "Ring Road"),
            StationRow(id: 3, name: "BP", location: "Airport"),
            StationRow(id: 4, name: "Circle K", location: "Old Town"),
        ]
        var random: UInt64 = 42
        func next() -> Double { random = random &* 6364136223846793005 &+ 1442695040888963407; return Double(random >> 33) / Double(1 << 31) }
        var odometer = [1: 61_200.0, 2: 18_400.0]
        var tankLiters = [1: 30.0, 2: 20.0]
        var id = 1
        // About fourteen months of history ending a few days ago, alternating vehicles. The tank level
        // before each fill-up follows from the fuel used since the previous one, so economy stays realistic.
        for step in stride(from: 420, through: 3, by: -7) {
            let carId = step % 14 == 0 ? 2 : 1
            let car = cars[carId - 1]
            let day = Day.adding(days: -step - Int(next() * 3), to: today)!
            let month = Double(Int(day.dropFirst(5).prefix(2)) ?? 1)
            let winter = cos((month - 1) / 12 * 2 * .pi) * 0.5 + 0.5
            let economy = carId == 1 ? 6.2 + winter * 0.9 + next() * 0.5 : 4.1 + winter * 0.6 + next() * 0.3
            let distance = (carId == 1 ? 430 : 520) + next() * 160
            odometer[carId]! += distance
            let used = distance * economy / 100
            let percent = max(2, ((tankLiters[carId]! - used) / car.capacity * 100).rounded())
            let before = car.capacity * percent / 100
            let liters = ((car.capacity * (0.88 + next() * 0.1) - before) * 100).rounded() / 100
            tankLiters[carId] = before + liters
            var price = 6.05 + 0.35 * sin(month / 2) + next() * 0.3 + (step < 120 ? 0.25 : 0)
            let station = 1 + Int(next() * 4) % 4
            if station == 3 { price += 0.18 }
            if station == 4 { price -= 0.08 }
            var row = FillRow(id: id, carId: carId, stationId: station, date: day, liters: liters,
                              price: (price * 1000).rounded() / 1000, odometer: (odometer[carId]! * 10).rounded() / 10, tankPercent: percent)
            if id == 9 { row.price = 0 }
            if id == 17 { row.estimatedOdometer = true }
            if carId == 2 && id % 3 == 0 { row.reported = (economy * 10).rounded() / 10 }
            fills.append(row)
            id += 1
        }
        // A fill-up whose interval economy stands out, so the alerts screen has something to review.
        let octavia = fills.indices.filter { fills[$0].carId == 1 && fills[$0].date < Day.adding(days: -30, to: today)! }
        if let flagged = octavia.last { fills[flagged].tankPercent = max(0, fills[flagged].tankPercent - 30) }
        let lastKm = { (car: Int) in self.fills.filter { $0.carId == car }.map(\.odometer).max() ?? 0 }
        tasks = [
            TaskRow(id: 1, carId: 1, name: "Oil change", intervalKm: 15_000, intervalMonths: 12, notes: "5W-30, filter"),
            TaskRow(id: 2, carId: 1, name: "Tyre rotation", intervalKm: 10_000, intervalMonths: nil, notes: ""),
            TaskRow(id: 3, carId: 2, name: "Inspection", intervalKm: nil, intervalMonths: 12, notes: "Annual technical inspection"),
            TaskRow(id: 4, carId: 2, name: "Cabin air filter", intervalKm: 20_000, intervalMonths: 24, notes: ""),
        ]
        records = [
            RecordRow(id: 1, taskId: 1, doneAt: Day.adding(days: -300, to: today)!, odometer: lastKm(1) - 14_200, cost: 420, notes: "Dealer service"),
            RecordRow(id: 2, taskId: 2, doneAt: Day.adding(days: -500, to: today)!, odometer: lastKm(1) - 11_300, cost: 120, notes: ""),
            RecordRow(id: 3, taskId: 3, doneAt: Day.adding(days: -150, to: today)!, odometer: nil, cost: 150, notes: ""),
            RecordRow(id: 4, taskId: 4, doneAt: Day.adding(days: -200, to: today)!, odometer: lastKm(2) - 6_000, cost: 89, notes: ""),
            RecordRow(id: 5, taskId: 1, doneAt: Day.adding(days: -700, to: today)!, odometer: lastKm(1) - 28_900, cost: 380, notes: ""),
        ]
    }

    // MARK: Transport

    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        if latency > 0 { try await Task.sleep(nanoseconds: latency) }
        let url = request.url!
        var query: [String: String] = [:]
        for item in URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? [] { query[item.name] = item.value ?? "" }
        var body: [String: String] = [:]
        if let data = request.httpBody, let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            for (key, value) in object {
                if let bool = value as? Bool { if bool { body[key] = "1" } }
                else if let text = value as? String { body[key] = text }
                else if let number = value as? NSNumber { body[key] = number.stringValue }
            }
        }
        let (status, object, headers) = route(request.httpMethod ?? "GET", query: query, body: body, authorization: request.value(forHTTPHeaderField: "Authorization") ?? "")
        let data: Data
        if let raw = object as? Data { data = raw } else { data = (try? JSONSerialization.data(withJSONObject: object, options: [.sortedKeys])) ?? Data() }
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: headers.merging(["Content-Type": "application/json"]) { a, _ in a })!
        return (data, response)
    }

    typealias Reply = (Int, Any, [String: String])

    private func error(_ message: String, _ status: Int = 422) -> Reply { (status, ["error": message], [:]) }

    private func route(_ method: String, query: [String: String], body: [String: String], authorization: String) -> Reply {
        guard authorization == "Bearer " + DemoServer.token else { return error("A valid API token is required.", 401) }
        let resource = query["resource"] ?? ""
        let id = Int(query["id"] ?? "")
        switch (method, resource) {
        case ("GET", ""): return statistics(query)
        case ("GET", "fill-form"): return fillForm()
        case ("GET", "cars"): return (200, ["cars": cars.map { carJSON($0, full: true) }], [:])
        case ("GET", "stations"): return (200, ["stations": stations.map { s in ["id": s.id, "name": s.name, "location": s.location, "fill_count": fills.filter { $0.stationId == s.id }.count] as [String: Any] }], [:])
        case ("GET", "settings"): return (200, settingsJSON(), [:])
        case ("GET", "tokens"): return (200, ["tokens": tokens.map { ["id": $0.id, "name": $0.name, "created_at": $0.created, "current": $0.id == 1] as [String: Any] }, "legacy": false, "legacy_current": false], [:])
        case ("GET", "alerts"): return (200, ["alerts": alerts().map(\.json)], [:])
        case ("GET", "maintenance"): return (200, maintenanceJSON(), [:])
        case ("GET", "export"): return export(query)
        case ("POST", "fillups"), ("PUT", "fillups"): return saveFill(id: method == "PUT" ? id : nil, body)
        case ("DELETE", "fillups"):
            guard let id, fills.contains(where: { $0.id == id }) else { return error("Fill-up not found.", 404) }
            fills.removeAll { $0.id == id }
            return (200, ["deleted": id], [:])
        case ("POST", "cars"), ("PUT", "cars"): return saveCar(id: method == "PUT" ? id : nil, body)
        case ("POST", "stations"), ("PUT", "stations"):
            let name = body["name", default: ""].trimmingCharacters(in: .whitespaces)
            guard !name.isEmpty else { return error("Enter a station name.") }
            if method == "PUT" {
                guard let index = stations.firstIndex(where: { $0.id == id }) else { return error("Station not found.", 404) }
                stations[index].name = name; stations[index].location = body["location"] ?? ""
                return (200, ["id": stations[index].id], [:])
            }
            let new = makeId(); stations.append(StationRow(id: new, name: name, location: body["location"] ?? ""))
            return (201, ["id": new], [:])
        case ("PUT", "settings"): return saveSettings(body)
        case ("POST", "tokens"):
            let new = makeId()
            tokens.append(TokenRow(id: new, name: body["name"] ?? "", created: today + " 12:00:00"))
            return (201, ["id": new, "token": String(repeating: "a", count: 56) + String(format: "%08x", new)], [:])
        case ("DELETE", "tokens"):
            guard let id, tokens.contains(where: { $0.id == id }) else { return error("Token not found.", 404) }
            tokens.removeAll { $0.id == id }
            return (200, ["revoked": String(id)], [:])
        case ("POST", "alerts"):
            guard let id, let alert = alerts().first(where: { $0.fillId == id }) else { return error("This alert is no longer active.") }
            guard body["fingerprint"] == alert.fingerprint else { return error("The fill-up history changed. Review the alert again.") }
            guard let index = fills.firstIndex(where: { $0.id == id }) else { return error("Fill-up not found.", 404) }
            if body["action"] == "apply", let percent = alert.suggested { fills[index].tankPercent = percent; fills[index].estimatedTank = true }
            else { fills[index].dismissed = true }
            return (200, ["id": id, "action": body["action"] ?? ""], [:])
        case ("POST", "recalculate"):
            for index in fills.indices { fills[index].dismissed = false }
            return (200, ["recalculated": true], [:])
        case ("POST", "maintenance"), ("PUT", "maintenance"): return saveTask(id: method == "PUT" ? id : nil, body)
        case ("DELETE", "maintenance"):
            guard let id, tasks.contains(where: { $0.id == id }) else { return error("Maintenance task not found.", 404) }
            tasks.removeAll { $0.id == id }; records.removeAll { $0.taskId == id }
            return (200, ["deleted": id], [:])
        case ("POST", "maintenance-done"):
            guard let id, let task = tasks.first(where: { $0.id == id }) else { return error("Maintenance task not found.", 404) }
            guard let done = body["done_at"], Day.date(done) != nil, done <= today else { return error("Enter a valid service date that is not in the future.") }
            let km = parseNumber(body["odometer"] ?? "")
            if task.intervalKm != nil && km == nil { return error("Enter the odometer reading for a task with a distance interval.") }
            let new = makeId()
            records.append(RecordRow(id: new, taskId: id, doneAt: done, odometer: km, cost: parseNumber(body["cost"] ?? ""), notes: body["notes"] ?? ""))
            return (201, ["id": new], [:])
        case ("DELETE", "maintenance-log"):
            guard let id, let record = records.first(where: { $0.id == id }) else { return error("Service record not found.", 404) }
            guard records.filter({ $0.taskId == record.taskId }).count > 1 else { return error("A task keeps at least one service record. Delete the task instead.") }
            records.removeAll { $0.id == id }
            return (200, ["deleted": id], [:])
        default:
            return error("Unknown resource.", 404)
        }
    }

    private func makeId() -> Int { nextId += 1; return nextId }

    // MARK: Statistics

    private func sortedFills() -> [FillRow] { fills.sorted { ($0.date, $0.odometer, $0.id) < ($1.date, $1.odometer, $1.id) } }

    private func car(_ id: Int) -> CarRow? { cars.first { $0.id == id } }
    private func station(_ id: Int) -> StationRow? { stations.first { $0.id == id } }

    struct Computed { var row: FillRow; var distance: Double?; var days: Double?; var economy: Double? }

    /// Interval measurements for every fill-up, attributed to the later fill-up as the server does.
    private func computed() -> [Computed] {
        var previous: [Int: FillRow] = [:]
        var result: [Computed] = []
        for row in sortedFills() {
            var item = Computed(row: row)
            if let prev = previous[row.carId] {
                item.days = Day.days(from: prev.date, to: row.date)
                let span = row.odometer - prev.odometer
                if span >= 0 { item.distance = span }
                let capacity = car(row.carId)?.capacity ?? 0
                let used = capacity * prev.tankPercent / 100 + prev.liters - capacity * row.tankPercent / 100
                if span > 0 && used > 0 { item.economy = 100 * used / span }
            }
            previous[row.carId] = row
            result.append(item)
        }
        return result
    }

    private func fillJSON(_ item: Computed) -> [String: Any] {
        let row = item.row
        let capacity = car(row.carId)?.capacity ?? 0
        return [
            "id": row.id, "car_id": row.carId, "station_id": row.stationId, "filled_at": row.date,
            "liters": String(format: "%.5f", row.liters), "price_per_liter": String(format: "%.7f", row.price),
            "total_paid": String(format: "%.2f", (row.liters * row.price * 100).rounded() / 100),
            "odometer_km": String(format: "%.5f", row.odometer), "tank_before_percent": String(format: "%.2f", row.tankPercent),
            "tank_capacity_liters": String(format: "%.5f", capacity), "tank_before_liters": String(format: "%.5f", capacity * row.tankPercent / 100),
            "anomaly_dismissed": row.dismissed ? 1 : 0, "estimated_tank": row.estimatedTank ? 1 : 0, "estimated_odometer": row.estimatedOdometer ? 1 : 0,
            "reported_consumption": row.reported.map { $0 as Any } ?? NSNull(), "car_name": car(row.carId)?.name ?? "",
            "fuel_type": car(row.carId)?.fuelType ?? "other", "station_name": station(row.stationId)?.name ?? "",
            "calculated_distance_km": item.distance.map { $0 as Any } ?? NSNull(),
            "calculated_interval_days": item.days.map { $0 as Any } ?? NSNull(),
            "calculated_consumption_l_100km": item.economy.map { $0 as Any } ?? NSNull(),
        ]
    }

    private func select(_ query: [String: String]) -> Result<[Computed], DemoError> {
        let from = query["from"] ?? "", to = query["to"] ?? ""
        let carId = Int(query["car_id"] ?? "")
        if (!from.isEmpty && Day.date(from) == nil) || (!to.isEmpty && Day.date(to) == nil) || (!from.isEmpty && !to.isEmpty && from > to) {
            return .failure(DemoError(message: "Invalid ISO date range.", status: 400))
        }
        var rows = computed().filter { (from.isEmpty || $0.row.date >= from) && (to.isEmpty || $0.row.date <= to) && (carId == nil || $0.row.carId == carId) }
        let units: UnitPrefs
        switch query["range_units"] ?? "metric" {
        case "us": units = .us
        case "uk": units = .uk
        case "metric": units = .metric
        default: return .failure(DemoError(message: "Choose metric, US or UK units for the ranges.", status: 400))
        }
        if let station = query["station_id"], !station.isEmpty {
            guard let id = Int(station), id > 0 else { return .failure(DemoError(message: "Choose a valid station.", status: 400)) }
            rows = rows.filter { $0.row.stationId == id }
        }
        if let fuel = query["fuel_type"], !fuel.isEmpty {
            guard Car.fuelTypes.contains(fuel) else { return .failure(DemoError(message: "Choose a valid fuel type.", status: 400)) }
            rows = rows.filter { car($0.row.carId)?.fuelType == fuel }
        }
        if let flag = query["flag"], !flag.isEmpty {
            let alertIds = Set(alerts().map(\.fillId))
            switch flag {
            case "alert": rows = rows.filter { alertIds.contains($0.row.id) }
            case "estimated": rows = rows.filter { $0.row.estimatedTank || $0.row.estimatedOdometer }
            case "gifted": rows = rows.filter { $0.row.price == 0 }
            case "paid": rows = rows.filter { $0.row.price > 0 }
            default: return .failure(DemoError(message: "Choose a valid kind of fill-up.", status: 400))
            }
        }
        for (name, places) in [("volume", 2.0), ("price", 3.0), ("total", 2.0)] {
            let lo = query["min_" + name].flatMap(parseNumber), hi = query["max_" + name].flatMap(parseNumber)
            if (lo ?? 0) < 0 || (hi ?? 0) < 0 { return .failure(DemoError(message: "Enter zero or a positive number for each range.", status: 400)) }
            if let lo, let hi, lo > hi { return .failure(DemoError(message: "Enter each range with the minimum at or below the maximum.", status: 400)) }
            guard lo != nil || hi != nil else { continue }
            let scale = pow(10, places)
            rows = rows.filter { item in
                var value: Double
                switch name {
                case "volume": value = units.volume(item.row.liters) ?? 0
                case "price": value = units.price(item.row.price) ?? 0
                default: value = (item.row.liters * item.row.price * 100).rounded() / 100
                }
                value = (value * scale).rounded() / scale
                return (lo == nil || value >= lo!) && (hi == nil || value <= hi!)
            }
        }
        return .success(rows)
    }

    struct DemoError: Error { var message: String; var status: Int }

    private func statistics(_ query: [String: String]) -> Reply {
        let rows: [Computed]
        switch select(query) {
        case .success(let selected): rows = selected
        case .failure(let failure): return error(failure.message, failure.status)
        }
        let liters = rows.reduce(0) { $0 + $1.row.liters }
        let paid = rows.reduce(0) { $0 + ($1.row.liters * $1.row.price * 100).rounded() / 100 }
        let paidLiters = rows.filter { $0.row.price > 0 }.reduce(0) { $0 + $1.row.liters }
        let distances = rows.compactMap(\.distance), days = rows.compactMap(\.days)
        let economies = rows.compactMap(\.economy)
        let economyDistance = rows.filter { $0.economy != nil }.reduce(0) { $0 + ($1.distance ?? 0) }
        var used = 0.0
        for item in rows { if let economy = item.economy { used += economy * (item.distance ?? 0) / 100 } }
        let distance = distances.isEmpty ? nil : distances.reduce(0, +)
        func value(_ v: Double?) -> Any { v.map { $0 as Any } ?? NSNull() }
        let stats: [String: Any] = [
            "fill_count": rows.count, "total_liters": liters, "total_paid": (paid * 100).rounded() / 100,
            "distance_km": value(distance), "avg_distance_km": value(distances.isEmpty ? nil : distance! / Double(distances.count)),
            "avg_days": value(days.isEmpty ? nil : days.reduce(0, +) / Double(days.count)),
            "avg_consumption": value(economyDistance > 0 ? 100 * used / economyDistance : nil),
            "best_consumption": value(economies.min()), "worst_consumption": value(economies.max()),
            "avg_price_per_liter": value(paidLiters > 0 ? paid / paidLiters : nil),
            "cost_per_km": value((distance ?? 0) > 0 ? paid / distance! : nil), "interval_count": days.count,
        ]
        var filters: [String: Any] = [:]
        for key in ["station_id", "fuel_type", "flag", "min_volume", "max_volume", "min_price", "max_price", "min_total", "max_total"] {
            filters[key] = query[key].flatMap { $0.isEmpty ? nil : $0 } ?? NSNull()
        }
        let units = currentUnits()
        let unitLabels: [String: Any] = ["distance": units.distanceLabel, "volume": units.volumeLabel, "economy": units.economyLabel]
        let fillups: [[String: Any]] = rows.map(fillJSON)
        var response: [String: Any] = ["version": 1, "user": "demo", "units": unitLabels, "statistics": stats, "fillups": fillups, "filters": filters]
        response["currency"] = preferences["currency"] as? String ?? "PLN"
        return (200, response, [:])
    }

    private func currentUnits() -> UnitPrefs {
        UnitPrefs(json: .object(((preferences["units"] as? [String: String]) ?? [:]).mapValues { JSON.string($0) }))
    }

    private func fillForm() -> Reply {
        var history: [String: Any] = [:]
        for car in cars {
            history[String(car.id)] = sortedFills().filter { $0.carId == car.id }.map { ["date": $0.date, "km": $0.odometer] }
        }
        let latest = sortedFills().last
        let carRows: [[String: Any]] = cars.map { carJSON($0, full: false) }
        let stationRows: [[String: Any]] = stations.map { ["id": $0.id, "name": $0.name, "location": $0.location] }
        var defaults: [String: Any] = [:]
        defaults["car_id"] = (preferences["default_car_id"] as? Int) ?? latest?.carId ?? NSNull()
        defaults["station_id"] = (preferences["default_station_id"] as? Int) ?? latest?.stationId ?? NSNull()
        defaults["price"] = latest.map { String(format: "%.7f", $0.price) } ?? NSNull()
        var response: [String: Any] = ["cars": carRows, "stations": stationRows, "defaults": defaults, "history": history]
        response["currency"] = preferences["currency"] as? String ?? "PLN"
        return (200, response, [:])
    }

    private func carJSON(_ car: CarRow, full: Bool) -> [String: Any] {
        var json: [String: Any] = ["id": car.id, "name": car.name, "tank_capacity_liters": String(format: "%.5f", car.capacity), "fuel_metering": car.metering ? 1 : 0]
        if full {
            json.merge(["vehicle_type": car.vehicleType, "fuel_type": car.fuelType, "make": car.make, "model": car.model,
                        "model_year": car.year.map { $0 as Any } ?? NSNull(), "engine": car.engine, "registration": car.registration,
                        "fill_count": fills.filter { $0.carId == car.id }.count]) { a, _ in a }
        }
        return json
    }

    private func saveFill(id: Int?, _ body: [String: String]) -> Reply {
        guard let carId = Int(body["car_id"] ?? ""), car(carId) != nil, let stationId = Int(body["station_id"] ?? ""), station(stationId) != nil,
              let date = body["filled_at"], Day.date(date) != nil else { return error("Choose a vehicle, station and valid fill-up date.") }
        guard let liters = parseNumber(body["volume"] ?? ""), liters > 0 else { return error("Check the value entered for Fuel added.") }
        guard let price = parseNumber(body["price"] ?? ""), price >= 0 else { return error("Check the value entered for Price per unit.") }
        guard let odometer = parseNumber(body["odometer"] ?? ""), odometer >= 0 else { return error("Check the value entered for Odometer.") }
        let tank = parseNumber(body["tank_level"] ?? "0") ?? 0
        guard (0...100).contains(tank) else { return error("Check the value entered for Tank level.") }
        let others = fills.filter { $0.carId == carId && $0.id != id }
        if others.contains(where: { ($0.date < date && $0.odometer > odometer) || ($0.date > date && $0.odometer < odometer) }) {
            return error("The odometer reading conflicts with another fill-up for this vehicle. Check the date and reading.")
        }
        var row = FillRow(id: id ?? makeId(), carId: carId, stationId: stationId, date: date, liters: liters, price: price, odometer: odometer, tankPercent: tank)
        row.reported = parseNumber(body["reported_consumption"] ?? "")
        row.estimatedOdometer = body["estimated_odometer"] == "1"
        if let id {
            guard let index = fills.firstIndex(where: { $0.id == id }) else { return error("Fill-up not found.", 404) }
            row.dismissed = fills[index].dismissed
            fills[index] = row
            return (200, ["id": id], [:])
        }
        fills.append(row)
        return (201, ["id": row.id], [:])
    }

    private func saveCar(id: Int?, _ body: [String: String]) -> Reply {
        let name = body["name", default: ""].trimmingCharacters(in: .whitespaces)
        guard !name.isEmpty, name.count <= 100 else { return error("Enter a vehicle name up to 100 characters.") }
        guard let capacity = parseNumber(body["capacity"] ?? ""), capacity > 0 else { return error("Enter the tank capacity.") }
        let year = body["model_year"].flatMap { Int($0) }
        let row = CarRow(id: id ?? makeId(), name: name, capacity: capacity, vehicleType: body["vehicle_type"] ?? "car", fuelType: body["fuel_type"] ?? "petrol",
                         make: body["make"] ?? "", model: body["model"] ?? "", year: year, engine: body["engine"] ?? "", registration: body["registration"] ?? "",
                         metering: body["fuel_metering"] == "1")
        if let id {
            guard let index = cars.firstIndex(where: { $0.id == id }) else { return error("Vehicle not found.", 404) }
            cars[index] = row
            return (200, ["id": id], [:])
        }
        cars.append(row)
        return (201, ["id": row.id], [:])
    }

    private func settingsJSON() -> [String: Any] {
        var json = preferences
        let units = currentUnits()
        json["preset"] = units.preset
        json["presets"] = Dictionary(uniqueKeysWithValues: UnitPrefs.presets.map { ($0.id, $0.units.json) })
        json["unit_options"] = UnitPrefs.options.mapValues { Dictionary(uniqueKeysWithValues: $0.map { ($0.code, $0.label) }) }
        return json
    }

    private func saveSettings(_ body: [String: String]) -> Reply {
        let currency = (body["currency"] ?? "").uppercased()
        guard currency.range(of: "^[A-Z]{3}$", options: .regularExpression) != nil else { return error("Choose a unit preset and enter a three-letter currency code.") }
        guard ["en", "pl"].contains(body["language"] ?? "") else { return error("Choose English or Polish.") }
        guard Preferences.themes.contains(body["theme"] ?? "") else { return error("Choose a valid theme.") }
        let preset = body["preset"] ?? ""
        var units: UnitPrefs
        if preset == "custom" {
            units = UnitPrefs(distance: body["distance"] ?? "", volume: body["volume"] ?? "", economy: body["economy"] ?? "", price: body["price"] ?? "")
            for (key, value) in units.json where !(UnitPrefs.options[key]?.contains { $0.code == value } ?? false) {
                return error("Choose a valid unit for each measurement.")
            }
        } else if let match = UnitPrefs.presets.first(where: { $0.id == preset }) {
            units = match.units
        } else {
            return error("Choose a unit preset and enter a three-letter currency code.")
        }
        preferences = ["currency": currency, "language": body["language"]!, "theme": body["theme"]!, "units": units.json,
                       "default_car_id": Int(body["default_car_id"] ?? "").map { $0 as Any } ?? NSNull(),
                       "default_station_id": Int(body["default_station_id"] ?? "").map { $0 as Any } ?? NSNull()]
        return (200, settingsJSON(), [:])
    }

    // MARK: Alerts

    struct Alert {
        var fillId: Int; var carId: Int; var date: String; var previous: Int; var current: Double; var average: Double
        var days: Double; var averageDays: Double; var suggested: Double?; var fingerprint: String; var carName: String; var stationName: String
        var json: [String: Any] {
            ["fill_id": fillId, "car_id": carId, "filled_at": date, "previous_fill_id": previous, "current_economy": current, "avg_economy": average,
             "interval_days": days, "avg_days": averageDays, "suspected_missing": days > averageDays * 1.6,
             "suggested_percent": suggested.map { $0 as Any } ?? NSNull(), "suggested_liters": suggested.map { $0 * 0.5 as Any } ?? NSNull(),
             "car_name": carName, "station_name": stationName, "fingerprint": fingerprint]
        }
    }

    /// Fill-ups whose interval economy is at least 20% above the vehicle's average.
    private func alerts() -> [Alert] {
        let items = computed()
        var result: [Alert] = []
        for car in cars {
            let rows = items.filter { $0.row.carId == car.id }
            let economies = rows.compactMap(\.economy)
            let days = rows.compactMap(\.days)
            guard economies.count >= 3 else { continue }
            let average = economies.reduce(0, +) / Double(economies.count)
            let averageDays = days.reduce(0, +) / Double(max(1, days.count))
            let fingerprint = String(format: "%016llx", UInt64(truncatingIfNeeded: rows.map { $0.row.id &* 31 &+ Int($0.row.odometer) }.reduce(7, &+)))
            for (index, item) in rows.enumerated() where index > 0 {
                guard let economy = item.economy, economy > average * 1.2, !item.row.dismissed else { continue }
                result.append(Alert(fillId: item.row.id, carId: car.id, date: item.row.date, previous: rows[index - 1].row.id, current: economy, average: average,
                                    days: item.days ?? 0, averageDays: averageDays, suggested: min(100, item.row.tankPercent + 25), fingerprint: fingerprint,
                                    carName: car.name, stationName: station(item.row.stationId)?.name ?? ""))
            }
        }
        return result.sorted { $0.date > $1.date }
    }

    // MARK: Maintenance

    private func saveTask(id: Int?, _ body: [String: String]) -> Reply {
        guard let carId = Int(body["car_id"] ?? ""), car(carId) != nil else { return error("Choose a vehicle.") }
        let name = body["name", default: ""].trimmingCharacters(in: .whitespaces)
        guard !name.isEmpty, name.count <= 100 else { return error("Enter a task name up to 100 characters.") }
        let km = parseNumber(body["interval_distance"] ?? "")
        let months = Int(body["interval_months"] ?? "")
        guard km != nil || months != nil else { return error("Enter a distance interval, a time interval, or both.") }
        if let months, !(1...600).contains(months) { return error("Enter a time interval between 1 and 600 months.") }
        let row = TaskRow(id: id ?? makeId(), carId: carId, name: name, intervalKm: km, intervalMonths: months, notes: body["notes"] ?? "")
        if let id {
            guard let index = tasks.firstIndex(where: { $0.id == id }) else { return error("Maintenance task not found.", 404) }
            tasks[index] = row
            return (200, ["id": id], [:])
        }
        let done = body["last_done_at"].flatMap { $0.isEmpty ? nil : $0 } ?? today
        guard Day.date(done) != nil, done <= today else { return error("Enter a valid service date that is not in the future.") }
        let odometer = parseNumber(body["odometer"] ?? "")
        if km != nil && odometer == nil { return error("Enter the odometer reading for a task with a distance interval.") }
        tasks.append(row)
        records.append(RecordRow(id: makeId(), taskId: row.id, doneAt: done, odometer: odometer, cost: nil, notes: ""))
        return (201, ["id": row.id], [:])
    }

    private func maintenanceJSON() -> [String: Any] {
        func value(_ v: Any?) -> Any { v ?? NSNull() }
        var rows: [[String: Any]] = []
        for task in tasks {
            let history = records.filter { $0.taskId == task.id }.sorted { ($0.doneAt, $0.id) > ($1.doneAt, $1.id) }
            let last = history.first
            let readings = fills.filter { $0.carId == task.carId }.sorted { $0.date < $1.date }
            var current = readings.last.map { ($0.odometer, $0.date) }
            if let km = last?.odometer, km > (current?.0 ?? -1) { current = (km, last!.doneAt) }
            let dueKm = task.intervalKm.flatMap { interval in last?.odometer.map { $0 + interval } }
            let remainingKm = dueKm.flatMap { due in current.map { due - $0.0 } }
            var dueDate: String?
            if let months = task.intervalMonths, let done = last?.doneAt, let date = Day.local(done),
               let due = Calendar(identifier: .gregorian).date(byAdding: .month, value: months, to: date) { dueDate = Day.string(due) }
            let remainingDays = dueDate.flatMap { Day.days(from: today, to: $0) }
            var status = "unknown"
            if remainingKm != nil || remainingDays != nil {
                let soonKm = task.intervalKm.map { min(1000, $0 * 0.1) } ?? 0
                let soonDays = task.intervalMonths.map { max(1, min(30, Double($0) * 30.4 * 0.1)) } ?? 0
                if (remainingKm ?? 1) <= 0 || (remainingDays ?? 1) <= 0 { status = "overdue" }
                else if (remainingKm.map { $0 <= soonKm } ?? false) || (remainingDays.map { $0 <= soonDays } ?? false) { status = "soon" }
                else { status = "ok" }
            }
            rows.append([
                "id": task.id, "car_id": task.carId, "car_name": car(task.carId)?.name ?? "", "name": task.name,
                "interval_km": value(task.intervalKm.map { String(format: "%.3f", $0) }), "interval_months": value(task.intervalMonths), "notes": task.notes,
                "last_done_at": value(last?.doneAt), "last_done_km": value(last?.odometer), "current_km": value(current?.0), "current_km_date": value(current?.1),
                "due_km": value(dueKm), "remaining_km": value(remainingKm), "due_date": value(dueDate), "remaining_days": value(remainingDays), "status": status,
                "history": history.map { ["id": $0.id, "task_id": $0.taskId, "done_at": $0.doneAt, "odometer_km": value($0.odometer.map { String(format: "%.5f", $0) }),
                                          "cost": value($0.cost.map { String(format: "%.2f", $0) }), "notes": $0.notes] as [String: Any] },
            ])
        }
        let rank = ["overdue": 0, "soon": 1, "ok": 2, "unknown": 3]
        rows.sort { (rank[$0["status"] as! String] ?? 3, $0["id"] as! Int) < (rank[$1["status"] as! String] ?? 3, $1["id"] as! Int) }
        return ["tasks": rows, "soon_km": 1000, "soon_days": 30]
    }

    // MARK: Export

    private func export(_ query: [String: String]) -> Reply {
        let rows: [Computed]
        switch select(query) {
        case .success(let selected): rows = selected
        case .failure(let failure): return error(failure.message, failure.status)
        }
        let format = query["format"] ?? "csv"
        guard ["csv", "xlsx", "txt", "docx", "json"].contains(format) else { return error("Choose csv, xlsx, txt, docx or json.", 400) }
        var text = "Date,Vehicle,Station,Litres,Price,Total,Odometer\n"
        for item in rows.sorted(by: { $0.row.date > $1.row.date }) {
            let r = item.row
            text += "\(r.date),\(car(r.carId)?.name ?? ""),\(station(r.stationId)?.name ?? ""),\(r.liters),\(r.price),\(String(format: "%.2f", r.liters * r.price)),\(r.odometer)\n"
        }
        return (200, Data(text.utf8), ["Content-Disposition": "attachment; filename=\"fuel-log-\(today).\(format)\"", "X-Fuel-Log-Filters": "1"])
    }
}
