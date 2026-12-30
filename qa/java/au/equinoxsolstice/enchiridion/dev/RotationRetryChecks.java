package au.equinoxsolstice.enchiridion.dev;

import android.app.KeyguardManager;
import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.io.File;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.UUID;
import org.json.JSONObject;

/** Exercise the real automatic backup code without scheduling a job or changing connectivity. */
final class RotationRetryChecks {
    private static final String PACKAGE = "au.equinoxsolstice.enchiridion.play.journalqa";
    private static final String PASSWORD = "Fictional rotation check";
    private static final String KEY = "1234-5678-90ab-cdef-1234-5678-90ab-cdef";

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    // Redirect every store and the schedule file to fresh, disposable test data.
    private static final class Fixture extends ContextWrapper implements AutoCloseable {
        final String prefix = "qa-retry-" + UUID.randomUUID();
        final File folder;
        Fixture(Context base) throws Exception {
            super(base);
            folder = Files.createTempDirectory(base.getCacheDir().toPath(), "retry-").toFile();
        }
        public File getNoBackupFilesDir() { return folder; }
        public SharedPreferences getSharedPreferences(String name, int mode) {
            return getBaseContext().getSharedPreferences(prefix + name, MODE_PRIVATE);
        }
        public void close() throws Exception {
            for (String name : new String[]{"native-journal", "journal-settings", "ai-summaries"})
                getBaseContext().deleteSharedPreferences(prefix + name);
            Files.deleteIfExists(new File(folder, "scheduled-backup.json").toPath());
            Files.deleteIfExists(new File(folder, "automatic-write-pending").toPath());
            Files.delete(folder.toPath());
        }
    }

