package au.equinoxsolstice.enchiridion.dev;

import java.io.*;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Keep the last provider-verified copy untouched until its successor passes readback. */
final class BackupRotation {
    static final long STALE = TimeUnit.DAYS.toMillis(2);

    static boolean stale(long verified, long now) {
        return verified <= 0 || verified > now || now - verified >= STALE;
    }

    static boolean matchesKey(String expected, String entered) {
        return expected.equalsIgnoreCase(entered.trim());
    }

    static String hash(byte[] bytes) throws Exception {
        return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    static void write(JSONObject state, BackupWrite.Destination[] files, byte[] sealed,
                      File marker, BooleanSupplier active, long now) throws Exception {
        int last = state.optInt("last", -1);
        if (last < -1 || last > 1 || files.length != 2 || !active.getAsBoolean()) throw new IOException();
        int target = last == 0 ? 1 : 0;
        if (last >= 0 && !hash(files[last].readBack()).equals(state.getString("hash" + last)))
            throw new IOException("Previous copy unavailable");
        // A new document must be empty. Never replace a file changed by another device.
        String expected = state.optString("hash" + target, hash(new byte[0]));
        if (!hash(files[target].readBack()).equals(expected) || !active.getAsBoolean()) throw new IOException();
        BackupWrite.save(marker, sealed, files[target]);
        if (!active.getAsBoolean()) throw new IOException();
        state.put("hash" + target, hash(sealed)).put("last", target).put("verified", now);
    }
}
