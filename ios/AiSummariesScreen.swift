import Foundation
import SwiftUI
import UIKit
import UniformTypeIdentifiers

private struct SavedAiSummary: Codable, Identifiable {
    var id = UUID()
    var date = Date()
    let text: String
    var model: String?
    var start: Date?
    var end: Date?
    var coverage: String?
}

// The presence of this separate, protected file records consent.
private enum AiSummaryArchive {
    private static func file(createDirectory: Bool = false) throws -> URL {
        let manager = FileManager.default
        var directory = try manager.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                        appropriateFor: nil, create: createDirectory)
            .appendingPathComponent("EnchiridionAiSummaries", isDirectory: true)
        if createDirectory {
            try manager.createDirectory(at: directory, withIntermediateDirectories: true)
            var flags = URLResourceValues()
            flags.isExcludedFromBackup = true
            try directory.setResourceValues(flags)
        }
        return directory.appendingPathComponent("summaries.json")
    }

    static func load() throws -> [SavedAiSummary]? {
        do { return try JSONDecoder().decode([SavedAiSummary].self, from: Data(contentsOf: file())) }
        catch let error as CocoaError where error.code == .fileReadNoSuchFile || error.code == .fileNoSuchFile { return nil }
    }

    static func save(_ summaries: [SavedAiSummary]) throws {
        let destination = try file(createDirectory: true)
        try JSONEncoder().encode(summaries).write(to: destination, options: [.atomic, .completeFileProtection])
    }

    static func withdraw() throws {
        do { try FileManager.default.removeItem(at: file()) }
        catch let error as CocoaError where error.code == .fileNoSuchFile { return }
    }
}

@MainActor
struct AISummariesScreen: View {
    @ObservedObject private var plan = ChatPlanSession.shared
    let journal: JournalStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @State private var summaries: [SavedAiSummary]?
    @State private var archiveUnavailable = false
    @State private var consentFailure: String?
    @State private var habits = true
    @State private var writing = false
    @State private var fullHistory = false
    @State private var sheet: Detail?
    @State private var confirmation: Confirmation?
    @State private var showingConfirmation = false

    let quick: Bool
    @State private var started = false
    @State private var shortcut: AiSummaryPreview?
    init(journal: JournalStore, quick: Bool = false) { self.journal = journal; self.quick = quick }

    private enum Detail: Identifiable {
        case preview(AiSummaryPreview), add, saved(SavedAiSummary)

        var id: String {
            switch self {
            case .preview(let preview): return preview.id.uuidString
            case .add: return "add"
            case .saved(let summary): return summary.id.uuidString
            }
        }
    }

    private enum Confirmation {
        case enable, history, withdraw, delete(UUID), error(String)

        var title: String {
            switch self {
            case .enable: return "Enable AI summaries?"
            case .history: return "Use full history?"
            case .withdraw: return "Withdraw AI consent?"
            case .delete: return "Delete this summary?"
            case .error: return "AI summaries"
            }
        }

        var message: String {
            switch self {
            case .enable:
                return "Enchiridion prepares a preview on your phone. Sending shares that text with OpenAI and saves the completed reply here. Your ChatGPT plan and credit settings apply. Withdrawing consent deletes local summaries and disconnects your accounts. Manage data already shared in ChatGPT Settings."
            case .history:
                return "Include all saved days through today. Writing also includes goals and weekly to yearly reviews."
            case .withdraw:
                return "This stops pending requests, disconnects accounts and deletes local summaries. Your journal and habits stay here. Account labels remain for reconnection. Manage data already sent in ChatGPT Settings."
            case .delete: return "This removes the saved reply from Enchiridion."
            case .error(let message): return message
            }
        }
    }

