import Foundation
import SwiftUI
import UIKit
import UniformTypeIdentifiers

private struct SavedAiSummary: Codable, Identifiable {
    var id = UUID()
    var date = Date()
    let text: String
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

struct AISummariesScreen: View {
    let journal: JournalStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @State private var summaries: [SavedAiSummary]?
    @State private var archiveUnavailable = false
    @State private var habits = true
    @State private var writing = false
    @State private var fullHistory = false
    @State private var sheet: Detail?
    @State private var confirmation: Confirmation?
    @State private var showingConfirmation = false

    init(journal: JournalStore) { self.journal = journal }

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
                return "Enchiridion prepares the text here. ChatGPT receives what you paste and send there. Withdrawing consent deletes replies saved in Enchiridion. Manage your ChatGPT conversations separately in ChatGPT."
            case .history:
                return "Include saved daily entries through today for the categories you select. This choice applies while this screen is open."
            case .withdraw:
                return "This deletes all summaries saved in Enchiridion and turns off prompt generation. Your journal and habit logs stay on this device. Manage your ChatGPT conversations separately in ChatGPT."
            case .delete: return "This removes the saved reply from Enchiridion."
            case .error(let message): return message
            }
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                if archiveUnavailable {
                    Text("Could not read saved summaries.")
                    Button("Retry") { load() }
                    Button("Withdraw AI consent", role: .destructive) { confirm(.withdraw) }
                } else if let summaries {
                    Section {
                        Toggle("Include habit logs", isOn: $habits)
                        Toggle("Include daily writing", isOn: $writing)
                        Toggle("Use full history", isOn: Binding(get: { fullHistory }, set: { selected in
                            if selected { confirm(.history) } else { fullHistory = false }
                        }))
                        Button("Generate insights", action: generate)
                            .disabled(!habits && !writing)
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
                    Text("Use your ChatGPT account to look for patterns in your habits and reflections. Review the text before copying it and decide what to send in ChatGPT.")
                    Button("Enable AI summaries") { confirm(.enable) }
                }
            }
            .navigationTitle("AI summaries")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        }
        .overlay { AiSummaryPrivacyCover(phase: scenePhase) }
        .onAppear(perform: load)
        .sheet(item: $sheet) { detail in
            switch detail {
            case .preview(let preview): AiPromptReview(preview: preview, journal: journal)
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

    private func confirm(_ decision: Confirmation) {
        confirmation = decision
        showingConfirmation = true
    }

    private func load() {
        do {
            summaries = try AiSummaryArchive.load()
            archiveUnavailable = false
        } catch {
            summaries = nil
            archiveUnavailable = true
        }
    }

    private func enable() {
        do {
            let current = try AiSummaryArchive.load() ?? []
            try AiSummaryArchive.save(current)
            summaries = current
        } catch { confirm(.error("Could not save consent. Please try again.")) }
    }

    private func generate() {
        do {
            guard try AiSummaryArchive.load() != nil else { load(); return }
            sheet = .preview(try journal.aiSummary(fullHistory: fullHistory, includeHabits: habits, includeWriting: writing))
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
        } catch { confirm(.error("Could not confirm deletion. Please try again.")) }
    }
}

private struct AiPromptReview: View {
    let preview: AiSummaryPreview
    let journal: JournalStore
    @Environment(\.openURL) private var openURL
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @State private var message: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("\(preview.start.formatted(date: .abbreviated, time: .omitted)) to \(preview.end.formatted(date: .abbreviated, time: .omitted))")
                    Text(preview.dayCount == 1 ? "1 day with entries" : "\(preview.dayCount) days with entries")
                    Text("Review the text below, then copy it and open ChatGPT. Use Temporary Chat to keep the conversation out of your ChatGPT history. Paste and send when you’re ready.")
                    Button("Copy prompt", action: copy)
                    Button("Open ChatGPT", action: open)
                    if let message { Text(message).font(.footnote) }
                }
                Section("Prompt preview") {
                    Text(verbatim: preview.prompt).font(.footnote).accessibilityIdentifier("ai-prompt-preview")
                }
            }
            .navigationTitle("Review what you’ll share")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        }
        .overlay { AiSummaryPrivacyCover(phase: scenePhase) }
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
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        NavigationStack {
            ScrollView { Text(verbatim: summary.text).frame(maxWidth: .infinity, alignment: .leading).padding() }
                .navigationTitle("Saved summary")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        }
        .overlay { AiSummaryPrivacyCover(phase: scenePhase) }
    }
}

private struct AiSummaryPrivacyCover: View {
    let phase: ScenePhase

    var body: some View {
        if phase != .active { Color(uiColor: .systemBackground).ignoresSafeArea() }
    }
}
