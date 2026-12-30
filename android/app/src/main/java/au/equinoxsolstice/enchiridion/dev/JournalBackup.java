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
    private int drafts, reports;
    private final EnumMap<JournalData.Period,Integer> savedCounts = new EnumMap<>(JournalData.Period.class);

    private static boolean flag(String k) { return k.startsWith("enabled/") || k.startsWith("atMost/"); }
    private static boolean setting(String k) {
        return flag(k) || k.equals("waterUnit") || k.equals("habits") || k.startsWith("target/") || k.startsWith("unit/");
    }
    static JournalBackup capture(SharedPreferences journal, SharedPreferences prefs, SharedPreferences ai) throws Exception {
        // A backup must represent one snapshot across all three stores. The same
        // guard is used by journal saves, tracker edits, saved replies and restores.
        if (!JournalData.writing.compareAndSet(false,true)) throw new IOException("Journal is busy");
        try {
            JSONObject settings = new JSONObject();
            for (Map.Entry<String,?> pair : prefs.getAll().entrySet())
                if (setting(pair.getKey())) settings.put(pair.getKey(),pair.getValue());
            return new JournalBackup(new JSONObject().put("format",1).put("created",LocalDate.now().toString())
                .put("notes",new JSONObject(journal.getAll())).put("settings",settings)
                .put("summaries",new JSONArray(ai.getString("summaries","[]"))));
        } finally { JournalData.writing.set(false); }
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
            if (name.startsWith(ReportDraft.PREFIX)) {
                ReportDraft.read(name, (String)notes.get(name));
                reports++; continue;
            }
            if (name.startsWith("draft/")) { drafts++; k=name.substring(6); }
            int slash=k.indexOf('/');
            JournalData.Period p=JournalData.Period.valueOf(k.substring(0,slash).toUpperCase(Locale.ROOT));
            LocalDate date=LocalDate.parse(k.substring(slash+1));
            if (!k.equals(p.key(p==JournalData.Period.WEEK ? date.plusDays(1) : date))) throw new IOException();
            JournalData.parse((String)notes.get(name));
            // A draft and its saved entry may share a date. Count the entry once.
            if (!name.startsWith("draft/")) savedCounts.merge(p,1,Integer::sum);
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
    // Never rotate a blank journal over a previously useful automatic copy.
    boolean hasJournalRecords() { return notes.length() > 0; }

    String inventory() {
        List<String> lines=new ArrayList<>();
        if (savedCounts.isEmpty()) lines.add("No saved entries or reviews in this copy.");
        else for (JournalData.Period period:JournalData.Period.values()) {
            lines.add(period.label+" · "+savedCounts.getOrDefault(period,0));
        }
        lines.add(drafts+" journal draft(s), "+reports+" report draft(s)");
        lines.add("Saved summaries · "+summaries.length());
        return String.join("\n",lines);
    }

    boolean hasSavedEntries() { return !savedCounts.isEmpty(); }
    String createdDate() { return doc.optString("created"); }

    String description() {
        return doc.optString("created")+"  ·  "+(notes.length()-drafts-reports)+" entries & reviews, "+drafts+" journal draft(s), "+reports+" report draft(s), "+summaries.length()+" saved summaries";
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
    private enum Stage { BEFORE, SETTINGS, SUMMARIES, JOURNAL }
    enum Comparison { MATCH, MISSING, DIFFERENT, BUSY }

    enum Part {
        ENTRIES("Entries and reviews"), DRAFTS("Journal drafts"), REPORTS("Report drafts"),
        SETTINGS("Tracker settings"), SUMMARIES("Saved summaries");
        final String label;
        Part(String label) { this.label=label; }

        static Part note(String key) {
            if (key.startsWith(ReportDraft.PREFIX)) return REPORTS;
            return key.startsWith("draft/") ? DRAFTS : ENTRIES;
        }
    }

    // Only category names leave the comparison. Never show an entry or a tracker name here.
    static final class Review {
        final EnumSet<Part> missing=EnumSet.noneOf(Part.class);
        final EnumSet<Part> different=EnumSet.noneOf(Part.class);
        private boolean busy;
        // Keep identifiers in memory only. Counts alone cannot detect two dates trading places.
        private final Set<String> missingKeys = new HashSet<>();
        private final JournalBackup source;

        private Review(JournalBackup source) {
            this.source = source;
        }

        private boolean samePlan(Review current) {
            return source == current.source && result() == Comparison.MISSING
                && current.result() == Comparison.MISSING
                && missing.equals(current.missing) && missingKeys.equals(current.missingKeys);
        }
        private int matchingRecords, onlyOnPhone, onlyInFile, changedRecords;

        // A saved note and an unsaved draft are separate records. Do not include their dates or contents.
        String recordCounts() {
            if (busy) return "";
            return "Journal records, including drafts and reports\n"
                + "Identical: " + matchingRecords + " · In file only: " + onlyInFile
                + "\nOn phone only: " + onlyOnPhone + " · Changed: " + changedRecords;
        }

        Comparison result() {
            if (busy) return Comparison.BUSY;
            if (!different.isEmpty()) return Comparison.DIFFERENT;
            return missing.isEmpty() ? Comparison.MATCH : Comparison.MISSING;
        }

        String details() {
            List<String> lines=new ArrayList<>();
            for (Part part:Part.values()) {
                if (different.contains(part)) lines.add(part.label+" differ on this phone");
                else if (missing.contains(part)) lines.add(part.label+" missing from this phone");
            }
            return String.join("\n",lines);
        }

        private void compareValues(JSONObject backup, Map<String,?> current, boolean preferences) {
            for (Map.Entry<String,?> pair:current.entrySet()) {
                String key=pair.getKey();
                if (preferences && !setting(key)) continue;
                if (!preferences) {
                    if (!backup.has(key)) onlyOnPhone++;
                    else if (Objects.equals(pair.getValue(),backup.opt(key))) matchingRecords++;
                    else changedRecords++;
                }
                if (!Objects.equals(pair.getValue(),backup.opt(key)))
                    different.add(preferences ? Part.SETTINGS : Part.note(key));
            }
            for (Iterator<String> it=backup.keys();it.hasNext();) {
                String key=it.next();
                if (!current.containsKey(key)) {
                    missingKeys.add((preferences ? "setting:" : "note:") + key);
                    if (!preferences) onlyInFile++;
                    missing.add(preferences ? Part.SETTINGS : Part.note(key));
                }
            }
        }
    }

    Review review(SharedPreferences journal, SharedPreferences prefs, SharedPreferences ai) {
        if (!JournalData.writing.compareAndSet(false,true)) {
            Review review=new Review(this);
            review.busy=true;
            return review;
        }
        try { return inspect(journal,prefs,ai); }
        finally { JournalData.writing.set(false); }
    }

    private Review inspect(SharedPreferences journal, SharedPreferences prefs, SharedPreferences ai) {
        Review review=new Review(this);
        review.compareValues(notes,journal.getAll(),false);
        review.compareValues(settings,prefs.getAll(),true);
        String existing=ai.getString("summaries","[]");
        if (!existing.equals(summaries.toString())) {
            if (existing.equals("[]")) review.missing.add(Part.SUMMARIES);
            else review.different.add(Part.SUMMARIES);
        }
        return review;
    }

    void checkTarget(SharedPreferences journal, SharedPreferences prefs, SharedPreferences ai) throws Exception {
        checkTarget(journal,prefs,ai,Stage.BEFORE);
    }
    private void checkTarget(SharedPreferences journal, SharedPreferences prefs, SharedPreferences ai, Stage stage) throws Conflict {
        // Recheck the current stores. A user may have edited the journal since preview.
        Review review=inspect(journal,prefs,ai);
        if (!review.different.isEmpty()) throw new Conflict();
        if (stage!=Stage.BEFORE && review.missing.contains(Part.SETTINGS)) throw new Conflict();
        if ((stage==Stage.SUMMARIES || stage==Stage.JOURNAL) && review.missing.contains(Part.SUMMARIES)) throw new Conflict();
        if (stage==Stage.JOURNAL && !review.missing.isEmpty()) throw new Conflict();
    }
    private static void writeValues(SharedPreferences prefs,JSONObject values) throws Exception {
        Map<String,?> before=prefs.getAll();
        SharedPreferences.Editor edit=prefs.edit();
        List<String> added=new ArrayList<>();
        for(Iterator<String> it=values.keys();it.hasNext();) {
            String k=it.next(); Object value=values.get(k);
            if (value.equals(before.get(k))) continue;
            if (before.containsKey(k) && !("summaries".equals(k) && "[]".equals(before.get(k)))) throw new Conflict();
            added.add(k);
            if (value instanceof Boolean) edit.putBoolean(k,(Boolean)value);
            else edit.putString(k,(String)value);
        }
        // Even an empty commit confirms pending in-memory changes reached disk.
        boolean saved=false;
        try {
            saved=edit.commit();
            if (!saved) throw new IOException();
        } finally {
            // A failed Android commit may still publish its changes in memory.
            // Undo just this batch, not earlier durable stages or a newer edit.
            if (!saved && !added.isEmpty()) {
                Map<String,?> current=prefs.getAll();
                SharedPreferences.Editor undo=prefs.edit();
                for (String k:added) {
                    if (!values.get(k).equals(current.get(k))) continue;
                    if (before.containsKey(k)) undo.putString(k,(String)before.get(k)); // empty summaries
                    else undo.remove(k);
                }
                if (!undo.commit()) throw new IOException("Restore write not confirmed");
            }
        }
    }
    void restore(SharedPreferences journal, SharedPreferences prefs, SharedPreferences ai) throws Exception {
        restore(journal, prefs, ai, null);
    }

    void restore(SharedPreferences journal, SharedPreferences prefs, SharedPreferences ai, Review approved) throws Exception {
        if (!JournalData.writing.compareAndSet(false,true)) throw new Conflict();
        try {
            // Check under the write lock before adding anything, including settings.
            // A deletion since preview must never silently become another restore request.
            Review current = inspect(journal, prefs, ai);
            if (!current.different.isEmpty() || (approved != null && !approved.samePlan(current))) throw new Conflict();
            writeValues(prefs,settings);
            checkTarget(journal,prefs,ai,Stage.SETTINGS);
            JSONObject pending=new JSONObject();
            if (summaries.length()>0) pending.put("summaries",summaries.toString());
            writeValues(ai,pending);
            checkTarget(journal,prefs,ai,Stage.SUMMARIES);
            writeValues(journal,notes);
            checkTarget(journal,prefs,ai,Stage.JOURNAL);
        } finally { JournalData.writing.set(false); }
    }
}
