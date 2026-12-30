package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.Collections;

public final class ReportPreviewChecks {
    public static void main(String[] args) {
        LocalDate end = LocalDate.of(2024, 3, 1);
        for (int days : new int[]{7, 30, 90}) {
            LocalDate start = ReportPreview.firstDay(end, days);
            if (!start.plusDays(days - 1).equals(end)) throw new AssertionError("inclusive dates");
        }
        PractitionerReport.DayReader reader = day -> {
            if (day.equals(end)) return null; // unreadable
            if (day.equals(end.minusDays(1))) return Collections.singletonMap("Exercise", 0d);
            return Collections.emptyMap();
        };
        PractitionerReport.Window selected = new PractitionerReport.Window(end.minusDays(6), end,
            Collections.singletonList("Exercise"), reader);
        ReportPreview coverage = new ReportPreview(selected, "Exercise");
        if (!coverage.caption().equals("1 of 7 days logged")) throw new AssertionError("real zero retained");
        PractitionerReport.Window earlier = PractitionerReport.preceding(selected,
            Collections.singletonList("Exercise"), reader);
        if (new ReportPreview(earlier, "Exercise").logged != 0) throw new AssertionError("empty comparison");
        try {
            new ReportPreview(selected, "Mood");
            throw new AssertionError("outside scope");
        } catch (IllegalArgumentException expected) {
            // A chart cannot acquire a tracker after the report was prepared.
        }
        if (!ReportPreview.lengthLabel(25000).equals("25000 / 25000 characters"))
            throw new AssertionError("editor limit");
        System.out.println("Report presets, scoped coverage and editor limit passed");
    }
}
