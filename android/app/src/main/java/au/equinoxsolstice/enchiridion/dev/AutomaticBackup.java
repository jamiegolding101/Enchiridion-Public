package au.equinoxsolstice.enchiridion.dev;

import android.app.KeyguardManager;
import android.app.job.*;
import android.content.*;
import android.net.*;
import android.os.PersistableBundle;
import android.security.keystore.*;
import android.util.AtomicFile;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** Jobs and interactive writes use the same serial executor as manual backup and restore. */
public final class AutomaticBackup extends JobService {
    private static final int JOB = 4101;
    private static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final String ALIAS = "enchiridion.automatic.v1";
    private volatile JobParameters running;

    static boolean available(Context context) {
        return !context.getPackageName().contains(".offlinepilot");
    }

    // 1. Keep the schedule and last readback result on this phone only.
    // AtomicFile keeps the previous settings intact if a write is interrupted.
    private static AtomicFile config(Context context) {
        return new AtomicFile(new File(context.getNoBackupFilesDir(), "scheduled-backup.json"));
    }

    static synchronized JSONObject load(Context context) throws Exception {
        AtomicFile file = config(context);
        try {
            return new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
        } catch (FileNotFoundException e) {
            if (file.getBaseFile().exists()) throw e;
            return null;
        }
    }

    static synchronized void store(Context context, JSONObject state) throws Exception {
        AtomicFile file = config(context);
        byte[] bytes = state.toString().getBytes(StandardCharsets.UTF_8);
        FileOutputStream out = file.startWrite();
        try {
            out.write(bytes);
            out.getFD().sync();
            file.finishWrite(out);
        } catch (IOException e) { file.failWrite(out); throw e; }
        if (!Arrays.equals(file.readFully(), bytes)) throw new IOException();
    }

