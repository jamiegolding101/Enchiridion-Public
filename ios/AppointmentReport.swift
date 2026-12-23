import Foundation

enum AppointmentMeasure: Hashable, Identifiable {
    case tracker(JournalMetric)
    case meals, snacks, unspecifiedFood

    static let choices: [Self] = JournalMetric.allCases.flatMap { metric -> [Self] in
        metric == .food ? [.meals, .snacks, .unspecifiedFood] : [.tracker(metric)]
    }

    var id: String {
        switch self {
        case .tracker(let metric): return metric.rawValue
        case .meals: return "Meals"
        case .snacks: return "Snacks"
        case .unspecifiedFood: return "Unspecified food"
        }
    }

    func dailyValue(_ records: [LogItem]) -> Double? {
        if case let .tracker(metric) = self { return metric.dailyValue(records) }
        let food = records.filter {
            $0.category == JournalMetric.food.rawValue && ["Meal", "Snack", ""].contains($0.unit)
                && !$0.value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }
        guard !food.isEmpty else { return nil }
        let kind = self == .meals ? "Meal" : self == .snacks ? "Snack" : ""
        return Double(food.filter { $0.unit == kind }.count)
    }

    func formatted(_ value: Double, difference: Bool = false) -> String {
        let amount = self == .tracker(.socialising) ? value * 100 : value
        let rounded = abs(amount).formatted(.number.locale(Locale(identifier: "en_AU")).precision(.fractionLength(0...3)))
        let number = rounded == "0" && amount != 0 ? "under 0.001" : rounded
        let sign = difference && rounded != "0" ? (amount < 0 ? "−" : "+") : ""
        let point = number == "1" ? "point" : "points"
        let unit: String
        switch self {
        case .tracker(.socialising): unit = difference ? " percentage " + point : "% yes"
        case .tracker(let metric) where metric.isAverage && difference: unit = " " + point
        case .tracker(.sleep): unit = number == "1" ? " hour" : " hours"
        case .tracker(.exercise), .tracker(.meditation): unit = number == "1" ? " minute" : " minutes"
        case .tracker(let metric): unit = " " + metric.unit
        default: unit = number == "1" ? " log" : " logs"
        }
        return sign + number + unit
    }
}

struct AppointmentPlan {
    var practitioner = ""
    var purpose = ""
    var priorities = ""
    var questions = ""
    var measures = Set<AppointmentMeasure>()
    var first: Date
    var last: Date
    var previousVisit: Date?
    var compare = false

    init(today: Date, calendar: Calendar) {
        last = calendar.startOfDay(for: today)
        first = calendar.date(byAdding: .day, value: -29, to: last)!
    }

    mutating func useVisit(_ visit: Date, today: Date, calendar: Calendar) {
        previousVisit = calendar.startOfDay(for: visit)
        first = calendar.date(byAdding: .day, value: 1, to: calendar.startOfDay(for: visit))!
        last = calendar.startOfDay(for: today)
        compare = true
    }

    mutating func resetDates(today: Date, calendar: Calendar) {
        let recent = Self(today: today, calendar: calendar)
        first = recent.first
        last = recent.last
        previousVisit = nil
        compare = false
    }

    func validationMessage(today: Date, calendar: Calendar) -> String? {
        let fields = [practitioner, purpose, priorities]
        if fields.contains(where: { $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) {
            return "Enter a practitioner, visit purpose and your priorities."
        }
        if (fields + [questions]).contains(where: { $0.utf16.count > 1500 }) {
            return "Keep each appointment field within 1,500 characters."
        }
        let start = calendar.startOfDay(for: first), end = calendar.startOfDay(for: last)
        guard let distance = calendar.dateComponents([.day], from: start, to: end).day,
              (0..<366).contains(distance), end <= calendar.startOfDay(for: today) else {
            return "Choose 1 to 366 days ending today or earlier."
        }
        return nil
    }
}

struct AppointmentReport {
    let title: String
    let text: String
    // Never encoded, added to the report text or passed to the share sheet.
    let evidence: [Evidence]

    struct Evidence: Identifiable {
        let id: String
        let lines: [String]
    }

    private struct Window {
        let span: String
        let days: Int
        var values = [AppointmentMeasure: [Double]]()
        var readings = [AppointmentMeasure: [String]]()
        var unreadable = [String]()

        mutating func record(_ logs: [LogItem], on date: String, measures: [AppointmentMeasure]) {
            for measure in measures {
                guard let value = measure.dailyValue(logs) else { continue }
                values[measure, default: []].append(value)
                readings[measure, default: []].append("\(date) · \(measure.formatted(value))")
            }
        }

