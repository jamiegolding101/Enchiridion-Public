package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.time.LocalDate;
import static au.equinoxsolstice.enchiridion.dev.JournalData.Period.DAY;

/** Explicit spare-phone setup only. Never read or replace an unrelated note. */
final class TrendJournal {
    private static final String COPY = ReportDraft.PREFIX + "8040d838-ba60-4288-a562-06c8616eda85";

    static String run(Context context, boolean write) {
        if (!"T450H".equals(Build.MODEL) || RestoreSession.state(context) != null
                || !"au.equinoxsolstice.enchiridion.owner036".equals(context.getPackageName()))
            throw new IllegalStateException("Wrong phone or recovery underway");
        JournalData data = new JournalData(context);
        if (write && !JournalData.writePreference(() -> insert(data))) throw new IllegalStateException("Save failed");
        for (int i=0; i<56; i++) {
            LocalDate date = FernTrend.FIRST.plusDays(i);
            if (data.hasDraft(DAY,date) || !FernTrend.entry(date).toString().equals(data.read(DAY,date).toString()))
                throw new IllegalStateException("Different record");
        }
        String report = FernTrend.report(date -> data.read(DAY,date));
        String draft = ReportDraft.read(COPY,data.notes.getString(COPY,"")).text;
        if (!report.equals(FernTrend.report(FernTrend::entry)) || !draft.equals(header() + report)
                || report.contains("veranda") || report.contains("garden")) throw new IllegalStateException("Incorrect report");
        // Output is restricted to matching fictional aggregates, never journal contents.
        return "Verified 56 fictional days and one matching local draft" + report;
    }

    private static String header() {
        return FernTrend.TITLE + "\n" + FernTrend.QUESTION;
    }

    private static boolean insert(JournalData data) {
        SharedPreferences.Editor changes = data.notes.edit();
        if (data.notes.contains(COPY)) return false;
        for (int i=0; i<56; i++) {
            LocalDate day = FernTrend.FIRST.plusDays(i);
            String key = DAY.key(day);
            // Check all 56 keys before committing anything. Even a draft or an
            // unreadable entry can contain work that the owner wants to keep.
            if (data.notes.contains(key) || data.hasDraft(DAY,day)) return false;
            changes.putString(key,FernTrend.entry(day).toString());
        }
        ReportDraft report = new ReportDraft(COPY,FernTrend.TITLE,header()+FernTrend.report(FernTrend::entry),
                java.time.Instant.now().toString());
        return changes.putString(COPY,report.json()).commit();
    }
}
