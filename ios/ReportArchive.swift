import Foundation

enum ReportError: Error {
    case invalid, changed
}

// Only the snapshot the user explicitly saves belongs in this directory.
// In particular, do not retain the input form or individual measurements.
struct ReportDraft: Codable, Identifiable, Equatable {
    let id: UUID
    let title: String
    let text: String
    let updated: Date

    static func validTitle(_ title: String) -> Bool {
        title.utf16.count <= 1500 && !title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var valid: Bool { Self.validTitle(title) && SummaryShare.valid(text) }
}

struct ReportArchive {
    let root: URL
    var writeData: (Data, URL) throws -> Void = { data, url in
        try data.write(to: url, options: [.atomic, .completeFileProtection])
    }

    private var directory: URL { root.appendingPathComponent("reports", isDirectory: true) }

    private func file(_ id: UUID) -> URL {
        directory.appendingPathComponent(id.uuidString + ".json")
    }

    private func read(_ id: UUID) throws -> ReportDraft {
        let draft = try JSONDecoder().decode(ReportDraft.self, from: Data(contentsOf: file(id)))
        guard draft.id == id, draft.valid else { throw ReportError.invalid }
        return draft
    }

    func list() throws -> (drafts: [ReportDraft], unreadable: Int) {
        let files: [URL]
        do {
            files = try FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil,
                                                                options: .skipsHiddenFiles)
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile || error.code == .fileNoSuchFile {
            return ([], 0)
        }
        var drafts = [ReportDraft]()
        var unreadable = 0
        for url in files where url.pathExtension == "json" {
            guard let id = UUID(uuidString: url.deletingPathExtension().lastPathComponent),
                  file(id).lastPathComponent == url.lastPathComponent, let draft = try? read(id) else {
                unreadable += 1
                continue
            }
            drafts.append(draft)
        }
        return (drafts.sorted { $0.updated > $1.updated }, unreadable)
    }

    func isCurrent(_ draft: ReportDraft) -> Bool {
        (try? read(draft.id)) == draft
    }

    @discardableResult
    func save(title: String, text: String, replacing original: ReportDraft? = nil) throws -> ReportDraft {
        let draft = ReportDraft(id: original?.id ?? UUID(), title: title.trimmingCharacters(in: .whitespacesAndNewlines),
                                text: text, updated: Date())
        guard draft.valid else { throw ReportError.invalid }
        if let original, !isCurrent(original) { throw ReportError.changed }
        var folder = directory
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var flags = URLResourceValues()
        flags.isExcludedFromBackup = true
        try folder.setResourceValues(flags)
        try writeData(JSONEncoder().encode(draft), file(draft.id))
        return draft
    }

    func delete(_ draft: ReportDraft) throws {
        guard isCurrent(draft) else { throw ReportError.changed }
        try FileManager.default.removeItem(at: file(draft.id))
    }
}
