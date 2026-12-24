import SwiftUI
import Foundation
import UIKit

struct JournalKeyboardToolbar: ToolbarContent {
    var body: some ToolbarContent {
        ToolbarItemGroup(placement: .keyboard) {
            Spacer()
            Button("Done typing") {
                UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            }.accessibilityIdentifier("dismiss-journal-keyboard")
        }
    }
}

final class JournalStore: ObservableObject {
    @Published var day = Date()
    @Published var note = DailyNote()
    @Published var status = ""
    @Published var readable = false
    @Published var activeTasks: [ActiveDailyTask] = []
    @Published var taskError: String?
    var aiPromptChangeCount: Int?
    private var pending = false
    init() { open(Date()) }

    func rootURL() throws -> URL {
        try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                    appropriateFor: nil, create: false).appendingPathComponent("NativeJournal", isDirectory: true)
    }

    private func file(_ date: Date, draft: Bool, createDirectory: Bool = false) throws -> URL {
        let manager = FileManager.default
        var root = try rootURL()
        if createDirectory {
            try manager.createDirectory(at: root, withIntermediateDirectories: true)
            var flags = URLResourceValues()
            flags.isExcludedFromBackup = true
            try root.setResourceValues(flags)
        }
        let formatter = DailyNoteArchive.dateFormatter(calendar: DailyNoteArchive.calendar())
        return root.appendingPathComponent(formatter.string(from: date) + (draft ? ".draft" : ".json"))
    }

    func aiSummary(fullHistory: Bool, includeHabits: Bool, includeWriting: Bool) throws -> AiSummaryPreview {
        let today = Date()
        let calendar = DailyNoteArchive.calendar()
        let root = try file(today, draft: false).deletingLastPathComponent()
        let entries = try DailyNoteArchive.read(from: root, ending: today, fullHistory: fullHistory, calendar: calendar)
        let reviews = fullHistory && includeWriting ? try ReviewArchive(root: root, calendar: calendar).records(through: today) : []
        return try AiSummarySource.create(entries: entries, reviews: reviews, ending: today, fullHistory: fullHistory,
                                          includeHabits: includeHabits, includeWriting: includeWriting, calendar: calendar)
    }
    @discardableResult func open(_ date: Date) -> Bool {
        if pending && !save() { return false }
        do {
            let main = try file(date, draft: false), draft = try file(date, draft: true)
            let retained = FileManager.default.fileExists(atPath: draft.path)
            let url = retained ? draft : main
            let exists = FileManager.default.fileExists(atPath: url.path)
            let loaded = exists ? try JSONDecoder().decode(DailyNote.self, from: Data(contentsOf: url)) : DailyNote()
            day = DailyNoteArchive.calendar().startOfDay(for: date)
            note = loaded
            readable = true
            status = exists ? "Saved on this iPhone" : "Empty entry"
            if retained { _ = save() }
            refreshTasks()
            return true
        } catch {
            day = DailyNoteArchive.calendar().startOfDay(for: date)
            note = DailyNote()
            activeTasks = []
            readable = false
            status = "This entry could not be read. Editing is paused."
            return false
        }
    }
    func hasEntry(_ date: Date) throws -> Bool {
        let main = try file(date, draft: false), draft = try file(date, draft: true)
        let manager = FileManager.default
        let selected = manager.fileExists(atPath: draft.path) ? draft : main
        guard manager.fileExists(atPath: selected.path) else { return false }
        // An unreadable saved file still needs a discoverable calendar marker.
        guard let saved = try? JSONDecoder().decode(DailyNote.self, from: Data(contentsOf: selected)) else { return true }
        return saved.hasContent
    }
    @discardableResult func save() -> Bool {
        guard readable else { return false }
        pending = true
        var retained = false
        do {
            let data = try JSONEncoder().encode(note)
            let draft = try file(day, draft: true, createDirectory: true)
            try data.write(to: draft, options: [.atomic, .completeFileProtection])
            retained = true
            try data.write(to: file(day, draft: false, createDirectory: true), options: [.atomic, .completeFileProtection])
            try FileManager.default.removeItem(at: draft)
            pending = false
            status = "Saved on this iPhone"
            return true
        } catch {
            status = retained ? "Draft kept on this iPhone. Tap Retry save." : "Keep this screen open and tap Retry save."
            return false
        }
    }
    func text(_ key: WritableKeyPath<DailyNote, String>) -> Binding<String> {
        Binding(get: { self.note[keyPath: key] }, set: { value in
            self.note[keyPath: key] = value
            self.save()
        })
    }

    func reflection(_ question: String) -> Binding<String> {
        Binding(get: { self.note.reflections[question] ?? "" }, set: { value in
            self.note.reflections[question] = value
            self.save()
        })
    }

    func refreshTasks() {
        do {
            let calendar = DailyNoteArchive.calendar()
            var entries = try DailyNoteArchive.read(from: rootURL(), ending: day, fullHistory: true, calendar: calendar)
            entries.removeAll { calendar.isDate($0.day, inSameDayAs: day) }
            entries.append(DatedDailyNote(day: day, note: note))
            activeTasks = DailyTasks.active(in: entries, on: day, calendar: calendar)
            taskError = nil
        } catch {
            activeTasks = []
            taskError = "Earlier goals could not be read. Try opening the day again."
        }
    }

    func addTask(_ title: String) {
        guard readable, taskError == nil else { return }
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        note.tasks.append(JournalTask(title: trimmed))
        save()
        refreshTasks()
    }

    func setTask(_ task: ActiveDailyTask, completed: Bool) {
        guard readable, taskError == nil else { return }
        note.taskResults[task.id.uuidString] = completed
        save()
        refreshTasks()
    }

    func prepareToLeave() -> Bool { !pending || save() }
    func move(_ days: Int) {
        if let target = Calendar.current.date(byAdding: .day, value: days, to: day) { open(target) }
    }
}
@main struct EnchiridionApp: App {
    @StateObject private var journal = JournalStore()
    @StateObject private var lock = JournalLock()
    @Environment(\.scenePhase) private var phase
    var body: some Scene {
        WindowGroup {
            ZStack {
                DailyScreen(journal: journal, lock: lock)
                    .allowsHitTesting(!lock.locked)
                    .accessibilityHidden(lock.locked)
                if phase != .active || lock.locked { Color(uiColor: .systemBackground).ignoresSafeArea() }
            }
            .onAppear { lock.refresh() }
        }
    }
}
struct DailyScreen: View {
    @ObservedObject var journal: JournalStore
    @ObservedObject var lock: JournalLock
    @State private var showingLock = false
    @State private var editing: LogItem?
    @State private var removing: UUID?
    @State private var showingCalendar = false
    @State private var appointment: AppointmentDestination?
    private enum SummaryDestination: String, Identifiable {
        case overview, insights
        var id: String { rawValue }
    }
    @State private var summaryDestination: SummaryDestination?
    @State private var reviewPeriod: JournalPeriod?
    let categories = JournalMetric.allCases.map(\.rawValue)
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(journal.day.formatted(date: .complete, time: .omitted)).font(.headline)
                    Text(journal.status).font(.footnote).accessibilityIdentifier("journal-status")
                    if journal.status.contains("Retry") { Button("Retry save") { journal.save() } }
                }
                if journal.readable {
                    Section("Free writing") {
                        TextEditor(text: journal.text(\.body)).frame(minHeight: 120)
                            .accessibilityLabel("Daily free writing").accessibilityIdentifier("daily-writing")
                    }
                    DailyPlanSection(journal: journal)
                    Section("My small step towards this week’s goals") { TextEditor(text: journal.text(\.step)).frame(minHeight: 60) }
                    ForEach(categories, id: \.self) { category in
                        Section(category) {
                            ForEach(journal.note.records.filter { $0.category == category }) { record in
                                Button { editing = record } label: {
                                    HStack {
                                        Text(record.time.formatted(date: .omitted, time: .shortened))
                                        Text(record.value + " " + record.unit)
                                    }
                                }.swipeActions {
                                    Button("Remove", role: .destructive) { removing = record.id }
                                }
                            }
                            Button("Add " + category.lowercased()) {
                                let unit = category == "Water" ? "L" : category == "Mood" ? "/ 5" : category == "Energy" ? "/ 10"
                                    : category == "Sleep" ? "hours" : category == "Food" ? "Meal" : category == "Socialising" ? "" : "min"
                                editing = LogItem(category: category, value: "", unit: unit)
                            }
                        }
                    }
                    Section("Guided reflection") {
                        ForEach(["How did the day go?", "What was I grateful for today?", "What went well?",
                                 "What challenged me, and what did I learn?", "What would help tomorrow?"], id: \.self) { question in
                            JournalWritingField(title: question, text: journal.reflection(question))
                        }
                    }
                }
                Text("Equinox and Solstice Health and Wellness").font(.footnote)
            }.id(journal.day).scrollDismissesKeyboard(.interactively).navigationTitle("Enchiridion")
            .toolbar {
                JournalKeyboardToolbar()
                ToolbarItemGroup(placement: .bottomBar) {
                    Button("Previous") { journal.move(-1) }.accessibilityIdentifier("previous-day")
                    Spacer()
                    Button("Today") { journal.open(Date()) }
                    Spacer()
                    Button("Next") { journal.move(1) }.accessibilityIdentifier("next-day")
                }
                ToolbarItem(placement: .navigationBarLeading) {
                    Button {
                        if journal.prepareToLeave() { summaryDestination = .insights }
                    } label: { Label("Insights", systemImage: "sparkles").labelStyle(.titleAndIcon) }
                    .accessibilityIdentifier("journal-insights")
                }
                ToolbarItem(placement: .navigationBarTrailing) {
                    Menu("Menu") {
                        if lock.enabled {
                            Button("Lock now") { lock.lockNow() }
                        }
                        Button("Calendar") { if journal.prepareToLeave() { showingCalendar = true } }
                        ForEach(JournalPeriod.allCases) { period in
                            Button(period.label) { if journal.prepareToLeave() { reviewPeriod = period } }
                        }
                        Button("Prepare for appointment") { if journal.prepareToLeave() { appointment = .prepare } }
                        Button("Report drafts") { if journal.prepareToLeave() { appointment = .drafts } }
                        Button("AI summaries") { if journal.prepareToLeave() { summaryDestination = .overview } }
                        Button("App lock") { if journal.prepareToLeave() { showingLock = true } }
                    }
                }
            }
            .sheet(item: $editing) { record in
                RecordEditor(record: record) { updated in
                    if let i = journal.note.records.firstIndex(where: { $0.id == updated.id }) { journal.note.records[i] = updated }
                    else { journal.note.records.append(updated) }
                    journal.save()
                }
            }
            .sheet(isPresented: $showingLock) { JournalLockSettings(lock: lock) }
            .sheet(isPresented: $showingCalendar) {
                CalendarPicker(journal: journal)
            }
            .sheet(item: $appointment) { destination in
                AppointmentScreen(destination: destination, root: try? journal.rootURL())
            }
            .sheet(item: $summaryDestination) { destination in
                AISummariesScreen(journal: journal, quick: destination == .insights)
            }
            .sheet(item: $reviewPeriod) { period in
                ReviewsScreen(journal: journal, period: period, date: journal.day)
            }
            .confirmationDialog("Remove this record?", isPresented: Binding(get: { removing != nil }, set: { if !$0 { removing = nil } }), presenting: removing) { id in
                Button("Remove", role: .destructive) { journal.note.records.removeAll { $0.id == id }; journal.save() }
            }
        }
    }
}

