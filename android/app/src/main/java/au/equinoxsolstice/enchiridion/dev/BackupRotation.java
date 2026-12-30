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

    // A never-used document must still be empty. Missing proof for the
    // last successful copy is a damaged receipt, not an unused slot.
    static boolean matchesDocument(JSONObject state, int slot, byte[] bytes) throws Exception {
        if ((slot != 0 && slot != 1) || bytes == null) return false;
        int previous = previousSlot(state, System.currentTimeMillis());
        String field = "hash" + slot;
        if (slot != previous && matchesPending(state, slot, hash(bytes))) return true;
        if (!state.has(field)) return slot != previous && bytes.length == 0;
        return bytes.length > 0 && hash(bytes).equals(state.opt(field));
    }

    // Android can stop us after the provider closes the file but before
    // the receipt is saved. Accept only the exact bytes from that attempt
    // or its pre-write snapshot, never an unknown edit or partial file.
    private static boolean matchesPending(JSONObject state, int target, String actual) {
        JSONObject pending = state.optJSONObject("pendingWrite");
        if (pending == null || !Integer.valueOf(target).equals(pending.opt("slot"))) return false;
        return actual.equals(pending.opt("before")) || actual.equals(pending.opt("after"));
    }

    // A picker can shorten both labels to the same text. Accept one exact
    // address or the original pair in either order. Never infer identity
    // from a filename, a timestamp or the order in which files were tapped.
    static int originalIndex(JSONObject state, int slot, String[] selected) throws Exception {
        if (state == null || (slot != 0 && slot != 1) || selected == null
                || selected.length < 1 || selected.length > 2) return -1;
        String wanted = state.getString("file" + slot);
        String other = state.getString("file" + (1 - slot));
        if (wanted.isEmpty() || other.isEmpty() || wanted.equals(other)) return -1;
        if (selected.length == 1) return wanted.equals(selected[0]) ? 0 : -1;
        if (wanted.equals(selected[0]) && other.equals(selected[1])) return 0;
        if (wanted.equals(selected[1]) && other.equals(selected[0])) return 1;
        return -1;
    }

    static boolean matchesPair(JSONObject pair, int slot, byte[] chosen, byte[] other) throws Exception {
        if ((slot != 0 && slot != 1) || pair.has("pendingWrite") || chosen == null || other == null
                || chosen.length == 0 || other.length == 0 || !pair.has("hash0") || !pair.has("hash1")
                || pair.getString("hash0").equals(pair.getString("hash1"))) return false;
        return matchesDocument(pair, slot, chosen) && matchesDocument(pair, 1 - slot, other);
    }

    interface Checkpoint {
        void save(JSONObject state) throws Exception;
    }

    // A new schedule has no receipts at all. Never treat a lost or malformed
    // slot index as permission to start over on top of a verified copy.
    private static int previousSlot(JSONObject state, long now) throws IOException {
        Object slot = state.opt("last");
        if (now <= 0 || (state.has("file0") || state.has("file1")) &&
                (!(state.opt("file0") instanceof String) || !(state.opt("file1") instanceof String)
                || state.opt("file0").equals(state.opt("file1")))) throw new IOException();
        if (!state.has("last") && !state.has("verified") && !state.has("hash0") && !state.has("hash1")) return -1;
        if (!Integer.valueOf(0).equals(slot) && !Integer.valueOf(1).equals(slot)) throw new IOException();
        Object stamp = state.opt("verified");
        if (!(stamp instanceof Long || stamp instanceof Integer)) throw new IOException();
        long verified = ((Number) stamp).longValue();
        if (verified <= 0 || verified > now || !(state.opt("hash" + slot) instanceof String))
            throw new IOException();
        return (Integer) slot;
    }

    static void write(JSONObject state, BackupWrite.Destination[] files, byte[] sealed,
                      File marker, BooleanSupplier active, long now) throws Exception {
        write(state, files, sealed, marker, active, now, null);
    }

    static void write(JSONObject state, BackupWrite.Destination[] files, byte[] sealed,
                      File marker, BooleanSupplier active, long now, Checkpoint checkpoint) throws Exception {
        int last = previousSlot(state, now);
        if (files.length != 2 || files[0] == files[1] || !active.getAsBoolean()) throw new IOException();
        int target = last == 0 ? 1 : 0;
        if (last >= 0 && !hash(files[last].readBack()).equals(state.getString("hash" + last)))
            throw new IOException("Previous copy unavailable");
        // A new document must be empty. Never replace a file changed by another device.
        String expected = state.optString("hash" + target, hash(new byte[0]));
        String actual = hash(files[target].readBack());
        if ((!actual.equals(expected) && !matchesPending(state, target, actual))
                || !active.getAsBoolean()) throw new IOException();
        String next = hash(sealed);
        if (checkpoint != null) {
            state.put("pendingWrite", new JSONObject().put("slot", target)
                .put("before", actual).put("after", next));
            checkpoint.save(state);
            if (!active.getAsBoolean()) throw new IOException();
        }
        BackupWrite.save(marker, sealed, files[target]);
        if (!active.getAsBoolean()) throw new IOException();
        state.remove("pendingWrite");
        // Retain the last successful time when upgrading an older single-date receipt.
        if (last >= 0) state.put("verified" + last, state.getLong("verified"));
        state.put("verified" + target, now);
        state.put("hash" + target, next).put("last", target).put("verified", now);
    }
}
