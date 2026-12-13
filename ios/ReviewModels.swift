import Foundation

enum JournalPeriod: String, Codable, CaseIterable, Identifiable {
    case week, month, quarter, year
    var id: String { rawValue }
    var label: String {
        switch self {
        case .week: return "Weekly"
        case .month: return "Monthly"
        case .quarter: return "Quarterly"
        case .year: return "Yearly"
        }
    }

    func start(_ date: Date, calendar: Calendar) -> Date {
        switch self {
        case .week:
            let day = calendar.startOfDay(for: date)
            let weekday = calendar.component(.weekday, from: day)
            return calendar.date(byAdding: .day, value: -((weekday + 5) % 7), to: day)!
        case .month: return calendar.dateInterval(of: .month, for: date)!.start
        case .quarter:
            let month = calendar.dateInterval(of: .month, for: date)!.start
            return calendar.date(byAdding: .month, value: -((calendar.component(.month, from: month) - 1) % 3), to: month)!
        case .year: return calendar.dateInterval(of: .year, for: date)!.start
        }
    }

    func shift(_ date: Date, by amount: Int, calendar: Calendar) -> Date {
        let anchor = start(date, calendar: calendar)
        switch self {
        case .week: return calendar.date(byAdding: .day, value: 7 * amount, to: anchor)!
        case .month: return calendar.date(byAdding: .month, value: amount, to: anchor)!
        case .quarter: return calendar.date(byAdding: .month, value: 3 * amount, to: anchor)!
        case .year: return calendar.date(byAdding: .year, value: amount, to: anchor)!
        }
    }

    func interval(_ date: Date, calendar: Calendar) -> DateInterval {
        DateInterval(start: start(date, calendar: calendar), end: shift(date, by: 1, calendar: calendar))
    }

    func title(_ date: Date, calendar: Calendar) -> String {
        let formatter = DateFormatter()
        formatter.calendar = calendar
        formatter.timeZone = calendar.timeZone
        switch self {
        case .week:
            // Explicitly match Android's Monday week with 1 January in week 1.
            var weeks = calendar
            weeks.firstWeekday = 2
            weeks.minimumDaysInFirstWeek = 1
            return "Week \(weeks.component(.weekOfYear, from: date)) · \(weeks.component(.yearForWeekOfYear, from: date))"
        case .month:
            formatter.setLocalizedDateFormatFromTemplate("MMMM yyyy")
            return formatter.string(from: date)
        case .quarter: return "Q\((calendar.component(.month, from: date) - 1) / 3 + 1) · \(calendar.component(.year, from: date))"
        case .year: return String(calendar.component(.year, from: date))
        }
    }

    func key(_ date: Date, calendar: Calendar) -> String {
        rawValue + "-" + DailyNoteArchive.dateFormatter(calendar: calendar).string(from: start(date, calendar: calendar))
    }

    var questions: [String] {
        switch self {
        case .week: return ["What went well this week?", "What challenged me, and what did I learn?", "What will I put into practice next week?"]
        case .month: return ["What progress did I make on my goals this month?", "What might explain the differences between weeks?", "What could I change to help?"]
        case .quarter: return ["What progress did I make over these three months?", "What patterns do I notice?", "What matters for the next quarter?"]
        case .year: return ["What mattered most this year?", "What did I learn about myself?", "What will I carry into next year?"]
        }
    }
}

struct ReviewGoal: Codable, Identifiable {
    var id = UUID()
    var title: String
    var completed = false
}

struct ReviewNote: Codable {
    var intention = ""
    var goals: [ReviewGoal] = []
    var body = ""
    var reflections: [String: String] = [:]
}

enum JournalMetric: String, CaseIterable, Identifiable {
    case water = "Water", food = "Food", exercise = "Exercise", sleep = "Sleep"
    case energy = "Energy", mood = "Mood", meditation = "Meditation", socialising = "Socialising"
    var id: String { rawValue }
    var isAverage: Bool { self == .mood || self == .energy }
    var unit: String {
        switch self {
        case .water: return "L"
        case .food: return "logs"
        case .sleep: return "hours"
        case .mood: return "out of 5"
        case .energy: return "out of 10"
        case .socialising: return "days"
        default: return "minutes"
        }
    }
    var summaryLabel: String { isAverage ? "Average of recorded daily averages" : "Total" }

