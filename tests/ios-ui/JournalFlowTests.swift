import XCTest

// Runs only in a disposable CI iPhone simulator with synthetic content.
final class JournalFlowTests: XCTestCase {
    private let app = XCUIApplication()

    private func reveal(_ element: XCUIElement, name: String, up: Bool = true,
                        file: StaticString = #filePath, line: UInt = #line) {
        for _ in 0..<12 {
            if element.exists && element.isHittable { return }
            if up { app.swipeUp() } else { app.swipeDown() }
        }
        XCTFail("Could not reach " + name, file: file, line: line)
    }

    private func menu(_ item: String) {
        app.buttons["Menu"].tap()
        let button = app.buttons[item]
        XCTAssertTrue(button.waitForExistence(timeout: 5))
        button.tap()
    }

    func testJournalGoalsReviewsAndConsent() throws {
        continueAfterFailure = false
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_AU"]
        app.launch()
        XCTAssertTrue(app.navigationBars["Enchiridion"].waitForExistence(timeout: 10))
        let writing = app.textViews["daily-writing"]
        reveal(writing, name: "daily writing")
        writing.tap()
        writing.typeText("Synthetic private daily writing")

        let goalInput = app.textFields["new-daily-goal"]
        reveal(goalInput, name: "daily goal input")
        goalInput.tap()
        goalInput.typeText("Synthetic daily goal")
        let addGoal = app.buttons["add-daily-goal"]
        reveal(addGoal, name: "add daily goal")
        addGoal.tap()

        let water = app.buttons["Add water"]
        reveal(water, name: "water log")
        water.tap()
        let amount = app.textFields["log-value"]
        XCTAssertTrue(amount.waitForExistence(timeout: 5))
        amount.tap()
        amount.typeText("0.25")
        app.buttons["Save"].tap()

        let next = app.buttons["next-day"]
        reveal(next, name: "next day", up: false)
        next.tap()
        let carried = app.buttons["Synthetic daily goal, unfinished"]
        reveal(carried, name: "carried daily goal")
        carried.tap()
        XCTAssertTrue(app.buttons["Synthetic daily goal, completed"].exists)
        reveal(next, name: "next day after completion", up: false)
        next.tap()
        XCTAssertEqual(app.staticTexts["journal-status"].label, "Empty entry")
        reveal(addGoal, name: "daily goals after completion")
        XCTAssertFalse(app.buttons["Synthetic daily goal, unfinished"].exists)
        XCTAssertFalse(app.buttons["Synthetic daily goal, completed"].exists)

        app.terminate()
        app.launch()
        XCTAssertTrue(writing.waitForExistence(timeout: 10))
        XCTAssertTrue((writing.value as? String)?.contains("Synthetic private daily writing") == true)

        menu("Weekly")
        XCTAssertTrue(app.navigationBars["Weekly review"].waitForExistence(timeout: 5))
        let weeklyGoal = app.textFields["period-goal-input"]
        reveal(weeklyGoal, name: "weekly goal input")
        weeklyGoal.tap()
        weeklyGoal.typeText("Synthetic weekly goal")
        let addPeriodGoal = app.buttons["add-period-goal"]
        reveal(addPeriodGoal, name: "add weekly goal")
        addPeriodGoal.tap()
        let completedGoal = app.switches["Synthetic weekly goal"]
        reveal(completedGoal, name: "weekly goal")
        completedGoal.tap()
        let waterTotal = app.staticTexts["0.25 L"]
        reveal(waterTotal, name: "weekly water total")
        XCTAssertTrue(waterTotal.exists)
        app.buttons["Done"].tap()
        menu("Weekly")
        reveal(completedGoal, name: "saved weekly goal")
        XCTAssertEqual(completedGoal.value as? String, "1")
        app.buttons["Period"].tap()
        app.buttons["Monthly"].tap()
        XCTAssertTrue(app.navigationBars["Monthly review"].waitForExistence(timeout: 5))
        app.buttons["Done"].tap()

        menu("Calendar")
        XCTAssertTrue(app.navigationBars["Calendar"].waitForExistence(timeout: 5))
        app.buttons["Previous month"].tap()
        app.buttons["Next month"].tap()
        app.buttons["Done"].tap()

        menu("AI summaries")
        app.buttons["Enable AI summaries"].tap()
        app.alerts.buttons["Enable"].tap()
        app.buttons["Generate insights"].tap()
        let prompt = app.staticTexts["ai-prompt-preview"]
        reveal(prompt, name: "prompt preview")
        XCTAssertTrue(prompt.label.contains("Water (litres)"))
        XCTAssertFalse(prompt.label.contains("Synthetic private daily writing"))
        app.buttons["Close"].tap()
        app.buttons["Add ChatGPT reply"].tap()
        let reply = app.textViews["ChatGPT reply"]
        XCTAssertTrue(reply.waitForExistence(timeout: 5))
        reply.tap()
        reply.typeText("Synthetic saved insight")
        app.buttons["Save"].tap()
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "saved-ai-summary-")).count, 1)
        let withdraw = app.buttons["Withdraw AI consent"]
        reveal(withdraw, name: "withdraw consent")
        withdraw.tap()
        app.alerts.buttons["Delete summaries and turn off"].tap()
        XCTAssertTrue(app.buttons["Enable AI summaries"].waitForExistence(timeout: 5))
        app.buttons["Enable AI summaries"].tap()
        app.alerts.buttons["Enable"].tap()
        XCTAssertTrue(app.staticTexts["No summaries saved yet."].exists)
        app.buttons["Close"].tap()
        reveal(writing, name: "preserved daily writing", up: false)
        XCTAssertTrue((writing.value as? String)?.contains("Synthetic private daily writing") == true)
    }
}
