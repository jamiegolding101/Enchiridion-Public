import Foundation

@main
struct IosAiSummaryChecks {
    static func main() throws {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 0)!
        let end = calendar.date(from: DateComponents(year: 2026, month: 12, day: 10))!
        func day(_ offset: Int) -> Date { calendar.date(byAdding: .day, value: offset, to: end)! }
        let manual = SummaryShare.draft(reply: "Reply 🌿", saved: end, start: nil, end: nil, zone: calendar.timeZone)
        precondition(manual == "Enchiridion · AI-assisted summary\nSaved 2026-12-10\n\nReply 🌿")
        let direct = SummaryShare.draft(reply: "Selected only", saved: end, start: day(-1), end: end, zone: calendar.timeZone)
        precondition(direct == "Enchiridion · AI-assisted summary\nPeriod covered 2026-12-09 to 2026-12-10\nSaved 2026-12-10\n\nSelected only")
        precondition(SummaryShare.valid(direct) && !SummaryShare.valid(" \n\t"))
        precondition(SummaryShare.valid(String(repeating: "x", count: 25000)))
        precondition(!SummaryShare.valid(String(repeating: "x", count: 25001)))
        print("PASS 5 shared summary checks")
        func create(_ entries: [DatedDailyNote], full: Bool = false, habits: Bool = true,
                    writing: Bool = false) throws -> AiSummaryPreview {
            try AiSummarySource.create(entries: entries, ending: end, fullHistory: full,
                                       includeHabits: habits, includeWriting: writing, calendar: calendar)
        }

        let notes = [
            DatedDailyNote(day: day(-40), note: DailyNote(body: "older reflection")),
            DatedDailyNote(day: day(-29), note: DailyNote(body: "boundary reflection")),
            DatedDailyNote(day: end, note: DailyNote(body: "recent reflection", records: [
                LogItem(category: "Food", value: "private food description", unit: ""),
                LogItem(category: "Socialising", value: "private contact name", unit: "min"),
                LogItem(category: "Water", value: "250", unit: "mL"),
                LogItem(category: "Water", value: "0.75", unit: "L")
            ])),
            DatedDailyNote(day: day(1), note: DailyNote(body: "future reflection"))
        ]
        let habits = try create(notes)
        precondition(habits.start == day(-29) && habits.end == end && habits.dayCount == 1)
        precondition(habits.prompt.contains("Food logs (count)"))
        precondition(habits.prompt.contains("\"Water (litres)\":1"))
        for privateText in ["recent reflection", "private food description", "private contact name"] {
            precondition(!habits.prompt.contains(privateText))
        }
        let recentWriting = try create(notes, habits: false, writing: true)
        precondition(recentWriting.dayCount == 2 && recentWriting.prompt.contains("boundary reflection"))
        precondition(recentWriting.prompt.contains("recent reflection") && !recentWriting.prompt.contains("Food logs (count)"))
        precondition(!recentWriting.prompt.contains("older reflection") && !recentWriting.prompt.contains("future reflection"))
        let full = try create(notes, full: true, writing: true)
        precondition(full.dayCount == 3 && full.start == day(-40) && full.prompt.contains("older reflection"))
        precondition(!full.prompt.contains("future reflection"))

        let expanded = DatedDailyNote(day: end, note: DailyNote(records: [
            LogItem(category: "Sleep", value: "7.5", unit: "hours"),
            LogItem(category: "Sleep", value: "30", unit: "min"),
            LogItem(category: "Energy", value: "2", unit: "/ 5"),
            LogItem(category: "Energy", value: "4", unit: "/ 5"),
            LogItem(category: "Socialising", value: "No", unit: "")
        ], intention: "private intention", tasks: [JournalTask(title: "private goal")],
            reflections: ["Gratitude": "private reflection"]))
        let expandedHabits = try create([expanded])
        precondition(expandedHabits.prompt.contains("\"Sleep (hours)\":8"))
        precondition(expandedHabits.prompt.contains("\"Energy (out of 10)\":6"))
        precondition(expandedHabits.prompt.contains("\"Socialised\":false"))
        precondition(!expandedHabits.prompt.contains("private"))
        let expandedWriting = try create([expanded], habits: false, writing: true)
        precondition(["private intention", "private goal", "private reflection"].allSatisfy { expandedWriting.prompt.contains($0) })
        precondition(!expandedWriting.prompt.contains("Sleep (hours)"))

        do { _ = try create(notes, habits: false); preconditionFailure("Empty categories must fail") }
        catch AiSummarySource.SelectionError.noCategories {}
        do { _ = try create([]); preconditionFailure("Empty history must fail") }
        catch AiSummarySource.SelectionError.noRecords {}
        do {
            let oversized = DatedDailyNote(day: end, note: DailyNote(body: String(repeating: "🙂", count: 25_000)))
            _ = try create([oversized], full: true, habits: false, writing: true)
            preconditionFailure("Oversized selection must fail before handoff")
        } catch AiSummarySource.SelectionError.tooLarge(fullHistory: true) {}

        let storage = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: storage, withIntermediateDirectories: false)
        defer { try? FileManager.default.removeItem(at: storage) }
        let formatter = DailyNoteArchive.dateFormatter(calendar: calendar)
        func write(_ note: DailyNote, on date: Date, kind: String) throws {
            let filename = formatter.string(from: date) + "." + kind
            try JSONEncoder().encode(note).write(to: storage.appendingPathComponent(filename))
        }
        for note in notes { try write(note.note, on: note.day, kind: "json") }
        try write(DailyNote(body: "newer draft"), on: end, kind: "draft")
        let archivedRecent = try DailyNoteArchive.read(from: storage, ending: end, fullHistory: false, calendar: calendar)
        precondition(archivedRecent.count == 2 && archivedRecent.first(where: { $0.day == end })?.note.body == "newer draft")
        let archivedFull = try DailyNoteArchive.read(from: storage, ending: end, fullHistory: true, calendar: calendar)
        precondition(archivedFull.count == 3 && !archivedFull.contains(where: { $0.day > end }))
        print("iOS prompt selection and draft precedence passed")
    }
}
