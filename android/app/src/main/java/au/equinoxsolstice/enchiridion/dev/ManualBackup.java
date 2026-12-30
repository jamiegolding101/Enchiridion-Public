package au.equinoxsolstice.enchiridion.dev;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Only new manual copies. Scheduled backups have a separate, user-approved rotation policy. */
final class ManualBackup {
    interface Target<T> {
        void create(byte[] encrypted) throws IOException;
        InputStream read() throws IOException;
        T publish() throws IOException;
    }

    static final class StagingFailure extends IOException {
        StagingFailure(Exception cause) { super(cause); }
    }

    static <T> T save(File cache, File marker, byte[] encrypted, Target<T> target) throws IOException {
        // 1. Check a private copy before creating anything in shared storage.
        // Only this temporary file is ours to remove. Never delete an external document on error.
        try {
            if (cache == null || encrypted.length == 0) throw new IOException();
            File temp = File.createTempFile("sealed-", ".tmp", cache);
            try {
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    out.write(encrypted);
                    out.flush();
                    out.getFD().sync();
                }
                compare(new FileInputStream(temp), encrypted);
            } finally {
                Files.deleteIfExists(temp.toPath());
            }
        } catch (IOException | SecurityException failure) {
            throw new StagingFailure(failure);
        }

        // 2. Write the same in-memory bytes. A crash leaves a warning, not a success receipt.
        if (!marker.createNewFile() && !marker.isFile()) throw new IOException();
        target.create(encrypted);
        compare(target.read(), encrypted);

        // 3. Making a pending file visible can itself fail or change its contents.
        T location = target.publish();
        if (location == null) throw new IOException();
        compare(target.read(), encrypted);
        if (!marker.delete()) throw new IOException();
        return location;
    }

    private static void compare(InputStream source, byte[] expected) throws IOException {
        if (source == null) throw new IOException();
        try (InputStream in = source) {
            int offset = 0;
            byte[] block = new byte[16384];
            for (int count; (count = in.read(block)) != -1;) {
                if (count == 0 || count > expected.length - offset) throw new IOException();
                for (int i = 0; i < count; i++) {
                    if (block[i] != expected[offset++]) throw new IOException();
                }
            }
            if (offset != expected.length) throw new IOException();
        }
    }

    // Android 8–9: create and open in a single operation. A separate exists() check could race.
    static void createExclusive(Path path, byte[] encrypted) throws IOException {
        try (FileChannel file = FileChannel.open(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer data = ByteBuffer.wrap(encrypted);
            while (data.hasRemaining()) {
                if (file.write(data) <= 0) throw new IOException();
            }
            file.force(true);
        }
    }
}
