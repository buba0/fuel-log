import SwiftUI
import Observation

/// A short confirmation or error shown at the top of the screen.
struct Toast: Identifiable, Equatable {
    enum Style { case success, error, info }
    let id = UUID()
    var message: String
    var symbol: String
    var style: Style

    static func success(_ message: String, symbol: String = "checkmark.circle.fill") -> Toast { Toast(message: message, symbol: symbol, style: .success) }
    static func error(_ message: String) -> Toast { Toast(message: message, symbol: "exclamationmark.triangle.fill", style: .error) }
    static func info(_ message: String, symbol: String = "info.circle.fill") -> Toast { Toast(message: message, symbol: symbol, style: .info) }
}

/// The app's state: the connection, the loaded account data and the shared dashboard selection.
@MainActor
@Observable
final class AppModel {
    static let serverKey = "nativeServer"

    private(set) var address: String
    private(set) var isDemo = false
    private(set) var client: APIClient?
    private var transport: Transport?

    var snapshot = Snapshot()
    private(set) var loading = false
    private(set) var loadedOnce = false
    var error: String?

    var form: FillForm?
    var cars: [Car] = []
    var stations: [Station] = []
    var preferences: Preferences?
    var tokens: TokenList?
    var alerts: [FuelAlert] = []
    var maintenance = MaintenanceList()

    var period: Period { didSet { UserDefaults.standard.set(period.key, forKey: "period"); reloadSoon() } }
    var carId: Int? { didSet { if carId != oldValue { reloadSoon() } } }
    var filter = FillupFilter.none { didSet { if filter != oldValue { reloadSoon() } } }
    var sort: FillupSort { didSet { UserDefaults.standard.set(sort.rawValue, forKey: "sort") } }
    var toast: Toast?
    /// The selected tab, kept here so it survives the interface rebuild after a language change.
    var tab = "overview"

    private var generation = 0
    private var reloadTask: Task<Void, Never>?

    init() {
        let defaults = UserDefaults.standard
        address = defaults.string(forKey: AppModel.serverKey) ?? ""
        period = Period(key: defaults.string(forKey: "period") ?? "lifetime")
        sort = FillupSort(rawValue: defaults.string(forKey: "sort") ?? "") ?? .dateDesc
        let arguments = ProcessInfo.processInfo.arguments
        if arguments.contains("-reset") {
            for key in [AppModel.serverKey, "period", "sort", AppLanguage.key] { defaults.removeObject(forKey: key) }
            address = ""; period = .lifetime; sort = .dateDesc
        }
        if arguments.contains("-demo") {
            startDemo(latency: arguments.contains("-fast") ? 0.05 : 0.3)
        } else if !address.isEmpty, let url = try? ServerAddress.validate(address) {
            let token = Vault.read(address)
            if !token.isEmpty { use(URLSessionTransport(), base: url, token: token) }
        }
    }

    var isConnected: Bool { client != nil }
    var units: UnitPrefs { preferences?.units ?? .metric }
    var currency: String { snapshot.currency.isEmpty ? (preferences?.currency ?? form?.currency ?? "") : snapshot.currency }
    var dueServiceCount: Int { maintenance.dueCount }
    var selectedCar: Car? { cars.first { $0.id == carId } }
    var filterUnsupported: Bool { filter.isActive && !snapshot.filtersApplied }

    // MARK: Connection

    private func use(_ transport: Transport, base: URL, token: String) {
        (self.transport as? URLSessionTransport)?.close()
        self.transport = transport
        client = APIClient(base: base, token: token, transport: transport)
    }

    /// Checks the address and token against the server, then stores them.
    func connect(address raw: String, token rawToken: String) async throws {
        let url = try ServerAddress.validate(raw)
        let token = rawToken.trimmingCharacters(in: .whitespacesAndNewlines)
        guard ServerAddress.validToken(token) else { throw APIError.invalidAddress("Enter the 64-character personal API token.") }
        let transport = URLSessionTransport()
        let probe = APIClient(base: url, token: token, transport: transport)
        do {
            _ = try await probe.snapshot(period: .last30, carId: nil)
        } catch {
            transport.close()
            throw error
        }
        let address = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        try Vault.save(token, account: address)
        if !self.address.isEmpty && self.address != address { Vault.remove(self.address) }
        UserDefaults.standard.set(address, forKey: AppModel.serverKey)
        self.address = address
        isDemo = false
        reset()
        use(transport, base: url, token: token)
        await refreshAll()
    }

    func startDemo(latency: Double = 0.3) {
        reset()
        isDemo = true
        use(DemoServer(latency: latency), base: URL(string: DemoServer.address)!, token: DemoServer.token)
    }

