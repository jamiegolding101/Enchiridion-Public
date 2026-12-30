package au.equinoxsolstice.enchiridion.dev;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.io.*;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.UUID;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.JournalData.Period;

/** Offline instrumentation only. Every record and both credentials are public test fixtures. */
final class ReplacementChecks {
    private static final String PASSWORD="Fictional transfer check";
    private static final String KEY="1234-5678-90ab-cdef-1234-5678-90ab-cdef";
    private static final LocalDate DATE=LocalDate.of(2024,2,29);
    private static final String DAY=Period.DAY.key(DATE);

    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static SharedPreferences[] stores(Context c,String name,boolean reset) {
        SharedPreferences[] result=new SharedPreferences[3];
        for (int i=0;i<3;i++) {
            result[i]=c.getSharedPreferences("qa-transfer-"+name+i,Context.MODE_PRIVATE);
            if (reset) check(result[i].edit().clear().commit(),"prepare synthetic store");
        }
        return result;
    }

    static JournalBackup fixture(Context c) throws Exception {
        SharedPreferences[] source=stores(c,"source",true);
        SharedPreferences.Editor notes=source[0].edit();
        for (Period period:Period.values())
            notes.putString(period.key(DATE),new JSONObject().put("body","Sample 🌿 "+period.name()).toString());
        ReportDraft report=new ReportDraft("report/12345678-1234-4123-8123-123456789012",
            "Fictional report","Sample text","2024-02-29T10:00:00Z");
        check(notes.putString("draft/"+DAY,"{\"body\":\"Unfinished\"}").putString(report.key,report.json()).commit(),"seed notes");
        check(source[1].edit().putString("habits","{\"qa\":\"Walk\"}").putString("unit/qa","km")
            .putString("waterUnit","L").putBoolean("enabled/qa",true).putString("reminderTime","08:30").commit(),"seed settings");
        check(source[2].edit().putString("summaries","[{\"text\":\"Sample\",\"date\":\"2024-02-29\"}]")
            .putBoolean("enabled",true).commit(),"seed summaries");
        return JournalBackup.capture(source[0],source[1],source[2]);
    }

    // Use a real scoped Downloads row. Do not publish it or touch existing files.
    private static byte[] throughDownloads(Context c,byte[] bytes) throws Exception {
        ContentResolver resolver=c.getContentResolver();
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,"Enchiridion-QA-"+UUID.randomUUID()+".enc");
        values.put(MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream");
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        check(uri!=null,"create private provider fixture");
        try {
            File marker=new File(c.getNoBackupFilesDir(),"qa-transfer.pending");
            BackupWrite.save(marker,bytes,new BackupWrite.Destination() {
                public OutputStream open() throws IOException { return resolver.openOutputStream(uri,"wt"); }
                public byte[] readBack() throws IOException { return JournalBackup.read(resolver.openInputStream(uri)); }
            });
            check(!marker.exists(),"completed readback cleared marker");
            return JournalBackup.read(resolver.openInputStream(uri));
        } finally {
            check(resolver.delete(uri,null,null)==1,"remove pending test row");
        }
    }

    private static void verify(JournalBackup expected,SharedPreferences[] target) {
        check(expected.review(target[0],target[1],target[2]).result()==JournalBackup.Comparison.MATCH,"full portable data match");
        check(target[0].getAll().size()==7 && target[1].getAll().size()==4 && target[2].getAll().size()==1,
            "all periods, both drafts, settings and replies without reminders or consent");
    }

