package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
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

    static void run(Context context, Bundle result) throws Exception {
        // The host writes one short-lived session into this test app's private directory.
        File request = new File(context.getApplicationInfo().dataDir, "trial.json");
        JSONObject trial;
        try {
            trial = readJson(new FileInputStream(request));
        } finally {
            if (!request.delete()) throw new Exception("Could not remove trial input");
        }
        String action = trial.getString("action");
        if (!action.matches("create|open|replace|revoke|history")) throw new Exception("Unknown action");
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
            if (trial.has("token")) {
                connection.setRequestProperty("Authorization", "Bearer " + trial.getString("token"));
            }
            JSONObject body = trial.getJSONObject("body");
            if ("create".equals(action)) body.put("report", "Fictional Sam walked by the river.");
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body.toString().getBytes("UTF-8"));
            }

            int status = connection.getResponseCode();
            if (status != trial.getInt("expected")) throw new Exception("Unexpected HTTP status " + status);
            if (!"no-store".equals(connection.getHeaderField("Cache-Control"))) throw new Exception("Cache policy");
            JSONObject reply = readJson(status >= 400 ? connection.getErrorStream() : connection.getInputStream());
            if (status >= 400) {
                if (reply.length() != 1 || !"Unavailable".equals(reply.optString("error")))
                    throw new Exception("Unexpected denial details");
            } else if ("open".equals(action)) {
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
            result.putString("checks", "Passed backend");
        } finally {
            connection.disconnect();
        }
    }
}
