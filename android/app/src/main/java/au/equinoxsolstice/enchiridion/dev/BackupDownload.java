package au.equinoxsolstice.enchiridion.dev;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/** Create a fresh Downloads item. No file address from a picker enters this class. */
final class BackupDownload implements ManualBackup.Target<Uri> {
    private final ContentResolver resolver;
    private final String name;
    private Uri row;
    private File legacyFile;
    private boolean published;

    BackupDownload(ContentResolver resolver, String name) {
        this.resolver = resolver;
        this.name = name;
    }

    public void create(byte[] encrypted) throws IOException {
        if (row != null || legacyFile != null || !BackupNames.validManual(name))
            throw new IOException();
        if (Build.VERSION.SDK_INT < 29) {
            // These Android versions lack pending rows. Never open an existing path for output.
            File folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (folder == null || !Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())
                    || (!folder.isDirectory() && !folder.mkdirs()) || !folder.equals(folder.getCanonicalFile()))
                throw new IOException();
            // Check each component before creating the next to reject links outside Downloads.
            for (String component : BackupNames.FOLDER.split("/")) {
                folder = new File(folder, component);
                if (!folder.equals(folder.getCanonicalFile()) || (!folder.isDirectory() && !folder.mkdir())
                        || !folder.equals(folder.getCanonicalFile())) throw new IOException();
            }
            legacyFile = new File(folder, name);
            ManualBackup.createExclusive(legacyFile.toPath(), encrypted);
            return;
        }

        // The system reserves a new row, hidden from other apps until both write and readback succeed.
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + BackupNames.FOLDER);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        row = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (row == null) throw new IOException();
        checkRow(true);
        ParcelFileDescriptor file = resolver.openFileDescriptor(row, "rw");
        if (file == null) throw new IOException();
        try (ParcelFileDescriptor.AutoCloseOutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(file)) {
            if (file.getStatSize() != 0) throw new IOException();
            out.write(encrypted);
            out.flush();
            out.getFD().sync();
        }
    }

    private void checkRow(boolean pending) throws IOException {
        String[] columns = {MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.IS_PENDING, MediaStore.MediaColumns.RELATIVE_PATH};
        try (Cursor cursor = resolver.query(row, columns, null, null, null)) {
            if (cursor == null || cursor.getCount() != 1 || !cursor.moveToFirst() || !name.equals(cursor.getString(0))
                    || !(Environment.DIRECTORY_DOWNLOADS + "/" + BackupNames.FOLDER).equals(cursor.getString(2))
                    || cursor.isNull(1) || cursor.getInt(1) != (pending ? 1 : 0)) throw new IOException();
        }
    }

    public InputStream read() throws IOException {
        if (legacyFile != null) return Files.newInputStream(legacyFile.toPath(), LinkOption.NOFOLLOW_LINKS);
        checkRow(!published);
        return resolver.openInputStream(row);
    }

    public Uri publish() throws IOException {
        // A legacy file URI is internal to the verification shortcut. It never goes in an intent.
        if (legacyFile != null) return Uri.fromFile(legacyFile);
        checkRow(true);
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        if (resolver.update(row, values, null, null) != 1) throw new IOException();
        published = true;
        return row;
    }
}
