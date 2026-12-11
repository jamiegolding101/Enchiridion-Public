import Foundation

@main
struct IosReviewChecks {
    static func main() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Australia/Sydney")!
        calendar.firstWeekday = 2
        calendar.minimumDaysInFirstWeek = 1
        func date(_ year: Int, _ month: Int, _ day: Int) -> Date {
            calendar.date(from: DateComponents(year: year, month: month, day: day))!
        }
        let jan1 = date(2027, 1, 1), jan2 = date(2027, 1, 2), jan3 = date(2027, 1, 3)
        func log(_ category: String, _ value: String, _ unit: String = "") -> LogItem {
            LogItem(category: category, value: value, unit: unit)
        }
        var checks = 0
        func check(_ ok: @autoclosure () -> Bool, _ name: String) {
            precondition(ok(), name)
            checks += 1
        }

        check(JournalPeriod.week.start(jan1, calendar: calendar) == date(2026, 12, 28), "Monday week spans year end")
        check(JournalPeriod.week.title(jan1, calendar: calendar) == "Week 1 · 2027", "January week numbering matches Android")
        check(JournalPeriod.week.start(jan3, calendar: calendar) == date(2026, 12, 28), "Sunday belongs to prior Monday")
        check(JournalPeriod.month.shift(date(2024, 2, 29), by: 1, calendar: calendar) == date(2024, 3, 1), "leap month navigation")
        check(JournalPeriod.quarter.shift(date(2026, 12, 31), by: 1, calendar: calendar) == jan1, "quarter year boundary")
        check(JournalPeriod.year.shift(date(2024, 2, 29), by: 1, calendar: calendar) == date(2025, 1, 1), "year navigation")
        let dstWeek = JournalPeriod.week.interval(date(2026, 10, 4), calendar: calendar)
        check(calendar.dateComponents([.day], from: dstWeek.start, to: dstWeek.end).day == 7, "DST week contains seven local dates")
        check(dstWeek.duration == 167 * 3600, "Sydney spring-forward week is not 168 hours")

        let oldJSON = Data("{\"body\":\"Earlier writing\",\"goals\":\"Earlier goal\",\"step\":\"Small step\",\"records\":[]}".utf8)
        let old = try JSONDecoder().decode(DailyNote.self, from: oldJSON)
        check(old.body == "Earlier writing" && old.goals == "Earlier goal", "0.12 writing preserved")
        check(old.tasks.isEmpty && old.reflections.isEmpty && old.taskResults.isEmpty, "new fields default safely")
        check(!DailyNote().hasContent && old.hasContent, "content markers distinguish blank files")
        do {
            _ = try JSONDecoder().decode(DailyNote.self, from: Data("{\"body\":123}".utf8))
            preconditionFailure("Wrong data type must not be treated as an empty note")
        } catch DecodingError.typeMismatch { checks += 1 }

        let task = JournalTask(title: "Synthetic walk"), other = JournalTask(title: "Synthetic read")
        let entries = [
            DatedDailyNote(day: jan1, note: DailyNote(tasks: [task, other])),
            DatedDailyNote(day: jan2, note: DailyNote(taskResults: [task.id.uuidString: true])),
            DatedDailyNote(day: jan3, note: DailyNote(tasks: [JournalTask(title: "Future task")]))
        ]
        check(DailyTasks.active(in: entries, on: jan1, calendar: calendar).count == 2, "future tasks excluded")
        check(!DailyTasks.active(in: entries, on: jan1, calendar: calendar)[0].completed, "later completion does not rewrite history")
        let onCompletion = DailyTasks.active(in: entries, on: jan2, calendar: calendar)
        check(onCompletion.count == 2 && onCompletion[0].completed, "carried goal can finish on the selected day")
        let afterCompletion = DailyTasks.active(in: entries, on: jan3, calendar: calendar)
        check(!afterCompletion.contains(where: { $0.id == task.id }) && afterCompletion.contains(where: { $0.id == other.id }), "completed stops carrying, unfinished keeps carrying")
        let undone = [entries[0], DatedDailyNote(day: jan2, note: DailyNote(taskResults: [task.id.uuidString: false]))]
        check(DailyTasks.active(in: undone, on: jan3, calendar: calendar).count == 2, "unchecking completion restores rollover")

        check(JournalMetric.water.dailyValue([]) == nil, "missing water stays unknown")
        check(JournalMetric.water.dailyValue([log("Water", "0", "L")]) == 0, "explicit zero stays zero")
        check(JournalMetric.water.dailyValue([log("Water", "250", "mL"), log("Water", "0.75", "L")]) == 1, "mixed water units")
        check(abs(JournalMetric.water.dailyValue([log("Water", "1", "US fl oz")])! - 0.0295735295625) < 1e-12, "US water unit")
        check(JournalMetric.water.dailyValue([log("Water", "NaN", "L"), log("Water", "-1", "L"), log("Water", "1", "unknown")]) == nil, "invalid amounts and units omitted")
        check(JournalMetric.food.dailyValue([log("Food", "Meal", "Meal"), log("Food", "Snack", "Snack")]) == 2, "food logs counted")
        check(JournalMetric.sleep.dailyValue([log("Sleep", "7.5", "hours"), log("Sleep", "30", "min")]) == 8, "sleep units normalized")
        check(JournalMetric.mood.dailyValue([log("Mood", "2"), log("Mood", "4"), log("Mood", "6")]) == 3, "ratings exclude invalid values")
        check(JournalMetric.energy.dailyValue([log("Energy", "4.5")]) == nil, "rating must be an integer")
        check(JournalMetric.energy.dailyValue([log("Energy", "10", "/ 10")]) == 10, "energy matches Android ten-point scale")
        check(JournalMetric.energy.dailyValue([log("Energy", "4", "/ 5"), log("Energy", "8", "/ 10")]) == 8, "earlier five-point energy entries normalize without losing meaning")
        check(JournalMetric.energy.dailyValue([log("Energy", "11", "/ 10"), log("Energy", "6", "/ 5")]) == nil, "out-of-range energy is omitted")
        check(JournalMetric.exercise.dailyValue([log("Exercise", "20.5", "min")]) == nil, "minutes must be whole numbers")
        check(JournalMetric.socialising.dailyValue([log("Socialising", "No")]) == 0, "explicit no is a recorded zero")
        check(JournalMetric.socialising.dailyValue([log("Socialising", "No"), log("Socialising", "Yes")]) == 1, "multiple social logs count one social day")
        check(JournalMetric.socialising.dailyValue([log("Socialising", "15", "min")]) == 1, "legacy social minutes map to yes")

