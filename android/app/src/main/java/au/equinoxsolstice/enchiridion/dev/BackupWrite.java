package au.equinoxsolstice.enchiridion.dev;

import java.io.*;
import java.security.MessageDigest;

/** Serialised by BackupActivity.WORK. Only a verified retry clears an earlier warning. */
final class BackupWrite {
    interface Destination {
        OutputStream open() throws IOException;
        byte[] readBack() throws IOException;
    }

    static void save(File marker, byte[] bytes, Destination destination) throws IOException {
        // Record uncertainty before touching the provider. Store no URI, keys or journal data.
        if (!marker.createNewFile() && !marker.isFile()) throw new IOException();
        try (OutputStream out = destination.open()) {
            if (out == null) throw new IOException();
            out.write(bytes);
            out.flush();
        }
        // Some providers report failure only on close, or silently truncate the file.
        if (!MessageDigest.isEqual(bytes, destination.readBack())) throw new IOException();
        if (!marker.delete()) throw new IOException();
    }
}
