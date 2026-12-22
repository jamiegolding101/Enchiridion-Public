package au.equinoxsolstice.enchiridion.dev;

import java.io.*;
import java.nio.file.Files;

public class BackupWriteTest {
    static final byte[] DATA = {1,2,3};

    static class Provider implements BackupWrite.Destination {
        final String mode;
        boolean closed;
        Provider(String mode) { this.mode = mode; }

        public OutputStream open() throws IOException {
            if (mode.equals("unavailable")) return null;
            if (mode.equals("denied")) throw new SecurityException();
            return new OutputStream() {
                public void write(int b) throws IOException {
                    if (mode.equals("full")) throw new IOException("No space");
                    if (mode.equals("interrupted")) throw new InterruptedIOException();
                }
                public void close() throws IOException {
                    if (mode.equals("close")) throw new IOException();
                    closed = true;
                }
            };
        }

        public byte[] readBack() throws IOException {
            if (!closed) throw new AssertionError("Read before close");
            if (mode.equals("read")) throw new IOException();
            if (mode.equals("short")) return new byte[]{1};
            if (mode.equals("changed")) return new byte[]{1,2,4};
            return DATA.clone();
        }
    }

    public static void main(String[] args) throws IOException {
        File dir = Files.createTempDirectory("backup-test").toFile();
        File marker = new File(dir, "pending");
        for (String mode : new String[]{"unavailable","denied","full","interrupted","close","read","short","changed"}) {
            try {
                BackupWrite.save(marker, DATA, new Provider(mode));
                throw new AssertionError(mode);
            } catch (IOException | SecurityException expected) {
                if (!new File(dir,"pending").isFile() || marker.length()!=0) throw new AssertionError(mode);
            }
            BackupWrite.save(marker, DATA, new Provider("ok"));
            if (marker.exists()) throw new AssertionError("Retry failed");
        }
        Files.delete(dir.toPath());
        System.out.println("8 failure cases and verified retries passed");
    }
}
