import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

enum APIError: LocalizedError, Equatable {
    case invalidAddress(String)
    case unauthorized
    case redirect
    case server(status: Int, message: String)
    case transport(String, write: Bool)
    case outdated
    case unexpected(String)

    var errorDescription: String? {
        switch self {
        case .invalidAddress(let message): return L(message)
        case .unauthorized: return L("Your API token was rejected. Connect again with a valid token.")
        case .redirect: return L("The server tried to redirect the request. Check the server address (http vs https, trailing path).")
        case .server(let status, let message):
            return message.isEmpty ? String(format: L("Server returned HTTP %d. Check the server address."), status) : L(message)
        case .transport(let message, let write):
            let text = L("Could not reach the server: ") + message
            return write ? text + "\n" + L("The change may or may not have been saved. Refresh history before trying again.") : text
        case .outdated: return L("Update the Fuel Log server to use this feature.")
        case .unexpected(let message): return L(message)
        }
    }

    var status: Int? { if case .server(let status, _) = self { return status }; return nil }
}

/// Sends a request and returns the raw response. The app uses URLSession without redirects; tests and
/// the demo mode use an in-memory server.
protocol Transport: AnyObject {
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse)
}

/// Checks a server address the way the desktop client does: HTTPS unless the host is local, no
/// credentials, query or fragment.
enum ServerAddress {
    static func validate(_ raw: String) throws -> URL {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let parts = URLComponents(string: text), let scheme = parts.scheme?.lowercased(), let host = parts.host, !host.isEmpty,
              parts.user == nil, parts.password == nil, parts.query == nil, parts.fragment == nil, let url = parts.url else {
            throw APIError.invalidAddress("Enter a server URL such as https://fuel.example.com/ without credentials or query parameters.")
        }
        guard scheme == "https" || (scheme == "http" && isLocal(host)) else {
            throw APIError.invalidAddress("Use HTTPS for non-local servers.")
        }
        return url
    }

    /// Private IPv4 addresses, localhost, .local and .home names, and single-label hosts.
    static func isLocal(_ host: String) -> Bool {
        let h = host.lowercased()
        if h == "localhost" || h.hasSuffix(".local") || h.hasSuffix(".home") || !h.contains(".") { return true }
        let octets = h.split(separator: ".", omittingEmptySubsequences: false).map { Int($0) }
        guard octets.count == 4, octets.allSatisfy({ $0 != nil && (0...255).contains($0!) }) else { return false }
        let o = octets.map { $0! }
        return o[0] == 10 || o[0] == 127 || (o[0] == 192 && o[1] == 168) || (o[0] == 172 && (16...31).contains(o[1]))
    }

    static func validToken(_ token: String) -> Bool {
        token.range(of: "^[a-f0-9]{64}$", options: .regularExpression) != nil
    }
}

/// A fill-up as the API stores it: canonical units, server day.
struct FillDraft: Equatable {
    var carId: Int
    var stationId: Int
    var filledAt: String
    var liters: Double
    var pricePerLiter: Double
    var odometerKm: Double
    var tankLevel: Double
    var reportedConsumption: Double?
    var estimatedOdometer = false

    var body: Data {
        var fields: [String: Any?] = [
            "car_id": String(carId), "station_id": String(stationId), "filled_at": filledAt,
            "volume": apiNumber(liters), "price": apiNumber(pricePerLiter), "odometer": apiNumber(odometerKm),
            "tank_level": apiNumber(tankLevel), "estimated_odometer": estimatedOdometer ? "1" : "0",
        ]
        if let reportedConsumption { fields["reported_consumption"] = apiNumber(reportedConsumption) }
        return JSON.body(fields)
    }
}

struct ExportFile {
    var data: Data
    var filename: String
    var filtersApplied: Bool
}

final class APIClient {
    let base: URL
    private let token: String
    private let transport: Transport

    init(base: URL, token: String, transport: Transport) {
        self.base = base
        self.token = token
        self.transport = transport
    }

    // MARK: Reading

    func snapshot(period: Period, carId: Int?, filter: FillupFilter = .none, units: UnitPrefs = .metric) async throws -> Snapshot {
        var query = [("format", "json")] + dateQuery(period)
        if let carId { query.append(("car_id", String(carId))) }
        query += filter.query(units: units)
        let json = try await get(query)
        guard let snapshot = Snapshot(json: json) else { throw APIError.unexpected("The server did not return Fuel Log API data.") }
        return snapshot
    }

    func fillForm() async throws -> FillForm {
        guard let form = FillForm(json: try await get([("resource", "fill-form")])) else { throw APIError.outdated }
        return form
    }