struct GoalButton: View {
    let title: String
    let completed: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Label(title, systemImage: completed ? "checkmark.circle.fill" : "circle")
                .strikethrough(completed)
        }
        .accessibilityLabel(title + (completed ? ", completed" : ", unfinished"))
        .accessibilityHint(completed ? "Mark unfinished" : "Mark completed")
    }
}

struct DailyPlanSection: View {
    @ObservedObject var journal: JournalStore
    @State private var newGoal = ""

    var body: some View {
        Section("Goals and intentions") {
            JournalWritingField(title: "What is my intention today?", text: journal.text(\.intention))
            if !journal.note.goals.isEmpty {
                JournalWritingField(title: "Earlier goals for today", text: journal.text(\.goals))
            }
            ForEach(journal.activeTasks) { task in
                GoalButton(title: task.task.title, completed: task.completed) {
                    journal.setTask(task, completed: !task.completed)
                }
                .accessibilityIdentifier("daily-task-\(task.id.uuidString)")
            }
            if let error = journal.taskError { Text(error).foregroundStyle(.red) }
            TextField("New daily goal", text: $newGoal)
                .accessibilityIdentifier("new-daily-goal")
            Button("Add daily goal") {
                journal.addTask(newGoal)
                newGoal = ""
            }.accessibilityIdentifier("add-daily-goal")
                .disabled(newGoal.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || journal.taskError != nil)
            Text("Unfinished goals carry into later days. Completed goals stay on the day you finish them.")
                .font(.footnote).foregroundStyle(.secondary)
        }
    }
}

