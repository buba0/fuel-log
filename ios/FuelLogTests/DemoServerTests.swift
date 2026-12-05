import XCTest
@testable import FuelLog

/// Runs the API client against the in-memory demo server, which the UI tests and screenshots use.
final class DemoServerTests: XCTestCase {
    private var server: DemoServer!
    private var client: APIClient!

    override func setUp() {
        server = DemoServer(today: "2026-06-15", latency: 0)
        client = APIClient(base: URL(string: DemoServer.address)!, token: DemoServer.token, transport: server)
    }

    func testSnapshotHasHistoryAndStatistics() async throws {
        let snapshot = try await client.snapshot(period: .lifetime, carId: nil)
        XCTAssertGreaterThan(snapshot.fillups.count, 40)
        XCTAssertEqual(snapshot.statistics.fillCount, snapshot.fillups.count)
        XCTAssertNotNil(snapshot.statistics.avgConsumption)
        XCTAssertTrue(snapshot.filtersApplied)
        let recent = try await client.snapshot(period: .custom(from: "2026-05-15", to: "2026-06-15"), carId: 1)
        XCTAssertTrue(recent.fillups.allSatisfy { $0.carId == 1 && $0.filledAt >= "2026-05-15" })
    }

    func testFiltersNarrowTheList() async throws {
        let all = try await client.snapshot(period: .lifetime, carId: nil)
        let gifted = try await client.snapshot(period: .lifetime, carId: nil, filter: FillupFilter(flag: "gifted"))
        XCTAssertEqual(gifted.fillups.count, all.fillups.filter(\.gifted).count)
        let big = try await client.snapshot(period: .lifetime, carId: nil, filter: FillupFilter(minVolume: 40), units: .metric)
        XCTAssertTrue(big.fillups.allSatisfy { $0.liters >= 40 })
        do {
            _ = try await client.snapshot(period: .lifetime, carId: nil, filter: FillupFilter(minTotal: 9, maxTotal: 1))
            XCTFail("Expected a 400")
        } catch let error as APIError {
            XCTAssertEqual(error.status, 400)
        }
    }

    func testCreateEditDeleteFillup() async throws {
        let form = try await client.fillForm()
        let carId = try XCTUnwrap(form.defaultCarId)
        let lastKm = try XCTUnwrap(form.history[carId]?.last?.km)
        var draft = FillDraft(carId: carId, stationId: form.stations[0].id, filledAt: "2026-06-15", liters: 30, pricePerLiter: 6.5, odometerKm: lastKm + 500, tankLevel: 20)
        let id = try await client.saveFill(draft)
        var snapshot = try await client.snapshot(period: .lifetime, carId: nil)
        XCTAssertEqual(snapshot.fillups.first { $0.id == id }?.totalPaid, 195)

        draft.liters = 31
        try await client.saveFill(draft, id: id)
        snapshot = try await client.snapshot(period: .lifetime, carId: nil)
        XCTAssertEqual(snapshot.fillups.first { $0.id == id }?.liters, 31)

        draft.odometerKm = 10
        do {
            try await client.saveFill(draft, id: id)
            XCTFail("Expected an odometer conflict")
        } catch let error as APIError {
            XCTAssertEqual(error.status, 422)
        }

        try await client.deleteFill(id)
        snapshot = try await client.snapshot(period: .lifetime, carId: nil)
        XCTAssertNil(snapshot.fillups.first { $0.id == id })
    }

    func testVehiclesStationsAndPreferences() async throws {
        var car = Car()
        car.name = "Van"
        car.capacityLiters = 70
        car.vehicleType = "van"
        car.fuelType = "diesel"
        car.id = try await client.saveCar(car)
        car.registration = "AB 123"
        try await client.saveCar(car)
        let cars = try await client.cars()
        XCTAssertEqual(cars.first { $0.id == car.id }?.registration, "AB 123")

        var station = Station()
        station.name = "Lotos"
        station.id = try await client.saveStation(station)
        let stations = try await client.stations()
        XCTAssertTrue(stations.contains { $0.name == "Lotos" })

        var preferences = try await client.preferences()
        preferences.units = .us
        preferences.currency = "USD"
        let saved = try await client.savePreferences(preferences)
        XCTAssertEqual(saved.units, .us)
        XCTAssertEqual(saved.currency, "USD")
    }

    func testTokensAlertsAndMaintenance() async throws {
        let created = try await client.createToken(name: "Tablet")
        XCTAssertTrue(ServerAddress.validToken(created.token))
        var tokens = try await client.tokens()
        XCTAssertTrue(tokens.tokens.contains { $0.name == "Tablet" })
        try await client.revokeToken(created.id)
        tokens = try await client.tokens()
        XCTAssertFalse(tokens.tokens.contains { $0.name == "Tablet" })

        let alerts = try await client.alerts()
        let alert = try XCTUnwrap(alerts.first)
        try await client.reviewAlert(alert, action: "dismiss")
        let remaining = try await client.alerts()
        XCTAssertFalse(remaining.contains { $0.fillId == alert.fillId })
        try await client.recalculateAlerts()
        let restored = try await client.alerts()
        XCTAssertTrue(restored.contains { $0.fillId == alert.fillId })

        let list = try await client.maintenance()
        XCTAssertEqual(list.tasks.count, 4)
        let task = try XCTUnwrap(list.tasks.first { $0.intervalKm != nil })
        do {
            try await client.markDone(taskId: task.id, fields: ["done_at": "2026-06-01"])
            XCTFail("A distance task needs an odometer reading")
        } catch let error as APIError {
            XCTAssertEqual(error.status, 422)
        }
        try await client.markDone(taskId: task.id, fields: ["done_at": "2026-06-01", "odometer": apiNumber((task.currentKm ?? 0) + 1), "cost": "99"])
        let updated = try await client.maintenance()
        XCTAssertEqual(updated.tasks.first { $0.id == task.id }?.status, "ok")
        let newId = try await client.saveTask(id: nil, fields: ["car_id": "2", "name": "Wipers", "interval_months": "6", "last_done_at": "2026-06-01"])
        let fresh = try await client.maintenance()
        let only = try XCTUnwrap(fresh.tasks.first { $0.id == newId }?.history.first)
        do {
            try await client.deleteRecord(only.id)
            XCTFail("The only record cannot be deleted")
        } catch let error as APIError {
            XCTAssertEqual(error.status, 422)
        }
        try await client.deleteTask(newId)
    }

    func testExportKeepsFiltersAndRejectsBadToken() async throws {
        let file = try await client.export(format: "csv", period: .lifetime, carId: 1, sort: .dateDesc, filter: FillupFilter(flag: "paid"), units: .metric, language: "en")
        XCTAssertTrue(file.filtersApplied)
        XCTAssertTrue(file.filename.hasSuffix(".csv"))
        XCTAssertTrue(String(decoding: file.data, as: UTF8.self).hasPrefix("Date,"))

        let stranger = APIClient(base: URL(string: DemoServer.address)!, token: String(repeating: "0", count: 64), transport: server)
        do {
            _ = try await stranger.snapshot(period: .lifetime, carId: nil)
            XCTFail("Expected 401")
        } catch let error as APIError {
            XCTAssertEqual(error, .unauthorized)
        }
    }
}
