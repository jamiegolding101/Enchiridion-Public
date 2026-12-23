import Foundation

@main
struct ReportChecks {
    static func main() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Australia/Sydney")!
        let dates = DailyNoteArchive.dateFormatter(calendar: calendar)
        let today = dates.date(from: "2026-10-06")! // includes the DST transition
        func day(_ offset: Int) -> Date { calendar.date(byAdding: .day, value: offset, to: today)! }
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        let archive = ReportArchive(root: root)
        defer { try? FileManager.default.removeItem(at: root) }
        var checks = 0
        func check(_ ok: Bool, _ reason: String) {
            precondition(ok, reason)
            checks += 1
        }
        func report(_ plan: AppointmentPlan) throws -> AppointmentReport {
            try AppointmentReport.make(plan, root: root, today: today, calendar: calendar)
        }

        var plan = AppointmentPlan(today: today, calendar: calendar)
        check(try archive.list().drafts.isEmpty && !FileManager.default.fileExists(atPath: root.path), "no writes while browsing")
        do { _ = try report(plan); preconditionFailure("blank form") } catch ReportError.invalid { checks += 1 }
        plan.practitioner = "GP"
        plan.purpose = "Follow up"
        plan.priorities = "Discuss my routine"
        plan.questions = "What should I track?"
        let plain = try report(plan)
        check(plain.text.contains(plan.questions) && plain.evidence.isEmpty && !plain.text.contains("Daily averages"), "agenda only")
        check(plan.first == day(-29) && plan.last == today && !plan.compare, "default dates")
        plan.first = day(-365)
        check(plan.validationMessage(today: today, calendar: calendar) == nil, "366 inclusive days")
        for (first, last) in [(day(-366), today), (today, day(-1)), (today, day(1))] {
            plan.first = first
            plan.last = last
            do { _ = try report(plan); preconditionFailure("invalid span") } catch ReportError.invalid { checks += 1 }
        }
        plan.useVisit(day(-4), today: today, calendar: calendar)
        check(plan.first == day(-3) && plan.last == today && plan.compare, "day after previous visit")
        plan.resetDates(today: today, calendar: calendar)
        check(plan.first == day(-29) && !plan.compare && plan.previousVisit == nil, "clear visit and comparison")
        plan.useVisit(day(-4), today: today, calendar: calendar)
        plan.measures = [.tracker(.mood), .tracker(.exercise), .tracker(.socialising), .meals]

        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        func path(_ n: Int, _ kind: String = "json") -> URL {
            root.appendingPathComponent(dates.string(from: day(n)) + "." + kind)
        }
        func log(_ name: String, _ value: String, _ unit: String = "") -> LogItem {
            LogItem(category: name, value: value, unit: unit)
        }
        func write(_ n: Int, _ records: [LogItem], kind: String = "json") throws {
            let note = DailyNote(body: "PRIVATE body", goals: "PRIVATE goals", records: records,
                                 intention: "PRIVATE intention", reflections: ["PRIVATE": "PRIVATE answers"])
            try JSONEncoder().encode(note).write(to: path(n, kind))
        }
        try write(-8, [log("Exercise", "999", "min")])
        try write(-7, [log("Mood", "1"), log("Socialising", "No")])
        try write(-4, [log("Mood", "3")])
        try write(-3, [log("Mood", "1")])
        try write(-3, [log("Mood", "5"), log("Mood", "3"), log("Exercise", "0", "min"),
                       log("Socialising", "No"), log("Food", "PRIVATE breakfast", "Meal"),
                       log("Sleep", "450", "min"), log("Energy", "4", "/ 5"),
                       log("Water", "250", "mL"), log("Meditation", "11", "min")], kind: "draft")
        try write(-2, [log("Mood", "2"), log("Socialising", "Yes"), log("Socialising", "PRIVATE friend"),
                       log("Food", "PRIVATE snack", "Snack"), log("Food", "PRIVATE other")])
        try write(-1, [log("Exercise", "999", "min")])
        try Data("damaged".utf8).write(to: path(-1, "draft"))
        try write(1, [log("Exercise", "999", "min")])
        let gp = try report(plan)
        let evidence = gp.evidence.flatMap(\.lines).joined(separator: "\n")
        check(gp.text.contains("2026-10-03 to 2026-10-06") && gp.text.contains("2026-09-29 to 2026-10-02"), "equal local dates")
        check(gp.text.contains("3 out of 5 · 2/4 days logged") && gp.text.contains("Difference · +1 point\n"), "daily means and change")
        check(gp.text.contains("0 minutes · 1/4 days logged") && gp.text.contains("No comparison."), "real zero, absent baseline")
        check(gp.text.contains("50% yes") && gp.text.contains("+50 percentage points"), "social days")
        check(gp.text.contains("0.5 logs · 2/4 days with food logs"), "separate food counts")
        check(gp.text.contains("Unreadable days skipped · 1") && evidence.contains("2026-10-05"), "unreadable draft takes precedence")
        check(evidence.contains("2026-10-03 · 0 minutes") && !gp.text.contains("2026-10-03 · 0 minutes"), "dated readings stay local")
        for forbidden in ["PRIVATE", "999", "Snacks", "Energy", "Meditation", "Sleep", "Water"] {
            check(!gp.text.contains(forbidden) && !evidence.contains(forbidden), "excluded field " + forbidden)
        }

