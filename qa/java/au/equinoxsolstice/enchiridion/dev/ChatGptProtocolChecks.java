package au.equinoxsolstice.enchiridion.dev;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import org.json.JSONArray;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.ChatGptPlanProtocol.*;

/** Offline protocol attack/regression cases using newly generated synthetic keys. */
final class ChatGptProtocolChecks {
    private int checks;
    private interface Checked { void run() throws Exception; }
    private void expect(boolean value, String name) {
        if (!value) throw new AssertionError("ChatGPT protocol: " + name);
        checks++;
    }
    private void rejected(Checked action, String code) throws Exception {
        try { action.run(); throw new AssertionError("Expected " + code); }
        catch (Failure error) { expect(code.equals(error.code), "reject " + code); }
    }
    private static String callback(Attempt attempt, String client) {
        return attempt.redirectUri + "?code=synthetic-code&state=" + attempt.state + "&client_id=" + client;
    }
    private static String token(KeyPair pair, JSONObject claims, String algorithm) throws Exception {
        String value = base64(new JSONObject().put("alg", algorithm).put("kid", "synthetic").toString().getBytes(StandardCharsets.UTF_8))
            + "." + base64(claims.toString().getBytes(StandardCharsets.UTF_8));
        Signature signature = Signature.getInstance("SHA256withRSA"); signature.initSign(pair.getPrivate());
        signature.update(value.getBytes(StandardCharsets.US_ASCII));
        return value + "." + base64(signature.sign());
    }
    static int run() throws Exception { ChatGptProtocolChecks test = new ChatGptProtocolChecks(); test.check(); return test.checks; }
    private void check() throws Exception {
        String host = "urn:uuid:63cc388d-045a-4bed-a12a-3c0e559531a3", client = "oaiapp_synthetic";
        long now = System.currentTimeMillis();
        Attempt first = new Attempt(host, 54321, null, now);
        String address = first.authorizationUrl();
        expect(address.startsWith(ISSUER + "/api/accounts/authorize?"), "documented issuer");
        expect(address.contains("client_id=dynamic_agent_client") && address.contains("agent_name_hint=Enchiridion"), "new registration identity");
        expect(!address.contains(first.verifier) && first.verifier.length() >= 43, "PKCE verifier is not in authorization URL");
        Attempt later = new Attempt(host, 54322, client, now);
        expect(later.authorizationUrl().contains("client_id=" + client) && !later.authorizationUrl().contains("agent_name_hint"), "issued client retained");
        expect(!first.state.equals(later.state) && !first.nonce.equals(later.nonce), "fresh state and nonce");
        rejected(() -> first.callback(callback(first, client).replace(first.state, "wrong"), now), "invalid_state");
        rejected(() -> first.callback(callback(first, client) + "&code=duplicate", now), "invalid_callback");
        rejected(() -> first.callback(callback(first, client).replace(":54321", ":54320"), now), "invalid_callback");
        Callback result = first.callback(callback(first, client), now);
        expect(result.clientId.equals(client), "new client obtained from callback");
        rejected(() -> first.callback(callback(first, client), now), "expired_attempt");
        rejected(() -> later.callback(callback(later, "oaiapp_other"), now), "invalid_client");
        Attempt denied = new Attempt(host, 54321, null, now);
        rejected(() -> denied.callback(denied.redirectUri + "?state=" + denied.state + "&error=access_denied", now), "authorization_declined");
        expect(denied.consumed, "declined consent ends attempt");
        rejected(() -> new Attempt("synthetic@example.invalid", 54321, null, now), "invalid_host");
        expect(!trustedAuthUrl("https://auth.openai.com.example.invalid/keys") && !trustedAuthUrl("http://auth.openai.com/keys"), "issuer URL is pinned");

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA"); generator.initialize(2048); KeyPair pair = generator.generateKeyPair();
        RSAPublicKey key = (RSAPublicKey) pair.getPublic();
        JSONObject publicKey = new JSONObject().put("kid", "synthetic").put("kty", "RSA").put("alg", "RS256").put("use", "sig")
            .put("n", base64(key.getModulus().toByteArray())).put("e", base64(key.getPublicExponent().toByteArray()));
        JSONObject jwks = new JSONObject().put("keys", new JSONArray().put(publicKey));
        JSONObject claims = new JSONObject().put("iss", ISSUER).put("sub", "synthetic-subject").put("aud", client)
            .put("nonce", first.nonce).put("iat", now / 1000 - 1).put("exp", now / 1000 + 3600);
        String valid = token(pair, claims, "RS256");
        expect(validateIdentity(valid, jwks, client, first.nonce, now).equals("synthetic-subject"), "verified identity accepted");
        rejected(() -> validateIdentity(valid, jwks, client, "wrong", now), "invalid_identity");
        rejected(() -> validateIdentity(valid, jwks, "oaiapp_other", first.nonce, now), "invalid_identity");
        rejected(() -> validateIdentity(valid, jwks, client, first.nonce, now + 3_600_000), "invalid_identity");
        rejected(() -> validateIdentity(token(pair, claims, "none"), jwks, client, first.nonce, now), "invalid_identity");
        JSONObject duplicate = new JSONObject().put("keys", new JSONArray().put(publicKey).put(publicKey));
        rejected(() -> validateIdentity(valid, duplicate, client, first.nonce, now), "invalid_identity");
        String[] parts = valid.split("\\.");
        String tampered = parts[0] + "." + parts[1] + "." + (parts[2].startsWith("A") ? "B" : "A") + parts[2].substring(1);
        rejected(() -> validateIdentity(tampered, jwks, client, first.nonce, now), "invalid_identity");
        JSONObject wrongIssuer = new JSONObject(claims.toString()).put("iss", "https://example.invalid");
        rejected(() -> validateIdentity(token(pair, wrongIssuer, "RS256"), jwks, client, first.nonce, now), "invalid_identity");
        JSONObject future = new JSONObject(claims.toString()).put("iat", now / 1000 + 120);
        rejected(() -> validateIdentity(token(pair, future, "RS256"), jwks, client, first.nonce, now), "invalid_identity");
        JSONObject multiple = new JSONObject(claims.toString()).put("aud", new JSONArray().put(client).put("other"));
        rejected(() -> validateIdentity(token(pair, multiple, "RS256"), jwks, client, first.nonce, now), "invalid_identity");

        ChatGptPlanClient.Credentials previous = new ChatGptPlanClient.Credentials(client, "subject", "old", "first", now, valid, first.nonce);
        String form = ChatGptPlanClient.refreshForm(previous);
        expect(form.contains("grant_type=refresh_token") && form.contains("refresh_token=first")
            && form.contains("client_id=" + client) && form.contains("resource=") && !form.contains("scope="), "refresh uses issued client and original grant");
        rejected(() -> ChatGptPlanClient.refreshForm(new ChatGptPlanClient.Credentials(client, "subject", "old", "", now)), "sign_in_required");
        JSONObject rotation = new JSONObject().put("token_type", "Bearer").put("expires_in", 600).put("access_token", "new");
        ChatGptPlanClient.Credentials kept = ChatGptPlanClient.rotated(previous, rotation, now);
        expect(kept.refreshToken.equals("first") && kept.expiresAt == now + 600_000 && kept.idToken.equals(valid), "retain refresh when omitted");
        rotation.put("refresh_token", "next").put("id_token", "unverified");
        ChatGptPlanClient.Credentials replaced = ChatGptPlanClient.rotated(previous, rotation, now);
        expect(replaced.refreshToken.equals("next") && replaced.accessToken.equals("new") && replaced.idToken.equals(valid)
            && replaced.subject.equals(previous.subject), "rotation retains verified identity");
        rejected(() -> ChatGptPlanClient.rotated(previous, rotation.put("expires_in", -1), now), "invalid_response");
        rejected(() -> ChatGptPlanClient.rotated(previous, rotation.put("expires_in", 600).put("refresh_token", ""), now), "invalid_response");
        rejected(() -> ChatGptPlanClient.rotated(previous, rotation.put("refresh_token", "next").put("scope", "resource.invoke"), now), "plan_permission_required");

        JSONObject request = inferenceBody("synthetic-model", "Synthetic sample only");
        expect(request.length() == 4 && !request.getBoolean("store") && request.getBoolean("stream"), "only supported inference fields");
        expect(request.getJSONArray("input").getJSONObject(0).getString("content").equals("Synthetic sample only"), "explicit selected input");
        JSONObject completed = new JSONObject().put("type", "response.completed").put("response", new JSONObject().put("status", "completed")
            .put("output", new JSONArray().put(new JSONObject().put("type", "message").put("content", new JSONArray()
                .put(new JSONObject().put("type", "output_text").put("text", "Synthetic result 🌿"))))));
        String partial = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"partial\"}\r\n\r\n";
        expect(ChatGptPlanClient.completedText(new StringReader(partial + "data: " + completed + "\r\n\r\n"), () -> false).equals("Synthetic result 🌿"), "only completed response returned");
        String metadataOnly = "data: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\",\"output\":[]}}\n\n";
        JSONObject shape = new JSONObject();
        expect(ChatGptPlanClient.responseText("text/plain; charset=utf-8", new StringReader(partial + metadataOnly), () -> false, shape).equals("partial"), "generic MIME still requires valid completed SSE");
        expect(shape.getString("content_type").equals("text/plain") && shape.getString("last_event").equals("response.completed"), "safe response shape diagnostics");
        expect(ChatGptPlanClient.responseText(null, new StringReader(partial + metadataOnly), () -> false, new JSONObject()).equals("partial"), "missing MIME still validates completed SSE");
        rejected(() -> ChatGptPlanClient.responseText("text/plain", new StringReader(partial), () -> false, new JSONObject()), "interrupted_stream");
        rejected(() -> ChatGptPlanClient.responseText("text/html", new StringReader("<html>not inference</html>"), () -> false, new JSONObject()), "invalid_response");
        expect(ChatGptPlanClient.completedText(new StringReader(partial + metadataOnly), () -> false).equals("partial"), "streamed text accepted only after metadata terminal event");
        String textDone = "data: {\"type\":\"response.output_text.done\",\"text\":\"Final synthetic text\"}\n\n";
        expect(ChatGptPlanClient.completedText(new StringReader(partial + textDone + metadataOnly), () -> false).equals("Final synthetic text"), "done text replaces deltas rather than duplicating them");
        rejected(() -> ChatGptPlanClient.completedText(new StringReader(metadataOnly), () -> false), "invalid_response");
        rejected(() -> ChatGptPlanClient.completedText(new StringReader(partial), () -> false), "interrupted_stream");
        rejected(() -> ChatGptPlanClient.completedText(new StringReader("data: " + completed + "\n\n"), () -> true), "cancelled");
        rejected(() -> ChatGptPlanClient.completedText(new StringReader("data: {\"type\":\"response.incomplete\"}\n\n"), () -> false), "inference_failed");
        String limited = "data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"code\":\"subscription_sharing_usage_limit_exceeded\"}}}\n\n";
        String nested = "{\"error\":{\"code\":\"subscription_sharing_usage_unavailable\"}}";
        rejected(() -> ChatGptPlanClient.responseText("application/json", new StringReader(nested), () -> false, new JSONObject()), "usage_check_failed");
        String endpoint=RESOURCE + "/responses";
        String quota=nested.replace("usage_unavailable","usage_limit_exceeded");
        expect(ChatGptPlanClient.httpFailure(endpoint,429,new StringReader(quota)).code.equals("usage_unavailable"),"explicit HTTP quota");
        expect(ChatGptPlanClient.httpFailure(endpoint,503,new StringReader(nested)).code.equals("usage_check_failed"),"lookup outage");
        expect(ChatGptPlanClient.httpFailure(endpoint,429,new StringReader("untrusted")).code.equals("rate_limited"),"unknown 429 is not evidence of plan exhaustion");
        expect(ChatGptPlanClient.httpFailure(endpoint,429,new StringReader(" ".repeat(16385)+quota)).code.equals("rate_limited"),"bounded errors");
        expect(ChatGptPlanClient.httpFailure(endpoint,403,new StringReader(quota)).code.equals("plan_restricted"),"restriction wins");
        expect(ChatGptPlanClient.httpFailure(endpoint,400,new StringReader(nested.replace("usage_unavailable","unsupported_capability"))).code.equals("unsupported_request"),"configuration failure");
        expect(ChatGptPlanClient.safeReference("req_abcdefgh").equals("req_abcdefgh") && ChatGptPlanClient.safeReference("Bearer secret").isEmpty(),"reference format");
        String streamError = "data: {\"type\":\"error\",\"error\":{\"code\":\"subscription_sharing_usage_limit_exceeded\"}}\n\n";
        rejected(() -> ChatGptPlanClient.responseText("text/plain", new StringReader(partial + streamError), () -> false, new JSONObject()), "usage_unavailable");
        rejected(() -> ChatGptPlanClient.completedText(new StringReader(streamError.replace("subscription_sharing_usage_limit_exceeded", "rate_limit_exceeded")), () -> false), "rate_limited");
        String modelError = "data: {\"type\":\"error\",\"error\":{\"code\":\"model_not_found\"}}\n\n";
        rejected(() -> ChatGptPlanClient.completedText(new StringReader(partial + modelError), () -> false), "model_unavailable");
        rejected(() -> ChatGptPlanClient.completedText(new StringReader(partial + limited), () -> false), "usage_unavailable");
    }
}
