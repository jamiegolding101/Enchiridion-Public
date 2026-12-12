package au.equinoxsolstice.enchiridion.dev;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;
import static au.equinoxsolstice.enchiridion.dev.ChatGptPlanProtocol.*;

/** One loopback callback, with a credential-free return link for the system browser. */
final class ChatGptBrowser {
    static Callback receive(ServerSocket server, Attempt attempt, BooleanSupplier current, String packageName, boolean check) throws Exception {
        while (current.getAsBoolean() && System.currentTimeMillis() < attempt.expiresAt) {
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
                    respond(socket.getOutputStream(), 200, "Sign-in received. Return to Enchiridion to finish connecting.", packageName, check);
                    return callback;
                } catch (Failure error) {
                    respond(socket.getOutputStream(), 400, "Sign-in was not completed. Return to Enchiridion.", packageName, check);
                    if (!error.code.equals("invalid_callback") && !error.code.equals("invalid_state")) throw error;
                }
            } catch (SocketTimeoutException ignored) { /* Recheck the bounded attempt and cancellation. */ }
        }
        throw new Failure(current.getAsBoolean() ? "expired_attempt" : "cancelled");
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
    private static void respond(OutputStream output, int status, String message, String packageName, boolean check) throws Exception {
        String scheme = check ? "enchiridion-check" : "enchiridion-journal";
        byte[] body = ("<!doctype html><html><meta name=viewport content='width=device-width,initial-scale=1'><title>Enchiridion</title>"
            + "<style>body{margin:0;padding:24px;background:#edf6ee;color:#20352f;font:18px/1.5 system-ui}main{max-width:32rem;margin:12vh auto;background:white;padding:28px;border-radius:24px}h1{font-size:26px;color:#19634f}a{display:block;background:#19634f;color:white;text-align:center;text-decoration:none;padding:16px;border-radius:16px;margin-top:24px}</style>"
            + "<main><h1>Return to Enchiridion</h1><p>" + message + "</p>"
            + "<a href='intent://return#Intent;scheme=" + scheme + ";package=" + packageName + ";end'>Return to Enchiridion</a>"
            + "<p>You can also use your phone’s Recent apps button to return.</p></main></html>").getBytes(StandardCharsets.UTF_8);
        output.write(("HTTP/1.1 " + status + (status == 200 ? " OK" : " Bad Request")
            + "\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\nContent-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        output.write(body); output.flush();
    }
}