    // Finish instrumentation while a real pending Downloads row is still open.
    // The second process checks the warning before writing a new, unrelated file.
    private static void interruptWrite(Context c,boolean resume) throws Exception {
        SharedPreferences state=c.getSharedPreferences("qa-interrupted-output",0);
        File marker=new File(c.getNoBackupFilesDir(),"qa-transfer.pending");
        ContentResolver resolver=c.getContentResolver();
        if(resume) {
            check(state.getInt("pid",-1)>0 && state.getInt("pid",-1)!=android.os.Process.myPid(),"new process");
            check(marker.isFile(),"interrupted output warning survived");
            Uri row=android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI,state.getLong("id",-1));
            try(android.database.Cursor cursor=resolver.query(row,new String[]{MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.IS_PENDING},null,null,null)){
                check(cursor!=null && cursor.moveToFirst() && cursor.getString(0).equals(state.getString("name",null))
                    && cursor.getInt(1)==1,"only the test-owned pending row");
            }
            check(resolver.delete(row,null,null)==1 && state.edit().clear().commit(),"cleanup interrupted output");
            byte[] sample={1,2,3,4};
            check(Arrays.equals(throughDownloads(c,sample),sample) && !marker.exists(),"verified retry");
            return;
        }
        check(!state.contains("id"),"finish prior interrupted run first");
        String name="QA-interrupt-"+UUID.randomUUID()+".enc";
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri row=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        check(row!=null && state.edit().putString("name",name).putLong("id",android.content.ContentUris.parseId(row))
            .putInt("pid",android.os.Process.myPid()).commit(),"prepare pending output");
        java.util.concurrent.CountDownLatch started=new java.util.concurrent.CountDownLatch(1);
        new Thread(()->{
            try {
                BackupWrite.save(marker,new byte[]{1,2,3,4},new BackupWrite.Destination(){
                    public OutputStream open() throws IOException {
                        return new FilterOutputStream(resolver.openOutputStream(row,"wt")){
                            public void write(byte[] b,int off,int len) throws IOException {
                                out.write(b,off,1);out.flush();started.countDown();
                                try {Thread.sleep(90000);} catch(InterruptedException e){Thread.currentThread().interrupt();}
                                throw new InterruptedIOException();
                            }
                        };
                    }
                    public byte[] readBack() throws IOException {throw new IOException();}
                });
            } catch(IOException stopped) { /* The write cannot be confirmed. */ }
        }).start();
        check(started.await(10,java.util.concurrent.TimeUnit.SECONDS) && marker.exists(),"provider write in flight");
    }

    // The schedule sandbox uses a different fictional password from the manual transfer.
    // Its random recovery key remains with that app. Never copy its settings or device key.
    private static void scheduledDriveRestore(Context c, boolean afterRestart) throws Exception {
        check(c.getPackageName().equals("au.equinoxsolstice.enchiridion.play.journalqa"), "PlayQA only");
        File input = new File(c.getCacheDir(), "qa-scheduled-in.enc");
        SharedPreferences receipt = c.getSharedPreferences("qa-scheduled-check", Context.MODE_PRIVATE);
        byte[] bytes = JournalBackup.read(new FileInputStream(input));
        String fingerprint = BackupRotation.hash(bytes);
        int process = android.os.Process.myPid();
        JournalBackup expected = fixture(c);
        if (afterRestart) {
            check(receipt.contains("process") && receipt.getInt("process", process) != process, "new process");
            check(fingerprint.equals(receipt.getString("digest", "")), "same Drive copy");
            SharedPreferences[] restored = stores(c, "scheduled", false);
            verify(expected, restored);
            check(restored[0].edit().putString(DAY, "{}").commit(), "later fictional edit");
            try {
                expected.restore(restored[0], restored[1], restored[2]);
                throw new AssertionError("conflicting write accepted");
            } catch (JournalBackup.Conflict conflict) {
                check("{}".equals(restored[0].getString(DAY, null)), "preserve later edit");
            }
            check(input.delete(), "remove verified local test input");
            stores(c, "scheduled", true);
            stores(c, "source", true);
            check(receipt.edit().clear().commit(), "clear completed test");
            return;
        }
        check(receipt.getAll().isEmpty(), "finish earlier scheduled check first");
        JournalBackup copy = JournalBackup.decode(BackupCrypto.open(bytes, "Fictional schedule check".toCharArray(), false));
        SharedPreferences[] target = stores(c, "scheduled", true);
        check(copy.review(target[0],target[1],target[2]).result() == JournalBackup.Comparison.MISSING, "clean destination");
        copy.restore(target[0],target[1],target[2]);
        verify(expected, target);
        check(receipt.edit().putInt("process", process).putString("digest", fingerprint).commit(), "record test receipt");
    }

    static void run(Context c,String phase) throws Exception {
        check((c.getPackageName().equals("au.equinoxsolstice.enchiridion.restore.journalqa")
            || c.getPackageName().equals("au.equinoxsolstice.enchiridion.play.journalqa"))
            && c.checkSelfPermission(android.Manifest.permission.INTERNET) != android.content.pm.PackageManager.PERMISSION_GRANTED
            && Build.VERSION.SDK_INT>=29,"dedicated Android 10+ sandbox required");
        if (phase.equals("transfer-scheduled") || phase.equals("transfer-scheduled-verify")) {
            scheduledDriveRestore(c, phase.equals("transfer-scheduled-verify"));
            return;
        }
        if (phase.equals("transfer-interrupt") || phase.equals("transfer-resume")) {
            interruptWrite(c,phase.equals("transfer-resume"));
            return;
        }
        if (phase.equals("transfer-fail") || phase.equals("transfer-retry")) {
            File marker=new File(c.getNoBackupFilesDir(),"qa-transfer.pending");
            byte[] sample={1,2,3,4};
            if (phase.equals("transfer-fail")) {
                ContentResolver resolver=c.getContentResolver();
                ContentValues values=new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME,"QA-"+UUID.randomUUID()+".enc");
                values.put(MediaStore.MediaColumns.IS_PENDING,1);
                Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
                check(uri!=null,"provider fixture");
                try {
                    BackupWrite.save(marker,sample,new BackupWrite.Destination(){
                        public OutputStream open() throws IOException {
                            return new FilterOutputStream(resolver.openOutputStream(uri,"wt")){
                                public void write(byte[] b,int off,int len) throws IOException {out.write(b,off,len-1);}
                            };
                        }
                        public byte[] readBack() throws IOException {return JournalBackup.read(resolver.openInputStream(uri));}
                    });
                    throw new AssertionError("short file accepted");
                } catch(IOException expectedFailure) {check(marker.isFile(),"warning retained");}
                finally {check(resolver.delete(uri,null,null)==1,"remove short file");}
            } else {
                check(marker.isFile(),"warning after restart");
                check(Arrays.equals(sample,throughDownloads(c,sample)) && !marker.exists(),"confirmed retry");
            }
            return;
        }
        File out=new File(c.getCacheDir(),"transfer-out.enc"), in=new File(c.getCacheDir(),"transfer-in.enc");
        SharedPreferences meta=c.getSharedPreferences("qa-transfer-meta",Context.MODE_PRIVATE);
        JournalBackup expected=fixture(c);
        int pid=android.os.Process.myPid();
        if (phase.equals("transfer-export")) {
            byte[] sealed=BackupCrypto.sealChecked(expected.bytes(),PASSWORD.toCharArray(),KEY);
            byte[] saved=throughDownloads(c,sealed);
            check(Arrays.equals(sealed,saved),"provider altered export");
            try (OutputStream stream=new FileOutputStream(out)) { stream.write(saved); }
            check(meta.edit().clear().commit(),"reset test state");
            return;
        }
        boolean password=phase.equals("transfer-password"), key=phase.equals("transfer-key");
        if (!password) {
            check(meta.getInt("pid",pid)!=pid,"fresh process required");
            verify(expected,stores(c,"password",false));
        }
        if (password || key) {
            byte[] sealed=JournalBackup.read(new FileInputStream(in));
            if (password) sealed=throughDownloads(c,sealed);
            else check(Arrays.equals(BackupVerification.fingerprint(sealed),
                android.util.Base64.decode(meta.getString("file",""),android.util.Base64.NO_WRAP)),"same file required");
            JournalBackup copy=JournalBackup.decode(BackupCrypto.open(sealed,(key?KEY:PASSWORD).toCharArray(),key));
            SharedPreferences[] target=stores(c,key?"key":"password",true);
            check(copy.review(target[0],target[1],target[2]).result()==JournalBackup.Comparison.MISSING,"empty replacement");
            copy.restore(target[0],target[1],target[2]);
            verify(expected,target);
            check(meta.edit().putInt("pid",pid).putBoolean("both",key).putString("file",
                android.util.Base64.encodeToString(BackupVerification.fingerprint(sealed),android.util.Base64.NO_WRAP)).commit(),"record process");
            return;
        }
        check(phase.equals("transfer-verify") && meta.getBoolean("both",false),"verify both after restart");
        SharedPreferences[] target=stores(c,"key",false);
        verify(expected,target);
        check(target[0].edit().putString(DAY,"{}").commit(),"later edit");
        check(expected.review(target[0],target[1],target[2]).result()==JournalBackup.Comparison.DIFFERENT,"detect edit");
        try {
            expected.restore(target[0],target[1],target[2]);
            throw new AssertionError("accepted conflicting journal");
        } catch (JournalBackup.Conflict conflict) {
            check("{}".equals(target[0].getString(DAY,null)),"preserve later edit");
        }
        // A direct Drive download has no USB export file on the receiving phone.
        check(in.delete() && (!out.exists() || out.delete()),"remove test files");
        for (String name:new String[]{"password","key","source"}) stores(c,name,true);
        check(meta.edit().clear().commit(),"clear test state");
    }
}
