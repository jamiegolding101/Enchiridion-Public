package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.ChatGptPlanProtocol.Failure;

/** App-private credential vault. Never reads journal storage or opens a network connection. */
final class ChatGptAccountStore {
    // The app has a single process. Share a lock across store instances so a
    // sign-out or account switch invalidates every outstanding save revision.
    private static final Object LOCK = new Object();
    private final SharedPreferences preferences;
    private final String alias, packageName;

    ChatGptAccountStore(Context context) throws Failure { this(context, "chatgpt-accounts"); }
    ChatGptAccountStore(Context context, String name) throws Failure {
        packageName = context.getPackageName();
        if (!name.equals("chatgpt-accounts") && !(name.startsWith("qa-") && packageName.equals("au.equinoxsolstice.enchiridion.qacheck")))
            throw new Failure("invalid_credential_store");
        preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE);
        alias = packageName + "." + name + ".aes.v1";
        synchronized (LOCK) {
            if (!preferences.contains("host") && !preferences.edit().putString("host", "urn:uuid:" + UUID.randomUUID()).commit())
                throw unavailable();
        }
    }
    String hostId() { synchronized (LOCK) { return preferences.getString("host", ""); } }
    long revision() { synchronized (LOCK) { return preferences.getLong("revision", 0); } }
    String activeId() { synchronized (LOCK) { return preferences.getString("active", ""); } }
    boolean connected(String id) { synchronized (LOCK) { return preferences.contains("tokens/" + id); } }
    String pendingClient() { synchronized (LOCK) { return preferences.getString("pending", null); } }
    void rememberClient(String client, long expected) throws Failure {
        synchronized (LOCK) {
            current(expected);
            if (!ChatGptPlanProtocol.validClient(client) || !preferences.edit().putString("pending", client).commit()) throw unavailable();
        }
    }
    JSONArray registrations() throws Failure {
        synchronized (LOCK) {
            try { return new JSONArray(preferences.getString("registrations", "[]")); }
            catch (Exception error) { throw unavailable(); }
        }
    }
    private static Failure unavailable() { return new Failure("credential_storage_unavailable"); }
    private void current(long expected) throws Failure {
        if (revision() != expected) throw new Failure("cancelled");
    }
    static String registrationId(String client, String subject) throws Failure {
        try {
            if (client == null || subject == null || client.isEmpty() || subject.isEmpty()) throw unavailable();
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((client + "\0" + subject).getBytes(StandardCharsets.UTF_8));
            StringBuilder value = new StringBuilder();
            for (byte b : digest) value.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            return value.toString();
        } catch (Exception error) { throw unavailable(); }
    }
    private JSONObject registration(String id) throws Failure {
        JSONArray values = registrations();
        for (int i = 0; i < values.length(); i++) {
            JSONObject value = values.optJSONObject(i);
            if (value == null) throw unavailable();
            if (id.equals(value.optString("id"))) return value;
        }
        throw new Failure("sign_in_required");
    }
    private SecretKey key(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (store.containsAlias(alias)) return (SecretKey) store.getKey(alias, null);
        if (!create) throw unavailable();
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
    private byte[] aad(String id) { return (packageName + "\0chatgpt-account-v1\0" + id).getBytes(StandardCharsets.UTF_8); }
    private static String encode(byte[] value) { return Base64.encodeToString(value, Base64.NO_WRAP); }
    private String seal(String id, ChatGptPlanClient.Credentials account) throws Exception {
        JSONObject plaintext = new JSONObject().put("client", account.clientId).put("subject", account.subject)
            .put("access", account.accessToken).put("refresh", account.refreshToken).put("expires", account.expiresAt)
            .put("identity", account.idToken).put("nonce", account.nonce).put("scope", account.scopes);
        if (plaintext.toString().length() > 128_000 || account.accessToken.isEmpty() || account.expiresAt <= 0) throw unavailable();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key(true)); cipher.updateAAD(aad(id));
        return new JSONObject().put("version", 1).put("iv", encode(cipher.getIV()))
            .put("ciphertext", encode(cipher.doFinal(plaintext.toString().getBytes(StandardCharsets.UTF_8)))).toString();
    }
    ChatGptPlanClient.Credentials load(String id) throws Failure {
        synchronized (LOCK) {
            JSONObject metadata = registration(id);
            String saved = preferences.getString("tokens/" + id, null);
            if (saved == null) throw new Failure("sign_in_required");
            try {
                if (saved.length() > 200_000) throw unavailable();
                JSONObject envelope = new JSONObject(saved);
                if (envelope.getInt("version") != 1) throw unavailable();
                byte[] iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP);
                if (iv.length != 12) throw unavailable();
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, iv)); cipher.updateAAD(aad(id));
                JSONObject value = new JSONObject(new String(cipher.doFinal(Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)), StandardCharsets.UTF_8));
                String client = value.getString("client"), subject = value.getString("subject"), access = value.getString("access");
                long expires = value.getLong("expires");
                if (!client.equals(metadata.getString("client")) || !subject.equals(metadata.getString("subject"))
                    || !id.equals(registrationId(client, subject)) || access.isEmpty() || expires <= 0) throw unavailable();
                return new ChatGptPlanClient.Credentials(client, subject, access, value.getString("refresh"), expires,
                    value.optString("identity"), value.optString("nonce"), value.getString("scope"));
            } catch (Exception error) { throw unavailable(); }
        }
    }
    String save(ChatGptPlanClient.Credentials account, String label, long expectedRevision) throws Failure {
        synchronized (LOCK) {
            current(expectedRevision);
            try {
                String id = registrationId(account.clientId, account.subject);
                JSONArray values = registrations(); boolean found = false;
                for (int i = 0; i < values.length(); i++) {
                    JSONObject value = values.getJSONObject(i);
                    if (id.equals(value.getString("id"))) { found = true; break; }
                }
                if (!found) {
                    String visible = label == null ? "" : label.trim();
                    if (visible.isEmpty() || visible.length() > 80) visible = "ChatGPT account " + (values.length() + 1);
                    values.put(new JSONObject().put("id", id).put("client", account.clientId).put("subject", account.subject).put("label", visible));
                }
                SharedPreferences.Editor edit = preferences.edit();
                if (account.clientId.equals(pendingClient())) edit.remove("pending");
                if (!edit.putString("tokens/" + id, seal(id, account)).putString("registrations", values.toString())
                    .putString("active", id).putLong("revision", expectedRevision + 1).commit()) throw unavailable();
                return id;
            } catch (Failure error) { throw error; }
            catch (Exception error) { throw unavailable(); }
        }
    }
    void replace(String id, ChatGptPlanClient.Credentials account, long expectedRevision) throws Failure {
        synchronized (LOCK) {
            current(expectedRevision); registration(id);
            try {
                if (!id.equals(registrationId(account.clientId, account.subject))) throw new Failure("different_account");
                if (!preferences.contains("tokens/" + id)) throw new Failure("sign_in_required");
                if (!preferences.edit().putString("tokens/" + id, seal(id, account)).putLong("revision", expectedRevision + 1).commit()) throw unavailable();
            } catch (Failure error) { throw error; }
            catch (Exception error) { throw unavailable(); }
        }
    }
    void activate(String id) throws Failure {
        synchronized (LOCK) {
            load(id);
            if (!preferences.edit().putString("active", id).putLong("revision", revision() + 1).commit()) throw unavailable();
        }
    }
    void clear(String id) throws Failure {
        synchronized (LOCK) {
            registration(id);
            SharedPreferences.Editor edit = preferences.edit().remove("tokens/" + id).putLong("revision", revision() + 1);
            if (id.equals(activeId())) edit.remove("active");
            if (!edit.commit()) throw unavailable();
        }
    }
    void clearAllCredentials() throws Failure {
        synchronized (LOCK) {
            SharedPreferences.Editor edit = preferences.edit().remove("active").putLong("revision", revision() + 1);
            for (String key : preferences.getAll().keySet()) if (key.startsWith("tokens/")) edit.remove(key);
            if (!edit.commit()) throw unavailable();
        }
    }
}
