package au.equinoxsolstice.enchiridion.dev;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;

/** Private offline test document, never compiled into the private beta. */
public final class BackupTestDocument extends ContentProvider {
    @Override public boolean onCreate() {return true;}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if(!"/fixture".equals(uri.getPath()) || !getContext().getPackageName().endsWith(".journalqa")) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(new File(getContext().getCacheDir(),"qa-roundtrip.enc"),ParcelFileDescriptor.parseMode(mode));
    }
    @Override public String getType(Uri uri){return "application/octet-stream";}
    @Override public Cursor query(Uri u,String[] p,String w,String[] args,String order){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String where,String[] args){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String where,String[] args){throw new UnsupportedOperationException();}
}
