package au.equinoxsolstice.enchiridion.dev;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.ChatGptPlanProtocol.*;

/** Bounded HTTPS transport. The caller owns consent and platform credential storage. */
final class ChatGptPlanClient {
    static final class Credentials {
        final String clientId, subject, accessToken, refreshToken;
        final long expiresAt;
        Credentials(String client, String subject, String access, String refresh, long expires) {
            clientId = client; this.subject = subject; accessToken = access; refreshToken = refresh; expiresAt = expires;
        }
    }
    private volatile boolean cancelled;
    private volatile HttpsURLConnection active;

    void cancel() { cancelled = true; HttpsURLConnection connection = active; if (connection != null) connection.disconnect(); }
    private void check() throws Failure { if (cancelled || Thread.currentThread().isInterrupted()) throw new Failure("cancelled"); }

    private HttpsURLConnection open(String address, String token, String body, String contentType) throws Exception {
        check();
        URL url = new URL(address);
        if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null || url.getRef() != null
                || url.getPort() != -1 || !("auth.openai.com".equals(url.getHost()) || "api.openai.com".equals(url.getHost()))) throw new Failure("invalid_endpoint");
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        active = connection;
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
            try (java.io.OutputStream output = connection.getOutputStream()) { output.write(bytes); }
        }
        check();
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) {
            connection.disconnect(); active = null;
            throw new Failure(status == 401 ? "sign_in_required" : status == 429 ? "usage_unavailable" : "provider_error");
        }
        return connection;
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
    Credentials exchange(Attempt attempt, Callback callback) throws Exception {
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
        JSONObject configuration = discovery();
        String jwks = configuration.getString("jwks_uri");
        if (!trustedAuthUrl(jwks)) throw new Failure("invalid_identity");
        String subject = validateIdentity(tokens.getString("id_token"), json(jwks, null, null), callback.clientId, attempt.nonce, System.currentTimeMillis());
        check();
        return new Credentials(callback.clientId, subject, access, tokens.optString("refresh_token", ""),
            System.currentTimeMillis() + (long) (expires * 1000));
    }
    private JSONObject discovery() throws Exception {
        JSONObject value = json(ISSUER + "/.well-known/openid-configuration", null, null);
        if (!ISSUER.equals(value.optString("issuer"))) throw new Failure("invalid_identity");
        return value;
    }
    JSONArray models(Credentials credentials) throws Exception {
        check();
        return json(RESOURCE + "/models", credentials.accessToken, null).getJSONArray("models");
    }
    String generate(Credentials credentials, String model, String prompt) throws Exception {
        if (credentials.expiresAt <= System.currentTimeMillis()) throw new Failure("sign_in_required");
        HttpsURLConnection connection = null;
        try {
            connection = open(RESOURCE + "/responses", credentials.accessToken, inferenceBody(model, prompt).toString(), "application/json");
            if (connection.getContentType() == null || !connection.getContentType().startsWith("text/event-stream")) throw new Failure("invalid_response");
            try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                return completedText(reader, () -> cancelled || Thread.currentThread().isInterrupted());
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
        // readLine itself can allocate an unbounded line, so enforce limits while reading.
        StringBuilder line = new StringBuilder(), data = new StringBuilder();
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
                if (type.equals("response.failed") || type.equals("response.incomplete") || type.equals("error")) {
                    JSONObject response = event.optJSONObject("response"), error = response == null ? null : response.optJSONObject("error");
                    String code = error == null ? event.optString("code") : error.optString("code");
                    throw new Failure(code.equals("subscription_sharing_usage_limit_exceeded") || code.equals("subscription_sharing_usage_unavailable")
                        ? "usage_unavailable" : "inference_failed");
                }
                if (!type.equals("response.completed")) continue;
                JSONObject response = event.getJSONObject("response");
                if (!"completed".equals(response.optString("status"))) throw new Failure("invalid_response");
                JSONArray output = response.getJSONArray("output"); StringBuilder text = new StringBuilder();
                for (int i = 0; i < output.length(); i++) {
                    JSONObject item = output.getJSONObject(i);
                    if (!"message".equals(item.optString("type"))) continue;
                    JSONArray content = item.getJSONArray("content");
                    for (int j = 0; j < content.length(); j++) {
                        JSONObject part = content.getJSONObject(j);
                        if ("output_text".equals(part.optString("type"))) {
                            if (text.length() > 0) text.append('\n');
                            text.append(part.getString("text"));
                        }
                    }
                }
                if (cancelled.getAsBoolean()) throw new Failure("cancelled");
                if (text.toString().trim().isEmpty() || text.length() > 24_000) throw new Failure("invalid_response");
                return text.toString();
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