    func cars() async throws -> [Car] {
        guard let rows = try await get([("resource", "cars")])["cars"].array else { throw APIError.outdated }
        return rows.map(Car.init(json:))
    }

    func stations() async throws -> [Station] {
        guard let rows = try await get([("resource", "stations")])["stations"].array else { throw APIError.outdated }
        return rows.map(Station.init(json:))
    }

    func preferences() async throws -> Preferences {
        let json = try await get([("resource", "settings")])
        guard json["units"].object != nil else { throw APIError.outdated }
        return Preferences(json: json)
    }

    func tokens() async throws -> TokenList {
        guard let list = TokenList(json: try await get([("resource", "tokens")])) else { throw APIError.outdated }
        return list
    }

    func alerts() async throws -> [FuelAlert] {
        guard let rows = try await get([("resource", "alerts")])["alerts"].array else { throw APIError.outdated }
        return rows.map(FuelAlert.init(json:))
    }

    func maintenance() async throws -> MaintenanceList {
        guard let list = MaintenanceList(json: try await get([("resource", "maintenance")])) else { throw APIError.outdated }
        return list
    }

    func export(format: String, period: Period, carId: Int?, sort: FillupSort, filter: FillupFilter, units: UnitPrefs, language: String) async throws -> ExportFile {
        var query = [("resource", "export"), ("format", format)] + dateQuery(period)
        if let carId { query.append(("car_id", String(carId))) }
        query.append(("sort", sort.rawValue))
        query += filter.query(units: units)
        query.append(("lang", language))
        let (data, response) = try await perform(request("GET", url(query, indexPhp: false)), write: false)
        guard (200...299).contains(response.statusCode) else { throw failure(response.statusCode, data) }
        let disposition = response.value(forHTTPHeaderField: "Content-Disposition") ?? ""
        var filename = "fuel-log." + format
        if let match = disposition.range(of: "filename=\"?([^\";]+)\"?", options: .regularExpression) {
            let raw = disposition[match].replacingOccurrences(of: "filename=", with: "").trimmingCharacters(in: CharacterSet(charactersIn: "\" "))
            let safe = raw.components(separatedBy: CharacterSet(charactersIn: "/\\:")).joined(separator: "-")
            if !safe.isEmpty { filename = safe }
        }
        return ExportFile(data: data, filename: filename, filtersApplied: response.value(forHTTPHeaderField: "X-Fuel-Log-Filters") == "1")
    }

    // MARK: Writing

    @discardableResult
    func saveFill(_ draft: FillDraft, id: Int? = nil) async throws -> Int {
        let json = try await write(id == nil ? "POST" : "PUT", "fillups", id: id.map(String.init), body: draft.body, indexPhp: id != nil)
        guard let saved = json["id"].int else {
            throw APIError.unexpected("The server did not confirm the new fill-up. Refresh history before trying again.")
        }
        return saved
    }

    func deleteFill(_ id: Int) async throws {
        let json = try await write("DELETE", "fillups", id: String(id))
        guard json["deleted"].int == id else { throw APIError.unexpected("Could not delete the fill-up. Refresh history and try again.") }
    }

    @discardableResult
    func saveCar(_ car: Car) async throws -> Int {
        let body = JSON.body([
            "name": car.name, "capacity": car.capacityLiters.map(apiNumber) ?? "", "vehicle_type": car.vehicleType,
            "fuel_type": car.fuelType, "make": car.make, "model": car.model, "model_year": car.modelYear.map(String.init) ?? "",
            "engine": car.engine, "registration": car.registration, "fuel_metering": car.fuelMetering,
        ])
        return try await write(car.id == 0 ? "POST" : "PUT", "cars", id: car.id == 0 ? nil : String(car.id), body: body)["id"].int ?? car.id
    }

    @discardableResult
    func saveStation(_ station: Station) async throws -> Int {
        let body = JSON.body(["name": station.name, "location": station.location])
        return try await write(station.id == 0 ? "POST" : "PUT", "stations", id: station.id == 0 ? nil : String(station.id), body: body)["id"].int ?? station.id
    }

    func savePreferences(_ preferences: Preferences) async throws -> Preferences {
        Preferences(json: try await write("PUT", "settings", id: nil, body: preferences.body))
    }

    func createToken(name: String) async throws -> (id: String, token: String) {
        let json = try await write("POST", "tokens", id: nil, body: JSON.body(["name": name]))
        guard let token = json["token"].optionalString else { throw APIError.unexpected("The server did not return the new token.") }
        return (json["id"].string, token)
    }

    func revokeToken(_ id: String) async throws {
        _ = try await write("DELETE", "tokens", id: id)
    }

