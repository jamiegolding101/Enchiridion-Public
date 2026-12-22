package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs on BackupActivity's serial worker. Only disposable, fictional records. */
final class RecoveryCheck {
    private static void require(boolean ok) throws IOException {
        if (!ok) throw new IOException("Recovery check failed");
    }

    static void run(Context context) throws Exception {
        SharedPreferences[] stores = new SharedPreferences[9];
        for (int i=0; i<stores.length; i++)
            stores[i]=context.getSharedPreferences("recovery-self-test-"+i,Context.MODE_PRIVATE);
        run(stores,new File(context.getCacheDir(),"recovery-self-test.enc"));
    }

    static void run(SharedPreferences[] stores, File file) throws Exception {
        File marker=new File(file.getParentFile(),file.getName()+".pending");
        char[] password=UUID.randomUUID().toString().toCharArray();
        char[] key=BackupCrypto.newKey().toCharArray();
        try {
            for (SharedPreferences store:stores) require(store.edit().clear().commit());
            LocalDate date=LocalDate.of(2024,2,29);
            String day=JournalData.Period.DAY.key(date);
            SharedPreferences.Editor notes=stores[0].edit();
            for (JournalData.Period period:JournalData.Period.values())
                notes.putString(period.key(date),new JSONObject().put("body","Sample "+period.name()).toString());
            ReportDraft draft=ReportDraft.create("Test appointment","Fictional report");
            require(notes.putString("draft/"+day,new JSONObject().put("body","Unfinished").toString())
                .putString(draft.key,draft.json()).commit());
            require(stores[1].edit().putString("waterUnit","L").putBoolean("enabled/Sleep",true).commit());
            String replies=new JSONArray().put(new JSONObject().put("text","Sample").put("date",date.toString())).toString();
            require(stores[2].edit().putString("summaries",replies).commit());

            byte[] original=JournalBackup.capture(stores[0],stores[1],stores[2]).bytes();
            byte[] encrypted=BackupCrypto.sealChecked(original,password,new String(key));
            BackupWrite.save(marker,encrypted,new BackupWrite.Destination(){
                public OutputStream open() throws IOException { return new FileOutputStream(file); }
                public byte[] readBack() throws IOException { return JournalBackup.read(new FileInputStream(file)); }
            });
            byte[] saved=JournalBackup.read(new FileInputStream(file));
            require(!marker.exists());
            for (int offset:new int[]{3,6}) {
                boolean useKey=offset==6;
                byte[] opened=BackupCrypto.open(saved,useKey?key:password,useKey);
                require(Arrays.equals(original,opened));
                JournalBackup copy=JournalBackup.decode(opened);
                copy.restore(stores[offset],stores[offset+1],stores[offset+2]);
                for (int i=0;i<3;i++) require(stores[i].getAll().equals(stores[offset+i].getAll()));
            }
            byte[] damaged=saved.clone();
            damaged[damaged.length-1]^=1;
            try {
                BackupCrypto.open(damaged,key,true);
                throw new IOException("Damaged file accepted");
            } catch (GeneralSecurityException expected) { }
            require(stores[3].edit().putString(day,"{}").commit());
            try {
                JournalBackup.decode(original).restore(stores[3],stores[4],stores[5]);
                throw new IOException("Conflict accepted");
            } catch (JournalBackup.Conflict expected) {
                require("{}".equals(stores[3].getString(day,null)));
            }
        } finally {
            Arrays.fill(password,(char)0);
            Arrays.fill(key,(char)0);
            boolean clean=!file.exists() || file.delete();
            clean &= !marker.exists() || marker.delete();
            for (SharedPreferences store:stores) clean &= store.edit().clear().commit();
            require(clean);
        }
    }
}