    private var overview: some View {
        NavigationStack {
            Form {
                if archiveUnavailable {
                    Text("Could not read saved summaries.")
                    Button("Retry") { load() }
                    Button("Withdraw AI consent", role: .destructive) { confirm(.withdraw) }
                } else if let summaries {
                    accountControls.accessibilityHidden(sheet != nil)
                    Button { generate(whole: true) } label: {
                        Label("Review entire journal", systemImage: "sparkles").frame(maxWidth: .infinity)
                    }.buttonStyle(.borderedProminent).disabled(plan.busy != nil)
                    Section {
                        Toggle("Include habit logs", isOn: $habits)
                        Toggle("Include daily writing", isOn: $writing).accessibilityIdentifier("include-daily-writing")
                        Toggle("Use full history", isOn: Binding(get: { fullHistory }, set: { selected in
                            if selected { confirm(.history) } else { fullHistory = false }
                        }))
                        Button("Generate insights") { generate() }
                            .disabled((!habits && !writing) || plan.busy != nil)
                    } footer: {
                        Text("Choose what to review. The last 30 days are used unless you choose full history.")
                    }
                    Section("Saved summaries") {
                        Button("Add ChatGPT reply") { sheet = .add }
                        if summaries.isEmpty { Text("No summaries saved yet.") }
                        ForEach(summaries.reversed()) { summary in
                            Button {
                                sheet = .saved(summary)
                            } label: {
                                VStack(alignment: .leading) {
                                    Text("View summary")
                                    Text(summary.date, style: .date).font(.caption)
                                    if let model = summary.model { Text(model).font(.caption).foregroundStyle(.secondary) }
                                }
                            }
                            .accessibilityIdentifier("saved-ai-summary-\(summary.id)")
                            .swipeActions {
                                Button("Delete", role: .destructive) { confirm(.delete(summary.id)) }
                            }
                        }
                    }
                    Button("Withdraw AI consent", role: .destructive) { confirm(.withdraw) }
                } else {
                    Text("Use ChatGPT to look for patterns in your habits and reflections. Choose what to include and review the exact text before sharing.")
                    if let status = plan.status { Text(status).font(.footnote) }
                    Button("Enable AI summaries") { confirm(.enable) }
                    if let consentFailure {
                        Text(consentFailure).foregroundStyle(.red).accessibilityIdentifier("consent-failure")
                    }
                }
            }
            .navigationTitle("AI summaries")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        }
    }

    var body: some View {
        // Present the shortcut in the first sheet. A second modal during the
        // initial transition could leave a fresh launch on the overview.
        ZStack {
            if let shortcut {
                review(shortcut)
            } else if quick && !started {
                ProgressView("Preparing insights…")
            } else {
                overview
            }
        }
        .overlay { AiSummaryPrivacyCover(phase: scenePhase) }
        .onAppear {
            load()
            guard !started else { return }
            started = true
            if quick && summaries != nil && plan.loaded && plan.vault.selected != nil {
                generate(whole: true, inline: true)
            }
        }
        .onDisappear { if sheet == nil { plan.cancel() } }
        .sheet(item: $sheet) { detail in
            switch detail {
            case .preview(let preview): review(preview)
            case .add: AiReplyEditor(save: saveReply)
            case .saved(let summary): AiSavedReply(summary: summary)
            }
        }
        .alert(confirmation?.title ?? "AI summaries", isPresented: $showingConfirmation,
               presenting: confirmation) { decision in
            switch decision {
            case .enable:
                Button("Enable") { enable() }
                Button("Cancel", role: .cancel) {}
            case .history:
                Button("Allow full history") { fullHistory = true }
                Button("Cancel", role: .cancel) {}
            case .withdraw:
                Button("Delete summaries and turn off", role: .destructive) { withdraw() }
                Button("Cancel", role: .cancel) {}
            case .delete(let id):
                Button("Delete", role: .destructive) { delete(id) }
                Button("Cancel", role: .cancel) {}
            case .error: Button("OK", role: .cancel) {}
            }
        } message: { decision in Text(decision.message) }
    }

    @ViewBuilder private var accountControls: some View {
        Section {
            if let pending = plan.busy {
                ProgressView(pending)
                Button("Cancel request") { plan.cancel() }
            } else if !plan.loaded {
                Button("Retry connection storage") { load() }
            } else {
                if let account = plan.vault.selected {
                    Label(account.displayName, systemImage: "checkmark.circle.fill").foregroundStyle(.green)
                }
                if !plan.vault.accounts.isEmpty {
                    Menu("Manage ChatGPT accounts") {
                        ForEach(plan.vault.accounts) { account in
                            Section(account.displayName) {
                                if account.tokens != nil {
                                    if account.id != plan.vault.active {
                                        Button("Use this account") { plan.select(account) }
                                    }
                                    Button("Sign out", role: .destructive) {
                                        do { try plan.disconnect(account.id) }
                                        catch { confirm(.error("Couldn’t confirm sign-out. Please try again.")) }
                                    }
                                }
                                Button(account.tokens == nil ? "Sign in" : "Sign in again") { plan.connect(account) }
                            }
                        }
                        Button("Add another account") { plan.connect(nil) }
                    }
                } else {
                    Button("Continue with ChatGPT") { plan.connect(nil) }
                        .buttonStyle(.borderedProminent).tint(.primary).foregroundStyle(Color(uiColor: .systemBackground))
                }
            }
            if let status = plan.status { Text(status).font(.footnote) }
        } header: { Text("ChatGPT account") } footer: {
            Text("Signing in and loading models share no entries. Check Settings → Usage in ChatGPT for plan limits and credit purchases.")
        }
    }

