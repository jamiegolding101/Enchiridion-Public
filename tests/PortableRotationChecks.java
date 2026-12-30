package au.equinoxsolstice.enchiridion.dev;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.RestoreSafetyChecks.*;

/** Host-only rehearsal. Each restore runs without the original JVM or its in-memory preferences. */
public final class PortableRotationChecks {
    private static final LocalDate DATE = LocalDate.of(2024, 2, 29);

    // Include changing records in both slots so a stale or swapped backup cannot pass.
    private static Store[] fictionalJournal(int generation) {
        Store notes = new Store(), settings = new Store(), replies = new Store();
        for (JournalData.Period period : JournalData.Period.values()) {
            notes.values.put(period.key(DATE), "{\"body\":\"Sample " + period + " " + generation + "\"}");
        }
        notes.values.put("draft/" + DAY, "{\"body\":\"Fictional draft 🌱\"}");
        ReportDraft report = new ReportDraft("report/12345678-1234-1234-1234-123456789012",
            "Appointment", "Fictional report " + generation, "2024-02-29T00:00:00Z");
        notes.values.put(report.key, report.json());
        settings.values.put("enabled/Sleep", true);
        settings.values.put("waterUnit", "L");
        replies.values.put("summaries", "[{\"text\":\"Fiction " + generation + "\",\"date\":\"2024-02-29\"}]");
        return new Store[]{notes, settings, replies};
    }

    // These files represent two new provider documents. They never point into a phone or cloud drive.
    private static final class Document implements BackupWrite.Destination {
        final Path file;
        Document(Path folder, String name) throws IOException {
            file = Files.createFile(folder.resolve(name));
        }
        public OutputStream open() throws IOException { return Files.newOutputStream(file); }
        public byte[] readBack() throws IOException { return Files.readAllBytes(file); }
    }

    private static void restoreInChild(String[] args) throws Exception {
        boolean useKey = args[0].equals("key");
        char[] secret = new DataInputStream(System.in).readUTF().toCharArray();
        byte[] encrypted = Files.readAllBytes(Path.of(args[1]));
        JournalBackup copy = JournalBackup.decode(BackupCrypto.open(encrypted, secret, useKey));
        Store[] clean = {new Store(), new Store(), new Store()};
        copy.restore(clean[0].prefs, clean[1].prefs, clean[2].prefs);

        // Compare durable writes, including report drafts and saved replies, before testing conflict handling.
        Store[] expected = fictionalJournal(Integer.parseInt(args[2]));
        for (int i = 0; i < clean.length; i++) {
            check(expected[i].values.equals(clean[i].disk), "restored store differs at index " + i);
        }
        check(clean[0].prefs.edit().putString(DAY, EDIT).commit(), "later edit failed");
        try {
            copy.restore(clean[0].prefs, clean[1].prefs, clean[2].prefs);
            throw new AssertionError("conflict accepted");
        } catch (JournalBackup.Conflict expectedConflict) {
            check(EDIT.equals(clean[0].disk.get(DAY)), "later edit was lost");
        }
    }

    private static void launchRestore(Path file, int generation, String method, String secret) throws Exception {
        String java = ProcessHandle.current().info().command().orElseThrow();
        Process child = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
            PortableRotationChecks.class.getName(), method, file.toString(), Integer.toString(generation))
            .redirectError(ProcessBuilder.Redirect.INHERIT).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        // Give each child just one disposable credential through a pipe.
        try (DataOutputStream input = new DataOutputStream(child.getOutputStream())) {
            input.writeUTF(secret);
        }
        check(child.waitFor() == 0, "clean restore failed for " + method);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 0) {
            restoreInChild(args);
            return;
        }
        Path folder = Files.createTempDirectory("fictional-rotation-");
        Document[] slots = {new Document(folder, "A"), new Document(folder, "B")};
        File marker = folder.resolve("pending").toFile();
        String key = BackupCrypto.newKey(), password = UUID.randomUUID().toString();
        JSONObject state = new JSONObject();
        try {
            for (int generation = 1; generation <= 3; generation++) {
                Store[] stores = fictionalJournal(generation);
                stores[1].values.put("reminderTime", "07:15");
                byte[] snapshot = JournalBackup.capture(stores[0].prefs, stores[1].prefs, stores[2].prefs).bytes();
                byte[] sealed = BackupCrypto.sealChecked(snapshot, password.toCharArray(), key);
                BackupRotation.write(state, slots, sealed, marker, () -> true, System.currentTimeMillis());
                state = new JSONObject(state.toString());
                check(state.getInt("last") == (generation - 1) % 2, "unexpected slot");
            }
            for (int index = 0; index < slots.length; index++) {
                launchRestore(slots[index].file, 3 - index, "password", password);
                launchRestore(slots[index].file, 3 - index, "key", key);
            }
            System.out.println("PASS A/B/A rotation and four clean JVM restores with later edits preserved");
        } finally {
            for (Document slot : slots) Files.deleteIfExists(slot.file);
            Files.deleteIfExists(marker.toPath());
            Files.delete(folder);
        }
    }
}
