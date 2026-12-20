package au.equinoxsolstice.enchiridion.dev;

import android.content.*;
import java.util.*;
import java.io.*;
import java.time.LocalDate;
import static au.equinoxsolstice.enchiridion.dev.JournalData.Period;

final class BackupChecks {
    static void require(boolean ok) { if(!ok) throw new AssertionError("Backup invariant failed"); }
    static SharedPreferences store(Context c, String name) {
        SharedPreferences p=c.getSharedPreferences("qa-backup-"+name,Context.MODE_PRIVATE);
        require(p.edit().clear().commit()); return p;
    }
    static void run(Context c) throws Exception {
        SharedPreferences n=store(c,"notes"),s=store(c,"settings"),a=store(c,"summaries");
        SharedPreferences n2=store(c,"new-notes"),s2=store(c,"new-settings"),a2=store(c,"new-summaries");
        LocalDate date=LocalDate.of(2024,2,29);
        for(Period p:Period.values()) require(n.edit().putString(p.key(date),"{\"body\":\"Synthetic 🌿\",\"goals\":[]}").commit());
        String day=Period.DAY.key(date);
        require(n.edit().putString("draft/"+day,"{\"body\":\"Unfinished\"}").commit());
        require(s.edit().putString("habits","{\"qa\":\"Walk\"}").putString("unit/qa","km").putBoolean("enabled/qa",false).putString("reminderTime","08:30").commit());
        require(a.edit().putString("summaries","[{\"text\":\"Synthetic reflection\",\"date\":\"2024-02-29\"}]").putBoolean("enabled",true).putString("model/private","excluded").commit());
        JournalBackup snapshot=JournalBackup.capture(n,s,a);
        char[] pass="Synthetic passphrase only".toCharArray(); String recovery=BackupCrypto.newKey();
        byte[] plain=snapshot.bytes();
        String decoded=new String(plain,java.nio.charset.StandardCharsets.UTF_8);
        require(!decoded.contains("excluded") && !decoded.contains("reminderTime"));
        byte[] encrypted=BackupCrypto.seal(plain,pass,recovery);
        File file=new File(c.getCacheDir(),"synthetic-check.enc");
        try {
            try(OutputStream out=new FileOutputStream(file)){out.write(encrypted);}
            byte[] saved=JournalBackup.read(new FileInputStream(file));
            require(Arrays.equals(saved,encrypted));
            require(Arrays.equals(plain,BackupCrypto.open(saved,pass,false)));
            try {BackupCrypto.open(saved,"incorrect passphrase".toCharArray(),false);throw new AssertionError();}
            catch(java.security.GeneralSecurityException expected) { }
            JournalBackup copy=JournalBackup.decode(BackupCrypto.open(saved,recovery.toCharArray(),true));
            require(n2.getAll().isEmpty() && copy.description().contains("1 draft"));
            require(n2.edit().putString(day,"{\"body\":\"Keep me\"}").commit());
            try { copy.restore(n2,s2,a2);throw new AssertionError(); } catch(JournalBackup.Conflict expected) { }
            require(n2.getString(day,"").contains("Keep me") && s2.getAll().isEmpty() && a2.getAll().isEmpty());
            require(n2.edit().remove(day).commit());
            copy.restore(n2,s2,a2);
            require(n2.getAll().equals(n.getAll()) && !s2.getBoolean("enabled/qa",true));
            require(a2.getAll().size()==1 && a.getString("summaries","").equals(a2.getString("summaries",null)));
            saved[saved.length-1]^=1;
            try { BackupCrypto.open(saved,recovery.toCharArray(),true);throw new AssertionError(); }
            catch(java.security.GeneralSecurityException expected) { }
            require(n2.getAll().equals(n.getAll()));
        } finally { file.delete(); }
    }
}
