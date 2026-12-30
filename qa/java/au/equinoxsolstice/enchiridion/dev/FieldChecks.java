package au.equinoxsolstice.enchiridion.dev;

import android.app.job.*;
import android.content.*;
import android.net.*;
import android.os.PersistableBundle;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

/** Spare-phone tests. No fake connectivity supplier or injected file errors. */
final class FieldChecks {
    static final String STORAGE = "au.equinoxsolstice.enchiridion.field.storage";
    private static final String JOURNAL = "au.equinoxsolstice.enchiridion.field.journal";
    static final Uri A = Uri.parse("content://" + STORAGE + "/A");
    static final Uri B = Uri.parse("content://" + STORAGE + "/B");
    private static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final String PASSWORD = "Fictional field test";
    private static final String KEY = "1234-5678-90ab-cdef-1234-5678-90ab-cdef";

    static boolean isFieldApp(Context c) {
        return STORAGE.equals(c.getPackageName()) || JOURNAL.equals(c.getPackageName());
    }
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    private static void grant(Context c, Uri file) {
        c.grantUriPermission(JOURNAL, file, ACCESS | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    }

    // Instrumentation exits through a force-stop. Do not give Android a chance to
    // drop a temporary grant until the recipient confirms it has been retained.
    private static void awaitRetention(Context c) throws Exception {
        long deadline = android.os.SystemClock.elapsedRealtime() + 30000;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            List<UriPermission> grants = c.getContentResolver().getOutgoingPersistedUriPermissions();
            if (grants.size() == 2 && grants.stream().allMatch(g -> g.isReadPermission() && g.isWritePermission())) return;
            Thread.sleep(200);
        }
        throw new AssertionError("recipient did not retain the pair");
    }

    private static void storage(Context c, String phase) throws Exception {
        if ("create".equals(phase)) {
            for (Uri uri : new Uri[]{A, B}) check(FieldFiles.file(c, uri).createNewFile(), "new files only");
        } else if ("offer".equals(phase)) {
            check(FieldFiles.file(c, A).length() == 0 && FieldFiles.file(c, B).length() == 0, "empty pair");
            grant(c, A);
            grant(c, B);
            awaitRetention(c);
        } else if ("revoke".equals(phase)) {
            check(FieldFiles.file(c, A).length() > 0 && FieldFiles.file(c, B).length() == 0, "expected A only");
            c.revokeUriPermission(B, ACCESS);
        } else if ("regrant".equals(phase)) {
            check(FieldFiles.file(c, B).length() == 0, "denied target unchanged");
            grant(c, B);
            awaitRetention(c);
        } else throw new AssertionError("unknown storage phase");
    }