        let daily = [DatedDailyNote(day: jan1, note: DailyNote(records: [log("Mood", "1"), log("Mood", "1"), log("Water", "0", "L")])),
                     DatedDailyNote(day: jan2, note: DailyNote(records: [log("Mood", "5")]))]
        let month = ReviewSummary.buckets(period: .month, date: jan1, entries: daily, metric: .mood, calendar: calendar)
        check(month.first!.value == 3 && month.first!.recordedDays == 2, "monthly averages weight recorded days equally")
        check(month.reduce(0) { $0 + $1.totalDays } == 31, "partial weeks cover exactly the month")
        check(month.first!.start == jan1 && month.last!.end == date(2027, 2, 1), "monthly buckets clipped at month boundaries")
        check(zip(month, month.dropFirst()).allSatisfy { pair in pair.0.end == pair.1.start }, "monthly buckets do not overlap or leave gaps")
        check(month.dropFirst().allSatisfy { $0.value == nil }, "blank buckets are unknown")
        let weekly = ReviewSummary.buckets(period: .week, date: jan1, entries: daily, metric: .water, calendar: calendar)
        check(weekly.count == 7 && weekly.filter { $0.value == 0 }.count == 1, "weekly chart distinguishes zero from six missing days")
        check(ReviewSummary.buckets(period: .year, date: jan1, entries: [], metric: .water, calendar: calendar).count == 4, "year has four quarter buckets")
        check(ReviewSummary.buckets(period: .quarter, date: jan1, entries: [], metric: .water, calendar: calendar).count == 3, "quarter has three month buckets")

        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let archive = ReviewArchive(root: root, calendar: calendar)
        let blank = try archive.read(.month, jan1)
        check(blank.body.isEmpty && !FileManager.default.fileExists(atPath: root.path), "browsing an empty review creates no files")
        var note = ReviewNote()
        note.body = "Synthetic monthly review"
        note.goals = [ReviewGoal(title: "Synthetic monthly goal", completed: true)]
        try archive.save(note, period: .month, date: jan1)
        let reopened = try archive.read(.month, jan2)
        check(reopened.body == note.body && reopened.goals[0].completed, "review and goal survive reopening elsewhere in same month")
        check(!archive.hasDraft(.month, jan1), "successful save clears draft")

        enum SyntheticFailure: Error { case disk }
        var failing = archive
        failing.writeData = { data, url in
            if url.pathExtension == "json" { throw SyntheticFailure.disk }
            try data.write(to: url, options: .atomic)
        }
        note.body = "Newer retained draft"
        do { try failing.save(note, period: .month, date: jan1); preconditionFailure("Injected save must fail") }
        catch SyntheticFailure.disk { checks += 1 }
        check(archive.hasDraft(.month, jan1), "failed canonical save retains draft")
        let retained = try archive.read(.month, jan1)
        check(retained.body == note.body, "draft takes precedence after failed save")
        try archive.save(retained, period: .month, date: jan1)
        check(!archive.hasDraft(.month, jan1), "retry completes and removes draft")
        let canonical = root.appendingPathComponent("reviews/month-2027-01-01.json")
        let before = try Data(contentsOf: canonical)
        let draft = root.appendingPathComponent("reviews/month-2027-01-01.draft")
        try Data("{corrupt".utf8).write(to: draft)
        do { _ = try archive.read(.month, jan1); preconditionFailure("Corrupt draft must surface") }
        catch DecodingError.dataCorrupted { checks += 1 }
        let after = try Data(contentsOf: canonical)
        check(after == before, "reading a corrupt draft never overwrites canonical review")

        // Date filtering happens before decoding, so an unrelated damaged day
        // does not hide all of this month's summaries.
        let formatter = DailyNoteArchive.dateFormatter(calendar: calendar)
        try JSONEncoder().encode(daily[0].note).write(to: root.appendingPathComponent(formatter.string(from: jan1) + ".json"))
        try Data("corrupt unrelated history".utf8).write(to: root.appendingPathComponent("2026-01-01.json"))
        let selected = try DailyNoteArchive.read(from: root, ending: jan3, fullHistory: true, calendar: calendar, starting: jan1)
        check(selected.count == 1 && selected[0].day == jan1, "range selection excludes unrelated corruption and review files")
        print("iOS review, goal, migration and storage checks passed: \(checks)")
    }
}
