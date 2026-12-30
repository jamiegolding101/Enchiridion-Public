package au.equinoxsolstice.enchiridion.dev;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;

/** Private offline test document, never compiled into the private beta. */
public final class BackupTestDocument extends ContentProvider {
    enum Fault { ACCESS_DENIED, READ_INTERRUPTED }
    private static Fault nextRead;
    private static volatile Fault delivered;
    private static volatile int reads;
    static volatile File occupied;

    // Only the UI tests replace Downloads. Field checks still exercise Android storage.
    // Route both save readbacks and the later credential checks through the same provider.
    static void usePrivateDownloads(BackupActivity activity) throws ReflectiveOperationException {
        if (!activity.getPackageName().endsWith(".journalqa")) throw new SecurityException();
        File file = new File(activity.getCacheDir(), "qa-manual.enc");
        Uri uri = Uri.parse("content://" + activity.getPackageName() + ".backup/manual");
        java.util.function.Function<String, ManualBackup.Target<Uri>> factory =
                ignored -> new ManualBackup.Target<Uri>() {
                    public void create(byte[] bytes) throws IOException {
                        // A previous unfinished test must be investigated, never overwritten.
                        ManualBackup.createExclusive(file.toPath(), bytes);
                    }
                    public InputStream read() throws IOException {
                        return activity.getContentResolver().openInputStream(uri);
                    }
                    public Uri publish() { return uri; }
                };
        java.lang.reflect.Field target = BackupActivity.class.getDeclaredField("newDownload");
        target.setAccessible(true);
        target.set(activity, factory);
    }

    static synchronized void failNextRead(Fault fault) {
        delivered = null;
        nextRead = fault;
    }

    static int readAttempts() { return reads; }
    static Fault deliveredFault() { return delivered; }

    @Override public boolean onCreate() {return true;}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if (!getContext().getPackageName().endsWith(".journalqa")) throw new FileNotFoundException();
        if ("/manual".equals(uri.getPath())) {
            if (!"r".equals(mode)) throw new FileNotFoundException();
            return openForCheck(new File(getContext().getCacheDir(), "qa-manual.enc"));
        }
        if ("/occupied".equals(uri.getPath())) {
            File previous = occupied;
            if (previous == null) throw new FileNotFoundException();
            return ParcelFileDescriptor.open(previous, ParcelFileDescriptor.parseMode(mode));
        }
        if (!"/fixture".equals(uri.getPath())) throw new FileNotFoundException();
        File file = new File(getContext().getCacheDir(), "qa-roundtrip.enc");
        if ("r".equals(mode)) return openForCheck(file);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode));
    }

    private static synchronized ParcelFileDescriptor openForCheck(File file) throws FileNotFoundException {
        reads++;
        Fault fault = nextRead;
        nextRead = null;
        if (fault == Fault.ACCESS_DENIED) {
            delivered = fault;
            throw new SecurityException();
        }
        if (fault == Fault.READ_INTERRUPTED) return interruptedStream(file);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    // Deliver a real prefix, then signal an I/O error instead of normal end-of-file.
    // Never truncate the original document to simulate a broken connection.
    private static ParcelFileDescriptor interruptedStream(File file) throws FileNotFoundException {
        try {
            int firstByte;
            try (FileInputStream input = new FileInputStream(file)) {
                firstByte = input.read();
            }
            if (firstByte < 0) throw new IOException();
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createReliablePipe();
            try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                out.write(firstByte);
                pipe[1].closeWithError("Interrupted fictional read");
            } catch (IOException failure) {
                pipe[0].close();
                throw failure;
            }
            delivered = Fault.READ_INTERRUPTED;
            return pipe[0];
        } catch (IOException setupFailure) {
            throw new FileNotFoundException();
        }
    }
    @Override public String getType(Uri uri){return "application/octet-stream";}
    @Override public Cursor query(Uri u,String[] p,String w,String[] args,String order){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String where,String[] args){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String where,String[] args){throw new UnsupportedOperationException();}
}