        func mean(_ measure: AppointmentMeasure) -> Double? {
            guard let logs = values[measure], !logs.isEmpty else { return nil }
            // Avoid an overflowing sum when several large values are recorded.
            return logs.enumerated().reduce(0.0) { mean, entry in
                mean + (entry.element - mean) / Double(entry.offset + 1)
            }
        }

        func summary(_ measure: AppointmentMeasure) -> String {
            let average = mean(measure).map { measure.formatted($0) } ?? "No logs"
            let denominator = measure == .meals || measure == .snacks || measure == .unspecifiedFood
                ? "days with food logs" : "days logged"
            return "\(average) · \(values[measure]?.count ?? 0)/\(days) \(denominator)"
        }
    }

    static func make(_ plan: AppointmentPlan, root: URL, today: Date, calendar: Calendar) throws -> Self {
        guard plan.validationMessage(today: today, calendar: calendar) == nil else { throw ReportError.invalid }
        let start = calendar.startOfDay(for: plan.first), end = calendar.startOfDay(for: plan.last)
        let days = calendar.dateComponents([.day], from: start, to: end).day! + 1
        let dates = DailyNoteArchive.dateFormatter(calendar: calendar)
        func span(_ first: Date, _ last: Date) -> String {
            "\(dates.string(from: first)) to \(dates.string(from: last))"
        }
        let title = plan.practitioner.trimmingCharacters(in: .whitespacesAndNewlines)
        var sections = ["My priorities\n" + plan.priorities, "For \(title)\n" + plan.purpose]
        if !plan.questions.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            sections.append("Questions to ask\n" + plan.questions)
        }
        if let visit = plan.previousVisit { sections.append("Previous visit · " + dates.string(from: visit)) }
        let measures = AppointmentMeasure.choices.filter { plan.measures.contains($0) }
        var current = Window(span: span(start, end), days: days)
        sections.append("Selected period · " + current.span)
        guard !measures.isEmpty else {
            return Self(title: title, text: sections.joined(separator: "\n\n"), evidence: [])
        }

        let lower = plan.compare ? calendar.date(byAdding: .day, value: -days, to: start)! : start
        let priorEnd = plan.compare ? calendar.date(byAdding: .day, value: -1, to: start)! : start
        var earlier = Window(span: span(lower, priorEnd), days: days)
        if plan.compare { sections.append("Earlier period · " + earlier.span) }
        let files = try DailyNoteArchive.dailyFiles(in: root, from: lower, through: end, calendar: calendar)
        let decoder = JSONDecoder()
        // Decode only the log collection. Writing, goals and reflections are
        // outside the input type, even when a day includes all of them.
        struct Measurements: Decodable { var records: [LogItem]? }
        for (day, file) in files {
            let label = dates.string(from: day)
            guard let dayLogs = try? decoder.decode(Measurements.self, from: Data(contentsOf: file)) else {
                if day < start { earlier.unreadable.append(label) } else { current.unreadable.append(label) }
                continue
            }
            if day < start { earlier.record(dayLogs.records ?? [], on: label, measures: measures) }
            else { current.record(dayLogs.records ?? [], on: label, measures: measures) }
        }

        sections.append("Daily averages\nEach logged day counts once. Gaps are excluded. Different coverage can affect comparisons.")
        for measure in measures {
            var lines = [measure.id, "Selected · " + current.summary(measure)]
            if plan.compare {
                lines.append("Earlier · " + earlier.summary(measure))
                if let now = current.mean(measure), let before = earlier.mean(measure) {
                    lines.append("Difference · " + measure.formatted(now - before, difference: true))
                } else {
                    lines.append("No comparison. One or both periods have no logs.")
                }
            }
            sections.append(lines.joined(separator: "\n"))
        }

        var evidence = [Evidence]()
        for window in plan.compare ? [current, earlier] : [current] {
            for measure in measures {
                evidence.append(Evidence(id: measure.id + " · " + window.span,
                                         lines: window.readings[measure] ?? ["No logs"]))
            }
            if !window.unreadable.isEmpty {
                sections.append("Unreadable days skipped · \(window.unreadable.count) in \(window.span)")
                evidence.append(Evidence(id: "Unreadable days · " + window.span, lines: window.unreadable))
            }
        }
        return Self(title: title, text: sections.joined(separator: "\n\n"), evidence: evidence)
    }
}
