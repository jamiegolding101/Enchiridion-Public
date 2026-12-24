package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Locale;
import javax.net.ssl.*;
import org.json.JSONObject;

/** One foreground-only connection. Only the computer's pinned TLS identity
 * can present a code. The code does not give permission to fetch a report. */
final class FernWifi implements Runnable {
    interface Screen {
        void waiting(String digits);
        void paired();
        void shared(long seconds);
        void opened();
        void visit(JSONObject state, boolean conflict);
        void ended(String reason);
    }

    static final int PORT = 49771;
    private final Context context;
    private final Screen screen;
    private final FernExample example;
    private final String pin = String.format(Locale.ROOT, "%08d", new SecureRandom().nextInt(100000000));
    private volatile boolean closed;
    private volatile String ending;
    private final java.util.concurrent.atomic.AtomicReference<JSONObject> pending =
        new java.util.concurrent.atomic.AtomicReference<>();
    private volatile ServerSocket listener;
    private volatile Socket connection;
    private volatile Boolean approval;
    private int approvedMinutes;
    private boolean sent, acknowledged, opened;
    private long limit;

    FernWifi(Context context, Screen screen, FernExample example) {
        this.context = context.getApplicationContext();
        this.screen = screen;
        this.example = example;
    }

    void approve(boolean includeSummary, int minutes) {
        approvedMinutes = minutes;
        approval = includeSummary;
    }
    void end(String reason) { ending = reason; }

    void decide(String choice, int revision) {
        try {
            pending.compareAndSet(null, new JSONObject().put("action","visit")
                .put("choice",choice).put("revision",revision));
        } catch (org.json.JSONException invalid) {
            throw new IllegalStateException(invalid);
        }
    }

    void close() {
        closed = true;
        closeQuietly(listener);
        closeQuietly(connection);
    }

    private static void closeQuietly(Closeable socket) {
        try { if (socket != null) socket.close(); } catch (IOException ignored) {}
    }

    // Stay on the currently selected private Wi-Fi subnet. No discovery broadcast,
    // no binding to mobile data, VPN, loopback, or all interfaces.
    private InetAddress wifiAddress() {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        Network network = manager.getActiveNetwork();
        if (network == null) return null;
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
        LinkProperties properties = manager.getLinkProperties(network);
        if (capabilities == null || !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || properties == null) return null;
        for (LinkAddress link : properties.getLinkAddresses()) {
            InetAddress address = link.getAddress();
            if (address instanceof Inet4Address && address.isSiteLocalAddress() && link.getPrefixLength() == 24)
                return address;
        }
        return null;
    }

