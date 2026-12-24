package au.equinoxsolstice.enchiridion.dev;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.UUID;

/** One encrypted attachment, kept in memory. There is no path from a URI to journal files. */
public final class PatientPdf extends ContentProvider {
    private static final long LIFETIME = 5 * 60_000L;
    private static Uri current;
    private static byte[] attachment;
    private static long expires;

    @Override public boolean onCreate() { return true; }

    static synchronized Intent chooser(Context context, byte[] encrypted) {
        discard(context);
        current = new Uri.Builder().scheme("content").authority(context.getPackageName() + ".patientpdf")
            .appendPath(UUID.randomUUID().toString()).appendPath("Report.pdf").build();
        attachment = encrypted;
        expires = SystemClock.elapsedRealtime() + LIFETIME;
        Uri selected = current;
        Context app = context.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(() -> expire(app, selected), LIFETIME);
        Intent send = new Intent(Intent.ACTION_SEND).setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, selected).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("Report.pdf", selected));
        return Intent.createChooser(send, "Choose your practitioner’s device or agreed app");
    }

    private static synchronized void expire(Context context, Uri selected) {
        if (selected.equals(current)) discard(context);
    }

    static synchronized void discard(Context context) {
        Uri previous = current;
        attachment = null;
        current = null;
        if (previous != null) context.revokeUriPermission(previous, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    // Report only the remaining time. Never expose a file address to the menu.
    static synchronized long remainingMillis() {
        if (current == null) return 0;
        return Math.max(0L, expires - SystemClock.elapsedRealtime());
    }

    private static synchronized byte[] available(Uri uri) {
        if (current == null || !current.equals(uri) || SystemClock.elapsedRealtime() >= expires) return null;
        return attachment;
    }

    @Override public String getType(Uri uri) {
        return available(uri) == null ? null : "application/pdf";
    }

    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
        if (columns == null) columns = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns);
        byte[] bytes = available(uri);
        if (bytes != null) {
            MatrixCursor.RowBuilder row = cursor.newRow();
            for (String column : columns) {
                if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add("Report.pdf");
                else if (OpenableColumns.SIZE.equals(column)) row.add(bytes.length);
                else row.add(null);
            }
        }
        return cursor;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        byte[] bytes = available(uri);
        if (bytes == null || !"r".equals(mode)) throw new FileNotFoundException();
        // Once a reader receives the bytes, no app can recall that copy.
        return openPipeHelper(uri, "application/pdf", null, bytes, (pipe, name, type, options, data) -> {
            try (OutputStream output = new ParcelFileDescriptor.AutoCloseOutputStream(pipe)) {
                output.write(data);
            } catch (IOException cancelled) { /* Receiver closed the stream. Never log report data. */ }
        });
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
}
