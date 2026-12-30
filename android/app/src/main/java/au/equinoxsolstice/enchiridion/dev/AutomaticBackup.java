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
    private static final int PREPARE = 4102;
    private static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final String ALIAS = "enchiridion.automatic.v1";
    private volatile JobParameters running;
    private volatile JobParameters preparation;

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

    // Prepare one file header while the app is in use. This work never reads a
    // journal and runs separately so it cannot block an interactive restore.
    private static final java.util.concurrent.atomic.AtomicBoolean preparing =
        new java.util.concurrent.atomic.AtomicBoolean();

    static void prepareNext(Context owner) {
        if (!available(owner) || !preparing.compareAndSet(false, true)) return;
        Context context = owner.getApplicationContext();
        new Thread(() -> {
            try {
                JSONObject snapshot = load(context);
                if (snapshot == null || snapshot.has("prepared")) return;
                String protectedHeader = protectHeader(snapshot, withCredentials(context, snapshot, true), false);
                // Publish on the same queue as rotation and disable. A slow calculation
                // must never restore an old schedule or replace a more recent receipt.
                BackupActivity.WORK.execute(() -> {
                    try {
                        JSONObject current = load(context);
                        if (stillPending(current, snapshot)) {
                            current.remove("candidate");
                            store(context, current.put("prepared", protectedHeader));
                        }
                    } catch (Exception unavailable) { /* Normal full sealing remains available. */ }
                });
            } catch (Exception unavailable) { /* Recheck on the next visit. */ }
            finally { preparing.set(false); }
        }, "PrepareNextBackup").start();
    }

    // Bind the prepared header to this exact pair AND its stored credentials.
    // A different password or a newly created schedule invalidates it.
    private static byte[] headerBinding(JSONObject state) throws Exception {
        return ("prepared-v1\n" + Base64.getEncoder().encodeToString(binding(state))
            + "\n" + state.getString("iv") + "\n" + state.getString("wrapped")).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] headerPurpose(JSONObject state, boolean candidate) throws Exception {
        // Existing prepared headers keep their original binding. An unfinished
        // header cannot be promoted by copying it into the ready field.
        if (!candidate) return headerBinding(state);
        return ("candidate-v1\n" + Base64.getEncoder().encodeToString(headerBinding(state)))
            .getBytes(StandardCharsets.UTF_8);
    }

    private static String protectHeader(JSONObject state, byte[] header, boolean candidate) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, keyStore().getKey(ALIAS, null));
        cipher.updateAAD(headerPurpose(state, candidate));
        byte[] encrypted = cipher.doFinal(header);
        byte[] iv = cipher.getIV();
        if (iv.length != 12) throw new IOException();
        return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + encrypted.length)
            .put(iv).put(encrypted).array());
    }

    private static byte[] takeHeader(Context context, JSONObject state) throws Exception {
        if (!state.has("prepared")) return null;
        String protectedHeader = state.optString("prepared");
        state.remove("prepared");
        // A crash after this point may waste a header but must not reuse a file key.
        store(context, state);
        return readHeader(state, protectedHeader, false);
    }

    private static byte[] readHeader(JSONObject state, String protectedHeader, boolean candidate) throws Exception {
        try {
            byte[] bytes = Base64.getDecoder().decode(protectedHeader);
            if (bytes.length < 28) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keyStore().getKey(ALIAS, null), new GCMParameterSpec(128, bytes, 0, 12));
            cipher.updateAAD(headerPurpose(state, candidate));
            return cipher.doFinal(bytes, 12, bytes.length - 12);
        } catch (java.security.GeneralSecurityException | IllegalArgumentException invalid) {
            return null; // Discard the whole optimisation. Never trust an unverified header.
        }
    }

    static byte[] seal(Context context, JSONObject state) throws Exception {
        return withCredentials(context, state, false);
    }

    private static byte[] withCredentials(Context context, JSONObject state, boolean prepareOnly) throws Exception {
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
            if (prepareOnly) return prepareWithCheckpoint(context, state, pass, key);
            JournalData data = new JournalData(context);
            JournalBackup snapshot = JournalBackup.capture(data.notes, data.settings, context.getSharedPreferences("ai-summaries", MODE_PRIVATE));
            if (!snapshot.hasJournalRecords()) throw new EmptyJournal();
            journal = snapshot.bytes();
            byte[] header = takeHeader(context, state);
            if (header == null) header = finishOnWriter(context, state, pass, key);
            char[] recovery = key.toCharArray();
            try { return BackupCrypto.sealPrepared(journal, header, recovery); }
            finally { Arrays.fill(recovery, (char)0); }
        } finally {
            Arrays.fill(decoded, (byte)0);
            Arrays.fill(pass, (char)0);
            if (journal != null) Arrays.fill(journal, (byte)0);
        }
    }

    // A daily write can take over unfinished preparation. A late worker
    // may publish only the exact candidate that is still on disk.
    private static boolean stillPending(JSONObject current, JSONObject snapshot) throws Exception {
        return current != null && !current.has("prepared") && snapshot.has("candidate")
            && snapshot.getString("candidate").equals(current.optString("candidate"))
            && Arrays.equals(headerBinding(current), headerBinding(snapshot));
    }

    // This path already runs on the serial writer. Never wait on its own queue.
    private static byte[] finishOnWriter(Context context, JSONObject state, char[] pass, String key)
            throws Exception {
        byte[] candidate = readHeader(state, state.optString("candidate"), true);
        if (candidate == null) {
            candidate = BackupCrypto.beginHeader(pass, key);
            store(context, state.put("candidate", protectHeader(state, candidate, true)));
        }
        byte[] checked = BackupCrypto.checkHeader(candidate, pass, key);
        state.remove("candidate");
        store(context, state);
        return checked;
    }

    // Only preparation threads may wait for the serial queue. The backup
    // writer never waits for them. Save progress before the second slow step.
    private static byte[] prepareWithCheckpoint(Context context, JSONObject snapshot, char[] pass, String key)
            throws Exception {
        byte[] candidate = readHeader(snapshot, snapshot.optString("candidate"), true);
        if (candidate == null) {
            candidate = BackupCrypto.beginHeader(pass, key);
            String encrypted = protectHeader(snapshot, candidate, true);
            BackupActivity.WORK.submit(() -> {
                JSONObject current = load(context);
                if (current == null || current.has("prepared")
                        || !Arrays.equals(headerBinding(current), headerBinding(snapshot))) {
                    throw new IOException("Schedule changed during preparation");
                }
                store(context, current.put("candidate", encrypted));
                return null;
            }).get();
            snapshot.put("candidate", encrypted);
        }
        return BackupCrypto.checkHeader(candidate, pass, key);
    }

    // 3. Register a daily job only after the owner has verified the recovery key.
    // The permissions cover just the two documents chosen in the system picker.
    static void enable(Context context, Uri firstFile, Uri secondFile, char[] pass, String key, String id) throws Exception {
        enable(context, firstFile, secondFile, pass, key, id, null);
    }

    static void enable(Context context, Uri firstFile, Uri secondFile, char[] pass, String key, String id,
                       String[] suggestedNames) throws Exception {
        if (!available(context) || firstFile.equals(secondFile) || load(context) != null) throw new IOException();
        JSONObject state = new JSONObject().put("id", id).put("file0", firstFile.toString()).put("file1", secondFile.toString());
        if (suggestedNames != null) state.put("name0", suggestedNames[0]).put("name1", suggestedNames[1]);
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

    // Renew the Android registration only. Keep both documents, the device key and
    // the original readback time. Recheck the pair after the lock prompt returns.
    static synchronized boolean renewSchedule(Context context, String expectedId) throws Exception {
        JSONObject state = load(context);
        if (!available(context) || state == null || expectedId == null || expectedId.isEmpty()
                || !expectedId.equals(state.getString("id"))) throw new IOException("Backup pair changed");
        if (scheduled(context) && !BackupRotation.stale(state.optLong("verified"), System.currentTimeMillis()))
            return false;
        scheduleDaily(context, expectedId);
        JobInfo job = context.getSystemService(JobScheduler.class).getPendingJob(JOB);
        if (job == null || !job.isPeriodic() || !expectedId.equals(job.getExtras().getString("id")))
            throw new IOException("Schedule not confirmed");
        return true;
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
        context.getSystemService(JobScheduler.class).cancel(PREPARE);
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

    // A temporary picker grant disappears when the activity exits. Both
    // documents must have durable read AND write access before rotating.
    static boolean hasAccess(Context context, JSONObject state, int slot) throws Exception {
        Uri wanted = Uri.parse(state.getString("file" + slot));
        for (UriPermission grant : context.getContentResolver().getPersistedUriPermissions()) {
            if (wanted.equals(grant.getUri()) && grant.isReadPermission() && grant.isWritePermission()) return true;
        }
        return false;
    }

    // The picker lets the owner re-authorise the original document only.
    // Never substitute another file, even one with the same display name.
    static void reconnect(Context context, String id, int slot, Uri selected, int flags) throws Exception {
        JSONObject state = load(context);
        int needed = ACCESS | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
        if (state == null || (flags & needed) != needed || (slot != 0 && slot != 1)
                || !state.getString("id").equals(id) || selected == null
                || !state.getString("file" + slot).equals(selected.toString())) throw new IOException();
        byte[] bytes = file(context.getContentResolver(), selected).readBack();
        if (!BackupRotation.matchesDocument(state, slot, bytes)) throw new IOException();
        context.getContentResolver().takePersistableUriPermission(selected, ACCESS);
        if (!hasAccess(context, state, slot)) throw new IOException();
        // Keep the last attempt and verified timestamp unchanged until a new
        // backup passes readback. Reconnecting must never write a document.
    }

    // A storage provider can issue a new address for the same verified bytes.
    // This is a separate, explicit decision from reconnecting an existing grant.
    // Never offer it for an empty, unverified, or partly written backup.
    static boolean matchesNewAddress(Context context, JSONObject state, int slot, Uri selected, int flags)
            throws Exception {
        int required = ACCESS | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
        if (selected == null || (flags & required) != required || (slot != 0 && slot != 1)
                || !"content".equals(selected.getScheme()) || state.has("pendingWrite")
                || hasAccess(context, state, slot) || !hasAccess(context, state, 1 - slot)) return false;
        Uri previous = Uri.parse(state.getString("file" + slot));
        Uri other = Uri.parse(state.getString("file" + (1 - slot)));
        if (selected.equals(previous) || selected.equals(other) || selected.getAuthority() == null
                || !selected.getAuthority().equals(previous.getAuthority())
                || !selected.getAuthority().equals(other.getAuthority())) return false;
        ContentResolver resolver = context.getContentResolver();
        String[] columns = {android.provider.OpenableColumns.DISPLAY_NAME};
        try (android.database.Cursor result = resolver.query(selected, columns, null, null, null)) {
            if (result == null || result.getCount() != 1 || !result.moveToFirst()
                    || !BackupNames.suggestion(state, slot).equals(result.getString(0))) return false;
        }
        return BackupRotation.matchesPair(state, slot, file(resolver, selected).readBack(), file(resolver, other).readBack());
    }

    // Use the existing Keystore key. Replacing that key would make the original
    // settings unreadable if Android stopped before the new receipt reached disk.
    static JSONObject withNewAddress(JSONObject before, int slot, Uri selected, java.security.Key key) throws Exception {
        JSONObject next = new JSONObject(before.toString());
        next.put("file" + slot, selected.toString());
        next.remove("prepared");
        next.remove("candidate");
        Cipher open = Cipher.getInstance("AES/GCM/NoPadding");
        open.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, Base64.getDecoder().decode(before.getString("iv"))));
        open.updateAAD(binding(before));
        byte[] plain = open.doFinal(Base64.getDecoder().decode(before.getString("wrapped")));
        byte[] check = null;
        try {
            Cipher seal = Cipher.getInstance("AES/GCM/NoPadding");
            seal.init(Cipher.ENCRYPT_MODE, key);
            seal.updateAAD(binding(next));
            byte[] sealed = seal.doFinal(plain);
            next.put("wrapped", Base64.getEncoder().encodeToString(sealed));
            next.put("iv", Base64.getEncoder().encodeToString(seal.getIV()));
            open.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, seal.getIV()));
            open.updateAAD(binding(next));
            check = open.doFinal(sealed);
            if (!java.security.MessageDigest.isEqual(plain, check)) throw new IOException();
            return next;
        } finally {
            Arrays.fill(plain, (byte)0);
            if (check != null) Arrays.fill(check, (byte)0);
        }
    }

    // Called on the serial backup queue after the owner approves this specific
    // destination. The check is repeated because the file could have changed.
    static void approveNewAddress(Context context, JSONObject reviewed, int slot, Uri selected, int flags)
            throws Exception {
        JSONObject current = load(context);
        if (current == null || !context.getSystemService(KeyguardManager.class).isDeviceSecure()
                || !Arrays.equals(headerBinding(reviewed), headerBinding(current))
                || !reviewed.getString("hash0").equals(current.getString("hash0"))
                || !reviewed.getString("hash1").equals(current.getString("hash1"))
                || !matchesNewAddress(context, current, slot, selected, flags)) throw new IOException();
        JSONObject next = withNewAddress(current, slot, selected, keyStore().getKey(ALIAS, null));
        context.getContentResolver().takePersistableUriPermission(selected, ACCESS);
        if (!hasAccess(context, next, slot)) throw new IOException();
        store(context, next);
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
        if (!hasAccess(context, state, 0) || !hasAccess(context, state, 1)) {
            store(context, state.put("status", "access"));
            return false;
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
        try {
            BackupRotation.write(state, files, encryptedJournal, marker, active, System.currentTimeMillis(),
                pending -> store(context, pending));
        } catch (SecurityException denied) {
            // Android can withdraw either document grant after setup. Keep the last
            // verified receipt and never treat a permission failure as a new copy.
            store(context, state.put("status", "access"));
            return false;
        }
        store(context, state.put("status","checked"));
        return false;
    }

    // The next header can take longer than Android keeps a finished process
    // alive. Give it its own persisted job, with no network requirement.
    // This never replaces the daily job or changes the last backup receipt.
    static boolean schedulePreparation(Context context, String id) {
        try {
            PersistableBundle extras = new PersistableBundle();
            extras.putString("id", id);
            JobInfo job = new JobInfo.Builder(PREPARE, new ComponentName(context, AutomaticBackup.class))
                .setExtras(extras).setPersisted(true).setMinimumLatency(TimeUnit.MINUTES.toMillis(1))
                .setBackoffCriteria(TimeUnit.MINUTES.toMillis(1), JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build();
            return context.getSystemService(JobScheduler.class).schedule(job) == JobScheduler.RESULT_SUCCESS;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    // Do the slow work off the shared queue so interactive recovery still works.
    // Publish only on the queue and only if the same pair is still authorised.
    private void prepareInBackground(JobParameters params) {
        if (!preparing.compareAndSet(false, true)) {
            finishPreparation(params, true);
            return;
        }
        try {
            JSONObject snapshot = load(this);
            String id = params.getExtras().getString("id", "");
            if (preparation != params || snapshot == null || snapshot.has("prepared")
                    || !id.equals(snapshot.getString("id"))
                    || !hasAccess(this, snapshot, 0) || !hasAccess(this, snapshot, 1)) {
                preparing.set(false);
                finishPreparation(params, false);
                return;
            }
            String header = protectHeader(snapshot, withCredentials(this, snapshot, true), false);
            BackupActivity.WORK.execute(() -> {
                try {
                    JSONObject current = load(this);
                    if (preparation == params && stillPending(current, snapshot)) {
                        current.remove("candidate");
                        store(this, current.put("prepared", header));
                    }
                } catch (Exception unavailable) { /* Daily full sealing remains available. */ }
                finally {
                    preparing.set(false);
                    finishPreparation(params, false);
                }
            });
        } catch (Exception unavailable) {
            preparing.set(false);
            finishPreparation(params, false);
        }
    }

    private void finishPreparation(JobParameters params, boolean retry) {
        new android.os.Handler(getMainLooper()).post(() -> {
            if (preparation != params) return;
            preparation = null;
            jobFinished(params, retry);
        });
    }

    // 5. Android calls these methods on the main thread. Do slow work on
    // the shared backup queue so the journal stays responsive.
    @Override public boolean onStartJob(JobParameters params) {
        if (params.getJobId() == PREPARE) {
            preparation = params;
            new Thread(() -> prepareInBackground(params), "PrepareScheduledBackup").start();
            return true;
        }
        if (params.getJobId() != JOB) return false;
        running = params;
        BackupActivity.WORK.execute(() -> {
            boolean retry = false;
            try {
                String id = params.getExtras().getString("id","");
                retry = runBackup(this, id, () -> running == params);
                JSONObject after = load(this);
                if (running == params && !retry && after != null && id.equals(after.optString("id"))
                        && "checked".equals(after.optString("status")) && !after.has("prepared")
                        && !schedulePreparation(this, id)) prepareNext(this);
            }
            catch (Exception ignored) { /* No verified timestamp is advanced. */ }
            finally {
                boolean retryRequested = retry;
                new android.os.Handler(getMainLooper()).post(() -> {
                    if (running != params) return;
                    running = null;
                    jobFinished(params, retryRequested);
                });
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        // Android can provide a different Java object for the stop callback.
        if (params.getJobId() == JOB) running = null;
        if (params.getJobId() == PREPARE) preparation = null;
        return true;
    }
}