    func reviewAlert(_ alert: FuelAlert, action: String) async throws {
        _ = try await write("POST", "alerts", id: String(alert.fillId), body: JSON.body(["action": action, "fingerprint": alert.fingerprint]))
    }

    func recalculateAlerts() async throws {
        _ = try await write("POST", "recalculate", id: nil)
    }

    /// Creates (id nil) or updates a maintenance task. `fields` uses the API names (km for distances).
    @discardableResult
    func saveTask(id: Int?, fields: [String: Any?]) async throws -> Int {
        try await write(id == nil ? "POST" : "PUT", "maintenance", id: id.map(String.init), body: JSON.body(fields))["id"].int ?? id ?? 0
    }

    func deleteTask(_ id: Int) async throws {
        _ = try await write("DELETE", "maintenance", id: String(id))
    }

    func markDone(taskId: Int, fields: [String: Any?]) async throws {
        _ = try await write("POST", "maintenance-done", id: String(taskId), body: JSON.body(fields))
    }

    func deleteRecord(_ id: Int) async throws {
        _ = try await write("DELETE", "maintenance-log", id: String(id))
    }

    // MARK: Plumbing

    private func dateQuery(_ period: Period) -> [(String, String)] {
        let range = period.range()
        var items: [(String, String)] = []
        if let from = range.from { items.append(("from", from)) }
        if let to = range.to { items.append(("to", to)) }
        return items
    }

    /// Builds a request URL. Writes target index.php explicitly, so web servers that route only GET and
    /// POST for the directory index still reach the app.
    func url(_ query: [(String, String)], indexPhp: Bool) -> URL {
        var parts = URLComponents(url: base, resolvingAgainstBaseURL: false) ?? URLComponents()
        var path = parts.percentEncodedPath.isEmpty ? "/" : parts.percentEncodedPath
        if indexPhp && !path.hasSuffix(".php") { path = (path.hasSuffix("/") ? path : path + "/") + "index.php" }
        parts.percentEncodedPath = path
        parts.queryItems = [URLQueryItem(name: "page", value: "api")] + query.map { URLQueryItem(name: $0.0, value: $0.1) }
        // "+" is a space in PHP query strings.
        parts.percentEncodedQuery = parts.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        return parts.url ?? base
    }

    private func request(_ method: String, _ url: URL, body: Data? = nil) -> URLRequest {
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.timeoutInterval = 25
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("Bearer " + token, forHTTPHeaderField: "Authorization")
        if let body {
            request.httpBody = body
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        return request
    }

    private func get(_ query: [(String, String)]) async throws -> JSON {
        let (data, response) = try await perform(request("GET", url(query, indexPhp: false)), write: false)
        return try decode(data, response)
    }

    private func write(_ method: String, _ resource: String, id: String?, body: Data? = nil, indexPhp: Bool = true) async throws -> JSON {
        var query = [("resource", resource)]
        if let id { query.append(("id", id)) }
        let payload = body ?? (method == "DELETE" ? nil : Data("{}".utf8))
        let (data, response) = try await perform(request(method, url(query, indexPhp: indexPhp), body: payload), write: true)
        do {
            return try decode(data, response)
        } catch APIError.server(let status, let message) where status == 405 || (status == 404 && message == "Unknown write resource.") {
            throw APIError.outdated
        }
    }

    private func perform(_ request: URLRequest, write: Bool) async throws -> (Data, HTTPURLResponse) {
        do {
            return try await transport.send(request)
        } catch let error as APIError {
            throw error
        } catch {
            if (error as? URLError)?.code == .cancelled || error is CancellationError { throw CancellationError() }
            throw APIError.transport(error.localizedDescription, write: write)
        }
    }

    private func decode(_ data: Data, _ response: HTTPURLResponse) throws -> JSON {
        guard (200...299).contains(response.statusCode), let json = JSON.parse(data), json.object != nil else {
            throw failure(response.statusCode, data)
        }
        return json
    }

    private func failure(_ status: Int, _ data: Data) -> APIError {
        if status == 401 { return .unauthorized }
        if (300...399).contains(status) { return .redirect }
        let message = JSON.parse(data)?["error"].string ?? ""
        if (200...299).contains(status) { return .unexpected("The server did not return Fuel Log API data.") }
        return .server(status: status, message: message)
    }
}

/// URLSession transport that refuses redirects, so the bearer token is never sent to another address.
final class URLSessionTransport: NSObject, Transport, URLSessionTaskDelegate, @unchecked Sendable {
    private var session: URLSession!

    override init() {
        super.init()
        session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
    }

    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else { throw APIError.unexpected("The server did not return Fuel Log API data.") }
        return (data, http)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }

    /// Ends the session; the transport is not used afterwards.
    func close() { session.finishTasksAndInvalidate() }
}