        plan.measures = Set(AppointmentMeasure.choices)
        let all = try report(plan)
        for expected in ["Snacks", "Unspecified food", "8 out of 10", "7.5 hours", "0.25 L", "11 minutes"] {
            check(all.text.contains(expected), "supported tracker " + expected)
        }
        check(!all.text.contains("PRIVATE") && !all.evidence.flatMap(\.lines).joined().contains("PRIVATE"), "no descriptions")
        plan.practitioner = "Psychologist"
        plan.measures = [.tracker(.mood)]
        plan.compare = false
        let psych = try report(plan)
        check(!psych.text.contains("Earlier") && !psych.text.contains("Difference") &&
              psych.evidence.map(\.id) == ["Mood · 2026-10-03 to 2026-10-06", "Unreadable days · 2026-10-03 to 2026-10-06"],
              "declining comparison keeps only current readings and the unreadable day warning")
        check(!psych.text.contains("Exercise") && !psych.text.contains("GP"), "second purpose independent")
        check(try archive.list().drafts.isEmpty, "preview saves nothing")

        let first = try archive.save(title: gp.title, text: gp.text)
        let second = try archive.save(title: psych.title, text: psych.text)
        let reopened = ReportArchive(root: root)
        check(first.id != second.id && reopened.isCurrent(first) && reopened.isCurrent(second), "independent snapshots")
        let edit = try reopened.save(title: "GP follow-up", text: "Only this sentence", replacing: first)
        check(edit.id == first.id && reopened.isCurrent(edit) && reopened.isCurrent(second), "edit only one")
        let savedFile = root.appendingPathComponent("reports/\(edit.id.uuidString).json")
        let persisted = try JSONSerialization.jsonObject(with: Data(contentsOf: savedFile)) as! [String: Any]
        check(Set(persisted.keys) == ["id", "title", "text", "updated"] && persisted["text"] as? String == edit.text, "only the edited snapshot")
        do { try archive.delete(first); preconditionFailure("stale deletion") } catch ReportError.changed { checks += 1 }
        do { try archive.save(title: "Old", text: "Old", replacing: first); preconditionFailure("stale edit") }
        catch ReportError.changed { checks += 1 }
        for bad in [" \n", String(repeating: "🌿", count: 12501)] {
            do { try archive.save(title: "GP", text: bad); preconditionFailure("invalid copy") }
            catch ReportError.invalid { checks += 1 }
        }
        var failing = archive
        failing.writeData = { _, _ in throw CocoaError(.fileWriteOutOfSpace) }
        do { try failing.save(title: "GP", text: "Lost edit", replacing: edit); preconditionFailure("failed write") }
        catch let error as CocoaError where error.code == .fileWriteOutOfSpace { checks += 1 }
        check(archive.isCurrent(edit) && archive.isCurrent(second), "failed write leaves both drafts intact")
        let malformed = root.appendingPathComponent("reports/\(UUID().uuidString).json")
        try Data(contentsOf: savedFile).write(to: malformed)
        let listing = try archive.list()
        check(listing.drafts.count == 2 && listing.unreadable == 1, "mismatched ID isolated")
        try archive.delete(edit)
        check(!archive.isCurrent(edit) && archive.isCurrent(second), "delete only one")
        do { try archive.save(title: "GP", text: "Lost edit", replacing: edit); preconditionFailure("recreated deleted draft") }
        catch ReportError.changed { checks += 1 }
        let entries = try DailyNoteArchive.read(from: root, ending: day(-2), fullHistory: true, calendar: calendar)
        let ai = try AiSummarySource.create(entries: entries, ending: day(-2), fullHistory: true, includeHabits: true,
                                           includeWriting: true, calendar: calendar)
        check(ai.prompt.contains("PRIVATE body") && !ai.prompt.contains("Psychologist") && !ai.prompt.contains(plan.questions),
              "report drafts outside whole-journal source")
        check(AppointmentMeasure.tracker(.water).formatted(0.001) == "0.001 L", "one millilitre stays visible")
        check(AppointmentMeasure.tracker(.water).formatted(0.0001) == "under 0.001 L", "a small positive mean stays distinct from zero")
        check(AppointmentMeasure.meals.dailyValue([log("Food", "PRIVATE invalid", "unknown")]) == nil,
              "invalid food category cannot invent a logged zero")

        // A full leap year with identical day weights across two clock changes.
        let newYear = dates.date(from: "2024-01-01")!, yearEnd = dates.date(from: "2024-12-31")!
        let offset = calendar.dateComponents([.day], from: today, to: newYear).day!
        for index in 0..<366 {
            try write(offset + index, [log("Mood", index.isMultiple(of: 2) ? "1" : "5"),
                                       log("Exercise", "0", "min"), log("Water", "1", "mL")])
        }
        plan.first = newYear
        plan.last = yearEnd
        plan.previousVisit = nil
        plan.practitioner = "GP"
        plan.compare = true
        plan.measures = [.tracker(.mood), .tracker(.exercise), .tracker(.water)]
        let year = try report(plan)
        check(year.text.contains("3 out of 5 · 366/366 days logged") && year.text.contains("0 minutes · 366/366 days logged"),
              "full leap year counts every day, including logged zeroes")
        check(year.text.contains("2022-12-31 to 2023-12-31") && !year.text.contains("Difference ·"), "empty equal baseline")
        check(year.evidence.first?.lines.count == 366 && year.evidence.first?.lines[59].contains("2024-02-29") == true,
              "leap day is the sixtieth dated reading")
        check(!year.text.contains("2024-02-29") && SummaryShare.valid(year.text), "full-year evidence stays outside the copy")
        let yearGP = try archive.save(title: "GP", text: year.text)
        plan.practitioner = "Psychologist"
        plan.measures = [.tracker(.mood)]
        let yearPsych = try archive.save(title: "Psychologist", text: report(plan).text)
        try archive.save(title: "GP", text: "Updated year", replacing: yearGP)
        check(archive.isCurrent(yearPsych) && !yearPsych.text.contains("Exercise"), "same-year drafts stay independent")
        print("PASS \(checks) iPhone appointment, privacy and report storage checks")
    }
}
