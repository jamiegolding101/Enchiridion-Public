package au.equinoxsolstice.enchiridion.dev;

import android.content.SharedPreferences;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

/** Host only. Uses android.jar interfaces and org.json, no Android device storage. */
public final class RestoreSafetyChecks {
    static final String DAY = JournalData.Period.DAY.key(LocalDate.of(2024,2,29));
    static final String ENTRY = "{\"body\":\"Synthetic backup\"}";
    static final String EDIT = "{\"body\":\"Newer writing\"}";
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static class Store {
        final Map<String,Object> values = new ConcurrentHashMap<>();
        Runnable after = () -> {};
        final Map<String,Object> disk=new HashMap<>();
        boolean fail;
        int commits;
        final SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[]{SharedPreferences.class}, (self, method, args) -> {
                switch (method.getName()) {
                    case "getAll": return new HashMap<>(values);
                    case "getString": return values.getOrDefault(args[0],args[1]);
                    case "contains": return values.containsKey(args[0]);
                    case "edit": return editor();
                    default: throw new AssertionError(method.getName());
                }
            });
        Object editor() {
            Map<String,Object> changes = new HashMap<>();
            return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{SharedPreferences.Editor.class},
                (self, method, args) -> {
                    switch(method.getName()) {
                        case "putBoolean": case "putString": changes.put((String)args[0], args[1]); return self;
                        case "clear": values.keySet().forEach(k -> changes.put(k,null)); return self;
                        case "remove": changes.put((String)args[0],null); return self;
                        case "commit":
                            changes.forEach((k,v) -> { if(v==null) values.remove(k); else values.put(k,v); });
                            commits++;
                            boolean saved=!fail;
                            if (saved) { disk.clear(); disk.putAll(values); }
                            after.run(); return saved;
                        default: throw new AssertionError(method.getName());
                    }
                });
        }
    }
    static JournalBackup fixture() throws Exception {
        Store notes=new Store(), prefs=new Store(), ai=new Store();
        notes.values.put(DAY,ENTRY); prefs.values.put("enabled/Sleep",true);
        notes.values.put(JournalData.Period.DAY.key(LocalDate.of(2024,2,28)),ENTRY);
        ai.values.put("summaries","[{\"date\":\"2024-02-29\",\"text\":\"Synthetic\"}]");
        return JournalBackup.capture(notes.prefs,prefs.prefs,ai.prefs);
    }
    static void failedWrite(int stage) throws Exception {
        Store n=new Store(), s=new Store(), a=new Store();
        Store[] stores={s,a,n};
        s.values.put("reminderTime","08:30");
        a.values.put("summaries","[]");
        String other=JournalData.Period.DAY.key(LocalDate.of(2024,2,28));
        n.values.put(other,ENTRY);
        for (Store store:stores) store.disk.putAll(store.values);
        stores[stage].fail=true;
        JournalBackup copy=fixture();
        try {
            copy.restore(n.prefs,s.prefs,a.prefs);
            throw new AssertionError("failed stage reported success: "+stage);
        } catch (JournalBackup.Conflict wrong) { throw new AssertionError("unexpected conflict",wrong); }
        catch (IOException expected) { }
        for (int i=0;i<stores.length;i++) {
            Store store=stores[i];
            check(store.values.equals(store.disk),"failed stage left unsaved values visible: "+stage);
            if (i>stage) check(store.commits==0,"continued after failed stage "+stage);
            store.values.clear(); store.values.putAll(store.disk);
        }
        check(ENTRY.equals(n.values.get(other)) && "08:30".equals(s.values.get("reminderTime")),"existing values after restart");
        stores[stage].fail=false;
        copy.restore(n.prefs,s.prefs,a.prefs);
        check(ENTRY.equals(n.disk.get(DAY)) && ENTRY.equals(n.disk.get(other)) && Boolean.TRUE.equals(s.disk.get("enabled/Sleep"))
            && !"[]".equals(a.disk.get("summaries")),"retry persisted the missing records");
        n.values.put(DAY,EDIT);
        try {copy.restore(n.prefs,s.prefs,a.prefs);throw new AssertionError("retry overwrote later edits");}
        catch(JournalBackup.Conflict expected) { }
        check(EDIT.equals(n.values.get(DAY)),"retry preserved later edit");
    }
    static void matchingMemory() throws Exception {
        JournalBackup copy=fixture();
        Store notes=new Store(), settings=new Store(), ai=new Store();
        copy.restore(notes.prefs,settings.prefs,ai.prefs);
        for (Store store:new Store[]{settings,ai,notes}) {
            Map<String,Object> expected=new HashMap<>(store.values);
            store.disk.clear();
            store.fail=true;
            try {
                copy.restore(notes.prefs,settings.prefs,ai.prefs);
                throw new AssertionError("unconfirmed matching memory reported complete");
            } catch (JournalBackup.Conflict wrong) { throw new AssertionError(wrong); }
            catch (IOException expectedFailure) { }
            check(expected.equals(store.values) && store.disk.isEmpty(),"failed confirmation preserved matching keys");
            store.fail=false;
            copy.restore(notes.prefs,settings.prefs,ai.prefs);
            check(expected.equals(store.disk),"matching memory flushed on retry");
        }
        System.out.println("PASS: matching memory requires durable confirmation in all three stores");
    }
    static void missingAfterCommit() throws Exception {
        Store notes=new Store(), settings=new Store(), ai=new Store();
        settings.after=()->settings.values.remove("enabled/Sleep");
        try {
            fixture().restore(notes.prefs,settings.prefs,ai.prefs);
            throw new AssertionError("missing restored setting reported as complete");
        } catch (JournalBackup.Conflict expected) { }
        check(notes.commits==0 && ai.commits==0,"stop after setting removed");
        settings.after=()->{};
        ai.after=()->ai.values.put("summaries","[]");
        try {
            fixture().restore(notes.prefs,settings.prefs,ai.prefs);
            throw new AssertionError("missing summary reported as complete");
        } catch (JournalBackup.Conflict expected) { }
        check(notes.commits==0,"stop after summary removed");
        ai.after=()->{};
        notes.after=()->notes.values.remove(DAY);
        try {
            fixture().restore(notes.prefs,settings.prefs,ai.prefs);
            throw new AssertionError("missing date reported as complete");
        } catch (JournalBackup.Conflict expected) { }
        System.out.println("PASS: a lost write at any stage never reports success");
    }
    static void snapshotGuard() throws Exception {
        Store notes=new Store(), prefs=new Store(), ai=new Store();
        check(JournalData.writing.compareAndSet(false,true),"fixture journal busy");
        try {
            try {
                JournalBackup.capture(notes.prefs,prefs.prefs,ai.prefs);
                throw new AssertionError("snapshot accepted mid-write");
            } catch (IOException expected) {
                check(JournalData.writing.get(),"capture did not release another writer");
            }
        } finally { JournalData.writing.set(false); }
        notes.values.put(DAY,"{invalid");
        try {
            JournalBackup.capture(notes.prefs,prefs.prefs,ai.prefs);
            throw new AssertionError("unreadable snapshot accepted");
        } catch (IllegalArgumentException expected) { }
        check(!JournalData.writing.get(),"capture released its guard after invalid data");
        notes.values.put(DAY,ENTRY);
        JournalBackup.capture(notes.prefs,prefs.prefs,ai.prefs);
        check(!JournalData.writing.get() && notes.commits==0 && prefs.commits==0 && ai.commits==0,"snapshot is read-only");
        System.out.println("PASS: snapshot lock contention and release");
    }
    static void comparison() throws Exception {
        Store n=new Store(), s=new Store(), a=new Store();
        JournalBackup copy=fixture();
        java.util.function.Supplier<JournalBackup.Comparison> compare=()->copy.review(n.prefs,s.prefs,a.prefs).result();
        check(compare.get()==JournalBackup.Comparison.MISSING,"fresh phone");
        check(n.commits+s.commits+a.commits==0,"preview wrote data");
        copy.restore(n.prefs,s.prefs,a.prefs);
        s.values.put("reminderTime","08:30");
        check(compare.get()==JournalBackup.Comparison.MATCH,"device-only setting");
        for (Store store:new Store[]{n,s,a}) {
            store.values.clear();
            check(compare.get()==JournalBackup.Comparison.MISSING,"missing store");
            store.values.putAll(store.disk);
        }
        n.values.put(DAY,EDIT);
        check(compare.get()==JournalBackup.Comparison.DIFFERENT && EDIT.equals(n.values.get(DAY)),"changed entry");
        JournalData.writing.set(true);
        try { check(compare.get()==JournalBackup.Comparison.BUSY && JournalData.writing.get(),"busy journal"); }
        finally { JournalData.writing.set(false); }
        check(n.commits+s.commits+a.commits==3,"comparison wrote data");
    }

    static void reviewCategories() throws Exception {
        Store n=new Store(), s=new Store(), a=new Store();
        fixture().restore(n.prefs,s.prefs,a.prefs);
        ReportDraft report=ReportDraft.create("Sensitive title","Private report");
        n.values.put(report.key,report.json());
        n.values.put("draft/"+DAY,EDIT);
        JournalBackup copy=JournalBackup.capture(n.prefs,s.prefs,a.prefs);
        n.values.remove(report.key);
        n.values.remove("draft/"+DAY);
        s.values.clear();
        a.values.clear();
        JournalBackup.Review partial=copy.review(n.prefs,s.prefs,a.prefs);
        check(partial.result()==JournalBackup.Comparison.MISSING && partial.missing.equals(
            EnumSet.complementOf(EnumSet.of(JournalBackup.Part.ENTRIES))),"missing categories on a partial restore");
        copy.restore(n.prefs,s.prefs,a.prefs);
        check(copy.review(n.prefs,s.prefs,a.prefs).details().isEmpty(),"matched categories need no warning");
        n.values.put(report.key,report.edit("Changed").json());
        n.values.remove(DAY);
        n.values.put("draft/"+DAY,ENTRY);
        s.values.put("unit/Private habit","miles");
        a.values.put("summaries","[{\"date\":\"2024-02-29\",\"text\":\"New reply\"}]");
        JournalBackup.Review conflict=copy.review(n.prefs,s.prefs,a.prefs);
        check(conflict.result()==JournalBackup.Comparison.DIFFERENT && conflict.different.equals(partial.missing)
            && conflict.missing.equals(EnumSet.of(JournalBackup.Part.ENTRIES)),"differences take priority over missing data");
        String totals=conflict.recordCounts();
        check(totals.contains("In file only: 1") && totals.contains("Changed: 2"), "count missing entry and changed drafts separately");
        check(!totals.contains(DAY) && !totals.contains("Private") && !totals.contains("Sensitive"), "counts reveal no dates or content");
        n.values.put("day/2025-01-02",ENTRY);
        check(copy.review(n.prefs,s.prefs,a.prefs).recordCounts().contains("On phone only: 1"), "warn about phone-only entry");
        n.values.remove("day/2025-01-02");
        String details=conflict.details();
        for (String secret:List.of("Sensitive","Private","Changed","New reply",DAY,report.key,"2024","Synthetic"))
            check(!details.contains(secret),"comparison exposed record details");
        try { copy.restore(n.prefs,s.prefs,a.prefs); throw new AssertionError("conflict ignored"); }
        catch (JournalBackup.Conflict expected) { }
        check(!n.values.containsKey(DAY),"no missing entry written after conflict");
        System.out.println("PASS: private category preview, partial retry and conflict priority");
    }

    static void inventoryChecks() throws Exception {
        Store notes=new Store(), settings=new Store(), replies=new Store();
        JournalBackup empty=JournalBackup.capture(notes.prefs,settings.prefs,replies.prefs);
        check(!empty.hasSavedEntries() && !empty.hasJournalRecords(),"empty preview");
        ReportDraft report=ReportDraft.create("Sensitive title","Private report");
        notes.values.put(report.key,report.json());
        notes.values.put("draft/"+DAY,EDIT);
        JournalBackup drafts=JournalBackup.capture(notes.prefs,settings.prefs,replies.prefs);
        check(drafts.hasJournalRecords() && !drafts.hasSavedEntries(),"drafts still need backup");
        check(drafts.inventory().contains("No saved entries") && drafts.inventory().contains("1 report draft"),"draft warning");
        for (JournalData.Period period:JournalData.Period.values())
            notes.values.put(period.key(LocalDate.of(2024,2,29)),ENTRY);
        replies.values.put("summaries","[{\"date\":\"2024-02-29\",\"text\":\"Sensitive reply\"}]");
        JournalBackup captured=JournalBackup.capture(notes.prefs,settings.prefs,replies.prefs);
        notes.values.clear();
        JournalBackup file=JournalBackup.decode(captured.bytes());
        String counts=file.inventory();
        check(file.hasSavedEntries() && counts.equals(captured.inventory()),"preview matches frozen file");
        for (JournalData.Period period:JournalData.Period.values())
            check(counts.contains(period.label+" · 1"),"one saved record per period");
        check(counts.contains("1 journal draft") && counts.contains("Saved summaries · 1"),"draft and reply counts");
        for (String secret:List.of("2024","Sensitive","Private","Synthetic","Newer",report.key))
            check(!counts.contains(secret),"inventory leaked private details");
        System.out.println("PASS: backup inventory distinguishes saved periods, drafts and replies");
    }

    public static void main(String[] args) throws Exception {
        inventoryChecks();
        reviewCategories();
        comparison();
        snapshotGuard();
        matchingMemory();
        missingAfterCommit();
        for(int i=0;i<3;i++) failedWrite(i);
        System.out.println("PASS: failed commits, restart, safe retry at all three stores");
        JournalBackup backup=fixture();
        Store notes=new Store(), prefs=new Store(), ai=new Store();
        prefs.after=()->notes.values.put(DAY,EDIT);
        boolean stopped=false;
        try { backup.restore(notes.prefs,prefs.prefs,ai.prefs); }
        catch(JournalBackup.Conflict expected) { stopped=true; }
        check(EDIT.equals(notes.values.get(DAY)),"restore replaced writing added after initial validation");
        check(ai.values.isEmpty(),"conflict must stop subsequent stages");
        check(stopped,"late conflict was not reported");
        Store target=new Store(), late=new Store();
        late.after=()->target.values.put("draft/"+DAY,EDIT);
        try {
            backup.restore(target.prefs,new Store().prefs,late.prefs);
            throw new AssertionError("new draft did not stop restore");
        } catch (JournalBackup.Conflict expected) { }
        check(EDIT.equals(target.values.get("draft/"+DAY)) && !target.values.containsKey(DAY),"new draft preserved alone");
        System.out.println("PASS: late entry and draft conflicts preserved");
    }
}
