package au.equinoxsolstice.enchiridion.dev;

import android.app.Instrumentation;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.pdf.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;

/** Only installed in the separate PDF test app. Never select an existing document. */
public final class PdfPickerChecks extends JournalActivity {
    final CountDownLatch returned = new CountDownLatch(1);
    private Uri selected;
    private byte[] expected;
    private boolean cancelled;

    static String report() {
        StringBuilder text = new StringBuilder("Fictional report   /   First page\n\n");
        text.append("Café · Αθήνα · Привіт · 東京 · مرحبا · नमस्ते\n\n");
        for (int day = 1; day <= 60; day++) {
            text.append("Day ").append(day).append("   A walk by the water after lunch.\n");
        }
        return text.append("End of fictional report\n\n").toString();
    }

    // Keep the real picker and the real save code. Give each test a unique name.
    @Override public void startActivityForResult(Intent intent, int request) {
        if (Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())) {
            if (!"application/pdf".equals(intent.getType())) throw new AssertionError("PDF type");
            intent.putExtra(Intent.EXTRA_TITLE, "Fictional-" + UUID.randomUUID().toString().substring(0,8) + ".pdf");
        }
        super.startActivityForResult(intent, request);
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        try {
            java.lang.reflect.Field field = JournalActivity.class.getDeclaredField("pendingPdf");
            field.setAccessible(true);
            expected = (byte[]) field.get(this);
            cancelled = result == RESULT_CANCELED;
            if (result == RESULT_OK && intent != null) selected = intent.getData();
            super.onActivityResult(request, result, intent);
            if (field.get(this) != null) throw new AssertionError("pending export retained");
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        } finally {
            returned.countDown();
        }
    }

    void checkResult(String phase) throws Exception {
        if (expected == null) throw new AssertionError("no encrypted export");
        if ("pdf-cancel".equals(phase)) {
            if (!cancelled || selected != null) throw new AssertionError("expected cancellation");
            return;
        }
        if (selected == null) throw new AssertionError("no destination");
        boolean drive = "com.google.android.apps.docs.storage".equals(selected.getAuthority());
        boolean local = "com.android.providers.downloads.documents".equals(selected.getAuthority());
        if ("pdf-drive".equals(phase) ? !drive : !local) throw new AssertionError("wrong destination");
        byte[] saved = JournalBackup.read(getContentResolver().openInputStream(selected));
        if (!Arrays.equals(expected, saved)) throw new AssertionError("provider changed bytes");

        // Only retain read access to the exact fictional export while testing readers.
        getContentResolver().takePersistableUriPermission(selected, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        SharedPreferences prefs = getSharedPreferences("pdf-test", MODE_PRIVATE);
        if (!prefs.edit().putString(phase, selected.toString())
                .putString(phase + "-hash", BackupRotation.hash(saved)).commit()) throw new IOException();
        File copy = new File(getFilesDir(), phase + ".pdf");
        try (FileOutputStream out = new FileOutputStream(copy)) { out.write(saved); }
        if (android.os.Build.VERSION.SDK_INT >= 35) checkAndroidReader(copy);
    }

    // Android 15 and later can open password-protected PDFs independently of PDFBox.
    private static void checkAndroidReader(File copy) throws Exception {
        try (ParcelFileDescriptor input = ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer wrong = new PdfRenderer(input, new LoadParams.Builder().setPassword("wrong").build())) {
            throw new AssertionError("wrong password accepted");
        } catch (SecurityException rejected) { /* Required before testing the right password. */ }
        try (PdfRenderer reader = new PdfRenderer(ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY),
                new LoadParams.Builder().setPassword("Fictional PDF check").build())) {
            if (reader.getPageCount() < 2) throw new AssertionError("missing pages");
            Bitmap bitmap = Bitmap.createBitmap(595, 842, Bitmap.Config.ARGB_8888);
            for (int index = 0; index < reader.getPageCount(); index++) {
                try (PdfRenderer.Page page = reader.openPage(index)) {
                    bitmap.eraseColor(android.graphics.Color.WHITE);
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    int marks = 0;
                    for (int y = 105; y < 755; y++)
                        for (int x = 50; x < 545; x++)
                            if (bitmap.getPixel(x,y) != android.graphics.Color.WHITE) marks++;
                    if (marks < 40) throw new AssertionError("empty page");
                }
            }
            bitmap.recycle();
        }
    }

    static void reader(Instrumentation test, String phase) throws Exception {
        Context context = test.getTargetContext();
        ContentResolver resolver = context.getContentResolver();
        SharedPreferences prefs = context.getSharedPreferences("pdf-test", MODE_PRIVATE);
        if ("pdf-release".equals(phase)) {
            for (UriPermission grant : resolver.getPersistedUriPermissions())
                resolver.releasePersistableUriPermission(grant.getUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (!prefs.edit().clear().commit() || !resolver.getPersistedUriPermissions().isEmpty())
                throw new AssertionError("test permissions remain");
            return;
        }
        if (!phase.matches("(files|drive)-(local|drive)")) throw new AssertionError("unknown reader");
        String source = "pdf-" + phase.split("-")[1];
        Uri uri = Uri.parse(prefs.getString(source, ""));
        byte[] bytes = JournalBackup.read(resolver.openInputStream(uri));
        if (!BackupRotation.hash(bytes).equals(prefs.getString(source + "-hash", "")))
            throw new AssertionError("fictional file changed");
        String viewer = phase.startsWith("files-") ? "com.google.android.apps.nbu.files" : "com.google.android.apps.docs";
        android.app.Activity host = test.startActivitySync(new Intent(context, PdfPickerChecks.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        test.runOnMainSync(() -> host.startActivity(new Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/pdf").setPackage(viewer).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)));
        android.os.SystemClock.sleep(2000);
    }
}
