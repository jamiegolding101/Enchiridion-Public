import SwiftUI
import Charts

struct ReviewExcerpt: Identifiable {
    let date: Date
    let period: JournalPeriod?
    let title: String
    let text: String
    let unavailable: Bool
    var id: Date { date }
}

final class ReviewStore: ObservableObject {
    @Published private(set) var period: JournalPeriod
    @Published private(set) var date: Date
    @Published var note = ReviewNote()
    @Published private(set) var entries: [DatedDailyNote] = []
    @Published private(set) var excerpts: [ReviewExcerpt] = []
    @Published private(set) var status = ""
    @Published private(set) var readable = false
    @Published private(set) var chartError: String?
    @Published private(set) var hasPending = false
    private var archive: ReviewArchive?
    let calendar = DailyNoteArchive.calendar()

    init(root: URL?, period: JournalPeriod, date: Date) {
        self.period = period
        self.date = date
        if let root { archive = ReviewArchive(root: root, calendar: calendar) }
        open(period, date: date)
    }

    @discardableResult func open(_ selected: JournalPeriod, date selectedDate: Date) -> Bool {
        if hasPending && !save() { return false }
        period = selected
        date = selected.start(selectedDate, calendar: calendar)
        entries = []
        excerpts = []
        chartError = nil
        guard let archive else { readable = false; status = "Journal storage could not be opened."; return false }
        do {
            note = try archive.read(period, date)
            readable = true
            status = "Saved on this iPhone when you write."
            if archive.hasDraft(period, date) {
                hasPending = true
                _ = save()
            }
        } catch {
            note = ReviewNote()
            readable = false
            status = "This review could not be read. Editing is paused."
            return false
        }
        refreshSummary()
        return true
    }

    @discardableResult func save() -> Bool {
        guard readable, let archive else { return false }
        hasPending = true
        do {
            try archive.save(note, period: period, date: date)
            hasPending = false
            status = "Saved on this iPhone"
            return true
        } catch {
            status = archive.hasDraft(period, date) ? "Draft kept on this iPhone. Tap Retry save."
                : "Keep this screen open and tap Retry save."
            return false
        }
    }

    func text(_ key: WritableKeyPath<ReviewNote, String>) -> Binding<String> {
        Binding(get: { self.note[keyPath: key] }, set: {
            self.note[keyPath: key] = $0
            self.save()
        })
    }

    func reflection(_ question: String) -> Binding<String> {
        Binding(get: { self.note.reflections[question] ?? "" }, set: {
            self.note.reflections[question] = $0
            self.save()
        })
    }

    func goal(_ id: UUID) -> Binding<Bool> {
        Binding(get: { self.note.goals.first(where: { $0.id == id })?.completed ?? false }, set: { completed in
            guard let index = self.note.goals.firstIndex(where: { $0.id == id }) else { return }
            self.note.goals[index].completed = completed
            self.save()
        })
    }

    func addGoal(_ title: String) {
        let text = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard readable, !text.isEmpty else { return }
        note.goals.append(ReviewGoal(title: text))
        save()
    }

    func move(_ amount: Int) {
        open(period, date: period.shift(date, by: amount, calendar: calendar))
    }

    func prepareToLeave() -> Bool { !hasPending || save() }

    private func refreshSummary() {
        guard let archive else { return }
        let interval = period.interval(date, calendar: calendar)
        do {
            let last = calendar.date(byAdding: .day, value: -1, to: interval.end)!
            entries = try DailyNoteArchive.read(from: archive.root, ending: last, fullHistory: true,
                calendar: calendar, starting: interval.start)
        } catch {
            entries = []
            chartError = "Daily records could not be read. Charts are unavailable for this period."
        }
        if period == .week {
            var day = interval.start
            while day < interval.end {
                let current = day
                let daily = entries.first { calendar.isDate($0.day, inSameDayAs: current) }
                excerpts.append(ReviewExcerpt(date: day, period: nil,
                    title: day.formatted(date: .abbreviated, time: .omitted),
                    text: daily?.note.body ?? "", unavailable: chartError != nil))
                day = calendar.date(byAdding: .day, value: 1, to: day)!
            }
        } else {
            let child: JournalPeriod = period == .month ? .week : period == .quarter ? .month : .quarter
            var cursor = child.start(interval.start, calendar: calendar)
            while cursor < interval.end {
                do {
                    let review = try archive.read(child, cursor)
                    let text = ([review.body] + child.questions.compactMap { review.reflections[$0] })
                        .filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }.joined(separator: "\n")
                    excerpts.append(ReviewExcerpt(date: cursor, period: child,
                        title: child.title(cursor, calendar: calendar), text: text, unavailable: false))
                } catch {
                    excerpts.append(ReviewExcerpt(date: cursor, period: child,
                        title: child.title(cursor, calendar: calendar), text: "", unavailable: true))
                }
                cursor = child.shift(cursor, by: 1, calendar: calendar)
            }
        }
    }
}