    func disconnect() {
        if !isDemo && !address.isEmpty {
            Vault.remove(address)
            UserDefaults.standard.removeObject(forKey: AppModel.serverKey)
            address = ""
        }
        (transport as? URLSessionTransport)?.close()
        transport = nil
        client = nil
        isDemo = false
        reset()
    }

    private func reset() {
        generation += 1
        snapshot = Snapshot(); form = nil; cars = []; stations = []; preferences = nil; tokens = nil
        alerts = []; maintenance = MaintenanceList(); error = nil; loading = false; loadedOnce = false
        carId = nil; filter = .none; tab = "overview"
    }

    // MARK: Loading

    private func reloadSoon() {
        guard client != nil else { return }
        reloadTask?.cancel()
        reloadTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 120_000_000)
            guard !Task.isCancelled else { return }
            await self?.reloadSnapshot()
        }
    }

    /// Reloads the statistics and fill-ups for the current period, vehicle and filters.
    func reloadSnapshot() async {
        guard let client else { return }
        generation += 1
        let ticket = generation
        loading = true
        defer { if ticket == generation { loading = false } }
        do {
            let result = try await client.snapshot(period: period, carId: carId, filter: filter, units: units)
            guard ticket == generation else { return }
            withMotion(.snappy(duration: 0.45)) {
                snapshot = result
                error = nil
                loadedOnce = true
            }
        } catch is CancellationError {
        } catch {
            guard ticket == generation else { return }
            handle(error)
        }
    }

    /// Loads everything the screens show.
    func refreshAll() async {
        guard let client else { return }
        async let prefs = try? client.preferences()
        async let cars = try? client.cars()
        async let stations = try? client.stations()
        async let form = try? client.fillForm()
        async let alerts = try? client.alerts()
        async let maintenance = try? client.maintenance()
        let loaded = await (prefs, cars, stations, form, alerts, maintenance)
        guard self.client === client else { return }
        withMotion(.snappy) {
            if let value = loaded.0 { preferences = value }
            if let value = loaded.1 { self.cars = value }
            if let value = loaded.2 { self.stations = value }
            if let value = loaded.3 { self.form = value }
            if let value = loaded.4 { self.alerts = value }
            if let value = loaded.5 { self.maintenance = value }
        }
        await reloadSnapshot()
    }

    func reloadDirectory() async {
        guard let client else { return }
        async let cars = try? client.cars()
        async let stations = try? client.stations()
        async let form = try? client.fillForm()
        let loaded = await (cars, stations, form)
        withMotion(.snappy) {
            if let value = loaded.0 { self.cars = value }
            if let value = loaded.1 { self.stations = value }
            if let value = loaded.2 { self.form = value }
        }
    }

    func reloadAlerts() async {
        if let value = try? await client?.alerts() { withMotion(.snappy) { alerts = value } }
    }

    func reloadMaintenance() async {
        if let value = try? await client?.maintenance() { withMotion(.snappy) { maintenance = value } }
    }

    func reloadTokens() async throws {
        guard let client else { return }
        let value = try await client.tokens()
        withMotion(.snappy) { tokens = value }
    }

    private func handle(_ error: Error) {
        if case APIError.unauthorized = error {
            self.error = error.localizedDescription
        } else {
            self.error = error.localizedDescription
        }
    }

    func show(_ toast: Toast) {
        withMotion(.spring(response: 0.45, dampingFraction: 0.8)) { self.toast = toast }
        let id = toast.id
        Task { [weak self] in
            try? await Task.sleep(nanoseconds: 2_800_000_000)
            guard let self, self.toast?.id == id else { return }
            withMotion(.easeInOut(duration: 0.3)) { self.toast = nil }
        }
    }

    // MARK: Changes

    private func require() throws -> APIClient {
        guard let client else { throw APIError.unexpected("Connect your account first.") }
        return client
    }

    /// Saves a fill-up and refreshes everything that depends on it.
    func saveFill(_ draft: FillDraft, id: Int?) async throws {
        try await require().saveFill(draft, id: id)
        Haptics.success()
        show(.success(id == nil ? L("Fill-up saved") : L("Fill-up updated")))
        await afterFillChange()
    }

    func deleteFill(_ fill: Fillup) async throws {
        try await require().deleteFill(fill.id)
        Haptics.success()
        withMotion(.snappy) { snapshot.fillups.removeAll { $0.id == fill.id } }
        show(.success(L("Fill-up deleted"), symbol: "trash.fill"))
        await afterFillChange()
    }

    private func afterFillChange() async {
        guard let client else { return }
        async let form = try? client.fillForm()
        async let alerts = try? client.alerts()
        async let maintenance = try? client.maintenance()
        async let cars = try? client.cars()
        async let stations = try? client.stations()
        let loaded = await (form, alerts, maintenance, cars, stations)
        withMotion(.snappy) {
            if let value = loaded.0 { self.form = value }
            if let value = loaded.1 { self.alerts = value }
            if let value = loaded.2 { self.maintenance = value }
            if let value = loaded.3 { self.cars = value }
            if let value = loaded.4 { self.stations = value }
        }
        await reloadSnapshot()
    }

    func saveCar(_ car: Car) async throws {
        try await require().saveCar(car)
        Haptics.success()
        show(.success(car.id == 0 ? L("Vehicle added") : L("Vehicle saved"), symbol: "car.fill"))
        await reloadDirectory()
        if car.id != 0 { await reloadSnapshot() }
    }

    func saveStation(_ station: Station) async throws {
        try await require().saveStation(station)
        Haptics.success()
        show(.success(station.id == 0 ? L("Station added") : L("Station saved"), symbol: "fuelpump.fill"))
        await reloadDirectory()
        if station.id != 0 { await reloadSnapshot() }
    }

    func savePreferences(_ value: Preferences) async throws {
        let saved = try await require().savePreferences(value)
        let unitsChanged = saved.units != preferences?.units
        withMotion(.snappy) { preferences = saved }
        Haptics.success()
        show(.success(L("Preferences saved")))
        if unitsChanged { filter = .none }
        await reloadSnapshot()
        if let form = try? await client?.fillForm() { self.form = form }
    }

    func createToken(name: String) async throws -> String {
        let created = try await require().createToken(name: name)
        try? await reloadTokens()
        Haptics.success()
        return created.token
    }

    /// Revokes a token; revoking the token this app uses disconnects.
    func revokeToken(_ token: APIToken) async throws {
        try await require().revokeToken(token.id)
        Haptics.success()
        if token.current && !isDemo {
            disconnect()
            show(.info(L("This device's token was revoked. Connect again to continue."), symbol: "key.slash"))
            return
        }
        try? await reloadTokens()
        show(.success(L("Token revoked"), symbol: "key.slash"))
    }

    func review(_ alert: FuelAlert, action: String) async throws {
        do {
            try await require().reviewAlert(alert, action: action)
        } catch let error as APIError where error.status == 422 {
            await reloadAlerts()
            throw error
        }
        Haptics.success()
        withMotion(.snappy) { alerts.removeAll { $0.id == alert.id } }
        show(.success(action == "apply" ? L("Tank level applied") : L("Alert dismissed")))
        await reloadAlerts()
        if action == "apply" { await reloadSnapshot() }
    }

    func recalculateAlerts() async throws {
        try await require().recalculateAlerts()
        await reloadAlerts()
        show(.success(L("Alerts recalculated"), symbol: "arrow.triangle.2.circlepath"))
    }

    func saveTask(id: Int?, fields: [String: Any?]) async throws {
        try await require().saveTask(id: id, fields: fields)
        Haptics.success()
        show(.success(id == nil ? L("Task added") : L("Task saved"), symbol: "wrench.and.screwdriver.fill"))
        await reloadMaintenance()
    }

    func deleteTask(_ task: MaintenanceTask) async throws {
        try await require().deleteTask(task.id)
        Haptics.success()
        withMotion(.snappy) { maintenance.tasks.removeAll { $0.id == task.id } }
        show(.success(L("Task deleted"), symbol: "trash.fill"))
        await reloadMaintenance()
    }

    func markDone(_ task: MaintenanceTask, fields: [String: Any?]) async throws {
        try await require().markDone(taskId: task.id, fields: fields)
        Haptics.success()
        show(.success(L("Service recorded"), symbol: "checkmark.seal.fill"))
        await reloadMaintenance()
    }

    func deleteRecord(_ record: ServiceRecord) async throws {
        try await require().deleteRecord(record.id)
        Haptics.success()
        show(.success(L("Service record deleted"), symbol: "trash.fill"))
        await reloadMaintenance()
    }

    func export(format: String, language: String) async throws -> URL {
        let file = try await require().export(format: format, period: period, carId: carId, sort: sort, filter: filter, units: units, language: language)
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("exports", isDirectory: true)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let url = folder.appendingPathComponent(file.filename)
        try? FileManager.default.removeItem(at: url)
        try file.data.write(to: url, options: .atomic)
        if filter.isActive && !file.filtersApplied {
            show(.info(L("The server ignored the filters, so the file contains every matching fill-up. Update the server to filter exports.")))
        }
        return url
    }
}