    // Each test owns two new pending rows. Neither becomes a published download.
    private static final class PendingRow implements AutoCloseable {
        final ContentResolver resolver;
        final Uri uri;
        PendingRow(ContentResolver resolver) {
            this.resolver = resolver;
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, "QA-" + UUID.randomUUID() + ".enc");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            check(uri != null, "reserve private row");
        }
        // Reserving a MediaStore row does not create a readable file on every Android version.
        // Only touch the brand-new pending row returned by this test's insert.
        void initialiseEmpty() throws Exception {
            try (java.io.OutputStream empty = resolver.openOutputStream(uri, "w")) {
                check(empty != null, "create empty test file");
            }
            check(JournalBackup.read(resolver.openInputStream(uri)).length == 0, "check empty file");
        }
        public void close() {
            check(resolver.delete(uri, null, null) == 1, "remove private test row");
        }
    }

    private static byte[] read(Context context, Uri file) throws Exception {
        return JournalBackup.read(context.getContentResolver().openInputStream(file));
    }

    private static void verifyCopy(byte[] encrypted, boolean recovery, Fixture context) throws Exception {
        char[] secret = (recovery ? KEY : PASSWORD).toCharArray();
        JournalBackup copy = JournalBackup.decode(BackupCrypto.open(encrypted, secret, recovery));
        JournalData data = new JournalData(context);
        check(copy.review(data.notes, data.settings, context.getSharedPreferences("ai-summaries", 0))
            .result() == JournalBackup.Comparison.MATCH, "restored contents match this generation");
    }

    private static void exercise(Fixture context, Uri first, Uri second) throws Exception {
        String id = UUID.randomUUID().toString();
        JournalData data = new JournalData(context);
        check(data.notes.edit().putString("day/2024-02-29", "{\"body\":\"Sample A\"}").commit(), "seed first entry");
        JSONObject state = new JSONObject().put("id", id).put("file0", first.toString()).put("file1", second.toString());
        AutomaticBackup.protect(state, PASSWORD.toCharArray(), KEY);
        AutomaticBackup.store(context, state);
        check(!AutomaticBackup.runBackup(context, id, () -> true, () -> true), "initial run");
        JSONObject before = AutomaticBackup.load(context);
        byte[] original = read(context, first);
        check(before.getInt("last") == 0 && before.getString("status").equals("checked"), "A recorded");
        verifyCopy(original, false, context);

        // A newer journal must remain unsaved during an outage. Never advance the receipt.
        check(data.notes.edit().putString("day/2024-02-29", "{\"body\":\"Sample B\"}").commit(), "next entry");
        check(AutomaticBackup.runBackup(context, id, () -> true, () -> false), "request retry");
        JSONObject waiting = AutomaticBackup.load(context);
        check(waiting.getString("status").equals("offline") && waiting.getInt("last") == 0
            && waiting.getLong("verified") == before.getLong("verified") && !waiting.has("hash1"),
            "offline preserves old receipt");
        check(Arrays.equals(original, read(context, first)) && read(context, second).length == 0, "offline writes nothing");

        // A cancelled or superseded job must not use the stored credentials.
        check(!AutomaticBackup.runBackup(context, "stale", () -> true, () -> true), "ignore stale job");
        check(!AutomaticBackup.runBackup(context, id, () -> false, () -> true), "ignore cancelled job");
        check(read(context, second).length == 0 && AutomaticBackup.load(context).getString("status").equals("offline"),
            "no false success before retry");
        check(!AutomaticBackup.runBackup(context, id, () -> true, () -> true), "retry completed");
        JSONObject after = AutomaticBackup.load(context);
        byte[] latest = read(context, second);
        check(after.getString("status").equals("checked") && after.getInt("last") == 1
            && after.getLong("verified") > before.getLong("verified")
            && after.getString("hash1").equals(BackupRotation.hash(latest))
            && Arrays.equals(original, read(context, first)), "only B advanced");
        verifyCopy(latest, false, context);
        verifyCopy(latest, true, context);
    }

    // Register a job only under PlayQA. The separate schedule trial must keep its own timing.
    static void checkRenewal(Context base) throws Exception {
        check(PACKAGE.equals(base.getPackageName()) && !AutomaticBackup.scheduled(base)
            && AutomaticBackup.load(base) == null, "empty PlayQA schedule required");
        android.app.job.JobScheduler jobs = base.getSystemService(android.app.job.JobScheduler.class);
        String id = UUID.randomUUID().toString();
        try (Fixture context = new Fixture(base)) {
            JSONObject current = new JSONObject().put("id", id).put("verified", System.currentTimeMillis())
                .put("file0", "sample-A").put("file1", "sample-B").put("last", 0);
            AutomaticBackup.store(context, current);
            try {
                try {
                    AutomaticBackup.renewSchedule(context, "another-pair");
                    throw new AssertionError("accepted stale confirmation");
                } catch (java.io.IOException expected) {
                    check(!AutomaticBackup.scheduled(base), "reject a changed pair");
                }
                check(AutomaticBackup.renewSchedule(context, id), "replace missing job");
                check(!AutomaticBackup.renewSchedule(context, id), "preserve a healthy job");
                current.put("verified", 1L);
                AutomaticBackup.store(context, current);
                check(AutomaticBackup.renewSchedule(context, id), "replace stale job");
                check(AutomaticBackup.load(context).toString().equals(current.toString()), "receipt unchanged");
                android.app.job.JobInfo job = jobs.getPendingJob(4101);
                check(job != null && job.isPersisted() && job.isPeriodic()
                    && job.getIntervalMillis() == java.util.concurrent.TimeUnit.DAYS.toMillis(1)
                    && job.getFlexMillis() == java.util.concurrent.TimeUnit.HOURS.toMillis(4)
                    && job.getRequiredNetwork() != null, "preserve daily network constraints");
            } finally {
                android.app.job.JobInfo ours = jobs.getPendingJob(4101);
                if (ours != null && id.equals(ours.getExtras().getString("id"))) jobs.cancel(4101);
            }
        }
        check(!AutomaticBackup.scheduled(base) && AutomaticBackup.load(base) == null, "no PlayQA schedule left");
    }

    static void run(Context base) throws Exception {
        check(PACKAGE.equals(base.getPackageName()) && Build.VERSION.SDK_INT >= 29
            && base.checkSelfPermission(android.Manifest.permission.INTERNET) != android.content.pm.PackageManager.PERMISSION_GRANTED,
            "dedicated offline PlayQA only");
        check(base.getSystemService(KeyguardManager.class).isDeviceSecure(), "secure device required");
        // Android scopes keys by app. Refuse to replace any existing PlayQA schedule or key.
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        java.lang.reflect.Field aliasField = AutomaticBackup.class.getDeclaredField("ALIAS");
        aliasField.setAccessible(true);
        String alias = (String) aliasField.get(null);
        check(!keys.containsAlias(alias) && AutomaticBackup.load(base) == null && !AutomaticBackup.scheduled(base),
            "existing QA schedule must remain intact");
        try (Fixture context = new Fixture(base);
             PendingRow first = new PendingRow(base.getContentResolver());
             PendingRow second = new PendingRow(base.getContentResolver())) {
            check(!first.uri.equals(second.uri), "distinct rows");
            first.initialiseEmpty();
            second.initialiseEmpty();
            try {
                exercise(context, first.uri, second.uri);
            } finally {
                if (keys.containsAlias(alias)) keys.deleteEntry(alias);
            }
        }
        check(!keys.containsAlias(alias) && !AutomaticBackup.scheduled(base), "no job or key left behind");
    }
}
