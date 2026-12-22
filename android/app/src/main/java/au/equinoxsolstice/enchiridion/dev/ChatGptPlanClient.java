package au.equinoxsolstice.enchiridion.dev;

import java.io.InputStreamReader;
import java.io.Reader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.ChatGptPlanProtocol.*;

/** Browser and HTTPS transport. The caller owns consent and platform credential storage. */
class ChatGptPlanClient {
    static final class Credentials {
        final String clientId, subject, accessToken, refreshToken, idToken, nonce, scopes;
        final long expiresAt;
        Credentials(String client, String subject, String access, String refresh, long expires) {
            this(client, subject, access, refresh, expires, "", "");
        }
        Credentials(String client, String subject, String access, String refresh, long expires, String identity, String nonce) {
            this(client, subject, access, refresh, expires, identity, nonce, DIRECT_SCOPE + " resource.invoke");
        }
        Credentials(String client, String subject, String access, String refresh, long expires, String identity, String nonce, String scopes) {
            clientId = client; this.subject = subject; accessToken = access; refreshToken = refresh; expiresAt = expires;
            idToken = identity; this.nonce = nonce; this.scopes = scopes;
        }
    }
    private volatile boolean cancelled;
    BooleanSupplier authorizeWrite = () -> true;

    final void requirePermission() throws Failure {
        if (!authorizeWrite.getAsBoolean()) throw new Failure("preview_expired");
    }
    private volatile HttpsURLConnection active;
    private volatile ServerSocket listener;
    private volatile String step = "connection";
    private final JSONObject diagnostics = new JSONObject();
    String step() { return step; }
    // Transient support reference, never copied to the archive or diagnostics.
    private String reference = "";
    String reference() { return reference; }
    static String safeReference(String value) {
        return value != null && value.matches("req_[A-Za-z0-9_-]{8,96}") ? value : "";
    }
    String safeDiagnostics() { synchronized (diagnostics) { return diagnostics.toString(); } }
    private static void note(JSONObject diagnostics, String key, Object value) {
        synchronized (diagnostics) { try { diagnostics.put(key, value); } catch (Exception ignored) {} }
    }
    void checkService() throws Exception { step = "service_connectivity"; discovery(); }

    void cancel() {
        cancelled = true;
        HttpsURLConnection connection = active;
        if (connection != null) connection.disconnect();
        ServerSocket server = listener;
        if (server != null) try { server.close(); } catch (java.io.IOException ignored) {}
    }
    private void check() throws Failure { if (cancelled || Thread.currentThread().isInterrupted()) throw new Failure("cancelled"); }

    static Failure httpFailure(String address, int status) {
        if (status == 401 || (status == 400 && address.endsWith("/oauth/token"))) return new Failure("sign_in_required");
        if (status == 403 && address.startsWith(RESOURCE + "/")) return new Failure("plan_restricted");
        return new Failure(status == 429 ? "rate_limited" : "provider_error");
    }

    // Read only a bounded error envelope. Never persist or display provider messages.
    static Failure httpFailure(String address, int status, Reader reader) {
        Failure fallback = httpFailure(address, status);
        if (reader == null || !address.startsWith(RESOURCE + "/") || status == 401 || status == 403) return fallback;
        try {
            char[] buffer = new char[1024];
            StringBuilder body = new StringBuilder();
            int count;
            while ((count = reader.read(buffer)) != -1) {
                if (body.length() + count > 16384) return fallback;
                body.append(buffer, 0, count);
            }
            Failure specific = responseFailure(new JSONObject(body.toString()));
            return "inference_failed".equals(specific.code) ? fallback : specific;
        } catch (Exception ignored) { return fallback; }
    }

