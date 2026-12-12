import Foundation
import Security

// Synthetic protocol checks on macOS. No network requests or saved credentials.
@main
struct PlanChecks {
    static var count = 0
    static func expect(_ ok: Bool, _ label: String) {
        guard ok else { fatalError(label) }
        count += 1
    }
    static func reject<T>(_ code: PlanError, _ task: () throws -> T) throws {
        do { _ = try task(); fatalError("Expected failure") }
        catch let error as PlanError { expect(error == code, "Unexpected failure category") }
    }

    static func main() throws {
        let host = UUID(), client = "oaiapp_test", now = Date()
        let a = try ChatPlan.Attempt(host: host, port: 51111, client: nil, now: now)
        let raw = a.redirect + "?state=" + a.state + "&client_id=" + client + "&code=synthetic"
        expect(a.url.absoluteString.contains("client_id=dynamic_agent_client") && a.url.absoluteString.contains("agent_name_hint=Enchiridion"), "dynamic registration")
        expect(a.verifier.count == 43 && !a.url.absoluteString.contains(a.verifier), "PKCE secret remains local")
        try reject(.invalid) { try a.accept(raw + "&code=other") }
        try reject(.invalid) { try a.accept(raw.replacingOccurrences(of: "51111", with: "51112")) }
        try reject(.invalid) { try a.accept(raw.replacingOccurrences(of: a.state, with: "wrong")) }
        try reject(.expired) { try a.accept(raw, now: now.addingTimeInterval(301)) }
        let auth = try a.accept(raw)
        expect(auth.client == client && auth.verifier == a.verifier && auth.nonce == a.nonce, "callback bound to attempt")
        try reject(.expired) { try a.accept(raw) }
        let returning = try ChatPlan.Attempt(host: host, port: 51112, client: client, hint: "synthetic")
        expect(returning.url.absoluteString.contains("id_token_hint=synthetic") && returning.state != a.state, "reauthorization")
        try reject(.declined) { try returning.accept(returning.redirect + "?state=" + returning.state + "&error=access_denied") }
        try reject(.invalid) { try ChatPlan.Attempt(host: host, port: 51111, client: "dynamic_agent_client") }

        let attrs: [String: Any] = [kSecAttrKeyType as String: kSecAttrKeyTypeRSA, kSecAttrKeySizeInBits as String: 2048]
        let key = SecKeyCreateRandomKey(attrs as CFDictionary, nil)!
        let publicKey = SecKeyCopyPublicKey(key)!
        let der = SecKeyCopyExternalRepresentation(publicKey, nil)! as Data
        // Security exports a 2048-bit RSA public key as PKCS#1 with a 0 sign byte.
        expect(der.count == 270 && der[8] == 0, "test public key shape")
        let jwk: ChatPlan.Object = ["kty": "RSA", "kid": "generated", "alg": "RS256",
            "n": ChatPlan.base64(der.subdata(in: 9..<265)), "e": ChatPlan.base64(Data(der.suffix(3)))]
        let keys: ChatPlan.Object = ["keys": [jwk]]
        let claims: ChatPlan.Object = ["iss": ChatPlan.issuer, "sub": "subject", "nonce": a.nonce, "aud": client,
            "iat": now.timeIntervalSince1970 - 1, "exp": now.timeIntervalSince1970 + 3600]
        let header = try ChatPlan.base64(JSONSerialization.data(withJSONObject: ["kid": "generated", "alg": "RS256"]))
        let payload = try ChatPlan.base64(JSONSerialization.data(withJSONObject: claims))
        let signed = header + "." + payload
        let signature = SecKeyCreateSignature(key, .rsaSignatureMessagePKCS1v15SHA256, Data(signed.utf8) as CFData, nil)! as Data
        let jwt = signed + "." + ChatPlan.base64(signature)
        expect(try ChatPlan.verify(jwt, keys: keys, client: client, nonce: a.nonce) == "subject", "verified account")
        try reject(.identity) { try ChatPlan.verify(jwt, keys: keys, client: "wrong", nonce: a.nonce) }
        try reject(.identity) { try ChatPlan.verify(jwt, keys: keys, client: client, nonce: "wrong") }
        try reject(.identity) { try ChatPlan.verify(jwt, keys: keys, client: client, nonce: a.nonce, now: now.addingTimeInterval(3601)) }
        try reject(.identity) { try ChatPlan.verify(jwt, keys: ["keys": [jwk, jwk]], client: client, nonce: a.nonce) }
        var tampered = signature
        tampered[0] ^= 1
        try reject(.identity) { try ChatPlan.verify(signed + "." + ChatPlan.base64(tampered), keys: keys, client: client, nonce: a.nonce) }

        var token: ChatPlan.Object = ["access_token": "a", "refresh_token": "r", "token_type": "Bearer",
            "expires_in": 600, "scope": ChatPlan.direct + " resource.invoke", "id_token": jwt]
        let original = try PlanTokens(token)
        token.removeValue(forKey: "scope")
        token.removeValue(forKey: "refresh_token")
        token["id_token"] = "unverified"
        let retained = try PlanTokens(token, previous: original)
        expect(retained.refresh == "r" && retained.identity == jwt, "refresh preserves identity")
        token["refresh_token"] = "r2"
        let replacement = try PlanTokens(token, previous: original)
        expect(replacement.refresh == "r2", "use rotated token")
        token["scope"] = "openid"
        try reject(.permission) { try PlanTokens(token, previous: original) }
        var accounts = PlanAccounts()
        try accounts.save(client: client, subject: "owner", tokens: replacement, expected: nil)
        let owner = accounts.selected!
        try reject(.identity) { try accounts.save(client: client, subject: "other", tokens: original, expected: owner) }
        try accounts.save(client: "second", subject: "owner", tokens: original, expected: nil)
        expect(accounts.accounts.count == 2 && accounts.selected?.client == "second", "workspace isolation")
        let revoked = accounts.removeTokens(owner.id)
        expect(revoked.first?.tokens?.refresh == "r2" && accounts.selected?.client == "second", "sign out one account")
        _ = accounts.removeTokens(nil)
        let restored = try JSONDecoder().decode(PlanAccounts.self, from: JSONEncoder().encode(accounts))
        expect(restored.accounts.count == 2 && restored.selected == nil && !restored.accounts.contains { $0.tokens != nil }, "all tokens removed")

        let models = try PlanModel.available(["models": [["slug": "shown", "visibility": "list"], ["slug": "hidden", "visibility": "hide"],
                                                     ["slug": "shown", "visibility": "list"]]])
        expect(models.map(\.id) == ["shown"], "unique visible models")
        try reject(.noModels) { try PlanModel.available(["models": []]) }
        let request = try ChatPlan.json(ChatPlanClient.inference(model: "shown", prompt: "reviewed"))
        expect(request.count == 4 && request["store"] as? Bool == false && request["stream"] as? Bool == true &&
            (request["input"] as? [[String: String]])?.first?["content"] == "reviewed", "exact reviewed input")
        var parser = PlanStream()
        func event(_ line: String) throws -> String? {
            _ = try parser.consume("data: " + line)
            return try parser.consume("")
        }
        let delta = #"{"type":"response.output_text.delta","delta":"partial"}"#
        let terminal = #"{"type":"response.completed","response":{"status":"completed","output":[]}}"#
        expect(try event(delta) == nil, "no partial result")
        expect(try event(terminal) == "partial", "metadata-only completion")
        parser = PlanStream()
        _ = try event(delta)
        _ = try event(#"{"type":"response.output_text.done","text":"Final 🌿"}"#)
        expect(try event(terminal) == "Final 🌿", "final text supersedes deltas")
        parser = PlanStream()
        try reject(.invalid) { try event(terminal) }
        try reject(.interrupted) { try event(#"{"type":"response.incomplete"}"#) }
        try reject(.interrupted) { try event("[DONE]") }
        try reject(.usage) { try event(#"{"type":"response.failed","response":{"error":{"code":"subscription_sharing_usage_limit_exceeded"}}}"#) }
        print("PASS \(count) offline ChatGPT plan checks")
    }
}
