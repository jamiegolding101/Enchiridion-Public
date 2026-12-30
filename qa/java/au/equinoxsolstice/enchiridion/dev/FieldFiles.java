package au.equinoxsolstice.enchiridion.dev;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;

/** Non-exported provider. Android grants the other app access to two exact files only. */
public final class FieldFiles extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    static File file(Context c, Uri uri) {
        if (!FieldChecks.STORAGE.equals(c.getPackageName())) throw new SecurityException();
        if (FieldChecks.A.equals(uri)) return new File(c.getFilesDir(), "prepared-A.enc");
        if (FieldChecks.B.equals(uri)) return new File(c.getFilesDir(), "prepared-B.enc");
        throw new SecurityException();
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!mode.equals("r") && !mode.equals("wt")) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(getContext(), uri), ParcelFileDescriptor.parseMode(mode));
    }
    @Override public String getType(Uri uri) { return "application/octet-stream"; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] args, String order) { return null; }
    @Override public int update(Uri u, ContentValues v, String s, String[] args) { return 0; }
    @Override public int delete(Uri u, String s, String[] args) { return 0; }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
}