struct ReviewsScreen: View {
    @ObservedObject var journal: JournalStore
    @StateObject private var review: ReviewStore
    @State private var newGoal = ""
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase

    init(journal: JournalStore, period: JournalPeriod, date: Date) {
        self.journal = journal
        _review = StateObject(wrappedValue: ReviewStore(root: try? journal.rootURL(), period: period, date: date))
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(review.period.title(review.date, calendar: review.calendar)).font(.headline)
                    Text(review.status).font(.footnote)
                    HStack {
                        Button("Previous") { review.move(-1); newGoal = "" }
                        Spacer()
                        Button("Current") { if review.open(review.period, date: Date()) { newGoal = "" } }
                        Spacer()
                        Button("Next") { review.move(1); newGoal = "" }
                    }.buttonStyle(.borderless)
                    if review.hasPending { Button("Retry save") { review.save() } }
                }
                if review.readable {
                    planning
                    Section("Habit summaries") {
                        Text("Weeks run Monday to Sunday. Missing records stay unknown. Averages use only days with records.")
                            .font(.footnote).foregroundStyle(.secondary)
                        if let error = review.chartError {
                            Text(error).foregroundStyle(.red)
                        } else {
                            ForEach(JournalMetric.allCases) { metric in
                                ReviewChart(metric: metric, buckets: ReviewSummary.buckets(period: review.period,
                                    date: review.date, entries: review.entries, metric: metric, calendar: review.calendar))
                            }
                        }
                    }
                    Section("Reflection") {
                        ForEach(review.period.questions, id: \.self) { question in
                            JournalWritingField(title: question, text: review.reflection(question))
                        }
                        JournalWritingField(title: "Free writing", text: review.text(\.body))
                    }
                    Section("Review these entries") {
                        ForEach(review.excerpts) { excerpt in
                            Button { open(excerpt) } label: {
                                VStack(alignment: .leading, spacing: 5) {
                                    Text(excerpt.title).font(.headline)
                                    Text(excerpt.unavailable ? "This entry could not be read."
                                         : excerpt.text.isEmpty ? "Open entry" : String(excerpt.text.prefix(240)))
                                        .font(.subheadline).foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle(review.period.label + " review")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                JournalKeyboardToolbar()
                ToolbarItem(placement: .cancellationAction) {
                    Button("Done") { if review.prepareToLeave() { dismiss() } }
                }
                ToolbarItem(placement: .navigationBarTrailing) {
                    Menu("Period") {
                        ForEach(JournalPeriod.allCases) { period in
                            Button(period.label) { if review.open(period, date: review.date) { newGoal = "" } }
                        }
                    }
                }
            }
        }
        .interactiveDismissDisabled(review.hasPending)
        .overlay {
            if scenePhase != .active { Color(uiColor: .systemBackground).ignoresSafeArea() }
        }
    }

    private var planning: some View {
        Section("Goals and intentions") {
            JournalWritingField(title: "My intention for this period", text: review.text(\.intention))
            ForEach(review.note.goals) { goal in
                Toggle(goal.title, isOn: review.goal(goal.id))
            }
            TextField("New goal for this period", text: $newGoal).accessibilityIdentifier("period-goal-input")
            Button("Add goal") { review.addGoal(newGoal); newGoal = "" }
                .accessibilityIdentifier("add-period-goal")
                .disabled(newGoal.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            if review.period == .week {
                Button("Plan next week") { review.move(1); newGoal = "" }
            }
        }
    }

    private func open(_ excerpt: ReviewExcerpt) {
        guard review.prepareToLeave() else { return }
        if let period = excerpt.period {
            if review.open(period, date: excerpt.date) { newGoal = "" }
        } else if journal.open(excerpt.date) { dismiss() }
    }
}

private struct ReviewChart: View {
    let metric: JournalMetric
    let buckets: [ReviewBucket]

    private func number(_ value: Double) -> String { value.formatted(.number.precision(.fractionLength(0...2))) }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(metric.rawValue + " · " + metric.unit).font(.headline)
            Text(metric.summaryLabel).font(.caption).foregroundStyle(.secondary)
            if buckets.contains(where: { $0.value != nil }) {
                Chart(buckets) { bucket in
                    if let value = bucket.value {
                        BarMark(x: .value("Period", bucket.label), y: .value(metric.rawValue, value))
                            .foregroundStyle(Color.accentColor)
                    }
                }
                .chartXScale(domain: buckets.map(\.label))
                .chartYAxisLabel(metric.unit)
                .frame(height: 150)
                .accessibilityLabel(metric.rawValue + " chart")
            }
            ForEach(buckets) { bucket in
                HStack(alignment: .top) {
                    Text(bucket.label)
                    Spacer()
                    VStack(alignment: .trailing) {
                        Text(bucket.value.map { number($0) + " " + metric.unit } ?? "No record")
                        Text("\(bucket.recordedDays) of \(bucket.totalDays) days recorded")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }.font(.subheadline).accessibilityElement(children: .combine)
            }
        }.padding(.vertical, 8)
    }
}
