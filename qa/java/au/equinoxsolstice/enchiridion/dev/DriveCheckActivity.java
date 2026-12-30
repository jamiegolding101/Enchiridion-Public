package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.TextView;
import java.io.File;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** RecoveryQA can create fixtures. PlayQA only reads a named test file from the expected provider. */
public final class DriveCheckActivity extends Activity {
    private static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final int FIRST = 101, SECOND = 102;
    private final Uri[] files = new Uri[2];
    private final CountDownLatch completed = new CountDownLatch(1);
    private final String prefix = "Enchiridion-QA-" + UUID.randomUUID().toString().substring(0, 8);
    private String stage = "opening picker";
    private String outcome = "cancelled";
    private TextView label;

    static void run(Instrumentation driver, Context context, Bundle result, String expectedHash) throws Exception {
        Intent start = new Intent(context, DriveCheckActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        start.putExtra("expectedHash", expectedHash);
        openPicker(driver, result, start);
    }

    private static final String PLAY = "au.equinoxsolstice.enchiridion.play.journalqa";

    private static boolean scheduledReader(String app) {
        return PLAY.equals(app) || "au.equinoxsolstice.enchiridion.migration.drive".equals(app);
    }

    static void receiveScheduled(Instrumentation driver, Context context, Bundle result,
                                 String hash, String filename) throws Exception {
        if (!scheduledReader(context.getPackageName()) || hash == null || !hash.matches("[0-9a-f]{64}")
                || filename == null || !filename.matches("(Enchiridion-[0-9a-f]{8}-[AB]|[AB]-[0-9]{4}-[0-9]{2}-[0-9]{2})\\.enc")) {
            throw new AssertionError("Missing test receipt");
        }
        Intent start = new Intent(context, DriveCheckActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        start.putExtra("expectedHash", hash).putExtra("expectedName", filename);
        openPicker(driver, result, start);
    }

    static void receiveOneDrive(Instrumentation driver, Context context, Bundle result,
                                String hash, String filename) throws Exception {
        if (!PLAY.equals(context.getPackageName()) || hash == null || !hash.matches("[0-9a-f]{64}")
                || filename == null || !filename.matches("PlayQA-(sample-[a-z0-9]{9}|[a-f0-9]{32})\\.enc")) {
            throw new AssertionError("Missing OneDrive fixture receipt");
        }
        Intent start = new Intent(context, DriveCheckActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        start.putExtra("expectedHash", hash).putExtra("expectedName", filename).putExtra("oneDrive", true);
        openPicker(driver, result, start);
    }

    private boolean usesOneDrive() {
        return PLAY.equals(getPackageName()) && getIntent().getBooleanExtra("oneDrive", false);
    }

    private boolean expectedProvider(Uri uri) {
        if (!"content".equals(uri.getScheme()) || uri.getAuthority() == null) return false;
        if (!usesOneDrive()) return "com.google.android.apps.docs.storage".equals(uri.getAuthority());
        // A display label is not an identity. Android must resolve the selected URI
        // to the Microsoft app. No broad storage or network permission is needed.
        android.content.pm.ProviderInfo source = getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
        return source != null && "com.microsoft.skydrive".equals(source.packageName);
    }

    private static void openPicker(Instrumentation driver, Bundle result, Intent start) throws Exception {
        DriveCheckActivity screen = (DriveCheckActivity)driver.startActivitySync(start);
        try {
            if (!screen.completed.await(6, TimeUnit.MINUTES)) throw new AssertionError("Drive picker timed out");
            result.putString("checks", screen.outcome);
        } finally {
            driver.runOnMainSync(screen::finish);
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        label = new TextView(this);
        label.setTextSize(20);
        label.setPadding(50, 150, 50, 50);
        label.setText("Fictional backup check. Choose Google Drive for both new files.");
        setContentView(label);
        if (state == null && scheduledReader(getPackageName()) && getIntent().getStringExtra("expectedName") != null
                && getIntent().getStringExtra("expectedHash") != null) {
            label.setText("Open only the fictional file " + getIntent().getStringExtra("expectedName"));
            label.post(() -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(usesOneDrive() ? "*/*" : "application/octet-stream")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), 103));
            return;
        }
        if (state != null || !getPackageName().equals("au.equinoxsolstice.enchiridion.restore.journalqa")) {
            finish();
            return;
        }
        if (getIntent().hasExtra("expectedHash") && getIntent().getStringExtra("expectedHash") != null) {
            label.setText("Open the other test phone’s newest fictional Drive file.");
            label.post(() -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 103));
        } else {
            label.post(() -> choose(FIRST));
        }
    }

    private String filename(int request) {
        return prefix + (request == FIRST ? "-A.enc" : "-B.enc");
    }

    private void choose(int request) {
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
            .putExtra(Intent.EXTRA_TITLE, filename(request)), request);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) {
            finishCheck("Cancelled during file selection");
            return;
        }
        try {
            Uri uri = data.getData();
            stage = "checking Drive provider";
            if (!expectedProvider(uri)) throw new SecurityException();
            if (request == 103) {
                label.setText("Checking the other phone’s encrypted copy.");
                BackupActivity.WORK.execute(() -> receiveCopy(uri));
                return;
            }
            if (PLAY.equals(getPackageName())) throw new SecurityException();
            stage = "retaining file permission";
            getContentResolver().takePersistableUriPermission(uri, ACCESS);
            files[request - FIRST] = uri;
            if (request == FIRST) {
                choose(SECOND);
                return;
            }
            if (files[0].equals(files[1])) throw new SecurityException();
            label.setText("Checking three encrypted writes with fictional entries. Keep this screen open.");
            BackupActivity.WORK.execute(this::testRotation);
        } catch (Exception failure) {
            finishCheck(stage + " failed " + failure.getClass().getSimpleName());
        }
    }

    // Accept only the exact encrypted bytes previously verified on the other phone.
    // No journal is opened until the fingerprint matches the supplied test digest.
    private void receiveCopy(Uri uri) {
        try {
            boolean playTest = scheduledReader(getPackageName());
            boolean scheduled = playTest && !usesOneDrive();
            // Do not read a document selected by mistake, even if the provider matches.
            if (playTest) {
                try (android.database.Cursor row = getContentResolver().query(uri,
                        new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (row == null || !row.moveToFirst()
                            || !getIntent().getStringExtra("expectedName").equals(row.getString(0))) {
                        finishCheck(usesOneDrive() ? "Wrong OneDrive fixture" : "Wrong scheduled filename");
                        return;
                    }
                }
            }
            byte[] bytes = JournalBackup.read(getContentResolver().openInputStream(uri));
            StringBuilder digest = new StringBuilder();
            for (byte value : java.security.MessageDigest.getInstance("SHA-256").digest(bytes)) {
                digest.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            }
            if (!digest.toString().equals(getIntent().getStringExtra("expectedHash"))) {
                finishCheck("Different file or older Drive revision");
                return;
            }
            File input = new File(getCacheDir(), scheduled ? "qa-scheduled-in.enc" : "transfer-in.enc");
            if (playTest && !input.createNewFile()) throw new java.io.IOException("Pending input");
            try (java.io.FileOutputStream incoming = new java.io.FileOutputStream(input)) {
                incoming.write(bytes);
            }
            finishCheck(usesOneDrive() ? "Passed direct OneDrive download and exact fingerprint"
                    : "Passed direct Drive download and exact fingerprint");
        } catch (Exception failure) {
            finishCheck("Drive download failed " + failure.getClass().getSimpleName());
        }
    }

    private void testRotation() {
        try {
            stage = "checking new filenames";
            BackupWrite.Destination[] documents = new BackupWrite.Destination[2];
            for (int index = 0; index < files.length; index++) {
                try (android.database.Cursor cursor = getContentResolver().query(files[index],
                        new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (cursor == null || !cursor.moveToFirst() || !filename(FIRST + index).equals(cursor.getString(0)))
                        throw new SecurityException();
                }
                documents[index] = AutomaticBackup.file(getContentResolver(), files[index]);
            }
            byte[] sample = ReplacementChecks.fixture(this).bytes();
            JSONObject state = new JSONObject();
            File marker = new File(getNoBackupFilesDir(), "qa-drive-pending");
            // The third write tests whether Drive will replace A while preserving B.
            for (int attempt = 1; attempt <= 3; attempt++) {
                stage = "rotation " + attempt;
                byte[] encrypted = BackupCrypto.sealChecked(sample, "Fictional transfer check".toCharArray(),
                    "1234-5678-90ab-cdef-1234-5678-90ab-cdef");
                BackupRotation.write(state, documents, encrypted, marker, () -> !isFinishing(), System.currentTimeMillis());
            }
            finishCheck("Passed Drive A/B/A " + prefix + " " + state.getString("hash0") + " " + state.getString("hash1"));
        } catch (Exception failure) {
            finishCheck(stage + " failed " + failure.getClass().getSimpleName());
        }
    }

    private void finishCheck(String message) {
        for (Uri file : files) {
            if (file == null) continue;
            try { getContentResolver().releasePersistableUriPermission(file, ACCESS); }
            catch (SecurityException alreadyReleased) { /* No remaining grant. */ }
        }
        outcome = message;
        completed.countDown();
    }
}