    private func confirm(_ decision: Confirmation) {
        confirmation = decision
        showingConfirmation = true
    }

    private func load() {
        do {
            summaries = try AiSummaryArchive.load()
            if summaries != nil { plan.load { (try? AiSummaryArchive.load()) != nil } }
            archiveUnavailable = false
        } catch {
            summaries = nil
            archiveUnavailable = true
        }
    }

    private func enable() {
        consentFailure = nil
        do {
            let existing = try AiSummaryArchive.load()
            let current = existing ?? []
            if existing == nil {
                // Keychain records can outlive a deleted app. Never reconnect
                // a previous installation just because consent was granted.
                try plan.disconnect(nil)
            }
            try AiSummaryArchive.save(current)
            summaries = current
            plan.load { (try? AiSummaryArchive.load()) != nil }
        } catch {
            consentFailure = (error as? PlanError)?.localizedDescription ?? "Could not save consent. Please try again."
        }
    }

    private func review(_ preview: AiSummaryPreview) -> some View {
        AiPromptReview(preview: preview, journal: journal, plan: plan, latest: summaries?.last,
                       openLatest: { shortcut = nil; sheet = .saved($0) },
                       showOptions: { shortcut = nil; sheet = nil }) { text, model in
            guard var current = try AiSummaryArchive.load() else { throw CocoaError(.fileWriteNoPermission) }
            let reply = SavedAiSummary(text: text, model: model, start: preview.start, end: preview.end,
                                       coverage: (preview.quick ? "Entire journal · " : "") + preview.coverage)
            current.append(reply)
            try AiSummaryArchive.save(current)
            summaries = current
            shortcut = nil
            sheet = .saved(reply)
        }
    }

    private func generate(whole: Bool = false, inline: Bool = false) {
        do {
            guard try AiSummaryArchive.load() != nil else { load(); return }
            plan.cancel()
            var preview = try journal.aiSummary(fullHistory: whole || fullHistory, includeHabits: whole || habits, includeWriting: whole || writing)
            preview.quick = whole
            if inline { shortcut = preview } else { sheet = .preview(preview) }
        } catch let error as AiSummarySource.SelectionError {
            confirm(.error(error.localizedDescription))
        } catch { confirm(.error("Could not read the selected journal days.")) }
    }

    private func saveReply(_ text: String) throws {
        guard var current = try AiSummaryArchive.load() else { throw CocoaError(.fileWriteNoPermission) }
        current.append(SavedAiSummary(text: text))
        try AiSummaryArchive.save(current)
        summaries = current
    }

    private func delete(_ id: UUID) {
        do {
            guard let current = try AiSummaryArchive.load() else { load(); return }
            let remaining = current.filter { $0.id != id }
            try AiSummaryArchive.save(remaining)
            summaries = remaining
        } catch { confirm(.error("Could not delete the summary. Please try again.")) }
    }

    private func withdraw() {
        plan.cancel()
        var disconnected = true
        do { try plan.disconnect(nil) } catch { disconnected = false }
        do {
            try AiSummaryArchive.withdraw()
            let pasteboard = UIPasteboard.general
            if journal.aiPromptChangeCount == pasteboard.changeCount { pasteboard.items = [] }
            journal.aiPromptChangeCount = nil
            summaries = nil
            archiveUnavailable = false
            fullHistory = false
            habits = true
            writing = false
            if !disconnected { confirm(.error("Summaries deleted. Couldn’t confirm sign-out. Disconnect Enchiridion in ChatGPT Settings.")) }
        } catch { confirm(.error("Could not confirm deletion. Please try again.")) }
    }
}