    static func number(_ text: String) -> Double? {
        guard let value = Double(text.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")),
              value.isFinite, value >= 0 else { return nil }
        return value
    }

    static func litres(_ amount: Double, unit: String) -> Double? {
        switch unit {
        case "L": return amount
        case "mL": return amount / 1000
        case "US fl oz": return amount * 0.0295735295625
        case "Imperial fl oz": return amount * 0.0284130625
        default: return nil
        }
    }

    func dailyValue(_ records: [LogItem]) -> Double? {
        let matching = records.filter { $0.category == rawValue }
        if self == .food {
            let count = matching.filter { !$0.value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }.count
            return count == 0 ? nil : Double(count)
        }
        let values: [Double] = matching.compactMap { record in
            if self == .socialising {
                if record.value == "Yes" { return 1 }
                if record.value == "No" { return 0 }
            }
            guard let amount = Self.number(record.value) else { return nil }
            if self == .mood { return (1...5).contains(amount) && amount.rounded() == amount ? amount : nil }
            if self == .energy { return JournalRatings.energy(amount, unit: record.unit) }
            if self == .water { return Self.litres(amount, unit: record.unit) }
            if self == .socialising { return amount.rounded() == amount ? (amount > 0 ? 1 : 0) : nil }
            if self == .sleep { return record.unit == "hours" ? amount : record.unit == "min" ? amount / 60 : nil }
            return record.unit == "min" && amount.rounded() == amount ? amount : nil
        }
        guard !values.isEmpty else { return nil }
        if self == .socialising { return values.max() }
        let total = values.reduce(0, +)
        guard total.isFinite else { return nil }
        return isAverage ? total / Double(values.count) : total
    }
}

struct ReviewBucket: Identifiable {
    let start: Date
    let end: Date
    let label: String
    let value: Double?
    let recordedDays: Int
    let totalDays: Int
    var id: Date { start }
}

enum ReviewSummary {
    static func buckets(period: JournalPeriod, date: Date, entries: [DatedDailyNote], metric: JournalMetric,
                        calendar: Calendar) -> [ReviewBucket] {
        let interval = period.interval(date, calendar: calendar)
        var cursor = interval.start
        var buckets: [ReviewBucket] = []
        let formatter = DateFormatter()
        formatter.calendar = calendar
        formatter.timeZone = calendar.timeZone
        formatter.setLocalizedDateFormatFromTemplate(period == .week ? "EEE" : "d MMM")
        while cursor < interval.end {
            let next: Date
            switch period {
            case .week: next = calendar.date(byAdding: .day, value: 1, to: cursor)!
            case .month: next = JournalPeriod.week.shift(cursor, by: 1, calendar: calendar)
            case .quarter: next = JournalPeriod.month.shift(cursor, by: 1, calendar: calendar)
            case .year: next = JournalPeriod.quarter.shift(cursor, by: 1, calendar: calendar)
            }
            let end = min(next, interval.end)
            let values = entries.filter { $0.day >= cursor && $0.day < end }.compactMap { metric.dailyValue($0.note.records) }
            let sum = values.reduce(0, +)
            let total: Double? = values.isEmpty || !sum.isFinite ? nil : (metric.isAverage ? sum / Double(values.count) : sum)
            let label = period == .year ? JournalPeriod.quarter.title(cursor, calendar: calendar)
                : period == .quarter ? JournalPeriod.month.title(cursor, calendar: calendar) : formatter.string(from: cursor)
            buckets.append(ReviewBucket(start: cursor, end: end, label: label, value: total,
                recordedDays: values.count, totalDays: calendar.dateComponents([.day], from: cursor, to: end).day!))
            cursor = end
        }
        return buckets
    }
}

// All paths are derived from normalized dates. Keep reviews outside daily files
// so AI daily-history selection cannot silently include review writing.
struct DatedReview {
    let period: JournalPeriod
    let start: Date
    let note: ReviewNote
}

struct ReviewArchive {
    let root: URL
    let calendar: Calendar
    var writeData: (Data, URL) throws -> Void = { data, url in
        try data.write(to: url, options: [.atomic, .completeFileProtection])
    }

    private func file(_ period: JournalPeriod, _ date: Date, draft: Bool) -> URL {
        root.appendingPathComponent("reviews", isDirectory: true)
            .appendingPathComponent(period.key(date, calendar: calendar) + (draft ? ".draft" : ".json"))
    }

    func read(_ period: JournalPeriod, _ date: Date) throws -> ReviewNote {
        let main = file(period, date, draft: false), draft = file(period, date, draft: true)
        let manager = FileManager.default
        let selected = manager.fileExists(atPath: draft.path) ? draft : main
        guard manager.fileExists(atPath: selected.path) else { return ReviewNote() }
        return try JSONDecoder().decode(ReviewNote.self, from: Data(contentsOf: selected))
    }

    func hasDraft(_ period: JournalPeriod, _ date: Date) -> Bool {
        FileManager.default.fileExists(atPath: file(period, date, draft: true).path)
    }

    func records(through end: Date) throws -> [DatedReview] {
        let directory = root.appendingPathComponent("reviews", isDirectory: true)
        let files: [URL]
        do { files = try FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil) }
        catch let error as CocoaError where error.code == .fileReadNoSuchFile || error.code == .fileNoSuchFile { return [] }
        let formatter = DailyNoteArchive.dateFormatter(calendar: calendar)
        var seen = Set<String>()
        var result = [DatedReview]()
        for url in files where ["json", "draft"].contains(url.pathExtension) {
            let key = url.deletingPathExtension().lastPathComponent
            let pieces = key.split(separator: "-", maxSplits: 1)
            guard pieces.count == 2, let period = JournalPeriod(rawValue: String(pieces[0])),
                  let date = formatter.date(from: String(pieces[1])), date <= end,
                  key == period.key(date, calendar: calendar), seen.insert(key).inserted else { continue }
            result.append(DatedReview(period: period, start: date, note: try read(period, date)))
        }
        return result.sorted { ($0.start, $0.period.rawValue) < ($1.start, $1.period.rawValue) }
    }

    func save(_ note: ReviewNote, period: JournalPeriod, date: Date) throws {
        let main = file(period, date, draft: false), draft = file(period, date, draft: true)
        var directory = main.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        var flags = URLResourceValues()
        flags.isExcludedFromBackup = true
        try directory.setResourceValues(flags)
        let data = try JSONEncoder().encode(note)
        try writeData(data, draft)
        try writeData(data, main)
        try FileManager.default.removeItem(at: draft)
    }
}