struct JournalWritingField: View {
    let title: String
    @Binding var text: String
    var body: some View {
        VStack(alignment: .leading) {
            Text(title).font(.subheadline)
            TextEditor(text: $text).frame(minHeight: 65).accessibilityLabel(title)
        }
    }
}

struct CalendarPicker: View {
    @ObservedObject var journal: JournalStore
    @Environment(\.dismiss) private var dismiss
    @State private var month = Calendar.current.dateInterval(of: .month, for: Date())?.start ?? Date()
    @State private var entryDays = Set<Int>()
    @State private var availabilityError: String?
    private let calendar = DailyNoteArchive.calendar()
    private let columns = Array(repeating: GridItem(.flexible()), count: 7)

    private var weekdayNames: [String] {
        let names = calendar.shortStandaloneWeekdaySymbols
        let start = max(0, min(names.count - 1, calendar.firstWeekday - 1))
        return Array(names.dropFirst(start)) + Array(names.prefix(start))
    }
    private var dates: [Date?] {
        guard let interval = calendar.dateInterval(of: .month, for: month),
              let dayRange = calendar.range(of: .day, in: .month, for: month) else { return [] }
        let firstWeekday = calendar.component(.weekday, from: interval.start)
        let leading = (firstWeekday - calendar.firstWeekday + 7) % 7
        var result = Array<Date?>(repeating: nil, count: leading)
        for day in dayRange {
            if let date = calendar.date(byAdding: .day, value: day - 1, to: interval.start) {
                result.append(date)
            }
        }
        while result.count % 7 != 0 { result.append(nil) }
        return result
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                HStack {
                    Button("Previous month") { changeMonth(-1) }.accessibilityLabel("Previous month")
                    Spacer()
                    Text(month.formatted(.dateTime.month(.wide).year())).font(.headline)
                    Spacer()
                    Button("Next month") { changeMonth(1) }.accessibilityLabel("Next month")
                }
                LazyVGrid(columns: columns, spacing: 8) {
                    ForEach(weekdayNames.indices, id: \.self) { index in
                        Text(weekdayNames[index]).font(.caption).frame(maxWidth: .infinity)
                    }
                    ForEach(dates.indices, id: \.self) { index in
                        if let date = dates[index] {
                            let day = calendar.component(.day, from: date)
                            Button {
                                if journal.open(date) { dismiss() }
                            } label: {
                                VStack(spacing: 3) {
                                    Text("\(day)")
                                    Circle().fill(entryDays.contains(day) ? Color.accentColor : .clear)
                                        .frame(width: 5, height: 5)
                                }
                                .frame(maxWidth: .infinity, minHeight: 40)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(date.formatted(date: .complete, time: .omitted) + (entryDays.contains(day) ? ", entry exists" : ", no entry"))
                        } else {
                            Color.clear.frame(minHeight: 40)
                        }
                    }
                }
                Text("A dot marks a date with an entry. Opening an empty date does not create a note.")
                    .font(.footnote).foregroundStyle(.secondary)
                if let availabilityError {
                    Text(availabilityError).font(.footnote).foregroundStyle(.red)
                }
                Spacer()
            }
            .padding()
            .navigationTitle("Calendar")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
            }
            .onAppear {
                month = calendar.dateInterval(of: .month, for: journal.day)?.start ?? journal.day
                refreshEntryDays()
            }
            .onChange(of: month) { _ in refreshEntryDays() }
        }
    }

    private func changeMonth(_ offset: Int) {
        if let updated = calendar.date(byAdding: .month, value: offset, to: month) { month = updated }
    }

    private func refreshEntryDays() {
        guard let dayRange = calendar.range(of: .day, in: .month, for: month),
              let interval = calendar.dateInterval(of: .month, for: month) else {
            availabilityError = "Entry availability could not be checked."
            entryDays = []
            return
        }
        do {
            var found = Set<Int>()
            for day in dayRange {
                guard let date = calendar.date(byAdding: .day, value: day - 1, to: interval.start) else { continue }
                if try journal.hasEntry(date) { found.insert(day) }
            }
            entryDays = found
            availabilityError = nil
        } catch {
            entryDays = []
            availabilityError = "Entry availability could not be checked."
        }
    }
}
struct RecordEditor: View {
    @State var record: LogItem
    let commit: (LogItem) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    var valid: Bool {
        if record.category == "Food" { return !record.value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
        if record.category == "Socialising" { return ["Yes", "No"].contains(record.value) }
        guard let value = JournalMetric.number(record.value) else { return false }
        if record.category == "Water" || record.category == "Sleep" { return true }
        if record.category == "Mood" { return value.rounded() == value && (1...5).contains(value) }
        if record.category == "Energy" { return value.rounded() == value && (1...10).contains(value) }
        return value.rounded() == value
    }
    var body: some View {
        NavigationStack {
            Form {
                if record.category == "Socialising" {
                    Picker("Did I socialise?", selection: $record.value) {
                        Text("Choose").tag("")
                        Text("Yes").tag("Yes")
                        Text("No").tag("No")
                    }
                } else {
                    TextField(record.category == "Food" ? "Food or meal" : record.category == "Mood" ? "Mood from 1 to 5"
                              : record.category == "Energy" ? "Energy from 1 to 10" : record.category == "Water" ? "Amount"
                              : record.category == "Sleep" ? "Hours" : "Minutes", text: $record.value)
                        .keyboardType(record.category == "Food" ? .default : .decimalPad)
                        .accessibilityIdentifier("log-value")
                }
                if record.category == "Water" {
                    Picker("Unit", selection: $record.unit) {
                        ForEach(["mL","L","US fl oz","Imperial fl oz"], id: \.self) { Text($0) }
                    }
                }
                if record.category == "Food" {
                    Picker("Type", selection: $record.unit) {
                        Text("Unspecified").tag("")
                        Text("Meal").tag("Meal")
                        Text("Snack").tag("Snack")
                    }
                }
                DatePicker("Time", selection: $record.time, displayedComponents: .hourAndMinute)
            }.navigationTitle(record.category).toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Save") { commit(record); dismiss() }.disabled(!valid) }
            }
        }
        .onAppear {
            if record.category == "Socialising", let old = JournalMetric.number(record.value) {
                record.value = old > 0 ? "Yes" : "No"
                record.unit = ""
            }
            if record.category == "Sleep", record.unit == "min", let minutes = JournalMetric.number(record.value) {
                record.value = String(minutes / 60)
                record.unit = "hours"
            }
            if record.category == "Energy", record.unit.replacingOccurrences(of: " ", with: "") == "/5",
               let old = JournalMetric.number(record.value), let normalized = JournalRatings.energy(old, unit: record.unit) {
                record.value = String(Int(normalized))
                record.unit = "/ 10"
            }
        }
        .overlay {
            if scenePhase != .active { Color(uiColor: .systemBackground).ignoresSafeArea() }
        }
    }
}