private struct AiPromptReview: View {
    let preview: AiSummaryPreview
    let journal: JournalStore
    @ObservedObject var plan: ChatPlanSession
    let latest: SavedAiSummary?
    let openLatest: (SavedAiSummary) -> Void
    let showOptions: () -> Void
    @State private var part = 0
    @State private var expanded = false
    let save: (String, String) throws -> Void
    @State private var model = ""
    @State private var usageMessage: String?
    @Environment(\.openURL) private var openURL
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @State private var message: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("\(preview.start.formatted(date: .abbreviated, time: .omitted)) to \(preview.end.formatted(date: .abbreviated, time: .omitted))")
                    Text(preview.coverage).font(.title3.bold())
                    if preview.quick {
                        Text("Includes habits, private writing, goals and weekly to yearly reviews through today. Sending shares these records with OpenAI.").font(.subheadline)
                    } else { Text("Review the text below before sharing it with OpenAI.") }
                    if preview.requests.count > 1 {
                        Text("Uses \(preview.requests.count) ChatGPT requests to review each part and combine the results. All requests use your plan.").bold()
                    }
                }
                .listRowBackground(Color.green.opacity(0.10))
                Section {
                    if preview.quick {
                        Button(expanded ? "Hide exact text" : "Preview exact text") { expanded.toggle() }
                    }
                    if expanded || !preview.quick {
                        if preview.requests.parts.count > 1 {
                            Stepper("Part \(part+1) of \(preview.requests.parts.count)", value: $part, in: 0...(preview.requests.parts.count-1))
                        }
                        Text(verbatim: preview.requests.parts[part]).font(.footnote).accessibilityIdentifier("ai-prompt-preview")
                    }
                }
                if let account = plan.vault.selected {
                    Section(account.displayName) {
                        if let pending = plan.busy {
                            ProgressView(pending)
                            Button("Cancel request") { plan.cancel(); model = "" }
                                .accessibilityIdentifier("cancel-preview-request")
                        } else if let reply = plan.unsavedReply {
                            Text(verbatim: reply).textSelection(.enabled)
                        } else if plan.models.isEmpty {
                            Button("Load ChatGPT models") { plan.loadModels() }
                        } else {
                            Picker("ChatGPT model", selection: $model) {
                                Text("Select a model").tag("")
                                ForEach(plan.models) { item in Text(item.name).tag(item.id) }
                            }
                            .accessibilityIdentifier("model-selection")
                            Text("Using ChatGPT plan. Credit settings apply. One reply will be saved here.").font(.footnote)
                            Button(preview.quick ? "Send entire journal" : "Send to ChatGPT") { plan.send(preview, model: model, save: save) }
                                .buttonStyle(.borderedProminent).disabled(model.isEmpty || scenePhase != .active)
                        }
                        if let status = plan.status {
                            Text(status).font(.footnote).accessibilityIdentifier("preview-request-status")
                        }
                        if plan.busy == nil && plan.unsavedReply == nil {
                            if plan.status == PlanError.usage.localizedDescription {
                                Button("Manage usage", action: manageUsage).buttonStyle(.borderedProminent)
                            } else {
                                Button("Manage usage", action: manageUsage).buttonStyle(.bordered)
                            }
                            if let usageMessage {
                                Text(verbatim: usageMessage).font(.footnote).accessibilityIdentifier("usage-link-status")
                            }
                        }
                    }
                } else { Text("Connect ChatGPT in AI summaries to send directly.") }
                if preview.quick {
                    if let latest { Button("View latest summary") { openLatest(latest) }.disabled(plan.busy != nil) }
                    Button("Saved summaries & options", action: showOptions)
                } else if preview.requests.count == 1 {
                    Section("Share manually") {
                        Button("Copy prompt", action: copy)
                        Button("Open ChatGPT", action: open)
                        if let message { Text(message).font(.footnote) }
                    }
                }
            }
            .navigationTitle(preview.quick ? "Entire journal" : "Review what you’ll share")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        }
        .overlay { AiSummaryPrivacyCover(phase: scenePhase) }
        .onAppear { if preview.quick && plan.models.isEmpty { plan.loadModels() } }
        .onChange(of: plan.models) { _ in if preview.quick { model = plan.preferredModel } }
        .onDisappear { plan.cancel() }
    }

    private func manageUsage() {
        guard scenePhase == .active, (try? AiSummaryArchive.load()) != nil,
              let url = URL(string: "https://chatgpt.com/settings/usage") else { return }
#if targetEnvironment(simulator)
        if ChatPlanClient.testing {
            usageMessage = url.absoluteString
            return
        }
#endif
        openURL(url) { success in
            usageMessage = success ? nil : "Open Settings → Usage in ChatGPT."
        }
    }

    private func copy() {
        guard (try? AiSummaryArchive.load()) != nil else { message = "AI summaries are off."; return }
        let pasteboard = UIPasteboard.general
        pasteboard.setItems([[UTType.utf8PlainText.identifier: preview.prompt]], options: [
            .localOnly: true, .expirationDate: Date().addingTimeInterval(300)
        ])
        journal.aiPromptChangeCount = pasteboard.changeCount
        message = "Prompt copied for five minutes. Paste it into ChatGPT when you’re ready."
    }

    private func open() {
        guard (try? AiSummaryArchive.load()) != nil else { message = "AI summaries are off."; return }
        guard let url = URL(string: "https://chatgpt.com/") else { return }
        openURL(url) { success in
            if !success { message = "Open chatgpt.com in a browser to continue." }
        }
    }
}

