package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.util.Base64;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.json.JSONObject;

/** One fictional request per test. No access to journal storage or live sharing hosts. */
final class BackendChecks {
    private static JSONObject readJson(InputStream input) throws Exception {
        try (InputStream stream = input) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] block = new byte[1024];
            int count;
            while ((count = stream.read(block)) != -1) {
                if (bytes.size() + count > 8192) throw new Exception("Trial message too large");
                bytes.write(block, 0, count);
            }
            return new JSONObject(bytes.toString("UTF-8"));
        }
    }

    // Trust only this run's certificate on this connection. Android still checks the host.
    private static SSLContext trialTrust(String certificate) throws Exception {
        byte[] der = Base64.decode(certificate, Base64.DEFAULT);
        KeyStore anchors = KeyStore.getInstance(KeyStore.getDefaultType());
        anchors.load(null, null);
        anchors.setCertificateEntry("trial", CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der)));
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(anchors);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, trust.getTrustManagers(), null);
        return tls;
    }

    static JSONObject readTrial(Context context) throws Exception {
        // The host writes one fictional account into this test app's private directory.
        File request = new File(context.getApplicationInfo().dataDir, "trial.json");
        try {
            return readJson(new FileInputStream(request));
        } finally {
            if (!request.delete()) throw new Exception("Could not remove trial input");
        }
    }

    static void run(Instrumentation runner, Context context, Bundle result) throws Exception {
        JSONObject trial = readTrial(context);
        String action = trial.getString("action");
        if (!action.matches("create|open|replace|revoke|history|recover|verify|consent|alerts|inbox|review")) throw new Exception("Unknown action");
        if ("recover".equals(action)) {
            checkRecovery(runner, trial);
            result.putString("checks", "Passed backend");
            return;
        }
        // Sign in over HTTPS. The password and token never enter instrumentation results.
        String token = null;
        if (trial.has("account")) {
            JSONObject credentials = trial.getJSONObject("account");
            int expected = trial.optBoolean("wrongPassword") ? 401 : 200;
            JSONObject login = post(trial, "login", credentials, null, expected);
            if (expected == 401) {
                result.putString("checks", "Passed backend");
                return;
            }
            token = login.getString("token");
            if (!token.matches("[a-f0-9]{64}")) throw new Exception("Invalid session");
        }
        JSONObject body = trial.getJSONObject("body");
        if ("create".equals(action)) {
            JSONObject preview = post(trial, "review", new JSONObject().put("recipient", body.getString("recipient")), token, 200);
            if (!"Sam Reed".equals(preview.getString("name")) || !"fern".equals(preview.getString("practice"))
                    || !"Fictional Sam walked by the river.".equals(preview.getString("report"))
                    || !"Appointment preparation".equals(preview.getString("purpose")))
                throw new Exception("Wrong approval preview");
            boolean alerts = reviewScreen(runner, preview, "create");
            body.put("approved", true).put("alerts", alerts).put("hours", 1);
            for (String field : new String[]{"report", "membership", "purpose", "practice"})
                body.put(field, preview.getString(field));
        }
        if ("revoke".equals(action) && trial.getInt("expected") == 200) {
            JSONObject consent = post(trial, "consent", body, token, 200);
            if (consent.getBoolean("ended") || consent.getInt("version") != 1
                    || consent.getLong("expires") - consent.getLong("approvedAt") != 3600000)
                throw new Exception("Wrong consent receipt");
            reviewScreen(runner, consent, "revoke");
        }
        int status = trial.getInt("expected");
        JSONObject reply = post(trial, action, body, token, status);
        if (status == 200 && "inbox".equals(action)) {
            org.json.JSONArray notices = reply.getJSONArray("notices");
            String kind = trial.getString("events");
            if (notices.length() != ("empty".equals(kind) ? 0 : 1)) throw new Exception("Wrong notice count");
            if (notices.length() == 1) {
                JSONObject event = notices.getJSONObject(0);
                if (event.length() != 3 || !kind.equals(event.getString("kind")) || event.getLong("at") <= 0)
                    throw new Exception("Unexpected notice details");
                reviewScreen(runner, event, "inbox");
                JSONObject ack = new JSONObject().put("id", event.getString("id"));
                post(trial, "ack", ack, token, 200);
                post(trial, "ack", ack, token, 404);
            }
        }
        if ("verify".equals(action) && status == 200 && !reply.getBoolean("verified"))
            throw new Exception("Missing practitioner verification");
        if ("alerts".equals(action) && status == 200 && reply.getBoolean("alerts") != body.getBoolean("enabled"))
            throw new Exception("Incorrect notification setting");
        if (token != null) {
            post(trial, "logout", new JSONObject(), token, 200);
            post(trial, "history", new JSONObject(), token, 401);
        }
        if (status == 200) verifyReply(action, trial, reply, result);
        result.putString("checks", "Passed backend");
    }

    private static boolean reviewScreen(Instrumentation runner, JSONObject details, String action) throws Exception {
        Intent intent = new Intent(runner.getTargetContext(), SharingReviewActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        SharingReviewActivity screen = (SharingReviewActivity) runner.startActivitySync(intent);
        try {
            runner.runOnMainSync(() -> {
                if ("inbox".equals(action)) screen.notice(details);
                else screen.review(details, "revoke".equals(action));
            });
            if (screen.confirmed != null && (screen.confirmed.isChecked() || screen.submit.isEnabled()))
                throw new Exception("Consent was preselected");
            runner.runOnMainSync(() -> {
                if (screen.alerts != null) screen.alerts.performClick();
                if (screen.confirmed != null) screen.confirmed.performClick();
                screen.submit.performClick();
            });
            if (!screen.accepted) throw new Exception("Action was not confirmed");
            return screen.alerts != null && screen.alerts.isChecked();
        } finally {
            runner.runOnMainSync(screen::finish);
        }
    }

    private static void recoveryForm(Instrumentation runner, JSONObject trial) throws Exception {
        Intent intent = new Intent(runner.getTargetContext(), AccountRecoveryActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        AccountRecoveryActivity form = (AccountRecoveryActivity) runner.startActivitySync(intent);
        JSONObject fields = trial.getJSONObject("body");
        JSONObject endpoint = new JSONObject().put("port", trial.getInt("port"))
                .put("certificate", trial.getString("certificate"));
        String id = fields.getString("id");
        String code = fields.getString("code");
        String password = fields.getString("newPassword");
        try {
            runner.runOnMainSync(() -> {
                form.connect(endpoint);
                form.account.setText(id);
                form.code.setText(code);
            });
            if (trial.optBoolean("manual")) {
                // Allow the tester to type a fictional password, submit and close.
                for (int i = 0; i < 1200 && !form.isFinishing(); i++) Thread.sleep(100);
                return;
            }
            runner.runOnMainSync(() -> {
                form.password.setText(password);
                form.confirmation.setText("different");
                form.submit.performClick();
            });
            if (!"The passwords do not match.".contentEquals(form.message.getText()))
                throw new Exception("Missing mismatch message");
            runner.runOnMainSync(() -> {
                form.confirmation.setText(password);
                form.submit.performClick();
            });
            for (int i = 0; i < 150 && !form.completed; i++) Thread.sleep(100);
            boolean expected = trial.getInt("expected") == 200;
            String prefix = expected ? "Password changed." : "Recovery failed.";
            if (!form.completed || form.successful != expected || !form.message.getText().toString().startsWith(prefix)
                    || form.code.length() + form.password.length() + form.confirmation.length() != 0)
                throw new Exception("Unexpected recovery form state");
        } finally {
            runner.runOnMainSync(form::finish);
        }
    }

    private static void checkRecovery(Instrumentation runner, JSONObject trial) throws Exception {
        JSONObject reset = trial.getJSONObject("body");
        if (trial.optBoolean("manual") || trial.getInt("expected") == 401) {
            recoveryForm(runner, trial);
            return;
        }

        // Hold a session from before the reset to simulate a lost phone.
        // Only the recovery code and new password go to the reset endpoint.
        JSONObject previous = trial.getJSONObject("account");
        String oldSession = post(trial, "login", previous, null, 200).getString("token");
        recoveryForm(runner, trial);
        post(trial, "history", new JSONObject(), oldSession, 401);
        post(trial, "login", previous, null, 401);
        post(trial, "recover", reset, null, 401);

        JSONObject current = new JSONObject().put("id", reset.getString("id"))
                .put("password", reset.getString("newPassword"));
        String fresh = post(trial, "login", current, null, 200).getString("token");
        post(trial, "logout", new JSONObject(), fresh, 200);
    }

    static JSONObject post(JSONObject trial, String action, JSONObject body,
            String token, int expected) throws Exception {
        URL url = new URL("https", "127.0.0.1", trial.getInt("port"), "/v1/" + action);
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection(java.net.Proxy.NO_PROXY);
        try {
            connection.setSSLSocketFactory(trialTrust(trial.getString("certificate")).getSocketFactory());
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            if (token != null) {
                connection.setRequestProperty("Authorization", "Bearer " + token);
            }
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body.toString().getBytes("UTF-8"));
            }

            int status = connection.getResponseCode();
            // The interactive form accepts success or an ordinary denial. Other errors are uncertain.
            boolean accepted = expected == 0 ? status == 200 || status == 401 : status == expected;
            if (!accepted) throw new Exception("Unexpected HTTP status " + status);
            if (!"no-store".equals(connection.getHeaderField("Cache-Control"))) throw new Exception("Cache policy");
            JSONObject reply = readJson(status >= 400 ? connection.getErrorStream() : connection.getInputStream());
            if (status >= 400) {
                if (reply.length() != 1 || !"Unavailable".equals(reply.optString("error")))
                    throw new Exception("Unexpected denial details");
            }
            return reply;
        } finally {
            connection.disconnect();
        }
    }

    private static void verifyReply(String action, JSONObject trial, JSONObject reply,
            Bundle result) throws Exception {
        if ("open".equals(action)) {
            if (!"Fictional Sam walked by the river.".equals(reply.getString("report")))
                throw new Exception("Wrong report");
        } else if ("history".equals(action)) {
            if (!trial.getString("events").equals(reply.getJSONArray("events").join(",").replace("\"", "")))
                throw new Exception("Wrong access history");
        } else if ("create".equals(action) || "replace".equals(action)) {
            // Relay only the fictional invitation, never the session or report.
            String link = reply.getString("link");
            if (!link.matches("https://" + java.util.regex.Pattern.quote(ReportInvitation.HOST)
                    + "/r/[a-f0-9-]{36}")) throw new Exception("Unexpected invitation");
            result.putString("link", link);
        }
    }
}