    private static byte[] read(Context c, Uri uri) throws Exception {
        return JournalBackup.read(c.getContentResolver().openInputStream(uri));
    }
    private static void verify(Context c, Uri uri, boolean recovery) throws Exception {
        byte[] bytes = read(c, uri);
        JSONObject state = AutomaticBackup.load(c);
        int slot = uri.equals(A) ? 0 : 1;
        check(state.getInt("last") == slot && "checked".equals(state.getString("status"))
            && BackupRotation.hash(bytes).equals(state.getString("hash" + slot)), "verified receipt");
        JournalBackup copy = JournalBackup.decode(BackupCrypto.open(bytes,
            (recovery ? KEY : PASSWORD).toCharArray(), recovery));
        JournalData data = new JournalData(c);
        check(copy.review(data.notes, data.settings, c.getSharedPreferences("ai-summaries", 0)).result()
            == JournalBackup.Comparison.MATCH, "verified fictional contents");
    }
    // Android force-stops the target when instrumentation starts. Request the grants
    // only after that restart, then take them before this process exits.
    private static void waitForGrant(Context c, Uri file) throws Exception {
        waitForGrant(c, file, null);
    }
    private static void waitForGrant(Context c, Uri file, String repairId) throws Exception {
        long end = android.os.SystemClock.elapsedRealtime() + 90000;
        while (android.os.SystemClock.elapsedRealtime() < end) {
            if (c.checkUriPermission(file, android.os.Process.myPid(), android.os.Process.myUid(), ACCESS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                if (repairId == null) c.getContentResolver().takePersistableUriPermission(file, ACCESS);
                else AutomaticBackup.reconnect(c, repairId, 1, file, ACCESS | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("waiting for field storage grant");
    }

    private static void seed(Context c, String value) {
        check(new JournalData(c).notes.edit().putString("day/2024-02-29",
            "{\"body\":\"" + value + "\"}").commit(), "save sample");
    }
    static void run(Context c, String phase) throws Exception {
        check(isFieldApp(c) && "T450H".equals(android.os.Build.MODEL)
            && c.checkSelfPermission(android.Manifest.permission.INTERNET) != 0, "offline spare QA only");
        if (STORAGE.equals(c.getPackageName())) {
            storage(c, phase);
            return;
        }
        JSONObject state = AutomaticBackup.load(c);
        if ("seed".equals(phase)) {
            check(state == null && !AutomaticBackup.scheduled(c), "new journal only");
            waitForGrant(c, A);
            waitForGrant(c, B);
            seed(c, "Sample A");
            String id = UUID.randomUUID().toString();
            AutomaticBackup.enable(c, A, B, PASSWORD.toCharArray(), KEY, id);
            // Do not leave a periodic job in the temporary field package.
            c.getSystemService(JobScheduler.class).cancel(4101);
            check(!AutomaticBackup.runBackup(c, id, () -> true), "online for first copy");
            verify(c, A, false);
            seed(c, "Sample B");
            return;
        }
        String id = state.getString("id");
        check(BackupRotation.hash(read(c, A)).equals(state.getString("hash0")), "keep original A");
        if ("prepare".equals(phase)) {
            // The foreground work must finish without reading the upcoming edit.
            AutomaticBackup.prepareNext(c);
            long deadline = android.os.SystemClock.elapsedRealtime() + 180000;
            while (!AutomaticBackup.load(c).has("prepared") && android.os.SystemClock.elapsedRealtime() < deadline)
                Thread.sleep(250);
            JSONObject ready = AutomaticBackup.load(c);
            check(ready.has("prepared") && ready.getLong("verified") == state.getLong("verified")
                && ready.getInt("last") == state.getInt("last"), "preparation leaves receipts alone");
            seed(c, "Created after preparation " + state.getInt("last"));
            check(c.getSharedPreferences("qa-preparation", 0).edit()
                .putInt("pid", android.os.Process.myPid())
                .putString("previous", BackupRotation.hash(ready.getString("prepared").getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .commit(), "remember only the header fingerprint");
        } else if ("consumed".equals(phase)) {
            SharedPreferences info = c.getSharedPreferences("qa-preparation", 0);
            check(info.getInt("pid", -1) > 0 && info.getInt("pid", -1) != android.os.Process.myPid(),
                "preparation process must have exited");
            check(!state.has("prepared") || !info.getString("previous", "").equals(
                BackupRotation.hash(state.getString("prepared").getBytes(java.nio.charset.StandardCharsets.UTF_8))),
                "never reuse the prepared key");
            check(!Arrays.equals(Arrays.copyOf(read(c, A), 140), Arrays.copyOf(read(c, B), 140)),
                "each slot uses a distinct portable header");
        } else if ("before-retry".equals(phase)) {
            check("unconfirmed".equals(state.getString("status")) && state.getInt("last") == 1
                && !AutomaticBackup.scheduled(c), "expected stopped test job");
            byte[] older = read(c, A);
            byte[] latest = read(c, B);
            check(BackupRotation.hash(latest).equals(state.getString("hash1")), "B unchanged");
            JournalBackup.decode(BackupCrypto.open(older, KEY.toCharArray(), true));
            JournalBackup.decode(BackupCrypto.open(latest, KEY.toCharArray(), true));
        } else if ("persisted".equals(phase)) {
            check(c.getContentResolver().getPersistedUriPermissions().size() == 2
                && read(c, B).length == 0, "both grants persisted across restart");
        } else if ("denied".equals(phase)) {
            try {
                read(c, B);
                throw new AssertionError("B still readable");
            } catch (SecurityException expected) { /* Android enforced the revocation. */ }
            check(!AutomaticBackup.runBackup(c, id, () -> true), "no blind retries on access loss");
            JSONObject after = AutomaticBackup.load(c);
            check(after.getString("status").equals("access") && after.getInt("last") == 0
                && !after.has("hash1") && after.getLong("verified") == state.getLong("verified")
                && BackupRotation.hash(read(c, A)).equals(state.getString("hash0")), "preserve A and time");
        } else if ("ready".equals(phase)) {
            try {
                AutomaticBackup.reconnect(c, id, 1, A, ACCESS | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                throw new AssertionError("accepted the wrong original");
            } catch (IOException expected) { /* A can never replace B. */ }
            waitForGrant(c, B, id);
            check(read(c, B).length == 0 && "access".equals(state.getString("status")), "ready for retry");
        } else if ("schedule-preparation".equals(phase)) {
            check(!AutomaticBackup.scheduled(c) && !state.has("prepared"), "new preparation needed");
            check(AutomaticBackup.schedulePreparation(c, id), "preparation queued");
        } else if ("background-copy".equals(phase)) {
            check(!AutomaticBackup.scheduled(c) && state.has("prepared"), "require prepared header");
            seed(c, "Edited after scheduled preparation " + state.getInt("last"));
            PersistableBundle extras = new PersistableBundle();
            extras.putString("id", id);
            JobInfo job = new JobInfo.Builder(4101, new ComponentName(c, AutomaticBackup.class))
                .setExtras(extras).setMinimumLatency(4000).setOverrideDeadline(15000)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build();
            check(c.getSystemService(JobScheduler.class).schedule(job) == JobScheduler.RESULT_SUCCESS,
                "backup queued");
        } else if ("constrained".equals(phase)) {
            // Match the production network constraint. The last copy must survive
            // an offline attempt and the next automatic rotation.
            check(c.getSystemService(ConnectivityManager.class).getActiveNetwork() == null, "offline first");
            check(!AutomaticBackup.scheduled(c) && "checked".equals(state.getString("status")), "no previous retry");
            if (state.getInt("last") == 1) {
                check(BackupRotation.hash(read(c, B)).equals(state.getString("hash1")), "keep verified B");
            } else {
                check(read(c, B).length == 0 && !state.has("hash1"), "new B must be empty");
            }
            seed(c, "Updated while offline " + state.getInt("last"));
            check(AutomaticBackup.runBackup(c, id, () -> true), "offline retry requested");
            PersistableBundle extras = new PersistableBundle();
            extras.putString("id", id);
            JobInfo pending = new JobInfo.Builder(4101, new ComponentName(c, AutomaticBackup.class))
                .setExtras(extras).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(1000).build();
            check(c.getSystemService(JobScheduler.class).schedule(pending) == JobScheduler.RESULT_SUCCESS,
                "Android accepted network-constrained work");
        } else if ("verify-next".equals(phase)) {
            check(!AutomaticBackup.scheduled(c) && BackupRotation.hash(read(c, B)).equals(state.getString("hash1")),
                "B preserved after background retry");
            verify(c, A, true);
            verify(c, A, false);
        } else if ("queue".equals(phase) || "observe".equals(phase)) {
            check(c.getSystemService(ConnectivityManager.class).getActiveNetwork() == null, "disconnect first");
            check(read(c, B).length == 0 && !AutomaticBackup.scheduled(c), "no previous retry");
            PersistableBundle extras = new PersistableBundle();
            extras.putString("id", id);
            // The daily job normally waits for connectivity. This one-off job deliberately
            // reaches the real offline branch and lets Android handle jobFinished(true).
            JobInfo probe = new JobInfo.Builder(4101, new ComponentName(c, AutomaticBackup.class))
                .setExtras(extras).setMinimumLatency(2000).setOverrideDeadline(6000)
                .setBackoffCriteria(30000, JobInfo.BACKOFF_POLICY_LINEAR).build();
            check(c.getSystemService(JobScheduler.class).schedule(probe) == JobScheduler.RESULT_SUCCESS,
                "submit real job");
            if ("observe".equals(phase)) {
                // Diagnostic comparison only. Keep the instrumentation session alive
                // while Android controls both launches. Never call runBackup here.
                long deadline = android.os.SystemClock.elapsedRealtime() + 300000;
                boolean offline = false;
                while (android.os.SystemClock.elapsedRealtime() < deadline) {
                    JSONObject receipt = AutomaticBackup.load(c);
                    if ("offline".equals(receipt.optString("status"))) {
                        check(receipt.getLong("verified") == state.getLong("verified")
                            && read(c, B).length == 0, "offline attempt never touched B");
                        offline = true;
                    }
                    if ("checked".equals(receipt.optString("status")) && !AutomaticBackup.scheduled(c)) {
                        check(offline && receipt.getInt("last") == 1, "offline followed by B");
                        return;
                    }
                    Thread.sleep(500);
                }
                throw new AssertionError("no diagnostic retry observed");
            }
        } else if ("verify".equals(phase)) {
            check(!AutomaticBackup.scheduled(c), "retry job finished");
            verify(c, B, true);
            verify(c, B, false);
        } else if ("finish".equals(phase)) {
            check(state.has("hash0") && state.has("hash1") && "checked".equals(state.getString("status")), "finished retry");
            AutomaticBackup.disable(c, state);
            check(c.getContentResolver().getPersistedUriPermissions().isEmpty(), "release both grants");
        } else throw new AssertionError("unknown journal phase");
    }
}
