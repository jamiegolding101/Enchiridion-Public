package au.equinoxsolstice.enchiridion.dev;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.ChatGptPlanProtocol.*;
import static au.equinoxsolstice.enchiridion.dev.ChatGptPlanClient.Credentials;

/** One explicit user action at a time. Never reads a journal or chooses a prompt. */
final class JournalChatGpt {
    // Serializing across activity recreation also protects rotating refresh tokens.
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final ExecutorService REVOCATIONS = Executors.newSingleThreadExecutor();
    private final JournalActivity activity;
    private final SharedPreferences consent;
    final ChatGptAccountStore store;
    private final Supplier<ChatGptPlanClient> factory;
    private volatile ChatGptPlanClient running;
    private boolean foreground;
    private volatile int generation;

    JournalChatGpt(JournalActivity activity, SharedPreferences consent, Supplier<ChatGptPlanClient> factory) throws Failure {
        this.activity = activity;
        this.consent = consent;
        store = new ChatGptAccountStore(activity);
        this.factory = factory;
    }

    synchronized void foreground(boolean value) { foreground = value; notifyAll(); }
    synchronized void cancel() {
        ++generation;
        if (running != null) running.cancel();
        running = null;
        notifyAll();
    }
    private boolean current(int version) {
        return generation == version && consent.getBoolean("enabled", false);
    }
    private void requireCurrent(int version) throws Failure {
        if (!current(version)) throw new Failure("cancelled");
    }
    private void deliver(int version, Runnable action) {
        activity.runOnUiThread(() -> {
            if (current(version) && !activity.isFinishing() && !activity.isDestroyed()) action.run();
        });
    }
    private interface Task<T> { T run(int version, ChatGptPlanClient client) throws Exception; }
    private <T> void start(Task<T> task, Consumer<T> success, Consumer<String> failure) {
        cancel();
        if (!consent.getBoolean("enabled", false)) return;
        int version = generation;
        ChatGptPlanClient client = factory.get();
        running = client;
        WORK.execute(() -> {
            try {
                requireCurrent(version);
                T result = task.run(version, client);
                deliver(version, () -> success.accept(result));
            } catch (Exception error) {
                String code = error instanceof Failure ? ((Failure) error).code : "network";
                deliver(version, () -> failure.accept(code));
            }
        });
    }
    String supportReference() { return running == null ? "" : running.reference(); }
    static String explain(String code) {
        switch (code) {
            case "plan_restricted": return "ChatGPT restricted plan access for this request. Check the selected account or ask the beta organiser about access. You can keep journaling offline.";
            case "unsupported_request": return "ChatGPT doesn’t support this request. Tell the beta organiser before trying again.";
            case "rate_limited": return "ChatGPT is limiting requests. Wait before trying again. You can keep journaling offline.";
            case "usage_check_failed": return "ChatGPT couldn’t check your allowance. Stay signed in and try later.";
            case "preview_expired": return "This preview has expired. Close it and review a fresh preview before sending.";
            case "usage_unavailable": return "ChatGPT reported a usage limit. Check the account above and the limit for Enchiridion in Manage usage. Your general allowance can reset separately.";
            case "expired_attempt": return "Sign-in timed out. Please start again.";
            case "authorization_declined": return "Sign-in was declined. You can keep journaling offline.";
            case "different_account": return "That sign-in belongs to a different account. Choose the matching account or add another.";
            case "sign_in_required":
            case "plan_permission_required": return "Sign in again and allow ChatGPT plan usage to continue.";
            case "credential_storage_unavailable": return "This phone couldn’t open or save the connection. Sign out and reconnect.";
            case "no_models": return "No supported models were listed for this account.";
            case "part_too_large": return "One section returned too much text. No partial summary was saved. Try a smaller range.";
            case "interrupted_stream": return "The reply stopped early. No partial reply was saved. Check your connection before retrying.";
            case "network": return "ChatGPT couldn’t connect. Journaling still works offline. Check your connection and retry when ready.";
            case "invalid_response": return "Enchiridion couldn’t read a complete reply from ChatGPT.";
            case "inference_failed": return "ChatGPT stopped before completing the reply. Check your model and usage before retrying.";
            case "model_unavailable": return "ChatGPT can’t use this model. Choose another listed model before sending again.";
            case "provider_error": return "ChatGPT is unavailable. Keep writing offline and try later.";
            case "invalid_identity": return "The account could not be verified. Please sign in again.";
            default: return "ChatGPT couldn’t finish the request. Please try again.";
        }
    }

