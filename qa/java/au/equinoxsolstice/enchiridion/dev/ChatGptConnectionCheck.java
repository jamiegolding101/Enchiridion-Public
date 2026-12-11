package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.*;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.ChatGptPlanProtocol.*;

/** QA-only route check. No JournalData, journal permissions, saved tokens or API key. */
public final class ChatGptConnectionCheck extends Activity {
    private static final String SAMPLE = "Reply with exactly: Enchiridion connection check passed.";
    private final ExecutorService worker = Executors.newCachedThreadPool();
    private volatile int generation;
    private volatile ServerSocket listener;
    private volatile ChatGptPlanClient client;
    private volatile ChatGptPlanClient.Credentials credentials;
    private final Object foregroundLock = new Object();
    private volatile boolean foreground;
    private SharedPreferences registration;
    private SharedPreferences result;
    private TextView status;
    private Button connect, send, cancel;
    private Spinner models;
    private final List<String> modelIds = new ArrayList<>();

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (!getPackageName().equals("au.equinoxsolstice.enchiridion.qacheck")) { finish(); return; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        registration = getSharedPreferences("connection-check-registration", MODE_PRIVATE);
        result = getSharedPreferences("connection-check-result", MODE_PRIVATE);
        result.edit().clear().putString("state", "ready").commit();
        if (!registration.contains("host")) registration.edit().putString("host", "urn:uuid:" + UUID.randomUUID()).commit();
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(0xffedf6ee);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density); content.setPadding(padding, padding, padding, padding);
        scroll.addView(content); setContentView(scroll);
        text(content, "ChatGPT connection check", 24);
        text(content, "This separate test never opens your Enchiridion journal. Sign in with your own ChatGPT account, choose a model and send one fixed sample message using your existing plan allowance. No paid API fallback is available.", 17);
        text(content, "Sample message: " + SAMPLE, 16);
        text(content, "Tokens stay in memory for this check. Afterwards the app attempts to end the renewable session. The provider's consent screen controls the access you grant.", 15);
        status = text(content, "Ready. Tap Continue with ChatGPT when you want to test sign-in.", 16);
        GradientDrawable card = new GradientDrawable(); card.setColor(0xffffffff); card.setCornerRadius(padding);
        status.setBackground(card); status.setPadding(padding, padding, padding, padding);
        connect = button(content, "Continue with ChatGPT", this::connect);
        models = new Spinner(this); content.addView(models); models.setEnabled(false);
        send = button(content, "Send connection check", this::generate); send.setEnabled(false);
        cancel = button(content, "Cancel and clear connection", () -> clear(true));
        GradientDrawable secondary = new GradientDrawable(); secondary.setColor(0xffedf6ee); secondary.setCornerRadius(padding);
        secondary.setStroke(2, 0xff19634f); cancel.setBackground(secondary); cancel.setBackgroundTintList(null); cancel.setTextColor(0xff19634f);
        preflight();
    }
    private TextView text(LinearLayout parent, String value, int size) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(0xff20352f);
        view.setPadding(0, 10, 0, 16); parent.addView(view); return view;
    }
    private Button button(LinearLayout parent, String value, Runnable action) {
        Button view = new Button(this); view.setText(value); view.setTextSize(17); view.setAllCaps(false);
        int gap = Math.round(12 * getResources().getDisplayMetrics().density);
        view.setMinHeight(Math.round(52 * getResources().getDisplayMetrics().density)); view.setPadding(gap, gap, gap, gap);
        GradientDrawable shape = new GradientDrawable(); shape.setColor(0xff19634f); shape.setCornerRadius(gap * 1.5f); view.setBackground(shape);
        view.setBackgroundTintList(new ColorStateList(new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}}, new int[] {0xffd2ddd6, 0xff19634f}));
        view.setTextColor(new ColorStateList(new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}}, new int[] {0xff596f64, 0xffffffff}));
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2); layout.topMargin = gap; parent.addView(view, layout);
        view.setOnClickListener(v -> action.run()); return view;
    }
    private void update(int version, Runnable action) {
        runOnUiThread(() -> { if (generation == version && !isFinishing() && !isDestroyed()) action.run(); });
    }
    private void preflight() {
        int version = generation;
        connect.setEnabled(false);
        status.setText("Checking the sign-in service before opening your account…");
        result.edit().clear().putString("state", "checking_connectivity").commit();
        worker.execute(() -> {
            try {
                new ChatGptPlanClient().checkService();
                update(version, () -> {
                    result.edit().clear().putString("state", "ready").putBoolean("service_reachable", true).commit();
                    connect.setEnabled(true); status.setText("Sign-in service reached. Tap Continue with ChatGPT when you’re ready.");
                });
            } catch (Exception error) {
                String diagnostic = error.getClass().getSimpleName();
                update(version, () -> {
                    result.edit().clear().putString("state", "connectivity_failed").putString("diagnostic", diagnostic).commit();
                    status.setText("The sign-in service could not be reached from this app. No account connection was attempted. Tap Cancel and clear connection, then reopen this check to retry.");
                });
            }
        });
    }
    private void connect() {
        clear(false);
        int version = ++generation;
        client = new ChatGptPlanClient(); ChatGptPlanClient transport = client;
        connect.setEnabled(false); send.setEnabled(false); models.setEnabled(false);
        status.setText("Opening sign-in in your browser. Return here after you approve or cancel.");
        result.edit().clear().putString("state", "waiting_for_sign_in").commit();
        worker.execute(() -> {
            ChatGptPlanClient.Credentials received = null;
            ServerSocket ownedListener = null;
            String phase = "browser_callback";
            try (ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))) {
                ownedListener = server;
                listener = server; server.setSoTimeout(1000);
                String selected = registration.getString("client", registration.getString("pending_client", null));
                Attempt attempt = new Attempt(registration.getString("host", ""), server.getLocalPort(), selected, System.currentTimeMillis());
                String address = attempt.authorizationUrl();
                update(version, () -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)); }
                    catch (Exception error) { clear(true); status.setText("No browser is available for sign-in."); }
                });
                Callback callback = receive(server, attempt, version);
                registration.edit().putString("pending_client", callback.clientId).commit();
                if (listener == server) listener = null;
                update(version, () -> {
                    result.edit().clear().putString("state", "waiting_for_app_return").commit();
                    status.setText("Sign-in returned. Finish connecting here after returning from the browser.");
                });
                synchronized (foregroundLock) {
                    while (!foreground && generation == version && System.currentTimeMillis() < attempt.expiresAt) foregroundLock.wait(1000);
                }
                if (generation != version) throw new Failure("cancelled");
                if (!foreground) throw new Failure("expired_attempt");
                phase = "code_exchange_and_identity";
                received = transport.exchange(attempt, callback);
                String expected = registration.getString("subject", null);
                if (selected != null && expected != null && !expected.equals(received.subject)) throw new Failure("different_account");
                if (generation != version) throw new Failure("cancelled");
                phase = "model_catalog";
                JSONArray catalog = transport.models(received);
                List<String> ids = new ArrayList<>(), names = new ArrayList<>();
                for (int i = 0; i < catalog.length(); i++) {
                    JSONObject model = catalog.getJSONObject(i);
                    if ("list".equals(model.optString("visibility")) && !model.optString("slug").isEmpty()) {
                        ids.add(model.getString("slug")); names.add(model.optString("display_name", model.getString("slug")));
                    }
                }
                if (ids.isEmpty()) throw new Failure("no_models");
                registration.edit().putString("client", received.clientId).putString("subject", received.subject).remove("pending_client").commit();
                synchronized (this) {
                    if (generation != version) throw new Failure("cancelled");
                    credentials = received;
                    result.edit().clear().putString("state", "authenticated").commit();
                }
                received = null;
                update(version, () -> {
                    modelIds.clear(); modelIds.addAll(ids);
                    models.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
                    models.setEnabled(true); send.setEnabled(true);
                    status.setText("Sign-in and plan permission verified. Choose a model and tap Send connection check. This sends only the sample text shown above.");
                });
            } catch (Exception error) {
                String code = error instanceof Failure ? ((Failure) error).code : "connection_failed";
                String step = phase.equals("browser_callback") ? phase : transport.step(), diagnostic = error.getClass().getSimpleName();
                update(version, () -> {
                    result.edit().clear().putString("state", "stopped").putString("code", code)
                        .putString("step", step).putString("diagnostic", diagnostic).commit();
                    connect.setEnabled(true); status.setText("Connection check stopped at " + step + ": " + code + ". No journal data was sent.");
                });
            } finally {
                if (listener == ownedListener) listener = null;
                if (received != null) new ChatGptPlanClient().revoke(received);
            }
        });
    }
    private Callback receive(ServerSocket server, Attempt attempt, int version) throws Exception {
        while (generation == version && System.currentTimeMillis() < attempt.expiresAt) {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(3000);
                try {
                    String request = request(socket.getInputStream());
                    String[] lines = request.split("\r?\n"), first = lines[0].split(" ", -1);
                    String host = "";
                    for (String line : lines) if (line.toLowerCase(java.util.Locale.ROOT).startsWith("host:")) host = line.substring(5).trim();
                    if (first.length != 3 || !first[0].equals("GET") || !first[1].startsWith("/auth/callback?")
                            || !new URI(attempt.redirectUri).getRawAuthority().equals(host)) throw new Failure("invalid_callback");
                    Callback callback = attempt.callback("http://" + host + first[1], System.currentTimeMillis());
                    respond(socket.getOutputStream(), 200, "Sign-in received. Return to Enchiridion to choose a model and send the sample message.");
                    return callback;
                } catch (Failure error) {
                    respond(socket.getOutputStream(), 400, "Sign-in was not completed. Return to Enchiridion.");
                    if (!error.code.equals("invalid_callback") && !error.code.equals("invalid_state")) throw error;
                }
            } catch (SocketTimeoutException ignored) { /* Recheck the bounded attempt and cancellation. */ }
        }
        throw new Failure(generation == version ? "expired_attempt" : "cancelled");
    }
    private static String request(InputStream input) throws Exception {
        StringBuilder value = new StringBuilder(); int next;
        while ((next = input.read()) != -1) {
            if (value.length() >= 16_384) throw new Failure("invalid_callback");
            value.append((char) next);
            int size = value.length();
            if ((size >= 4 && value.charAt(size - 4) == '\r' && value.charAt(size - 3) == '\n'
                    && value.charAt(size - 2) == '\r' && value.charAt(size - 1) == '\n')
                    || (size >= 2 && value.charAt(size - 2) == '\n' && value.charAt(size - 1) == '\n')) return value.toString();
        }
        throw new Failure("invalid_callback");
    }
    private static void respond(OutputStream output, int status, String message) throws Exception {
        byte[] body = ("<!doctype html><html><meta name=viewport content='width=device-width,initial-scale=1'><title>Enchiridion</title>"
            + "<style>body{margin:0;padding:24px;background:#edf6ee;color:#20352f;font:18px/1.5 system-ui}main{max-width:32rem;margin:12vh auto;background:white;padding:28px;border-radius:24px}h1{font-size:26px;color:#19634f}a{display:block;background:#19634f;color:white;text-align:center;text-decoration:none;padding:16px;border-radius:16px;margin-top:24px}</style>"
            + "<main><h1>Return to Enchiridion</h1><p>" + message + "</p>"
            + "<a href='intent://return#Intent;scheme=enchiridion-check;package=au.equinoxsolstice.enchiridion.qacheck;end'>Return to connection check</a>"
            + "<p>You can also use your phone’s Recent apps button to return.</p></main></html>").getBytes(StandardCharsets.UTF_8);
        output.write(("HTTP/1.1 " + status + (status == 200 ? " OK" : " Bad Request")
            + "\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\nContent-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        output.write(body); output.flush();
    }
    private void generate() {
        ChatGptPlanClient.Credentials account = credentials;
        if (account == null || modelIds.isEmpty()) return;
        int version = generation;
        String model = modelIds.get(models.getSelectedItemPosition());
        send.setEnabled(false); models.setEnabled(false); status.setText("Sending the fixed sample message…");
        send.setText("Send connection check");
        result.edit().clear().putString("state", "sending_sample").commit();
        ChatGptPlanClient transport = client;
        worker.execute(() -> {
            String outcome;
            boolean passed = false;
            String failureCode = "", failureDetail = "";
            try { outcome = "Direct connection succeeded using " + model + ":\n\n" + transport.generate(account, model, SAMPLE); passed = true; }
            catch (Exception error) {
                failureCode = error instanceof Failure ? ((Failure) error).code : "request_failed";
                failureDetail = error instanceof Failure ? ((Failure) error).detail : error.getClass().getSimpleName();
                outcome = "Connection check stopped: " + failureCode + " (" + failureDetail + "). No journal data was sent.";
            }
            boolean revoked = passed && new ChatGptPlanClient().revoke(account);
            synchronized (this) {
                if (passed && credentials == account) credentials = null;
                if (generation == version) result.edit().clear().putString("state", passed ? "passed" : "failed")
                    .putString("model", model).putBoolean("remote_revocation_confirmed", revoked)
                    .putString("code", failureCode).putString("detail", failureDetail)
                    .putString("response_shape", transport.safeDiagnostics()).putBoolean("session_retained_for_retry", !passed).commit();
            }
            String message = outcome + (!passed ? "\n\nThe connection remains in memory for a retry. Use Cancel and clear connection to end it."
                : revoked ? "\n\nRenewable session ended. Tokens cleared from this check."
                : "\n\nTokens cleared from this check. Remote revocation was not confirmed; disconnect Enchiridion in ChatGPT Settings.");
            boolean success = passed;
            update(version, () -> {
                connect.setEnabled(success); send.setEnabled(!success); models.setEnabled(!success);
                if (!success) send.setText("Retry connection check"); status.setText(message);
            });
        });
    }
    private void clear(boolean show) {
        final int version;
        final ChatGptPlanClient.Credentials account;
        synchronized (this) { version = ++generation; account = credentials; credentials = null; }
        synchronized (foregroundLock) { foregroundLock.notifyAll(); }
        ServerSocket server = listener; listener = null;
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        if (client != null) client.cancel();
        if (send != null) { send.setEnabled(false); models.setEnabled(false); connect.setEnabled(true); }
        if (show) {
            result.edit().clear().putString("state", "cancelled").commit();
            status.setText("Connection cancelled. Tokens cleared from this check.");
        }
        if (account != null) worker.execute(() -> {
            boolean revoked = new ChatGptPlanClient().revoke(account);
            if (show) update(version, () -> status.setText(revoked ? "Connection cancelled and renewable session ended."
                : "Connection cancelled locally. Remote revocation was not confirmed; disconnect Enchiridion in ChatGPT Settings."));
        });
    }
    @Override protected void onDestroy() { clear(false); worker.shutdown(); super.onDestroy(); }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); }
    @Override protected void onResume() {
        super.onResume();
        synchronized (foregroundLock) { foreground = true; foregroundLock.notifyAll(); }
    }
    @Override protected void onPause() { foreground = false; super.onPause(); }
}
