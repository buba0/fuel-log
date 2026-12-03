import XCTest

/// End-to-end flows against the built-in demo server. Screenshots are kept in the result bundle.
final class FuelLogUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func launch(demo: Bool = true, language: String = "en") {
        app.launchArguments = ["-reset", "-fast", "-appLanguage", language] + (demo ? ["-demo"] : [])
        app.launch()
    }

    private func snap(_ name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = name
        shot.lifetime = .keepAlways
        add(shot)
    }

    private func element(_ identifier: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: identifier).firstMatch
    }

    private func tab(_ index: Int) {
        app.tabBars.buttons.element(boundBy: index).tap()
    }

    private func firstFillup() -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'fillup-'")).firstMatch
    }

    func testOnboardingAndDemoDashboard() {
        launch(demo: false)
        XCTAssertTrue(element("demo-button").waitForExistence(timeout: 10))
        sleep(1)
        snap("01-welcome")
        element("connect-button").tap()
        XCTAssertTrue(element("server-field").waitForExistence(timeout: 5))
        element("server-field").tap()
        element("server-field").typeText("http://fuel.example.com")
        element("token-field").tap()
        element("token-field").typeText("abc")
        element("connect-button").tap()
        XCTAssertTrue(element("connect-error").waitForExistence(timeout: 5), "Invalid input shows an error")
        snap("02-connect-error")
        app.buttons["Back"].tap()
        element("demo-button").tap()
        XCTAssertTrue(element("total-spent").waitForExistence(timeout: 10))
        sleep(2)
        snap("03-overview")
        app.swipeUp()
        sleep(1)
        snap("04-overview-stats")
        app.swipeUp()
        snap("05-overview-recent")
    }

    func testAddEditAndDeleteFillup() {
        launch()
        XCTAssertTrue(element("add-fillup").waitForExistence(timeout: 10))
        element("add-fillup").tap()
        let volume = element("volume-field")
        XCTAssertTrue(volume.waitForExistence(timeout: 5))
        volume.tap()
        volume.typeText("32.5")
        app.buttons["Estimate from driving history"].tap()
        snap("10-new-fillup")
        element("save-fillup").tap()
        XCTAssertTrue(element("toast").waitForExistence(timeout: 5), "Saving shows a confirmation")
        snap("11-saved-toast")

        tab(1)
        let row = firstFillup()
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        sleep(1)
        snap("12-fillups")
        row.tap()
        XCTAssertTrue(element("edit-fillup").waitForExistence(timeout: 5))
        sleep(1)
        snap("13-fillup-detail")
        element("edit-fillup").tap()
        let editVolume = element("volume-field")
        XCTAssertTrue(editVolume.waitForExistence(timeout: 5))
        editVolume.tap()
        editVolume.press(forDuration: 1.0)
        if app.menuItems["Select All"].waitForExistence(timeout: 2) { app.menuItems["Select All"].tap() }
        editVolume.typeText("30")
        element("save-fillup").tap()
        XCTAssertTrue(element("delete-fillup").waitForExistence(timeout: 5))
        element("delete-fillup").tap()
        app.sheets.buttons["Delete fill-up"].firstMatch.tap()
        XCTAssertTrue(element("toast").waitForExistence(timeout: 5))
        snap("14-deleted")
    }

    func testFiltersSortAndExport() {
        launch()
        tab(1)
        XCTAssertTrue(firstFillup().waitForExistence(timeout: 10))
        element("filters-button").tap()
        XCTAssertTrue(element("apply-filters").waitForExistence(timeout: 5))
        app.buttons["Paid fuel"].firstMatch.tap()
        let minimum = element("min-volume")
        minimum.tap()
        minimum.typeText("30")
        snap("20-filters")
        element("apply-filters").tap()
        XCTAssertTrue(app.staticTexts["Filters are applied (2)"].waitForExistence(timeout: 5))
        snap("21-filtered")
        element("export-button").tap()
        XCTAssertTrue(element("prepare-export").waitForExistence(timeout: 5))
        element("prepare-export").tap()
        XCTAssertTrue(element("share-export").waitForExistence(timeout: 5))
        snap("22-export")
    }

    func testGarageServiceAndAlerts() {
        launch()
        XCTAssertTrue(element("alerts-card").waitForExistence(timeout: 10))
        element("alerts-card").tap()
        XCTAssertTrue(element("dismiss-alert").waitForExistence(timeout: 5))
        snap("30-alerts")
        element("dismiss-alert").tap()
        XCTAssertTrue(element("toast").waitForExistence(timeout: 5))

        tab(2)
        XCTAssertTrue(element("garage-add").waitForExistence(timeout: 5))
        sleep(1)
        snap("31-garage")
        element("garage-add").tap()
        element("car-name").tap()
        element("car-name").typeText("Weekend Van")
        element("car-capacity").tap()
        element("car-capacity").typeText("70")
        element("save-car").tap()
        XCTAssertTrue(app.staticTexts["Weekend Van"].waitForExistence(timeout: 5))
        element("segment-stations").tap()
        sleep(1)
        snap("32-stations")

        tab(3)
        let task = app.buttons.containing(.staticText, identifier: "Oil change").firstMatch
        XCTAssertTrue(task.waitForExistence(timeout: 5))
        sleep(1)
        snap("33-service")
        task.tap()
        XCTAssertTrue(element("mark-done").waitForExistence(timeout: 5))
        sleep(1)
        snap("34-task")
        element("mark-done").tap()
        element("save-done").tap()
        XCTAssertTrue(element("toast").waitForExistence(timeout: 5))
    }

    func testSettingsTokensUnitsAndLanguage() {
        launch()
        tab(4)
        XCTAssertTrue(element("tokens-link").waitForExistence(timeout: 10))
        snap("40-settings")
        element("tokens-link").tap()
        element("token-name").tap()
        element("token-name").typeText("Tablet")
        element("create-token").tap()
        XCTAssertTrue(element("new-token").waitForExistence(timeout: 5))
        snap("41-new-token")
        app.navigationBars.buttons.element(boundBy: 0).tap()

        element("preferences-link").tap()
        XCTAssertTrue(app.buttons["US"].waitForExistence(timeout: 5))
        app.buttons["US"].tap()
        snap("42-preferences")
        element("save-preferences").tap()
        XCTAssertTrue(element("toast").waitForExistence(timeout: 5))
        tab(0)
        XCTAssertTrue(app.staticTexts["mpg (US)"].firstMatch.waitForExistence(timeout: 5) || app.staticTexts.containing(NSPredicate(format: "label CONTAINS 'mpg'")).firstMatch.exists)
        snap("43-overview-us-units")
    }

    func testPolishInterface() {
        launch(language: "pl")
        XCTAssertTrue(app.tabBars.buttons["Ustawienia"].waitForExistence(timeout: 10))
        sleep(1)
        snap("50-polish-overview")
        tab(1)
        XCTAssertTrue(firstFillup().waitForExistence(timeout: 5))
        snap("51-polish-fillups")
    }
}
