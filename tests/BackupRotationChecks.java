package au.equinoxsolstice.enchiridion.dev;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** In-memory storage provider. No real account, files from a phone or network calls. */
public final class BackupRotationChecks {
    private static int checks;
    private static final long NOW = TimeUnit.DAYS.toMillis(100);

    private static void check(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
        checks++;
    }

    private static final class Document implements BackupWrite.Destination {
        byte[] bytes = new byte[0];
        int writes;
        boolean revoked, full, truncate;

        public OutputStream open() throws IOException {
            if (full) throw new IOException("No space");
            writes++;
            return new ByteArrayOutputStream() {
                @Override public void close() {
                    bytes = truncate ? new byte[]{1} : toByteArray();
                }
            };
        }

        public byte[] readBack() {
            if (revoked) throw new SecurityException("Permission revoked");
            return bytes.clone();
        }
    }

    public static void main(String[] args) throws Exception {
        File folder = Files.createTempDirectory("rotation-tests").toFile();
        File marker = new File(folder, "pending");
        try {
            exerciseRotation(marker);
        } finally {
            Files.deleteIfExists(marker.toPath());
            Files.delete(folder.toPath());
        }
        System.out.println("BackupRotationChecks passed " + checks + " checks");
    }

    private static void exerciseRotation(File marker) throws Exception {
        String key = BackupCrypto.newKey();
        check(BackupRotation.matchesKey(key, key), "complete recovery key accepted");
        check(!BackupRotation.matchesKey(key, key.substring(key.length()-4)), "last four alone insufficient");
        check(BackupRotation.stale(0, NOW), "no backup yet");
        check(BackupRotation.stale(NOW + 1, NOW), "clock moved backwards");
        check(!BackupRotation.stale(NOW - BackupRotation.STALE + 1, NOW), "less than two days");
        check(BackupRotation.stale(NOW - BackupRotation.STALE, NOW), "two days without verification");

        // Use the same file format as the manual restore screen.
        char[] password = "pretend backup test only".toCharArray();
        byte[] plain = "Fictional test journal".getBytes(StandardCharsets.UTF_8);
        byte[] first = BackupCrypto.sealChecked(plain, password, key);
        byte[] second = BackupCrypto.sealChecked(plain, password, key);
        Document a = new Document(), b = new Document();
        Document[] files = {a,b};
        JSONObject state = new JSONObject();
        BackupRotation.write(state, files, first, marker, () -> true, NOW);
        check(a.writes == 1 && b.writes == 0 && state.getInt("last") == 0, "first copy goes to A");
        check(Arrays.equals(plain, BackupCrypto.open(a.bytes, password, false)), "password restore");
        check(!state.toString().contains(key) && !state.toString().contains("Fictional"), "no plaintext in progress data");

        // Reload the state as a fresh process would before the next run.
        state = new JSONObject(state.toString());
        BackupRotation.write(state, files, second, marker, () -> true, NOW + 1);
        check(Arrays.equals(first, a.bytes) && Arrays.equals(second, b.bytes), "second run preserves A");
        check(Arrays.equals(plain, BackupCrypto.open(b.bytes, key.toCharArray(), true)), "same recovery key opens B");
        BackupRotation.write(state, files, first, marker, () -> true, NOW + 2);
        check(a.writes == 2 && b.writes == 1, "third run returns to A");

        // Each failure must leave A recoverable and its verification time unchanged.
        for (String failure : new String[]{"revoked","full","cancelled","external edit","truncated"}) {
            b.revoked = failure.equals("revoked");
            b.full = failure.equals("full");
            b.truncate = failure.equals("truncated");
            b.bytes = failure.equals("external edit") ? new byte[]{42} : second;
            int writes = b.writes;
            try {
                BackupRotation.write(state, files, second, marker, () -> !failure.equals("cancelled"), NOW + 3);
                throw new AssertionError("Accepted " + failure);
            } catch (IOException | SecurityException expected) {
                check(Arrays.equals(first, a.bytes) && state.getInt("last") == 0 &&
                    state.getLong("verified") == NOW + 2, failure + " kept prior verification");
                if (!b.truncate) check(b.writes == writes, failure + " stopped before opening for write");
            }
        }
        check(marker.exists(), "failed readback leaves an uncertainty marker");
        b.bytes = second;
        b.truncate = false;
        a.bytes = new byte[0];
        int before = b.writes;
        try {
            BackupRotation.write(state, files, second, marker, () -> true, NOW + 4);
            throw new AssertionError("Missing prior copy should stop rotation");
        } catch (IOException expected) {
            check(b.writes == before, "preserve the only remaining good copy");
        }
    }
}
