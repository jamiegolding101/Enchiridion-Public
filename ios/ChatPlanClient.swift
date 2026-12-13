import Foundation

struct PlanTokens: Codable {
    let access: String
    let refresh: String?
    let identity: String
    let scope: String
    let expires: Date

    init(_ fields: ChatPlan.Object, previous: PlanTokens? = nil, now: Date = Date()) throws {
        guard let grant = fields["scope"] == nil ? previous?.scope : fields["scope"] as? String else { throw PlanError.permission }
        let scopes = grant.split(separator: " ")
        guard scopes.contains(Substring(ChatPlan.direct)), scopes.contains("resource.invoke") else { throw PlanError.permission }
        guard (fields["token_type"] as? String)?.lowercased() == "bearer",
              let value = fields["access_token"] as? String, !value.isEmpty,
              !value.contains(where: { $0.isWhitespace }),
              let lifetime = ChatPlan.number(fields["expires_in"]), lifetime > 0, lifetime <= 604800,
              let hint = previous?.identity ?? (fields["id_token"] as? String), !hint.isEmpty else { throw PlanError.invalid }
        if let replacement = fields["refresh_token"] {
            guard let token = replacement as? String, !token.isEmpty else { throw PlanError.invalid }
            refresh = token
        } else { refresh = previous?.refresh }
        identity = hint
        access = value
        scope = grant
        expires = now.addingTimeInterval(lifetime)
    }
}

struct PlanModel: Identifiable, Hashable {
    let id: String
    let name: String

    static func available(_ fields: ChatPlan.Object) throws -> [PlanModel] {
        var seen = Set<String>()
        let result: [PlanModel] = (fields["models"] as? [ChatPlan.Object] ?? []).compactMap { value in
            guard value["visibility"] as? String == "list", let slug = value["slug"] as? String,
                  !slug.isEmpty, seen.insert(slug).inserted else { return nil }
            return PlanModel(id: slug, name: value["display_name"] as? String ?? slug)
        }
        guard !result.isEmpty else { throw PlanError.noModels }
        return result
    }
}

// Some valid streams omit Content-Type. Never persist a delta until the
// provider confirms the request completed, even if it produced a text.done.
struct PlanStream {
    private var dataLines = [String]()
    private var deltas = ""
    private var done = [String]()
    private var size = 0

    mutating func consume(_ line: String) throws -> String? {
        size += line.utf8.count + 1
        guard size <= 2_000_000 else { throw PlanError.invalid }
        if line.hasPrefix("data:") {
            dataLines.append(String(line.dropFirst(5)))
            return nil
        }
        guard line.isEmpty, !dataLines.isEmpty else { return nil }
        let payload = dataLines.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
        dataLines.removeAll(keepingCapacity: true)
        if payload == "[DONE]" { throw PlanError.interrupted }
        let event = try ChatPlan.json(Data(payload.utf8))
        let response = event["response"] as? ChatPlan.Object ?? [:]
        switch event["type"] as? String {
        case "response.output_text.delta": deltas += event["delta"] as? String ?? ""
        case "response.output_text.done":
            if let text = event["text"] as? String, !text.isEmpty { done.append(text) }
        case "response.completed": return try completed(response)
        case "error", "response.failed", "response.incomplete", "response.cancelled":
            let error = response["error"] as? ChatPlan.Object ?? event["error"] as? ChatPlan.Object ?? event
            if error["code"] as? String == "subscription_sharing_usage_limit_exceeded" { throw PlanError.usage }
            throw PlanError.interrupted
        default: break
        }
        guard deltas.utf16.count <= 24000 else { throw PlanError.invalid }
        return nil
    }

    func completed(_ response: ChatPlan.Object) throws -> String {
        guard response["status"] as? String == "completed", response["error"] == nil || response["error"] is NSNull else {
            throw PlanError.interrupted
        }
        var texts = [String]()
        for item in response["output"] as? [ChatPlan.Object] ?? [] where item["type"] as? String == "message" {
            for content in item["content"] as? [ChatPlan.Object] ?? [] where content["type"] as? String == "output_text" {
                if let text = content["text"] as? String { texts.append(text) }
            }
        }
        let result = (texts.isEmpty ? (done.isEmpty ? deltas : done.joined(separator: "\n")) :
                        texts.joined(separator: "\n")).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !result.isEmpty, result.utf16.count <= 24000 else { throw PlanError.invalid }
        return result
    }
}

