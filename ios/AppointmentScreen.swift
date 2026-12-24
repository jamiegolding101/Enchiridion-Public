import SwiftUI

// A review belongs to the edited copy. Editing or leaving the app cancels approval.
struct PatientReviewActions: View {
    let text: String
    let available: Bool
    @Environment(\.scenePhase) private var phase
    @State private var reading = false
    @State private var approved = false

    var body: some View {
        Section {
            Button("Show on this phone") {
                approved = false
                reading = true
            }
            .disabled(!available)
            .fullScreenCover(isPresented: $reading) {
                NavigationStack {
                    if phase == .active && available {
                        ScrollView {
                            Text(verbatim: text)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding()
                                .accessibilityIdentifier("reviewed-copy")
                        }
                        .navigationTitle("On this phone only")
                        .navigationBarTitleDisplayMode(.inline)
                        .toolbar {
                            ToolbarItem(placement: .confirmationAction) {
                                Button("End review") { reading = false }
                            }
                        }
                    } else {
                        Color(uiColor: .systemBackground).ignoresSafeArea()
                    }
                }
            }
        } footer: {
            Text("Keep hold of your phone. End review returns to your edits without sending a copy.")
        }
        Section {
            Toggle("I agree to share this text with an app that can keep a copy.", isOn: $approved)
                .accessibilityIdentifier("approve-text-copy")
                .disabled(!available)
            ShareLink(item: text) {
                Label("Choose app", systemImage: "square.and.arrow.up")
            }.disabled(!approved || !available || phase != .active)
        } footer: {
            Text("This sends plain text. Check the recipient and remove private details first. A shared copy cannot be recalled.")
        }
        .onChange(of: text) { _ in approved = false }
        .onChange(of: available) { valid in
            if !valid { approved = false; reading = false }
        }
        .onChange(of: phase) { state in
            if state != .active { approved = false; reading = false }
        }
    }
}

enum AppointmentDestination: String, Identifiable {
    case prepare, drafts
    var id: String { rawValue }
}

struct AppointmentScreen: View {
    let destination: AppointmentDestination
    let root: URL?
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase

    var body: some View {
        NavigationStack {
            Group {
                if let root {
                    if destination == .prepare {
                        AppointmentForm(archive: ReportArchive(root: root))
                    } else {
                        ReportDraftList(archive: ReportArchive(root: root))
                    }
                } else {
                    Text("Journal storage is unavailable. Unlock your iPhone and try again.").padding()
                }
            }
            .navigationTitle(destination == .prepare ? "Appointment" : "Report drafts")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if destination == .drafts || root == nil {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Close") { dismiss() }
                    }
                }
            }
        }
        .overlay { if phase != .active { Color(uiColor: .systemBackground).ignoresSafeArea() } }
    }
}

private struct AppointmentForm: View {
    let archive: ReportArchive
    private let calendar = DailyNoteArchive.calendar()
    @Environment(\.scenePhase) private var phase
    @Environment(\.dismiss) private var dismiss
    @State private var plan = AppointmentPlan(today: Date(), calendar: DailyNoteArchive.calendar())
    @State private var editing: ReportCopy?
    @State private var preparing = false
    @State private var failed = false
    @State private var saved = false
    @State private var discarding = false

    private var hasInput: Bool {
        !plan.practitioner.isEmpty || !plan.priorities.isEmpty || !plan.purpose.isEmpty ||
            !plan.questions.isEmpty || !plan.measures.isEmpty
    }

