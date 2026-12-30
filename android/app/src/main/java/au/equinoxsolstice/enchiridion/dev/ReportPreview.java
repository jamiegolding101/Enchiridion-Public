package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;

/** Display-only counts from the selected report. Never read or export the journal here. */
final class ReportPreview {
    final int logged;
    final int days;

    ReportPreview(PractitionerReport.Window window, String key) {
        if (!window.values.containsKey(key)) throw new IllegalArgumentException("Tracker outside selection");
        days = window.days;
        logged = window.values.get(key).size();
    }

    String caption() {
        return logged + " of " + days + (days == 1 ? " day logged" : " days logged");
    }

    static LocalDate firstDay(LocalDate today, int days) {
        if (days < 1 || days > PractitionerReport.MAX_DAYS) throw new IllegalArgumentException("Invalid range");
        return today.minusDays(days - 1L);
    }

    static String lengthLabel(int length) {
        return length + " / " + ReportDraft.MAX_TEXT + " characters";
    }
}
