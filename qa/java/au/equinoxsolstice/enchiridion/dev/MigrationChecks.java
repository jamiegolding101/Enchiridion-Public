package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Public fictional credentials only. These three packages never open an owner's journal. */
final class MigrationChecks {
    private static final String BASE = "au.equinoxsolstice.enchiridion.migration.";
    private static final String PASSWORD = "Fictional migration check";
    private static final String KEY = "1234-5678-90ab-cdef-1234-5678-90ab-cdef";

    static boolean accepts(Context c) {
        String name = c.getPackageName();
        return name.equals(BASE + "connected") || name.equals(BASE + "password") || name.equals(BASE + "key")
            || name.equals(BASE + "drive");
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    static void run(Context c, JournalData data, String phase) throws Exception {
        check(accepts(c), "isolated migration only");
        boolean source = c.getPackageName().equals(BASE + "connected");
        boolean online = c.checkSelfPermission("android.permission.INTERNET") == PackageManager.PERMISSION_GRANTED;
        check(source == online, "check installed network permission");
        SharedPreferences ai = c.getSharedPreferences("ai-summaries", 0);
        SharedPreferences marker = c.getSharedPreferences("qa-migration", 0);
        boolean drive = c.getPackageName().equals(BASE + "drive");
        File file = drive ? new File(c.getCacheDir(), "qa-scheduled-in.enc")
            : new File(c.getNoBackupFilesDir(), "migration.enc");
        if ("export".equals(phase) || "restore".equals(phase)) {
            check(data.notes.getAll().isEmpty() && data.settings.getAll().isEmpty() && ai.getAll().isEmpty()
                && marker.getAll().isEmpty() && c.getSharedPreferences("privacy", 0).getAll().isEmpty()
                && AutomaticBackup.load(c) == null, "fresh app storage required");
            if (source) {
                check("export".equals(phase) && !file.exists(), "new source only");
                export(c, data, ai, file);
                return;
            }
            check("restore".equals(phase) && file.isFile(), "replacement input required");
            byte[] encrypted;
            try (FileInputStream stream = new FileInputStream(file)) {
                encrypted = JournalBackup.read(stream);
            }
            boolean key = c.getPackageName().equals(BASE + "key");
            JournalBackup incoming = JournalBackup.decode(BackupCrypto.open(encrypted,
                (key ? KEY : drive ? "Fictional schedule check" : PASSWORD).toCharArray(), key));
            JournalBackup.Review plan = incoming.review(data.notes, data.settings, ai);
            check(plan.result() == JournalBackup.Comparison.MISSING, "empty destination");
            incoming.restore(data.notes, data.settings, ai, plan);
            verify(c, data, ai);
            check(marker.edit().putInt("pid", android.os.Process.myPid()).commit(), "save process");
        } else {
            check("verify".equals(phase) && !source, "verification only");
            int old = marker.getInt("pid", -1);
            check(old > 0 && old != android.os.Process.myPid(), "restart required");
            verify(c, data, ai);
            check(data.settings.edit().putBoolean("tourSeen", true).commit(), "open restored journal");
        }
    }

    private static void export(Context c, JournalData data, SharedPreferences ai, File file) throws Exception {
        // Use the connected app's actual stores and backup writer. No account or network call is needed.
        ReplacementChecks.fixture(c).restore(data.notes, data.settings, ai);
        check(ai.edit().putBoolean("enabled", true).putString("account", "fixture-account-only").commit(),
            "seed local consent");
        check(data.settings.edit().putString("reminderTime", "08:30").commit(), "seed local reminder");
        byte[] plain = JournalBackup.capture(data.notes, data.settings, ai).bytes();
        String payload = new String(plain, StandardCharsets.UTF_8);
        check(!payload.contains("fixture-account-only") && !payload.contains("reminderTime"), "private settings excluded");
        byte[] encrypted = BackupCrypto.sealChecked(plain, PASSWORD.toCharArray(), KEY);
        try (FileOutputStream stream = new FileOutputStream(file)) {
            stream.write(encrypted);
            stream.getFD().sync();
        }
    }

    private static void verify(Context c, JournalData data, SharedPreferences ai) throws Exception {
        // Independently reconstruct the expected records in separate test stores.
        JournalBackup expected = ReplacementChecks.fixture(c);
        check(expected.review(data.notes, data.settings, ai).result() == JournalBackup.Comparison.MATCH,
            "entries, drafts, reports, trackers and saved replies match");
        check(ai.getAll().size() == 1 && ai.contains("summaries") && !data.settings.contains("reminderTime"),
            "no account, consent or reminder transferred");
        check(c.getSharedPreferences("privacy", 0).getAll().isEmpty() && AutomaticBackup.load(c) == null,
            "no source lock or cloud schedule");
    }
}
