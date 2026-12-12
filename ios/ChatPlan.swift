import Foundation
import CryptoKit
import Security

enum PlanError: Error, LocalizedError {
    case signIn, identity, expired, declined, invalid, usage, noModels, storage, changed, permission, interrupted
    var errorDescription: String? {
        switch self {
        case .signIn: return "Sign in again to use your ChatGPT plan."
        case .identity: return "Couldn’t verify this ChatGPT account. Check the account and try again."
        case .expired: return "Sign-in timed out. Please start again."
        case .declined: return "Sign-in was cancelled. You can keep journaling offline."
        case .usage: return "Plan usage is unavailable. Check Settings → Usage in ChatGPT before trying again."
        case .noModels: return "No supported models were listed for this account."
        case .storage: return "Couldn’t open or save your ChatGPT connection. Unlock this device and try again."
        case .changed: return "The account changed. Review the prompt again before sending."
        case .permission: return "Sign in again and allow ChatGPT plan usage."
        case .interrupted: return "The reply was interrupted. No partial reply was saved."
        case .invalid: return "ChatGPT couldn’t complete this request. Please try again."
        }
    }
}

// Local-app protocol. No journal, network, or persistent storage access.
enum ChatPlan {
    typealias Object = [String: Any]
    static let issuer = "https://auth.openai.com"
    static let resource = "https://api.openai.com/v1"
    static let direct = "chatgpt.tokens.use.direct"