    var body: some View {
        Form {
            Section {
                TextField("Practitioner type", text: $plan.practitioner)
                    .accessibilityIdentifier("appointment-practitioner")
                TextField("Visit purpose", text: $plan.purpose, axis: .vertical)
                    .accessibilityIdentifier("appointment-purpose")
                TextField("My priorities", text: $plan.priorities, axis: .vertical)
                    .accessibilityIdentifier("appointment-priorities")
                TextField("Questions to ask (optional)", text: $plan.questions, axis: .vertical)
            } header: {
                Text("What matters for this visit?")
            } footer: {
                Text("Write an agenda or add measurements below. You can edit the report before saving or sharing it.")
            }

            dateControls

            Section {
                ForEach(AppointmentMeasure.choices) { measure in
                    Toggle(measure.id, isOn: Binding(
                        get: { plan.measures.contains(measure) },
                        set: { include in
                            if include { plan.measures.insert(measure) }
                            else { plan.measures.remove(measure) }
                        }))
                        .accessibilityIdentifier("report-include-" + measure.id)
                }
            } header: {
                Text("Optional measurements")
            } footer: {
                Text("Food shows counts on days with food logs. Socialising shows the percentage of logged days with contact. Journal writing and descriptions stay private.")
            }

            Section {
                if let message = plan.validationMessage(today: Date(), calendar: calendar) {
                    Text(message).font(.footnote).foregroundStyle(.secondary)
                }
                Button("Review report", action: prepare)
                    .disabled(!canReview)
            } footer: {
                Text("Preparing a report works offline. Nothing goes to ChatGPT.")
            }
        }
        .disabled(preparing)
        .scrollDismissesKeyboard(.interactively)
        .autocorrectionDisabled()
        .interactiveDismissDisabled(preparing || hasInput)
        .toolbar {
            JournalKeyboardToolbar()
            ToolbarItem(placement: .cancellationAction) {
                Button("Close") { if hasInput { discarding = true } else { dismiss() } }.disabled(preparing)
            }
            ToolbarItem(placement: .confirmationAction) {
                if preparing { ProgressView() }
                else { Button("Review", action: prepare).disabled(!canReview) }
            }
        }
        .confirmationDialog("Discard this appointment form?", isPresented: $discarding, titleVisibility: .visible) {
            Button("Discard form", role: .destructive) { dismiss() }
            Button("Keep editing", role: .cancel) {}
        }
        .alert("Couldn’t open the journal", isPresented: $failed) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Keep this form open and try again when storage is available.")
        }
        .sheet(item: $editing, onDismiss: { if saved { dismiss() } }) { copy in
            ReportEditor(archive: archive, copy: copy) { saved = true }
        }
    }

    private var canReview: Bool {
        !preparing && phase == .active && plan.validationMessage(today: Date(), calendar: calendar) == nil
    }

    private var dateControls: some View {
        let today = calendar.startOfDay(for: Date())
        let yesterday = calendar.date(byAdding: .day, value: -1, to: today)!
        let earliestVisit = calendar.date(byAdding: .day, value: -366, to: today)!
        return Section {
            if let previous = plan.previousVisit {
                DatePicker("Previous visit", selection: Binding(
                    get: { previous },
                    set: { plan.useVisit($0, today: today, calendar: calendar) }),
                    in: earliestVisit...yesterday, displayedComponents: .date)
                Text("From the day after your visit through today. The earlier period ends on the visit date.")
                    .font(.footnote).foregroundStyle(.secondary)
                Button("Use custom dates") { plan.previousVisit = nil }
            } else {
                DatePicker("From", selection: $plan.first, in: ...today, displayedComponents: .date)
                DatePicker("To", selection: $plan.last, in: ...today, displayedComponents: .date)
                Button("Use previous visit") {
                    plan.useVisit(calendar.date(byAdding: .day, value: -30, to: today)!, today: today, calendar: calendar)
                }
            }
            Toggle("Compare preceding equal period", isOn: $plan.compare)
            Button("Reset to last 30 days") { plan.resetDates(today: today, calendar: calendar) }
        } header: {
            Text("Report dates")
        } footer: {
            Text("Select up to 366 days. Comparisons apply only to the measurements you choose.")
        }
    }

    private func prepare() {
        guard canReview else { return }
        preparing = true
        let selection = plan, location = archive.root, dates = calendar
        Task { @MainActor in
            defer { preparing = false }
            do {
                let report = try await Task.detached(priority: .userInitiated) {
                    try AppointmentReport.make(selection, root: location, today: Date(), calendar: dates)
                }.value
                if phase == .active { editing = ReportCopy(report: report) }
            } catch { failed = true }
        }
    }
}

private struct ReportDraftList: View {
    let archive: ReportArchive
    @Environment(\.scenePhase) private var phase
    @State private var drafts = [ReportDraft]()
    @State private var unreadable = 0
    @State private var failed = false
    @State private var deleting: ReportDraft?
    @State private var editing: ReportCopy?
    @State private var deleteFailed = false

    var body: some View {
        List {
            Section {
                if failed {
                    Text("Couldn’t load your drafts.").foregroundStyle(.red)
                    Button("Retry", action: reload)
                } else {
                    if unreadable > 0 {
                        Text("Unreadable drafts left untouched · \(unreadable)").foregroundStyle(.secondary)
                    } else if drafts.isEmpty {
                        Text("No saved reports. Choose Prepare for appointment in the journal menu to create one.")
                    }
                    ForEach(drafts) { draft in
                        Button {
                            editing = ReportCopy(draft: draft)
                        } label: {
                            VStack(alignment: .leading, spacing: 5) {
                                Text(verbatim: draft.title).font(.headline)
                                Text(draft.updated.formatted(date: .abbreviated, time: .shortened))
                                    .font(.subheadline).foregroundStyle(.secondary)
                            }
                        }
                        .accessibilityIdentifier("report-draft-" + draft.id.uuidString)
                        .swipeActions(allowsFullSwipe: false) {
                            Button("Delete", role: .destructive) { deleting = draft }
                        }
                    }
                }
            } footer: {
                Text("Drafts stay on this iPhone. Changes to journal entries won’t update a saved report. Swipe left on a draft to delete it.")
            }
        }
        .onAppear(perform: reload)
        .onChange(of: phase) { if $0 == .active { reload() } }
        .sheet(item: $editing, onDismiss: reload) { copy in
            ReportEditor(archive: archive, copy: copy) {}
        }
        .confirmationDialog("Delete report draft?", isPresented: Binding(
            get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
            titleVisibility: .visible, presenting: deleting) { draft in
            Button("Delete draft", role: .destructive) {
                do { try archive.delete(draft) } catch { deleteFailed = true }
                reload()
            }
            Button("Cancel", role: .cancel) {}
        } message: { draft in
            Text("This removes \(draft.title) from this iPhone. Shared copies cannot be recalled.")
        }
        .alert("Couldn’t delete this draft", isPresented: $deleteFailed) {
            Button("OK", role: .cancel) {}
        } message: { Text("Check the latest copy before trying again.") }
    }

    private func reload() {
        do {
            (drafts, unreadable) = try archive.list()
            failed = false
        } catch { failed = true }
    }
}

private struct ReportCopy: Identifiable {
    let id = UUID()
    let original: ReportDraft?
    let report: AppointmentReport