    void connect(JSONObject registration, Runnable received, Consumer<String> success, Consumer<String> failure) {
        start((version, client) -> {
            long revision = store.revision();
            String selected = registration == null ? store.pendingClient() : registration.getString("client");
            String id = registration == null ? "" : registration.getString("id");
            String hint = store.connected(id) ? store.load(id).idToken : "";
            ChatGptPlanClient.Authorization auth = client.authorize(store.hostId(), selected, hint, activity.getPackageName(),
                url -> deliver(version, () -> {
                    try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)); }
                    catch (Exception error) { cancel(); failure.accept("Open a browser on this phone to sign in."); }
                }), () -> current(version));
            Attempt attempt = auth.attempt;
            Callback callback = auth.callback;
            if (registration == null) store.rememberClient(callback.clientId, revision);
            synchronized (this) {
                while (!foreground && current(version) && System.currentTimeMillis() < attempt.expiresAt) wait(500);
                requireCurrent(version);
                if (!foreground || System.currentTimeMillis() >= attempt.expiresAt) throw new Failure("expired_attempt");
            }
            deliver(version, received);
            Credentials account = client.exchange(attempt, callback);
            try {
                if (registration != null && !registration.getString("subject").equals(account.subject))
                    throw new Failure("different_account");
                String label = "Account " + (store.registrations().length() + 1);
                synchronized (this) {
                    requireCurrent(version);
                    return store.save(account, label, revision);
                }
            } catch (Exception error) {
                REVOCATIONS.execute(() -> factory.get().revoke(account));
                throw error;
            }
        }, success, code -> failure.accept(explain(code)));
    }

    // Show the verified account address only while connected. Never copy it
    // from the encrypted credential into the persistent registration label.
    String displayName(JSONObject entry) {
        String label = entry.optString("label");
        String id = entry.optString("id");
        if (!store.connected(id)) return label;
        try {
            String identity = store.load(id).idToken;
            if (identity.isEmpty()) return label;
            JSONObject claims = new JSONObject(new String(decode(identity.split("\\.")[1]), StandardCharsets.UTF_8));
            String email = claims.optString("email", "");
            if (email.length() < 60 && email.matches("[^\\s@]+@[^\\s@]+")) return label + " · " + email;
        } catch (Exception ignored) { /* The account can still be disconnected. */ }
        return label;
    }

    private Credentials active(String id, int version) throws Exception {
        requireCurrent(version);
        long revision = store.revision();
        if (id.isEmpty() || !id.equals(store.activeId())) throw new Failure("sign_in_required");
        Credentials account = store.load(id);
        if (account.expiresAt <= System.currentTimeMillis() + 90_000) {
            // Finish one rotating exchange even if the preview closes. Never
            // let the replacement recreate a signed-out account.
            Credentials replacement = factory.get().refresh(account);
            try { store.replace(id, replacement, revision); }
            catch (Exception error) {
                REVOCATIONS.execute(() -> factory.get().revoke(replacement));
                throw error;
            }
            account = replacement;
        }
        requireCurrent(version);
        if (!id.equals(store.activeId())) throw new Failure("cancelled");
        return account;
    }
    static final class Choices {
        final String id;
        final List<String> names = new ArrayList<>(), slugs = new ArrayList<>();
        Choices(String id, JSONArray values) throws Exception {
            this.id = id;
            for (int i = 0; i < values.length(); i++) {
                JSONObject model = values.getJSONObject(i);
                String slug = model.optString("slug", "");
                if ("list".equals(model.optString("visibility")) && !slug.isEmpty() && !slugs.contains(slug)) {
                    slugs.add(slug); names.add(model.optString("display_name", slug));
                }
            }
            if (slugs.isEmpty()) throw new Failure("no_models");
        }
    }
    void models(String id, Consumer<Choices> success, Consumer<String> failure) {
        start((version, client) -> new Choices(id, client.models(active(id, version))), success, failure);
    }
    void generate(Choices choices, int index, AiSummarySource.Preview preview, long deadline, Consumer<Integer> progress, Consumer<String> success, Consumer<String> failure) {
        start((version, client) -> {
            // Each Send owns one worker generation. Never persist or renew its deadline.
            client.authorizeWrite = () -> current(version) && choices.id.equals(store.activeId())
                && activity.elapsed.getAsLong() < deadline;
            String response = preview.requests.run((part, number) -> {
                client.requirePermission();
                Credentials account = active(choices.id, version);
                deliver(version, () -> progress.accept(number));
                client.requirePermission();
                String answer = client.generate(account, choices.slugs.get(index), part);
                // A response can arrive after the approval window has closed.
                client.requirePermission();
                return answer;
            });
            requireCurrent(version);
            if (!choices.id.equals(store.activeId())) throw new Failure("cancelled");
            return response;
        }, success, failure);
    }
    // Clear local access synchronously so a queued task cannot regain it on restart.
    void disconnect(String id, Consumer<String> report) throws Failure {
        cancel();
        List<Credentials> revoked = new ArrayList<>();
        boolean missing = false;
        try {
            JSONArray values = store.registrations();
            for (int i = 0; i < values.length(); i++) {
                String key = values.getJSONObject(i).getString("id");
                if ((id == null || id.equals(key)) && store.connected(key)) {
                    try { revoked.add(store.load(key)); } catch (Failure error) { missing = true; }
                }
            }
        } catch (Exception error) { missing = true; }
        if (id == null) store.clearAllCredentials(); else store.clear(id);
        boolean uncertain = missing;
        if (!uncertain && revoked.isEmpty()) return;
        REVOCATIONS.execute(() -> {
            boolean confirmed = !uncertain;
            for (Credentials account : revoked) {
                boolean ended = factory.get().revoke(account);
                if (!ended) {
                    try { Thread.sleep(1000); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                    ended = factory.get().revoke(account);
                }
                confirmed &= ended;
            }
            String result = confirmed ? "Signed out of ChatGPT." :
                "Signed out locally. Remote sign-out couldn’t be confirmed. Disconnect Enchiridion in ChatGPT Settings.";
            activity.runOnUiThread(() -> {
                if (!activity.isDestroyed() && !activity.isFinishing()) report.accept(result);
            });
        });
    }
}