private struct AiReplyEditor: View {
    let save: (String) throws -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @State private var reply = ""
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Text("Paste the response you want to keep in Enchiridion.")
                TextEditor(text: $reply).frame(minHeight: 180).accessibilityLabel("ChatGPT reply")
                if let error { Text(error).foregroundStyle(.red) }
            }
            .navigationTitle("Add ChatGPT reply")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Save", action: saveReply) }
            }
        }
        .overlay { AiSummaryPrivacyCover(phase: scenePhase) }
    }

    private func saveReply() {
        let text = reply.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { error = "Paste a ChatGPT reply first."; return }
        guard text.utf16.count <= 24_000 else { error = "Choose a shorter reply to save."; return }
        do { try save(text); dismiss() }
        catch { self.error = "Could not save the summary. Check that AI summaries are enabled and try again." }
    }
}

private struct AiSavedReply: View {
    let summary: SavedAiSummary
    @State private var reviewingShare = false
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if let model = summary.model, let start = summary.start, let end = summary.end {
                        Text(model).font(.headline)
                        if let coverage = summary.coverage { Text(coverage).font(.subheadline.bold()) }
                        Text("\(start.formatted(date: .abbreviated, time: .omitted)) to \(end.formatted(date: .abbreviated, time: .omitted))").font(.caption)
                    }
                    Text(verbatim: summary.text)
                }.frame(maxWidth: .infinity, alignment: .leading).padding()
            }
                .navigationTitle("Saved summary")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } }
                    ToolbarItem(placement: .primaryAction) {
                        Button { reviewingShare = true } label: {
                            Label("Share summary", systemImage: "square.and.arrow.up")
                        }
                        .accessibilityLabel("Share summary")
                        .disabled(scenePhase != .active)
                    }
                }
        }
        .sheet(isPresented: $reviewingShare) { SummaryShareReview(summary: summary) }
        .overlay { AiSummaryPrivacyCover(phase: scenePhase) }
    }
}

private struct SummaryShareReview: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @State private var draft: String
    @State private var available = false
    @FocusState private var editing: Bool
    let id: UUID

    init(summary: SavedAiSummary) {
        id = summary.id
        _draft = State(initialValue: SummaryShare.draft(reply: summary.text, saved: summary.date,
                                                      start: summary.start, end: summary.end))
    }

    private func validate() {
        available = (try? AiSummaryArchive.load()?.contains(where: { $0.id == id })) == true
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Share with your care team") {
                    Text("Check for errors and remove anything private. Edits affect this copy only. Choose a channel agreed with your healthcare professional and check the recipient before sending.")
                    TextEditor(text: $draft)
                        .frame(minHeight: 180).focused($editing)
                        .autocorrectionDisabled().accessibilityIdentifier("summary-share-draft")
                        .accessibilityLabel("Summary to share")
                    if !available {
                        Text("Reopen the saved summary to share it.").foregroundStyle(.red)
                    } else if !SummaryShare.valid(draft) {
                        Text("Enter 1 to 25,000 characters.").foregroundStyle(.red)
                    }
                }
                Section {
                    ShareLink(item: draft) {
                        Label("Choose app", systemImage: "square.and.arrow.up")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(!available || scenePhase != .active || !SummaryShare.valid(draft))
                } footer: {
                    Text("Only the text above will be shared. Deleting the original cannot recall shared copies.")
                }
            }
            .navigationTitle("Review shared copy")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("Done") { editing = false }
                }
            }
        }
        .onAppear(perform: validate)
        .onChange(of: scenePhase) { phase in if phase == .active { validate() } }
        .overlay { AiSummaryPrivacyCover(phase: scenePhase) }
    }
}

private struct AiSummaryPrivacyCover: View {
    let phase: ScenePhase

    var body: some View {
        if phase != .active { Color(uiColor: .systemBackground).ignoresSafeArea() }
    }
}
