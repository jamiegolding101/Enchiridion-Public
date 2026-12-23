import Foundation

struct LogItem: Codable, Identifiable {
    var id = UUID()
    var time = Date()
    var category: String
    var value: String
    var unit: String
}

enum JournalRatings {
    static func energy(_ amount: Double, unit: String) -> Double? {
        guard amount.isFinite, amount.rounded() == amount else { return nil }
        switch unit.replacingOccurrences(of: " ", with: "") {
        case "/10": return (1...10).contains(amount) ? amount : nil
        case "/5": return (1...5).contains(amount) ? amount * 2 : nil
        default: return nil
        }
    }
}

struct DailyNote: Codable {
    var body = ""
    var goals = ""
    var step = ""
    var records: [LogItem] = []
    var intention = ""
    var tasks: [JournalTask] = []
    var taskResults: [String: Bool] = [:]
    var reflections: [String: String] = [:]

    var hasContent: Bool {
        [body, goals, step, intention].contains { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            || !records.isEmpty || !tasks.isEmpty || !taskResults.isEmpty
            || reflections.values.contains { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    }
}

// Decode 0.12 files without inventing entries or changing existing writing.
extension DailyNote {
    enum CodingKeys: String, CodingKey {
        case body, goals, step, records, intention, tasks, taskResults, reflections
    }
    init(from decoder: Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        body = try values.decodeIfPresent(String.self, forKey: .body) ?? ""
        goals = try values.decodeIfPresent(String.self, forKey: .goals) ?? ""
        step = try values.decodeIfPresent(String.self, forKey: .step) ?? ""
        records = try values.decodeIfPresent([LogItem].self, forKey: .records) ?? []
        intention = try values.decodeIfPresent(String.self, forKey: .intention) ?? ""
        tasks = try values.decodeIfPresent([JournalTask].self, forKey: .tasks) ?? []
        taskResults = try values.decodeIfPresent([String: Bool].self, forKey: .taskResults) ?? [:]
        reflections = try values.decodeIfPresent([String: String].self, forKey: .reflections) ?? [:]
    }
}

struct JournalTask: Codable, Identifiable {
    var id = UUID()
    var title: String
}

struct DatedDailyNote {
    let day: Date
    let note: DailyNote
}

struct ActiveDailyTask: Identifiable {
    let task: JournalTask
    let source: Date
    let completed: Bool
    var id: UUID { task.id }
}

enum DailyTasks {
    // Completion is recorded on the selected day, preserving earlier history.
    static func active(in entries: [DatedDailyNote], on date: Date, calendar: Calendar) -> [ActiveDailyTask] {
        let day = calendar.startOfDay(for: date)
        var tasks: [UUID: (JournalTask, Date)] = [:]
        var results: [UUID: (Bool, Date)] = [:]
        var order: [UUID] = []
        for entry in entries.sorted(by: { $0.day < $1.day }) {
            let source = calendar.startOfDay(for: entry.day)
            guard source <= day else { continue }
            for task in entry.note.tasks where tasks[task.id] == nil {
                tasks[task.id] = (task, source)
                order.append(task.id)
            }
            for (rawID, completed) in entry.note.taskResults {
                if let id = UUID(uuidString: rawID), tasks[id] != nil { results[id] = (completed, source) }
            }
        }
        return order.compactMap { id in
            guard let (task, source) = tasks[id] else { return nil }
            let result = results[id]
            if let (completed, completedOn) = result, completed && completedOn < day { return nil }
            return ActiveDailyTask(task: task, source: source, completed: result?.0 ?? false)
        }
    }
}

enum DailyNoteArchive {
    static func calendar() -> Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        calendar.firstWeekday = 2
        calendar.minimumDaysInFirstWeek = 1
        return calendar
    }

    static func dateFormatter(calendar: Calendar) -> DateFormatter {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.calendar = calendar
        formatter.timeZone = calendar.timeZone
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter
    }

    static func read(from root: URL, ending date: Date, fullHistory: Bool, calendar: Calendar,
                     starting: Date? = nil) throws -> [DatedDailyNote] {
        let end = calendar.startOfDay(for: date)
        guard let recentStart = calendar.date(byAdding: .day, value: -29, to: end) else { return [] }
        let start = starting.map { calendar.startOfDay(for: $0) }
        let files = try dailyFiles(in: root, from: fullHistory ? start : max(recentStart, start ?? recentStart),
                                   through: end, calendar: calendar)
        let decoder = JSONDecoder()
        return try files.map { day, file in
            DatedDailyNote(day: day, note: try decoder.decode(DailyNote.self, from: Data(contentsOf: file)))
        }
    }

    // Select the same file for every reader. A pending daily draft takes
    // precedence even if it turns out to be unreadable.
    static func dailyFiles(in root: URL, from start: Date?, through end: Date,
                           calendar: Calendar) throws -> [(day: Date, file: URL)] {
        let formatter = dateFormatter(calendar: calendar)
        let files: [URL]
        do {
            files = try FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: nil, options: .skipsHiddenFiles)
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile || error.code == .fileNoSuchFile {
            return []
        }
        var filesByDay: [Date: URL] = [:]
        for file in files {
            let kind = file.pathExtension
            guard kind == "json" || kind == "draft" else { continue }
            let key = file.deletingPathExtension().lastPathComponent
            guard let day = formatter.date(from: key), formatter.string(from: day) == key,
                  day <= end, day >= (start ?? .distantPast) else { continue }
            if filesByDay[day] == nil || kind == "draft" { filesByDay[day] = file }
        }
        return filesByDay.sorted(by: { $0.key < $1.key }).map { ($0.key, $0.value) }
    }
}
