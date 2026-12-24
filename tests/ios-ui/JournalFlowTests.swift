import XCTest

// Runs only in a disposable CI iPhone simulator with synthetic content.
final class JournalFlowTests: XCTestCase {
    private let app = XCUIApplication()

    private func reveal(_ element: XCUIElement, name: String, up: Bool = true,
                        file: StaticString = #filePath, line: UInt = #line) {
        for _ in 0..<24 {
            let bounds = app.frame
            let keyboard = app.keyboards.firstMatch
            let bottom = keyboard.exists ? keyboard.frame.minY - 8 : bounds.maxY - 40
            let top = bounds.minY + 110
            let visible = CGRect(x: bounds.minX, y: top, width: bounds.width, height: max(0, bottom - top))
            if element.exists && element.isHittable {
                let frame = element.frame
                // A bottom toolbar button can cross the conservative content
                // boundary while its center remains fully tappable. Long text
                // previews need only an exposed portion for reading.
                if visible.contains(CGPoint(x: frame.midX, y: frame.midY))
                    || (frame.height > visible.height && frame.intersection(visible).height >= 44) { return }
            }
            let scrollUp = element.exists ? element.frame.midY > visible.midY : up
            // Short drags in the Form margin avoid scrolling inside a text
            // editor and avoid overshooting a row in alternating directions.
            let fromY = top + visible.height * (scrollUp ? 0.72 : 0.28)
            let toY = top + visible.height * (scrollUp ? 0.28 : 0.72)
            let origin = app.coordinate(withNormalizedOffset: .zero)
            let from = origin.withOffset(CGVector(dx: bounds.width * 0.055, dy: fromY - bounds.minY))
            let to = origin.withOffset(CGVector(dx: bounds.width * 0.055, dy: toY - bounds.minY))
            from.press(forDuration: 0.05, thenDragTo: to)
        }
        print("Unreachable synthetic test element: \(name)\n\(app.debugDescription)")
        XCTFail("Could not reach " + name, file: file, line: line)
    }

    private func type(_ text: String, in element: XCUIElement, name: String) {
        reveal(element, name: name)
        element.tap()
        // Allow focus and the keyboard to settle after scroll dismissal.
        _ = app.keyboards.firstMatch.waitForExistence(timeout: 3)
        element.tap()
        element.typeText(text)
        let dismiss = app.buttons["dismiss-journal-keyboard"]
        if dismiss.exists && dismiss.isHittable { dismiss.tap() }
    }

    private func menu(_ item: String) {
        app.buttons["Menu"].tap()
        let button = app.buttons[item]
        XCTAssertTrue(button.waitForExistence(timeout: 5))
        button.tap()
    }

    private func enableSummaries() {
        app.buttons["Enable AI summaries"].tap()
        app.alerts.buttons["Enable"].tap()
        if !app.buttons["Generate insights"].waitForExistence(timeout: 5) {
            let failure = app.staticTexts["consent-failure"]
            XCTFail(failure.exists ? failure.label : "Consent was not recorded")
        }
    }

