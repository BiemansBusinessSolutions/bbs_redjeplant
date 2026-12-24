import StoreKitTest
import XCTest

/// Goes through the whole app once, as someone new, and keeps a picture of every screen. The app starts with no plants on a
/// clean simulator; the order matters, so it is one test.
final class SmokeTests: XCTestCase {
    private let app = XCUIApplication()

    override func setUp() { continueAfterFailure = false }

    func testEverything() throws {
        // Apple's shop as Shop.storekit describes it: nobody pays.
        let shop = try SKTestSession(configurationFileNamed: "Shop")
        shop.disableDialogs = true
        shop.clearTransactions()

        app.launchArguments = ["-AppleLanguages", "(nl)", "-AppleLocale", "nl_NL", "-fakeSync"]
        app.launch()

        // Without plants the app opens with the question what yours is called.
        let search = app.textFields["search"]
        XCTAssert(search.waitForExistence(timeout: 30))
        shot("1 start")

        search.tap()
        search.typeText("gatenplant")
        let found = app.buttons["Gatenplant"].firstMatch
        XCTAssert(found.waitForExistence(timeout: 10))
        shot("2 search")
        found.tap()

        XCTAssert(app.buttons["add"].waitForExistence(timeout: 10))
        shot("3 species")
        app.swipeUp()
        shot("3b species, lower")
        app.swipeDown()

        app.buttons["add"].tap()
        XCTAssert(app.buttons["water"].waitForExistence(timeout: 10))
        app.buttons["water"].tap()
        shot("4 plant")
        for part in ["4b", "4c", "4d"] {
            app.swipeUp()
            shot("\(part) plant, lower")
        }
        for _ in 0..<4 { app.swipeDown() }

        app.buttons["look"].tap()
        XCTAssert(app.buttons["Gezichtje"].waitForExistence(timeout: 10))
        app.buttons["Gezichtje"].tap()
        app.buttons["Geel"].tap()
        shot("5 pot")
        app.buttons["tab-size"].tap()
        app.sliders.firstMatch.adjust(toNormalizedSliderPosition: 0.4)
        shot("5b size")
        app.buttons["tab-photo"].tap()
        shot("5c photo")
        app.buttons["tab-drawing"].tap()
        shot("5d drawing")
        back()

        XCTAssert(app.buttons["check"].waitForExistence(timeout: 10))
        app.buttons["check"].tap()
        XCTAssert(app.buttons["symptom"].firstMatch.waitForExistence(timeout: 10))
        shot("6 symptoms")
        app.buttons["symptom"].firstMatch.tap()
        var asked = 0
        while app.buttons["answer"].firstMatch.waitForExistence(timeout: 3), asked < 5 {
            shot("6b question \(asked + 1)")
            app.buttons["answer"].firstMatch.tap()
            asked += 1
        }
        XCTAssert(app.buttons["Terug naar je plant"].waitForExistence(timeout: 10))
        shot("6c advice")
        app.buttons["Terug naar je plant"].tap()

        XCTAssert(app.buttons["water"].waitForExistence(timeout: 10))
        back()
        XCTAssert(app.staticTexts["Mijn planten"].waitForExistence(timeout: 10))
        shot("7 my plants")

        app.tabBars.buttons["Instellingen"].tap()
        XCTAssert(app.buttons["Back-up opslaan"].waitForExistence(timeout: 10))
        shot("8 settings")

        app.buttons["sync"].tap()
        XCTAssert(app.buttons["make-code"].waitForExistence(timeout: 10))
        shot("9 sync")
        app.buttons["have-code"].tap()
        let name = app.textFields["plant-name"]
        XCTAssert(name.waitForExistence(timeout: 10))
        name.typeText("mons")
        shot("9b enter a code")
        app.buttons["Toch niet"].tap()
        app.buttons["make-code"].tap()
        let kept = app.buttons["kept"]
        XCTAssert(kept.waitForExistence(timeout: 20))
        shot("9c new code")
        for _ in 0..<4 where !kept.isHittable { app.swipeUp() }
        kept.tap()
        let pay = app.buttons["pay"]
        XCTAssert(pay.waitForExistence(timeout: 20))
        shot("9d pay")
        pay.tap()
        XCTAssert(app.buttons["show-code"].waitForExistence(timeout: 20))
        shot("9e paid")
        app.buttons["show-code"].tap()
        app.swipeUp()
        shot("9f another device")
    }

    private func back() { app.navigationBars.buttons.firstMatch.tap() }

    private func shot(_ name: String) {
        // Drawings and transitions settle.
        Thread.sleep(forTimeInterval: 1.2)
        let picture = XCTAttachment(screenshot: app.screenshot())
        (picture.name, picture.lifetime) = (name, .keepAlways)
        add(picture)
    }
}
