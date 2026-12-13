import Foundation
import Security
#if os(iOS)
import UIKit
import Combine
#endif

struct PlanAccount: Codable, Identifiable {
    let id: UUID
    let client: String
    let subject: String
    let label: String
    var tokens: PlanTokens?

    var displayName: String {
        guard let parts = tokens?.identity.components(separatedBy: "."), parts.count == 3,
              let claims = try? ChatPlan.json(ChatPlan.decode(parts[1])),
              let email = claims["email"] as? String, email.contains("@"), email.count < 60,
              !email.contains(where: { $0.isWhitespace }) else { return label }
        return label + " · " + email
    }
}

struct PlanAccounts: Codable {
    var host = UUID()
    var pending: String?
    var accounts = [PlanAccount]()
    var active: UUID?
    var selected: PlanAccount? { accounts.first { $0.id == active && $0.tokens != nil } }

    mutating func save(client: String, subject: String, tokens: PlanTokens, expected: PlanAccount?) throws {
        if let expected, expected.client != client || expected.subject != subject { throw PlanError.identity }
        if let index = accounts.firstIndex(where: { $0.client == client && $0.subject == subject }) {
            accounts[index].tokens = tokens
            active = accounts[index].id
        } else {
            guard expected == nil, !accounts.contains(where: { $0.client == client }) else { throw PlanError.identity }
            let account = PlanAccount(id: UUID(), client: client, subject: subject, label: "Account \(accounts.count + 1)", tokens: tokens)
            accounts.append(account)
            active = account.id
        }
        if pending == client { pending = nil }
    }

    mutating func removeTokens(_ id: UUID?) -> [PlanAccount] {
        var removed = [PlanAccount]()
        for index in accounts.indices where id == nil || accounts[index].id == id {
            if accounts[index].tokens != nil { removed.append(accounts[index]) }
            accounts[index].tokens = nil
        }
        if id == nil || id == active { active = nil }
        return removed
    }
}

#if os(iOS)
private enum PlanVault {
    private static func unavailable(_ status: OSStatus) -> PlanError {
#if targetEnvironment(simulator)
        print("Simulator connection storage failed, OSStatus \(status)")
#endif
        return .storage
    }
    static var query: [String: Any] {
        var service = (Bundle.main.bundleIdentifier ?? "Enchiridion") + ".chatgpt"
#if targetEnvironment(simulator)
        if ChatPlanClient.testing { service += ".offline-fixture" }
#endif
        return [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: service,
         kSecAttrAccount as String: "local-profiles-v1",
         kSecAttrSynchronizable as String: false]
    }

    static func load() throws -> PlanAccounts {
        var lookup = query
        lookup[kSecReturnData as String] = true
        var item: CFTypeRef?
        let status = SecItemCopyMatching(lookup as CFDictionary, &item)
        if status == errSecItemNotFound {
            let fresh = PlanAccounts()
            try save(fresh)
            return fresh
        }
        guard status == errSecSuccess else { throw unavailable(status) }
        guard let data = item as? Data,
              let value = try? JSONDecoder().decode(PlanAccounts.self, from: data) else { throw PlanError.storage }
        return value
    }

    static func save(_ value: PlanAccounts) throws {
        let record: [String: Any] = [kSecValueData as String: try JSONEncoder().encode(value),
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
        let status = SecItemUpdate(query as CFDictionary, record as CFDictionary)
        if status == errSecItemNotFound {
            let insert = query.merging(record) { _, new in new }
            let added = SecItemAdd(insert as CFDictionary, nil)
            guard added == errSecSuccess else { throw unavailable(added) }
        } else if status != errSecSuccess { throw unavailable(status) }
    }
}

@MainActor
final class ChatPlanSession: ObservableObject {
    static let shared = ChatPlanSession()
    @Published private(set) var vault = PlanAccounts()
    @Published private(set) var status: String?
    @Published private(set) var busy: String?
    @Published private(set) var models = [PlanModel]()
    @Published private(set) var connectedForModels: UUID?
    @Published private(set) var unsavedReply: String?
    private var preferred = [UUID: String]()
    var preferredModel: String {
        guard let id = connectedForModels else { return "" }
        if let last = preferred[id], models.contains(where: { $0.id == last }) { return last }
        return models.first?.id ?? ""
    }
    @Published private(set) var loaded = false
    private let client = ChatPlanClient()
    private var work: Task<Void, Never>?
    private var revision = UUID()
    private var rotations = [UUID: Task<PlanTokens, Error>]()
    private var authorized: () -> Bool = { false }

    func load(consent: @escaping () -> Bool) {
        authorized = consent
        guard consent() else { return }
        do {
            vault = try PlanVault.load()
            loaded = true
        } catch { loaded = false; status = PlanError.storage.localizedDescription }
    }

    private func commit(_ changed: PlanAccounts) throws {
        try PlanVault.save(changed)
        vault = changed
    }

    func cancel() {
        revision = UUID()
        work?.cancel()
        work = nil
        busy = nil
        models = []
        connectedForModels = nil
        unsavedReply = nil
        status = nil
    }

    private func check(_ version: UUID) throws {
        try Task.checkCancellation()
        guard loaded, authorized(), version == revision else { throw CancellationError() }
    }

    private func start(_ description: String, action: @escaping @MainActor (UUID) async throws -> Void) {
        guard loaded, authorized(), busy == nil else { return }
        let version = UUID()
        revision = version
        status = nil
        busy = description
        work = Task { @MainActor in
            defer {
                if revision == version {
                    work = nil
                    busy = nil
                }
            }
            do {
                try check(version)
                try await action(version)
            } catch {
                guard version == revision, !Task.isCancelled else { return }
                status = (error as? PlanError)?.localizedDescription ?? "Couldn’t reach ChatGPT. Check your connection and try again."
            }
        }
    }

