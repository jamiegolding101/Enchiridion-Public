package au.equinoxsolstice.enchiridion.dev;

import android.util.Base64;
import java.math.BigInteger;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Native implementation of the documented OSS/local-app protocol. No storage or journal access. */
final class ChatGptPlanProtocol {
    static final String ISSUER = "https://auth.openai.com";
    static final String RESOURCE = "https://api.openai.com/v1";
    static final String DIRECT_SCOPE = "chatgpt.tokens.use.direct";
    static final class Failure extends Exception {
        final String code, detail;
        Failure(String code) { this(code, code); }
        Failure(String code, String detail) { super(code); this.code = code; this.detail = detail; }
    }
    static final class Callback {
        final String code, clientId;
        Callback(String code, String clientId) { this.code = code; this.clientId = clientId; }
    }
    static final class Attempt {
        final String state = random(), nonce = random(), verifier = random();
        final String redirectUri, hostId, clientId;
        final long expiresAt;
        boolean consumed;
        Attempt(String hostId, int port, String clientId, long now) throws Failure {
            if (hostId == null || !hostId.matches("(?i)urn:uuid:[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")) throw new Failure("invalid_host");
            if (port < 1 || port > 65535) throw new Failure("invalid_callback");
            if (clientId != null && !validClient(clientId)) throw new Failure("invalid_client");
            this.hostId = hostId;
            this.clientId = clientId;
            redirectUri = "http://127.0.0.1:" + port + "/auth/callback";
            expiresAt = now + 300_000;
        }
        String authorizationUrl() throws Exception {
            return authorizationUrl("");
        }
        String authorizationUrl(String hint) throws Exception {
            Map<String, String> values = new LinkedHashMap<>();
            values.put("client_id", clientId == null ? "dynamic_agent_client" : clientId);
            if (clientId == null) values.put("agent_name_hint", "Enchiridion");
            else if (hint != null && !hint.isEmpty()) values.put("id_token_hint", hint);
            values.put("ext_agent_host_id", hostId);
            values.put("response_type", "code"); values.put("redirect_uri", redirectUri);
            values.put("scope", "openid profile email offline_access resource.invoke " + DIRECT_SCOPE);
            values.put("resource", RESOURCE); values.put("state", state); values.put("nonce", nonce);
            values.put("code_challenge_method", "S256");
            values.put("code_challenge", base64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))));
            return ISSUER + "/api/accounts/authorize?" + form(values);
        }
        synchronized Callback callback(String returnedUri, long now) throws Failure {
            if (consumed || now >= expiresAt) throw new Failure("expired_attempt");
            try {
                URI returned = new URI(returnedUri), expected = new URI(redirectUri);
                if (!expected.getScheme().equals(returned.getScheme()) || !expected.getRawAuthority().equals(returned.getRawAuthority())
                        || !expected.getRawPath().equals(returned.getRawPath()) || returned.getRawFragment() != null) throw new Failure("invalid_callback");
                Map<String, String> values = query(returned.getRawQuery());
                if (!equal(state, values.get("state"))) throw new Failure("invalid_state");
                consumed = true;
                if (values.containsKey("error")) throw new Failure("authorization_declined");
                String issued = values.containsKey("client_id") ? values.get("client_id") : clientId;
                if (!validClient(issued) || (clientId != null && !clientId.equals(issued))) throw new Failure("invalid_client");
                String code = values.get("code");
                if (code == null || code.isEmpty() || code.length() > 4096) throw new Failure("invalid_code");
                return new Callback(code, issued);
            } catch (Failure error) { throw error; }
            catch (Exception error) { throw new Failure("invalid_callback"); }
        }
    }
    private static String random() {
        byte[] value = new byte[32]; new SecureRandom().nextBytes(value); return base64(value);
    }
    static String base64(byte[] bytes) { return Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING); }
    static byte[] decode(String value) throws Failure {
        if (value == null || !value.matches("[A-Za-z0-9_-]+")) throw new Failure("invalid_identity");
        try { return Base64.decode(value, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING); }
        catch (IllegalArgumentException error) { throw new Failure("invalid_identity"); }
    }
    static boolean equal(String left, String right) {
        return left != null && right != null && MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
    }
    static boolean validClient(String value) {
        return value != null && !value.equals("dynamic_agent_client") && value.matches("[A-Za-z0-9_-]{1,256}");
    }
    static String form(Map<String, String> values) throws Exception {
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, String> pair : values.entrySet()) {
            if (result.length() > 0) result.append('&');
            result.append(URLEncoder.encode(pair.getKey(), "UTF-8")).append('=')
                .append(URLEncoder.encode(pair.getValue(), "UTF-8"));
        }
        return result.toString();
    }
    private static Map<String, String> query(String raw) throws Exception {
        if (raw == null || raw.length() > 16_384) throw new Failure("invalid_callback");
        Map<String, String> values = new LinkedHashMap<>();
        for (String part : raw.split("&")) {
            String[] pair = part.split("=", 2);
            String key = URLDecoder.decode(pair[0], "UTF-8");
            if (values.containsKey(key)) throw new Failure("invalid_callback");
            values.put(key, pair.length == 2 ? URLDecoder.decode(pair[1], "UTF-8") : "");
        }
        return values;
    }
    static boolean trustedAuthUrl(String url) {
        try {
            URI value = new URI(url);
            return "https".equals(value.getScheme()) && "auth.openai.com".equals(value.getRawAuthority()) && value.getRawFragment() == null;
        } catch (Exception error) { return false; }
    }
    private static double numeric(JSONObject claims, String key) {
        Object value = claims.opt(key);
        return value instanceof Number ? ((Number) value).doubleValue() : Double.NaN;
    }
    static String validateIdentity(String token, JSONObject jwks, String clientId, String nonce, long now) throws Failure {
        try {
            if (token == null || token.length() > 32_768) throw new Failure("invalid_identity");
            String[] parts = token.split("\\.", -1);
            if (parts.length != 3) throw new Failure("invalid_identity");
            JSONObject header = new JSONObject(new String(decode(parts[0]), StandardCharsets.UTF_8));
            if (!"RS256".equals(header.optString("alg")) || header.has("crit")) throw new Failure("invalid_identity");
            String kid = header.getString("kid");
            JSONArray keys = jwks.getJSONArray("keys");
            JSONObject selected = null;
            for (int i = 0; i < keys.length(); i++) {
                JSONObject key = keys.getJSONObject(i);
                if (!kid.equals(key.optString("kid")) || !"RSA".equals(key.optString("kty"))) continue;
                if (key.has("use") && !"sig".equals(key.optString("use"))) continue;
                if (key.has("alg") && !"RS256".equals(key.optString("alg"))) continue;
                if (key.has("key_ops")) {
                    JSONArray operations = key.getJSONArray("key_ops"); boolean verifies = false;
                    for (int j = 0; j < operations.length(); j++) verifies |= "verify".equals(operations.getString(j));
                    if (!verifies) continue;
                }
                if (selected != null) throw new Failure("invalid_identity");
                selected = key;
            }
            if (selected == null) throw new Failure("invalid_identity");
            BigInteger modulus = new BigInteger(1, decode(selected.getString("n")));
            BigInteger exponent = new BigInteger(1, decode(selected.getString("e")));
            if (modulus.bitLength() < 2048 || modulus.bitLength() > 8192 || exponent.bitLength() > 32 || !exponent.testBit(0)
                    || exponent.compareTo(BigInteger.valueOf(3)) < 0) throw new Failure("invalid_identity");
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus, exponent)));
            signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!signature.verify(decode(parts[2]))) throw new Failure("invalid_identity");
            JSONObject claims = new JSONObject(new String(decode(parts[1]), StandardCharsets.UTF_8));
            Object audience = claims.opt("aud");
            boolean matches = clientId.equals(audience); int count = 1;
            if (audience instanceof JSONArray) {
                JSONArray values = (JSONArray) audience; count = values.length(); matches = false;
                for (int i = 0; i < count; i++) matches |= clientId.equals(values.get(i));
            }
            double seconds = now / 1000.0, expires = numeric(claims, "exp"), issued = numeric(claims, "iat"), notBefore = numeric(claims, "nbf");
            String subject = claims.getString("sub");
            if (!ISSUER.equals(claims.optString("iss")) || !matches || subject.isEmpty()
                    || ((count > 1 || claims.has("azp")) && !clientId.equals(claims.optString("azp")))
                    || !Double.isFinite(expires) || expires <= seconds || !Double.isFinite(issued) || issued > seconds + 60
                    || (claims.has("nbf") && (!Double.isFinite(notBefore) || notBefore > seconds + 60))
                    || !equal(nonce, claims.getString("nonce"))) throw new Failure("invalid_identity");
            return subject;
        } catch (Exception error) { throw new Failure("invalid_identity"); }
    }
    static JSONObject inferenceBody(String model, String input) throws Exception {
        if (model == null || model.isEmpty() || input == null || input.trim().isEmpty() || input.length() > 48_000) throw new Failure("invalid_selection");
        return new JSONObject().put("model", model).put("store", false).put("stream", true)
            .put("input", new JSONArray().put(new JSONObject().put("role", "user").put("content", input)));
    }
}
