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
            checkNames();
            checkOriginalPair();
            exerciseRotation(marker);
            interruptedWrite(marker);
        } finally {
            Files.deleteIfExists(marker.toPath());
            Files.delete(folder.toPath());
        }
        System.out.println("BackupRotationChecks passed " + checks + " checks");
    }

    // Power loss can leave a new B on disk with only the old A receipt.
    // Simulate a fresh process by reloading only the last durable checkpoint.
    private static void interruptedWrite(File marker) throws Exception {
        Document a = new Document(), b = new Document();
        Document[] pair = {a,b};
        JSONObject state = new JSONObject();
        BackupRotation.write(state, pair, new byte[]{10}, marker, () -> true, NOW);
        state.remove("verified0"); // Older installed versions stored just one date.
        String[] saved = new String[1];
        try {
            BackupRotation.write(state, pair, new byte[]{20}, marker, () -> b.writes == 0, NOW+1,
                receipt -> saved[0] = receipt.toString());
            throw new AssertionError("Stopped job claimed a backup");
        } catch (IOException stopped) {
            check(b.writes == 1 && b.bytes[0] == 20, "provider completed before the interruption");
        }
        JSONObject retry = new JSONObject(saved[0]);
        check(retry.getInt("last") == 0 && retry.getLong("verified") == NOW, "old success retained");
        check(BackupRotation.matchesDocument(retry, 1, b.bytes), "identify exact pending bytes");
        b.bytes = new byte[]{99};
        try {
            BackupRotation.write(retry, pair, new byte[]{30}, marker, () -> true, NOW+2, receipt -> {});
            throw new AssertionError("Overwrote external change");
        } catch (IOException changed) {
            check(b.writes == 1 && b.bytes[0] == 99, "unknown provider changes preserved");
        }
        b.bytes = new byte[]{20};
        try {
            BackupRotation.write(retry, pair, new byte[]{30}, marker, () -> true, NOW+2,
                receipt -> { throw new IOException("no checkpoint space"); });
            throw new AssertionError("Opened target without durable checkpoint");
        } catch (IOException full) {
            check(b.writes == 1, "no write if checkpoint cannot be saved");
        }
        retry = new JSONObject(saved[0]);
        BackupRotation.write(retry, pair, new byte[]{30}, marker, () -> true, NOW+3,
            receipt -> saved[0] = receipt.toString());
        check(a.writes == 1 && a.bytes[0] == 10 && b.bytes[0] == 30, "retry preserves verified A");
        check(retry.getInt("last") == 1 && !retry.has("pendingWrite"), "new B confirmed");
        check(BackupNames.checkedAt(retry, 0) == NOW && BackupNames.checkedAt(retry, 1) == NOW+3,
            "both dates retained after interruption and upgrade");
        JSONObject again = new JSONObject(saved[0]);
        check(BackupRotation.matchesDocument(again, 1, new byte[]{20})
            && BackupRotation.matchesDocument(again, 1, new byte[]{30}), "either side of another interruption");
    }

    private static void checkOriginalPair() throws Exception {
        String a = "content://example/A", b = "content://example/B";
        JSONObject pair = new JSONObject().put("file0", a).put("file1", b);
        check(BackupRotation.originalIndex(pair, 0, new String[]{a}) == 0, "single original");
        check(BackupRotation.originalIndex(pair, 0, new String[]{b}) == -1, "other file alone");
        check(BackupRotation.originalIndex(pair, 0, new String[]{b, a}) == 1, "B then A");
        check(BackupRotation.originalIndex(pair, 1, new String[]{b, a}) == 0, "reconnect B");
        check(BackupRotation.originalIndex(pair, 0, new String[]{a, b}) == 0, "A then B");
        for (String[] bad : new String[][]{{}, {a,a}, {a,null}, {a,"content://different/B"}, {a,b,a}}) {
            check(BackupRotation.originalIndex(pair, 0, bad) == -1, "reject ambiguous selection");
        }
        check(BackupRotation.originalIndex(pair, -1, new String[]{a,b}) == -1, "invalid slot");
        JSONObject receipt = new JSONObject(pair.toString()).put("last", 0).put("verified", NOW)
            .put("hash0", BackupRotation.hash(new byte[]{1})).put("hash1", BackupRotation.hash(new byte[]{2}));
        check(BackupRotation.matchesPair(receipt, 0, new byte[]{1}, new byte[]{2}), "both files match");
        check(BackupRotation.matchesPair(receipt, 1, new byte[]{2}, new byte[]{1}), "second file matches");
        check(!BackupRotation.matchesPair(receipt, 0, new byte[]{2}, new byte[]{1}), "swapped");
        check(!BackupRotation.matchesPair(receipt, 0, new byte[]{1}, new byte[]{3}), "other file changed");
        check(!BackupRotation.matchesPair(receipt, 0, new byte[0], new byte[]{2}), "empty");
        receipt.put("pendingWrite", new JSONObject());
        check(!BackupRotation.matchesPair(receipt, 0, new byte[]{1}, new byte[]{2}), "unconfirmed write");
        pair.put("file1", a);
        check(BackupRotation.originalIndex(pair, 0, new String[]{a}) == -1, "damaged pair");
    }

    private static void checkNames() throws Exception {
        java.time.LocalDate day = java.time.LocalDate.of(2026, 12, 29);
        check(BackupNames.automatic(0, day).equals("A-2026-12-29.enc"), "A appears before the date");
        check(BackupNames.automatic(1, day).equals("B-2026-12-29.enc"), "B appears before the date");
        String manual = BackupNames.manual(day.atTime(9, 5, 7));
        check(manual.equals("2026-12-29-090507.enc") && BackupNames.validManual(manual), "date and time");
        check(!BackupNames.validManual("../" + manual), "reject path components");
        JSONObject old = new JSONObject().put("id", "12345678-old");
        check(BackupNames.suggestion(old, 0).equals("Enchiridion-12345678-A.enc"), "original name retained");
        old.put("name0", BackupNames.automatic(0, day));
        check(BackupNames.suggestion(old, 0).equals("A-2026-12-29.enc"), "new label survives restart");
        check(BackupNames.checkedAt(old, 1) == 0, "unknown date stays unknown");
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
        check(BackupRotation.matchesDocument(state, 0, first), "accept original document");
        check(!BackupRotation.matchesDocument(state, 0, second), "reject replacement with same content");
        check(!BackupRotation.matchesDocument(state, 0, new byte[0]), "refuse truncated original");
        check(BackupRotation.matchesDocument(state, 1, new byte[0]), "allow unused empty B");
        check(!BackupRotation.matchesDocument(state, 1, first), "reject A in unused B");
        check(!BackupRotation.matchesDocument(state, 2, first), "reject unknown slot");
        check(Arrays.equals(plain, BackupCrypto.open(a.bytes, password, false)), "password restore");
        check(!state.toString().contains(key) && !state.toString().contains("Fictional"), "no plaintext in progress data");

        // Reload the state as a fresh process would before the next run.
        state = new JSONObject(state.toString());
        BackupRotation.write(state, files, second, marker, () -> true, NOW + 1);
        check(Arrays.equals(first, a.bytes) && Arrays.equals(second, b.bytes), "second run preserves A");
        check(Arrays.equals(plain, BackupCrypto.open(b.bytes, key.toCharArray(), true)), "same recovery key opens B");
        BackupRotation.write(state, files, first, marker, () -> true, NOW + 2);
        check(a.writes == 2 && b.writes == 1, "third run returns to A");

        // A bad schedule must stop before either provider is asked to write.
        for (String problem : new String[]{"lost slot","string slot","future time","same file","same target"}) {
            JSONObject broken = new JSONObject(state.toString());
            if (problem.equals("lost slot")) broken.remove("last");
            if (problem.equals("string slot")) broken.put("last", "0");
            if (problem.equals("future time")) broken.put("verified", NOW + 4);
            if (problem.equals("same file")) broken.put("file0","sample").put("file1","sample");
            Document[] targets = problem.equals("same target") ? new Document[]{a,a} : files;
            try {
                BackupRotation.write(broken, targets, second, marker, () -> true, NOW + 3);
                throw new AssertionError("Accepted " + problem);
            } catch (IOException expected) {
                check(a.writes == 2 && b.writes == 1 && !marker.exists(), problem + " blocked before write");
            }
        }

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