    // 2. Android holds the device key. A replacement phone opens the portable
    // backup with the owner's passphrase or recovery key, never this device key.
    private static KeyStore keyStore() throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        return keys;
    }

    // Bind the encrypted credentials to this exact pair of file locations.
    private static byte[] binding(JSONObject state) throws Exception {
        return (state.getString("id") + "\n" + state.getString("file0") + "\n" + state.getString("file1"))
            .getBytes(StandardCharsets.UTF_8);
    }

    // The passphrase and recovery key must survive reboots but never leave app storage in plaintext.
    static void protect(JSONObject state, char[] pass, String recovery) throws Exception {
        if (pass.length < 12 || pass.length > 1024) throw new IOException();
        KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, generator.generateKey());
        cipher.updateAAD(binding(state));
        // Save the number of password characters first so we can separate
        // the two secrets again without guessing the recovery key length.
        ByteBuffer plain = ByteBuffer.allocate(Integer.BYTES + Character.BYTES * pass.length + recovery.length());
        try {
            plain.putInt(pass.length);
            for (char ch : pass) plain.putChar(ch);
            plain.put(recovery.getBytes(StandardCharsets.US_ASCII));
            state.put("iv", Base64.getEncoder().encodeToString(cipher.getIV()));
            state.put("wrapped", Base64.getEncoder().encodeToString(cipher.doFinal(plain.array())));
        } finally { Arrays.fill(plain.array(), (byte)0); }
    }

    private static final class EmptyJournal extends IOException { }

    static byte[] seal(Context context, JSONObject state) throws Exception {
        if (!context.getSystemService(KeyguardManager.class).isDeviceSecure()) throw new IOException();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, keyStore().getKey(ALIAS, null),
            new GCMParameterSpec(128, Base64.getDecoder().decode(state.getString("iv"))));
        cipher.updateAAD(binding(state));
        byte[] decoded = cipher.doFinal(Base64.getDecoder().decode(state.getString("wrapped")));
        ByteBuffer secrets = ByteBuffer.wrap(decoded);
        char[] pass = new char[secrets.getInt()];
        byte[] journal = null;
        try {
            for (int index = 0; index < pass.length; index++) pass[index] = secrets.getChar();
            String key = new String(decoded, secrets.position(), secrets.remaining(), StandardCharsets.US_ASCII);
            JournalData data = new JournalData(context);
            JournalBackup snapshot = JournalBackup.capture(data.notes, data.settings, context.getSharedPreferences("ai-summaries", MODE_PRIVATE));
            if (!snapshot.hasJournalRecords()) throw new EmptyJournal();
            journal = snapshot.bytes();
            return BackupCrypto.sealChecked(journal, pass, key);
        } finally {
            Arrays.fill(decoded, (byte)0);
            Arrays.fill(pass, (char)0);
            if (journal != null) Arrays.fill(journal, (byte)0);
        }
    }

    // 3. Register a daily job only after the owner has verified the recovery key.
    // The permissions cover just the two documents chosen in the system picker.
    static void enable(Context context, Uri firstFile, Uri secondFile, char[] pass, String key, String id) throws Exception {
        if (!available(context) || firstFile.equals(secondFile) || load(context) != null) throw new IOException();
        JSONObject state = new JSONObject().put("id", id).put("file0", firstFile.toString()).put("file1", secondFile.toString());
        try {
            for (Uri file : new Uri[]{firstFile, secondFile}) {
                context.getContentResolver().takePersistableUriPermission(file, ACCESS);
            }
            protect(state, pass, key);
            store(context, state);
            scheduleDaily(context, id);
        } catch (Exception setupFailure) {
            disable(context, state);
            throw setupFailure;
        }
    }

    static void scheduleDaily(Context context, String id) throws IOException {
        PersistableBundle extras = new PersistableBundle();
        extras.putString("id", id);
        // Setup already writes A. Give Android the last four hours of each
        // day to run so it cannot immediately queue a duplicate during setup.
        JobInfo info = new JobInfo.Builder(JOB, new ComponentName(context, AutomaticBackup.class))
            .setExtras(extras).setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(TimeUnit.DAYS.toMillis(1), TimeUnit.HOURS.toMillis(4)).build();
        if (context.getSystemService(JobScheduler.class).schedule(info) != JobScheduler.RESULT_SUCCESS)
            throw new IOException("Android declined the daily backup job");
    }

    static void disable(Context context, JSONObject state) throws Exception {
        context.getSystemService(JobScheduler.class).cancel(JOB);
        keyStore().deleteEntry(ALIAS);
        if (state != null) {
            for (int index = 0; index < 2; index++) {
                String location = state.optString("file" + index);
                if (location.isEmpty()) continue;
                try {
                    context.getContentResolver().releasePersistableUriPermission(Uri.parse(location), ACCESS);
                } catch (SecurityException alreadyRevoked) {
                    // The provider already removed access.
                }
            }
        }
        synchronized (AutomaticBackup.class) { config(context).delete(); }
        if (load(context) != null) throw new IOException();
    }

    static boolean scheduled(Context context) {
        return context.getSystemService(JobScheduler.class).getPendingJob(JOB) != null;
    }

    static BackupWrite.Destination file(ContentResolver resolver, Uri uri) {
        return new BackupWrite.Destination() {
            public OutputStream open() throws IOException { return resolver.openOutputStream(uri, "wt"); }
            public byte[] readBack() throws IOException { return JournalBackup.read(resolver.openInputStream(uri)); }
        };
    }

    // 4. Record uncertainty before starting. Only a byte-for-byte readback
    // advances the success time. The provider may still need to sync remotely.
    private static boolean online(Context context) {
        ConnectivityManager network = context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps = network.getNetworkCapabilities(network.getActiveNetwork());
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    static boolean runBackup(Context context, String id, BooleanSupplier active) throws Exception {
        return runBackup(context, id, active, () -> online(context));
    }

    // Return true only when Android should retry before the next daily run.
    static boolean runBackup(Context context, String id, BooleanSupplier active, BooleanSupplier connected) throws Exception {
        JSONObject state = load(context);
        if (!available(context) || state == null || !id.equals(state.getString("id")) || !active.getAsBoolean()) return false;
        state.put("status", "unconfirmed");
        store(context, state);
        if (!connected.getAsBoolean()) {
            store(context, state.put("status","offline"));
            return true;
        }
        BackupWrite.Destination[] files = new BackupWrite.Destination[2];
        for (int index = 0; index < files.length; index++) {
            Uri location = Uri.parse(state.getString("file" + index));
            files[index] = file(context.getContentResolver(), location);
        }
        File marker = new File(context.getNoBackupFilesDir(), "automatic-write-pending");
        byte[] encryptedJournal;
        try {
            encryptedJournal = seal(context, state);
        } catch (EmptyJournal empty) {
            store(context, state.put("status","empty"));
            return false;
        }
        BackupRotation.write(state, files, encryptedJournal, marker, active, System.currentTimeMillis());
        store(context, state.put("status","checked"));
        return false;
    }

    // 5. Android calls these methods on the main thread. Do slow work on
    // the shared backup queue so the journal stays responsive.
    @Override public boolean onStartJob(JobParameters params) {
        running = params;
        BackupActivity.WORK.execute(() -> {
            boolean retry = false;
            try { retry = runBackup(this, params.getExtras().getString("id",""), () -> running == params); }
            catch (Exception ignored) { /* No verified timestamp is advanced. */ }
            finally {
                if (running == params) jobFinished(params, retry);
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        // Android can provide a different Java object for the stop callback.
        if (params.getJobId() == JOB) running = null;
        return true;
    }
}