private final class NoPlanRedirect: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

struct ChatPlanClient {
#if targetEnvironment(simulator)
    // Enabled only by the disposable simulator UI test. The fixture has a
    // separate Keychain service and fails closed at the transport boundary.
    static var testing: Bool {
        Bundle.main.bundleIdentifier == "au.equinoxsolstice.enchiridion.nativetest"
            && ProcessInfo.processInfo.arguments.contains("-OfflinePlanFixture")
    }
#endif
    private static let session: URLSession = {
        let options = URLSessionConfiguration.ephemeral
        options.urlCache = nil
        options.httpCookieStorage = nil
        options.urlCredentialStorage = nil
        options.timeoutIntervalForRequest = 60
        options.timeoutIntervalForResource = 140
        return URLSession(configuration: options, delegate: NoPlanRedirect(), delegateQueue: nil)
    }()

    private func request(_ address: String, fields: [String: String]? = nil, access: String? = nil,
                         body: Data? = nil) throws -> URLRequest {
        let origin = access == nil ? ChatPlan.issuer : ChatPlan.resource
        guard address.hasPrefix(origin + "/"), let url = URL(string: address), url.user == nil, url.password == nil,
              url.fragment == nil, url.port == nil, url.host == (access == nil ? "auth.openai.com" : "api.openai.com")
        else { throw PlanError.invalid }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData)
        request.setValue(body == nil ? "application/json" : "text/event-stream", forHTTPHeaderField: "Accept")
        if let access { request.setValue("Bearer " + access, forHTTPHeaderField: "Authorization") }
        if let fields {
            request.httpMethod = "POST"
            request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
            request.httpBody = Data(try ChatPlan.form(fields).utf8)
        } else if let body {
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = body
        }
        return request
    }

    private func read(_ request: URLRequest, stream: Bool = false, revoking: Bool = false) async throws -> Data {
#if targetEnvironment(simulator)
        if Self.testing { throw PlanError.invalid }
#endif
        try Task.checkCancellation()
        let (bytes, response) = try await Self.session.bytes(for: request)
        defer { bytes.task.cancel() }
        guard let http = response as? HTTPURLResponse else { throw PlanError.invalid }
        if http.statusCode == 429 { throw PlanError.usage }
        if http.statusCode == 401 || (http.statusCode == 400 && request.url?.path.hasSuffix("/token") == true) {
            throw PlanError.signIn
        }
        guard http.statusCode == 200 else { throw PlanError.invalid }
        if revoking { return Data() }
        var content = Data()
        var parser = PlanStream()
        var size = 0
        let events = stream && http.mimeType != "application/json"
        guard http.mimeType != "text/html" else { throw PlanError.invalid }
        for try await byte in bytes {
            size += 1
            guard size <= 2_000_000 else { throw PlanError.invalid }
            if events && byte == 10 {
                try Task.checkCancellation()
                if content.last == 13 { content.removeLast() }
                guard let line = String(data: content, encoding: .utf8) else { throw PlanError.invalid }
                content.removeAll(keepingCapacity: true)
                if let reply = try parser.consume(line) { return Data(reply.utf8) }
            } else { content.append(byte) }
        }
        try Task.checkCancellation()
        if events { throw PlanError.interrupted }
        if stream { return Data(try parser.completed(ChatPlan.json(content)).utf8) }
        return content
    }

    private func discovery(_ key: String) async throws -> String {
        let data = try await read(request(ChatPlan.issuer + "/.well-known/openid-configuration"))
        let object = try ChatPlan.json(data)
        guard object["issuer"] as? String == ChatPlan.issuer, let url = object[key] as? String,
              url.hasPrefix(ChatPlan.issuer + "/") else { throw PlanError.identity }
        return url
    }

    private func tokens(_ fields: [String: String], previous: PlanTokens? = nil) async throws -> PlanTokens {
        let data = try await read(request(ChatPlan.issuer + "/api/accounts/oauth/token", fields: fields))
        return try PlanTokens(ChatPlan.json(data), previous: previous)
    }

    func exchange(_ authorization: ChatPlan.Authorization) async throws -> (subject: String, tokens: PlanTokens) {
        let result = try await tokens(["grant_type": "authorization_code", "client_id": authorization.client,
            "code": authorization.code, "code_verifier": authorization.verifier,
            "redirect_uri": authorization.redirect, "resource": ChatPlan.resource])
        let endpoint = try await discovery("jwks_uri")
        let keys = try await read(request(endpoint))
        let subject = try ChatPlan.verify(result.identity, keys: ChatPlan.json(keys),
                                          client: authorization.client, nonce: authorization.nonce)
        return (subject, result)
    }

    func refresh(_ previous: PlanTokens, client: String) async throws -> PlanTokens {
#if targetEnvironment(simulator)
        if Self.testing {
            guard client == "oaiapp_simulated", previous.refresh == "synthetic-refresh",
                  previous.expires < Date() else { throw PlanError.invalid }
            return try PlanTokens(["access_token": "synthetic-rotated", "refresh_token": "synthetic-next",
                                   "token_type": "Bearer", "expires_in": 3600], previous: previous)
        }
#endif
        guard let refresh = previous.refresh, ChatPlan.validClient(client) else { throw PlanError.signIn }
        return try await tokens(["grant_type": "refresh_token", "client_id": client,
                                 "refresh_token": refresh, "resource": ChatPlan.resource], previous: previous)
    }

    func revoke(_ tokens: PlanTokens, client: String) async -> Bool {
#if targetEnvironment(simulator)
        if Self.testing { return client == "oaiapp_simulated" }
#endif
        guard let refresh = tokens.refresh, ChatPlan.validClient(client) else { return false }
        for attempt in 0...1 {
            do {
                if attempt == 1 { try await Task.sleep(nanoseconds: 1_000_000_000) }
                let endpoint = try await discovery("revocation_endpoint")
                let fields = ["token": refresh, "token_type_hint": "refresh_token", "client_id": client]
                _ = try await read(request(endpoint, fields: fields), revoking: true)
                return true
            } catch { if Task.isCancelled { return false } }
        }
        return false
    }

    func models(_ tokens: PlanTokens) async throws -> [PlanModel] {
#if targetEnvironment(simulator)
        if Self.testing {
            // A still-valid profile created by the 0.14 upgrade fixture can be reused.
            let current = tokens.access == "synthetic-rotated" && tokens.refresh == "synthetic-next"
            let legacy = tokens.access == "synthetic-access" && tokens.refresh == "synthetic-refresh"
            guard tokens.expires > Date(), current || legacy else { throw PlanError.invalid }
            return [PlanModel(id: "fixture-model", name: "Synthetic model"),
                    PlanModel(id: "fixture-offline", name: "Synthetic offline"),
                    PlanModel(id: "fixture-limit", name: "Synthetic limit"),
                    PlanModel(id: "fixture-late", name: "Synthetic slow reply")]
        }
#endif
        let data = try await read(request(ChatPlan.resource + "/models", access: tokens.access))
        return try PlanModel.available(ChatPlan.json(data))
    }

    static func inference(model: String, prompt: String) throws -> Data {
        guard !model.isEmpty, !prompt.isEmpty, prompt.utf16.count <= 48000 else { throw PlanError.invalid }
        let fields: ChatPlan.Object = ["model": model, "store": false, "stream": true,
                                       "input": [["role": "user", "content": prompt]]]
        return try JSONSerialization.data(withJSONObject: fields)
    }

    func generate(_ tokens: PlanTokens, model: String, prompt: String) async throws -> String {
#if targetEnvironment(simulator)
        if Self.testing {
            guard prompt.contains("Synthetic selected writing"), tokens.access == "synthetic-rotated",
                  tokens.refresh == "synthetic-next" else { throw PlanError.invalid }
            switch model {
            case "fixture-model": return "Synthetic direct reply"
            case "fixture-offline": throw URLError(.notConnectedToInternet)
            case "fixture-limit": throw PlanError.usage
            case "fixture-late":
                // Deliberately return a result on cancellation to test rejection by the session.
                try? await Task.sleep(nanoseconds: 25_000_000_000)
                return "Late result must never be saved"
            default: throw PlanError.invalid
            }
        }
#endif
        guard tokens.expires > Date() else { throw PlanError.signIn }
        let body = try Self.inference(model: model, prompt: prompt)
        let data = try await read(request(ChatPlan.resource + "/responses", access: tokens.access, body: body), stream: true)
        try Task.checkCancellation()
        guard let text = String(data: data, encoding: .utf8) else { throw PlanError.invalid }
        return text
    }
}