    init(report: AppointmentReport) {
        original = nil
        self.report = report
    }

    init(draft: ReportDraft) {
        original = draft
        report = AppointmentReport(title: draft.title, text: draft.text, evidence: [])
    }
}

private struct ReportEditor: View {
    let archive: ReportArchive
    let copy: ReportCopy
    let onSave: () -> Void
    @Environment(\.scenePhase) private var phase
    @Environment(\.dismiss) private var dismiss
    @State private var title: String
    @State private var text: String
    @State private var current = false
    @State private var saveFailed = false
    @State private var discarding = false

    init(archive: ReportArchive, copy: ReportCopy, onSave: @escaping () -> Void) {
        self.archive = archive
        self.copy = copy
        self.onSave = onSave
        _title = State(initialValue: copy.report.title)
        _text = State(initialValue: copy.report.text)
    }

    private var changed: Bool { title != copy.report.title || text != copy.report.text }
    private var canShare: Bool { phase == .active && current && SummaryShare.valid(text) }

    var body: some View {
        NavigationStack {
            Form {
                if !copy.report.evidence.isEmpty {
                    Section {
                        NavigationLink("Preview dated evidence") {
                            List {
                                ForEach(copy.report.evidence) { group in
                                    Section(group.id) {
                                        ForEach(group.lines, id: \.self) { line in Text(verbatim: line) }
                                    }
                                }
                            }.navigationTitle("Dated evidence")
                        }
                    } footer: {
                        Text("These readings are for your review only. They stay out of the draft and shared copy.")
                    }
                }
                Section {
                    TextEditor(text: $text).frame(minHeight: 220)
                        .accessibilityIdentifier("report-text").accessibilityLabel("Report to share")
                    if !SummaryShare.valid(text) {
                        Text("Enter 1 to 25,000 characters.").foregroundStyle(.red)
                    }
                    if !current {
                        Text("This draft changed or is unavailable. Reopen it to continue.").foregroundStyle(.red)
                    }
                } header: { Text("Review and edit the text to share") }
                PatientReviewActions(text: text, available: canShare)
                Section {
                    TextField("Draft name", text: $title).accessibilityIdentifier("report-name")
                    if !ReportDraft.validTitle(title) {
                        Text("Give the draft a name of up to 1,500 characters.").foregroundStyle(.red)
                    }
                } header: {
                    Text("Save on this iPhone")
                } footer: {
                    Text("The draft name stays private. Tap Save draft to keep this copy without sending it.")
                }
            }
            .autocorrectionDisabled()
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("Review report")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                JournalKeyboardToolbar()
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { if changed { discarding = true } else { dismiss() } }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save draft", action: save).disabled(!canShare || !ReportDraft.validTitle(title))
                        .accessibilityIdentifier("save-report")
                }
            }
            .confirmationDialog("Discard your edits?", isPresented: $discarding, titleVisibility: .visible) {
                Button("Discard edits", role: .destructive) { dismiss() }
                Button("Keep editing", role: .cancel) {}
            }
            .alert("Draft save failed", isPresented: $saveFailed) {
                Button("OK", role: .cancel) {}
            } message: { Text("Keep this report open and retry when storage is available.") }
        }
        .interactiveDismissDisabled(changed)
        .onAppear(perform: validate)
        .onChange(of: phase) { if $0 == .active { validate() } }
        .overlay { if phase != .active { Color(uiColor: .systemBackground).ignoresSafeArea() } }
    }

    private func validate() {
        current = copy.original.map(archive.isCurrent) ?? true
    }

    private func save() {
        guard canShare, ReportDraft.validTitle(title) else { return }
        do {
            try archive.save(title: title, text: text, replacing: copy.original)
            onSave()
            dismiss()
        } catch ReportError.changed { current = false }
        catch { saveFailed = true }
    }
}
