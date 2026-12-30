package au.equinoxsolstice.enchiridion.dev;

import java.io.*;
import java.nio.file.*;
import java.util.Arrays;

/** All files belong to this run. No journal, phone or storage account required. */
public final class ManualBackupChecks {
    private static final byte[] COPY = {4, 7, 6};
    private static int checks;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    private static final class Store implements ManualBackup.Target<String> {
        final File marker;
        final String fault;
        int writes, reads, publications;
        byte[] document;

        Store(File marker, String fault) { this.marker = marker; this.fault = fault; }

        public void create(byte[] bytes) throws IOException {
            check(marker.isFile(), "warning before creating a document");
            writes++;
            if (fault.equals("denied")) throw new SecurityException();
            if (fault.equals("full")) throw new IOException();
            document = fault.equals("short") ? new byte[]{4} : bytes.clone();
        }

        public InputStream read() throws IOException {
            reads++;
            check(marker.isFile() && reads == publications + 1, "check each side of publication with warning present");
            if (fault.equals("offline") && reads == 2) throw new IOException();
            if (fault.equals("missing")) return null;
            return new ByteArrayInputStream(document);
        }

        public String publish() throws IOException {
            check(reads == 1 && marker.isFile(), "pending copy checked before publication");
            publications++;
            if (fault.equals("rejected")) throw new IOException();
            if (fault.equals("changed")) document = new byte[]{4, 7, 8};
            if (fault.equals("longer")) document = new byte[]{4, 7, 6, 1};
            return "new document";
        }
    }

    private static void failAndRetry(File cache, File marker, String fault, int reads, int published) throws Exception {
        Store store = new Store(marker, fault);
        try {
            ManualBackup.save(cache, marker, COPY, store);
            throw new AssertionError("Accepted " + fault);
        } catch (IOException | SecurityException expected) {
            check(store.writes == 1 && store.reads == reads && store.publications == published, fault + " reached intended fault");
            check(marker.isFile() && marker.length() == 0, "failure keeps warning without private data");
            check(cache.list().length == 0, "private stage removed on failure");
        }
        Store retry = new Store(marker, "ok");
        String saved = ManualBackup.save(cache, marker, COPY, retry);
        check(saved.equals("new document") && retry.writes == 1 && retry.reads == 2 && retry.publications == 1,
            "retry creates a new copy and verifies it twice");
        check(!marker.exists() && cache.list().length == 0, "success clears warning and staging file");
    }

    public static void main(String[] args) throws Exception {
        Path folder = Files.createTempDirectory("manual-copy-");
        File cache = Files.createDirectory(folder.resolve("cache")).toFile();
        File marker = folder.resolve("warning").toFile();
        Store unused = new Store(marker, "ok");
        try {
            ManualBackup.save(folder.resolve("absent").toFile(), marker, COPY, unused);
            throw new AssertionError("Missing staging directory accepted");
        } catch (ManualBackup.StagingFailure expected) {
            check(!marker.exists() && unused.writes == 0, "staging failure never touches Downloads");
        }
        failAndRetry(cache, marker, "denied", 0, 0);
        failAndRetry(cache, marker, "full", 0, 0);
        failAndRetry(cache, marker, "short", 1, 0);
        failAndRetry(cache, marker, "missing", 1, 0);
        failAndRetry(cache, marker, "rejected", 1, 1);
        failAndRetry(cache, marker, "changed", 2, 1);
        failAndRetry(cache, marker, "longer", 2, 1);
        failAndRetry(cache, marker, "offline", 2, 1);

        // Android 8 and 9 cannot hide a pending Downloads row. New must mean new even on a collision.
        Path prior = folder.resolve("previous.enc");
        ManualBackup.createExclusive(prior, COPY);
        try {
            ManualBackup.createExclusive(prior, new byte[]{9});
            throw new AssertionError("Replaced previous copy");
        } catch (FileAlreadyExistsException expected) {
            check(Arrays.equals(Files.readAllBytes(prior), COPY), "existing legacy copy preserved");
        }
        Files.delete(prior);
        Files.delete(cache.toPath());
        Files.delete(folder);
        System.out.println("ManualBackupChecks passed " + checks + " checks");
    }
}