    private SSLSocketFactory trustedComputer() throws Exception {
        X509Certificate certificate;
        try (InputStream input = context.getAssets().open("fern.cer")) {
            certificate = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(input);
        }
        certificate.checkValidity();
        KeyStore anchors = KeyStore.getInstance(KeyStore.getDefaultType());
        anchors.load(null, null);
        anchors.setCertificateEntry("fern", certificate);
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(anchors);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, trust.getTrustManagers(), null);
        return tls.getSocketFactory();
    }

    private static JSONObject receive(DataInputStream input) throws Exception {
        int size = input.readInt();
        if (size < 2 || size > 4096) throw new IOException("Invalid message");
        byte[] bytes = new byte[size];
        input.readFully(bytes);
        return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
    }

    private static void send(DataOutputStream output, JSONObject body) throws Exception {
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        output.writeInt(bytes.length);
        output.write(bytes);
        output.flush();
    }

    // The computer initiates TCP. Android still acts as the TLS client, so it
    // can verify the same certificate and name every time without a public host.
    private boolean connect(Socket socket, SSLSocketFactory factory) throws Exception {
        socket.setSoTimeout(4500);
        socket.setTcpNoDelay(true);
        try (SSLSocket tls = (SSLSocket) factory.createSocket(socket, "fern.test", PORT, true)) {
            tls.setUseClientMode(true);
            SSLParameters parameters = tls.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            tls.setSSLParameters(parameters);
            tls.startHandshake();
            DataInputStream input = new DataInputStream(tls.getInputStream());
            DataOutputStream output = new DataOutputStream(tls.getOutputStream());
            JSONObject hello = receive(input);
            if (closed || SystemClock.elapsedRealtime() >= limit || hello.length() != 1
                    || !pin.equals(hello.opt("code"))) return false;
            listener.close();
            send(output, new JSONObject().put("patient", example.id));
            JSONObject reply = receive(input);
            if (!"Sam Reed".equals(reply.getString("name")) || !"fern".equals(reply.getString("practice"))
                    || !"Appointment preparation".equals(reply.getString("purpose"))) throw new IOException();
            limit = SystemClock.elapsedRealtime() + Math.min(75 * 60000L, reply.getLong("remaining"));
            if (closed || limit <= SystemClock.elapsedRealtime()) return true;
            screen.paired();
            communicate(input, output);
            return true;
        }
    }

    private void communicate(DataInputStream input, DataOutputStream output) throws Exception {
        String previous = "";
        while (!closed && SystemClock.elapsedRealtime() < limit) {
            JSONObject request = new JSONObject();
            JSONObject decision = pending.getAndSet(null);
            if (ending != null && acknowledged) {
                request.put("action", ending);
            } else if (decision != null && acknowledged) {
                request = decision;
            } else if (!sent && approval != null) {
                request.put("action", "share").put("approved", true)
                    .put("minutes", approvedMinutes)
                    .put("report", approval ? example.report : example.question);
                sent = true;
            } else {
                request.put("action", "status");
            }
            if (closed) return;
            send(output, request);
            JSONObject response = receive(input);
            if (response.getBoolean("ended")) {
                String reason = response.optString("reason");
                if (reason.equals("cancelVisit")) screen.ended("Visit cancelled. Access ended.");
                else if (reason.equals("moveVisit")) screen.ended("Visit moved. A new approval is required.");
                else screen.ended(response.optBoolean("withdrawn") ? "Access withdrawn" : "Access ended");
                return;
            }
            if (sent && !acknowledged) {
                long seconds = response.getLong("seconds");
                if (seconds < 1 || seconds > approvedMinutes * 60L) throw new IOException();
                acknowledged = true;
                screen.shared(seconds);
            }
            if (!opened && response.optBoolean("opened")) {
                opened = true;
                screen.opened();
            }
            JSONObject visit = response.optJSONObject("visit");
            if (visit != null && (decision != null || !visit.toString().equals(previous))) {
                previous = visit.toString();
                screen.visit(visit, response.optBoolean("conflict"));
            }
            SystemClock.sleep(650);
        }
        if (!closed) screen.ended("Trial ended");
    }

    @Override public void run() {
        try {
            InetAddress address = wifiAddress();
            if (address == null) {
                screen.ended("Join the same private Wi-Fi as the computer. This trial needs a /24 network.");
                return;
            }
            SSLSocketFactory factory = trustedComputer();
            listener = new ServerSocket();
            listener.setReuseAddress(true);
            if (closed) return;
            listener.bind(new InetSocketAddress(address, PORT), 1);
            limit = SystemClock.elapsedRealtime() + 120000;
            String prefix = String.format(Locale.ROOT, "%03d", address.getAddress()[3] & 255);
            screen.waiting(prefix + " " + pin.substring(0,4) + " " + pin.substring(4));
            for (int attempts = 0; attempts < 5 && !closed; attempts++) {
                long remaining = limit - SystemClock.elapsedRealtime();
                if (remaining <= 0) break;
                listener.setSoTimeout((int) remaining);
                try { connection = listener.accept(); }
                catch (SocketTimeoutException timeout) { break; }
                try (Socket candidate = connection) {
                    byte[] peer = candidate.getInetAddress().getAddress();
                    byte[] mine = address.getAddress();
                    if (closed || peer.length != 4 || peer[0] != mine[0] || peer[1] != mine[1]
                            || peer[2] != mine[2]) continue;
                    if (connect(candidate, factory)) return;
                } catch (IOException problem) {
                    if (listener.isClosed()) throw problem;
                }
            }
            if (!closed) screen.ended("Pairing expired. Start again for a new code.");
        } catch (Exception failure) {
            // Do not report a successful withdrawal until the computer confirms it.
            if (!closed) screen.ended(sent
                ? "Connection lost. Check the inbox or end the trial on the computer."
                : "Could not connect. Check Wi-Fi and restart the Fern trial.");
        } finally {
            close();
        }
    }
}
