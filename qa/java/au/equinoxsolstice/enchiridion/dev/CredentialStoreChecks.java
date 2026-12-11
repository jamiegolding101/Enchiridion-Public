package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import java.security.KeyStore;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.ChatGptPlanProtocol.Failure;

/** Synthetic vault checks. Uses a dedicated QA namespace, never journal or real account preferences. */
public final class CredentialStoreChecks extends Instrumentation {
    private static final String NAME = "qa-synthetic-credential-store";
    private int checks;
    private String phase;
    private interface Checked { void run() throws Exception; }
    private void expect(boolean value, String name) {
        if (!value) throw new AssertionError("Credential vault: " + name);
        checks++;
    }
    private void rejects(Checked action, String code) throws Exception {
        try { action.run(); throw new AssertionError("Expected " + code); }
        catch (Failure error) { expect(error.code.equals(code), code); }
    }
    private ChatGptPlanClient.Credentials account(String client, String subject, String suffix) {
        return new ChatGptPlanClient.Credentials(client, subject, "synthetic-access-" + suffix,
            "synthetic-refresh-" + suffix, System.currentTimeMillis() + 3_600_000, "synthetic-identity-" + suffix, "synthetic-nonce-" + suffix);
    }
    private void cleanup(Context context) throws Exception {
        if (!context.getPackageName().equals("au.equinoxsolstice.enchiridion.qacheck")) throw new AssertionError("Unexpected package");
        if (!context.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().clear().commit()) throw new AssertionError("Synthetic cleanup failed");
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore"); keys.load(null);
        keys.deleteEntry(context.getPackageName() + "." + NAME + ".aes.v1");
    }
    @Override public void onCreate(Bundle args) { super.onCreate(args); phase = args == null ? "all" : args.getString("phase", "all"); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle(); Context context = getTargetContext();
        try {
            if (!context.getPackageName().equals("au.equinoxsolstice.enchiridion.qacheck")) throw new AssertionError("Unexpected package");
            if (phase.equals("prepare")) {
                cleanup(context);
                ChatGptAccountStore store = new ChatGptAccountStore(context, NAME);
                store.save(account("oaiapp_synthetic", "synthetic-subject", "restart"), "Synthetic account", store.revision());
                result.putString("checks", "Prepared synthetic encrypted credential for a separate-process restart check");
            } else if (phase.equals("verify")) {
                ChatGptAccountStore store = new ChatGptAccountStore(context, NAME);
                expect(store.load(store.activeId()).accessToken.equals("synthetic-access-restart"), "credentials survive separate-process restart");
                result.putString("checks", "Passed " + checks + " separate-process vault restart check");
                cleanup(context);
            } else {
                cleanup(context);
                check(context);
                result.putString("checks", "Passed " + checks + " synthetic Android Keystore vault checks");
                cleanup(context);
            }
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            try { cleanup(context); } catch (Exception ignored) {}
            // All values in this instrumentation are synthetic. Failure output
            // contains assertions and classes, never a real account credential.
            result.putString("failure", android.util.Log.getStackTraceString(error)); finish(Activity.RESULT_CANCELED, result);
        }
    }
    private void check(Context context) throws Exception {
        ChatGptAccountStore store = new ChatGptAccountStore(context, NAME);
        SharedPreferences raw = context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        String host = store.hostId();
        expect(host.startsWith("urn:uuid:") && host.equals(new ChatGptAccountStore(context, NAME).hostId()), "stable opaque host");
        expect((context.getApplicationInfo().flags & ApplicationInfo.FLAG_ALLOW_BACKUP) == 0, "app backup disabled");
        ChatGptPlanClient.Credentials first = account("oaiapp_synthetic", "synthetic-subject", "first");
        String id = store.save(first, "Synthetic account 1", store.revision());
        expect(store.activeId().equals(id), "successful save activates exact registration");
        String serialized = raw.getAll().toString();
        expect(!serialized.contains(first.accessToken) && !serialized.contains(first.refreshToken)
            && !serialized.contains(first.idToken) && !serialized.contains(first.nonce), "tokens never stored in plaintext preferences");
        ChatGptPlanClient.Credentials loaded = new ChatGptAccountStore(context, NAME).load(id);
        expect(loaded.accessToken.equals(first.accessToken) && loaded.refreshToken.equals(first.refreshToken)
            && loaded.idToken.equals(first.idToken) && loaded.nonce.equals(first.nonce) && loaded.expiresAt == first.expiresAt, "encrypted record round trip");
        String envelope = raw.getString("tokens/" + id, "");
        store.replace(id, first, store.revision());
        expect(!envelope.equals(raw.getString("tokens/" + id, "")), "fresh randomized encryption for every write");
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore"); keys.load(null);
        expect(keys.getKey(context.getPackageName() + "." + NAME + ".aes.v1", null).getEncoded() == null, "keystore key is non-exportable");
        ChatGptPlanClient.Credentials second = account("oaiapp_other", first.subject, "second");
        String other = store.save(second, "Synthetic account 2", store.revision());
        expect(!id.equals(other) && store.registrations().length() == 2, "same subject different client remains separate");
        expect(store.load(id).accessToken.equals(first.accessToken) && store.load(other).accessToken.equals(second.accessToken), "registration credential isolation");
        expect(!id.equals(ChatGptAccountStore.registrationId(first.clientId, "synthetic-other-subject")), "subject participates in identity binding");
        long stale = store.revision(); store.activate(id);
        rejects(() -> store.replace(id, first, stale), "cancelled");
        rejects(() -> store.replace(id, second, store.revision()), "different_account");
        String original = raw.getString("tokens/" + other, "");
        raw.edit().putString("tokens/" + other, raw.getString("tokens/" + id, "")).commit();
        rejects(() -> store.load(other), "credential_storage_unavailable");
        raw.edit().putString("tokens/" + other, original).commit();
        JSONObject corrupt = new JSONObject(original);
        String ciphertext = corrupt.getString("ciphertext");
        corrupt.put("ciphertext", (ciphertext.startsWith("A") ? "B" : "A") + ciphertext.substring(1));
        raw.edit().putString("tokens/" + other, corrupt.toString()).commit();
        rejects(() -> store.load(other), "credential_storage_unavailable");
        raw.edit().putString("tokens/" + other, original).commit();
        long beforeClear = store.revision();
        store.clear(id);
        rejects(() -> store.save(first, "Synthetic account 1", beforeClear), "cancelled");
        rejects(() -> store.load(id), "sign_in_required");
        expect(store.activeId().isEmpty() && store.registrations().length() == 2 && store.hostId().equals(host), "sign-out retains client mappings and host");
        expect(store.load(other).accessToken.equals(second.accessToken), "sign-out preserves another registration");
        store.clearAllCredentials();
        rejects(() -> store.load(other), "sign_in_required");
        expect(store.registrations().length() == 2 && store.hostId().equals(host), "withdrawal retains non-token registrations");
    }
}
