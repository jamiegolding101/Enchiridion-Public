package au.equinoxsolstice.enchiridion.dev;

import android.content.SharedPreferences;
import java.io.*;
import java.time.LocalDate;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Portable journal data only. Never serialise an account, consent, alarm or device credential. */
final class JournalBackup {
    static final class Conflict extends IOException { }
    private final JSONObject doc, notes, settings;
    private final JSONArray summaries;
    private int drafts;

    private static boolean flag(String k) { return k.startsWith("enabled/") || k.startsWith("atMost/"); }
    private static boolean setting(String k) {
        return flag(k) || k.equals("waterUnit") || k.equals("habits") || k.startsWith("target/") || k.startsWith("unit/");
    }
    static JournalBackup capture(SharedPreferences journal, SharedPreferences prefs, SharedPreferences ai) throws Exception {
        JSONObject settings = new JSONObject();
        for (Map.Entry<String,?> pair : prefs.getAll().entrySet())
            if (setting(pair.getKey())) settings.put(pair.getKey(),pair.getValue());
        return new JournalBackup(new JSONObject().put("format",1).put("created",LocalDate.now().toString())
            .put("notes",new JSONObject(journal.getAll())).put("settings",settings)
            .put("summaries",new JSONArray(ai.getString("summaries","[]"))));
    }
    static JournalBackup decode(byte[] bytes) throws Exception {
        return new JournalBackup(new JSONObject(new String(bytes,StandardCharsets.UTF_8)));
    }
    byte[] bytes() throws IOException {
        byte[] encoded=doc.toString().getBytes(StandardCharsets.UTF_8);
        if (encoded.length>BackupCrypto.LIMIT-168) throw new IOException("Size limit");
        return encoded;
    }
    private JournalBackup(JSONObject value) throws Exception {
        doc=value;
        if (doc.getInt("format")!=1) throw new IOException();
        LocalDate.parse(doc.getString("created"));
        notes=doc.getJSONObject("notes"); settings=doc.getJSONObject("settings"); summaries=doc.getJSONArray("summaries");
        for (Iterator<String> it=notes.keys();it.hasNext();) {
            String name=it.next(), k=name;
            if (name.startsWith("draft/")) { drafts++; k=name.substring(6); }
            int slash=k.indexOf('/');
            JournalData.Period p=JournalData.Period.valueOf(k.substring(0,slash).toUpperCase(Locale.ROOT));
            LocalDate date=LocalDate.parse(k.substring(slash+1));
            if (!k.equals(p.key(p==JournalData.Period.WEEK ? date.plusDays(1) : date))) throw new IOException();
            JournalData.parse((String)notes.get(name));
        }
        for (Iterator<String> it=settings.keys();it.hasNext();) {
            String k=it.next(); Object v=settings.get(k);
            if (!setting(k) || !(flag(k) ? v instanceof Boolean : v instanceof String)) throw new IOException();
            if (k.equals("habits")) JournalData.parse((String)v);
        }
        for(int i=0;i<summaries.length();i++) {
            JSONObject summary=summaries.getJSONObject(i);
            if (!(summary.get("text") instanceof String)) throw new IOException();
            LocalDate.parse(summary.getString("date"));
        }
    }
    String description() {
        return doc.optString("created")+"  ·  "+(notes.length()-drafts)+" entries & reviews, "+drafts+" draft(s), "+summaries.length()+" saved summaries";
    }
    static byte[] read(InputStream source) throws IOException {
        if (source==null) throw new IOException();
        try (InputStream in=source; ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
            byte[] block=new byte[16384];
            for (int n;(n=in.read(block))!=-1;) {
                if (n==0 || bytes.size()+n>BackupCrypto.LIMIT) throw new IOException();
                bytes.write(block,0,n);
            }
            return bytes.toByteArray();
        }
    }
    // Only add absent values to an empty or partially restored journal. Check ALL stores before writing.
    // An interruption can be retried with the same file; no existing entries are removed.
    void checkTarget(SharedPreferences journal, SharedPreferences prefs, SharedPreferences ai) throws Exception {
        for(Map.Entry<String,?> pair:journal.getAll().entrySet())
            if (!pair.getValue().equals(notes.opt(pair.getKey()))) throw new Conflict();
        for(Map.Entry<String,?> pair:prefs.getAll().entrySet())
            if (setting(pair.getKey()) && !pair.getValue().equals(settings.opt(pair.getKey()))) throw new Conflict();
        String existing=ai.getString("summaries","[]");
        if (!existing.equals("[]") && !existing.equals(summaries.toString())) throw new Conflict();
    }
    private static void writeValues(SharedPreferences prefs,JSONObject values) throws Exception {
        SharedPreferences.Editor edit=prefs.edit();
        for(Iterator<String> it=values.keys();it.hasNext();) {
            String k=it.next(); Object value=values.get(k);
            if (value instanceof Boolean) edit.putBoolean(k,(Boolean)value);
            else edit.putString(k,(String)value);
        }
        if(!edit.commit()) throw new IOException();
    }
    void restore(SharedPreferences journal, SharedPreferences prefs, SharedPreferences ai) throws Exception {
        checkTarget(journal,prefs,ai);
        writeValues(prefs,settings);
        if(summaries.length()>0 && !ai.edit().putString("summaries",summaries.toString()).commit()) throw new IOException();
        writeValues(journal,notes);
    }
}
