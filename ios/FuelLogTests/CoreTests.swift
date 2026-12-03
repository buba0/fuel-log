import XCTest
@testable import FuelLog

final class CoreTests: XCTestCase {
    private func json(_ text: String) -> JSON { JSON.parse(Data(text.utf8))! }

    func testLenientJSONValues() {
        let value = json(#"{"a":"40.82000","b":3,"c":null,"d":"1","e":0,"f":true,"g":"x"}"#)
        XCTAssertEqual(value["a"].double, 40.82)
        XCTAssertEqual(value["b"].int, 3)
        XCTAssertNil(value["c"].double)
        XCTAssertTrue(value["d"].bool)
        XCTAssertFalse(value["e"].bool)
        XCTAssertTrue(value["f"].bool)
        XCTAssertNil(value["g"].double)
        XCTAssertEqual(value["b"].string, "3")
        XCTAssertEqual(value["missing"].string, "")
    }

    func testSnapshotDecodesServerResponse() throws {
        let snapshot = try XCTUnwrap(Snapshot(json: json(Fixtures.snapshot)))
        XCTAssertEqual(snapshot.user, "demo")
        XCTAssertEqual(snapshot.currency, "PLN")
        XCTAssertEqual(snapshot.statistics.fillCount, 16)
        XCTAssertEqual(snapshot.statistics.totalPaid, 3590.82, accuracy: 0.001)
        XCTAssertTrue(snapshot.filtersApplied)
        XCTAssertEqual(snapshot.fillups.count, 2)
        let fill = snapshot.fillups[0]
        XCTAssertGreaterThan(fill.id, 0)
        XCTAssertGreaterThan(fill.liters, 30)
        XCTAssertEqual(fill.filledAt.count, 10)
        XCTAssertFalse(fill.carName.isEmpty)
        XCTAssertNotNil(fill.odometerKm)
    }

    func testSnapshotWithoutFiltersEchoIsFlagged() throws {
        let snapshot = try XCTUnwrap(Snapshot(json: json(#"{"statistics":{"fill_count":0},"fillups":[]}"#)))
        XCTAssertFalse(snapshot.filtersApplied)
        XCTAssertNil(Snapshot(json: json(#"{"error":"x"}"#)))
    }

    func testFillFormAndMaintenanceDecode() throws {
        let form = try XCTUnwrap(FillForm(json: json(Fixtures.fillForm)))
        XCTAssertEqual(form.cars.count, 2)
        XCTAssertEqual(form.stations.count, 2)
        XCTAssertEqual(form.currency, "PLN")
        XCTAssertNotNil(form.lastPrice)
        XCTAssertFalse(form.history.isEmpty)
        for readings in form.history.values { XCTAssertEqual(readings.map(\.date), readings.map(\.date).sorted()) }

        let list = try XCTUnwrap(MaintenanceList(json: json(Fixtures.maintenance)))
        XCTAssertEqual(list.tasks.count, 2)
        XCTAssertEqual(list.soonKm, 1000)
        let task = list.tasks[0]
        XCTAssertFalse(task.name.isEmpty)
        XCTAssertFalse(task.history.isEmpty)
        XCTAssertTrue(["overdue", "soon", "ok", "unknown"].contains(task.status))
    }

    func testUnitConversionsMatchServerFactors() {
        let us = UnitPrefs.us, uk = UnitPrefs.uk, metric = UnitPrefs.metric
        XCTAssertEqual(us.distance(160.9344)!, 100, accuracy: 1e-9)
        XCTAssertEqual(us.volume(37.85411784)!, 10, accuracy: 1e-9)
        XCTAssertEqual(uk.volume(45.4609)!, 10, accuracy: 1e-9)
        // 1 PLN per litre is 3.785... PLN per US gallon.
        XCTAssertEqual(us.price(1)!, 3.785411784, accuracy: 1e-9)
        XCTAssertEqual(uk.price(1)!, 4.54609, accuracy: 1e-9)
        // 235.2145833 / (L/100 km) = mpg (US); 282.4809363 for mpg (UK).
        XCTAssertEqual(us.economy(10)!, 23.52145833, accuracy: 1e-6)
        XCTAssertEqual(uk.economy(10)!, 28.24809363, accuracy: 1e-6)
        XCTAssertEqual(UnitPrefs(economy: "km_l").economy(5)!, 20, accuracy: 1e-9)
        XCTAssertNil(us.economy(0))
        XCTAssertEqual(metric.economy(6.5), 6.5)
        XCTAssertEqual(us.kilometers(100), 160.9344, accuracy: 1e-9)
        XCTAssertEqual(us.litersPer100(us.economy(7.2)!)!, 7.2, accuracy: 1e-9)
        XCTAssertEqual(uk.perLiter(uk.price(6.1)!), 6.1, accuracy: 1e-9)
        XCTAssertEqual(us.preset, "us")
        XCTAssertEqual(UnitPrefs(distance: "km", volume: "l", economy: "mpg_uk", price: "l").preset, "custom")
        XCTAssertTrue(metric.lowerEconomyIsBetter)
        XCTAssertFalse(us.lowerEconomyIsBetter)
    }

    func testPreferencesBodySendsUnitsAndDefaults() throws {
        var preferences = Preferences()
        preferences.units = .uk
        preferences.defaultCarId = 4
        let body = try XCTUnwrap(JSON.parse(preferences.body))
        XCTAssertEqual(body["preset"].string, "uk")
        XCTAssertEqual(body["volume"].string, "uk_gal")
        XCTAssertEqual(body["default_car_id"].string, "4")
        XCTAssertEqual(body["default_station_id"].string, "")
    }

    func testFilterQueryUsesRangeUnits() {
        var filter = FillupFilter()
        XCTAssertTrue(filter.query(units: .metric).isEmpty)
        filter.stationId = 3
        filter.flag = "paid"
        filter.minVolume = 5
        filter.maxPrice = 1.5
        let query = Dictionary(uniqueKeysWithValues: filter.query(units: .us))
        XCTAssertEqual(query["station_id"], "3")
        XCTAssertEqual(query["flag"], "paid")
        XCTAssertEqual(query["min_volume"], "5")
        XCTAssertEqual(query["max_price"], "1.5")
        XCTAssertEqual(query["range_units"], "us")
        XCTAssertEqual(filter.count, 4)
        // Mixed custom units go to the server in metric.
        let mixed = Dictionary(uniqueKeysWithValues: filter.query(units: UnitPrefs(distance: "km", volume: "us_gal", economy: "l_100km", price: "l")))
        XCTAssertEqual(mixed["range_units"], "metric")
        XCTAssertEqual(Double(mixed["min_volume"]!)!, 18.927059, accuracy: 1e-6)
        XCTAssertEqual(mixed["max_price"], "1.5")
    }

    func testFilterProblems() {
        var filter = FillupFilter(minTotal: 50, maxTotal: 20)
        XCTAssertEqual(filter.problem, "Enter each range with the minimum at or below the maximum.")
        filter = FillupFilter(minVolume: -1)
        XCTAssertEqual(filter.problem, "Enter zero or a positive number for each range.")
        XCTAssertNil(FillupFilter(minVolume: 1, maxVolume: 1).problem)
    }

    func testServerAddressRules() throws {
        XCTAssertNoThrow(try ServerAddress.validate("https://fuel.example.com/"))
        XCTAssertNoThrow(try ServerAddress.validate("http://192.168.1.20:8080"))
        XCTAssertNoThrow(try ServerAddress.validate("http://nas.home/"))
        XCTAssertNoThrow(try ServerAddress.validate("http://nas"))
        XCTAssertThrowsError(try ServerAddress.validate("http://fuel.example.com"))
        XCTAssertThrowsError(try ServerAddress.validate("https://user:pw@fuel.example.com"))
        XCTAssertThrowsError(try ServerAddress.validate("https://fuel.example.com/?page=api"))
        XCTAssertThrowsError(try ServerAddress.validate("fuel.example.com"))
        XCTAssertFalse(ServerAddress.isLocal("172.32.0.1"))
        XCTAssertTrue(ServerAddress.isLocal("172.16.0.1"))
        XCTAssertTrue(ServerAddress.validToken(String(repeating: "a1", count: 32)))
        XCTAssertFalse(ServerAddress.validToken(String(repeating: "A1", count: 32)))
    }

    func testRequestURLs() {
        let client = APIClient(base: URL(string: "https://fuel.example.com/app")!, token: "t", transport: DemoServer(latency: 0))
        XCTAssertEqual(client.url([("resource", "fillups"), ("id", "5")], indexPhp: true).absoluteString,
                       "https://fuel.example.com/app/index.php?page=api&resource=fillups&id=5")
        XCTAssertEqual(client.url([("format", "json")], indexPhp: false).absoluteString, "https://fuel.example.com/app?page=api&format=json")
        let root = APIClient(base: URL(string: "https://fuel.example.com")!, token: "t", transport: DemoServer(latency: 0))
        XCTAssertEqual(root.url([("min_total", "1+2")], indexPhp: true).absoluteString, "https://fuel.example.com/index.php?page=api&min_total=1%2B2")
    }

    func testPeriodRanges() {
        XCTAssertEqual(Period.last30.range(today: "2026-03-31").from, "2026-03-01")
        XCTAssertEqual(Period.thisYear.range(today: "2026-03-31").from, "2026-01-01")
        XCTAssertNil(Period.lifetime.range(today: "2026-03-31").from)
        XCTAssertEqual(Period(key: Period.custom(from: "2026-01-01", to: "2026-02-01").key), .custom(from: "2026-01-01", to: "2026-02-01"))
        XCTAssertEqual(Period(key: "90"), .last90)
    }

    func testOdometerEstimateMatchesWebForm() {
        let history = [OdometerReading(date: "2026-01-01", km: 1000), OdometerReading(date: "2026-01-11", km: 1500), OdometerReading(date: "2026-01-21", km: 2000)]
        XCTAssertEqual(Insights.estimateOdometer(history: history, day: "2026-01-31")!, 2500, accuracy: 1e-9)
        // Readings on or after the day are ignored.
        XCTAssertEqual(Insights.estimateOdometer(history: history, day: "2026-01-16")!, 1750, accuracy: 1e-9)
        XCTAssertNil(Insights.estimateOdometer(history: Array(history.prefix(1)), day: "2026-02-01"))
        XCTAssertNil(Insights.estimateOdometer(history: history, day: "2026-01-05"))
    }

    func testSortingAndPrices() throws {
        let snapshot = try XCTUnwrap(Snapshot(json: json(Fixtures.snapshot)))
        let rows = snapshot.fillups
        XCTAssertEqual(FillupSort.dateDesc.apply(rows).first?.filledAt, rows.map(\.filledAt).max())
        XCTAssertEqual(FillupSort.paidDesc.apply(rows).first?.totalPaid, rows.map(\.totalPaid).max())
        let prices = Insights.prices(rows)
        XCTAssertEqual(prices.lowest, rows.filter { $0.pricePerLiter > 0 }.map(\.pricePerLiter).min())
        XCTAssertFalse(prices.byStation.isEmpty)
    }

    func testApiNumberAndParsing() {
        XCTAssertEqual(apiNumber(1.5), "1.5")
        XCTAssertEqual(apiNumber(40), "40")
        XCTAssertEqual(apiNumber(0.0000001), "0")
        XCTAssertEqual(parseNumber("6,49"), 6.49)
        XCTAssertEqual(parseNumber(" 1 234,5 "), 1234.5)
        XCTAssertNil(parseNumber("abc"))
        XCTAssertNil(parseNumber(""))
    }

    func testFillDraftBody() throws {
        let draft = FillDraft(carId: 1, stationId: 2, filledAt: "2026-03-01", liters: 40.5, pricePerLiter: 6.49, odometerKm: 12345.6, tankLevel: 10, reportedConsumption: nil, estimatedOdometer: true)
        let body = try XCTUnwrap(JSON.parse(draft.body))
        XCTAssertEqual(body["volume"].string, "40.5")
        XCTAssertEqual(body["estimated_odometer"].string, "1")
        XCTAssertTrue(body["reported_consumption"].isNull)
    }
}

final class StringsTests: XCTestCase {
    override func tearDown() { UserDefaults.standard.removeObject(forKey: AppLanguage.key) }

    func testPolishTranslationsAndFormats() {
        UserDefaults.standard.set("pl", forKey: AppLanguage.key)
        XCTAssertEqual(L("Settings"), "Ustawienia")
        XCTAssertEqual(L("Fill-ups"), "Tankowania")
        XCTAssertEqual(L("Filters are applied (%d)", 3), "Zastosowano filtry (3)")
        XCTAssertEqual(L("Server returned HTTP 500"), "Serwer zwrócił HTTP 500")
        XCTAssertTrue(L("%@%% better than average", "5").contains("5%"))
        UserDefaults.standard.set("en", forKey: AppLanguage.key)
        XCTAssertEqual(L("Settings"), "Settings")
        XCTAssertEqual(L("%d fill-ups", 2), "2 fill-ups")
    }
}
