package au.equinoxsolstice.enchiridion.dev;

import android.content.ContextWrapper;
import android.content.SharedPreferences;
import java.time.LocalDate;
import java.util.concurrent.*;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.RestoreSafetyChecks.*;

/** Host: Android Studio layoutlib for ContextWrapper, no phone, private files or network. */
public final class RestoreSessionChecks {
    static ContextWrapper context(Store store) {
        return new ContextWrapper(null) {
            @Override public SharedPreferences getSharedPreferences(String name,int mode) {return store.prefs;}
        };
    }
    static void concurrentSave(boolean rollback) throws Exception {
        Store notes=new Store(), settings=new Store(), ai=new Store();
        JournalData journal=new JournalData(context(notes));
        JournalBackup copy=fixture();
        CountDownLatch reached=new CountDownLatch(1), release=new CountDownLatch(1);
        ai.fail=rollback;
        Store paused=rollback ? ai : settings;
        paused.after=()->{
            if (paused.commits!=(rollback ? 2 : 1)) return;
            reached.countDown();
            try { check(release.await(10,TimeUnit.SECONDS),"restore barrier timeout"); }
            catch (InterruptedException e) {throw new AssertionError(e);}
        };
        FutureTask<Void> worker=new FutureTask<>(()->{
            try {
                copy.restore(notes.prefs,settings.prefs,ai.prefs);
                check(!rollback,"expected failed summary commit");
            } catch (java.io.IOException failed) {
                if (!rollback || failed instanceof JournalBackup.Conflict) throw failed;
            }
            return null;
        });
        LocalDate day=LocalDate.of(2024,2,29);
        new Thread(worker).start();
        try {
            check(reached.await(5,TimeUnit.SECONDS),"settings persisted before concurrent save");
            check(!journal.save(JournalData.Period.DAY,day,new JSONObject(EDIT)),"write accepted while restore held");
            check(notes.commits==0 && notes.values.isEmpty(),"overlap left no draft");
            check(!JournalData.writePreference(()->settings.prefs.edit().putBoolean("enabled/Sleep",false).commit()),"tracker write accepted during restore");
            check(!JournalData.writePreference(()->ai.prefs.edit().putString("summaries","[]").commit()),"summary write accepted during restore");
            check(!JournalData.writePreference(()->ai.prefs.edit().remove("summaries").commit()),"summary deletion accepted during restore");
            check(settings.commits==1 && ai.commits==(rollback ? 2 : 0),"overlap touched preferences");
            try { copy.restore(notes.prefs,new Store().prefs,ai.prefs);throw new AssertionError("concurrent restore accepted"); }
            catch (JournalBackup.Conflict expected) { }
        } finally { release.countDown(); }
        worker.get(5,TimeUnit.SECONDS);
        if (rollback) check(notes.disk.isEmpty() && ai.values.isEmpty(),"failed summary rolled back");
        else check(ENTRY.equals(notes.disk.get(DAY)),"completed worker saved fixture");
        paused.after=()->{};
        ai.fail=false;
        check(JournalData.writePreference(()->settings.prefs.edit().putBoolean("enabled/Sleep",false).commit()),"tracker write re-enabled");
        check(JournalData.writePreference(()->ai.prefs.edit().remove("summaries").commit()),"summary deletion re-enabled");
        check(journal.save(JournalData.Period.DAY,day,new JSONObject(EDIT)) && EDIT.equals(notes.disk.get(DAY)),"save re-enabled");
        System.out.println("PASS: concurrent journal, tracker, summary and restore writes rejected during "+(rollback ? "rollback" : "commit")+", editing resumes");
    }
    // Read a fresh copy of the preferences that would survive process loss, not
    // the temporary in-memory map published even by a failing commit.
    static RestoreSession.State reopened(Store marker) {
        Store fromDisk=new Store();
        fromDisk.values.putAll(marker.disk);
        return RestoreSession.state(context(fromDisk));
    }
    static void outcome() throws Exception {
        Store notes=new Store(), settings=new Store(), ai=new Store(), marker=new Store();
        JournalBackup copy=fixture();
        marker.fail=true;
        check(RestoreSession.restore(marker.prefs,copy,copy.review(notes.prefs,settings.prefs,ai.prefs),notes.prefs,settings.prefs,ai.prefs)==RestoreSession.State.INCOMPLETE,
            "cannot mark interruption");
        check(settings.commits+notes.commits+ai.commits==0,"no data writes without durable recovery marker");
        marker.fail=false;
        settings.after=ai.after=notes.after=()->check(reopened(marker)==RestoreSession.State.INCOMPLETE,"incomplete until final acknowledgement");
        notes.fail=true;
        check(RestoreSession.restore(marker.prefs,copy,copy.review(notes.prefs,settings.prefs,ai.prefs),notes.prefs,settings.prefs,ai.prefs)==RestoreSession.State.INCOMPLETE
            && reopened(marker)==RestoreSession.State.INCOMPLETE,"failed journal write survives restart");
        notes.fail=false;
        check(RestoreSession.restore(marker.prefs,copy,copy.review(notes.prefs,settings.prefs,ai.prefs),notes.prefs,settings.prefs,ai.prefs)==RestoreSession.State.COMPLETE
            && reopened(marker)==RestoreSession.State.COMPLETE,"completed retry survives restart");
        check(RestoreSession.acknowledge(context(marker)) && reopened(marker)==null,"acknowledgement persisted");
        notes.values.put(DAY,EDIT);
        check(RestoreSession.restore(marker.prefs,copy,copy.review(notes.prefs,settings.prefs,ai.prefs),notes.prefs,settings.prefs,ai.prefs)==RestoreSession.State.CONFLICT
            && reopened(marker)==RestoreSession.State.CONFLICT && EDIT.equals(notes.values.get(DAY)),"conflict survives restart");
        notes.values.remove(DAY);
        notes.disk.remove(DAY);
        int attempts=marker.commits;
        marker.after=()->{
            if (marker.commits==attempts+2) check(ENTRY.equals(notes.disk.get(DAY)),"data persisted before final marker");
            marker.fail=true;
        };
        check(RestoreSession.restore(marker.prefs,copy,copy.review(notes.prefs,settings.prefs,ai.prefs),notes.prefs,settings.prefs,ai.prefs)==RestoreSession.State.INCOMPLETE
            && reopened(marker)==RestoreSession.State.INCOMPLETE,"last marker failure cannot report completion");
        check(marker.commits==attempts+2,"expected both initial and final marker attempts");
        System.out.println("PASS: recovery markers, interruption, conflict, retry and acknowledgement");
    }
    static void changedAfterReview() throws Exception {
        Store notes = new Store(), settings = new Store(), ai = new Store(), marker = new Store();
        JournalBackup copy = fixture();
        notes.values.put(DAY, ENTRY);
        settings.values.put("enabled/Sleep", true);
        ai.values.put("summaries", "[{\"date\":\"2024-02-29\",\"text\":\"Synthetic\"}]");
        JournalBackup.Review approved = copy.review(notes.prefs, settings.prefs, ai.prefs);
        check(approved.result() == JournalBackup.Comparison.MISSING, "one day to restore");

        // Each change would otherwise look like a valid partial restore.
        notes.values.remove(DAY);
        for (int step = 0; step < 4; step++) {
            if (step == 1) notes.values.put(JournalData.Period.DAY.key(LocalDate.of(2024,2,28)), ENTRY);
            if (step == 2) {
                notes.values.clear();
                notes.values.put(DAY, ENTRY);
                settings.values.clear();
            }
            if (step == 3) {
                settings.values.put("enabled/Sleep", true);
                ai.values.clear();
            }
            check(RestoreSession.restore(marker.prefs, copy, approved, notes.prefs, settings.prefs, ai.prefs)
                == RestoreSession.State.CONFLICT, "stale approval at step " + step);
            check(notes.commits + settings.commits + ai.commits == 0, "no data writes after changed review");
        }
        JournalBackup.Review fresh = copy.review(notes.prefs, settings.prefs, ai.prefs);
        check(RestoreSession.restore(marker.prefs, copy, fresh, notes.prefs, settings.prefs, ai.prefs)
            == RestoreSession.State.COMPLETE, "fresh approval can proceed");
        System.out.println("PASS: restore requires the same reviewed records, settings and summaries");
    }

    public static void main(String[] args) throws Exception {
        changedAfterReview();
        concurrentSave(false);
        concurrentSave(true);
        outcome();
    }
}