    func connect(_ account: PlanAccount?) {
        start("Waiting for sign-in…") { [self] version in
            guard let window = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene })
                    .first(where: { $0.activationState == .foregroundActive })?.windows.first(where: { $0.isKeyWindow })
            else { throw PlanError.invalid }
            let browser = ChatPlanBrowser(window: window)
            defer { withExtendedLifetime(browser) {} }
            let auth = try await browser.signIn(host: vault.host, client: account?.client ?? vault.pending,
                                                hint: account?.tokens?.identity)
            try check(version)
#if targetEnvironment(simulator)
            if ChatPlanClient.testing {
                guard auth.client == "oaiapp_simulated", auth.code == "synthetic" else { throw PlanError.invalid }
                let tokens = try PlanTokens(["access_token": "synthetic-access", "refresh_token": "synthetic-refresh",
                    "token_type": "Bearer", "scope": ChatPlan.direct + " resource.invoke", "expires_in": 3600,
                    "id_token": "synthetic-identity"], now: Date().addingTimeInterval(-7200))
                var changed = vault
                try changed.save(client: auth.client, subject: "simulated-user", tokens: tokens, expected: account)
                try commit(changed)
                return
            }
#endif
            if account == nil {
                var updated = vault
                updated.pending = auth.client
                try commit(updated)
            }
            let result = try await client.exchange(auth)
            do {
                try check(version)
                var updated = vault
                try updated.save(client: auth.client, subject: result.subject, tokens: result.tokens, expected: account)
                try commit(updated)
            } catch {
                Task { _ = await client.revoke(result.tokens, client: auth.client) }
                throw error
            }
        }
    }

    func select(_ account: PlanAccount) {
        guard authorized(), loaded, account.tokens != nil else { return }
        cancel()
        var changed = vault
        changed.active = account.id
        do { try commit(changed) } catch { status = PlanError.storage.localizedDescription }
    }

    // A single refresh task owns the rotated token even if its preview closes.
    // Recheck the original record before writing to avoid resurrecting access.
    private func access(for id: UUID, version: UUID) async throws -> PlanTokens {
        try check(version)
        guard let account = vault.selected, account.id == id, let previous = account.tokens else { throw PlanError.changed }
        if previous.expires.timeIntervalSinceNow > 90 { return previous }
        if rotations[id] == nil {
            rotations[id] = Task { @MainActor in
                defer { rotations[id] = nil }
                let next = try await client.refresh(previous, client: account.client)
                do {
                    var updated = vault
                    guard authorized(), let index = updated.accounts.firstIndex(where: { $0.id == id }),
                          updated.accounts[index].tokens?.refresh == previous.refresh,
                          updated.accounts[index].tokens?.access == previous.access else { throw PlanError.changed }
                    updated.accounts[index].tokens = next
                    try commit(updated)
                    return next
                } catch {
                    Task { _ = await client.revoke(next, client: account.client) }
                    throw error
                }
            }
        }
        guard let task = rotations[id] else { throw PlanError.signIn }
        let value = try await task.value
        try check(version)
        guard vault.selected?.id == id else { throw PlanError.changed }
        return value
    }

    func loadModels() {
        guard let account = vault.selected else { return }
        start("Loading models…") { [self] version in
            let credentials = try await access(for: account.id, version: version)
            let available = try await client.models(credentials)
            try check(version)
            guard vault.selected?.id == account.id else { throw PlanError.changed }
            models = available
            connectedForModels = account.id
        }
    }

    func send(_ preview: AiSummaryPreview, model: String, save: @escaping (String, String) throws -> Void) {
        guard let id = connectedForModels, id == vault.selected?.id, models.contains(where: { $0.id == model }),
              unsavedReply == nil else { return }
        start("Waiting for ChatGPT…") { [self] version in
            var batch = preview.requests.parts
            var sent = 0
            var reply = ""
            while !batch.isEmpty {
                var replies = [String]()
                for prompt in batch {
                    try check(version)
                    let credentials = try await access(for: id, version: version)
                    try check(version)
                    guard vault.selected?.id == id else { throw PlanError.changed }
                    sent += 1
                    if preview.requests.count > 1 { busy = "Reviewing journal · Request \(sent) of \(preview.requests.count)" }
                    reply = try await client.generate(credentials, model: model, prompt: prompt)
                    try check(version)
                    if batch.count > 1 {
                        guard reply.utf16.count <= 4500, !reply.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
                            status = "A section could not be combined. No partial summary was saved. Try a smaller selection."
                            return
                        }
                        replies.append(reply)
                    }
                }
                if batch.count == 1 { break }
                batch = JournalRequests.combine(replies)
            }
            try check(version)
            guard vault.selected?.id == id else { throw PlanError.changed }
            preferred[id] = model
            do { try save(reply, model) }
            catch {
                unsavedReply = reply
                status = "Couldn’t confirm saving. Keep this screen open to read the reply."
            }
        }
    }

    func disconnect(_ id: UUID?) throws {
        cancel()
        if let id { preferred.removeValue(forKey: id) } else { preferred.removeAll() }
        var changed = try PlanVault.load()
        let removed = changed.removeTokens(id)
        try commit(changed)
        if id == nil { loaded = false }
        guard !removed.isEmpty else { return }
        Task { @MainActor in
            var confirmed = true
            for entry in removed {
                if let tokens = entry.tokens {
                    let revoked = await client.revoke(tokens, client: entry.client)
                    confirmed = confirmed && revoked
                }
            }
            if !confirmed {
                status = "Signed out locally. Remote sign-out couldn’t be confirmed. Disconnect Enchiridion in ChatGPT Settings."
            }
        }
    }
}
#endif