    private HttpsURLConnection open(String address, String token, String body, String contentType) throws Exception {
        check();
        URL url = new URL(address);
        if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null || url.getRef() != null
                || url.getPort() != -1 || !("auth.openai.com".equals(url.getHost()) || "api.openai.com".equals(url.getHost()))) throw new Failure("invalid_endpoint");
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        active = connection;
        try {
        check();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(30_000); connection.setReadTimeout(60_000);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", address.endsWith("/responses") ? "text/event-stream" : "application/json");
        if (token != null) connection.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            connection.setRequestMethod("POST"); connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", contentType);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (java.io.OutputStream output = connection.getOutputStream()) {
                check();
                requirePermission();
                output.write(bytes);
            }
        }
        check();
        int status = connection.getResponseCode();
        if (address.startsWith(RESOURCE + "/")) {
            note(diagnostics, "http_status", status);
            reference = safeReference(connection.getHeaderField("x-request-id"));
        }
        if (status < 200 || status >= 300) {
            java.io.InputStream error = connection.getErrorStream();
            if (error == null || !address.startsWith(RESOURCE + "/") || status == 401 || status == 403)
                throw httpFailure(address, status);
            try (Reader reader = new InputStreamReader(error, StandardCharsets.UTF_8)) {
                throw httpFailure(address, status, reader);
            }
        }
        return connection;
        } catch (Exception error) {
            connection.disconnect();
            if (active == connection) active = null;
            throw error;
        }
    }
    private JSONObject json(String url, String token, String body) throws Exception {
        HttpsURLConnection connection = null;
        try {
            connection = open(url, token, body, "application/x-www-form-urlencoded");
            try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                StringBuilder text = new StringBuilder(); char[] chunk = new char[4096]; int count;
                while ((count = reader.read(chunk)) != -1) {
                    check(); if (text.length() + count > 1_000_000) throw new Failure("invalid_response");
                    text.append(chunk, 0, count);
                }
                return new JSONObject(text.toString());
            }
        } finally { if (connection != null) connection.disconnect(); active = null; }
    }
    static final class Authorization {
        final Attempt attempt;
        final Callback callback;
        Authorization(Attempt attempt, Callback callback) { this.attempt = attempt; this.callback = callback; }
    }
    Authorization authorize(String host, String selected, String hint, String packageName,
                            Consumer<String> launch, BooleanSupplier current) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))) {
            listener = server;
            check();
            server.setSoTimeout(1000);
            Attempt attempt = new Attempt(host, server.getLocalPort(), selected, System.currentTimeMillis());
            launch.accept(attempt.authorizationUrl(hint));
            return new Authorization(attempt, ChatGptBrowser.receive(server, attempt, current, packageName, false));
        } finally { listener = null; }
    }

    Credentials exchange(Attempt attempt, Callback callback) throws Exception {
        step = "code_exchange";
        Map<String, String> values = new LinkedHashMap<>();
        values.put("grant_type", "authorization_code"); values.put("client_id", callback.clientId);
        values.put("code", callback.code); values.put("code_verifier", attempt.verifier);
        values.put("redirect_uri", attempt.redirectUri); values.put("resource", RESOURCE);
        JSONObject tokens = json(ISSUER + "/api/accounts/oauth/token", null, form(values));
        java.util.List<String> scopes = Arrays.asList(tokens.optString("scope").split("\\s+"));
        if (!scopes.contains(DIRECT_SCOPE) || !scopes.contains("resource.invoke")) throw new Failure("plan_permission_required");
        String access = tokens.getString("access_token"); double expires = tokens.getDouble("expires_in");
        if (!"Bearer".equalsIgnoreCase(tokens.optString("token_type")) || access.isEmpty()
                || !Double.isFinite(expires) || expires <= 0 || expires > 604_800) throw new Failure("invalid_response");
        step = "identity_discovery";
        JSONObject configuration = discovery();
        String jwks = configuration.getString("jwks_uri");
        if (!trustedAuthUrl(jwks)) throw new Failure("invalid_identity");
        step = "identity_keys";
        JSONObject keys = json(jwks, null, null);
        step = "identity_validation";
        String subject = validateIdentity(tokens.getString("id_token"), keys, callback.clientId, attempt.nonce, System.currentTimeMillis());
        check();
        return new Credentials(callback.clientId, subject, access, tokens.optString("refresh_token", ""),
            System.currentTimeMillis() + (long) (expires * 1000), tokens.getString("id_token"), attempt.nonce, tokens.getString("scope"));
    }
    static String refreshForm(Credentials previous) throws Exception {
        if (previous.refreshToken.isEmpty() || !validClient(previous.clientId)) throw new Failure("sign_in_required");
        Map<String, String> values = new LinkedHashMap<>();
        values.put("grant_type", "refresh_token"); values.put("client_id", previous.clientId);
        values.put("refresh_token", previous.refreshToken); values.put("resource", RESOURCE);
        return form(values);
    }
    Credentials refresh(Credentials previous) throws Exception {
        step = "refresh";
        JSONObject tokens = json(ISSUER + "/api/accounts/oauth/token", null, refreshForm(previous));
        return rotated(previous, tokens, System.currentTimeMillis());
    }
    static Credentials rotated(Credentials previous, JSONObject tokens, long now) throws Exception {
        String scope = tokens.has("scope") ? tokens.optString("scope", "") : previous.scopes;
        java.util.List<String> granted = Arrays.asList(scope.split("\\s+"));
        if (!granted.contains(DIRECT_SCOPE) || !granted.contains("resource.invoke")) throw new Failure("plan_permission_required");
        double lifetime = tokens.optDouble("expires_in", 0);
        Object access = tokens.opt("access_token");
        Object refresh = tokens.has("refresh_token") ? tokens.opt("refresh_token") : previous.refreshToken;
        if (!"Bearer".equalsIgnoreCase(tokens.optString("token_type")) || !(access instanceof String)
                || ((String) access).trim().isEmpty() || !(refresh instanceof String) || ((String) refresh).trim().isEmpty()
                || !Double.isFinite(lifetime) || lifetime <= 0 || lifetime > 604_800) throw new Failure("invalid_response");
        // Refresh cannot select an identity. Keep the original verified ID token
        // as the reauthorization hint, never trust claims in a new access token.
        return new Credentials(previous.clientId, previous.subject, (String) access, (String) refresh,
            now + (long) (lifetime * 1000), previous.idToken, previous.nonce, scope);
    }
    private JSONObject discovery() throws Exception {
        JSONObject value = json(ISSUER + "/.well-known/openid-configuration", null, null);
        if (!ISSUER.equals(value.optString("issuer"))) throw new Failure("invalid_identity");
        return value;
    }
    JSONArray models(Credentials credentials) throws Exception {
        step = "model_catalog";
        check();
        return json(RESOURCE + "/models", credentials.accessToken, null).getJSONArray("models");
    }
    String generate(Credentials credentials, String model, String prompt) throws Exception {
        step = "sample_response";
        synchronized (diagnostics) {
            java.util.Iterator<String> keys = diagnostics.keys();
            while (keys.hasNext()) { keys.next(); keys.remove(); }
        }
        if (credentials.expiresAt <= System.currentTimeMillis()) throw new Failure("sign_in_required");
        HttpsURLConnection connection = null;
        try {
            connection = open(RESOURCE + "/responses", credentials.accessToken, inferenceBody(model, prompt).toString(), "application/json");
            try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                return responseText(connection.getContentType(), reader,
                    () -> cancelled || Thread.currentThread().isInterrupted(), diagnostics);
            }
        } finally { if (connection != null) connection.disconnect(); active = null; }
    }
    boolean revoke(Credentials credentials) {
        if (credentials.refreshToken.isEmpty()) return false;
        HttpsURLConnection connection = null;
        try {
            String endpoint = discovery().getString("revocation_endpoint");
            if (!trustedAuthUrl(endpoint)) return false;
            Map<String, String> values = new LinkedHashMap<>();
            values.put("token", credentials.refreshToken); values.put("token_type_hint", "refresh_token"); values.put("client_id", credentials.clientId);
            connection = open(endpoint, null, form(values), "application/x-www-form-urlencoded");
            return connection.getResponseCode() == 200;
        } catch (Exception error) { return false; }
        finally { if (connection != null) connection.disconnect(); active = null; }
    }
    static String completedText(Reader input, BooleanSupplier cancelled) throws Exception {
        return completedText(input, cancelled, new JSONObject());
    }
    private static Failure responseFailure(JSONObject event) {
        JSONObject response = event.optJSONObject("response");
        JSONObject error = response == null ? null : response.optJSONObject("error");
        if (error == null) error = event.optJSONObject("error");
        String code = error == null ? event.optString("code") : error.optString("code");
        switch (code) {
            case "subscription_sharing_usage_limit_exceeded": return new Failure("usage_unavailable");
            case "subscription_sharing_usage_unavailable": return new Failure("usage_check_failed");
            case "subscription_sharing_unsupported_capability": return new Failure("unsupported_request");
            case "subscription_sharing_user_not_eligible":
            case "subscription_sharing_route_not_supported": return new Failure("plan_restricted");
            case "rate_limit_exceeded": return new Failure("rate_limited");
            case "model_not_found":
            case "model_not_supported": return new Failure("model_unavailable");
            default: return new Failure("inference_failed");
        }
    }
    static String responseText(String contentType, Reader reader, BooleanSupplier cancelled, JSONObject diagnostics) throws Exception {
        String format = contentType == null ? "" : contentType.split(";", 2)[0].trim().toLowerCase(java.util.Locale.ROOT);
        note(diagnostics, "content_type", format.isEmpty() ? "absent"
            : format.length() <= 80 && format.matches("[a-z0-9!#$&^_.+-]+/[a-z0-9!#$&^_.+-]+") ? format : "unrecognized");
        note(diagnostics, "transport", format.equals("application/json") ? "json" : format.equals("text/event-stream") ? "sse" : "sse_validation");
        if (format.equals("application/json")) {
            StringBuilder json = new StringBuilder(); char[] chunk = new char[4096]; int count;
            while ((count = reader.read(chunk)) != -1) {
                if (cancelled.getAsBoolean()) throw new Failure("cancelled");
                if (json.length() + count > 1_000_000) throw new Failure("invalid_response", "size_limit");
                json.append(chunk, 0, count);
            }
            JSONObject response = new JSONObject(json.toString());
            if ("failed".equals(response.optString("status")) || "incomplete".equals(response.optString("status"))
                    || response.optJSONObject("error") != null) throw responseFailure(response);
            if (!"completed".equals(response.optString("status"))) throw new Failure("invalid_response", "json_not_completed");
            return terminalText(response, "", cancelled, diagnostics);
        }
        if (format.equals("text/html")) throw new Failure("invalid_response", "unexpected_content_type");
        // A MIME header alone does not establish the event format. Validate
        // bounded SSE framing and require response.completed even if the
        // server labels the stream as generic text or omits its MIME type.
        return completedText(reader, cancelled, diagnostics);
    }
    private static String terminalText(JSONObject response, String accumulated, BooleanSupplier cancelled, JSONObject diagnostics) throws Exception {
        if (cancelled.getAsBoolean()) throw new Failure("cancelled");
        String status = response.optString("status");
        note(diagnostics, "terminal_status", status.isEmpty() ? "absent" : status.equals("completed") ? "completed" : "other");
        if (response.has("status") && !status.equals("completed")) throw new Failure("invalid_response", "terminal_status");
        JSONArray output = response.optJSONArray("output");
        note(diagnostics, "completed_output_items", output == null ? 0 : output.length());
        StringBuilder text = new StringBuilder();
        if (output != null) for (int i = 0; i < output.length(); i++) {
            JSONObject item = output.getJSONObject(i);
            if (!"message".equals(item.optString("type"))) continue;
            JSONArray content = item.getJSONArray("content");
            for (int j = 0; j < content.length(); j++) {
                JSONObject part = content.getJSONObject(j);
                if ("output_text".equals(part.optString("type"))) {
                    if (text.length() > 0) text.append('\n'); text.append(part.getString("text"));
                }
            }
        }
        // Some streams provide text in delta/done events and only metadata in
        // the terminal response. Completion is still mandatory for this text.
        String result = text.length() == 0 ? accumulated : text.toString();
        note(diagnostics, "completed_text_characters", result.length());
        if (result.trim().isEmpty()) throw new Failure("invalid_response", "empty_completed_output");
        if (result.length() > 24_000) throw new Failure("invalid_response", "response_too_large");
        if (cancelled.getAsBoolean()) throw new Failure("cancelled");
        return result;
    }
    static String completedText(Reader input, BooleanSupplier cancelled, JSONObject diagnostics) throws Exception {
        // readLine itself can allocate an unbounded line, so enforce limits while reading.
        StringBuilder line = new StringBuilder(), data = new StringBuilder();
        java.util.SortedMap<Integer, java.util.SortedMap<Integer, StringBuilder>> textParts = new java.util.TreeMap<>();
        int textLength = 0;
        int total = 0, character;
        while ((character = input.read()) != -1) {
            if (cancelled.getAsBoolean()) throw new Failure("cancelled");
            if (++total > 2_000_000 || line.length() > 250_000 || data.length() > 250_000) throw new Failure("invalid_response");
            if (character != '\n') { line.append((char) character); continue; }
            String value = line.toString(); line.setLength(0);
            if (value.endsWith("\r")) value = value.substring(0, value.length() - 1);
            if (value.isEmpty()) {
                if (data.length() == 0) continue;
                String payload = data.toString(); data.setLength(0);
                if ("[DONE]".equals(payload)) continue;
                JSONObject event = new JSONObject(payload);
                String type = event.optString("type");
                if (java.util.Arrays.asList("response.output_text.delta", "response.output_text.done", "response.completed", "response.failed", "response.incomplete", "error").contains(type)) note(diagnostics, "last_event", type);
                if (type.equals("response.failed") || type.equals("response.incomplete") || type.equals("error")) {
                    throw responseFailure(event);
                }
                if (type.equals("response.output_text.delta") || type.equals("response.output_text.done")) {
                    int outputIndex = event.optInt("output_index", 0), contentIndex = event.optInt("content_index", 0);
                    if (outputIndex < 0 || outputIndex > 255 || contentIndex < 0 || contentIndex > 255) throw new Failure("invalid_response", "invalid_text_index");
                    java.util.SortedMap<Integer, StringBuilder> parts = textParts.get(outputIndex);
                    if (parts == null) { parts = new java.util.TreeMap<>(); textParts.put(outputIndex, parts); }
                    StringBuilder text = parts.get(contentIndex);
                    if (text == null) { text = new StringBuilder(); parts.put(contentIndex, text); }
                    if (type.equals("response.output_text.done")) { textLength -= text.length(); text.setLength(0); }
                    String addition = event.getString(type.endsWith(".delta") ? "delta" : "text");
                    textLength += addition.length();
                    if (textLength > 24_000) throw new Failure("invalid_response", "response_too_large");
                    text.append(addition); note(diagnostics, "stream_text_characters", textLength);
                    continue;
                }
                if (!type.equals("response.completed")) continue;
                JSONObject response = event.getJSONObject("response");
                StringBuilder accumulated = new StringBuilder();
                for (java.util.SortedMap<Integer, StringBuilder> parts : textParts.values()) for (StringBuilder text : parts.values()) {
                    if (accumulated.length() > 0) accumulated.append('\n'); accumulated.append(text);
                }
                return terminalText(response, accumulated.toString(), cancelled, diagnostics);
            }
            if (value.startsWith("data:")) {
                if (data.length() > 0) data.append('\n');
                String chunk = value.substring(5);
                data.append(chunk.startsWith(" ") ? chunk.substring(1) : chunk);
            }
        }
        throw new Failure(cancelled.getAsBoolean() ? "cancelled" : "interrupted_stream");
    }
}