    static func json(_ data: Data) throws -> Object {
        guard let value = try? JSONSerialization.jsonObject(with: data) as? Object else { throw PlanError.invalid }
        return value
    }
    static func base64(_ data: Data) -> String {
        data.base64EncodedString().replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }
    static func decode(_ value: String) throws -> Data {
        let input = value.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        let padded = input + String(repeating: "=", count: (4 - input.utf8.count % 4) % 4)
        guard !input.isEmpty, let bytes = Data(base64Encoded: padded), base64(bytes) == value else { throw PlanError.identity }
        return bytes
    }
    static func random() throws -> String {
        var bytes = [UInt8](repeating: 0, count: 32)
        guard SecRandomCopyBytes(kSecRandomDefault, 32, &bytes) == errSecSuccess else { throw PlanError.invalid }
        return base64(Data(bytes))
    }
    static func form(_ fields: [String: String]) throws -> String {
        let allowed = CharacterSet(charactersIn: "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-._~")
        return try fields.keys.sorted().map { key in
            guard let encoded = fields[key]?.addingPercentEncoding(withAllowedCharacters: allowed) else { throw PlanError.invalid }
            return key + "=" + encoded
        }.joined(separator: "&")
    }
    static func validClient(_ client: String) -> Bool {
        client != "dynamic_agent_client" && client.range(of: #"\A[A-Za-z0-9_-]{1,256}\z"#, options: .regularExpression) != nil
    }
    struct Authorization {
        let client: String
        let code: String
        let redirect: String
        let verifier: String
        let nonce: String
    }
    final class Attempt {
        let client: String?
        let state: String
        let nonce: String
        let verifier: String
        let redirect: String
        let url: URL
        let deadline: Date
        private var consumed = false

        init(host: UUID, port: UInt16, client: String?, hint: String? = nil, now: Date = Date()) throws {
            guard port != 0, client.map(ChatPlan.validClient) ?? true else { throw PlanError.invalid }
            self.client = client
            state = try ChatPlan.random()
            nonce = try ChatPlan.random()
            verifier = try ChatPlan.random()
            redirect = "http://127.0.0.1:\(port)/auth/callback"
            deadline = now.addingTimeInterval(300)
            var fields = [
                "client_id": client ?? "dynamic_agent_client", "response_type": "code",
                "ext_agent_host_id": "urn:uuid:" + host.uuidString.lowercased(), "redirect_uri": redirect,
                "scope": "openid profile email offline_access resource.invoke " + ChatPlan.direct,
                "resource": ChatPlan.resource, "state": state, "nonce": nonce, "code_challenge_method": "S256",
                "code_challenge": ChatPlan.base64(Data(SHA256.hash(data: Data(verifier.utf8))))
            ]
            if client == nil { fields["agent_name_hint"] = "Enchiridion" }
            else if let hint, !hint.isEmpty { fields["id_token_hint"] = hint }
            let request = try ChatPlan.form(fields)
            guard let url = URL(string: ChatPlan.issuer + "/api/accounts/authorize?" + request) else { throw PlanError.invalid }
            self.url = url
        }

        func accept(_ raw: String, now: Date = Date()) throws -> Authorization {
            guard !consumed, now < deadline else { throw PlanError.expired }
            guard raw.utf8.count <= 16384, raw.hasPrefix(redirect + "?"), !raw.contains("#"),
                  let parts = URLComponents(string: raw)?.queryItems else { throw PlanError.invalid }
            var args = [String: String]()
            for item in parts {
                guard args[item.name] == nil else { throw PlanError.invalid }
                args[item.name] = item.value ?? ""
            }
            guard args["state"] == state else { throw PlanError.invalid }
            consumed = true
            guard args["error"] == nil else { throw PlanError.declined }
            guard let issued = args["client_id"] ?? client, ChatPlan.validClient(issued),
                  client == nil || client == issued, let code = args["code"], !code.isEmpty,
                  code.utf8.count <= 4096 else { throw PlanError.invalid }
            return Authorization(client: issued, code: code, redirect: redirect, verifier: verifier, nonce: nonce)
        }
    }

    static func number(_ field: Any?) -> Double? {
        guard let n = field as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID(), n.doubleValue.isFinite else { return nil }
        return n.doubleValue
    }

    // Convert the unsigned RSA JWK integers into a PKCS#1 public key for Security.
    private static func der(_ tag: UInt8, _ bytes: Data) -> Data {
        var value = bytes
        if tag == 2, let first = value.first, first >= 128 { value.insert(0, at: 0) }
        let size = value.count
        if size < 128 { return Data([tag, UInt8(size)]) + value }
        if size < 256 { return Data([tag, 0x81, UInt8(size)]) + value }
        return Data([tag, 0x82, UInt8(size >> 8), UInt8(size & 255)]) + value
    }
    static func verify(_ token: String, keys: Object, client: String, nonce: String, now: Date = Date()) throws -> String {
        guard token.utf8.count <= 32768 else { throw PlanError.identity }
        let parts = token.components(separatedBy: ".")
        guard parts.count == 3 else { throw PlanError.identity }
        let header = try json(decode(parts[0]))
        guard header["alg"] as? String == "RS256", header["crit"] == nil,
              let kid = header["kid"] as? String, !kid.isEmpty, let all = keys["keys"] as? [Object] else { throw PlanError.identity }
        let matches = all.filter {
            $0["kid"] as? String == kid && $0["kty"] as? String == "RSA"
            && ($0["alg"] == nil || $0["alg"] as? String == "RS256")
            && ($0["use"] == nil || $0["use"] as? String == "sig")
            && ($0["key_ops"] == nil || ($0["key_ops"] as? [String])?.contains("verify") == true)
        }
        guard matches.count == 1, let n = matches[0]["n"] as? String, let e = matches[0]["e"] as? String else { throw PlanError.identity }
        let modulus = try decode(n), exponent = try decode(e)
        guard (256...1024).contains(modulus.count), modulus.first != 0, modulus.count > 256 || modulus[0] >= 128,
              exponent.count <= 4, exponent.first != 0, let low = exponent.last, low % 2 == 1,
              exponent.count > 1 || low >= 3 else { throw PlanError.identity }
        let rsa = der(0x30, der(2, modulus) + der(2, exponent))
        let attrs = [kSecAttrKeyType: kSecAttrKeyTypeRSA, kSecAttrKeyClass: kSecAttrKeyClassPublic] as CFDictionary
        let signed = Data((parts[0] + "." + parts[1]).utf8)
        let signature = try decode(parts[2])
        guard let key = SecKeyCreateWithData(rsa as CFData, attrs, nil),
              SecKeyVerifySignature(key, .rsaSignatureMessagePKCS1v15SHA256, signed as CFData, signature as CFData, nil) else {
            throw PlanError.identity
        }
        let claims = try json(decode(parts[1]))
        let audiences = (claims["aud"] as? [String]) ?? [claims["aud"] as? String ?? ""]
        let time = now.timeIntervalSince1970
        guard claims["iss"] as? String == issuer, claims["nonce"] as? String == nonce,
              audiences.contains(client), (audiences.count == 1 && claims["azp"] == nil) || claims["azp"] as? String == client,
              let subject = claims["sub"] as? String, !subject.isEmpty,
              let expires = number(claims["exp"]), expires > time,
              let issued = number(claims["iat"]), issued <= time + 60,
              claims["nbf"] == nil || (number(claims["nbf"]) ?? .infinity) <= time + 60 else { throw PlanError.identity }
        return subject
    }
}
