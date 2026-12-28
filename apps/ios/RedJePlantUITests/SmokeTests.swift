import StoreKitTest
import XCTest

/// Goes through the whole app once, as someone new, and keeps a picture of every screen. The app starts with no plants on a
/// clean simulator; the order matters, so it is one test. Sync has its own.
nonisolated final class SmokeTests: XCTestCase {
    @MainActor private lazy var app = XCUIApplication()

    override func setUp() { continueAfterFailure = false }

    @MainActor private func launch(_ language: String = "nl", _ more: [String] = []) {
        app.launchArguments = ["-AppleLanguages", "(\(language))", "-AppleLocale", "\(language)_\(language.uppercased())", "-fakeSync"] + more
        app.launch()
    }

    @MainActor func testEverything() {
        launch()

        // Without plants the app opens with the question what yours is called.
        let search = app.textFields["search"]
        need(search, 30)
        shot("1 start")

        search.tap()
        search.typeText("gatenplant")
        let found = app.buttons["Gatenplant"].firstMatch
        need(found, 10)
        shot("2 search")
        found.tap()

        need(app.buttons["add"], 10)
        shot("3 species")
        app.swipeUp()
        shot("3b species, lower")
        app.swipeDown()

        app.buttons["photos"].tap()
        need(app.buttons["photo"].firstMatch, 10)
        shot("3c photos")
        app.buttons["photo"].firstMatch.tap()
        need(app.buttons["close"], 5)
        app.buttons["close"].tap()
        app.navigationBars.buttons.firstMatch.tap()

        need(app.buttons["add"], 10)
        app.buttons["add"].tap()
        need(app.buttons["water"], 10)
        app.buttons["water"].tap()
        shot("4 plant")
        sleep(3)
        shot("4 plant, watered")
        app.buttons["others"].tap()
        need(app.buttons["care"].firstMatch, 5)
        XCTAssertTrue(app.buttons["care"].firstMatch.isHittable)
        shot("4a other care")
        app.buttons["others"].tap()
        for part in ["4b", "4c", "4d"] {
            app.swipeUp()
            shot("\(part) plant, lower")
        }
        // Care of yesterday, added to the care log.
        for _ in 0..<4 where !app.buttons["past"].isHittable { app.swipeDown() }
        app.buttons["past"].tap()
        need(app.buttons["save-past"], 10)
        app.buttons["Verpot"].firstMatch.tap()
        shot("4e earlier care")
        app.buttons["save-past"].tap()
        need(app.staticTexts["Genoteerd: Verpot"], 10)
        for _ in 0..<4 { app.swipeDown() }

        app.buttons["look"].tap()
        need(app.buttons["Hart"], 10)
        app.buttons["Hart"].tap()
        // The colour of the pot comes before that of the heart.
        app.buttons["Geel"].firstMatch.tap()
        shot("5 pot")
        app.buttons["tab-size"].tap()
        app.sliders.firstMatch.adjust(toNormalizedSliderPosition: 0.4)
        shot("5b size")
        app.buttons["tab-photo"].tap()
        shot("5c photo")
        app.buttons["tab-drawing"].tap()
        shot("5d drawing")
        app.buttons["tab-name"].tap()
        shot("5e name")
        // Another species and back again, as someone does who pressed the wrong one.
        let species = app.textFields["species-search"]
        for _ in 0..<3 where !species.isHittable { app.swipeUp() }
        species.tap()
        species.typeText("hedera")
        need(app.buttons["Klimop"].firstMatch, 10)
        app.buttons["Klimop"].firstMatch.tap()
        need(app.staticTexts["Nu gekozen: Klimop"], 10)
        shot("5f another species")
        app.buttons["Terug naar Gatenplant"].tap()
        need(app.staticTexts["Nu gekozen: Gatenplant"], 10)
        back()

        need(app.buttons["check"], 10)
        app.buttons["check"].tap()
        need(app.buttons["symptom"].firstMatch, 10)
        shot("6 symptoms")
        app.buttons["symptom"].firstMatch.tap()
        var asked = 0
        while app.buttons["answer"].firstMatch.waitForExistence(timeout: 3), asked < 5 {
            shot("6b question \(asked + 1)")
            app.buttons["answer"].firstMatch.tap()
            asked += 1
        }
        need(app.buttons["Terug naar je plant"], 10)
        shot("6c advice")
        app.buttons["Terug naar je plant"].tap()

        need(app.buttons["water"], 10)
        back()
        need(app.staticTexts["Mijn planten"], 10)
        shot("7 my plants")

        app.tabBars.buttons["Instellingen"].tap()
        need(app.staticTexts["Over Red je plant"], 10)
        shot("8 settings")
    }

    /// The longest words with large letters, and what Apple's accessibility check finds. Comes after `testEverything`, so there is a plant.
    @MainActor func testLargeLetters() throws {
        launch("de", ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"])
        let tabs = app.tabBars.buttons
        need(tabs.firstMatch, 30)
        var found: [String] = []
        for (number, name) in ["my plants", "guide", "settings"].enumerated() {
            tabs.element(boundBy: number).tap()
            shot("L\(number + 1) \(name)")
            found += try audit(name)
        }
        need(app.buttons["sync"], 10)
        app.buttons["sync"].tap()
        need(app.buttons["make-code"], 10)
        shot("L4 sync")
        found += try audit("sync")
        print("AUDIT", found.count, "\n" + found.joined(separator: "\n"))
        XCTAssertEqual(found, [])
    }

    /// Not the contrast: it is measured on the picture, so a drawing or the tab bar in front of a text counts as its ground.
    /// The colours are checked in tools/shared-check/test/tokens.test.ts.
    @MainActor private func audit(_ screen: String) throws -> [String] {
        var found: [String] = []
        try app.performAccessibilityAudit(for: [.hitRegion, .sufficientElementDescription, .trait]) { issue in
            found.append("\(screen): \(issue.compactDescription) \(issue.element?.debugDescription.split(separator: "\n").first(where: { $0.contains("label") }) ?? "")")
            return true
        }
        return found
    }

    /// Recognising a photo, and cutting the plant out of it. CI puts shared/conformance/identification/monstera.jpg in the
    /// photo library as its newest photo.
    @MainActor func testRecognition() {
        launch()
        need(app.tabBars.buttons["Plantengids"], 30)
        app.tabBars.buttons["Plantengids"].tap()
        choosePhoto()
        need(app.buttons["Naar deze plant"], 60)
        shot("R1 recognised")
        XCTAssertTrue(app.staticTexts["Gatenplant"].exists)
        app.buttons["Naar deze plant"].tap()
        need(app.buttons["add"], 10)
        app.buttons["add"].tap()
        need(app.buttons["look"], 10)
        app.buttons["look"].tap()
        need(app.buttons["tab-photo"], 10)
        app.buttons["tab-photo"].tap()
        choosePhoto()
        need(app.staticTexts["Mist er iets, of staat er te veel op?"], 90)
        shot("R2 cut out")
    }

    @MainActor private func choosePhoto() {
        need(app.buttons["choose-photo"], 10)
        app.buttons["choose-photo"].tap()
        // Apple's name for a photo in the picker; the newest is the first.
        let photo = app.images["PXGGridLayout-Info"].firstMatch
        need(photo, 30)
        // iOS 26 says that nobody can tap it, as the picker runs outside the app. The sheet is still moving when it is there.
        Thread.sleep(forTimeInterval: 2)
        photo.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
    }

    /// Making a plant code and paying for it. Shop.storekit takes the place of the App Store, and nobody pays.
    @MainActor func testSync() throws {
        let shop = try SKTestSession(configurationFileNamed: "Shop")
        shop.disableDialogs = true
        shop.clearTransactions()
        launch()
        need(app.tabBars.buttons["Instellingen"], 30)
        app.tabBars.buttons["Instellingen"].tap()
        need(app.buttons["sync"], 10)
        app.buttons["sync"].tap()
        need(app.buttons["make-code"], 10)
        shot("9 sync")
        app.buttons["have-code"].tap()
        let name = app.textFields["plant-name"]
        need(name, 10)
        shot("9b connect this phone")
        for _ in 0..<4 where !name.isHittable { app.swipeUp() }
        name.tap()
        name.typeText("mons")
        shot("9b enter a code")
        app.buttons["Toch niet"].tap()
        app.buttons["make-code"].tap()
        let kept = app.buttons["kept"]
        need(kept, 20)
        shot("9c new code")
        for _ in 0..<4 where !kept.isHittable { app.swipeUp() }
        kept.tap()
        let pay = app.buttons["pay"]
        need(pay, 20)
        shot("9d pay")
        pay.tap()
        need(app.buttons["show-code"], 20)
        shot("9e paid")
        for _ in 0..<4 where !app.buttons["show-code"].isHittable { app.swipeUp() }
        shot("9f devices")
        app.buttons["show-code"].tap()
        app.swipeUp()
        shot("9g another device")
    }

    /// Without it the round stops, with a picture and the names of what is on the screen.
    @MainActor private func need(_ element: XCUIElement, _ seconds: TimeInterval) {
        if element.waitForExistence(timeout: seconds) { return }
        shot("not found")
        print("ON THE SCREEN\n\(app.debugDescription)\nEND OF THE SCREEN")
        XCTFail("not found: \(element)")
    }

    @MainActor private func back() { app.navigationBars.buttons.firstMatch.tap() }

    @MainActor private func shot(_ name: String) {
        // Drawings and transitions settle.
        Thread.sleep(forTimeInterval: 1.2)
        let picture = XCTAttachment(screenshot: app.screenshot())
        (picture.name, picture.lifetime) = (name, .keepAlways)
        add(picture)
    }
}