    // Run in order on a separate simulator with two actual app builds.
    // Only the UI driver is copied to the baseline checkout.
    func testUpgradeSeed() throws {
        continueAfterFailure = false
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_AU", "-OfflinePlanFixture"]
        app.launch()
        XCTAssertTrue(app.navigationBars["Enchiridion"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["journal-insights"].exists)
        XCTAssertEqual(app.staticTexts["journal-status"].label, "Empty entry")
        type("Synthetic upgrade writing", in: app.textViews["daily-writing"], name: "baseline writing")
        menu("AI summaries")
        enableSummaries()
        let connect = app.buttons["Continue with ChatGPT"]
        XCTAssertTrue(connect.waitForExistence(timeout: 5))
        connect.tap()
        XCTAssertTrue(app.buttons["Manage ChatGPT accounts"].waitForExistence(timeout: 12))
        let add = app.buttons["Add ChatGPT reply"]
        reveal(add, name: "baseline reply")
        add.tap()
        type("Before upgrade", in: app.textViews["ChatGPT reply"], name: "baseline manual reply")
        app.buttons["Save"].tap()
        let saved = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "saved-ai-summary-")).firstMatch
        reveal(saved, name: "saved baseline reply")
        saved.tap()
        XCTAssertTrue(app.staticTexts["Before upgrade"].waitForExistence(timeout: 5))
        app.terminate()
    }

    func testUpgradeReopen() throws {
        continueAfterFailure = false
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_AU", "-OfflinePlanFixture"]
        app.launch()
        let writing = app.textViews["daily-writing"]
        XCTAssertTrue(writing.waitForExistence(timeout: 10))
        XCTAssertEqual(writing.value as? String, "Synthetic upgrade writing")
        let shortcut = app.buttons["journal-insights"]
        XCTAssertTrue(shortcut.waitForExistence(timeout: 5))
        shortcut.tap()
        let send = app.buttons["Send entire journal"]
        guard send.waitForExistence(timeout: 10) else {
            let consent = app.buttons["Enable AI summaries"].exists
            let signedOut = app.buttons["Continue with ChatGPT"].exists
            let overview = app.navigationBars["AI summaries"].exists
            let storage = app.buttons["Retry connection storage"].exists
            let failure = app.staticTexts["preview-request-status"].exists
            XCTFail("Missing whole-journal send after update. Consent prompt=\(consent), signed out=\(signedOut), overview=\(overview), storage retry=\(storage), model failure=\(failure)")
            return
        }
        XCTAssertTrue(send.isEnabled, "Existing consent, Keychain account and available model must reopen")
        XCTAssertTrue(app.navigationBars["Entire journal"].exists)
        XCTAssertTrue(app.buttons["Manage usage"].exists)
        let expand = app.buttons["Preview exact text"]
        reveal(expand, name: "preview upgraded writing")
        expand.tap()
        let preview = app.staticTexts["ai-prompt-preview"]
        reveal(preview, name: "upgraded prompt")
        XCTAssertTrue(preview.label.contains("Synthetic upgrade writing"))
        XCTAssertFalse(preview.label.contains("Before upgrade"))
        let collapse = app.buttons["Hide exact text"]
        reveal(collapse, name: "close upgraded preview", up: false)
        collapse.tap()
        let latest = app.buttons["View latest summary"]
        reveal(latest, name: "pre-upgrade reply")
        latest.tap()
        XCTAssertTrue(app.staticTexts["Before upgrade"].waitForExistence(timeout: 5))
        app.navigationBars["Saved summary"].buttons["Close"].tap()
        let saved = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "saved-ai-summary-"))
        reveal(saved.firstMatch, name: "single reply after upgrade")
        XCTAssertEqual(saved.count, 1)
        app.terminate()
    }

    func testAppointmentDraftsStaySeparate() throws {
        continueAfterFailure = false
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_AU"]
        app.launch()
        let journal = app.navigationBars["Enchiridion"]
        XCTAssertTrue(journal.waitForExistence(timeout: 10))
        app.buttons["previous-day"].tap()
        type("Private fictional entry", in: app.textViews["daily-writing"], name: "private entry")
        let mood = app.buttons["Add mood"]
        reveal(mood, name: "mood log")
        mood.tap()
        type("4", in: app.textFields["log-value"], name: "synthetic rating")
        app.buttons["Save"].tap()

        let editor = app.textViews["report-text"]
        let save = app.buttons["save-report"]
        var original = [String: String]()
        let suffix = String(UUID().uuidString.prefix(5))
        let gp = "GP " + suffix, psychologist = "Psychologist " + suffix
        for name in [gp, psychologist] {
            menu("Prepare for appointment")
            XCTAssertTrue(app.navigationBars["Appointment"].waitForExistence(timeout: 5))
            XCTAssertFalse(app.buttons["Review"].isEnabled)
            type(name, in: app.textFields["appointment-practitioner"], name: "practitioner")
            let fields = app.descendants(matching: .any)
            type("Routine check", in: fields["appointment-purpose"].firstMatch, name: "visit purpose")
            type("Fictional priority", in: fields["appointment-priorities"].firstMatch, name: "priorities")
            if name == gp {
                let include = app.switches["report-include-Mood"].firstMatch
                reveal(include, name: "include mood")
                XCTAssertEqual(include.value as? String, "0")
                include.coordinate(withNormalizedOffset: CGVector(dx: 0.91, dy: 0.5)).tap()
                XCTAssertEqual(include.value as? String, "1")
            }
            app.buttons["Review"].tap()
            XCTAssertTrue(editor.waitForExistence(timeout: 8))
            let text = try XCTUnwrap(editor.value as? String)
            XCTAssertEqual(text.contains("Mood"), name == gp)
            XCTAssertFalse(text.contains("Private fictional entry") || text.contains("Water"))
            XCTAssertTrue(text.contains(name) && text.contains("Fictional priority"))
            original[name] = text
            XCTAssertEqual(app.buttons["Preview dated evidence"].exists, name == gp)
            reveal(app.buttons["Show on this phone"], name: "review on phone")
            app.buttons["Show on this phone"].tap()
            XCTAssertTrue(app.staticTexts["reviewed-copy"].waitForExistence(timeout: 5))
            XCTAssertEqual(app.staticTexts["reviewed-copy"].label, text)
            app.buttons["End review"].tap()
            reveal(app.buttons["Share PDF"], name: "protect edited report")
            app.buttons["Share PDF"].tap()
            let consent = app.switches["approve-pdf"]
            XCTAssertTrue(consent.waitForExistence(timeout: 5))
            XCTAssertFalse(app.buttons["Protect PDF"].isEnabled)
            XCTAssertFalse(app.buttons["Choose recipient"].exists)
            for field in ["PDF password", "Repeat PDF password"] {
                app.secureTextFields[field].tap()
                app.secureTextFields[field].typeText("Fictional password 95")
            }
            XCTAssertFalse(app.buttons["Protect PDF"].isEnabled)
            reveal(consent, name: "consent to PDF sharing")
            consent.tap()
            reveal(app.buttons["Protect PDF"], name: "protect PDF")
            app.buttons["Protect PDF"].tap()
            XCTAssertTrue(app.buttons["Choose recipient"].waitForExistence(timeout: 10))
            app.buttons["Discard PDF"].tap()
            XCTAssertFalse(app.buttons["Choose recipient"].exists)
            app.navigationBars["Share PDF"].buttons["Close"].tap()
            save.tap()
            XCTAssertTrue(journal.waitForExistence(timeout: 5))
        }
        app.terminate()
        app.launch()
        XCTAssertTrue(journal.waitForExistence(timeout: 10))
        menu("Report drafts")
        func open(_ name: String) {
            let button = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@ AND label CONTAINS %@",
                                                          "report-draft-", name)).firstMatch
            reveal(button, name: "saved draft")
            button.tap()
            XCTAssertTrue(editor.waitForExistence(timeout: 5))
        }
        open(gp)
        XCTAssertEqual(editor.value as? String, original[gp])
        XCTAssertFalse(app.buttons["Preview dated evidence"].exists)
        type("Edited copy", in: editor, name: "edit GP draft")
        save.tap()
        open(psychologist)
        XCTAssertEqual(editor.value as? String, original[psychologist])
        type("Discard this amendment", in: editor, name: "temporary edit")
        app.navigationBars["Review report"].buttons["Cancel"].tap()
        app.buttons["Discard edits"].tap()
        open(psychologist)
        XCTAssertEqual(editor.value as? String, original[psychologist])
        app.navigationBars["Review report"].buttons["Cancel"].tap()
        open(gp)
        XCTAssertTrue((editor.value as? String)?.contains("Edited copy") == true)
        app.navigationBars["Review report"].buttons["Cancel"].tap()
        app.navigationBars["Report drafts"].buttons["Close"].tap()
        XCTAssertTrue(journal.waitForExistence(timeout: 5))
    }

    func testSyntheticPlanAndSavedReply() throws {
        continueAfterFailure = false
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_AU", "-OfflinePlanFixture"]
        app.launch()
        XCTAssertTrue(app.navigationBars["Enchiridion"].waitForExistence(timeout: 10))
        app.buttons["previous-day"].tap()
        type("Synthetic selected writing", in: app.textViews["daily-writing"], name: "selected writing")
        menu("AI summaries")
        if app.buttons["Enable AI summaries"].waitForExistence(timeout: 2) {
            enableSummaries()
        }
        let connect = app.buttons["Continue with ChatGPT"]
        XCTAssertTrue(connect.waitForExistence(timeout: 5), "Account storage must be available")
        connect.tap()
        XCTAssertTrue(app.buttons["Manage ChatGPT accounts"].waitForExistence(timeout: 12), "Local callback and account save")
        app.terminate()
        app.launch()
        XCTAssertTrue(app.navigationBars["Enchiridion"].waitForExistence(timeout: 10))
        menu("AI summaries")
        XCTAssertTrue(app.buttons["Manage ChatGPT accounts"].waitForExistence(timeout: 5), "Reopen the Keychain profile")
        let writing = app.switches["include-daily-writing"].firstMatch
        reveal(writing, name: "writing choice")
        XCTAssertEqual(writing.value as? String, "0")
        writing.coordinate(withNormalizedOffset: CGVector(dx: 0.91, dy: 0.5)).tap()
        XCTAssertEqual(writing.value as? String, "1")
        app.buttons["Generate insights"].tap()
        let prompt = app.staticTexts["ai-prompt-preview"]
        reveal(prompt, name: "direct preview")
        XCTAssertTrue(prompt.label.contains("Synthetic selected writing"))
        let load = app.buttons["Load ChatGPT models"]
        reveal(load, name: "load models")
        load.tap()
        let picker = app.descendants(matching: .any)["model-selection"].firstMatch
        let send = app.buttons["Send to ChatGPT"]
        for (model, expected) in [
            ("Synthetic offline", "Couldn’t reach ChatGPT. Check your connection and try again."),
            ("Synthetic limit", "Plan usage is unavailable. Check Settings → Usage in ChatGPT before trying again.")
        ] {
            reveal(picker, name: model)
            picker.tap()
            app.buttons[model].tap()
            reveal(send, name: "simulate failed send")
            send.tap()
            let failure = app.staticTexts["preview-request-status"]
            XCTAssertTrue(failure.waitForExistence(timeout: 6))
            XCTAssertEqual(failure.label, expected)
            if model == "Synthetic limit" {
                let usage = app.buttons["Manage usage"]
                reveal(usage, name: "review plan limit")
                usage.tap()
                let destination = app.staticTexts["usage-link-status"]
                XCTAssertTrue(destination.waitForExistence(timeout: 5))
                XCTAssertEqual(destination.label, "https://chatgpt.com/settings/usage")
                XCTAssertEqual(failure.label, expected, "Opening usage must leave the request stopped")
            }
            XCTAssertTrue(send.isEnabled)
            XCTAssertFalse(app.navigationBars["Saved summary"].exists)
        }
        reveal(picker, name: "pending request model")
        picker.tap()
        app.buttons["Synthetic slow reply"].tap()
        reveal(send, name: "simulate slow reply")
        send.tap()
        let cancel = app.buttons["cancel-preview-request"]
        XCTAssertTrue(cancel.waitForExistence(timeout: 5))
        XCTAssertEqual(cancel.label, "Cancel request")
        reveal(cancel, name: "cancel before response")
        cancel.tap()
        XCTAssertTrue(load.waitForExistence(timeout: 5))
        reveal(load, name: "reload after cancellation")
        load.tap()
        reveal(picker, name: "choose a model")
        picker.tap()
        app.buttons["Synthetic model"].tap()
        reveal(send, name: "send direct preview")
        XCTAssertTrue(send.isEnabled)
        send.tap()
        XCTAssertTrue(app.staticTexts["Synthetic direct reply"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["fixture-model"].exists)
        app.buttons["Share summary"].tap()
        let copy = app.textViews["summary-share-draft"]
        XCTAssertTrue(copy.waitForExistence(timeout: 5))
        let text = copy.value as? String ?? ""
        XCTAssertTrue(text.contains("Synthetic direct reply") && text.contains("Period covered"))
        XCTAssertFalse(text.contains("fixture-model") || text.contains("Synthetic selected writing") || text.contains("synthetic-access"))
        reveal(app.buttons["Share PDF"], name: "summary PDF")
        app.buttons["Share PDF"].tap()
        XCTAssertTrue(app.switches["approve-pdf"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Protect PDF"].isEnabled)
        app.navigationBars["Share PDF"].buttons["Close"].tap()
        copy.tap()
        copy.typeText(" Changed copy only")
        XCTAssertFalse(app.buttons["Choose recipient"].exists)
        app.navigationBars["Review shared copy"].buttons["Cancel"].tap()
        XCTAssertTrue(app.staticTexts["Synthetic direct reply"].waitForExistence(timeout: 5))
        app.navigationBars["Saved summary"].buttons["Close"].tap()
        let saved = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "saved-ai-summary-")).firstMatch
        reveal(saved, name: "reopen generated insight")
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "saved-ai-summary-")).count, 1)
        saved.tap()
        XCTAssertTrue(app.staticTexts["Synthetic direct reply"].waitForExistence(timeout: 5))
        app.navigationBars["Saved summary"].buttons["Close"].tap()
        app.navigationBars["AI summaries"].buttons["Close"].tap()
        let shortcut = app.buttons["journal-insights"]
        XCTAssertTrue(shortcut.waitForExistence(timeout: 5))
        shortcut.tap()
        let whole = app.buttons["Send entire journal"]
        XCTAssertTrue(whole.waitForExistence(timeout: 8))
        reveal(whole, name: "whole journal with model ready")
        XCTAssertTrue(whole.isEnabled)
        whole.tap()
        XCTAssertTrue(app.staticTexts["Synthetic direct reply"].waitForExistence(timeout: 8))
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Entire journal")).firstMatch.exists)
        app.navigationBars["Saved summary"].buttons["Close"].tap()
        let withdraw = app.buttons["Withdraw AI consent"]
        reveal(withdraw, name: "withdraw connected account consent")
        withdraw.tap()
        app.alerts.buttons["Delete summaries and turn off"].tap()
        XCTAssertTrue(app.buttons["Enable AI summaries"].waitForExistence(timeout: 5))
    }

    func testAppLockIsOptionalOnFirstUse() throws {
        continueAfterFailure = false
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_AU"]
        app.launch()
        XCTAssertTrue(app.navigationBars["Enchiridion"].waitForExistence(timeout: 10))
        app.buttons["Menu"].tap()
        app.buttons["App lock"].tap()
        XCTAssertTrue(app.staticTexts["App lock is off"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Turn on app lock"].exists)
        app.navigationBars["App lock"].buttons["Done"].tap()
        XCTAssertTrue(app.navigationBars["Enchiridion"].waitForExistence(timeout: 5))
    }

    func testJournalGoalsReviewsAndConsent() throws {
        continueAfterFailure = false
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_AU"]
        app.launch()
        XCTAssertTrue(app.navigationBars["Enchiridion"].waitForExistence(timeout: 10))
        let writing = app.textViews["daily-writing"]
        type("Synthetic private daily writing", in: writing, name: "daily writing")

        let goalInput = app.textFields["new-daily-goal"]
        type("Synthetic daily goal", in: goalInput, name: "daily goal input")
        let addGoal = app.buttons["add-daily-goal"]
        reveal(addGoal, name: "add daily goal")
        addGoal.tap()
        let tasks = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "daily-task-"))
        let created = tasks.firstMatch
        XCTAssertTrue(created.waitForExistence(timeout: 5), "The new goal should appear beside its input")
        XCTAssertEqual(created.label, "Synthetic daily goal, unfinished")
        let taskID = created.identifier

        let water = app.buttons["Add water"]
        reveal(water, name: "water log")
        water.tap()
        let amount = app.textFields["log-value"]
        XCTAssertTrue(amount.waitForExistence(timeout: 5))
        type("0.25", in: amount, name: "water amount")
        app.buttons["Save"].tap()

        let food = app.buttons["Add food"]
        reveal(food, name: "meal log")
        food.tap()
        type("Sample breakfast", in: app.textFields["log-value"], name: "fictional meal")
        app.buttons["Save"].tap()

        let energy = app.buttons["Add energy"]
        reveal(energy, name: "energy log")
        energy.tap()
        type("9", in: app.textFields["log-value"], name: "ten-point energy rating")
        app.buttons["Save"].tap()

        let mood = app.buttons["Add mood"]
        reveal(mood, name: "mood log")
        mood.tap()
        type("4", in: app.textFields["log-value"], name: "five-point mood rating")
        app.buttons["Save"].tap()

        let next = app.buttons["next-day"]
        reveal(next, name: "next day", up: false)
        next.tap()
        let carried = app.buttons[taskID]
        reveal(carried, name: "carried daily goal")
        XCTAssertEqual(carried.label, "Synthetic daily goal, unfinished")
        carried.tap()
        XCTAssertEqual(carried.label, "Synthetic daily goal, completed")
        reveal(next, name: "next day after completion", up: false)
        next.tap()
        XCTAssertEqual(app.staticTexts["journal-status"].label, "Empty entry")
        reveal(addGoal, name: "daily goals after completion")
        XCTAssertEqual(tasks.count, 0)

        app.terminate()
        app.launch()
        XCTAssertTrue(writing.waitForExistence(timeout: 10))
        XCTAssertTrue((writing.value as? String)?.contains("Synthetic private daily writing") == true)

        for value in ["Sample breakfast Meal", "4 / 5"] {
            let record = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", value)).firstMatch
            reveal(record, name: "reopened " + value)
            XCTAssertTrue(record.exists)
        }

        menu("Weekly")
        XCTAssertTrue(app.navigationBars["Weekly review"].waitForExistence(timeout: 5))
        let weeklyGoal = app.textFields["period-goal-input"]
        type("Synthetic weekly goal", in: weeklyGoal, name: "weekly goal input")
        let addPeriodGoal = app.buttons["add-period-goal"]
        reveal(addPeriodGoal, name: "add weekly goal")
        addPeriodGoal.tap()
        let periodTasks = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "period-task-"))
        XCTAssertTrue(periodTasks.firstMatch.waitForExistence(timeout: 5))
        let completedGoal = app.buttons[periodTasks.firstMatch.identifier]
        reveal(completedGoal, name: "weekly goal")
        XCTAssertEqual(completedGoal.label, "Synthetic weekly goal, unfinished")
        completedGoal.tap()
        XCTAssertEqual(completedGoal.label, "Synthetic weekly goal, completed")
        let waterTotal = app.staticTexts["0.25 L"]
        reveal(waterTotal, name: "weekly water total")
        XCTAssertTrue(waterTotal.exists)
        let energyAverage = app.staticTexts["9 out of 10"]
        reveal(energyAverage, name: "weekly ten-point energy average")
        XCTAssertTrue(energyAverage.exists)
        app.buttons["Done"].tap()
        menu("Weekly")
        reveal(completedGoal, name: "saved weekly goal")
        XCTAssertEqual(completedGoal.label, "Synthetic weekly goal, completed")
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
        enableSummaries()
        app.buttons["Generate insights"].tap()
        let prompt = app.staticTexts["ai-prompt-preview"]
        reveal(prompt, name: "prompt preview")
        XCTAssertTrue(prompt.label.contains("Water (litres)"))
        XCTAssertFalse(prompt.label.contains("Synthetic private daily writing"))
        app.navigationBars["Review what you’ll share"].buttons["Close"].tap()
        let addReply = app.buttons["Add ChatGPT reply"]
        reveal(addReply, name: "manual reply")
        addReply.tap()
        let reply = app.textViews["ChatGPT reply"]
        XCTAssertTrue(reply.waitForExistence(timeout: 5))
        type("Synthetic saved insight", in: reply, name: "saved reply")
        app.buttons["Save"].tap()
        let archive = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "saved-ai-summary-"))
        reveal(archive.firstMatch, name: "saved manual reply")
        XCTAssertEqual(archive.count, 1)
        archive.firstMatch.tap()
        app.buttons["Share summary"].tap()
        let manual = app.textViews["summary-share-draft"]
        XCTAssertTrue(manual.waitForExistence(timeout: 5))
        let sharedText = manual.value as? String ?? ""
        XCTAssertTrue(sharedText.contains("Synthetic saved insight"))
        XCTAssertFalse(sharedText.contains("Period covered") || sharedText.contains("Synthetic private daily writing"))
        app.navigationBars["Review shared copy"].buttons["Cancel"].tap()
        app.navigationBars["Saved summary"].buttons["Close"].tap()
        let withdraw = app.buttons["Withdraw AI consent"]
        reveal(withdraw, name: "withdraw consent")
        withdraw.tap()
        app.alerts.buttons["Delete summaries and turn off"].tap()
        XCTAssertTrue(app.buttons["Enable AI summaries"].waitForExistence(timeout: 5))
        enableSummaries()
        reveal(app.staticTexts["No summaries saved yet."], name: "empty archive")
        app.navigationBars["AI summaries"].buttons["Close"].tap()
        reveal(writing, name: "preserved daily writing", up: false)
        XCTAssertTrue((writing.value as? String)?.contains("Synthetic private daily writing") == true)
    }
}
